import { t } from '@/i18n';
import { Card, CardAction, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { DayBars } from '@/components/ui/day-bars';
import { FieldDescription } from '@/components/ui/field';
import { GroupTitle } from '@/components/ui/list';
import { Skeleton } from '@/components/ui/skeleton';
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { useViewPref } from '@/lib/view-prefs';
import {
  accuracyTone,
  clampPercent,
  eventLabel,
  eventTone,
  formatEventTime,
  toNumber,
  type EventItem,
  type HistoryDay,
} from './record-metrics';

function ListSkeleton({ rows = 5 }: { rows?: number }) {
  return (
    <div className="divide-y divide-border/70" aria-label={t('records.t079')}>
      {Array.from({ length: rows }, (_, index) => (
        <div key={index} className="flex items-center gap-3 px-5 py-3.5">
          <Skeleton className="size-7 shrink-0 rounded-full" />
          <div className="flex min-w-0 flex-1 items-center gap-3">
            <Skeleton className="h-4 w-28" />
            <Skeleton className="ms-auto h-4 w-16" />
          </div>
        </div>
      ))}
    </div>
  );
}

type Props = {
  days: HistoryDay[];
  recentEvents: EventItem[];
  totalWatch: number;
  pending: boolean;
  historyPending: boolean;
  historyError: boolean;
  eventsPending: boolean;
  eventsError: boolean;
};

export default function UsageDetailsSection({
  days,
  recentEvents,
  totalWatch,
  pending,
  historyPending,
  historyError,
  eventsPending,
  eventsError,
}: Props) {
  const [detailTab, setDetailTab] = useViewPref<'answers' | 'activity'>(
    'records.usageTab',
    'answers',
    (v): v is 'answers' | 'activity' => v === 'answers' || v === 'activity',
  );
  const averageWatch = days.length ? totalWatch / days.length : 0;
  const chartDays = days
    .slice()
    .reverse()
    .map(day => ({
      ...day,
      label: day.label || '—',
      watch: Math.max(0, toNumber(day.watch)),
      answered: Math.max(0, toNumber(day.answered)),
      accuracy: clampPercent(day.accuracy),
    }));

  return (
    <>
      <section className="surface min-w-0 p-5 sm:p-6">
        <GroupTitle>{t('records.t080')}</GroupTitle>
        {pending ? (
          <Skeleton className="mt-4 h-52 w-full" />
        ) : chartDays.length ? (
          <>
            <p className="mt-1 flex items-baseline gap-1.5 text-[15px] text-muted-foreground tabular-nums">
              {t('records.t083')}
              <span className="text-[32px] font-semibold leading-10 tracking-tight text-foreground">{Math.round(averageWatch)}</span>
              {t('common.t024')}
            </p>
            <div role="img" aria-label={t('records.t084')}>
              <DayBars
                className="mt-4"
                highlight={chartDays.length - 1}
                average={averageWatch}
                bars={chartDays.map(day => ({
                  label: day.label,
                  value: Math.round(day.watch),
                  title: t('records.t085', { p1: day.label, p2: day.watch.toFixed(1), p3: day.answered, p4: day.accuracy }),
                }))}
              />
            </div>
          </>
        ) : historyError ? (
          <div className="flex flex-col items-center gap-2 py-14 text-center">
            <FieldDescription className="text-destructive">{t('records.t086')}</FieldDescription>
          </div>
        ) : (
          <div className="flex flex-col items-center gap-2 py-14 text-center">
            <FieldDescription>{t('records.t087')}</FieldDescription>
          </div>
        )}
      </section>

      <Card className="gap-0 overflow-hidden py-0">
        <Tabs value={detailTab} onValueChange={v => setDetailTab(v as 'answers' | 'activity')} className="gap-0">
          <CardHeader className="gap-3 px-5 pb-3 pt-5 sm:grid-cols-[minmax(0,1fr)_auto] sm:items-center">
            <CardTitle>{t('records.t088')}</CardTitle>
            <CardAction className="col-span-full col-start-1 row-start-3 w-full justify-self-stretch sm:col-span-1 sm:col-start-2 sm:row-span-2 sm:row-start-1 sm:w-auto sm:justify-self-end">
              <TabsList className="grid w-full grid-cols-2 sm:inline-flex sm:w-auto">
                <TabsTrigger value="answers">{t('records.t089')}</TabsTrigger>
                <TabsTrigger value="activity">{t('records.t090')}</TabsTrigger>
              </TabsList>
            </CardAction>
          </CardHeader>
          <CardContent className="p-0">
            <TabsContent value="answers" className="m-0">
              {historyPending ? (
                <ListSkeleton rows={5} />
              ) : days.length ? (
                <Table aria-label={t('records.t091')}>
                  <TableHeader>
                    <TableRow className="hover:bg-transparent">
                      <TableHead className="ps-5">{t('records.t092')}</TableHead>
                      <TableHead className="text-end">{t('records.t037')}</TableHead>
                      <TableHead className="text-end">{t('records.t027')}</TableHead>
                      <TableHead className="pe-5 text-end">{t('records.t093')}</TableHead>
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {days.map(day => {
                      const answered = Math.max(0, Math.round(toNumber(day.answered)));
                      const rounds = Math.max(0, Math.round(toNumber(day.rounds)));
                      const accuracy = clampPercent(day.accuracy);
                      const tone = accuracyTone(accuracy, answered > 0);
                      const label = day.label || '—';
                      return (
                        <TableRow key={label}>
                          <TableCell className="ps-5 font-medium">{label}</TableCell>
                          <TableCell className="text-end tabular-nums text-muted-foreground">{answered} {t('common.t009')}</TableCell>
                          <TableCell className="text-end">
                            <span className="inline-flex items-center justify-end gap-1.5 tabular-nums">
                              <span aria-hidden="true" className={`size-1.5 rounded-full ${tone.dot}`} />
                              <span className={tone.text}>{answered ? `${accuracy}%` : '—'}</span>
                            </span>
                          </TableCell>
                          <TableCell className="pe-5 text-end tabular-nums text-muted-foreground">
                            {rounds} {t('records.t094')}</TableCell>
                        </TableRow>
                      );
                    })}
                  </TableBody>
                </Table>
              ) : historyError ? (
                <div className="flex flex-col items-center gap-2 px-4 py-14 text-center">
                  <FieldDescription className="text-destructive">{t('records.t095')}</FieldDescription>
                </div>
              ) : (
                <div className="flex flex-col items-center gap-2 px-4 py-14 text-center">
                  <FieldDescription>{t('records.t096')}</FieldDescription>
                </div>
              )}
            </TabsContent>

            <TabsContent value="activity" className="m-0">
              {eventsPending ? (
                <ListSkeleton rows={6} />
              ) : recentEvents.length ? (
                <ol className="divide-y divide-border/70">
                  {recentEvents.map((event, index) => (
                    <li
                      key={`${event.ts}-${index}`}
                      className="flex items-start gap-3 px-5 py-3 transition-colors hover:bg-muted/35"
                    >
                      <span
                        aria-hidden="true"
                        className={`mt-2 size-2 shrink-0 rounded-full ${eventTone(event.type, event.payload)}`}
                      />
                      <div className="min-w-0 flex-1">
                        <p className="break-words text-sm font-medium leading-5">{eventLabel(event)}</p>
                      </div>
                      <time className="mt-0.5 shrink-0 text-xs tabular-nums text-muted-foreground">
                        {formatEventTime(event.ts)}
                      </time>
                    </li>
                  ))}
                </ol>
              ) : eventsError ? (
                <div className="flex flex-col items-center gap-2 px-4 py-14 text-center">
                  <FieldDescription className="text-destructive">{t('records.t097')}</FieldDescription>
                </div>
              ) : (
                <div className="flex flex-col items-center gap-2 px-4 py-14 text-center">
                  <FieldDescription>{t('records.t098')}</FieldDescription>
                </div>
              )}
            </TabsContent>
          </CardContent>
        </Tabs>
      </Card>
    </>
  );
}
