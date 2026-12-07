import {useEffect,useRef,useState} from 'react';
import {useMutation,useQueryClient} from '@tanstack/react-query';
import {toast} from 'sonner';
import {Button} from '@/components/ui/button';
import {SaveStatus,type SaveState} from '@/components/ui/save-status';
import {Field,FieldError,FieldLabel,FieldLegend,FieldSet} from '@/components/ui/field';
import {Item,ItemContent,ItemGroup,ItemTitle} from '@/components/ui/item';
import {Textarea} from '@/components/ui/textarea';
import {NumberValueButton} from '@/components/rules/RulePrimitives';
import {LanguageSelect} from '@/components/LanguageSelect';
import {useI18n,normalizeLanguageSetting,t,type LanguageSetting} from './i18n';
import {api} from './api';

const LEGACY_ZH_PRAISE=['太棒了！','答对啦！','完全正确！','真厉害！','好样的，继续保持！','漂亮！你越来越熟练了'];
const LEGACY_ZH_ENCOURAGE=['没关系，记住正确答案就好','差一点点，下一题加油！','错误也是学习的一部分','别灰心，再接再厉！'];

const lines=(v:string)=>v.split('\n').map(s=>s.trim()).filter(Boolean);
const sameList=(a:string[],b:string[])=>a.length===b.length&&a.every((v,i)=>v===b[i]);
const phraseError=(items:string[])=>{
 const long=items.findIndex(s=>s.length>40);
 if(long>=0)return t('feedback.t001', { p1: long+1 });
 return items.length>30?t('feedback.t002'):'';
};
const themes=[
 {id:'dark',get name() { return t('feedback.t003'); },get note() { return t('feedback.t004'); },bg:'#141414',card:'#222222',text:'#E8E8E8',focus:'#2A2A2A',ring:'rgba(229,229,229,.72)'},
 {id:'light',get name() { return t('feedback.t005'); },get note() { return t('feedback.t006'); },bg:'#F4F4F4',card:'#FFFFFF',text:'#1E1E1E',focus:'#FFFFFF',ring:'rgba(30,30,30,.5)'},
 {id:'system',get name() { return t('settings.language.system'); },get note() { return t('feedback.t007'); },bg:'linear-gradient(135deg,#141414 50%,#F4F4F4 50%)',card:'#999999',text:'#999999',focus:'#B3B3B3',ring:'rgba(120,120,120,.7)'}];

/** 答题反馈（参考多邻国）：答完在题目下方显示结果和鼓励语，孩子按“继续”进入下一题 */
export default function FeedbackPanel({state,sessionId}:{state:any,sessionId:number}){
 const {locale,setLanguage,t}=useI18n();
 const client=useQueryClient();
 const config=state?.config;
 const defaultPraise=()=>[t('feedback.praise1'),t('feedback.praise2'),t('feedback.praise3'),t('feedback.praise4'),t('feedback.praise5'),t('feedback.praise6')];
 const defaultEncourage=()=>[t('feedback.encourage1'),t('feedback.encourage2'),t('feedback.encourage3'),t('feedback.encourage4')];
 const isDefaultPraise=(list?:string[])=>!list||list.length===0||sameList(list,LEGACY_ZH_PRAISE)||sameList(list,defaultPraise());
 const isDefaultEncourage=(list?:string[])=>!list||list.length===0||sameList(list,LEGACY_ZH_ENCOURAGE)||sameList(list,defaultEncourage());

 const [praise,setPraise]=useState(''),[encourage,setEncourage]=useState(''),[auto,setAuto]=useState('0'),[dirty,setDirty]=useState(false);
 const [saved,setSaved]=useState(false),[saveError,setSaveError]=useState(''),[failedSignature,setFailedSignature]=useState('');
 const praiseItems=lines(praise),encourageItems=lines(encourage);
 const seconds=Number(auto);
 const autoError=auto.trim()===''||!Number.isInteger(seconds)||seconds<0||seconds>30?t('feedback.t008'):'';
 const praiseError=phraseError(praiseItems),encourageError=phraseError(encourageItems);
 const valid=!autoError&&!praiseError&&!encourageError;
 const payload={
  praisePhrases:isDefaultPraise(praiseItems)?[]:praiseItems,
  encouragePhrases:isDefaultEncourage(encourageItems)?[]:encourageItems,
  autoNextSeconds:seconds,
 };
 const signature=JSON.stringify(payload);
 const latestSignature=useRef(signature);
 latestSignature.current=signature;
 useEffect(()=>{
  if(config&&!dirty){
   const rawPraise:string[]=Array.isArray(config.praisePhrases)?config.praisePhrases:[];
   const rawEncourage:string[]=Array.isArray(config.encouragePhrases)?config.encouragePhrases:[];
   setPraise((isDefaultPraise(rawPraise)?defaultPraise():rawPraise).join('\n'));
   setEncourage((isDefaultEncourage(rawEncourage)?defaultEncourage():rawEncourage).join('\n'));
   setAuto(String(config.autoNextSeconds??0));
  }
 },[config,locale,dirty]);
 const theme=useMutation({mutationFn:(id:string)=>api('/api/config','PUT',{theme:id}),onSuccess:()=>{client.invalidateQueries({queryKey:['state',sessionId]});toast.success(t('feedback.themeApplied'));},onError:(e:any)=>toast.error(e.message)});
 const langMutation=useMutation({
  mutationFn:(next:LanguageSetting)=>api('/api/config','PUT',{language:next}),
  onSuccess:(_,next)=>{setLanguage(next);client.invalidateQueries({queryKey:['state',sessionId]});client.invalidateQueries({queryKey:['device',sessionId]});toast.success(t('settings.language.applied'));},
  onError:(e:any)=>toast.error(e.message),
 });
 const save=useMutation({
  mutationFn:(body:typeof payload)=>api('/api/config','PUT',body),
  onMutate:()=>setSaveError(''),
  onSuccess:(_,body)=>{
   if(latestSignature.current===JSON.stringify(body)){setDirty(false);setSaved(true);setFailedSignature('');}
   client.invalidateQueries({queryKey:['state',sessionId]});
  },
  onError:(e:any,body)=>{setSaveError(e.message||t('common.t008'));setFailedSignature(JSON.stringify(body));}
 });
 useEffect(()=>{
  if(!dirty||!valid||save.isPending||failedSignature===signature)return;
  const timer=window.setTimeout(()=>save.mutate(payload),700);
  return()=>window.clearTimeout(timer);
 },[dirty,valid,save.isPending,failedSignature,signature]);
 const change=(setter:(value:string)=>void,value:string)=>{setDirty(true);setSaved(false);setSaveError('');setter(value);};
 function restoreDefaults(){
  setDirty(true);setSaved(false);setSaveError('');
  setPraise(defaultPraise().join('\n'));
  setEncourage(defaultEncourage().join('\n'));
 }
 const saveState:SaveState=save.isPending?'saving':saveError?'error':dirty?(valid?'pending':'error'):saved?'saved':'idle';
 const current=['dark','light','system'].includes(config?.theme)?config.theme:'dark';
 const currentLanguage=normalizeLanguageSetting(config?.language);

 return <section className="space-y-2">
  <div className="flex items-center justify-between px-1">
   <span className="text-xs font-medium text-muted-foreground">{t('feedback.sectionTitle')}</span>
   <SaveStatus state={saveState}/>
  </div>
  <div className="overflow-hidden rounded-2xl bg-card dark:border dark:border-border">
  <div className="px-4 py-1 sm:px-5">
   <ItemGroup className="divide-y divide-border/60">
    <Item size="sm" className="rounded-none px-0 py-3.5" id="setting-language">
     <ItemContent>
      <ItemTitle>{t('settings.language.label')}</ItemTitle>
     </ItemContent>
     <LanguageSelect value={currentLanguage} disabled={langMutation.isPending} onChange={next=>langMutation.mutate(next)}/>
    </Item>
    <Item size="sm" className="flex-col items-stretch rounded-none px-0 py-4">
     <FieldSet className="gap-3">
     <FieldLegend variant="label" className="mb-0">{t('feedback.t009')}</FieldLegend>
     <div className="grid grid-cols-3 gap-2">
      {themes.map(th=>{
       const on=current===th.id;
       return <Button key={th.id} type="button" variant={on?'secondary':'outline'} aria-pressed={on} disabled={theme.isPending} onClick={()=>theme.mutate(th.id)} className="h-auto min-w-0 flex-col items-stretch justify-start gap-1.5 whitespace-normal rounded-xl p-1.5 text-left">
        <div className="flex h-12 w-full flex-col justify-between rounded-lg p-2 sm:h-14" style={{background:th.bg}}>
         <div className="h-1.5 w-8 rounded-full" style={{background:th.text,opacity:.85}}/>
         <div className="flex gap-1"><div className="h-3.5 flex-1 rounded-sm sm:h-4" style={{background:th.focus,boxShadow:`inset 0 0 0 2px ${th.ring}`}}/><div className="h-3.5 flex-1 rounded-sm sm:h-4" style={{background:th.card}}/></div>
        </div>
        <div className="w-full px-0.5 pb-0.5"><div className="text-xs font-medium">{th.name}{on&&' ✓'}</div></div>
       </Button>;
      })}
     </div>
    </FieldSet>
    </Item>
    <Item size="sm" className="rounded-none px-0 py-3.5" data-invalid={!!autoError}>
     <ItemContent>
      <ItemTitle>{t('feedback.t010')}</ItemTitle>
      <FieldError>{autoError}</FieldError>
     </ItemContent>
     <NumberValueButton label={t('feedback.t011')} value={Number(auto)||0} min={0} max={30} unit={t('rules.t065')} zeroLabel={t('feedback.t012')} presets={[0,2,3,5,10,15]} onChange={v=>change(setAuto,String(v))}/>
    </Item>
    <div className="grid gap-4 py-4 sm:grid-cols-2">
      <Field data-invalid={!!praiseError}>
       <FieldLabel htmlFor="feedback-praise">{t('feedback.t013')}</FieldLabel>
       <Textarea id="feedback-praise" aria-invalid={!!praiseError} className="min-h-24 resize-y" rows={4} value={praise} onChange={e=>change(setPraise,e.target.value)}/>
       <FieldError>{praiseError}</FieldError>
      </Field>
      <Field data-invalid={!!encourageError}>
       <FieldLabel htmlFor="feedback-encourage">{t('feedback.t014')}</FieldLabel>
       <Textarea id="feedback-encourage" aria-invalid={!!encourageError} className="min-h-24 resize-y" rows={4} value={encourage} onChange={e=>change(setEncourage,e.target.value)}/>
       <FieldError>{encourageError}</FieldError>
      </Field>
    </div>
   </ItemGroup>
  </div>
  <div className="flex justify-end border-t border-border/60 px-4 py-3 sm:px-5">
   <Button type="button" variant="outline" size="sm" onClick={restoreDefaults}>{t('feedback.t015')}</Button>
  </div>
  </div>
 </section>;
}
