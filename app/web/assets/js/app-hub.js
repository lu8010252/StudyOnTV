(function () {
  'use strict';
  var app = window.SOTVApp;
  var $ = app.$;
  var state = app.state;
  var T = function (k, p) { return window.SOTV_T ? window.SOTV_T(k, p) : k; };

  function isPinModalOpen() {
    var modal = $('pinModal');
    return !!(modal && modal.className.indexOf('show') >= 0);
  }
  function openPinModal(kid, afterMode, errorMsg, verifyPin) {
    var modal = $('pinModal'), input = $('pinInput'), err = $('pinError');
    if (!modal || !input) return;
    state.pinTarget = {
      id: kid.id,
      name: kid.name || app.childName(kid.id) || T('child.defaultName'),
      afterMode: afterMode || 'hub',
      verifyPin: !!verifyPin
    };
    if ($('pinTitle')) $('pinTitle').textContent = T('child.switchTitle', { name: state.pinTarget.name });
    if (err) err.textContent = errorMsg || '';
    input.value = '';
    input.readOnly = true;
    input.setAttribute('inputmode', 'none');
    modal.className = 'pin-modal show';
    app.setFocus(0);
  }
  function closePinModal() {
    var modal = $('pinModal'), input = $('pinInput'), err = $('pinError');
    if (modal) modal.className = 'pin-modal';
    if (input) { input.value = ''; try { input.blur(); } catch (e) {} }
    if (err) err.textContent = '';
    state.pinTarget = null;
    app.focusDefault();
  }
  function performChildSwitch(kidId, pin, afterMode, fromModal, verifyPin) {
    if (state.busy) return;
    var body = { id: kidId };
    if (verifyPin) body.verifyPin = true;
    if (fromModal || (pin !== undefined && pin !== null && pin !== '')) body.pin = String(pin || '');
    state.busy = true;
    app.request('/api/children/switch', body, function (error, result) {
      state.busy = false;
      if (error) {
        var code = result && result.error;
        if (code === 'child_pin_required' || code === 'child_pin_invalid') {
          var msg = (result && result.message) || T(code === 'child_pin_invalid' ? 'pin.wrong' : 'pin.enterRequired');
          if (!isPinModalOpen()) {
            var targetKid = app.findChild(kidId) || { id: kidId, name: app.childName(kidId) || T('child.defaultName') };
            openPinModal(targetKid, afterMode, msg, verifyPin);
          } else {
            if ($('pinError')) $('pinError').textContent = msg;
            if (code === 'child_pin_invalid' && $('pinInput')) $('pinInput').value = '';
            app.focusDefault();
          }
          return;
        }
        if (isPinModalOpen() && $('pinError')) $('pinError').textContent = error;
        else app.toast(error);
        return;
      }
      if (isPinModalOpen()) closePinModal();
      state.children = result.items || [];
      state.activeChild = result.active || '';
      state.chosen = true;
      state.choosingChild = false;
      app.pill();
      if (afterMode === 'hub') {
        app.loadState(function () { renderHub(); });
      } else if (afterMode === 'start') {
        app.loadState(function () { if (app.isHubAvailable()) renderHub(); else app.start(); });
      } else {
        app.loadState(function () { if (app.isHubAvailable()) renderHub(); else app.route(); });
      }
    });
  }

  // 刚开始用的孩子三项都是 0，摆一排 0 只会泄气；有了成绩再显示
  function showStat(id, visible, key, values, plain) {
    var el = $(id);
    if (!el) return;
    el.style.display = visible ? '' : 'none';
    if (visible) app.emphasize(el, key, values, plain);
  }

  // 每 2 秒轮询一次，数字没变就不动 DOM，免得点亮中的卡片闪动
  function showCount(id, count, key, emptyKey) {
    var el = $(id), stamp = key + ':' + count + ':' + document.documentElement.lang;
    if (!el || el.getAttribute('data-stamp') === stamp) return;
    el.setAttribute('data-stamp', stamp);
    if (count > 0) app.emphasize(el, key, { count: count });
    else el.textContent = emptyKey ? T(emptyKey) : '';
    el.className = 'hub-card-count' + (count > 0 ? '' : ' is-done');
  }

  /**
   * 首页只突出一件最该做的事：先清到期复习，再补错题，都清了就去闯关。
   * 只在进入首页时排一次，停留期间的轮询不挪动，免得遥控器焦点跟着跳。
   */
  function arrangeHub() {
    var study = state.study || {}, grid = $('hubGrid');
    if (!grid) return;
    var first = study.dueCount > 0 ? 'due' : study.wrongCount > 0 ? 'wrong' : 'quiz';
    var order = [first].concat(['due', 'wrong', 'quiz', 'memorize'].filter(function (focus) { return focus !== first; }));
    order.forEach(function (focus) {
      var card = grid.querySelector('[data-focus="' + focus + '"]');
      if (!card) return;
      card.className = 'hub-card focusable' + (focus === first ? ' is-next' : '');
      grid.appendChild(card);
    });
  }

  function updateHubStats() {
    var study = state.study || {};
    var streak = study.streakDays || 0;
    var todayAns = study.todayAnswered || 0;
    var todayCor = study.todayCorrect || 0;
    var acc = todayAns > 0 ? Math.round(todayCor * 100 / todayAns) : 0;
    var mastered = study.masteredCount || 0;
    var due = study.dueCount || 0;
    var wrong = study.wrongCount || 0;
    var totalQ = study.totalQuestions || 0;
    showStat('hubStreak', streak > 0, 'hub.streak', { days: streak });
    showStat('hubToday', todayAns > 0, 'hub.todayStats', { count: todayAns }, { acc: acc });
    showStat('hubMastered', mastered > 0, 'hub.mastered', { count: mastered });
    if ($('hubDueBadge')) {
      showCount('hubDueBadge', due, 'hub.dueBadge', 'hub.dueCleared');
    }
    if ($('hubWrongBadge')) {
      showCount('hubWrongBadge', wrong, 'hub.wrongBadge', 'hub.wrongCleared');
    }
    showCount('hubCardBadge', totalQ, 'card.count', '');
    showCount('hubQuizBadge', +(state.config && state.config.questionsPerRound) || 0, 'hub.roundCount', '');
    // 标题写是谁在学；家长解锁还剩多久已经在右上角，这里只补学习时段
    var pure = app.isPureStudyMode(), override = state.learning && state.learning.override;
    var unlocked = !!(override && override.mode === 'unlock'), name = app.childName();
    $('hubTitle').textContent = name || T(pure ? 'hub.title' : unlocked ? 'hub.titleUnlocked' : 'hub.titleFree');
    if ($('hubAvatar')) $('hubAvatar').style.display = name ? '' : 'none';
    var schedule = pure || unlocked ? '' : app.scheduleText();
    $('hubSubtitle').textContent = schedule ? T('hub.subtitleSchedule', { schedule: schedule }) : '';
    $('hubSubtitle').style.display = schedule ? '' : 'none';
  }

  function fitHub() {
    var wrap = document.querySelector('#screen-hub .hub-wrap');
    var stage = $('stage');
    if (!wrap || !stage) return;
    if (!app.isTv() || state.screen !== 'hub') { wrap.className = 'hub-wrap'; return; }
    // #229：海信 VIDAA 等高密度（320dpi）或大字号电视上，检测卡片标题是否意外折行或内容超出可视高度，自动逐档收紧
    function needsTighten() {
      if (stage.clientHeight > 0 && wrap.scrollHeight > stage.clientHeight + 2) return true;
      var titles = wrap.querySelectorAll('.hub-card-title');
      for (var i = 0; i < titles.length; i++) {
        var el = titles[i];
        var fs = parseFloat(window.getComputedStyle(el).fontSize) || 18;
        if (el.offsetHeight > fs * 2.9) return true;
      }
      return false;
    }
    wrap.className = 'hub-wrap';
    if (!needsTighten()) return;
    wrap.className = 'hub-wrap compact';
    if (!needsTighten()) return;
    wrap.className = 'hub-wrap compact-2';
  }

  function renderHub() {
    app.nativeCall('stopReading');
    if (app.clearNextTimer) app.clearNextTimer();
    if (app.hideFeedback) app.hideFeedback();
    state.busy = false;
    state.feedback = null;
    state.choosingChild = false;
    state.round = null;
    state.awaiting = false;
    state.reviewed = false;
    state.lockReason = '';
    state.wasFree = !!(state.learning && state.learning.free);
    app.clearRound();
    app.show('hub');
    arrangeHub();
    updateHubStats();
    app.pill();
    if ((state.children || []).length > 1) {
      app.setTopNav(T('common.back'), 'choose-child');
    } else if (app.isPureStudyMode() || (state.learning && (state.learning.canExit || state.learning.free))) {
      app.setTopNav(T('common.exitHome'), 'home');
    }
    app.applyFont();
    fitHub();
    app.focusDefault();
  }

  /**
   * 有多个孩子时，先问一句「是谁在学」再开始：每个人的进度、额度、历史都是分开的。
   * 只在每次打开学习页时问一次，同一轮答题不会反复打断。
   */
  function appendChildChooser(isStart) {
    $('lockActions').className = 'lock-actions kid-list';
    (state.children || []).forEach(function (kid) {
      var button = document.createElement('button');
      button.className = 'kid focusable';
      button.setAttribute('data-action', 'start-as-child');
      button.setAttribute('data-child', kid.id);
      var label = kid.name + (kid.hasPin ? T('child.needPinSuffix') : '');
      button.setAttribute('aria-label', isStart ? T('child.startWith', { label: label }) : label);
      var avatar = document.createElement('span'), name = document.createElement('span');
      avatar.className = 'kid-avatar'; avatar.innerHTML = $('hubAvatar') ? $('hubAvatar').innerHTML : '';
      name.className = 'kid-name'; name.textContent = label;
      button.appendChild(avatar); button.appendChild(name);
      $('lockActions').appendChild(button);
    });
  }

  function chooseChild() {
    app.nativeCall('stopReading');
    if (app.clearNextTimer) app.clearNextTimer();
    if (app.hideFeedback) app.hideFeedback();
    state.busy = false;
    state.feedback = null;
    state.round = null;
    state.awaiting = false;
    state.reviewed = false;
    state.lockReason = (state.learning && state.learning.reason) || '';
    state.wasFree = !!(state.learning && state.learning.free);
    app.show('lock');
    state.choosingChild = true;
    app.setTopPill('');
    if (app.isPureStudyMode() || (state.learning && (state.learning.canExit || state.learning.free))) {
      app.setTopNav(T('common.exitHome'), 'home');
    }
    $('lockTitle').textContent = T('child.whoStudying');
    if ($('lockDesc')) { $('lockDesc').textContent = ''; $('lockDesc').style.display = 'none'; }
    $('lockActions').innerHTML = '';
    appendChildChooser(false);
    if ($('lockNote')) { $('lockNote').textContent = ''; $('lockNote').style.display = 'none'; }
    app.focusDefault();
  }

  function handlePinAction(action, el) {
    if (action === 'pin-digit') {
      var pIn = $('pinInput');
      var digit = el.getAttribute('data-digit') || '';
      if (pIn && pIn.value.length < 20) pIn.value += digit;
      if ($('pinError')) $('pinError').textContent = '';
      return true;
    }
    if (action === 'pin-clear') {
      if ($('pinInput')) $('pinInput').value = '';
      if ($('pinError')) $('pinError').textContent = '';
      return true;
    }
    if (action === 'pin-back') {
      var pBack = $('pinInput');
      if (pBack && pBack.value.length > 0) pBack.value = pBack.value.slice(0, -1);
      if ($('pinError')) $('pinError').textContent = '';
      return true;
    }
    if (action === 'pin-cancel') {
      closePinModal();
      return true;
    }
    if (action === 'pin-confirm' && state.pinTarget) {
      var pVal = $('pinInput') ? $('pinInput').value : '';
      if (!pVal) {
        if ($('pinError')) $('pinError').textContent = T('pin.enterRequired');
        return true;
      }
      performChildSwitch(state.pinTarget.id, pVal, state.pinTarget.afterMode, true, state.pinTarget.verifyPin);
      return true;
    }
    return false;
  }

  function handlePinKeydown(event) {
    if (event.keyCode === 27) { closePinModal(); event.preventDefault(); return true; }
    if (event.target && event.target.id === 'pinInput' && !event.target.readOnly) {
      if (event.keyCode === 13) { app.activate($('pinConfirm')); event.preventDefault(); }
      return true;
    }
    if (event.keyCode >= 48 && event.keyCode <= 57) {
      var pKeyIn = $('pinInput');
      if (pKeyIn && pKeyIn.value.length < 20) pKeyIn.value += String(event.keyCode - 48);
      if ($('pinError')) $('pinError').textContent = '';
      event.preventDefault();
      return true;
    }
    if (event.keyCode >= 96 && event.keyCode <= 105) {
      var pNumIn = $('pinInput');
      if (pNumIn && pNumIn.value.length < 20) pNumIn.value += String(event.keyCode - 96);
      if ($('pinError')) $('pinError').textContent = '';
      event.preventDefault();
      return true;
    }
    if (event.keyCode === 8) {
      var pDelIn = $('pinInput');
      if (pDelIn && pDelIn.value.length > 0) pDelIn.value = pDelIn.value.slice(0, -1);
      if ($('pinError')) $('pinError').textContent = '';
      event.preventDefault();
      return true;
    }
    return false;
  }

  function handleStartAsChild(el) {
    if (state.busy) return;
    var kidId = el.getAttribute('data-child');
    var kidObj = app.findChild(kidId);
    var wantStart = !state.chosen || state.choosingChild || state.lockReason === 'timeup';
    var afterMode = wantStart ? 'start' : 'route';
    // 选人页点带密码孩子时即使仍是当前 activeChild 也必须重新验密，防止重开页面绕过密码
    if (kidObj && kidObj.hasPin) {
      openPinModal(kidObj, afterMode, '', true);
      return;
    }
    performChildSwitch(kidId, '', afterMode, false, true);
  }

  app.isPinModalOpen = isPinModalOpen; app.openPinModal = openPinModal; app.closePinModal = closePinModal;
  app.performChildSwitch = performChildSwitch; app.updateHubStats = updateHubStats; app.fitHub = fitHub; app.renderHub = renderHub;
  app.appendChildChooser = appendChildChooser; app.chooseChild = chooseChild;
  app.handlePinAction = handlePinAction; app.handlePinKeydown = handlePinKeydown;
  app.handleStartAsChild = handleStartAsChild;
})();
