(function () {
  'use strict';
  var app = window.SOTVApp;
  var $ = app.$;
  var state = app.state;
  var rt = app.rt;
  var T = function (k, p) { return window.SOTV_T ? window.SOTV_T(k, p) : k; };

  var ICON_SPEAKER =
    '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">' +
    '<polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/>' +
    '<path d="M15.54 8.46a5 5 0 0 1 0 7.07"/>' +
    '<path d="M19.07 4.93a10 10 0 0 1 0 14.14"/></svg>';

  var dictState = null;
  var lastStateName = 'idle';
  var lastBlindKey = '';
  var lastAnswersKey = '';
  var pollBusy = false;
  var fastTimer = null;

  function clearFastTimer() {
    if (fastTimer) {
      window.clearInterval(fastTimer);
      fastTimer = null;
    }
  }

  function ensureFastTimer() {
    if (fastTimer) return;
    fastTimer = window.setInterval(function () {
      if (state.screen === 'dictation') pollDictation(false);
      else clearFastTimer();
    }, 1000);
  }

  function isDictationActive() {
    return !!(dictState && dictState.state && dictState.state !== 'idle');
  }

  function renderDots(total, currentIndex) {
    var box = $('dictDots');
    if (!box) return;
    if (!total || total > 24) {
      box.style.display = 'none';
      box.innerHTML = '';
      return;
    }
    box.style.display = '';
    var html = '';
    for (var i = 0; i < total; i++) {
      var cls = 'dot';
      if (i < currentIndex) cls += ' done';
      else if (i === currentIndex) cls += ' cur';
      html += '<span class="' + cls + '"></span>';
    }
    box.innerHTML = html;
  }

  function renderBlind(data, enteredNow) {
    var blind = $('dictBlind');
    var ansView = $('dictAnswersView');
    var ansList = $('dictAnsList');
    if (ansView) ansView.style.display = 'none';
    if (ansList && ansList.innerHTML) ansList.innerHTML = '';
    lastAnswersKey = '';
    if (blind) blind.style.display = '';

    var iconBox = $('dictIcon');
    if (iconBox && !iconBox.innerHTML) iconBox.innerHTML = ICON_SPEAKER;

    var idx = (data.currentIndex || 0) + 1;
    var total = data.total || 0;
    var badge = $('dictBadge');
    if (badge) {
      var progress = T('dictation.progress', { index: idx, total: total });
      if (data.repeatCount > 1 && data.repeatIndex > 0 && data.state === 'playing' && !data.waitingManual) {
        progress += ' · ' + T('dictation.repeat', { index: data.repeatIndex, total: data.repeatCount });
      }
      badge.textContent = progress;
    }

    var title = $('dictTitle');
    var sub = $('dictSub');
    if (data.state === 'paused') {
      if (title) title.textContent = T('dictation.pausedTitle');
      if (sub) sub.textContent = T('dictation.pausedSub');
    } else if (data.waitingManual) {
      if (title) title.textContent = T('dictation.waitingTitle');
      if (sub) sub.textContent = T('dictation.waitingSub');
    } else {
      if (title) title.textContent = T('dictation.playingTitle');
      if (sub) sub.textContent = T('dictation.blindSub');
    }

    renderDots(total, data.currentIndex || 0);

    var key = data.state + ':' + (data.waitingManual ? '1' : '0') + ':' + (idx >= total ? 'last' : 'mid');
    if (key !== lastBlindKey || enteredNow) {
      lastBlindKey = key;
      var actions = $('dictBlindActions');
      if (actions) {
        var html = '';
        if (data.state === 'playing' && data.waitingManual) {
          var nextLabel = idx >= total ? T('dictation.showAnswersBtn') : T('dictation.nextBtn');
          html += '<button class="btn btn-primary focusable" data-action="dictation-next">' + escapeHtml(nextLabel) + '</button>';
        }
        html += '<button class="btn btn-ghost focusable" data-action="dictation-repeat">' + escapeHtml(T('dictation.repeatBtn')) + '</button>';
        actions.innerHTML = html;
      }
      if (app.focusDefault) app.focusDefault();
    }
  }

  function escapeHtml(text) {
    return String(text == null ? '' : text)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;');
  }

  function renderAnswers(data, enteredNow) {
    var blind = $('dictBlind');
    var ansView = $('dictAnswersView');
    if (blind) blind.style.display = 'none';
    if (ansView) ansView.style.display = '';
    lastBlindKey = '';

    var answers = Array.isArray(data.answers) ? data.answers : [];
    var key = (data.sessionId || 0) + ':' + answers.length;
    if (key === lastAnswersKey && !enteredNow) return;
    lastAnswersKey = key;

    var title = $('dictAnsTitle');
    var count = $('dictAnsCount');
    if (title) title.textContent = T('dictation.answersTitle');
    if (count) count.textContent = T('dictation.answersCount', { total: answers.length });

    var maxLen = 0;
    for (var i = 0; i < answers.length; i++) {
      var len = String(answers[i] || '').length;
      if (len > maxLen) maxLen = len;
    }

    var list = $('dictAnsList');
    if (list) {
      list.className = 'dict-ans-list' + (maxLen > 16 || answers.length <= 4 ? ' is-wide' : '');
      var html = '';
      for (var j = 0; j < answers.length; j++) {
        html += '<li><button type="button" class="dict-ans-item focusable" data-action="dictation-speak-item" data-index="' + j + '">' +
          '<span class="dict-ans-num">' + (j + 1) + '</span>' +
          '<span class="dict-ans-text">' + escapeHtml(answers[j]) + '</span>' +
          '</button></li>';
      }
      list.innerHTML = html;
    }

    var stage = $('stage');
    if (stage) stage.scrollTop = 0;

    var closeBtn = $('dictCloseBtn');
    if (closeBtn) closeBtn.textContent = T('dictation.closeAnswers');
    if (app.isTv && app.isTv()) {
      var focusList = app.focusables ? app.focusables() : [];
      var targetIdx = 0;
      for (var k = 0; k < focusList.length; k++) {
        if (focusList[k].id === 'dictCloseBtn') { targetIdx = k; break; }
      }
      if (app.setFocus) app.setFocus(targetIdx);
    }
  }

  function applyDictationState(data) {
    if (!data || typeof data.state !== 'string') return;
    var prev = lastStateName;
    var next = data.state;
    dictState = data;
    lastStateName = next;

    if (prev === 'playing' && next !== 'playing') {
      app.nativeCall('stopReading');
    }

    if (next === 'idle') {
      clearFastTimer();
      lastBlindKey = '';
      lastAnswersKey = '';
      var ansList = $('dictAnsList');
      if (ansList && ansList.innerHTML) ansList.innerHTML = '';
      if (state.screen === 'dictation') {
        app.nativeCall('stopReading');
        if (app.route) app.route(true);
      }
      return;
    }

    var enteredNow = state.screen !== 'dictation';
    if (enteredNow) {
      app.show('dictation');
    }
    ensureFastTimer();

    if (next === 'answers') {
      renderAnswers(data, enteredNow);
    } else {
      renderBlind(data, enteredNow);
    }
  }

  function pollDictation(force) {
    if (pollBusy) return;
    if (!force && (rt.pagePaused || document.hidden || state.screen === 'pair')) return;
    if (state.screen === 'pair') return;
    pollBusy = true;
    app.request('/api/runtime-ext/device/dictation', null, function (error, data) {
      pollBusy = false;
      if (error || !data) return;
      applyDictationState(data);
    });
  }

  function sendDeviceAction(payload) {
    app.request('/api/runtime-ext/device/dictation/action', payload, function (error, data) {
      if (error || !data) return;
      applyDictationState(data);
    });
  }

  function closeDictation() {
    app.nativeCall('stopReading');
    sendDeviceAction({ action: 'close' });
  }

  function handleDictationAction(action, el) {
    if (action === 'dictation-close') {
      closeDictation();
      return true;
    }
    if (action === 'dictation-repeat') {
      sendDeviceAction({ action: 'repeat' });
      return true;
    }
    if (action === 'dictation-next') {
      sendDeviceAction({ action: 'next' });
      return true;
    }
    if (action === 'dictation-speak-item') {
      var idx = parseInt(el.getAttribute('data-index') || '-1', 10);
      if (idx >= 0) sendDeviceAction({ action: 'speak_answer', index: idx });
      return true;
    }
    return false;
  }

  function handleDictationBack() {
    if (state.screen !== 'dictation') return false;
    if (dictState && dictState.state === 'answers') {
      closeDictation();
    }
    return true;
  }

  app.pollDictation = pollDictation;
  app.isDictationActive = isDictationActive;
  app.closeDictation = closeDictation;
  app.handleDictationAction = handleDictationAction;
  app.handleDictationBack = handleDictationBack;
})();
