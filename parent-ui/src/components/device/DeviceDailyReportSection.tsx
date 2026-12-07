import { t } from '@/i18n';
import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Bell, Send } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { Accordion, AccordionContent, AccordionItem, AccordionTrigger } from '@/components/ui/accordion';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { Switch } from '@/components/ui/switch';
import { SettingItem, SettingsCard } from './DeviceSettingsFrame';

const getChannelOptions = () => [
  ['auto', t('device.t024')],
  ['wecom', t('device.t025')],
  ['feishu', t('device.t026')],
  ['dingtalk', t('device.t027')],
  ['bark', t('device.t028')],
  ['serverchan', t('device.t029')],
  ['custom', t('device.t030')],
] as const;

const getChannelLabels = (): Record<string, string> => Object.fromEntries(getChannelOptions());

function placeholderFor(channel: string, localOnly: boolean) {
  if (localOnly) return 'http://192.168.1.20:8123/api/webhook/study';
  switch (channel) {
    case 'wecom':
      return 'https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=...';
    case 'feishu':
      return 'https://open.feishu.cn/open-apis/bot/v2/hook/...';
    case 'dingtalk':
      return 'https://oapi.dingtalk.com/robot/send?access_token=...';
    case 'bark':
      return t('device.t031');
    case 'serverchan':
      return 'https://sctapi.ftqq.com/SCTxxx.send';
    default:
      return t('device.t032');
  }
}

function pad2(n: number) {
  return String(Math.max(0, Math.min(59, Math.trunc(n) || 0))).padStart(2, '0');
}

export default function DeviceDailyReportSection({
  sessionId,
  localOnly,
}: {
  sessionId: number;
  localOnly: boolean;
}) {
  const client = useQueryClient();
  const query = useQuery({
    queryKey: ['daily-report', sessionId],
    queryFn: () => api('/api/daily-report'),
  });
  const data = query.data;

  const [enabled, setEnabled] = useState(false);
  const [channel, setChannel] = useState('auto');
  const [url, setUrl] = useState('');
  const [clearUrl, setClearUrl] = useState(false);
  const [secret, setSecret] = useState('');
  const [clearSecret, setClearSecret] = useState(false);
  const [timeValue, setTimeValue] = useState('21:00');
  const [skipIfIdle, setSkipIfIdle] = useState(false);
  const [dirty, setDirty] = useState(false);
  const [preview, setPreview] = useState('');

  useEffect(() => {
    if (!data || dirty) return;
    setEnabled(!!data.enabled);
    setChannel(data.channel || 'auto');
    setTimeValue(`${pad2(Number(data.hour ?? 21))}:${pad2(Number(data.minute ?? 0))}`);
    setSkipIfIdle(!!data.skipIfIdle);
    setUrl('');
    setClearUrl(false);
    setSecret('');
    setClearSecret(false);
  }, [data, dirty]);

  const parseTime = (raw: string) => {
    const [hStr, mStr] = raw.split(':');
    const hour = Math.max(0, Math.min(23, Number.parseInt(hStr || '21', 10) || 0));
    const minute = Math.max(0, Math.min(59, Number.parseInt(mStr || '0', 10) || 0));
    return { hour, minute };
  };

  const hasEffectiveUrl = !!url.trim() || (!!data?.hasUrl && !clearUrl);
  const showDingTalkSecret =
    channel === 'dingtalk' ||
    (channel === 'auto' &&
      (url.toLowerCase().includes('oapi.dingtalk.com') || data?.detectedChannel === 'dingtalk'));

  const save = useMutation({
    mutationFn: () => {
      const { hour, minute } = parseTime(timeValue);
      return api('/api/daily-report', 'PUT', {
        enabled,
        channel,
        url: url.trim(),
        clearUrl: clearUrl && !url.trim(),
        secret: secret.trim(),
        clearSecret: clearSecret && !secret.trim(),
        hour,
        minute,
        skipIfIdle,
      });
    },
    onSuccess: (result: any) => {
      client.setQueryData(['daily-report', sessionId], result);
      setUrl('');
      setClearUrl(false);
      setSecret('');
      setClearSecret(false);
      setDirty(false);
      toast.success(t('device.t033'));
    },
    onError: (err: any) => toast.error(err?.message || t('device.t034')),
  });

  const test = useMutation({
    mutationFn: () =>
      api('/api/daily-report/test', 'POST', {
        channel,
        url: url.trim(),
        clearUrl: clearUrl && !url.trim(),
        secret: secret.trim(),
        clearSecret: clearSecret && !secret.trim(),
      }),
    onSuccess: (result: any) => {
      if (result?.ok) {
        toast.success(result.message || t('device.t035'));
        if (result.preview) setPreview(result.preview);
      } else {
        toast.error(result?.message || t('device.t036'));
      }
    },
    onError: (err: any) => toast.error(err?.message || t('device.t036')),
  });

  const lastStatus = data?.status;
  const CHANNEL_OPTIONS = getChannelOptions();
  const CHANNEL_LABELS = getChannelLabels();
  const detectedLabel = data?.detectedChannel ? CHANNEL_LABELS[data.detectedChannel] || data.detectedChannel : '';

  return (
    <SettingsCard
      title={t('device.t037')}
      icon={Bell}
      description={localOnly ? t('device.t038') : undefined}
      footer={
        <>
          <Button
            type="button"
            variant="outline"
            disabled={test.isPending || !hasEffectiveUrl}
            onClick={() => test.mutate()}
          >
            <Send />
            {test.isPending ? t('device.t040') : t('device.t041')}
          </Button>
          <Button type="button" disabled={save.isPending} onClick={() => save.mutate()}>
            {save.isPending ? t('common.t002') : t('ai.t036')}
          </Button>
        </>
      }
    >
      <SettingItem
        title={t('device.t042')}
        description={
          lastStatus?.lastAttemptAt ? (
            <span className="inline-flex flex-wrap items-center gap-1.5">
              <Badge variant={lastStatus.ok ? 'secondary' : 'destructive'}>
                {lastStatus.ok ? t('device.t043') : t('device.t044')}
              </Badge>
              <span>
                {new Date(lastStatus.lastAttemptAt).toLocaleString('zh-CN', { hour12: false })} ·{' '}
                {lastStatus.message}
              </span>
            </span>
          ) : undefined
        }
      >
        <Switch
          aria-label={t('device.t046')}
          checked={enabled}
          onCheckedChange={checked => {
            setEnabled(checked);
            setDirty(true);
          }}
        />
      </SettingItem>

      <SettingItem title={t('device.t047')}>
        <Select
          value={channel}
          onValueChange={value => {
            setChannel(value);
            setDirty(true);
          }}
        >
          <SelectTrigger variant="inline" aria-label={t('device.t047')}>
            <SelectValue />
          </SelectTrigger>
          <SelectContent>
            {CHANNEL_OPTIONS.map(([value, label]) => (
              <SelectItem key={value} value={value}>
                {label}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
      </SettingItem>

      <SettingItem
        wideControl
        title={t('device.t049')}
        description={
          data?.hasUrl && !clearUrl
            ? t('device.t050', { p1: data.urlHint, p2: detectedLabel ? `（${detectedLabel}）` : '' })
            : undefined
        }
      >
        <div className="flex w-full items-center gap-2 sm:w-80">
          <Input
            aria-label={t('device.t049')}
            type="url"
            autoComplete="off"
            spellCheck={false}
            value={url}
            onChange={e => {
              setUrl(e.target.value);
              if (e.target.value) setClearUrl(false);
              setDirty(true);
            }}
            placeholder={
              data?.hasUrl && !clearUrl ? t('device.t052') : placeholderFor(channel, localOnly)
            }
          />
          {data?.hasUrl && !clearUrl && !url && (
            <Button
              type="button"
              variant="ghost"
              size="sm"
              onClick={() => {
                setClearUrl(true);
                setEnabled(false);
                setDirty(true);
              }}
            >{t('common.t019')}</Button>
          )}
        </div>
      </SettingItem>

      {showDingTalkSecret && (
        <SettingItem
          wideControl
          title={t('device.t053')}
          description={
            data?.hasSecret && !clearSecret
              ? t('device.t054')
              : t('device.t055')
          }
        >
          <div className="flex w-full items-center gap-2 sm:w-80">
            <Input
              aria-label={t('device.t056')}
              type="password"
              autoComplete="off"
              value={secret}
              onChange={e => {
                setSecret(e.target.value);
                if (e.target.value) setClearSecret(false);
                setDirty(true);
              }}
              placeholder={data?.hasSecret && !clearSecret ? t('device.t057') : t('device.t058')}
            />
            {data?.hasSecret && !clearSecret && !secret && (
              <Button
                type="button"
                variant="ghost"
                size="sm"
                onClick={() => {
                  setClearSecret(true);
                  setDirty(true);
                }}
              >{t('common.t019')}</Button>
            )}
          </div>
        </SettingItem>
      )}

      <SettingItem title={t('device.t059')}>
        <Input
          aria-label={t('device.t059')}
          type="time"
          className="w-32"
          value={timeValue}
          onChange={e => {
            if (e.target.value) {
              setTimeValue(e.target.value);
              setDirty(true);
            }
          }}
        />
      </SettingItem>

      <SettingItem title={t('device.t061')}>
        <Switch
          aria-label={t('device.t063')}
          checked={skipIfIdle}
          onCheckedChange={checked => {
            setSkipIfIdle(checked);
            setDirty(true);
          }}
        />
      </SettingItem>

      {preview && (
        <div className="py-3.5">
          <p className="mb-1.5 text-xs font-medium text-muted-foreground">{t('device.t064')}</p>
          <pre className="overflow-x-auto whitespace-pre-wrap rounded-lg bg-muted/45 p-3 text-xs leading-5">
            {preview}
          </pre>
        </div>
      )}

      <div className="py-3.5">
        <Accordion type="single" collapsible>
          <AccordionItem value="howto">
            <AccordionTrigger>{t('device.t065')}</AccordionTrigger>
            <AccordionContent className="space-y-1.5 text-xs leading-5 text-muted-foreground">
              <p>
                <strong>{t('device.t066')}</strong>{t('device.t067')}</p>
              <p>
                <strong>{t('device.t068')}</strong>{t('device.t069')}</p>
              <p>
                <strong>iPhone（Bark）</strong>{t('device.t070')} <code>https://api.day.app/xxx</code> {t('device.t071')}</p>
              <p>
                <strong>{t('device.t072')}</strong>{t('device.t073')}</p>
            </AccordionContent>
          </AccordionItem>
        </Accordion>
      </div>
    </SettingsCard>
  );
}
