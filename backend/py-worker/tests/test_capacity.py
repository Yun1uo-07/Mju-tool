"""Run with python -m pytest from py-worker. No external services needed."""
import asyncio
import threading
from concurrent.futures import ThreadPoolExecutor
from unittest.mock import Mock

import httpx
import pytest
from fastapi.testclient import TestClient

import main


@pytest.fixture
def api(monkeypatch):
    # No lifespan: the tests cannot reach the actual database or AI service.
    monkeypatch.setattr(main, "DB_READY", True)
    monkeypatch.setattr(main, "_stats_cache", {})
    monkeypatch.setattr(main, "_stats_until", 0)
    monkeypatch.setattr(main, "get_bank_stats", Mock(return_value={"total_questions": 618}))
    return TestClient(main.app)


def test_health_and_stats(api, monkeypatch):
    for _ in range(5):
        assert api.get("/internal/health").status_code == 200
    main.get_bank_stats.assert_not_called()
    with ThreadPoolExecutor(max_workers=10) as pool:
        result = list(pool.map(lambda _: main.rag_stats(), range(1000)))
    assert all(item["total_questions"] == 618 for item in result)
    main.get_bank_stats.assert_called_once()
    assert api.get("/internal/health").json()["qa_total"] == 618
    monkeypatch.setattr(main, "DB_READY", False)
    monkeypatch.setattr(main, "init_db_and_seed", Mock())
    assert api.get("/internal/health").json()["pgvector_ready"] is False
    main.init_db_and_seed.assert_not_called()
    assert api.post("/internal/rag/ask", json={"question": "sample"}).status_code == 503


def test_import_guards(api, monkeypatch):
    upsert = Mock(return_value=1)
    monkeypatch.setattr(main, "bulk_upsert_questions", upsert)
    url = "/internal/rag/ingest-file"
    for size in [500001, 8 * 1024 * 1024 + 1]:
        assert api.post(url, files={"file": ("test.txt", b"x" * size)}).status_code == 413
    monkeypatch.setattr(main, "PdfReader", lambda _: Mock(pages=[None] * 151))
    assert api.post(url, files={"file": ("test.pdf", b"pdf")}).status_code == 413
    upsert.assert_not_called()
    out = api.post("/internal/rag/ingest", json={"items": [{"question": "sample"}]})
    assert out.json()["ingested"] == 1
    upsert.assert_called_once()


def test_search_leaves_event_loop(api, monkeypatch):
    def search(*args, **kwargs):
        assert threading.get_ident() != event_loop_thread
        return [{"id": 1, "course": "test", "similarity": .9, "answer": "OK", "explanation": "e"}]

    monkeypatch.setattr(main, "search_similar", search)
    monkeypatch.setattr(main, "bump_hit", Mock())
    event_loop_thread = threading.get_ident()
    result = asyncio.run(main.rag_ask(main.RagAskRequest(question="test")))
    assert result["answer"] == "OK"
    main.bump_hit.assert_called_once_with(1)


def test_optional_ai_timeout(api, monkeypatch):
    class Timeout:
        async def post(self, *args, **kwargs):
            raise httpx.ReadTimeout("timeout")

    monkeypatch.setenv("AI_API_KEY", "test")
    monkeypatch.setattr(main, "_ai_client", Timeout())
    monkeypatch.setattr(main, "search_similar", lambda *args, **kwargs: [])
    result = api.post("/internal/rag/ask", json={"question": "test"})
    assert result.json()["hit_mode"] == "pgvector_reference_only"


def test_import_lock_after_gateway_timeout(api):
    with main._import_lock:
        r = api.post("/internal/rag/ingest", json={"items": []})
        assert r.status_code == 503
