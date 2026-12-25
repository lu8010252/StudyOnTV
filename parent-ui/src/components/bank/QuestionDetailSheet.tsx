import { t } from '@/i18n';
import { Check } from 'lucide-react';
import { resolveMediaUrl } from '@/api';
import { Button } from '@/components/ui/button';
import { Badge } from '@/components/ui/badge';
import { Field as UiField, FieldDescription, FieldGroup, FieldTitle } from '@/components/ui/field';
import { Sheet, SheetContent, SheetDescription, SheetFooter, SheetHeader, SheetTitle } from '@/components/ui/sheet';
import { InlineConfirm } from '@/components/ui/inline-confirm';
import { Toolbar, ToolbarGroup } from '@/components/ui/toolbar';
import { MathText, Stars, answerOf, labels, questionImages } from './shared';

const isSvgImage=(src:string)=>/^data:image\/svg\+xml\b/i.test(src)||/\.svg(?:[?#].*)?$/i.test(src);

/** 题目详情抽屉：上一题 / 下一题只在当前这一页里翻。 */
export default function QuestionDetailSheet({current,items,togglePending,deletePending,onNavigate,onClose,onEdit,onCopy,onToggleEnabled,onRemove}:{
 current:any;
 items:any[];
 togglePending?:boolean;
 deletePending?:boolean;
 onNavigate:(id:string|null)=>void;
 onClose:()=>void;
 onEdit:(q:any,copy?:boolean)=>void;
 onCopy:(q:any)=>void;
 onToggleEnabled?:(q:any)=>void;
 onRemove:(q:any)=>void;
}){
 const index=current?items.findIndex((q:any)=>q.id===current.id):-1;
 return <Sheet open={!!current} onOpenChange={open=>{if(!open)onClose();}}>
  <SheetContent className="w-full gap-0 p-0 sm:max-w-[520px]">
   {current&&<>
   <SheetHeader className="border-b px-5 py-4 pe-12">
    <SheetTitle>{t('bank.t153')}</SheetTitle>
    <SheetDescription className="font-mono"># {current.id.slice(0,8)}</SheetDescription>
   </SheetHeader>
   <div className="flex-1 overflow-y-auto px-5 py-4">
    <Toolbar className="mb-4 flex-wrap"><ToolbarGroup><Badge variant="secondary">{labels[current.type]||t('automation.t001')}</Badge><Stars n={current.difficulty||2}/>{current.enabled===false&&<Badge variant="outline">{t('bank.t154')}</Badge>}</ToolbarGroup><ToolbarGroup className="text-xs text-muted-foreground">{current.subject&&<span>{current.subject}</span>}{current.level&&<span>· {current.level}</span>}</ToolbarGroup></Toolbar>
    <MathText text={current.q} className="mb-4 whitespace-pre-wrap text-sm font-medium leading-6"/>
    {questionImages(current).length>0&&<div className="mb-5 flex flex-wrap gap-2">{questionImages(current).map((src,i)=><img key={i} src={resolveMediaUrl(src)} alt={t('bank.t155', { p1: i+1 })} className={(isSvgImage(src)?'w-48 h-auto ':'')+'min-w-24 max-w-full max-h-52 rounded-lg border bg-white object-contain p-1 dark:bg-zinc-100'}/>)}</div>}
    {['single','multiple','boolean'].includes(current.type)&&<FieldGroup className="mb-5 gap-2">{(current.type==='boolean'?[t('bank.t156'),t('bank.t157')]:current.a||[]).map((opt:string,i:number)=>{const on=current.type==='multiple'?(current.correctIndices||[]).includes(i):i===current.k;const optImg=Array.isArray(current.optionImages)?current.optionImages[i]:'';return <UiField key={i} orientation="horizontal" className={'gap-2.5 rounded-md border p-2.5 text-sm '+(on?'border-primary/40 bg-primary/5':'')}><span className={'flex size-5 shrink-0 items-center justify-center rounded-full border text-xs '+(on?'border-primary bg-primary text-primary-foreground':'text-muted-foreground')}>{on?<Check className="size-3"/>:String.fromCharCode(65+i)}</span><div className="min-w-0 flex-1 space-y-1.5">{optImg&&<img src={resolveMediaUrl(optImg)} alt={t('bank.t158', { p1: String.fromCharCode(65+i) })} className={(isSvgImage(optImg)?'w-36 h-auto min-w-20 ':'')+'max-w-full max-h-28 rounded-md border bg-white object-contain p-1 dark:bg-zinc-100'}/>}{String(opt||'').trim()&&<MathText text={opt} className="whitespace-pre-wrap"/>}</div></UiField>;})}</FieldGroup>}
    <FieldGroup className="mb-5 gap-3"><UiField><FieldTitle>{current.type==='text'?t('bank.t159'):current.type==='subjective'?t('common.t015'):t('bank.t160')}</FieldTitle><MathText text={current.type==='text'?(current.answers||[]).join('\n'):answerOf(current)} className="whitespace-pre-wrap text-sm leading-6 text-foreground"/></UiField>{current.type==='subjective'&&current.rubric&&<UiField><FieldTitle>{t('bank.t161')}</FieldTitle><MathText text={current.rubric} className="whitespace-pre-wrap text-sm leading-6 text-foreground"/></UiField>}{current.tip&&<UiField><FieldTitle>{t('bank.t162')}</FieldTitle><MathText text={current.tip} className="whitespace-pre-wrap text-sm leading-6 text-muted-foreground"/></UiField>}</FieldGroup>
    <FieldGroup className="gap-2"><UiField><FieldTitle>{t('bank.t163')}</FieldTitle><FieldDescription>{t('bank.t164')}{current.bank||'默认题库'} {t('bank.t165')} {current.stats?.presented||0} {t('bank.t166')} {current.stats?.answered||0} {t('bank.t167')} {current.stats?.answered?Math.round(current.stats.correct/current.stats.answered*100):0}{t('bank.t168')}{current.stats?.lastCorrect===false?t('bank.t169'):current.stats?.lastCorrect===true?t('bank.t170'):t('bank.t171')}</FieldDescription></UiField><UiField><FieldTitle>{t('bank.t172')}</FieldTitle><FieldDescription className="break-all font-mono">{current.id}</FieldDescription></UiField></FieldGroup>
   </div>
   <SheetFooter className="gap-0 border-t p-3">
    <Toolbar className="flex-wrap gap-2">
     <ToolbarGroup><Button size="sm" variant="outline" disabled={index<=0} onClick={()=>onNavigate(items[index-1]?.id||null)}>{t('bank.t173')}</Button><Button size="sm" variant="outline" disabled={index<0||index>=items.length-1} onClick={()=>onNavigate(items[index+1]?.id||null)}>{t('bank.t174')}</Button></ToolbarGroup>
     <ToolbarGroup className="ms-auto">{onToggleEnabled&&<Button size="sm" variant={current.enabled===false?'outline':'ghost'} disabled={togglePending} onClick={()=>onToggleEnabled(current)}>{current.enabled===false?<>{t('bank.t175')}</>:<>{t('bank.t176')}</>}</Button>}<Button size="sm" variant="ghost" onClick={()=>onCopy(current)}>{t('bank.t177')}</Button><Button size="sm" onClick={()=>onEdit(current)}>{t('bank.t178')}</Button><InlineConfirm resetKey={current.id} pending={deletePending} confirmLabel={t('bank.t179')} onConfirm={()=>onRemove(current)} trigger={open=><Button size="sm" variant="ghost" className="text-destructive" disabled={deletePending} onClick={open}>{t('bank.t179')}</Button>}/></ToolbarGroup>
    </Toolbar>
   </SheetFooter>
   </>}
  </SheetContent>
 </Sheet>;
}
