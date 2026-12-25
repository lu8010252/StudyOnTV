import { t } from '@/i18n';
import { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { api } from '@/api';
import {
  DICTATION_MAX_ITEMS,
  parseDictationItems,
  type DictationLanguage,
  type DictationStatus,
} from '@/lib/dictation';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';

const REPEATS = [1, 2, 3] as const;
const INTERVALS = [5, 8, 12, 15, 0] as const;
const LANGUAGES: readonly DictationLanguage[] = ['auto', 'zh-CN', 'en-US'];

type Props = {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  sessionId: number;
};

export default function DictationDialog({ open, onOpenChange, sessionId }: Props) {
  const client = useQueryClient();
  const [rawText, setRawText] = useState('');
  const [repeatCount, setRepeatCount] = useState<number>(2);
  const [intervalSeconds, setIntervalSeconds] = useState<number>(8);
  const [language, setLanguage] = useState<DictationLanguage>('auto');
  const [seeded, setSeeded] = useState(false);

  const statusQuery = useQuery<DictationStatus>({
    queryKey: ['dictation', sessionId],
    queryFn: () => api('/api/runtime-ext/parent/dictation'),
    enabled: open,
    refetchInterval: open ? 1200 : false,
    retry: false,
  });

  const status = statusQuery.data;
  const phase = status?.state || 'idle';

  useEffect(() => {
    if (!open) {
      setSeeded(false);
      return;
    }
    if (seeded || !status) return;
    if (status.lastItems?.length) setRawText(status.lastItems.join('\n'));
    if (status.lastRepeatCount >= 1 && status.lastRepeatCount <= 3) setRepeatCount(status.lastRepeatCount);
    if (typeof status.lastIntervalSeconds === 'number') setIntervalSeconds(status.lastIntervalSeconds);
    if (status.lastLanguage === 'zh-CN' || status.lastLanguage === 'en-US' || status.lastLanguage === 'auto') {
      setLanguage(status.lastLanguage);
    }
    setSeeded(true);
  }, [open, seeded, status]);

  const parsedItems = useMemo(() => parseDictationItems(rawText), [rawText]);

  const syncCache = (next: DictationStatus) => {
    client.setQueryData(['dictation', sessionId], next);
  };

  const start = useMutation({
    mutationFn: () =>
      api('/api/runtime-ext/parent/dictation/start', 'POST', {
        items: parsedItems,
        repeatCount,
        intervalSeconds,
        language,
      }),
    onSuccess: (next: DictationStatus) => {
      syncCache(next);
      toast.success(t('dictation.startedToast'));
    },
    onError: (error: any) => toast.error(error?.message || String(error)),
  });

  const control = useMutation({
    mutationFn: (action: 'pause' | 'resume' | 'prev' | 'next' | 'repeat' | 'finish' | 'close') =>
      api('/api/runtime-ext/parent/dictation/control', 'POST', { action }),
    onSuccess: (next: DictationStatus, action) => {
      syncCache(next);
      if (action === 'close') {
        toast.success(t('dictation.closedToast'));
      } else if (action === 'finish') {
        toast.success(t('dictation.answersShownToast'));
      }
    },
    onError: (error: any) => toast.error(error?.message || String(error)),
  });

  const busy = start.isPending || control.isPending;
  const canStart = parsedItems.length > 0 && parsedItems.length <= DICTATION_MAX_ITEMS && !busy;

  const langLabel = (code: DictationLanguage) =>
    code === 'zh-CN'
      ? t('dictation.langZh')
      : code === 'en-US'
        ? t('dictation.langEn')
        : t('dictation.langAuto');

  const phaseBadge =
    phase === 'paused'
      ? t('dictation.statusPaused')
      : status?.waitingManual
        ? t('dictation.statusWaiting')
        : t('dictation.statusPlaying');

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-md">
        <DialogHeader>
          <DialogTitle className="flex items-center justify-between gap-2 pr-6">
            <span>{t('dictation.dialogTitle')}</span>
            {phase !== 'idle' && (
              <Badge variant={phase === 'answers' ? 'secondary' : 'default'} className="tabular-nums">
                {phase === 'answers' ? t('dictation.statusAnswers') : phaseBadge}
              </Badge>
            )}
          </DialogTitle>
        </DialogHeader>

        {phase === 'idle' && (
          <>
            <div className="space-y-4">
              <div className="space-y-2">
                <div className="flex items-center justify-between gap-2">
                  <Label htmlFor="dictation-items">{t('dictation.inputLabel')}</Label>
                  <div className="flex items-center gap-2 text-xs text-muted-foreground tabular-nums">
                    <span>{t('dictation.itemCount', { p1: parsedItems.length })}</span>
                    {rawText.trim().length > 0 && (
                      <button
                        type="button"
                        className="text-primary hover:underline"
                        onClick={() => setRawText('')}
                      >
                        {t('common.t019')}
                      </button>
                    )}
                  </div>
                </div>
                <Textarea
                  id="dictation-items"
                  rows={5}
                  className="max-h-48 min-h-28 resize-y text-base sm:text-sm"
                  value={rawText}
                  onChange={event => setRawText(event.target.value)}
                  placeholder={t('dictation.inputPlaceholder')}
                />
              </div>

              <div className="space-y-2">
                <Label>{t('dictation.repeatLabel')}</Label>
                <div className="grid grid-cols-3 gap-2">
                  {REPEATS.map(n => (
                    <Button
                      key={n}
                      type="button"
                      size="sm"
                      variant={repeatCount === n ? 'selected' : 'outline'}
                      className="tabular-nums"
                      onClick={() => setRepeatCount(n)}
                    >
                      {t('dictation.timesUnit', { p1: n })}
                    </Button>
                  ))}
                </div>
              </div>

              <div className="space-y-2">
                <Label>{t('dictation.intervalLabel')}</Label>
                <div className="grid grid-cols-5 gap-1.5">
                  {INTERVALS.map(sec => (
                    <Button
                      key={sec}
                      type="button"
                      size="sm"
                      variant={intervalSeconds === sec ? 'selected' : 'outline'}
                      className="px-1.5 tabular-nums"
                      onClick={() => setIntervalSeconds(sec)}
                    >
                      {sec === 0 ? t('dictation.intervalManual') : t('reminder.secondsUnit', { p1: sec })}
                    </Button>
                  ))}
                </div>
              </div>

              <div className="space-y-2">
                <Label>{t('dictation.langLabel')}</Label>
                <div className="grid grid-cols-3 gap-2">
                  {LANGUAGES.map(code => (
                    <Button
                      key={code}
                      type="button"
                      size="sm"
                      variant={language === code ? 'selected' : 'outline'}
                      onClick={() => setLanguage(code)}
                    >
                      {langLabel(code)}
                    </Button>
                  ))}
                </div>
              </div>
            </div>

            <DialogFooter>
              <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
                {t('common.t001')}
              </Button>
              <Button type="button" disabled={!canStart} onClick={() => start.mutate()}>
                {t('dictation.startBtn')}
              </Button>
            </DialogFooter>
          </>
        )}

        {(phase === 'playing' || phase === 'paused') && status && (
          <>
            <div className="space-y-4">
              <div className="flex items-center justify-between text-sm text-muted-foreground tabular-nums">
                <span>
                  {t('dictation.progress', {
                    p1: Math.min(status.total, status.currentIndex + 1),
                    p2: status.total,
                  })}
                </span>
                {status.repeatCount > 1 && status.repeatIndex > 0 && (
                  <span>
                    {t('dictation.repeatProgress', {
                      p1: status.repeatIndex,
                      p2: status.repeatCount,
                    })}
                  </span>
                )}
              </div>

              <div className="rounded-xl border border-border/70 bg-muted/40 px-4 py-3.5 text-lg font-semibold leading-snug break-words">
                {status.currentItem || '—'}
              </div>

              <div className="grid grid-cols-3 gap-2">
                <Button
                  type="button"
                  variant="outline"
                  disabled={busy || status.currentIndex <= 0}
                  onClick={() => control.mutate('prev')}
                >
                  {t('dictation.prevBtn')}
                </Button>
                <Button
                  type="button"
                  variant="outline"
                  disabled={busy}
                  onClick={() => control.mutate('repeat')}
                >
                  {t('dictation.repeatBtn')}
                </Button>
                <Button
                  type="button"
                  variant={status.waitingManual ? 'default' : 'outline'}
                  disabled={busy}
                  onClick={() => control.mutate('next')}
                >
                  {status.currentIndex + 1 >= status.total ? t('dictation.showAnswersBtn') : t('dictation.nextBtn')}
                </Button>
              </div>

              <div className="grid grid-cols-2 gap-2">
                <Button
                  type="button"
                  variant="tonal"
                  disabled={busy}
                  onClick={() => control.mutate(phase === 'paused' ? 'resume' : 'pause')}
                >
                  {phase === 'paused' ? t('dictation.resumeBtn') : t('dictation.pauseBtn')}
                </Button>
                <Button
                  type="button"
                  variant="default"
                  disabled={busy}
                  onClick={() => control.mutate('finish')}
                >
                  {t('dictation.finishAnswersBtn')}
                </Button>
              </div>
            </div>

            <DialogFooter>
              <Button
                type="button"
                variant="outline"
                disabled={busy}
                onClick={() => control.mutate('close', { onSuccess: () => onOpenChange(false) })}
              >
                {t('dictation.stopBtn')}
              </Button>
              <Button type="button" variant="ghost" onClick={() => onOpenChange(false)}>
                {t('dictation.hideBtn')}
              </Button>
            </DialogFooter>
          </>
        )}

        {phase === 'answers' && status && (
          <>
            <div className="space-y-3">
              <div className="flex items-center justify-between text-sm text-muted-foreground tabular-nums">
                <span>{t('dictation.answersOnScreen')}</span>
                <span>{t('dictation.itemCount', { p1: status.items.length })}</span>
              </div>
              <ol className="max-h-64 divide-y divide-border/60 overflow-y-auto rounded-xl border border-border/70">
                {status.items.map((item, idx) => (
                  <li key={`${idx}-${item}`} className="flex items-baseline gap-3 px-3.5 py-2.5 text-sm">
                    <span className="w-6 shrink-0 text-muted-foreground tabular-nums">{idx + 1}.</span>
                    <span className="min-w-0 flex-1 break-words font-medium">{item}</span>
                  </li>
                ))}
              </ol>
            </div>

            <DialogFooter>
              <Button
                type="button"
                variant="outline"
                disabled={busy}
                onClick={() => {
                  if (status.items.length) setRawText(status.items.join('\n'));
                  control.mutate('close');
                }}
              >
                {t('dictation.restartBtn')}
              </Button>
              <Button
                type="button"
                disabled={busy}
                onClick={() => control.mutate('close', { onSuccess: () => onOpenChange(false) })}
              >
                {t('dictation.closeAnswersBtn')}
              </Button>
            </DialogFooter>
          </>
        )}
      </DialogContent>
    </Dialog>
  );
}
