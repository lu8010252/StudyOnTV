(function () {
  'use strict';
  var app = window.SOTVApp;
  var $ = app.$;
  var state = app.state;
  var rt = app.rt;
  var T = function (k, p) { return window.SOTV_T ? window.SOTV_T(k, p) : k; };
  var bootRetryTimer = null;
  var bootRetryCount = 0;

  function route(reentry) {
    if (bootRetryTimer) { window.clearTimeout(bootRetryTimer); bootRetryTimer = null; }
    var fromReentry = !!reentry;
    var prevFree = !!state.wasFree || !!(state.learning && state.learning.free);
    var hasActiveRound = !!(state.round && state.screen === 'quiz');
    app.clearNextTimer(); app.clearResumeTimer(); state.busy = false; state.choosingChild = false; app.hideFeedback();
    var hash = location.hash || '#/quiz';
    var fromGate = hash.indexOf('?reason=') >= 0;
    state.settingsGate = hash.indexOf('reason=settings') >= 0;
    state.restrictedGate = hash.indexOf('reason=app_restricted') >= 0;
    if (hash.indexOf('#/pair') === 0) return app.pair();
    app.loadState(function (error) {
      if (error) {
        app.show('quiz');
        ($('qBody') || $('qText')).textContent = error;
        if ($('readAloudBtn')) $('readAloudBtn').style.display = 'none';
        if (!state.loaded && bootRetryCount < 8) {
          bootRetryCount++;
          bootRetryTimer = window.setTimeout(function () { bootRetryTimer = null; route(true); }, Math.min(5000, 1200 * bootRetryCount));
        }
        return;
      }
      bootRetryCount = 0;
      if (app.pollDictation) app.pollDictation(true);
      if (app.isDictationActive && app.isDictationActive()) return;
      if (state.settingsGate) {
        if (app.isSettingsLockActive()) { app.lock('settings'); return; }
        state.settingsGate = false;
      }
      if (state.restrictedGate || state.restrictedApp) {
        if (state.restrictedApp) { app.lock('app_restricted'); return; }
        state.restrictedGate = false;
      }
      // WebView 复用进入新一轮锁屏 / 计时结束且无活跃未完成轮次时，多孩家庭强制重新选人验密
      var reenterTimeup = fromReentry && !state.learning.free && !app.isPureStudyMode() &&
        (state.learning.reason === 'timeup' ||
          (!state.learning.dailyGoalDone && (state.learning.remainingSeconds || 0) <= 0 && (state.learning.freeQuotaSeconds || 0) <= 0));
      if ((state.children || []).length > 1 && !hasActiveRound && !state.learning.activeRoundId &&
          !state.learning.awaitingReview && !state.learning.autoFeedbackPending &&
          ((prevFree && !state.learning.free) || reenterTimeup)) {
        state.chosen = false;
      }
      state.wasFree = !!(state.learning && state.learning.free);
      // 答题途中 WebView 重建或换窗：服务端仍停在同一轮同一题且与本地缓存匹配时，优先恢复原题，不中途跳回选人页
      var rReason = state.learning.reason || '';
      var canRestoreReason = !rReason || rReason === 'timeup' ||
        (state.config.playMode === 'practice' && ['locked', 'rest', 'feedback'].indexOf(rReason) < 0);
      if (!state.settingsGate && hash.indexOf('#/lock') !== 0 && hash.indexOf('#/hub') !== 0 &&
          canRestoreReason && state.learning.activeRoundId &&
          !state.learning.awaitingReview && !state.learning.autoFeedbackPending && app.savedRound) {
        var restored = app.savedRound();
        if (restored) {
          var freshStart = !state.round || state.round.nonce !== restored.nonce;
          var hadPending = !!(window._pendingInput && window._pendingInput.text);
          state.chosen = true;
          state.round = restored;
          app.show('quiz'); app.renderQuestion();
          if (hadPending && app.isTv() && state.draft && state.draft.text && app.focusables && app.setFocus) {
            var focusList = app.focusables();
            for (var fi = 0; fi < focusList.length; fi++) {
              if (focusList[fi].getAttribute('data-action') === 'submit') { app.setFocus(fi); break; }
            }
          }
          if (freshStart && !hadPending && app.toast) app.toast(T('quiz.restoredToast'));
          return;
        }
      }
      if (!state.settingsGate && hash.indexOf('#/lock') !== 0 && !state.learning.awaitingReview && !state.learning.autoFeedbackPending &&
          (state.children || []).length > 1 && !state.chosen) {
        app.chooseChild();
        return;
      }
      if (app.isHubAvailable() && !state.learning.awaitingReview && !state.learning.autoFeedbackPending && (!state.round || hash.indexOf('#/hub') === 0)) {
        app.renderHub();
        return;
      }
      if (fromGate && !state.settingsGate && !state.learning.reason && state.learning.freeQuotaSeconds > 0 &&
          state.config.playMode !== 'practice') return app.start(null, true);
      if (hash.indexOf('#/lock') === 0 && !state.learning.free && !state.learning.autoFeedbackPending && !app.isPureStudyMode()) app.lock(state.learning.reason || 'timeup');
      else if ((state.children || []).length > 1 && !state.chosen && !state.learning.awaitingReview && !state.learning.autoFeedbackPending) app.chooseChild();
      else app.start(null, fromGate);
    });
  }

  function resumeSync() {
    var hash = location.hash || '#/quiz';
    if (state.screen === 'dictation') {
      if (app.pollDictation) app.pollDictation(true);
      return;
    }
    if (hash.indexOf('#/pair') === 0 || ((state.settingsGate || hash.indexOf('reason=settings') >= 0) && app.isSettingsLockActive())) {
      route(true);
      return;
    }
    if (state.screen !== 'quiz' || !state.round) {
      route(true);
      return;
    }
    var prevQuizGen = state.learning.quizGeneration || 0;
    var prevPure = app.isPureStudyMode();
    var prevFree = !!state.learning.free;
    var prevOvKey = app.overrideKey(state.learning);
    var prevAwaiting = !!state.learning.awaitingReview;
    var prevChild = state.activeChild || '';
    app.loadState(function (error) {
      if (error) return;
      if (state.screen !== 'quiz' || !state.round) return;
      var reason = state.learning.reason;
      var settingsBlocked = (state.settingsGate || reason === 'settings') && app.isSettingsLockActive();
      var forceLock = settingsBlocked ||
        (!app.isPureStudyMode() && reason === 'locked') ||
        (!app.isHubAvailable() && state.config.playMode !== 'practice' && reason &&
          ['rest', 'schedule', 'rounds', 'quota', 'feedback'].indexOf(reason) >= 0);
      if (forceLock) {
        app.clearNextTimer(); state.busy = false; state.awaiting = false; state.reviewed = false;
        state.round = null; app.clearRound(); app.hideFeedback();
        app.lock(settingsBlocked ? 'settings' : reason);
        return;
      }
      var invalidated =
        prevQuizGen !== (state.learning.quizGeneration || 0) ||
        prevPure !== app.isPureStudyMode() ||
        (prevChild && state.activeChild && prevChild !== state.activeChild) ||
        (!app.isPureStudyMode() && prevOvKey !== app.overrideKey(state.learning)) ||
        (!app.isPureStudyMode() && state.config.playMode !== 'practice' && prevFree !== !!state.learning.free) ||
        prevAwaiting !== !!state.learning.awaitingReview;
      if (invalidated) {
        app.clearNextTimer(); state.busy = false; state.awaiting = false; state.reviewed = false;
        state.round = null; app.clearRound(); app.hideFeedback();
        if (prevFree && !state.learning.free && (state.children || []).length > 1 && !state.learning.activeRoundId) state.chosen = false;
        route(true);
      }
    });
  }

  function resetToHubOrStart() {
    app.clearNextTimer(); state.busy = false; state.awaiting = false; state.reviewed = false;
    state.round = null; app.hideFeedback();
    if ((state.children || []).length > 1 && !state.chosen) { app.chooseChild(); return; }
    if (app.isHubAvailable()) app.renderHub(); else app.start();
  }

  function pollTick() {
    if (rt.pagePaused || document.hidden) return;
    var clock = $('clock'), time = new Date().toTimeString().slice(0, 5);
    if (clock.textContent !== time) clock.textContent = time;
    if (app.pollDictation) app.pollDictation(false);
    if (state.screen === 'dictation') return;
    if (rt.stateLoads || !app.pollAllowed()) return;
    var version = state.config.version, quizGeneration = state.learning.quizGeneration || 0;
    var wasFree = !!state.learning.free, wasPure = app.isPureStudyMode(), prevOvKey = app.overrideKey(state.learning);
    app.loadState(function (error) {
      if (error) return;
      if (state.choosingChild) {
        state.wasFree = !!state.learning.free;
        if (app.setTopPill) app.setTopPill('');
        return;
      }
      if (quizGeneration !== (state.learning.quizGeneration || 0)) { resetToHubOrStart(); return; }
      if (wasPure !== app.isPureStudyMode()) {
        if (wasPure && !app.isPureStudyMode() && !state.learning.free && (state.children || []).length > 1 && !state.round && !state.learning.activeRoundId) state.chosen = false;
        resetToHubOrStart();
        return;
      }
      if (state.settingsGate) {
        if (app.isSettingsLockActive()) return;
        state.settingsGate = false;
        if (app.isHubAvailable()) app.renderHub(); else app.start();
        return;
      }
      if (state.restrictedGate) {
        if (state.restrictedApp) return;
        state.restrictedGate = false;
        if (app.isHubAvailable()) app.renderHub(); else app.start();
        return;
      }
      if (wasFree !== !!state.learning.free && !app.isPureStudyMode() && state.config.playMode !== 'practice') {
        if (wasFree && !state.learning.free && (state.children || []).length > 1 && !state.round && !state.learning.activeRoundId) state.chosen = false;
        resetToHubOrStart();
        return;
      }
      if (app.overrideKey(state.learning) !== prevOvKey && !app.isPureStudyMode()) {
        resetToHubOrStart();
        return;
      }
      if (state.screen === 'hub') {
        if (!app.isHubAvailable()) {
          if (wasFree && (state.children || []).length > 1 && !state.round && !state.learning.activeRoundId) state.chosen = false;
          if (state.learning.reason) app.lock(state.learning.reason);
          else if ((state.children || []).length > 1 && !state.chosen) app.chooseChild();
          else app.start();
        } else {
          app.updateHubStats();
        }
        return;
      }
      if (state.feedback) { state.feedbackUntil = Date.now() + (state.learning.feedbackSeconds || 0) * 1000; app.updateFeedbackClock(); }
      if (state.screen === 'lock' && state.learning.reason === 'rest' && !app.isPureStudyMode()) { app.lock('rest'); return; }
      if (state.reviewed || state.feedback) return;
      if (state.awaiting) { if (!state.learning.awaitingReview) { if (app.isHubAvailable() && !state.learning.autoFeedbackPending) app.renderHub(); else app.start(); } return; }
      if (state.round && state.round.studyPhase === 'memorize') return;
      if (!state.choosingChild && state.screen === 'lock' && (state.lockReason !== state.learning.reason || state.wasFree !== !!state.learning.free)) {
        var lostFree = state.wasFree && !state.learning.free;
        state.wasFree = !!state.learning.free;
        if (lostFree && (state.children || []).length > 1 && !state.round && !state.learning.activeRoundId) state.chosen = false;
        if ((state.children || []).length > 1 && !state.chosen && (app.isHubAvailable() || !state.learning.reason)) app.chooseChild();
        else if (app.isHubAvailable()) app.renderHub();
        else if (!state.learning.reason) app.start(null, true);
        else app.lock(state.learning.reason);
        return;
      }
      if (state.screen === 'quiz' && !app.isHubAvailable() && state.learning.reason && ['quota', 'rounds', 'schedule', 'rest', 'feedback'].indexOf(state.learning.reason) >= 0 && state.config.playMode !== 'practice') app.lock(state.learning.reason);
      else if (version !== state.config.version && state.screen === 'quiz' && !app.isHubAvailable()) app.start();
    }, true);
  }

  function boot() {
    // 后台热切期间可能出现旧 index.html 混载新版脚本，缺关键节点时自动刷新一次对齐资源
    if (!$('quizCard') || !$('qCardActions') || !$('hubAvatar') || !$('resultFigure')) {
      try {
        var now = Date.now(), last = +window.sessionStorage.getItem('sotv_dom_reload') || 0;
        if (now - last > 15000) {
          window.sessionStorage.setItem('sotv_dom_reload', String(now));
          window.location.reload();
          return;
        }
      } catch (e) {}
    }
    if (window.SOTV_I18N) window.SOTV_I18N.init('system');
    app.show('quiz');
    app.bindEvents();
    var info = app.nativeCall('deviceInfo');
    try {
      if (info && JSON.parse(info).platform === 'android-tv') document.documentElement.classList.add('tv-device');
    } catch (e) {}
    app.applyFont();
    window.addEventListener('load', function () { state.fontKey = ''; app.applyFont(); });
    if (typeof window.setTimeout === 'function') window.setTimeout(function () { state.fontKey = ''; app.applyFont(); }, 250);
    // 启动时显示已缓存的更新信息（原生层在页面加载前拿到结果时，回调会丢失）
    try { var cached = app.nativeCall('updateInfo'); if (cached) window.SOTV_UPDATE(JSON.parse(cached)); } catch (e) {}
    route();
    window.setInterval(pollTick, 2000);
  }

  app.route = route;
  app.resumeSync = resumeSync;

  window.SOTV_INPUT_CANCEL = function () {
    state.unlockPending = false;
    state.unlockPendingAt = 0;
    state.settingsUnlockPending = false;
    state.settingsUnlockPendingAt = 0;
  };
  window.SOTV_INPUT = function (result, token) {
    // 原生侧靠这个标记确认注入成功，失败会重试（部分电视 WebView 切回来时 JS 尚未就绪）
    if (token) window.__sotvAck = token;
    if (app.handleUnlockInput(result)) return;
    if (!state.round || !state.round.question) { window._pendingInput = result; return; }
    state.draft = { nonce: state.round.nonce, text: result.text || '', drawing: result.drawing || '' };
    window._pendingInput = null;
    app.renderQuestion();
    // 遥控器输入完成后直接把焦点放到“提交答案”
    if (app.isTv() && state.draft.text) {
      var list = app.focusables();
      for (var i = 0; i < list.length; i++) if (list[i].getAttribute('data-action') === 'submit') { app.setFocus(i); break; }
    }
  };
  window.SOTV_UPDATE = function (info) {
    if (!info || !info.latest) {
      window.currentUpdate = null;
      if ($('updateTip')) $('updateTip').className = 'update-tip';
      return;
    }
    window.currentUpdate = info;
    try { if (!info.force && window.localStorage.setItem && window.localStorage.getItem('sotv_update_dismissed') === info.latest) return; } catch (e) {}
    $('updateText').textContent = info.apkReady ? T('update.ready', { version: info.latest }) : T('update.found', { version: info.latest });
    if ($('updateGo')) $('updateGo').textContent = info.apkReady ? T('update.btnInstallNow') : T('update.btnUpdate');
    $('updateTip').className = 'update-tip show';
  };
  // 朗读失败（没有系统语音、云端 Key 不对、语言不支持…）直接显示在电视上，不能再「点了没声音」
  window.SOTV_SPEECH_NOTICE = function (info) {
    if (!info || info.ok !== false) return;
    if (rt.lastListenAttempt) {
      var attempt = rt.lastListenAttempt;
      rt.lastListenAttempt = null;
      app.refundListen(attempt.key, attempt.item);
    }
    app.toast(String(info.message || T('quiz.speechFailed')));
  };
  window.SOTV_NAVIGATION_BLOCKED = function (message) { app.toast(message || T('common.unavailable')); return true; };
  window.TV = {
    move: app.move,
    select: function () { app.activate(); },
    back: function () {
      if (app.isPinModalOpen()) { app.closePinModal(); return; }
      if (app.handleDictationBack && app.handleDictationBack()) return;
      if (state.screen === 'pair') { app.nativeCall('backToQuiz'); return; }
      if (!state.choosingChild && (state.screen === 'quiz' || (state.screen === 'lock' && state.lockReason !== 'settings')) && app.isHubAvailable()) {
        app.renderHub();
        return;
      }
      if (app.isPureStudyMode() || state.learning.canExit === true) app.nativeCall('exitToLauncher');
      else if (app.nativeCall('navigationBlocked') !== true) window.SOTV_NAVIGATION_BLOCKED();
    },
    state: state
  };
  window.SOTV_PAUSE = function () { rt.pagePaused = true; rt.pollGeneration++; };
  window.SOTV_RESUME = function () {
    rt.pagePaused = false;
    if (document.readyState === 'complete' && !state.busy && state.screen !== 'pair') resumeSync();
  };
  document.addEventListener('visibilitychange', function () { if (document.hidden) rt.pollGeneration++; });
  window.addEventListener('hashchange', route);
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', boot); else boot();
})();
