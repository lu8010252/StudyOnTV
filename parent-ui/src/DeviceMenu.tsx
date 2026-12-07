import { t } from '@/i18n';
import { useEffect, useState, type ReactNode } from 'react';
import {
  Copy,
  LogOut,
  MonitorSmartphone,
  Pin,
  RefreshCw,
  ShieldCheck,
  Trash2,
  Wrench,
} from 'lucide-react';
import { toast } from 'sonner';
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu';
import { getHost } from './api';
import { copyText } from './lib/clipboard';

export interface ParentShellBridge {
  closeConsole?: () => void;
  setNativeTopBarVisible?: (visible: boolean) => void;
  openAdbFix?: () => void;
  openAdbInstall?: () => void;
  isPinned?: () => boolean;
  togglePin?: () => boolean;
  removeDevice?: () => void;
}

export function getParentShell(): ParentShellBridge | null {
  const b = (window as unknown as { StudyOnTVParent?: ParentShellBridge }).StudyOnTVParent;
  return b && typeof b.setNativeTopBarVisible === 'function' ? b : null;
}

/** 在独立家长端 App WebView 中隐藏重复的原生顶栏，统一由本页单顶栏承载返回与操作。 */
export function useUnifiedParentTopBar() {
  const shell = getParentShell();
  useEffect(() => {
    if (!shell) return;
    try {
      shell.setNativeTopBarVisible?.(false);
    } catch {}
    return () => {
      try {
        shell.setNativeTopBarVisible?.(true);
      } catch {}
    };
  }, [shell]);
  return shell;
}

export function DeviceMenu({
  device,
  logout,
  children,
  side = 'bottom',
}: {
  device: any;
  logout: () => void;
  children: ReactNode;
  side?: 'right' | 'bottom';
}) {
  const shell = getParentShell();
  const [pinned, setPinned] = useState(() => {
    try {
      return !!shell?.isPinned?.();
    } catch {
      return false;
    }
  });
  const handleCopyUrl = async () => {
    const url = location.href.split('#')[0];
    const ok = await copyText(url);
    toast[ok ? 'success' : 'error'](ok ? t('nav.t025', { p1: url }) : t('nav.t026'));
  };
  const handleTogglePin = () => {
    try {
      const next = !!shell?.togglePin?.();
      setPinned(next);
      toast.success(next ? t('nav.t027') : t('nav.t028'));
    } catch {}
  };
  return (
    <DropdownMenu modal={false}>
      <DropdownMenuTrigger asChild>{children}</DropdownMenuTrigger>
      <DropdownMenuContent className="min-w-56 rounded-xl" side={side} align="end" sideOffset={4}>
        <DropdownMenuLabel className="font-normal">
          <div className="grid text-sm leading-tight">
            <span className="font-semibold">{device?.name || t('nav.t020')}</span>
            <span className="text-xs text-muted-foreground">
              {device ? `${device.flavor === 'tv' ? t('common.t020') : t('common.t021')} v${device.version}` : getHost()}
            </span>
          </div>
        </DropdownMenuLabel>
        <DropdownMenuSeparator />
        {shell && (
          <>
            {shell.openAdbFix && (
              <DropdownMenuItem onClick={() => shell.openAdbFix?.()}>
                <ShieldCheck />{t('nav.t029')}</DropdownMenuItem>
            )}
            {shell.openAdbInstall && (
              <DropdownMenuItem onClick={() => shell.openAdbInstall?.()}>
                <Wrench />{t('nav.t030')}</DropdownMenuItem>
            )}
            {shell.togglePin && (
              <DropdownMenuItem onClick={handleTogglePin}>
                <Pin />
                {pinned ? t('nav.t031') : t('nav.t032')}
              </DropdownMenuItem>
            )}
            <DropdownMenuItem onClick={() => location.reload()}>
              <RefreshCw />{t('nav.t033')}</DropdownMenuItem>
            <DropdownMenuItem onClick={handleCopyUrl}>
              <Copy />{t('nav.t034')}</DropdownMenuItem>
            <DropdownMenuSeparator />
          </>
        )}
        <DropdownMenuItem onClick={() => { location.hash = '/devices'; }}>
          <MonitorSmartphone />{t('nav.t035')}</DropdownMenuItem>
        <DropdownMenuItem onClick={logout} variant="destructive">
          <LogOut />{t('nav.t036')}</DropdownMenuItem>
        {shell?.removeDevice && (
          <DropdownMenuItem onClick={() => shell.removeDevice?.()} variant="destructive">
            <Trash2 />{t('nav.t037')}</DropdownMenuItem>
        )}
      </DropdownMenuContent>
    </DropdownMenu>
  );
}
