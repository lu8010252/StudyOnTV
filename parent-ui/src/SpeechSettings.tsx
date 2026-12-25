import { t } from '@/i18n';
import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { api } from './api';
import { useSaveOnLeave } from '@/hooks/use-save-on-leave';
import { Button } from '@/components/ui/button';
import { Field, FieldDescription, FieldError, FieldLabel } from '@/components/ui/field';
import { InlineConfirm } from '@/components/ui/inline-confirm';
import { Input } from '@/components/ui/input';
import { SaveStatus, type SaveState } from '@/components/ui/save-status';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { ListRow } from '@/components/ui/list';

// deepseek：DeepSeek 语音合成。老电视（华为智慧屏、TCL 等）常常没有内置朗读引擎，选这个才有声音
const modes = ['system', 'edge', 'auto', 'deepseek', 'azure', 'aliyun'];
const modeLabels: Record<string, string> = {
  get system() { return t('speech.t001'); },
  get edge() { return t('speech.t002'); },
  get auto() { return t('speech.t003'); },
  get deepseek() { return t('speech.t004'); },
  azure: 'Azure',
  get aliyun() { return t('speech.t005'); },
};
// 每种通路一句话说清区别和前提，家长不用猜为什么点朗读没声音（#128）
const modeHints: Record<string, string> = {
  get system() { return t('speech.t006'); },
  get edge() { return t('speech.t007'); },
  get auto() { return t('speech.t008'); },
  get deepseek() { return t('speech.t009'); },
  get azure() { return t('speech.t010'); },
  get aliyun() { return t('speech.t011'); },
};
const getSpeechRates = (): [string, string][] => [['0.8', t('speech.t012')], ['1', t('speech.t013')], ['1.2', t('speech.t014')], ['1.4', t('speech.t015')]];
const getEdgeVoices = (): [string, string][] => [['auto', t('speech.t016')], ['zh-CN-XiaoxiaoNeural', t('speech.t017')], ['zh-CN-YunxiNeural', t('speech.t018')], ['zh-CN-YunjianNeural', t('speech.t019')], ['zh-CN-XiaoyiNeural', t('speech.t020')], ['zh-HK-HiuGaaiNeural', t('speech.t021')], ['zh-TW-HsiaoChenNeural', t('speech.t022')], ['en-US-JennyNeural', t('speech.t023')], ['en-GB-SoniaNeural', t('speech.t024')]];
const getDeepseekVoices = (): [string, string][] => [['stella', t('speech.t025')], ['tide', t('speech.t026')]];
const getRecognizeModes = (): [string, string][] => [['system', t('speech.t027')], ['auto', t('speech.t028')], ['deepseek', t('speech.t029')]];
/** #126：设备级朗读语言。空 = 跟随每道题的标注，"system" = 跟随系统语言 */
const getReadLanguages = (): [string, string][] => [['auto', t('speech.t030')], ['system', t('bank.t237')], ['zh-CN', t('speech.t031')], ['zh-HK', t('speech.t032')], ['en-US', t('bank.t235')], ['en-GB', t('bank.t236')]];
const readLanguageValue = (value: any) => (getReadLanguages().some(([v]) => v === value) ? value : 'auto');
const labels: Record<string, string> = {
  get azureRegion() { return t('speech.t036'); },
  get azureVoice() { return t('speech.t037'); },
  azureKey: 'Azure Key',
  get aliyunAppKey() { return t('speech.t038'); },
  get aliyunAccessKeyId() { return t('speech.t039'); },
  get aliyunSecret() { return t('speech.t040'); },
  get aliyunVoice() { return t('speech.t041'); },
  deepseekKey: 'DeepSeek API Key',
  get deepseekVoice() { return t('speech.t042'); },
  get recognizeMode() { return t('speech.t043'); },
};
const azureFields = ['azureRegion', 'azureVoice', 'azureKey'];
const aliyunFields = ['aliyunAppKey', 'aliyunAccessKeyId', 'aliyunSecret', 'aliyunVoice'];
const deepseekFields = ['deepseekKey', 'deepseekVoice'];

function validate(form: any) {
  const errors: Record<string, string> = {};
  if (!modes.includes(form.mode)) errors.mode = t('speech.t044');
  if (String(form.readLanguage ?? '') !== '' && form.readLanguage !== 'zh-TW' && readLanguageValue(form.readLanguage) === 'auto') errors.readLanguage = t('speech.t045');
  if (form.recognizeMode && !getRecognizeModes().some(([value]) => value === form.recognizeMode)) errors.recognizeMode = t('speech.t046');
  if (form.deepseekVoice && !getDeepseekVoices().some(([value]) => value === form.deepseekVoice)) errors.deepseekVoice = t('speech.t047');
  for (const key of [...azureFields, ...aliyunFields, ...deepseekFields]) {
    const limit = key === 'azureKey' || key === 'aliyunSecret' ? 500 : 200;
    if (String(form[key] ?? '').length > limit) errors[key] = t('speech.t049', { p1: labels[key], p2: limit });
  }
  if (!/^[a-z0-9-]*$/.test(String(form.azureRegion ?? '').trim())) errors.azureRegion = t('speech.t050');
  return errors;
}

/** 整机共用的朗读引擎与语音识别；每个孩子是否自动朗读在「规则」里按孩子保存。 */
export default function SpeechSettings({ sessionId }: { sessionId: number }) {
  const speechRates = getSpeechRates(), edgeVoices = getEdgeVoices(), deepseekVoices = getDeepseekVoices();
  const recognizeModes = getRecognizeModes(), readLanguages = getReadLanguages();
  const client = useQueryClient();
  const query = useQuery({ queryKey: ['speech', sessionId], queryFn: () => api('/api/speech') });
  const [form, setForm] = useState<any>({ mode: 'auto' });
  const [dirty, setDirty] = useState(false);
  const [saved, setSaved] = useState(false);
  const [saveError, setSaveError] = useState('');
  const [failedSignature, setFailedSignature] = useState('');
  const [customDeepseekKey, setCustomDeepseekKey] = useState(false);
  // #128 本地语音自检：探测会阻塞设备端几百毫秒到 3 秒，只在点按钮时跑，不进自动保存
  const [probe, setProbe] = useState<any>(null);
  const [probing, setProbing] = useState(false);
  const [testing, setTesting] = useState(false);
  const errors = validate(form);
  const validationError = Object.values(errors)[0] || '';
  const signature = JSON.stringify(form);
  const latestSignature = useRef(signature);
  latestSignature.current = signature;
  const dirtyRef = useRef(dirty);
  dirtyRef.current = dirty;
  // 刷新设置时保留输入框里已经填的 Key：自动保存成功后如果把它擦空，输入慢一点就会被擦掉一半，看起来像「保存不了」
  useEffect(() => {
    if (query.data && !dirty) {
      setForm((old: any) => ({ ...query.data, azureKey: old.azureKey, aliyunSecret: old.aliyunSecret, deepseekKey: old.deepseekKey }));
    }
  }, [query.data, dirty]);
  const change = (key: string, value: any) => {
    setDirty(true);
    setSaved(false);
    setSaveError('');
    setForm((old: any) => ({ ...old, [key]: value }));
  };
  const checkTts = async () => {
    setProbing(true);
    try {
      const probeUrl = `/api/speech/probe?language=${encodeURIComponent(form.readLanguage || '')}`;
      const [result, engines] = await Promise.all([api(probeUrl), api('/api/speech/engines')]);
      setProbe({ ...result, engines: engines?.engines || [] });
    } catch (e: any) {
      setProbe({ ok: false, hint: t('speech.t051') + (e?.message || t('speech.t052')) });
    } finally {
      setProbing(false);
    }
  };
  const testSpeak = async () => {
    setTesting(true);
    try {
      const result = await api('/api/speech/test', 'POST', { text: t('speech.t053') });
      const ok = result?.ok !== false && result?.reason !== 'engine-unavailable';
      setProbe((old: any) => ({ ...old, testOk: ok, testHint: ok ? t('speech.t054') : `${t('speech.t056')}${result?.message || result?.reason || t('speech.t055')}` }));
    } catch (e: any) {
      setProbe((old: any) => ({ ...old, testOk: false, testHint: t('speech.t056') + (e?.message || t('speech.t052')) }));
    } finally {
      setTesting(false);
    }
  };
  const installVoice = async () => {
    try {
      const result = await api('/api/speech/install-voice', 'POST', {});
      if (!result?.ok) setProbe((old: any) => ({ ...old, hint: t('speech.t057') }));
    } catch (e: any) {
      setProbe((old: any) => ({ ...old, hint: t('speech.t058') + (e?.message || t('speech.t059')) }));
    }
  };
  const save = useMutation({
    // 朗读开关与朗读内容按孩子存在「规则」，整机语音设置保存时不能带上旧值覆盖
    mutationFn: (body: any) => {
      const { clearKeys: _c, autoRead: _a, readScope: _s, ...payload } = body || {};
      return api('/api/speech', 'PUT', payload);
    },
    onMutate: () => setSaveError(''),
    onSuccess: (r, body) => {
      client.setQueryData(['speech', sessionId], r);
      void client.invalidateQueries({ queryKey: ['state', sessionId] });
      if (latestSignature.current === JSON.stringify(body)) {
        setForm((old: any) => ({ ...r, azureKey: old.azureKey, aliyunSecret: old.aliyunSecret, deepseekKey: old.deepseekKey }));
        setDirty(false);
        setSaved(true);
        setFailedSignature('');
      }
    },
    onError: (e: any, body) => {
      setSaveError(e.message || t('common.t008'));
      setFailedSignature(JSON.stringify(body));
    },
  });
  const clearKeys = useMutation({
    mutationFn: () => api('/api/speech', 'PUT', { clearKeys: true }),
    onMutate: () => {
      setSaveError('');
      setSaved(false);
      setFailedSignature('');
      setDirty(false);
      setForm((old: any) => {
        const { clearKeys: _c, ...rest } = old || {};
        return { ...rest, azureKey: '', aliyunSecret: '', deepseekKey: '' };
      });
    },
    onSuccess: r => {
      client.setQueryData(['speech', sessionId], r);
      if (!dirtyRef.current) {
        setForm((old: any) => ({ ...r, azureKey: old.azureKey, aliyunSecret: old.aliyunSecret, deepseekKey: old.deepseekKey }));
        setSaved(true);
      } else {
        setForm((old: any) => ({ ...old, azureKeySet: r.azureKeySet, aliyunSecretSet: r.aliyunSecretSet, deepseekKeySet: r.deepseekKeySet, deepseekInherited: r.deepseekInherited }));
      }
    },
    onError: (e: any) => setSaveError(e?.message || t('speech.t060')),
  });
  const busy = save.isPending || clearKeys.isPending;
  useEffect(() => {
    // 只有「从没读到过设置」时才禁止保存：读到过之后哪怕某次刷新失败，也已经有可信的表单值
    if (!dirty || validationError || !query.data || busy || failedSignature === signature) return;
    const timer = window.setTimeout(() => save.mutate(form), 700);
    return () => window.clearTimeout(timer);
  }, [dirty, validationError, query.data, busy, failedSignature, signature]);
  const saving = save.isPending && JSON.stringify(save.variables) === signature;
  useSaveOnLeave(
    dirty && !validationError && !!query.data && !saving && !clearKeys.isPending && failedSignature !== signature
      && (() => void save.mutateAsync(form).catch(e => toast.error(e.message || t('common.t008')))),
  );
  const saveState: SaveState = busy ? 'saving' : saveError ? 'error' : dirty ? (validationError ? 'error' : 'pending') : saved ? 'saved' : 'idle';
  const edgeVisible = form.mode === 'edge', azureVisible = form.mode === 'azure', aliyunVisible = form.mode === 'aliyun';
  const deepseekVisible = form.mode === 'deepseek';
  const hiddenErrors = Object.entries(errors).filter(([key]) => !((azureFields.includes(key) && azureVisible) || (aliyunFields.includes(key) && aliyunVisible) || (deepseekFields.includes(key) && deepseekVisible) || key === 'mode' || key === 'recognizeMode'));
  const input = (key: string, label: string, password = false) => {
    const error = errors[key], id = `speech-${key}`;
    return (
      <Field key={key} data-invalid={!!error}>
        <FieldLabel htmlFor={id} className="font-normal">{label}</FieldLabel>
        <Input id={id} aria-label={label} aria-invalid={!!error} type={password ? 'password' : 'text'} autoComplete="off" value={form[key] || ''} placeholder={password && form[key + 'Set'] ? t('speech.t061') : ''} onChange={e => change(key, e.target.value)} />
        {password && form[key + 'Set'] && <FieldDescription className="text-xs">{t('speech.t062')}</FieldDescription>}
        <FieldError>{error}</FieldError>
      </Field>
    );
  };
  const choice = (title: string, value: string, onChange: (value: string) => void, options: [string, string][], error?: string, hints?: Record<string, string>) => (
    <ListRow title={<>{title}<FieldError>{error}</FieldError></>}>
      <Select value={value} onValueChange={onChange}>
        <SelectTrigger variant="inline" aria-label={title} aria-invalid={!!error}>
          <SelectValue>{options.find(([v]) => v === value)?.[1] || t('common.t018')}</SelectValue>
        </SelectTrigger>
        <SelectContent className="max-w-72">
          {options.map(([v, label]) => <SelectItem key={v} value={v} description={hints?.[v]}>{label}</SelectItem>)}
        </SelectContent>
      </Select>
    </ListRow>
  );

  const hasKeyFields = edgeVisible ? false : azureVisible || aliyunVisible || deepseekVisible;

  return (
    <>
      {choice(t('app.t019'), readLanguageValue(form.readLanguage), value => change('readLanguage', value === 'auto' ? '' : value), readLanguages, errors.readLanguage)}
      {choice(t('speech.t065'), form.mode, value => change('mode', value), modes.map(value => [value, modeLabels[value]] as [string, string]), errors.mode, modeHints)}
      {choice(t('speech.t068'), String(Number(form.speechRate) || 1), value => change('speechRate', Number(value)), speechRates)}
      {choice(t('speech.t043'), form.recognizeMode || 'system', value => change('recognizeMode', value), recognizeModes, errors.recognizeMode)}
      {edgeVisible && (
        <div className="py-4">
          <Field>
            <FieldLabel htmlFor="speech-edgeVoice" className="font-normal">{t('speech.t078')}</FieldLabel>
            <Select value={form.edgeVoice || 'auto'} onValueChange={value => change('edgeVoice', value === 'auto' ? '' : value)}>
              <SelectTrigger id="speech-edgeVoice" aria-label={t('speech.t078')} className="w-full sm:w-64">
                <SelectValue>{edgeVoices.find(([value]) => value === (form.edgeVoice || 'auto'))?.[1] || t('speech.t016')}</SelectValue>
              </SelectTrigger>
              <SelectContent>{edgeVoices.map(([value, label]) => <SelectItem key={value} value={value}>{label}</SelectItem>)}</SelectContent>
            </Select>
          </Field>
        </div>
      )}
      {deepseekVisible && (
        <div className="grid gap-4 py-4 sm:grid-cols-2">
          {form.deepseekInherited && !customDeepseekKey ? (
            <Field>
              <FieldLabel>DeepSeek API Key</FieldLabel>
              <div className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-border bg-muted/40 px-3 py-2 text-xs text-foreground">
                <span>{t('speech.t080')}</span>
                <button type="button" className="text-primary underline underline-offset-2" onClick={() => setCustomDeepseekKey(true)}>{t('speech.t081')}</button>
              </div>
              <FieldDescription className="text-xs">{t('speech.t082')}</FieldDescription>
            </Field>
          ) : input('deepseekKey', 'DeepSeek API Key', true)}
          <Field data-invalid={!!errors.deepseekVoice}>
            <FieldLabel htmlFor="speech-deepseekVoice" className="font-normal">{t('speech.t042')}</FieldLabel>
            <Select value={form.deepseekVoice || 'stella'} onValueChange={value => change('deepseekVoice', value)}>
              <SelectTrigger id="speech-deepseekVoice" aria-label={t('speech.t042')} className="w-full">
                <SelectValue>{deepseekVoices.find(([value]) => value === (form.deepseekVoice || 'stella'))?.[1]}</SelectValue>
              </SelectTrigger>
              <SelectContent>{deepseekVoices.map(([value, label]) => <SelectItem key={value} value={value}>{label}</SelectItem>)}</SelectContent>
            </Select>
            <FieldDescription className="text-xs">{t('speech.t083')}</FieldDescription>
            <FieldError>{errors.deepseekVoice}</FieldError>
          </Field>
        </div>
      )}
      {azureVisible && <div className="grid gap-4 py-4 sm:grid-cols-2">{input('azureRegion', t('speech.t084'))}{input('azureVoice', t('speech.t085'))}{input('azureKey', 'Azure Key', true)}</div>}
      {aliyunVisible && <div className="grid gap-4 py-4 sm:grid-cols-2">{input('aliyunAppKey', t('speech.t038'))}{input('aliyunAccessKeyId', t('speech.t039'))}{input('aliyunSecret', t('speech.t040'), true)}{input('aliyunVoice', t('speech.t086'))}</div>}
      <div className="space-y-2 py-3.5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span className="text-sm">{t('speech.t069')}</span>
          <div className="flex flex-wrap items-center gap-2">
            <Button type="button" variant="outline" size="sm" disabled={probing} onClick={checkTts}>{probing ? t('keepalive.t046') : t('speech.t070')}</Button>
            <Button type="button" variant="outline" size="sm" disabled={testing} onClick={testSpeak}>{testing ? t('speech.t071') : t('speech.t072')}</Button>
            {probe?.langStatus === -1 && <Button type="button" variant="outline" size="sm" onClick={installVoice}>{t('speech.t073')}</Button>}
          </div>
        </div>
        {probe?.hint && <p className={`text-xs leading-5 ${probe.ok ? 'text-status-success' : 'text-status-warning'}`}>{probe.hint}</p>}
        {probe?.testHint && <p className={`text-xs leading-5 ${probe.testOk ? 'text-status-success' : 'text-status-warning'}`}>{probe.testHint}</p>}
        {probe?.engines?.length > 0 && (
          <p className="text-xs leading-5 text-muted-foreground">
            {t('speech.t074')}{probe.engines.length} {t('speech.t075')}：{probe.engines.map((engine: any) => `${engine.label}${engine.default ? t('speech.t076') : ''}`).join('、')}
          </p>
        )}
      </div>
      {hiddenErrors.length > 0 && <div className="py-3"><FieldError>{t('speech.t087')}{hiddenErrors.map(([key, message]) => `${labels[key] || key}：${message}`).join('；')}</FieldError></div>}
      {((!query.data && query.isError) || saveError) && (
        <div className="flex flex-wrap items-center justify-between gap-2 py-3">
          <FieldError>{!query.data ? t('speech.t088') : saveError}</FieldError>
          {/* 读不到设置时不能拿默认值去覆盖设备，只能重新拉；存失败则原样重试一次 */}
          <Button type="button" variant="outline" size="sm" disabled={busy} onClick={() => { setSaveError(''); setFailedSignature(''); if (!query.data) query.refetch(); else if (clearKeys.isError && !dirty) clearKeys.mutate(); else save.mutate(form); }}>{t('common.t023')}</Button>
        </div>
      )}
      {hasKeyFields && (
        <div className="flex justify-end py-3">
          <InlineConfirm
            pending={clearKeys.isPending}
            disabled={busy || !query.data}
            confirmLabel={t('speech.t091')}
            onConfirm={() => clearKeys.mutate()}
            trigger={open => <Button type="button" variant="outline" size="sm" disabled={busy || !query.data} onClick={open}>{clearKeys.isPending ? t('speech.t090') : t('speech.t091')}</Button>}
          />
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
