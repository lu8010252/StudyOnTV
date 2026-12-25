import { useEffect, useRef, useState } from 'react';

const PREFIX = 'studyontv.view.';

/** 读取本地记住的视图偏好（筛选条件、页签等），数据缺失或异常时回落默认值。 */
export function loadViewPref<T>(
  key: string,
  fallback: T,
  validate?: (value: unknown) => value is T,
): T {
  try {
    const raw = window.localStorage.getItem(PREFIX + key);
    if (raw == null) return fallback;
    const parsed = JSON.parse(raw);
    if (validate) return validate(parsed) ? parsed : fallback;
    if (parsed !== null && typeof parsed === typeof fallback && !Array.isArray(parsed)) {
      if (typeof fallback === 'object' && fallback !== null) {
        return { ...(fallback as Record<string, unknown>), ...(parsed as Record<string, unknown>) } as T;
      }
      return parsed as T;
    }
    return fallback;
  } catch {
    return fallback;
  }
}

export function saveViewPref<T>(key: string, value: T): void {
  try {
    window.localStorage.setItem(PREFIX + key, JSON.stringify(value));
  } catch {
    // 隐私模式或存储受限时忽略持久化失败
  }
}

/** 持久化前端筛选条件与选中页签，刷新页面或切换页面后不恢复默认。 */
export function useViewPref<T>(
  key: string,
  fallback: T,
  validate?: (value: unknown) => value is T,
): [T, (next: T | ((prev: T) => T)) => void] {
  const [value, setValue] = useState<T>(() => loadViewPref(key, fallback, validate));
  const mounted = useRef(false);
  useEffect(() => {
    if (!mounted.current) {
      mounted.current = true;
      return;
    }
    saveViewPref(key, value);
  }, [key, value]);
  return [value, setValue];
}
