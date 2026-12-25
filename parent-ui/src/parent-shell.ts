import { useEffect } from 'react';

/** 独立家长端 App 通过 WebView 注入的原生能力；普通浏览器里不存在。 */
export interface ParentShellBridge {
  closeConsole?: () => void;
  setNativeTopBarVisible?: (visible: boolean) => void;
  openAdbFix?: () => void;
  openAdbInstall?: () => void;
  isPinned?: () => boolean;
  togglePin?: () => boolean;
  removeDevice?: () => void;
}

export function getParentShell(): ParentShellBridge | null {
  const b = (window as unknown as { StudyOnTVParent?: ParentShellBridge }).StudyOnTVParent;
  return b && typeof b.setNativeTopBarVisible === 'function' ? b : null;
}

/** 在独立家长端 App WebView 中隐藏重复的原生顶栏，统一由本页单顶栏承载返回与操作。 */
export function useUnifiedParentTopBar() {
  const shell = getParentShell();
  useEffect(() => {
    if (!shell) return;
    try {
      shell.setNativeTopBarVisible?.(false);
    } catch {}
    return () => {
      try {
        shell.setNativeTopBarVisible?.(true);
      } catch {}
    };
  }, [shell]);
  return shell;
}
