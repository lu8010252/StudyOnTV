import { useCallback, useEffect, useState } from 'react';
import { parseAppRoute, progressPath, type AppRoute, type PageId, type ProgressTab } from '../app-route';

/** 基于 Hash 的路由，手机返回键可用；seq 每次导航递增，重复点同一入口也能再次响应。 */
export function useAppRoute() {
  const [route, setRoute] = useState<AppRoute & { seq: number }>(() => ({ ...parseAppRoute(location.hash), seq: 1 }));
  useEffect(() => {
    const onHashChange = () => {
      const next = parseAppRoute(location.hash);
      setRoute(prev => ({ ...next, seq: prev.seq + 1 }));
      if (!next.anchor) window.scrollTo({ top: 0 });
    };
    window.addEventListener('hashchange', onHashChange);
    return () => window.removeEventListener('hashchange', onHashChange);
  }, []);
  const navigate = useCallback((path: string) => {
    if (location.hash === `#${path}`) setRoute(prev => ({ ...parseAppRoute(location.hash), seq: prev.seq + 1 }));
    else location.hash = path;
  }, []);
  const go = useCallback(
    (page: PageId, sub?: string | null, anchor?: string) =>
      navigate(`/${page}${sub ? `/${sub}` : ''}${anchor ? `#${anchor}` : ''}`),
    [navigate],
  );
  const goProgress = useCallback((tab: ProgressTab) => navigate(progressPath(tab)), [navigate]);
  const clearAnchor = useCallback(() => {
    setRoute(prev => (prev.anchor ? { ...prev, anchor: undefined } : prev));
  }, []);
  return { ...route, go, goProgress, clearAnchor };
}
