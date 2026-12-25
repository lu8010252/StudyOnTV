(function () {
  'use strict';
  var app = window.SOTVApp || {};
  window.SOTVApp = app;

  var $ = function (id) { return document.getElementById(id); };
  var all = function (selector) { return Array.prototype.slice.call(document.querySelectorAll(selector)); };
  var T = function (k, p) { return window.SOTV_T ? window.SOTV_T(k, p) : k; };
  var MEDIA_SRC_RE = /^(\/api\/media\/|https?:\/\/|data:image\/)/i;
  var QUESTION_INPUT_GUARD_MS = 450;
  var ROUND_KEY = 'sotv_round';
  function isSvgSrc(src) { var s = String(src || ''); return /^data:image\/svg\+xml/i.test(s) || /\.svg(?:[?#]|$)/i.test(s); }

  var state = {
    screen: '', round: null, config: {}, learning: {}, study: {},
    busy: false, selected: [], awaiting: false, reviewed: false,
    review: null, draft: null, unlockPending: false, unlockPendingAt: 0,
    cardIndex: 0, cardRevealed: false, lastStartOpts: null, loaded: false, chosen: false, choosingChild: false
  };
  var rt = {
    pagePaused: false, pollGeneration: 0, stateLoads: 0, pendingPosts: 0,
    toastTimer: null, nextTimer: null, resumeTimer: null,
    taps: 0, lastTap: 0, upTaps: 0, lastUpTap: 0,
    renderedQuestionNonce: null, questionInputAllowedAt: 0,
    listenUsed: {}, lastListenAttempt: null
  };

  function clearResumeTimer() { window.clearTimeout(rt.resumeTimer); rt.resumeTimer = null; }
  function clearNextTimer() { window.clearTimeout(rt.nextTimer); rt.nextTimer = null; }
  function questionInputTime() {
    return window.performance && typeof window.performance.now === 'function' ? window.performance.now() : Date.now();
  }
  function questionInputKey() {
    var r = state.round;
    if (!r) return '';
    if (r.studyPhase === 'memorize') {
      var idx = state.cardIndex || 0, card = Array.isArray(r.studyCards) ? r.studyCards[idx] : null;
      return 'card:' + (r.id || '') + ':' + idx + ':' + (card && card.id || '') + ':' + (state.cardRevealed ? 1 : 0);
    }
    return r.nonce || (r.id + ':' + (r.answered || 0) + ':' + (r.question && r.question.id || ''));
  }
  function questionInputBlocked() {
    var key = questionInputKey();
    return state.screen === 'quiz' && !!key && key === rt.renderedQuestionNonce && questionInputTime() < rt.questionInputAllowedAt;
  }
  function markQuestionRendered(key) {
    // 新题刚显示时丢弃残留连点；同一题的输入回填 / 重绘不重新计时。
    var k = key || questionInputKey();
    if (k && rt.renderedQuestionNonce !== k) { rt.renderedQuestionNonce = k; rt.questionInputAllowedAt = questionInputTime() + QUESTION_INPUT_GUARD_MS; }
  }

  // 断电 / 被系统清后台后恢复当前这组题。用 localStorage 而不是 sessionStorage：
  // 进程被杀后 WebView 是新的会话，sessionStorage 活不下来。
  function saveRound(targetRound) {
    var r = targetRound || state.round;
    if (!r || r.studyPhase === 'memorize') return clearRound();
    try {
      window.localStorage.setItem(ROUND_KEY, JSON.stringify({
        round: r, quizGeneration: state.learning.quizGeneration || 0, child: state.activeChild || ''
      }));
    } catch (e) {}
  }
  function clearRound() {
    rt.listenUsed = {};
    rt.lastListenAttempt = null;
    try { window.localStorage.removeItem(ROUND_KEY); } catch (e) {}
  }
  function savedRound() {
    try {
      var saved = JSON.parse(window.localStorage.getItem(ROUND_KEY) || 'null');
      // nonce、roundId、child 与 quizGeneration 全部和服务端对得上才恢复，防止恢复已答完的旧 nonce 或串孩
      if (saved && saved.round && saved.round.nonce && saved.round.question &&
          saved.quizGeneration === (state.learning.quizGeneration || 0) &&
          (!saved.child || !state.activeChild || saved.child === state.activeChild) &&
          (!state.learning.activeNonce || saved.round.nonce === state.learning.activeNonce) &&
          (!state.learning.activeRoundId || saved.round.id === state.learning.activeRoundId)) return saved.round;
    } catch (e) {}
    return null;
  }

  function canVoice() { return !!(window.SOTVNative && typeof window.SOTVNative.answerVoice === 'function'); }
  function canRead() { return !!(window.SOTVNative && typeof window.SOTVNative.readInLanguage === 'function'); }
  function canReadRate() { return !!(window.SOTVNative && typeof window.SOTVNative.readWithRate === 'function'); }
  function isPureStudyMode() { return state.config && state.config.supervisionEnabled === false; }
  function isHubAvailable() { return isPureStudyMode() || !!(state.learning && state.learning.free); }
  function overrideKey(learning) {
    return learning && learning.override ? (learning.override.mode + ':' + learning.override.at) : '';
  }
  // 可用时段文案由设备按周计划算好（state.learning.scheduleText），页面不再自己拼旧版的 windowStart/windowEnd
  function scheduleText() { return (state.learning && state.learning.scheduleText) || ''; }
  // 朗读内容由家长在「设置 → 朗读」里定：只读题干、题干加选项、再加答案（答案在作答后才读）
  function readScope() { return (state.speech && state.speech.readScope) || 'question'; }
  // 公式里的 $ 符号和富文本标记 TTS 会念出来，朗读前去掉
  function speakable(text) {
    if (window.SOTV_PLAIN) return window.SOTV_PLAIN(text);
    return String(text == null ? '' : text).replace(/\$\$?/g, '').trim();
  }

  // 听力题：listen 只交给朗读，屏幕上不显示；listenTimes 限制本组最多播几次（默认 5 次）
  // 闪卡（memorize）与测验（quiz）阶段分开计数；朗读失败时自动退回本次计数
  function listenKey(item) {
    var phase = (state.round && state.round.studyPhase === 'memorize') ? 'memorize' : 'quiz';
    return phase + ':' + String((item && (item.id || item.q)) || '');
  }
  function listenCap(item) {
    var cap = Number(item && item.listenTimes);
    return cap >= 1 && cap <= 5 ? Math.floor(cap) : 5;
  }
  function listenLeft(item) { return Math.max(0, listenCap(item) - (rt.listenUsed[listenKey(item)] || 0)); }
  function refundListen(key, item) {
    if (rt.listenUsed[key] > 0) {
      rt.listenUsed[key] = rt.listenUsed[key] - 1;
      refreshListenBtn(item);
    }
  }
  // 没有原生桥（电脑浏览器打开家长面板同款页面）时用 Web Speech API 兜底
  function webSpeak(text, lang, onError) {
    if (!window.speechSynthesis || !window.SpeechSynthesisUtterance) return false;
    var utterance = new window.SpeechSynthesisUtterance(String(text || ''));
    utterance.lang = lang || 'en-US';
    if (typeof onError === 'function') utterance.onerror = onError;
    try { window.speechSynthesis.cancel(); window.speechSynthesis.speak(utterance); return true; } catch (e) { return false; }
  }
  function playListen(item) {
    if (!item || !item.listen || listenLeft(item) <= 0) return false;
    var key = listenKey(item);
    var lang = item.language || 'en-US';
    var rate = Number(item.listenRate);
    var usedNative = false;
    if (canReadRate() && rate >= 0.7 && rate <= 1.5) {
      nativeCall('readWithRate', [item.listen, lang, rate]);
      usedNative = true;
    } else if (canRead()) {
      nativeCall('readInLanguage', [item.listen, lang]);
      usedNative = true;
    } else {
      var refunded = false;
      var ok = webSpeak(item.listen, lang, function () {
        if (refunded) return;
        refunded = true;
        refundListen(key, item);
      });
      if (!ok) {
        toast(T('quiz.listenUnsupported'));
        return false;
      }
    }
    rt.listenUsed[key] = (rt.listenUsed[key] || 0) + 1;
    rt.lastListenAttempt = usedNative ? { key: key, item: item } : null;
    refreshListenBtn(item);
    return true;
  }
  // 只改按钮文案，不重渲染整页：重渲染会再触发一次自动朗读
  function refreshListenBtn(item) {
    var button = $('listenBtn');
    if (!button || !item) return;
    var left = listenLeft(item);
    button.textContent = left > 0 ? T('quiz.listenPlay', { left: left }) : T('quiz.listenDone');
    button.disabled = left <= 0;
    // 播完置灰后不能让遥控器焦点停在禁用按钮上，否则按 OK 只弹提示、选不了选项
    // 使用 ES5 兼容的 add/remove 代替二参 classList.toggle，兼容旧版电视 WebView
    if (left <= 0) {
      button.classList.add('answered');
      button.classList.remove('focusable');
      if (button.classList.contains('focused')) app.focusDefault();
    } else {
      button.classList.remove('answered');
      button.classList.add('focusable');
    }
  }
  function formatOptionAnswer(item, i) {
    var raw = (item && item.a ? item.a : [])[i];
    if (!raw || !String(raw).trim()) return T('common.optionLabel', { letter: String.fromCharCode(65 + i) });
    return String.fromCharCode(65 + i) + '. ' + raw;
  }
  function isEnglishQuestion(item) {
    return /^en(?:-|$)/i.test(item && item.language || '');
  }
  function joinSpokenParts(parts, item) {
    var english = isEnglishQuestion(item);
    return parts.filter(Boolean).reduce(function (spoken, part) {
      if (!spoken) return part;
      if (/[.!?。！？]["'”’）)]*$/.test(spoken)) return spoken + ' ' + part;
      return spoken + (english ? '. ' : '。') + part;
    }, '');
  }
  function formatSpokenOption(item, i) {
    var raw = (item && item.a ? item.a : [])[i];
    var text = speakable(raw);
    var letter = String.fromCharCode(65 + i);
    if (isEnglishQuestion(item)) return text ? letter + ', ' + text : 'Option ' + letter;
    return text ? letter + '、' + text : '选项 ' + letter;
  }
  function readText(item) {
    if (!item) return '';
    if (item.listen) return speakable(item.listen);
    var parts = [speakable(item.q)];
    if (readScope() !== 'question' && item.a && item.a.length) {
      (item.a || []).forEach(function (_, index) { parts.push(formatSpokenOption(item, index)); });
    }
    return joinSpokenParts(parts, item);
  }

  // 答题 / 锁定页的家长解锁入口（默认关闭，家长在「时间计划」里打开）
  function canUnlock() { return !!(window.SOTVNative && typeof window.SOTVNative.askParentPassword === 'function' && typeof window.SOTVNative.quizUnlock === 'function'); }
  function canUnlockSettings() { return !!(window.SOTVNative && typeof window.SOTVNative.askSettingsPassword === 'function' && typeof window.SOTVNative.settingsUnlock === 'function'); }
  function isSettingsLockActive() {
    var unlimited = state.learning && state.learning.override && state.learning.override.mode === 'indefinite';
    return !isPureStudyMode() && !unlimited && state.config.blockSettingsDuringControl !== false;
  }
  function nativeCall(name, args) {
    var bridge = window.SOTVNative;
    try { if (bridge && typeof bridge[name] === 'function') return bridge[name].apply(bridge, args || []); } catch (e) {}
    return null;
  }
  function request(path, body, callback) {
    var xhr = new XMLHttpRequest(), finished = false;
    function done(error, value) {
      if (finished) return;
      finished = true;
      if (body) rt.pendingPosts--;
      callback(error, value);
    }
    xhr.open(body ? 'POST' : 'GET', path, true);
    xhr.timeout = 10000;
    if (body) xhr.setRequestHeader('Content-Type', 'application/json');
    xhr.setRequestHeader('X-Device-Token', nativeCall('apiToken') || '');
    xhr.onreadystatechange = function () {
      if (xhr.readyState !== 4) return;
      var data;
      try { data = JSON.parse(xhr.responseText); } catch (e) { return done(T('common.connectFailed')); }
      if (xhr.status < 200 || xhr.status >= 300 || data.error) return done(data.message || T('common.requestFailed'), data);
      done(null, data);
    };
    xhr.onerror = function () { done(T('common.connectFailed')); };
    xhr.ontimeout = function () { done(T('common.requestTimeout')); };
    if (body) { rt.pendingPosts++; rt.pollGeneration++; }
    xhr.send(body ? JSON.stringify(body) : null);
  }
  function toast(value) {
    var box = $('toast');
    if (!box) { box = document.createElement('div'); box.id = 'toast'; document.body.appendChild(box); }
    box.textContent = value; box.className = 'toast show';
    window.clearTimeout(rt.toastTimer);
    rt.toastTimer = window.setTimeout(function () { box.className = 'toast'; }, 3000);
  }
  function setTopNav(label, action) {
    var btn = $('topNavBtn');
    if (!btn) return;
    if (label && action) {
      btn.textContent = label;
      btn.setAttribute('data-action', action);
      btn.style.display = '';
    } else {
      btn.textContent = '';
      btn.removeAttribute('data-action');
      btn.style.display = 'none';
    }
  }
  // 能回学习中心才给返回入口；锁屏必答题没有退路
  function syncQuizExit() {
    var canLeave = isHubAvailable();
    setTopNav(canLeave ? T('common.back') : '', canLeave ? 'back-hub' : '');
  }
  function show(screen) {
    clearResumeTimer(); state.choosingChild = false;
    setTopNav('', '');
    if (screen === 'quiz') syncQuizExit();
    if (screen !== 'quiz') {
      clearNextTimer(); nativeCall('stopInlineVoice');
      if (screen !== 'dictation') nativeCall('stopReading');
    }
    if (screen === 'lock') {
      if (app.clearResult) app.clearResult();
      if ($('lockDesc')) { $('lockDesc').style.display = ''; $('lockDesc').className = 'lock-desc'; }
      if ($('lockNote')) { $('lockNote').style.display = ''; $('lockNote').className = 'lock-note'; }
      if ($('lockActions')) $('lockActions').className = 'lock-actions';
    }
    all('.screen').forEach(function (el) { el.className = 'screen'; });
    var target = $('screen-' + screen);
    if (target) target.className = 'screen active';
    state.screen = screen;
    document.body.className = 'on-' + screen;
  }
  function left2(seconds) {
    var m = Math.ceil(seconds / 60);
    if (m >= 60) {
      var h = Math.floor(m / 60), rem = m % 60;
      return rem ? T('pill.leftHoursMin', { hours: h, minutes: rem }) : T('pill.leftHours', { hours: h });
    }
    return T('pill.leftMinutes', { minutes: m });
  }
  function unlockExpiry(override) {
    return override.untilShutdown ? T('pill.untilShutdown') : left2(override.remainingSeconds);
  }
  function childName(id) {
    var list = state.children || [];
    for (var i = 0; i < list.length; i++) if (list[i].id === (id === undefined ? state.activeChild : id)) return list[i].name;
    return '';
  }
  function findChild(id) {
    var list = state.children || [];
    for (var i = 0; i < list.length; i++) if (list[i].id === id) return list[i];
    return null;
  }
  // 星星屋积分余额：随学习状态一起返回，未开启或还没拿到余额时不显示
  function pointsText() {
    var p = state.learning && state.learning.points;
    return p && p.enabled && p.balance >= 0 ? ' · ⭐ ' + p.balance : '';
  }
  function setTopPill(text) {
    var el = $('topPill');
    if (!el) return;
    el.textContent = (text || '') + pointsText();
    el.style.display = text ? '' : 'none';
    var st = state.learning || {};
    if ($('ver') && st.version) $('ver').textContent = 'v' + st.version;
  }
  function pill() {
    var c = state.config || {}, st = state.learning || {};
    // 学习中心的标题就是孩子的名字，右上角不再重复
    var named = state.children && state.children.length > 1 && state.screen !== 'hub';
    var who = named ? (childName() + ' · ') : '';
    if (c.supervisionEnabled === false) {
      var streak = study.streakDays > 0 ? ' · 🔥 连续 ' + study.streakDays + ' 天' : '';
      setTopPill((named ? childName() : '') + streak);
      return;
    }
    var left = Math.max(0, (c.roundsPerDay || 3) - (st.roundsDoneToday || 0));
    if (st.override && st.override.mode === 'unlock') { setTopPill(who + T('pill.parentUnlocked', { expiry: unlockExpiry(st.override) })); return; }
    if (st.override && st.override.mode === 'indefinite') { setTopPill(who + T('pill.supervisionOff')); return; }
    var point = st.activePoint;
    var pointName = point && point.name ? point.name : '';
    if (st.free) {
      if (!pointName) { setTopPill(who + T('pill.freeTime')); return; }
      setTopPill(who + T(point.mode === 'exempt' ? 'pill.exemptPrefix' : 'pill.classPrefix') + pointName + (point.until ? T('pill.untilTime', { time: point.until }) : ''));
      return;
    }
    var remSec = (st.remainingSeconds || 0) + (st.freeQuotaSeconds || 0);
    var remStr = remSec > 0 ? (remSec < 3600 ? T('pill.remMinutes', { minutes: Math.ceil(remSec / 60) }) : T('pill.remHoursMin', { hours: Math.floor(remSec / 3600), minutes: Math.ceil((remSec % 3600) / 60) })) + ' · ' : '';
    setTopPill(who + (pointName ? T('pill.classPrefix') + pointName + T('pill.untilTime', { time: point.until || '' }) + ' · ' : '') + remStr + T('pill.roundsLeft', { count: left }) + (st.extraPool > 0 ? T('pill.extraPool', { count: st.extraPool }) : ''));
  }
  function pollAllowed() {
    return !rt.pagePaused && !document.hidden && state.screen !== 'pair' && state.loaded &&
      !rt.pendingPosts && !(state.busy && !state.feedback) && !app.isPinModalOpen();
  }
  function loadState(callback, polling) {
    if (!polling) rt.pollGeneration++;
    var generation = rt.pollGeneration;
    var path = polling ? '/api/learning/state' + (state.screen === 'hub' ? '?study=1' : '') : '/api/state';
    rt.stateLoads++;
    request(path, null, function (error, result) {
      rt.stateLoads--;
      // 后台读请求不能覆盖切孩子、答题、页面恢复等显式操作的状态。
      if (polling && (generation !== rt.pollGeneration || !pollAllowed())) return;
      if (!error) {
        state.config = result.config || {};
        state.learning = result.learning || {};
        state.speech = result.speech || {};
        if (result.study || !polling) state.study = result.study || {};
        // 多孩子（#132）：孩子列表和当前是谁由设备端算好，页面只负责显示 / 切换
        state.children = result.children || [];
        state.activeChild = result.activeChild || '';
        state.restrictedApp = result.restrictedApp || null;
        state.loaded = true;
        if (window.SOTV_I18N) window.SOTV_I18N.init(state.config.language);
        pill(); applyTheme(state.config.theme); applyFont();
      }
      if (callback) callback(error, result);
    });
  }
  function minPos(a, b, c) {
    var m = 0, list = [a, b, c], i;
    for (i = 0; i < 3; i++) if (list[i] > 0 && (m === 0 || list[i] < m)) m = list[i];
    return m;
  }
  // #229：取 clientWidth/innerWidth/visualViewport 中最小正值，避免 VIDAA 320dpi 首屏按 1920 物理像素算大 2 倍
  function tvBaseFontSize(w, h) { return (w > 0 && h > 0) ? Math.max(4, Math.min(w / 128, h / 72)) : 7.5; }
  function applyFont() {
    var scale = Math.max(75, Math.min(200, +state.config.fontScale || 100)), tv = isTv(), de = document.documentElement, vv = window.visualViewport;
    var w = minPos(de && de.clientWidth, window.innerWidth, vv && vv.width);
    var h = minPos(de && de.clientHeight, window.innerHeight, vv && vv.height);
    var key = (tv ? 'tv' : 'm') + ':' + scale + ':' + w + 'x' + h;
    if (state.fontKey === key) return;
    var base = tv ? tvBaseFontSize(w, h) : (de.style.fontSize = '', parseFloat(window.getComputedStyle(de).fontSize) || 9);
    de.style.setProperty('--learn-scale', String(scale / 100));
    de.style.fontSize = (base * scale / 100) + 'px';
    state.fontScale = scale; state.fontKey = key;
    if (tv && app.fitHub && typeof window.setTimeout === 'function') window.setTimeout(app.fitHub, 0);
  }
  // 深色 / 浅色 / 跟随系统（电视系统的深色模式设置）
  function applyTheme(name) {
    if (name === 'light' || name === 'daylight') name = 'light';
    else if (name === 'system') { var info = {}; try { info = JSON.parse(nativeCall('deviceInfo') || '{}'); } catch (e) {} name = info.night === false ? 'light' : 'dark'; }
    else name = 'dark';
    // 换主题会改排法，要重新量一遍放不放得下
    if (window.SOTVColors && window.SOTVColors.paint(name, state.config.learningColor, state.config.learningStyle)) onViewportResize();
  }
  function isTv() { return document.documentElement.classList.contains('tv-device'); }
  function onViewportResize() {
    state.fontKey = ''; applyFont();
    if (app.fitQuiz) window.setTimeout(app.fitQuiz, 0);
    if (app.fitHub) window.setTimeout(app.fitHub, 0);
  }
  window.addEventListener('resize', onViewportResize);
  if (window.visualViewport && typeof window.visualViewport.addEventListener === 'function') window.visualViewport.addEventListener('resize', onViewportResize);

  app.$ = $; app.all = all; app.MEDIA_SRC_RE = MEDIA_SRC_RE; app.isSvgSrc = isSvgSrc; app.state = state; app.rt = rt;
  app.clearResumeTimer = clearResumeTimer; app.clearNextTimer = clearNextTimer;
  app.questionInputTime = questionInputTime; app.questionInputBlocked = questionInputBlocked; app.markQuestionRendered = markQuestionRendered;
  app.saveRound = saveRound; app.clearRound = clearRound; app.savedRound = savedRound;
  app.canVoice = canVoice; app.canRead = canRead; app.canReadRate = canReadRate;
  app.isPureStudyMode = isPureStudyMode; app.isHubAvailable = isHubAvailable; app.overrideKey = overrideKey;
  app.scheduleText = scheduleText; app.readScope = readScope; app.speakable = speakable;
  app.listenKey = listenKey; app.listenCap = listenCap; app.listenLeft = listenLeft; app.refundListen = refundListen;
  app.webSpeak = webSpeak; app.playListen = playListen; app.refreshListenBtn = refreshListenBtn;
  app.formatOptionAnswer = formatOptionAnswer; app.isEnglishQuestion = isEnglishQuestion;
  app.joinSpokenParts = joinSpokenParts; app.formatSpokenOption = formatSpokenOption; app.readText = readText;
  app.canUnlock = canUnlock; app.canUnlockSettings = canUnlockSettings; app.isSettingsLockActive = isSettingsLockActive;
  app.nativeCall = nativeCall; app.request = request; app.toast = toast; app.show = show;
  app.left2 = left2; app.unlockExpiry = unlockExpiry; app.childName = childName; app.findChild = findChild;
  app.setTopPill = setTopPill; app.setTopNav = setTopNav; app.syncQuizExit = syncQuizExit; app.pill = pill; app.pollAllowed = pollAllowed; app.loadState = loadState;
  app.applyFont = applyFont; app.applyTheme = applyTheme; app.isTv = isTv;
})();
