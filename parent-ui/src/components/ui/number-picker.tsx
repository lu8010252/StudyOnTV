import { useEffect, useRef, useState, type ReactElement } from 'react';
import { ChevronRight } from 'lucide-react';
import { t } from '@/i18n';
import { cn } from '@/lib/utils';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/popover';

export function formatNumberValue(value: number, unit: string, zeroLabel?: string): string {
  if (value === 0 && zeroLabel) return zeroLabel;
  if (!unit) return String(value);
  return unit === '%' ? `${value}%` : `${value} ${unit}`;
}

type Props = {
  value: number;
  onChange: (value: number) => void;
  min: number;
  max: number;
  step?: number;
  unit?: string;
  label: string;
  presets?: number[];
  zeroLabel?: string;
  /** 「不限」一类的关闭档，排在快捷档位最前 */
  off?: { label: string; active: boolean; onSelect: () => void };
  /** 自定义触发器，例如整行可点的 ListRow；默认是数值加右箭头 */
  children?: ReactElement;
};

/** 选数字：快捷档位加自定义输入，全站的数值设置共用。 */
export function NumberPicker({ value, onChange, min, max, step = 1, unit = '', label, presets = [], zeroLabel, off, children }: Props) {
  const [open, setOpen] = useState(false);
  const [draft, setDraft] = useState(String(value));
  useEffect(() => {
    if (open) setDraft(String(value));
  }, [open, value]);

  const applyCustom = () => {
    const parsed = Number(draft);
    const safe = draft.trim() === '' || Number.isNaN(parsed) ? value : parsed;
    const bounded = Math.min(max, Math.max(min, safe));
    const next = step < 1 ? Math.round(bounded * 10) / 10 : Math.round(bounded);
    setDraft(String(next));
    // 关闭档下确认同一个数字也要生效，否则没法用原来的值重新开启
    if (next !== value || off?.active) onChange(next);
    setOpen(false);
  };

  const preset = (key: string, active: boolean, text: string, select: () => void) => (
    <button
      key={key}
      type="button"
      aria-pressed={active}
      onClick={() => {
        if (!active) select();
        setOpen(false);
      }}
      className={cn(
        'min-h-10 rounded-lg border px-2 text-[13px] tabular-nums transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring',
        active ? 'border-transparent bg-primary-soft font-medium text-primary-soft-foreground' : 'border-border/70 text-foreground hover:bg-accent',
      )}
    >
      {text}
    </button>
  );
  const hasPresets = presets.length > 0 || !!off;

  // 点到外面视为确认输入的数字，按 Esc 是放弃
  const discard = useRef(false);
  const handleOpenChange = (nextOpen: boolean) => {
    const discarded = discard.current;
    discard.current = false;
    if (!nextOpen && !discarded && draft.trim() !== '' && draft.trim() !== String(value)) {
      applyCustom();
      return;
    }
    setOpen(nextOpen);
  };

  return (
    <Popover open={open} onOpenChange={handleOpenChange}>
      <PopoverTrigger asChild>
        {children ?? (
          <button
            type="button"
            aria-label={label}
            className="tap-target inline-flex shrink-0 items-center gap-1 rounded-md py-0.5 text-[15px] text-muted-foreground transition-colors hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
          >
            <span className="tabular-nums">{formatNumberValue(value, unit, zeroLabel)}</span>
            <ChevronRight className="size-4 text-muted-foreground/60" />
          </button>
        )}
      </PopoverTrigger>
      <PopoverContent onEscapeKeyDown={() => { discard.current = true; }} align="end" collisionPadding={12} className="w-72 space-y-3 rounded-2xl p-4">
        {hasPresets && (
          <div className="grid grid-cols-3 gap-1.5">
            {off && preset('off', off.active, off.label, off.onSelect)}
            {presets.map(n => preset(String(n), !off?.active && value === n, formatNumberValue(n, unit, zeroLabel), () => onChange(n)))}
          </div>
        )}
        <div className={cn('flex items-center gap-2', hasPresets && 'border-t border-border/60 pt-2.5')}>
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
