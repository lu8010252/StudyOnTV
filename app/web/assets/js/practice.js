(function(){'use strict';
 if(window.SOTV_I18N)window.SOTV_I18N.init('system');
 var T=function(k,p){return window.SOTV_T?window.SOTV_T(k,p):k;};
 var $=function(id){return document.getElementById(id);},bank,round=null,selected=[],feedback=false;
 var examples=[{id:'demo1',q:'2 + 3 = ?',a:['4','5','6'],k:1,type:'single',level:'1',tip:'2 + 3 = 5'},{id:'demo2',q:'Apple = ?',answers:['apple'],type:'text',level:'1'},{id:'demo3',q:'The Earth orbits the Sun.',a:['True','False'],k:0,type:'boolean',level:'2'}];
 function trim(s){return String(s==null?'':s).replace(/^\s+|\s+$/g,'');}
 function error(message){$('error').textContent=message||'';}
 function syncReadButton(){$('read').style.display=round?'':'none';}
 function save(key,value){try{localStorage.setItem('sotv_practice_'+key,JSON.stringify(value));}catch(e){error(T('practice.storageUnavailable'));}}
 function load(key,fallback){try{return JSON.parse(localStorage.getItem('sotv_practice_'+key))||fallback;}catch(e){return fallback;}}
 bank=load('bank',examples);
 function levels(){var values=[];bank.forEach(function(q){if(q.level&&values.indexOf(q.level)<0)values.push(q.level);});$('level').innerHTML='<option value="">'+T('practice.allLevels')+'</option>';values.sort().forEach(function(value){var option=document.createElement('option');option.value=value;option.textContent=value;$('level').appendChild(option);});}
 function validate(items){if(!Array.isArray(items)||!items.length||items.length>50000)throw new Error(T('practice.errBankCount'));items.forEach(function(q){if(!q||typeof q.q!=='string'||!q.q.trim())throw new Error(T('practice.errMissingStem'));q.type=q.type||'single';if(['single','multiple','boolean','text'].indexOf(q.type)<0)throw new Error(T('practice.errUnsupportedType'));if(q.type==='text'){if(!Array.isArray(q.answers)||!q.answers.length)throw new Error(T('practice.errMissingAnswers'));}else{if(!Array.isArray(q.a)||q.a.length<2)throw new Error(T('practice.errMissingOptions'));var indices=q.type==='multiple'?q.correctIndices:[q.k];if(!Array.isArray(indices)||!indices.length||indices.some(function(i){return typeof i!=='number'||i%1||i<0||i>=q.a.length;}))throw new Error(T('practice.errInvalidAnswerIndex'));}});return items;}
 function importText(text){try{var value=JSON.parse(String(text).replace(/^\uFEFF/,''));bank=validate(Array.isArray(value)?value:value.items);save('bank',bank);round=null;syncReadButton();levels();error(T('practice.importedToast',{count:bank.length}));}catch(e){error(e.message);}}
 var bankImportVersion=0;
 function importFile(file){
  if(!file)return;
  var version=++bankImportVersion;
  if(file.size>4000000){error(T('practice.errFileTooLarge'));return;}
  var reader=new FileReader();
  reader.onload=function(){if(version===bankImportVersion)importText(reader.result);};
  reader.onerror=function(){if(version===bankImportVersion)error(T('practice.errFileRead'));};
  reader.readAsText(file);
 }
 $('importText').onclick=function(){bankImportVersion++;importText($('bankText').value);};
 $('bankFile').onchange=function(){importFile(this.files&&this.files[0]);};
 var bankFileDrop=$('bankFileDrop');
 if(bankFileDrop){
  bankFileDrop.ondragover=function(event){
   var transfer=event.dataTransfer;
   if(!transfer||Array.prototype.indexOf.call(transfer.types||[],'Files')<0)return;
   event.preventDefault();
   transfer.dropEffect='copy';
   this.setAttribute('data-file-drag','');
  };
  bankFileDrop.ondragleave=function(event){
   if(event.relatedTarget&&this.contains(event.relatedTarget))return;
   this.removeAttribute('data-file-drag');
  };
  bankFileDrop.ondrop=function(event){
   this.removeAttribute('data-file-drag');
   var files=event.dataTransfer&&event.dataTransfer.files;
   if(!files||!files.length)return;
   event.preventDefault();
   if(files.length>1){bankImportVersion++;error(T('practice.errSingleFile'));return;}
   importFile(files[0]);
  };
 }
 $('exportBank').onclick=function(){if(!window.Blob||!window.URL||!URL.createObjectURL){$('bankText').value=JSON.stringify({items:bank},null,2);error(T('practice.copyBackupHint'));return;}var blob=new Blob([JSON.stringify({items:bank},null,2)],{type:'application/json'});var url=URL.createObjectURL(blob),a=document.createElement('a');a.href=url;a.download='studyontv-practice-bank.json';document.body.appendChild(a);a.click();document.body.removeChild(a);setTimeout(function(){URL.revokeObjectURL(url);},3000);};
 function shuffle(list){for(var i=list.length-1;i>0;i--){var j=Math.floor(Math.random()*(i+1)),tmp=list[i];list[i]=list[j];list[j]=tmp;}return list;}
 $('start').onclick=function(){var count=Number($('target').value);if(count%1||count<1||count>100){error(T('practice.errTargetRange'));return;}var level=$('level').value,items=bank.filter(function(q){return q.enabled!==false&&(!level||q.level===level);});if(!items.length){error(T('practice.errNoEnabled'));return;}round={items:shuffle(items.slice()),index:0,target:count,correct:0};error('');render();};
 function isMediaSrc(src){return /^(\/api\/media\/|https?:\/\/|data:image\/)/i.test(String(src||''));}
 function isSvgSrc(src){var s=String(src||'');return /^data:image\/svg\+xml/i.test(s)||/\.svg(?:[?#]|$)/i.test(s);}
 function render(){feedback=false;selected=[];syncReadButton();var q=round.items[round.index%round.items.length];$('stem').textContent=q.q;$('options').innerHTML='';$('feedback').textContent='';$('media').innerHTML='';$('written').value='';$('written').style.display=q.type==='text'?'block':'none';$('submit').style.display=q.type==='text'||q.type==='multiple'?'inline-block':'none';$('next').style.display='none';$('progress').textContent=T('practice.progress',{index:round.index+1,target:round.target});var imgs=[],seen={};if(Array.isArray(q.images))q.images.forEach(function(u){if(u&&!seen[u]){seen[u]=true;imgs.push(u);}});if(q.image&&!seen[q.image])imgs.unshift(q.image);imgs.forEach(function(src){if(isMediaSrc(src)){var img=document.createElement('img');img.src=src;img.alt=T('common.questionMediaAlt');if(isSvgSrc(src))img.className='is-svg';$('media').appendChild(img);}});if(q.audio&&/^(\/api\/media\/|https?:\/\/)/i.test(q.audio)){var audio=document.createElement('audio');audio.src=q.audio;audio.controls=true;$('media').appendChild(audio);}if(q.listen&&!q.audio){var lb=document.createElement('button');lb.type='button';lb.className='btn-pill';lb.textContent=T('practice.playAudio');lb.onclick=function(){if(!window.speechSynthesis||!window.SpeechSynthesisUtterance)return;var u=new SpeechSynthesisUtterance(String(q.listen));u.lang=q.language||'en-US';speechSynthesis.cancel();speechSynthesis.speak(u);};$('media').appendChild(lb);}if(q.type!=='text')q.a.forEach(function(option,index){var button=document.createElement('button');button.textContent=String.fromCharCode(65+index)+'. '+option;button.onclick=function(){if(feedback)return;if(q.type==='multiple'){var position=selected.indexOf(index);if(position<0)selected.push(index);else selected.splice(position,1);button.className=selected.indexOf(index)>=0?'selected':'';}else{selected=[index];answer();}};$('options').appendChild(button);});}
 function answer(){if(!round||feedback)return;var q=round.items[round.index%round.items.length],correct;if(q.type==='text'){var value=trim($('written').value).toLowerCase();if(!value){error(T('practice.errFillFirst'));return;}correct=q.answers.some(function(a){return trim(a).toLowerCase()===value;});}else{if(!selected.length){error(T('practice.errSelectFirst'));return;}var expected=q.type==='multiple'?q.correctIndices:[q.k];correct=selected.length===expected.length&&expected.every(function(i){return selected.indexOf(i)>=0;});}feedback=true;if(correct)round.correct++;var expectedText=q.type==='text'?q.answers.join(' / '):(q.type==='multiple'?q.correctIndices:[q.k]).map(function(i){return q.a[i];}).join(', ');$('feedback').textContent=(correct?T('practice.correct'):T('practice.wrongAnswer',{answer:expectedText}))+(q.tip?'\n'+T('feedback.tipPrefix')+q.tip:'');$('next').style.display='inline-block';error('');}
 function nextQuestion(){if(!round||!feedback)return;round.index++;if(round.index>=round.target){var history=load('history',[]);history.unshift({at:Date.now(),total:round.target,correct:round.correct});save('history',history.slice(0,100));$('summary').textContent=T('practice.roundDone',{correct:round.correct,total:round.target});$('next').style.display='none';round=null;syncReadButton();}else render();}
 $('submit').onclick=answer;$('next').onclick=nextQuestion;
 $('written').onkeydown=function(e){e=e||window.event;var code=e.keyCode||e.which;if(code===13){if(e.preventDefault)e.preventDefault();if(!round)return;if(feedback)nextQuestion();else answer();}};
 $('read').onclick=function(){if(!round||!window.speechSynthesis){error(T('practice.noSpeech'));return;}var q=round.items[round.index%round.items.length],speech=new SpeechSynthesisUtterance(q.listen||q.q);speech.lang=q.language||(q.listen?'en-US':(window.SOTV_I18N?window.SOTV_I18N.code():'zh-CN'));speechSynthesis.cancel();speechSynthesis.speak(speech);};
 levels();syncReadButton();var history=load('history',[]);if(history.length)$('summary').textContent=T('practice.lastSummary',{correct:history[0].correct,total:history[0].total});
 if('serviceWorker' in navigator&&window.isSecureContext)navigator.serviceWorker.register('practice-sw.js').catch(function(){});
})();
