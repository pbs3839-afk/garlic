"""글을 찾기용 낱말로 자른다.

kiwipiepy(한국어 형태소 분석기)가 있으면 그것으로 자르고, 없으면 띄어쓰기로 자른 뒤 흔한 조사만 떼어 낸다.
"배포는"과 "배포를"이 둘 다 "배포"가 되게 하는 것이 목적이다.
"""

from __future__ import annotations

import re
import threading
from typing import Protocol

# 뜻을 거의 싣지 않는 동사·형용사 줄기. 찾기에서 빼야 "하다"만 같은 항목이 걸리지 않는다.
LIGHT_STEMS = frozenset({"하", "되", "있", "없", "않", "이", "말", "같", "주", "보", "받", "드리"})

# 낱말로 쓰는 품사. 일반·고유 명사, 동사, 형용사, 어근, 외국어, 한자, 숫자.
KEEP_TAGS = ("NNG", "NNP", "VV", "VA", "XR", "SL", "SH", "SN")

# 형태소 분석기가 없을 때 낱말 끝에서 떼어 내는 조사. 긴 것부터 본다.
JOSA = sorted(
    {
        "에서는", "에게서", "으로는", "이라도", "까지는", "부터는", "에서", "에게", "한테", "으로", "이랑", "까지",
        "부터", "보다", "처럼", "마다", "이나", "은", "는", "이", "가", "을", "를", "에", "로", "와", "과", "도",
        "만", "의", "나", "랑", "께",
    },
    key=len,
    reverse=True,
)

WORD = re.compile(r"[\w#+.-]+", re.UNICODE)
HANGUL_END = re.compile(r"[가-힣]$")


class Tokenizer(Protocol):
    name: str

    def tokens(self, text: str) -> list[str]: ...


class SimpleTokenizer:
    """형태소 분석기 없이 도는 자르개. 띄어 쓴 낱말에서 끝의 조사만 뗀다."""

    name = "simple"

    def tokens(self, text: str) -> list[str]:
        found = []
        for raw in WORD.findall(text.lower()):
            word = raw.strip(".-")
            if not word:
                continue
            if HANGUL_END.search(word):
                for josa in JOSA:
                    if word.endswith(josa) and len(word) > len(josa):
                        word = word[: -len(josa)]
                        break
            if len(word) >= 2 or word.isdigit():
                found.append(word)
        return found


class KiwiTokenizer:
    """kiwipiepy로 자른다. 한 프로세스에 하나만 만들고, 여러 요청이 같이 쓰지 않게 잠근다."""

    name = "kiwi"

    def __init__(self) -> None:
        from kiwipiepy import Kiwi  # 깔려 있지 않으면 여기서 ImportError가 난다.

        self._kiwi = Kiwi()
        self._lock = threading.Lock()

    def tokens(self, text: str) -> list[str]:
        with self._lock:
            parts = self._kiwi.tokenize(text)
        found = []
        for part in parts:
            if not part.tag.startswith(KEEP_TAGS):
                continue
            form = part.form.lower()
            if part.tag in ("VV", "VA") and form in LIGHT_STEMS:
                continue
            if part.tag == "SL" and len(form) < 2:
                continue
            found.append(form)
        return found


def make_tokenizer(prefer_kiwi: bool = True) -> Tokenizer:
    if prefer_kiwi:
        try:
            return KiwiTokenizer()
        except ImportError:
            pass
    return SimpleTokenizer()
