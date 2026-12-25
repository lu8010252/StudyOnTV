import { t } from '@/i18n';
import { useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { LoaderCircle } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { readFileText } from '@/document-import';
import { browserFileDropAvailable, singleFileDrop } from '@/file-drop';
import { download } from '@/components/bank/shared';
import { Button } from '@/components/ui/button';
import { ListGroup, ListRow } from '@/components/ui/list';

export default function DeviceBackupSection() {
  const client = useQueryClient();
  const [exportingBackup, setExportingBackup] = useState(false);
  const [readingBackup, setReadingBackup] = useState(false);
  const backupFileRef = useRef<HTMLInputElement>(null);
  const [pendingBackup, setPendingBackup] = useState<{ fileName: string; data: any } | null>(null);

  async function handleExportBackup() {
    if (exportingBackup) return;
    setExportingBackup(true);
    try {
      const data = await api('/api/backup?includeQuestions=1', 'GET', undefined, 60000);
      const now = new Date();
      const ymd = `${now.getFullYear()}${String(now.getMonth() + 1).padStart(2, '0')}${String(now.getDate()).padStart(2, '0')}`;
      const outcome = await download(data, `studyontv-backup-${ymd}.json`);
      if (outcome !== 'canceled') toast.success(t('device.t001'));
    } catch (error: any) {
      toast.error(error?.message || t('device.t002'));
    } finally {
      setExportingBackup(false);
    }
  }

  async function readBackupFile(file: File) {
    if (backupBusy) return;
    if (file.size > 50 * 1024 * 1024) {
      toast.error(t('device.t004', { p1: t('device.t003') }));
      return;
    }
    setReadingBackup(true);
    try {
      const text = (await readFileText(file)).replace(/^\uFEFF/, '').trim();
      const parsed = JSON.parse(text);
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        throw new Error(t('device.t003'));
      }
      setPendingBackup({ fileName: file.name, data: parsed });
    } catch (error: any) {
      toast.error(error?.message ? t('device.t004', { p1: error.message }) : t('device.t005'));
    } finally {
      setReadingBackup(false);
    }
  }

  const restoreBackup = useMutation({
    mutationFn: ({ data, mode }: { data: any; mode: 'replace' | 'merge' }) =>
      api(`/api/backup/restore?mode=${mode}`, 'POST', { backup: data, mode }, 60000),
    onSuccess: (res: any) => {
      const summary = res?.summary || res || {};
      const backupObj = pendingBackup?.data?.backup || pendingBackup?.data || {};
      const kidsCount =
        summary.children ??
        summary.childrenRestored ??
        summary.childCount ??
        (Array.isArray(backupObj.children) ? backupObj.children.length : 1);
      const qCount =
        summary.questions ??
        summary.questionsRestored ??
        summary.added ??
        summary.questionCount ??
        (Array.isArray(backupObj.questions)
          ? backupObj.questions.length
          : Array.isArray(backupObj.items)
            ? backupObj.items.length
            : 0);
      setPendingBackup(null);
      client.invalidateQueries();
      toast.success(
        res?.message || t('device.t006', { p1: kidsCount, p2: qCount }),
      );
    },
    onError: (error: any) => toast.error(error?.message || t('device.t007')),
  });
  const backupBusy = readingBackup || !!pendingBackup || restoreBackup.isPending;
  const canDrop = browserFileDropAvailable();
  const activeMode = restoreBackup.isPending ? restoreBackup.variables?.mode : undefined;

  return (
    <ListGroup id="setting-backup" title={t('device.t008')}>
      <ListRow title={t('device.t009')}>
        <Button size="sm" variant="outline" disabled={exportingBackup} onClick={handleExportBackup}>
          {exportingBackup ? <LoaderCircle className="animate-spin" /> : null}
          {exportingBackup ? t('device.t010') : t('device.t009')}
        </Button>
      </ListRow>
      <ListRow title={t('device.t011')}>
        <div
          className="flex items-center justify-end gap-2 rounded-md data-[file-drag]:bg-accent"
          {...(canDrop ? singleFileDrop(readBackupFile, backupBusy) : {})}
        >
          {/* 不写 accept 过滤，避免微信/国产 ROM 把 .json 标成 application/octet-stream 导致备份文件发灰选不动 */}
          <input
            ref={backupFileRef}
            type="file"
            tabIndex={-1}
            className="sr-only"
            onChange={event => {
              const file = event.currentTarget.files?.[0];
              event.currentTarget.value = '';
              if (file) void readBackupFile(file);
            }}
          />
          {canDrop && <span className="hidden text-xs text-muted-foreground can-hover:inline">{t('device.t012')}</span>}
          <Button
            size="sm"
            variant="outline"
            disabled={backupBusy}
            onClick={() => {
              if (backupFileRef.current) {
                backupFileRef.current.value = '';
                backupFileRef.current.click();
              }
            }}
          >
            {readingBackup ? <LoaderCircle className="animate-spin" /> : null}
            {readingBackup ? t('device.t013') : t('device.t014')}
          </Button>
        </div>
      </ListRow>
      {pendingBackup && (
        <div role="alert" className="space-y-2.5 py-3.5">
          <div className="flex items-center gap-2 text-xs text-muted-foreground">
            <span className="min-w-0 truncate font-mono text-foreground">{pendingBackup.fileName}</span>
          </div>
          <div className="flex flex-wrap items-center justify-end gap-2">
            <Button type="button" size="sm" variant="ghost" disabled={restoreBackup.isPending} onClick={() => setPendingBackup(null)}>
              {t('common.t001')}
            </Button>
            <Button type="button" size="sm" variant="outline" disabled={restoreBackup.isPending} onClick={() => restoreBackup.mutate({ data: pendingBackup.data, mode: 'merge' })}>
              {activeMode === 'merge' ? <LoaderCircle className="animate-spin" /> : null}
              {activeMode === 'merge' ? t('device.t022') : t('device.t020')}
            </Button>
            <Button type="button" size="sm" variant="destructive" disabled={restoreBackup.isPending} onClick={() => restoreBackup.mutate({ data: pendingBackup.data, mode: 'replace' })}>
              {activeMode === 'replace' ? <LoaderCircle className="animate-spin" /> : null}
              {activeMode === 'replace' ? t('device.t022') : t('device.t018')}
            </Button>
          </div>
        </div>
      )}
    </ListGroup>
  );
}