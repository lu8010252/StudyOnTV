import { t } from '@/i18n';
import { useState } from 'react';
import { LoaderCircle } from 'lucide-react';
import { toast } from 'sonner';
import { copyText } from '@/lib/clipboard';
import { Button } from '@/components/ui/button';
import { debugText, keepAliveChecks, keepAliveSummary } from '@/keepalive';
import DeviceCheckRow, { openSystemSettings } from './DeviceCheckRow';
import { ListRow, ListFold } from '@/components/ui/list';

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

/** 后台保活自检：全部正常时只占一行，有异常才默认展开并只列异常项。 */
export default function DeviceHealthFold({
  device,
  refreshing,
  onRefresh,
}: {
  device: any;
  refreshing: boolean;
  onRefresh: () => void;
}) {
  const [showAll, setShowAll] = useState(false);
  if (!device) return null;
  if (!device.keepalive) return <ListRow title={t('v4.deviceHealthTitle')} hint={t('keepalive.t024')} />;

  const checks = keepAliveChecks(device);
  const problems = checks.filter(check => check.level === 'warn').length;
  const pending = checks.filter(check => check.level === 'unknown').length;
  const level = problems > 0 ? 'warn' : pending > 0 ? 'unknown' : 'ok';
  const value =
    level === 'ok' ? (
      <span className="text-status-success">{t('v4.deviceHealthOk')}</span>
    ) : level === 'warn' ? (
      <span className="text-status-warning">{t('v4.deviceHealthWarn', { p1: problems })}</span>
    ) : (
      <span className="text-muted-foreground">{t('v4.deviceHealthPending', { p1: pending })}</span>
    );
  const attention = checks.filter(check => check.level !== 'ok');
  const listed = showAll || level === 'ok' ? checks : attention;

  const copyReport = async () => {
    const result = await copyText(selfCheckText(device));
    if (result === 'ok') toast.success(t('keepalive.t018'));
    else toast.error(t('common.t013'));
  };

  return (
    <ListFold id="setting-keepalive" title={t('v4.deviceHealthTitle')} value={value} defaultOpen={level === 'warn'} padded={false}>
      {listed.map(check => (
        <DeviceCheckRow key={check.id} check={check} device={device} />
      ))}
      {level !== 'ok' && attention.length < checks.length && (
        <div className="py-2">
          <Button type="button" variant="ghost" size="sm" onClick={() => setShowAll(value => !value)}>
            {showAll ? t('v4.deviceHealthOnlyIssues') : t('v4.deviceHealthAll')}
          </Button>
        </div>
      )}
      {!!device.monitor?.lastError && (
        <ListRow title={t('device.t145')} hint={<span className="break-all font-mono">{device.monitor.lastError}</span>} />
      )}
      <div className="flex flex-wrap items-center gap-2 py-3">
        <Button variant="outline" size="sm" onClick={onRefresh} disabled={refreshing}>
          {refreshing && <LoaderCircle className="animate-spin" />}
          {refreshing ? t('keepalive.t046') : t('keepalive.t047')}
        </Button>
        <Button variant="ghost" size="sm" onClick={copyReport}>
          {t('keepalive.t048')}
        </Button>
        <Button variant="ghost" size="sm" onClick={() => void openSystemSettings()}>
          {t('keepalive.t049')}
        </Button>
      </div>
      <p className="py-3 text-xs leading-5 text-muted-foreground">
        {t('keepalive.t050')}
        {[device.keepalive.manufacturer, device.keepalive.model].filter(Boolean).join(' ') || t('keepalive.t051')} · Android{' '}
        {device.keepalive.android || t('keepalive.t008')} {t('keepalive.t052')}
        {device.version}
      </p>
    </ListFold>
  );
}
