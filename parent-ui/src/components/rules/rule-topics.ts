import type { RuleTopicId } from '@/app-route';
import { t } from '@/i18n';
import type { Rules } from '@/schema';

type RuleTopic = {
  id: RuleTopicId;
  title: () => string;
  /** 主题里有什么；还没改动过时显示。 */
  hint: () => string;
  /** 已启用的规则；有内容时代替 hint，家长不点进去也知道哪些在生效。 */
  active: (c: Rules) => string[];
};

const when = (condition: unknown, label: () => string) => (condition ? [label()] : []);

/** 规则按家长会问的问题分组，而不是按「日常 / 进阶」。 */
export const RULE_TOPICS: RuleTopic[] = [
  {
    id: 'when',
    title: () => t('v4.ruleTopicWhen'),
    hint: () => `${t('v4.advancedSchedule')} · ${t('rules.t046')}`,
    active: c => [
      ...when(c.allDay === false, () => (c.scheduleMode === 'allow' ? t('schedule.t014') : t('schedule.t013'))),
      ...when(c.timePoints?.length, () => t('rules.t055')),
      ...when(c.exemptWindows?.length, () => t('rules.t056')),
      ...when(c.restEnabled, () => t('rules.t046')),
    ],
  },
  {
    id: 'apps',
    title: () => t('v4.ruleTopicApps'),
    hint: () => t('v4.advancedAppGuard'),
    active: c => [
      ...when(c.appAccessMode && c.appAccessMode !== 'none', () => t('rules.appAccessLabel')),
      ...when(Object.keys(c.appDailyLimits || {}).length > 0, () => t('rules.appDailyLimitTitle')),
      ...when(c.watchWhitelist?.length, () => t('rules.t057')),
      ...when(c.lockScreenAudioEnabled, () => t('rules.lockScreenAudio')),
      ...when(c.forceFullscreenGate, () => t('rules.t128')),
    ],
  },
  {
    id: 'quiz',
    title: () => t('v4.ruleTopicQuiz'),
    hint: () => `${t('rules.t085')} · ${t('v4.rulesEverydaySection')} · ${t('rules.t095')}`,
    active: c => [
      ...when(c.playMode && c.playMode !== 'round', () => t('rules.t085')),
      ...when(c.typeMixEnabled, () => t('rules.typeMixTitle')),
      ...when(c.learningContent && c.learningContent !== 'quiz', () => t('rules.t095')),
    ],
  },
  {
    id: 'review',
    title: () => t('v4.ruleTopicReview'),
    hint: () => t('rules.t001'),
    active: c => [
      ...when(c.spacedRepetitionEnabled, () => t('rules.t002')),
      ...when(c.memorizeFirst, () => t('rules.t025')),
    ],
  },
  {
    id: 'look',
    title: () => t('v4.ruleTopicLook'),
    hint: () => `${t('rules.t035')} · ${t('feedback.t013')}`,
    active: () => [],
  },
];

export const ruleTopicTitle = (id: RuleTopicId) => RULE_TOPICS.find(topic => topic.id === id)?.title() ?? '';
