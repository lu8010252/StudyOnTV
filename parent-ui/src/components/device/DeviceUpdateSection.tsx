import { t } from '@/i18n';
import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Check, CloudDownload, Copy, Download, LoaderCircle, RefreshCw } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { copyText } from '@/lib/clipboard';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Switch } from '@/components/ui/switch';
import { SettingItem, SettingsCard } from './DeviceSettingsFrame';

const formatTime = (value: number) =>
  value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : t('device.t161');

type UpdateInfo = {
  hasUpdate?: boolean;
  latest?: string;
  notes?: string;
  url?: string;
  checking?: boolean;
  checkedAt?: number;
  logAt?: number;
  log?: any[];
  installError?: string;
  installState?: 'idle' | 'downloading' | 'installing' | 'error';
  installProgress?: number;
  installMessage?: string;
  autoDownload?: boolean;
  apkReady?: boolean;
  downloadedVersion?: string;
  silentCapability?: 'device_owner' | 'self_update' | 'confirm';
};

export default function DeviceUpdateSection({
  sessionId,
  deviceData,
}: {
  sessionId: number;
  deviceData: any;
}) {
  const client = useQueryClient();
  const [polling, setPolling] = useState(false);
  const pollTimer = useRef<number | null>(null);
  useEffect(
    () => () => {
      if (pollTimer.current !== null) window.clearTimeout(pollTimer.current);
    },
    [],
  );

  const localOnly = !!deviceData?.localOnly;
  const update = useQuery({
    queryKey: ['update', sessionId],
    queryFn: () => api('/api/update'),
    enabled: !!deviceData && !deviceData.localOnly,
    refetchInterval: query => {
      const data = query.state.data as any;
      if (data?.installState === 'downloading' || data?.installState === 'installing') {
        return 1500;
      }
      return polling ? 2000 : false;
    },
  });

  useEffect(() => {
    if (polling && update.data && !update.data.checking) {
      setPolling(false);
      if (update.data.hasUpdate && update.data.latest) {
        toast.message(
          update.data.apkReady
            ? t('device.t162', { p1: update.data.latest })
            : update.data.autoDownload && update.data.installState === 'downloading'
              ? t('device.t163', { p1: update.data.latest })
              : t('device.t164', { p1: update.data.latest }),
        );
      } else if (
        update.data.log &&
        update.data.log.length &&
        update.data.log.every((item: any) => !item.ok)
      ) {
        toast.error(t('device.updateCheckFailed', { p1: update.data.log[0]?.message || t('device.t165') }));
      } else {
        toast.success(t('device.t166'));
      }
    }
  }, [polling, update.data?.checking, update.data?.hasUpdate]);

  const check = useMutation({
    mutationFn: () => api('/api/update/check', 'POST', {}),
    onSuccess: result => {
      client.setQueryData(['update', sessionId], result);
      setPolling(true);
      toast.message(t('device.t167'));
      if (pollTimer.current !== null) window.clearTimeout(pollTimer.current);
      pollTimer.current = window.setTimeout(() => {
        pollTimer.current = null;
        setPolling(false);
      }, 70000);
    },
    onError: (error: any) => toast.error(error.message),
  });

  const installUpdate = useMutation({
    mutationFn: () => api('/api/update/install', 'POST', {}),
    onSuccess: (result: any) => {
      client.setQueryData(['update', sessionId], result);
      client.invalidateQueries({ queryKey: ['update', sessionId] });
      const cap = result?.silentCapability ?? update.data?.silentCapability;
      const silent = cap === 'device_owner' || cap === 'self_update';
      if (result?.installState === 'installing' || update.data?.apkReady) {
        toast.message(
          silent ? t('device.t168') : t('device.t169'),
        );
      } else {
        toast.message(t('device.t170'));
      }
    },
    onError: (error: any) => toast.error(error?.message || t('device.t171')),
  });

  const updateSettings = useMutation({
    mutationFn: (body: { autoDownload: boolean }) => api('/api/update', 'PUT', body),
    onSuccess: (result: any, variables) => {
      client.setQueryData(['update', sessionId], (old: any) =>
        result && typeof result === 'object'
          ? { ...old, ...result }
          : old
            ? { ...old, ...variables }
            : result,
      );
      client.invalidateQueries({ queryKey: ['update', sessionId] });
      const enabled =
        typeof result?.autoDownload === 'boolean' ? result.autoDownload : variables.autoDownload;
      toast.success(enabled ? t('device.t172') : t('device.t173'));
    },
    onError: (error: any) => toast.error(error?.message || t('device.t174')),
  });

  const copy = async (value: string) => {
    const result = await copyText(value);
    if (result === 'ok') toast.success(t('bank.t030'));
    else toast.error(t('common.t013'));
  };

  const updateInfo = update.data as UpdateInfo | undefined;
  const startedAt = updateInfo?.logAt || updateInfo?.checkedAt || 0;
  const installState = updateInfo?.installState;
  const installProgress = Math.min(100, Math.max(0, Math.round(Number(updateInfo?.installProgress) || 0)));
  const installMessage = String(updateInfo?.installMessage || '');
  const installingNow = installState === 'downloading' || installState === 'installing';
  const silentCapability = updateInfo?.silentCapability;
  const supportsSilentUpdate = silentCapability === 'device_owner' || silentCapability === 'self_update';
  const apkReady = Boolean(updateInfo?.hasUpdate && updateInfo?.apkReady);
  const readyVersion = String(updateInfo?.downloadedVersion || updateInfo?.latest || '');
  const failedSources = ((updateInfo?.log || []) as any[]).filter(
    item => item && !item.ok && !String(item.message || '').includes(t('device.t175')),
  );
  const latestVer = updateInfo?.latest || t('device.t176');
  const isMobileOrMiui =
    deviceData?.flavor === 'mobile' ||
    /xiaomi|redmi|poco/i.test(`${deviceData?.manufacturer || ''} ${deviceData?.model || ''}`);
  const apkName =
    deviceData?.flavor === 'tv'
      ? `StudyOnTV-Android-TV-v${latestVer}.apk`
      : `StudyOnTV-Mobile-v${latestVer}.apk`;
  const adbScript = `adb connect ${deviceData?.ip || t('device.t177')}:5555\nadb install -r ${apkName}`;

  return (
    <SettingsCard title={t('device.t178')} icon={CloudDownload}>
      {localOnly ? (
        <SettingItem
          title={t('device.t179')}
          description={t('device.t180')}
        >
          <Badge variant="secondary">{t('device.t181')}</Badge>
        </SettingItem>
      ) : (
        <>
          <SettingItem
            title={updateInfo?.hasUpdate ? t('device.t182', { p1: updateInfo.latest }) : t('device.t166')}
            description={
              <span className="inline-flex flex-wrap items-center gap-2">
                <span>{t('device.t183')}{formatTime(startedAt)}</span>
                {apkReady && readyVersion && (
                  <Badge
                    variant="outline"
                    className="bg-emerald-50 text-emerald-700 dark:bg-emerald-400/10 dark:text-emerald-300"
                  >
                    <Check />{t('device.t184')}{readyVersion}
                  </Badge>
                )}
              </span>
            }
            wideControl={!!updateInfo?.hasUpdate}
          >
            <div className="flex flex-wrap items-center justify-end gap-2">
              {updateInfo?.hasUpdate && (
                <Button
                  disabled={installUpdate.isPending || installingNow}
                  onClick={() => installUpdate.mutate()}
                >
                  {installUpdate.isPending || installingNow ? (
                    <LoaderCircle className="animate-spin" />
                  ) : (
                    <Download />
                  )}
                  {installState === 'downloading'
                    ? t('device.t185', { p1: installProgress })
                    : installState === 'installing'
                      ? supportsSilentUpdate
                        ? t('device.t186')
                        : t('device.t187')
                      : installState === 'error'
                        ? t('device.t188')
                        : apkReady
                          ? t('common.t022')
                          : t('device.t189')}
                </Button>
              )}
              <Button
                variant="outline"
                disabled={check.isPending || polling || installingNow}
                onClick={() => check.mutate()}
              >
                <RefreshCw className={polling ? 'animate-spin' : ''} />
                {polling ? t('device.t190') : t('device.t191')}
              </Button>
            </div>
          </SettingItem>
          <SettingItem title={t('device.t192')}>
            <Switch
              aria-label={t('device.t192')}
              checked={!!updateInfo?.autoDownload}
              disabled={updateSettings.isPending || !updateInfo}
              onCheckedChange={autoDownload => updateSettings.mutate({ autoDownload })}
            />
          </SettingItem>
          {silentCapability && (
            <SettingItem title={t('device.t194')}>
              {supportsSilentUpdate ? (
                <Badge
                  variant="outline"
                  className="bg-emerald-50 text-emerald-700 dark:bg-emerald-400/10 dark:text-emerald-300"
                >
                  <Check />{t('device.t198')}</Badge>
              ) : (
                <Badge variant="secondary" className="text-muted-foreground">{t('device.t199')}</Badge>
              )}
            </SettingItem>
          )}
          {installState && installState !== 'idle' && (
            <div className="space-y-2 py-4">
              <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                <span
                  className={
                    installState === 'error'
                      ? 'font-medium text-destructive'
                      : installState === 'installing'
                        ? 'font-medium text-emerald-600 dark:text-emerald-400'
                        : 'font-medium text-foreground'
                  }
                >
                  {installMessage ||
                    (installState === 'downloading'
                      ? t('device.t200')
                      : installState === 'installing'
                        ? supportsSilentUpdate
                          ? t('device.t201')
                          : t('device.t202')
                        : t('device.t203'))}
                </span>
                {installState === 'downloading' && (
                  <span className="tabular-nums text-muted-foreground">{installProgress}%</span>
                )}
                {installState === 'error' && updateInfo?.hasUpdate && (
                  <Button
                    size="sm"
                    variant="outline"
                    className="h-7 px-2 text-xs"
                    disabled={installUpdate.isPending}
                    onClick={() => installUpdate.mutate()}
                  >{t('common.t023')}</Button>
                )}
              </div>
              {(installState === 'downloading' || installState === 'installing') && (
                <div className="h-2 w-full overflow-hidden rounded-full bg-muted">
                  <div
                    className="h-full rounded-full bg-primary transition-all duration-300"
                    style={{ width: `${installState === 'installing' ? 100 : installProgress}%` }}
                  />
                </div>
              )}
            </div>
          )}
          {updateInfo?.hasUpdate && (
            <SettingItem
              title={t('device.t204')}
              description={updateInfo.notes?.replace(/\[force\]/gi, '').trim()}
            >
              <span className="text-xs text-muted-foreground">{t('device.t205')}{apkReady ? t('device.t206') : t('device.t207')}{t('device.t208')}</span>
            </SettingItem>
          )}
          {updateInfo?.installError && (
            <SettingItem
              title={t('device.t209')}
              description={t('device.t210', { p1: updateInfo.installError })}
            >
              {null}
            </SettingItem>
          )}
          {failedSources.length > 0 && (
            <SettingItem
              title={t('device.t211')}
              description={
                <>
                  {failedSources.map(item => `${item.source}：${item.message}`).join('；')}{t('device.t212')}</>
              }
            >
              {null}
            </SettingItem>
          )}
          {(updateInfo?.hasUpdate || updateInfo?.installError) && (
            <>
              <SettingItem
                wideControl
                title={t('device.t213')}
                description={t('device.t214')}
              >
                <div className="flex w-full flex-wrap justify-end gap-2 sm:w-auto">
                  {updateInfo?.url && (
                    <Button variant="outline" asChild>
                      <a href={updateInfo.url} target="_blank" rel="noreferrer">{t('device.t215')}</a>
                    </Button>
                  )}
                  <Button variant="outline" onClick={() => copy(adbScript)}>
                    <Copy />{t('device.t216')}</Button>
                </div>
              </SettingItem>
              <div className="pb-4">
                <pre className="overflow-x-auto rounded-lg border border-border/70 bg-muted/40 p-3 text-xs leading-5">
                  {adbScript}
                </pre>
              </div>
            </>
          )}
        </>
      )}
    </SettingsCard>
  );
}
