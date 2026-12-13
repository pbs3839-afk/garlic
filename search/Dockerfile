# Garlic 검색 서버. deploy/compose.yaml의 search 묶음(--profile search)으로만 뜬다.
FROM python:3.13-slim
RUN useradd --system --no-create-home garlic
WORKDIR /app
COPY requirements.txt requirements-embed.txt ./
RUN pip install --no-cache-dir -r requirements.txt -r requirements-embed.txt
# 임베딩 모델을 이미지에 미리 받아 둔다. 서버가 뜰 때 밖에서 받지 않는다. 쓸지는 GARLIC_SEARCH_EMBED가 정한다.
ENV FASTEMBED_CACHE_PATH=/models
ARG GARLIC_SEARCH_MODEL=sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2
ENV GARLIC_SEARCH_MODEL=${GARLIC_SEARCH_MODEL}
RUN python -c "import os; from fastembed import TextEmbedding; TextEmbedding(os.environ['GARLIC_SEARCH_MODEL'])" \
	&& chmod -R a+rX /models
COPY garlic_search ./garlic_search
USER garlic
EXPOSE 8090
CMD ["python", "-m", "garlic_search"]
