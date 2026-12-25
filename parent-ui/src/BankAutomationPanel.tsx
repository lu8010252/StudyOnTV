import { t } from '@/i18n';
import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { api } from './api';
import { useSaveOnLeave } from '@/hooks/use-save-on-leave';
import { Button } from '@/components/ui/button';
import { Checkbox } from '@/components/ui/checkbox';
import { Field, FieldDescription, FieldError, FieldLabel } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { SaveStatus, type SaveState } from '@/components/ui/save-status';
import { Switch } from '@/components/ui/switch';
import { Textarea } from '@/components/ui/textarea';
import { ListGroup, ListRow } from '@/components/ui/list';
import { NumberPicker } from '@/components/ui/number-picker';

const getTypeOptions = (): [string, string][] => [
  ['single', t('automation.t001')],
  ['multiple', t('automation.t002')],
  ['boolean', t('automation.t003')],
  ['text', t('automation.t004')],
  ['subjective', t('automation.t005')],
];
const inIntRange = (v: unknown, min: number, max: number) => {
  const n = Number(v);
  return v !== '' && v !== null && v !== undefined && Number.isInteger(n) && n >= min && n <= max;
};

/** 自动补题与远程题库订阅共用一份配置：同一个表单、同一次自动保存，页面上拆成两个分组。 */
export default function BankAutomationPanel({ sessionId }: { sessionId: number }) {
  const client = useQueryClient();
  const query = useQuery({ queryKey: ['bankAutomation', sessionId], queryFn: () => api('/api/bank-automation'), refetchInterval: 5000 });
  const [dirty, setDirty] = useState(false);
  const [saved, setSaved] = useState(false);
  const [form, setForm] = useState<any>({
    sources: [], autoAi: false, dailyRefill: false, minimum: 30, batch: 10, masteryAttempts: 5, masteryAccuracy: 90, topic: '', types: ['single', 'text'],
  });
  const [saveError, setSaveError] = useState('');
  const [failedSignature, setFailedSignature] = useState('');
  const signature = JSON.stringify(form);
  const latestSignature = useRef(signature);
  latestSignature.current = signature;

  useEffect(() => {
    if (query.data && !dirty) setForm((old: any) => ({ ...old, ...query.data }));
  }, [query.data, dirty]);

  const field = (key: string, value: any) => {
    setDirty(true);
    setSaved(false);
    setSaveError('');
    setForm((f: any) => ({ ...f, [key]: value }));
  };
  const updateSource = (idx: number, patch: Record<string, any>) =>
    field('sources', form.sources.map((s: any, j: number) => (idx === j ? { ...s, ...patch } : s)));

  const save = useMutation({
    mutationFn: (body: any) => api('/api/bank-automation', 'PUT', body),
    onMutate: () => setSaveError(''),
    onSuccess: (r, body) => {
      client.setQueryData(['bankAutomation', sessionId], r);
      if (latestSignature.current === JSON.stringify(body)) {
        setForm((old: any) => ({ ...old, ...r }));
        setDirty(false);
        setSaved(true);
        setFailedSignature('');
      }
    },
    onError: (e: any, body) => {
      setSaveError(e?.message || t('common.t008'));
      setFailedSignature(JSON.stringify(body));
      toast.error(e.message);
    },
  });

  const types: string[] = form.types || [];
  const trimmed = (form.sources || []).map((s: any) => ({ name: String(s?.name || '').trim(), url: String(s?.url || '').trim() }));
  const hasDraftSource = trimmed.some((s: any) => !s.name || !s.url);
  const sourceNameTooLong = trimmed.some((s: any) => s.name.length > 40);
  const sourceInvalidUrl = trimmed.some((s: any) => s.url && !/^https?:\/\/\S+/.test(s.url));
  const sourceDupName = new Set(trimmed.map((s: any) => s.name).filter(Boolean)).size !== trimmed.filter((s: any) => s.name).length;
  const sourceDupUrl = new Set(trimmed.map((s: any) => s.url).filter(Boolean)).size !== trimmed.filter((s: any) => s.url).length;
  const sourcesValid = !hasDraftSource && !sourceNameTooLong && !sourceInvalidUrl && !sourceDupName && !sourceDupUrl;
  const missingTopic = !!form.autoAi && !String(form.topic || '').trim();
  const topicTooLong = String(form.topic || '').trim().length > 2000;
  // 开启自动补题但未填出题范围时拦截自动保存，避免设备端返回「自动补题需要填写出题范围」错误
  const valid =
    sourcesValid && inIntRange(form.minimum, 1, 500) && inIntRange(form.batch, 1, 20) && inIntRange(form.masteryAttempts, 1, 100) &&
    inIntRange(form.masteryAccuracy, 50, 100) && !missingTopic && !topicTooLong && (!form.autoAi || types.length > 0);

  useEffect(() => {
    if (!dirty || !valid || save.isPending || failedSignature === signature) return;
    const timer = window.setTimeout(() => save.mutate(form), 800);
    return () => window.clearTimeout(timer);
  }, [signature, dirty, valid, save.isPending, failedSignature]);

  const saving = save.isPending && JSON.stringify(save.variables) === signature;
  useSaveOnLeave(dirty && valid && !saving && failedSignature !== signature && (() => save.mutate(form)));

  const sync = useMutation({
    mutationFn: () => api('/api/bank-automation/sync', 'POST', {}),
    onSuccess: () => {
      client.invalidateQueries({ queryKey: ['bankAutomation', sessionId] });
      client.invalidateQueries({ queryKey: ['bank'] });
      client.invalidateQueries({ queryKey: ['bank-meta'] });
      toast.message(t('automation.t006'));
    },
    onError: (e: any) => toast.error(e.message),
  });

  const status = query.data?.status;
  const saveState: SaveState = save.isPending ? 'saving' : saveError ? 'error' : dirty ? (valid ? 'pending' : 'idle') : saved ? 'saved' : 'idle';
  const syncDisabled = dirty || !valid || sync.isPending || query.data?.running;

  return (
    <>
      <ListGroup id="setting-auto-bank" title={t('automation.autoTitle')} status={<SaveStatus state={saveState} />}>
        <ListRow title={t('automation.t021')}>
          <Switch aria-label={t('automation.t021')} checked={!!form.autoAi} onCheckedChange={v => field('autoAi', v)} />
        </ListRow>
        {form.autoAi && (
          <>
            <ListRow title={t('automation.dailyRefill')}>
              <Switch aria-label={t('automation.dailyRefill')} checked={!!form.dailyRefill} onCheckedChange={v => field('dailyRefill', v)} />
            </ListRow>
            <ListRow title={t('automation.t022')}>
              <NumberPicker label={t('automation.t022')} value={Number(form.minimum) || 30} min={1} max={500} unit={t('common.t009')} presets={[10, 20, 30, 50, 100]} onChange={v => field('minimum', v)} />
            </ListRow>
            <ListRow title={t('automation.t023')}>
              <NumberPicker label={t('automation.t023')} value={Number(form.batch) || 10} min={1} max={20} unit={t('common.t009')} presets={[5, 10, 15, 20]} onChange={v => field('batch', v)} />
            </ListRow>
            <ListRow title={t('automation.t024')}>
              <NumberPicker label={t('automation.t024')} value={Number(form.masteryAttempts) || 5} min={1} max={100} unit={t('common.t010')} presets={[3, 5, 8, 10, 15]} onChange={v => field('masteryAttempts', v)} />
            </ListRow>
            <ListRow title={t('automation.t025')}>
              <NumberPicker label={t('automation.t025')} value={Number(form.masteryAccuracy) || 90} min={50} max={100} unit="%" presets={[70, 80, 85, 90, 95, 100]} onChange={v => field('masteryAccuracy', v)} />
            </ListRow>
            <Field className="gap-2 py-3.5">
              <FieldLabel>{t('automation.t026')}</FieldLabel>
              <div className="flex flex-wrap gap-x-4 gap-y-2">
                {getTypeOptions().map(([value, label]) => (
                  <Field key={value} orientation="horizontal" className="w-auto gap-2">
                    <Checkbox id={`auto-type-${value}`} checked={types.includes(value)} onCheckedChange={checked => field('types', checked ? [...types, value] : types.filter((item: string) => item !== value))} />
                    <FieldLabel htmlFor={`auto-type-${value}`} className="font-normal">{label}</FieldLabel>
                  </Field>
                ))}
              </div>
              {types.length === 0 && <FieldError>{t('automation.t027')}</FieldError>}
            </Field>
            <Field data-invalid={missingTopic || topicTooLong} className="gap-2 py-3.5">
              <FieldLabel htmlFor="auto-ai-topic" className="font-normal">{t('automation.t028')}</FieldLabel>
              <Textarea id="auto-ai-topic" aria-invalid={missingTopic || topicTooLong} placeholder={t('automation.t029')} value={form.topic} onChange={e => field('topic', e.target.value)} />
              {missingTopic && <FieldError>{t('automation.t028')} · {t('device.t107')}</FieldError>}
              {topicTooLong && <FieldError>{t('automation.t031')}</FieldError>}
            </Field>
          </>
        )}
      </ListGroup>

      <ListGroup
        id="setting-bank-sources"
        title={t('v4.advancedSources')}
        footer={
          <>
            <div className="me-auto min-w-0 space-y-0.5 text-xs text-muted-foreground">
              {status?.at && <p className="tabular-nums">{t('automation.t032')}{new Date(status.at).toLocaleString()} {status.message || ''}</p>}
              {status?.skipReason && <p className="text-foreground/80">{status.skipReason}</p>}
              {(status?.sources || []).map((s: any) => <p key={s.name}>{s.name}：{s.ok ? t('automation.t033', { p1: s.imported }) : s.message}</p>)}
              {status?.generated !== undefined && <p>{t('automation.t034')} {status.generated} {t('automation.t035')} {status.pausedMastered || 0} {t('common.t009')}</p>}
            </div>
            <Button type="button" variant="outline" size="sm" disabled={syncDisabled} onClick={() => sync.mutate()}>
              {query.data?.running ? t('automation.t036') : t('automation.t037')}
            </Button>
          </>
        }
      >
        {form.sources.map((source: any, i: number) => (
          <div key={i} className="grid gap-2 py-3.5 lg:grid-cols-[9rem_minmax(0,1fr)_auto_auto] lg:items-center">
            <Input aria-label={t('automation.t011')} placeholder={t('automation.t012')} value={source.name} onChange={e => updateSource(i, { name: e.target.value })} />
            <Input aria-label={t('automation.t013')} placeholder="https://…/questions.json" value={source.url} onChange={e => updateSource(i, { url: e.target.value })} />
            <div className="flex items-center justify-between gap-2 lg:justify-start">
              <Field orientation="horizontal" className="w-auto gap-2">
                <Checkbox id={`source-enabled-${i}`} checked={source.enabled !== false} onCheckedChange={checked => updateSource(i, { enabled: checked === true })} />
                <FieldLabel htmlFor={`source-enabled-${i}`} className="font-normal">{t('automation.t014')}</FieldLabel>
              </Field>
              <Button type="button" variant="ghost" size="sm" onClick={() => field('sources', form.sources.filter((_: any, j: number) => i !== j))}>{t('automation.t015')}</Button>
            </div>
          </div>
        ))}
        <ListRow
          title={<span className="text-primary">{t('automation.t010')}</span>}
          chevron={false}
          onClick={form.sources.length >= 20 ? undefined : () => field('sources', [...form.sources, { name: '', url: '', enabled: true }])}
        />
        {(hasDraftSource || sourceNameTooLong || sourceInvalidUrl || sourceDupName || sourceDupUrl) && (
          <div className="space-y-1 py-3">
            {hasDraftSource && <FieldDescription className="text-status-warning">{t('automation.t016')}</FieldDescription>}
            {sourceNameTooLong && <FieldError>{t('automation.t017')}</FieldError>}
            {sourceInvalidUrl && <FieldError>{t('automation.t018')}</FieldError>}
            {sourceDupName && <FieldError>{t('automation.t019')}</FieldError>}
            {sourceDupUrl && <FieldError>{t('automation.t020')}</FieldError>}
          </div>
        )}
      </ListGroup>
    </>
  );
}
