import { t } from '@/i18n';
import {Button} from '@/components/ui/button';
import {Input} from '@/components/ui/input';
import {Select,SelectContent,SelectItem,SelectTrigger,SelectValue} from '@/components/ui/select';
import {FieldDescription} from '@/components/ui/field';
import {Plus,Trash2} from 'lucide-react';
import {useEffect,useState,type ReactNode} from 'react';
import type {ExemptWindow,TimePoint} from './schema';

const getDays=()=>[t('timepoints.t001'),t('timepoints.t002'),t('timepoints.t003'),t('timepoints.t004'),t('timepoints.t005'),t('timepoints.t006'),t('timepoints.t007')];
const HOURS=Array.from({length:24},(_,i)=>String(i).padStart(2,'0'));
const MINUTES=Array.from({length:60},(_,i)=>String(i).padStart(2,'0'));

/** 秒级 id：局域网 http 页面不是安全上下文，不能用 crypto.randomUUID。 */
function newId(prefix:string){return prefix+Date.now().toString(36)+Math.random().toString(36).slice(2,8);}

/** 分钟精度的开始 / 结束时间选择（时 + 分两个下拉，和页签里其它控件风格一致）。 */
export function TimePicker({value,onChange,label}:{value:string;onChange:(value:string)=>void;label:string}){
 const [hour,minute]=/^\d\d:\d\d$/.test(value)?value.split(':'):['00','00'];
 const set=(h:string,m:string)=>onChange(h+':'+m);
 return <div className="flex items-center gap-1" role="group" aria-label={label}>
  <Select value={hour} onValueChange={h=>set(h,minute)}>
   <SelectTrigger size="sm" aria-label={label+t('timepoints.t008')} className="w-[4.5rem]"><SelectValue>{hour}</SelectValue></SelectTrigger>
   <SelectContent className="max-h-64">{HOURS.map(h=><SelectItem key={h} value={h}>{h}</SelectItem>)}</SelectContent>
  </Select>
  <span className="text-xs text-muted-foreground">:</span>
  <Select value={minute} onValueChange={m=>set(hour,m)}>
   <SelectTrigger size="sm" aria-label={label+t('timepoints.t009')} className="w-[4.5rem]"><SelectValue>{minute}</SelectValue></SelectTrigger>
   <SelectContent className="max-h-64">{MINUTES.map(m=><SelectItem key={m} value={m}>{m}</SelectItem>)}</SelectContent>
  </Select>
 </div>;
}

function DayPicker({value,onChange,label}:{value:number[];onChange:(value:number[])=>void;label:string}){
 const days=Array.isArray(value)?value:[];
 return <div className="flex flex-wrap gap-1" role="group" aria-label={label+t('timepoints.t010')}>
  {getDays().map((name,index)=>{
   const on=days.includes(index);
   return <Button key={name} type="button" size="sm" variant={on?'default':'outline'} aria-pressed={on}
    aria-label={label+t('timepoints.t011')+name} title={t('timepoints.t012')+name} className="size-8 px-0"
    onClick={()=>onChange(on?days.filter(v=>v!==index):[...days,index].sort((a,b)=>a-b))}>{name}</Button>;
  })}
 </div>;
}

function Row({label,children,onRemove}:{label:string;children:ReactNode;onRemove:()=>void}){
 return <div className="space-y-3 rounded-xl border border-border/70 bg-muted/20 p-3">
  <div className="flex items-start gap-2">{children}
   <Button type="button" variant="ghost" size="icon" aria-label={t('bank.t179')+label} title={t('bank.t179')} className="size-8 shrink-0 text-muted-foreground" onClick={onRemove}><Trash2/></Button>
  </div>
 </div>;
}

function TimeFields({start,end,onStart,onEnd,label}:{start:string;end:string;onStart:(v:string)=>void;onEnd:(v:string)=>void;label:string}){
 return <>
  <div className="space-y-1"><span className="text-xs text-muted-foreground">{t('timepoints.t013')}</span><TimePicker value={start} onChange={onStart} label={label+t('timepoints.t014')}/></div>
  <div className="space-y-1"><span className="text-xs text-muted-foreground">{t('timepoints.t015')}</span><TimePicker value={end} onChange={onEnd} label={label+t('timepoints.t016')}/></div>
 </>;
}

function DailyMinutesInput({value,onChange,label}:{value:number|undefined;onChange:(value:number)=>void;label:string}){
 const fallback=value!=null&&Number.isFinite(value)?Math.min(480,Math.max(1,Math.round(value))):60;
 const [text,setText]=useState(String(fallback));
 const [focused,setFocused]=useState(false);
 useEffect(()=>{if(!focused)setText(String(fallback));},[fallback,focused]);
 const commit=(raw:string)=>{
  const trimmed=raw.trim();
  const parsed=trimmed===''?1:Number(trimmed);
  const next=Number.isFinite(parsed)?Math.min(480,Math.max(1,Math.round(parsed))):1;
  setText(String(next));
  if(next!==value)onChange(next);
 };
 return <Input className="h-8 w-24 text-center" type="number" inputMode="numeric" min={1} max={480} aria-label={label} value={text}
  onFocus={()=>setFocused(true)}
  onChange={e=>{
   const raw=e.target.value;
   setText(raw);
   const trimmed=raw.trim();
   if(trimmed!==''){const n=Number(trimmed);if(Number.isInteger(n)&&n>=1&&n<=480)onChange(n);}
  }}
  onBlur={e=>{setFocused(false);commit(e.target.value);}}
  onKeyDown={e=>{if(e.key==='Enter'){e.preventDefault();e.currentTarget.blur();}}}/>;
}

export default function TimePoints({points,exempt,onPoints,onExempt}:{
 points:TimePoint[];exempt:ExemptWindow[];onPoints:(value:TimePoint[])=>void;onExempt:(value:ExemptWindow[])=>void;
}){
 const list=Array.isArray(points)?points:[];
 const windows=Array.isArray(exempt)?exempt:[];
 const update=(index:number,patch:Partial<TimePoint>)=>onPoints(list.map((item,i)=>i===index?{...item,...patch}:item));
 const updateExempt=(index:number,patch:Partial<ExemptWindow>)=>onExempt(windows.map((item,i)=>i===index?{...item,...patch}:item));
 const add=()=>onPoints([...list,{id:newId('tp_'),name:t('timepoints.t017'),days:[0,2,4],start:'19:00',end:'20:00',mode:'free' as const}]);
 const addExempt=()=>onExempt([...windows,{id:newId('ex_'),name:t('timepoints.t018'),days:[5,6],start:'21:30',end:'23:00'}]);

 return <div className="space-y-4 py-3">
  <div className="flex flex-wrap items-center justify-between gap-2">
   <span className="text-sm font-medium">{t('rules.t055')}</span>
   <Button type="button" size="sm" variant="outline" onClick={add} disabled={list.length>=50}><Plus/>{t('timepoints.t019')}</Button>
  </div>

  {list.length>0&&list.map((item,index)=><Row key={item.id||index} label={item.name||t('timepoints.t017')} onRemove={()=>onPoints(list.filter((_,i)=>i!==index))}>
    <div className="w-full space-y-3">
     <div className="flex flex-wrap items-end gap-3">
      <div className="min-w-36 flex-1 space-y-1"><span className="text-xs text-muted-foreground">{t('automation.t012')}</span>
       <Input className="h-8" maxLength={20} placeholder={t('timepoints.t021')} aria-label={t('timepoints.t022')+(index+1)+t('timepoints.t023')} value={item.name} onChange={e=>update(index,{name:e.target.value})}/>
      </div>
      <div className="space-y-1"><span className="text-xs text-muted-foreground">{t('timepoints.t024')}</span>
       <DayPicker value={item.days} onChange={days=>update(index,{days})} label={t('timepoints.t022')+(index+1)}/>
      </div>
     </div>
     <div className="flex flex-wrap items-end gap-3">
      <TimeFields start={item.start} end={item.end} label={t('timepoints.t022')+(index+1)}
       onStart={start=>update(index,{start})} onEnd={end=>update(index,{end})}/>
      <div className="space-y-1"><span className="text-xs text-muted-foreground">{t('timepoints.t025')}</span>
       <Select value={item.mode||'free'} onValueChange={value=>update(index,{mode:value as TimePoint['mode'],dailyMinutes:value==='counted'?(item.dailyMinutes??60):undefined})}>
        <SelectTrigger size="sm" aria-label={t('timepoints.t022')+(index+1)+t('timepoints.t026')} className="w-32"><SelectValue>{item.mode==='counted'?t('timepoints.t027'):t('timepoints.t028')}</SelectValue></SelectTrigger>
        <SelectContent>
         <SelectItem value="free">{t('timepoints.t029')}</SelectItem>
         <SelectItem value="counted">{t('timepoints.t030')}</SelectItem>
        </SelectContent>
       </Select>
      </div>
      {item.mode==='counted'&&<div className="space-y-1"><span className="text-xs text-muted-foreground">{t('timepoints.t031')}</span>
       <DailyMinutesInput value={item.dailyMinutes} label={t('timepoints.t022')+(index+1)+t('timepoints.t032')} onChange={dailyMinutes=>update(index,{dailyMinutes})}/>
      </div>}
     </div>
    </div>
   </Row>)}
  {(list.length>0||windows.length>0)&&<FieldDescription className="text-xs">{t('timepoints.t033')}</FieldDescription>}

  <div className="flex flex-wrap items-center justify-between gap-2 border-t border-border/60 pt-4">
   <span className="text-sm font-medium">{t('timepoints.t034')}</span>
   <Button type="button" size="sm" variant="outline" onClick={addExempt} disabled={windows.length>=50}><Plus/>{t('timepoints.t035')}</Button>
  </div>

  {windows.length>0&&windows.map((item,index)=><Row key={item.id||index} label={item.name||t('rules.t056')} onRemove={()=>onExempt(windows.filter((_,i)=>i!==index))}>
    <div className="w-full space-y-3">
     <div className="flex flex-wrap items-end gap-3">
      <div className="min-w-36 flex-1 space-y-1"><span className="text-xs text-muted-foreground">{t('automation.t012')}</span>
       <Input className="h-8" maxLength={20} placeholder={t('timepoints.t037')} aria-label={t('timepoints.t038')+(index+1)+t('timepoints.t023')} value={item.name} onChange={e=>updateExempt(index,{name:e.target.value})}/>
      </div>
      <div className="space-y-1"><span className="text-xs text-muted-foreground">{t('timepoints.t024')}</span>
       <DayPicker value={item.days} onChange={days=>updateExempt(index,{days})} label={t('timepoints.t038')+(index+1)}/>
      </div>
     </div>
     <div className="flex flex-wrap items-end gap-3">
      <TimeFields start={item.start} end={item.end} label={t('timepoints.t038')+(index+1)}
       onStart={start=>updateExempt(index,{start})} onEnd={end=>updateExempt(index,{end})}/>
     </div>
    </div>
   </Row>)}
 </div>;
}
