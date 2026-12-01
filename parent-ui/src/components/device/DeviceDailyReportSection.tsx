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

const CHANNEL_OPTIONS = [
  ['auto', '自动识别（推荐）'],
  ['wecom', '企业微信群机器人'],
  ['feishu', '飞书群机器人'],
  ['dingtalk', '钉钉群机器人'],
  ['bark', 'Bark（iPhone 推送）'],
  ['serverchan', 'Server酱（微信推送）'],
  ['custom', '自定义 JSON Webhook'],
] as const;

const CHANNEL_LABELS: Record<string, string> = Object.fromEntries(CHANNEL_OPTIONS);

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
      return 'https://api.day.app/你的设备Key';
    case 'serverchan':
      return 'https://sctapi.ftqq.com/SCTxxx.send';
    default:
      return '粘贴企业微信 / 飞书 / 钉钉 / Bark / Server酱地址';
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
      toast.success('每日学习日报推送已保存');
    },
    onError: (err: any) => toast.error(err?.message || '保存失败'),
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
        toast.success(result.message || '已推送今日学习日报');
        if (result.preview) setPreview(result.preview);
      } else {
        toast.error(result?.message || '测试推送失败');
      }
    },
    onError: (err: any) => toast.error(err?.message || '测试推送失败'),
  });

  const lastStatus = data?.status;
  const detectedLabel = data?.detectedChannel ? CHANNEL_LABELS[data.detectedChannel] || data.detectedChannel : '';

  return (
    <SettingsCard
      title="每日学习日报推送"
      icon={Bell}
      description={
        localOnly
          ? '仅本地隐私版只支持推送到本机或局域网内的 Webhook（如本地 Home Assistant / Gotify）。'
          : '每天定时把今日答题、正确率和观看时长推送到微信、飞书、钉钉或 iPhone，不在家也能看到。'
      }
      footer={
        <>
          <Button
            type="button"
            variant="outline"
            disabled={test.isPending || !hasEffectiveUrl}
            onClick={() => test.mutate()}
          >
            <Send />
            {test.isPending ? '推送中…' : '立即推送今日日报'}
          </Button>
          <Button type="button" disabled={save.isPending} onClick={() => save.mutate()}>
            {save.isPending ? '保存中…' : '保存设置'}
          </Button>
        </>
      }
    >
      <SettingItem
        title="开启每日定时推送"
        description={
          lastStatus?.lastAttemptAt ? (
            <span className="inline-flex flex-wrap items-center gap-1.5">
              <Badge variant={lastStatus.ok ? 'secondary' : 'destructive'}>
                {lastStatus.ok ? '上次成功' : '上次失败'}
              </Badge>
              <span>
                {new Date(lastStatus.lastAttemptAt).toLocaleString('zh-CN', { hour12: false })} ·{' '}
                {lastStatus.message}
              </span>
            </span>
          ) : (
            '电视通电联网时，每天到达设定时间自动推送一次（不会重复发）。'
          )
        }
      >
        <Switch
          aria-label="开启每日学习日报推送"
          checked={enabled}
          onCheckedChange={checked => {
            setEnabled(checked);
            setDirty(true);
          }}
        />
      </SettingItem>

      <SettingItem title="推送渠道" description="直接粘贴地址通常选「自动识别」即可。">
        <Select
          value={channel}
          onValueChange={value => {
            setChannel(value);
            setDirty(true);
          }}
        >
          <SelectTrigger aria-label="推送渠道" className="w-48">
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
        title="Webhook 地址"
        description={
          data?.hasUrl && !clearUrl
            ? `已保存：${data.urlHint}${detectedLabel ? `（${detectedLabel}）` : ''}；留空保存将保留原地址，地址不会明文回显。`
            : '地址仅保存在电视本地，不随备份文件明文导出。'
        }
      >
        <div className="flex w-full items-center gap-2 sm:w-80">
          <Input
            aria-label="Webhook 地址"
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
              data?.hasUrl && !clearUrl ? '已保存（输入新地址可替换）' : placeholderFor(channel, localOnly)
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
            >
              清空
            </Button>
          )}
        </div>
      </SettingItem>

      {showDingTalkSecret && (
        <SettingItem
          wideControl
          title="钉钉加签密钥（可选）"
          description={
            data?.hasSecret && !clearSecret
              ? '已保存加签密钥；若机器人只设置了关键词（如「学习」或「日报」），无需填写。'
              : '钉钉机器人安全设置勾选「加签」时填写 SEC 开头的密钥；勾选「自定义关键词」填「学习」即可留空。'
          }
        >
          <div className="flex w-full items-center gap-2 sm:w-80">
            <Input
              aria-label="钉钉加签密钥"
              type="password"
              autoComplete="off"
              value={secret}
              onChange={e => {
                setSecret(e.target.value);
                if (e.target.value) setClearSecret(false);
                setDirty(true);
              }}
              placeholder={data?.hasSecret && !clearSecret ? '已保存（输入新密钥可替换）' : 'SEC...（可选）'}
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
              >
                清空
              </Button>
            )}
          </div>
        </SettingItem>
      )}

      <SettingItem title="每日推送时间" description="按设备时区计算；若当时关机，当天稍后开机也会补发一次。">
        <Input
          aria-label="每日推送时间"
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

      <SettingItem title="无记录时跳过" description="当天既没有答题也没有观看记录时，不发送空日报。">
        <Switch
          aria-label="无记录时跳过推送"
          checked={skipIfIdle}
          onCheckedChange={checked => {
            setSkipIfIdle(checked);
            setDirty(true);
          }}
        />
      </SettingItem>

      {preview && (
        <div className="py-3.5">
          <p className="mb-1.5 text-xs font-medium text-muted-foreground">本次推送内容预览</p>
          <pre className="overflow-x-auto whitespace-pre-wrap rounded-lg bg-muted/45 p-3 text-xs leading-5">
            {preview}
          </pre>
        </div>
      )}

      <div className="py-3.5">
        <Accordion type="single" collapsible>
          <AccordionItem value="howto">
            <AccordionTrigger>如何获取推送地址</AccordionTrigger>
            <AccordionContent className="space-y-1.5 text-xs leading-5 text-muted-foreground">
              <p>
                <strong>企业微信</strong>：在家庭群右上角「添加群机器人」→ 复制 Webhook 地址（微信里可直接收到）。
              </p>
              <p>
                <strong>飞书 / 钉钉</strong>：群设置 → 群机器人 → 添加自定义机器人；钉钉关键词可填「学习」或填加签密钥。
              </p>
              <p>
                <strong>iPhone（Bark）</strong>：安装免费开源 App Bark，复制形如 <code>https://api.day.app/xxx</code> 的链接。
              </p>
              <p>
                <strong>Server酱</strong>：微信扫码登录 Server酱，复制 SendKey 对应的推送地址即可直达微信服务号。
              </p>
            </AccordionContent>
          </AccordionItem>
        </Accordion>
      </div>
    </SettingsCard>
  );
}
