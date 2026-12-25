import { useEffect, useRef } from 'react';

/**
 * P1-15: Tự động đồng bộ dữ liệu khi người dùng quay lại tab / cửa sổ trình duyệt
 * (Refetch-on-Focus với throttle mặc định 2.5s để không spam máy chủ).
 */
export function useRefetchOnFocus(callback: () => void, throttleMs = 2500, enabled = true) {
  const callbackRef = useRef(callback);
  const lastRunRef = useRef<number>(0);

  useEffect(() => {
    callbackRef.current = callback;
  }, [callback]);

  useEffect(() => {
    if (!enabled) return;

    const trigger = () => {
      if (document.visibilityState === 'hidden') return;
      const now = Date.now();
      if (now - lastRunRef.current < throttleMs) return;
      lastRunRef.current = now;
      callbackRef.current();
    };

    window.addEventListener('focus', trigger);
    document.addEventListener('visibilitychange', trigger);
    return () => {
      window.removeEventListener('focus', trigger);
      document.removeEventListener('visibilitychange', trigger);
    };
  }, [throttleMs, enabled]);
}
