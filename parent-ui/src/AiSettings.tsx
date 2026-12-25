import { t } from '@/i18n';
import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { RefreshCw } from 'lucide-react';
import { toast } from 'sonner';
import { useSaveOnLeave } from '@/hooks/use-save-on-leave';
import { Button } from '@/components/ui/button';
import { Field, FieldDescription, FieldLabel } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { SaveStatus, type SaveState } from '@/components/ui/save-status';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { Switch } from '@/components/ui/switch';
import { api } from './api';
import { builtinProviders, type Provider } from './ai-providers';
import { ListGroup, ListRow, ListFold } from '@/components/ui/list';

const emptyForm = { provider: 'deepseek', endpoint: '', model: '', apiKey: '', hasKey: false, vision: false, temperature: 0 };

/** 模型 API：预设服务商只需选服务商并填 Key，接口地址与模型名收在「自定义配置」里；改动停顿后自动保存。 */
export default function AiSettings({ sessionId }: { sessionId: number }) {
  const client = useQueryClient();
  const settings = useQuery({ queryKey: ['grading', sessionId], queryFn: () => api('/api/grading') });
  const [form, setForm] = useState(emptyForm);
  const [dirty, setDirty] = useState(false);
  const [saved, setSaved] = useState(false);
  const [failedSignature, setFailedSignature] = useState('');
  const [result, setResult] = useState<{ ok: boolean; message: string } | null>(null);
  const providers: Provider[] = settings.data?.providers?.length ? settings.data.providers : builtinProviders;
  const provider = providers.find(p => p.id === form.provider);
  const data = settings.data;
  const ready = !!(data?.endpoint && data?.model && (data?.hasKey || data?.provider === 'ollama' || data?.provider === 'custom'));
  const signature = JSON.stringify({ ...form, hasKey: undefined });
  const latestSignature = useRef(signature);
  latestSignature.current = signature;

  useEffect(() => {
    if (!settings.data) return;
    setForm(f => ({
      ...f,
      hasKey: !!settings.data.hasKey,
      ...(!dirty
        ? {
            provider: settings.data.provider || 'deepseek',
            endpoint: settings.data.endpoint || '',
            model: settings.data.model || '',
            vision: !!settings.data.vision,
            temperature: Number(settings.data.temperature ?? 0),
          }
        : {}),
    }));
  }, [settings.data, dirty]);

  const edit = (patch: Partial<typeof emptyForm>) => {
    setDirty(true);
    setSaved(false);
    setResult(null);
    setForm(f => ({ ...f, ...patch }));
  };

  function pick(id: string) {
    const p = providers.find(x => x.id === id);
    edit({
      provider: id,
      ...(p && p.id !== 'custom' ? { endpoint: p.baseUrl, model: form.vision && p.visionModel ? p.visionModel : p.model } : {}),
    });
  }

  function toggleVision(checked: boolean) {
    const swap = checked && provider?.visionModel && (!form.model || form.model === provider.model);
    edit({ vision: checked, model: swap ? provider!.visionModel : form.model });
  }

  const endpointError = (() => {
    if (!form.endpoint.trim()) return '';
    try {
      if (/^https?:$/.test(new URL(form.endpoint.trim()).protocol)) return '';
    } catch {
      /* 地址格式不对，走下面的提示 */
    }
    return t('ai.t014');
  })();
  const temperatureError = !Number.isFinite(form.temperature) || form.temperature < 0 || form.temperature > 2 ? t('ai.t015') : '';
  const valid = !endpointError && !temperatureError;

  const test = useMutation({
    mutationFn: () => api('/api/grading/test', 'POST', { endpoint: form.endpoint, model: form.model, apiKey: form.apiKey, vision: form.vision, temperature: form.temperature }),
    onSuccess: (r: any) => setResult({ ok: r.ok, message: r.message + (r.ms ? t('ai.t012', { p1: (r.ms / 1000).toFixed(1) }) : '') }),
    onError: (e: any) => setResult({ ok: false, message: e.message }),
  });

  const save = useMutation({
    // 批改方式与及格分在「学情 → 批改」里改，这里不带上，免得用旧值覆盖
    mutationFn: (body: typeof emptyForm) =>
      api('/api/grading', 'PUT', {
        provider: body.provider,
        endpoint: body.endpoint.trim(),
        model: body.model.trim(),
        apiKey: body.apiKey,
        vision: body.vision,
        temperature: body.temperature,
      }),
    onSuccess: (res: any, body) => {
      client.setQueryData(['grading', sessionId], (old: any) => (res && typeof res === 'object' ? { ...(old || {}), ...res } : old));
      if (latestSignature.current === JSON.stringify({ ...body, hasKey: undefined })) {
        setDirty(false);
        setSaved(true);
        setFailedSignature('');
        // Key 留在输入框里：输入中途停顿也会触发保存，擦掉的话接着输入的后半段会被当成完整的 Key
        setForm(f => ({ ...f, hasKey: typeof res?.hasKey === 'boolean' ? res.hasKey : f.apiKey ? true : f.hasKey }));
      }
      client.invalidateQueries({ queryKey: ['grading', sessionId] });
    },
    onError: (e: any, body) => {
      setFailedSignature(JSON.stringify({ ...body, hasKey: undefined }));
      toast.error(e.message);
    },
  });

  useEffect(() => {
    if (!dirty || !valid || !settings.data || save.isPending || failedSignature === signature) return;
    const timer = window.setTimeout(() => save.mutate(form), 900);
    return () => window.clearTimeout(timer);
  }, [dirty, valid, settings.data, save.isPending, failedSignature, signature]);

  const saving = save.isPending && !!save.variables && JSON.stringify({ ...save.variables, hasKey: undefined }) === signature;
  useSaveOnLeave(dirty && valid && !!settings.data && !saving && failedSignature !== signature && (() => save.mutate(form)));

  const saveState: SaveState = save.isPending ? 'saving' : failedSignature === signature ? 'error' : dirty ? (valid ? 'pending' : 'error') : saved ? 'saved' : 'idle';
  const status = ready ? (data?.hasKey ? t('ai.t039') : t('ai.t040')) : t('ai.t041');
  const customNeeded =
    form.provider === 'custom' ||
    form.provider === 'ollama' ||
    (!!provider && provider.id !== 'custom' && ((!!form.endpoint && form.endpoint !== provider.baseUrl) || (!!form.model && form.model !== provider.model && form.model !== provider.visionModel)));

  return (
    <ListGroup
      id="setting-ai"
      title={t('ai.t016')}
      hint={status}
      status={<SaveStatus state={saveState} />}
      footer={
        <Button type="button" variant="outline" disabled={test.isPending} onClick={() => test.mutate()}>
          {test.isPending ? <RefreshCw className="animate-spin" /> : null}
          {test.isPending ? t('ai.t032') : t('ai.t033')}
        </Button>
      }
    >
      <ListRow title={t('ai.t018')} hint={provider?.note}>
        <Select value={form.provider} onValueChange={pick}>
          <SelectTrigger variant="inline" id="ai-provider" aria-label={t('ai.t018')}>
            <SelectValue>{provider?.name || t('ai.t019')}</SelectValue>
          </SelectTrigger>
          <SelectContent>
            {providers.map(p => (
              <SelectItem key={p.id} value={p.id}>{p.name}</SelectItem>
            ))}
          </SelectContent>
        </Select>
      </ListRow>
      <ListRow title="API Key" stacked>
        <div className="flex w-full min-w-0 items-center gap-3 sm:w-72">
          <Input
            id="ai-key"
            type="password"
            autoComplete="off"
            aria-label="API Key"
            className="min-w-0 flex-1"
            value={form.apiKey}
            onChange={e => edit({ apiKey: e.target.value })}
            placeholder={form.hasKey ? t('ai.t021') : t('ai.t022')}
          />
          {provider?.keyUrl && (
            <a href={provider.keyUrl} target="_blank" rel="noreferrer" className="shrink-0 py-2 text-sm text-primary underline underline-offset-4">
              {t('ai.t023')}
            </a>
          )}
        </div>
      </ListRow>
      <ListFold id="setting-ai-custom" title={t('ai.customConfig')} forceOpen={customNeeded}>
        <Field className="py-3.5" data-invalid={!!endpointError}>
          <FieldLabel htmlFor="ai-endpoint" className="font-normal">{t('ai.t020')}</FieldLabel>
          <Input id="ai-endpoint" aria-invalid={!!endpointError} value={form.endpoint} onChange={e => edit({ endpoint: e.target.value })} placeholder="https://api.deepseek.com/v1" />
          {endpointError && <FieldDescription className="text-destructive">{endpointError}</FieldDescription>}
        </Field>
        <Field className="py-3.5">
          <FieldLabel htmlFor="ai-model" className="font-normal">{t('ai.t024')}</FieldLabel>
          <Input id="ai-model" value={form.model} onChange={e => edit({ model: e.target.value })} placeholder={provider?.model || t('ai.t025')} />
        </Field>
        <ListRow title={t('ai.t026')}>
          <Switch aria-label={t('ai.t026')} checked={form.vision} onCheckedChange={toggleVision} />
        </ListRow>
        <Field className="py-3.5" data-invalid={!!temperatureError}>
          <FieldLabel htmlFor="ai-temperature" className="font-normal">{t('ai.t029')}</FieldLabel>
          <Input
            id="ai-temperature"
            type="number"
            min="0"
            max="2"
            step="0.1"
            aria-invalid={!!temperatureError}
            value={form.temperature}
            onChange={e => edit({ temperature: e.target.value === '' ? 0 : Number(e.target.value) })}
          />
          <FieldDescription>{temperatureError || t('ai.t030')}</FieldDescription>
        </Field>
      </ListFold>
      {result && <ListRow title={result.ok ? t('ai.t034') : t('ai.t035')} hint={result.message} />}
    </ListGroup>
  );
}
