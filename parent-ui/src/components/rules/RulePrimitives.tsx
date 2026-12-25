import { t } from '@/i18n';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { Controller, type UseFormReturn } from 'react-hook-form';
import { Switch } from '@/components/ui/switch';
import { NumberPicker } from '@/components/ui/number-picker';
import type { Rules } from '@/schema';

export const fieldLabels: Record<string, string> = {
  get supervisionEnabled() { return t('rules.t024'); },
  get memorizeFirst() { return t('rules.t025'); },
  get spacedScope() { return t('rules.t004'); },
  get videoMinutes() { return t('rules.t026'); },
  get dailyFreeMinutes() { return t('rules.t027'); },
  get bootFreeMinutes() { return t('rules.t028'); },
  get bootFreeIntervalMinutes() { return t('rules.t029'); },
  get dailyMinutes() { return t('rules.t030'); },
  get weekendDailyEnabled() { return t('rules.weekendDailyTitle'); },
  get weekendDailyMinutes() { return t('rules.weekendDailyTitle'); },
  get typeMixEnabled() { return t('rules.typeMixTitle'); },
  get questionsPerRound() { return t('rules.t031'); },
  get roundsPerDay() { return t('rules.t032'); },
  get wrongReviewSeconds() { return t('rules.t033'); },
  get wrongAnswerNext() { return t('rules.t034'); },
  get fontScale() { return t('rules.t035'); },
  get restWatchMinutes() { return t('rules.t036'); },
  get restMinutes() { return t('rules.t037'); },
  get sessionMinutes() { return t('rules.t038'); },
  get wrongThreshold() { return t('rules.t039'); },
  get extraQuestions() { return t('rules.t040'); },
  get dailyLimitEnabled() { return t('rules.t041'); },
  get shuffleOptions() { return t('rules.t042'); },
  get showCountdown() { return t('rules.t043'); },
  get countdownPosition() { return t('rules.t044'); },
  get roundsLimitEnabled() { return t('rules.t045'); },
  get restEnabled() { return t('rules.t046'); },
  get trafficAssistEnabled() { return t('rules.t047'); },
  get backgroundAnchorEnabled() { return t('rules.t048'); },
  get lockScreenAudioEnabled() { return t('rules.lockScreenAudio'); },
  get blockSettingsDuringControl() { return t('rules.t049'); },
  get allDay() { return t('rules.t050'); },
  get childSelectLevel() { return t('rules.t051'); },
  get difficultyRewardEnabled() { return t('rules.t052'); },
  get extraEnabled() { return t('rules.t008'); },
  get spacedRepetitionEnabled() { return t('rules.t002'); },
  get newFirst() { return t('rules.t018'); },
  get wrongFirst() { return t('rules.t016'); },
  get coverageFirst() { return t('rules.t053'); },
  get allowQuizUnlock() { return t('rules.t054'); },
  get dailyFreeAfterQuestions() { return t('rules.dailyFreeAfterQuestions'); },
  get autoNextSeconds() { return t('rules.autoNextSeconds'); },
  get soundEffects() { return t('rules.soundEffects'); },
};

const errorNames: Record<string, string> = {
  get timePoints() { return t('rules.t055'); },
  get exemptWindows() { return t('rules.t056'); },
  get watchWhitelist() { return t('rules.t057'); },
  get restrictedApps() { return t('rules.appAccessLabel'); },
  get appDailyLimits() { return t('rules.appDailyLimitTitle'); },
};

const localizeMessage = (message: string) =>
  message
    .replace(/^Number must be greater than or equal to (.+)$/, t('rules.t058'))
    .replace(/^Number must be less than or equal to (.+)$/, t('rules.t059'))
    .replace(/^Number must be greater than (.+)$/, t('rules.t060'))
    .replace(/^Expected number, received nan$/, t('rules.t061'));

/** 把 zod 的嵌套错误拍平成「位置：中文提示」，供页面底部列表和自动保存失败提示共用。 */
export function collectErrorMessages(errors: any) {
  const out: { key: string; text: string }[] = [];
  const walk = (path: (string | number)[], error: any) => {
    if (!error) return;
    if (typeof error.message === 'string' && error.message) {
      const label = path
        .map((part, index) => {
          if (path[0] === 'difficultyRewards' && index === 1) return t('rules.t062', { p1: Number(part) });
          return typeof part === 'number' ? t('rules.t063', { p1: part + 1 }) : errorNames[part] || '';
        })
        .filter(Boolean)
        .join(' ');
      const message = localizeMessage(error.message);
      out.push({ key: path.join('.'), text: label ? label + '：' + message : message });
      return;
    }
    if (Array.isArray(error)) {
      error.forEach((item, index) => walk([...path, index], item));
      return;
    }
    if (typeof error === 'object') {
      const entries = Object.entries(error);
      if (!entries.length) {
        out.push({ key: path.join('.'), text: t('rules.t064') + (path.join('.') || t('common.t007')) });
        return;
      }
      entries.forEach(([key, value]) => walk([...path, key], value));
      return;
    }
    out.push({ key: path.join('.'), text: t('rules.t064') + path.join('.') });
  };
  Object.entries(errors || {}).forEach(([key, error]) => walk([key], error));
  return out;
}

const NUMBER_META: Record<string, { unit?: string; presets?: number[]; zeroLabel?: string }> = {
  questionsPerRound: { get unit() { return t('common.t009'); }, presets: [3, 5, 8, 10, 15, 20] },
  sessionMinutes: { get unit() { return t('common.t024'); }, presets: [5, 10, 15, 20, 30, 45] },
  videoMinutes: { get unit() { return t('common.t024'); }, presets: [3, 5, 10, 15, 20, 30] },
  dailyFreeMinutes: { get unit() { return t('common.t024'); }, presets: [0, 10, 15, 20, 30, 60] },
  bootFreeMinutes: { get unit() { return t('common.t024'); }, presets: [0, 5, 10, 15, 20, 30] },
  bootFreeIntervalMinutes: { get unit() { return t('common.t024'); }, presets: [0, 30, 60, 120, 240, 480] },
  wrongReviewSeconds: { get unit() { return t('rules.t065'); }, presets: [0, 3, 5, 10, 15, 30] },
  fontScale: { unit: '%', presets: [80, 90, 100, 115, 130, 150] },
  restWatchMinutes: { get unit() { return t('common.t024'); }, presets: [15, 20, 30, 45, 60, 90] },
  restMinutes: { get unit() { return t('common.t024'); }, presets: [5, 10, 15, 20, 30, 45] },
  wrongThreshold: { get unit() { return t('common.t009'); }, presets: [1, 2, 3, 5, 8, 10] },
  extraQuestions: { get unit() { return t('common.t009'); }, presets: [1, 2, 3, 5, 8, 10] },
  dailyFreeAfterQuestions: { get unit() { return t('common.t009'); }, presets: [0, 10, 20, 30, 50, 100], get zeroLabel() { return t('rules.off'); } },
  autoNextSeconds: { get unit() { return t('rules.t065'); }, presets: [0, 1, 2, 3, 5, 10], get zeroLabel() { return t('rules.off'); } },
};

/** 规则页数字设置项：统一展示为右箭头弹窗行。 */
export function NumberStepper({
  fieldKey,
  value,
  onChange,
  min,
  max,
  label,
}: {
  fieldKey?: string;
  value: number;
  onChange: (value: number) => void;
  min: number;
  max: number;
  label: string;
}) {
  const meta = (fieldKey && NUMBER_META[fieldKey]) || {};
  return (
    <NumberPicker
      value={value}
      onChange={onChange}
      min={min}
      max={max}
      unit={meta.unit || ''}
      presets={meta.presets}
      zeroLabel={meta.zeroLabel}
      label={label}
    />
  );
}

export function Choice({
  value,
  onChange,
  options,
  label,
}: {
  value: string;
  onChange: (value: string) => void;
  options: [string, string][];
  label?: string;
}) {
  return (
    <Select value={value} onValueChange={onChange}>
      <SelectTrigger variant="inline" aria-label={label} className="min-w-0 max-w-[55vw] sm:max-w-sm">
        <SelectValue>{options.find(([v]) => v === value)?.[1] || t('common.t018')}</SelectValue>
      </SelectTrigger>
      <SelectContent>
        {options.map(([v, t]) => (
          <SelectItem key={v} value={v}>
            {t}
          </SelectItem>
        ))}
      </SelectContent>
    </Select>
  );
}


/** 供日常规则与进阶规则共用的开关与数值行渲染器。 */
export function createRuleControls(
  form: UseFormReturn<Rules>,
  c: Rules,
  change: (key: any, value: any) => void,
) {
  const toggle = (key: any) => (
    <Controller
      name={key}
      control={form.control}
      render={({ field }) => (
        <Switch
          aria-label={fieldLabels[key] || key}
          className="shrink-0"
          checked={!!field.value}
          onCheckedChange={field.onChange}
        />
      )}
    />
  );

  const number = (key: any, min: number, max: number) => {
    const current = Number((c as any)[key]);
    return (
      <NumberStepper
        key={key}
        fieldKey={key}
        value={Number.isFinite(current) ? current : min}
        min={min}
        max={max}
        label={fieldLabels[key] || key}
        onChange={value => change(key, value)}
      />
    );
  };

  return { toggle, number };
}
