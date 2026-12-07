import { t } from '@/i18n';
import { useEffect, useState, type ReactNode } from 'react';
import { ChevronRight } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/popover';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';

export const FIELD_GROUP_CLASS =
  'gap-0 [&>[data-slot=field]+[data-slot=field]]:border-t [&>[data-slot=field]+[data-slot=field]]:border-border/60';

export const fieldLabels: Record<string, string> = {
  get supervisionEnabled() { return t('rules.t024'); },
  get memorizeFirst() { return t('rules.t025'); },
  get spacedScope() { return t('rules.t004'); },
  get videoMinutes() { return t('rules.t026'); },
  get dailyFreeMinutes() { return t('rules.t027'); },
  get bootFreeMinutes() { return t('rules.t028'); },
  get bootFreeIntervalMinutes() { return t('rules.t029'); },
  get dailyMinutes() { return t('rules.t030'); },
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
};

const errorNames: Record<string, string> = {
  get timePoints() { return t('rules.t055'); },
  get exemptWindows() { return t('rules.t056'); },
  get watchWhitelist() { return t('rules.t057'); },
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
};

function formatNumberValue(value: number, unit: string, zeroLabel?: string): string {
  if (value === 0 && zeroLabel) return zeroLabel;
  if (!unit) return String(value);
  return unit === '%' ? `${value}%` : `${value} ${unit}`;
}

/** 无边框右箭头数值触发器：点击弹出快捷档位与自定义数字输入，行高与开关行保持一致。 */
export function NumberValueButton({
  value,
  onChange,
  min,
  max,
  step = 1,
  unit = '',
  label,
  presets,
  zeroLabel,
}: {
  value: number;
  onChange: (value: number) => void;
  min: number;
  max: number;
  step?: number;
  unit?: string;
  label: string;
  presets?: number[];
  zeroLabel?: string;
}) {
  const [open, setOpen] = useState(false);
  const [draft, setDraft] = useState(String(value));
  useEffect(() => {
    if (open) setDraft(String(value));
  }, [open, value]);

  const clamp = (n: number) => {
    const safe = Number.isNaN(n) ? value : n;
    const bounded = Math.min(max, Math.max(min, safe));
    return step < 1 ? Math.round(bounded * 10) / 10 : Math.round(bounded);
  };

  const applyCustom = () => {
    const next = clamp(draft.trim() === '' ? value : Number(draft));
    setDraft(String(next));
    if (next !== value) onChange(next);
    setOpen(false);
  };

  return (
    <Popover open={open} onOpenChange={setOpen}>
      <PopoverTrigger asChild>
        <button
          type="button"
          aria-label={label}
          className="inline-flex shrink-0 items-center gap-1 py-0.5 text-sm text-muted-foreground transition-opacity hover:text-foreground active:opacity-70"
        >
          <span className="tabular-nums">{formatNumberValue(value, unit, zeroLabel)}</span>
          <ChevronRight className="size-4 text-muted-foreground/70" />
        </button>
      </PopoverTrigger>
      <PopoverContent align="end" collisionPadding={12} className="w-64 space-y-3 rounded-xl p-3">
        {presets && presets.length > 0 && (
          <div className="grid grid-cols-3 gap-1.5">
            {presets.map(preset => {
              const active = value === preset;
              return (
                <button
                  key={preset}
                  type="button"
                  onClick={() => {
                    if (preset !== value) onChange(preset);
                    setOpen(false);
                  }}
                  className={`rounded-lg border px-2 py-1.5 text-xs tabular-nums transition-colors ${
                    active
                      ? 'border-primary bg-primary/10 font-medium text-primary'
                      : 'border-border/70 text-foreground hover:bg-muted/50'
                  }`}
                >
                  {formatNumberValue(preset, unit, zeroLabel)}
                </button>
              );
            })}
          </div>
        )}
        <div
          className={`flex items-center gap-2 ${
            presets && presets.length > 0 ? 'border-t border-border/60 pt-2.5' : ''
          }`}
        >
          <span className="shrink-0 text-xs text-muted-foreground">{t('ai.t037')}</span>
          <Input
            aria-label={t('rules.t023', { p1: label })}
            type="number"
            inputMode={step < 1 ? 'decimal' : 'numeric'}
            min={min}
            max={max}
            step={step}
            value={draft}
            onChange={e => setDraft(e.target.value)}
            onKeyDown={e => {
              if (e.key === 'Enter') {
                e.preventDefault();
                applyCustom();
              }
            }}
            className="h-8 min-w-0 flex-1 text-center tabular-nums"
          />
          {unit && <span className="shrink-0 text-xs text-muted-foreground">{unit}</span>}
          <Button type="button" size="sm" className="h-8 shrink-0 px-2.5 text-xs" onClick={applyCustom}>{t('remote.t023')}</Button>
        </div>
      </PopoverContent>
    </Popover>
  );
}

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
    <NumberValueButton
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
      <SelectTrigger variant="inline" aria-label={label}>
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

/** 后台保活等旧面板使用的行布局；保留与上游相同的 title/note/children 接口。 */
export function Row({
  title,
  note,
  children,
}: {
  title: string;
  note?: string;
  children?: ReactNode;
}) {
  return (
    <div className="flex items-start justify-between gap-4 border-b border-border/60 py-3.5 last:border-0">
      <div className="min-w-0">
        <div className="text-sm font-medium">{title}</div>
        {note && <div className="mt-1 text-xs leading-5 text-muted-foreground">{note}</div>}
      </div>
      {children != null && <div className="shrink-0 min-w-0">{children}</div>}
    </div>
  );
}

export function Panel({
  title,
  description,
  hint,
  children,
  footer,
  status,
}: {
  title: string;
  description?: string;
  hint?: ReactNode;
  children: ReactNode;
  footer?: ReactNode;
  icon?: any;
  status?: ReactNode;
}) {
  return (
    <section className="space-y-2">
      <div className="flex items-center justify-between gap-2 px-1">
        <div className="min-w-0">
          <p className="text-xs font-medium text-muted-foreground">{title}</p>
          {description && <p className="mt-0.5 text-[11px] text-muted-foreground/80">{description}</p>}
        </div>
        <div className="flex shrink-0 items-center gap-2">
          {hint && <span className="text-xs text-muted-foreground">{hint}</span>}
          {status}
        </div>
      </div>
      <div className="overflow-hidden rounded-2xl bg-card dark:border dark:border-border">
        <div className="px-4 py-1 sm:px-5">{children}</div>
        {footer && <div className="flex justify-end gap-2 border-t border-border/60 px-4 py-3">{footer}</div>}
      </div>
    </section>
  );
}
