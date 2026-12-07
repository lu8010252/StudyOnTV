import { t } from '@/i18n';
import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  ChevronRight,
  CircleAlert,
  CircleCheck,
  CircleHelp,
  Copy,
  RefreshCw,
  Settings,
  ShieldCheck,
} from 'lucide-react';
import { toast } from 'sonner';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { api } from './api';
import { getParentShell } from './DeviceMenu';
import { buildCheckGuide } from './components/device/keepalive-guides';
import { copyText } from './lib/clipboard';
import { Panel } from './RulesPage';
import {
  brandTip,
  debugStatus,
  debugText,
  keepAliveChecks,
  keepAliveSummary,
  type CheckLevel,
  type KeepAliveCheck,
} from './keepalive';

const VIA: Record<string, string> = {
  get boot() { return t('keepalive.t001'); },
  get accessibility() { return t('keepalive.t002'); },
  get job() { return t('keepalive.t003'); },
  get update() { return t('keepalive.t004'); },
  get app() { return t('keepalive.t005'); },
};
const LEVEL: Record<CheckLevel, { icon: any; label: string; className: string }> = {
  ok: { icon: CircleCheck, get label() { return t('device.t137'); }, className: 'text-green-600 dark:text-green-400' },
  warn: { icon: CircleAlert, get label() { return t('keepalive.t006'); }, className: 'text-amber-600 dark:text-amber-400' },
  unknown: { icon: CircleHelp, get label() { return t('keepalive.t007'); }, className: 'text-muted-foreground' },
};
const BANNER: Record<CheckLevel, string> = {
  ok: 'border-green-600/30 bg-green-600/10 text-green-700 dark:text-green-400',
  warn: 'border-amber-600/30 bg-amber-600/10 text-amber-700 dark:text-amber-400',
  unknown: 'border-border bg-secondary/50 text-muted-foreground',
};

function uptime(minutes: number) {
  if (!Number.isFinite(minutes) || minutes < 0) return t('keepalive.t008');
  const hours = Math.floor(minutes / 60);
  const rest = Math.round(minutes % 60);
  return hours ? t('keepalive.t009', { p1: hours, p2: rest }) : t('keepalive.t010', { p1: rest });
}

function selfCheckText(device: any) {
  const lines = [
    t('keepalive.t011'),
    t('keepalive.deviceLine', {
      p1: device.name || t('keepalive.t012'),
      p2: device.flavor === 'tv' ? t('common.t020') : t('common.t021'),
      p3: device.version,
    }),
  ];
  if (device.keepalive) {
    lines.push(
      t('keepalive.modelLine', {
        p1: [device.keepalive.manufacturer, device.keepalive.model].filter(Boolean).join(' ') || t('keepalive.t008'),
        p2: device.keepalive.android || t('keepalive.t008'),
      }),
    );
  }
  lines.push(t('keepalive.t013', { p1: keepAliveSummary(device).text }));
  for (const check of keepAliveChecks(device)) lines.push(`- ${check.title}：${check.detail}`);
  lines.push(debugText(device));
  if (device.monitor?.lastError) lines.push(t('keepalive.t014', { p1: device.monitor.lastError }));
  return lines.join('\n');
}

type InfoModal = 'debug' | 'autostart' | 'brand' | 'lastError' | null;

export default function KeepAlivePanel({ sessionId }: { sessionId: number }) {
  const device = useQuery({
    queryKey: ['device', sessionId],
    queryFn: () => api('/api/device'),
    refetchInterval: 5000,
  });
  const [activeCheck, setActiveCheck] = useState<KeepAliveCheck | null>(null);
  const [infoModal, setInfoModal] = useState<InfoModal>(null);

  const data = device.data;
  const checks = keepAliveChecks(data);
  const summary = keepAliveSummary(data);
  const debug = debugStatus(data);
  const shell = getParentShell();
  const hasAdbBridge = !!shell?.openAdbFix;
  const LevelIcon = LEVEL[summary.level].icon;
  const autostart = data?.autostart;

  const openSystemSettings = async () => {
    try {
      const result = await api('/api/system-settings', 'POST', {});
      if (result?.ok === false) toast.error(t('keepalive.t015'));
      else toast.success(t('keepalive.t016'));
    } catch (e: any) {
      toast.error(e.message || t('keepalive.t017'));
    }
  };

  const copy = async () => {
    if (!data) return;
    const result = await copyText(selfCheckText(data));
    if (result === 'ok') toast.success(t('keepalive.t018'));
    else toast.error(t('common.t013'));
  };

  const copyCmd = async (cmd: string) => {
    const result = await copyText(cmd);
    if (result === 'ok') toast.success(t('bank.t030'));
    else toast.error(t('common.t013'));
  };

  const activeGuide = activeCheck ? buildCheckGuide(activeCheck.id, data) : {};

  return (
    <Panel title={t('keepalive.t019')} icon={ShieldCheck} hint={device.isFetching ? t('keepalive.t021') : undefined}>
      <div className="py-3">
        {device.error && (
          <p role="alert" className="rounded-xl border border-destructive/30 bg-destructive/10 p-3 text-sm text-destructive">
            {t('keepalive.t022')}{(device.error as any).message || t('children.t006')}
          </p>
        )}
        {!data && device.isLoading && (
          <p className="py-3 text-sm text-muted-foreground">{t('keepalive.t023')}</p>
        )}
        {data && !data.keepalive && (
          <p className="rounded-xl border bg-secondary/40 p-3 text-sm text-muted-foreground">{t('keepalive.t024')}</p>
        )}

        {data?.keepalive && (
          <>
            <div role="status" className={`mb-2 flex items-center gap-2.5 rounded-xl border px-3.5 py-3 ${BANNER[summary.level]}`}>
              <LevelIcon className="size-4.5 shrink-0" />
              <div className="text-sm font-semibold">{summary.text}</div>
            </div>

            <div className="divide-y divide-border/60">
              {checks.map(check => {
                const style = LEVEL[check.level];
                const Icon = style.icon;
                return (
                  <button
                    key={check.id}
                    type="button"
                    onClick={() => setActiveCheck(check)}
                    className="flex w-full items-center justify-between gap-3 py-3.5 text-left transition-colors active:opacity-70"
                  >
                    <span className="min-w-0 truncate text-[14.5px] font-normal text-foreground">{check.title}</span>
                    <span className="flex shrink-0 items-center gap-1.5">
                      <span className={`inline-flex items-center gap-1 whitespace-nowrap text-sm ${style.className}`}>
                        <Icon className="size-4 shrink-0" />
                        {style.label}
                      </span>
                      <ChevronRight className="size-4 text-muted-foreground/60" />
                    </span>
                  </button>
                );
              })}

              <button
                type="button"
                onClick={() => setInfoModal('debug')}
                className="flex w-full items-center justify-between gap-3 py-3.5 text-left transition-colors active:opacity-70"
              >
                <span className="text-[14.5px] font-normal text-foreground">{t('keepalive.t028')}</span>
                <span className="flex shrink-0 items-center gap-1.5 text-sm text-muted-foreground">
                  <span>{debug.usb ? t('keepalive.t031') : t('device.t151')}</span>
                  <ChevronRight className="size-4 text-muted-foreground/60" />
                </span>
              </button>

              {autostart && (
                <button
                  type="button"
                  onClick={() => setInfoModal('autostart')}
                  className="flex w-full items-center justify-between gap-3 py-3.5 text-left transition-colors active:opacity-70"
                >
                  <span className="text-[14.5px] font-normal text-foreground">{t('keepalive.t033')}</span>
                  <span className="flex shrink-0 items-center gap-1.5 text-sm text-muted-foreground">
                    <span>{uptime(Number(autostart.uptimeMinutes))}</span>
                    <ChevronRight className="size-4 text-muted-foreground/60" />
                  </span>
                </button>
              )}

              <button
                type="button"
                onClick={() => setInfoModal('brand')}
                className="flex w-full items-center justify-between gap-3 py-3.5 text-left transition-colors active:opacity-70"
              >
                <span className="text-[14.5px] font-normal text-foreground">{t('keepalive.t043')}</span>
                <ChevronRight className="size-4 text-muted-foreground/60" />
              </button>

              {!!data.monitor?.lastError && (
                <button
                  type="button"
                  onClick={() => setInfoModal('lastError')}
                  className="flex w-full items-center justify-between gap-3 py-3.5 text-left transition-colors active:opacity-70"
                >
                  <span className="text-[14.5px] font-normal text-foreground">{t('device.t145')}</span>
                  <span className="flex shrink-0 items-center gap-1.5 text-xs text-muted-foreground">
                    <span>{t('keepalive.t045')}</span>
                    <ChevronRight className="size-4 text-muted-foreground/60" />
                  </span>
                </button>
              )}
            </div>

            <div className="flex flex-wrap gap-2 pt-4">
              <Button variant="outline" size="sm" onClick={() => device.refetch()} disabled={device.isFetching}>
                <RefreshCw className={device.isFetching ? 'animate-spin' : ''} />
                {device.isFetching ? t('keepalive.t046') : t('keepalive.t047')}
              </Button>
              <Button variant="ghost" size="sm" onClick={copy}>
                <Copy />
                {t('keepalive.t048')}
              </Button>
              <Button variant="ghost" size="sm" onClick={openSystemSettings}>
                <Settings />
                {t('keepalive.t049')}
              </Button>
            </div>
            <p className="mt-3 text-xs leading-5 text-muted-foreground">
              {t('keepalive.t050')}
              {[data.keepalive.manufacturer, data.keepalive.model].filter(Boolean).join(' ') || t('keepalive.t051')} · Android{' '}
              {data.keepalive.android || t('keepalive.t008')} {t('keepalive.t052')}
              {data.version}
            </p>
          </>
        )}
      </div>

      <Dialog open={!!activeCheck} onOpenChange={open => { if (!open) setActiveCheck(null); }}>
        <DialogContent className="sm:max-w-md">
          {activeCheck && (
            <>
              <DialogHeader>
                <DialogTitle>{activeCheck.title}</DialogTitle>
                <DialogDescription className="leading-6">{activeCheck.detail}</DialogDescription>
              </DialogHeader>

              {activeCheck.level !== 'ok' && (
                <div className="space-y-3 text-start">
                  {activeGuide.settingPath && (
                    <div className="space-y-1">
                      <div className="text-xs font-medium text-foreground">{t('keepalive.guideManualTitle')}</div>
                      <p className="text-xs leading-5 text-muted-foreground">{activeGuide.settingPath}</p>
                    </div>
                  )}
                  {activeGuide.adbCommand && (
                    <div className="space-y-1.5">
                      <div className="text-xs font-medium text-foreground">{t('keepalive.guideAdbTitle')}</div>
                      <pre className="overflow-x-auto rounded-lg bg-muted/60 p-3 font-mono text-xs leading-5 whitespace-pre-wrap break-all">
                        {activeGuide.adbCommand}
                      </pre>
                    </div>
                  )}
                </div>
              )}

              <DialogFooter className="gap-2 sm:justify-end">
                {activeCheck.level !== 'ok' && activeGuide.adbCommand && (
                  <Button variant="outline" onClick={() => copyCmd(activeGuide.adbCommand!)}>
                    <Copy />
                    {t('device.guardCopyCmd')}
                  </Button>
                )}
                {activeCheck.level !== 'ok' && hasAdbBridge && (
                  <Button
                    onClick={() => {
                      setActiveCheck(null);
                      shell?.openAdbFix?.();
                    }}
                  >
                    <ShieldCheck />
                    {t('nav.t029')}
                  </Button>
                )}
                {activeCheck.level !== 'ok' && !hasAdbBridge && activeCheck.id !== 'guard' && (
                  <Button
                    variant={activeGuide.adbCommand ? 'default' : 'outline'}
                    onClick={() => {
                      setActiveCheck(null);
                      void openSystemSettings();
                    }}
                  >
                    <Settings />
                    {t('keepalive.t049')}
                  </Button>
                )}
              </DialogFooter>
            </>
          )}
        </DialogContent>
      </Dialog>

      <Dialog open={!!infoModal} onOpenChange={open => { if (!open) setInfoModal(null); }}>
        <DialogContent className="sm:max-w-md">
          {infoModal === 'debug' && (
            <>
              <DialogHeader>
                <DialogTitle>{t('keepalive.t028')}</DialogTitle>
                <DialogDescription>{t('keepalive.t029')}</DialogDescription>
              </DialogHeader>
              <dl className="space-y-2.5 text-sm">
                <div className="flex justify-between gap-3">
                  <dt className="text-muted-foreground">{t('keepalive.t030')}</dt>
                  <dd>{debug.developer ? t('keepalive.t031') : t('device.t151')}</dd>
                </div>
                <div className="flex justify-between gap-3">
                  <dt className="text-muted-foreground">{t('keepalive.t032')}</dt>
                  <dd>{debug.usb ? t('keepalive.t031') : t('device.t151')}</dd>
                </div>
              </dl>
            </>
          )}
          {infoModal === 'autostart' && autostart && (
            <>
              <DialogHeader>
                <DialogTitle>{t('keepalive.t033')}</DialogTitle>
              </DialogHeader>
              <dl className="space-y-2.5 text-sm">
                <div className="flex justify-between gap-3">
                  <dt className="text-muted-foreground">{t('keepalive.t001')}</dt>
                  <dd>{!autostart.known ? t('device.t136') : autostart.bootBroadcast ? t('keepalive.t034') : t('keepalive.t035')}</dd>
                </div>
                <div className="flex justify-between gap-3">
                  <dt className="text-muted-foreground">{t('keepalive.t036')}</dt>
                  <dd>{autostart.via ? (VIA[autostart.via] || autostart.via) : t('keepalive.t037')}</dd>
                </div>
                <div className="flex justify-between gap-3">
                  <dt className="text-muted-foreground">{t('keepalive.t038')}</dt>
                  <dd>{Number(autostart.startedAfterSeconds) >= 0 ? t('keepalive.t039', { p1: Math.round(Number(autostart.startedAfterSeconds)) }) : t('keepalive.t037')}</dd>
                </div>
                <div className="flex justify-between gap-3">
                  <dt className="text-muted-foreground">{t('keepalive.t040')}</dt>
                  <dd>{uptime(Number(autostart.uptimeMinutes))}</dd>
                </div>
              </dl>
              {autostart.pending && (
                <p className="rounded-lg bg-amber-600/10 px-3 py-2 text-xs leading-5 text-amber-700 dark:text-amber-400">
                  {t('keepalive.t041')}
                </p>
              )}
              {!autostart.known && (
                <p className="text-xs leading-5 text-muted-foreground">{t('keepalive.t042')}</p>
              )}
            </>
          )}
          {infoModal === 'brand' && (
            <>
              <DialogHeader>
                <DialogTitle>{t('keepalive.t043')}</DialogTitle>
                <DialogDescription className="leading-6">{brandTip(data)}</DialogDescription>
              </DialogHeader>
              <p className="text-xs leading-5 text-muted-foreground">{t('keepalive.t044')}</p>
            </>
          )}
          {infoModal === 'lastError' && (
            <>
              <DialogHeader>
                <DialogTitle>{t('device.t145')}</DialogTitle>
                <DialogDescription className="break-all font-mono text-xs leading-5">
                  {data?.monitor?.lastError}
                </DialogDescription>
              </DialogHeader>
            </>
          )}
        </DialogContent>
      </Dialog>
    </Panel>
  );
}
