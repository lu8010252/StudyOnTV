import { t } from '@/i18n';
import { useEffect, useState } from 'react';
import { ChevronRight } from 'lucide-react';
import { Accordion, AccordionContent, AccordionItem, AccordionTrigger } from '@/components/ui/accordion';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { FieldDescription } from '@/components/ui/field';
import type { AiGeneratePreset } from '@/components/bank/AiGenerateDialog';
import { answerOf, MathText } from '@/components/bank/shared';
import { QuickCopyWrongButton } from '@/components/wrong-book/WrongExtractBar';
import type { WrongScope } from '@/lib/wrong-export';
import { accuracyTone, clampPercent, toNumber } from './record-metrics';
import SubjectDetailDialog, { isUncategorizedSubject, type SubjectSummary } from './SubjectDetailDialog';
import { GroupTitle } from '@/components/ui/list';

type Props = {
  sessionId: number;
  activeChild?: string;
  childName?: string;
  maturity: { unseen: number; learning: number; young: number; mature: number; total: number };
  bySubject: any[];
  hardQuestions: any[];
  onSelectAiPreset: (preset: AiGeneratePreset) => void;
  onOpenWrongBook: (opts?: { subject?: string; scope?: WrongScope }) => void;
};

const hasHardQuestionAnswer = (q: any) =>
  q?.type === 'subjective'
    ? typeof q.modelAnswer === 'string' && q.modelAnswer.trim() !== ''
    : Boolean(
        (Array.isArray(q?.a) && q.a.length > 0) ||
          (Array.isArray(q?.answers) && q.answers.length > 0) ||
          (Array.isArray(q?.correctIndices) && q.correctIndices.length > 0) ||
          typeof q?.k === 'number',
      );

export default function LearningDiagnosisSection({
  sessionId,
  activeChild,
  childName,
  maturity,
  bySubject,
  hardQuestions,
  onSelectAiPreset,
  onOpenWrongBook,
}: Props) {
  const { unseen: matUnseen, learning: matLearning, young: matYoung, mature: matMature, total: matTotal } = maturity;
  const subjectOverviews = bySubject.map((s: any) => ({
    subject: String(s.subject || s.name || t('bank.t318')),
    accuracy: clampPercent(s.accuracy),
    wrong: Math.max(0, toNumber(s.wrong ?? s.wrongCount)),
    answered: Math.max(0, toNumber(s.answered)),
  }));
  const wrongSubjectKey = (subj: string) => (isUncategorizedSubject(subj) ? '__uncategorized__' : subj);
  const [detailSubject, setDetailSubject] = useState<SubjectSummary | null>(null);
  useEffect(() => {
    setDetailSubject(null);
  }, [activeChild]);

  return (
    <div className="space-y-6">
      <section className="space-y-2.5">
        <div className="flex items-center justify-between px-1">
          <GroupTitle>{t('records.t017')}</GroupTitle>
          <span className="text-xs text-muted-foreground tabular-nums">{t('common.t017')} {matTotal} {t('common.t009')}</span>
        </div>
        <div className="surface p-5">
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
                  { key: 'mature', count: matMature, cls: 'bg-chart-2', label: t('records.t020') },
                  { key: 'young', count: matYoung, cls: 'bg-primary', label: t('records.t021') },
                  { key: 'learning', count: matLearning, cls: 'bg-chart-3', label: t('records.t022') },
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
              <div className="grid grid-cols-2 gap-x-6 gap-y-4 sm:grid-cols-4">
                {[
                  { label: t('records.t020'), count: matMature, dot: 'bg-chart-2' },
                  { label: t('records.t021'), count: matYoung, dot: 'bg-primary' },
                  { label: t('records.t022'), count: matLearning, dot: 'bg-chart-3' },
                  { label: t('records.t023'), count: matUnseen, dot: 'bg-muted-foreground/40' },
                ].map(item => (
                  <div key={item.label} className="min-w-0">
                    <div className="flex items-center gap-1.5 text-[13px] text-muted-foreground">
                      <span className={`size-2 shrink-0 rounded-full ${item.dot}`} />
                      <span className="truncate">{item.label}</span>
                    </div>
                    <div className="mt-1 text-xl font-semibold tabular-nums">
                      {item.count}
                      <span className="ms-1.5 text-[13px] font-normal text-muted-foreground">{Math.round((item.count * 100) / matTotal)}%</span>
                    </div>
                  </div>
                ))}
              </div>
            </div>
          )}
        </div>
      </section>

      <section className="space-y-2.5">
        <GroupTitle className="px-1">{t('records.t025')}</GroupTitle>
        <div className="surface overflow-hidden px-5 py-1">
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
                 <div key={`${subj}-${idx}`} className="space-y-2 py-4">
                   <div className="flex items-center justify-between gap-2">
                     <div className="flex min-w-0 flex-wrap items-center gap-x-2">
                       <span className="text-[15px] font-medium">{subj}</span>
                       <span className="text-xs text-muted-foreground tabular-nums">
                         {mastered}/{total} {t('common.t009')}</span>
                       {answered > 0 && (
                         <span className={`text-xs font-medium tabular-nums ${tone.text}`}>{t('records.t027')} {acc}%
                         </span>
                       )}
                     </div>
                     <div className="flex shrink-0 items-center gap-1">
                       {wrong > 0 && (
                         <Button
                           type="button"
                           size="sm"
                           variant="ghost"
                           className="px-2.5 text-destructive hover:text-destructive"
                           onClick={() => onOpenWrongBook({ subject: wrongSubjectKey(subj), scope: 'current' })}
                         >
                           {t('records.t031')} {wrong}
                         </Button>
                       )}
                       <Button
                         type="button"
                         size="sm"
                         variant="ghost"
                         className="-me-2.5 shrink-0 gap-0.5 px-2.5 text-muted-foreground hover:text-foreground"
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
                   </div>
                   <div className="h-2 w-full overflow-hidden rounded-full bg-secondary">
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

      <section className="space-y-2.5">
        <div className="flex flex-wrap items-center justify-between gap-2 px-1">
          <GroupTitle>{t('records.t029')}</GroupTitle>
          {hardQuestions.length > 0 && (
            <div className="flex items-center gap-1">
              <QuickCopyWrongButton scope="ever" childName={childName} bySubject={subjectOverviews} />
              <Button
                type="button"
                size="sm"
                variant="ghost"
                className="-me-2.5 gap-0.5 px-2.5 text-muted-foreground hover:text-foreground"
                onClick={() => onOpenWrongBook({ scope: 'ever' })}
              >
                {t('wrong.t046')}<ChevronRight className="size-3.5" />
              </Button>
            </div>
          )}
        </div>
        <div className="surface overflow-hidden px-5 py-1">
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
              const ansText = q.answerDisplay || (hasHardQuestionAnswer(q) ? answerOf(q) : '');
              return (
                <div key={q.id || idx} className="py-3.5">
                  <div className="text-[15px] font-medium leading-7">
                    <Badge
                      variant="destructive"
                      className="me-1.5 inline-flex h-5 align-middle px-1.5 text-[11px] font-normal tabular-nums"
                    >{t('records.t031')} {wrongTimes} {t('common.t010')}</Badge>
                    <MathText text={q.q || t('records.t032')} className="inline whitespace-pre-wrap align-middle" />
                    <button
                      type="button"
                      className="tap-target ms-2 inline-flex h-7 items-center gap-1 rounded-full bg-primary-soft px-3 align-middle text-xs font-medium text-primary-soft-foreground transition-opacity hover:opacity-85"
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
                      {t('records.t036')}</button>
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
                            className="font-medium text-status-success"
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
      <SubjectDetailDialog
        sessionId={sessionId}
        activeChild={activeChild}
        detailSubject={detailSubject}
        onClose={() => setDetailSubject(null)}
        onSelectAiPreset={onSelectAiPreset}
        onOpenWrongBook={onOpenWrongBook}
      />
    </div>
  );
}
