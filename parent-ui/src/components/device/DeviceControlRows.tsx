import { t } from '@/i18n';
import { useEffect, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { api } from '@/api';
import { getParentShell } from '@/parent-shell';
import { Button } from '@/components/ui/button';
import { InlineConfirmBar } from '@/components/ui/inline-confirm';
import type { SaveState } from '@/components/ui/save-status';
import { Switch } from '@/components/ui/switch';
import { mutationSaveState } from '@/components/settings/save-state';
import { debugStatus } from '@/keepalive';
import { copyCommand } from './DeviceCheckRow';
import { ListRow } from '@/components/ui/list';

type PendingConfirm = 'hide-launcher' | 'enable-desktop' | 'disable-desktop' | null;

/** 设备上的几个核心开关：防卸载、隐藏桌面图标、设为电视桌面、ADB 自愈。 */
export default function DeviceControlRows({
  sessionId,
  deviceData,
  onSaveState,
}: {
  sessionId: number;
  deviceData: any;
  onSaveState?: (state: SaveState) => void;
}) {
  const client = useQueryClient();
  const [guardOpen, setGuardOpen] = useState(false);
  const [confirmDisableGuard, setConfirmDisableGuard] = useState(false);
  const [pendingConfirm, setPendingConfirm] = useState<PendingConfirm>(null);
  const debug = debugStatus(deviceData);
  const shell = getParentShell();
  const hasAdbBridge = !!shell?.openAdbFix;
  const pkg = deviceData?.flavor === 'mobile' ? 'com.studyontv.mobile' : 'com.studyontv.tv';
  const adbCmd = `adb connect ${deviceData?.ip || t('device.t177')}:5555\nadb shell dpm set-device-owner ${pkg}/com.studyontv.tv.UninstallGuard`;
  const refresh = () => client.invalidateQueries({ queryKey: ['device', sessionId] });
  const onError = (error: any) => toast.error(error.message);

  const enableGuard = useMutation({
    mutationFn: () => api('/api/device/uninstall-guard', 'PUT', {}),
    onSuccess: () => { refresh(); toast.success(t('device.t127')); setGuardOpen(false); },
    onError,
  });
  const disableGuard = useMutation({
    mutationFn: () => api('/api/device/uninstall-guard', 'DELETE'),
    onSuccess: () => { refresh(); toast.success(t('device.t128')); setGuardOpen(false); setConfirmDisableGuard(false); },
    onError,
  });
  const launcher = useMutation({
    mutationFn: (hidden: boolean) => api('/api/device/launcher', 'PUT', { hidden }),
    onSuccess: refresh,
    onError,
  });
  const desktop = useMutation({
    mutationFn: (enabled: boolean) => api('/api/device/desktop', 'PUT', { enabled }),
    onSuccess: (result: any) => {
      refresh();
      toast.success(result.enabled ? (result.isDefault ? t('device.t131') : t('device.t132')) : t('device.t133'));
    },
    onError,
  });
  const chooseDesktop = useMutation({
    mutationFn: () => api('/api/device/desktop/choose', 'POST', {}),
    onSuccess: () => { refresh(); toast.success(t('device.t134')); },
    onError,
  });
  const adbHeal = useMutation({
    mutationFn: (enabled: boolean) => api('/api/device/adb-heal', 'PUT', { enabled }),
    onSuccess: refresh,
    onError,
  });

  const state = mutationSaveState(launcher, desktop, chooseDesktop, adbHeal);
  useEffect(() => onSaveState?.(state), [state]);

  const protectedNow = !!deviceData?.uninstallProtected;
  const guardDesc = protectedNow
    ? t('device.guardEnabledDesc')
    : deviceData?.deviceOwner
      ? t('device.guardOwnerReadyDesc')
      : hasAdbBridge
        ? t('device.guardAdbReadyDesc')
        : debug.usb
          ? t('device.guardAdbCmdReadyDesc')
          : t('device.guardAdbGuideDesc');

  return (
    <>
      <div>
        <ListRow title={t('device.t147')} open={guardOpen} onClick={() => setGuardOpen(value => !value)}>
          <span className={`text-sm ${protectedNow ? 'text-status-success' : 'text-muted-foreground'}`}>
            {protectedNow ? t('keepalive.t031') : t('device.t151')}
          </span>
        </ListRow>
        {guardOpen && (
          <div className="space-y-3 pb-4">
            <p className="text-xs leading-5 text-muted-foreground">{guardDesc}</p>
            {!protectedNow && !deviceData?.deviceOwner && (
              <pre className="overflow-x-auto rounded-lg bg-muted/60 p-3 font-mono text-xs leading-5 whitespace-pre-wrap break-all">{adbCmd}</pre>
            )}
            {protectedNow && confirmDisableGuard ? (
              <InlineConfirmBar
                message={t('device.t148')}
                confirmLabel={t('device.t149')}
                pending={disableGuard.isPending}
                onConfirm={() => disableGuard.mutate()}
                onCancel={() => setConfirmDisableGuard(false)}
              />
            ) : (
              <div className="flex flex-wrap justify-end gap-2">
                {protectedNow ? (
                  <Button variant="outline" className="border-destructive/40 text-destructive hover:bg-destructive/10" disabled={disableGuard.isPending} onClick={() => setConfirmDisableGuard(true)}>
                    {t('device.t149')}
                  </Button>
                ) : deviceData?.deviceOwner ? (
                  <Button disabled={enableGuard.isPending} onClick={() => enableGuard.mutate()}>
                    {t('device.t150')}
                  </Button>
                ) : (
                  <>
                    <Button variant="outline" onClick={() => copyCommand(adbCmd)}>
                      {t('device.guardCopyCmd')}
                    </Button>
                    {hasAdbBridge && (
                      <Button onClick={() => { setGuardOpen(false); shell?.openAdbFix?.(); }}>
                        {t('device.guardAdbEnableBtn')}
                      </Button>
                    )}
                  </>
                )}
              </div>
            )}
          </div>
        )}
      </div>

      <div>
        <ListRow title={t('device.t152')}>
          <Switch
            checked={!!deviceData?.launcherHidden}
            disabled={launcher.isPending || !deviceData}
            onCheckedChange={hidden => {
              if (hidden) return setPendingConfirm('hide-launcher');
              setPendingConfirm(null);
              launcher.mutate(false);
            }}
            aria-label={t('device.t152')}
          />
        </ListRow>
        {pendingConfirm === 'hide-launcher' && (
          <div className="pb-3">
            <InlineConfirmBar
              message={t('device.t153')}
              confirmLabel={t('remote.t067')}
              pending={launcher.isPending}
              onConfirm={() => { setPendingConfirm(null); launcher.mutate(true); }}
              onCancel={() => setPendingConfirm(null)}
            />
          </div>
        )}
      </div>

      {deviceData?.desktop?.supported === true && (
        <div>
          <ListRow
            title={t('device.t154')}
            hint={
              deviceData.desktop.enabled && !deviceData.desktop.isDefault
                ? t('device.desktopStillDefault', { p1: deviceData.desktop.homeLabel || t('device.t155') })
                : undefined
            }
          >
            {deviceData.desktop.enabled && !deviceData.desktop.isDefault && (
              <Button size="sm" variant="outline" disabled={chooseDesktop.isPending} onClick={() => chooseDesktop.mutate()}>
                {t('device.t156')}
              </Button>
            )}
            <Switch
              checked={!!deviceData.desktop.enabled}
              disabled={desktop.isPending || !deviceData}
              onCheckedChange={enabled => setPendingConfirm(enabled ? 'enable-desktop' : 'disable-desktop')}
              aria-label={t('device.t154')}
            />
          </ListRow>
          {(pendingConfirm === 'enable-desktop' || pendingConfirm === 'disable-desktop') && (
            <div className="pb-3">
              <InlineConfirmBar
                message={pendingConfirm === 'enable-desktop' ? t('device.t157') : t('device.t158')}
                confirmLabel={t('remote.t067')}
                confirmVariant={pendingConfirm === 'enable-desktop' ? 'default' : 'destructive'}
                pending={desktop.isPending}
                onConfirm={() => {
                  const next = pendingConfirm === 'enable-desktop';
                  setPendingConfirm(null);
                  desktop.mutate(next);
                }}
                onCancel={() => setPendingConfirm(null)}
              />
            </div>
          )}
        </div>
      )}

      {deviceData?.flavor === 'tv' && deviceData?.keepalive && (
        <ListRow title={t('keepalive.autoHealAdb')}>
          <Switch
            checked={!!deviceData.keepalive.autoHealAdb}
            disabled={adbHeal.isPending}
            onCheckedChange={enabled => adbHeal.mutate(enabled)}
            aria-label={t('keepalive.autoHealAdb')}
          />
        </ListRow>
      )}
    </>
  );
}
