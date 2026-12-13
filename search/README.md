# Garlic 검색 서버

스프링 서버가 부르는 작은 파이썬 서버다. 질문과 글 묶음을 받아 맞는 순서로 세워 돌려준다. 글은 저장하지 않는다.

- 한국어 형태소 분석(kiwipiepy)으로 낱말을 자른다. "배포는"과 "배포를"이 둘 다 "배포"가 된다.
- 임베딩(fastembed, 다국어 MiniLM)을 켜면 낱말이 겹치지 않아도 뜻이 가까운 글을 찾는다. 끄면 낱말 점수(BM25)로만 돈다.
- 로컬 LLM은 `garlic_search/rank.py`의 `Reranker`로 붙인다. 낱말·뜻 점수로 고른 앞쪽 후보만 다시 세우게 한다. 지금은 구현이 없다.

스프링 서버는 `GARLIC_SEARCH_URL`이 비어 있으면 이 서버를 부르지 않는다. 적어도 이 서버가 꺼져 있거나 느리면 지금까지의 검색으로 돌아간다.

## API

`POST /v1/rank`

```json
{"purpose": "search", "query": "배포 규칙", "limit": 8,
 "documents": [{"id": "12", "text": "배포를 금요일에 하지 않는다\n..."}]}
```

`purpose`는 셋 가운데 하나다.

- `search`: `search_items`. 낱말이 하나라도 겹치거나 뜻이 꽤 가까운 글만 돌려준다.
- `similar`: `add_item` 뒤에 띄우는 비슷한 유효 항목. 질문 낱말의 절반 이상이 겹치거나 뜻이 아주 가까워야 한다.
- `skills`: `find_skills` 후보 순서. 버리지 않고 모두 세운다.

답: `{"engine": "kiwi+bm25", "results": [{"id": "12", "score": 0.81}]}`. 점수 높은 것부터다.

`GET /healthz`: `{"ok": true, "engine": "..."}`.

## 로컬에서 돌리기

```sh
cd search
python3 -m venv .venv && . .venv/bin/activate
pip install -r requirements-dev.txt          # 임베딩까지 쓰려면 -r requirements-embed.txt 도
python -m pytest -q
GARLIC_SEARCH_EMBED=off python -m garlic_search   # 0.0.0.0:8090
```

스프링 서버는 `GARLIC_SEARCH_URL=http://localhost:8090`으로 띄운다.

## 환경 변수

| 이름 | 기본 | 뜻 |
| --- | --- | --- |
| `GARLIC_SEARCH_EMBED` | `on` | 임베딩을 쓴다. 모델을 못 읽으면 경고를 남기고 낱말 점수로만 돈다. Compose에서는 기본 `off`다. |
| `GARLIC_SEARCH_MODEL` | `sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2` | 임베딩 모델 |
| `GARLIC_SEARCH_KIWI` | `on` | `off`면 띄어쓰기와 조사 떼기로 자른다. |
| `GARLIC_SEARCH_HOST`, `GARLIC_SEARCH_PORT` | `0.0.0.0`, `8090` | 듣는 주소 |

## 메모리

형태소 분석기만 쓰면 500MB 안팎(이 컴퓨터에서 잰 최대치), 임베딩을 켜면 모델 때문에 1GB 안팎까지 쓴다(추정, 배포 서버에서 재지 않았다). 서버 메모리가 2GB면 임베딩은 끈 채로 시작한다.

## 기준 값

`rank.py`의 `SEARCH_MIN_MEANING`, `SIMILAR_MIN_COVERAGE`, `SIMILAR_MIN_MEANING`은 처음 정한 값이다. 실제 항목으로 시험해 보고 고친다.
