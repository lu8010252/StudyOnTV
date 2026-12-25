import { t } from '@/i18n';
import { useMemo, useState, type ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Plus, Search, X } from 'lucide-react';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { FieldTitle } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { api } from './api';
import { fuzzyTextMatch } from './panel-search-match';

type AppItem = { package: string; name: string };

const PACKAGE = /^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$/;

/**
 * 不计时应用白名单（P1）：系统屏保、网课 App 在前台时不扣观看时长、不弹题。
 * 名单最终由设备端 WatchWhitelist 校验；这里只负责选择和展示。
 */
export default function WatchWhitelistField({
  title = t('rules.t125'),
  warning,
  value,
  onChange,
}: {
  title?: string;
  warning?: ReactNode;
  value: string[];
  onChange: (next: string[]) => void;
}) {
  const [error, setError] = useState('');
  const [open, setOpen] = useState(false);
  const [search, setSearch] = useState('');
  const appsQuery = useQuery({
    queryKey: ['apps'],
    queryFn: () => api('/api/apps'),
    staleTime: 5 * 60 * 1000,
    retry: false,
  });
  const apps: AppItem[] = (appsQuery.data?.items || []) as AppItem[];
  const nameOf = (pkg: string) => apps.find(app => app.package === pkg)?.name || pkg;

  const add = (raw: string): boolean => {
    const pkg = raw.trim();
    if (!pkg) return false;
    if (!PACKAGE.test(pkg) || pkg.length > 200) {
      setError(t('whitelist.t001'));
      return false;
    }
    if (value.includes(pkg)) {
      setError(t('whitelist.t002'));
      return false;
    }
    if (value.length >= 100) {
      setError(t('whitelist.t003'));
      return false;
    }
    setError('');
    onChange([...value, pkg]);
    return true;
  };

  const trimmedSearch = search.trim();
  const canAddRawPkg =
    PACKAGE.test(trimmedSearch) &&
    !value.includes(trimmedSearch) &&
    !apps.some(app => app.package === trimmedSearch);

  const choices = useMemo(() => {
    const list = apps.filter(app => !value.includes(app.package));
    if (!trimmedSearch) return list.slice(0, 300);
    return list
      .map(app => ({
        app,
        score: Math.max(fuzzyTextMatch(trimmedSearch, app.name), fuzzyTextMatch(trimmedSearch, app.package)),
      }))
      .filter(item => item.score > 0)
      .sort((a, b) => b.score - a.score)
      .slice(0, 300)
      .map(item => item.app);
  }, [apps, value, trimmedSearch]);

  return (
    <div className="w-full space-y-2.5">
      <div className="flex items-center justify-between gap-2">
        <FieldTitle>{title}</FieldTitle>
        <Button
          type="button"
          size="sm"
          variant="outline"
          onClick={() => {
            setOpen(true);
            void appsQuery.refetch();
          }}
        >
          {t('common.t012')}</Button>
      </div>
      {warning}
      {value.length > 0 && (
        <div className="flex flex-wrap gap-2">
          {value.map(pkg => (
            <span
              key={pkg}
              className="inline-flex max-w-full items-center gap-1.5 rounded-lg border border-border/70 bg-muted/30 px-2.5 py-1.5 text-xs"
            >
              <span className="max-w-56 truncate" title={pkg}>
                {nameOf(pkg)}
              </span>
              <button
                type="button"
                className="rounded p-0.5 text-muted-foreground hover:bg-muted hover:text-foreground"
                aria-label={t('bank.t126', { p1: pkg })}
                onClick={() => onChange(value.filter(item => item !== pkg))}
              >
                <X className="size-3.5" />
              </button>
            </span>
          ))}
        </div>
      )}
      {error && <p className="text-xs text-destructive">{error}</p>}
      <Dialog open={open} onOpenChange={setOpen}>
        <DialogContent className="flex max-h-[75vh] flex-col sm:max-w-lg">
          <DialogHeader>
            <DialogTitle>{t('whitelist.t004')}</DialogTitle>
          </DialogHeader>
          <div className="relative">
            <Search className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" />
            <Input
              aria-label={t('whitelist.t005')}
              className="h-9 pl-8"
              placeholder={t('whitelist.t006')}
              value={search}
              onChange={event => setSearch(event.target.value)}
            />
          </div>
          <div className="min-h-24 flex-1 divide-y divide-border/60 overflow-y-auto rounded-lg border border-border/70">
            {canAddRawPkg && (
              <button
                type="button"
                className="flex w-full items-center gap-3 px-3 py-2.5 text-left hover:bg-muted/50"
                onClick={() => {
                  if (add(trimmedSearch)) {
                    setSearch('');
                    setOpen(false);
                  }
                }}
              >
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-sm font-medium">{t('whitelist.t007')}{trimmedSearch}」</span>
                </span>
              </button>
            )}
            {appsQuery.isLoading && <p className="p-3 text-xs text-muted-foreground">{t('whitelist.t008')}</p>}
            {!appsQuery.isLoading && appsQuery.isError && (
              <p className="p-3 text-xs text-muted-foreground">{t('whitelist.t009')}</p>
            )}
            {!appsQuery.isLoading && !appsQuery.isError && choices.length === 0 && !canAddRawPkg && (
              <p className="p-3 text-xs text-muted-foreground">
                {apps.length === 0 ? t('whitelist.t010') : t('whitelist.t011')}
              </p>
            )}
            {choices.map(app => (
              <button
                key={app.package}
                type="button"
                className="flex w-full items-center gap-3 px-3 py-2.5 text-left hover:bg-muted/50"
                onClick={() => {
                  if (add(app.package)) setOpen(false);
                }}
              >
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-sm">{app.name}</span>
                  {app.name !== app.package && (
                    <span className="block truncate text-xs text-muted-foreground">{app.package}</span>
                  )}
                </span>
                <Plus className="size-4 shrink-0 text-muted-foreground" />
              </button>
            ))}
          </div>
        </DialogContent>
      </Dialog>
    </div>
  );
}
