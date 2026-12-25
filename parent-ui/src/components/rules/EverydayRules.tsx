import { t } from '@/i18n';
import type { ReactNode } from 'react';
import type { Rules } from '@/schema';
import QuestionTypeMixBar from './QuestionTypeMixBar';
import { Choice } from './RulePrimitives';
import { ListGroup, ListRow } from '@/components/ui/list';

export function QuizExperienceRules({
  c,
  typeCounts,
  change,
  toggle,
  number,
}: {
  c: Rules;
  typeCounts?: Record<string, number>;
  change: (key: any, value: any) => void;
  toggle: (key: any) => ReactNode;
  number: (key: any, min: number, max: number) => ReactNode;
}) {
  return (
    <ListGroup title={t('v4.rulesEverydaySection')}>
      <QuestionTypeMixBar
        enabled={!!c.typeMixEnabled}
        questionsPerRound={Number(c.questionsPerRound) || 5}
        weights={c.typeMixWeights || {}}
        bankCounts={typeCounts}
        onToggle={v => change('typeMixEnabled', v)}
        onWeightsChange={next => change('typeMixWeights', next)}
      />

      <ListRow title={t('rules.t042')}>
        {toggle('shuffleOptions')}
      </ListRow>

      <ListRow id="setting-auto-next" title={t('rules.autoNextSeconds')}>
        {number('autoNextSeconds', 0, 30)}
      </ListRow>

      <ListRow id="setting-sound-effects" title={t('rules.soundEffects')}>
        {toggle('soundEffects')}
      </ListRow>

      <ListRow id="setting-auto-read" title={t('speech.autoReadModeLabel')}>
        <Choice
          label={t('speech.autoReadModeLabel')}
          value={c.autoRead ? 'auto' : 'manual'}
          onChange={v => change('autoRead', v === 'auto')}
          options={[
            ['manual', t('speech.autoReadManual')],
            ['auto', t('speech.autoReadImmediate')],
          ]}
        />
      </ListRow>

      {c.autoRead && (
        <ListRow title={t('speech.t064')}>
          <Choice
            label={t('speech.t064')}
            value={c.readScope || 'question'}
            onChange={v => change('readScope', v)}
            options={[
              ['question', t('speech.t033')],
              ['questionOptions', t('speech.t034')],
              ['questionOptionsAnswer', t('speech.t035')],
            ]}
          />
        </ListRow>
      )}
    </ListGroup>
  );
}

export function RestRules({
  c,
  toggle,
  number,
}: {
  c: Rules;
  toggle: (key: any) => ReactNode;
  number: (key: any, min: number, max: number) => ReactNode;
}) {
  return (
    <ListGroup id="setting-rest">
      <ListRow title={t('rules.t046')}>
        {toggle('restEnabled')}
      </ListRow>
      {c.restEnabled && (
        <>
          <ListRow title={t('rules.t121')}>
            {number('restWatchMinutes', 1, 480)}
          </ListRow>
          <ListRow title={t('rules.t122')}>
            {number('restMinutes', 1, 120)}
          </ListRow>
        </>
      )}
    </ListGroup>
  );
}
