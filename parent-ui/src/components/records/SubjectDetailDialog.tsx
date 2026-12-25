import { t } from '@/i18n';
import { useQuery } from '@tanstack/react-query';
import { LoaderCircle } from 'lucide-react';
import { api } from '@/api';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import type { AiGeneratePreset } from '@/components/bank/AiGenerateDialog';
import { MathText } from '@/components/bank/shared';
import type { WrongScope } from '@/lib/wrong-export';
import { toNumber } from './record-metrics';

export type SubjectSummary = {
  subject: string;
  total: number;
  answered: number;
  mastered: number;
  wrong: number;
  accuracy: number;
};

export const isUncategorizedSubject = (subject?: string) => {
  const s = String(subject || '').trim();
  return !s || s === '未分类' || s === t('bank.t318');
};

export default function SubjectDetailDialog({
  sessionId,
  activeChild,
  detailSubject,
  onClose,
  onSelectAiPreset,
  onOpenWrongBook,
}: {
  sessionId: number;
  activeChild?: string;
  detailSubject: SubjectSummary | null;
  onClose: () => void;
  onSelectAiPreset: (preset: AiGeneratePreset) => void;
  onOpenWrongBook: (opts?: { subject?: string; scope?: WrongScope }) => void;
}) {
  const subjectQuestions = useQuery({
    queryKey: ['subject-detail-questions', sessionId, activeChild, detailSubject?.subject],
    queryFn: async () => {
      if (!detailSubject) return { items: [] };
      if (!isUncategorizedSubject(detailSubject.subject)) {
        return api(`/api/questions?limit=30&offset=0&subject=${encodeURIComponent(detailSubject.subject)}`);
      }
      // 后端 /api/questions 不支持空 subject 筛选，按页只收集空学科/未分类题，避免混入其它学科
      const matched: any[] = [];
      const batchSize = 200;
      let offset = 0;
      for (let page = 0; page < 25 && matched.length < 30; page++) {
        const res = await api(`/api/questions?limit=${batchSize}&offset=${offset}`);
        const batch: any[] = Array.isArray(res?.items) ? res.items : [];
        for (const q of batch) {
          if (isUncategorizedSubject(q?.subject)) {
            matched.push(q);
            if (matched.length >= 30) break;
          }
        }
        offset += batch.length;
        if (batch.length < batchSize || (typeof res?.total === 'number' && offset >= res.total)) break;
      }
      return { items: matched };
    },
    enabled: !!detailSubject,
  });
  const detailItems: any[] = subjectQuestions.data?.items || [];

  return (
    <Dialog open={!!detailSubject} onOpenChange={open => !open && onClose()}>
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
          <Button variant="outline" onClick={onClose}>{t('bank.t094')}</Button>
          {detailSubject && (detailSubject.wrong > 0 || (detailSubject.answered > 0 && detailSubject.accuracy < 100)) && (
            <Button
              variant="secondary"
              onClick={() => {
                const target = detailSubject;
                onClose();
                onOpenWrongBook({
                  subject: isUncategorizedSubject(target.subject) ? '__uncategorized__' : target.subject,
                  scope: target.wrong > 0 ? 'current' : 'ever',
                });
              }}
            >
              {t('wrong.t046')}
            </Button>
          )}
          {detailSubject && (
            <Button
              onClick={() => {
                const target = detailSubject;
                onClose();
                onSelectAiPreset({
                  fromWrongBook: target.wrong > 0,
                  subject: isUncategorizedSubject(target.subject) ? '' : target.subject,
                  topic: target.wrong > 0 ? '' : t('records.t047', { p1: target.subject }),
                  bank: target.wrong > 0 ? t('records.t048', { p1: target.subject }) : '默认题库',
                });
              }}
            >
              {t('records.t049')}</Button>
          )}
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
