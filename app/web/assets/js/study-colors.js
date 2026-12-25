(function () {
  'use strict';
  /**
   * 学习页配色。由三个设置决定：深浅、颜色、主题，都在家长面板「规则 → 学习页外观」里换。
   * 老电视 WebView（Android 5/6）不认 CSS 变量，所以由脚本把实际色值写进一个 <style>：
   * 尺寸和排版在 tv.css / features.css / study-looks.css，颜色只在这里，电视和触屏走同一条路。
   * 放在 <head> 里先于页面内容执行，并记住上次的选择，打开时不会闪一下默认样子。
   *
   * 实色只给主按钮。遥控器停在哪用外圈（ring），选中用勾，对错用勾叉加描边，
   * 三件事各用各的画法，孩子不会把「停在这」看成「选了这个」。
   */
  // page 页面，tint 彩底白卡的页面底色，ring 遥控器外圈，main/on 主按钮，mainInk 彩色文字
  var TOKENS = 'page tint text sub ring main on mainInk'.split(' ');
  // 每种颜色两行：浅色、深色，顺序同 TOKENS。文字与底色对比均在 4.5:1 以上
  var COLORS = {
    green: [
      '#FFFFFF #CCE2CE #2C392D #5A695C #2F7A4E #2F7A4E #FFFFFF #256A3E',
      '#151C15 #28372B #EAF0EB #ADBAAE #8EC79D #8EC79D #151C15 #A1D7AE'
    ],
    teal: [
      '#FFFFFF #C2E3DF #243A38 #536A68 #22817E #22817E #FFFFFF #0D6866',
      '#111C1B #203836 #E7F1F0 #A7BBB8 #71C9C5 #71C9C5 #111C1B #87D8D5'
    ],
    blue: [
      '#FFFFFF #CBD9F0 #28344D #5C6982 #4272CC #4272CC #FFFFFF #3560B3',
      '#161E32 #29354F #EEF2F9 #A9B5CC #8FB0EA #8FB0EA #161E32 #9DBBF0'
    ],
    violet: [
      '#FFFFFF #DFD6EE #383241 #686172 #7E62AC #7E62AC #FFFFFF #644C8A',
      '#1B1820 #353040 #F0EDF4 #B9B3C2 #BFABE6 #BFABE6 #1B1820 #CFBCF4'
    ],
    clay: [
      '#FFFFFF #ECD7C3 #403326 #706254 #AA593C #AA593C #FFFFFF #89452D',
      '#1F1812 #3F2F26 #F3EDE8 #C0B3A8 #E7A58E #E7A58E #1F1812 #F5B6A0'
    ],
    honey: [
      '#FFFFFF #E5DAC1 #3C3425 #6C6453 #B17F21 #EAB358 #33260B #785307',
      '#1D1911 #3B3121 #F1EEE7 #BCB5A6 #D6B178 #DBA751 #33260B #E4C18C'
    ],
    mono: [
      '#FFFFFF #DEDEDE #111111 #5E5E5E #000000 #000000 #FFFFFF #000000',
      '#000000 #262626 #F2F2F2 #A8A8A8 #EDEDED #EDEDED #000000 #F2F2F2'
    ]
  };
  // 答题对错和闪卡自评不随主色变，只分深浅
  var STATES = {
    light: { right: '#2F8F5B', wrong: '#C9643A', onState: '#FFFFFF', again: '#9E4334', hard: '#8A5410', good: '#226849', pen: '#C2502F' },
    dark: { right: '#6CC493', wrong: '#EF9A74', onState: '#16201A', again: '#F0B3A7', hard: '#F3D58A', good: '#B5DDC9', pen: '#EE8E72' }
  };
  // 主色本身偏橙时，橙色的「答错」会和它混在一起，改用玫红
  var ROSE = { light: { wrong: '#BF4660' }, dark: { wrong: '#F0909F' } };
  // 左题右答和课本用固定的暖灰、米白纸色；黑白配色不铺纸色，保持纯白纯黑
  var PAPER = {
    split: { light: ['#F5F4F0', '#FFFFFF'], dark: ['#171916', '#2A2E28'] },
    book: { light: ['#FBF8F0', '#FFFDF7'], dark: ['#1B1A16', '#26241E'] }
  };
  var STYLES = ['lines', 'split', 'cards', 'book'];

  var RULES = [
    'html{color-scheme:$mode}',
    'body,.bg{background:$page;color:$text}',
    '.pill,.clock,.counter,.hub-stat,.hub-subtitle,.hub-card-count,.lock-desc,.lock-note,.pool-status,.tv-input-hint,.study-back-tip,.fb-tip,.is-answered .question,.is-back .question,.rate-sub,.sum,.dict-badge,.dict-sub,.dict-ans-count{color:$sub}',
    '.counter b,.hub-stat b,.hub-card-count b,.lock-note b{color:$text}',
    '.quiz-tag,.study-back-answer,.study-choice-letter,.option .letter,.dict-ans-num,.dict-icon,.sum b{color:$mainInk}',
    // 按钮
    '.btn{background:$btn;color:$text;border-color:$btnLine}',
    '.btn.top-nav-btn{background:transparent;border-color:transparent}',
    '.btn-primary,.hub-card-go{background:$main;color:$on;border-color:$main}',
    // 遥控器停在哪：离开边缘的一圈。老 WebView 的 outline 不跟圆角，用两层阴影画
    'html.tv-device .btn.focused,html.tv-device .written-answer.focused,html.tv-device .kid.focused .kid-avatar,html.tv-device .update-btn.focused,html.tv-device .update-close.focused{box-shadow:0 0 0 .5rem $page,0 0 0 1rem $ring}',
    'html.tv-device .pin-dialog .btn.focused{box-shadow:0 0 0 .4rem $card,0 0 0 .8rem $ring}',
    'html:not(.tv-device) .btn:focus-visible,html:not(.tv-device) .option:focus-visible,html:not(.tv-device) .hub-card:focus-visible,html:not(.tv-device) .kid:focus-visible,html:not(.tv-device) .dict-ans-item:focus-visible{outline:3px solid $ring;outline-offset:2px}',
    // 选项、学习中心的入口、听写答案是同一种行
    '.option,.hub-card,.dict-ans-item{background:$item;color:$text;border-color:$itemLine}',
    '.opt-check{background:$main;color:$on}',
    '.option.right .opt-check{background:$right;color:$onState}',
    '.option.wrong .opt-check{background:$wrong;color:$onState}',
    // 填空、手写
    '.written-answer,.inline-handwrite{background:$face;color:$text}.written-answer,.inline-handwrite,.drawing-preview{border-color:$line}.drawing-preview{background:#FFFFFF}',
    '.written-answer::-webkit-input-placeholder,.pin-input::-webkit-input-placeholder{color:$sub}',
    'html:not(.tv-device) .written-answer:focus{border-color:$ring}',
    '.inline-hw-bar{background:$face;color:$sub}',
    '.inline-hw-btn{background:$soft;color:$text}',
    '.kid-avatar{border-color:$mainInk;color:$mainInk}',
    // 闪卡
    '.is-flash .quiz-face{background:$face;border-color:$faceLine}',
    '.is-flash .under{background:$under;border-color:$faceLine}',
    '.rate-again{color:$again}.rate-hard{color:$hard}.rate-good{color:$good}',
    '@media (max-width:899px){html:not(.tv-device) .fb-actions{background:$page}}',
    // 听写进度点
    '.dict-dots .dot{background:$line}.dict-dots .done{background:$sub}.dict-dots .cur{background:$ring}',
    // 弹窗、提示、连接手机
    '.toast{background:$text;color:$page}',
    '.update-tip,.pin-dialog{background:$card;color:$text}',
    '.update-btn{background:$main;color:$on}.update-close{background:$soft;color:$text}',
    '.pin-input{background:$soft;color:$text}.pin-error{color:$again}',
    '.pin-dialog .btn-ghost{background:$soft;border-color:transparent}',
    '.pair-url{background:$soft;color:$text}'
  ];
  // 每种主题自己的部分：外圈画在哪、对错描不描边
  var OUTLINED = [
    'html.tv-device .option.focused,html.tv-device .hub-card.focused,html.tv-device .dict-ans-item.focused{box-shadow:0 0 0 .5rem $page,0 0 0 1rem $ring}',
    '.option.selected{border-color:$main}.option.right{border-color:$right}.option.wrong{border-color:$wrong}'
  ];
  var STYLE_RULES = {
    lines: OUTLINED,
    cards: OUTLINED.concat('.sum{background:$card}'),
    split: ['html.tv-device .option.focused,html.tv-device .hub-card.focused,html.tv-device .dict-ans-item.focused{background:$card;box-shadow:0 1rem 3.4rem $shade}'],
    book: [
      '.option .letter{border-color:$mainInk}',
      '.option.selected .letter{box-shadow:0 0 0 .3rem $page,0 0 0 .6rem $mainInk}',
      '.option.right .opt-check{background:transparent;color:$right}.option.wrong .opt-check{background:transparent;color:$wrong}.option.selected .opt-check{color:$mainInk}',
      '.opt-check{background:transparent}',
      'html.tv-device .option.focused:after,html.tv-device .hub-card.focused:after,html.tv-device .dict-ans-item.focused:after{background:$ring}',
      'html[data-look] .hub-card-text:after{border-color:$line}',
      '.sum b,.sum,.pen-ring{color:$pen}'
    ]
  };

  function mix(a, b, part) {
    var out = '#', i, x, y;
    for (i = 1; i < 7; i += 2) {
      x = parseInt(a.substr(i, 2), 16); y = parseInt(b.substr(i, 2), 16);
      out += ('0' + Math.round(x + (y - x) * part).toString(16)).slice(-2);
    }
    return out;
  }
  function extend(t, more) { for (var key in more) if (more.hasOwnProperty(key)) t[key] = more[key]; }

  function tokensOf(mode, color, style) {
    var dark = mode === 'dark', t = { mode: mode }, values = COLORS[color][dark ? 1 : 0].split(' '), i;
    for (i = 0; i < TOKENS.length; i++) t[TOKENS[i]] = values[i];
    extend(t, STATES[mode]);
    if (color === 'clay' || color === 'honey') extend(t, ROSE[mode]);
    t.card = dark ? mix(t.page, t.text, 0.1) : '#FFFFFF';
    if (style === 'cards') {
      t.page = t.tint; t.card = dark ? mix(t.page, t.text, 0.1) : '#FFFFFF';
      t.sub = mix(t.sub, t.text, 0.5); t.mainInk = mix(t.mainInk, t.text, 0.15); t.ring = t.text;
    } else if (PAPER[style] && color !== 'mono') {
      t.page = PAPER[style][mode][0]; t.card = PAPER[style][mode][1];
    }
    t.line = mix(t.page, t.text, dark ? 0.2 : 0.15);
    t.soft = mix(t.card, t.mainInk, dark ? 0.12 : 0.08);
    t.shade = dark ? 'rgba(0,0,0,.32)' : 'rgba(30,40,25,.13)';
    var flat = style === 'cards' || style === 'split';
    t.item = style === 'cards' ? t.card : 'transparent'; t.itemLine = style === 'cards' ? 'transparent' : t.line;
    t.btn = style === 'cards' ? t.card : style === 'split' ? mix(t.page, t.text, 0.08) : 'transparent'; t.btnLine = flat ? 'transparent' : t.line;
    // 闪卡叠在一起，正面不能透明；没有描边的两种主题用深一点的底色露出后面几张
    t.face = style === 'lines' ? t.page : t.card; t.faceLine = flat ? 'transparent' : t.line;
    t.under = flat ? mix(t.page, t.text, 0.12) : t.page;
    // 黑白的左题右答：页面和卡片都是纯白，停留的那一行要带一点灰才看得出
    if (style === 'split' && color === 'mono' && !dark) t.card = t.face = '#F1F1F1';
    return t;
  }

  function remember(key, value) { try { window.localStorage.setItem(key, value); } catch (e) {} }
  function recall(key) { try { return window.localStorage.getItem(key); } catch (e) { return null; } }

  var painted = '';
  /** 设备不认识或没传的颜色、主题按默认处理；配置每 2 秒轮询一次，没变就不动页面。返回是否真的换了。 */
  function paint(mode, color, look) {
    mode = mode === 'light' ? 'light' : 'dark';
    if (!COLORS.hasOwnProperty(color)) color = 'green';
    if (STYLES.indexOf(look) < 0) look = STYLES[0];
    if (painted === mode + color + look) return false;
    painted = mode + color + look;
    var t = tokensOf(mode, color, look), style = document.getElementById('studyColors'), html = document.documentElement;
    if (!style) { style = document.createElement('style'); style.id = 'studyColors'; document.head.appendChild(style); }
    style.textContent = RULES.concat(STYLE_RULES[look]).join('\n').replace(/\$([a-zA-Z0-9]+)/g, function (all, name) { return t[name]; });
    html.setAttribute('data-mode', mode); html.setAttribute('data-look', look);
    var bar = document.querySelector('meta[name="theme-color"]');
    if (bar) bar.setAttribute('content', t.page);
    remember('sotv_mode', mode); remember('sotv_color', color); remember('sotv_look', look);
    return true;
  }

  window.SOTVColors = { paint: paint };
  paint(recall('sotv_mode'), recall('sotv_color'), recall('sotv_look'));
})();
