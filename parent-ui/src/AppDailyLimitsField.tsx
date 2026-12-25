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
import { NumberPicker } from '@/components/ui/number-picker';
import { api } from './api';
import { fuzzyTextMatch } from './panel-search-match';

type AppItem = { package: string; name: string };

const PACKAGE = /^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$/;
const DEFAULT_MINUTES = 10;
const PRESETS = [5, 10, 15, 20, 30, 60];

export default function AppDailyLimitsField({
  value,
  usageToday,
  warning,
  onChange,
}: {
  value: Record<string, number>;
  usageToday?: Record<string, number>;
  warning?: ReactNode;
  onChange: (next: Record<string, number>) => void;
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
  const entries = Object.entries(value || {});

  const add = (raw: string): boolean => {
    const pkg = raw.trim();
    if (!pkg) return false;
    if (!PACKAGE.test(pkg) || pkg.length > 200) {
      setError(t('whitelist.t001'));
      return false;
    }
    if (Object.prototype.hasOwnProperty.call(value, pkg)) {
      setError(t('whitelist.t002'));
      return false;
    }
    if (entries.length >= 100) {
      setError(t('whitelist.t003'));
      return false;
    }
    setError('');
    onChange({ ...value, [pkg]: DEFAULT_MINUTES });
    return true;
  };

  const updateMinutes = (pkg: string, minutes: number) => {
    const clamped = Math.min(480, Math.max(1, Math.round(minutes)));
    onChange({ ...value, [pkg]: clamped });
  };

  const remove = (pkg: string) => {
    const next = { ...value };
    delete next[pkg];
    onChange(next);
  };

  const trimmedSearch = search.trim();
  const canAddRawPkg =
    PACKAGE.test(trimmedSearch) &&
    !Object.prototype.hasOwnProperty.call(value, trimmedSearch) &&
    !apps.some(app => app.package === trimmedSearch);

  const choices = useMemo(() => {
    const list = apps.filter(app => !Object.prototype.hasOwnProperty.call(value, app.package));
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
        <FieldTitle>{t('rules.appDailyLimitTitle')}</FieldTitle>
        <Button
          type="button"
          size="sm"
          variant="outline"
          onClick={() => {
            setOpen(true);
            void appsQuery.refetch();
          }}
        >
          {t('common.t012')}
        </Button>
      </div>
      {warning}
      {entries.length > 0 && (
        <div className="divide-y divide-border/60 rounded-lg border border-border/70">
          {entries.map(([pkg, minutes]) => {
            const usedSec = Number(usageToday?.[pkg] || 0);
            const reached = usedSec >= minutes * 60;
            const usedMin = Math.min(Math.max(1, Math.round(usedSec / 60)), Math.max(1, minutes - 1));
            return (
              <div key={pkg} className="flex items-center justify-between gap-2 px-3 py-2">
                <div className="min-w-0 flex-1">
                  <div className="truncate text-sm" title={pkg}>
                    {nameOf(pkg)}
                  </div>
                  {usedSec > 0 && (
                    <div
                      className={`text-xs tabular-nums ${
                        reached ? 'text-status-warning' : 'text-muted-foreground'
                      }`}
                    >
                      {reached ? t('rules.appDailyLimitReached') : t('rules.appDailyLimitUsed', { p1: usedMin })}
                    </div>
                  )}
                </div>
                <div className="flex shrink-0 items-center gap-1">
                  <NumberPicker
                    value={minutes}
                    min={1}
                    max={480}
                    unit={t('common.t024')}
                    presets={PRESETS}
                    label={nameOf(pkg)}
                    onChange={next => updateMinutes(pkg, next)}
                  />
                  <button
                    type="button"
                    className="rounded p-1 text-muted-foreground hover:bg-muted hover:text-foreground"
                    aria-label={t('bank.t126', { p1: pkg })}
                    onClick={() => remove(pkg)}
                  >
                    <X className="size-3.5" />
                  </button>
                </div>
              </div>
            );
          })}
        </div>
      )}
      {error && <p className="text-xs text-destructive">{error}</p>}
      <Dialog open={open} onOpenChange={setOpen}>
        <DialogContent className="flex max-h-[75vh] flex-col sm:max-w-lg">
          <DialogHeader>
            <DialogTitle>{t('rules.appDailyLimitPick')}</DialogTitle>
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
