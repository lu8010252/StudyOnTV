import { LoaderCircle } from 'lucide-react';
import { cn } from '@/lib/utils';

/** 区块级加载占位；按钮内的加载态仍直接用图标。 */
export function LoadingState({ children, className }: { children: React.ReactNode; className?: string }) {
  return (
    <div role="status" className={cn('flex items-center justify-center gap-2 py-12 text-sm text-muted-foreground', className)}>
      <LoaderCircle className="size-4 animate-spin" />
      {children}
    </div>
  );
}
