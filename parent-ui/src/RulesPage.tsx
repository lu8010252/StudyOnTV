import { t } from '@/i18n';
import { useEffect, useRef, useState } from 'react';
import { Controller, useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { FieldError } from '@/components/ui/field';
import { Switch } from '@/components/ui/switch';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { api } from './api';
import { useViewPref } from './lib/view-prefs';
import MemoryRulesTab from './components/rules/MemoryRulesTab';
import {
  Choice,
  NumberStepper,
  Panel,
  Row,
  collectErrorMessages,
  fieldLabels,
} from './components/rules/RulePrimitives';
import ScopeRulesTab from './components/rules/ScopeRulesTab';
import TaskRulesTab from './components/rules/TaskRulesTab';
import TimeRulesTab from './components/rules/TimeRulesTab';
import { normalizeRules, ruleSchema, type Rules } from './schema';

export { Choice, Panel, Row };

export default function RulesPage({ state, sessionId }: { state: any; sessionId: number }) {
  const initial = normalizeRules(state?.config);
  const form = useForm<Rules>({ resolver: zodResolver(ruleSchema), defaultValues: initial });
  const c = form.watch();
  const client = useQueryClient();
  const [tab, setTab] = useViewPref<'task' | 'time' | 'scope' | 'more'>(
    'rules.tab',
    'task',
    (v): v is 'task' | 'time' | 'scope' | 'more' =>
      v === 'task' || v === 'time' || v === 'scope' || v === 'more',
  );
  const [gradeSubjectMode, setGradeSubjectMode] = useState(
    () => Object.keys(initial.gradeSubjects || {}).length > 0,
  );
  const bankMeta = useQuery({
    queryKey: ['bank-meta', sessionId],
    queryFn: () => api('/api/questions/meta'),
  });
  const device = useQuery({ queryKey: ['device', sessionId], queryFn: () => api('/api/device') });
  const scopeSubjects: string[] = bankMeta.data?.subjects || [];
  const scopeLevels: string[] = bankMeta.data?.levels || [];
  const scopeBanks: string[] = bankMeta.data?.banks || [];
  const change = (key: any, value: any) =>
    form.setValue(key, value, { shouldDirty: true, shouldValidate: true });

  const configSnapshot = state?.config ? JSON.stringify(state.config) : '';
  const activeChildId = state?.child?.id ?? '';
  const lastChildId = useRef(activeChildId);
  useEffect(() => {
    if (state?.config && !form.formState.isDirty) {
      const normalized = normalizeRules(state.config);
      form.reset(normalized);
      const hasRemote = Object.keys(normalized.gradeSubjects || {}).length > 0;
      if (lastChildId.current !== activeChildId) {
        lastChildId.current = activeChildId;
        setGradeSubjectMode(hasRemote);
      } else if (hasRemote) {
        setGradeSubjectMode(true);
      }
    }
  }, [activeChildId, configSnapshot]);

  // 失败后记住失败时的值，避免 isPending 变化触发同一个值反复自动重试（网络断开时每 0.8 秒弹一次错误）。
  const failedSignature = useRef('');
  const validationToast = useRef('');
  const save = useMutation({
    mutationFn: (value: Rules) => api('/api/config', 'PUT', value),
    onSuccess: (r, body) => {
      failedSignature.current = '';
      if (JSON.stringify(form.getValues()) === JSON.stringify(body)) {
        form.reset(normalizeRules(r.config));
      }
      client.invalidateQueries({ queryKey: ['state', sessionId] });
      toast.success(t('common.t011'));
    },
    onError: (e: any, body) => {
      failedSignature.current = JSON.stringify(body);
      toast.error(e.message);
    },
  });

  useEffect(() => {
    if (!form.formState.isDirty || save.isPending) return;
    const signature = JSON.stringify(c);
    if (failedSignature.current === signature) return;
    const timer = window.setTimeout(async () => {
      if (await form.trigger()) {
        validationToast.current = '';
        save.mutate(form.getValues());
      } else {
        const parsed = ruleSchema.safeParse(form.getValues());
        const text =
          (!parsed.success ? parsed.error.issues[0]?.message : undefined) ||
          collectErrorMessages(form.formState.errors)[0]?.text;
        if (text && validationToast.current !== text) {
          validationToast.current = text;
          toast.error(t('rules.t131') + text);
        }
      }
    }, 800);
    return () => window.clearTimeout(timer);
  }, [JSON.stringify(c), form.formState.isDirty, save.isPending]);

  const toggle = (key: any) => (
    <Controller
      name={key}
      control={form.control}
      render={({ field }) => (
        <Switch
          aria-label={fieldLabels[key] || key}
          className="w-8! shrink-0"
          checked={!!field.value}
          onCheckedChange={field.onChange}
        />
      )}
    />
  );

  const number = (key: any, min: number, max: number) => {
    const current = Number((c as any)[key]);
    return (
      <NumberStepper
        key={key}
        fieldKey={key}
        value={Number.isFinite(current) ? current : min}
        min={min}
        max={max}
        label={fieldLabels[key] || key}
        onChange={value => change(key, value)}
      />
    );
  };

  const errorMessages = collectErrorMessages(form.formState.errors).map(item => (
    <FieldError key={item.key}>{item.text}</FieldError>
  ));
  const supervisionEnabled = c.supervisionEnabled !== false;

  return (
    <form
      onSubmit={form.handleSubmit(
        v => save.mutate(v),
        () => toast.error(t('rules.t132')),
      )}
      className="rules-form space-y-4"
    >
      <div
        className="grid grid-cols-2 rounded-xl bg-secondary p-1"
        role="tablist"
        aria-label={t('remote.t140')}
      >
        <button
          type="button"
          role="tab"
          aria-selected={!supervisionEnabled}
          onClick={() => change('supervisionEnabled', false)}
          className={`rounded-lg px-3 py-2 text-[13px] transition-colors ${
            !supervisionEnabled
              ? 'bg-card font-semibold text-foreground shadow-xs'
              : 'font-normal text-muted-foreground hover:text-foreground'
          }`}
        >{t('remote.t141')}</button>
        <button
          type="button"
          role="tab"
          aria-selected={supervisionEnabled}
          onClick={() => change('supervisionEnabled', true)}
          className={`rounded-lg px-3 py-2 text-[13px] transition-colors ${
            supervisionEnabled
              ? 'bg-card font-semibold text-foreground shadow-xs'
              : 'font-normal text-muted-foreground hover:text-foreground'
          }`}
        >{t('remote.t142')}</button>
      </div>

      <Tabs value={tab} onValueChange={value => setTab(value as typeof tab)} className="gap-4">
        <TabsList className="grid w-full grid-cols-4 rounded-xl bg-secondary p-1">
          {(
            [
              ['task', t('rules.t133')],
              ['scope', t('rules.t134')],
              ['more', t('rules.t135')],
              ['time', supervisionEnabled ? t('rules.t136') : t('rules.t137')],
            ] as const
          ).map(([id, label]) => (
            <TabsTrigger
              key={id}
              type="button"
              value={id}
              className="rounded-lg px-1.5 text-xs data-[state=active]:bg-card data-[state=active]:shadow-xs sm:text-[13px]"
            >
              {label}
            </TabsTrigger>
          ))}
        </TabsList>

        <TabsContent value="task" className="mt-0">
          <TaskRulesTab
            form={form}
            c={c}
            supervisionEnabled={supervisionEnabled}
            change={change}
            toggle={toggle}
            number={number}
          />
        </TabsContent>

        <TabsContent value="scope" className="mt-0">
          <ScopeRulesTab
            c={c}
            scopeSubjects={scopeSubjects}
            scopeLevels={scopeLevels}
            scopeBanks={scopeBanks}
            gradeSubjectMode={gradeSubjectMode}
            setGradeSubjectMode={setGradeSubjectMode}
            change={change}
            toggle={toggle}
          />
        </TabsContent>

        <TabsContent value="time" className="mt-0 space-y-5">
          <TimeRulesTab
            form={form}
            c={c}
            supervisionEnabled={supervisionEnabled}
            deviceData={device.data}
            change={change}
            toggle={toggle}
            number={number}
          />
        </TabsContent>

        {/* forceMount：保持子组件状态稳定，按 data-state 隐藏非激活页签 */}
        <TabsContent value="more" forceMount className="mt-0 space-y-5 data-[state=inactive]:hidden">
          <MemoryRulesTab
            form={form}
            c={c}
            state={state}
            sessionId={sessionId}
            toggle={toggle}
            number={number}
          />
        </TabsContent>
      </Tabs>
      {errorMessages.length > 0 && <div className="space-y-2">{errorMessages}</div>}
    </form>
  );
}
