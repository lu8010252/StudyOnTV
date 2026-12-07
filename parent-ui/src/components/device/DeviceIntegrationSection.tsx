import { t } from '@/i18n';
import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Copy, RadioTower } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { copyText } from '@/lib/clipboard';
import { Accordion, AccordionContent, AccordionItem, AccordionTrigger } from '@/components/ui/accordion';
import { Button } from '@/components/ui/button';
import { Checkbox } from '@/components/ui/checkbox';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Field, FieldLabel } from '@/components/ui/field';
import { Switch } from '@/components/ui/switch';
import { Textarea } from '@/components/ui/textarea';
import { SettingItem, SettingsCard } from './DeviceSettingsFrame';

export default function DeviceIntegrationSection({
  sessionId,
  deviceData,
}: {
  sessionId: number;
  deviceData: any;
}) {
  const client = useQueryClient();
  const integration = useQuery({
    queryKey: ['integration', sessionId],
    queryFn: () => api('/api/integration'),
  });
  const [scope, setScope] = useState({ read: true, control: false });
  const [issued, setIssued] = useState('');

  useEffect(() => {
    if (integration.data) {
      setScope({ read: !!integration.data.read, control: !!integration.data.control });
    }
  }, [integration.data?.read, integration.data?.control, integration.data?.hasToken]);

  const issue = useMutation({
    mutationFn: () => api('/api/integration', 'POST', scope),
    onSuccess: (result: any) => {
      setIssued(result.token);
      client.setQueryData(['integration', sessionId], result.integration);
      toast.success(t('device.t074'));
    },
    onError: (error: any) => toast.error(error.message),
  });
  const patch = useMutation({
    mutationFn: (body: any) => api('/api/integration', 'PUT', body),
    onSuccess: (result: any) => {
      client.setQueryData(['integration', sessionId], result);
      toast.success(t('common.t011'));
    },
    onError: (error: any) => {
      if (integration.data) {
        setScope({ read: !!integration.data.read, control: !!integration.data.control });
      }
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
    onError: (error: any) => toast.error(error.message),
  });

  const copy = async (value: string) => {
    const result = await copyText(value);
    if (result === 'ok') toast.success(t('bank.t030'));
    else toast.error(t('common.t013'));
  };

  const integrationBase = `http://${deviceData?.ip || t('device.t076')}:${deviceData?.port || 8099}`;
  const displayToken = issued || t('device.t077');
  const stateCurl = `curl "${integrationBase}/api/state" -H "Authorization: Bearer ${displayToken}"`;
  const unlockCurl = `curl -X POST "${integrationBase}/api/remote" -H "Authorization: Bearer ${displayToken}" -H "Content-Type: application/json" -d '{"action":"unlock","minutes":30}'`;
  const haYaml = t('device.t078', { p1: integrationBase });

  return (
    <>
      <SettingsCard
        title={t('device.t079')}
        icon={RadioTower}
      >
        <SettingItem title={t('device.t081')}>
          <Switch
            aria-label={t('device.t083')}
            checked={!!integration.data?.enabled}
            onCheckedChange={enabled => patch.mutate({ enabled })}
          />
        </SettingItem>
        <SettingItem
          title={t('device.t084')}
          description={
            integration.data?.hasToken
              ? t('device.t085', { p1: integration.data.hint, p2: new Date(integration.data.createdAt).toLocaleString('zh-CN', { hour12: false }) })
              : undefined
          }
        >
          <Button
            variant="outline"
            onClick={() => issue.mutate()}
            disabled={issue.isPending || (!scope.read && !scope.control)}
          >
            {integration.data?.hasToken ? t('bank.t068') : t('device.t087')}
          </Button>
          {integration.data?.hasToken && (
            <Button
              variant="ghost"
              onClick={() => {
                if (window.confirm(t('device.t088'))) revoke.mutate();
              }}
              disabled={revoke.isPending}
            >{t('device.t089')}</Button>
          )}
        </SettingItem>
        <SettingItem title={t('device.t090')}>
          <div className="grid w-full gap-3 sm:w-auto sm:grid-cols-2">
            <Field orientation="horizontal" className="w-auto">
              <Checkbox
                id="integration-read"
                checked={scope.read}
                onCheckedChange={read => {
                  if (!read && !scope.control) return toast.error(t('device.t092'));
                  setScope({ ...scope, read: !!read });
                  patch.mutate({ read: !!read });
                }}
              />
              <FieldLabel htmlFor="integration-read" className="font-normal">{t('device.t093')}</FieldLabel>
            </Field>
            <Field orientation="horizontal" className="w-auto">
              <Checkbox
                id="integration-control"
                checked={scope.control}
                onCheckedChange={control => {
                  if (!control && !scope.read) return toast.error(t('device.t092'));
                  setScope({ ...scope, control: !!control });
                  patch.mutate({ control: !!control });
                }}
              />
              <FieldLabel htmlFor="integration-control" className="font-normal">{t('device.t094')}</FieldLabel>
            </Field>
          </div>
        </SettingItem>
        <div className="py-3.5">
          <Accordion type="single" collapsible>
            <AccordionItem value="examples">
              <AccordionTrigger>{t('device.t095')}</AccordionTrigger>
              <AccordionContent className="space-y-4">
                {[
                  [t('device.t096'), stateCurl],
                  [t('device.t097'), unlockCurl],
                  ['Home Assistant REST sensor', haYaml],
                ].map(([label, value]) => (
                  <div key={label} className="space-y-2">
                    <div className="flex items-center justify-between gap-3">
                      <span className="text-xs font-medium">{label}</span>
                      <Button size="sm" variant="ghost" onClick={() => copy(value)}>
                        <Copy />{t('bank.t177')}</Button>
                    </div>
                    <pre className="overflow-x-auto rounded-lg bg-muted/45 p-3 text-xs">{value}</pre>
                  </div>
                ))}
                <p className="text-xs leading-5 text-muted-foreground">{t('device.t098')}</p>
              </AccordionContent>
            </AccordionItem>
          </Accordion>
        </div>
      </SettingsCard>

      <Dialog
        open={!!issued}
        onOpenChange={open => {
          if (!open) setIssued('');
        }}
      >
        <DialogContent>
          <DialogHeader>
            <DialogTitle>{t('device.t099')}</DialogTitle>
            <DialogDescription>{t('device.t100')}</DialogDescription>
          </DialogHeader>
          <Textarea
            aria-label={t('device.t084')}
            className="min-h-20 break-all font-mono text-xs"
            readOnly
            value={issued}
          />
          <DialogFooter>
            <Button variant="outline" onClick={() => setIssued('')}>{t('common.t011')}</Button>
            <Button onClick={() => copy(issued)}>
              <Copy />{t('device.t101')}</Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </>
  );
}
