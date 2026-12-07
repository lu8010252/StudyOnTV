import { t } from '@/i18n';
import { useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { ArchiveRestore, Download, LoaderCircle, Upload } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { readFileText } from '@/document-import';
import { browserFileDropAvailable, singleFileDrop } from '@/file-drop';
import { download } from '@/components/bank/shared';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { SettingItem, SettingsCard } from './DeviceSettingsFrame';

export default function DeviceBackupSection() {
  const client = useQueryClient();
  const [exportingBackup, setExportingBackup] = useState(false);
  const [readingBackup, setReadingBackup] = useState(false);
  const backupFileRef = useRef<HTMLInputElement>(null);
  const [pendingBackup, setPendingBackup] = useState<{ fileName: string; data: any } | null>(null);
  const [restoreMode, setRestoreMode] = useState<'replace' | 'merge'>('replace');

  async function handleExportBackup() {
    if (exportingBackup) return;
    setExportingBackup(true);
    try {
      const data = await api('/api/backup?includeQuestions=1', 'GET', undefined, 60000);
      const now = new Date();
      const ymd = `${now.getFullYear()}${String(now.getMonth() + 1).padStart(2, '0')}${String(now.getDate()).padStart(2, '0')}`;
      download(data, `studyontv-backup-${ymd}.json`);
      toast.success(t('device.t001'));
    } catch (error: any) {
      toast.error(error?.message || t('device.t002'));
    } finally {
      setExportingBackup(false);
    }
  }

  async function readBackupFile(file: File) {
    if (backupBusy) return;
    setReadingBackup(true);
    try {
      const text = (await readFileText(file)).replace(/^\uFEFF/, '').trim();
      const parsed = JSON.parse(text);
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        throw new Error(t('device.t003'));
      }
      setRestoreMode('replace');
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

  return (
    <>
      <SettingsCard title={t('device.t008')}>
        <SettingItem title={t('device.t009')}>
          <Button size="sm" variant="outline" disabled={exportingBackup} onClick={handleExportBackup}>
            {exportingBackup ? <LoaderCircle className="animate-spin" /> : <Download />}
            {exportingBackup ? t('device.t010') : t('device.t009')}
          </Button>
        </SettingItem>
        <SettingItem title={t('device.t011')}>
          <div
            className="flex items-center justify-end gap-2 rounded-md data-[file-drag]:bg-accent"
            {...(canDrop ? singleFileDrop(readBackupFile, backupBusy) : {})}
          >
            <input
              ref={backupFileRef}
              type="file"
              accept=".json,application/json,text/plain"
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
              onClick={() => backupFileRef.current?.click()}
            >
              {readingBackup ? <LoaderCircle className="animate-spin" /> : <Upload />}
              {readingBackup ? t('device.t013') : t('device.t014')}
            </Button>
          </div>
        </SettingItem>
      </SettingsCard>

      <Dialog
        open={!!pendingBackup}
        onOpenChange={open => {
          if (!open && !restoreBackup.isPending) setPendingBackup(null);
        }}
      >
        <DialogContent className="sm:max-w-md">
          <DialogHeader>
            <DialogTitle className="flex items-center gap-2">
              <ArchiveRestore className="size-4 text-primary" />{t('device.t015')}</DialogTitle>
            <DialogDescription>{t('device.t016')} <span className="font-mono text-foreground">{pendingBackup?.fileName}</span>{t('device.t017')}</DialogDescription>
          </DialogHeader>
          <div className="space-y-2.5 py-2">
            <button
              type="button"
              onClick={() => setRestoreMode('replace')}
              className={`flex w-full flex-col items-start gap-1 rounded-lg border p-3 text-left transition-colors ${
                restoreMode === 'replace'
                  ? 'border-primary bg-primary/5 ring-1 ring-primary/30'
                  : 'border-border/70 hover:bg-muted/40'
              }`}
            >
              <span className="text-sm font-medium">{t('device.t018')}</span>
              <span className="text-xs text-muted-foreground">{t('device.t019')}</span>
            </button>
            <button
              type="button"
              onClick={() => setRestoreMode('merge')}
              className={`flex w-full flex-col items-start gap-1 rounded-lg border p-3 text-left transition-colors ${
                restoreMode === 'merge'
                  ? 'border-primary bg-primary/5 ring-1 ring-primary/30'
                  : 'border-border/70 hover:bg-muted/40'
              }`}
            >
              <span className="text-sm font-medium">{t('device.t020')}</span>
              <span className="text-xs text-muted-foreground">{t('device.t021')}</span>
            </button>
          </div>
          <DialogFooter>
            <Button variant="outline" disabled={restoreBackup.isPending} onClick={() => setPendingBackup(null)}>{t('common.t001')}</Button>
            <Button
              disabled={restoreBackup.isPending || !pendingBackup}
              onClick={() =>
                pendingBackup && restoreBackup.mutate({ data: pendingBackup.data, mode: restoreMode })
              }
            >
              {restoreBackup.isPending ? <LoaderCircle className="animate-spin" /> : null}
              {restoreBackup.isPending ? t('device.t022') : t('device.t023')}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </>
  );
}
