import hashlib
import json
import math
import os
import re
from threading import Lock
import unicodedata
from typing import Any, Dict, List, Optional, Tuple

try:
    import psycopg
    from psycopg.rows import dict_row
    from psycopg_pool import ConnectionPool
except ImportError:  # Allow offline parser unit testing without psycopg installed
    psycopg = None  # type: ignore
    dict_row = None  # type: ignore

VEC_DIM = 256

# CJK Radicals Supplement (U+2E80..U+2EFF) characters that Unicode NFKC does NOT normalize
# back to standard CJK Unified Ideographs (extremely common in Chinese university PDFs exported from WPS/macOS)
CJK_RADICAL_FIX_MAP = str.maketrans(
    {
        "\u2e9f": "母",  # ⺟
        "\u2ea0": "民",  # ⺠
        "\u2eae": "竹",  # ⺮
        "\u2eb6": "羊",  # ⺶
        "\u2eb7": "羊",  # ⺷
        "\u2eb9": "老",  # ⺹
        "\u2ec1": "虎",  # ⻁
        "\u2ec3": "西",  # ⻃
        "\u2ec4": "西",  # ⻄
        "\u2ec5": "见",  # ⻅
        "\u2ec6": "角",  # ⻆
        "\u2ec7": "角",  # ⻇
        "\u2ec8": "言",  # ⻈
        "\u2ec9": "贝",  # ⻉
        "\u2eca": "足",  # ⻊
        "\u2ecb": "车",  # ⻋
        "\u2ed0": "金",  # ⻐
        "\u2ed3": "长",  # ⻓
        "\u2ed4": "门",  # ⻔
        "\u2ed7": "雨",  # ⻗
        "\u2ed8": "青",  # ⻘
        "\u2ed9": "韦",  # ⻙
        "\u2eda": "页",  # ⻚
        "\u2edb": "风",  # ⻛
        "\u2edc": "飞",  # ⻜
        "\u2edd": "食",  # ⻝
        "\u2ee0": "食",  # ⻠
        "\u2ee2": "马",  # ⻢
        "\u2ee3": "骨",  # ⻣
        "\u2ee4": "鬼",  # ⻤
        "\u2ee5": "鱼",  # ⻥
        "\u2ee6": "鸟",  # ⻦
        "\u2ee7": "卤",  # ⻧
        "\u2ee8": "麦",  # ⻨
        "\u2ee9": "黄",  # ⻩
        "\u2eea": "黾",  # ⻪
        "\u2eeb": "齐",  # ⻫
        "\u2eec": "齐",  # ⻬
        "\u2eed": "齿",  # ⻭
        "\u2eee": "齿",  # ⻮
        "\u2eef": "龙",  # ⻯
        "\u2ef0": "龙",  # ⻰
        "\u2ef1": "龟",  # ⻱
        "\u2ef2": "龟",  # ⻲
        "\u2ef3": "龟",  # ⻳
    }
)

SEED_QUESTIONS = [
    {
        "course": "大学英语",
        "question": "If he had studied harder last semester, he would have passed the final exam easily. 考察什么语法？",
        "answer": "与过去事实相反的虚拟语气",
        "explanation": "条件从句用 had + 过去分词（had studied），主句用 would/could/might + have + 过去分词（would have passed），表示对过去未发生事实的假设。",
    },
    {
        "course": "大学英语",
        "question": "Not only does she speak English fluently, but she also writes academic papers well. 为什么前面要倒装？",
        "answer": "Not only 位于句首引起部分倒装",
        "explanation": "当否定或半否定副词/短语（Not only, Never, Seldom, Hardly）位于句首时，所在分句需用部分倒装（助动词提到主语前），but also 引导的后半句正常语序。",
    },
    {
        "course": "高等数学",
        "question": "求极限 lim(x->0) (sin x) / x 的值及常见等价无穷小替换。",
        "answer": "极限值为 1",
        "explanation": "重要极限之一：当 x->0 时，sin x ~ x, tan x ~ x, ln(1+x) ~ x, e^x - 1 ~ x, 1 - cos x ~ x^2 / 2。注意等价无穷小一般仅在乘除因子中直接替换，加减项需谨慎。",
    },
    {
        "course": "高等数学",
        "question": "罗尔中值定理（Rolle's Theorem）成立的三个条件是什么？",
        "answer": "闭区间连续、开区间可导、两端点函数值相等",
        "explanation": "若函数 f(x) 满足：(1) 在 [a,b] 上连续；(2) 在 (a,b) 内可导；(3) f(a)=f(b)，则至少存在一点 ξ∈(a,b) 使得 f'(ξ)=0。",
    },
    {
        "course": "思想道德与法治",
        "question": "社会主义核心价值观在国家、社会、公民三个层面的24字内容分别是什么？",
        "answer": "富强民主文明和谐；自由平等公正法治；爱国敬业诚信友善",
        "explanation": "国家层面：富强、民主、文明、和谐；社会层面：自由、平等、公正、法治；公民个人层面：爱国、敬业、诚信、友善。",
    },
    {
        "course": "马克思主义基本原理",
        "question": "决定商品价值量的是个别劳动时间还是社会必要劳动时间？",
        "answer": "社会必要劳动时间",
        "explanation": "商品价值量由生产该商品的社会必要劳动时间决定，与社会劳动生产率成反比；个别劳动时间低于社会必要劳动时间的生产者可获得超额剩余价值。",
    },
    {
        "course": "程序设计基础",
        "question": "在 C 语言中，数组名作为函数参数传递时，传递的是整个数组副本还是首元素地址指针？",
        "answer": "首元素地址指针（数组退化为指针）",
        "explanation": "C 语言中数组作为形参会退化为指向首元素的指针，因此函数内修改数组元素会影响实参，且 sizeof(arr) 在函数内得到的是指针大小而非数组总字节数。",
    },
    {
        "course": "程序设计基础",
        "question": "时间复杂度 O(1)、O(log n)、O(n)、O(n log n)、O(n^2) 从快到慢如何排序？二分查找是多少？",
        "answer": "O(1) < O(log n) < O(n) < O(n log n) < O(n^2)，二分查找为 O(log n)",
        "explanation": "有序数组二分查找每次将区间折半，时间复杂度为 O(log n)；快速排序和归并排序平均复杂度为 O(n log n)。",
    },
    {
        "course": "计算机网络",
        "question": "TCP 建立连接需要几次握手？释放连接需要几次挥手？为什么？",
        "answer": "三次握手建立连接，四次挥手释放连接",
        "explanation": "三次握手确认双方收发能力均正常并同步初始序列号；四次挥手因 TCP 是全双工，被动关闭方收到 FIN 后先回复 ACK，待自身数据发完再发 FIN。",
    },
    {
        "course": "线性代数",
        "question": "n 阶方阵 A 可逆的充分必要条件有哪些（行列式、秩、特征值角度）？",
        "answer": "|A| != 0；r(A) = n（满秩）；0 不是 A 的特征值",
        "explanation": "等价条件还包括：A 的行/列向量组线性无关、Ax=0 仅有零解、A 可表示为初等矩阵的乘积。",
    },
]


def get_dsn() -> str:
    return os.getenv(
        "DATABASE_URL",
        "postgresql://mju:mju_pg_secret@postgres:5432/mju_rag",
    )


def normalize_cjk_text(text: str) -> str:
    """Convert Kangxi radicals (U+2F00..2FDF), CJK Radicals Supplement (U+2E80..2EFF), and compatibility chars."""
    if not text:
        return ""
    s = text.translate(CJK_RADICAL_FIX_MAP)
    # Normalize Kangxi radicals & CJK compatibility ideographs while keeping line breaks intact
    out_chars: List[str] = []
    for ch in s:
        code = ord(ch)
        if (0x2F00 <= code <= 0x2FDF) or (0xF900 <= code <= 0xFAFF) or (0xFF01 <= code <= 0xFF5E):
            norm = unicodedata.normalize("NFKC", ch)
            # Keep Chinese comma/colon/parens clean for display if desired; NFKC turns fullwidth ASCII into ASCII
            out_chars.append(norm)
        elif ch == "\u3000" or ch == "\u00a0":
            out_chars.append(" ")
        else:
            out_chars.append(ch)
    return "".join(out_chars)


def normalize_text(text: str) -> str:
    s = normalize_cjk_text(text or "")
    s = re.sub(r"\s+", " ", s.strip())
    return s


def compute_qhash(question: str) -> str:
    norm = re.sub(r"[\s\W_]+", "", normalize_cjk_text(question).lower())
    if not norm:
        norm = normalize_cjk_text(question).lower().strip()
    return hashlib.sha256(norm.encode("utf-8")).hexdigest()[:32]


def text_to_vector(text: str, dim: int = VEC_DIM) -> List[float]:
    """
    Zero-cost deterministic 256-d character bi-gram/tri-gram + word hashing projection.
    Supports both Chinese & English fuzzy/variant question retrieval out-of-the-box on CPU
    with zero GPU requirement and full pgvector HNSW cosine similarity support!
    """
    norm_str = normalize_cjk_text(text or "").lower()
    # Strip option prefixes or placeholder parens so stem similarity stays high
    norm_str = re.sub(r"[（(]\s*[）)]", " ", norm_str)
    clean = re.sub(r"[^\u4e00-\u9fffA-Za-z0-9]+", " ", norm_str).strip()
    vec = [0.0] * dim
    if not clean:
        return vec

    tokens: List[str] = []
    # 1. Word tokens (great for English / math / code symbols)
    for w in clean.split():
        if len(w) >= 2:
            tokens.append("w:" + w)
    # 2. Chinese + alphanumeric character bi-grams & tri-grams (great for paraphrased questions)
    compact = clean.replace(" ", "")
    for n in (2, 3):
        for i in range(max(0, len(compact) - n + 1)):
            tokens.append(f"g{n}:" + compact[i : i + n])
    if not tokens:
        tokens = [compact]

    for tok in tokens:
        h = hashlib.md5(tok.encode("utf-8")).digest()
        idx = int.from_bytes(h[:2], "little") % dim
        sign = 1.0 if (h[2] & 1) == 0 else -1.0
        weight = 1.4 if tok.startswith("w:") else 1.0
        vec[idx] += sign * weight

    norm = math.sqrt(sum(v * v for v in vec))
    if norm > 1e-9:
        vec = [round(v / norm, 6) for v in vec]
    return vec


def vec_literal(vec: List[float]) -> str:
    return "[" + ",".join(f"{v:.6f}" for v in vec) + "]"


_pool = None
_pool_lock = Lock()


def db_pool():
    global _pool
    with _pool_lock:
        if _pool is None:
            _pool = ConnectionPool(
                get_dsn(), min_size=0, max_size=4, max_waiting=8,
                max_idle=90, timeout=3, num_workers=1, open=True,
                kwargs={"autocommit": True, "connect_timeout": 3,
                        "options": "-c statement_timeout=15000"},
            )
        return _pool


def close_pool():
    global _pool
    with _pool_lock:
        if _pool is not None:
            _pool.close()
            _pool = None


def init_db_and_seed() -> Dict[str, Any]:
    dsn = get_dsn()
    with psycopg.connect(dsn, autocommit=True, connect_timeout=4) as conn:
        with conn.cursor() as cur:
            cur.execute("CREATE EXTENSION IF NOT EXISTS vector;")
            cur.execute(
                f"""
                CREATE TABLE IF NOT EXISTS qa_bank (
                    id           BIGSERIAL PRIMARY KEY,
                    q_hash       CHAR(32) UNIQUE NOT NULL,
                    course       VARCHAR(80) NOT NULL DEFAULT '通用',
                    source_type  VARCHAR(32) NOT NULL DEFAULT 'crowdsourced',
                    question     TEXT NOT NULL,
                    answer       TEXT NOT NULL DEFAULT '',
                    explanation  TEXT NOT NULL DEFAULT '',
                    keywords     TEXT[] NOT NULL DEFAULT '{{}}',
                    hit_count    INTEGER NOT NULL DEFAULT 1,
                    embedding    vector({VEC_DIM}),
                    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                    updated_at   TIMESTAMPTZ NOT NULL DEFAULT NOW()
                );
                """
            )
            cur.execute("CREATE INDEX IF NOT EXISTS idx_qa_bank_course ON qa_bank(course);")
            cur.execute(
                "CREATE INDEX IF NOT EXISTS idx_qa_bank_hnsw ON qa_bank USING hnsw (embedding vector_cosine_ops);"
            )

    inserted = bulk_upsert_questions(SEED_QUESTIONS, default_course="通用", source_type="seed")
    return {"ok": True, "seeded_checked": inserted}


def upsert_question(
    question: str,
    answer: str,
    explanation: str,
    course: str = "通用",
    source_type: str = "crowdsourced",
    keywords: Optional[List[str]] = None,
) -> bool:
    q = normalize_text(question)
    if len(q) < 4:
        return False
    qh = compute_qhash(q)
    # Embed pure normalized question stem so search works identically with or without course filter
    vec = vec_literal(text_to_vector(q))
    kws = keywords or []

    with db_pool().connection() as conn:
        with conn.cursor() as cur:
            cur.execute(
                """
                INSERT INTO qa_bank (q_hash, course, source_type, question, answer, explanation, keywords, embedding)
                VALUES (%s, %s, %s, %s, %s, %s, %s, %s::vector)
                ON CONFLICT (q_hash) DO UPDATE SET
                    course = CASE WHEN qa_bank.course = '通用' THEN EXCLUDED.course ELSE qa_bank.course END,
                    answer = CASE WHEN LENGTH(EXCLUDED.answer) >= LENGTH(qa_bank.answer) AND EXCLUDED.answer <> '' THEN EXCLUDED.answer ELSE qa_bank.answer END,
                    explanation = CASE WHEN LENGTH(EXCLUDED.explanation) >= LENGTH(qa_bank.explanation) AND EXCLUDED.explanation <> '' THEN EXCLUDED.explanation ELSE qa_bank.explanation END,
                    embedding = EXCLUDED.embedding,
                    hit_count = qa_bank.hit_count + 1,
                    updated_at = NOW();
                """,
                (
                    qh,
                    (course or "通用").strip()[:80],
                    source_type[:32],
                    q,
                    normalize_cjk_text(answer or "").strip(),
                    normalize_cjk_text(explanation or "").strip(),
                    kws,
                    vec,
                ),
            )
    return True


def bulk_upsert_questions(
    items: List[Dict[str, Any]],
    default_course: str = "导入题库",
    source_type: str = "file_import",
) -> int:
    """Fast single-connection transactional bulk upsert for hundreds/thousands of exam questions."""
    if not items:
        return 0

    rows = []
    seen_hashes: Dict[str, int] = {}
    for it in items:
        q = normalize_text(str(it.get("question") or ""))
        if len(q) < 4:
            continue
        qh = compute_qhash(q)
        ans = normalize_cjk_text(str(it.get("answer") or "")).strip()
        exp = normalize_cjk_text(str(it.get("explanation") or "")).strip()
        course = (str(it.get("course") or default_course).strip() or "通用")[:80]
        kws = it.get("keywords") or []
        if not isinstance(kws, list):
            kws = []

        # Deduplicate inside the same batch, preferring richer answer/explanation
        if qh in seen_hashes:
            prev_idx = seen_hashes[qh]
            prev = rows[prev_idx]
            if len(ans) > len(prev[4]) or len(exp) > len(prev[5]):
                vec = vec_literal(text_to_vector(q))
                rows[prev_idx] = (qh, course, source_type[:32], q, ans or prev[4], exp or prev[5], kws, vec)
            continue

        vec = vec_literal(text_to_vector(q))
        seen_hashes[qh] = len(rows)
        rows.append((qh, course, source_type[:32], q, ans, exp, kws, vec))

    if not rows:
        return 0

    sql = """
        INSERT INTO qa_bank (q_hash, course, source_type, question, answer, explanation, keywords, embedding)
        VALUES (%s, %s, %s, %s, %s, %s, %s, %s::vector)
        ON CONFLICT (q_hash) DO UPDATE SET
            course = CASE WHEN EXCLUDED.course <> '通用' THEN EXCLUDED.course ELSE qa_bank.course END,
            answer = CASE WHEN LENGTH(EXCLUDED.answer) >= LENGTH(qa_bank.answer) AND EXCLUDED.answer <> '' THEN EXCLUDED.answer ELSE qa_bank.answer END,
            explanation = CASE WHEN LENGTH(EXCLUDED.explanation) >= LENGTH(qa_bank.explanation) AND EXCLUDED.explanation <> '' THEN EXCLUDED.explanation ELSE qa_bank.explanation END,
            embedding = EXCLUDED.embedding,
            updated_at = NOW();
    """
    with db_pool().connection() as conn:
        with conn.transaction(), conn.cursor() as cur:
            cur.executemany(sql, rows)
    return len(rows)


def search_similar(question: str, course: str = "", top_k: int = 3) -> List[Dict[str, Any]]:
    q = normalize_text(question)
    if not q:
        return []
    vec = vec_literal(text_to_vector(q))

    with db_pool().connection() as conn:
        with conn.cursor(row_factory=dict_row) as cur:
            if course.strip():
                cur.execute(
                    """
                    SELECT id, course, source_type, question, answer, explanation, hit_count,
                           ROUND((1 - (embedding <=> %s::vector))::numeric, 4)::float AS similarity
                    FROM qa_bank
                    WHERE embedding IS NOT NULL AND course = %s
                    ORDER BY embedding <=> %s::vector
                    LIMIT %s;
                    """,
                    (vec, course.strip(), vec, top_k),
                )
                rows = list(cur.fetchall())
                if rows and rows[0]["similarity"] >= 0.55:
                    return rows
            cur.execute(
                """
                SELECT id, course, source_type, question, answer, explanation, hit_count,
                       ROUND((1 - (embedding <=> %s::vector))::numeric, 4)::float AS similarity
                FROM qa_bank
                WHERE embedding IS NOT NULL
                ORDER BY embedding <=> %s::vector
                LIMIT %s;
                """,
                (vec, vec, top_k),
            )
            return list(cur.fetchall())


def bump_hit(row_id: int) -> None:
    try:
        with db_pool().connection() as conn:
            with conn.cursor() as cur:
                cur.execute("UPDATE qa_bank SET hit_count = hit_count + 1 WHERE id = %s;", (row_id,))
    except Exception:
        pass


def get_bank_stats() -> Dict[str, Any]:
    with db_pool().connection() as conn:
        with conn.cursor(row_factory=dict_row) as cur:
            cur.execute("SELECT COUNT(*)::int AS total, COALESCE(SUM(hit_count), 0)::int AS total_hits FROM qa_bank;")
            totals = cur.fetchone() or {"total": 0, "total_hits": 0}
            cur.execute(
                """
                SELECT course, COUNT(*)::int AS count
                FROM qa_bank
                GROUP BY course
                ORDER BY count DESC
                LIMIT 15;
                """
            )
            courses = list(cur.fetchall())
            return {
                "total_questions": totals["total"],
                "total_hits": totals["total_hits"],
                "courses": courses,
            }


# ---------------------------------------------------------------------------
# Full-Format Chinese University Exam Bank Parser
# Supports:
#   - Style A: Explicit "答案：B" / "答案：A、B、C" / "答案：ABCD" / "答案：√" / "答案：错" + optional "解析：..."
#   - Style B: Embedded option answer inside stem parens: "( C )" / "(A.B.C.D)" / "(ABCD)"
#   - Style C: Embedded True/False marker at end of stem: "(√)" / "(×)" / "(对)" / "(错)"
#   - Style D: Multi-line & single-line options (A. ... B. ... C. ... D. ...)
#   - Missing newlines from pypdf 5.x extraction, cross-page splits, chapter/qtype headers, Kangxi radicals
# ---------------------------------------------------------------------------

_CHAPTER_RE = re.compile(
    r"^(?:绪论.*|第[一二三四五六七八九十百\d]+章.*|专题[一二三四五六七八九十\d]*[:：\s]?.*|党的(?:二十届|十九届|二十大)[^\n]{0,24}专题.*)$"
)
_QTYPE_RE = re.compile(
    r"^[一二三四五六七八九十\d]+[、\.．]\s*(单项选择|多项选择|不定项选择|单选|多选|判断|填空|简答|名词解释|论述|材料分析|辨析)题?.*$"
)
_NOT_QNUM_FOLLOW_RE = re.compile(
    r"^(?:年|月|日|周年|世纪|年代|%|％)"
)


def _preprocess_exam_text(raw_text: str) -> str:
    """Normalize radicals and restore missing line breaks when PDF extractors glue consecutive questions."""
    text = normalize_cjk_text(raw_text).replace("\r\n", "\n").replace("\r", "\n")

    # 1. Force newline after explicit answer if immediately followed by next question number (e.g. "答案:B2.党的...")
    text = re.sub(
        r"((?:参考答案|正确答案|标准答案|答案)\s*[:：]\s*(?:[A-Fa-f](?:[\s、,，\.]*[A-Fa-f])*|正确|错误|对|错|√|×|✔|✘|T|F))"
        r"(?=\s*\d{1,3}\s*[\.、\)])",
        r"\1\n",
        text,
    )
    # 2. Force newline after explicit answer if immediately followed by section heading (e.g. "答案:A绪论..." or "答案:D二、多选题")
    text = re.sub(
        r"((?:参考答案|正确答案|标准答案|答案)\s*[:：]\s*(?:[A-Fa-f](?:[\s、,，\.]*[A-Fa-f])*|正确|错误|对|错|√|×|✔|✘|T|F))"
        r"(?=\s*(?:绪论|第[一二三四五六七八九十\d]+章|[一二三四五六七八九十]+、))",
        r"\1\n",
        text,
    )
    # 3. Force newline after embedded T/F answer marker when glued to next question or chapter heading
    text = re.sub(
        r"([\(（]\s*(?:√|×|✔|✘|对|错|正确|错误)\s*[\)）][。\.？?]?)\s*(?=\d{1,3}\s*[\.、\)]|第[一二三四五六七八九十\d]+章|[一二三四五六七八九十]+、|绪论)",
        r"\1\n",
        text,
    )
    # 4. Force newline before "答案:" if glued to end of option D
    text = re.sub(r"(?<!\n)\s*((?:参考答案|正确答案|标准答案|答案)\s*[:：])", r"\n\1", text)
    # 5. Force newline before "解析:" if glued to end of answer (e.g. "答案:B解析:...")
    text = re.sub(r"(?<!\n)\s*((?:答案解析|考点解析|详解|解析)\s*[:：])", r"\n\1", text)
    # 6. Force newline before section headers if glued to previous text
    text = re.sub(
        r"(?<!\n)\s*((?:绪论\s+[^\n]{2,20}|第[一二三四五六七八九十\d]+章[:：\s]?[^\n]{2,24}|[一二三四五六七八九十]+、\s*(?:单项选择|多项选择|单选|多选|判断|填空|简答)题?))",
        r"\n\1\n",
        text,
    )
    # 7. Force newline before glued next question number after option/sentence text (e.g. "D.根本利益26.xxx" or "价值标准2.人生观...")
    text = re.sub(
        r"(?<=[\u4e00-\u9fff。！？;；\)）])\s*(\d{1,3}\.\s*(?=[\u4e00-\u9fff“\"《\(（]))",
        r"\n\1",
        text,
    )
    return text


def _normalize_tf_answer(val: str) -> Optional[str]:
    v = re.sub(r"[\s。\.!！]+", "", val or "")
    if v in ("√", "✔", "✓", "对", "正确", "T", "t", "True", "true", "Y", "是"):
        return "正确（√）"
    if v in ("×", "✘", "✗", "✕", "错", "错误", "F", "f", "False", "false", "N", "否"):
        return "错误（×）"
    return None


def _normalize_choice_letters(raw: str) -> Optional[List[str]]:
    cleaned = re.sub(r"[\s、,，\.．;；/]+", "", (raw or "").upper())
    if cleaned and re.fullmatch(r"[A-F]{1,6}", cleaned):
        # Preserve order while deduplicating
        seen: List[str] = []
        for ch in cleaned:
            if ch not in seen:
                seen.append(ch)
        return seen
    return None


def _extract_options(body: str) -> Tuple[str, Dict[str, str]]:
    """
    Split question text into (stem, options_dict).
    Handles both multi-line options ("A.xxx\nB.xxx") and single-line options ("A.宪法 B.党章 C.准则 D.条例").
    Strictly avoids mistaking embedded paren answers like "( A )" for option "A)".
    """
    # Prefer line-start option A first ("^A." / "^A、" / "^A)"), then fallback to inline "A."/"A、" outside parens
    m_a = re.search(r"(?m)^\s*A\s*[\.、\)）]\s*", body)
    if not m_a:
        m_a = re.search(r"(?<![\(（A-Fa-f])A\s*[\.、]\s*(?=[^\)\s])", body)
    if not m_a:
        return body.strip(), {}

    stem = body[: m_a.start()].strip()
    opt_block = body[m_a.start() :].strip()
    # Normalize inline line breaks inside opt_block
    opt_block_flat = re.sub(r"\s*\n\s*", " ", opt_block)

    # Find all option labels A..F in ascending order
    matches = list(re.finditer(r"(?:^|(?<=[\s;；。\.，,）\)])|(?<=[\u4e00-\u9fff]))([A-F])\s*[\.、\)）]\s*", opt_block_flat))
    if not matches:
        return body.strip(), {}

    # Filter matches to monotonically increasing letters starting with A
    ordered: List[re.Match] = []
    expected_ord = ord("A")
    for m in matches:
        letter = m.group(1)
        if ord(letter) == expected_ord:
            ordered.append(m)
            expected_ord += 1
        elif ord(letter) == expected_ord + 1 and ordered:
            ordered.append(m)
            expected_ord = ord(letter) + 1

    if len(ordered) < 2:
        return body.strip(), {}

    opts: Dict[str, str] = {}
    for idx, m in enumerate(ordered):
        letter = m.group(1)
        start = m.end()
        end = ordered[idx + 1].start() if idx + 1 < len(ordered) else len(opt_block_flat)
        val = opt_block_flat[start:end].strip().rstrip(";；")
        if val:
            opts[letter] = val
    return stem, opts


def _parse_single_question_block(
    block: str,
    default_course: str,
    chapter: str,
    qtype: str,
) -> Optional[Dict[str, str]]:
    raw = block.strip()
    if len(raw) < 6:
        return None

    # Strip leading question number: "1." / "12、" / "第3题:" / "11 "
    raw = re.sub(r"^(?:第\s*\d{1,4}\s*题\s*[:：\.]?|Q\d{1,4}\s*[:：\.]|\d{1,4}\s*[\.、\)）]\s*|\d{1,4}\s+(?=[\u4e00-\u9fff“\"《\(]))", "", raw).strip()
    if len(raw) < 5:
        return None

    explicit_ans = ""
    explicit_exp = ""

    # 1. Extract explicit 解析 first (so it doesn't get swallowed into answer)
    m_exp = re.search(r"(?:^|\n)\s*(?:答案解析|考点解析|详解|解析)\s*[:：]\s*([\s\S]+)$", raw)
    if m_exp:
        explicit_exp = re.sub(r"\s+", " ", m_exp.group(1)).strip()
        raw = raw[: m_exp.start()].strip()

    # 2. Extract explicit 答案
    m_ans = re.search(r"(?:^|\n|\s)(?:参考答案|正确答案|标准答案|答案)\s*[:：]\s*([^\n]+)", raw)
    if m_ans:
        explicit_ans = m_ans.group(1).strip()
        raw = (raw[: m_ans.start()] + "\n" + raw[m_ans.end() :]).strip()

    # 3. Split stem and options
    stem, options = _extract_options(raw)
    # Collapse internal PDF wrap newlines inside stem cleanly (no extra spaces between Chinese chars)
    stem = re.sub(r"(?<=[\u4e00-\u9fff，。、；：！？“”‘’《》（）])\n(?=[\u4e00-\u9fff，。、；：！？“”‘’《》（）])", "", stem)
    stem = re.sub(r"\s+", " ", stem).strip()

    if len(stem) < 4:
        return None

    answer_letters: Optional[List[str]] = None
    final_answer = ""

    # 4. Resolve answer from explicit line
    if explicit_ans:
        tf = _normalize_tf_answer(explicit_ans)
        if tf:
            final_answer = tf
        else:
            letters = _normalize_choice_letters(explicit_ans)
            if letters:
                answer_letters = letters
            else:
                final_answer = explicit_ans

    # 5. If no explicit answer, detect embedded choice letters in stem parens: "( C )", "(A.B.C.D)", "(ABCD)"
    if not final_answer and not answer_letters and (options or qtype in ("单选题", "多选题", "选择题")):
        # Match parens containing only A-F letters & optional spaces/dots/commas/顿号
        paren_matches = list(re.finditer(r"[\(（]\s*([A-Fa-f](?:[\s、,，\.．]*[A-Fa-f])*)\s*[\)）]", stem))
        if paren_matches:
            # Usually the last filled paren holds the answer (or collect all if split)
            last_m = paren_matches[-1]
            letters = _normalize_choice_letters(last_m.group(1))
            if letters:
                answer_letters = letters
                # Blank out embedded answer inside stem so vector search matches clean questions
                stem = stem[: last_m.start()] + "（ ）" + stem[last_m.end() :]

    # 6. If still no answer, detect embedded True/False marker in stem parens: "(√)", "(×)", "(对)", "(错)"
    if not final_answer and not answer_letters:
        m_tf = re.search(r"[\(（]\s*(√|×|✔|✘|✓|✗|对|错|正确|错误|T|F)\s*[\)）]\s*([。\.？?]?)\s*$", stem)
        if m_tf:
            tf = _normalize_tf_answer(m_tf.group(1))
            if tf:
                final_answer = tf
                stem = (stem[: m_tf.start()] + m_tf.group(2)).strip()

    # Clean empty trailing parens on True/False statements for cleaner display & search
    if not options and final_answer in ("正确（√）", "错误（×）"):
        stem = re.sub(r"\s*[\(（]\s*[\)）]\s*$", "", stem).strip()

    # 7. Enrich choice letter answers with actual option text (defeats shuffled exam options!)
    if answer_letters:
        if options:
            resolved_parts = []
            for ch in answer_letters:
                if ch in options:
                    resolved_parts.append(f"{ch}. {options[ch]}")
                else:
                    resolved_parts.append(ch)
            final_answer = "；".join(resolved_parts)
        else:
            final_answer = "、".join(answer_letters)

    # 8. Build rich explanation containing metadata, all options, and original analysis
    inferred_qtype = qtype
    if not inferred_qtype:
        if options:
            inferred_qtype = "多选题" if (answer_letters and len(answer_letters) > 1) else "单选题"
        elif final_answer in ("正确（√）", "错误（×）"):
            inferred_qtype = "判断题"

    exp_lines: List[str] = []
    meta_parts = [p for p in (inferred_qtype, chapter) if p]
    if meta_parts:
        exp_lines.append("【" + " · ".join(meta_parts) + "】")
    if options:
        exp_lines.append("选项：")
        for k in sorted(options.keys()):
            exp_lines.append(f"{k}. {options[k]}")
    if explicit_exp:
        exp_lines.append(f"解析：{explicit_exp}")

    return {
        "course": default_course,
        "question": stem,
        "answer": final_answer,
        "explanation": "\n".join(exp_lines).strip(),
    }


def split_raw_document_to_items(raw_text: str, default_course: str = "导入题库") -> List[Dict[str, str]]:
    """Parse numbered Q&A blocks from plain text / Markdown / PDF / DOCX into structured items."""
    text = (raw_text or "").strip()
    if not text:
        return []

    # 1. Try JSON array first
    if text.startswith("["):
        try:
            arr = json.loads(text)
            if isinstance(arr, list):
                out = []
                for o in arr:
                    if isinstance(o, dict) and o.get("question"):
                        out.append(
                            {
                                "course": str(o.get("course") or default_course),
                                "question": normalize_text(str(o.get("question"))),
                                "answer": normalize_cjk_text(str(o.get("answer") or "")).strip(),
                                "explanation": normalize_cjk_text(str(o.get("explanation") or "")).strip(),
                            }
                        )
                if out:
                    return out
        except Exception:
            pass

    # 2. Preprocess radicals & restore glued line breaks
    clean_doc = _preprocess_exam_text(text)
    lines = clean_doc.splitlines()

    items: List[Dict[str, str]] = []
    current_chapter = ""
    current_qtype = ""
    cur_lines: List[str] = []
    last_qnum: Optional[int] = None

    def flush():
        nonlocal cur_lines
        if not cur_lines:
            return
        block = "\n".join(cur_lines).strip()
        cur_lines = []
        parsed = _parse_single_question_block(block, default_course, current_chapter, current_qtype)
        if parsed and len(parsed["question"]) >= 5:
            # Skip stray pure heading lines with no answer & no options
            if parsed["answer"] or "选项：" in parsed["explanation"] or len(parsed["question"]) >= 16:
                items.append(parsed)

    for raw_line in lines:
        s = raw_line.strip()
        if not s:
            continue
        # Skip standalone PDF page numbers like "- 12 -" or "12" or "第12页"
        if re.fullmatch(r"[-—–\s]*\d{1,3}[-—–\s]*|第\s*\d{1,3}\s*页(?:\s*/\s*共\s*\d+\s*页)?", s):
            continue

        # Check chapter heading
        if len(s) <= 45 and _CHAPTER_RE.match(s) and not re.search(r"答案\s*[:：]|[\(（]\s*[A-F√×对错]", s):
            flush()
            current_chapter = s
            last_qnum = None
            continue

        # Check question-type heading (e.g. "一、单选题", "二、多项选择题", "三、判断题")
        m_qt = _QTYPE_RE.match(s)
        if len(s) <= 30 and m_qt:
            flush()
            qt_raw = m_qt.group(1)
            if "多" in qt_raw or "不定" in qt_raw:
                current_qtype = "多选题"
            elif "单" in qt_raw:
                current_qtype = "单选题"
            elif "判" in qt_raw:
                current_qtype = "判断题"
            else:
                current_qtype = qt_raw + "题"
            last_qnum = None
            continue

        # Detect start of a new numbered question
        is_new_q = False
        m_q = re.match(r"^(?:第\s*(\d{1,3})\s*题|Q(\d{1,3})[:：\.]|(\d{1,3})\s*[\.、\)）])(.*)$", s)
        if m_q:
            num = int(m_q.group(1) or m_q.group(2) or m_q.group(3))
            rest = (m_q.group(4) or "").strip()
            # Guard against years/counts like "2025年..." or "100周年..."
            if num <= 300 and not _NOT_QNUM_FOLLOW_RE.match(rest):
                is_new_q = True
                last_qnum = num
        else:
            # Handle occasional missing dot after sequential question number (e.g. "11 人生态度回答人为什么活着。")
            m_nodot = re.match(r"^(\d{1,3})\s+([\u4e00-\u9fff“\"《\(].+)$", s)
            if m_nodot:
                num = int(m_nodot.group(1))
                rest = m_nodot.group(2).strip()
                if (
                    last_qnum is not None
                    and num == last_qnum + 1
                    and not _NOT_QNUM_FOLLOW_RE.match(rest)
                ):
                    is_new_q = True
                    last_qnum = num

        if is_new_q:
            flush()
            cur_lines.append(s)
        else:
            cur_lines.append(s)

    flush()
    return items
