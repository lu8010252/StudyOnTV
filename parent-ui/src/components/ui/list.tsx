import { createContext, useContext, useEffect, useState, type ComponentProps, type ReactNode } from 'react';
import { ChevronRight } from 'lucide-react';
import { cn } from '@/lib/utils';

/** 当前要定位的锚点；折叠行据此自动展开，避免锚点落在收起的内容里。 */
export const ListFocusContext = createContext('');

export type RowTone = 'default' | 'primary' | 'warning' | 'destructive';

const TITLE_TONE: Record<RowTone, string> = {
  default: 'text-foreground',
  primary: 'text-primary',
  warning: 'text-status-warning',
  destructive: 'text-destructive',
};

// 卡片左右留白由分组统一给，行的悬停底色用伪元素铺满整张卡片，分隔线仍与文字对齐
const ROW_HOVER =
  'relative isolate w-full text-left outline-none before:absolute before:inset-y-0 before:-inset-x-5 before:-z-10 before:transition-colors hover:before:bg-accent/50 active:before:bg-accent before:rounded-lg focus-visible:before:ring-2 focus-visible:before:ring-inset focus-visible:before:ring-ring disabled:pointer-events-none disabled:opacity-60';

function RowText({ title, hint, tone = 'default' }: { title: ReactNode; hint?: ReactNode; tone?: RowTone }) {
  return (
    <span className="min-w-0 flex-1">
      <span className={cn('block text-[15px] font-medium leading-6', TITLE_TONE[tone])}>
        {title}
      </span>
      {hint && <span className="block break-words text-[13px] leading-5 text-muted-foreground">{hint}</span>}
    </span>
  );
}

const RowChevron = ({ open }: { open?: boolean }) => (
  <ChevronRight aria-hidden="true" className={cn('-ms-2 size-4 shrink-0 text-muted-foreground/60 transition-transform', open && 'rotate-90')} />
);

/** 分组标题的唯一样式；内容不是列表、不能直接用 ListGroup 的卡片单独引用它。 */
export function GroupTitle({ className, ...props }: ComponentProps<'h3'>) {
  return <h3 className={cn('min-w-0 truncate text-base font-semibold text-foreground', className)} {...props} />;
}

/** 分组：标题在卡片外，右侧 hint 放数量、状态或轻量操作；全站的列表与设置都用它承载。 */
export function ListGroup({
  id,
  title,
  hint,
  status,
  footer,
  divided = true,
  className,
  children,
}: {
  id?: string;
  title?: ReactNode;
  hint?: ReactNode;
  status?: ReactNode;
  footer?: ReactNode;
  divided?: boolean;
  className?: string;
  children: ReactNode;
}) {
  return (
    <section id={id} className={cn('min-w-0 space-y-2.5', id && 'scroll-mt-20', className)}>
      {(title || hint) && (
        <div className="flex min-h-5 items-center justify-between gap-2 px-1">
          <GroupTitle>{title}</GroupTitle>
          <div className="flex shrink-0 items-center gap-2 text-xs text-muted-foreground">
            {hint}
            {status}
          </div>
        </div>
      )}
      <div className="surface overflow-hidden">
        <div className={cn('px-5', divided && 'divide-y divide-border/60')}>{children}</div>
        {footer && (
          <div className="flex flex-wrap justify-end gap-2 border-t border-border/60 px-5 py-3">{footer}</div>
        )}
      </div>
      {/* 没有标题行时状态放卡片下方，否则空标题行会在卡片上方留出一截空白 */}
      {!title && !hint && status && <div className="flex justify-end px-1 text-xs">{status}</div>}
    </section>
  );
}

type ListRowProps = Omit<ComponentProps<'button'>, 'title' | 'value'> & {
  title: ReactNode;
  hint?: ReactNode;
  /** 标题语气：主操作、需要留意或危险操作 */
  tone?: RowTone;
  /** 右侧的只读值；需要放控件时用 children */
  value?: ReactNode;
  chevron?: boolean;
  stacked?: boolean;
  open?: boolean;
};

/**
 * 一行：标题加说明、右侧的值或控件；传 onClick 则整行可点并带右箭头。
 * 故意不提供图标位：标题已经说清是什么，再配图标只是把同一件事说两遍。
 */
export function ListRow({
  id,
  title,
  hint,
  tone = 'default',
  value,
  children,
  onClick,
  chevron,
  stacked = false,
  open,
  className,
  ref,
  ...props
}: ListRowProps) {
  const hasControl = children !== null && children !== undefined && children !== false;
  const layout = cn(
    'flex min-h-14 gap-3 py-3',
    id && 'scroll-mt-20',
    stacked ? 'flex-col items-stretch sm:flex-row sm:items-center' : 'items-center',
    className,
  );
  const body = (
    <>
      <RowText title={title} hint={hint} tone={tone} />
      {value !== undefined && value !== null && value !== '' && (
        <span className="max-w-[55%] shrink-0 truncate text-sm tabular-nums text-muted-foreground">{value}</span>
      )}
      {hasControl && (
        <div className={cn('flex shrink-0 items-center gap-2', stacked ? 'w-full sm:w-auto' : 'justify-end')}>
          {children}
        </div>
      )}
      {(chevron ?? !!onClick) && <RowChevron open={open} />}
    </>
  );
  if (onClick) {
    return (
      <button ref={ref} type="button" id={id} onClick={onClick} aria-expanded={open} className={cn(layout, ROW_HOVER)} {...props}>
        {body}
      </button>
    );
  }
  return (
    <div id={id} className={layout}>
      {body}
    </div>
  );
}

/** 行内折叠：点击标题在原位展开内容，替代弹窗、手风琴与原生 details。 */
export function ListFold({
  id,
  title,
  hint,
  value,
  defaultOpen = false,
  forceOpen = false,
  padded = true,
  children,
}: {
  id?: string;
  title: ReactNode;
  hint?: ReactNode;
  value?: ReactNode;
  defaultOpen?: boolean;
  forceOpen?: boolean;
  padded?: boolean;
  children: ReactNode;
}) {
  const focus = useContext(ListFocusContext);
  const [open, setOpen] = useState(defaultOpen);
  useEffect(() => {
    if (id && focus === id) setOpen(true);
  }, [id, focus]);
  useEffect(() => {
    if (forceOpen) setOpen(true);
  }, [forceOpen]);
  return (
    <div id={id} className="scroll-mt-20">
      <button
        type="button"
        aria-expanded={open}
        onClick={() => setOpen(value => !value)}
        className={cn('flex min-h-14 items-center gap-3 py-3', ROW_HOVER)}
      >
        <RowText title={title} hint={hint} />
        {value && <span className="shrink-0 text-sm">{value}</span>}
        <RowChevron open={open} />
      </button>
      {open && (
        <div className={cn('divide-y divide-border/60 border-t border-border/60', padded && 'py-4')}>{children}</div>
      )}
    </div>
  );
}
