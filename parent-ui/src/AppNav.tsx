import { t } from '@/i18n';
import type { ReactNode } from 'react';
import {
  ArrowLeft,
  BookOpen,
  ChartColumn,
  ChevronLeft,
  House,
  Settings,
  SlidersHorizontal,
  Smartphone,
  Tv,
  type LucideIcon,
} from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Badge } from '@/components/ui/badge';
import {
  Sidebar,
  SidebarContent,
  SidebarFooter,
  SidebarGroup,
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
import { getParentShell } from './parent-shell';
import { useIsMobile } from './hooks/use-mobile';
import type { PageId } from './app-route';

export type DeviceLinkState = 'online' | 'reconnecting' | 'offline';

/** 前四项围绕孩子，最后一项是设备与账号；设置必须叫「设置」并常驻导航，家长不会去点设备名找它。 */
const NAV_ITEMS: { id: PageId; title: () => string; icon: LucideIcon }[] = [
  { id: 'remote', title: () => t('v4.navToday'), icon: House },
  { id: 'records', title: () => t('nav.t012'), icon: ChartColumn },
  { id: 'bank', title: () => t('v4.navStudy'), icon: BookOpen },
  { id: 'rules', title: () => t('v4.navRules'), icon: SlidersHorizontal },
  { id: 'settings', title: () => t('v4.navSettings'), icon: Settings },
];

export const navTitle = (page: PageId) => NAV_ITEMS.find(item => item.id === page)?.title() ?? t('v4.navSettings');

const linkText = (link: DeviceLinkState) =>
  link === 'online' ? t('devices.t035') : link === 'reconnecting' ? t('app.t137') : t('app.t138');

function LinkDot({ link }: { link: DeviceLinkState }) {
  return (
    <span
      aria-hidden="true"
      className={`inline-block size-2 shrink-0 rounded-full ${link === 'online' ? 'bg-status-success' : 'bg-status-warning'}`}
    />
  );
}

export function AppSidebar({
  page,
  go,
  pending,
  device,
  link,
  childMenu,
}: {
  page: PageId;
  go: (p: PageId) => void;
  pending: number;
  device: any;
  link: DeviceLinkState;
  childMenu?: ReactNode;
}) {
  const { isMobile, setOpenMobile } = useSidebar();
  const deviceName = device?.name || t('nav.t020');
  const navigate = (p: PageId) => {
    go(p);
    if (isMobile) setOpenMobile(false);
  };
  return (
    <Sidebar collapsible="icon" variant="sidebar">
      <SidebarHeader>
        <p className="truncate px-3 pb-3 pt-2 text-sm font-semibold group-data-[collapsible=icon]:hidden">
          {t('brand.name')} <span className="font-normal text-muted-foreground">{t('nav.t019')}</span>
        </p>
        <SidebarMenu>
          <SidebarMenuItem>{childMenu}</SidebarMenuItem>
        </SidebarMenu>
      </SidebarHeader>
      <SidebarContent>
        <SidebarGroup>
          <SidebarMenu>
            {NAV_ITEMS.map(({ id, title, icon: Icon }) => (
              <SidebarMenuItem key={id}>
                <SidebarMenuButton isActive={page === id} tooltip={title()} onClick={() => navigate(id)}>
                  <Icon />
                  <span>{title()}</span>
                </SidebarMenuButton>
                {id === 'records' && pending > 0 && (
                  <SidebarMenuBadge>{pending > 99 ? '99+' : pending}</SidebarMenuBadge>
                )}
              </SidebarMenuItem>
            ))}
          </SidebarMenu>
        </SidebarGroup>
      </SidebarContent>
      <SidebarFooter>
        <SidebarMenu>
          <SidebarMenuItem>
            <SidebarMenuButton size="lg" tooltip={`${deviceName} · ${linkText(link)}`} onClick={() => { location.hash = '/settings/device'; }}>
              {/* 只在侧栏收窄、看不到设备名时出现 */}
              <span className="hidden group-data-[collapsible=icon]:inline-flex">{device?.flavor === 'mobile' ? <Smartphone /> : <Tv />}</span>
              <div className="grid min-w-0 flex-1 text-start leading-tight group-data-[collapsible=icon]:hidden">
                <span className="truncate text-[13px] font-medium text-foreground">{deviceName}</span>
                <span className="mt-0.5 flex min-w-0 items-center gap-1.5 text-xs text-muted-foreground">
                  <LinkDot link={link} />
                  <span className="truncate" title={getHost()}>{linkText(link)} · {getHost()}</span>
                </span>
              </div>
            </SidebarMenuButton>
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
  childMenu,
  children,
}: {
  title: string;
  onBack?: () => void;
  /** 手机顶栏的孩子切换器，占住标题位置；当前页已由底部导航标明 */
  childMenu?: ReactNode;
  children: ReactNode;
}) {
  const isMobile = useIsMobile();
  const shell = getParentShell();
  const hasLeftControl = !!shell?.closeConsole || !isMobile;
  return (
    <header className="app-header sticky top-0 z-30 h-16">
      <div className="app-header-inner relative flex h-full items-center gap-2 px-4 md:px-6">
        {hasLeftControl && (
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
            ) : (
              <>
                <SidebarTrigger variant="ghost" />
              </>
            )}
          </div>
        )}
        {onBack && (
          <Button
            variant="ghost"
            size="icon"
            className="size-10 shrink-0 bg-card hover:bg-card"
            aria-label={t('nav.t021')}
            onClick={onBack}
          >
            <ChevronLeft className="size-[18px]" />
          </Button>
        )}
        <h2 className={`me-1 min-w-0 truncate text-lg font-semibold md:text-xl ${childMenu ? 'sr-only' : ''}`}>{title}</h2>
        {childMenu}
        {/* 手机上搜索框占满孩子名或标题剩下的宽度，名字太长时先截名字 */}
        <div className="ms-auto flex min-w-32 flex-1 items-center justify-end md:flex-none">{children}</div>
      </div>
    </header>
  );
}

export function BottomNav({
  page,
  go,
  pending,
  link,
}: {
  page: PageId;
  go: (p: PageId) => void;
  pending: number;
  link: DeviceLinkState;
}) {
  return (
    <nav className="bottom-nav" aria-label={t('nav.t022')}>
      {NAV_ITEMS.map(({ id, title, icon: Icon }) => (
        <Button
          key={id}
          type="button"
          variant="ghost"
          aria-current={page === id ? 'page' : undefined}
          onClick={() => go(id)}
        >
          <span className="nav-icon"><Icon /></span>
          <span>{title()}</span>
          {id === 'records' && pending > 0 && (
            <Badge className="badge" variant="destructive">
              {pending > 99 ? '99+' : pending}
            </Badge>
          )}
          {id === 'settings' && link !== 'online' && <span className="link-alert" role="img" aria-label={linkText(link)} />}
        </Button>
      ))}
    </nav>
  );
}
