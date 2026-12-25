(function () {
  'use strict';
  var app = window.SOTVApp;
  var $ = app.$;
  var state = app.state;
  var T = function (k, p) { return window.SOTV_T ? window.SOTV_T(k, p) : k; };

  // 用 SVG 是因为老电视字体里常缺勾叉这两个字。pen 是课本主题的手写笔迹，由 CSS 选一种显示
  var MARKS = { right: mark('M7 12.5l3.4 3.4L17 9', 'M3 13.5C5.5 15 7.5 17 8.5 19.5C11.5 13 16 8 21.5 4.5'), wrong: mark('M8 8l8 8M16 8l-8 8', 'M5.5 5C9 9.5 13.5 14.5 18.5 18.5M18 4.5C14 9 9.5 14 5 19') };
  function mark(print, pen) {
    return '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path class="print" d="' + print + '"/><path class="pen" d="' + pen + '"/></svg>';
  }

  function buildStartPayload(arg) {
    if (!arg) return {};
    if (typeof arg === 'string') {
      var base = {};
      if (state.lastStartOpts) {
        if (state.lastStartOpts.focus) base.focus = state.lastStartOpts.focus;
        if (state.lastStartOpts.memorizeFirst) base.memorizeFirst = true;
      }
      base.level = arg;
      return base;
    }
    var out = {};
    if (arg.level) out.level = arg.level;
    if (arg.focus) out.focus = arg.focus;
    if (arg.memorizeFirst) out.memorizeFirst = true;
    return out;
  }

  function start(arg, fromGate) {
    if (state.busy) return;
    var payload = buildStartPayload(arg);
    if (payload.focus) state.lastStartOpts = payload;
    else if (!arg) state.lastStartOpts = null;
    if (fromGate === true) payload.fromGate = true;
    state.busy = true;
    app.request('/api/quiz/start', payload, function (error, result) {
      state.busy = false;
      if (error) {
        showRetry(error);
        return;
      }
      app.clearRound(); // 新的一轮 / 锁屏：上一组题的恢复点作废（下面真的出题时会重新保存）
      state.learning = result.status || state.learning;
      if (result.study) state.study = result.study;
      app.pill();
      if (result.wrongEmpty) {
        app.toast(T('quiz.wrongEmptyToast'));
        app.loadState(function () {
          if (app.isHubAvailable()) app.renderHub();
        });
        if (app.isHubAvailable()) app.renderHub();
        return;
      }
      if (result.dueEmpty) {
        app.toast(T('quiz.dueEmptyToast'));
        app.loadState(function () {
          if (app.isHubAvailable()) app.renderHub();
        });
        if (app.isHubAvailable()) app.renderHub();
        return;
      }
      if (result.videoLesson) {
        state.lockReason = state.learning.reason; state.wasFree = !!state.learning.free;
        app.show('lock'); $('lockTitle').textContent = T('quiz.videoTitle');
        $('lockDesc').textContent = T('quiz.videoDesc', { minutes: Math.ceil(result.videoLesson.remainingSeconds / 60) });
        $('lockNote').textContent = ''; $('lockNote').style.display = 'none';
        $('lockActions').innerHTML = '<button class="btn btn-primary focusable" data-action="watch-lesson">' + T('quiz.videoStart') + '</button>';
        app.focusDefault(); return;
      }
      if (result.chooseLevel) {
        state.lockReason = state.learning.reason; state.wasFree = !!state.learning.free;
        app.show('lock'); $('lockTitle').textContent = T('quiz.chooseLevelTitle');
        $('lockDesc').textContent = ''; $('lockDesc').style.display = 'none';
        $('lockNote').textContent = ''; $('lockNote').style.display = 'none';
        $('lockActions').innerHTML = '';
        result.chooseLevel.forEach(function (value) {
          var button = document.createElement('button');
          button.className = 'btn btn-primary focusable';
          button.textContent = value;
          button.setAttribute('data-action', 'choose-level');
          button.setAttribute('data-level', value);
          $('lockActions').appendChild(button);
        });
        app.focusDefault(); return;
      }
      if (result.heldFeedback) {
        // 兜底：解析内容丢失时不要白屏（主屏会重新取题）
        if (!result.question) { window.setTimeout(function () { start(); }, 800); return; }
        state.awaiting = false; state.reviewed = false;
        state.round = { question: result.question, mode: 'round', answered: 0, target: 1, unknown: true };
        app.show('quiz'); renderQuestion(); state.busy = true; state.feedback = result.result; state.feedback.status = result.status;
        app.showFeedback(state.feedback, result.question, result.question.type === 'text' || result.question.type === 'subjective'); return;
      }
      if (result.pending) return app.pending(result.reviewId);
      if (result.reviewed) return app.reviewed(result);
      state.awaiting = false; state.reviewed = false;
      if (result.studyPhase === 'memorize' && Array.isArray(result.studyCards) && result.studyCards.length > 0) {
        state.round = result;
        var nextIdx = -1;
        for (var ci = 0; ci < result.studyCards.length; ci++) {
          if (!result.studyCards[ci].rated) { nextIdx = ci; break; }
        }
        if (nextIdx < 0) {
          if (result.focus === 'memorize') { app.finishFlashcards(result.studyCards.length); return; }
          nextIdx = 0;
        }
        state.cardIndex = nextIdx;
        state.cardRevealed = false;
        app.show('quiz');
        app.renderStudyCard();
        return;
      }
      if (result.blocked) return app.lock(result.blocked);
      if (result.free && !payload.focus) {
        app.renderHub();
        return;
      }
      if (result.watching && !payload.focus) {
        state.lockReason = '';
        app.show('lock'); $('lockTitle').textContent = T('quiz.unlockedTitle');
        var watchSeconds = (state.learning.remainingSeconds || 0) + (state.learning.freeQuotaSeconds || 0);
        $('lockDesc').textContent = T('quiz.unlockedDesc', { minutes: Math.ceil(watchSeconds / 60) });
        $('lockNote').textContent = '';
        $('lockActions').innerHTML = '<button class="btn btn-primary focusable" data-action="home">' + T('common.backHome') + '</button>' +
          '<button class="btn btn-ghost focusable" data-action="start-study" data-focus="quiz">' + T('quiz.continuePractice') + '</button>';
        app.focusDefault(); return;
      }
      if (!result.question) {
        if (result.quizEmpty) return quizEmpty(result.quizEmptyMessage);
        if (app.isHubAvailable()) { app.renderHub(); return; }
        return quizEmpty(T('quiz.emptyDefault'));
      }
      state.round = result;
      app.show('quiz'); renderQuestion();
    });
  }

  // 题库被家长删空 / 答题范围没有题目：给出明确提示并允许重试，绝不能停在旧题上
  function quizEmpty(message) {
    state.round = null; state.busy = false; app.clearRound();
    showRetry(message || T('quiz.emptyPrompt'));
  }

  // 取题失败和题库为空共用：清掉上一题的进度、标签和配图，只留原因和重试
  function showRetry(message) {
    app.show('quiz');
    if ($('quizCard')) $('quizCard').className = 'quiz-card';
    if ($('qAsk')) $('qAsk').className = 'ask';
    ($('qBody') || $('qText')).textContent = message;
    $('qText').className = 'question long';
    if ($('readAloudBtn')) $('readAloudBtn').style.display = 'none';
    $('qMedia').innerHTML = '';
    if ($('qCardActions')) $('qCardActions').innerHTML = '';
    $('qOptions').className = 'options solo';
    $('qOptions').innerHTML = '<button class="btn btn-primary focusable" data-action="retry">' + T('common.retry') + '</button>';
    app.clearRoundHeader();
    app.focusDefault();
  }

  function renderQuestion() {
    var round = state.round;
    if (round && round.studyPhase === 'memorize') { app.renderStudyCard(); return; }
    var item = round.question;
    app.saveRound(); // 记住当前这组题，App 被系统清掉后还能接着答
    if (window._pendingInput) { state.draft = { nonce: round.nonce, text: window._pendingInput.text || '', drawing: window._pendingInput.drawing || '' }; window._pendingInput = null; }
    else if (!state.draft || state.draft.nonce !== round.nonce) state.draft = { nonce: round.nonce, text: '', drawing: '' };
    state.selected = [];
    var qBody = $('qBody') || $('qText');
    if (window.SOTV_RICH) window.SOTV_RICH(qBody, item.q);
    else qBody.textContent = item.q;
    if ($('quizCard')) $('quizCard').className = 'quiz-card';
    if ($('qCardActions')) $('qCardActions').innerHTML = '';
    app.showRoundProgress(round);
    $('qPool').textContent = round.extraPool > 0 ? T('quiz.extraPoolLeft', { count: round.extraPool }) : '';
    $('qText').className = app.questionClass(item.q);
    if (item.listen) {
      // 听力题只播听力文本：题干和选项一律不进 TTS，否则选项被念出来等于给答案
      if (state.speech && state.speech.autoRead) app.playListen(item);
      else app.nativeCall('stopReading');
    } else if (state.speech && state.speech.autoRead) app.nativeCall('readInLanguage', [app.readText(item), item.language || '']);
    else app.nativeCall('stopReading');
    renderMedia(item);
    var options = $('qOptions'); options.innerHTML = '';
    var longest = 0, optionCount = (item.a || []).length;
    (item.a || []).forEach(function (value) { longest = Math.max(longest, app.textSize(value)); });
    // 5 个以上选项用紧凑排版；只有 1 个选项时铺满一行
    options.className = 'options' + (optionCount > 4 ? ' many' : '') + (optionCount === 1 ? ' solo' : '') + (longest > 22 ? ' wordy' : '');
    if (item.type === 'text' || item.type === 'subjective') {
      if (state.draft && state.draft._qid !== item.id) {
        state.draft._qid = item.id;
        state.draft.handwriteOpen = false;
        if (app.resetInlineHandwrite) app.resetInlineHandwrite();
      }
      var input = document.createElement('textarea'); input.id = 'writtenAnswer'; input.className = 'written-answer';
      input.placeholder = item.type === 'subjective' ? T('quiz.placeholderSubjective') : T('quiz.placeholderText'); input.maxLength = 10000; input.autocomplete = 'off'; input.rows = 4;
      input.value = state.draft.text;
      input.oninput = function () { state.draft.text = input.value; };
      if (app.isTv()) {
        // 遥控器无法直接在网页输入框里打字：按 OK 打开原生输入框（可调出系统输入法 / 语音）
        input.readOnly = true; input.className += ' focusable'; input.setAttribute('data-action', 'type-answer');
        input.placeholder = T('quiz.placeholderTvOk');
      } else if (state.draft.handwriteOpen) {
        input.style.display = 'none';
      }
      options.appendChild(input);
      if (app.isTv()) {
        // 已有草稿时 placeholder 不显示，操作方法必须常驻可见
        var hint = document.createElement('div'); hint.className = 'tv-input-hint';
        hint.textContent = T('quiz.tvInputHint');
        options.appendChild(hint);
        var tvActions = document.createElement('div'); tvActions.className = 'answer-actions';
        if (app.canVoice()) {
          var voiceBtn = document.createElement('button'); voiceBtn.className = 'btn btn-ghost focusable';
          voiceBtn.setAttribute('data-action', 'voice'); voiceBtn.textContent = T('quiz.tvVoiceBtn');
          tvActions.appendChild(voiceBtn);
        }
        addSubmit(tvActions, T('quiz.submitBtn'));
        options.appendChild(tvActions);
      } else {
        var hwBox = document.createElement('div');
        hwBox.id = 'inlineHandwriteBox';
        hwBox.className = 'inline-handwrite';
        hwBox.style.display = state.draft.handwriteOpen ? '' : 'none';
        hwBox.innerHTML = '<div class="inline-hw-bar"><span class="inline-hw-title">' + T('quiz.hwTitle') + '</span>' +
          '<div class="inline-hw-tools"><button type="button" class="inline-hw-btn focusable" data-action="hw-undo">' + T('quiz.hwUndo') + '</button>' +
          '<button type="button" class="inline-hw-btn focusable" data-action="hw-clear">' + T('quiz.hwClear') + '</button></div></div>' +
          '<canvas id="inlineHandwriteCanvas" class="inline-hw-canvas"></canvas>';
        options.appendChild(hwBox);
        var previewWrap = document.createElement('div');
        previewWrap.id = 'inlineDrawingWrap';
        previewWrap.className = 'drawing-preview-wrap';
        var showPreview = !!(state.draft.drawing && !state.draft.handwriteOpen);
        previewWrap.style.display = showPreview ? '' : 'none';
        var preview = document.createElement('img');
        preview.id = 'inlineDrawingPreview';
        preview.className = 'drawing-preview';
        preview.alt = T('quiz.hwPreviewAlt');
        if (showPreview) preview.src = state.draft.drawing;
        else preview.style.display = 'none';
        previewWrap.appendChild(preview);
        var clearDrawingBtn = document.createElement('button');
        clearDrawingBtn.type = 'button';
        clearDrawingBtn.id = 'clearDrawingBtn';
        clearDrawingBtn.className = 'inline-hw-btn focusable drawing-clear-btn';
        clearDrawingBtn.setAttribute('data-action', 'clear-drawing');
        clearDrawingBtn.textContent = T('quiz.clearDrawing');
        previewWrap.appendChild(clearDrawingBtn);
        options.appendChild(previewWrap);
        var photoInput = document.createElement('input');
        photoInput.type = 'file';
        photoInput.id = 'photoAnswerInput';
        photoInput.accept = 'image/*';
        photoInput.setAttribute('capture', 'environment');
        photoInput.style.display = 'none';
        options.appendChild(photoInput);
        var actions = document.createElement('div'); actions.className = 'answer-actions';
        var inlineVoice = document.createElement('button');
        inlineVoice.id = 'voiceInputBtn';
        inlineVoice.className = 'btn btn-ghost focusable';
        inlineVoice.setAttribute('data-action', 'voice');
        inlineVoice.textContent = T('quiz.voiceInput');
        actions.appendChild(inlineVoice);
        var hwToggle = document.createElement('button');
        hwToggle.id = 'handwriteToggleBtn';
        hwToggle.className = 'btn btn-ghost focusable';
        hwToggle.setAttribute('data-action', 'handwrite');
        hwToggle.textContent = state.draft.handwriteOpen ? T('quiz.textInput') : T('quiz.handwriteInput');
        actions.appendChild(hwToggle);
        var photoBtn = document.createElement('button');
        photoBtn.id = 'photoInputBtn';
        photoBtn.className = 'btn btn-ghost focusable';
        photoBtn.setAttribute('data-action', 'photo');
        photoBtn.textContent = T('quiz.photoInput');
        actions.appendChild(photoBtn);
        addSubmit(actions, T('quiz.submitBtn'));
        options.appendChild(actions);
        if (app.bindPhotoInput) app.bindPhotoInput();
        if (state.draft.handwriteOpen && app.bindHandwriteCanvas) {
          app.bindHandwriteCanvas();
          window.setTimeout(app.redrawInlineHandwrite, 0);
        }
      }
    } else {
      item.a.forEach(function (value, index) {
        var button = document.createElement('button'); button.className = 'option focusable';
        button.setAttribute('data-opt', index);
        var letter = document.createElement('span'); letter.className = 'letter'; letter.textContent = String.fromCharCode(65 + index);
        var body = document.createElement('span'); body.className = 'opt-body';
        button.appendChild(letter); button.appendChild(body); options.appendChild(button);
        var optImg = Array.isArray(item.optionImages) ? item.optionImages[index] : '';
        if (optImg && app.MEDIA_SRC_RE.test(optImg)) {
          var img = document.createElement('img'); img.className = 'opt-image' + (app.isSvgSrc(optImg) ? ' is-svg' : ''); img.src = optImg; img.alt = T('common.optionLabel', { letter: String.fromCharCode(65 + index) });
          img.onload = function () { window.setTimeout(fitQuiz, 0); };
          body.appendChild(img);
        }
        if (String(value || '').trim()) {
          var label = document.createElement('span'); label.className = 'opt-text';
          body.appendChild(label);
          if (window.SOTV_RICH) window.SOTV_RICH(label, value); else label.textContent = value;
        }
        // 行尾的勾：多选选上时出现，答完用来标对错
        var check = document.createElement('span'); check.className = 'opt-check'; check.innerHTML = MARKS.right;
        button.appendChild(check);
      });
      if (item.type === 'multiple') addSubmit(options, T('quiz.confirmMultiBtn'));
      if (window.SOTV_MATH) window.SOTV_MATH(options);
    }
    // 「朗读」跟在题干后面，不混进选项区，避免遥控器在选项之间误选
    var readAloudBtn = $('readAloudBtn');
    if (readAloudBtn) {
      readAloudBtn.className = 'btn btn-ghost focusable read-aloud-btn';
      readAloudBtn.style.display = app.canRead() ? '' : 'none';
    }
    app.focusDefault();
    // #141：排版要等公式 / 图片渲染完再量；这一步不会改变正常字号下的显示
    window.setTimeout(fitQuiz, 0);
    app.markQuestionRendered(round.nonce || (round.id + ':' + (round.answered || 0) + ':' + (item.id || '')));
  }

  // #141：电视上系统字体被调大、或家长把「学习页字号」调大后，整页会超出屏幕。
  // 先按原样量一次；放不下就换两档更紧凑的排版；还放不下就让 #stage 滚动。
  var FIT_STEPS = ['', ' compact', ' compact compact-2'];
  var fitStep = 0;
  function fitQuiz() {
    var wrap = document.querySelector('#screen-quiz .quiz-wrap');
    if (!wrap) return;
    if (!app.isTv() || !state.round || state.screen !== 'quiz') { wrap.className = 'quiz-wrap'; return; }
    // 答完只会再收紧，不往回放大，免得孩子刚看完的选项突然变样
    for (var i = state.feedback ? fitStep : 0; i < FIT_STEPS.length; i++) {
      fitStep = i;
      wrap.className = 'quiz-wrap' + FIT_STEPS[i];
      if ($('stage').scrollHeight <= $('stage').clientHeight + 1) return;
    }
  }

  function renderMedia(item) {
    var box = $('qMedia'), shown = 0; box.innerHTML = '';
    var list = [], seen = {};
    if (Array.isArray(item.images)) item.images.forEach(function (u) { if (u && !seen[u]) { seen[u] = true; list.push(u); } });
    if (item.image && !seen[item.image]) list.unshift(item.image);
    list.forEach(function (src) {
      if (app.MEDIA_SRC_RE.test(src)) {
        shown++;
        var image = document.createElement('img');
        image.src = src; image.alt = T('common.questionMediaAlt');
        image.className = 'question-media-image' + (list.length > 1 ? ' is-multi' : '') + (app.isSvgSrc(src) ? ' is-svg' : '');
        image.onload = function () { window.setTimeout(fitQuiz, 0); };
        box.appendChild(image);
      }
    });
    // 有配图时电视上图在左、题目在右
    $('qAsk').className = 'ask' + (shown ? ' has-image' : '');
    if (item.audio && /^(\/api\/media\/|https?:\/\/)/.test(item.audio)) {
      if (window.SOTVNative) { var play = document.createElement('button'); play.className = 'btn btn-ghost focusable'; play.setAttribute('data-action', 'play-audio'); play.textContent = '播放题目音频'; box.appendChild(play); }
      else { var audio = document.createElement('audio'); audio.src = item.audio; audio.controls = true; audio.className = 'focusable'; audio.preload = 'none'; box.appendChild(audio); }
    }
    // 听力题：不摆音频文件，点按钮让设备朗读 listen（listenTimes 次为上限）
    if (item.listen && !item.audio) {
      var left = app.listenLeft(item);
      var listenBtn = document.createElement('button');
      listenBtn.id = 'listenBtn';
      listenBtn.className = 'btn btn-ghost' + (left > 0 ? ' focusable' : ' answered');
      listenBtn.textContent = left > 0 ? '▶ 播放听力（还可播 ' + left + ' 次）' : '听力已播放完';
      listenBtn.disabled = left <= 0;
      if (window.SOTVNative) listenBtn.setAttribute('data-action', 'play-listen');
      else listenBtn.onclick = function () { app.playListen(item); };
      box.appendChild(listenBtn);
    }
  }

  function addSubmit(parent, value) {
    var button = document.createElement('button'); button.className = 'btn btn-primary focusable answer-submit';
    button.setAttribute('data-action', 'submit'); button.textContent = value; parent.appendChild(button);
  }

  app.MARKS = MARKS;
  app.buildStartPayload = buildStartPayload;
  app.start = start;
  app.quizEmpty = quizEmpty;
  app.renderQuestion = renderQuestion;
  app.fitQuiz = fitQuiz;
  app.renderMedia = renderMedia;
  app.addSubmit = addSubmit;
})();
