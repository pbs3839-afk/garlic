import { createContext, useContext } from 'react';
import type { Account, ServiceApi } from './api';

/** 모든 화면이 같이 쓰는 값. ServiceApp이 한 번 만들어 내려 준다. */
interface ServiceContextValue {
  api: ServiceApi;
  /** 로그인하지 않았으면 null. 처음 받는 동안은 undefined. */
  account: Account | null | undefined;
  /** 공간이나 프로젝트를 만들거나 바꾼 뒤 부른다. */
  refreshAccount: () => Promise<Account | null>;
  setAccount: (account: Account | null) => void;
  /** 가짜 화면에서 "정할 것" 표시를 보일지. */
  notes: boolean;
}

export const ServiceContext = createContext<ServiceContextValue | null>(null);

export function useService(): ServiceContextValue {
  const value = useContext(ServiceContext);
  if (!value) throw new Error('ServiceContext가 없다');
  return value;
}
