import { t } from '@/i18n';
import { lazy, Suspense, useEffect, useReducer, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { api } from './api';
import { loadViewPref, saveViewPref, useViewPref } from './lib/view-prefs';
import BankAutomationPanel from './BankAutomationPanel';
import {
  activeFilterCount,
  buildQuery,
  defaultFilter,
  filterReducer,
  hasFilters,
  PAGE_SIZE,
  type Filter,
} from './components/bank/filters';
import BankActionsBar from './components/bank/BankActionsBar';
import QuestionFilters from './components/bank/QuestionFilters';
import QuestionList from './components/bank/QuestionList';
import QuestionDetailSheet from './components/bank/QuestionDetailSheet';
import QuestionFormDialog from './components/bank/QuestionFormDialog';
import QuestionImportDialog from './components/bank/QuestionImportDialog';
const BankMarketDialog = lazy(() => import('./components/bank/BankMarketDialog'));
const AiGenerateDialog = lazy(() => import('./components/bank/AiGenerateDialog'));
import { answerOf, blank, download, MathText, questionImages } from './components/bank/shared';

// GradingPage 等页面仍在从这里取这两个工具
export { answerOf, MathText };

/**
 * 题库管理页。题目多的时候（几千到几万道）不再一次性拉全量：
 * 搜索、筛选、排序、分页都交给设备端 SQL，一次只取一页，浏览器里不再对全库做 filter。
 */
export default function QuestionBank({ sessionId, activeChild, answerRevision }: {
  sessionId: number;
  activeChild?: string;
  answerRevision?: string;
}) {
  const client = useQueryClient();
  const [filter, dispatch] = useReducer(
    filterReducer,
    defaultFilter,
    () => loadViewPref('bank.filter', defaultFilter),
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
  const [marketOpen, setMarketOpen] = useState(false);
  const [aiOpen, setAiOpen] = useState(false);
  const [remove, setRemove] = useState<any>(null);
  const [exporting, setExporting] = useState(false);

  useEffect(() => {
    saveViewPref('bank.filter', filter);
  }, [filter]);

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
      setRemove(null);
    }
  }, [responseChild, childChanged]);

  useEffect(() => {
    setSelected([]);
    setRemove(null);
  }, [activeChild, statusRevision]);

  const metaQuery = useQuery({
    queryKey: ['bank-meta', sessionId],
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
    if (pageData && !query.isPlaceholderData && !childChanged && page >= pages) setPage(pages - 1);
  }, [page, pages, pageData, query.isPlaceholderData, childChanged]);
  // 题目被删掉 / 当前页刷新后不在列表里，详情抽屉要自己关掉
  useEffect(() => {
    if (pageData && drawer && !items.some((q: any) => q.id === drawer)) setDrawer(null);
  }, [pageData, items, drawer]);

  function invalidate() {
    client.invalidateQueries({ queryKey: ['bank'] });
    client.invalidateQueries({ queryKey: ['bank-meta'] });
  }
  function change(key: keyof Filter, value: string | boolean) {
    dispatch({ type: 'set', key, value });
    setPage(0);
    if (key === 'answerStatus') setSelected([]);
  }
  function reset() {
    dispatch({ type: 'reset' });
    setPage(0);
    setSelected([]);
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

  const bulkDelete = useMutation({
    mutationFn: (ids: string[]) => api('/api/questions/delete' + mutationScope, 'POST', { ids }),
    onSuccess: (r: any) => {
      setSelected([]);
      invalidate();
      toast.success(t('bank.t372', { p1: r.deleted }));
    },
    onError: (e: any) => toast.error(e.message),
  });
  const bulkPause = useMutation({
    mutationFn: ({ ids, enabled }: { ids: string[]; enabled: boolean }) =>
      api('/api/questions/pause' + mutationScope, 'POST', { ids, enabled }),
    onSuccess: (r: any, { enabled }) => {
      setSelected([]);
      invalidate();
      toast.success(enabled ? t('bank.t373', { p1: r.updated }) : t('bank.t374', { p1: r.updated }));
    },
    onError: (e: any) => toast.error(e.message),
  });
  const deleting = useMutation({
    mutationFn: (id: string) => api('/api/questions/' + encodeURIComponent(id) + mutationScope, 'DELETE'),
    onSuccess: () => {
      setRemove(null);
      setDrawer(null);
      invalidate();
      toast.success(t('children.t015'));
    },
    onError: (e: any) => toast.error(e.message),
  });
  const deleteBank = useMutation({
    mutationFn: (bank: string) => api('/api/questions/bank', 'DELETE', { bank, confirm: true }),
    onSuccess: (r: any) => {
      setSelected([]);
      setDrawer(null);
      dispatch({ type: 'set', key: 'bank', value: 'all' });
      setPage(0);
      invalidate();
      toast.success(t('bank.t375', { p1: r.deleted }));
    },
    onError: (e: any) => toast.error(e.message),
  });
  const clearBank = useMutation({
    mutationFn: () => api('/api/questions/clear', 'POST', { confirm: true }),
    onSuccess: (r: any) => {
      setSelected([]);
      setDrawer(null);
      invalidate();
      toast.success(t('bank.t376', { p1: r.deleted }));
    },
    onError: (e: any) => toast.error(e.message),
  });

  // 导出要的就是整份题库（含暂停题与内联本地配图）：单独请求全量，日常翻页仍然只取一页
  async function exportBank() {
    if (exporting) return;
    setExporting(true);
    try {
      const result = await api(
        '/api/questions?all=1&limit=50000&inlineMedia=1',
        'GET',
        undefined,
        60000,
      );
      const exported = (result.items || []).map((q: any) => {
        const item: any = { ...q };
        const imgs = questionImages(q);
        if (imgs.length) {
          item.images = imgs;
          item.image = imgs[0];
        }
        if (Array.isArray(q.optionImages) && q.optionImages.some(Boolean)) {
          item.optionImages = q.optionImages;
        }
        item.enabled = q.enabled !== false;
        return item;
      });
      download({ version: 2, items: exported }, 'studyontv-bank.json');
    } catch (e: any) {
      toast.error(e.message || t('bank.t377'));
    } finally {
      setExporting(false);
    }
  }

  return (
    <>
      <QuestionFilters
        filter={filter}
        onChange={change}
        onReset={reset}
        meta={meta}
        activeCount={activeFilterCount(filter)}
        actions={
          <BankActionsBar
            selectedCount={selected.length}
            totalCount={meta.total}
            loading={loading}
            exporting={exporting}
            bulkPausePending={bulkPause.isPending}
            bulkDeletePending={bulkDelete.isPending}
            clearBankPending={clearBank.isPending}
            onCreate={() => startEdit()}
            onOpenMarket={() => setMarketOpen(true)}
            onOpenImport={() => setImporting(true)}
            onOpenAi={() => setAiOpen(true)}
            onExport={exportBank}
            onPauseSelected={() => bulkPause.mutate({ ids: selected, enabled: false })}
            onDeleteSelected={() => bulkDelete.mutate(selected)}
            onClearBank={() => clearBank.mutate()}
          />
        }
      />

      <BankAutomationPanel sessionId={sessionId} />

      <QuestionList
        items={items}
        total={total}
        page={page}
        pages={pages}
        loading={loading}
        hasFilters={hasFilters(filter)}
        selected={selected}
        pausedCount={meta.paused}
        showAll={filter.showAll}
        bankFilter={filter.bank}
        banks={meta.banks}
        bulkPending={bulkDelete.isPending || bulkPause.isPending}
        deleteBankPending={deleteBank.isPending}
        onPage={setPage}
        onToggle={toggle}
        onToggleShowAll={() => change('showAll', !filter.showAll)}
        onBank={bank => change('bank', bank)}
        onToggleEnabled={(id, enabled) => bulkPause.mutate({ ids: [id], enabled })}
        onSelectPage={() => setSelected(list => [...new Set([...list, ...items.map((q: any) => q.id)])])}
        onSelectAll={checked =>
          setSelected(list =>
            checked
              ? [...new Set([...list, ...items.map((q: any) => q.id)])]
              : list.filter(id => !items.some((q: any) => q.id === id)),
          )
        }
        onClearSelection={() => setSelected([])}
        onOpen={setDrawer}
        onEdit={startEdit}
        onRemove={setRemove}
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
        onNavigate={setDrawer}
        onClose={() => setDrawer(null)}
        onEdit={startEdit}
        onCopy={q => startEdit(q, true)}
        onToggleEnabled={q => bulkPause.mutate({ ids: [q.id], enabled: q.enabled === false })}
        onRemove={setRemove}
      />

      {form && (
        <QuestionFormDialog
          initial={form}
          meta={meta}
          onClose={() => setForm(null)}
          onSaved={message => {
            setForm(null);
            toast.success(message);
          }}
        />
      )}

      {importing && (
        <QuestionImportDialog
          open={importing}
          onOpenChange={setImporting}
          meta={meta}
          onImported={message => toast.success(message)}
        />
      )}

      {marketOpen && (
        <Suspense fallback={null}>
          <BankMarketDialog open={marketOpen} onOpenChange={setMarketOpen} sessionId={sessionId} />
        </Suspense>
      )}

      {aiOpen && (
        <Suspense fallback={null}>
          <AiGenerateDialog
            open={aiOpen}
            onOpenChange={setAiOpen}
            sessionId={sessionId}
            onOpenImport={() => setImporting(true)}
          />
        </Suspense>
      )}

      <Dialog
        open={!!remove && !!pageData && !childChanged}
        onOpenChange={v => {
          if (!v) setRemove(null);
        }}
      >
        <DialogContent>
          <DialogHeader>
            <DialogTitle>{t('bank.t378')}</DialogTitle>
            <DialogDescription>{remove?.q}</DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button variant="outline" onClick={() => setRemove(null)}>{t('common.t001')}</Button>
            <Button variant="destructive" disabled={deleting.isPending} onClick={() => deleting.mutate(remove.id)}>{t('bank.t179')}</Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </>
  );
}
