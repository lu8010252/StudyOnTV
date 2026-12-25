import { t } from '@/i18n';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { LoaderCircle } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { Button } from '@/components/ui/button';
import { InlineConfirm } from '@/components/ui/inline-confirm';

export function ClearExtraPoolButton({
  sessionId,
  count,
  size = 'sm',
  variant = 'outline',
  className,
  onCleared,
}: {
  sessionId: number;
  count: number;
  size?: 'sm' | 'default' | 'lg';
  variant?: 'outline' | 'destructive' | 'ghost' | 'secondary';
  className?: string;
  onCleared?: () => void;
}) {
  const client = useQueryClient();

  const clear = useMutation({
    mutationFn: () => api('/api/extra-pool/clear', 'POST', {}),
    onSuccess: (res: any) => {
      if (res?.learning) {
        client.setQueryData(['state', sessionId], (old: any) =>
          old ? { ...old, learning: res.learning } : old,
        );
      }
      client.invalidateQueries({ queryKey: ['state', sessionId] });
      client.invalidateQueries({ queryKey: ['wrong-questions', sessionId] });
      const cleared = Number(res?.cleared ?? count) || 0;
      toast.success(cleared > 0 ? t('extra.t001', { p1: cleared }) : t('extra.t002'));
      onCleared?.();
    },
    onError: (error: any) => toast.error(error?.message || t('extra.t003')),
  });

  if (count <= 0) {
    return (
      <Button
        type="button"
        size={size}
        variant={variant}
        disabled
        className={className}
      >
        {t('extra.t004')}
      </Button>
    );
  }

  return (
    <InlineConfirm
      size={size}
      pending={clear.isPending}
      confirmLabel={t('remote.t067')}
      confirmClassName={className}
      cancelClassName={className}
      onConfirm={() => clear.mutate()}
      trigger={open => (
        <Button
          type="button"
          size={size}
          variant={variant}
          disabled={clear.isPending}
          className={className}
          onClick={open}
        >
          {clear.isPending ? <LoaderCircle className="animate-spin" /> : null}
          {t('extra.t005')}
        </Button>
      )}
    />
  );
}
