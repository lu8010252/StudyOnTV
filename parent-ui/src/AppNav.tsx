import { t } from '@/i18n';
import { useState, type ReactNode } from 'react';
import {
  ArrowLeft,
  BookOpen,
  BookX,
  ChartColumn,
  ChevronLeft,
  ChevronsUpDown,
  ClipboardCheck,
  House,
  LayoutGrid,
  MonitorSmartphone,
  Settings,
  SlidersHorizontal,
  Tv,
} from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Badge } from '@/components/ui/badge';
import { Separator } from '@/components/ui/separator';
import { Sheet, SheetContent, SheetHeader, SheetTitle } from '@/components/ui/sheet';
import {
  Sidebar,
  SidebarContent,
  SidebarFooter,
  SidebarGroup,
  SidebarGroupLabel,
  SidebarHeader,
  SidebarMenu,
  SidebarMenuBadge,
  SidebarMenuButton,
  SidebarMenuItem,
  SidebarRail,
  SidebarTrigger,
  useSidebar,
} from '@/components/ui/sidebar';
import { getHost } from './api';
import { DeviceMenu, getParentShell, useUnifiedParentTopBar } from './DeviceMenu';
import { useIsMobile } from './hooks/use-mobile';

export { DeviceMenu, getParentShell, useUnifiedParentTopBar };

export type PageId =
  | 'remote'
  | 'rules'
  | 'bank'
  | 'wrong'
  | 'grading'
  | 'records'
  | 'devices'
  | 'settings';

export const pages: {
  id: PageId;
  title: string;
  short: string;
  icon: any;
  description: string;
}[] = [
  { id: 'remote', get title() { return t('nav.t001'); }, get short() { return t('nav.t001'); }, icon: House, get description() { return t('nav.t002'); } },
  { id: 'grading', get title() { return t('nav.t003'); }, get short() { return t('nav.t004'); }, icon: ClipboardCheck, get description() { return t('nav.t005'); } },
  { id: 'bank', get title() { return t('common.t003'); }, get short() { return t('common.t003'); }, icon: BookOpen, get description() { return t('nav.t006'); } },
  { id: 'wrong', get title() { return t('nav.t007'); }, get short() { return t('common.t004'); }, icon: BookX, get description() { return t('nav.t008'); } },
  { id: 'rules', get title() { return t('common.t005'); }, get short() { return t('nav.t009'); }, icon: SlidersHorizontal, get description() { return t('nav.t010'); } },
  { id: 'records', get title() { return t('nav.t011'); }, get short() { return t('nav.t012'); }, icon: ChartColumn, get description() { return t('nav.t013'); } },
  { id: 'devices', get title() { return t('nav.t014'); }, get short() { return t('common.t006'); }, icon: MonitorSmartphone, get description() { return t('nav.t015'); } },
  { id: 'settings', get title() { return t('common.t007'); }, get short() { return t('common.t007'); }, icon: Settings, get description() { return t('nav.t016'); } },
];

export function AppSidebar({
  page,
  go,
  pending,
  device,
  logout,
}: {
  page: PageId;
  go: (p: PageId) => void;
  pending: number;
  device: any;
  logout: () => void;
}) {
  const groups: [string, PageId[]][] = [
    [t('nav.t017'), ['remote', 'rules', 'bank', 'wrong', 'grading', 'records']],
    [t('nav.t018'), ['devices', 'settings']],
  ];
  const { isMobile, setOpenMobile } = useSidebar();
  const navigate = (p: PageId) => {
    go(p);
    if (isMobile) setOpenMobile(false);
  };
  return (
    <Sidebar collapsible="icon" variant="sidebar">
      <SidebarHeader>
        <SidebarMenu>
          <SidebarMenuItem>
            <SidebarMenuButton size="lg" onClick={() => navigate('remote')} tooltip={t('brand.name')}>
              <div className="grid flex-1 text-start text-sm leading-tight">
                <span className="truncate font-semibold">{t('brand.name')}</span>
                <span className="truncate text-xs text-muted-foreground">{t('nav.t019')}</span>
              </div>
            </SidebarMenuButton>
          </SidebarMenuItem>
        </SidebarMenu>
      </SidebarHeader>
      <SidebarContent>
        {groups.map(([label, ids]) => (
          <SidebarGroup key={label}>
            <SidebarGroupLabel>{label}</SidebarGroupLabel>
            <SidebarMenu>
              {ids.map((id) => {
                const p = pages.find((x) => x.id === id)!;
                return (
                  <SidebarMenuItem key={id}>
                    <SidebarMenuButton isActive={page === id} tooltip={p.title} onClick={() => navigate(id)}>
                      <p.icon />
                      <span>{p.title}</span>
                    </SidebarMenuButton>
                    {id === 'grading' && pending > 0 && <SidebarMenuBadge>{pending}</SidebarMenuBadge>}
                  </SidebarMenuItem>
                );
              })}
            </SidebarMenu>
          </SidebarGroup>
        ))}
      </SidebarContent>
      <SidebarFooter>
        <SidebarMenu>
          <SidebarMenuItem>
            <DeviceMenu device={device} logout={logout} side="right">
              <SidebarMenuButton size="lg" className="data-[state=open]:bg-sidebar-accent">
                <span className="flex size-8 items-center justify-center text-muted-foreground">
                  <Tv className="size-[18px]" />
                </span>
                <div className="grid flex-1 text-start text-sm leading-tight">
                  <span className="truncate font-semibold">{device?.name || t('nav.t020')}</span>
                  <span className="truncate text-xs text-muted-foreground">
                    <span className="me-1.5 inline-block size-1.5 rounded-full bg-emerald-500" />
                    {getHost()}
                  </span>
                </div>
                <ChevronsUpDown className="ms-auto size-4" />
              </SidebarMenuButton>
            </DeviceMenu>
          </SidebarMenuItem>
        </SidebarMenu>
      </SidebarFooter>
      <SidebarRail />
    </Sidebar>
  );
}

export function Header({
  title,
  onBack,
  children,
}: {
  title: string;
  onBack?: () => void;
  children: ReactNode;
}) {
  const isMobile = useIsMobile();
  const shell = getParentShell();
  return (
    <header className="app-header sticky top-0 z-30 h-11">
      <div className="app-header-inner relative flex h-full items-center gap-2 px-3 md:px-5">
        {onBack && (
          <Button
            variant="ghost"
            size="icon"
            className="size-8 shrink-0 rounded-full bg-secondary/80 xl:hidden"
            aria-label={t('nav.t021')}
            onClick={onBack}
          >
            <ChevronLeft className="size-[18px]" />
          </Button>
        )}
        <div className={onBack ? 'hidden items-center gap-2 xl:flex' : 'flex items-center gap-2'}>
          {shell?.closeConsole ? (
            <Button
              variant="ghost"
              size="icon"
              className="size-8 shrink-0"
              aria-label={t('login.backDevices')}
              onClick={() => shell.closeConsole?.()}
            >
              <ArrowLeft className="size-[18px]" />
            </Button>
          ) : !isMobile ? (
            <>
              <SidebarTrigger variant="ghost" />
              <Separator orientation="vertical" className="h-5" />
            </>
          ) : null}
        </div>
        <h2 className="truncate text-[15px] font-semibold">{title}</h2>
        <div className="ms-auto flex items-center gap-1">{children}</div>
      </div>
    </header>
  );
}

const MOBILE_PRIMARY_PAGES: PageId[] = ['remote', 'bank', 'rules', 'records'];
const MOBILE_MORE_PAGES: PageId[] = ['grading', 'wrong', 'devices', 'settings'];

export function BottomNav({
  page,
  go,
  pending,
}: {
  page: PageId;
  go: (p: PageId) => void;
  pending: number;
}) {
  const [moreOpen, setMoreOpen] = useState(false);
  const moreActive = MOBILE_MORE_PAGES.includes(page);
  return (
    <>
      <nav className="bottom-nav" aria-label={t('nav.t022')}>
        {MOBILE_PRIMARY_PAGES.map((id) => {
          const p = pages.find((x) => x.id === id)!;
          return (
            <Button
              key={p.id}
              type="button"
              variant="ghost"
              aria-current={page === p.id ? 'page' : undefined}
              onClick={() => go(p.id)}
            >
              <p.icon />
              <span>{p.short}</span>
            </Button>
          );
        })}
        <Button
          type="button"
          variant="ghost"
          aria-current={moreActive ? 'page' : undefined}
          onClick={() => setMoreOpen(true)}
        >
          <LayoutGrid />
          <span>{t('nav.t023')}</span>
          {pending > 0 && (
            <Badge className="badge" variant="destructive">
              {pending > 99 ? '99+' : pending}
            </Badge>
          )}
        </Button>
      </nav>
      <Sheet open={moreOpen} onOpenChange={setMoreOpen}>
        <SheetContent side="bottom" className="rounded-t-2xl px-4 pb-6 pt-4">
          <SheetHeader className="pb-3 text-left">
            <SheetTitle className="text-base">{t('nav.t024')}</SheetTitle>
          </SheetHeader>
          <div className="grid grid-cols-2 gap-2.5">
            {MOBILE_MORE_PAGES.map((id) => {
              const p = pages.find((x) => x.id === id)!;
              const active = page === id;
              return (
                <button
                  key={id}
                  type="button"
                  onClick={() => {
                    setMoreOpen(false);
                    go(id);
                  }}
                  className={`flex items-center gap-3 rounded-xl px-3.5 py-3 text-left transition-colors ${
                    active ? 'bg-primary/10 text-primary' : 'bg-muted/50 text-foreground active:bg-muted'
                  }`}
                >
                  <p.icon className="size-[18px] shrink-0" />
                  <span className="min-w-0 flex-1 truncate text-sm font-medium">{p.title}</span>
                  {id === 'grading' && pending > 0 && (
                    <Badge variant="destructive" className="h-5 min-w-5 px-1.5 text-[11px]">
                      {pending > 99 ? '99+' : pending}
                    </Badge>
                  )}
                </button>
              );
            })}
          </div>
        </SheetContent>
      </Sheet>
    </>
  );
}
