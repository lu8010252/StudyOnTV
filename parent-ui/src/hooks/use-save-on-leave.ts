import { useEffect, useRef } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { getHost, hasSession } from '../api';

/**
 * 自动保存都有不到一秒的停顿，这段时间里切走页面会丢掉刚改的内容；卸载时把没保存的改动立刻交出去。
 * 没有待保存的改动时传 false。已退出登录或换了设备就不再写；按孩子保存的内容传 child，换了孩子也不写。
 */
export function useSaveOnLeave(save: (() => void) | false, child?: { sessionId: number; id: string }) {
  const client = useQueryClient();
  const host = useRef(getHost());
  const latest = useRef({ save, child });
  latest.current = { save, child };
  useEffect(
    () => () => {
      const { save, child } = latest.current;
      if (!save || !hasSession() || getHost() !== host.current) return;
      if (child) {
        const state = client.getQueryData<any>(['state', child.sessionId]);
        if ((state?.activeChild ?? state?.child?.id ?? '') !== child.id) return;
      }
      save();
    },
    [client],
  );
}
