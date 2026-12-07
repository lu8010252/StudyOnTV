import { t } from '@/i18n';
import { useEffect, useState, type ReactNode } from 'react';
import { Controller, type UseFormReturn } from 'react-hook-form';
import { ChevronDown } from 'lucide-react';
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from '@/components/ui/collapsible';
import { Field, FieldContent, FieldDescription, FieldGroup, FieldSet, FieldTitle } from '@/components/ui/field';
import { Textarea } from '@/components/ui/textarea';
import type { Rules } from '@/schema';
import { Choice, FIELD_GROUP_CLASS, NumberValueButton, Panel } from './RulePrimitives';
import QuotaLimitRow from './QuotaLimitRow';

const parseVideoLines = (text: string) =>
  text
    .split('\n')
    .map(s => s.trim())
    .filter(Boolean);

type Props = {
  form: UseFormReturn<Rules>;
  c: Rules;
  supervisionEnabled: boolean;
  change: (key: any, value: any) => void;
  toggle: (key: any) => ReactNode;
  number: (key: any, min: number, max: number) => ReactNode;
};

export default function TaskRulesTab({
  form,
  c,
  supervisionEnabled,
  change,
  toggle,
  number,
}: Props) {
  const [videoText, setVideoText] = useState(() => (c.educationalVideos || []).join('\n'));
  const [videoFocused, setVideoFocused] = useState(false);
  const videosKey = (c.educationalVideos || []).join('\n');
  useEffect(() => {
    if (!videoFocused) setVideoText(videosKey);
  }, [videosKey, videoFocused]);

  const rewardAndQuotaFields = (
    <FieldGroup className={FIELD_GROUP_CLASS}>
      <Field orientation="horizontal" className="items-center justify-between py-3.5">
        <FieldContent>
          <FieldTitle>{t('rules.t052')}</FieldTitle>
        </FieldContent>
        {toggle('difficultyRewardEnabled')}
      </Field>

      {c.difficultyRewardEnabled ? (
        [1, 2, 3, 4, 5].map(star => (
          <Field key={star} orientation="horizontal" className="items-center justify-between py-3.5">
            <FieldContent>
              <FieldTitle>{'★'.repeat(star)} {t('rules.t079')}</FieldTitle>
            </FieldContent>
            <NumberValueButton
              label={star + t('rules.t080')}
              value={Number((c.difficultyRewards as any)?.[star]) || 1}
              min={0.1}
              max={120}
              step={0.1}
              unit={t('common.t024')}
              presets={[0.5, 1, 2, 3, 5, 10]}
              onChange={v => change(`difficultyRewards.${star}`, v)}
            />
          </Field>
        ))
      ) : (
        <Field orientation="horizontal" className="items-center justify-between py-3.5">
          <FieldContent>
            <FieldTitle>{t('rules.t081')}</FieldTitle>
          </FieldContent>
          {number('sessionMinutes', 1, 120)}
        </Field>
      )}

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
    </FieldGroup>
  );

  return (
    <Panel title={t('rules.t084')}>
      <FieldSet className="gap-0">
        <FieldGroup className={FIELD_GROUP_CLASS}>
          <Field orientation="horizontal" className="items-center justify-between py-3.5">
            <FieldContent>
              <FieldTitle>{t('rules.t085')}</FieldTitle>
            </FieldContent>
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
          </Field>

          <Field orientation="horizontal" className="items-center justify-between py-3.5">
            <FieldContent>
              <FieldTitle>
                {c.playMode === 'streak'
                  ? t('rules.t090')
                  : c.playMode === 'count'
                    ? t('rules.t091')
                    : t('rules.t092')}
              </FieldTitle>
            </FieldContent>
            {number('questionsPerRound', 1, 100)}
          </Field>

          <Field orientation="horizontal" className="items-center justify-between py-3.5">
            <FieldContent>
              <FieldTitle>{t('rules.t025')}</FieldTitle>
            </FieldContent>
            {toggle('memorizeFirst')}
          </Field>

          {supervisionEnabled && rewardAndQuotaFields}
        </FieldGroup>
      </FieldSet>

      {!supervisionEnabled && (
        <Collapsible className="border-t border-border/60">
          <CollapsibleTrigger
            type="button"
            className="group flex items-center gap-1.5 py-3.5 text-xs text-muted-foreground transition-colors hover:text-foreground"
          >
            <ChevronDown className="size-3.5" />{t('rules.t093')}</CollapsibleTrigger>
          <CollapsibleContent>{rewardAndQuotaFields}</CollapsibleContent>
        </Collapsible>
      )}

      <Collapsible className="border-t border-border/60">
        <CollapsibleTrigger
          type="button"
          className="group flex items-center gap-1.5 py-3.5 text-xs text-muted-foreground transition-colors hover:text-foreground"
        >
          <ChevronDown className="size-3.5" />{t('rules.t094')}</CollapsibleTrigger>
        <CollapsibleContent>
          <FieldSet className="gap-0">
            <FieldGroup className={FIELD_GROUP_CLASS}>
              <Field orientation="horizontal" className="items-center justify-between py-3.5">
                <FieldContent>
                  <FieldTitle>{t('rules.t095')}</FieldTitle>
                </FieldContent>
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
              </Field>

              {c.learningContent !== 'quiz' && (
                <>
                  <Field orientation="horizontal" className="items-center justify-between py-3.5">
                    <FieldContent>
                      <FieldTitle>{t('rules.t099')}</FieldTitle>
                    </FieldContent>
                    {number('videoMinutes', 1, 30)}
                  </Field>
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

              {supervisionEnabled && (
                <>
                  <Field orientation="horizontal" className="items-center justify-between py-3.5">
                    <FieldContent>
                      <FieldTitle>{t('rules.t102')}</FieldTitle>
                    </FieldContent>
                    {number('dailyFreeMinutes', 0, 120)}
                  </Field>

                  <Field orientation="horizontal" className="items-center justify-between py-3.5">
                    <FieldContent>
                      <FieldTitle>{t('rules.t103')}</FieldTitle>
                    </FieldContent>
                    {number('bootFreeMinutes', 0, 120)}
                  </Field>
                </>
              )}

              {c.bootFreeMinutes > 0 && (
                <Field orientation="horizontal" className="items-center justify-between py-3.5">
                  <FieldContent>
                    <FieldTitle>{t('rules.t104')}</FieldTitle>
                  </FieldContent>
                  {number('bootFreeIntervalMinutes', 0, 1440)}
                </Field>
              )}

              {c.playMode === 'round' && (
                <Field orientation="horizontal" className="items-center justify-between py-3.5">
                  <FieldContent>
                    <FieldTitle>{t('rules.t105')}</FieldTitle>
                  </FieldContent>
                  <Controller
                    name="passRatio"
                    control={form.control}
                    render={({ field }) => (
                      <NumberValueButton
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
                </Field>
              )}

              <Field orientation="horizontal" className="items-center justify-between py-3.5">
                <FieldContent>
                  <FieldTitle>{t('rules.t107')}</FieldTitle>
                </FieldContent>
                {number('wrongReviewSeconds', 0, 300)}
              </Field>

              <Field orientation="horizontal" className="items-center justify-between py-3.5">
                <FieldContent>
                  <FieldTitle>{t('rules.t108')}</FieldTitle>
                </FieldContent>
                {toggle('wrongAnswerNext')}
              </Field>

              <Field orientation="horizontal" className="items-center justify-between py-3.5">
                <FieldContent>
                  <FieldTitle>{t('rules.t042')}</FieldTitle>
                </FieldContent>
                {toggle('shuffleOptions')}
              </Field>

              {supervisionEnabled && (
                <>
                  <Field orientation="horizontal" className="items-center justify-between py-3.5">
                    <FieldContent>
                      <FieldTitle>{t('rules.t043')}</FieldTitle>
                    </FieldContent>
                    {toggle('showCountdown')}
                  </Field>
                  {c.showCountdown && (
                    <Field orientation="horizontal" className="items-center justify-between py-3.5">
                      <FieldContent>
                        <FieldTitle>{t('rules.t109')}</FieldTitle>
                      </FieldContent>
                      <Controller
                        name="countdownPosition"
                        control={form.control}
                        render={({ field }) => (
                          <Choice
                            label={t('rules.t044')}
                            value={field.value}
                            onChange={field.onChange}
                            options={[
                              ['top-right', t('rules.t110')],
                              ['top-left', t('rules.t111')],
                              ['bottom-right', t('rules.t112')],
                              ['bottom-left', t('rules.t113')],
                            ]}
                          />
                        )}
                      />
                    </Field>
                  )}
                </>
              )}

              <Field orientation="horizontal" className="items-center justify-between py-3.5">
                <FieldContent>
                  <FieldTitle>{t('rules.t035')}</FieldTitle>
                </FieldContent>
                {number('fontScale', 75, 200)}
              </Field>
            </FieldGroup>
          </FieldSet>
        </CollapsibleContent>
      </Collapsible>
    </Panel>
  );
}
