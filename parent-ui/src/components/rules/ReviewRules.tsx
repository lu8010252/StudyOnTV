import { t } from '@/i18n';
import type { ReactNode } from 'react';
import { Controller, type UseFormReturn } from 'react-hook-form';
import { Field, FieldDescription } from '@/components/ui/field';
import type { Rules } from '@/schema';
import { Choice } from './RulePrimitives';
import { ListGroup, ListRow } from '@/components/ui/list';

type Props = {
  status?: ReactNode;
  id?: string;
  form: UseFormReturn<Rules>;
  c: Rules;
  state: any;
  toggle: (key: any) => ReactNode;
  number: (key: any, min: number, max: number) => ReactNode;
};

export default function ReviewRules({
  id,
  form,
  c,
  state,
  toggle,
  number,
  status,
}: Props) {
  return (
    <>
      <ListGroup id={id} title={t('rules.t001')} status={status}>
        <ListRow title={t('rules.t002')}>
          {toggle('spacedRepetitionEnabled')}
        </ListRow>
        {c.spacedRepetitionEnabled && (
          <>
            <ListRow title={t('rules.t003')}>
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
            </ListRow>
            <Field className="py-3">
              <FieldDescription className="text-xs">{t('rules.t006')} {state?.repetition?.studied || 0} {t('rules.t007')} {state?.repetition?.due || 0} {t('common.t009')}</FieldDescription>
            </Field>
          </>
        )}
        <ListRow title={t('rules.t025')}>
          {toggle('memorizeFirst')}
        </ListRow>
        <ListRow title={t('rules.t008')}>
          {toggle('extraEnabled')}
        </ListRow>
        {c.extraEnabled && (
          <>
            <ListRow title={t('rules.t009')}>
              {number('wrongThreshold', 1, 100)}
            </ListRow>
            <ListRow title={t('rules.t010')}>
              {number('extraQuestions', 1, 100)}
            </ListRow>
          </>
        )}
      </ListGroup>
    </>
  );
}
