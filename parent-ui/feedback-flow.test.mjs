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
// 多孩家庭在答题途中若 WebView 重建或换窗：服务端仍有进行中的轮次且本地缓存匹配时，必须直接恢复原题而非跳回「是谁在学？」
{
  const coreSource = readFileSync(new URL('../app/web/assets/js/app-core.js', import.meta.url), 'utf8');
  function bootMultiChild({ hash = '#/quiz?reason=timeup', learning, saved, pendingInput = null, activeChild = 'c1', supervisionEnabled = true }) {
    const actions = [];
    const storage = new Map();
    if (saved) storage.set('sotv_round', JSON.stringify(saved));
    const dom = new Map();
    const getNode = id => {
      if (!dom.has(id)) dom.set(id, {
        id, style: {}, className: '', textContent: '',
        setAttribute() {}, removeAttribute() {},
        classList: { add() {}, remove() {}, contains: () => false },
      });
      return dom.get(id);
    };
    const submitBtn = { getAttribute: k => (k === 'data-action' ? 'submit' : '') };
    const win = {
      SOTVApp: {},
      _pendingInput: pendingInput,
      addEventListener() {},
      setInterval() {},
      setTimeout() {},
      clearTimeout() {},
      localStorage: {
        getItem: k => (storage.has(k) ? storage.get(k) : null),
        setItem: (k, v) => storage.set(k, String(v)),
        removeItem: k => storage.delete(k),
      },
      sessionStorage: { getItem: () => null, setItem() {} },
    };
    const doc = {
      readyState: 'complete',
      hidden: false,
      documentElement: { classList: { add() {}, contains: c => c === 'tv-device' }, style: { setProperty() {} }, clientWidth: 1280, clientHeight: 720 },
      body: { className: '' },
      getElementById: getNode,
      querySelectorAll: () => [],
      addEventListener() {},
    };
    const ctx = { window: win, document: doc, location: { hash }, Date, Math, JSON, Number, String, Array, Object, RegExp, parseFloat };
    vm.runInNewContext(coreSource, ctx);
    const app = win.SOTVApp;
    app.bindEvents = () => {};
    app.applyFont = () => {};
    app.applyTheme = () => {};
    app.hideFeedback = () => {};
    app.loadState = cb => {
      app.state.config = { supervisionEnabled, playMode: 'count' };
      app.state.learning = learning;
      app.state.children = [{ id: 'c1', name: '大宝' }, { id: 'c2', name: '小宝' }];
      app.state.activeChild = activeChild;
      app.state.loaded = true;
      cb();
    };
    app.chooseChild = () => actions.push('chooseChild');
    app.renderHub = () => actions.push('hub');
    app.start = () => actions.push('start');
    app.lock = r => actions.push('lock:' + r);
    app.renderQuestion = () => {
      if (win._pendingInput) {
        app.state.draft = { nonce: app.state.round.nonce, text: win._pendingInput.text || '', drawing: '' };
        win._pendingInput = null;
      }
      actions.push('renderQuestion:' + app.state.round.nonce);
    };
    app.focusables = () => [submitBtn];
    app.setFocus = idx => actions.push('focus:' + idx);
    app.toast = msg => actions.push('toast:' + msg);
    vm.runInNewContext(routingSource, ctx);
    return { app, actions, win };
  }

  // 1. 锁屏 timeup 答题途中重建：命中 activeRoundId + activeNonce + activeChild 时恢复原题并吃掉待注入答案，绝不跳选人页
  const midRound = bootMultiChild({
    learning: { free: false, reason: 'timeup', quizGeneration: 2, activeRoundId: 'r-1', activeNonce: 'n-1', remainingSeconds: 0, freeQuotaSeconds: 0 },
    saved: { round: { id: 'r-1', nonce: 'n-1', question: { id: 'q1', type: 'text', q: '2+3=' } }, quizGeneration: 2, child: 'c1' },
    pendingInput: { text: '5' },
  });
  assert.deepEqual(midRound.actions, ['renderQuestion:n-1', 'focus:0'], '多孩锁屏填空途中重建必须恢复原题并聚焦提交按钮');
  assert.equal(midRound.app.state.chosen, true);
  assert.equal(midRound.app.state.draft.text, '5');

  // 2. 无进行中轮次时（新一次锁屏）：仍必须弹「是谁在学？」守住多孩选人验密
  const freshLock = bootMultiChild({
    learning: { free: false, reason: 'timeup', quizGeneration: 2, activeRoundId: '', activeNonce: '', remainingSeconds: 0, freeQuotaSeconds: 0 },
    saved: { round: { id: 'r-1', nonce: 'n-1', question: { id: 'q1', type: 'text', q: '2+3=' } }, quizGeneration: 2, child: 'c1' },
  });
  assert.deepEqual(freshLock.actions, ['chooseChild'], '没有活跃轮次时仍需先选孩子');

  // 3. 本地缓存属于另一个孩子时，不串孩恢复，回到选人页
  const wrongChild = bootMultiChild({
    activeChild: 'c2',
    learning: { free: false, reason: 'timeup', quizGeneration: 2, activeRoundId: 'r-1', activeNonce: 'n-1', remainingSeconds: 0, freeQuotaSeconds: 0 },
    saved: { round: { id: 'r-1', nonce: 'n-1', question: { id: 'q1', type: 'text', q: '2+3=' } }, quizGeneration: 2, child: 'c1' },
  });
  assert.deepEqual(wrongChild.actions, ['chooseChild'], '缓存孩子与当前孩子不匹配时不能恢复');

  // 4. 刚通关获得时长后，若 hash 残留 reason=timeup 且触发 SOTV_RESUME，不得误清 chosen 跳回选人页
  const afterPass = bootMultiChild({
    learning: { free: false, reason: '', quizGeneration: 2, activeRoundId: '', activeNonce: '', remainingSeconds: 600, freeQuotaSeconds: 0, dailyGoalDone: false },
    saved: null,
  });
  afterPass.actions.length = 0;
  afterPass.app.state.chosen = true;
  afterPass.app.state.screen = 'lock';
  afterPass.app.route(true);
  assert.equal(afterPass.app.state.chosen, true, '已有可用时长时残留 timeup hash 不得清空已选孩子');
  assert.ok(!afterPass.actions.includes('chooseChild'));
}
console.log('PASS feedback flow: countdown, reload, zero seconds, completion, legacy, pause, timer cleanup, graded study routing, multi-child round restore');
