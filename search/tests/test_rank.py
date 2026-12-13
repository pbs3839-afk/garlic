import pytest

from garlic_search.rank import Doc, Ranker
from garlic_search.text import SimpleTokenizer, make_tokenizer


class FakeEmbedder:
    """글자마다 정한 벡터. 뜻 점수가 섞이는지만 본다."""

    name = "fake"

    def __init__(self, table):
        self.table = table

    def vectors(self, texts):
        return [self.table.get(t, [0.0, 0.0, 1.0]) for t in texts]


DOCS = [
    Doc("1", "점심 메뉴는 금요일에 정한다"),
    Doc("2", "배포를 금요일에 하지 않는다"),
    Doc("3", "API 응답은 JSON으로 준다"),
]


@pytest.mark.parametrize("tokenizer", [SimpleTokenizer(), make_tokenizer()])
def test_search_finds_word_with_other_josa(tokenizer):
    found = Ranker(tokenizer).rank("search", "배포는", DOCS, 10)
    assert [s.id for s in found] == ["2"]


def test_search_orders_by_more_words_first():
    found = Ranker(make_tokenizer()).rank("search", "금요일 배포", DOCS, 10)
    assert [s.id for s in found] == ["2", "1"]


def test_search_drops_unrelated_without_embedding():
    assert Ranker(make_tokenizer()).rank("search", "데이터베이스", DOCS, 10) == []


def test_similar_needs_half_of_the_words():
    ranker = Ranker(make_tokenizer())
    assert [s.id for s in ranker.rank("similar", "금요일 배포 금지", DOCS, 10)] == ["2"]
    assert ranker.rank("similar", "금요일 회식 장소 정하기 투표", DOCS, 10) == []


def test_skills_keeps_every_doc_and_orders_by_fit():
    skills = [Doc("a/x/SKILL.md", "pdf tools"), Doc("b/y/SKILL.md", "spring boot testing junit"),
              Doc("c/z/SKILL.md", "react hooks")]
    found = Ranker(make_tokenizer()).rank("skills", "backend java spring", skills, 10)
    assert [s.id for s in found][0] == "b/y/SKILL.md"
    assert len(found) == 3


def test_equal_scores_keep_given_order():
    docs = [Doc("9", "규칙 하나"), Doc("8", "규칙 둘")]
    assert [s.id for s in Ranker(make_tokenizer()).rank("search", "규칙", docs, 10)] == ["9", "8"]


def test_meaning_finds_doc_without_shared_words():
    embedder = FakeEmbedder({"금요일 출시 금지": [1.0, 0.0, 0.0], "배포를 금요일에 하지 않는다": [0.9, 0.1, 0.0],
                             "Friday deploys are banned": [0.95, 0.05, 0.0]})
    docs = [Doc("2", "배포를 금요일에 하지 않는다"), Doc("4", "Friday deploys are banned"), Doc("3", "API 응답은 JSON으로 준다")]
    found = Ranker(make_tokenizer(), embedder).rank("search", "금요일 출시 금지", docs, 10)
    assert [s.id for s in found] == ["2", "4"]


def test_limit_and_bad_purpose():
    ranker = Ranker(make_tokenizer())
    assert len(ranker.rank("skills", "x", DOCS, 2)) == 2
    with pytest.raises(ValueError):
        ranker.rank("other", "x", DOCS, 2)


def test_engine_name():
    assert Ranker(SimpleTokenizer()).engine == "simple+bm25"
    assert Ranker(SimpleTokenizer(), FakeEmbedder({})).engine == "simple+bm25+embedding"
