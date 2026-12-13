"""python -m garlic_search 로 띄운다. 주소와 포트는 GARLIC_SEARCH_HOST, GARLIC_SEARCH_PORT(기본 0.0.0.0:8090)."""

import os

import uvicorn

from .app import create_app

if __name__ == "__main__":
    uvicorn.run(create_app(), host=os.environ.get("GARLIC_SEARCH_HOST", "0.0.0.0"),
                port=int(os.environ.get("GARLIC_SEARCH_PORT", "8090")), log_level="info")
