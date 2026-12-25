import assert from 'node:assert/strict';
import {
  buildWrongAiPrompt,
  buildWrongExportFilename,
  buildWrongMarkdown,
  cleanWrongText,
} from './wrong-export.ts';

assert.equal(
  cleanWrongText('<p>计算 $15 \\times 4$ 的结果：<br/><img src="/api/media/abc.png" /> &nbsp;A &lt; B &amp; C</p>'),
  '计算 $15 \\times 4$ 的结果：\n[含配图]  A < B & C',
);

const sampleItems = [
  {
    id: 'q1',
    q: '<p>下面哪个算式结果等于 <b>48</b>？</p>',
    type: 'single',
    subject: '数学',
    level: '三年级',
    bank: '默认题库',
    options: ['12 × 3', '16 × 3', '14 × 4', '15 × 3'],
    answer: 'B. 16 × 3',
    explain: '先算 $10 \\times 3 = 30$，再算 $6 \\times 3 = 18$，合起来是 48。',
    answered: 4,
    correct: 1,
    wrongCount: 3,
    lastAt: 1700000000000,
    lastCorrect: false,
    lastWrongAnswer: 'A. 12 × 3',
  },
  {
    id: 'q2',
    q: '写出 apple 的中文意思',
    type: 'text',
    subject: '英语',
    level: '三年级',
    bank: '词汇',
    options: [],
    answer: '苹果',
    explain: '',
    answered: 3,
    correct: 2,
    wrongCount: 1,
    lastAt: 1700000000000,
    lastCorrect: true,
  },
];

const prompt = buildWrongAiPrompt({
  items: sampleItems,
  scope: 'ever',
  childName: '小明',
  subject: '__all__',
  bySubject: [{ subject: '数学', accuracy: 76, wrong: 3, answered: 40 }],
  now: new Date(2026, 11, 21, 21, 30),
});

assert.ok(prompt.includes('小明'));
assert.ok(prompt.includes('历史全部曾错题'));
assert.ok(prompt.includes('共 2 道错题'));
assert.ok(prompt.includes('数学 正确率 76%'));
assert.ok(prompt.includes('### 1. [数学 · 三年级 · 单选题] 错 3 次 / 共答 4 次 · 尚未掌握'));
assert.ok(prompt.includes('- B. 16 × 3'));
assert.ok(prompt.includes('**孩子最近错答**：A. 12 × 3'));
assert.ok(prompt.includes('**正确答案**：B. 16 × 3'));
assert.ok(prompt.includes('### 2. [英语 · 三年级 · 填空题] 错 1 次 / 共答 3 次 · 最近已答对'));
assert.ok(!prompt.includes('<b>'));

const md = buildWrongMarkdown({
  items: sampleItems,
  scope: 'current',
  subject: '__uncategorized__',
  now: new Date(2026, 11, 21, 21, 30),
});
assert.ok(md.includes('# 错题分析清单 · 未分类'));
assert.ok(md.includes('筛选条件：学科=未分类'));

assert.equal(
  buildWrongExportFilename({
    childName: '小明/1',
    subject: '数学',
    now: new Date(2026, 11, 21, 21, 30),
  }),
  'wrong-questions-小明-1-数学-20261221.md',
);

console.log('wrong-export tests passed');
