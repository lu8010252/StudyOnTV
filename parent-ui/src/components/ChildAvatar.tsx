import { UserRound } from 'lucide-react';
import { cn } from '@/lib/utils';

const COLORS = ['text-avatar-blue', 'text-avatar-amber', 'text-avatar-green', 'text-avatar-rose', 'text-avatar-violet', 'text-avatar-teal'];

/**
 * 孩子头像：统一用线条人像图标，和学习页一致，名字写在旁边，不再从名字里取字。
 * 颜色按档案顺序固定，换了孩子左上角立刻变色，不用读名字也知道现在说的是谁。
 */
export default function ChildAvatar({ index, className }: { index: number; className?: string }) {
  return (
    <span
      aria-hidden="true"
      className={cn(
        'inline-flex size-8 shrink-0 items-center justify-center rounded-full border-[1.5px] border-current',
        COLORS[Math.max(0, index) % COLORS.length],
        className,
      )}
    >
      <UserRound className="size-4" />
    </span>
  );
}
