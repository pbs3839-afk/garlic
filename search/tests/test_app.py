from fastapi.testclient import TestClient

from garlic_search.app import create_app
from garlic_search.rank import Ranker
from garlic_search.text import make_tokenizer

client = TestClient(create_app(Ranker(make_tokenizer())))


def test_health():
    body = client.get("/healthz").json()
    assert body["ok"] is True
    assert "bm25" in body["engine"]


def test_rank_returns_ids_in_order():
    response = client.post("/v1/rank", json={
        "purpose": "search",
        "query": "배포는",
        "limit": 5,
        "documents": [{"id": "1", "text": "점심 메뉴"}, {"id": "2", "text": "배포를 금요일에 하지 않는다"}],
    })
    assert response.status_code == 200
    assert [r["id"] for r in response.json()["results"]] == ["2"]


def test_rank_rejects_bad_input():
    assert client.post("/v1/rank", json={"purpose": "x", "query": "q", "documents": []}).status_code == 422
    assert client.post("/v1/rank", json={"purpose": "search", "query": "", "documents": []}).status_code == 422
    too_many = [{"id": str(i), "text": "t"} for i in range(1001)]
    assert client.post("/v1/rank", json={"purpose": "search", "query": "q", "documents": too_many}).status_code == 422


def test_rank_empty_documents():
    response = client.post("/v1/rank", json={"purpose": "skills", "query": "q", "documents": []})
    assert response.json()["results"] == []
