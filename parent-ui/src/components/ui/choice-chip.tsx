import type { ComponentProps } from 'react';
import { cn } from '@/lib/utils';

/** 单选 / 多选胶囊：全站「选中」统一为浅蓝底 + 蓝字，与 Button 的 selected 变体一致。 */
export function ChoiceChip({ active, className, ...props }: ComponentProps<'button'> & { active: boolean }) {
  return (
    <button
      type="button"
      data-slot="choice-chip"
      className={cn(
        'tap-target inline-flex h-9 shrink-0 items-center gap-1.5 rounded-full border px-3.5 text-sm transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-60',
        active
          ? 'border-transparent bg-primary-soft font-medium text-primary-soft-foreground'
          : 'border-border bg-card text-muted-foreground hover:bg-accent hover:text-foreground',
        className,
      )}
      {...props}
    />
  );
}
