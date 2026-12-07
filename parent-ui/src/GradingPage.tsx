import { t } from '@/i18n';
import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ChevronLeft, ChevronRight, ClipboardCheck, History, LoaderCircle, RefreshCw } from 'lucide-react';
import { toast } from 'sonner';
import { Button } from '@/components/ui/button';
import {
  Empty,
  EmptyDescription,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { NumberValueButton } from '@/components/rules/RulePrimitives';
import { api } from './api';
import GradedReviewItem from './components/grading/GradedReviewItem';
import PendingReviewCard from './components/grading/PendingReviewCard';

export default function GradingPage({ sessionId }: { sessionId: number }) {
  const settings = useQuery({ queryKey: ['grading', sessionId], queryFn: () => api('/api/grading') });
  const pending = useQuery({
    queryKey: ['reviews', sessionId],
    queryFn: () => api('/api/reviews'),
    refetchInterval: 5000,
  });
  // 批改完的作答从待批列表消失了，家长要能回看分数和批改意见；列表用 summary 模式，手写图按需再取
  const graded = useQuery({
    queryKey: ['reviews-graded', sessionId],
    queryFn: () => api('/api/reviews?state=all&view=summary'),
    refetchInterval: 15000,
  });
  const gradedItems: any[] = (graded.data?.items || []).filter(
    (review: any) => review.state === 'graded',
  );
  const client = useQueryClient();
  const [config, setConfig] = useState<any>({
    mode: 'manual',
    provider: 'deepseek',
    endpoint: 'https://api.deepseek.com/v1',
    model: 'deepseek-flash',
    vision: false,
    passScore: 60,
    apiKey: '',
    hasKey: false,
  });
  const [dirty, setDirty] = useState(false);
  const [failedSignature, setFailedSignature] = useState('');
  const [pendingIndex, setPendingIndex] = useState(0);
  const pendingItems: any[] = pending.data?.items || [];
  const safePendingIndex = pendingItems.length ? Math.min(pendingIndex, pendingItems.length - 1) : 0;
  const activePending = pendingItems[safePendingIndex] || null;

  useEffect(() => {
    if (settings.data && !dirty) setConfig({ mode: 'manual', ...settings.data, apiKey: '' });
  }, [settings.data, dirty]);

  function change(key: string, value: any) {
    setDirty(true);
    setConfig((current: any) => ({ ...current, [key]: value }));
  }

  const passScoreNum = Number(config.passScore);
  const payload = { mode: config.mode || 'manual', passScore: passScoreNum };
  const signature = JSON.stringify(payload);
  const latestSignature = useRef(signature);
  latestSignature.current = signature;

  const save = useMutation({
    mutationFn: (value: any) => api('/api/grading', 'PUT', value),
    onSuccess: (response, body) => {
      client.setQueryData(['grading', sessionId], (old: any) =>
        old ? { ...old, ...response } : response,
      );
      if (latestSignature.current === JSON.stringify(body)) {
        setConfig((old: any) => ({ ...old, ...response, apiKey: '' }));
        setDirty(false);
        setFailedSignature('');
        toast.success(t('common.t011'));
      }
    },
    onError: (error: any, body) => {
      setFailedSignature(JSON.stringify(body));
      toast.error(error.message || t('common.t008'));
    },
  });

  const aiConfigured = !!(
    settings.data?.endpoint &&
    settings.data?.model &&
    (settings.data?.hasKey ||
      settings.data?.provider === 'ollama' ||
      settings.data?.provider === 'custom')
  );

  // 即使 AI 服务尚未配置，也允许先保存「批改方式」与「及格分」，方便下一步再去填写模型 API
  const valid =
    String(config.passScore).trim() !== '' &&
    Number.isInteger(passScoreNum) &&
    passScoreNum >= 1 &&
    passScoreNum <= 100;

  useEffect(() => {
    if (!dirty || !valid || save.isPending || failedSignature === signature) return;
    const timer = window.setTimeout(() => save.mutate(payload), 800);
    return () => window.clearTimeout(timer);
  }, [signature, dirty, valid, save.isPending, failedSignature]);

  return (
    <div className="space-y-5">
      <section className="space-y-2">
        <p className="px-1 text-xs font-medium text-muted-foreground">{t('grading.t020')}</p>
        <div className="overflow-hidden rounded-2xl bg-card px-4 py-1 dark:border dark:border-border sm:px-5">
          <div className="divide-y divide-border/60">
            <div className="flex items-center justify-between gap-3 py-3.5">
              <span className="text-sm font-medium">{t('grading.t021')}</span>
              <Select value={config.mode || 'manual'} onValueChange={value => change('mode', value)}>
                <SelectTrigger variant="inline" aria-label={t('grading.t021')}>
                  <SelectValue>
                    {config.mode === 'ai' ? t('grading.t022') : t('grading.t023')}
                  </SelectValue>
                </SelectTrigger>
                <SelectContent>
                  <SelectItem value="manual">{t('grading.t023')}</SelectItem>
                  <SelectItem value="ai">{t('grading.t022')}</SelectItem>
                </SelectContent>
              </Select>
            </div>
            <div className="flex items-center justify-between gap-3 py-3.5">
              <span className="text-sm font-medium">{t('grading.t024')}</span>
              <NumberValueButton
                label={t('grading.t024')}
                value={Number.isFinite(passScoreNum) && passScoreNum >= 1 ? passScoreNum : 60}
                min={1}
                max={100}
                unit={t('grading.t002')}
                presets={[60, 70, 75, 80, 85, 90]}
                onChange={v => change('passScore', v)}
              />
            </div>
            {config.mode === 'ai' && (
              <button
                type="button"
                onClick={() => {
                  location.hash = '/settings/ai';
                }}
                className="flex w-full items-center justify-between gap-3 py-3.5 text-left transition-opacity active:opacity-70"
              >
                <span className="text-sm font-medium text-foreground">{t('grading.t025')}</span>
                <span className="inline-flex min-w-0 items-center gap-1 text-sm text-muted-foreground">
                  <span className="truncate">
                    {aiConfigured ? settings.data?.model || t('grading.t026') : t('ai.t041')}
                  </span>
                  <ChevronRight className="size-4 shrink-0 text-muted-foreground/70" />
                </span>
              </button>
            )}
          </div>
        </div>
      </section>

      <section className="space-y-2">
        <div className="flex items-center justify-between px-1">
          <p className="text-xs font-medium text-muted-foreground">{t('grading.t027')} <span className="tabular-nums">{pendingItems.length}</span> {t('grading.t028')}</p>
          <div className="flex items-center gap-1">
            {pendingItems.length > 1 && (
              <div className="me-1 inline-flex items-center gap-1">
                <Button
                  variant="ghost"
                  size="icon"
                  className="size-7"
                  aria-label={t('bank.t173')}
                  disabled={safePendingIndex <= 0}
                  onClick={() => setPendingIndex(Math.max(0, safePendingIndex - 1))}
                >
                  <ChevronLeft className="size-4" />
                </Button>
                <span className="text-xs text-muted-foreground tabular-nums">
                  {safePendingIndex + 1} / {pendingItems.length}
                </span>
                <Button
                  variant="ghost"
                  size="icon"
                  className="size-7"
                  aria-label={t('bank.t174')}
                  disabled={safePendingIndex >= pendingItems.length - 1}
                  onClick={() => setPendingIndex(Math.min(pendingItems.length - 1, safePendingIndex + 1))}
                >
                  <ChevronRight className="size-4" />
                </Button>
              </div>
            )}
            <Button variant="ghost" size="sm" className="h-7 px-2 text-xs text-muted-foreground" onClick={() => pending.refetch()}>
              <RefreshCw className="size-3.5" />{t('grading.t029')}</Button>
          </div>
        </div>
        <div className="overflow-hidden rounded-2xl bg-card px-4 dark:border dark:border-border sm:px-5">
          {pending.isLoading ? (
            <div className="flex items-center justify-center gap-2 py-12 text-sm text-muted-foreground">
              <LoaderCircle className="animate-spin" />{t('grading.t030')}</div>
          ) : !activePending ? (
            <Empty className="rounded-none border-0 py-12">
              <EmptyHeader>
                <EmptyMedia variant="icon">
                  <ClipboardCheck />
                </EmptyMedia>
                <EmptyTitle>{t('grading.t031')}</EmptyTitle>
                <EmptyDescription>{t('grading.t032')}</EmptyDescription>
              </EmptyHeader>
            </Empty>
          ) : (
            <PendingReviewCard
              key={activePending.id}
              review={activePending}
              sessionId={sessionId}
              ai={config.mode === 'ai'}
            />
          )}
        </div>
      </section>

      <section className="space-y-2">
        <div className="flex items-center justify-between px-1">
          <p className="text-xs font-medium text-muted-foreground">{t('grading.t033')} <span className="tabular-nums">{gradedItems.length}</span> {t('grading.t028')}</p>
          <Button variant="ghost" size="sm" className="h-7 px-2 text-xs text-muted-foreground" onClick={() => graded.refetch()}>
            <RefreshCw className="size-3.5" />{t('grading.t029')}</Button>
        </div>
        <div className="overflow-hidden rounded-2xl bg-card px-4 dark:border dark:border-border sm:px-5">
          {graded.isLoading ? (
            <div className="flex items-center justify-center gap-2 py-12 text-sm text-muted-foreground">
              <LoaderCircle className="animate-spin" />{t('grading.t034')}</div>
          ) : !gradedItems.length ? (
            <Empty className="rounded-none border-0 py-12">
              <EmptyHeader>
                <EmptyMedia variant="icon">
                  <History />
                </EmptyMedia>
                <EmptyTitle>{t('grading.t035')}</EmptyTitle>
                <EmptyDescription>{t('grading.t036')}</EmptyDescription>
              </EmptyHeader>
            </Empty>
          ) : (
            gradedItems.map((review: any) => <GradedReviewItem key={review.id} review={review} />)
          )}
        </div>
      </section>
    </div>
  );
}
