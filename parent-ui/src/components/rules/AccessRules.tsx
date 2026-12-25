import { t } from '@/i18n';
import type { ReactNode } from 'react';
import { Controller, type UseFormReturn } from 'react-hook-form';
import { Field } from '@/components/ui/field';
import { zoneOptions, type Rules } from '@/schema';
import TimePoints from '@/TimePoints';
import AppDailyLimitsField from '@/AppDailyLimitsField';
import WatchWhitelistField from '@/WatchWhitelistField';
import WeekSchedule from '@/WeekSchedule';
import { Choice } from './RulePrimitives';
import { ListGroup, ListRow } from '@/components/ui/list';

type ScheduleProps = {
  status?: ReactNode;
  id?: string;
  form: UseFormReturn<Rules>;
  c: Rules;
  change: (key: any, value: any) => void;
  toggle: (key: any) => ReactNode;
};

export function ScheduleRules({ id, form, c, change, toggle, status }: ScheduleProps) {
  // Radix 的 SelectItem 不接受空字符串，所以「跟随设备」在控件里用 device 代替
  const zoneChoices = zoneOptions.map(([value, label]) => [value || 'device', label] as [string, string]);
  return (
    <ListGroup id={id} title={t('v4.advancedSchedule')} status={status}>
        <ListRow title={t('rules.t050')}>
          {toggle('allDay')}
        </ListRow>
        {!c.allDay && (
          <>
            <ListRow title={t('rules.t117')}>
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
            </ListRow>
            <div className="py-3.5">
              <WeekSchedule
                value={c.weekSlots}
                onChange={v => change('weekSlots', v)}
                holidayMode={c.holidayMode || 'sunday'}
                onHolidayMode={v => change('holidayMode', v)}
                scheduleMode={c.scheduleMode || 'allow'}
              />
            </div>
          </>
        )}
      <div>
        <TimePoints
          points={c.timePoints}
          exempt={c.exemptWindows}
          onPoints={v => change('timePoints', v)}
          onExempt={v => change('exemptWindows', v)}
        />
      </div>
        <ListRow title={t('rules.t129')}>
          <Choice
            value={c.timezone || 'device'}
            onChange={v => change('timezone', v === 'device' ? '' : v)}
            options={zoneChoices}
            label={t('rules.t129')}
          />
        </ListRow>
    </ListGroup>
  );
}

export function AppGuardRules({
  id,
  form,
  c,
  deviceData,
  appUsageToday,
  supportsLockScreenAudio = false,
  toggle,
  status,
}: Omit<ScheduleProps, 'change'> & {
  deviceData: any;
  appUsageToday?: Record<string, number>;
  supportsLockScreenAudio?: boolean;
}) {
  const missingMonitorPerm =
    !!deviceData?.monitor && !deviceData.monitor.accessibility && !deviceData.monitor.usage;

  return (
    <ListGroup id={id} title={t('v4.advancedAppGuard')} status={status}>
      <Field className="py-3.5">
        <Controller
          name="watchWhitelist"
          control={form.control}
          render={({ field }) => (
            <WatchWhitelistField
              title={t('rules.t125')}
              warning={
                !!(c.watchWhitelist && c.watchWhitelist.length > 0) && missingMonitorPerm ? (
                  <p className="text-xs leading-5 text-status-warning">
                    {t('rules.t126')}
                  </p>
                ) : null
              }
              value={field.value || []}
              onChange={field.onChange}
            />
          )}
        />
      </Field>

      <ListRow title={t('rules.appAccessLabel')}>
        <Controller
          control={form.control}
          name="appAccessMode"
          render={({ field }) => (
            <Choice
              label={t('rules.appAccessLabel')}
              value={field.value || 'none'}
              onChange={v => field.onChange(v)}
              options={[
                ['none', t('rules.appAccessNone')],
                ['blacklist', t('rules.appAccessBlacklist')],
                ['allowlist', t('rules.appAccessAllowlist')],
              ]}
            />
          )}
        />
      </ListRow>

      {c.appAccessMode && c.appAccessMode !== 'none' && (
        <Field className="py-3.5">
          <Controller
            name="restrictedApps"
            control={form.control}
            render={({ field }) => (
              <WatchWhitelistField
                title={
                  c.appAccessMode === 'allowlist'
                    ? t('rules.appAccessAllowlistTitle')
                    : t('rules.appAccessBlacklistTitle')
                }
                warning={
                  <div className="space-y-1">
                    <p className="text-xs leading-5 text-muted-foreground">
                      {c.appAccessMode === 'allowlist'
                        ? t('rules.appAccessAllowlistHint')
                        : t('rules.appAccessBlacklistHint')}
                    </p>
                    {!!(c.restrictedApps && c.restrictedApps.length > 0) && missingMonitorPerm && (
                      <p className="text-xs leading-5 text-status-warning">
                        {t('rules.t126')}
                      </p>
                    )}
                  </div>
                }
                value={field.value || []}
                onChange={field.onChange}
              />
            )}
          />
        </Field>
      )}

      <Field className="py-3.5">
        <Controller
          name="appDailyLimits"
          control={form.control}
          render={({ field }) => (
            <AppDailyLimitsField
              value={field.value || {}}
              usageToday={appUsageToday}
              warning={
                Object.keys(c.appDailyLimits || {}).length > 0 && missingMonitorPerm ? (
                  <p className="text-xs leading-5 text-status-warning">
                    {t('rules.t126')}
                  </p>
                ) : null
              }
              onChange={field.onChange}
            />
          )}
        />
      </Field>

      <ListRow title={t('rules.t123')}>
        {toggle('blockSettingsDuringControl')}
      </ListRow>

      <ListRow title={t('rules.t124')}>
        {toggle('allowQuizUnlock')}
      </ListRow>

      <ListRow title={t('rules.t047')}>
        {toggle('trafficAssistEnabled')}
      </ListRow>

      <ListRow title={t('rules.t048')}>
        {toggle('backgroundAnchorEnabled')}
      </ListRow>

      <ListRow title={t('rules.t128')}>
        {toggle('forceFullscreenGate')}
      </ListRow>

      {supportsLockScreenAudio && (
        <ListRow id="setting-lock-screen-audio" title={t('rules.lockScreenAudio')}>
          {toggle('lockScreenAudioEnabled')}
        </ListRow>
      )}
    </ListGroup>
  );
}
