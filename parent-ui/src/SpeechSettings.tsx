import { t } from '@/i18n';
import {useEffect,useRef,useState} from 'react';
import {useMutation,useQuery,useQueryClient} from '@tanstack/react-query';
import {Volume2} from 'lucide-react';
import {api} from './api';
import {Button} from '@/components/ui/button';
import {Card,CardContent} from '@/components/ui/card';
import {SectionHeading} from '@/components/ui/section-heading';
import {SaveStatus,type SaveState} from '@/components/ui/save-status';
import {Field,FieldDescription,FieldError,FieldGroup,FieldLabel} from '@/components/ui/field';
import {Input} from '@/components/ui/input';
import {Item,ItemActions,ItemContent,ItemDescription,ItemGroup,ItemTitle} from '@/components/ui/item';
import {Select,SelectContent,SelectItem,SelectTrigger,SelectValue} from '@/components/ui/select';
import {Switch} from '@/components/ui/switch';

// deepseek：DeepSeek 语音合成。老电视（华为智慧屏、TCL 等）常常没有内置朗读引擎，选这个才有声音
const modes=['system','edge','auto','deepseek','azure','aliyun'];
const modeLabels:Record<string,string>={get system() { return t('speech.t001'); },get edge() { return t('speech.t002'); },get auto() { return t('speech.t003'); },get deepseek() { return t('speech.t004'); },azure:'Azure',get aliyun() { return t('speech.t005'); }};
// 每种通路一句话说清区别和前提，家长不用猜为什么点朗读没声音（#128）
const modeHints:Record<string,string>={
 get system() { return t('speech.t006'); },
 get edge() { return t('speech.t007'); },
 get auto() { return t('speech.t008'); },
 get deepseek() { return t('speech.t009'); },
 get azure() { return t('speech.t010'); },
 get aliyun() { return t('speech.t011'); },
};
const getSpeechRates=():[string,string][]=>[['0.8',t('speech.t012')],['1',t('speech.t013')],['1.2',t('speech.t014')],['1.4',t('speech.t015')]];
const getEdgeVoices=():[string,string][]=>[['auto',t('speech.t016')],['zh-CN-XiaoxiaoNeural',t('speech.t017')],['zh-CN-YunxiNeural',t('speech.t018')],['zh-CN-YunjianNeural',t('speech.t019')],['zh-CN-XiaoyiNeural',t('speech.t020')],['zh-HK-HiuGaaiNeural',t('speech.t021')],['zh-TW-HsiaoChenNeural',t('speech.t022')],['en-US-JennyNeural',t('speech.t023')],['en-GB-SoniaNeural',t('speech.t024')]];
const getDeepseekVoices=():[string,string][]=>[['stella',t('speech.t025')],['tide',t('speech.t026')]];
const getRecognizeModes=():[string,string][]=>[['system',t('speech.t027')],['auto',t('speech.t028')],['deepseek',t('speech.t029')]];
/** #126：设备级朗读语言。空 = 跟随每道题的标注，"system" = 跟随系统语言 */
const getReadLanguages=():[string,string][]=>[['auto',t('speech.t030')],['system',t('bank.t237')],['zh-CN',t('speech.t031')],['zh-HK',t('speech.t032')],['en-US',t('bank.t235')],['en-GB',t('bank.t236')]];
const readLanguageValue=(value:any)=>(getReadLanguages().some(([v])=>v===value)?value:'auto');
/** 朗读内容：只读题干、题干加选项、再加正确答案（答案在作答之后再读，作答前不剧透） */
const getReadScopes=():[string,string][]=>[['question',t('speech.t033')],['questionOptions',t('speech.t034')],['questionOptionsAnswer',t('speech.t035')]];
const readScopeHints:Record<string,string>={get question(){return t('speech.readScopeQuestionHint');},get questionOptions(){return t('speech.readScopeOptionsHint');},get questionOptionsAnswer(){return t('speech.readScopeAnswerHint');}};
const readScopeValue=(value:any)=>(getReadScopes().some(([v])=>v===value)?value:'question');
const labels:Record<string,string>={get azureRegion() { return t('speech.t036'); },get azureVoice() { return t('speech.t037'); },azureKey:'Azure Key',get aliyunAppKey() { return t('speech.t038'); },get aliyunAccessKeyId() { return t('speech.t039'); },get aliyunSecret() { return t('speech.t040'); },get aliyunVoice() { return t('speech.t041'); },deepseekKey:'DeepSeek API Key',get deepseekVoice() { return t('speech.t042'); },get recognizeMode() { return t('speech.t043'); }};
const azureFields=['azureRegion','azureVoice','azureKey'],aliyunFields=['aliyunAppKey','aliyunAccessKeyId','aliyunSecret','aliyunVoice'],deepseekFields=['deepseekKey','deepseekVoice'];

function validate(form:any){
 const errors:Record<string,string>={};
 if(!modes.includes(form.mode))errors.mode=t('speech.t044');
 if(String(form.readLanguage??'')!=='' && form.readLanguage!=='zh-TW' && readLanguageValue(form.readLanguage)==='auto')errors.readLanguage=t('speech.t045');
 if(form.recognizeMode&&!getRecognizeModes().some(([value])=>value===form.recognizeMode))errors.recognizeMode=t('speech.t046');
 if(form.deepseekVoice&&!getDeepseekVoices().some(([value])=>value===form.deepseekVoice))errors.deepseekVoice=t('speech.t047');
 if(form.readScope&&!getReadScopes().some(([value])=>value===form.readScope))errors.readScope=t('speech.t048');
 for(const key of [...azureFields,...aliyunFields,...deepseekFields]){
  const limit=key==='azureKey'||key==='aliyunSecret'?500:200;
  if(String(form[key]??'').length>limit)errors[key]=t('speech.t049', { p1: labels[key], p2: limit });
 }
 if(!/^[a-z0-9-]*$/.test(String(form.azureRegion??'').trim()))errors.azureRegion=t('speech.t050');
 return errors;
}

export default function SpeechSettings({sessionId}:{sessionId:number}){
 const speechRates=getSpeechRates(),edgeVoices=getEdgeVoices(),deepseekVoices=getDeepseekVoices(),recognizeModes=getRecognizeModes(),readLanguages=getReadLanguages(),readScopes=getReadScopes();
 const client=useQueryClient();
 const query=useQuery({queryKey:['speech',sessionId],queryFn:()=>api('/api/speech')});
 const [form,setForm]=useState<any>({mode:'auto',autoRead:false}),[dirty,setDirty]=useState(false);
 const [saved,setSaved]=useState(false),[saveError,setSaveError]=useState(''),[failedSignature,setFailedSignature]=useState('');
 const [customDeepseekKey,setCustomDeepseekKey]=useState(false);
 // #128 本地语音自检：探测会阻塞设备端几百毫秒到 3 秒，只在点按钮时跑，不进自动保存
 const [probe,setProbe]=useState<any>(null),[probing,setProbing]=useState(false),[testing,setTesting]=useState(false);
 const errors=validate(form),validationError=Object.values(errors)[0]||'';
 const signature=JSON.stringify(form),latestSignature=useRef(signature);
 latestSignature.current=signature;
 const dirtyRef=useRef(dirty);
 dirtyRef.current=dirty;
 // 刷新设置时保留输入框里已经填的 Key：自动保存成功后如果把它擦空，输入慢一点就会被擦掉一半，看起来像「保存不了」
 useEffect(()=>{if(query.data&&!dirty)setForm((old:any)=>({...query.data,azureKey:old.azureKey,aliyunSecret:old.aliyunSecret,deepseekKey:old.deepseekKey}));},[query.data,dirty]);
 const change=(key:string,value:any)=>{setDirty(true);setSaved(false);setSaveError('');setForm((old:any)=>({...old,[key]:value}));};
 const checkTts=async()=>{
  setProbing(true);
  try{
   const probeUrl=`/api/speech/probe?language=${encodeURIComponent(form.readLanguage||'')}`;
   const [result,engines]=await Promise.all([api(probeUrl),api('/api/speech/engines')]);
   setProbe({...result,engines:engines?.engines||[]});
  }catch(e:any){setProbe({ok:false,hint:t('speech.t051')+(e?.message||t('speech.t052'))});}
  finally{setProbing(false);}
 };
 const testSpeak=async()=>{
  setTesting(true);
  try{
   const result=await api('/api/speech/test','POST',{text:t('speech.t053')});
   const ok=result?.ok!==false&&result?.reason!=='engine-unavailable';
   setProbe((old:any)=>({...old,testOk:ok,testHint:ok?t('speech.t054'):`${t('speech.t056')}${result?.message||result?.reason||t('speech.t055')}`}));
  }catch(e:any){setProbe((old:any)=>({...old,testOk:false,testHint:t('speech.t056')+(e?.message||t('speech.t052'))}));}
  finally{setTesting(false);}
 };
 const installVoice=async()=>{
  try{
   const result=await api('/api/speech/install-voice','POST',{});
   if(!result?.ok)setProbe((old:any)=>({...old,hint:t('speech.t057')}));
  }catch(e:any){setProbe((old:any)=>({...old,hint:t('speech.t058')+(e?.message||t('speech.t059'))}));}
 };
 const save=useMutation({
  mutationFn:(body:any)=>{const {clearKeys:_c,...payload}=body||{};return api('/api/speech','PUT',payload);},
  onMutate:()=>setSaveError(''),
  onSuccess:(r,body)=>{
   client.setQueryData(['speech',sessionId],r);
   if(latestSignature.current===JSON.stringify(body)){setForm((old:any)=>({...r,azureKey:old.azureKey,aliyunSecret:old.aliyunSecret,deepseekKey:old.deepseekKey}));setDirty(false);setSaved(true);setFailedSignature('');}
  },
  onError:(e:any,body)=>{setSaveError(e.message||t('common.t008'));setFailedSignature(JSON.stringify(body));}
 });
 const clearKeys=useMutation({
  mutationFn:()=>api('/api/speech','PUT',{clearKeys:true}),
  onMutate:()=>{
   setSaveError('');setSaved(false);setFailedSignature('');setDirty(false);
   setForm((old:any)=>{const {clearKeys:_c,...rest}=old||{};return {...rest,azureKey:'',aliyunSecret:'',deepseekKey:''};});
  },
  onSuccess:r=>{
   client.setQueryData(['speech',sessionId],r);
   if(!dirtyRef.current){
    setForm((old:any)=>({...r,azureKey:old.azureKey,aliyunSecret:old.aliyunSecret,deepseekKey:old.deepseekKey}));
    setSaved(true);
   }else{
    setForm((old:any)=>({...old,azureKeySet:r.azureKeySet,aliyunSecretSet:r.aliyunSecretSet,deepseekKeySet:r.deepseekKeySet,deepseekInherited:r.deepseekInherited}));
   }
  },
  onError:(e:any)=>setSaveError(e?.message||t('speech.t060')),
 });
 const busy=save.isPending||clearKeys.isPending;
 useEffect(()=>{
  // 只有「从没读到过设置」时才禁止保存：读到过之后哪怕某次刷新失败，也已经有可信的表单值
  if(!dirty||validationError||!query.data||busy||failedSignature===signature)return;
  const timer=window.setTimeout(()=>save.mutate(form),700);
  return()=>window.clearTimeout(timer);
 },[dirty,validationError,query.data,busy,failedSignature,signature]);
 const saveState:SaveState=busy?'saving':saveError?'error':dirty?(validationError?'error':'pending'):saved?'saved':'idle';
 const edgeVisible=form.mode==='edge',azureVisible=form.mode==='azure',aliyunVisible=form.mode==='aliyun';
 const deepseekVisible=form.mode==='deepseek';
 const hiddenErrors=Object.entries(errors).filter(([key])=>!((azureFields.includes(key)&&azureVisible)||(aliyunFields.includes(key)&&aliyunVisible)||(deepseekFields.includes(key)&&deepseekVisible)||key==='mode'||key==='recognizeMode'));
 const input=(key:string,label:string,password=false)=>{
  const error=errors[key],id=`speech-${key}`;
  return <Field key={key} data-invalid={!!error}>
   <FieldLabel htmlFor={id}>{label}</FieldLabel>
   <Input id={id} aria-label={label} aria-invalid={!!error} type={password?'password':'text'} autoComplete="off" value={form[key]||''} placeholder={password&&form[key+'Set']?t('speech.t061'):''} onChange={e=>change(key,e.target.value)}/>
   {password&&form[key+'Set']&&<FieldDescription className="text-xs">{t('speech.t062')}</FieldDescription>}
   <FieldError>{error}</FieldError>
  </Field>;
 };

 return <section className="space-y-2">
  <div className="flex items-center justify-between px-1">
   <span className="text-xs font-medium text-muted-foreground">{t('speech.t063')}</span>
   <SaveStatus state={saveState}/>
  </div>
  <div className="overflow-hidden rounded-2xl bg-card dark:border dark:border-border">
  <div className="px-4 py-1 sm:px-5">
   <ItemGroup className="divide-y divide-border/60">
    <Item size="sm" className="rounded-none px-0 py-3.5" id="setting-auto-read">
     <ItemContent><ItemTitle>{t('app.t015')}</ItemTitle></ItemContent>
     <ItemActions><Switch aria-label={t('app.t015')} checked={!!form.autoRead} onCheckedChange={value=>change('autoRead',value)}/></ItemActions>
    </Item>
    <Item size="sm" className="rounded-none px-0 py-3.5" id="setting-read-scope" data-invalid={!!errors.readScope}>
     <ItemContent><ItemTitle>{t('speech.t064')}</ItemTitle><FieldError>{errors.readScope}</FieldError></ItemContent>
     <ItemActions>
      <Select value={readScopeValue(form.readScope)} onValueChange={value=>change('readScope',value)}>
       <SelectTrigger variant="inline" aria-label={t('speech.t064')} aria-invalid={!!errors.readScope}><SelectValue>{readScopes.find(([value])=>value===readScopeValue(form.readScope))?.[1]}</SelectValue></SelectTrigger>
       <SelectContent className="max-w-72">{readScopes.map(([value,label])=><SelectItem key={value} value={value} description={readScopeHints[value]}>{label}</SelectItem>)}</SelectContent>
      </Select>
     </ItemActions>
    </Item>
    <Item size="sm" className="rounded-none px-0 py-3.5" data-invalid={!!errors.readLanguage}>
     <ItemContent><ItemTitle>{t('app.t019')}</ItemTitle><FieldError>{errors.readLanguage}</FieldError></ItemContent>
     <ItemActions>
      <Select value={readLanguageValue(form.readLanguage)} onValueChange={value=>change('readLanguage',value==='auto'?'':value)}>
       <SelectTrigger variant="inline" aria-label={t('app.t019')} aria-invalid={!!errors.readLanguage}><SelectValue>{readLanguages.find(([value])=>value===readLanguageValue(form.readLanguage))?.[1]}</SelectValue></SelectTrigger>
       <SelectContent>{readLanguages.map(([value,label])=><SelectItem key={value} value={value}>{label}</SelectItem>)}</SelectContent>
      </Select>
     </ItemActions>
    </Item>
    <Item size="sm" className="rounded-none px-0 py-3.5" data-invalid={!!errors.mode}>
     <ItemContent><ItemTitle>{t('speech.t065')}</ItemTitle><FieldError>{errors.mode}</FieldError></ItemContent>
     <ItemActions>
     <Select value={form.mode} onValueChange={value=>change('mode',value)}>
      <SelectTrigger variant="inline" aria-label={t('speech.t067')} aria-invalid={!!errors.mode}><SelectValue>{modeLabels[form.mode]||t('common.t018')}</SelectValue></SelectTrigger>
      <SelectContent className="max-w-72">{modes.map(value=><SelectItem key={value} value={value} description={modeHints[value]}>{modeLabels[value]}</SelectItem>)}</SelectContent>
     </Select>
     </ItemActions>
    </Item>
    <Item size="sm" className="rounded-none px-0 py-3.5">
     <ItemContent><ItemTitle>{t('speech.t068')}</ItemTitle></ItemContent>
     <ItemActions>
      <Select value={String(form.speechRate??1)} onValueChange={value=>change('speechRate',Number(value))}>
       <SelectTrigger variant="inline" aria-label={t('speech.t068')}><SelectValue>{speechRates.find(([v])=>Number(v)===(Number(form.speechRate)||1))?.[1]||t('speech.t013')}</SelectValue></SelectTrigger>
       <SelectContent>{speechRates.map(([value,label])=><SelectItem key={value} value={value}>{label}</SelectItem>)}</SelectContent>
      </Select>
     </ItemActions>
    </Item>
    <div className="space-y-2 py-3.5">
     <div className="flex flex-wrap items-center justify-between gap-2">
      <span className="text-sm font-medium">{t('speech.t069')}</span>
      <div className="flex flex-wrap items-center gap-2">
       <Button type="button" variant="outline" size="sm" disabled={probing} onClick={checkTts}>{probing?t('keepalive.t046'):t('speech.t070')}</Button>
       <Button type="button" variant="outline" size="sm" disabled={testing} onClick={testSpeak}>{testing?t('speech.t071'):t('speech.t072')}</Button>
       {probe?.langStatus===-1&&<Button type="button" variant="outline" size="sm" onClick={installVoice}>{t('speech.t073')}</Button>}
      </div>
     </div>
     {probe?.hint&&<p className={`text-xs leading-5 ${probe.ok?'text-emerald-600':'text-amber-600'}`}>{probe.ok?'✓ ':'⚠ '}{probe.hint}</p>}
     {probe?.testHint&&<p className={`text-xs leading-5 ${probe.testOk?'text-emerald-600':'text-amber-600'}`}>{probe.testHint}</p>}
     {probe?.engines?.length>0&&<details className="text-xs text-muted-foreground">
      <summary>{t('speech.t074')}{probe.engines.length} {t('speech.t075')}</summary>
      <ul className="mt-1 space-y-0.5">
       {probe.engines.map((engine:any)=><li key={engine.name}>{engine.label}{engine.default?t('speech.t076'):''}<span className="ml-1 opacity-60">{engine.name}</span></li>)}
      </ul>
     </details>}
    </div>
    <Item size="sm" className="rounded-none px-0 py-4" data-invalid={!!errors.recognizeMode}>
     <ItemContent><ItemTitle>{t('speech.t043')}</ItemTitle><FieldError>{errors.recognizeMode}</FieldError></ItemContent>
     <ItemActions>
     <Select value={form.recognizeMode||'system'} onValueChange={value=>change('recognizeMode',value)}>
      <SelectTrigger variant="inline" aria-label={t('speech.t043')} aria-invalid={!!errors.recognizeMode}><SelectValue>{recognizeModes.find(([value])=>value===(form.recognizeMode||'system'))?.[1]}</SelectValue></SelectTrigger>
      <SelectContent>{recognizeModes.map(([value,label])=><SelectItem key={value} value={value}>{label}</SelectItem>)}</SelectContent>
     </Select>
     </ItemActions>
    </Item>
    {edgeVisible&&<div className="py-4">
     <Field>
      <FieldLabel htmlFor="speech-edgeVoice">{t('speech.t078')}</FieldLabel>
      <Select value={form.edgeVoice||'auto'} onValueChange={value=>change('edgeVoice',value==='auto'?'':value)}>
       <SelectTrigger id="speech-edgeVoice" aria-label={t('speech.t078')} className="w-full sm:w-64"><SelectValue>{edgeVoices.find(([value])=>value===(form.edgeVoice||'auto'))?.[1]||t('speech.t016')}</SelectValue></SelectTrigger>
       <SelectContent>{edgeVoices.map(([value,label])=><SelectItem key={value} value={value}>{label}</SelectItem>)}</SelectContent>
      </Select>

     </Field>
    </div>}
    {deepseekVisible&&<div className="grid gap-4 py-4 sm:grid-cols-2">
     {form.deepseekInherited&&!customDeepseekKey?(
      <Field>
       <FieldLabel>DeepSeek API Key</FieldLabel>
       <div className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-emerald-500/30 bg-emerald-500/5 px-3 py-2 text-xs text-emerald-700 dark:text-emerald-400">
        <span>{t('speech.t080')}</span>
        <button type="button" className="underline underline-offset-2 opacity-80 hover:opacity-100" onClick={()=>setCustomDeepseekKey(true)}>{t('speech.t081')}</button>
       </div>
       <FieldDescription className="text-xs">{t('speech.t082')}</FieldDescription>
      </Field>
     ):input('deepseekKey','DeepSeek API Key',true)}
     <Field data-invalid={!!errors.deepseekVoice}>
      <FieldLabel htmlFor="speech-deepseekVoice">{t('speech.t042')}</FieldLabel>
      <Select value={form.deepseekVoice||'stella'} onValueChange={value=>change('deepseekVoice',value)}>
       <SelectTrigger id="speech-deepseekVoice" aria-label={t('speech.t042')} className="w-full"><SelectValue>{deepseekVoices.find(([value])=>value===(form.deepseekVoice||'stella'))?.[1]}</SelectValue></SelectTrigger>
       <SelectContent>{deepseekVoices.map(([value,label])=><SelectItem key={value} value={value}>{label}</SelectItem>)}</SelectContent>
      </Select>
      <FieldDescription className="text-xs">{t('speech.t083')}</FieldDescription>
      <FieldError>{errors.deepseekVoice}</FieldError>
     </Field>
    </div>}
    {azureVisible&&<div className="grid gap-4 py-4 sm:grid-cols-2">{input('azureRegion',t('speech.t084'))}{input('azureVoice',t('speech.t085'))}{input('azureKey','Azure Key',true)}</div>}
    {aliyunVisible&&<div className="grid gap-4 py-4 sm:grid-cols-2">{input('aliyunAppKey',t('speech.t038'))}{input('aliyunAccessKeyId',t('speech.t039'))}{input('aliyunSecret',t('speech.t040'),true)}{input('aliyunVoice',t('speech.t086'))}</div>}
    {hiddenErrors.length>0&&<div className="py-3"><FieldError>{t('speech.t087')}{hiddenErrors.map(([key,message])=>`${labels[key]||key}：${message}`).join('；')}</FieldError></div>}
    {((!query.data&&query.isError)||saveError)&&<div className="flex flex-wrap items-center justify-between gap-2 py-3">
     <FieldError>{!query.data?t('speech.t088'):saveError}</FieldError>
     {/* 读不到设置时不能拿默认值去覆盖设备，只能重新拉；存失败则原样重试一次 */}
     <Button type="button" variant="outline" size="sm" disabled={busy} onClick={()=>{setSaveError('');setFailedSignature('');if(!query.data)query.refetch();else if(clearKeys.isError&&!dirty)clearKeys.mutate();else save.mutate(form);}}>{t('common.t023')}</Button>
    </div>}
   </ItemGroup>
   <div className="flex justify-end gap-2 border-t border-border/60 py-3">
    <Button type="button" variant="outline" size="sm" disabled={busy||!query.data} onClick={()=>{if(confirm(t('speech.t089')))clearKeys.mutate();}}>{clearKeys.isPending?t('speech.t090'):t('speech.t091')}</Button>
   </div>
  </div>
 </div>
 </section>;
}
