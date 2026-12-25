import assert from 'node:assert/strict';
import {defaults,normalizeAppDailyLimits,normalizeGradeSubjects,normalizeRules,normalizeTimePoints,ruleSchema,segments} from './schema.ts';
import {questionOrderPatch,resolveQuestionOrderMode} from './components/rules/question-order.ts';
assert.equal(ruleSchema.safeParse({...defaults,allDay:false,windowStart:'',windowEnd:''}).success,false);
assert.equal(ruleSchema.safeParse({...defaults,allDay:false,windowStart:'18:30',windowEnd:'18:30'}).success,false);
assert.equal(ruleSchema.safeParse({...defaults,allDay:true,windowStart:'18:30',windowEnd:'18:30'}).success,true);
assert.equal(ruleSchema.safeParse({...defaults,allDay:false,windowStart:'25:00'}).success,false);
assert.equal(ruleSchema.safeParse({...defaults,allDay:false,windowStart:'22:00',windowEnd:'06:00'}).success,true);
assert.equal(ruleSchema.safeParse({...defaults,allDay:true,windowStart:'',windowEnd:''}).success,true);
assert.deepEqual(segments(false,'',''),[]);
assert.deepEqual(segments(true,'18:30','20:00'),[{left:0,width:100}]);
const overnight=segments(false,'22:00','06:00');
assert.equal(overnight.length,2);
assert.ok(Math.abs(overnight.reduce((sum,s)=>sum+s.width,0)-100/3)<1e-8);
assert.equal(ruleSchema.safeParse({...defaults,questionsPerRound:NaN}).success,false);
assert.equal(ruleSchema.safeParse({...defaults,dailyFreeMinutes:1.5}).success,false);
assert.equal(ruleSchema.safeParse({...defaults,dailyFreeMinutes:NaN}).success,false);
assert.equal(ruleSchema.safeParse({...defaults,dailyFreeMinutes:0}).success,true);
assert.equal(ruleSchema.safeParse({...defaults,dailyFreeMinutes:120}).success,true);
assert.equal(ruleSchema.safeParse({...defaults,dailyFreeMinutes:121}).success,false);
for (const bootFreeIntervalMinutes of [0, 120, 1440]) {
  assert.equal(ruleSchema.parse({...defaults,bootFreeIntervalMinutes}).bootFreeIntervalMinutes,bootFreeIntervalMinutes);
}
for (const bootFreeIntervalMinutes of [-1, 1.5, 1441]) {
  assert.equal(ruleSchema.safeParse({...defaults,bootFreeIntervalMinutes}).success,false);
}
const legacy={...defaults} as Record<string,unknown>;
delete legacy.shuffleOptions;delete legacy.showCountdown;delete legacy.countdownPosition;delete legacy.bootFreeIntervalMinutes;
const migrated=ruleSchema.parse(legacy);
assert.equal(migrated.shuffleOptions,true);
assert.equal(migrated.showCountdown,true);
assert.equal(migrated.countdownPosition,'top-right');
assert.equal(migrated.bootFreeIntervalMinutes,0);
assert.equal(ruleSchema.parse({...defaults,countdownPosition:'bottom-left'}).countdownPosition,'bottom-left');
assert.equal(ruleSchema.safeParse({...defaults,countdownPosition:'center'}).success,false);
// #136：旧版本没有「错题优先」，读出来默认关闭
delete legacy.wrongFirst;
assert.equal(ruleSchema.parse(legacy).wrongFirst,false);
assert.equal(ruleSchema.parse({...defaults,wrongFirst:true}).wrongFirst,true);
// 覆盖优先是默认开启的，旧配置里没有这个键也读成 true
delete legacy.coverageFirst;
assert.equal(ruleSchema.parse(legacy).coverageFirst,true);
assert.equal(ruleSchema.parse({...defaults,coverageFirst:false}).coverageFirst,false);
const configured=ruleSchema.parse({...defaults,shuffleOptions:true,showCountdown:false,dailyFreeMinutes:15});
assert.equal(configured.shuffleOptions,true);
assert.equal(configured.showCountdown,false);
assert.equal(configured.dailyFreeMinutes,15);
assert.equal(ruleSchema.safeParse({...defaults,playMode:'count',dailyLimitEnabled:false,roundsLimitEnabled:false}).success,true);
assert.equal(ruleSchema.safeParse({...defaults,restEnabled:true,restWatchMinutes:0}).success,false);
assert.equal(ruleSchema.safeParse({...defaults,wrongReviewSeconds:301}).success,false);
assert.equal(ruleSchema.safeParse({...defaults,fontScale:74}).success,false);
// 旧配置里没有学习页颜色和样式，按默认绿色、细线留白读
const oldColor={...defaults} as Record<string,unknown>;
delete oldColor.learningColor;delete oldColor.learningStyle;
assert.equal(ruleSchema.parse(oldColor).learningColor,'green');
assert.equal(ruleSchema.parse(oldColor).learningStyle,'lines');
assert.equal(ruleSchema.safeParse({...defaults,learningColor:'pink'}).success,false);
assert.equal(ruleSchema.safeParse({...defaults,learningStyle:'neon'}).success,false);
assert.equal(ruleSchema.safeParse({...defaults,learningContent:'video',educationalVideos:[]}).success,false);
assert.equal(ruleSchema.safeParse({...defaults,learningContent:'video',educationalVideos:['https://example.test/video.mp4']}).success,true);
assert.equal(ruleSchema.safeParse({...defaults,learningContent:'video',educationalVideos:['ftp://example.test/video.mp4']}).success,false);
// #148 / P1：不计时白名单与答题页密码解锁。旧配置没有这两个键时按关闭处理。
const oldPolicy={...defaults} as Record<string,unknown>;
delete oldPolicy.allowQuizUnlock;delete oldPolicy.watchWhitelist;
const oldParsed=ruleSchema.parse(oldPolicy);
assert.equal(oldParsed.allowQuizUnlock,false);
assert.deepEqual(oldParsed.watchWhitelist,[]);
assert.equal(ruleSchema.safeParse({...defaults,allowQuizUnlock:true}).success,true);
assert.equal(ruleSchema.safeParse({...defaults,watchWhitelist:['com.example.app']}).success,true);
assert.equal(ruleSchema.safeParse({...defaults,watchWhitelist:['not a package']}).success,false);
assert.equal(ruleSchema.safeParse({...defaults,watchWhitelist:Array.from({length:101},(_,i)=>`com.example.app${i}`)}).success,false);
// 应用访问限制（黑/白名单）默认值与校验
const preAppAccess={...defaults} as Record<string,unknown>;
delete preAppAccess.appAccessMode;delete preAppAccess.restrictedApps;
const parsedAppAccess=ruleSchema.parse(preAppAccess);
assert.equal(parsedAppAccess.appAccessMode,'none');
assert.deepEqual(parsedAppAccess.restrictedApps,[]);
assert.equal(ruleSchema.parse({...defaults,appAccessMode:'allowlist',restrictedApps:['com.example.video']}).appAccessMode,'allowlist');
assert.equal(ruleSchema.safeParse({...defaults,appAccessMode:'invalid'}).success,false);
assert.equal(ruleSchema.safeParse({...defaults,restrictedApps:['not a package']}).success,false);
assert.equal(normalizeRules({appAccessMode:'unknown' as any}).appAccessMode,'none');
// 单个应用每日限时默认值、校验与归一化
const preAppLimits={...defaults} as Record<string,unknown>;
delete preAppLimits.appDailyLimits;
assert.deepEqual(ruleSchema.parse(preAppLimits).appDailyLimits,{});
assert.deepEqual(ruleSchema.parse({...defaults,appDailyLimits:{'com.netease.party':10}}).appDailyLimits,{'com.netease.party':10});
assert.equal(ruleSchema.safeParse({...defaults,appDailyLimits:{'com.netease.party':0}}).success,false);
assert.equal(ruleSchema.safeParse({...defaults,appDailyLimits:{'com.netease.party':481}}).success,false);
assert.equal(ruleSchema.safeParse({...defaults,appDailyLimits:{'not a pkg':10}}).success,false);
assert.equal(ruleSchema.safeParse({...defaults,appDailyLimits:Object.fromEntries(Array.from({length:101},(_,i)=>[`com.example.a${i}`,10]))}).success,false);
assert.deepEqual(normalizeAppDailyLimits({' com.netease.party ':10,'bad':5,'com.example.big':999,'com.example.low':0}),{'com.netease.party':10,'com.example.big':480,'com.example.low':1});
// #230：出题顺序「没做过的题先出」。旧配置没有这个键时按关闭处理。
const orderConfig={...defaults} as Record<string,unknown>;
delete orderConfig.newFirst;
assert.equal(ruleSchema.parse(orderConfig).newFirst,false);
assert.equal(ruleSchema.parse({...defaults,newFirst:true}).newFirst,true);
// Phase 5：纯粹学习模式开关、先背再测、只背错题
const prePhase5={...defaults} as Record<string,unknown>;
delete prePhase5.supervisionEnabled;
delete prePhase5.memorizeFirst;
delete prePhase5.spacedScope;
const migratedPhase5=ruleSchema.parse(prePhase5);
assert.equal(migratedPhase5.supervisionEnabled,true);
assert.equal(migratedPhase5.memorizeFirst,false);
assert.equal(migratedPhase5.spacedScope,'all');
assert.equal(ruleSchema.parse({...defaults,supervisionEnabled:false,memorizeFirst:true,spacedScope:'wrong_only'}).supervisionEnabled,false);
assert.equal(ruleSchema.parse({...defaults,memorizeFirst:true}).memorizeFirst,true);
assert.equal(ruleSchema.parse({...defaults,spacedScope:'wrong_only'}).spacedScope,'wrong_only');
assert.equal(ruleSchema.safeParse({...defaults,spacedScope:'invalid'}).success,false);
// ST-501：旧配置 timePoints 归一化（counted 缺省/null/越界）
const normalizedPoints=normalizeTimePoints([
 {id:'a',name:'网课1',days:[0],start:'19:00',end:'20:00',mode:'counted'},
 {id:'b',name:'网课2',days:[1],start:'19:00',end:'20:00',mode:'counted',dailyMinutes:null as unknown as number},
 {id:'c',name:'网课3',days:[2],start:'19:00',end:'20:00',mode:'counted',dailyMinutes:0},
 {id:'d',name:'网课4',days:[3],start:'19:00',end:'20:00',mode:'counted',dailyMinutes:999},
 {id:'e',name:'网课5',days:[4],start:'19:00',end:'20:00',mode:'counted',dailyMinutes:45},
 {id:'f',name:'网课6',days:[5],start:'19:00',end:'20:00',mode:'free'},
]);
assert.equal(normalizedPoints[0].dailyMinutes,60);
assert.equal(normalizedPoints[1].dailyMinutes,60);
assert.equal(normalizedPoints[2].dailyMinutes,1);
assert.equal(normalizedPoints[3].dailyMinutes,480);
assert.equal(normalizedPoints[4].dailyMinutes,45);
assert.equal(normalizedPoints[5].dailyMinutes,undefined);
assert.deepEqual(normalizeTimePoints(undefined),[]);
assert.equal(normalizeRules({timePoints:[{id:'x',name:'数学',days:[0],start:'19:00',end:'20:00',mode:'counted'}]}).timePoints[0].dailyMinutes,60);
// ST-604：科目与年级主从组合（gradeSubjects）默认值、校验与归一化
const preGradeSubjects={...defaults} as Record<string,unknown>;
delete preGradeSubjects.gradeSubjects;
assert.deepEqual(ruleSchema.parse(preGradeSubjects).gradeSubjects,{});
assert.deepEqual(
 ruleSchema.parse({...defaults,gradeSubjects:{'三年级':['英语'],'四年级':['语文','数学','英语'],'五年级':[]}}).gradeSubjects,
 {'三年级':['英语'],'四年级':['语文','数学','英语'],'五年级':[]}
);
assert.equal(ruleSchema.safeParse({...defaults,gradeSubjects:{'三年级':'英语'} as unknown as Record<string,string[]>}).success,false);
assert.deepEqual(
 normalizeGradeSubjects({' 三年级 ':[' 英语 ','英语',' ','数学'],'  ':['语文'],'四年级':[],'五年级':null}),
 {'三年级':['英语','数学'],'四年级':[],'五年级':[]}
);
assert.deepEqual(normalizeGradeSubjects(null),{});
assert.deepEqual(normalizeGradeSubjects(['三年级']),{});
assert.deepEqual(
 normalizeRules({gradeSubjects:{'三年级':['英语','英语','']}}).gradeSubjects,
 {'三年级':['英语']}
);
// 出题顺序单一选择与底层 3 个兼容布尔位的双向映射（需与 StoreQuestionQuery.kt 优先级一致：wrongFirst > newFirst > coverageFirst）
assert.equal(resolveQuestionOrderMode(defaults),'coverage');
assert.equal(resolveQuestionOrderMode({}),'coverage');
assert.equal(resolveQuestionOrderMode({wrongFirst:true,newFirst:true,coverageFirst:true}),'wrong_first');
assert.equal(resolveQuestionOrderMode({wrongFirst:false,newFirst:true,coverageFirst:false}),'new_first');
assert.equal(resolveQuestionOrderMode({wrongFirst:false,newFirst:false,coverageFirst:false}),'random');
assert.deepEqual(questionOrderPatch('coverage'),{wrongFirst:false,newFirst:false,coverageFirst:true});
assert.deepEqual(questionOrderPatch('wrong_first'),{wrongFirst:true,newFirst:false,coverageFirst:true});
assert.deepEqual(questionOrderPatch('new_first'),{wrongFirst:false,newFirst:true,coverageFirst:true});
assert.deepEqual(questionOrderPatch('random'),{wrongFirst:false,newFirst:false,coverageFirst:false});
for (const mode of ['coverage','wrong_first','new_first','random'] as const) {
 assert.equal(resolveQuestionOrderMode(questionOrderPatch(mode)),mode);
}
// 答对自由使用阈值、答对自动下一题、答题提示音：默认值与边界校验
const preBatch4={...defaults} as Record<string,unknown>;
delete preBatch4.dailyFreeAfterQuestions;delete preBatch4.autoNextSeconds;delete preBatch4.soundEffects;
const migratedBatch4=ruleSchema.parse(preBatch4);
assert.equal(migratedBatch4.dailyFreeAfterQuestions,0);
assert.equal(migratedBatch4.autoNextSeconds,0);
assert.equal(migratedBatch4.soundEffects,false);
for (const v of [0, 20, 500]) assert.equal(ruleSchema.parse({...defaults,dailyFreeAfterQuestions:v}).dailyFreeAfterQuestions,v);
for (const v of [-1, 1.5, 501, NaN]) assert.equal(ruleSchema.safeParse({...defaults,dailyFreeAfterQuestions:v}).success,false);
for (const v of [0, 3, 30]) assert.equal(ruleSchema.parse({...defaults,autoNextSeconds:v}).autoNextSeconds,v);
for (const v of [-1, 0.5, 31, NaN]) assert.equal(ruleSchema.safeParse({...defaults,autoNextSeconds:v}).success,false);
assert.equal(ruleSchema.parse({...defaults,soundEffects:true}).soundEffects,true);
assert.equal(normalizeRules({soundEffects:true}).soundEffects,true);
const preLockAudio={...defaults} as Record<string,unknown>;
delete preLockAudio.lockScreenAudioEnabled;
assert.equal(ruleSchema.parse(preLockAudio).lockScreenAudioEnabled,false);
assert.equal(ruleSchema.parse({...defaults,lockScreenAudioEnabled:true}).lockScreenAudioEnabled,true);
assert.equal(normalizeRules({lockScreenAudioEnabled:true}).lockScreenAudioEnabled,true);
console.log('PASS schedule validation, quotas, rest/review/font bounds, video settings, watch whitelist, question order, study modes and backward-compatible defaults');
