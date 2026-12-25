import { t } from '@/i18n';
import { useEffect, useState, type ReactNode } from 'react';
import { Controller, type UseFormReturn } from 'react-hook-form';
import { Field, FieldContent, FieldDescription, FieldTitle } from '@/components/ui/field';
import { Textarea } from '@/components/ui/textarea';
import type { Rules } from '@/schema';
import { Choice } from './RulePrimitives';
import {
  QUESTION_ORDER_OPTIONS,
  questionOrderPatch,
  resolveQuestionOrderMode,
  type QuestionOrderMode,
} from './question-order';
import { ListGroup, ListRow } from '@/components/ui/list';
import { NumberPicker } from '@/components/ui/number-picker';

const parseVideoLines = (text: string) =>
  text
    .split('\n')
    .map(s => s.trim())
    .filter(Boolean);

type SectionProps = {
  status?: ReactNode;
  id?: string;
  form: UseFormReturn<Rules>;
  c: Rules;
  change: (key: any, value: any) => void;
  toggle: (key: any) => ReactNode;
  number: (key: any, min: number, max: number) => ReactNode;
};

export function QuizFlowRules({ id, form, c, change, toggle, number, status }: SectionProps) {
  return (
    <ListGroup id={id} title={`${t('rules.t085')} · ${t('rules.t072')}`} status={status}>
      <ListRow title={t('rules.t085')}>
        <Controller
          name="playMode"
          control={form.control}
          render={({ field }) => (
            <Choice
              value={field.value}
              onChange={field.onChange}
              label={t('rules.t085')}
              options={[
                ['round', t('rules.t086')],
                ['streak', t('rules.t087')],
                ['count', t('rules.t088')],
                ['practice', t('rules.t089')],
              ]}
            />
          )}
        />
      </ListRow>

      {c.playMode === 'round' && (
        <ListRow title={t('rules.t105')}>
          <Controller
            name="passRatio"
            control={form.control}
            render={({ field }) => (
              <NumberPicker
                label={t('rules.t106')}
                value={Number.isFinite(field.value) ? Math.round(Number(field.value) * 100) : 60}
                min={1}
                max={100}
                unit="%"
                presets={[60, 70, 80, 90, 100]}
                onChange={v => field.onChange(v / 100)}
              />
            )}
          />
        </ListRow>
      )}

      <ListRow title={t('rules.t072')}>
        <Choice
          label={t('rules.t072')}
          value={resolveQuestionOrderMode(c)}
          onChange={v => {
            const patch = questionOrderPatch(v as QuestionOrderMode);
            change('wrongFirst', patch.wrongFirst);
            change('newFirst', patch.newFirst);
            change('coverageFirst', patch.coverageFirst);
          }}
          options={QUESTION_ORDER_OPTIONS.map(item => [item.value, t(item.label)])}
        />
      </ListRow>

      <ListRow title={t('rules.t051')}>
        {toggle('childSelectLevel')}
      </ListRow>

      <ListRow title={t('rules.t107')}>
        {number('wrongReviewSeconds', 0, 300)}
      </ListRow>

      <ListRow title={t('rules.t108')}>
        {toggle('wrongAnswerNext')}
      </ListRow>
    </ListGroup>
  );
}

export function LearningContentRules({ id, form, c, change, number }: Omit<SectionProps, 'toggle'>) {
  const [videoText, setVideoText] = useState(() => (c.educationalVideos || []).join('\n'));
  const [videoFocused, setVideoFocused] = useState(false);
  const videosKey = (c.educationalVideos || []).join('\n');
  useEffect(() => {
    if (!videoFocused) setVideoText(videosKey);
  }, [videosKey, videoFocused]);

  return (
    <ListGroup id={id}>
      <ListRow title={t('rules.t095')}>
        <Controller
          name="learningContent"
          control={form.control}
          render={({ field }) => (
            <Choice
              label={t('rules.t095')}
              value={field.value}
              onChange={field.onChange}
              options={[
                ['quiz', t('rules.t096')],
                ['video', t('rules.t097')],
                ['alternate', t('rules.t098')],
              ]}
            />
          )}
        />
      </ListRow>

      {c.learningContent !== 'quiz' && (
        <>
          <ListRow title={t('rules.t099')}>
            {number('videoMinutes', 1, 30)}
          </ListRow>
          <ListRow title={t('rules.t138')}>
            <Controller
              name="videoPlayOrder"
              control={form.control}
              render={({ field }) => (
                <Choice
                  label={t('rules.t138')}
                  value={field.value}
                  onChange={field.onChange}
                  options={[
                    ['sequence', t('rules.t139')],
                    ['random', t('rules.t140')],
                  ]}
                />
              )}
            />
          </ListRow>
          <Field className="py-3.5">
            <FieldContent>
              <FieldTitle>{t('rules.t100')}</FieldTitle>
              <FieldDescription className="text-xs leading-5">{t('rules.t101')}</FieldDescription>
            </FieldContent>
            <Textarea
              aria-label={t('rules.t100')}
              rows={4}
              value={videoText}
              onFocus={() => setVideoFocused(true)}
              onChange={e => {
                const raw = e.target.value;
                setVideoText(raw);
                change('educationalVideos', parseVideoLines(raw));
              }}
              onBlur={e => {
                setVideoFocused(false);
                setVideoText(parseVideoLines(e.target.value).join('\n'));
              }}
            />
          </Field>
        </>
      )}
    </ListGroup>
  );
}
