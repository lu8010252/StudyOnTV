import { useEffect, useRef, useState, type MouseEvent, type ReactNode } from 'react';
import { LoaderCircle } from 'lucide-react';
import { t } from '@/i18n';
import { Button } from '@/components/ui/button';
import { cn } from '@/lib/utils';

type ClickLike = { stopPropagation?: () => void };

export function InlineConfirm({
  trigger,
  confirmLabel,
  cancelLabel,
  confirmVariant = 'destructive',
  size = 'sm',
  pending = false,
  disabled = false,
  resetKey,
  className,
  confirmClassName,
  cancelClassName,
  onConfirm,
}: {
  trigger: (open: (e?: ClickLike) => void) => ReactNode;
  confirmLabel?: string;
  cancelLabel?: string;
  confirmVariant?: 'destructive' | 'default';
  size?: 'sm' | 'default' | 'lg';
  pending?: boolean;
  disabled?: boolean;
  resetKey?: string | number;
  className?: string;
  confirmClassName?: string;
  cancelClassName?: string;
  onConfirm: () => void | Promise<void>;
}) {
  const [confirming, setConfirming] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const mounted = useRef(true);
  const busy = pending || submitting;

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  useEffect(() => {
    setConfirming(false);
  }, [resetKey]);

  useEffect(() => {
    if (disabled && !busy) setConfirming(false);
  }, [disabled, busy]);

  function open(e?: ClickLike) {
    e?.stopPropagation?.();
    if (!disabled && !busy) setConfirming(true);
  }

  function handleConfirm(e: MouseEvent) {
    e.stopPropagation();
    if (busy) return;
    const ret = onConfirm();
    if (ret && typeof (ret as Promise<void>).then === 'function') {
      setSubmitting(true);
      Promise.resolve(ret)
        .catch(() => {})
        .finally(() => {
          if (!mounted.current) return;
          setSubmitting(false);
          setConfirming(false);
        });
    } else {
      setConfirming(false);
    }
  }

  if (!confirming) {
    return <>{trigger(open)}</>;
  }

  return (
    <span
      className={cn('inline-flex flex-wrap items-center gap-1.5', className)}
      onClick={e => e.stopPropagation()}
    >
      <Button
        type="button"
        size={size}
        variant={confirmVariant}
        disabled={busy}
        className={confirmClassName}
        onClick={handleConfirm}
      >
        {busy ? <LoaderCircle className="animate-spin" /> : null}
        {confirmLabel || t('remote.t067')}
      </Button>
      <Button
        type="button"
        size={size}
        variant="ghost"
        disabled={busy}
        className={cancelClassName}
        onClick={e => {
          e.stopPropagation();
          setConfirming(false);
        }}
      >
        {cancelLabel || t('common.t001')}
      </Button>
    </span>
  );
}

export function InlineConfirmBar({
  message,
  confirmLabel,
  cancelLabel,
  confirmVariant = 'destructive',
  pending = false,
  className,
  onConfirm,
  onCancel,
}: {
  message: ReactNode;
  confirmLabel?: string;
  cancelLabel?: string;
  confirmVariant?: 'destructive' | 'default';
  pending?: boolean;
  className?: string;
  onConfirm: () => void | Promise<void>;
  onCancel: () => void;
}) {
  const [submitting, setSubmitting] = useState(false);
  const mounted = useRef(true);
  const busy = pending || submitting;

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  function handleConfirm(e: MouseEvent) {
    e.stopPropagation();
    if (busy) return;
    const ret = onConfirm();
    if (ret && typeof (ret as Promise<void>).then === 'function') {
      setSubmitting(true);
      Promise.resolve(ret)
        .catch(() => {})
        .finally(() => {
          if (mounted.current) setSubmitting(false);
        });
    }
  }

  return (
    <div
      role="alert"
      className={cn(
        'flex flex-wrap items-center justify-between gap-2 rounded-xl border border-destructive/25 bg-destructive/5 px-3 py-2.5 text-xs',
        className,
      )}
      onClick={e => e.stopPropagation()}
    >
      <span className="min-w-0 flex-1 leading-5 text-foreground">{message}</span>
      <div className="flex shrink-0 items-center gap-1.5">
        <Button
          type="button"
          size="sm"
          variant="ghost"
          disabled={busy}
          onClick={e => {
            e.stopPropagation();
            onCancel();
          }}
        >
          {cancelLabel || t('common.t001')}
        </Button>
        <Button
          type="button"
          size="sm"
          variant={confirmVariant}
          disabled={busy}
          onClick={handleConfirm}
        >
          {busy ? <LoaderCircle className="animate-spin" /> : null}
          {confirmLabel || t('remote.t067')}
        </Button>
      </div>
    </div>
  );
}
