(function () {
  'use strict';
  var app = window.SOTVApp;
  var $ = app.$;
  var T = function (k, p) { return window.SOTV_T ? window.SOTV_T(k, p) : k; };

  function setHeader(index, total) {
    $('qIndex').textContent = index; $('qTotal').textContent = total;
    app.syncQuizExit();
  }

  function setTag(id, text) {
    $(id).textContent = text || '';
    $(id).style.display = text ? '' : 'none';
  }

  function setTags(mode, kind) {
    setTag('qMode', mode); setTag('qKind', kind);
    $('qTags').style.display = mode || kind ? '' : 'none';
  }

  function clearRoundHeader() {
    $('qPool').textContent = '';
    setHeader('', ''); setTags('', '');
  }

  function showRoundProgress(round) {
    // 恢复「正在看解析」时拿不到真实轮次，宁可不显示也不给假进度
    if (round.unknown) { clearRoundHeader(); return; }
    var answered = round.answered || 0, streak = round.mode === 'streak';
    var index = round.mode === 'count' ? round.correct || 0 : streak ? round.streak || 0 : round.mode === 'practice' ? answered + 1 : Math.min(answered + 1, round.target);
    setHeader(index, round.mode === 'practice' ? T('quiz.unitQuestion') : '/ ' + round.target);
    setTags(round.extra ? T('quiz.extraMode') : streak ? T('quiz.streakCount', { count: round.streak || 0 }) : '',
      round.question && round.question.type === 'multiple' ? T('quiz.multiHint') : '');
  }

  function showCardProgress(index, total) {
    $('qPool').textContent = '';
    setHeader(index + 1, '/ ' + total); setTags('', '');
  }

  /** 题目区在「问」和「给结果」之间切换。手机上长题目可能已经滑走，答完带回顶部看对错。 */
  function setAnswered(answered) {
    var ask = $('qAsk'), base = ask.className.replace(/ ?is-answered/g, '');
    ask.className = answered ? base + ' is-answered' : base;
    if (!answered) return;
    if (app.isTv()) { $('stage').scrollTop = 0; app.fitQuiz(); } else window.scrollTo(0, 0);
  }

  /** 按字数决定题目字号。汉字比字母宽一倍，直接数字符会把英文题缩得太小。 */
  function textSize(text) {
    var plain = app.speakable(text), width = 0;
    for (var i = 0; i < plain.length; i++) width += plain.charCodeAt(i) > 0x2E7F ? 1 : 0.55;
    return width;
  }
  function questionClass(text) {
    var width = textSize(text);
    return 'question' + (width > 72 ? ' longer' : width > 38 ? ' long' : '');
  }

  app.clearRoundHeader = clearRoundHeader;
  app.showRoundProgress = showRoundProgress;
  app.showCardProgress = showCardProgress;
  app.setAnswered = setAnswered;
  app.textSize = textSize;
  app.questionClass = questionClass;
})();
