import type { ReactNode } from 'react';
import { t } from '@/i18n';
import { cn } from '@/lib/utils';
import { LEARNING_STYLES, type Rules } from '@/schema';

type Style = Rules['learningStyle'];

const QUESTION = 'fill-foreground';
const TEXT = 'fill-muted-foreground';
const LINE = 'fill-none stroke-muted-foreground';

/** 四种样式的缩略图，画的是答题页的排法。光看名字想不出样子，所以用图选。 */
const STYLES: Record<Style, { label: () => string; art: ReactNode }> = {
  lines: {
    label: () => t('rules.styleLines'),
    art: (
      <>
        <rect className="fill-card" width="96" height="54" />
        <rect className={QUESTION} x="9" y="11" width="46" height="4" rx="2" />
        {[[9, 24], [50, 24], [9, 37], [50, 37]].map(([x, y]) => <rect key={`${x}-${y}`} className={LINE} x={x} y={y} width="37" height="9" rx="2.5" />)}
      </>
    ),
  },
  split: {
    label: () => t('rules.styleSplit'),
    art: (
      <>
        <rect className="fill-muted" width="96" height="54" />
        <rect className={QUESTION} x="9" y="20" width="30" height="4" rx="2" />
        <rect className={QUESTION} x="9" y="28" width="20" height="4" rx="2" />
        <rect className="fill-card" x="48" y="7" width="41" height="11" rx="3" />
        {[11, 23, 33, 43].map(y => <rect key={y} className={TEXT} x="53" y={y} width="18" height="3" rx="1.5" />)}
        <path className={LINE} d="M50 29.5h37M50 39.5h37" />
      </>
    ),
  },
  cards: {
    label: () => t('rules.styleCards'),
    art: (
      <>
        <rect className="fill-muted-foreground/40" width="96" height="54" />
        <rect className={QUESTION} x="9" y="10" width="46" height="4" rx="2" />
        {[[9, 23], [50, 23], [9, 37], [50, 37]].map(([x, y]) => <rect key={`${x}-${y}`} className="fill-card" x={x} y={y} width="37" height="11" rx="3" />)}
      </>
    ),
  },
  book: {
    label: () => t('rules.styleBook'),
    art: (
      <>
        <rect className="fill-card" width="96" height="54" />
        <text className={QUESTION} x="9" y="17" fontFamily="Songti SC, serif" fontSize="11" fontWeight="600">文 Aa</text>
        {[[9, 24], [52, 24], [9, 38], [52, 38]].map(([x, y]) => (
          <g key={`${x}-${y}`}>
            <circle className={LINE} cx={x + 4} cy={y + 3} r="3.5" />
            <rect className={TEXT} x={x + 11} y={y + 2} width="16" height="2.5" rx="1.25" />
            <path className={LINE} d={`M${x} ${y + 9.5}h35`} />
          </g>
        ))}
      </>
    ),
  },
};

export default function LearningStylePicker({ value, onChange }: { value: Style; onChange: (value: Style) => void }) {
  return (
    <div role="group" aria-label={t('rules.learningStyle')} className="grid w-full max-w-xl grid-cols-2 gap-3 py-1 sm:grid-cols-4">
      {LEARNING_STYLES.map(style => (
        <button
          key={style}
          type="button"
          aria-pressed={value === style}
          onClick={() => onChange(style)}
          className="group flex min-w-0 flex-col gap-1.5 rounded-lg text-left outline-none"
        >
          <svg
            viewBox="0 0 96 54"
            aria-hidden="true"
            className={cn(
              'w-full rounded-lg outline-1 outline-border transition-[outline-color] group-focus-visible:outline-2 group-focus-visible:outline-ring',
              value === style && 'outline-2 outline-foreground',
            )}
          >
            {STYLES[style].art}
          </svg>
          <span className={cn('text-sm text-muted-foreground', value === style && 'font-medium text-foreground')}>{STYLES[style].label()}</span>
        </button>
      ))}
    </div>
  );
}
