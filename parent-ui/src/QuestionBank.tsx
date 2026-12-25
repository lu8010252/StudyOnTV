import { t } from '@/i18n';
import { useEffect, useReducer, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Info } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { InlineConfirmBar } from '@/components/ui/inline-confirm';
import { api } from './api';
import { consumeOpenBankMarket } from './components/remote/TodayTodoList';
import { loadViewPref, saveViewPref, useViewPref } from './lib/view-prefs';
import {
  activeFilterCount,
  buildQuery,
  defaultFilter,
  filterReducer,
  hasFilters,
  normalizeFilter,
  PAGE_SIZE,
  type Filter,
} from './components/bank/filters';
import BankActionsBar from './components/bank/BankActionsBar';
import QuestionFilters from './components/bank/QuestionFilters';
import QuestionList from './components/bank/QuestionList';
import QuestionDetailSheet from './components/bank/QuestionDetailSheet';
import { useBankMutations } from './components/bank/useBankMutations';
import BankEntryDialogs from './components/study/BankEntryDialogs';
import { answerOf, blank, MathText, questionImages } from './components/bank/shared';

// GradingPage 等页面仍在从这里取这两个工具
export { answerOf, MathText };

/**
 * 题库管理页。题目多的时候（几千到几万道）不再一次性拉全量：
 * 搜索、筛选、排序、分页都交给设备端 SQL，一次只取一页，浏览器里不再对全库做 filter。
 */
export default function QuestionBank({
  sessionId,
  activeChild,
  answerRevision,
  lockedBank,
  onBackToBanks,
  multiChild,
}: {
  sessionId: number;
  activeChild?: string;
  answerRevision?: string;
  lockedBank?: string | null;
  onBackToBanks?: () => void;
  multiChild?: boolean;
}) {
  const [filter, dispatch] = useReducer(
    filterReducer,
    defaultFilter,
    () => {
      const saved = normalizeFilter(loadViewPref('bank.filter', defaultFilter));
      return lockedBank === undefined ? saved : { ...saved, bank: lockedBank || 'all' };
    },
  );
  const [page, setPage] = useViewPref<number>(
    'bank.page',
    0,
    (v): v is number => typeof v === 'number' && Number.isInteger(v) && v >= 0,
  );
  const [search, setSearch] = useState(() => filter.search.trim());
  const lastSearchInput = useRef(filter.search);
  const [selectedIds, setSelected] = useState<string[]>([]);
  const [listChild, setListChild] = useState<string>();
  const [drawer, setDrawer] = useState<string | null>(null);
  const [form, setForm] = useState<any>(null);
  const [importing, setImporting] = useState(false);
  const [marketOpen, setMarketOpen] = useState(() => consumeOpenBankMarket());
  const [aiOpen, setAiOpen] = useState(false);
  const [confirmAction, setConfirmAction] = useState<'clear' | 'bulkDelete' | null>(null);

  useEffect(() => {
    saveViewPref('bank.filter', filter);
  }, [filter]);

  useEffect(() => {
    if (lockedBank === undefined) return;
    dispatch({ type: 'set', key: 'bank', value: lockedBank || 'all' });
    setPage(0);
    setSelected([]);
  }, [lockedBank]);

  // 输入框即时响应，请求防抖 300ms：仅在搜索词真正改动时重置页码，刷新恢复时不归零
  useEffect(() => {
    if (lastSearchInput.current === filter.search) return;
    lastSearchInput.current = filter.search;
    const timer = setTimeout(() => {
      setSearch(filter.search.trim());
      setPage(0);
    }, 300);
    return () => clearTimeout(timer);
  }, [filter.search]);

  const statusFiltered = filter.answerStatus !== 'all';
  const statusRevision = statusFiltered ? answerRevision : undefined;
  const params = buildQuery(filter, page, search);
  const query = useQuery({
    // 轮询状态只负责触发重查，设备在每次列表请求里决定当前孩子。
    queryKey: ['bank', sessionId, activeChild, filter.answerStatus, params, statusRevision],
    queryFn: () => api('/api/questions?' + params),
    staleTime: statusFiltered ? 0 : undefined,
    refetchOnWindowFocus: statusFiltered,
    placeholderData: (previous, previousQuery) =>
      !statusFiltered && previousQuery?.queryKey[2] === activeChild && previousQuery?.queryKey[3] === 'all'
        ? previous
        : undefined,
  });
  const fetching = query.isLoading || (statusFiltered && query.isFetching);
  const pageData = fetching || (statusFiltered && query.isError) ? undefined : query.data;
  const responseChild: string | undefined = pageData && !query.isPlaceholderData
    ? pageData.activeChild ?? activeChild
    : undefined;
  const childChanged = listChild !== undefined && responseChild !== undefined && listChild !== responseChild;
  const loading = fetching || childChanged;
  const selected = loading || !pageData ? [] : selectedIds;
  const mutationScope = statusFiltered && typeof pageData?.activeChild === 'string'
    ? '?' + new URLSearchParams({ expectedChild: pageData.activeChild })
    : '';

  useEffect(() => {
    if (responseChild !== undefined) setListChild(responseChild);
    if (childChanged) {
      setPage(0);
      setSelected([]);
      setDrawer(null);
      setConfirmAction(null);
    }
  }, [responseChild, childChanged]);

  useEffect(() => {
    setSelected([]);
    setConfirmAction(null);
  }, [activeChild, statusRevision]);

  const metaQuery = useQuery({
    queryKey: ['bank-meta', sessionId, activeChild],
    queryFn: () => api('/api/questions/meta'),
    staleTime: 30000,
  });
  const meta = metaQuery.data || { banks: [], subjects: [], levels: [], paused: 0, wrong: 0, total: 0 };
  const items: any[] = loading ? [] : pageData?.items || [];
  const total = loading ? 0 : pageData?.total || 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));
  const current = drawer ? items.find((q: any) => q.id === drawer) || null : null;

  // 删到最后一页空了（或者筛选后页数变少）要退回上一页，别停在空白页
  useEffect(() => {
    if (pageData && !query.isPlaceholderData && !childChanged && page >= pages) goPage(pages - 1);
  }, [page, pages, pageData, query.isPlaceholderData, childChanged]);
  // 题目被删掉 / 当前页刷新后不在列表里，详情抽屉要自己关掉
  useEffect(() => {
    if (pageData && drawer && !items.some((q: any) => q.id === drawer)) setDrawer(null);
  }, [pageData, items, drawer]);

  function goPage(next: number) { setPage(next); setSelected([]); setConfirmAction(null); }
  function change(key: keyof Filter, value: string) { dispatch({ type: 'set', key, value }); goPage(0); }
  function flushSearch(raw: string) {
    lastSearchInput.current = raw;
    setSearch(raw.trim());
    goPage(0);
  }
  function reset() {
    dispatch({ type: 'reset' });
    lastSearchInput.current = '';
    setSearch('');
    if (typeof lockedBank === 'string' && lockedBank) {
      dispatch({ type: 'set', key: 'bank', value: lockedBank });
    }
    goPage(0);
  }
  function startEdit(q?: any, copy = false) {
    setDrawer(null);
    setForm(
      q
        ? {
            id: copy ? '' : q.id,
            type: q.type || 'single',
            q: q.q,
            opts: q.type === 'boolean' ? [t('bank.t156'), t('bank.t157')] : [...(q.a || [])],
            optionImages: q.type === 'boolean' ? [] : (q.a || []).map((_: any, i: number) => (Array.isArray(q.optionImages) ? q.optionImages[i] || '' : '')),
            correct: q.type === 'multiple' ? [...(q.correctIndices || [])] : [q.k || 0],
            accepted: (q.answers || []).join('\n'),
            difficulty: q.difficulty || 2,
            tip: q.tip || '',
            modelAnswer: q.modelAnswer || '',
            rubric: q.rubric || '',
            subject: q.subject || '',
            level: q.level || '',
            bank: q.bank || '默认题库',
            image: q.image || '',
            images: questionImages(q),
            audio: q.audio || '',
            listen: q.listen || '',
            listenTimes: q.listenTimes != null ? String(q.listenTimes) : '5',
            listenRequired: !!q.listenRequired,
            listenRate: q.listenRate != null ? String(q.listenRate) : '',
            language: q.language ?? 'zh-CN',
            enabled: copy ? true : q.enabled,
          }
        // 新建时默认落到当前选中的题库，避免把题误放到「默认题库」
        : { ...blank, bank: filter.bank === 'all' ? blank.bank : filter.bank },
    );
  }
  const toggle = (id: string) =>
    setSelected(list => (list.includes(id) ? list.filter(x => x !== id) : [...list, id]));

  const {
    exporting,
    exportBank,
    bulkDelete,
    bulkPause,
    restoreAllPaused,
    deleting,
    deleteBank,
    clearBank,
  } = useBankMutations({
    filter,
    search,
    mutationScope,
    lockedBank,
    dispatch,
    goPage,
    reset,
    onBackToBanks,
    setSelected,
    setDrawer,
    setConfirmAction,
  });

  const filterForBadge = lockedBank ? { ...filter, bank: 'all' } : filter;
  const activeBankTitle = lockedBank || (filter.bank !== 'all' ? filter.bank : t('v4.studyAllBanks'));
  const scopedPausedCount = (() => {
    if (filter.bank !== 'all' && meta.bankStats?.[filter.bank]) {
      const s = meta.bankStats[filter.bank];
      return Math.max(0, Number(s.total || 0) - Number(s.enabled || 0));
    }
    return Number(meta.paused || 0);
  })();

  function togglePausedOnly() {
    if (filter.status === 'paused') {
      change('status', 'enabled');
      return;
    }
    if (scopedPausedCount === 0 && Number(meta.paused || 0) > 0 && filter.bank !== 'all') {
      dispatch({ type: 'patch', patch: { bank: 'all', status: 'paused' } });
      goPage(0);
      return;
    }
    change('status', 'paused');
  }

  return (
    <>
      {onBackToBanks && (
        <div className="mb-3 flex items-center justify-between gap-2">
          <Button
            type="button"
            variant="ghost"
            size="sm"
            className="-ms-2 h-8 gap-1 px-2 text-sm text-muted-foreground hover:text-foreground"
            onClick={onBackToBanks}
          >
            <span>{t('v4.studyBackToBanks')}</span>
          </Button>
          <span className="truncate text-sm font-medium text-foreground">{activeBankTitle}</span>
        </div>
      )}

      {multiChild && (
        <p className="mb-3 flex items-center gap-1.5 px-1 text-xs text-muted-foreground">
          <Info className="size-3.5 shrink-0" aria-hidden="true" />
          <span>{t('v4.studySharedBankHint')}</span>
        </p>
      )}

      <QuestionFilters
        filter={filter}
        onChange={change}
        onSearchNow={flushSearch}
        onReset={reset}
        meta={meta}
        activeCount={activeFilterCount(filterForBadge)}
        actions={
          <BankActionsBar
            selectedCount={selected.length}
            totalCount={meta.total}
            loading={loading}
            exporting={exporting}
            bulkPausePending={bulkPause.isPending || restoreAllPaused.isPending}
            bulkDeletePending={bulkDelete.isPending}
            clearBankPending={clearBank.isPending}
            onCreate={() => startEdit()}
            onOpenMarket={() => setMarketOpen(true)}
            onOpenImport={() => setImporting(true)}
            onOpenAi={() => setAiOpen(true)}
            onExport={exportBank}
            onPauseSelected={() => bulkPause.mutate({ ids: selected, enabled: false })}
            onDeleteSelected={() => setConfirmAction('bulkDelete')}
            onClearBank={() => setConfirmAction('clear')}
          />
        }
      />

      {(confirmAction === 'clear' || (confirmAction === 'bulkDelete' && selected.length > 0)) && (
        <InlineConfirmBar
          className="mt-3"
          message={confirmAction === 'clear' ? t('bank.t106') : t('bank.t287', { p1: selected.length })}
          confirmLabel={confirmAction === 'clear' ? t('extra.t009') : t('bank.t179')}
          pending={confirmAction === 'clear' ? clearBank.isPending : bulkDelete.isPending}
          onConfirm={() => (confirmAction === 'clear' ? clearBank.mutate() : bulkDelete.mutate(selected))}
          onCancel={() => setConfirmAction(null)}
        />
      )}

      <QuestionList
        items={items}
        total={total}
        page={page}
        pages={pages}
        loading={loading}
        hasFilters={hasFilters(filterForBadge)}
        selected={selected}
        pausedCount={scopedPausedCount}
        totalPausedCount={Number(meta.paused || 0)}
        status={filter.status}
        bankFilter={filter.bank}
        bankLocked={typeof lockedBank === 'string' && !!lockedBank}
        banks={meta.banks}
        bulkPending={bulkDelete.isPending || bulkPause.isPending || restoreAllPaused.isPending}
        deleteBankPending={deleteBank.isPending}
        onPage={goPage}
        onToggle={toggle}
        onTogglePausedOnly={togglePausedOnly}
        onRestoreAllPaused={() => restoreAllPaused.mutate()}
        onBank={bank => change('bank', bank)}
        onToggleEnabled={(id, enabled) => bulkPause.mutate({ ids: [id], enabled })}
        onSelectPage={() => setSelected(items.map((q: any) => q.id))}
        onSelectAll={checked => setSelected(checked ? items.map((q: any) => q.id) : [])}
        onClearSelection={() => setSelected([])}
        onOpen={setDrawer}
        onEdit={startEdit}
        onDeleteBank={bank => deleteBank.mutate(bank)}
        onBulkPause={enabled => bulkPause.mutate({ ids: selected, enabled })}
        onBulkDelete={() => bulkDelete.mutate(selected)}
        onReset={reset}
        onCreate={() => startEdit()}
        onOpenAi={() => setAiOpen(true)}
        onOpenMarket={() => setMarketOpen(true)}
        onOpenImport={() => setImporting(true)}
      />

      <QuestionDetailSheet
        current={current}
        items={items}
        togglePending={bulkPause.isPending}
        deletePending={deleting.isPending}
        onNavigate={setDrawer}
        onClose={() => setDrawer(null)}
        onEdit={startEdit}
        onCopy={q => startEdit(q, true)}
        onToggleEnabled={q => bulkPause.mutate({ ids: [q.id], enabled: q.enabled === false })}
        onRemove={q => deleting.mutate(q.id)}
      />

      <BankEntryDialogs
        sessionId={sessionId}
        meta={meta}
        defaultBank={filter.bank === 'all' ? '默认题库' : filter.bank}
        form={form}
        importing={importing}
        marketOpen={marketOpen}
        aiOpen={aiOpen}
        aiPreset={filter.bank === 'all' ? undefined : { bank: filter.bank }}
        onCloseForm={() => setForm(null)}
        onImportingChange={setImporting}
        onMarketOpenChange={setMarketOpen}
        onAiOpenChange={setAiOpen}
      />
    </>
  );
}
