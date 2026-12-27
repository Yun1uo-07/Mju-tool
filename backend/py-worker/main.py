import asyncio
import logging
from contextlib import asynccontextmanager, suppress
from functools import wraps
from threading import Lock
from zipfile import ZipFile
import os
import re
import time
from typing import List, Optional

import httpx
from bs4 import BeautifulSoup
from docx import Document
from fastapi import FastAPI, File, Form, UploadFile, HTTPException
from starlette.concurrency import run_in_threadpool
from pydantic import BaseModel, Field
from pypdf import PdfReader

from rag_store import (
    bulk_upsert_questions,
    bump_hit,
    get_bank_stats,
    close_pool,
    init_db_and_seed,
    normalize_cjk_text,
    search_similar,
    split_raw_document_to_items,
    upsert_question,
)

POLLUTION_PATTERNS = [
    r"CozeBotSDK[\s\S]*$",
    r"html2canvas[\s\S]*$",
    r"<script[\s\S]*?</script>",
    r"<style[\s\S]*?</style>",
]

DB_READY = False


_import_lock = Lock()
_stats_lock = Lock()
_stats_cache = {}
_stats_until = 0.0
_ai_client = None


def single_import(handler):
    # The gateway may time out before a blocking parser returns.
    @wraps(handler)
    def guarded(*args, **kwargs):
        if not _import_lock.acquire(blocking=False):
            raise HTTPException(503, "已有资料正在导入，请稍后重试")
        try:
            return handler(*args, **kwargs)
        finally:
            _import_lock.release()
    return guarded


def bank_stats(refresh=False):
    global _stats_cache, _stats_until
    with _stats_lock:
        if refresh or time.monotonic() >= _stats_until:
            _stats_cache = get_bank_stats()
            _stats_until = time.monotonic() + 30
        return _stats_cache


async def prepare_database():
    global DB_READY
    while not DB_READY:
        try:
            await run_in_threadpool(init_db_and_seed)
            await run_in_threadpool(bank_stats, refresh=True)
            DB_READY = True
        except Exception as exc:
            logging.warning("Database initialization deferred (%s)", type(exc).__name__)
            await asyncio.sleep(15)


@asynccontextmanager
async def lifespan(app):
    global _ai_client, DB_READY
    async with httpx.AsyncClient(timeout=15, limits=httpx.Limits(
            max_connections=4, max_keepalive_connections=2)) as client:
        _ai_client = client
        startup = asyncio.create_task(prepare_database())
        try:
            yield
        finally:
            startup.cancel()
            with suppress(asyncio.CancelledError):
                await startup
            await run_in_threadpool(close_pool)
            DB_READY = False
            _ai_client = None


app = FastAPI(title="MjuCampus Python AI & RAG Worker", version="2.0.0", lifespan=lifespan)


def require_database():
    if not DB_READY:
        raise HTTPException(status_code=503, detail="题库正在启动，请稍后重试")


class CleanExplainRequest(BaseModel):
    question: str = Field(min_length=1, max_length=12000)
    use_ai: bool = False


class CleanExplainResponse(BaseModel):
    cleaned_text: str
    removed_tags: int
    keywords: List[str]
    explanation: str
    engine: str
    processed_ms: int


class RagAskRequest(BaseModel):
    question: str = Field(min_length=1, max_length=12000)
    course: str = ""
    top_k: int = 3
    use_ai: bool = True


class RagItem(BaseModel):
    course: str = "通用"
    question: str = Field(min_length=1, max_length=12000)
    answer: str = ""
    explanation: str = ""


class RagIngestRequest(BaseModel):
    items: List[RagItem] = Field(max_length=1000)
    source_type: str = "import"


class RagContributeRequest(BaseModel):
    course: str = "通用"
    question: str = Field(min_length=1, max_length=12000)
    answer: str = ""
    explanation: str


def clean_chaoxing_html(raw: str) -> tuple[str, int]:
    removed = 0
    text = raw
    for pat in POLLUTION_PATTERNS:
        text, n = re.subn(pat, " ", text, flags=re.IGNORECASE)
        removed += n
    soup = BeautifulSoup(text, "html.parser")
    for tag in soup(["script", "style", "iframe", "noscript"]):
        tag.decompose()
        removed += 1
    cleaned = re.sub(r"\s+", " ", soup.get_text(separator=" ", strip=True)).strip()
    cleaned = normalize_cjk_text(cleaned)
    return cleaned, removed


def extract_keywords(text: str) -> List[str]:
    cn_terms = re.findall(r"[\u4e00-\u9fff]{2,6}", text)
    en_terms = re.findall(r"[A-Za-z][A-Za-z0-9_+#-]{2,20}", text)
    stop = {"以下", "关于", "下列", "说法", "正确", "错误", "属于", "不是", "可以", "进行", "一个", "什么"}
    seen = []
    for tok in cn_terms + en_terms:
        if tok not in stop and tok not in seen:
            seen.append(tok)
        if len(seen) >= 6:
            break
    return seen


async def call_openai_compatible(prompt: str, system_prompt: str) -> Optional[str]:
    api_key = os.getenv("AI_API_KEY", "").strip()
    base_url = os.getenv("AI_BASE_URL", "https://api.deepseek.com/v1").rstrip("/")
    model = os.getenv("AI_MODEL", "deepseek-chat")
    if not api_key or _ai_client is None:
        return None
    try:
        resp = await _ai_client.post(
            f"{base_url}/chat/completions",
            headers={"Authorization": f"Bearer {api_key}"},
            json={
                "model": model,
                "messages": [
                    {"role": "system", "content": system_prompt},
                    {"role": "user", "content": prompt},
                ],
                "temperature": 0.2,
                "max_tokens": 420,
            },
        )
        if resp.status_code == 200:
            return resp.json()["choices"][0]["message"]["content"].strip()
    except (httpx.HTTPError, ValueError, KeyError, IndexError, TypeError, AttributeError):
        pass  # Local matching still works when the optional AI provider fails.
    return None


@app.get("/internal/health")
async def health():
    stats = _stats_cache if DB_READY else {}
    return {
        "service": "mju-py-worker",
        "status": "ok",
        "pgvector_ready": DB_READY,
        "qa_total": stats.get("total_questions", 0),
        "ai_configured": bool(os.getenv("AI_API_KEY", "").strip()),
    }


@app.post("/internal/clean-explain", response_model=CleanExplainResponse)
async def clean_explain(req: CleanExplainRequest):
    t0 = time.perf_counter()
    cleaned, removed = await run_in_threadpool(clean_chaoxing_html, req.question)
    keywords = extract_keywords(cleaned)
    explanation = f"净化完成（剔除 {removed} 处脚本/标签污染），核心考点词：{', '.join(keywords) or '常规题干'}。"
    engine = "python-rule-cleaner"

    if req.use_ai:
        ai_out = await call_openai_compatible(
            cleaned, "你是严谨的大学课程助教，请用简洁中文给出这道错题的核心考点、推导步骤与最终答案。"
        )
        if ai_out:
            explanation = ai_out
            engine = f"llm:{os.getenv('AI_MODEL', 'deepseek-chat')}"
    return CleanExplainResponse(
        cleaned_text=cleaned,
        removed_tags=removed,
        keywords=keywords,
        explanation=explanation,
        engine=engine,
        processed_ms=int((time.perf_counter() - t0) * 1000),
    )


@app.post("/internal/rag/ask")
async def rag_ask(req: RagAskRequest):
    t0 = time.perf_counter()
    cleaned, removed = await run_in_threadpool(clean_chaoxing_html, req.question)
    keywords = extract_keywords(cleaned)
    require_database()
    matches = await run_in_threadpool(
        search_similar, cleaned, course=req.course, top_k=max(1, min(5, req.top_k))
    )

    top = matches[0] if matches else None
    # High-confidence pgvector hit -> ZERO LLM token cost!
    if top and top["similarity"] >= 0.68:
        await run_in_threadpool(bump_hit, top["id"])
        return {
            "ok": True,
            "hit_mode": "pgvector_direct",
            "similarity": top["similarity"],
            "cleaned_question": cleaned,
            "answer": top["answer"],
            "explanation": top["explanation"],
            "course": top["course"],
            "references": matches,
            "engine": "pgvector-hnsw-zero-token",
            "processed_ms": int((time.perf_counter() - t0) * 1000),
        }

    # Build RAG context from Top-K closest campus references
    ref_context = "\n".join(
        f"[参考{i+1} | {m['course']} | 相似度 {m['similarity']}] 题：{m['question']} | 答：{m['answer']} | 解：{m['explanation']}"
        for i, m in enumerate(matches)
    )
    prompt = f"学生提问：{cleaned}\n\n本校题库相近参考：\n{ref_context or '暂无直接相近原题'}"

    ai_text = None
    if req.use_ai:
        ai_text = await call_openai_compatible(
            prompt,
            "你是闽江大学课程学习助教。结合给出的本校题库参考（如有），给出清晰、准确的考点解析与答案。",
        )

    if ai_text:
        # Flywheel auto-沉淀: persist anonymized Q&A into pgvector so future classmates hit in 3ms!
        if DB_READY:
            await run_in_threadpool(
                upsert_question,
                question=cleaned,
                answer="",
                explanation=ai_text,
                course=req.course or "通用",
                source_type="crowdsourced",
                keywords=keywords,
            )
        return {
            "ok": True,
            "hit_mode": "rag_llm_generated_and_cached",
            "similarity": top["similarity"] if top else 0.0,
            "cleaned_question": cleaned,
            "answer": "",
            "explanation": ai_text,
            "course": req.course or "通用",
            "references": matches,
            "engine": f"rag+llm:{os.getenv('AI_MODEL', 'deepseek-chat')}",
            "processed_ms": int((time.perf_counter() - t0) * 1000),
        }

    # No LLM key configured yet -> gracefully return top vector matches & extracted study cues
    return {
        "ok": True,
        "hit_mode": "pgvector_reference_only",
        "similarity": top["similarity"] if top else 0.0,
        "cleaned_question": cleaned,
        "answer": top["answer"] if top and top["similarity"] >= 0.35 else "",
        "explanation": (
            f"已从本校 pgvector 向量库检索到 {len(matches)} 条最相近知识点（最高相似度 {top['similarity'] if top else 0}）。"
            "本次仅显示题库参考，请核对题目条件和答案。"
        ),
        "course": top["course"] if top else (req.course or "通用"),
        "references": matches,
        "engine": "pgvector-hnsw",
        "processed_ms": int((time.perf_counter() - t0) * 1000),
    }


@app.post("/internal/rag/contribute")
def rag_contribute(req: RagContributeRequest):
    require_database()
    cleaned, _ = clean_chaoxing_html(req.question)
    kws = extract_keywords(cleaned)
    ok = upsert_question(
        question=cleaned,
        answer=req.answer,
        explanation=req.explanation,
        course=req.course or "通用",
        source_type="crowdsourced",
        keywords=kws,
    )
    return {"ok": ok, "stats": bank_stats() if DB_READY else {}}


@app.post("/internal/rag/ingest")
@single_import
def rag_ingest(req: RagIngestRequest):
    require_database()
    prepared = []
    for item in req.items:
        cleaned, _ = clean_chaoxing_html(item.question)
        prepared.append(
            {
                "course": item.course or "导入题库",
                "question": cleaned,
                "answer": item.answer,
                "explanation": item.explanation,
                "keywords": extract_keywords(cleaned),
            }
        )
    count = bulk_upsert_questions(prepared, default_course="导入题库", source_type=req.source_type)
    return {"ok": True, "ingested": count, "stats": bank_stats(refresh=True)}


@app.post("/internal/rag/ingest-file")
@single_import
def rag_ingest_file(
    file: UploadFile = File(...),
    course: str = Form("导入题库"),
):
    require_database()
    if file.size is not None and file.size > 8 * 1024 * 1024:
        raise HTTPException(413, "文件超过 8 MiB，请按章节拆分")
    fname = (file.filename or "").lower()
    parts = []
    chars = 0

    def add(text):
        nonlocal chars
        chars += len(text) + 1
        if chars > 500_000:
            raise HTTPException(413, "正文超过 50 万字符，请拆分")
        parts.append(text)

    # UploadFile already spools large uploads to disk. Reuse it for seekable formats.
    if fname.endswith(".pdf"):
        reader = PdfReader(file.file)
        if len(reader.pages) > 150:
            raise HTTPException(413, "PDF 超过 150 页，请拆分")
        for page in reader.pages:
            add(page.extract_text() or "")
    elif fname.endswith(".docx"):
        with ZipFile(file.file) as archive:
            if sum(i.file_size for i in archive.infolist()) > 16 * 1024 * 1024:
                raise HTTPException(413, "文档解压后超过 16 MiB，请拆分或移除图片")
        file.file.seek(0)
        doc = Document(file.file)
        for paragraph in doc.paragraphs:
            if paragraph.text.strip():
                add(paragraph.text)
        for table in doc.tables:
            for row in table.rows:
                add(" ".join(cell.text.strip() for cell in row.cells if cell.text.strip()))
    else:
        add(file.file.read(2_000_001).decode("utf-8-sig", errors="replace"))
        if file.file.read(1):
            raise HTTPException(413, "纯文本过大，请拆分")

    items = split_raw_document_to_items("\n".join(parts), default_course=course)
    if len(items) > 1000:
        raise HTTPException(413, "每次最多导入 1,000 题，请分批上传")
    prepared = []
    for it in items:
        cleaned, _ = clean_chaoxing_html(it["question"])
        prepared.append(
            {
                "course": it["course"],
                "question": cleaned,
                "answer": it["answer"],
                "explanation": it["explanation"],
                "keywords": extract_keywords(cleaned),
            }
        )
    count = bulk_upsert_questions(prepared, default_course=course, source_type="file_import")
    return {
        "ok": True,
        "filename": file.filename,
        "parsed": len(items),
        "ingested": count,
        "with_answer": sum(1 for x in items if x.get("answer")),
        "stats": bank_stats(refresh=True),
    }


@app.get("/internal/rag/stats")
def rag_stats():
    return {"ok": DB_READY, **(bank_stats() if DB_READY else {"total_questions": 0, "total_hits": 0, "courses": []})}
