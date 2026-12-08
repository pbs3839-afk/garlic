/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** `mock`이면 가짜 API를 쓴다. */
  readonly VITE_API?: string;
  /** 서비스 화면 주소의 앞머리. 미리보기 빌드에서만 '/preview'다. */
  readonly VITE_ROUTE_BASE?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
