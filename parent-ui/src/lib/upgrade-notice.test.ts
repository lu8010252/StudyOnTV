import assert from 'node:assert/strict';
import { consumeUpgradeNotice } from './upgrade-notice.ts';

function memoryStorage(initial: Record<string, string> = {}): Storage {
  const map = new Map<string, string>(Object.entries(initial));
  return {
    get length() {
      return map.size;
    },
    clear() {
      map.clear();
    },
    getItem(k: string) {
      return map.has(k) ? map.get(k)! : null;
    },
    key(i: number) {
      return Array.from(map.keys())[i] ?? null;
    },
    removeItem(k: string) {
      map.delete(k);
    },
    setItem(k: string, v: string) {
      map.set(k, v);
    },
  };
}

// 1. 全新设备首次打开不误弹提示
const fresh = memoryStorage();
assert.equal(
  consumeUpgradeNotice('192.168.1.10:8099', { versionCode: 82, runtimeCode: 10, runtimeSource: 'hot' }, fresh),
  false,
);
// 同版本重复刷新不弹
assert.equal(
  consumeUpgradeNotice('192.168.1.10:8099', { versionCode: 82, runtimeCode: 10, runtimeSource: 'hot' }, fresh),
  false,
);
// 2. 热更内核递增：只弹一次
assert.equal(
  consumeUpgradeNotice('192.168.1.10:8099', { versionCode: 82, runtimeCode: 11, runtimeSource: 'hot' }, fresh),
  true,
);
assert.equal(
  consumeUpgradeNotice('192.168.1.10:8099', { versionCode: 82, runtimeCode: 11, runtimeSource: 'hot' }, fresh),
  false,
);
// 3. 回滚不弹，再次升级才弹
assert.equal(
  consumeUpgradeNotice('192.168.1.10:8099', { versionCode: 82, runtimeCode: 10, runtimeSource: 'builtin' }, fresh),
  false,
);
assert.equal(
  consumeUpgradeNotice('192.168.1.10:8099', { versionCode: 83, runtimeCode: 10, runtimeSource: 'builtin' }, fresh),
  true,
);
// 4. 缺少 seenVersion 基线（全新来源 / 远程随机本地端口 / 仅存在视图偏好）不误弹，后续真正升级才弹一次
const returning = memoryStorage({ 'studyontv.view.tvRemote.tab': '"pad"' });
assert.equal(
  consumeUpgradeNotice('127.0.0.1:43210', { versionCode: 83, runtimeCode: 15, runtimeSource: 'hot' }, returning),
  false,
);
assert.equal(
  consumeUpgradeNotice('127.0.0.1:43210', { versionCode: 83, runtimeCode: 16, runtimeSource: 'hot' }, returning),
  true,
);
assert.equal(
  consumeUpgradeNotice('127.0.0.1:43210', { versionCode: 83, runtimeCode: 16, runtimeSource: 'hot' }, returning),
  false,
);

console.log('upgrade-notice tests passed');
