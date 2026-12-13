"""질문과 글 묶음을 받아 맞는 순서로 세운다.

점수는 두 가지를 섞는다.
- 낱말: 질문의 낱말(형태소)이 글에 얼마나 들었는지(coverage)와 BM25.
- 뜻: 임베딩이 켜져 있으면 질문과 글의 코사인 유사도.

로컬 LLM을 붙일 때는 Reranker를 하나 만들어 Ranker에 넘긴다. 낱말·뜻 점수로 고른 앞쪽 몇 개만 다시 세우게 하면 된다.
"""

from __future__ import annotations

import math
from collections import Counter
from dataclasses import dataclass
from typing import Protocol, Sequence

from .embed import Embedder, cosine
from .text import Tokenizer

# 어디에 쓰는 순서인지. 쓰임마다 "맞는다"고 볼 기준이 다르다.
SEARCH = "search"  # search_items. 낱말이 하나라도 겹치거나 뜻이 꽤 가까우면 돌려준다.
SIMILAR = "similar"  # 새 항목과 겹치는 유효 항목. 엉뚱한 것을 띄우지 않게 기준을 높게 둔다.
SKILLS = "skills"  # 스킬 후보 순서. 버리지 않고 모두 세운다.
PURPOSES = (SEARCH, SIMILAR, SKILLS)

# 기준 값은 처음 정한 값이다. 실제 항목으로 시험해 보고 고친다.
SEARCH_MIN_MEANING = 0.55
SIMILAR_MIN_COVERAGE = 0.5
SIMILAR_MIN_MEANING = 0.75

BM25_K1 = 1.2
BM25_B = 0.75


@dataclass(frozen=True)
class Doc:
    id: str
    text: str


@dataclass(frozen=True)
class Scored:
    id: str
    score: float
    coverage: float
    meaning: float | None


class Reranker(Protocol):
    """앞쪽 후보를 다시 세운다. 로컬 LLM이 들어갈 자리다. 지금은 구현이 없다."""

    name: str

    def rerank(self, query: str, docs: Sequence[Doc], scored: list[Scored]) -> list[Scored]: ...


class Ranker:
    def __init__(self, tokenizer: Tokenizer, embedder: Embedder | None = None,
                 reranker: Reranker | None = None) -> None:
        self.tokenizer = tokenizer
        self.embedder = embedder
        self.reranker = reranker

    @property
    def engine(self) -> str:
        parts = [self.tokenizer.name, "bm25"]
        if self.embedder is not None:
            parts.append("embedding")
        if self.reranker is not None:
            parts.append(self.reranker.name)
        return "+".join(parts)

    def rank(self, purpose: str, query: str, docs: Sequence[Doc], limit: int) -> list[Scored]:
        if purpose not in PURPOSES:
            raise ValueError(f"purpose는 {', '.join(PURPOSES)} 가운데 하나다")
        if not docs:
            return []
        query_tokens = self.tokenizer.tokens(query)
        doc_tokens = [self.tokenizer.tokens(doc.text) for doc in docs]
        coverage = [_coverage(query_tokens, tokens) for tokens in doc_tokens]
        bm25 = _bm25(query_tokens, doc_tokens)
        top = max(bm25) if bm25 and max(bm25) > 0 else 1.0
        meaning: list[float | None] = [None] * len(docs)
        if self.embedder is not None:
            vectors = self.embedder.vectors([query] + [doc.text for doc in docs])
            meaning = [cosine(vectors[0], v) for v in vectors[1:]]

        scored = []
        for i, doc in enumerate(docs):
            lexical = 0.7 * coverage[i] + 0.3 * (bm25[i] / top)
            m = meaning[i]
            score = lexical if m is None else 0.4 * lexical + 0.6 * max(m, 0.0)
            if _keeps(purpose, coverage[i], m):
                scored.append(Scored(doc.id, round(score, 4), round(coverage[i], 4),
                                     None if m is None else round(m, 4)))
        # 같은 점수면 받은 순서(스프링이 보낸 최근 순서)를 지킨다. sorted는 안정 정렬이다.
        scored = sorted(scored, key=lambda s: s.score, reverse=True)
        if self.reranker is not None:
            scored = self.reranker.rerank(query, docs, scored)
        return scored[:limit]


def _keeps(purpose: str, coverage: float, meaning: float | None) -> bool:
    if purpose == SKILLS:
        return True
    if purpose == SEARCH:
        return coverage > 0 or (meaning is not None and meaning >= SEARCH_MIN_MEANING)
    # SIMILAR
    return coverage >= SIMILAR_MIN_COVERAGE or (meaning is not None and meaning >= SIMILAR_MIN_MEANING)


def _coverage(query: list[str], doc: list[str]) -> float:
    wanted = set(query)
    if not wanted:
        return 0.0
    return len(wanted & set(doc)) / len(wanted)


def _bm25(query: list[str], docs: list[list[str]]) -> list[float]:
    n = len(docs)
    lengths = [len(d) for d in docs]
    average = (sum(lengths) / n) if n and sum(lengths) else 1.0
    frequency = Counter()
    for doc in docs:
        frequency.update(set(doc))
    scores = []
    for doc, length in zip(docs, lengths):
        counts = Counter(doc)
        total = 0.0
        for word in set(query):
            tf = counts.get(word, 0)
            if tf == 0:
                continue
            idf = math.log(1 + (n - frequency[word] + 0.5) / (frequency[word] + 0.5))
            total += idf * tf * (BM25_K1 + 1) / (tf + BM25_K1 * (1 - BM25_B + BM25_B * length / average))
        scores.append(total)
    return scores
