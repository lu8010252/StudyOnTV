import { useEffect, useState } from 'react';
import { useQueryClient, type QueryClient } from '@tanstack/react-query';
import { Check, ChevronDown, ChevronsUpDown, Loader2, Lock } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '../api';
import { t } from '@/i18n';
import ChildAvatar from '@/components/ChildAvatar';
import { Button } from '@/components/ui/button';
import { SidebarMenuButton } from '@/components/ui/sidebar';
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu';

type ChildProfileSummary = {
  id: string;
  name: string;
  active?: boolean;
  hasPin?: boolean;
};

const CHILD_SCOPED_QUERY_KEYS = [
  'children',
  'state',
  'speech',
  'history',
  'events',
  'coverage',
  'analytics',
  'subject-detail-questions',
  'reviews',
  'reviews-graded',
  'wrong-questions',
  'bank',
  'bank-meta',
] as const;

/** 切换孩子后统一失效全部按孩子隔离的查询缓存，避免不同页面残留上一个孩子的数据。 */
export function invalidateChildScopedQueries(client: QueryClient, sessionId: number) {
  for (const key of CHILD_SCOPED_QUERY_KEYS) {
    void client.invalidateQueries({ queryKey: [key, sessionId] });
  }
}

/**
 * 孩子切换器：宽屏在侧栏顶部，手机在顶栏左侧，始终用头像加名字标明整个后台现在说的是谁。
 * 切换会同时改变设备当前使用者，不只是换个视角看数据，所以菜单标题直接说明。
 */
export default function ChildMenu({
  placement,
  childrenList,
  activeChild,
  sessionId,
  onSwitchingChange,
  onManage,
}: {
  placement: 'header' | 'sidebar';
  childrenList?: ChildProfileSummary[];
  activeChild?: string;
  sessionId: number;
  onSwitchingChange?: (switching: boolean) => void;
  onManage: () => void;
}) {
  const client = useQueryClient();
  const [switching, setSwitching] = useState(false);
  const [showSpinner, setShowSpinner] = useState(false);

  useEffect(() => {
    if (!switching) {
      setShowSpinner(false);
      return;
    }
    const timer = window.setTimeout(() => setShowSpinner(true), 200);
    return () => window.clearTimeout(timer);
  }, [switching]);

  if (!Array.isArray(childrenList)) return null;

  const isSelected = (child: ChildProfileSummary) =>
    typeof activeChild === 'string' ? child.id === activeChild : Boolean(child.active);
  const currentIndex = childrenList.findIndex(isSelected);
  const current = childrenList[currentIndex];
  if (!current) return null;

  const handleSwitch = async (child: ChildProfileSummary) => {
    if (switching || isSelected(child)) return;
    setSwitching(true);
    onSwitchingChange?.(true);
    try {
      await api('/api/children/switch', 'POST', { id: child.id });
      invalidateChildScopedQueries(client, sessionId);
      await client.refetchQueries({ queryKey: ['state', sessionId] });
      toast.success(t('children.switchedSynced', { p1: child.name }));
    } catch (e: any) {
      toast.error(e?.message || t('children.t001'));
    } finally {
      setSwitching(false);
      onSwitchingChange?.(false);
    }
  };

  const label = `${t('children.switcherAria')} · ${current.name}`;
  const avatar = showSpinner
    ? <span className="inline-flex size-8 shrink-0 items-center justify-center"><Loader2 className="size-4 animate-spin" /></span>
    : <ChildAvatar index={currentIndex} />;
  return (
    <DropdownMenu modal={false}>
      <DropdownMenuTrigger asChild>
        {placement === 'sidebar' ? (
          <SidebarMenuButton
            size="lg"
            disabled={switching}
            aria-label={label}
            className="child-switcher h-15 bg-card px-3 hover:bg-card group-data-[collapsible=icon]:bg-transparent"
          >
            {avatar}
            <span className="grid min-w-0 flex-1 leading-tight group-data-[collapsible=icon]:hidden">
              <span className="truncate text-[15px] font-semibold text-foreground">{current.name}</span>
              <span className="mt-0.5 truncate text-xs text-muted-foreground">{t('children.t008')}</span>
            </span>
            <ChevronsUpDown className="size-4 shrink-0 text-muted-foreground group-data-[collapsible=icon]:hidden" />
          </SidebarMenuButton>
        ) : (
          <Button type="button" variant="ghost" disabled={switching} aria-label={label} className="h-11 min-w-0 shrink gap-2 bg-card ps-1.5 pe-3 hover:bg-card has-[>svg]:ps-1.5 has-[>svg]:pe-3">
            {avatar}
            <span className="min-w-0 max-w-40 truncate text-base font-semibold">{current.name}</span>
            <ChevronDown className="size-4 shrink-0 text-muted-foreground" />
          </Button>
        )}
      </DropdownMenuTrigger>
      <DropdownMenuContent align="start" className="min-w-64 rounded-2xl p-2">
        <DropdownMenuLabel className="text-xs font-normal text-muted-foreground">{t('v4.childMenuTitle')}</DropdownMenuLabel>
        {childrenList.map(child => (
          <DropdownMenuItem
            key={child.id || '__default__'}
            className="min-h-12 gap-3 rounded-lg text-[15px]"
            aria-current={isSelected(child) ? 'true' : undefined}
            onSelect={() => void handleSwitch(child)}
          >
            <span className="min-w-0 flex-1 truncate font-medium">{child.name}</span>
            {child.hasPin && <Lock className="size-3.5" aria-label={t('children.t009')} />}
            {isSelected(child) && <Check className="text-primary" />}
          </DropdownMenuItem>
        ))}
        <DropdownMenuSeparator />
        <DropdownMenuItem className="min-h-11 gap-3 rounded-lg text-[15px]" onSelect={onManage}>
          {t('v4.childMenuManage')}
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}
