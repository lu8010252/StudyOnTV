import { ChevronRight } from 'lucide-react';
import { t } from '@/i18n';
import { AverageNote, DayBars } from '@/components/ui/day-bars';
import { toNumber, type HistoryDay } from '@/components/records/record-metrics';

/** 今天练了多少，以及和前几天比是多是少；细看去学情。 */
export default function WeekPractice({ days, answered, accuracy, className }: {
  days: HistoryDay[];
  answered: number;
  accuracy: number | null;
  className?: string;
}) {
  // 接口按日期倒序返回，图上按时间从左到右
  const bars = days
    .slice(0, 7)
    .map((day, index) => ({ label: day.label || '', value: index === 0 ? answered : toNumber(day.answered) }))
    .reverse();
  const average = bars.reduce((sum, bar) => sum + bar.value, 0) / Math.max(1, bars.length);
  return (
    <section className={`surface min-w-0 p-5 sm:p-6 ${className ?? ''}`}>
      <button
        type="button"
        onClick={() => { location.hash = '/records'; }}
        className="tap-target flex w-full items-start gap-3 rounded-lg text-start outline-none focus-visible:ring-2 focus-visible:ring-ring"
      >
        <span className="min-w-0 flex-1">
          <span className="block text-base font-semibold">{t('remote.t037')}</span>
          <span className="mt-1 flex flex-wrap items-baseline gap-x-3 tabular-nums">
            <span className="text-[32px] font-semibold leading-10 tracking-tight">
              {answered}<span className="ms-1 text-[15px] font-normal tracking-normal text-muted-foreground">{t('common.t009')}</span>
            </span>
            {accuracy !== null && <span className="text-[15px] text-muted-foreground">{t('records.t027')} {accuracy}%</span>}
          </span>
        </span>
        <ChevronRight aria-hidden="true" className="mt-1 size-5 shrink-0 text-muted-foreground/60" />
      </button>
      {bars.length > 1 && (
        <>
          <DayBars className="mt-4" bars={bars} highlight={bars.length - 1} average={average} />
          <AverageNote>{t('v4.weekAverage', { p1: Math.round(average) })}</AverageNote>
        </>
      )}
    </section>
  );
}
