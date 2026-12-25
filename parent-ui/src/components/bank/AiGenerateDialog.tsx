import { t } from '@/i18n';
import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ChevronRight, ExternalLink } from 'lucide-react';
import { toast } from 'sonner';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Checkbox } from '@/components/ui/checkbox';
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { Field as UiField, FieldError, FieldGroup, FieldLabel, FieldTitle } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { Tabs, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { Textarea } from '@/components/ui/textarea';
import { Toolbar, ToolbarGroup } from '@/components/ui/toolbar';
import { api, getHost } from '@/api';
import { copyText } from '@/lib/clipboard';
import { handleBanksAddedWithToast } from '@/components/study/bank-scope';
import { ChoiceSelect, MathText, Stars, answerOf, labels } from './shared';

export type AiGeneratePreset={
 fromWrongBook?:boolean;
 subject?:string;
 level?:string;
 bank?:string;
 topic?:string;
 extra?:string;
};

const NEW_BANK='__new_bank__';

const PROMPT_TEMPLATES:{label:string;subject:string;topic:string;extra:string}[]=[
 {get label() { return t('bank.t001'); },get subject() { return t('bank.t002'); },get topic() { return t('bank.t003'); },get extra() { return t('bank.t004'); }},
 {get label() { return t('bank.t005'); },get subject() { return t('bank.t006'); },get topic() { return t('bank.t007'); },get extra() { return t('bank.t008'); }},
 {get label() { return t('bank.t009'); },get subject() { return t('bank.t010'); },get topic() { return t('bank.t011'); },get extra() { return t('bank.t012'); }},
 {get label() { return t('bank.tplListeningLabel'); },get subject() { return t('bank.t010'); },get topic() { return t('bank.tplListeningTopic'); },get extra() { return t('bank.tplListeningExtra'); }},
 {get label() { return t('bank.t013'); },get subject() { return t('bank.t006'); },get topic() { return t('bank.t014'); },get extra() { return t('bank.t015'); }},
 {get label() { return t('bank.t016'); },get subject() { return t('bank.t017'); },get topic() { return t('bank.t018'); },get extra() { return t('bank.t019'); }},
 {get label() { return t('bank.t020'); },subject:'',get topic() { return t('bank.t021'); },get extra() { return t('bank.t022'); }},
];

function resolveAgentBaseUrl():string{
 const raw=getHost();
 if(/^https?:\/\//i.test(raw))return raw;
 const target=raw||(typeof location!=='undefined'?location.host:'127.0.0.1:8099');
 const proto=typeof location!=='undefined'&&(!raw||raw===location.host)&&location.protocol==='https:'?'https:':'http:';
 return `${proto}//${target}`;
}

/** AI 出题：支持「错题举一反三」与「按考点模板出题」，也可交给外部 Agent；生成结果先预览再入库 */
export default function AiGenerateDialog({open,onOpenChange,sessionId,onOpenImport,initialPreset,onSaved}:{
 open:boolean;
 onOpenChange:(open:boolean)=>void;
 sessionId:number;
 onOpenImport?:()=>void;
 initialPreset?:AiGeneratePreset|null;
 onSaved?:(message:string,savedBanks:string[])=>void;
}){
 const client=useQueryClient();
 const [aiTab,setAiTab]=useState<'api'|'agent'>(initialPreset?'api':'api');
 const [aiForm,setAiForm]=useState({
  fromWrongBook:false,
  topic:'',
  subject:'',
  level:'',
  bank:'默认题库',
  types:{single:true,multiple:true,boolean:true,text:true,subjective:false} as Record<string,boolean>,
  count:10,
  difficulty:'mixed',
  extra:'',
  withTip:true,
  skipDuplicates:true,
 });
 const [aiLoading,setAiLoading]=useState(false);
 const [aiItems,setAiItems]=useState<any[]>([]);
 const [aiError,setAiError]=useState('');
 const [manualBank,setManualBank]=useState(false);
 const grading=useQuery({queryKey:['grading',sessionId],queryFn:()=>api('/api/grading'),enabled:open});
 const metaQuery=useQuery({queryKey:['bank-meta',sessionId],queryFn:()=>api('/api/questions/meta'),enabled:open,staleTime:30000});
 const meta=metaQuery.data||{banks:[],subjects:[],levels:[],wrong:0};
 const bankOptions=Array.from(new Set([...(meta.banks||[]),aiForm.bank||'默认题库'].filter(Boolean))) as string[];
 const subjectOptions=(meta.subjects||[]).filter(Boolean) as string[];
 const levelOptions=(meta.levels||[]).filter(Boolean) as string[];
 const configured=!!(grading.data?.endpoint&&grading.data?.model&&(grading.data?.hasKey||grading.data?.provider==='ollama'||grading.data?.provider==='custom'));
 const aiProvider=(grading.data?.providers||[]).find((p:any)=>p.id===grading.data?.provider)?.name||'AI';

 useEffect(()=>{
  if(!open)return;
  setAiError('');
  setAiItems([]);
  setManualBank(false);
  if(initialPreset){
   setAiTab('api');
   setAiForm(prev=>({
    ...prev,
    fromWrongBook:initialPreset.fromWrongBook??false,
    subject:initialPreset.subject??prev.subject,
    level:initialPreset.level??prev.level,
    bank:initialPreset.bank||(initialPreset.fromWrongBook?t('bank.t023'):prev.bank),
    topic:initialPreset.topic??'',
    extra:initialPreset.extra??'',
   }));
  }
 },[open,initialPreset]);

 const saveGenerated=useMutation({
  mutationFn:(items:any[])=>api('/api/questions','POST',{items}),
  onSuccess:(r:any,items:any[])=>{
   const prevBanks=Array.isArray(meta.banks)?meta.banks:[];
   const savedBanks=Array.from(new Set(items.map((q:any)=>String(q?.bank||'').trim()||'默认题库')));
   const message=t('bank.t024', { p1: r.added });
   client.invalidateQueries({queryKey:['bank']});
   client.invalidateQueries({queryKey:['bank-meta']});
   client.invalidateQueries({queryKey:['analytics']});
   setAiItems([]);onOpenChange(false);
   if(onSaved)onSaved(message,savedBanks);
   else void handleBanksAddedWithToast(client,sessionId,message,savedBanks,prevBanks);
  },
  onError:(e:any)=>toast.error(e.message),
 });

 async function generate(){
  if(!configured)return toast.error(t('bank.t025'));
  if(!aiForm.fromWrongBook&&!aiForm.topic.trim())return toast.error(t('bank.t026'));
  if(!Object.values(aiForm.types).some(Boolean))return toast.error(t('bank.t027'));
  setAiLoading(true);setAiError('');
  try{
   const fallbackSubject=aiForm.subject.trim();
   const fallbackLevel=aiForm.level.trim();
   const fallbackBank=aiForm.bank.trim()||'默认题库';
   const result=await api('/api/questions/generate','POST',{
    fromWrongBook:aiForm.fromWrongBook,
    topic:aiForm.topic.trim(),
    subject:fallbackSubject,
    level:fallbackLevel,
    bank:fallbackBank,
    types:Object.keys(aiForm.types).filter(k=>aiForm.types[k]),
    count:aiForm.count,
    difficulty:aiForm.difficulty,
    extra:aiForm.extra,
    withTip:aiForm.withTip,
    skipDuplicates:aiForm.skipDuplicates,
   },90000);
   setAiItems((result.items||[]).map((q:any)=>({
    ...q,
    subject:q.subject||fallbackSubject,
    level:q.level||fallbackLevel,
    bank:q.bank||fallbackBank,
    include:true,
   })));
   const skipped=result.duplicates?t('bank.t028', { p1: result.duplicates }):'';
   toast.success(t('bank.t029', { p1: (result.items||[]).length, p2: skipped }));
  }catch(e:any){setAiError(e.message);}
  finally{setAiLoading(false);}
 }

 const copy=async(value:string)=>{
  const r=await copyText(value);
  if(r==='ok')toast.success(t('bank.t030'));
  else if(r==='empty')toast.error(t('bank.t031'));
  else toast.error(t('common.t013'));
 };

 const base=resolveAgentBaseUrl();
 const scopeDesc=[aiForm.level.trim(),aiForm.subject.trim(),aiForm.topic.trim()].filter(Boolean).join(' · ')||t('bank.t032');
 const agentPrompt=`请给「题了个题」出 ${aiForm.count} 道题，范围：${scopeDesc}${aiForm.fromWrongBook?t('bank.t033'):''}。\n只返回 JSON：{"items":[{"type":"single","q":"题干","a":["选项A","选项B"],"k":1,"difficulty":2,"subject":"${aiForm.subject.trim()||t('bank.t002')}","level":"${aiForm.level.trim()||t('bank.t034')}","bank":"${aiForm.bank.trim()||'默认题库'}","tip":"解析"}]}\ntype 可用 single / multiple（correctIndices）/ boolean（a 固定 ["正确","错误"]，k 0 或 1）/ text（answers）/ subjective（modelAnswer、rubric）。\n难度 1-5，题干不要 HTML。完整字段和示例：https://github.com/chadyi/StudyOnTV/blob/main/docs/question-format.md`;
 const jsonPrompt=agentPrompt+t('bank.t035', { p1: base });
 const aiSelected=aiItems.filter((q:any)=>q.include).length;

 return <Dialog open={open} onOpenChange={v=>{if(!v&&!aiLoading)onOpenChange(false);}}>
  <DialogContent className="grid max-h-[90dvh] grid-rows-[auto_auto_minmax(0,1fr)_auto] overflow-hidden p-0 sm:max-w-3xl">
   <DialogHeader className="border-b px-5 py-4">
    <DialogTitle className="flex items-center gap-2">{t('bank.t036')}</DialogTitle>
   </DialogHeader>
   <Tabs value={aiTab} onValueChange={value=>setAiTab(value as 'api'|'agent')} className="border-b px-5 py-2">
    <TabsList className="w-full justify-start sm:w-auto">
     <TabsTrigger value="api">{t('bank.t037')}</TabsTrigger>
     <TabsTrigger value="agent">{t('bank.t038')}</TabsTrigger>
    </TabsList>
   </Tabs>
   <div className="min-h-0 overflow-y-auto px-5 py-4">
    {aiTab==='api'?<>
     <button
      type="button"
      onClick={()=>{onOpenChange(false);location.hash='/settings/ai';}}
      className={`mb-4 flex w-full items-center justify-between gap-2 rounded-xl px-3.5 py-2.5 text-left text-xs transition-opacity active:opacity-75 ${configured?'bg-secondary/60 text-muted-foreground':'bg-status-warning/10 text-status-warning'}`}
     >
      <span className="min-w-0 truncate">{configured?`${aiProvider} · ${grading.data?.model}`:t('bank.t039')}</span>
      <span className="inline-flex shrink-0 items-center gap-0.5 font-medium">
       <span>{configured?t('bank.t040'):t('bank.t041')}</span>
       <ChevronRight className="size-3.5 opacity-75"/>
      </span>
     </button>
     {aiItems.length===0?<FieldGroup className="gap-4">
      <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
       <button
        type="button"
        onClick={()=>setAiForm(f=>({...f,fromWrongBook:true,bank:f.bank==='默认题库'?t('bank.t023'):f.bank}))}
        className={`flex items-center justify-between gap-2 rounded-xl border px-3.5 py-3 text-left transition-colors ${aiForm.fromWrongBook?'border-primary bg-primary/5 ring-1 ring-primary/30':'border-border/70 hover:bg-muted/40'}`}
       >
        <span className="flex items-center gap-1.5 text-sm font-semibold">{t('bank.t042')}</span>
        {meta.wrong?<Badge variant="secondary" className="text-[11px] tabular-nums">{meta.wrong} {t('common.t004')}</Badge>:null}
       </button>
       <button
        type="button"
        onClick={()=>setAiForm(f=>({...f,fromWrongBook:false}))}
        className={`flex items-center justify-between gap-2 rounded-xl border px-3.5 py-3 text-left transition-colors ${!aiForm.fromWrongBook?'border-primary bg-primary/5 ring-1 ring-primary/30':'border-border/70 hover:bg-muted/40'}`}
       >
        <span className="flex items-center gap-1.5 text-sm font-semibold">{t('bank.t043')}</span>
       </button>
      </div>

      {!aiForm.fromWrongBook&&(
       <UiField>
        <FieldLabel>{t('bank.t044')}</FieldLabel>
        <div className="flex flex-wrap gap-1.5">
         {PROMPT_TEMPLATES.map(tpl=>(
          <Button
           key={tpl.label}
           type="button"
           size="sm"
           variant="outline"
           className="h-7 rounded-full px-3 text-xs"
           onClick={()=>setAiForm(f=>({
            ...f,
            subject:tpl.subject||f.subject,
            topic:f.level?`${f.level}${tpl.subject} ${tpl.topic}`:`${tpl.subject?tpl.subject+' ':''}${tpl.topic}`,
            extra:tpl.extra,
           }))}
          >
           {tpl.label}
          </Button>
         ))}
        </div>
       </UiField>
      )}

      <FieldGroup className="grid grid-cols-1 gap-3 sm:grid-cols-3">
       <UiField>
        <FieldLabel htmlFor="ai-subject">{aiForm.fromWrongBook?t('bank.t045'):t('bank.t046')}</FieldLabel>
        <Input id="ai-subject" placeholder={aiForm.fromWrongBook?t('common.t014'):t('bank.t047')} value={aiForm.subject} onChange={e=>setAiForm({...aiForm,subject:e.target.value})}/>
        {subjectOptions.length>0&&(
         <div className="flex flex-wrap gap-1 pt-0.5">
          {subjectOptions.map(v=>(
           <button key={v} type="button" onClick={()=>setAiForm(f=>({...f,subject:f.subject===v?'':v}))} className={`rounded-full border px-2 py-0.5 text-[11px] transition-colors ${aiForm.subject===v?'border-primary bg-primary/10 text-primary':'border-border/70 text-muted-foreground hover:text-foreground'}`}>{v}</button>
          ))}
         </div>
        )}
       </UiField>
       <UiField>
        <FieldLabel htmlFor="ai-level">{t('bank.t048')}</FieldLabel>
        <Input id="ai-level" placeholder={t('bank.t049')} value={aiForm.level} onChange={e=>setAiForm({...aiForm,level:e.target.value})}/>
        {levelOptions.length>0&&(
         <div className="flex flex-wrap gap-1 pt-0.5">
          {levelOptions.map(v=>(
           <button key={v} type="button" onClick={()=>setAiForm(f=>({...f,level:f.level===v?'':v}))} className={`rounded-full border px-2 py-0.5 text-[11px] transition-colors ${aiForm.level===v?'border-primary bg-primary/10 text-primary':'border-border/70 text-muted-foreground hover:text-foreground'}`}>{v}</button>
          ))}
         </div>
        )}
       </UiField>
       <UiField>
        <FieldLabel htmlFor="ai-bank">{t('bank.t050')}</FieldLabel>
        {manualBank?(
         <div className="flex items-center gap-1.5">
          <Input id="ai-bank" autoFocus placeholder={t('bank.t209')} value={aiForm.bank} onChange={e=>setAiForm({...aiForm,bank:e.target.value})}/>
          <Button type="button" size="sm" variant="ghost" className="shrink-0 px-2" onClick={()=>{setManualBank(false);if(!aiForm.bank.trim())setAiForm(f=>({...f,bank:meta.banks?.[0]||'默认题库'}));}}>{t('bank.t210')}</Button>
         </div>
        ):(
         <Select value={aiForm.bank||'默认题库'} onValueChange={v=>{if(v===NEW_BANK){setManualBank(true);setAiForm(f=>({...f,bank:''}));}else{setAiForm(f=>({...f,bank:v}));}}}>
          <SelectTrigger id="ai-bank" aria-label={t('bank.t050')} className="w-full"><SelectValue placeholder={t('bank.t211')}/></SelectTrigger>
          <SelectContent>
           {bankOptions.map(bank=><SelectItem key={bank} value={bank}>{bank}</SelectItem>)}
           <SelectItem value={NEW_BANK}>{t('bank.t212')}</SelectItem>
          </SelectContent>
         </Select>
        )}
       </UiField>
      </FieldGroup>

      <UiField>
       <FieldLabel htmlFor="ai-topic">{aiForm.fromWrongBook?t('bank.t051'):t('bank.t052')}</FieldLabel>
       <Input id="ai-topic" placeholder={aiForm.fromWrongBook?t('bank.t053'):t('bank.t054')} value={aiForm.topic} onChange={e=>setAiForm({...aiForm,topic:e.target.value})}/>
      </UiField>

      <UiField><FieldLabel>{t('bank.t055')}</FieldLabel><FieldGroup data-slot="checkbox-group" className="flex flex-row flex-wrap gap-4">{Object.entries(labels).map(([k,v])=><UiField key={k} orientation="horizontal" className="w-auto"><Checkbox id={`ai-type-${k}`} checked={!!aiForm.types[k]} onCheckedChange={checked=>setAiForm({...aiForm,types:{...aiForm.types,[k]:checked===true}})}/><FieldLabel htmlFor={`ai-type-${k}`} className="font-normal">{v}</FieldLabel></UiField>)}</FieldGroup></UiField>
      <FieldGroup className="grid grid-cols-1 gap-4 sm:grid-cols-2">
       <UiField><FieldLabel htmlFor="ai-count">{t('bank.t056')}</FieldLabel><ChoiceSelect id="ai-count" label={t('bank.t057')} value={String(aiForm.count)} onChange={value=>setAiForm({...aiForm,count:Number(value)})} options={[5,10,15,20].map(n=>[String(n),t('bank.t058', { p1: n })])}/></UiField>
       <UiField><FieldLabel htmlFor="ai-difficulty">{t('bank.t059')}</FieldLabel><ChoiceSelect id="ai-difficulty" label={t('bank.t060')} value={aiForm.difficulty} onChange={value=>setAiForm({...aiForm,difficulty:value})} options={[['mixed',t('bank.t061')],...[1,2,3,4,5].map(n=>[String(n),t('bank.t062')+'★'.repeat(n)] as [string,string])]}/></UiField>
      </FieldGroup>
      <UiField><FieldLabel htmlFor="ai-extra">{t('bank.t063')}</FieldLabel><Textarea id="ai-extra" rows={2} placeholder={t('bank.t064')} value={aiForm.extra} onChange={e=>setAiForm({...aiForm,extra:e.target.value})}/></UiField>
      <FieldGroup data-slot="checkbox-group" className="flex flex-row flex-wrap gap-4">
       <UiField orientation="horizontal" className="w-auto"><Checkbox id="ai-with-tip" checked={aiForm.withTip} onCheckedChange={checked=>setAiForm({...aiForm,withTip:checked===true})}/><FieldLabel htmlFor="ai-with-tip" className="font-normal">{t('bank.t065')}</FieldLabel></UiField>
       <UiField orientation="horizontal" className="w-auto"><Checkbox id="ai-skip-duplicates" checked={aiForm.skipDuplicates} onCheckedChange={checked=>setAiForm({...aiForm,skipDuplicates:checked===true})}/><FieldLabel htmlFor="ai-skip-duplicates" className="font-normal">{t('bank.t066')}</FieldLabel></UiField>
      </FieldGroup>
      {aiError&&<FieldError>{aiError}</FieldError>}
     </FieldGroup>:<>
      <Toolbar className="mb-3 flex-wrap gap-2"><ToolbarGroup><span className="text-xs text-muted-foreground">{aiItems.length} {t('bank.t067')}{aiForm.bank.trim()||'默认题库'}」</span></ToolbarGroup><ToolbarGroup className="ms-auto"><Button size="sm" variant="ghost" onClick={()=>setAiItems([])}>{t('bank.t068')}</Button></ToolbarGroup></Toolbar>
      <FieldGroup className="gap-2.5">
       {aiItems.map((q:any,i:number)=>{
        const choiceOpts=['single','multiple'].includes(q.type)&&Array.isArray(q.a)?q.a:[];
        const correctSet=new Set<number>(q.type==='multiple'?(q.correctIndices||[]):typeof q.k==='number'?[q.k]:[]);
        return <UiField key={i} orientation="horizontal" className="items-start rounded-md border p-3">
         <Checkbox className="mt-1" checked={q.include} onCheckedChange={checked=>setAiItems(list=>list.map((x,j)=>j===i?{...x,include:checked===true}:x))}/>
         <div className="min-w-0 flex-1 space-y-1.5">
          <Toolbar className="flex-wrap gap-1.5">
           <ToolbarGroup>
            <Badge variant="secondary">{labels[q.type]||t('automation.t001')}</Badge>
            <Stars n={q.difficulty||2}/>
            {q.subject&&<span className="text-xs text-muted-foreground">{q.subject}</span>}
            {q.level&&<span className="text-xs text-muted-foreground">· {q.level}</span>}
           </ToolbarGroup>
          </Toolbar>
          <MathText text={q.q} className="whitespace-pre-wrap text-sm font-medium leading-6"/>
          {q.listen&&<p className="rounded bg-muted/40 px-2 py-1 text-xs text-muted-foreground">{q.listen}</p>}
          {choiceOpts.length>0&&(
           <div className="grid grid-cols-1 gap-1 pt-0.5 sm:grid-cols-2">
            {choiceOpts.map((opt:string,oi:number)=>{
             const isRight=correctSet.has(oi);
             return <div key={oi} className={`flex items-start gap-1.5 rounded border px-2 py-1 text-xs ${isRight?'border-status-success/40 bg-status-success/10 font-medium text-foreground':'border-border/60 bg-muted/20 text-muted-foreground'}`}>
              <span className="shrink-0 font-mono">{String.fromCharCode(65+oi)}.</span>
              <MathText text={opt} className="min-w-0 flex-1 whitespace-pre-wrap"/>
             </div>;
            })}
           </div>
          )}
          <MathText text={t('bank.t069')+answerOf(q)} className="text-xs font-medium text-status-success"/>
          {q.tip&&<MathText text={t('bank.t070')+q.tip} className="whitespace-pre-wrap text-xs leading-5 text-muted-foreground"/>}
         </div>
        </UiField>;
       })}
      </FieldGroup>
     </>}
    </>:<FieldGroup className="gap-5">
     <UiField>
      <FieldTitle className="flex items-center gap-2">{t('bank.t071')}</FieldTitle>
      <Toolbar className="flex-wrap"><ToolbarGroup><Button size="sm" onClick={()=>copy(jsonPrompt)}>{t('bank.t083')}</Button><Button size="sm" variant="outline" onClick={()=>copy('https://github.com/chadyi/StudyOnTV/blob/main/docs/ai-api.md')}><ExternalLink/>{t('bank.t084')}</Button></ToolbarGroup></Toolbar>
     </UiField>
     <UiField>
      <FieldTitle className="flex items-center gap-2">{t('bank.t085')}</FieldTitle>
      <Toolbar className="flex-wrap"><ToolbarGroup><Button size="sm" variant="outline" onClick={()=>copy(agentPrompt)}>{t('bank.t087')}</Button>{onOpenImport&&<Button size="sm" variant="outline" onClick={()=>{onOpenChange(false);onOpenImport();}}>{t('bank.t088')}</Button>}</ToolbarGroup></Toolbar>
     </UiField>
    </FieldGroup>}
   </div>
   <DialogFooter className="border-t px-5 py-3">
    {aiTab==='api'&&aiItems.length===0&&<><Button variant="outline" onClick={()=>onOpenChange(false)} disabled={aiLoading}>{t('common.t001')}</Button><Button onClick={generate} disabled={aiLoading||!configured}>{aiLoading?t('bank.t090'):aiForm.fromWrongBook?t('bank.t091'):t('bank.t092')}</Button></>}
    {aiTab==='api'&&aiItems.length>0&&<><Button variant="outline" className="me-auto" onClick={()=>setAiItems([])} disabled={saveGenerated.isPending}>{t('bank.t068')}</Button><Button disabled={!aiSelected||saveGenerated.isPending} onClick={()=>{const fbBank=aiForm.bank.trim()||'默认题库',fbSubj=aiForm.subject.trim(),fbLvl=aiForm.level.trim();saveGenerated.mutate(aiItems.filter((q:any)=>q.include).map(({include,...q}:any)=>({...q,bank:q.bank||fbBank,subject:q.subject||fbSubj,level:q.level||fbLvl})));}}>{saveGenerated.isPending?t('common.t002'):t('bank.t093', { p1: aiSelected })}</Button></>}
    {aiTab==='agent'&&<Button variant="outline" onClick={()=>onOpenChange(false)}>{t('bank.t094')}</Button>}
   </DialogFooter>
  </DialogContent>
 </Dialog>;
}
