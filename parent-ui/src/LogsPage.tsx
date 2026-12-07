import { t } from '@/i18n';
import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Download, RefreshCw, Trash2 } from 'lucide-react';
import { toast } from 'sonner';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { SectionHeading } from '@/components/ui/section-heading';
import { Switch } from '@/components/ui/switch';
import { SettingItem, SettingsCard } from '@/components/device/DeviceSettingsFrame';
import { api, downloadLogs } from './api';
import { useViewPref } from './lib/view-prefs';

export default function LogsPage({ sessionId }: { sessionId: number }) {
  const client = useQueryClient();
  const [query, setQuery] = useViewPref<string>(
    'logs.query',
    '',
    (v): v is string => typeof v === 'string',
  );
  const [busy, setBusy] = useState(false);
  const logs = useQuery({
    queryKey: ['logs', sessionId],
    queryFn: () => api('/api/logs?limit=1200'),
  });
  const device = useQuery({
    queryKey: ['device', sessionId],
    queryFn: () => api('/api/device'),
  });
  const crash = useMutation({
    mutationFn: (patch: { consent?: boolean }) => api('/api/device/crash', 'PUT', patch),
    onSuccess: (result: any) => {
      client.setQueryData(['device', sessionId], (old: any) =>
        old ? { ...old, crashUpload: result.crashUpload } : old,
      );
      client.invalidateQueries({ queryKey: ['device', sessionId] });
    },
    onError: (error: any) => toast.error(error.message),
  });

  const lines: string[] = logs.data?.lines || [];
  const shown = query.trim()
    ? lines.filter(line => line.toLowerCase().includes(query.trim().toLowerCase()))
    : lines;
  const localOnly = !!device.data?.localOnly;

  async function clear() {
    if (!window.confirm(t('logs.t001'))) return;
    try {
      await api('/api/logs', 'DELETE');
      client.invalidateQueries({ queryKey: ['logs', sessionId] });
      toast.success(t('logs.t002'));
    } catch (error: any) {
      toast.error(error.message);
    }
  }

  async function exportLogs() {
    setBusy(true);
    try {
      await downloadLogs();
      toast.success(t('logs.t003'));
    } catch (error: any) {
      toast.error(error.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="space-y-4">
      <section className="space-y-2">
        <SectionHeading
          icon={RefreshCw}
          title={t('common.t025')}
          action={
            <Button size="sm" variant="outline" onClick={() => logs.refetch()} disabled={logs.isFetching}>
              <RefreshCw className={logs.isFetching ? 'animate-spin' : ''} />{t('grading.t029')}</Button>
          }
        />
        <Card className="gap-0 overflow-hidden py-0 shadow-xs">
          <CardContent className="px-4 sm:px-5">
            <div className="flex items-center gap-2 border-b border-border/60 py-3">
              <Input
                className="h-9 min-w-0 flex-1"
                aria-label={t('logs.t009')}
                placeholder={t('logs.t010')}
                value={query}
                onChange={event => setQuery(event.target.value)}
              />
              <Button size="sm" variant="outline" className="shrink-0" onClick={exportLogs} disabled={busy}>
                <Download />{t('logs.t008')}
              </Button>
              <Button size="sm" variant="ghost" className="shrink-0 text-destructive" onClick={clear}>
                <Trash2 />{t('common.t019')}
              </Button>
            </div>
            <pre className="my-4 max-h-[55svh] overflow-auto rounded-lg bg-muted/45 p-3 font-mono text-xs leading-5 whitespace-pre-wrap break-all">
              {logs.isLoading ? t('logs.t011') : shown.length ? shown.join('\n') : t('logs.t012')}
            </pre>
            <p className="pb-4 text-xs text-muted-foreground">
              {t('common.t017')} {lines.length} {t('logs.t013')}{query ? t('logs.t014', { p1: shown.length }) : ''}
            </p>
          </CardContent>
        </Card>
      </section>

      {!localOnly && device.data && (
        <SettingsCard>
          <SettingItem title={t('device.t104')}>
            <Switch
              aria-label={t('device.t104')}
              checked={!!device.data?.crashUpload?.consent}
              disabled={crash.isPending}
              onCheckedChange={value => crash.mutate({ consent: value })}
            />
          </SettingItem>
        </SettingsCard>
      )}
    </div>
  );
}
