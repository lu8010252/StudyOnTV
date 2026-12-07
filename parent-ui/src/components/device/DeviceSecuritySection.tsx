import { t } from '@/i18n';
import { useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { KeyRound, LoaderCircle } from 'lucide-react';
import { toast } from 'sonner';
import { api, setToken as setSessionToken } from '@/api';
import { Button } from '@/components/ui/button';
import { Field, FieldGroup, FieldLabel } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { SettingsCard } from './DeviceSettingsFrame';

export default function DeviceSecuritySection({ onPasswordChanged }: { onPasswordChanged: () => void }) {
  const [password, setPassword] = useState({ current: '', next: '', confirm: '' });

  const changePassword = useMutation({
    mutationFn: () =>
      api('/api/password', 'POST', { current: password.current, password: password.next }),
    onSuccess: (res: any) => {
      setPassword({ current: '', next: '', confirm: '' });
      if (res?.token) {
        setSessionToken(res.token);
        toast.success(t('device.t109'));
      } else {
        toast.success(t('device.t110'));
        onPasswordChanged();
      }
    },
    onError: (error: any) => toast.error(error.message),
  });

  function submitPassword() {
    if (password.next.length < 6 || password.next.length > 64) {
      return toast.error(t('device.t111'));
    }
    if (password.next !== password.confirm) return toast.error(t('device.t112'));
    changePassword.mutate();
  }

  return (
    <SettingsCard
      footer={
        <Button
          disabled={changePassword.isPending || !password.current || !password.next || !password.confirm}
          onClick={submitPassword}
        >
          {changePassword.isPending ? <LoaderCircle className="animate-spin" /> : null}{t('device.t114')}</Button>
      }
    >
      <FieldGroup className="grid gap-4 py-4 sm:grid-cols-3">
        <Field>
          <FieldLabel htmlFor="current-password">{t('device.t115')}</FieldLabel>
          <Input
            id="current-password"
            type="password"
            autoComplete="current-password"
            value={password.current}
            onChange={event => setPassword({ ...password, current: event.target.value })}
          />
        </Field>
        <Field>
          <FieldLabel htmlFor="new-password">{t('device.t116')}</FieldLabel>
          <Input
            id="new-password"
            type="password"
            autoComplete="new-password"
            placeholder={t('device.t117')}
            value={password.next}
            onChange={event => setPassword({ ...password, next: event.target.value })}
          />
        </Field>
        <Field>
          <FieldLabel htmlFor="confirm-password">{t('device.t118')}</FieldLabel>
          <Input
            id="confirm-password"
            type="password"
            autoComplete="new-password"
            value={password.confirm}
            onChange={event => setPassword({ ...password, confirm: event.target.value })}
          />
        </Field>
      </FieldGroup>
    </SettingsCard>
  );
}
