import { t } from '@/i18n';
import { formatNumberValue } from '@/components/ui/number-picker';
import { ListRow } from '@/components/ui/list';
import { NumberPicker } from '@/components/ui/number-picker';

type Props = {
  id?: string;
  title: string;
  enabled: boolean;
  value: number;
  unit: string;
  min: number;
  max: number;
  presets: number[];
  offLabel?: string;
  onChange: (enabled: boolean, value?: number) => void;
};

/** 把「开关 + 数值上限」合成一行：整行可点，关闭档显示为「不限」。 */
export default function QuotaLimitRow({ id, title, enabled, value, unit, min, max, presets, offLabel, onChange }: Props) {
  const offText = offLabel || t('rules.t022');
  return (
    <NumberPicker
      label={title}
      value={value}
      unit={unit}
      min={min}
      max={max}
      presets={presets}
      off={{ label: offText, active: !enabled, onSelect: () => onChange(false) }}
      onChange={next => onChange(true, next)}
    >
      <ListRow id={id} title={title} value={enabled ? formatNumberValue(value, unit) : offText} chevron />
    </NumberPicker>
  );
}
