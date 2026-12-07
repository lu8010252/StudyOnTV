import {Component,useEffect,useRef,useState,lazy,Suspense,type ErrorInfo,type ReactNode} from 'react';
import {root} from './react-root';
import {QueryClient,QueryClientProvider,useQuery} from '@tanstack/react-query';
import {AlertCircle,ArrowLeft,ArrowRight,Eye,EyeOff,Gamepad2,LoaderCircle,LockKeyhole,Monitor,MoreHorizontal,RefreshCw,Search,X} from 'lucide-react';
import {Toaster,toast} from 'sonner';
import {Button} from '@/components/ui/button';
import {Dialog,DialogContent,DialogHeader,DialogTitle,DialogDescription} from '@/components/ui/dialog';
import {Card,CardHeader,CardTitle,CardContent,CardFooter} from '@/components/ui/card';
import {Checkbox} from '@/components/ui/checkbox';
import {Field,FieldContent,FieldError,FieldGroup,FieldLabel} from '@/components/ui/field';
import {Badge} from '@/components/ui/badge';
import {Alert,AlertDescription} from '@/components/ui/alert';
import {InputGroup,InputGroupAddon,InputGroupButton,InputGroupInput} from '@/components/ui/input-group';
import {SidebarInset,SidebarProvider} from '@/components/ui/sidebar';
import {api,getHost,setHost,setToken,enablePreview} from './api';
import {forgetHostSession,getRememberPreference,getSavedTokenForHost,restoreInitialSession,saveHostSession,setRememberPreference} from './session-storage';
import RemotePage from './RemotePage';
import InstallPrompt from './InstallPrompt';
import {AppSidebar,BottomNav,DeviceMenu,Header,pages,useUnifiedParentTopBar,type PageId} from './AppNav';
import {SettingsPage,sections,type SectionId} from './SettingsPage';
import {useIsMobile} from './hooks/use-mobile';
import {I18nProvider,useI18n,t} from './i18n';
import {LanguageSelect} from './components/LanguageSelect';
import TvRemoteSheet from './components/remote/TvRemoteSheet';
const RulesPage=lazy(()=>import('./RulesPage'));
const QuestionBank=lazy(()=>import('./QuestionBank'));
const WrongBookPage=lazy(()=>import('./WrongBookPage'));
const GradingPage=lazy(()=>import('./GradingPage'));
const RecordsPage=lazy(()=>import('./RecordsPage'));
const DevicesPage=lazy(()=>import('./DevicesPage'));
import './styles.css';

const client=new QueryClient({defaultOptions:{queries:{retry:false,staleTime:3000,refetchOnWindowFocus:false},mutations:{retry:false}}});

class ErrorBoundary extends Component<{resetKey?:string;children:ReactNode},{error:Error|null}>{
 state:{error:Error|null}={error:null};
 static getDerivedStateFromError(error:Error){return {error};}
 componentDidUpdate(prevProps:{resetKey?:string}){
  if(this.state.error&&prevProps.resetKey!==this.props.resetKey){
   this.setState({error:null});
  }
 }
 componentDidCatch(error:Error,info:ErrorInfo){
  console.error('[ErrorBoundary]',error,info);
 }
 render(){
  if(!this.state.error)return this.props.children;
  return <Card className="my-8 border-destructive/30 shadow-xs">
   <CardContent className="flex flex-col items-center gap-3 py-10 text-center">
    <AlertCircle className="size-8 text-destructive"/>
    <div className="space-y-1">
     <p className="text-sm font-semibold">{t('app.t001')}</p>
     <p className="max-w-md text-xs text-muted-foreground">{t('app.t002')}</p>
    </div>
    <div className="flex flex-wrap items-center justify-center gap-2 pt-1">
     <Button size="sm" variant="outline" onClick={()=>this.setState({error:null})}><RefreshCw/>{t('app.t003')}</Button>
     <Button size="sm" onClick={()=>location.reload()}>{t('app.t004')}</Button>
    </div>
   </CardContent>
  </Card>;
 }
}

// 全局面板搜索：一个输入框查设置分区、其它页面和常用功能，选中后直接跳过去
type SearchEntry={id:string,page:PageId,section?:SectionId,where:string,title:string,keywords:string,anchor?:string};
const searchEntries:SearchEntry[]=[
 // 设置各分区
 {id:'set-device',page:'settings',section:'device',get where() { return t('app.t005'); },get title() { return t('app.t006'); },get keywords() { return t('app.t007'); }},
 {id:'set-backup',page:'settings',section:'device',get where() { return t('app.t005'); },get title() { return t('app.t008'); },get keywords() { return t('app.t009'); }},
 {id:'set-children',page:'settings',section:'children',get where() { return t('app.t010'); },get title() { return t('app.t011'); },get keywords() { return t('app.t012'); }},
 {id:'set-speech',page:'settings',section:'speech',get where() { return t('app.t013'); },get title() { return t('devices.t010'); },get keywords() { return t('app.t014'); }},
 {id:'set-speech-auto',page:'settings',section:'speech',get where() { return t('app.t013'); },get title() { return t('app.t015'); },get keywords() { return t('app.t016'); },anchor:'setting-auto-read'},
 {id:'set-speech-scope',page:'settings',section:'speech',get where() { return t('app.t013'); },get title() { return t('app.t017'); },get keywords() { return t('app.t018'); },anchor:'setting-read-scope'},
 {id:'set-speech-language',page:'settings',section:'speech',get where() { return t('app.t013'); },get title() { return t('app.t019'); },get keywords() { return t('app.t020'); }},
 {id:'set-speech-mode',page:'settings',section:'speech',get where() { return t('app.t013'); },get title() { return t('app.t021'); },get keywords() { return t('app.t022'); }},
 {id:'set-keepalive',page:'settings',section:'keepalive',get where() { return t('app.t023'); },get title() { return t('app.t024'); },get keywords() { return t('app.t025'); }},
 {id:'set-language',page:'settings',section:'display',get where() { return t('app.t026'); },get title() { return t('settings.language.label'); },get keywords() { return t('app.searchLanguageKeywords'); },anchor:'setting-language'},
 {id:'set-display',page:'settings',section:'display',get where() { return t('app.t026'); },get title() { return t('app.t027'); },get keywords() { return t('app.t028'); }},
 {id:'set-update',page:'settings',section:'update',get where() { return t('app.t029'); },get title() { return t('device.t191'); },get keywords() { return t('app.t030'); }},
 {id:'set-security',page:'settings',section:'security',get where() { return t('app.t031'); },get title() { return t('app.t032'); },get keywords() { return t('app.t033'); }},
 {id:'set-daily-report',page:'settings',section:'integration',get where() { return t('app.t034'); },get title() { return t('app.t035'); },get keywords() { return t('app.t036'); }},
 {id:'set-integration',page:'settings',section:'integration',get where() { return t('app.t034'); },get title() { return t('device.t079'); },get keywords() { return t('app.t037'); }},
 {id:'set-logs',page:'settings',section:'logs',get where() { return t('app.t038'); },get title() { return t('common.t025'); },get keywords() { return t('app.t039'); }},
 {id:'set-ai',page:'settings',section:'ai',get where() { return t('app.t040'); },get title() { return t('app.t041'); },get keywords() { return t('app.t042'); }},
 // 其它页面
 {id:'home',page:'remote',get where() { return t('app.t043'); },get title() { return t('app.t044'); },get keywords() { return t('app.t045'); }},
 {id:'home-unlock',page:'remote',get where() { return t('app.t046'); },get title() { return t('app.t047'); },get keywords() { return t('app.t048'); }},
 {id:'home-history',page:'remote',get where() { return t('app.t049'); },get title() { return t('app.t050'); },get keywords() { return t('app.t051'); }},
 {id:'rules',page:'rules',get where() { return t('common.t005'); },get title() { return t('app.t052'); },get keywords() { return t('app.t053'); }},
 {id:'rules-task',page:'rules',get where() { return t('app.t054'); },get title() { return t('app.t055'); },get keywords() { return t('app.t056'); }},
 {id:'rules-time',page:'rules',get where() { return t('app.t057'); },get title() { return t('app.t058'); },get keywords() { return t('app.t059'); }},
 {id:'rules-scope',page:'rules',get where() { return t('app.t060'); },get title() { return t('app.t061'); },get keywords() { return t('app.t062'); }},
 {id:'rules-more',page:'rules',get where() { return t('app.t063'); },get title() { return t('app.t064'); },get keywords() { return t('app.t065'); }},
 {id:'rules-guard-settings',page:'rules',get where() { return t('app.t066'); },get title() { return t('app.t067'); },get keywords() { return t('app.t068'); }},
 {id:'bank',page:'bank',get where() { return t('common.t003'); },get title() { return t('app.t069'); },get keywords() { return t('app.t070'); }},
 {id:'bank-import',page:'bank',get where() { return t('app.t071'); },get title() { return t('app.t072'); },get keywords() { return t('app.t073'); }},
 {id:'bank-ai',page:'bank',get where() { return t('app.t074'); },get title() { return t('app.t075'); },get keywords() { return t('app.t076'); }},
 {id:'bank-auto',page:'bank',get where() { return t('app.t077'); },get title() { return t('automation.t007'); },get keywords() { return t('app.t078'); }},
 {id:'wrong',page:'wrong',get where() { return t('nav.t007'); },get title() { return t('app.t079'); },get keywords() { return t('app.t080'); }},
 {id:'grading',page:'grading',get where() { return t('nav.t003'); },get title() { return t('app.t081'); },get keywords() { return t('app.t082'); }},
 {id:'records',page:'records',get where() { return t('nav.t011'); },get title() { return t('app.t083'); },get keywords() { return t('app.t084'); }},
 {id:'devices',page:'devices',get where() { return t('nav.t014'); },get title() { return t('app.t085'); },get keywords() { return t('app.t086'); }},
 {id:'devices-sync',page:'devices',get where() { return t('app.t087'); },get title() { return t('app.t088'); },get keywords() { return t('app.t089'); }},
];
const searchHits=(query:string,localOnly=false)=>{
 const q=query.trim().toLowerCase();
 if(!q)return [];
 const words=q.split(/\s+/).filter(Boolean);
 return searchEntries
  .filter(entry=>!localOnly||entry.section!=='update')
  .map(entry=>{
   const text=(entry.title+' '+entry.keywords+' '+entry.where).toLowerCase();
   return {entry,score:words.every(w=>text.includes(w))?words.filter(w=>entry.title.toLowerCase().includes(w)).length:0,ok:text.includes(q)||words.every(w=>text.includes(w))};
  })
  .filter(hit=>hit.ok)
  .sort((a,b)=>b.score-a.score)
  .slice(0,8)
  .map(hit=>hit.entry);
};

function restoreSession():boolean{
 const restored=restoreInitialSession();
 if(!restored)return false;
 try{
  setHost(restored.host);
  setToken(restored.token,false);
  return true;
 }catch{return false;}
}

/* ---------- 主题：跟随系统（或历史本地偏好） ---------- */
type Theme='light'|'dark'|'system';
function readTheme():Theme{try{const v=localStorage.getItem('sotv-panel-theme');return v==='light'||v==='dark'?v:'system';}catch{return 'system';}}
function useTheme(){const[theme]=useState<Theme>(readTheme);useEffect(()=>{const media=window.matchMedia('(prefers-color-scheme: dark)');const apply=()=>{const dark=theme==='dark'||(theme==='system'&&media.matches);document.documentElement.classList.toggle('dark',dark);document.querySelector('meta[name=theme-color]')?.setAttribute('content',dark?'#0f1218':'#f7f8fa');};apply();media.addEventListener('change',apply);return()=>media.removeEventListener('change',apply);},[theme]);return{theme};}

/* ---------- 路由：#/rules、#/settings、#/settings/update …（手机返回键可用） ---------- */
function parseHash():{page:PageId,section:SectionId|null}{const [p,s]=location.hash.replace(/^#\/?/,'').split('/');return{page:(pages.some(x=>x.id===p)?p:'remote') as PageId,section:(sections.some(x=>x.id===s)?s:null) as SectionId|null};}
function useRoute(){const[route,set]=useState(parseHash);useEffect(()=>{const on=()=>{set(parseHash());window.scrollTo({top:0});};window.addEventListener('hashchange',on);return()=>window.removeEventListener('hashchange',on);},[]);return{...route,go:(page:PageId,section?:SectionId)=>{location.hash='/'+page+(section?'/'+section:'');}};}

function App(){const[session,setSession]=useState(()=>restoreSession()?1:0),[next,setNext]=useState(2);const theme=useTheme();function logout(remote=true){if(remote)api('/api/logout','POST',{}).catch(()=>{});forgetHostSession(getHost());setToken('',false);setSession(0);client.clear();}function switchHost(targetHost:string,name?:string){try{setHost(targetHost);const saved=getSavedTokenForHost(getHost());client.clear();if(saved){setToken(saved,false);setSession(next);setNext(n=>n+1);toast.success(t('children.t010', { p1: name||targetHost }));}else{setToken('',false);setSession(0);toast.message(t('app.t090', { p1: name||targetHost }));}}catch(e:any){toast.error(e?.message||t('app.t091'));}}useEffect(()=>{const handler=()=>{logout(false);toast.error(t('app.t092'));};window.addEventListener('session-expired',handler);return()=>window.removeEventListener('session-expired',handler);},[]);return <><Toaster position="bottom-center" theme={theme.theme} offset={{bottom:72}} mobileOffset={{bottom:72}} toastOptions={{classNames:{toast:'!w-auto !max-w-[calc(100vw-2rem)] !rounded-full !border !border-border !bg-card !px-4 !py-2.5 !text-[13px] !font-medium !text-foreground !shadow-md',title:'!text-foreground',description:'!text-muted-foreground',icon:'!text-primary'}}}/><InstallPrompt enabled={session!==0}/>{session?<Dashboard sessionId={session} logout={logout} onSwitchHost={switchHost}/>:<Login onLogin={()=>{setSession(next);setNext(n=>n+1);}}/>}</>}

function Login({onLogin}:{onLogin:()=>void}){
 const parentShell=useUnifiedParentTopBar();
 const[host,updateHost]=useState(getHost()),[secret,setSecret]=useState(''),[remember,setRemember]=useState(()=>getRememberPreference()),[busy,setBusy]=useState(false),[error,setError]=useState('');
 const[visible,setVisible]=useState(false),[accepted,setAccepted]=useState(true),[crashReports,setCrashReports]=useState(true),[crashTouched,setCrashTouched]=useState(false),[docType,setDocType]=useState<'terms'|'privacy'|null>(null);
 async function submit(e:any){e.preventDefault();if(busy)return;setError('');if(!accepted)return setError(t('app.t093'));if(!secret)return setError(t('app.t094'));if(secret.length<6)return setError(t('app.t095'));setBusy(true);try{setHost(host);setRememberPreference(remember);const result=await api('/api/auth','POST',{passphrase:secret,remember});setToken(result.token,false);saveHostSession(getHost(),result.token,remember);if(crashTouched&&!result?.localOnly){const deviceInfo=await api('/api/device').catch(()=>null);if(!deviceInfo?.localOnly){await api('/api/device/crash','PUT',{consent:crashReports}).catch(()=>{});}}setSecret('');onLogin();}catch(e:any){setError(e.message==='Failed to fetch'?t('app.t096'):e.message);}finally{setBusy(false);}}
 return <main className="relative min-h-svh overflow-hidden bg-background">
  <div aria-hidden className="pointer-events-none absolute inset-0 bg-[linear-gradient(to_right,color-mix(in_oklab,var(--border)_45%,transparent)_1px,transparent_1px),linear-gradient(to_bottom,color-mix(in_oklab,var(--border)_45%,transparent)_1px,transparent_1px)] bg-[size:56px_56px] [mask-image:linear-gradient(to_bottom,black,transparent_78%)]"/>
  <header className="relative z-10 mx-auto flex h-16 w-full max-w-6xl items-center justify-between px-4 md:px-6"><div className="flex items-center gap-2 text-sm font-semibold">{parentShell?.closeConsole&&<Button type="button" variant="ghost" size="icon" className="size-8" aria-label={t('login.backDevices')} onClick={()=>parentShell.closeConsole?.()}><ArrowLeft className="size-[18px]"/></Button>}<span>{t('brand.name')}</span></div><LanguageSelect compact/></header>
  <div className="relative z-10 mx-auto grid min-h-[calc(100svh-4rem)] w-full max-w-6xl items-center gap-8 px-4 pb-12 lg:grid-cols-[minmax(0,1fr)_400px] lg:gap-12 lg:px-6">
   <section className="hidden max-w-xl lg:block">
    <Badge variant="outline" className="bg-background px-3 py-1 text-xs font-normal text-muted-foreground">{t('app.t097')}</Badge>
    <h1 className="mt-4 text-3xl font-semibold leading-[1.2] tracking-[-0.02em]">{t('app.t098')}<span className="block text-muted-foreground">{t('app.t099')}</span></h1>
    <div className="mt-6 grid max-w-md grid-cols-3 gap-2 text-xs text-muted-foreground">
     {[t('app.t100'),t('bank.t042'),t('app.t101')].map(item=><div key={item} className="rounded-lg border border-border bg-card px-3 py-3">{item}</div>)}
    </div>
   </section>
   <Card className="w-full border-border bg-card shadow-sm" aria-labelledby="login-title">
    <CardHeader className="gap-1.5 px-5 pb-4 pt-5">
     <CardTitle id="login-title" className="text-2xl tracking-tight">{t('app.t102')}</CardTitle>
     <p className="text-xs leading-5 text-muted-foreground">{t('app.t103')}</p>
    </CardHeader>
    <CardContent className="px-5 pb-5">
     <form onSubmit={submit} className="flex flex-col gap-4">
      <FieldGroup className="gap-4">
       <Field>
        <FieldLabel htmlFor="device-host">{t('devices.t003')}</FieldLabel>
        <InputGroup>
         <InputGroupAddon><Monitor/></InputGroupAddon>
         <InputGroupInput id="device-host" autoComplete="off" autoCapitalize="none" spellCheck={false} inputMode="url" required value={host} onChange={e=>updateHost(e.target.value)} placeholder="192.168.1.20:8099"/>
        </InputGroup>
       </Field>
       <Field>
        <FieldLabel htmlFor="management-secret">{t('app.t032')}</FieldLabel>
        <InputGroup>
         <InputGroupAddon><LockKeyhole/></InputGroupAddon>
         <InputGroupInput id="management-secret" type={visible?'text':'password'} autoComplete="current-password" required value={secret} onChange={e=>setSecret(e.target.value)} placeholder={t('app.t104')}/>
         <InputGroupAddon align="inline-end"><InputGroupButton size="icon-sm" onClick={()=>setVisible(v=>!v)} aria-label={visible?t('devices.t019'):t('devices.t020')}>{visible?<EyeOff/>:<Eye/>}</InputGroupButton></InputGroupAddon>
        </InputGroup>
       </Field>
       <FieldGroup className="gap-3 pt-1">
        <Field orientation="horizontal" className="items-start gap-3">
         <Checkbox id="login-remember" className="mt-0.5" checked={remember} onCheckedChange={value=>setRemember(value===true)}/>
         <FieldContent><FieldLabel htmlFor="login-remember" className="font-normal">{t('app.t105')}</FieldLabel></FieldContent>
        </Field>
        <Field orientation="horizontal" className="items-start gap-3">
         <Checkbox id="login-accepted" className="mt-0.5" checked={accepted} onCheckedChange={value=>setAccepted(value===true)}/>
         <FieldContent>
          <div className="flex flex-wrap items-center gap-x-1 gap-y-0.5 text-sm"><FieldLabel htmlFor="login-accepted" className="font-normal">{t('app.t106')}</FieldLabel><Button type="button" variant="link" className="h-auto p-0 text-sm" onClick={()=>setDocType('terms')}>{t('app.t107')}</Button><span className="text-muted-foreground">{t('app.t108')}</span><Button type="button" variant="link" className="h-auto p-0 text-sm" onClick={()=>setDocType('privacy')}>{t('app.t109')}</Button></div>
         </FieldContent>
        </Field>
        <Field orientation="horizontal" className="items-start gap-3">
         <Checkbox id="crash-reports" className="mt-0.5" checked={crashReports} onCheckedChange={value=>{setCrashReports(value===true);setCrashTouched(true);}}/>
         <FieldContent><FieldLabel htmlFor="crash-reports" className="font-normal text-muted-foreground">{t('device.t104')}</FieldLabel></FieldContent>
        </Field>
       </FieldGroup>
      </FieldGroup>
      <FieldError>{error}</FieldError>
      <Button className="w-full" type="submit" disabled={busy||!accepted}>{busy?t('app.t110'):t('app.t111')}<ArrowRight className="size-4"/></Button>
     </form>
    </CardContent>
    {import.meta.env.DEV&&<CardFooter className="border-t px-5 py-3"><Button type="button" variant="ghost" className="w-full text-xs text-muted-foreground" onClick={()=>{enablePreview();client.clear();onLogin();}}>{t('app.t112')}</Button></CardFooter>}
   </Card>
  </div>
  <Dialog open={docType!==null} onOpenChange={open=>{if(!open)setDocType(null);}}>
   <DialogContent className="max-w-lg">
    <DialogHeader>
     <DialogTitle>{docType==='terms'?t('app.t113'):t('app.t114')}</DialogTitle>
     <DialogDescription asChild>
      <div className="space-y-2.5 pt-2 text-xs leading-6 text-muted-foreground">
       {docType==='terms'?(
        <>
         <p>1. <strong>{t('app.t115')}</strong>{t('app.t116')}</p>
         <p>2. <strong>{t('app.t117')}</strong>{t('app.t118')}</p>
         <p>3. <strong>{t('app.t119')}</strong>{t('app.t120')}</p>
        </>
       ):(
        <>
         <p>1. <strong>{t('app.t121')}</strong>{t('app.t122')}</p>
         <p>2. <strong>{t('app.t123')}</strong>{t('app.t124')}</p>
         <p>3. <strong>{t('app.t125')}</strong>{t('app.t126')}</p>
        </>
       )}
      </div>
     </DialogDescription>
    </DialogHeader>
   </DialogContent>
  </Dialog>
 </main>;
}

/** 面板全局搜索：设置分区、其它页面和常用功能都在里面，选中后跳过去并按需滚动到具体设置项 */
function GlobalSearch({go,localOnly}:{go:(p:PageId,s?:SectionId)=>void,localOnly:boolean}){
 const[open,setOpen]=useState(false),[query,setQuery]=useState('');
 const hits=searchHits(query,localOnly);
 const jump=(entry:SearchEntry)=>{
  setOpen(false);setQuery('');
  go(entry.page,entry.section);
  if(entry.anchor)window.setTimeout(()=>document.getElementById(entry.anchor!)?.scrollIntoView({block:'center'}),150);
 };
 return <>
  <Button variant="ghost" size="icon" aria-label={t('app.t127')} onClick={()=>setOpen(true)}><Search className="size-[18px]"/></Button>
  <Dialog open={open} onOpenChange={setOpen}>
   <DialogContent className="top-20 bottom-auto my-0 max-h-[70vh] gap-3 sm:max-w-lg">
    <DialogHeader><DialogTitle>{t('app.t128')}</DialogTitle></DialogHeader>
    <InputGroup className="h-10">
     <InputGroupAddon><Search/></InputGroupAddon>
     <InputGroupInput aria-label={t('app.t129')} placeholder={t('app.t130')} value={query} autoFocus onChange={e=>setQuery(e.target.value)}
      onKeyDown={e=>{if(e.key==='Enter'&&hits[0]){e.preventDefault();jump(hits[0]);}else if(e.key==='Escape')setOpen(false);}}/>
     {query&&<InputGroupAddon align="inline-end"><InputGroupButton size="icon-xs" aria-label={t('common.t016')} onClick={()=>setQuery('')}><X/></InputGroupButton></InputGroupAddon>}
    </InputGroup>
    {query.trim()&&<div role="listbox" aria-label={t('app.t131')} className="max-h-72 overflow-y-auto rounded-xl border border-border/70">
     {hits.length?hits.map(entry=><button key={entry.id} type="button" role="option" aria-selected={false} className="flex w-full items-center gap-2 px-3 py-2.5 text-left text-sm hover:bg-accent" onClick={()=>jump(entry)}>
      <span className="min-w-0 truncate">{entry.title}</span><span className="ms-auto shrink-0 text-xs text-muted-foreground">{entry.where}</span>
     </button>):<p className="px-3 py-6 text-center text-xs text-muted-foreground">{t('app.t132')}</p>}
    </div>}
   </DialogContent>
  </Dialog>
 </>;}

function Dashboard({sessionId,logout,onSwitchHost}:{sessionId:number,logout:()=>void,onSwitchHost:(host:string,name?:string)=>void}){
 const {syncFromDevice}=useI18n();
 useUnifiedParentTopBar();
 const isMobile=useIsMobile();
 const{page,section,go}=useRoute();
 const[remoteOpen,setRemoteOpen]=useState(false);
 const state=useQuery({queryKey:['state',sessionId],queryFn:()=>api('/api/state'),refetchInterval:5000});
 useEffect(()=>{if(state.data?.config?.language)syncFromDevice(state.data.config.language);},[state.data?.config?.language,syncFromDevice]);
 const today=state.data?.today;
 const answerRevision=typeof today?.answered==='number'?`${today.dayStart??''}:${today.answered}`:undefined;
 // 安装更新时设备端进程会重启约十秒，/api/state 会短暂失败；读取安装状态，把「安装中短暂离线」和真的连不上设备区分开。
 const updateSnapshot=useQuery({queryKey:['update',sessionId],queryFn:()=>api('/api/update'),enabled:false});
 const device=useQuery({queryKey:['device',sessionId],queryFn:()=>api('/api/device')});
 const reviews=useQuery({queryKey:['reviews',sessionId],queryFn:()=>api('/api/reviews'),refetchInterval:15000});
 const pending=reviews.data?.items?.length||0;
 const installingNow=!!updateSnapshot.data&&(updateSnapshot.data.installState==='downloading'||updateSnapshot.data.installState==='installing')&&Date.now()-updateSnapshot.dataUpdatedAt<120000;
 const offline=!!state.error;
 const [offlineSince,setOfflineSince]=useState(0);
 // 设备重启/安装更新时接口会短暂失败，先给约 15 秒宽限并显示「重连中」，避免误报「不在同一局域网」
 useEffect(()=>{if(state.isSuccess){setOfflineSince(0);return;}if(state.isError)setOfflineSince(prev=>prev||Date.now());},[state.isSuccess,state.isError]);
 const reconnecting=offline&&(installingNow||offlineSince===0||Date.now()-offlineSince<15000);
 const connected=!offline;
 const localOnly=!!device.data?.localOnly;
 const updateChecked=useRef(false);
 // 打开家长后台时自动检查一次版本；开启后台自动下载时等安装包下载就绪后再弹提示
 useEffect(()=>{
  if(!device.data||device.data.localOnly||updateChecked.current)return;
  updateChecked.current=true;
  let stop=false;let tries=0;let idleMisses=0;
  api('/api/update/check','POST',{}).catch(()=>{});
  const timer=setInterval(async()=>{
   tries++;
   try{
    const u=await api('/api/update');
    if(stop)return;
    if(!u.checking){
     if(!u.hasUpdate||!u.latest){clearInterval(timer);return;}
     if(u.apkReady){clearInterval(timer);toast.message(t('app.t133', { p1: u.latest }),{action:{label:t('common.t022'),onClick:()=>go('settings','update')}});return;}
     if(!u.autoDownload){clearInterval(timer);toast.message(t('app.t134', { p1: u.latest }),{action:{label:t('app.t135'),onClick:()=>go('settings','update')}});return;}
     if(u.installState!=='downloading'&&++idleMisses>=2){clearInterval(timer);return;}
    }
   }catch{}
   if(tries>=90)clearInterval(timer);
  },2500);
  return()=>{stop=true;clearInterval(timer);};
 },[device.data?.localOnly,!!device.data]);
 const current=pages.find(p=>p.id===page)!;
 const activeSectionTitle=page==='settings'&&section?sections.find(s=>s.id===section)?.title:undefined;
 return <SidebarProvider>
  {!isMobile&&<AppSidebar page={page} go={go} pending={pending} device={device.data} logout={logout}/>}
  <SidebarInset className="min-w-0">
   <Header title={activeSectionTitle||(page==='remote'?(device.data?.name||t('app.t136')):current.title)} onBack={activeSectionTitle?()=>go('settings'):undefined}>
    <span className="me-1 hidden items-center gap-1.5 rounded-full px-2 py-0.5 text-xs text-muted-foreground sm:inline-flex">
     <span className={`size-2 rounded-full ${connected?'bg-emerald-500':'bg-amber-500'}`}/>
     {connected?t('devices.t035'):reconnecting?t('app.t137'):t('app.t138')}
    </span>
    <GlobalSearch go={go} localOnly={localOnly}/>
    <Button type="button" variant="ghost" size="sm" className="h-8 gap-1.5 rounded-full px-2.5 text-xs font-medium" onClick={()=>setRemoteOpen(true)}>
     <Gamepad2 className="size-4"/>
     <span>{t('app.t139')}</span>
    </Button>
    <div className="md:hidden"><DeviceMenu device={device.data} logout={logout}><Button variant="ghost" size="icon" aria-label={t('app.t140')}><MoreHorizontal className="size-[18px]"/></Button></DeviceMenu></div>
   </Header>
   <main className="page-content px-4 pt-3 md:px-6 md:pt-5 w-full max-w-5xl mx-auto">
    {offline&&(reconnecting
      ?<Alert className="mb-4"><LoaderCircle className="animate-spin"/><AlertDescription>{installingNow?t('app.t141'):t('app.t142')}</AlertDescription></Alert>
      :<Alert variant="destructive" className="mb-4"><AlertCircle/><AlertDescription>{t('app.t143')}</AlertDescription></Alert>)}
    <ErrorBoundary resetKey={`${page}-${section??''}`}>
     {page==='remote'&&<RemotePage state={state.data} sessionId={sessionId}/>}
     <Suspense fallback={<div className="flex items-center justify-center gap-2 py-16 text-sm text-muted-foreground"><LoaderCircle className="size-4 animate-spin"/>{t('app.t144')}</div>}>
      {page==='rules'&&<RulesPage state={state.data} sessionId={sessionId}/>}
      {page==='bank'&&<QuestionBank key={sessionId} sessionId={sessionId} activeChild={state.data?.activeChild} answerRevision={answerRevision}/>}
      {page==='wrong'&&<WrongBookPage sessionId={sessionId} state={state.data}/>}
      {page==='grading'&&<GradingPage sessionId={sessionId}/>}
      {page==='records'&&<RecordsPage sessionId={sessionId}/>}
      {page==='devices'&&<DevicesPage sessionId={sessionId} device={device.data} questionCount={state.data?.questions} onSwitchHost={onSwitchHost}/>}
     </Suspense>
     {page==='settings'&&<SettingsPage section={section} go={go} sessionId={sessionId} state={state.data} device={device.data} logout={logout} localOnly={localOnly}/>}
    </ErrorBoundary>
   </main>
  </SidebarInset>
  <BottomNav page={page} go={p=>go(p)} pending={pending}/>
  <TvRemoteSheet open={remoteOpen} onOpenChange={setRemoteOpen} deviceName={device.data?.name}/>
 </SidebarProvider>;}

root.render(<I18nProvider><QueryClientProvider client={client}><App/></QueryClientProvider></I18nProvider>);

if(import.meta.env.PROD&&'serviceWorker'in navigator){
 window.addEventListener('load',()=>{navigator.serviceWorker.register('./sw.js').catch(()=>{});});
}
