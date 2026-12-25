import assert from 'node:assert/strict';
import { fuzzyTextMatch, scorePanelEntry } from './panel-search-match.ts';

type Entry = { id: string; title: string; keywords: string; where: string };

const entries: Entry[] = [
  { id: 'home-unlock', title: '临时解锁 / 暂停使用 / 关闭管控', keywords: '解锁 临时 加时 暂停 关闭管控 恢复 锁屏 调整剩余时间 立即锁屏 不限时自由用 恢复定时锁屏', where: '今天' },
  { id: 'rules-main', title: '答题换时长 / 达标自由用 / 只学习不锁屏', keywords: '题量 奖励 分钟 上限 自由用 达标 锁屏 答完奖励 过关 答题换电视', where: '怎么管' },
  { id: 'rules-rest', title: '用太久强制休息', keywords: '强制休息 护眼与免计时 护眼 休息 eye care rest', where: '怎么管' },
  { id: 'set-children', title: '孩子档案管理', keywords: '孩子 多孩 切换 密码', where: '设置 · 孩子' },
  { id: 'set-speech-auto', title: '自动朗读题目', keywords: '自动朗读 朗读 出题朗读 语音', where: '设置 · 声音与画面' },
  { id: 'set-countdown', title: '显示剩余时间角标 / 倒计时角标位置', keywords: '显示剩余时间角标 倒计时角标位置 角标位置 倒计时 角标 countdown', where: '设置 · 声音与画面' },
  { id: 'set-font', title: '学习页字号', keywords: '学习页字号 字号 字体 放大 缩小 大小 看不清 font size scale', where: '设置 · 声音与画面' },
  { id: 'set-security', title: '管理密码', keywords: '密码 修改密码 重置密码 安全', where: '设置 · 设备、密码与更新' },
  { id: 'set-keepalive', title: '后台保活与权限自检', keywords: '保活 后台 自启动 电池 无障碍 悬浮窗 通知监听', where: '设置 · 设备、密码与更新' },
  { id: 'adv-guard', title: '应用限制与防误操作', keywords: '应用访问限制 白名单 黑名单 应用管控 whitelist blacklist 不计时', where: '设置 · 高级设置' },
  { id: 'adv-memory', title: '自动复习与错题加练', keywords: '艾宾浩斯 遗忘曲线 复习 加练 错题 spaced repetition', where: '设置 · 高级设置' },
  { id: 'set-ai', title: 'AI 接入配置', keywords: 'ai 模型 api key deepseek 通义', where: '设置 · AI 助手与自动补题' },
];

const rank = (query: string) =>
  entries
    .map((e) => ({ id: e.id, score: scorePanelEntry(query, e.title, e.keywords, e.where) }))
    .filter((x) => x.score > 0)
    .sort((a, b) => b.score - a.score)
    .map((x) => x.id);

// 1. 口语同义词与问句去噪
assert.ok(rank('怎么改密码').slice(0, 2).includes('set-security'), '怎么改密码 应命中管理密码');
assert.ok(rank('字太小看不清').includes('set-font'), '字太小看不清 应命中学习页字号');
assert.equal(rank('字体大小')[0], 'set-font', '字体大小 首条应命中学习页字号');
assert.equal(rank('护眼模式')[0], 'rules-rest', '护眼模式 首条应命中护眼休息');
assert.ok(rank('大宝二宝怎么切').includes('set-children'), '大宝二宝 应命中孩子档案');
assert.ok(rank('禁止玩抖音游戏').includes('adv-guard'), '禁止玩抖音游戏 应命中应用限制');
assert.ok(rank('电视老是被杀后台').includes('set-keepalive'), '被杀后台 应命中后台保活');
assert.ok(rank('今天不管了').includes('home-unlock'), '不管了 应命中临时解锁/不限时');
assert.ok(rank('每次看多久做几题').includes('rules-main'), '看多久做几题 应命中怎么管规则');
assert.ok(rank('没声音不会读题').includes('set-speech-auto'), '读题 应命中自动朗读题目');
assert.ok(rank('错题重练').includes('adv-memory'), '错题重练 应命中自动复习与错题加练');

// 2. 跳字子序列匹配
assert.equal(rank('倒时位')[0], 'set-countdown', '倒时位 跳字应命中倒计时角标位置');
assert.equal(rank('自动读题')[0], 'set-speech-auto', '自动读题 跳字应命中自动朗读题目');

// 3. 英文拼写容错
assert.equal(rank('coundown')[0], 'set-countdown', 'coundown 拼写误差 1 字符应命中倒计时');
assert.ok(rank('whitleist').includes('adv-guard'), 'whitleist 拼写误差应命中白名单');
assert.ok(rank('deepsek').includes('set-ai'), 'deepsek 拼写误差应命中 AI 配置');

// 4. 无关噪声不误命中
assert.deepEqual(rank('zzzzqqqq'), []);
assert.deepEqual(rank('苹果香蕉梨'), []);

// 5. 应用白名单短文本模糊筛选
assert.ok(fuzzyTextMatch('网课数学', '网课 · 数学同步') > 0);
assert.ok(fuzzyTextMatch('小视', '云视听小电视') > 0);
assert.ok(fuzzyTextMatch('youk', 'com.youku.tv') > 0);
assert.equal(fuzzyTextMatch('zzzz', '云视听小电视'), 0);

console.log('PASS panel-search fuzzy match: synonyms, fillers, subsequence, bigrams, typos, noise rejection');
