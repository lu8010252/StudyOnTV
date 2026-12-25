(function () {
  'use strict';
  var app = window.SOTVApp;
  var $ = app.$;
  var state = app.state;
  var T = function (k, p) { return window.SOTV_T ? window.SOTV_T(k, p) : k; };
  // 课本主题里圈住分数的红笔；其他主题不显示
  var PEN_RING = '<svg class="pen-ring" viewBox="0 0 400 200" preserveAspectRatio="none" fill="none" stroke="currentColor" stroke-width="4" stroke-linecap="round"><path vector-effect="non-scaling-stroke" d="M250 14C120 2 14 44 12 104C10 168 120 194 220 190C330 186 392 144 388 92C384 40 290 10 170 22"/></svg>';

  /**
   * 把整句文案里的数字单独突出。各语言数字位置不同，不能拆成「标签 + 数字」两段翻译，
   * 所以先用占位符取整句，再在占位处换成 <b>。
   */
  function emphasize(el, key, values, plain) {
    var params = {}, names = [], name;
    for (name in plain || {}) if (plain.hasOwnProperty(name)) params[name] = plain[name];
    for (name in values) if (values.hasOwnProperty(name)) { params[name] = '\u0001' + names.length + '\u0001'; names.push(name); }
    var parts = T(key, params).split('\u0001');
    el.innerHTML = '';
    for (var i = 0; i < parts.length; i++) {
      if (!parts[i]) continue;
      var piece = document.createElement(i % 2 ? 'b' : 'span');
      piece.textContent = i % 2 ? values[names[+parts[i]]] : parts[i].trim();
      if (piece.textContent) el.appendChild(piece);
    }
  }

  /** 数字从 0 涨到位，约 0.7 秒；系统开了「减少动态效果」就直接给结果。 */
  function countUp(el, value) {
    var still = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    if (!el || still || !(value > 1) || value !== Math.floor(value)) return;
    var steps = Math.min(14, value), step = 0;
    el.textContent = 0;
    (function tick() {
      step++;
      el.textContent = Math.round(value * step / steps);
      if (step < steps) window.setTimeout(tick, 50);
    })();
  }

  function clearResult() { if ($('resultFigure')) $('resultFigure').innerHTML = ''; }

  function drawFigure(opts) {
    var won = opts.minutes > 0, value = won ? opts.minutes : opts.done;
    if (!won && !(opts.total > 0)) return;
    var sum = document.createElement('div');
    if (won) emphasize(sum, 'feedback.rewardMinutes', { minutes: value });
    else if (opts.cards) emphasize(sum, 'card.count', { count: value });
    else sum.innerHTML = '<b>' + value + '</b><span>/ ' + opts.total + '</span>';
    // 小数分钟和三位数放不下大字
    sum.className = 'sum' + (String(value).length > 2 ? ' is-wide' : '');
    sum.insertAdjacentHTML('beforeend', PEN_RING);
    if ($('resultFigure')) $('resultFigure').appendChild(sum);
    document.body.className += ' on-result';
    countUp(sum.querySelector('b'), value);
  }

  /**
   * 一组结束。大数字写换到几分钟，没有时间奖励就写答对几题；没通过也如实给出成绩。
   * @param opts {title, done, total, passed, minutes, desc, cards}
   */
  function showRoundResult(opts) {
    app.show('lock');
    $('lockTitle').textContent = opts.title;
    drawFigure(opts);
    var note = $('lockNote'), desc = $('lockDesc'), days = (state.study && state.study.streakDays) || 0;
    desc.textContent = opts.desc && !(opts.minutes > 0) ? opts.desc : '';
    desc.style.display = desc.textContent ? '' : 'none';
    note.className = 'lock-note is-result'; note.innerHTML = '';
    if (opts.minutes > 0 && opts.total > 0) addScore(note, 'feedback.score', { done: opts.done }, { total: opts.total });
    if (opts.passed && days > 1) addScore(note, 'hub.streak', { days: days });
    note.style.display = note.textContent ? '' : 'none';
  }

  function addScore(note, key, values, plain) {
    var part = document.createElement('span');
    emphasize(part, key, values, plain);
    note.appendChild(part);
  }

  /** 最后一题的结果还没并进本地轮次，这里补上，结束页才不会少算一题。 */
  function finalScore(round, result) {
    if (!round || round.unknown || !round.target) return { done: 0, total: 0 };
    var counted = round.extra ? 0 : 1;
    return { done: (round.correct || 0) + (result.correct ? counted : 0), total: (round.answered || 0) + counted };
  }

  app.emphasize = emphasize;
  app.clearResult = clearResult;
  app.showRoundResult = showRoundResult;
  app.finalScore = finalScore;
})();
