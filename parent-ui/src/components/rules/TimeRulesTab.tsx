import { t } from '@/i18n';
import type { ReactNode } from 'react';
import { Controller, type UseFormReturn } from 'react-hook-form';
import { ChevronDown, Clock3 } from 'lucide-react';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Field, FieldContent, FieldGroup, FieldSet, FieldTitle } from '@/components/ui/field';
import { zoneOptions, type Rules } from '@/schema';
import TimePoints from '@/TimePoints';
import WatchWhitelistField from '@/WatchWhitelistField';
import WeekSchedule from '@/WeekSchedule';
import { Choice, FIELD_GROUP_CLASS, Panel } from './RulePrimitives';

type Props = {
  form: UseFormReturn<Rules>;
  c: Rules;
  supervisionEnabled: boolean;
  deviceData: any;
  change: (key: any, value: any) => void;
  toggle: (key: any) => ReactNode;
  number: (key: any, min: number, max: number) => ReactNode;
};

export default function TimeRulesTab({
  form,
  c,
  supervisionEnabled,
  deviceData,
  change,
  toggle,
  number,
}: Props) {
  // Radix 的 SelectItem 不接受空字符串，所以「跟随设备」在控件里用 device 代替
  const zoneChoices = zoneOptions.map(([value, label]) => [value || 'device', label] as [string, string]);

  return (
    <>
      {!supervisionEnabled && (
        <Alert>
          <Clock3 />
          <AlertDescription className="flex flex-wrap items-center gap-3">
            <span>{t('rules.t114')}</span>
            <Button
              type="button"
              size="sm"
              variant="outline"
              className="ms-auto"
              onClick={() => change('supervisionEnabled', true)}
            >{t('rules.t115')}</Button>
          </AlertDescription>
        </Alert>
      )}
      <div className={supervisionEnabled ? 'space-y-5' : 'space-y-5 opacity-65'}>
        <Panel title={t('rules.t116')}>
          <FieldSet className="gap-0">
            <FieldGroup className={FIELD_GROUP_CLASS}>
              <Field orientation="horizontal" className="items-center justify-between py-3.5">
                <FieldContent>
                  <FieldTitle>{t('rules.t050')}</FieldTitle>
                </FieldContent>
                {toggle('allDay')}
              </Field>
              {!c.allDay && (
                <>
                  <Field orientation="horizontal" className="items-center justify-between py-3.5">
                    <FieldContent>
                      <FieldTitle>{t('rules.t117')}</FieldTitle>
                    </FieldContent>
                    <Controller
                      control={form.control}
                      name="scheduleMode"
                      render={({ field }) => (
                        <Choice
                          label={t('rules.t118')}
                          value={field.value || 'allow'}
                          onChange={v => field.onChange(v)}
                          options={[
                            ['allow', t('rules.t119')],
                            ['control', t('rules.t120')],
                          ]}
                        />
                      )}
                    />
                  </Field>
                  <WeekSchedule
                    value={c.weekSlots}
                    onChange={v => change('weekSlots', v)}
                    holidayMode={c.holidayMode || 'sunday'}
                    onHolidayMode={v => change('holidayMode', v)}
                    scheduleMode={c.scheduleMode || 'allow'}
                  />
                </>
              )}
              <Field orientation="horizontal" className="items-center justify-between py-3.5">
                <FieldContent>
                  <FieldTitle>{t('rules.t046')}</FieldTitle>
                </FieldContent>
                {toggle('restEnabled')}
              </Field>
              {c.restEnabled && (
                <>
                  <Field orientation="horizontal" className="items-center justify-between py-3.5">
                    <FieldContent>
                      <FieldTitle>{t('rules.t121')}</FieldTitle>
                    </FieldContent>
                    {number('restWatchMinutes', 1, 480)}
                  </Field>
                  <Field orientation="horizontal" className="items-center justify-between py-3.5">
                    <FieldContent>
                      <FieldTitle>{t('rules.t122')}</FieldTitle>
                    </FieldContent>
                    {number('restMinutes', 1, 120)}
                  </Field>
                </>
              )}
              <Field orientation="horizontal" className="items-center justify-between py-3.5">
                <FieldContent>
                  <FieldTitle>{t('rules.t123')}</FieldTitle>
                </FieldContent>
                {toggle('blockSettingsDuringControl')}
              </Field>
              <Field orientation="horizontal" className="items-center justify-between py-3.5">
                <FieldContent>
                  <FieldTitle>{t('rules.t124')}</FieldTitle>
                </FieldContent>
                {toggle('allowQuizUnlock')}
              </Field>
              <Field className="py-3.5">
                <Controller
                  name="watchWhitelist"
                  control={form.control}
                  render={({ field }) => (
                    <WatchWhitelistField
                      title={t('rules.t125')}
                      warning={
                        !!(c.watchWhitelist && c.watchWhitelist.length > 0) &&
                        deviceData?.monitor &&
                        !deviceData.monitor.accessibility &&
                        !deviceData.monitor.usage ? (
                          <p className="text-xs leading-5 text-amber-600 dark:text-amber-400">{t('rules.t126')}</p>
                        ) : null
                      }
                      value={field.value || []}
                      onChange={field.onChange}
                    />
                  )}
                />
              </Field>
            </FieldGroup>
            <details className="group border-t border-border/60">
              <summary className="flex cursor-pointer list-none items-center gap-1.5 py-3.5 text-xs text-muted-foreground transition-colors hover:text-foreground [&::-webkit-details-marker]:hidden">
                <ChevronDown className="size-3.5" />{t('rules.t127')}</summary>
              <FieldGroup className={FIELD_GROUP_CLASS}>
                <Field orientation="horizontal" className="items-center justify-between py-3.5">
                  <FieldContent>
                    <FieldTitle>{t('rules.t047')}</FieldTitle>
                  </FieldContent>
                  {toggle('trafficAssistEnabled')}
                </Field>
                <Field orientation="horizontal" className="items-center justify-between py-3.5">
                  <FieldContent>
                    <FieldTitle>{t('rules.t048')}</FieldTitle>
                  </FieldContent>
                  {toggle('backgroundAnchorEnabled')}
                </Field>
                <Field orientation="horizontal" className="items-center justify-between py-3.5">
                  <FieldContent>
                    <FieldTitle>{t('rules.t128')}</FieldTitle>
                  </FieldContent>
                  {toggle('forceFullscreenGate')}
                </Field>
                <Field orientation="horizontal" className="items-center justify-between py-3.5">
                  <FieldContent>
                    <FieldTitle>{t('rules.t129')}</FieldTitle>
                  </FieldContent>
                  <Choice
                    value={c.timezone || 'device'}
                    onChange={v => change('timezone', v === 'device' ? '' : v)}
                    options={zoneChoices}
                    label={t('rules.t129')}
                  />
                </Field>
              </FieldGroup>
            </details>
          </FieldSet>
        </Panel>
        <Panel title={t('rules.t130')}>
          <TimePoints
            points={c.timePoints}
            exempt={c.exemptWindows}
            onPoints={v => change('timePoints', v)}
            onExempt={v => change('exemptWindows', v)}
          />
        </Panel>
      </div>
    </>
  );
}
