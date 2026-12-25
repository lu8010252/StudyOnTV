import { t } from '@/i18n';
import { useState } from 'react';
import { DayBars } from '@/components/ui/day-bars';
import { FieldDescription } from '@/components/ui/field';
import { GroupTitle } from '@/components/ui/list';
import { toNumber } from './record-metrics';

export type DailyPracticePoint = {
  label: string;
  answered: number;
  correct: number;
  accuracy: number;
};

type Props = {
  daily14: DailyPracticePoint[];
  forecast: any[];
};

const accuracyBar = (accuracy: number) =>
  accuracy >= 85 ? 'bg-chart-2' : accuracy >= 60 ? 'bg-chart-3' : 'bg-chart-5';

export default function LearningTrendsSection({ daily14, forecast }: Props) {
  const days = daily14.slice(-14);
  const [selected, setSelected] = useState<number | null>(null);
  // 默认读最近一天，图上方始终有一句话说明，不必先点柱子才看得懂
  const activeIndex = selected !== null && selected < days.length ? selected : days.length - 1;
  const active = days[activeIndex];
  const describe = (day: DailyPracticePoint) =>
    t('records.t052', { p1: day.label, p2: day.answered, p3: day.accuracy });
  const upcoming = forecast.slice(0, 7).map((item: any, index: number) => {
    const value = Math.max(0, toNumber(item?.dueCount ?? item?.due ?? item?.count));
    const label = String(item?.label || item?.date || t('records.t056', { p1: index })).replace(/^\d{4}-/, '');
    return {
      label: index === 0 ? t('records.t058') : label,
      value,
      title: t('records.t057', { p1: label, p2: value }),
    };
  });

  return (
    <div className="grid gap-5 lg:grid-cols-2">
      <section className="surface min-w-0 p-5 sm:p-6">
        <GroupTitle>{t('records.t050')}</GroupTitle>
        {active ? (
          <>
            <p className="mt-1 text-[13px] tabular-nums text-muted-foreground" aria-live="polite">{describe(active)}</p>
            <DayBars
              className="mt-4"
              highlight={activeIndex}
              onSelect={setSelected}
              bars={days.map(day => ({
                label: day.label,
                value: day.answered,
                title: describe(day),
                tone: accuracyBar(day.accuracy),
              }))}
            />
          </>
        ) : (
          <FieldDescription className="py-14 text-center">{t('records.t051')}</FieldDescription>
        )}
      </section>

      <section className="surface min-w-0 p-5 sm:p-6">
        <GroupTitle>{t('records.t054')}</GroupTitle>
        {upcoming.length ? (
          <DayBars className="mt-4 lg:mt-10" highlight={0} bars={upcoming} />
        ) : (
          <FieldDescription className="py-14 text-center">{t('records.t055')}</FieldDescription>
        )}
      </section>
    </div>
  );
}
