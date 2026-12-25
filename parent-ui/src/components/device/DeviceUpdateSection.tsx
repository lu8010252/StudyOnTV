import { t } from '@/i18n';
import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Check, LoaderCircle } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Switch } from '@/components/ui/switch';
import RuntimeUpdateItem, { notifyUnifiedCheckResult, type RuntimeInfo } from './RuntimeUpdateItem';
import { ListRow } from '@/components/ui/list';

const formatTime = (value: number) => (value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '');

type UpdateInfo = {
  hasUpdate?: boolean;
  latest?: string;
  notes?: string;
  checking?: boolean;
  checkedAt?: number;
  logAt?: number;
  log?: any[];
  installError?: string;
  installState?: 'idle' | 'downloading' | 'installing' | 'error';
  installProgress?: number;
  installMessage?: string;
  deviceUpdatePrompt?: boolean;
  apkReady?: boolean;
  downloadedVersion?: string;
  silentCapability?: 'device_owner' | 'self_update' | 'confirm';
  runtime?: RuntimeInfo;
};

/** 版本与更新：一行版本号加检查更新；进度、报错与提醒开关只在需要时出现。作为行集合嵌入「更新与关于」分组。 */
export default function DeviceUpdateSection({ sessionId, deviceData, onSaveState }: {
  sessionId: number;
  deviceData: any;
  onSaveState?: (saving: boolean) => void;
}) {
  const client = useQueryClient();
  const [polling, setPolling] = useState(false);
  const pollTimer = useRef<number | null>(null);
  useEffect(() => () => { if (pollTimer.current !== null) window.clearTimeout(pollTimer.current); }, []);

  const localOnly = !!deviceData?.localOnly;
  const update = useQuery({
    queryKey: ['update', sessionId],
    queryFn: () => api('/api/update'),
    enabled: !!deviceData && !localOnly,
    refetchInterval: query => {
      const data = query.state.data as any;
      if (data?.installState === 'downloading' || data?.installState === 'installing' || data?.runtime?.updating || data?.runtime?.checking) return 1500;
      return polling ? 2000 : false;
    },
  });

  useEffect(() => {
    if (polling && update.data && !update.data.checking && !update.data.runtime?.checking) {
      setPolling(false);
      notifyUnifiedCheckResult(update.data);
    }
  }, [polling, update.data?.checking, update.data?.hasUpdate, update.data?.runtime?.checking, update.data?.runtime?.hasUpdate]);

  const check = useMutation({
    mutationFn: () => api('/api/update/check', 'POST', {}),
    onSuccess: result => {
      client.setQueryData(['update', sessionId], result);
      setPolling(true);
      toast.message(t('device.t167'));
      if (pollTimer.current !== null) window.clearTimeout(pollTimer.current);
      pollTimer.current = window.setTimeout(() => { pollTimer.current = null; setPolling(false); }, 70000);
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
      if (result?.installState === 'installing' || update.data?.apkReady) toast.message(silent ? t('device.t168') : t('device.t169'));
      else toast.message(t('device.t170'));
    },
    onError: (error: any) => toast.error(error?.message || t('device.t171')),
  });

  const cancelInstall = useMutation({
    mutationFn: () => api('/api/update/cancel', 'POST', {}),
    onSuccess: (result: any) => {
      client.setQueryData(['update', sessionId], result);
      client.invalidateQueries({ queryKey: ['update', sessionId] });
      toast.message(t('device.cancelInstallDone'));
    },
    onError: (error: any) => toast.error(error?.message || t('device.t171')),
  });

  const promptSetting = useMutation({
    mutationFn: (deviceUpdatePrompt: boolean) => api('/api/update', 'PUT', { deviceUpdatePrompt }),
    onSuccess: (result: any, deviceUpdatePrompt) => {
      client.setQueryData(['update', sessionId], (old: any) =>
        result && typeof result === 'object' ? { ...old, ...result } : old ? { ...old, deviceUpdatePrompt } : result,
      );
      client.invalidateQueries({ queryKey: ['update', sessionId] });
    },
    onError: (error: any) => toast.error(error?.message || t('device.t174')),
  });
  useEffect(() => onSaveState?.(promptSetting.isPending), [promptSetting.isPending]);

  const info = update.data as UpdateInfo | undefined;
  const checkedAt = Math.max(info?.logAt || info?.checkedAt || 0, info?.runtime?.checkedAt || 0);
  const checkingNow = Boolean(polling || info?.checking || info?.runtime?.checking);
  const installState = info?.installState;
  const progress = Math.min(100, Math.max(0, Math.round(Number(info?.installProgress) || 0)));
  const installingNow = installState === 'downloading' || installState === 'installing';
  const silent = info?.silentCapability === 'device_owner' || info?.silentCapability === 'self_update';
  const apkReady = Boolean(info?.hasUpdate && info?.apkReady);
  const readyVersion = String(info?.downloadedVersion || info?.latest || '');
  const runtimeLogs = Array.isArray(info?.runtime?.log) ? (info!.runtime!.log as any[]) : [];
  const failedRuntimeLogs = runtimeLogs.length > 0 && runtimeLogs.every(item => item && !item.ok) ? runtimeLogs : [];
  const failedSources = [...((info?.log || []) as any[]), ...failedRuntimeLogs].filter(
    item => item && !item.ok && !String(item.message || '').includes(t('device.t175')),
  );
  const notes = info?.hasUpdate ? String(info.notes || '').replace(/\[force\]/gi, '').trim() : '';
  const runtime = info?.runtime || (deviceData?.runtimeVersion ? { version: deviceData.runtimeVersion, code: deviceData.runtimeCode, source: deviceData.runtimeSource } : undefined);

  const installLabel =
    installState === 'downloading'
      ? t('device.t185', { p1: progress })
      : installState === 'installing'
        ? silent ? t('device.t186') : t('device.t187')
        : installState === 'error'
          ? t('device.t188')
          : apkReady ? t('common.t022') : t('device.t189');

  return (
    <>
      <ListRow
        id="setting-update"
        title={t('v4.aboutVersion')}
        hint={!localOnly && checkedAt ? `${t('device.t183')}${formatTime(checkedAt)}` : undefined}
      >
        <span className="text-sm tabular-nums text-muted-foreground">v{deviceData?.version || '-'}</span>
        {!localOnly && (
          <Button variant="outline" size="sm" disabled={check.isPending || checkingNow || installingNow || !!info?.runtime?.updating} onClick={() => check.mutate()}>
            {checkingNow && <LoaderCircle className="animate-spin" />}
            {checkingNow ? t('device.t190') : t('device.t191')}
          </Button>
        )}
      </ListRow>

      {!localOnly && info?.hasUpdate && info.latest && (
        <ListRow
          title={t('device.t182', { p1: info.latest })}
          hint={apkReady && readyVersion ? <Badge variant="outline"><Check />{t('device.t184')}{readyVersion}</Badge> : undefined}
        >
          <Button disabled={installUpdate.isPending || installingNow} onClick={() => installUpdate.mutate()}>
            {installUpdate.isPending || installingNow ? <LoaderCircle className="animate-spin" /> : null}
            {installLabel}
          </Button>
        </ListRow>
      )}

      <RuntimeUpdateItem sessionId={sessionId} runtime={runtime} />

      {!localOnly && installState && installState !== 'idle' && (
        <div className="space-y-2 py-3.5">
          <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
            <span className={installState === 'error' ? 'font-medium text-destructive' : installState === 'installing' ? 'font-medium text-status-success' : 'font-medium text-foreground'}>
              {info?.installMessage || (installState === 'downloading' ? t('device.t200') : installState === 'installing' ? (silent ? t('device.t201') : t('device.t202')) : t('device.t203'))}
            </span>
            {installState === 'downloading' && <span className="tabular-nums text-muted-foreground">{progress}%</span>}
            {installState === 'installing' && (
              <Button size="sm" variant="ghost" disabled={cancelInstall.isPending} onClick={() => cancelInstall.mutate()}>{t('device.cancelInstall')}</Button>
            )}
            {installState === 'error' && info?.hasUpdate && (
              <Button size="sm" variant="outline" disabled={installUpdate.isPending} onClick={() => installUpdate.mutate()}>{t('common.t023')}</Button>
            )}
          </div>
          {installingNow && (
            <div className="h-2 w-full overflow-hidden rounded-full bg-muted">
              <div className="h-full rounded-full bg-primary transition-all duration-300" style={{ width: `${installState === 'installing' ? 100 : progress}%` }} />
            </div>
          )}
        </div>
      )}
      {!localOnly && notes && <ListRow title={t('device.t204')} hint={<span className="whitespace-pre-line">{notes}</span>} />}
      {!localOnly && info?.installError && <ListRow title={t('device.t209')} hint={t('device.t210', { p1: info.installError })} />}
      {!localOnly && failedSources.length > 0 && (
        <ListRow title={t('device.t211')} hint={failedSources.map(item => `${item.source}：${item.message}`).join('；')} />
      )}

      {!localOnly && (
        <ListRow title={t('device.deviceUpdatePrompt')}>
          <Switch
            aria-label={t('device.deviceUpdatePrompt')}
            checked={info?.deviceUpdatePrompt !== false}
            disabled={promptSetting.isPending || !info}
            onCheckedChange={value => promptSetting.mutate(value)}
          />
        </ListRow>
      )}
    </>
  );
}
