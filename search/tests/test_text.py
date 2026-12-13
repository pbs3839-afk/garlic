import pytest

from garlic_search.text import KiwiTokenizer, SimpleTokenizer


def test_simple_tokenizer_drops_josa():
    tokens = SimpleTokenizer().tokens("배포는 금요일에 하지 않는다. API를 JSON으로 준다")
    assert "배포" in tokens
    assert "금요일" in tokens
    assert "api" in tokens
    assert "json" in tokens


def test_simple_tokenizer_same_stem_for_different_josa():
    simple = SimpleTokenizer()
    assert simple.tokens("배포는")[0] == simple.tokens("배포를")[0] == "배포"


def test_kiwi_tokenizer_keeps_meaning_words_only():
    pytest.importorskip("kiwipiepy")
    tokens = KiwiTokenizer().tokens("배포는 금요일에 하지 않는다")
    assert tokens == ["배포", "금요일"]


def test_kiwi_tokenizer_keeps_english_lowercase():
    pytest.importorskip("kiwipiepy")
    tokens = KiwiTokenizer().tokens("Spring Boot 테스트를 돌린다")
    assert tokens[:3] == ["spring", "boot", "테스트"]
