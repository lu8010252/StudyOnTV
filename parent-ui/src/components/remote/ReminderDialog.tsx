import { t } from '@/i18n';
import { useEffect, useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { toast } from 'sonner';
import { api } from '@/api';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Switch } from '@/components/ui/switch';

const DURATIONS = [10, 15, 30, 60] as const;

const PRESET_KEYS = [
  'reminder.presetWater',
  'reminder.presetMeal',
  'reminder.presetHomework',
  'reminder.presetEyes',
  'reminder.presetSleep',
] as const;

type Props = {
  open: boolean;
  onOpenChange: (open: boolean) => void;
};

/** 家长端向电视 / 平板屏幕发送温和顶部提醒弹窗（可选语音播报），不打断观看。 */
export default function ReminderDialog({ open, onOpenChange }: Props) {
  const [message, setMessage] = useState('');
  const [durationSeconds, setDurationSeconds] = useState<number>(15);
  const [speak, setSpeak] = useState(false);

  useEffect(() => {
    if (open) setMessage('');
  }, [open]);

  const send = useMutation({
    mutationFn: () =>
      api('/api/reminder', 'POST', {
        message: message.trim(),
        durationSeconds,
        speak,
      }),
    onSuccess: (result: any) => {
      toast.success(
        result?.shownVia === 'toast'
          ? t('reminder.sentToast')
          : t('reminder.sentOverlay'),
      );
      onOpenChange(false);
    },
    onError: (error: any) => toast.error(error?.message || String(error)),
  });

  const canSend = message.trim().length > 0 && !send.isPending;

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-md">
        <DialogHeader>
          <DialogTitle className="flex items-center gap-2">
            <span>{t('reminder.dialogTitle')}</span>
          </DialogTitle>
        </DialogHeader>

        <div className="space-y-4">
          <div className="space-y-2">
            <Label>{t('reminder.quickLabel')}</Label>
            <div className="flex flex-wrap gap-2">
              {PRESET_KEYS.map(key => {
                const label = t(key);
                const selected = message.trim() === label;
                return (
                  <Button
                    key={key}
                    type="button"
                    size="sm"
                    variant={selected ? 'selected' : 'outline'}
                    onClick={() => setMessage(label)}
                  >
                    {label}
                  </Button>
                );
              })}
            </div>
          </div>

          <div className="space-y-2">
            <Label htmlFor="reminder-message">{t('reminder.inputLabel')}</Label>
            <Input
              id="reminder-message"
              maxLength={80}
              className="text-base sm:text-sm"
              value={message}
              onChange={event => setMessage(event.target.value)}
              onKeyDown={event => {
                if (event.key === 'Enter' && canSend) {
                  event.preventDefault();
                  send.mutate();
                }
              }}
              placeholder={t('reminder.inputPlaceholder')}
            />
          </div>

          <div className="space-y-2">
            <Label>{t('reminder.durationLabel')}</Label>
            <div className="grid grid-cols-4 gap-2">
              {DURATIONS.map(sec => (
                <Button
                  key={sec}
                  type="button"
                  size="sm"
                  variant={durationSeconds === sec ? 'selected' : 'outline'}
                  className="tabular-nums"
                  onClick={() => setDurationSeconds(sec)}
                >
                  {t('reminder.secondsUnit', { p1: sec })}
                </Button>
              ))}
            </div>
          </div>

          <div className="flex items-center justify-between gap-3 rounded-xl border border-border/70 px-3.5 py-2.5">
            <Label htmlFor="reminder-speak" className="cursor-pointer font-normal">
              {t('reminder.speakLabel')}
            </Label>
            <Switch
              id="reminder-speak"
              checked={speak}
              onCheckedChange={setSpeak}
            />
          </div>
        </div>

        <DialogFooter>
          <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
            {t('common.t001')}
          </Button>
          <Button type="button" disabled={!canSend} onClick={() => send.mutate()}>
            {t('reminder.sendBtn')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
