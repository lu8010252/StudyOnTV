import { t } from '@/i18n';
import { useEffect, useState, type ReactNode } from 'react';
import { MoreHorizontal } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu';
import { FieldDescription } from '@/components/ui/field';
import { InlineConfirm, InlineConfirmBar } from '@/components/ui/inline-confirm';
import { Toolbar, ToolbarGroup, ToolbarSeparator } from '@/components/ui/toolbar';
import type { QuestionStatusFilter } from './filters';
import QuestionListRows from './QuestionListRows';
import { Count } from './shared';

type Props = {
  items: any[];
  total: number;
  page: number;
  pages: number;
  loading: boolean;
  hasFilters: boolean;
  selected: string[];
  pausedCount: number;
  totalPausedCount: number;
  status: QuestionStatusFilter;
  bankFilter: string;
  bankLocked?: boolean;
  banks: string[];
  bulkPending: boolean;
  deleteBankPending: boolean;
  onPage: (page: number) => void;
  onToggle: (id: string) => void;
  onTogglePausedOnly: () => void;
  onRestoreAllPaused: () => void;
  onBank: (bank: string) => void;
  onToggleEnabled: (id: string, enabled: boolean) => void;
  onSelectPage: () => void;
  onSelectAll: (checked: boolean) => void;
  onClearSelection: () => void;
  onOpen: (id: string) => void;
  onEdit: (q?: any, copy?: boolean) => void;
  onDeleteBank: (bank: string) => void;
  onBulkPause: (enabled: boolean) => void;
  onBulkDelete: () => void;
  onReset: () => void;
  onCreate: () => void;
  onOpenAi: () => void;
  onOpenMarket: () => void;
  onOpenImport: () => void;
};

/** 空状态：没有题目、筛选没有结果时，给出下一步该做什么 */
function EmptyState({
  title,
  description,
  action,
}: {
  title: string;
  description: string;
  action?: ReactNode;
}) {
  return (
    <div className="flex flex-col items-center justify-center gap-3 py-16 text-center">
      <div>
        <p className="text-sm font-medium">{title}</p>
        <p className="mt-1 text-xs text-muted-foreground">{description}</p>
      </div>
      {action}
    </div>
  );
}

/** 题目列表：桌面表格 / 手机卡片共用同一页数据，勾选只作用于当前页。 */
export default function QuestionList(props: Props) {
  const {
    items,
    total,
    page,
    pages,
    loading,
    hasFilters,
    selected,
    pausedCount,
    totalPausedCount,
    status,
    bankFilter,
    bulkPending,
    deleteBankPending,
  } = props;
  const pausedOnly = status === 'paused';
  const pillPausedCount = pausedOnly ? total : pausedCount > 0 ? pausedCount : totalPausedCount;
  const [confirmDeleteBank, setConfirmDeleteBank] = useState(false);
  useEffect(() => {
    setConfirmDeleteBank(false);
  }, [bankFilter]);
  const allSelected = items.length > 0 && items.every((q: any) => selected.includes(q.id));
  return (
    <Card className="mt-4 gap-0 overflow-hidden py-0 shadow-none">
      <Toolbar aria-label={t('bank.t283')} className="flex-wrap gap-2 border-b px-3 py-2.5 sm:px-4">
        {selected.length > 0 ? (
          <>
            <ToolbarGroup>
              <Count value={selected.length} suffix={t('bank.t284')} />
              <Button size="sm" variant="ghost" onClick={props.onSelectPage}>{t('bank.t285')}</Button>
              <Button size="sm" variant="ghost" onClick={props.onClearSelection}>{t('bank.t286')}</Button>
            </ToolbarGroup>
            <ToolbarSeparator orientation="vertical" className="max-sm:hidden" />
            <ToolbarGroup className="ms-auto flex-wrap">
              {!pausedOnly && (
                <Button size="sm" variant="ghost" disabled={bulkPending} onClick={() => props.onBulkPause(false)}>{t('bank.t176')}</Button>
              )}
              <Button size="sm" variant="ghost" disabled={bulkPending} onClick={() => props.onBulkPause(true)}>{t('bank.t175')}</Button>
              {pausedOnly && total > selected.length && (
                <InlineConfirm
                  resetKey={total}
                  pending={bulkPending}
                  confirmLabel={t('bank.restoreAllPausedConfirm', { p1: total })}
                  onConfirm={props.onRestoreAllPaused}
                  trigger={open => (
                    <Button size="sm" variant="secondary" disabled={bulkPending} onClick={open}>
                      {t('bank.restoreAllPaused', { p1: total })}
                    </Button>
                  )}
                />
              )}
              <InlineConfirm
                resetKey={selected.length}
                pending={bulkPending}
                confirmLabel={t('bank.t179')}
                onConfirm={props.onBulkDelete}
                trigger={open => (
                  <Button
                    size="sm"
                    variant="destructive"
                    disabled={bulkPending}
                    onClick={open}
                  >
                    {t('bank.t179')}
                  </Button>
                )}
              />
            </ToolbarGroup>
          </>
        ) : (
          <>
            {(totalPausedCount > 0 || pausedOnly) && (
              <ToolbarGroup className="flex-wrap">
                <Button
                  size="sm"
                  variant={pausedOnly ? 'selected' : 'outline'}
                  aria-pressed={pausedOnly}
                  onClick={props.onTogglePausedOnly}
                >
                  {pausedOnly ? t('bank.t288', { p1: pillPausedCount }) : t('bank.t289', { p1: pillPausedCount })}
                </Button>
                {pausedOnly && total > 0 && (
                  <InlineConfirm
                    resetKey={`${bankFilter}-${total}`}
                    pending={bulkPending}
                    confirmLabel={t('bank.restoreAllPausedConfirm', { p1: total })}
                    onConfirm={props.onRestoreAllPaused}
                    trigger={open => (
                      <Button size="sm" variant="secondary" disabled={bulkPending} onClick={open}>
                        {t('bank.restoreAllPaused', { p1: total })}
                      </Button>
                    )}
                  />
                )}
              </ToolbarGroup>
            )}
            {/* 题库标签：点一下只看这个题库，和「筛选」里的题库条件共用同一个状态；题库会增减，所以横向滚动 */}
            {!props.bankLocked && props.banks.length > 0 && (
              <ToolbarGroup className="min-w-0 flex-1 overflow-x-auto">
                <div className="flex items-center gap-1 py-0.5" role="group" aria-label={t('bank.t290')}>
                  {['all', ...props.banks].map(bank => {
                    const active = bankFilter === bank;
                    return (
                      <Button
                        key={bank}
                        size="sm"
                        variant={active ? 'selected' : 'ghost'}
                        aria-pressed={active}
                        className="shrink-0"
                        title={bank === 'all' ? t('bank.t131') : bank}
                        onClick={() => props.onBank(bank)}
                      >
                        {bank === 'all' ? t('bank.t291') : bank}
                      </Button>
                    );
                  })}
                </div>
              </ToolbarGroup>
            )}
            {props.bankLocked && (
              <span className="text-xs text-muted-foreground tabular-nums">{t('v4.studyBankCount', { p1: total })}</span>
            )}
            <ToolbarGroup className="ms-auto shrink-0">
              <DropdownMenu modal={false}>
                <DropdownMenuTrigger asChild>
                  <Button
                    size="icon"
                    variant="ghost"
                    className="size-8"
                    aria-label={t('bank.t292')}
                    disabled={!items.length && bankFilter === 'all'}
                  >
                    <MoreHorizontal className="size-4" />
                  </Button>
                </DropdownMenuTrigger>
                <DropdownMenuContent align="end">
                  <DropdownMenuItem disabled={!items.length} onSelect={props.onSelectPage}>
                    {t('bank.t285')}</DropdownMenuItem>
                  {bankFilter !== 'all' && (
                    <DropdownMenuItem
                      variant="destructive"
                      disabled={deleteBankPending}
                      onSelect={() => setConfirmDeleteBank(true)}
                    >
                      {t('bank.t294')}</DropdownMenuItem>
                  )}
                </DropdownMenuContent>
              </DropdownMenu>
            </ToolbarGroup>
          </>
        )}
      </Toolbar>

      {confirmDeleteBank && bankFilter !== 'all' && (
        <InlineConfirmBar
          className="rounded-none border-x-0 border-t-0 border-b px-3 sm:px-4"
          message={t('bank.t293', { p1: bankFilter })}
          confirmLabel={t('bank.t294')}
          pending={deleteBankPending}
          onConfirm={() => {
            setConfirmDeleteBank(false);
            props.onDeleteBank(bankFilter);
          }}
          onCancel={() => setConfirmDeleteBank(false)}
        />
      )}

      <QuestionListRows
        items={items}
        selected={selected}
        allSelected={allSelected}
        togglePending={bulkPending}
        onToggle={props.onToggle}
        onToggleEnabled={props.onToggleEnabled}
        onSelectAll={props.onSelectAll}
        onOpen={props.onOpen}
        onEdit={props.onEdit}
      />

      {!items.length &&
        (loading ? (
          <div className="px-6 py-16 text-center">
            <FieldDescription>{t('bank.t295')}</FieldDescription>
          </div>
        ) : total === 0 && !hasFilters && totalPausedCount > 0 && status === 'enabled' ? (
          <EmptyState
            title={t('bank.t296', { p1: totalPausedCount })}
            description={t('bank.t297')}
            action={
              <Button size="sm" onClick={props.onTogglePausedOnly}>{t('bank.t298')}</Button>
            }
          />
        ) : total === 0 && !hasFilters ? (
          <EmptyState
            title={t('bank.t299')}
            description={t('bank.t300')}
            action={
              <div className="flex flex-wrap justify-center gap-2">
                <Button size="sm" onClick={props.onOpenMarket}>
                  {t('bank.t301')}</Button>
                <Button variant="outline" size="sm" onClick={props.onOpenImport}>
                  {t('bank.t302')}</Button>
                <Button variant="outline" size="sm" onClick={props.onOpenAi}>
                  {t('bank.t097')}</Button>
                <Button variant="outline" size="sm" onClick={props.onCreate}>
                  {t('bank.t303')}</Button>
              </div>
            }
          />
        ) : (
          <EmptyState
            title={t('bank.t304')}
            description={t('bank.t305')}
            action={
              hasFilters ? (
                <Button variant="outline" size="sm" onClick={props.onReset}>{t('bank.t306')}</Button>
              ) : undefined
            }
          />
        ))}

      <Toolbar aria-label={t('bank.t307')} className="flex-wrap gap-2 border-t px-3 py-2.5 sm:px-4">
        <ToolbarGroup>
          <span className="text-xs text-muted-foreground">{t('common.t017')} <b className="text-foreground">{total}</b> {t('common.t009')}</span>
        </ToolbarGroup>
        <ToolbarGroup className="ms-auto">
          <Button size="sm" variant="outline" disabled={page === 0} onClick={() => props.onPage(page - 1)}>
            {t('bank.t308')}</Button>
          <span className="px-1 text-xs tabular-nums text-muted-foreground">
            <b className="font-medium">{page + 1}</b> / {pages}
          </span>
          <Button size="sm" variant="outline" disabled={page + 1 >= pages} onClick={() => props.onPage(page + 1)}>{t('bank.t309')}
          </Button>
        </ToolbarGroup>
      </Toolbar>
    </Card>
  );
}
