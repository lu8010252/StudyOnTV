import { t } from '@/i18n';
import { useState, type ReactNode } from 'react';
import { Search, SlidersHorizontal, X } from 'lucide-react';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { InputGroup, InputGroupAddon, InputGroupButton, InputGroupInput } from '@/components/ui/input-group';
import { Toolbar } from '@/components/ui/toolbar';
import { FilterSheet } from './FilterSheet';
import type { Filter } from './filters';

export type BankMeta = {
  banks: string[];
  subjects: string[];
  levels: string[];
  paused: number;
  wrong: number;
  total: number;
};

/** 题库工具栏：搜索 + 筛选（侧栏）+ 右侧的主操作。条件变化交给上层重新分页请求，这里只管输入。 */
export default function QuestionFilters({
  filter,
  onChange,
  onReset,
  meta,
  activeCount,
  actions,
}: {
  filter: Filter;
  onChange: (key: keyof Filter, value: string | boolean) => void;
  onReset: () => void;
  meta: BankMeta;
  activeCount: number;
  actions?: ReactNode;
}) {
  const [filtersOpen, setFiltersOpen] = useState(false);
  return (
    <>
      <Toolbar aria-label={t('bank.t180')} className="flex-wrap items-center justify-between gap-2 px-0">
        <div className="flex w-full min-w-0 items-center gap-2 sm:w-auto sm:min-w-[240px] sm:flex-1">
          <InputGroup className="h-8 min-w-0 flex-1 sm:max-w-xs">
            <InputGroupAddon>
              <Search />
            </InputGroupAddon>
            <InputGroupInput
              aria-label={t('bank.t181')}
              placeholder={t('bank.t182')}
              value={filter.search}
              onChange={e => onChange('search', e.target.value)}
            />
            {filter.search && (
              <InputGroupAddon align="inline-end">
                <InputGroupButton size="icon-xs" aria-label={t('common.t016')} onClick={() => onChange('search', '')}>
                  <X />
                </InputGroupButton>
              </InputGroupAddon>
            )}
          </InputGroup>

          <Button
            type="button"
            variant={activeCount > 0 ? 'secondary' : 'outline'}
            size="sm"
            aria-label={t('bank.t183')}
            onClick={() => setFiltersOpen(true)}
          >
            <SlidersHorizontal />{t('bank.t183')}{activeCount > 0 && (
              <Badge variant="secondary" className="ml-1 size-4 justify-center p-0 text-[10px]">
                {activeCount}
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
