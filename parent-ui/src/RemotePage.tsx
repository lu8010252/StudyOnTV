import { t } from '@/i18n';
import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { api } from './api';
import RemoteActionDialog, { type CustomRemoteAction } from './components/remote/RemoteActionDialog';
import ReminderDialog from './components/remote/ReminderDialog';
import DictationDialog from './components/remote/DictationDialog';
import RemoteSummaryCard from './components/remote/RemoteSummaryCard';
import TodayTodoList, { permissionIssues } from './components/remote/TodayTodoList';
import WeekPractice from './components/remote/WeekPractice';
import PageColumns from './components/PageColumns';
import { Button } from '@/components/ui/button';
import { FieldDescription } from '@/components/ui/field';
import { ListGroup, ListRow } from '@/components/ui/list';

const fmt = (seconds: number) => {
  const minutes = Math.ceil(seconds / 60);
  if (minutes >= 60) {
    const h = Math.floor(minutes / 60);
    const m = minutes % 60;
    return m ? `${t('remote.hoursOnly', { p1: h })}${t('remote.t114', { p1: m })}` : t('remote.hoursOnly', { p1: h });
  }
  return t('keepalive.t010', { p1: minutes });
};

const reasonText: Record<string, string> = {
  get quota() { return t('remote.t115'); },
  get rounds() { return t('remote.t116'); },
  get schedule() { return t('remote.t117'); },
  get timeup() { return t('remote.t118'); },
  get rest() { return t('remote.t119'); },
  get feedback() { return t('remote.t120'); },
  get app_restricted() { return t('rules.appAccessLabel'); },
  get ''() { return t('remote.t121'); },
};

export default function RemotePage({
  state,
  sessionId,
  device,
  update,
  localOnly,
}: {
  state: any;
  sessionId: number;
  device?: any;
  update?: any;
  localOnly?: boolean;
}) {
  const client = useQueryClient();
  const reviews = useQuery({
    queryKey: ['reviews', sessionId],
    queryFn: () => api('/api/reviews'),
    refetchInterval: 15000,
  });
  const liveDeviceQuery = useQuery({
    queryKey: ['device', sessionId],
    queryFn: () => api('/api/device'),
    initialData: device,
    refetchInterval: 5000,
  });
  const liveDevice = liveDeviceQuery.data ?? device;
  const pendingCount = reviews.data?.items?.length || 0;
  const history = useQuery({
    queryKey: ['history', sessionId],
    queryFn: () => api('/api/history?days=7'),
  });
  const todayRecord = history.data?.items?.[0];
  const todayAccuracy =
    Number(todayRecord?.answered) > 0 && Number.isFinite(Number(todayRecord?.accuracy))
      ? Math.round(Number(todayRecord.accuracy))
      : null;
  const learning = state?.learning;
  const study = state?.study || {};
  const supervisionEnabled = state?.config?.supervisionEnabled !== false;
  const override = learning?.override;

  const [now, setNow] = useState(Date.now());
  const [base, setBase] = useState({ at: Date.now(), left: 0 });
  useEffect(() => {
    setBase({ at: Date.now(), left: override?.remainingSeconds || 0 });
  }, [override?.remainingSeconds, override?.at]);
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);
  const left = Math.max(0, base.left - Math.max(0, Math.floor((now - base.at) / 1000)));

  const switchMode = useMutation({
    mutationFn: (patch: Record<string, any>) =>
      // 只提交要改的字段：整份提交会把别处刚改的规则盖回旧值
      api('/api/config', 'PUT', patch),
    onSuccess: (result, patch) => {
      client.setQueryData(['state', sessionId], (old: any) =>
        old ? { ...old, config: result.config } : old,
      );
      client.invalidateQueries({ queryKey: ['state', sessionId] });
      if ('supervisionEnabled' in patch) {
        toast.success(
          patch.supervisionEnabled ? t('remote.t122') : t('remote.t123'),
        );
      } else {
        toast.success(t('remote.t124'));
      }
    },
    onError: (error: any) => toast.error(error.message),
  });

  const run = useMutation({
    mutationFn: (body: { action: string; minutes?: number; label: string; untilShutdown?: boolean }) =>
      api('/api/remote', 'POST', {
        action: body.action,
        minutes: body.minutes || 0,
        untilShutdown: body.untilShutdown || false,
      }),
    onSuccess: (result, body) => {
      client.setQueryData(['state', sessionId], (old: any) =>
        old ? { ...old, learning: result.learning } : old,
      );
      client.invalidateQueries({ queryKey: ['state', sessionId] });
      if (body.action === 'credit' && (body.minutes || 0) > 0 && result?.learning?.reason === 'schedule') {
        toast.info(t('remote.creditSavedSchedule', { p1: body.minutes || 0 }));
      } else {
        toast.success(body.label);
      }
    },
    onError: (error: any) => toast.error(error.message),
  });
  const go = (action: string, minutes: number, label: string) => run.mutate({ action, minutes, label });
  const mode = override?.mode as 'unlock' | 'lock' | 'indefinite' | undefined;
  const untilShutdown = mode === 'unlock' && override?.untilShutdown === true;

  const [adjustSign, setAdjustSign] = useState(1);
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [reminderOpen, setReminderOpen] = useState(false);
  const [dictationOpen, setDictationOpen] = useState(false);
  const [custom, setCustom] = useState<CustomRemoteAction | null>(null);
  const dictationQuery = useQuery({
    queryKey: ['dictation', sessionId],
    queryFn: () => api('/api/runtime-ext/parent/dictation'),
    refetchInterval: dictationOpen ? false : 15000,
    retry: false,
  });
  const dictationActive = !!dictationQuery.data?.state && dictationQuery.data.state !== 'idle';

  function submitCustom() {
    const minutes = Number(custom?.minutes);
    if (!custom) return;
    if (custom.mode === 'unlock' && custom.untilShutdown) {
      run.mutate({ action: 'unlock', minutes: 0, untilShutdown: true, label: t('remote.t125') });
      setCustom(null);
      return;
    }
    if (custom.mode === 'credit') {
      if (!Number.isInteger(minutes) || minutes < 1 || minutes > 480) {
        return toast.error(t('remote.t126'));
      }
      go(
        'credit',
        minutes * adjustSign,
        adjustSign > 0 ? t('remote.t127', { p1: minutes }) : t('remote.t128', { p1: minutes }),
      );
      setCustom(null);
      return;
    }
    if (
      custom.mode !== 'indefinite' &&
      (!Number.isInteger(minutes) || minutes < 1 || minutes > (custom.mode === 'unlock' ? 1440 : 10080))
    ) {
      return toast.error(custom.mode === 'unlock' ? t('remote.t129') : t('remote.t130'));
    }
    go(
      custom.mode,
      minutes,
      custom.mode === 'unlock' ? t('remote.t131', { p1: fmt(minutes * 60) }) : t('remote.t132', { p1: fmt(minutes * 60) }),
    );
    setCustom(null);
  }

  if (!learning) return <FieldDescription className="py-16 text-center">{t('remote.t133')}</FieldDescription>;
  const used = Number(learning.usedMinutes || 0);
  const limit =
    learning.todayLimitMinutes === null
      ? null
      : Number(learning.todayLimitMinutes ?? state.config?.dailyMinutes ?? 40);
  const blocked = supervisionEnabled && (mode === 'lock' || (!mode && !learning.free && !!learning.reason));
  const unlimited = !supervisionEnabled || mode === 'indefinite';
  const remaining = mode ? left : (learning.remainingSeconds || 0) + (learning.freeQuotaSeconds || 0);
  const open = (action: 'unlock' | 'lock') => setCustom({ mode: action, minutes: '30' });
  const quickStudy = !!(state.config?.memorizeFirst || state.config?.spacedRepetitionEnabled);
  const statusLabel =
    mode === 'indefinite'
      ? t('remote.t134')
      : mode === 'unlock'
        ? t('remote.t135')
        : mode === 'lock'
          ? t('remote.t136')
          : learning.free
            ? t('remote.t028')
            : reasonText[learning.reason] || t('remote.t121');

  return (
    <>
      <PageColumns
        main={
          <>
            <RemoteSummaryCard
              className="order-1"
              supervisionEnabled={supervisionEnabled}
              quickStudy={quickStudy}
              questionCount={state?.questions}
              study={study}
              learning={learning}
              config={state.config}
              mode={mode}
              statusLabel={statusLabel}
              used={used}
              limit={limit}
              blocked={blocked}
              unlimited={unlimited}
              untilShutdown={untilShutdown}
              remaining={remaining}
              pending={run.isPending}
              switching={switchMode.isPending}
              onCancelOverride={() => go('cancel', 0, t('remote.t143'))}
              onOpenUnlock={() => open('unlock')}
              onOpenLock={() => open('lock')}
              onOpenCredit={() => {
                setAdjustSign(1);
                setCustom({ mode: 'credit', minutes: '15' });
              }}
              onOpenReminder={() => setReminderOpen(true)}
              onOpenDictation={() => setDictationOpen(true)}
              dictationActive={dictationActive}
              onEnableQuickStudy={() =>
                switchMode.mutate({ memorizeFirst: true, spacedRepetitionEnabled: true })
              }
            />
            <WeekPractice
              className="order-3"
              days={history.data?.items || []}
              answered={Number(study.todayAnswered) || 0}
              accuracy={todayAccuracy}
            />
          </>
        }
        aside={
          <>
            <TodayTodoList
              className={permissionIssues(liveDevice, supervisionEnabled).length > 0 ? 'order-first' : 'order-2'}
              supervisionEnabled={supervisionEnabled}
              pendingReviews={pendingCount}
              questionCount={state?.questions}
              device={liveDevice}
              update={update}
              localOnly={localOnly}
            />
            {/* 管控中时提醒在表盘卡片里；纯学习模式没有那排操作，单独给一行入口 */}
            {(!supervisionEnabled || !mode) && <ListGroup className="order-4">
              {!supervisionEnabled && (
                <>
                  <ListRow title={t('reminder.entryTitle')} hint={t('reminder.entryHint')} onClick={() => setReminderOpen(true)} />
                  <ListRow title={t('dictation.actionBtn')} onClick={() => setDictationOpen(true)} />
                </>
              )}
              {supervisionEnabled && !mode && (confirmOpen ? (
              <div role="alert" className="flex flex-wrap items-center justify-between gap-2 py-3">
                <div className="min-w-0 flex-1 space-y-0.5">
                  <div className="text-sm font-medium text-destructive">{t('remote.t151')}</div>
                  <div className="text-xs text-muted-foreground">{t('remote.t152')}</div>
                </div>
                <div className="flex shrink-0 items-center gap-1.5">
                  <Button size="sm" variant="ghost" disabled={run.isPending} onClick={() => setConfirmOpen(false)}>
                    {t('common.t001')}
                  </Button>
                  <Button
                    size="sm"
                    variant="destructive"
                    disabled={run.isPending}
                    onClick={() => {
                      go('indefinite', 0, t('remote.t134'));
                      setConfirmOpen(false);
                    }}
                  >
                    {t('remote.t153')}
                  </Button>
                </div>
              </div>
              ) : (
                <ListRow title={t('remote.t147')} disabled={run.isPending} onClick={() => setConfirmOpen(true)} />
              ))}
            </ListGroup>}
          </>
        }
      />

      <RemoteActionDialog
        custom={custom}
        isTv={device?.flavor === 'tv'}
        adjustSign={adjustSign}
        balanceMinutes={Math.ceil(((learning.remainingSeconds || 0) + (learning.freeQuotaSeconds || 0)) / 60)}
        pending={run.isPending}
        onChangeCustom={setCustom}
        onChangeAdjustSign={setAdjustSign}
        onSubmit={submitCustom}
      />
      <ReminderDialog open={reminderOpen} onOpenChange={setReminderOpen} />
      <DictationDialog open={dictationOpen} onOpenChange={setDictationOpen} sessionId={sessionId} />
    </>
  );
}
