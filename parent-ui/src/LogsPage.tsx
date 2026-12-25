import { t } from '@/i18n';
import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { LoaderCircle } from 'lucide-react';
import { toast } from 'sonner';
import { Button } from '@/components/ui/button';
import { InlineConfirm } from '@/components/ui/inline-confirm';
import { Input } from '@/components/ui/input';
import { api, downloadLogs } from './api';
import { useViewPref } from './lib/view-prefs';

/** 诊断日志：搜索、导出、清空。放在「数据与安全」页尾，展开后才请求。 */
export default function LogsPage({ sessionId }: { sessionId: number }) {
  const client = useQueryClient();
  const [query, setQuery] = useViewPref<string>('logs.query', '', (v): v is string => typeof v === 'string');
  const [busy, setBusy] = useState(false);
  const logs = useQuery({ queryKey: ['logs', sessionId], queryFn: () => api('/api/logs?limit=1200') });
  const clear = useMutation({
    mutationFn: () => api('/api/logs', 'DELETE'),
    onSuccess: () => {
      client.invalidateQueries({ queryKey: ['logs', sessionId] });
      toast.success(t('logs.t002'));
    },
    onError: (error: any) => toast.error(error.message),
  });

  const lines: string[] = logs.data?.lines || [];
  const keyword = query.trim().toLowerCase();
  const shown = keyword ? lines.filter(line => line.toLowerCase().includes(keyword)) : lines;

  async function exportLogs() {
    setBusy(true);
    try {
      const outcome = await downloadLogs();
      if (outcome !== 'canceled' && outcome !== 'shared') {
        toast.success(t('logs.t003'));
      }
    } catch (error: any) {
      toast.error(error.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-2">
        <Input className="min-w-[140px] flex-1" aria-label={t('logs.t009')} placeholder={t('logs.t010')} value={query} onChange={event => setQuery(event.target.value)} />
        <Button size="sm" variant="outline" onClick={() => logs.refetch()} disabled={logs.isFetching}>
          {logs.isFetching && <LoaderCircle className="animate-spin" />}
          {t('grading.t029')}
        </Button>
        <Button size="sm" variant="outline" onClick={exportLogs} disabled={busy}>
          {t('logs.t008')}
        </Button>
        <InlineConfirm
          confirmLabel={t('extra.t009')}
          pending={clear.isPending}
          disabled={clear.isPending}
          onConfirm={() => clear.mutate()}
          trigger={open => (
            <Button size="sm" variant="ghost" className="text-destructive" disabled={clear.isPending} onClick={open}>
              {t('common.t019')}
            </Button>
          )}
        />
      </div>
      <pre className="max-h-[55svh] overflow-auto rounded-lg bg-muted/45 p-3 font-mono text-xs leading-5 whitespace-pre-wrap break-all">
        {logs.isLoading ? t('logs.t011') : shown.length ? shown.join('\n') : t('logs.t012')}
      </pre>
      <p className="text-xs text-muted-foreground">
        {t('common.t017')} {lines.length} {t('logs.t013')}{query ? t('logs.t014', { p1: shown.length }) : ''}
      </p>
    </div>
  );
}
