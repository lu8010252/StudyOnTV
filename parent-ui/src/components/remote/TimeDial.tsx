import type { ReactNode } from 'react';

const RADIUS = 51;
const LENGTH = 2 * Math.PI * RADIUS;

/** 今日时长表盘：浅蓝是已用，深蓝是还能用，余下的底环是还没赚到的额度。 */
export default function TimeDial({
  used,
  left,
  limit,
  full = false,
  label,
  children,
}: {
  used: number;
  left: number;
  limit: number | null;
  /** 不限时一类没有额度可言的状态，整圈点亮 */
  full?: boolean;
  label: string;
  children: ReactNode;
}) {
  const total = Math.max(limit ?? 0, used + left, 1);
  const usedPart = full ? 0 : Math.min(1, Math.max(0, used) / total);
  const reached = full ? 1 : Math.min(1, usedPart + Math.max(0, left) / total);
  const arc = (part: number, className: string) =>
    part > 0 && (
      <circle cx="60" cy="60" r={RADIUS} strokeLinecap="round" className={className} strokeDasharray={`${part * LENGTH} ${LENGTH}`} />
    );
  return (
    <div role="img" aria-label={label} className="relative size-48 shrink-0">
      <svg viewBox="0 0 120 120" className="size-full -rotate-90" fill="none" strokeWidth="11" aria-hidden="true">
        <circle cx="60" cy="60" r={RADIUS} className="stroke-secondary" />
        {/* 已用叠在上层，先垫一层卡片色，圆头衔接处才不会透出下面的深蓝 */}
        {reached > usedPart && arc(reached, 'stroke-chart-1')}
        {arc(usedPart, 'stroke-card')}
        {arc(usedPart, 'stroke-chart-1/35')}
      </svg>
      <div className="absolute inset-0 flex flex-col items-center justify-center text-center" aria-hidden="true">{children}</div>
    </div>
  );
}
