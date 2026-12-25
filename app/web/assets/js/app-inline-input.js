(function () {
  'use strict';
  var app = window.SOTVApp;
  var $ = app.$;
  var state = app.state;
  var T = function (k, p) { return window.SOTV_T ? window.SOTV_T(k, p) : k; };

  var strokes = [];
  var activeStroke = null;
  var voicePrefix = '';
  var webRec = null;

  function canvasMetrics(canvas) {
    var rect = canvas.getBoundingClientRect();
    var w = Math.max(240, Math.round(rect.width || 320));
    var h = Math.max(180, Math.round(rect.height || 220));
    var dpr = Math.min(2, window.devicePixelRatio || 1);
    return { w: w, h: h, dpr: dpr };
  }

  function redrawCanvas() {
    var canvas = $('inlineHandwriteCanvas');
    if (!canvas) return;
    var ctx = canvas.getContext('2d');
    var m = canvasMetrics(canvas);
    if (canvas.width !== Math.round(m.w * m.dpr) || canvas.height !== Math.round(m.h * m.dpr)) {
      canvas.width = Math.round(m.w * m.dpr);
      canvas.height = Math.round(m.h * m.dpr);
    }
    ctx.setTransform(m.dpr, 0, 0, m.dpr, 0, 0);
    ctx.fillStyle = '#FFFFFF';
    ctx.fillRect(0, 0, m.w, m.h);
    ctx.strokeStyle = '#18181B';
    ctx.lineWidth = 3;
    ctx.lineCap = 'round';
    ctx.lineJoin = 'round';
    for (var i = 0; i < strokes.length; i++) {
      var pts = strokes[i];
      if (!pts.length) continue;
      ctx.beginPath();
      ctx.moveTo(pts[0].x * m.w, pts[0].y * m.h);
      if (pts.length === 1) ctx.lineTo(pts[0].x * m.w + 0.1, pts[0].y * m.h + 0.1);
      for (var j = 1; j < pts.length; j++) ctx.lineTo(pts[j].x * m.w, pts[j].y * m.h);
      ctx.stroke();
    }
  }

  function exportCanvas() {
    var canvas = $('inlineHandwriteCanvas');
    if (!canvas || !strokes.length) return;
    try {
      if (state.draft) state.draft.drawing = canvas.toDataURL('image/png');
    } catch (e) {}
  }

  function syncDrawingPreview() {
    var wrap = $('inlineDrawingWrap');
    var preview = $('inlineDrawingPreview');
    var show = !!(state.draft && state.draft.drawing && !state.draft.handwriteOpen);
    if (preview) {
      if (show) preview.src = state.draft.drawing;
      preview.style.display = show ? '' : 'none';
    }
    if (wrap) wrap.style.display = show ? '' : 'none';
  }

  function pointFromEvent(canvas, event) {
    var rect = canvas.getBoundingClientRect();
    var src = event.touches && event.touches.length ? event.touches[0] : event;
    var x = (src.clientX - rect.left) / Math.max(1, rect.width);
    var y = (src.clientY - rect.top) / Math.max(1, rect.height);
    return { x: Math.max(0, Math.min(1, x)), y: Math.max(0, Math.min(1, y)) };
  }

  function bindHandwriteCanvas() {
    var canvas = $('inlineHandwriteCanvas');
    if (!canvas || canvas._bound) return;
    canvas._bound = true;
    var start = function (e) {
      if (e.cancelable) e.preventDefault();
      activeStroke = [pointFromEvent(canvas, e)];
      strokes.push(activeStroke);
      redrawCanvas();
    };
    var move = function (e) {
      if (!activeStroke) return;
      if (e.cancelable) e.preventDefault();
      activeStroke.push(pointFromEvent(canvas, e));
      redrawCanvas();
    };
    var end = function () {
      if (!activeStroke) return;
      activeStroke = null;
      exportCanvas();
    };
    canvas.addEventListener('touchstart', start, { passive: false });
    canvas.addEventListener('touchmove', move, { passive: false });
    canvas.addEventListener('touchend', end);
    canvas.addEventListener('touchcancel', end);
    canvas.addEventListener('mousedown', start);
    window.addEventListener('mousemove', move);
    window.addEventListener('mouseup', end);
  }

  function resetInlineHandwrite() {
    strokes = [];
    activeStroke = null;
  }

  function toggleInlineHandwrite() {
    if (!state.draft) return;
    state.draft.handwriteOpen = !state.draft.handwriteOpen;
    var input = $('writtenAnswer');
    var box = $('inlineHandwriteBox');
    var btn = $('handwriteToggleBtn');
    if (input) input.style.display = state.draft.handwriteOpen ? 'none' : '';
    if (box) box.style.display = state.draft.handwriteOpen ? '' : 'none';
    if (btn) btn.textContent = state.draft.handwriteOpen ? T('quiz.textInput') : T('quiz.handwriteInput');
    if (state.draft.handwriteOpen) {
      syncDrawingPreview();
      bindHandwriteCanvas();
      window.setTimeout(redrawCanvas, 0);
    } else {
      exportCanvas();
      syncDrawingPreview();
    }
  }

  function undoInlineHandwrite() {
    if (!strokes.length) return;
    strokes.pop();
    redrawCanvas();
    if (!strokes.length && state.draft) state.draft.drawing = '';
    else exportCanvas();
  }

  function clearInlineHandwrite() {
    strokes = [];
    activeStroke = null;
    if (state.draft) state.draft.drawing = '';
    redrawCanvas();
    syncDrawingPreview();
  }

  function compressPhotoFile(file, done) {
    var reader = new FileReader();
    reader.onerror = function () { done(null); };
    reader.onload = function () {
      var img = new Image();
      img.onerror = function () { done(null); };
      img.onload = function () {
        var w = img.naturalWidth || img.width || 0;
        var h = img.naturalHeight || img.height || 0;
        if (!w || !h) { done(null); return; }
        var maxSide = 1600;
        if (w > maxSide || h > maxSide) {
          var ratio = Math.min(maxSide / w, maxSide / h);
          w = Math.max(1, Math.round(w * ratio));
          h = Math.max(1, Math.round(h * ratio));
        }
        var canvas = document.createElement('canvas');
        canvas.width = w;
        canvas.height = h;
        var ctx = canvas.getContext('2d');
        ctx.fillStyle = '#FFFFFF';
        ctx.fillRect(0, 0, w, h);
        ctx.drawImage(img, 0, 0, w, h);
        var dataUrl = '';
        try { dataUrl = canvas.toDataURL('image/jpeg', 0.82); } catch (e) {}
        if (dataUrl && dataUrl.length > 1800000) {
          try { dataUrl = canvas.toDataURL('image/jpeg', 0.65); } catch (e2) {}
        }
        done(dataUrl || null);
      };
      img.src = reader.result;
    };
    reader.readAsDataURL(file);
  }

  function bindPhotoInput() {
    var input = $('photoAnswerInput');
    if (!input || input._bound) return;
    input._bound = true;
    input.addEventListener('change', function () {
      var file = input.files && input.files[0];
      input.value = '';
      if (!file) return;
      compressPhotoFile(file, function (dataUrl) {
        if (!dataUrl) {
          app.toast(T('quiz.photoFailed'));
          return;
        }
        strokes = [];
        activeStroke = null;
        if (state.draft) {
          state.draft.handwriteOpen = false;
          state.draft.drawing = dataUrl;
        }
        var ta = $('writtenAnswer');
        var box = $('inlineHandwriteBox');
        var hwBtn = $('handwriteToggleBtn');
        if (ta) ta.style.display = '';
        if (box) box.style.display = 'none';
        if (hwBtn) hwBtn.textContent = T('quiz.handwriteInput');
        syncDrawingPreview();
      });
    });
  }

  function openPhotoInput() {
    var input = $('photoAnswerInput');
    if (!input) return;
    bindPhotoInput();
    try { input.click(); } catch (e) {}
  }

  function applyVoiceButton(status) {
    var btn = $('voiceInputBtn');
    if (!btn) return;
    if (status === 'recording') {
      btn.textContent = T('quiz.voiceStop');
      btn.classList.add('is-recording');
    } else if (status === 'checking') {
      btn.textContent = T('quiz.voiceChecking');
      btn.classList.remove('is-recording');
    } else {
      btn.textContent = T('quiz.voiceInput');
      btn.classList.remove('is-recording');
    }
  }

  function writeRecognizedText(text, isFinal) {
    var input = $('writtenAnswer');
    var clean = String(text || '').trim();
    if (!clean) return;
    var combined = voicePrefix ? (voicePrefix + ' ' + clean) : clean;
    if (input) input.value = combined;
    if (state.draft) state.draft.text = combined;
    if (isFinal) voicePrefix = '';
  }

  function toggleInlineVoice() {
    if (state.draft && state.draft.handwriteOpen) {
      toggleInlineHandwrite();
    }
    var input = $('writtenAnswer');
    var lang = state.round && state.round.question ? state.round.question.language || '' : '';
    var btn = $('voiceInputBtn');
    var currentlyRecording = btn && btn.classList.contains('is-recording');
    if (!currentlyRecording) {
      voicePrefix = input ? input.value.trim() : (state.draft ? String(state.draft.text || '').trim() : '');
    }
    if (window.SOTVNative && typeof window.SOTVNative.toggleInlineVoice === 'function') {
      app.nativeCall('toggleInlineVoice', [lang]);
      return;
    }
    var SR = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!SR) {
      app.toast(T('quiz.voiceUnsupported'));
      return;
    }
    if (webRec) {
      try { webRec.stop(); } catch (e) {}
      applyVoiceButton('checking');
      return;
    }
    try {
      webRec = new SR();
      webRec.lang = lang || (window.SOTV_I18N ? window.SOTV_I18N.code() : 'zh-CN');
      webRec.interimResults = true;
      webRec.onstart = function () { applyVoiceButton('recording'); };
      webRec.onresult = function (ev) {
        var combined = '';
        for (var i = 0; i < ev.results.length; i++) combined += ev.results[i][0].transcript;
        var last = ev.results[ev.results.length - 1];
        writeRecognizedText(combined, !!(last && last.isFinal));
      };
      webRec.onerror = function () {
        webRec = null;
        applyVoiceButton('idle');
        app.toast(T('quiz.voiceFailed'));
      };
      webRec.onend = function () {
        webRec = null;
        applyVoiceButton('idle');
      };
      webRec.start();
    } catch (e) {
      webRec = null;
      applyVoiceButton('idle');
      app.toast(T('quiz.voiceStartFailed'));
    }
  }

  window.SOTV_VOICE_STATE = function (status, text) {
    if (status === 'recording') {
      applyVoiceButton('recording');
      return;
    }
    if (status === 'checking') {
      applyVoiceButton('checking');
      return;
    }
    if (status === 'partial') {
      writeRecognizedText(text, false);
      return;
    }
    if (status === 'result') {
      writeRecognizedText(text, true);
      applyVoiceButton('idle');
      return;
    }
    applyVoiceButton('idle');
    if (status === 'error' && text) app.toast(text);
  };

  app.resetInlineHandwrite = resetInlineHandwrite;
  app.toggleInlineHandwrite = toggleInlineHandwrite;
  app.undoInlineHandwrite = undoInlineHandwrite;
  app.clearInlineHandwrite = clearInlineHandwrite;
  app.toggleInlineVoice = toggleInlineVoice;
  app.bindHandwriteCanvas = bindHandwriteCanvas;
  app.redrawInlineHandwrite = redrawCanvas;
  app.bindPhotoInput = bindPhotoInput;
  app.openPhotoInput = openPhotoInput;
})();
