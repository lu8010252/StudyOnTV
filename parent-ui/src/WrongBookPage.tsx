import { Segmented } from '@/components/ui/segmented';
import { t } from '@/i18n';
import { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { LoaderCircle, Search, X } from 'lucide-react';
import { LoadingState } from '@/components/ui/loading-state';
import { toast } from 'sonner';
import { api } from './api';
import { useViewPref } from './lib/view-prefs';
import type { WrongScope } from './lib/wrong-export';
import { ClearExtraPoolButton } from './components/ClearExtraPoolButton';
import { FilterSelect } from './components/bank/shared';
import WrongExtractBar from './components/wrong-book/WrongExtractBar';
import WrongQuestionCard, { type WrongQuestionItem } from './components/wrong-book/WrongQuestionCard';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Checkbox } from '@/components/ui/checkbox';
import { InputGroup, InputGroupAddon, InputGroupButton, InputGroupInput } from '@/components/ui/input-group';

interface WrongQuestionsResponse {
  items: WrongQuestionItem[];
  total: number;
  extraPool: number;
  extraQueueIds: string[];
}

export interface WrongJumpPreset {
  subject?: string;
  scope?: WrongScope;
  seq: number;
}

export default function WrongBookPage({
  sessionId,
  state,
  initialPreset,
  onPresetApplied,
}: {
  sessionId: number;
  state?: any;
  initialPreset?: WrongJumpPreset | null;
  onPresetApplied?: () => void;
}) {
  const client = useQueryClient();
  const [filter, setFilter] = useViewPref('wrongbook.filter', {
    subject: '__all__',
    level: '__all__',
    keyword: '',
    scope: 'current' as WrongScope,
  });
  const { subject, level, keyword } = filter;
  const scope: WrongScope = filter.scope === 'ever' ? 'ever' : 'current';
  const setSubject = (next: string) => setFilter(prev => ({ ...prev, subject: next }));
  const setLevel = (next: string) => setFilter(prev => ({ ...prev, level: next }));
  const setKeyword = (next: string) => setFilter(prev => ({ ...prev, keyword: next }));
  const setScope = (next: WrongScope) => setFilter(prev => ({ ...prev, scope: next }));
  const [debouncedKeyword, setDebouncedKeyword] = useState(() => keyword.trim());
  const [selected, setSelected] = useState<string[]>([]);

  useEffect(() => {
    if (!initialPreset) return;
    setFilter(prev => ({
      ...prev,
      subject: initialPreset.subject ?? '__all__',
      level: '__all__',
      keyword: '',
      scope: initialPreset.scope ?? 'current',
    }));
    setDebouncedKeyword('');
    setSelected([]);
    onPresetApplied?.();
  }, [initialPreset?.seq]);

  useEffect(() => {
    const trimmed = keyword.trim();
    if (trimmed === debouncedKeyword) return;
    const timer = window.setTimeout(() => setDebouncedKeyword(trimmed), 250);
    return () => window.clearTimeout(timer);
  }, [keyword, debouncedKeyword]);

  const bankMeta = useQuery({
    queryKey: ['bank-meta', sessionId],
    queryFn: () => api('/api/questions/meta'),
  });

  const queryString = useMemo(() => {
    const params = new URLSearchParams();
    if (scope === 'ever') params.set('scope', 'ever');
    if (subject !== '__all__') params.set('subject', subject);
    if (level !== '__all__') params.set('level', level);
    if (debouncedKeyword) params.set('q', debouncedKeyword);
    const qs = params.toString();
    return qs ? `?${qs}` : '';
  }, [scope, subject, level, debouncedKeyword]);

  const activeChild: string | undefined = state?.activeChild;
  const activeChildName: string | undefined = useMemo(() => {
    const list: any[] = Array.isArray(state?.children) ? state.children : [];
    const hit = list.find(c => c.id === activeChild) || list.find(c => c.active);
    return typeof hit?.name === 'string' ? hit.name : undefined;
  }, [state?.children, activeChild]);
  const wrongQuery = useQuery<WrongQuestionsResponse>({
    queryKey: ['wrong-questions', sessionId, activeChild, scope, subject, level, debouncedKeyword],
    queryFn: () => api(`/api/wrong-questions${queryString}`),
  });

  // 切孩子时立刻清空勾选，避免跨孩把同名题 ID 误提交给新孩子
  useEffect(() => {
    setSelected([]);
  }, [activeChild]);

  const items: WrongQuestionItem[] = wrongQuery.data?.items || [];
  const total = Number(wrongQuery.data?.total ?? items.length) || 0;
  const extraPool = Number(wrongQuery.data?.extraPool ?? state?.learning?.extraPool ?? 0) || 0;
  const extraQueueSet = useMemo(
    () => new Set<string>(Array.isArray(wrongQuery.data?.extraQueueIds) ? wrongQuery.data?.extraQueueIds : []),
    [wrongQuery.data?.extraQueueIds],
  );

  // 列表变动时清理已不在当前列表中的勾选 ID
  useEffect(() => {
    const valid = new Set(items.map(it => it.id));
    setSelected(prev => {
      const next = prev.filter(id => valid.has(id));
      return next.length === prev.length ? prev : next;
    });
  }, [items]);

  const subjectOptions = useMemo<[string, string][]>(() => {
    const set = new Set<string>(bankMeta.data?.subjects || []);
    items.forEach(it => {
      if (it.subject) set.add(it.subject);
    });
    const out: [string, string][] = [['__all__', t('common.t014')]];
    if (subject === '__uncategorized__') out.push(['__uncategorized__', t('bank.t318')]);
    Array.from(set).forEach(s => out.push([s, s]));
    return out;
  }, [bankMeta.data?.subjects, items, subject]);

  const levelOptions = useMemo<[string, string][]>(() => {
    const set = new Set<string>(bankMeta.data?.levels || []);
    items.forEach(it => {
      if (it.level) set.add(it.level);
    });
    return [['__all__', t('bank.t134')], ...Array.from(set).map(l => [l, l] as [string, string])];
  }, [bankMeta.data?.levels, items]);

  const addExtra = useMutation({
    mutationFn: (ids: string[]) => api('/api/wrong-questions/extra-pool', 'POST', { ids }),
    onSuccess: (res: any, ids: string[]) => {
      if (res?.learning) {
        client.setQueryData(['state', sessionId], (old: any) =>
          old ? { ...old, learning: res.learning } : old,
        );
      }
      client.invalidateQueries({ queryKey: ['wrong-questions', sessionId] });
      client.invalidateQueries({ queryKey: ['state', sessionId] });
      const addedSet = new Set(ids);
      setSelected(prev => prev.filter(id => !addedSet.has(id)));
      const added = Number(res?.added ?? 0);
      const nextPool = Number(res?.extraPool ?? extraPool);
      if (added > 0) {
        toast.success(t('wrong.t010', { p1: added, p2: nextPool }));
      } else {
        toast.message(t('wrong.t011', { p1: nextPool }));
      }
    },
    onError: (error: any) => toast.error(error?.message || t('wrong.t012')),
  });

  const markMastered = useMutation({
    mutationFn: (ids: string[]) => api('/api/wrong-questions/master', 'POST', { ids }),
    onSuccess: (res: any, ids: string[]) => {
      if (res?.study) {
        client.setQueryData(['state', sessionId], (old: any) =>
          old ? { ...old, study: res.study } : old,
        );
      }
      client.invalidateQueries({ queryKey: ['wrong-questions', sessionId] });
      client.invalidateQueries({ queryKey: ['state', sessionId] });
      const doneSet = new Set(ids);
      client.invalidateQueries({ queryKey: ['bank', sessionId] });
      setSelected(prev => prev.filter(id => !doneSet.has(id)));
      const updated = Number(res?.updated ?? ids.length);
      toast.success(t('wrong.t013', { p1: updated }));
    },
    onError: (error: any) => toast.error(error?.message || t('wrong.t014')),
  });

  const allSelected = items.length > 0 && selected.length === items.length;
  const toggleAll = () => setSelected(allSelected ? [] : items.map(it => it.id));
  const toggleOne = (id: string) =>
    setSelected(prev => (prev.includes(id) ? prev.filter(x => x !== id) : [...prev, id]));

  const hasFilter = subject !== '__all__' || level !== '__all__' || !!debouncedKeyword;
  const resetFilters = () => {
    setSubject('__all__');
    setLevel('__all__');
    setKeyword('');
    setDebouncedKeyword('');
  };

  const unqueuedVisibleIds = items.filter(it => !extraQueueSet.has(it.id)).map(it => it.id);
  const busy = addExtra.isPending || markMastered.isPending;

  return (
    <div className="space-y-3 pb-6">
      <div className="surface space-y-4 p-5">
        <Segmented
          stretch
          label={t('wrong.t034')}
          value={scope}
          onChange={mode => {
            setScope(mode);
            setSelected([]);
          }}
          options={[['current', t('wrong.t035')], ['ever', t('wrong.t036')]] as const}
        />
        <div className="flex flex-wrap items-center justify-between gap-x-3 gap-y-2">
          <div className="flex items-center gap-4 text-sm">
            <span className="inline-flex items-baseline gap-1.5">
              <span className="text-xs text-muted-foreground">{t('common.t004')}</span>
              <span className="text-lg font-semibold tabular-nums">{total}</span>
            </span>
            <span className="inline-flex items-baseline gap-1.5">
              <span className="text-xs text-muted-foreground">{t('wrong.t015')}</span>
              <span className="text-lg font-semibold tabular-nums">{extraPool}</span>
            </span>
          </div>
          <div className="flex flex-wrap items-center justify-end gap-2">
            {extraPool > 0 && <ClearExtraPoolButton sessionId={sessionId} count={extraPool} variant="ghost" />}
            <Button
              type="button"
              size="sm"
              disabled={busy || items.length === 0 || unqueuedVisibleIds.length === 0}
              onClick={() => addExtra.mutate(unqueuedVisibleIds)}
            >
              {addExtra.isPending ? <LoaderCircle className="animate-spin" /> : null}
              {unqueuedVisibleIds.length === 0 && items.length > 0 ? t('wrong.t017') : t('wrong.t018')}
            </Button>
          </div>
        </div>
      </div>

      <div className="grid grid-cols-2 gap-2 sm:flex sm:items-center">
        <InputGroup className="col-span-2 min-w-0 bg-card sm:min-w-[180px] sm:flex-1">
          <InputGroupAddon>
            <Search />
          </InputGroupAddon>
          <InputGroupInput
            aria-label={t('wrong.t019')}
            placeholder={t('wrong.t020')}
            value={keyword}
            onChange={e => setKeyword(e.target.value)}
          />
          {keyword && (
            <InputGroupAddon align="inline-end">
              <InputGroupButton
                size="icon-xs"
                aria-label={t('common.t016')}
                onClick={() => {
                  setKeyword('');
                  setDebouncedKeyword('');
                }}
              >
                <X />
              </InputGroupButton>
            </InputGroupAddon>
          )}
        </InputGroup>
        <div className="min-w-0 sm:w-28 sm:shrink-0">
          <FilterSelect label={t('wrong.t021')} value={subject} onChange={setSubject} options={subjectOptions} />
        </div>
        <div className="min-w-0 sm:w-28 sm:shrink-0">
          <FilterSelect label={t('wrong.t022')} value={level} onChange={setLevel} options={levelOptions} />
        </div>
        {hasFilter && (
          <Button
            type="button"
            size="sm"
            variant="ghost"
            className="col-span-2 h-9 justify-self-end px-2.5 text-xs sm:shrink-0"
            onClick={resetFilters}
          >
            {t('wrong.t023')}
          </Button>
        )}
      </div>

      {items.length > 0 && (
        <div className="flex flex-wrap items-center justify-between gap-2 px-1">
          <label className="flex cursor-pointer items-center gap-2 text-xs text-muted-foreground">
            <Checkbox checked={allSelected} onCheckedChange={toggleAll} aria-label={t('wrong.t024')} />
            <span className="tabular-nums">
              {selected.length > 0 ? t('wrong.t025', { p1: selected.length, p2: items.length }) : t('devices.t071', { p1: items.length })}
            </span>
          </label>
          {selected.length > 0 && (
            <div className="flex items-center gap-1.5">
              <Button
                type="button"
                size="sm"
                variant="outline"
                disabled={busy}
                onClick={() => addExtra.mutate(selected)}
              >
                {t('wrong.t007')}</Button>
              <Button
                type="button"
                size="sm"
                variant="outline"
                disabled={busy}
                onClick={() => markMastered.mutate(selected)}
              >
                {t('wrong.t008')}</Button>
            </div>
          )}
          <WrongExtractBar
            sessionId={sessionId}
            items={items}
            selectedIds={selected}
            total={total}
            scope={scope}
            subject={subject}
            level={level}
            keyword={debouncedKeyword}
            childName={activeChildName}
            disabled={busy || wrongQuery.isLoading}
          />
        </div>
      )}

      {wrongQuery.isLoading ? (
        <LoadingState className="py-16">{t('wrong.t026')}</LoadingState>
      ) : wrongQuery.isError ? (
        <Card className="py-10 text-center">
          <CardContent className="space-y-2">
            <p className="text-sm font-medium text-destructive">{t('wrong.t027')}</p>
            <p className="text-xs text-muted-foreground">
              {(wrongQuery.error as any)?.message || t('wrong.t028')}
            </p>
            <Button type="button" size="sm" variant="outline" onClick={() => wrongQuery.refetch()}>{t('common.t023')}</Button>
          </CardContent>
        </Card>
      ) : items.length === 0 ? (
        <Card className="py-12 text-center">
          <CardContent className="flex flex-col items-center gap-2.5">
            {hasFilter ? (
              null
            ) : (
              null
            )}
            <p className="text-sm font-medium">
              {hasFilter ? t('wrong.t029') : t('wrong.t030')}
            </p>
            <p className="max-w-sm text-xs text-muted-foreground">
              {hasFilter
                ? t('wrong.t031')
                : t('wrong.t032')}
            </p>
            {hasFilter && (
              <Button type="button" size="sm" variant="outline" className="mt-1" onClick={resetFilters}>{t('wrong.t033')}</Button>
            )}
          </CardContent>
        </Card>
      ) : (
        <div className="space-y-3">
          {items.map(item => (
            <WrongQuestionCard
              key={item.id}
              item={item}
              checked={selected.includes(item.id)}
              inQueue={extraQueueSet.has(item.id)}
              busy={busy}
              onToggle={toggleOne}
              onAddExtra={id => addExtra.mutate([id])}
              onMarkMastered={id => markMastered.mutate([id])}
            />
          ))}
        </div>
      )}
    </div>
  );
}
