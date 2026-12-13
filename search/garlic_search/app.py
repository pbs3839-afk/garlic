"""Garlic 검색 서버. 스프링 서버만 부른다(Compose 안에서만 닿고 밖으로 열지 않는다).

POST /v1/rank  질문과 글 묶음을 받아 맞는 순서의 번호를 돌려준다. 글은 저장하지 않는다(임베딩 기억만 메모리에 둔다).
GET  /healthz  떠 있는지와 쓰는 방식(engine).

환경 변수
- GARLIC_SEARCH_EMBED: on이면 임베딩(뜻 점수)을 쓴다. 기본 on. 모델을 못 읽으면 낱말 점수로만 돈다.
- GARLIC_SEARCH_MODEL: 임베딩 모델 이름. 기본 paraphrase-multilingual-MiniLM-L12-v2.
- GARLIC_SEARCH_KIWI: off면 형태소 분석기 대신 띄어쓰기와 조사 떼기로 자른다. 기본 on.
"""

from __future__ import annotations

import os

from fastapi import FastAPI
from pydantic import BaseModel, Field

from .embed import DEFAULT_MODEL, make_embedder
from .rank import PURPOSES, Doc, Ranker
from .text import make_tokenizer

# 한 번에 받는 양의 한도. 스프링은 이보다 적게 보낸다(ItemSearch.CANDIDATES_MAX 등).
QUERY_MAX = 4_000
TEXT_MAX = 6_000
DOCS_MAX = 1_000
LIMIT_MAX = 100


class DocIn(BaseModel):
    id: str = Field(min_length=1, max_length=200)
    text: str = Field(max_length=TEXT_MAX)


class RankRequest(BaseModel):
    purpose: str = Field(pattern="^(" + "|".join(PURPOSES) + ")$")
    query: str = Field(min_length=1, max_length=QUERY_MAX)
    documents: list[DocIn] = Field(max_length=DOCS_MAX)
    limit: int = Field(default=10, ge=1, le=LIMIT_MAX)


class Ranked(BaseModel):
    id: str
    score: float


class RankResponse(BaseModel):
    engine: str
    results: list[Ranked]


def _on(name: str, default: str = "on") -> bool:
    return os.environ.get(name, default).strip().lower() not in ("off", "false", "0", "no")


def create_app(ranker: Ranker | None = None) -> FastAPI:
    if ranker is None:
        ranker = Ranker(make_tokenizer(_on("GARLIC_SEARCH_KIWI")),
                        make_embedder(_on("GARLIC_SEARCH_EMBED"), os.environ.get("GARLIC_SEARCH_MODEL", DEFAULT_MODEL)))
    app = FastAPI(title="garlic-search", docs_url=None, redoc_url=None, openapi_url=None)

    @app.get("/healthz")
    def health() -> dict:
        return {"ok": True, "engine": ranker.engine}

    @app.post("/v1/rank", response_model=RankResponse)
    def rank(request: RankRequest) -> RankResponse:
        docs = [Doc(d.id, d.text) for d in request.documents]
        scored = ranker.rank(request.purpose, request.query, docs, request.limit)
        return RankResponse(engine=ranker.engine, results=[Ranked(id=s.id, score=s.score) for s in scored])

    return app
