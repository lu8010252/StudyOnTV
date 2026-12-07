import { t } from '@/i18n';
import { useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { ChevronRight, Copy, ShieldCheck } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { getParentShell } from '@/DeviceMenu';
import { copyText } from '@/lib/clipboard';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Switch } from '@/components/ui/switch';
import { debugStatus, keepAliveSummary } from '@/keepalive';
import { SettingItem } from './DeviceSettingsFrame';

function autostartWarning(status: any): string | undefined {
  if (status.ok || status.pending) return undefined;
  if (!status.known) return t('device.t119');
  return t('device.t120');
}

type Props = {
  sessionId: number;
  deviceData: any;
  onOpenKeepAlive?: () => void;
};

export default function DeviceStatusItems({ sessionId, deviceData, onOpenKeepAlive }: Props) {
  const client = useQueryClient();
  const [guardOpen, setGuardOpen] = useState(false);
  const keepalive = deviceData?.keepalive ? keepAliveSummary(deviceData) : null;
  const debug = debugStatus(deviceData);
  const shell = getParentShell();
  const hasAdbBridge = !!shell?.openAdbFix;
  const pkg = deviceData?.flavor === 'mobile' ? 'com.studyontv.mobile' : 'com.studyontv.tv';
  const ip = deviceData?.ip || t('device.t177');
  const adbCmd = `adb connect ${ip}:5555\nadb shell dpm set-device-owner ${pkg}/com.studyontv.tv.UninstallGuard`;

  const enableGuard = useMutation({
    mutationFn: () => api('/api/device/uninstall-guard', 'PUT', {}),
    onSuccess: () => {
      client.invalidateQueries({ queryKey: ['device', sessionId] });
      toast.success(t('device.t127'));
      setGuardOpen(false);
    },
    onError: (error: any) => toast.error(error.message),
  });
  const disableGuard = useMutation({
    mutationFn: () => api('/api/device/uninstall-guard', 'DELETE'),
    onSuccess: () => {
      client.invalidateQueries({ queryKey: ['device', sessionId] });
      toast.success(t('device.t128'));
      setGuardOpen(false);
    },
    onError: (error: any) => toast.error(error.message),
  });
  const launcher = useMutation({
    mutationFn: (hidden: boolean) => api('/api/device/launcher', 'PUT', { hidden }),
    onSuccess: (result: any) => {
      client.invalidateQueries({ queryKey: ['device', sessionId] });
      toast.success(result.launcherHidden ? t('device.t129') : t('device.t130'));
    },
    onError: (error: any) => toast.error(error.message),
  });
  const desktop = useMutation({
    mutationFn: (enabled: boolean) => api('/api/device/desktop', 'PUT', { enabled }),
    onSuccess: (result: any) => {
      client.invalidateQueries({ queryKey: ['device', sessionId] });
      toast.success(
        result.enabled
          ? result.isDefault
            ? t('device.t131')
            : t('device.t132')
          : t('device.t133'),
      );
    },
    onError: (error: any) => toast.error(error.message),
  });
  const chooseDesktop = useMutation({
    mutationFn: () => api('/api/device/desktop/choose', 'POST', {}),
    onSuccess: () => {
      client.invalidateQueries({ queryKey: ['device', sessionId] });
      toast.success(t('device.t134'));
    },
    onError: (error: any) => toast.error(error.message),
  });

  const copyAdbCmd = async () => {
    const result = await copyText(adbCmd);
    if (result === 'ok') toast.success(t('bank.t030'));
    else toast.error(t('common.t013'));
  };

  return (
    <>
      {deviceData?.autostart && (
        <SettingItem title={t('device.t135')} description={autostartWarning(deviceData.autostart)}>
          <span
            className={
              deviceData.autostart.ok
                ? 'text-sm text-emerald-600 dark:text-emerald-400'
                : deviceData.autostart.pending
                  ? 'text-sm text-muted-foreground'
                  : 'text-sm text-amber-600 dark:text-amber-400'
            }
          >
            {!deviceData.autostart.known
              ? t('device.t136')
              : deviceData.autostart.ok
                ? t('device.t137')
                : deviceData.autostart.pending
                  ? t('device.t138')
                  : t('device.t139')}
          </span>
        </SettingItem>
      )}
      {onOpenKeepAlive ? (
        <button
          type="button"
          onClick={onOpenKeepAlive}
          className="flex w-full items-center justify-between gap-3 py-3.5 text-left transition-colors active:opacity-70"
        >
          <span className="text-[14.5px] font-normal text-foreground">{t('device.t140')}</span>
          <span className="flex items-center gap-1.5">
            {keepalive && (
              <span
                className={
                  keepalive.level === 'ok'
                    ? 'text-sm text-emerald-600 dark:text-emerald-400'
                    : keepalive.level === 'warn'
                      ? 'text-sm text-amber-600 dark:text-amber-400'
                      : 'text-sm text-muted-foreground'
                }
              >
                {keepalive.text}
              </span>
            )}
            <ChevronRight className="size-4 text-muted-foreground/60" />
          </span>
        </button>
      ) : (
        keepalive && (
          <SettingItem title={t('device.t140')}>
            <span className="text-sm text-muted-foreground">{keepalive.text}</span>
          </SettingItem>
        )
      )}
      {!!deviceData?.monitor?.lastError && (
        <SettingItem title={t('device.t145')} description={deviceData.monitor.lastError}>
          <span className="text-xs text-muted-foreground">{t('device.t146')}</span>
        </SettingItem>
      )}
      <button
        type="button"
        onClick={() => setGuardOpen(true)}
        className="flex w-full items-center justify-between gap-3 py-3.5 text-left transition-colors active:opacity-70"
      >
        <span className="text-[14.5px] font-normal text-foreground">{t('device.t147')}</span>
        <span className="flex items-center gap-1.5">
          <span
            className={
              deviceData?.uninstallProtected
                ? 'text-sm text-emerald-600 dark:text-emerald-400'
                : 'text-sm text-muted-foreground'
            }
          >
            {deviceData?.uninstallProtected ? t('keepalive.t031') : t('device.t151')}
          </span>
          <ChevronRight className="size-4 text-muted-foreground/60" />
        </span>
      </button>
      <SettingItem title={t('device.t152')}>
        <Switch
          checked={!!deviceData?.launcherHidden}
          disabled={launcher.isPending || !deviceData}
          onCheckedChange={hidden => {
            if (hidden && !confirm(t('device.t153'))) return;
            launcher.mutate(hidden);
          }}
          aria-label={t('device.t152')}
        />
      </SettingItem>
      {deviceData?.desktop?.supported === true && (
        <SettingItem
          title={t('device.t154')}
          description={
            deviceData.desktop.enabled && !deviceData.desktop.isDefault
              ? t('device.desktopStillDefault', { p1: deviceData.desktop.homeLabel || t('device.t155') })
              : undefined
          }
        >
          <div className="flex items-center gap-2">
            {deviceData.desktop.enabled && !deviceData.desktop.isDefault && (
              <Button size="sm" variant="outline" disabled={chooseDesktop.isPending} onClick={() => chooseDesktop.mutate()}>
                {t('device.t156')}
              </Button>
            )}
            <Switch
              checked={!!deviceData.desktop.enabled}
              disabled={desktop.isPending || !deviceData}
              onCheckedChange={enabled => {
                if (enabled && !confirm(t('device.t157'))) return;
                if (!enabled && !confirm(t('device.t158'))) return;
                desktop.mutate(enabled);
              }}
              aria-label={t('device.t154')}
            />
          </div>
        </SettingItem>
      )}
      <SettingItem title={t('device.t159')}>
        <Button variant="link" className="h-auto p-0 text-sm" asChild>
          <a
            target="_blank"
            rel="noreferrer"
            href={`http://${deviceData?.ip || location.hostname}:${deviceData?.port || 8099}/practice`}
          >
            {t('device.t160')}
          </a>
        </Button>
      </SettingItem>

      <Dialog open={guardOpen} onOpenChange={setGuardOpen}>
        <DialogContent className="sm:max-w-md">
          <DialogHeader>
            <DialogTitle>{t('device.t147')}</DialogTitle>
            <DialogDescription>
              {deviceData?.uninstallProtected
                ? t('device.guardEnabledDesc')
                : deviceData?.deviceOwner
                  ? t('device.guardOwnerReadyDesc')
                  : hasAdbBridge
                    ? t('device.guardAdbReadyDesc')
                    : debug.usb
                      ? t('device.guardAdbCmdReadyDesc')
                      : t('device.guardAdbGuideDesc')}
            </DialogDescription>
          </DialogHeader>

          {!deviceData?.uninstallProtected && !deviceData?.deviceOwner && (
            <div className="space-y-2">
              <pre className="overflow-x-auto rounded-lg bg-muted/60 p-3 font-mono text-xs leading-5 whitespace-pre-wrap break-all">
                {adbCmd}
              </pre>
            </div>
          )}

          <DialogFooter className="gap-2 sm:justify-end">
            {deviceData?.uninstallProtected ? (
              <Button
                variant="outline"
                className="border-destructive/40 text-destructive hover:bg-destructive/10"
                disabled={disableGuard.isPending}
                onClick={() => {
                  if (confirm(t('device.t148'))) disableGuard.mutate();
                }}
              >
                {t('device.t149')}
              </Button>
            ) : deviceData?.deviceOwner ? (
              <Button disabled={enableGuard.isPending} onClick={() => enableGuard.mutate()}>
                <ShieldCheck />
                {t('device.t150')}
              </Button>
            ) : (
              <>
                <Button variant="outline" onClick={copyAdbCmd}>
                  <Copy />
                  {t('device.guardCopyCmd')}
                </Button>
                {hasAdbBridge && (
                  <Button
                    onClick={() => {
                      setGuardOpen(false);
                      shell?.openAdbFix?.();
                    }}
                  >
                    <ShieldCheck />
                    {t('device.guardAdbEnableBtn')}
                  </Button>
                )}
              </>
            )}
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </>
  );
}
