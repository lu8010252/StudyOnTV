import { t } from '@/i18n';
import {useEffect,useRef,useState} from 'react';
import {useMutation,useQuery,useQueryClient} from '@tanstack/react-query';
import {toast} from 'sonner';
import {api} from './api';
import {Accordion,AccordionContent,AccordionItem,AccordionTrigger} from '@/components/ui/accordion';
import {SaveStatus,type SaveState} from '@/components/ui/save-status';
import {Button} from '@/components/ui/button';
import {Card,CardContent} from '@/components/ui/card';
import {Checkbox} from '@/components/ui/checkbox';
import {Field,FieldContent,FieldDescription,FieldError,FieldGroup,FieldLabel,FieldLegend,FieldSet,FieldTitle} from '@/components/ui/field';
import {Input} from '@/components/ui/input';
import {Separator} from '@/components/ui/separator';
import {Textarea} from '@/components/ui/textarea';
import {Switch} from '@/components/ui/switch';
import {NumberValueButton} from '@/components/rules/RulePrimitives';
import {useViewPref} from '@/lib/view-prefs';

const getTypeOptions=():[string,string][]=>[['single',t('automation.t001')],['multiple',t('automation.t002')],['boolean',t('automation.t003')],['text',t('automation.t004')],['subjective',t('automation.t005')]];
const inIntRange=(v:unknown,min:number,max:number)=>{const n=Number(v);return v!==''&&v!==null&&v!==undefined&&Number.isInteger(n)&&n>=min&&n<=max;};

export default function BankAutomationPanel({sessionId}:{sessionId:number}){
 const client=useQueryClient();
 const query=useQuery({queryKey:['bankAutomation',sessionId],queryFn:()=>api('/api/bank-automation'),refetchInterval:5000});
 const [accordionValue,setAccordionValue]=useViewPref<string>('bank.automationOpen','');
 const [dirty,setDirty]=useState(false),[form,setForm]=useState<any>({sources:[],autoAi:false,minimum:30,batch:10,masteryAttempts:5,masteryAccuracy:90,topic:'',types:['single','text']});
 const [saveError,setSaveError]=useState(''),[failedSignature,setFailedSignature]=useState('');
 const signature=JSON.stringify(form);
 const latestSignature=useRef(signature);
 latestSignature.current=signature;
 useEffect(()=>{if(query.data&&!dirty)setForm((old:any)=>({...old,...query.data}));},[query.data,dirty]);
 const field=(key:string,value:any)=>{setDirty(true);setSaveError('');setForm((f:any)=>({...f,[key]:value}));};
 const save=useMutation({
  mutationFn:(body:any)=>api('/api/bank-automation','PUT',body),
  onMutate:()=>setSaveError(''),
  onSuccess:(r,body)=>{
   client.setQueryData(['bankAutomation',sessionId],r);
   if(latestSignature.current===JSON.stringify(body)){
    setForm((old:any)=>({...old,...r}));
    setDirty(false);
    setFailedSignature('');
   }
  },
  onError:(e:any,body)=>{
   setSaveError(e?.message||t('common.t008'));
   setFailedSignature(JSON.stringify(body));
   toast.error(e.message);
  },
 });
 const types:string[]=form.types||[];
 const trimmedSources=(form.sources||[]).map((s:any)=>({name:String(s?.name||'').trim(),url:String(s?.url||'').trim()}));
 const hasDraftSource=trimmedSources.some((s:any)=>!s.name||!s.url);
 const sourceNameTooLong=trimmedSources.some((s:any)=>s.name.length>40);
 const sourceInvalidUrl=trimmedSources.some((s:any)=>s.url&&!/^https?:\/\/\S+/.test(s.url));
 const sourceDupName=new Set(trimmedSources.map((s:any)=>s.name).filter(Boolean)).size!==trimmedSources.filter((s:any)=>s.name).length;
 const sourceDupUrl=new Set(trimmedSources.map((s:any)=>s.url).filter(Boolean)).size!==trimmedSources.filter((s:any)=>s.url).length;
 const sourcesValid=!hasDraftSource&&!sourceNameTooLong&&!sourceInvalidUrl&&!sourceDupName&&!sourceDupUrl;
 const missingTopic=!!form.autoAi&&!String(form.topic||'').trim();
 const topicTooLong=String(form.topic||'').trim().length>2000;
 // 即使出题范围尚未填写，也允许先保存「自动补题」开关，填好范围与模型 API 后自动生效
 const valid=sourcesValid&&inIntRange(form.minimum,1,500)&&inIntRange(form.batch,1,20)&&inIntRange(form.masteryAttempts,1,100)&&inIntRange(form.masteryAccuracy,50,100)&&!topicTooLong&&(!form.autoAi||types.length>0);
 useEffect(()=>{if(!dirty||!valid||save.isPending||failedSignature===signature)return;const timer=window.setTimeout(()=>save.mutate(form),800);return()=>window.clearTimeout(timer);},[signature,dirty,valid,save.isPending,failedSignature]);
 const sync=useMutation({
  mutationFn:()=>api('/api/bank-automation/sync','POST',{}),
  onSuccess:()=>{
   client.invalidateQueries({queryKey:['bankAutomation',sessionId]});
   client.invalidateQueries({queryKey:['bank']});
   client.invalidateQueries({queryKey:['bank-meta']});
   toast.message(t('automation.t006'));
  },
  onError:(e:any)=>toast.error(e.message),
 });
 const status=query.data?.status;
 const saveState:SaveState=save.isPending?'saving':saveError?'error':dirty?(valid?'pending':'saved'):'saved';
 return <Card className="mt-3 gap-0 overflow-hidden py-0 shadow-none">
  <Accordion type="single" collapsible value={accordionValue} onValueChange={setAccordionValue}>
   <AccordionItem value="automation" className="border-0">
   <AccordionTrigger className="px-4 py-3.5 hover:no-underline">
    <span className="me-auto text-start text-sm font-semibold">{t('automation.t007')}</span>
    <SaveStatus state={saveState}/>
   </AccordionTrigger>
   <AccordionContent className="border-t p-0">
   <CardContent className="p-4 sm:p-5">
    <FieldGroup className="gap-4">
    <FieldSet className="gap-2.5">
     <div className="flex items-center justify-between gap-2">
      <div className="min-w-0">
       <FieldLegend className="mb-0">{t('automation.t008')}</FieldLegend>
      </div>
      <Button type="button" variant="outline" size="sm" className="shrink-0" disabled={form.sources.length>=20} onClick={()=>field('sources',[...form.sources,{name:'',url:'',enabled:true}])}>{t('automation.t010')}</Button>
     </div>
     {form.sources.length>0&&<div className="space-y-2">
      {form.sources.map((source:any,i:number)=><div key={i} className="grid gap-2 rounded-xl border border-border/60 bg-muted/20 p-3 lg:grid-cols-[9rem_minmax(0,1fr)_auto_auto] lg:items-center">
       <Input aria-label={t('automation.t011')} placeholder={t('automation.t012')} value={source.name} onChange={e=>field('sources',form.sources.map((s:any,j:number)=>i===j?{...s,name:e.target.value}:s))}/>
       <Input aria-label={t('automation.t013')} placeholder="https://…/questions.json" value={source.url} onChange={e=>field('sources',form.sources.map((s:any,j:number)=>i===j?{...s,url:e.target.value}:s))}/>
       <Field orientation="horizontal" className="w-auto gap-2"><Checkbox id={`source-enabled-${i}`} checked={source.enabled!==false} onCheckedChange={checked=>field('sources',form.sources.map((s:any,j:number)=>i===j?{...s,enabled:checked===true}:s))}/><FieldLabel htmlFor={`source-enabled-${i}`} className="font-normal">{t('automation.t014')}</FieldLabel></Field>
       <Button type="button" variant="ghost" size="sm" onClick={()=>field('sources',form.sources.filter((_:any,j:number)=>i!==j))}>{t('automation.t015')}</Button>
      </div>)}
     </div>}
     {hasDraftSource&&<FieldDescription className="text-xs text-amber-600 dark:text-amber-400">{t('automation.t016')}</FieldDescription>}
     {sourceNameTooLong&&<FieldError>{t('automation.t017')}</FieldError>}
     {sourceInvalidUrl&&<FieldError>{t('automation.t018')}</FieldError>}
     {sourceDupName&&<FieldError>{t('automation.t019')}</FieldError>}
     {sourceDupUrl&&<FieldError>{t('automation.t020')}</FieldError>}
    </FieldSet>

    <Separator/>

    <FieldSet className="gap-0">
     <Field orientation="horizontal" className="items-center justify-between py-2.5">
      <FieldContent><FieldTitle className="text-sm font-semibold">{t('automation.t021')}</FieldTitle></FieldContent>
      <Switch aria-label={t('automation.t021')} className="w-8! shrink-0" checked={!!form.autoAi} onCheckedChange={v=>field('autoAi',v)}/>
     </Field>
     {form.autoAi&&<>
      <Field orientation="horizontal" className="items-center justify-between border-t border-border/60 py-3"><FieldContent><FieldTitle>{t('automation.t022')}</FieldTitle></FieldContent><NumberValueButton label={t('automation.t022')} value={Number(form.minimum)||30} min={1} max={500} unit={t('common.t009')} presets={[10,20,30,50,100]} onChange={v=>field('minimum',v)}/></Field>
      <Field orientation="horizontal" className="items-center justify-between border-t border-border/60 py-3"><FieldContent><FieldTitle>{t('automation.t023')}</FieldTitle></FieldContent><NumberValueButton label={t('automation.t023')} value={Number(form.batch)||10} min={1} max={20} unit={t('common.t009')} presets={[5,10,15,20]} onChange={v=>field('batch',v)}/></Field>
      <Field orientation="horizontal" className="items-center justify-between border-t border-border/60 py-3"><FieldContent><FieldTitle>{t('automation.t024')}</FieldTitle></FieldContent><NumberValueButton label={t('automation.t024')} value={Number(form.masteryAttempts)||5} min={1} max={100} unit={t('common.t010')} presets={[3,5,8,10,15]} onChange={v=>field('masteryAttempts',v)}/></Field>
      <Field orientation="horizontal" className="items-center justify-between border-t border-border/60 py-3"><FieldContent><FieldTitle>{t('automation.t025')}</FieldTitle></FieldContent><NumberValueButton label={t('automation.t025')} value={Number(form.masteryAccuracy)||90} min={50} max={100} unit="%" presets={[70,80,85,90,95,100]} onChange={v=>field('masteryAccuracy',v)}/></Field>
      <Field orientation="responsive" className="border-t border-border/60 py-3">
       <FieldContent><FieldTitle>{t('automation.t026')}</FieldTitle>{form.autoAi&&types.length===0&&<FieldError>{t('automation.t027')}</FieldError>}</FieldContent>
       <div className="flex flex-wrap gap-x-4 gap-y-2">
        {getTypeOptions().map(([value,label])=><Field key={value} orientation="horizontal" className="w-auto gap-2">
         <Checkbox id={`auto-type-${value}`} checked={types.includes(value)} onCheckedChange={checked=>field('types',checked?[...types,value]:types.filter((t:string)=>t!==value))}/>
         <FieldLabel htmlFor={`auto-type-${value}`} className="font-normal">{label}</FieldLabel>
        </Field>)}
       </div>
      </Field>
      <div className="space-y-1.5 border-t border-border/60 pt-3">
       <Textarea aria-label={t('automation.t028')} placeholder={t('automation.t029')} value={form.topic} onChange={e=>field('topic',e.target.value)}/>
       {missingTopic&&<FieldDescription className="text-xs text-amber-600 dark:text-amber-400">{t('automation.t030')}</FieldDescription>}
       {topicTooLong&&<FieldError>{t('automation.t031')}</FieldError>}
      </div>
     </>}
    </FieldSet>

    <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
     <div className="min-w-0 space-y-0.5 text-xs text-muted-foreground">
      {status?.at&&<p className="tabular-nums">{t('automation.t032')}{new Date(status.at).toLocaleString()} {status.message||''}</p>}
      {(status?.sources||[]).map((s:any)=><p key={s.name}>{s.name}：{s.ok?t('automation.t033', { p1: s.imported }):s.message}</p>)}
      {status?.generated!==undefined&&<p>{t('automation.t034')} {status.generated} {t('automation.t035')} {status.pausedMastered||0} {t('common.t009')}</p>}
     </div>
     <Button type="button" variant="outline" size="sm" className="ms-auto shrink-0" disabled={dirty||sync.isPending||query.data?.running} onClick={()=>sync.mutate()}>{query.data?.running?t('automation.t036'):t('automation.t037')}</Button>
    </div>
    </FieldGroup>
   </CardContent>
   </AccordionContent>
   </AccordionItem>
  </Accordion>
 </Card>;
}
