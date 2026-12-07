import { t } from '@/i18n';
import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Check, Lock, Pencil, Plus, Trash2 } from 'lucide-react';
import { toast } from 'sonner';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Field, FieldLabel } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { api } from './api';

type ChildDraft = {
  mode: 'add' | 'edit';
  id: string;
  name: string;
  pin: string;
  hasPin: boolean;
};

/**
 * 多孩子档案：每个孩子独立维护学习规则、进度与观看时长，题库与模型配置全家共用。
 */
export default function ChildrenPanel({ sessionId }: { sessionId: number }) {
  const client = useQueryClient();
  const query = useQuery({ queryKey: ['children', sessionId], queryFn: () => api('/api/children') });
  const [draft, setDraft] = useState<ChildDraft | null>(null);
  const [busy, setBusy] = useState('');
  const items: any[] = query.data?.items || [];

  const refresh = () => {
    client.invalidateQueries({ queryKey: ['children', sessionId] });
    client.invalidateQueries({ queryKey: ['state', sessionId] });
    client.invalidateQueries({ queryKey: ['history', sessionId] });
    client.invalidateQueries({ queryKey: ['events', sessionId] });
    client.invalidateQueries({ queryKey: ['coverage', sessionId] });
    client.invalidateQueries({ queryKey: ['analytics', sessionId] });
    client.invalidateQueries({ queryKey: ['reviews', sessionId] });
    client.invalidateQueries({ queryKey: ['reviews-graded', sessionId] });
  };

  const run = async (key: string, path: string, method: 'POST' | 'PUT', body: any, message: string) => {
    setBusy(key);
    try {
      await api(path, method, body);
      refresh();
      toast.success(message);
      return true;
    } catch (e: any) {
      toast.error(e.message || t('children.t001'));
      return false;
    } finally {
      setBusy('');
    }
  };

  const submitDraft = async () => {
    if (!draft) return;
    const trimmedName = draft.name.trim();
    if (!trimmedName) return;
    if (draft.mode === 'add') {
      const body: any = { name: trimmedName };
      if (draft.pin.trim()) body.pin = draft.pin.trim();
      if (await run('add', '/api/children', 'POST', body, t('children.t002'))) setDraft(null);
    } else {
      const body: any = { id: draft.id, name: trimmedName };
      if (draft.pin.trim()) body.pin = draft.pin.trim();
      if (await run('rename', '/api/children', 'PUT', body, t('common.t011'))) setDraft(null);
    }
  };

  return (
    <div className="space-y-4">
      <section className="space-y-2">
        <div className="flex items-center justify-between gap-2 px-1">
          <div className="flex items-center gap-2">
            <p className="text-xs font-medium text-muted-foreground">{t('children.t003')}</p>
            <span className="text-xs text-muted-foreground/80 tabular-nums">{items.length} / 8</span>
          </div>
          <Button
            type="button"
            size="sm"
            variant="outline"
            className="h-7 gap-1 rounded-full px-2.5 text-xs"
            disabled={busy !== '' || items.length >= 8}
            onClick={() => setDraft({ mode: 'add', id: '', name: '', pin: '', hasPin: false })}
          >
            <Plus className="size-3.5" />{t('children.t004')}</Button>
        </div>

        <div className="overflow-hidden rounded-2xl bg-card dark:border dark:border-border">
          <div className="px-4 py-1 sm:px-5">
            {query.error && (
              <p
                role="alert"
                className="my-3 rounded-xl border border-destructive/30 bg-destructive/10 p-3 text-sm text-destructive"
              >{t('children.t005')}{(query.error as any).message || t('children.t006')}
              </p>
            )}
            <div className="divide-y divide-border/60">
              {items.map((child: any) => {
                return (
                  <div key={child.id} className="flex items-center gap-3 py-3.5">
                    <div className="min-w-0 flex-1">
                      <div className="flex flex-wrap items-center gap-1.5">
                        <span className="truncate text-sm font-medium text-foreground">{child.name}</span>
                        {child.active && (
                          <Badge variant="secondary" className="h-5 px-1.5 text-[11px] font-normal">{t('children.t008')}</Badge>
                        )}
                        {child.hasPin && (
                          <Badge variant="outline" className="h-5 gap-1 px-1.5 text-[11px] font-normal">
                            <Lock className="size-2.5" />{t('children.t009')}</Badge>
                        )}
                      </div>
                    </div>
                    <div className="flex shrink-0 items-center gap-1">
                      {!child.active && (
                        <Button
                          type="button"
                          size="sm"
                          variant="outline"
                          className="h-8 px-2.5 text-xs"
                          disabled={busy === 'switch'}
                          onClick={() =>
                            run('switch', '/api/children/switch', 'POST', { id: child.id }, t('children.t010', { p1: child.name }))
                          }
                        >{t('children.t011')}</Button>
                      )}
                      <Button
                        type="button"
                        size="icon"
                        variant="ghost"
                        className="size-8 text-muted-foreground"
                        aria-label={t('children.t012', { p1: child.name })}
                        onClick={() =>
                          setDraft({
                            mode: 'edit',
                            id: child.id,
                            name: child.name,
                            pin: '',
                            hasPin: !!child.hasPin,
                          })
                        }
                      >
                        <Pencil className="size-4" />
                      </Button>
                      {child.id !== '' && (
                        <Button
                          type="button"
                          size="icon"
                          variant="ghost"
                          className="size-8 text-muted-foreground hover:text-destructive"
                          aria-label={t('children.t013', { p1: child.name })}
                          disabled={busy === 'delete'}
                          onClick={() => {
                            if (
                              confirm(
                                t('children.t014', { p1: child.name }),
                              )
                            ) {
                              void run('delete', '/api/children/delete', 'POST', { id: child.id }, t('children.t015'));
                            }
                          }}
                        >
                          <Trash2 className="size-4" />
                        </Button>
                      )}
                    </div>
                  </div>
                );
              })}
              {!query.isLoading && items.length === 0 && (
                <p className="py-8 text-center text-sm text-muted-foreground">{t('children.t016')}</p>
              )}
            </div>
          </div>
        </div>
      </section>

      <Dialog open={!!draft} onOpenChange={open => !open && setDraft(null)}>
        <DialogContent className="sm:max-w-sm">
          <DialogHeader>
            <DialogTitle>{draft?.mode === 'add' ? t('children.t004') : t('children.t017')}</DialogTitle>
          </DialogHeader>
          {draft && (
            <div className="space-y-4 py-1">
              <Field>
                <FieldLabel htmlFor="child-draft-name">{t('children.t018')}</FieldLabel>
                <Input
                  id="child-draft-name"
                  maxLength={12}
                  autoFocus
                  placeholder={t('children.t019')}
                  value={draft.name}
                  onChange={e => setDraft({ ...draft, name: e.target.value })}
                  onKeyDown={e => {
                    if (e.key === 'Enter') {
                      e.preventDefault();
                      void submitDraft();
                    }
                  }}
                />
              </Field>
              <Field>
                <FieldLabel htmlFor="child-draft-pin">{t('children.t020')}</FieldLabel>
                <Input
                  id="child-draft-pin"
                  type="password"
                  inputMode="numeric"
                  autoComplete="new-password"
                  maxLength={12}
                  placeholder={draft.hasPin ? t('children.t021') : t('children.t022')}
                  value={draft.pin}
                  onChange={e => setDraft({ ...draft, pin: e.target.value })}
                  onKeyDown={e => {
                    if (e.key === 'Enter') {
                      e.preventDefault();
                      void submitDraft();
                    }
                  }}
                />
              </Field>
            </div>
          )}
          <DialogFooter className="gap-2">
            {draft?.mode === 'edit' && draft.hasPin && (
              <Button
                type="button"
                variant="outline"
                className="me-auto"
                disabled={busy === 'clear-pin'}
                onClick={async () => {
                  if (!draft) return;
                  if (
                    await run(
                      'clear-pin',
                      '/api/children',
                      'PUT',
                      { id: draft.id, name: draft.name.trim() || t('children.t023'), pin: '' },
                      t('children.t024'),
                    )
                  ) {
                    setDraft(null);
                  }
                }}
              >{t('children.t025')}</Button>
            )}
            <Button type="button" variant="outline" onClick={() => setDraft(null)}>{t('common.t001')}</Button>
            <Button
              type="button"
              disabled={!draft?.name.trim() || busy === 'add' || busy === 'rename'}
              onClick={() => void submitDraft()}
            >
              <Check className="size-4" />
              {draft?.mode === 'add' ? t('common.t012') : t('children.t026')}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  );
}
