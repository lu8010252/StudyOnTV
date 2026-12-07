import { t } from '@/i18n';
import { BookOpen, Clock3, Flame, Pause, Play, Repeat2, RotateCcw } from 'lucide-react';
import { ClearExtraPoolButton } from '@/components/ClearExtraPoolButton';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';

type Props = {
  sessionId: number;
  supervisionEnabled: boolean;
  quickStudy: boolean;
  questionCount?: number;
  study: any;
  learning: any;
  config: any;
  mode?: 'unlock' | 'lock' | 'indefinite';
  statusLabel: string;
  used: number;
  limit: number | null;
  blocked: boolean;
  unlimited: boolean;
  untilShutdown: boolean;
  remaining: number;
  pending: boolean;
  switching: boolean;
  onCancelOverride: () => void;
  onOpenUnlock: () => void;
  onOpenLock: () => void;
  onOpenCredit: () => void;
  onEnableQuickStudy: () => void;
};

export default function RemoteSummaryCard({
  sessionId,
  supervisionEnabled,
  quickStudy,
  questionCount,
  study,
  learning,
  config,
  mode,
  statusLabel,
  used,
  limit,
  blocked,
  unlimited,
  untilShutdown,
  remaining,
  pending,
  switching,
  onCancelOverride,
  onOpenUnlock,
  onOpenLock,
  onOpenCredit,
  onEnableQuickStudy,
}: Props) {
  return (
    <section className="rounded-2xl bg-card p-5 dark:border dark:border-border">
      {supervisionEnabled ? (
        <div className="space-y-4">
          <div className="flex items-center justify-between gap-2">
            <strong className="text-xl font-semibold tracking-tight tabular-nums text-foreground">
              {unlimited
                ? t('remote.t024')
                : untilShutdown
                  ? t('remote.t025')
                  : mode === 'unlock'
                    ? t('remote.t026', { p1: Math.ceil(remaining / 60) })
                    : mode === 'lock'
                      ? t('remote.t027', { p1: Math.ceil(remaining / 60) })
                      : learning.free
                        ? t('remote.t028')
                        : blocked
                          ? statusLabel
                          : t('remote.t029', { p1: Math.ceil(remaining / 60) })}
            </strong>
            {Number(study.streakDays) > 0 && (
              <Badge variant="secondary" className="shrink-0 gap-1 font-normal">
                <Flame className="size-3.5 text-amber-500" />{t('records.t070')} {study.streakDays} {t('records.t071')}</Badge>
            )}
          </div>

          <div className="grid grid-cols-3 divide-x divide-border/80 border-t border-border/70 pt-3.5 text-center">
            <div className="px-2">
              <div className="text-xs text-muted-foreground">{t('remote.t030')}</div>
              <div className="mt-1 text-sm font-semibold tabular-nums">
                {Number(used.toFixed(0))}
                <span className="font-normal text-muted-foreground">{limit !== null ? t('remote.t031', { p1: limit }) : t('grading.t002')}</span>
              </div>
            </div>
            <div className="px-2">
              <div className="text-xs text-muted-foreground">{t('remote.t032')}</div>
              <div className="mt-1 text-sm font-semibold tabular-nums">
                {learning.roundsDoneToday || 0}
                <span className="font-normal text-muted-foreground">/{config?.roundsPerDay || 0}{t('records.t094')}</span>
              </div>
            </div>
            <div className="px-2">
              <div className="text-xs text-muted-foreground">{t('remote.t033')}</div>
              <div className="mt-1 flex items-center justify-center gap-1 text-sm font-semibold tabular-nums">
                <span>{learning.extraPool || 0} {t('common.t009')}</span>
                {Number(learning.extraPool) > 0 && (
                  <ClearExtraPoolButton
                    sessionId={sessionId}
                    count={Number(learning.extraPool)}
                    size="sm"
                    className="h-5 px-1.5 text-[11px]"
                  />
                )}
              </div>
            </div>
          </div>

          <div className="grid grid-cols-3 gap-2 pt-1">
            {mode ? (
              <Button size="sm" className="col-span-2 min-w-0 px-2 text-xs" disabled={pending} onClick={onCancelOverride}>
                <RotateCcw className="size-3.5 shrink-0" /><span className="truncate">{t('remote.t034')}</span></Button>
            ) : (
              <>
                <Button size="sm" variant="secondary" className="min-w-0 px-2 text-xs" disabled={pending} onClick={onOpenUnlock}>
                  <Play className="size-3.5 shrink-0" /><span className="truncate">{t('remote.t003')}</span></Button>
                <Button size="sm" variant="secondary" className="min-w-0 px-2 text-xs" disabled={pending} onClick={onOpenLock}>
                  <Pause className="size-3.5 shrink-0" /><span className="truncate">{t('remote.t002')}</span></Button>
              </>
            )}
            <Button size="sm" variant="secondary" className="min-w-0 px-2 text-xs" disabled={pending} onClick={onOpenCredit}>
              <Clock3 className="size-3.5 shrink-0" /><span className="truncate">{t('remote.t035')}</span></Button>
          </div>
        </div>
      ) : (
        <div className="space-y-4">
          <div className="flex items-center justify-between gap-2">
            <span className="text-xs text-muted-foreground">{t('remote.t036')}</span>
            {Number(study.streakDays) > 0 && (
              <Badge variant="secondary" className="gap-1 font-normal">
                <Flame className="size-3.5 text-amber-500" />{t('records.t070')} {study.streakDays} {t('records.t071')}</Badge>
            )}
          </div>
          <div className="grid grid-cols-3 divide-x divide-border/80 text-center">
            <div className="px-2">
              <div className="text-2xl font-semibold tabular-nums">{study.todayAnswered || 0}</div>
              <div className="mt-1 text-xs text-muted-foreground">{t('remote.t037')}</div>
            </div>
            <div className="px-2">
              <div className="text-2xl font-semibold tabular-nums">{study.dueCount || 0}</div>
              <div className="mt-1 text-xs text-muted-foreground">{t('remote.t038')}</div>
            </div>
            <button
              type="button"
              onClick={() => (location.hash = '/wrong')}
              className="px-2 transition-opacity active:opacity-70"
            >
              <div
                className={`text-2xl font-semibold tabular-nums ${
                  Number(study.wrongCount) > 0 ? 'text-rose-600 dark:text-rose-400' : ''
                }`}
              >
                {study.wrongCount || 0}
              </div>
              <div className="mt-1 text-xs text-muted-foreground">{t('remote.t039')}</div>
            </button>
          </div>
          {(!questionCount || !quickStudy) && (
            <div className="flex flex-wrap items-center gap-2 border-t border-border/70 pt-3">
              {!questionCount && (
                <Button size="sm" variant="secondary" onClick={() => (location.hash = '/bank')}>
                  <BookOpen className="size-3.5" />{t('remote.t040')}</Button>
              )}
              {!quickStudy && (
                <Button size="sm" variant="secondary" disabled={switching} onClick={onEnableQuickStudy}>
                  <Repeat2 className="size-3.5" />{t('remote.t041')}</Button>
              )}
            </div>
          )}
        </div>
      )}
    </section>
  );
}
