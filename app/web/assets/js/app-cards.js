(function () {
  'use strict';
  var app = window.SOTVApp;
  var $ = app.$;
  var state = app.state;
  var rt = app.rt;
  var T = function (k, p) { return window.SOTV_T ? window.SOTV_T(k, p) : k; };

  function formatCardAnswerFallback(card) {
    if (!card) return '';
    if (card.answerDisplay) return card.answerDisplay;
    if (card.type === 'subjective') return card.modelAnswer || '';
    if (card.type === 'text' && Array.isArray(card.answers)) return card.answers.join(' / ');
    if (Array.isArray(card.a)) {
      if (card.type === 'multiple' && Array.isArray(card.correctIndices)) {
        return card.correctIndices.map(function (i) { return app.formatOptionAnswer(card, i); }).join('　');
      }
      if (typeof card.k === 'number') return app.formatOptionAnswer(card, card.k);
    }
    return '';
  }

  function renderStudyCard() {
    var round = state.round;
    if (!round || !Array.isArray(round.studyCards) || !round.studyCards.length) {
      if (app.isHubAvailable()) app.renderHub(); else app.quizEmpty();
      return;
    }
    app.hideFeedback();
    var cards = round.studyCards;
    var idx = Math.max(0, Math.min(state.cardIndex || 0, cards.length - 1));
    state.cardIndex = idx;
    var card = cards[idx];
    var qBody = $('qBody') || $('qText');
    if (window.SOTV_RICH) window.SOTV_RICH(qBody, card.q);
    else qBody.textContent = card.q;
    app.showCardProgress(idx, cards.length);
    document.body.className = 'on-quiz on-study';
    if ($('quizCard')) $('quizCard').className = 'quiz-card is-flash has-' + Math.min(2, cards.length - idx - 1) + (state.cardRevealed ? ' is-back' : '');
    $('qText').className = app.questionClass(card.q);
    app.renderMedia(card);
    if (!state.cardRevealed) {
      if (card.listen && state.speech && state.speech.autoRead) app.playListen(card);
      else if (state.speech && state.speech.autoRead) app.nativeCall('readInLanguage', [app.speakable(card.q), card.language || '']);
      else app.nativeCall('stopReading');
    }

    var options = $('qOptions'), actions = $('qCardActions') || options;
    options.innerHTML = '';
    if (actions !== options) actions.innerHTML = '';
    options.className = 'options solo';

    // 翻面后答案已写出完整选项，再留着其余选项只会干扰记忆；图片选项的答案只有字母，仍要对照着看
    var keepChoices = !state.cardRevealed || (Array.isArray(card.optionImages) && card.optionImages.some(Boolean));
    if (keepChoices && Array.isArray(card.a) && card.a.length > 0 && card.type !== 'boolean') {
      var preview = document.createElement('div');
      preview.className = 'study-choices-preview';
      options.appendChild(preview);
      card.a.forEach(function (val, i) {
        var row = document.createElement('div');
        row.className = 'study-choice-item';
        var ltr = document.createElement('span');
        ltr.className = 'study-choice-letter';
        ltr.textContent = String.fromCharCode(65 + i) + '.';
        var body = document.createElement('div');
        body.className = 'opt-body';
        row.appendChild(ltr);
        row.appendChild(body);
        preview.appendChild(row);
        var optImg = Array.isArray(card.optionImages) ? card.optionImages[i] : '';
        if (optImg && app.MEDIA_SRC_RE.test(optImg)) {
          var img = document.createElement('img');
          img.className = 'opt-image' + (app.isSvgSrc(optImg) ? ' is-svg' : '');
          img.src = optImg;
          img.alt = T('common.optionLabel', { letter: String.fromCharCode(65 + i) });
          img.onload = function () { window.setTimeout(app.fitQuiz, 0); };
          body.appendChild(img);
        }
        if (String(val || '').trim()) {
          var txt = document.createElement('span');
          txt.className = 'opt-text';
          body.appendChild(txt);
          if (window.SOTV_RICH) window.SOTV_RICH(txt, val); else txt.textContent = val;
        }
      });
    }

    if (!state.cardRevealed) {
      var frontRow = document.createElement('div');
      frontRow.className = 'study-reveal-row';
      var revealBtn = document.createElement('button');
      revealBtn.className = 'btn btn-primary focusable';
      revealBtn.setAttribute('data-action', 'reveal-card');
      revealBtn.textContent = app.isTv() ? T('card.revealTv') : T('card.reveal');
      frontRow.appendChild(revealBtn);
      if (idx > 0 && round.focus !== 'memorize') {
        var prevFront = document.createElement('button');
        prevFront.className = 'btn btn-ghost focusable';
        prevFront.setAttribute('data-action', 'prev-card');
        prevFront.textContent = T('card.prev');
        frontRow.appendChild(prevFront);
      }
      actions.appendChild(frontRow);
    } else {
      var backBox = document.createElement('div');
      backBox.className = 'study-card-back';
      options.appendChild(backBox);
      var ansStr = formatCardAnswerFallback(card), ansSize = app.textSize(ansStr);
      var ansBody = document.createElement('div');
      ansBody.className = 'study-back-answer' + (ansSize > 22 ? ' longer' : ansSize > 6 ? ' long' : '');
      backBox.appendChild(ansBody);
      if (window.SOTV_RICH) window.SOTV_RICH(ansBody, ansStr || T('card.seeTipBelow'));
      else ansBody.textContent = ansStr || T('card.seeTipBelow');

      if (card.tip && String(card.tip).trim()) {
        var tipBody = document.createElement('div');
        tipBody.className = 'study-back-tip';
        backBox.appendChild(tipBody);
        if (window.SOTV_RICH) window.SOTV_RICH(tipBody, card.tip);
        else tipBody.textContent = card.tip;
      }

      if (round.focus === 'memorize') {
        var iv = card.intervals || {};
        var rates = [
          { q: 1, cls: 'rate-again', title: T('card.rateAgain'), sub: iv.again || T('card.interval10m') },
          { q: 3, cls: 'rate-hard', title: T('card.rateHard'), sub: iv.hard || T('card.interval1d') },
          { q: 4, cls: 'rate-good', title: T('card.rateGood'), sub: iv.good || T('card.interval3d') },
          { q: 5, cls: 'rate-easy', title: T('card.rateEasy'), sub: iv.easy || T('card.interval7d') }
        ];
        var rateGrid = document.createElement('div');
        rateGrid.className = 'anki-rate-grid';
        rates.forEach(function (r) {
          var b = document.createElement('button');
          b.className = 'btn btn-ghost focusable anki-rate-btn ' + r.cls;
          b.setAttribute('data-action', 'rate-card');
          b.setAttribute('data-quality', String(r.q));
          var t1 = document.createElement('span');
          t1.className = 'rate-title';
          t1.textContent = r.title;
          var t2 = document.createElement('span');
          t2.className = 'rate-sub';
          t2.textContent = r.sub;
          b.appendChild(t1);
          b.appendChild(t2);
          rateGrid.appendChild(b);
        });
        actions.appendChild(rateGrid);
      } else {
        var navRow = document.createElement('div');
        navRow.className = 'memorize-nav-row';
        var isLast = idx + 1 >= cards.length;
        var nextBtn = document.createElement('button');
        nextBtn.className = 'btn btn-primary focusable';
        nextBtn.setAttribute('data-action', isLast ? 'finish-memorize' : 'next-card');
        nextBtn.textContent = isLast ? T('card.finishMemorize') : T('card.nextCard');
        navRow.appendChild(nextBtn);
        if (idx > 0) {
          var prevBtn = document.createElement('button');
          prevBtn.className = 'btn btn-ghost focusable';
          prevBtn.setAttribute('data-action', 'prev-card');
          prevBtn.textContent = T('card.prev');
          navRow.appendChild(prevBtn);
        }
        actions.appendChild(navRow);
      }
    }

    if (window.SOTV_MATH) window.SOTV_MATH(options);
    var readAloudBtn = $('readAloudBtn');
    if (readAloudBtn) {
      readAloudBtn.className = 'btn btn-ghost focusable read-aloud-btn';
      readAloudBtn.style.display = app.canRead() ? '' : 'none';
    }
    if (state.cardRevealed && round.focus === 'memorize' && app.isTv()) {
      // 默认把焦点落在「良好」上，按 OK 即可顺畅翻下一张，左右可切换重来 / 困难 / 简单
      var fList = app.focusables();
      var goodIdx = 0;
      for (var fi = 0; fi < fList.length; fi++) {
        if (fList[fi].getAttribute('data-quality') === '4') { goodIdx = fi; break; }
      }
      app.setFocus(goodIdx);
    } else {
      app.focusDefault();
    }
    window.setTimeout(app.fitQuiz, 0);
    if (app.markQuestionRendered) app.markQuestionRendered();
  }

  function finishFlashcards(count) {
    app.nativeCall('stopReading');
    if (app.playSound) app.playSound('clear');
    state.round = null;
    app.clearRound();
    app.loadState();
    app.showRoundResult({ title: T('card.doneTitle'), done: count, total: count, passed: true, cards: true });
    $('lockActions').innerHTML =
      (app.isHubAvailable() ? '<button class="btn btn-primary focusable" data-action="back-hub">' + T('common.backHub') + '</button>' : '') +
      '<button class="btn ' + (app.isHubAvailable() ? 'btn-ghost' : 'btn-primary') + ' focusable" data-action="start-study" data-focus="memorize">' + T('card.anotherRound') + '</button>' +
      (app.isPureStudyMode() || (state.learning && state.learning.canExit) ? '<button class="btn btn-ghost focusable" data-action="home">' + T('common.backHome') + '</button>' : '');
    app.focusDefault();
  }

  function revealCard() {
    if (app.questionInputBlocked && app.questionInputBlocked()) return;
    state.cardRevealed = true;
    renderStudyCard();
    if (state.speech && state.speech.autoRead && state.round && state.round.studyCards) {
      var curCard = state.round.studyCards[state.cardIndex || 0];
      if (curCard) {
        var cardParts = [];
        if (app.readScope() === 'questionOptionsAnswer') {
          var spAns = app.speakable(formatCardAnswerFallback(curCard));
          if (spAns) cardParts.push('正确答案：' + spAns);
        }
        var spTip = curCard.tip ? app.speakable(curCard.tip) : '';
        if (spTip) cardParts.push('解析：' + spTip);
        if (cardParts.length) app.nativeCall('readInLanguage', [cardParts.join('。'), curCard.language || '']);
      }
    }
  }

  function prevCard() {
    if (!state.round || !state.round.studyCards || state.cardIndex <= 0) return;
    state.cardIndex -= 1;
    state.cardRevealed = false;
    renderStudyCard();
  }

  function nextCard() {
    if ((app.questionInputBlocked && app.questionInputBlocked()) || !state.round || !state.round.studyCards || state.cardIndex + 1 >= state.round.studyCards.length) return;
    state.cardIndex += 1;
    state.cardRevealed = false;
    renderStudyCard();
  }

  function rateCard(el) {
    if (state.busy || (app.questionInputBlocked && app.questionInputBlocked()) || !state.round || !state.round.studyCards) return;
    var reqRoundId = state.round.id;
    var rCard = state.round.studyCards[state.cardIndex || 0];
    var quality = +el.getAttribute('data-quality') || 4;
    var totalCards = state.round.studyCards.length;
    state.busy = true;
    app.request('/api/quiz/rate', { roundId: reqRoundId, qid: rCard ? rCard.id : '', quality: quality }, function (error, result) {
      state.busy = false;
      if (!state.round || state.round.id !== reqRoundId || state.screen !== 'quiz') return;
      if (error) { app.toast(error); return; }
      if (result && result.study) state.study = result.study;
      if (result && Array.isArray(result.studyCards)) state.round.studyCards = result.studyCards;
      if ((result && result.finished) || state.cardIndex + 1 >= state.round.studyCards.length) {
        finishFlashcards(totalCards);
      } else {
        state.cardIndex += 1;
        state.cardRevealed = false;
        renderStudyCard();
      }
    });
  }

  function finishMemorize() {
    if (state.busy || (app.questionInputBlocked && app.questionInputBlocked()) || !state.round) return;
    var memRoundId = state.round.id;
    state.busy = true;
    app.request('/api/quiz/memorized', { roundId: memRoundId }, function (error, response) {
      state.busy = false;
      if (!state.round || state.round.id !== memRoundId || state.screen !== 'quiz') return;
      if (error) { app.toast(error); return; }
      var nextRound = (response && response.round) ? response.round : response;
      if (nextRound && nextRound.status) state.learning = nextRound.status;
      if (nextRound && nextRound.question) {
        state.round = nextRound;
        state.cardIndex = 0;
        state.cardRevealed = false;
        app.show('quiz');
        app.renderQuestion();
        app.toast(T('card.startQuizToast'));
      } else if (app.isHubAvailable()) {
        app.renderHub();
      } else {
        app.start();
      }
    });
  }

  function readCardAloud() {
    if (!state.round || state.round.studyPhase !== 'memorize' || !state.round.studyCards) return false;
    var mCard = state.round.studyCards[state.cardIndex || 0];
    if (mCard) {
      if (mCard.listen && !state.cardRevealed) {
        if (!app.playListen(mCard)) app.toast(T('quiz.listenExhausted', { cap: app.listenCap(mCard) }));
        return true;
      }
      var cardSpoken = mCard.listen ? '' : app.speakable(mCard.q);
      if (state.cardRevealed) {
        var cardAns = app.speakable(formatCardAnswerFallback(mCard));
        if (cardAns) cardSpoken += (cardSpoken ? '。' : '') + '正确答案：' + cardAns;
        if (mCard.tip) cardSpoken += (cardSpoken ? '。' : '') + '解析：' + app.speakable(mCard.tip);
      }
      if (cardSpoken) {
        rt.lastListenAttempt = null;
        app.nativeCall('readInLanguage', [cardSpoken, mCard.language || '']);
      }
    }
    return true;
  }

  app.formatCardAnswerFallback = formatCardAnswerFallback;
  app.renderStudyCard = renderStudyCard;
  app.finishFlashcards = finishFlashcards;
  app.revealCard = revealCard;
  app.prevCard = prevCard;
  app.nextCard = nextCard;
  app.rateCard = rateCard;
  app.finishMemorize = finishMemorize;
  app.readCardAloud = readCardAloud;
})();
