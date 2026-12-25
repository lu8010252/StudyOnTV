import { t } from '@/i18n';
import { useEffect, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { ChevronRight } from 'lucide-react';
import { FieldError } from '@/components/ui/field';
import { SaveStatus } from '@/components/ui/save-status';
import { api } from './api';
import QuotaLimitRow from './components/rules/QuotaLimitRow';
import { Choice, createRuleControls } from './components/rules/RulePrimitives';
import { AppGuardRules, ScheduleRules } from './components/rules/AccessRules';
import { QuizExperienceRules, RestRules } from './components/rules/EverydayRules';
import ExtraTimeRules from './components/rules/ExtraTimeRules';
import { LearningContentRules, QuizFlowRules } from './components/rules/QuizFlowRules';
import ReviewRules from './components/rules/ReviewRules';
import { RULE_TOPICS } from './components/rules/rule-topics';
import { useRulesForm } from './components/rules/useRulesForm';
import type { RuleTopicId } from './app-route';
import ChildDisplaySettings from './components/settings/ChildDisplaySettings';
import PraisePhrasesSettings from './components/settings/PraisePhrasesSettings';
import { normalizeRules, type Rules } from './schema';
import PageColumns from './components/PageColumns';
import { Segmented } from '@/components/ui/segmented';
import { ListGroup, ListRow, ListFocusContext } from '@/components/ui/list';
import { NumberPicker } from '@/components/ui/number-picker';

type RulesMode = 'earn' | 'goal' | 'study';
type GoalPace = 'batch' | 'once';

function inferGoalPace(rules: Rules): GoalPace {
  const target = Number(rules.dailyFreeAfterQuestions) || 0;
  if (target <= 0) return 'batch';
  return Number(rules.questionsPerRound) >= Math.min(100, target) ? 'once' : 'batch';
}

/** 规则：首页是和孩子的基本约定，其余按主题下钻；所有主题共用同一份自动保存的表单。 */
export default function RulesPage({
  state,
  sessionId,
  device,
  switchingChild = false,
  topic,
  onOpenTopic,
  navSeq,
  focusAnchor,
  onAnchorFocused,
}: {
  state: any;
  sessionId: number;
  device?: any;
  switchingChild?: boolean;
  topic: RuleTopicId | null;
  onOpenTopic: (topic: RuleTopicId) => void;
  navSeq: number;
  focusAnchor?: string;
  onAnchorFocused?: () => void;
}) {
  const [goalPace, setGoalPace] = useState<GoalPace>(() => inferGoalPace(normalizeRules(state?.config)));
  const { form, c, change, saveState, errors } = useRulesForm({
    state,
    sessionId,
    switchingChild,
    onRemoteReset: normalized => setGoalPace(inferGoalPace(normalized)),
  });

  const deviceQuery = useQuery({
    queryKey: ['device', sessionId],
    queryFn: () => api('/api/device'),
    enabled: !device,
  });
  const deviceData = device ?? deviceQuery.data;

  useEffect(() => {
    if (!focusAnchor) return;
    const timer = window.setTimeout(() => {
      document.getElementById(focusAnchor)?.scrollIntoView({ behavior: 'smooth', block: 'center' });
      onAnchorFocused?.();
    }, 160);
    return () => window.clearTimeout(timer);
  }, [focusAnchor, navSeq, onAnchorFocused]);

  const { toggle, number } = createRuleControls(form, c, change);

  const supervisionEnabled = c.supervisionEnabled !== false;
  const mode: RulesMode = !supervisionEnabled
    ? 'study'
    : Number(c.dailyFreeAfterQuestions) > 0
      ? 'goal'
      : 'earn';

  const selectMode = (next: RulesMode) => {
    if (next === 'study') {
      change('supervisionEnabled', false);
      return;
    }
    if (next === 'earn') {
      change('supervisionEnabled', true);
      change('dailyFreeAfterQuestions', 0);
      return;
    }
    change('supervisionEnabled', true);
    if (!(Number(c.dailyFreeAfterQuestions) > 0)) {
      change('dailyFreeAfterQuestions', 20);
      setGoalPace(Number(c.questionsPerRound) >= 20 ? 'once' : 'batch');
    } else {
      setGoalPace(inferGoalPace(c));
    }
  };

  const selectGoalPace = (next: GoalPace) => {
    setGoalPace(next);
    const target = Math.max(1, Number(c.dailyFreeAfterQuestions) || 20);
    if (next === 'once') {
      const synced = Math.min(100, target);
      if (Number(c.questionsPerRound) !== synced) change('questionsPerRound', synced);
    } else if (Number(c.questionsPerRound) >= target && target > 1) {
      change('questionsPerRound', Math.min(5, target - 1));
    }
  };

  const roundLabel =
    c.playMode === 'streak'
      ? t('rules.t090')
      : c.playMode === 'count'
        ? t('rules.t091')
        : t('rules.t092');

  const rewardRow = (
    <ListRow title={t('rules.t081')}>
      {c.difficultyRewardEnabled ? (
        <button
          type="button"
          onClick={() => document.getElementById('setting-extra-time')?.scrollIntoView({ behavior: 'smooth', block: 'center' })}
          className="inline-flex shrink-0 items-center gap-1 text-xs text-muted-foreground transition-colors hover:text-foreground"
        >
          <span>{t('v4.rulesDifficultyManaged')}</span>
          <ChevronRight className="size-3.5 text-muted-foreground/70" />
        </button>
      ) : (
        number('sessionMinutes', 1, 120)
      )}
    </ListRow>
  );

  const dailyLimitRow = (
    <>
      <QuotaLimitRow
        title={t('rules.t082')}
        enabled={!!c.dailyLimitEnabled}
        value={Number.isFinite(Number(c.dailyMinutes)) ? Number(c.dailyMinutes) : 40}
        unit={t('common.t024')}
        min={1}
        max={480}
        presets={[20, 30, 40, 60, 90]}
        onChange={(enabled, val) => {
          change('dailyLimitEnabled', enabled);
          if (val !== undefined) change('dailyMinutes', val);
        }}
      />
      {c.dailyLimitEnabled && (
        <QuotaLimitRow
          id="setting-weekend-daily"
          title={t('rules.weekendDailyTitle')}
          enabled={!!c.weekendDailyEnabled}
          value={Number.isFinite(Number(c.weekendDailyMinutes)) ? Number(c.weekendDailyMinutes) : 60}
          unit={t('common.t024')}
          min={1}
          max={480}
          presets={[40, 60, 90, 120, 180]}
          offLabel={t('rules.weekendSameAsWeekday')}
          onChange={(enabled, val) => {
            change('weekendDailyEnabled', enabled);
            if (val !== undefined) change('weekendDailyMinutes', val);
          }}
        />
      )}
    </>
  );

  const status = <SaveStatus state={saveState} />;
  const errorList = errors.length > 0 && (
    <div className="space-y-2">
      {errors.map(item => (
        <FieldError key={item.key}>{item.text}</FieldError>
      ))}
    </div>
  );

  if (topic) {
    const activeChild = (state?.children || []).find((child: any) => child.id === state?.activeChild || child.active);
    return (
      <ListFocusContext.Provider value={focusAnchor ?? ''}>
        <div className="rules-form mx-auto max-w-3xl space-y-5">
          {topic === 'when' && (
            <>
              <ScheduleRules id="setting-adv-time" form={form} c={c} change={change} toggle={toggle} status={status} />
              {mode !== 'study' && <RestRules c={c} toggle={toggle} number={number} />}
            </>
          )}
          {topic === 'apps' && (
            <AppGuardRules
              id="setting-adv-guard"
              form={form}
              c={c}
              deviceData={deviceData}
              appUsageToday={state?.appUsageToday}
              supportsLockScreenAudio={deviceData?.flavor !== 'tv' && (state?.config == null || 'lockScreenAudioEnabled' in state.config)}
              toggle={toggle}
              status={status}
            />
          )}
          {topic === 'quiz' && (
            <>
              <QuizFlowRules id="setting-adv-quiz" form={form} c={c} change={change} toggle={toggle} number={number} status={status} />
              <QuizExperienceRules c={c} typeCounts={state?.questionTypeCounts} change={change} toggle={toggle} number={number} />
              <LearningContentRules id="setting-adv-rare" form={form} c={c} change={change} number={number} />
            </>
          )}
          {topic === 'review' && (
            <ReviewRules id="setting-adv-memory" form={form} c={c} state={state} toggle={toggle} number={number} status={status} />
          )}
          {topic === 'look' && (
            <ChildDisplaySettings sessionId={sessionId} state={state} childName={activeChild?.name}>
              <PraisePhrasesSettings sessionId={sessionId} state={state} />
            </ChildDisplaySettings>
          )}
          {errorList}
        </div>
      </ListFocusContext.Provider>
    );
  }

  return (
    <PageColumns
      main={
        <>
          <ListGroup id="setting-rules-mode" title={t('rules.t084')} status={status}>
            <ListRow title={t('remote.t140')}>
              <Choice
                label={t('remote.t140')}
                value={mode}
                onChange={v => selectMode(v as RulesMode)}
                options={[
                  ['earn', t('v4.rulesModeEarn')],
                  ['goal', t('v4.rulesModeGoal')],
                  ['study', t('v4.rulesModeStudyOnly')],
                ]}
              />
            </ListRow>

            {mode === 'earn' && (
              <>
                <ListRow title={roundLabel}>
                  {number('questionsPerRound', 1, 100)}
                </ListRow>
                {rewardRow}
                {dailyLimitRow}
                <QuotaLimitRow
                  title={t('rules.t083')}
                  enabled={!!c.roundsLimitEnabled}
                  value={Number.isFinite(Number(c.roundsPerDay)) ? Number(c.roundsPerDay) : 3}
                  unit={t('common.t010')}
                  min={1}
                  max={100}
                  presets={[1, 2, 3, 5, 8]}
                  onChange={(enabled, val) => {
                    change('roundsLimitEnabled', enabled);
                    if (val !== undefined) change('roundsPerDay', val);
                  }}
                />
              </>
            )}

            {mode === 'goal' && (
              <>
                <ListRow id="setting-daily-free-questions" title={t('rules.dailyFreeAfterQuestions')}>
                  <NumberPicker
                    label={t('rules.dailyFreeAfterQuestions')}
                    value={Math.max(1, Number(c.dailyFreeAfterQuestions) || 20)}
                    min={1}
                    max={500}
                    unit={t('common.t009')}
                    presets={[10, 15, 20, 30, 50]}
                    onChange={v => {
                      change('dailyFreeAfterQuestions', v);
                      if (goalPace === 'once') {
                        change('questionsPerRound', Math.min(100, Math.max(1, v)));
                      }
                    }}
                  />
                </ListRow>

                <ListRow title={t('v4.rulesGoalPaceLabel')}>
                  <Segmented
                    label={t('v4.rulesGoalPaceLabel')}
                    value={goalPace}
                    onChange={selectGoalPace}
                    options={[
                      ['batch', t('v4.rulesGoalPaceBatch')],
                      ['once', t('v4.rulesGoalPaceOnce')],
                    ]}
                  />
                </ListRow>

                {goalPace === 'batch' && (
                  <>
                    <ListRow title={roundLabel}>
                      {number('questionsPerRound', 1, 100)}
                    </ListRow>
                    {rewardRow}
                  </>
                )}

                {dailyLimitRow}
              </>
            )}

            {mode === 'study' && (
              <ListRow title={roundLabel}>
                {number('questionsPerRound', 1, 100)}
              </ListRow>
            )}
          </ListGroup>

          <ExtraTimeRules c={c} change={change} toggle={toggle} number={number} />
          {errorList}
        </>
      }
      aside={
        <ListGroup title={t('v4.rulesMoreTitle')}>
          {RULE_TOPICS.map(({ id, title, hint, active }) => {
            const activeRules = active(c);
            return (
              <ListRow
                key={id}
                onClick={() => onOpenTopic(id)}
                title={title()}
                hint={activeRules.length ? t('v4.rulesTopicActive', { p1: activeRules.join('、') }) : hint()}
              />
            );
          })}
        </ListGroup>
      }
    />
  );
}
