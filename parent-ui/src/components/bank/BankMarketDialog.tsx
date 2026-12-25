import { t } from '@/i18n';
import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { RefreshCw, X } from 'lucide-react';
import { toast } from 'sonner';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Dialog, DialogClose, DialogContent, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { FieldGroup } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { api } from '@/api';
import { normalizeBank } from '@/question-import';
import { handleBanksAddedWithToast } from '@/components/study/bank-scope';
import { Count } from './shared';

/** 在线题库市场：读共享题库索引，点一下就下载并导入本机题库 */
export default function BankMarketDialog({open,onOpenChange,sessionId,onBankAdded}:{
 open:boolean;
 onOpenChange:(open:boolean)=>void;
 sessionId:number;
 onBankAdded?:(message:string,addedBanks:string[])=>void;
}){
 const client=useQueryClient();
 const [sourceUrl,setSourceUrl]=useState('');
 const [addingBank,setAddingBank]=useState('');
 const [addedBanks,setAddedBanks]=useState<string[]>([]);
 // 只在打开对话框时拉一次索引，别耽误题库页加载
 const market=useQuery({queryKey:['market',sessionId],queryFn:()=>api('/api/banks/market','GET',undefined,30000),enabled:open,staleTime:5*60*1000,retry:false});
 const sourceAdd=useMutation({mutationFn:(payload:any)=>api('/api/banks/sources','POST',payload),onSuccess:()=>{setSourceUrl('');client.invalidateQueries({queryKey:['market',sessionId]});toast.success(t('bank.t108'));},onError:(e:any)=>toast.error(e.message)});
 const sourceRemove=useMutation({mutationFn:(url:string)=>api('/api/banks/sources','DELETE',{url}),onSuccess:()=>{client.invalidateQueries({queryKey:['market',sessionId]});toast.success(t('bank.t109'));},onError:(e:any)=>toast.error(e.message)});
 async function addBank(bank:any){
  if(addingBank)return;
  setAddingBank(bank.url);
  try{
   const fetched=await api('/api/banks/fetch','POST',{url:bank.url},30000);
   const result=normalizeBank(fetched.data);
   if(!result.items.length){
    const first=result.issues[0];
    throw new Error(first?t('bank.t110', { p1: first.index, p2: first.reason }):t('bank.t111'));
   }
   const name=String(bank.name||'').trim()||'默认题库';
   const itemsToSave=result.items.map((q:any)=>({...q,bank:q.bank||name}));
   const importedBanks=Array.from(new Set(itemsToSave.map((q:any)=>String(q?.bank||'').trim()||'默认题库')));
   const saved=await api('/api/questions','POST',{items:itemsToSave,skipDuplicates:true},60000);
   setAddedBanks(list=>[...list,bank.url]);
   client.invalidateQueries({queryKey:['bank']});client.invalidateQueries({queryKey:['bank-meta']});
   const message=saved.skipped?t('bank.t112', { p1: saved.added, p2: saved.skipped }):t('bank.t113', { p1: saved.added });
   if(onBankAdded)onBankAdded(message,importedBanks);
   else void handleBanksAddedWithToast(client,sessionId,message,importedBanks);
  }catch(error:any){toast.error(error.message||t('bank.t114'));}
  finally{setAddingBank('');}
 }
 return <Dialog open={open} onOpenChange={onOpenChange}>
  <DialogContent showCloseButton={false} className="grid max-h-[90dvh] w-[calc(100%-1.5rem)] grid-rows-[auto_minmax(0,1fr)] gap-0 overflow-hidden p-0 sm:max-w-2xl">
   <DialogHeader className="relative border-b px-5 py-4 pe-24">
    <DialogTitle className="flex items-center gap-2">{t('bank.t115')}</DialogTitle>
    <div className="absolute end-2 top-2 flex items-center gap-1">
     <Button type="button" variant="ghost" size="icon" aria-label={t('bank.t116')} disabled={market.isFetching} onClick={()=>market.refetch()}><RefreshCw className={market.isFetching?'animate-spin':''}/></Button>
     <DialogClose asChild><Button type="button" variant="ghost" size="icon" aria-label={t('bank.t094')}><X/></Button></DialogClose>
    </div>
   </DialogHeader>
   <div className="min-h-0 overflow-y-auto px-5 py-4">
    <FieldGroup className="gap-4">
     {market.isPending&&<p className="text-sm text-muted-foreground">{t('bank.t117')}</p>}
     {market.isError&&<Alert variant="destructive"><AlertDescription>{t('bank.t118')}{(market.error as any)?.message||t('bank.t119')}</AlertDescription></Alert>}
     {(market.data?.banks||[]).map((bank:any)=>{
      const added=addedBanks.includes(bank.url),busy=addingBank===bank.url;
      return <div key={bank.url} className="flex items-start justify-between gap-3 rounded-md border p-3">
       <div className="min-w-0">
        <div className="flex flex-wrap items-center gap-2">
         <span className="truncate text-sm font-medium">{bank.name}</span>
         {bank.count?<Count value={bank.count} suffix={t('common.t009')}/>:null}
         {bank.level?<Badge variant="outline">{bank.level}</Badge>:null}
         {bank.license?<Badge variant="outline">{bank.license}</Badge>:null}
        </div>
        <p className="mt-1 line-clamp-2 text-xs text-muted-foreground">{bank.description||bank.subject||t('bank.t120')}</p>
        <p className="mt-1 truncate text-xs text-muted-foreground/70">{[bank.author&&t('bank.t121', { p1: bank.author }),bank.source&&t('bank.t122', { p1: bank.source })].filter(Boolean).join(' · ')}</p>
       </div>
       <Button size="sm" variant={added?'outline':'secondary'} disabled={added||!!addingBank} onClick={()=>addBank(bank)}>{busy?t('bank.t123'):added?t('bank.t124'):t('common.t012')}</Button>
      </div>;
     })}
     {market.data&&!(market.data.banks||[]).length&&!market.isFetching&&<p className="text-sm text-muted-foreground">{t('bank.t125')}</p>}
     {(market.data?.failed||[]).map((item:any)=><Alert key={item.source}><AlertDescription>{item.source} {t('bank.t118')}{item.message}</AlertDescription></Alert>)}
    </FieldGroup>
    {(market.data?.sources||[]).filter((source:any)=>!source.official).length>0&&<div className="mt-4 flex flex-wrap gap-2">
     {(market.data?.sources||[]).filter((source:any)=>!source.official).map((source:any)=><Badge key={source.url} variant="secondary" className="gap-1 py-1">
      {source.name}
      <button type="button" aria-label={t('bank.t126', { p1: source.name })} className="text-muted-foreground hover:text-foreground" disabled={sourceRemove.isPending} onClick={()=>sourceRemove.mutate(source.url)}><X className="size-3"/></button>
     </Badge>)}
    </div>}
    <div className="mt-4 flex items-center gap-2 border-t pt-3">
     <Input className="min-w-0 flex-1" aria-label={t('bank.t127')} value={sourceUrl} onChange={e=>setSourceUrl(e.target.value)} placeholder="https://…/index.json"/>
     <Button size="sm" variant="outline" disabled={sourceAdd.isPending||!sourceUrl.trim()} onClick={()=>sourceAdd.mutate({name:'',url:sourceUrl.trim()})}>{sourceAdd.isPending?t('bank.t123'):t('bank.t128')}</Button>
    </div>
   </div>
  </DialogContent>
 </Dialog>;
}
