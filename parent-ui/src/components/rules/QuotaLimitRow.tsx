import { t } from '@/i18n';
import { useEffect, useState } from 'react';
import { ChevronRight } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Field } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/popover';

type Props = {
  title: string;
  enabled: boolean;
  value: number;
  unit: string;
  min: number;
  max: number;
  presets: number[];
  onChange: (enabled: boolean, value?: number) => void;
};

/** 合并「开关 + 数值上限」为单行下拉选择，支持不限、快捷档位与自定义数字输入。 */
export default function QuotaLimitRow({
  title,
  enabled,
  value,
  unit,
  min,
  max,
  presets,
  onChange,
}: Props) {
  const [open, setOpen] = useState(false);
  const [draft, setDraft] = useState(String(value));

  useEffect(() => {
    if (open) setDraft(String(value));
  }, [open, value]);

  const applyCustom = () => {
    const n = Number(draft);
    const clamped = Number.isNaN(n) || draft.trim() === '' ? value : Math.min(max, Math.max(min, Math.round(n)));
    setDraft(String(clamped));
    onChange(true, clamped);
    setOpen(false);
  };

  return (
    <Field orientation="horizontal" className="items-center justify-between py-0">
      <Popover open={open} onOpenChange={setOpen}>
        <PopoverTrigger asChild>
          <button
            type="button"
            aria-label={title}
            className="flex w-full items-center justify-between gap-3 py-3.5 text-left transition-opacity active:opacity-70"
          >
            <span className="text-sm font-medium text-foreground">{title}</span>
            <span className="inline-flex shrink-0 items-center gap-1 text-sm">
              <span className={enabled ? 'tabular-nums text-muted-foreground' : 'text-muted-foreground'}>
                {enabled ? `${value} ${unit}` : t('rules.t022')}
              </span>
              <ChevronRight className="size-4 text-muted-foreground/70" />
            </span>
          </button>
        </PopoverTrigger>
        <PopoverContent align="end" collisionPadding={12} className="w-64 space-y-3 rounded-xl p-3">
          <div className="grid grid-cols-3 gap-1.5">
            <button
              type="button"
              onClick={() => {
                onChange(false);
                setOpen(false);
              }}
              className={`rounded-lg border px-2 py-1.5 text-xs transition-colors ${
                !enabled
                  ? 'border-primary bg-primary/10 font-medium text-primary'
                  : 'border-border/70 text-foreground hover:bg-muted/50'
              }`}
            >{t('rules.t022')}</button>
            {presets.map(preset => {
              const active = enabled && value === preset;
              return (
                <button
                  key={preset}
                  type="button"
                  onClick={() => {
                    onChange(true, preset);
                    setOpen(false);
                  }}
                  className={`rounded-lg border px-2 py-1.5 text-xs tabular-nums transition-colors ${
                    active
                      ? 'border-primary bg-primary/10 font-medium text-primary'
                      : 'border-border/70 text-foreground hover:bg-muted/50'
                  }`}
                >
                  {preset} {unit}
                </button>
              );
            })}
          </div>
          <div className="flex items-center gap-2 border-t border-border/60 pt-2.5">
            <span className="shrink-0 text-xs text-muted-foreground">{t('ai.t037')}</span>
            <Input
              aria-label={t('rules.t023', { p1: title })}
              type="number"
              inputMode="numeric"
              min={min}
              max={max}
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
            <span className="shrink-0 text-xs text-muted-foreground">{unit}</span>
            <Button type="button" size="sm" className="h-8 shrink-0 px-2.5 text-xs" onClick={applyCustom}>{t('remote.t023')}</Button>
          </div>
        </PopoverContent>
      </Popover>
    </Field>
  );
}
