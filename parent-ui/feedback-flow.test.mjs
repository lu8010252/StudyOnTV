import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

// 执行学习页真实脚本，只替换时钟、DOM 和网络边界，验证刷新恢复也走同一解析流程。
const source = readFileSync(new URL('../app/web/assets/js/app-answer.js', import.meta.url), 'utf8');
function setup(config = {}) {
  let now = 1000, sequence = 0;
  const timers = new Map(), nodes = new Map(), calls = [];
  const state = { config, speech: {}, screen: 'quiz', busy: true, continuing: false };
  const rt = { pagePaused: false, nextTimer: null };
  const document = { hidden: false };
  const schedule = (fn, delay, interval = 0) => {
    const id = ++sequence;
    timers.set(id, { fn, at: now + Math.max(0, delay || 0), interval });
    return id;
  };
  const app = {
    state, rt, $: id => {
      if (!nodes.has(id)) nodes.set(id, { style: {}, classList: { add() {}, remove() {} }, focus() {} });
      return nodes.get(id);
    },
    all: () => [], focusables: () => [], isTv: () => true, canRead: () => false,
    formatOptionAnswer: () => '答案', nativeCall() {}, toast() {},
    clearNextTimer: () => { timers.delete(rt.nextTimer); rt.nextTimer = null; },
    request: (path, body, callback) => calls.push({ path, body, callback, at: now }),
  };
  const window = {
    SOTVApp: app,
    setTimeout: (fn, delay) => schedule(fn, delay), clearTimeout: id => timers.delete(id),
    setInterval: (fn, delay) => schedule(fn, delay, delay), clearInterval: id => timers.delete(id),
  };
  vm.runInNewContext(source, { window, document, Date: { now: () => now }, console });
  function advance(ms) {
    const until = now + ms;
    for (;;) {
      const next = [...timers].filter(([, t]) => t.at <= until).sort((a, b) => a[1].at - b[1].at)[0];
      if (!next) break;
      const [id, timer] = next;
      now = timer.at;
      if (timer.interval) timer.at += timer.interval; else timers.delete(id);
      timer.fn();
    }
    now = until;
  }
  function show(seconds, enabled = true, finished = false) {
    state.feedback = { correct: false, wrongAnswerNext: enabled, finished, correctIndices: [0], status: { feedbackSeconds: seconds } };
    app.showFeedback(state.feedback, { type: 'single', a: ['答案'] }, false);
  }
  return { state, rt, document, app, calls, advance, show };
}

{
  const t = setup({ autoNextSeconds: 30 });
  t.show(3);
  t.advance(2999);
  t.app.proceed();
  assert.equal(t.calls.length, 0, '解析期限前不能提前推进');
  t.advance(501);
  assert.equal(t.calls.length, 1, '恢复中的解析到期必须自动推进，不等待通用自动下一题时间');
  assert.equal(t.calls[0].path, '/api/quiz/continue');
  t.advance(10000);
  assert.equal(t.calls.length, 1, '请求进行中不能重复推进');
}
{
  const t = setup();
  t.show(0, true, true);
  t.advance(500);
  assert.equal(t.calls.length, 1, '0 秒解析及末题结算也必须自动推进');
}
{
  const t = setup();
  t.show(1, false);
  t.advance(5000);
  assert.equal(t.calls.length, 0, '开关关闭且未设通用自动下一题时保持手动');
}
{
  const t = setup({ autoNextSeconds: 2 });
  t.show(4, false);
  t.advance(3999);
  assert.equal(t.calls.length, 0);
  t.advance(501);
  assert.equal(t.calls.length, 1, '通用自动下一题不能跳过解析时间，刷新恢复仍有效');
}
for (const blocked of ['paused', 'hidden']) {
  const t = setup();
  t.show(1);
  if (blocked === 'paused') t.rt.pagePaused = true; else t.document.hidden = true;
  t.advance(2000);
  assert.equal(t.calls.length, 0, '后台页面不能自动推进');
  t.rt.pagePaused = false; t.document.hidden = false;
  t.advance(1000);
  assert.equal(t.calls.length, 1, '回到页面后应继续到期的自动推进');
}
{
  const t = setup();
  t.show(2);
  t.advance(1000);
  t.show(5);
  t.advance(4999);
  assert.equal(t.calls.length, 0, '重绘解析必须清理旧定时器');
  t.advance(501);
  assert.equal(t.calls.length, 1);
}
// 纯学习模式在批改完成后原本直接回学习中心；自动反馈必须优先恢复，使用服务端轮次状态。
const routingSource = readFileSync(new URL('../app/web/assets/js/app.js', import.meta.url), 'utf8');
for (const automatic of [true, false]) {
  const actions = [], intervals = [];
  const state = {
    config: { supervisionEnabled: false, wrongAnswerNext: !automatic, playMode: 'count' },
    learning: { free: true, awaitingReview: false, autoFeedbackPending: automatic, reason: '' },
    screen: 'quiz', busy: false, children: [],
  };
  const app = {
    state, rt: {}, $: () => ({}),
    show: value => { state.screen = value; },
    bindEvents() {}, nativeCall() {}, applyFont() {}, applyTheme() {}, clearNextTimer() {}, clearResumeTimer() {}, hideFeedback() {},
    loadState: callback => callback(), isHubAvailable: () => true, isPureStudyMode: () => true,
    pollAllowed: () => true, overrideKey: () => '',
    renderHub: () => actions.push('hub'), start: () => actions.push('start'),
  };
  vm.runInNewContext(routingSource, {
    window: { SOTVApp: app, addEventListener() {}, setInterval: fn => intervals.push(fn), localStorage: { getItem() {} } },
    document: { readyState: 'complete', hidden: false, addEventListener() {} }, location: { hash: '#/quiz' },
  });
  assert.deepEqual(actions, [automatic ? 'start' : 'hub'], '重开纯学习页必须恢复待自动反馈，不能读取已变更的当前配置');
  actions.length = 0;
  state.screen = 'lock'; state.awaiting = true;
  intervals[0]();
  assert.deepEqual(actions, [automatic ? 'start' : 'hub'], '等待批改结束后自动反馈优先于学习中心，默认仍回学习中心');
}
console.log('PASS feedback flow: countdown, reload, zero seconds, completion, legacy, pause, timer cleanup, graded study routing');
