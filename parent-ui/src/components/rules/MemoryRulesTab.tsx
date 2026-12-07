import { t } from '@/i18n';
import type { ReactNode } from 'react';
import { Controller, type UseFormReturn } from 'react-hook-form';
import { ClearExtraPoolButton } from '@/components/ClearExtraPoolButton';
import { Field, FieldContent, FieldDescription, FieldGroup, FieldSet, FieldTitle } from '@/components/ui/field';
import type { Rules } from '@/schema';
import { Choice, FIELD_GROUP_CLASS, Panel } from './RulePrimitives';

type Props = {
  form: UseFormReturn<Rules>;
  c: Rules;
  state: any;
  sessionId: number;
  toggle: (key: any) => ReactNode;
  number: (key: any, min: number, max: number) => ReactNode;
};

export default function MemoryRulesTab({
  form,
  c,
  state,
  sessionId,
  toggle,
  number,
}: Props) {
  return (
    <>
      <Panel title={t('rules.t001')}>
        <FieldSet className="gap-0">
          <FieldGroup className={FIELD_GROUP_CLASS}>
            <Field orientation="horizontal" className="items-center justify-between py-3.5">
              <FieldContent>
                <FieldTitle>{t('rules.t002')}</FieldTitle>
              </FieldContent>
              {toggle('spacedRepetitionEnabled')}
            </Field>
            {c.spacedRepetitionEnabled && (
              <>
                <Field orientation="horizontal" className="items-center justify-between py-3.5">
                  <FieldContent>
                    <FieldTitle>{t('rules.t003')}</FieldTitle>
                  </FieldContent>
                  <Controller
                    name="spacedScope"
                    control={form.control}
                    render={({ field }) => (
                      <Choice
                        label={t('rules.t004')}
                        value={field.value || 'all'}
                        onChange={field.onChange}
                        options={[
                          ['all', t('bank.t136')],
                          ['wrong_only', t('rules.t005')],
                        ]}
                      />
                    )}
                  />
                </Field>
                <Field className="py-3">
                  <FieldDescription className="text-xs">{t('rules.t006')} {state?.repetition?.studied || 0} {t('rules.t007')} {state?.repetition?.due || 0} {t('common.t009')}</FieldDescription>
                </Field>
              </>
            )}
            <Field orientation="horizontal" className="items-center justify-between py-3.5">
              <FieldContent>
                <FieldTitle>{t('rules.t008')}</FieldTitle>
              </FieldContent>
              {toggle('extraEnabled')}
            </Field>
            {c.extraEnabled && (
              <>
                <Field orientation="horizontal" className="items-center justify-between py-3.5">
                  <FieldContent>
                    <FieldTitle>{t('rules.t009')}</FieldTitle>
                  </FieldContent>
                  {number('wrongThreshold', 1, 100)}
                </Field>
                <Field orientation="horizontal" className="items-center justify-between py-3.5">
                  <FieldContent>
                    <FieldTitle>{t('rules.t010')}</FieldTitle>
                  </FieldContent>
                  {number('extraQuestions', 1, 100)}
                </Field>
              </>
            )}
            <Field orientation="horizontal" className="items-center justify-between py-3.5">
              <FieldContent>
                <FieldTitle>{t('rules.t011')}</FieldTitle>
                <FieldDescription className="text-xs">{t('devices.t030')} {Number(state?.learning?.extraPool) || 0} {t('common.t009')}</FieldDescription>
              </FieldContent>
              <ClearExtraPoolButton sessionId={sessionId} count={Number(state?.learning?.extraPool) || 0} />
            </Field>
          </FieldGroup>
        </FieldSet>
      </Panel>
      <p className="px-1 text-xs leading-5 text-muted-foreground">{t('rules.t012')}<a className="mx-1 underline underline-offset-4" href="#/settings/speech">{t('rules.t013')}</a>
      </p>
    </>
  );
}
