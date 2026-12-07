import { t } from '@/i18n';
import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { ChevronRight, LoaderCircle, Sparkles } from 'lucide-react';
import { api } from '@/api';
import { Accordion, AccordionContent, AccordionItem, AccordionTrigger } from '@/components/ui/accordion';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { FieldDescription } from '@/components/ui/field';
import type { AiGeneratePreset } from '@/components/bank/AiGenerateDialog';
import { answerOf, MathText } from '@/components/bank/shared';
import { accuracyTone, clampPercent, toNumber } from './record-metrics';

type SubjectSummary = {
  subject: string;
  total: number;
  answered: number;
  mastered: number;
  wrong: number;
  accuracy: number;
};

type Props = {
  maturity: { unseen: number; learning: number; young: number; mature: number; total: number };
  bySubject: any[];
  hardQuestions: any[];
  onSelectAiPreset: (preset: AiGeneratePreset) => void;
};

export default function LearningDiagnosisSection({
  maturity,
  bySubject,
  hardQuestions,
  onSelectAiPreset,
}: Props) {
  const { unseen: matUnseen, learning: matLearning, young: matYoung, mature: matMature, total: matTotal } = maturity;
  const [detailSubject, setDetailSubject] = useState<SubjectSummary | null>(null);
  const subjectQuestions = useQuery({
    queryKey: ['subject-detail-questions', detailSubject?.subject],
    queryFn: () =>
      api(
        `/api/questions?limit=30&offset=0${
          detailSubject && detailSubject.subject !== '未分类'
            ? `&subject=${encodeURIComponent(detailSubject.subject)}`
            : ''
        }`,
      ),
    enabled: !!detailSubject,
  });
  const detailItems: any[] = subjectQuestions.data?.items || [];

  return (
    <div className="space-y-5">
      <section className="space-y-2">
        <div className="flex items-center justify-between px-1">
          <h3 className="text-xs font-medium text-muted-foreground">{t('records.t017')}</h3>
          <span className="text-xs text-muted-foreground tabular-nums">{t('common.t017')} {matTotal} {t('common.t009')}</span>
        </div>
        <div className="rounded-2xl bg-card p-5 dark:border dark:border-border">
          {matTotal === 0 ? (
            <FieldDescription className="py-4 text-center">{t('records.t018')}</FieldDescription>
          ) : (
            <div className="space-y-4">
              <div
                className="flex h-2.5 w-full overflow-hidden rounded-full bg-secondary"
                role="img"
                aria-label={t('records.t019')}
              >
                {[
                  { key: 'mature', count: matMature, cls: 'bg-emerald-500', label: t('records.t020') },
                  { key: 'young', count: matYoung, cls: 'bg-primary', label: t('records.t021') },
                  { key: 'learning', count: matLearning, cls: 'bg-amber-500', label: t('records.t022') },
                  { key: 'unseen', count: matUnseen, cls: 'bg-muted-foreground/30', label: t('records.t023') },
                ].map(seg =>
                  seg.count > 0 ? (
                    <span
                      key={seg.key}
                      title={t('records.t024', { p1: seg.label, p2: seg.count, p3: Math.round((seg.count * 100) / matTotal) })}
                      className={`h-full transition-[width] duration-500 ${seg.cls}`}
                      style={{ width: `${(seg.count / matTotal) * 100}%` }}
                    />
                  ) : null,
                )}
              </div>
              <div className="grid grid-cols-4 gap-2 text-center">
                {[
                  { label: t('records.t020'), count: matMature, dot: 'bg-emerald-500' },
                  { label: t('records.t021'), count: matYoung, dot: 'bg-primary' },
                  { label: t('records.t022'), count: matLearning, dot: 'bg-amber-500' },
                  { label: t('records.t023'), count: matUnseen, dot: 'bg-muted-foreground/40' },
                ].map(item => (
                  <div key={item.label} className="min-w-0">
                    <div className="flex items-center justify-center gap-1.5 text-xs text-muted-foreground">
                      <span className={`size-2 shrink-0 rounded-full ${item.dot}`} />
                      <span className="truncate">{item.label}</span>
                    </div>
                    <div className="mt-1 text-base font-semibold tabular-nums">{item.count}</div>
                    <div className="text-[11px] text-muted-foreground tabular-nums">
                      {Math.round((item.count * 100) / matTotal)}%
                    </div>
                  </div>
                ))}
              </div>
            </div>
          )}
        </div>
      </section>

      <section className="space-y-2">
        <h3 className="px-1 text-xs font-medium text-muted-foreground">{t('records.t025')}</h3>
        <div className="overflow-hidden rounded-2xl bg-card px-4 py-1 dark:border dark:border-border">
          <div className="divide-y divide-border/70">
          {bySubject.length === 0 ? (
            <FieldDescription className="py-8 text-center">{t('records.t026')}</FieldDescription>
          ) : (
            bySubject.map((item: any, idx: number) => {
              const subj = String(item.subject || item.name || t('bank.t318'));
              const total = Math.max(0, toNumber(item.total));
              const answered = Math.max(0, toNumber(item.answered));
              const acc = clampPercent(item.accuracy);
              const mastered = Math.max(0, toNumber(item.mastered ?? item.covered));
               const wrong = Math.max(0, toNumber(item.wrong ?? item.wrongCount));
               const tone = accuracyTone(acc, answered > 0);
               return (
                 <div key={`${subj}-${idx}`} className="space-y-2.5 py-3.5">
                   <div className="flex items-center justify-between gap-2">
                     <div className="flex min-w-0 flex-wrap items-center gap-2">
                       <span className="text-sm font-medium">{subj}</span>
                       <span className="text-xs text-muted-foreground tabular-nums">
                         {mastered}/{total} {t('common.t009')}</span>
                       {answered > 0 && (
                         <span className={`text-xs font-medium tabular-nums ${tone.text}`}>{t('records.t027')} {acc}%
                         </span>
                       )}
                     </div>
                     <Button
                       type="button"
                       size="sm"
                       variant="ghost"
                       className="h-7 shrink-0 gap-0.5 px-2 text-xs text-muted-foreground hover:text-foreground"
                       onClick={() =>
                         setDetailSubject({
                           subject: subj,
                           total,
                           answered,
                           mastered,
                           wrong,
                           accuracy: acc,
                         })
                       }
                     >{t('records.t028')}<ChevronRight className="size-3.5" />
                     </Button>
                   </div>
                   <div className="h-1.5 w-full overflow-hidden rounded-full bg-secondary">
                     <span
                       className={`block h-full rounded-full ${answered > 0 ? tone.dot : 'bg-primary'}`}
                       style={{ width: `${answered > 0 ? acc : 0}%` }}
                     />
                   </div>
                 </div>
               );
            })
          )}
          </div>
        </div>
      </section>

      <section className="space-y-2">
        <h3 className="px-1 text-xs font-medium text-muted-foreground">{t('records.t029')}</h3>
        <div className="overflow-hidden rounded-2xl bg-card px-4 py-1 dark:border dark:border-border">
          <div className="divide-y divide-border/70">
          {hardQuestions.length === 0 ? (
            <FieldDescription className="py-7 text-center">{t('records.t030')}</FieldDescription>
          ) : (
            hardQuestions.slice(0, 10).map((q: any, idx: number) => {
              const wrongTimes = Math.max(
                1,
                toNumber(
                  q.wrongTimes ??
                    q.wrongCount ??
                    q.wrong ??
                    q.incorrect ??
                    toNumber(q.answered) - toNumber(q.correct),
                ),
              );
              const attempts = Math.max(wrongTimes, toNumber(q.answered ?? q.attempts));
              const acc = clampPercent(
                q.accuracy ?? (attempts > 0 ? ((attempts - wrongTimes) * 100) / attempts : 0),
              );
              const ansText = q.answerDisplay || answerOf(q);
              return (
                <div key={q.id || idx} className="py-3.5">
                  <div className="text-sm font-medium leading-6">
                    <Badge
                      variant="destructive"
                      className="me-1.5 inline-flex h-5 align-middle px-1.5 text-[11px] font-normal tabular-nums"
                    >{t('records.t031')} {wrongTimes} {t('common.t010')}</Badge>
                    <MathText text={q.q || t('records.t032')} className="inline whitespace-pre-wrap align-middle" />
                    <button
                      type="button"
                      className="ms-1.5 inline-flex h-6 items-center gap-1 rounded-full border border-border bg-secondary/60 px-2 align-middle text-[11px] font-medium text-foreground transition-colors hover:bg-secondary"
                      onClick={() =>
                        onSelectAiPreset({
                          fromWrongBook: true,
                          subject: q.subject || '',
                          level: q.level || '',
                          bank: q.bank ? t('records.t033', { p1: q.bank }) : t('bank.t023'),
                          topic: t('records.t034', { p1: q.subject || '' }).trim(),
                          extra: t('records.t035', { p1: String(q.q || '').slice(0, 120) }),
                        })
                      }
                    >
                      <Sparkles className="size-3 text-primary" />{t('records.t036')}</button>
                  </div>
                  <div className="mt-1 flex flex-wrap items-center gap-x-2.5 gap-y-1 text-xs text-muted-foreground">
                    {q.subject && <span>{q.subject}</span>}
                    {q.level && <span>· {q.level}</span>}
                    <span>{t('records.t037')} {attempts} {t('bank.t167')} {acc}%
                    </span>
                  </div>
                  <Accordion type="single" collapsible className="mt-1">
                    <AccordionItem value="detail" className="border-0">
                      <AccordionTrigger className="py-1.5 text-xs text-muted-foreground hover:no-underline">{t('records.t038')}</AccordionTrigger>
                      <AccordionContent className="space-y-1.5 rounded-lg bg-muted/40 p-3 text-xs">
                        {ansText && (
                          <MathText
                            text={t('records.t039') + ansText}
                            className="font-medium text-emerald-700 dark:text-emerald-400"
                          />
                        )}
                        {q.tip ? (
                          <MathText
                            text={t('bank.t070') + q.tip}
                            className="whitespace-pre-wrap leading-5 text-muted-foreground"
                          />
                        ) : (
                          <p className="text-muted-foreground">{t('records.t040')}</p>
                        )}
                      </AccordionContent>
                    </AccordionItem>
                  </Accordion>
                </div>
              );
            })
          )}
          </div>
        </div>
      </section>
      <Dialog open={!!detailSubject} onOpenChange={open => !open && setDetailSubject(null)}>
        <DialogContent className="grid max-h-[82vh] grid-rows-[auto_auto_minmax(0,1fr)_auto] gap-3 sm:max-w-lg">
          <DialogHeader>
            <DialogTitle>{detailSubject?.subject} {t('records.t041')}</DialogTitle>
          </DialogHeader>
          {detailSubject && (
            <div className="grid grid-cols-3 gap-2 rounded-xl bg-secondary/60 p-3 text-center">
              <div>
                <div className="text-[11px] text-muted-foreground">{t('bank.t138')}</div>
                <div className="mt-0.5 text-base font-semibold tabular-nums">
                  {detailSubject.mastered}/{detailSubject.total}
                </div>
              </div>
              <div>
                <div className="text-[11px] text-muted-foreground">{t('records.t027')}</div>
                <div className="mt-0.5 text-base font-semibold tabular-nums">
                  {detailSubject.answered > 0 ? `${detailSubject.accuracy}%` : '—'}
                </div>
              </div>
              <div>
                <div className="text-[11px] text-muted-foreground">{t('records.t042')}</div>
                <div className="mt-0.5 text-base font-semibold tabular-nums text-destructive">
                  {detailSubject.wrong}
                </div>
              </div>
            </div>
          )}
          <div className="min-h-0 overflow-y-auto divide-y divide-border/60 rounded-xl border border-border/60 px-3">
            {subjectQuestions.isLoading ? (
              <div className="flex items-center justify-center gap-2 py-8 text-xs text-muted-foreground">
                <LoaderCircle className="size-4 animate-spin" />{t('records.t043')}</div>
            ) : detailItems.length === 0 ? (
              <p className="py-8 text-center text-xs text-muted-foreground">{t('records.t044')}</p>
            ) : (
              detailItems.map((q: any, i: number) => {
                const ans = toNumber(q.stats?.answered);
                const cor = toNumber(q.stats?.correct);
                const wr = Math.max(0, ans - cor);
                return (
                  <div key={q.id || i} className="space-y-1 py-2.5 text-xs">
                    <div className="font-medium leading-5 text-foreground">
                      {wr > 0 && (
                        <Badge
                          variant="destructive"
                          className="me-1.5 inline-flex h-4 align-middle px-1 text-[10px] font-normal tabular-nums"
                        >{t('records.t031')} {wr}
                        </Badge>
                      )}
                      <MathText text={q.q || t('records.t045')} className="inline whitespace-pre-wrap align-middle" />
                    </div>
                    <div className="text-[11px] text-muted-foreground tabular-nums">
                      {q.level ? `${q.level} · ` : ''}
                      {ans > 0 ? t('records.t046', { p1: ans, p2: Math.round((cor * 100) / ans) }) : t('bank.t171')}
                    </div>
                  </div>
                );
              })
            )}
          </div>
          <DialogFooter>
            <Button variant="outline" onClick={() => setDetailSubject(null)}>{t('bank.t094')}</Button>
            {detailSubject && (
              <Button
                onClick={() => {
                  const target = detailSubject;
                  setDetailSubject(null);
                  onSelectAiPreset({
                    fromWrongBook: target.wrong > 0,
                    subject: target.subject === '未分类' ? '' : target.subject,
                    topic: target.wrong > 0 ? '' : t('records.t047', { p1: target.subject }),
                    bank: target.wrong > 0 ? t('records.t048', { p1: target.subject }) : '默认题库',
                  });
                }}
              >
                <Sparkles className="size-3.5" />{t('records.t049')}</Button>
            )}
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  );
}
