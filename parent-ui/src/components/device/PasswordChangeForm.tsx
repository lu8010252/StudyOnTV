import { t } from '@/i18n';
import { useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { LoaderCircle } from 'lucide-react';
import { toast } from 'sonner';
import { api, setToken as setSessionToken } from '@/api';
import { Button } from '@/components/ui/button';
import { Field, FieldLabel } from '@/components/ui/field';
import { Input } from '@/components/ui/input';

/** 修改管理密码：成功后若设备返回新令牌就继续使用，否则退出重新登录。 */
export default function PasswordChangeForm({ onPasswordChanged }: { onPasswordChanged: () => void }) {
  const [password, setPassword] = useState({ current: '', next: '', confirm: '' });

  const changePassword = useMutation({
    mutationFn: () => api('/api/password', 'POST', { current: password.current, password: password.next }),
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
    if (password.next.length < 6 || password.next.length > 64) return toast.error(t('device.t111'));
    if (password.next !== password.confirm) return toast.error(t('device.t112'));
    changePassword.mutate();
  }

  const fields: [keyof typeof password, string, string, string?][] = [
    ['current', 'current-password', t('device.t115')],
    ['next', 'new-password', t('device.t116'), t('device.t117')],
    ['confirm', 'confirm-password', t('device.t118')],
  ];

  return (
    <div className="space-y-4">
      <div className="grid gap-4 sm:grid-cols-3">
        {fields.map(([key, id, label, placeholder]) => (
          <Field key={key}>
            <FieldLabel htmlFor={id} className="font-normal">{label}</FieldLabel>
            <Input
              id={id}
              type="password"
              autoComplete={key === 'current' ? 'current-password' : 'new-password'}
              placeholder={placeholder}
              value={password[key]}
              onChange={event => setPassword({ ...password, [key]: event.target.value })}
            />
          </Field>
        ))}
      </div>
      <div className="flex justify-end">
        <Button disabled={changePassword.isPending || !password.current || !password.next || !password.confirm} onClick={submitPassword}>
          {changePassword.isPending ? <LoaderCircle className="animate-spin" /> : null}
          {t('device.t114')}
        </Button>
      </div>
    </div>
  );
}
