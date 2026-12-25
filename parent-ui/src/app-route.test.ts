import assert from 'node:assert/strict';
import { parseAppRoute, progressPath, type AppRoute } from './app-route.ts';

const expectRoute = (hash: string, expected: Partial<AppRoute>) => {
  const actual = parseAppRoute(hash);
  for (const [key, value] of Object.entries(expected)) {
    assert.equal(actual[key as keyof AppRoute], value, `${hash} 的 ${key}`);
  }
};

// 1. 当前地址
expectRoute('', { page: 'remote' });
expectRoute('#/records', { page: 'records', progressTab: 'diagnosis' });
expectRoute('#/records/usage', { page: 'records', progressTab: 'usage' });
expectRoute('#/bank', { page: 'bank' });
expectRoute('#/rules', { page: 'rules', topic: null });
expectRoute('#/rules/when', { page: 'rules', topic: 'when' });
expectRoute('#/settings', { page: 'settings', section: null });
expectRoute('#/settings/ai', { page: 'settings', section: 'ai' });

// 2. 错题与批改从题库搬到学情
expectRoute('#/wrong', { page: 'records', progressTab: 'wrong' });
expectRoute('#/bank/grading', { page: 'records', progressTab: 'grading' });
for (const tab of ['diagnosis', 'usage', 'wrong', 'grading'] as const) {
  expectRoute(`#${progressPath(tab)}`, { page: 'records', progressTab: tab });
}

// 3. 旧设置地址
expectRoute('#/devices', { page: 'settings', section: 'security', anchor: 'setting-sync' });
expectRoute('#/settings/keepalive', { page: 'settings', section: 'device', anchor: 'setting-keepalive' });
expectRoute('#/settings/update', { page: 'settings', section: 'about', anchor: 'setting-update' });
expectRoute('#/settings/display', { page: 'rules', topic: 'look' });
expectRoute('#/settings/advanced', { page: 'rules', topic: null });

// 4. 搬过家的锚点，无论旧路径写的是哪一页
expectRoute('#/settings/children#setting-font-scale', { page: 'rules', topic: 'look', anchor: 'setting-font-scale' });
expectRoute('#/settings/ai#setting-bank-sources', { page: 'bank', anchor: 'setting-bank-sources' });
expectRoute('#/settings/advanced#setting-adv-time', { page: 'rules', topic: 'when' });
expectRoute('#/rules#setting-adv-scope', { page: 'bank', anchor: 'setting-adv-scope' });
expectRoute('#/rules#setting-weekend-daily', { page: 'rules', topic: null, anchor: 'setting-weekend-daily' });

// 5. 认不出的地址回到今天
expectRoute('#/nowhere', { page: 'remote' });

console.log('PASS app routes: current pages, moved tabs, legacy settings, moved anchors');
