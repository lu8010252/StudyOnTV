import { t } from '@/i18n';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { ToolbarGroup } from '@/components/ui/toolbar';

export type CustomRemoteAction = {
  mode: 'unlock' | 'lock' | 'indefinite' | 'credit';
  minutes: string;
  untilShutdown?: boolean;
};

const minutesToMidnight = () => {
  const now = new Date();
  const end = new Date(now);
  end.setHours(24, 0, 0, 0);
  return Math.max(1, Math.round((Number(end) - Number(now)) / 60000));
};

type Props = {
  custom: CustomRemoteAction | null;
  isTv?: boolean;
  adjustSign: number;
  balanceMinutes: number;
  pending: boolean;
  onChangeCustom: (next: CustomRemoteAction | null) => void;
  onChangeAdjustSign: (sign: number) => void;
  onSubmit: () => void;
};

export default function RemoteActionDialog({
  custom,
  isTv = true,
  adjustSign,
  balanceMinutes,
  pending,
  onChangeCustom,
  onChangeAdjustSign,
  onSubmit,
}: Props) {
  return (
    <Dialog
      open={!!custom}
      onOpenChange={open => {
        if (!open) onChangeCustom(null);
      }}
    >
      <DialogContent className="max-w-md">
        <DialogHeader>
          <DialogTitle>
            {custom?.mode === 'credit'
              ? t('remote.t001')
              : custom?.mode === 'lock'
                ? t('remote.t002')
                : t('remote.t003')}
          </DialogTitle>
          <DialogDescription>
            {custom?.mode === 'credit'
              ? t('remote.t004', { p1: balanceMinutes })
              : custom?.mode === 'lock'
                ? t('remote.t005')
                : custom?.untilShutdown
                  ? isTv
                    ? t('remote.t006')
                    : t('remote.t007')
                  : t('remote.t008')}
          </DialogDescription>
        </DialogHeader>
        {custom?.mode === 'credit' && (
          <ToolbarGroup className="grid grid-cols-2" aria-label={t('remote.t009')}>
            <Button
              type="button"
              variant={adjustSign === 1 ? 'secondary' : 'outline'}
              onClick={() => onChangeAdjustSign(1)}
            >{t('remote.t010')}</Button>
            <Button
              type="button"
              variant={adjustSign === -1 ? 'secondary' : 'outline'}
              onClick={() => onChangeAdjustSign(-1)}
            >{t('remote.t011')}</Button>
          </ToolbarGroup>
        )}
        <ToolbarGroup className="grid grid-cols-2 gap-2" aria-label={t('remote.t012')}>
          {(custom?.mode === 'credit'
            ? ([
                [5, t('remote.t013')],
                [10, t('remote.t014')],
                [15, t('remote.t015')],
                [30, t('remote.t016')],
              ] as const)
            : ([
                [30, t('remote.t016')],
                [60, t('remote.t017')],
                [120, t('remote.t018')],
                [minutesToMidnight(), t('remote.t019')],
              ] as const)
          ).map(([minutes, label]) => (
            <Button
              key={String(label)}
              type="button"
              variant={!custom?.untilShutdown && custom?.minutes === String(minutes) ? 'secondary' : 'outline'}
              onClick={() =>
                onChangeCustom(custom ? { ...custom, minutes: String(minutes), untilShutdown: false } : custom)
              }
            >
              {label}
            </Button>
          ))}
          {custom?.mode === 'unlock' && (
            <Button
              type="button"
              className="col-span-2"
              variant={custom.untilShutdown ? 'secondary' : 'outline'}
              onClick={() => onChangeCustom(custom ? { ...custom, untilShutdown: true } : custom)}
            >{t('remote.t020')}</Button>
          )}
        </ToolbarGroup>
        <div className="space-y-2">
          <Label htmlFor="custom-minutes">{t('common.t024')}</Label>
          <Input
            id="custom-minutes"
            type="number"
            inputMode="numeric"
            min={1}
            max={custom?.mode === 'credit' ? 480 : custom?.mode === 'lock' ? 10080 : 1440}
            disabled={custom?.untilShutdown}
            value={custom?.untilShutdown ? '' : custom?.minutes || ''}
            onChange={event =>
              onChangeCustom(custom ? { ...custom, minutes: event.target.value } : custom)
            }
            placeholder={custom?.mode === 'lock' ? t('remote.t021') : t('remote.t022')}
          />
        </div>
        <DialogFooter>
          <Button variant="outline" onClick={() => onChangeCustom(null)}>{t('common.t001')}</Button>
          <Button onClick={onSubmit} disabled={pending}>{t('remote.t023')}</Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
