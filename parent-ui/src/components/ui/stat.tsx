import type { ComponentProps, ReactNode } from 'react';
import { cn } from '@/lib/utils';
import { Skeleton } from '@/components/ui/skeleton';

/** 一组统计数字，配合 Stat 使用；列数由调用处按内容给。 */
export function StatGroup({ className, ...props }: ComponentProps<'dl'>) {
  return <dl data-slot="stat-group" className={cn('grid gap-x-6 gap-y-4', className)} {...props} />;
}

/** 统计数字：上标签、下数值，单位弱化；传 onClick 时数值可点。 */
export function Stat({
  label,
  value,
  unit,
  tone,
  size = 'lg',
  pending = false,
  onClick,
  children,
}: {
  label: ReactNode;
  value: ReactNode;
  unit?: ReactNode;
  /** 数值文字色，只用于状态 */
  tone?: string;
  size?: 'md' | 'lg';
  pending?: boolean;
  onClick?: () => void;
  /** 数值旁的变化量或操作 */
  children?: ReactNode;
}) {
  const number = (
    <span className="inline-flex items-baseline gap-1">
      <span className={cn('font-semibold leading-none tracking-tight', size === 'lg' ? 'text-[28px]' : 'text-lg', tone)}>{value}</span>
      {unit && <span className="text-xs text-muted-foreground">{unit}</span>}
    </span>
  );
  return (
    <div data-slot="stat" className="min-w-0">
      <dt className="truncate text-xs text-muted-foreground">{label}</dt>
      <dd className={cn('flex flex-wrap items-center gap-x-2 gap-y-1.5 tabular-nums', size === 'lg' ? 'mt-2' : 'mt-1')}>
        {pending ? (
          <Skeleton className="h-7 w-14" />
        ) : onClick ? (
          <button
            type="button"
            onClick={onClick}
            className="tap-target rounded-md text-left transition-opacity hover:opacity-75 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
          >
            {number}
          </button>
        ) : (
          number
        )}
        {!pending && children}
      </dd>
    </div>
  );
}
