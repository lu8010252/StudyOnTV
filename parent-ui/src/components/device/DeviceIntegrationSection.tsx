import { t } from '@/i18n';
import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { api } from '@/api';
import { copyText } from '@/lib/clipboard';
import { Button } from '@/components/ui/button';
import { Checkbox } from '@/components/ui/checkbox';
import { Field, FieldLabel } from '@/components/ui/field';
import { InlineConfirm } from '@/components/ui/inline-confirm';
import { SaveStatus } from '@/components/ui/save-status';
import { Switch } from '@/components/ui/switch';
import { mutationSaveState } from '@/components/settings/save-state';
import { ListRow, ListFold } from '@/components/ui/list';

/** 外部接入：开关与权限范围立即保存，调用令牌只在签发时显示一次。 */
export default function DeviceIntegrationSection({ sessionId, deviceData }: { sessionId: number; deviceData: any }) {
  const client = useQueryClient();
  const integration = useQuery({ queryKey: ['integration', sessionId], queryFn: () => api('/api/integration') });
  const [scope, setScope] = useState({ read: true, control: false });
  const [issued, setIssued] = useState('');

  useEffect(() => {
    if (integration.data) setScope({ read: !!integration.data.read, control: !!integration.data.control });
  }, [integration.data?.read, integration.data?.control, integration.data?.hasToken]);

  const onError = (error: any) => toast.error(error.message);
  const issue = useMutation({
    mutationFn: () => api('/api/integration', 'POST', scope),
    onSuccess: (result: any) => {
      setIssued(result.token);
      client.setQueryData(['integration', sessionId], result.integration);
      toast.success(t('device.t074'));
    },
    onError,
  });
  const patch = useMutation({
    mutationFn: (body: any) => api('/api/integration', 'PUT', body),
    onSuccess: (result: any) => client.setQueryData(['integration', sessionId], result),
    onError: (error: any) => {
      if (integration.data) setScope({ read: !!integration.data.read, control: !!integration.data.control });
      toast.error(error.message);
    },
  });
  const revoke = useMutation({
    mutationFn: () => api('/api/integration', 'DELETE'),
    onSuccess: (result: any) => {
      client.setQueryData(['integration', sessionId], result);
      setIssued('');
      toast.success(t('device.t075'));
    },
    onError,
  });

  const copy = async (value: string) => {
    const result = await copyText(value);
    if (result === 'ok') toast.success(t('bank.t030'));
    else toast.error(t('common.t013'));
  };

  const saveState = mutationSaveState(patch, revoke);
  const integrationBase = `http://${deviceData?.ip || t('device.t076')}:${deviceData?.port || 8099}`;
  const displayToken = issued || t('device.t077');
  const examples: [string, string][] = [
    [t('device.t096'), `curl "${integrationBase}/api/state" -H "Authorization: Bearer ${displayToken}"`],
    [t('device.t097'), `curl -X POST "${integrationBase}/api/remote" -H "Authorization: Bearer ${displayToken}" -H "Content-Type: application/json" -d '{"action":"unlock","minutes":30}'`],
    ['Home Assistant REST sensor', t('device.t078', { p1: integrationBase })],
  ];
  const setScopeKey = (key: 'read' | 'control', value: boolean) => {
    const other = key === 'read' ? scope.control : scope.read;
    if (!value && !other) return toast.error(t('device.t092'));
    setScope({ ...scope, [key]: value });
    patch.mutate({ [key]: value });
  };

  return (
    <>
      <ListRow title={t('device.t081')}>
        <Switch aria-label={t('device.t083')} checked={!!integration.data?.enabled} onCheckedChange={enabled => patch.mutate({ enabled })} />
      </ListRow>
      <ListRow title={t('device.t090')} stacked>
        <div className="flex flex-wrap gap-x-5 gap-y-2">
          <Field orientation="horizontal" className="w-auto">
            <Checkbox id="integration-read" checked={scope.read} onCheckedChange={value => setScopeKey('read', !!value)} />
            <FieldLabel htmlFor="integration-read" className="font-normal">{t('device.t093')}</FieldLabel>
          </Field>
          <Field orientation="horizontal" className="w-auto">
            <Checkbox id="integration-control" checked={scope.control} onCheckedChange={value => setScopeKey('control', !!value)} />
            <FieldLabel htmlFor="integration-control" className="font-normal">{t('device.t094')}</FieldLabel>
          </Field>
        </div>
      </ListRow>
      <ListRow
        title={t('device.t084')}
        hint={integration.data?.hasToken ? t('device.t085', { p1: integration.data.hint, p2: new Date(integration.data.createdAt).toLocaleString('zh-CN', { hour12: false }) }) : undefined}
      >
        {integration.data?.hasToken && (
          <InlineConfirm
            pending={revoke.isPending}
            confirmLabel={t('device.t089')}
            onConfirm={() => revoke.mutate()}
            trigger={open => (
              <Button variant="ghost" size="sm" onClick={open} disabled={revoke.isPending}>{t('device.t089')}</Button>
            )}
          />
        )}
        <Button variant="outline" size="sm" onClick={() => issue.mutate()} disabled={issue.isPending || (!scope.read && !scope.control)}>
          {integration.data?.hasToken ? t('bank.t068') : t('device.t087')}
        </Button>
      </ListRow>
      {issued && (
        <div className="space-y-2 py-3.5">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span className="text-xs font-medium text-foreground">{t('device.t100')}</span>
            <div className="flex shrink-0 items-center gap-1.5">
              <Button size="sm" variant="ghost" onClick={() => setIssued('')}>{t('bank.t094')}</Button>
              <Button size="sm" onClick={() => copy(issued)}>
                {t('device.t101')}
              </Button>
            </div>
          </div>
          <code className="block break-all rounded-md bg-muted px-2.5 py-2 font-mono text-xs text-foreground select-all">{issued}</code>
        </div>
      )}
      <ListFold title={t('device.t095')} padded={false}>
        {examples.map(([label, value]) => (
          <div key={label} className="space-y-2 py-3.5">
            <div className="flex items-center justify-between gap-3">
              <span className="text-xs font-medium">{label}</span>
              <Button size="sm" variant="ghost" onClick={() => copy(value)}>
                {t('bank.t177')}
              </Button>
            </div>
            <pre className="overflow-x-auto rounded-lg bg-muted/45 p-3 text-xs">{value}</pre>
          </div>
        ))}
      </ListFold>
      {saveState !== 'idle' && (
        <div className="flex justify-end py-2">
          <SaveStatus state={saveState} />
        </div>
      )}
    </>
  );
}
