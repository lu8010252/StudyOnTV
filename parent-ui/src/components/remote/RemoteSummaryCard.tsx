import type { ComponentProps } from 'react';
import { t } from '@/i18n';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Stat, StatGroup } from '@/components/ui/stat';
import TimeDial from './TimeDial';

type Props = {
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
  onOpenReminder: () => void;
  onOpenDictation: () => void;
  dictationActive?: boolean;
  onEnableQuickStudy: () => void;
  className?: string;
};

/** 手机上是表盘下方的三列，宽屏是表盘右侧的三行。 */
function SummaryLine({ label, value, total }: { label: string; value: number; total: string }) {
  return (
    <div className="flex min-w-0 flex-col-reverse items-center justify-end gap-1 text-center sm:flex-row sm:justify-between sm:gap-3 sm:py-3 sm:text-start">
      <dt className="max-w-full hyphens-auto break-words text-xs leading-tight text-muted-foreground sm:text-[15px]">{label}</dt>
      <dd className="shrink-0 text-lg font-semibold leading-6 tabular-nums">
        {value}
        <span className="text-[13px] font-normal text-muted-foreground">{total}</span>
      </dd>
    </div>
  );
}

/** 卡片底部的常用操作。文字长短差别大的语言允许换行，不截断。 */
function CardAction({ primary = false, className = '', ...props }: ComponentProps<typeof Button> & { primary?: boolean }) {
  return (
    <Button
      type="button"
      variant={primary ? 'default' : 'tonal'}
      className={`h-auto min-h-12 min-w-0 whitespace-normal px-3 py-2 text-[15px] leading-tight ${className}`}
      {...props}
    />
  );
}

export default function RemoteSummaryCard({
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
  onOpenReminder,
  onOpenDictation,
  dictationActive = false,
  onEnableQuickStudy,
  className = '',
}: Props) {
  const minutesLeft = Math.ceil(remaining / 60);
  // 锁屏时中间是解锁倒计时，和今日额度无关，表盘留空不混着画；
  // 不限时、自由时段、解锁到关机都没有倒计时可言，表盘整圈点亮
  const open = unlimited || untilShutdown || (!mode && learning.free);
  const dialLabel = open
    ? statusLabel
    : mode === 'unlock'
      ? t('remote.t026', { p1: minutesLeft })
      : mode === 'lock'
        ? t('remote.t027', { p1: minutesLeft })
        : t('remote.t029', { p1: minutesLeft });
  const streak = Number(study.streakDays) > 0 && (
    <Badge variant="secondary" className="h-8 shrink-0 px-3 text-[13px]">
      {t('records.t070')} {study.streakDays} {t('records.t071')}</Badge>
  );
  return (
    <section className={`surface p-5 sm:p-6 ${className}`}>
      {supervisionEnabled ? (
        <div className="space-y-6">
          <div className="flex min-h-8 items-center justify-between gap-3">
            <h2 className={`min-w-0 text-xl font-semibold leading-snug ${blocked ? 'text-status-warning' : ''}`}>
              {untilShutdown ? t('remote.t025') : statusLabel}
            </h2>
            {streak}
          </div>
          <div className="flex flex-col items-center gap-6 sm:flex-row sm:gap-10">
            <TimeDial used={mode === 'lock' ? 0 : used} left={open || mode === 'lock' ? 0 : minutesLeft} limit={limit} full={open} label={dialLabel}>
              {open ? (
                <span className="text-7xl font-medium leading-none text-chart-1">∞</span>
              ) : (
                <>
                  <span className={`font-semibold leading-none tracking-tight tabular-nums ${minutesLeft > 999 ? 'text-4xl' : 'text-[64px]'}`}>{minutesLeft}</span>
                  <span className="mt-1.5 text-[15px] text-muted-foreground">{t('common.t024')}</span>
                </>
              )}
            </TimeDial>
            <dl className="grid w-full min-w-0 grid-cols-3 gap-3 sm:flex-1 sm:grid-cols-1 sm:gap-0 sm:divide-y sm:divide-border/60">
              <SummaryLine label={t('remote.t030')} value={Math.round(used)} total={limit !== null ? t('remote.t031', { p1: limit }) : t('grading.t002')} />
              <SummaryLine label={t('remote.t032')} value={learning.roundsDoneToday || 0} total={config?.roundsLimitEnabled === false ? t('records.t094') : `/${config?.roundsPerDay || 0}${t('records.t094')}`} />
              <SummaryLine label={t('remote.t033')} value={learning.extraPool || 0} total={t('common.t009')} />
            </dl>
          </div>

          {mode && (
            <Button size="lg" className="h-auto min-h-12 w-full whitespace-normal py-2.5" disabled={pending} onClick={onCancelOverride}>
              {t('remote.t034')}
            </Button>
          )}
          <div className={`grid grid-cols-2 gap-2.5 border-t border-border/60 pt-5 ${mode ? '' : 'sm:grid-cols-5'}`}>
            {!mode && (
              <>
                <CardAction primary={blocked && !dictationActive} disabled={pending} onClick={onOpenUnlock}>{t('remote.t003')}</CardAction>
                <CardAction disabled={pending} onClick={onOpenLock}>{t('remote.t002')}</CardAction>
                <CardAction disabled={pending} onClick={onOpenCredit}>{t('remote.t035')}</CardAction>
              </>
            )}
            <CardAction onClick={onOpenReminder}>{t('v4.actionRemind')}</CardAction>
            <CardAction primary={dictationActive} className={mode ? '' : 'col-span-2 sm:col-span-1'} onClick={onOpenDictation}>
              {t('dictation.actionBtn')}
            </CardAction>
          </div>
        </div>
      ) : (
        <div className="space-y-4">
          <div className="flex items-center justify-between gap-2">
            <h2 className="text-xl font-semibold">{t('remote.t036')}</h2>
            {streak}
          </div>
          <StatGroup className="grid-cols-3">
            <Stat label={t('remote.t037')} value={study.todayAnswered || 0} />
            <Stat label={t('remote.t038')} value={study.dueCount || 0} />
            <Stat
              label={t('remote.t039')}
              value={study.wrongCount || 0}
              tone={Number(study.wrongCount) > 0 ? 'text-destructive' : undefined}
              onClick={() => { location.hash = '/wrong'; }}
            />
          </StatGroup>
          {(!questionCount || !quickStudy) && (
            <div className="flex flex-wrap items-center gap-2 border-t border-border/70 pt-3">
              {!questionCount && (
                <Button size="sm" variant="secondary" onClick={() => (location.hash = '/bank')}>
                  {t('remote.t040')}</Button>
              )}
              {!quickStudy && (
                <Button size="sm" variant="secondary" disabled={switching} onClick={onEnableQuickStudy}>
                  {t('remote.t041')}</Button>
              )}
            </div>
          )}
        </div>
      )}
    </section>
  );
}
