import { t } from '@/i18n';
import { useState, type ReactNode } from 'react';
import { Search, X } from 'lucide-react';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { InputGroup, InputGroupAddon, InputGroupButton, InputGroupInput } from '@/components/ui/input-group';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { Toolbar } from '@/components/ui/toolbar';
import { FilterSheet } from './FilterSheet';
import { extraFilterCount, type Filter } from './filters';

export type BankMeta = {
  banks: string[];
  subjects: string[];
  levels: string[];
  paused: number;
  wrong: number;
  total: number;
  bankStats?: Record<string, { total: number; enabled: number; wrong: number }>;
};

/** 题库工具栏：搜索即时生效（回车免等待）+ 桌面端常用条件直接行内筛选 + 侧栏更多筛选。 */
export default function QuestionFilters({
  filter,
  onChange,
  onSearchNow,
  onReset,
  meta,
  activeCount,
  actions,
}: {
  filter: Filter;
  onChange: (key: keyof Filter, value: string) => void;
  onSearchNow?: (value: string) => void;
  onReset: () => void;
  meta: BankMeta;
  activeCount: number;
  actions?: ReactNode;
}) {
  const [filtersOpen, setFiltersOpen] = useState(false);
  const drawerCount = extraFilterCount(filter);
  const showStatusSelect = meta.paused > 0 || filter.status !== 'enabled';

  return (
    <>
      <Toolbar aria-label={t('bank.t180')} className="flex-wrap items-center justify-between gap-2 px-0">
        <div className="flex w-full min-w-0 flex-wrap items-center gap-2 sm:w-auto sm:min-w-[240px] sm:flex-1">
          <InputGroup className="min-w-0 flex-1 sm:max-w-xs">
            <InputGroupAddon>
              <Search />
            </InputGroupAddon>
            <InputGroupInput
              aria-label={t('bank.t181')}
              placeholder={t('bank.t182')}
              value={filter.search}
              onChange={e => onChange('search', e.target.value)}
              onKeyDown={e => {
                if (e.key === 'Enter') {
                  e.preventDefault();
                  onSearchNow?.(filter.search);
                }
              }}
            />
            {filter.search && (
              <InputGroupAddon align="inline-end">
                <InputGroupButton
                  size="icon-xs"
                  aria-label={t('common.t016')}
                  onClick={() => {
                    onChange('search', '');
                    onSearchNow?.('');
                  }}
                >
                  <X />
                </InputGroupButton>
              </InputGroupAddon>
            )}
          </InputGroup>

          <div className="hidden items-center gap-1.5 md:flex">
            <Select value={filter.type} onValueChange={v => onChange('type', v)}>
              <SelectTrigger size="sm" aria-label={t('bank.t055')} className="max-w-32">
                <SelectValue />
              </SelectTrigger>
              <SelectContent>
                <SelectItem value="all">{t('bank.t132')}</SelectItem>
                <SelectItem value="single">{t('automation.t001')}</SelectItem>
                <SelectItem value="multiple">{t('automation.t002')}</SelectItem>
                <SelectItem value="boolean">{t('automation.t003')}</SelectItem>
                <SelectItem value="text">{t('automation.t004')}</SelectItem>
                <SelectItem value="subjective">{t('automation.t005')}</SelectItem>
              </SelectContent>
            </Select>

            {meta.subjects.length > 0 && (
              <Select value={filter.subject} onValueChange={v => onChange('subject', v)}>
                <SelectTrigger size="sm" aria-label={t('bank.t046')} className="max-w-32">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectItem value="all">{t('common.t014')}</SelectItem>
                  {meta.subjects.map(s => (
                    <SelectItem key={s} value={s}>{s}</SelectItem>
                  ))}
                </SelectContent>
              </Select>
            )}

            <Select value={filter.answerStatus} onValueChange={v => onChange('answerStatus', v)}>
              <SelectTrigger size="sm" aria-label={t('bank.t135')} className="max-w-32">
                <SelectValue />
              </SelectTrigger>
              <SelectContent>
                <SelectItem value="all">{t('bank.t136')}</SelectItem>
                <SelectItem value="wrong">{t('bank.t137')}</SelectItem>
                <SelectItem value="mastered">{t('bank.t138')}</SelectItem>
              </SelectContent>
            </Select>

            {showStatusSelect && (
              <Select value={filter.status} onValueChange={v => onChange('status', v)}>
                <SelectTrigger size="sm" aria-label={t('bank.statusLabel')} className="max-w-32">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectItem value="enabled">{t('bank.statusEnabled')}</SelectItem>
                  <SelectItem value="paused">{t('bank.statusPaused')}</SelectItem>
                  <SelectItem value="all">{t('bank.statusAll')}</SelectItem>
                </SelectContent>
              </Select>
            )}
          </div>

          <Button
            type="button"
            variant={activeCount > 0 ? 'selected' : 'outline'}
            size="sm"
            aria-label={t('bank.t183')}
            onClick={() => setFiltersOpen(true)}
          >
            {t('bank.t183')}
            {activeCount > 0 && (
              <Badge variant="secondary" className="ml-1 size-4 justify-center p-0 text-[10px] md:hidden">
                {activeCount}
              </Badge>
            )}
            {drawerCount > 0 && (
              <Badge variant="secondary" className="ml-1 hidden size-4 justify-center p-0 text-[10px] md:inline-flex">
                {drawerCount}
              </Badge>
            )}
          </Button>

          {activeCount > 0 && (
            <Button type="button" variant="ghost" size="sm" onClick={onReset}>{t('bank.t184')}</Button>
          )}
        </div>

        {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
      </Toolbar>

      <FilterSheet
        open={filtersOpen}
        onClose={() => setFiltersOpen(false)}
        banks={meta.banks}
        subjects={meta.subjects}
        levels={meta.levels}
        filters={filter}
        onChange={onChange}
        onReset={onReset}
      />
    </>
  );
}
