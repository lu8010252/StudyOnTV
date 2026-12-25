import { cn } from '@/lib/utils';

/** 两三个互斥选项的分段切换；切换页面内容用 Tabs，选项更多时用 Select。 */
export function Segmented<T extends string>({
  value,
  onChange,
  options,
  label,
  stretch = false,
  className,
}: {
  value: T;
  onChange: (value: T) => void;
  options: readonly (readonly [T, string])[];
  label: string;
  /** 占满一行、各项等宽 */
  stretch?: boolean;
  className?: string;
}) {
  return (
    <div role="radiogroup" aria-label={label} className={cn('shrink-0 rounded-full bg-secondary p-1', stretch ? 'flex' : 'inline-flex', className)}>
      {options.map(([id, text]) => (
        <button
          key={id}
          type="button"
          role="radio"
          aria-checked={value === id}
          onClick={() => onChange(id)}
          className={cn(
            'tap-target min-h-8 rounded-full px-3.5 py-1 text-[13px] transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring',
            stretch && 'min-w-0 flex-1',
            value === id ? 'bg-card font-medium text-foreground shadow-xs' : 'text-muted-foreground hover:text-foreground',
          )}
        >
          {text}
        </button>
      ))}
    </div>
  );
}
