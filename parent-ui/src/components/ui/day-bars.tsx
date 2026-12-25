import { cn } from '@/lib/utils';

export type DayBar = {
  label: string;
  value: number;
  /** 悬停与读屏用的完整说明 */
  title?: string;
  /** 柱子的底色类名；不传时只有强调的那根用主蓝 */
  tone?: string;
};

/**
 * 按天的柱状图：今天、学情、复习预告共用一种画法。
 * 所有天数一屏放下，不横向滚动——滚动时最近几天反而会藏在右边看不到。
 */
export function DayBars({ bars, highlight, average, onSelect, className }: {
  bars: readonly DayBar[];
  /** 强调哪一根，一般是今天或选中的那天 */
  highlight: number;
  /** 平均值；画成虚线，不用逐根比就知道多还是少 */
  average?: number;
  onSelect?: (index: number) => void;
  className?: string;
}) {
  const max = Math.max(1, ...bars.map(bar => bar.value));
  // 超过一周时数字和日期会挤在一起，只隔天标日期，数值看选中那天的说明
  const dense = bars.length > 7;
  const Column = onSelect ? 'button' : 'div';
  return (
    <div className={className}>
      <div className="relative">
        <div className={cn('flex', dense ? 'gap-0' : 'gap-1')}>
          {bars.map((bar, index) => {
            const active = index === highlight;
            return (
              <Column
                key={`${bar.label}-${index}`}
                title={bar.title}
                {...(onSelect && { type: 'button' as const, 'aria-pressed': active, 'aria-label': bar.title, onClick: () => onSelect(index) })}
                className="min-w-0 flex-1 rounded-lg outline-none focus-visible:ring-2 focus-visible:ring-ring"
              >
                <span className="flex h-28 items-end justify-center">
                  <span
                    className={cn(
                      'block rounded-full transition-[height] duration-500',
                      dense ? 'w-3 sm:w-4' : 'w-5 sm:w-6',
                      bar.value <= 0 ? 'bg-secondary' : bar.tone ?? (active ? 'bg-chart-1' : 'bg-primary-soft'),
                      dense && !active && 'opacity-45',
                    )}
                    style={{ height: bar.value > 0 ? `${Math.max(18, (bar.value / max) * 100)}%` : 6 }}
                  />
                </span>
                <span className={cn('mt-2 block text-center text-xs tabular-nums', active ? 'font-semibold text-foreground' : 'text-muted-foreground')}>
                  {!dense && <span className="block">{bar.value}</span>}
                  <span className={cn('block text-[11px]', dense ? 'flex h-4 justify-center whitespace-nowrap' : 'truncate')}>
                    {!dense || (bars.length - 1 - index) % 3 === 0 ? bar.label : ''}
                  </span>
                </span>
              </Column>
            );
          })}
        </div>
        {average !== undefined && (
          <span aria-hidden="true" className="pointer-events-none absolute inset-x-0 top-0 h-28">
            <span className="absolute inset-x-0 border-t-2 border-dotted border-foreground/45" style={{ bottom: `${(average / max) * 100}%` }} />
          </span>
        )}
      </div>
    </div>
  );
}

/** 图下方对平均线的说明，线型与图中一致。 */
export function AverageNote({ children }: { children: React.ReactNode }) {
  return (
    <p className="mt-3 text-[13px] text-muted-foreground">
      <span aria-hidden="true" className="me-2 inline-block w-5 border-t-2 border-dotted border-foreground/45 align-middle" />
      {children}
    </p>
  );
}
