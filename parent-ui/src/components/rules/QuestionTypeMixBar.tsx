import { t } from '@/i18n';
import { useState } from 'react';
import { Minus, Plus } from 'lucide-react';
import { Field } from '@/components/ui/field';
import { ListRow } from '@/components/ui/list';
import { Switch } from '@/components/ui/switch';
import { QUESTION_TYPES, defaultTypeMixWeights, type QuestionTypeKey } from '@/schema';

const TYPE_META: Record<QuestionTypeKey, { labelKey: string; colorClass: string }> = {
  single: { labelKey: 'automation.t001', colorClass: 'bg-chart-1' },
  multiple: { labelKey: 'automation.t002', colorClass: 'bg-chart-2' },
  boolean: { labelKey: 'automation.t003', colorClass: 'bg-chart-3' },
  text: { labelKey: 'automation.t004', colorClass: 'bg-chart-4' },
  subjective: { labelKey: 'automation.t005', colorClass: 'bg-chart-5' },
};

/** 与设备端 RuntimeLearningPolicy.allocateTypeQuotas 保持一致的最大余数法题数分配。 */
export function allocateTypeQuotas(
  target: number,
  weights: Record<string, number>,
): Record<QuestionTypeKey, number> {
  const result: Record<QuestionTypeKey, number> = {
    single: 0,
    multiple: 0,
    boolean: 0,
    text: 0,
    subjective: 0,
  };
  if (target <= 0) return result;
  const active = QUESTION_TYPES.map((key, order) => ({
    key,
    order,
    weight: Math.max(0, Math.round(Number(weights[key]) || 0)),
  })).filter(item => item.weight > 0);
  const totalWeight = active.reduce((sum, item) => sum + item.weight, 0);
  if (totalWeight <= 0) return result;

  let assigned = 0;
  const remainders = active.map(item => {
    const exact = (target * item.weight) / totalWeight;
    const floor = Math.floor(exact);
    result[item.key] = floor;
    assigned += floor;
    return { key: item.key, weight: item.weight, order: item.order, rem: exact - floor };
  });

  remainders.sort((a, b) => b.rem - a.rem || b.weight - a.weight || a.order - b.order);
  const left = Math.max(0, target - assigned);
  for (let i = 0; i < Math.min(left, remainders.length); i++) {
    result[remainders[i].key] += 1;
  }
  return result;
}

export default function QuestionTypeMixBar({
  enabled,
  questionsPerRound,
  weights,
  bankCounts,
  onToggle,
  onWeightsChange,
}: {
  enabled: boolean;
  questionsPerRound: number;
  weights: Record<string, number>;
  bankCounts?: Record<string, number>;
  onToggle: (enabled: boolean) => void;
  onWeightsChange: (next: Record<string, number>) => void;
}) {
  const [selected, setSelected] = useState<QuestionTypeKey | null>(null);
  const target = Math.max(1, Math.round(Number(questionsPerRound) || 5));

  const safeWeights: Record<QuestionTypeKey, number> = {
    single: Number.isFinite(Number(weights?.single)) ? Math.min(10, Math.max(0, Math.round(Number(weights.single)))) : defaultTypeMixWeights.single,
    multiple: Number.isFinite(Number(weights?.multiple)) ? Math.min(10, Math.max(0, Math.round(Number(weights.multiple)))) : defaultTypeMixWeights.multiple,
    boolean: Number.isFinite(Number(weights?.boolean)) ? Math.min(10, Math.max(0, Math.round(Number(weights.boolean)))) : defaultTypeMixWeights.boolean,
    text: Number.isFinite(Number(weights?.text)) ? Math.min(10, Math.max(0, Math.round(Number(weights.text)))) : defaultTypeMixWeights.text,
    subjective: Number.isFinite(Number(weights?.subjective)) ? Math.min(10, Math.max(0, Math.round(Number(weights.subjective)))) : defaultTypeMixWeights.subjective,
  };

  const totalWeight = QUESTION_TYPES.reduce((sum, key) => sum + safeWeights[key], 0);
  const quotas = allocateTypeQuotas(target, safeWeights);

  const toggleSelect = (key: QuestionTypeKey) => {
    setSelected(prev => (prev === key ? null : key));
  };

  const adjustWeight = (key: QuestionTypeKey, delta: number) => {
    const nextVal = Math.min(10, Math.max(0, safeWeights[key] + delta));
    if (nextVal === safeWeights[key]) return;
    onWeightsChange({ ...safeWeights, [key]: nextVal });
  };

  const selectedWeight = selected ? safeWeights[selected] : 0;
  const selectedPct = selected && totalWeight > 0 ? Math.round((selectedWeight / totalWeight) * 100) : 0;
  const selectedQuota = selected ? quotas[selected] : 0;
  const selectedBankCount = selected && bankCounts ? Number(bankCounts[selected] ?? 0) : undefined;

  return (
    <Field id="setting-type-mix" className="scroll-mt-20 gap-0 py-0">
      <ListRow title={t('rules.typeMixTitle')}>
        <Switch
          aria-label={t('rules.typeMixTitle')}
          className="shrink-0"
          checked={enabled}
          onCheckedChange={onToggle}
        />
      </ListRow>

      {enabled && (
        <div className="space-y-3 pb-3.5">
          {totalWeight > 0 ? (
            <div
              className="flex h-3 w-full gap-0.5 overflow-hidden rounded-full bg-secondary"
              role="group"
              aria-label={t('rules.typeMixTitle')}
            >
              {QUESTION_TYPES.map(key => {
                const w = safeWeights[key];
                if (w <= 0) return null;
                const active = selected === key;
                const dimmed = selected !== null && !active;
                return (
                  <button
                    key={key}
                    type="button"
                    aria-label={t(TYPE_META[key].labelKey)}
                    aria-pressed={active}
                    onClick={() => toggleSelect(key)}
                    style={{ width: `${(w / totalWeight) * 100}%` }}
                    className={`h-full min-w-[10px] transition-all duration-200 ${TYPE_META[key].colorClass} ${
                      dimmed ? 'opacity-40' : 'opacity-100'
                    }`}
                  />
                );
              })}
            </div>
          ) : (
            <div className="rounded-lg bg-secondary/70 px-3 py-2 text-xs text-muted-foreground">
              {t('rules.typeMixAllZero')}
            </div>
          )}

          <div className="flex flex-wrap gap-1.5">
            {QUESTION_TYPES.map(key => {
              const w = safeWeights[key];
              const q = quotas[key];
              const active = selected === key;
              const missingInBank = bankCounts !== undefined && w > 0 && Number(bankCounts[key] ?? 0) === 0;
              return (
                <button
                  key={key}
                  type="button"
                  onClick={() => toggleSelect(key)}
                  className={`inline-flex items-center gap-1.5 rounded-lg border px-2.5 py-1 text-xs transition-colors ${
                    active
                      ? 'border-primary bg-primary/10 font-medium text-foreground'
                      : w === 0
                        ? 'border-border/60 bg-transparent text-muted-foreground/70 hover:text-foreground'
                        : 'border-border/70 bg-background/60 text-foreground hover:bg-muted/50'
                  }`}
                >
                  <span
                    className={`size-2 shrink-0 rounded-full ${
                      w > 0 ? TYPE_META[key].colorClass : 'bg-muted-foreground/30'
                    }`}
                  />
                  <span>{t(TYPE_META[key].labelKey)}</span>
                  <span className="tabular-nums text-muted-foreground">
                    {w === 0 ? t('rules.typeMixOff') : `${q}${t('common.t009')}`}
                  </span>
                  {missingInBank && (
                    <span className="text-[11px] text-status-warning">
                      {t('rules.typeMixNoBank')}
                    </span>
                  )}
                </button>
              );
            })}
          </div>

          {selected && (
            <div className="flex items-center justify-between gap-3 rounded-xl bg-secondary/70 px-3 py-2">
              <div className="min-w-0">
                <div className="flex items-center gap-1.5 text-xs font-medium text-foreground">
                  <span className={`size-2 shrink-0 rounded-full ${TYPE_META[selected].colorClass}`} />
                  <span>{t(TYPE_META[selected].labelKey)}</span>
                </div>
                <div className="mt-0.5 text-[11px] text-muted-foreground tabular-nums">
                  {selectedWeight === 0
                    ? t('rules.typeMixOffDetail')
                    : selectedQuota > 0
                      ? t('rules.typeMixSummary', { p1: selectedQuota, p2: selectedPct })
                      : t('rules.typeMixLow', { p1: selectedPct })}
                  {selectedBankCount === 0 && selectedWeight > 0 && (
                    <span className="ml-1.5 text-status-warning">
                      {t('rules.typeMixNoBank')}
                    </span>
                  )}
                </div>
              </div>
              <div className="flex shrink-0 items-center gap-1">
                <button
                  type="button"
                  aria-label="-"
                  disabled={selectedWeight <= 0}
                  onClick={() => adjustWeight(selected, -1)}
                  className="inline-flex size-8 items-center justify-center rounded-lg border border-border/80 bg-card text-foreground transition-colors hover:bg-accent disabled:opacity-35"
                >
                  <Minus className="size-3.5" />
                </button>
                <span className="w-7 text-center text-sm font-medium tabular-nums">
                  {selectedWeight}
                </span>
                <button
                  type="button"
                  aria-label="+"
                  disabled={selectedWeight >= 10}
                  onClick={() => adjustWeight(selected, 1)}
                  className="inline-flex size-8 items-center justify-center rounded-lg border border-border/80 bg-card text-foreground transition-colors hover:bg-accent disabled:opacity-35"
                >
                  <Plus className="size-3.5" />
                </button>
              </div>
            </div>
          )}
        </div>
      )}
    </Field>
  );
}
