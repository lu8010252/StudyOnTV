import { t } from '@/i18n';
import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { api } from '@/api';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { SaveStatus } from '@/components/ui/save-status';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { Switch } from '@/components/ui/switch';
import { mutationSaveState } from '@/components/settings/save-state';
import { ListRow } from '@/components/ui/list';

const getChannelOptions = () => [
  ['auto', t('device.t024')],
  ['wecom', t('device.t025')],
  ['feishu', t('device.t026')],
  ['dingtalk', t('device.t027')],
  ['bark', t('device.t028')],
  ['serverchan', t('device.t029')],
  ['custom', t('device.t030')],
] as const;

const placeholderFor = (localOnly: boolean) => (localOnly ? 'http://192.168.1.20:8123/api/webhook/study' : 'https://…');

const pad2 = (n: number) => String(Math.max(0, Math.min(59, Math.trunc(n) || 0))).padStart(2, '0');

function parseTime(raw: string) {
  const [hStr, mStr] = raw.split(':');
  return {
    hour: Math.max(0, Math.min(23, Number.parseInt(hStr || '21', 10) || 0)),
    minute: Math.max(0, Math.min(59, Number.parseInt(mStr || '0', 10) || 0)),
  };
}

/** 每日学习日报推送：开关与选择立即保存，网址与密钥在输入框失焦后保存。 */
export default function DeviceDailyReportSection({ sessionId, localOnly }: { sessionId: number; localOnly: boolean }) {
  const client = useQueryClient();
  const query = useQuery({ queryKey: ['daily-report', sessionId], queryFn: () => api('/api/daily-report') });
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
  const [tick, setTick] = useState(0);
  const [preview, setPreview] = useState('');
  const again = useRef(false);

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

  const hasEffectiveUrl = !!url.trim() || (!!data?.hasUrl && !clearUrl);
  const showDingTalkSecret = channel === 'dingtalk' || (channel === 'auto' && (url.toLowerCase().includes('oapi.dingtalk.com') || data?.detectedChannel === 'dingtalk'));

  const save = useMutation({
    mutationFn: () => {
      const { hour, minute } = parseTime(timeValue);
      return api('/api/daily-report', 'PUT', {
        enabled, channel, url: url.trim(), clearUrl: clearUrl && !url.trim(), secret: secret.trim(), clearSecret: clearSecret && !secret.trim(), hour, minute, skipIfIdle,
      });
    },
    onSuccess: (result: any) => {
      client.setQueryData(['daily-report', sessionId], result);
      setUrl('');
      setClearUrl(false);
      setSecret('');
      setClearSecret(false);
      setDirty(false);
    },
    onError: (err: any) => {
      toast.error(err?.message || t('device.t034'));
      // 没有待提交的文字时回到设备上的真实状态，避免开关停在保存失败的位置
      if (!url.trim() && !secret.trim()) setDirty(false);
    },
    onSettled: () => {
      if (again.current) {
        again.current = false;
        setTick(n => n + 1);
      }
    },
  });

  // 每次改动都排一次保存；保存途中又有改动，等这次结束后再补存一次
  useEffect(() => {
    if (tick === 0) return;
    if (save.isPending) again.current = true;
    else save.mutate();
  }, [tick]);
  const change = (apply: () => void, saveNow = true) => {
    apply();
    setDirty(true);
    if (saveNow) setTick(n => n + 1);
  };

  const test = useMutation({
    mutationFn: () => api('/api/daily-report/test', 'POST', { channel, url: url.trim(), clearUrl: clearUrl && !url.trim(), secret: secret.trim(), clearSecret: clearSecret && !secret.trim() }),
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
  const labels: Record<string, string> = Object.fromEntries(getChannelOptions());
  const detectedLabel = data?.detectedChannel ? labels[data.detectedChannel] || data.detectedChannel : '';
  const urlSet = !!data?.hasUrl && !clearUrl;
  const secretSet = !!data?.hasSecret && !clearSecret;
  const saveState = mutationSaveState(save);
  const saveOnBlur = (changed: boolean) => { if (changed) setTick(n => n + 1); };

  return (
    <>
      <ListRow
        title={t('device.t042')}
        hint={
          lastStatus?.lastAttemptAt ? (
            <span className="inline-flex flex-wrap items-center gap-1.5">
              <Badge variant={lastStatus.ok ? 'secondary' : 'destructive'}>{lastStatus.ok ? t('device.t043') : t('device.t044')}</Badge>
              <span>{new Date(lastStatus.lastAttemptAt).toLocaleString('zh-CN', { hour12: false })} · {lastStatus.message}</span>
            </span>
          ) : undefined
        }
      >
        <Switch aria-label={t('device.t046')} checked={enabled} onCheckedChange={checked => change(() => setEnabled(checked))} />
      </ListRow>

      <ListRow title={t('device.t047')}>
        <Select value={channel} onValueChange={value => change(() => setChannel(value))}>
          <SelectTrigger variant="inline" aria-label={t('device.t047')}>
            <SelectValue />
          </SelectTrigger>
          <SelectContent>
            {getChannelOptions().map(([value, label]) => (
              <SelectItem key={value} value={value}>{label}</SelectItem>
            ))}
          </SelectContent>
        </Select>
      </ListRow>

      <ListRow
        stacked
        title={t('device.t049')}
        hint={urlSet ? t('device.t050', { p1: data.urlHint, p2: detectedLabel ? `（${detectedLabel}）` : '' }) : undefined}
      >
        <div className="flex w-full items-center gap-2 sm:w-80">
          <Input
            aria-label={t('device.t049')}
            type="url"
            autoComplete="off"
            spellCheck={false}
            value={url}
            onChange={e => change(() => { setUrl(e.target.value); if (e.target.value) setClearUrl(false); }, false)}
            onBlur={() => saveOnBlur(!!url.trim())}
            placeholder={urlSet ? t('device.t052') : placeholderFor(localOnly)}
          />
          {urlSet && !url && (
            <Button type="button" variant="ghost" size="sm" onClick={() => change(() => { setClearUrl(true); setEnabled(false); })}>
              {t('common.t019')}
            </Button>
          )}
        </div>
      </ListRow>

      {showDingTalkSecret && (
        <ListRow stacked title={t('device.t053')} hint={secretSet ? t('device.t054') : t('device.t055')}>
          <div className="flex w-full items-center gap-2 sm:w-80">
            <Input
              aria-label={t('device.t056')}
              type="password"
              autoComplete="off"
              value={secret}
              onChange={e => change(() => { setSecret(e.target.value); if (e.target.value) setClearSecret(false); }, false)}
              onBlur={() => saveOnBlur(!!secret.trim())}
              placeholder={secretSet ? t('device.t057') : t('device.t058')}
            />
            {secretSet && !secret && (
              <Button type="button" variant="ghost" size="sm" onClick={() => change(() => setClearSecret(true))}>
                {t('common.t019')}
              </Button>
            )}
          </div>
        </ListRow>
      )}

      <ListRow title={t('device.t059')}>
        <Input
          aria-label={t('device.t059')}
          type="time"
          className="w-32"
          value={timeValue}
          onChange={e => { if (e.target.value) change(() => setTimeValue(e.target.value), false); }}
          onBlur={() => saveOnBlur(dirty)}
        />
      </ListRow>

      <ListRow title={t('device.t061')}>
        <Switch aria-label={t('device.t063')} checked={skipIfIdle} onCheckedChange={checked => change(() => setSkipIfIdle(checked))} />
      </ListRow>

      <div className="flex justify-end py-3">
        <Button type="button" variant="outline" size="sm" disabled={test.isPending || !hasEffectiveUrl} onClick={() => test.mutate()}>
          {test.isPending ? t('device.t040') : t('device.t041')}
        </Button>
      </div>

      {preview && (
        <div className="py-3.5">
          <p className="mb-1.5 text-xs font-medium text-muted-foreground">{t('device.t064')}</p>
          <pre className="overflow-x-auto whitespace-pre-wrap rounded-lg bg-muted/45 p-3 text-xs leading-5">{preview}</pre>
        </div>
      )}
      {saveState !== 'idle' && (
        <div className="flex justify-end py-2">
          <SaveStatus state={saveState} />
        </div>
      )}
    </>
  );
}
