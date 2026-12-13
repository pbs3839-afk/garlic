"""글을 뜻 벡터로 바꾼다(임베딩). 켜져 있을 때만 쓴다.

fastembed(ONNX, torch 없이 돈다)와 다국어 모델을 쓴다. 모델이 없거나 받지 못하면 None을 돌려주고, 그때는 낱말 점수만 쓴다.
같은 글을 다시 바꾸지 않도록 글의 해시로 벡터를 기억한다.
"""

from __future__ import annotations

import hashlib
import logging
import math
import threading
from collections import OrderedDict
from typing import Protocol, Sequence

log = logging.getLogger(__name__)

DEFAULT_MODEL = "sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2"


class Embedder(Protocol):
    name: str

    def vectors(self, texts: Sequence[str]) -> list[list[float]]: ...


def cosine(a: Sequence[float], b: Sequence[float]) -> float:
    dot = sum(x * y for x, y in zip(a, b))
    na = math.sqrt(sum(x * x for x in a))
    nb = math.sqrt(sum(y * y for y in b))
    if na == 0 or nb == 0:
        return 0.0
    return dot / (na * nb)


class CachedEmbedder:
    """다른 임베더 앞에 붙는 기억. 가장 오래 안 쓴 것부터 버린다."""

    def __init__(self, inner: Embedder, size: int = 5000) -> None:
        self.inner = inner
        self.name = inner.name
        self._size = size
        self._saved: OrderedDict[str, list[float]] = OrderedDict()
        self._lock = threading.Lock()

    def vectors(self, texts: Sequence[str]) -> list[list[float]]:
        keys = [hashlib.sha1(t.encode("utf-8")).hexdigest() for t in texts]
        found: dict[str, list[float]] = {}
        missing: dict[str, str] = {}
        with self._lock:
            for key, text in zip(keys, texts):
                if key in self._saved:
                    self._saved.move_to_end(key)
                    found[key] = self._saved[key]
                else:
                    missing[key] = text
        if missing:
            made = self.inner.vectors(list(missing.values()))
            with self._lock:
                for key, vector in zip(missing.keys(), made):
                    found[key] = vector
                    self._saved[key] = vector
                while len(self._saved) > self._size:
                    self._saved.popitem(last=False)
        return [found[key] for key in keys]


class FastEmbedder:
    def __init__(self, model: str) -> None:
        from fastembed import TextEmbedding  # 깔려 있지 않으면 ImportError.

        self.name = model
        self._model = TextEmbedding(model)
        self._lock = threading.Lock()

    def vectors(self, texts: Sequence[str]) -> list[list[float]]:
        with self._lock:
            return [list(map(float, v)) for v in self._model.embed(list(texts))]


def make_embedder(enabled: bool, model: str = DEFAULT_MODEL) -> Embedder | None:
    if not enabled:
        return None
    try:
        return CachedEmbedder(FastEmbedder(model))
    except Exception as error:  # 모델을 받지 못했거나 fastembed가 없다. 낱말 점수로만 돈다.
        log.warning("임베딩을 쓰지 않는다: %s", error)
        return None
