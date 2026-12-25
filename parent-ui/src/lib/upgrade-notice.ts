export interface DeviceVersionSnapshot {
  version?: string;
  versionCode?: number;
  runtimeVersion?: string;
  runtimeCode?: number;
  runtimeSource?: string;
}

type StoredVersion = {
  appCode: number;
  runtimeCode: number;
  appVer: string;
  runtimeVer: string;
};

const KEY_PREFIX = 'sotv.seenVersion.';

/**
 * 对比当前设备版本号与本浏览器上次记录的版本号：
 * 仅在已有历史记录且主包 versionCode 或热更内核 runtimeCode 严格递增时返回 true，
 * 首次记录、回滚或全新来源均静默写入基线，不误弹提示。
 */
export function consumeUpgradeNotice(
  host: string,
  device: DeviceVersionSnapshot | null | undefined,
  storage: Storage | null = typeof window !== 'undefined' ? window.localStorage : null,
): boolean {
  if (!device || !storage) return false;
  const appCode = Math.max(0, Number(device.versionCode) || 0);
  const runtimeCode = Math.max(0, Number(device.runtimeCode) || 0);
  if (appCode === 0 && runtimeCode === 0) return false;

  const key = KEY_PREFIX + (host.trim() || 'default');
  const next: StoredVersion = {
    appCode,
    runtimeCode,
    appVer: String(device.version || ''),
    runtimeVer: String(device.runtimeVersion || ''),
  };

  let prev: StoredVersion | null = null;
  try {
    const raw = storage.getItem(key);
    if (raw) {
      const parsed = JSON.parse(raw);
      if (parsed && typeof parsed === 'object') {
        prev = {
          appCode: Math.max(0, Number(parsed.appCode) || 0),
          runtimeCode: Math.max(0, Number(parsed.runtimeCode) || 0),
          appVer: String(parsed.appVer || ''),
          runtimeVer: String(parsed.runtimeVer || ''),
        };
      }
    }
  } catch {
    prev = null;
  }

  const upgraded =
    prev !== null &&
    (next.appCode > prev.appCode ||
      (next.appCode === prev.appCode && next.runtimeCode > prev.runtimeCode));

  try {
    storage.setItem(key, JSON.stringify(next));
  } catch {
    // 隐私模式写入失败时不重复弹窗
    return false;
  }
  return upgraded;
}
