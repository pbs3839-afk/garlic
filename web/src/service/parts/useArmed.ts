import { useEffect, useState } from 'react';

/** 창에 포커스가 있고 화면이 보인 뒤 단추를 켜기까지 기다리는 시간. */
export const ARM_DELAY_MS = 700;

/**
 * 더블클릭재킹을 막는 단추 잠금. 남의 사이트가 이 화면을 띄우자마자 그 자리를 두 번 누르게 꾀는 것을 막는다.
 * 창에 포커스가 있고 화면이 보이는 채로 ARM_DELAY_MS가 지나야 true가 된다. 포커스를 잃거나 화면이 가려지면 곧바로 false로 돌아가고,
 * 돌아오면 다시 ARM_DELAY_MS를 기다린다.
 */
export function useArmed(): boolean {
  const [armed, setArmed] = useState(false);

  useEffect(() => {
    let timer: ReturnType<typeof setTimeout> | undefined;

    function disarm() {
      clearTimeout(timer);
      timer = undefined;
      setArmed(false);
    }

    function arm() {
      disarm();
      if (document.visibilityState !== 'visible' || !document.hasFocus()) return;
      timer = setTimeout(() => setArmed(true), ARM_DELAY_MS);
    }

    function visibility() {
      if (document.visibilityState === 'visible') arm();
      else disarm();
    }

    arm();
    window.addEventListener('focus', arm);
    window.addEventListener('blur', disarm);
    document.addEventListener('visibilitychange', visibility);
    return () => {
      clearTimeout(timer);
      window.removeEventListener('focus', arm);
      window.removeEventListener('blur', disarm);
      document.removeEventListener('visibilitychange', visibility);
    };
  }, []);

  return armed;
}
