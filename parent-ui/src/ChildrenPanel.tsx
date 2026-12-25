import { t } from '@/i18n';
import { useState, type KeyboardEvent } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Lock, Pencil } from 'lucide-react';
import { toast } from 'sonner';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Field, FieldLabel } from '@/components/ui/field';
import { InlineConfirmBar } from '@/components/ui/inline-confirm';
import { Input } from '@/components/ui/input';
import { api } from './api';
import { invalidateChildScopedQueries } from './components/ChildMenu';
import { ListGroup, ListRow } from '@/components/ui/list';

type ChildDraft = {
  mode: 'add' | 'edit';
  id: string;
  name: string;
  pin: string;
  hasPin: boolean;
};

const MAX_CHILDREN = 8;

/**
 * 多孩子档案：每个孩子独立维护学习规则、进度与观看时长，题库与模型配置全家共用。
 * 新增与编辑都在列表原位展开，不弹窗。
 */
export default function ChildrenPanel({ sessionId }: { sessionId: number }) {
  const client = useQueryClient();
  const query = useQuery({ queryKey: ['children', sessionId], queryFn: () => api('/api/children') });
  const [draft, setDraft] = useState<ChildDraft | null>(null);
  const [confirmDeleteId, setConfirmDeleteId] = useState<string | null>(null);
  const [busy, setBusy] = useState('');
  const items: any[] = query.data?.items || [];

  const run = async (key: string, path: string, method: 'POST' | 'PUT', body: any, message: string) => {
    setBusy(key);
    try {
      await api(path, method, body);
      invalidateChildScopedQueries(client, sessionId);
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
    const name = draft.name.trim();
    if (!name) return;
    const pin = draft.pin.trim();
    const done =
      draft.mode === 'add'
        ? await run('add', '/api/children', 'POST', { name, ...(pin ? { pin } : {}) }, t('children.t002'))
        : await run('rename', '/api/children', 'PUT', { id: draft.id, name, ...(pin ? { pin } : {}) }, t('common.t011'));
    if (done) setDraft(null);
  };

  const clearPin = async () => {
    if (!draft) return;
    const done = await run('clear-pin', '/api/children', 'PUT', { id: draft.id, name: draft.name.trim() || t('children.t023'), pin: '' }, t('children.t024'));
    if (done) setDraft(null);
  };

  const submitOnEnter = (e: KeyboardEvent) => {
    if (e.key !== 'Enter') return;
    e.preventDefault();
    void submitDraft();
  };

  const form = draft && (
    <div className="space-y-3 py-4">
      <Field>
        <FieldLabel htmlFor="child-draft-name" className="font-normal">{t('children.t018')}</FieldLabel>
        <Input
          id="child-draft-name"
          maxLength={12}
          autoFocus
          placeholder={t('children.t019')}
          value={draft.name}
          onChange={e => setDraft({ ...draft, name: e.target.value })}
          onKeyDown={submitOnEnter}
        />
      </Field>
      <Field>
        <FieldLabel htmlFor="child-draft-pin" className="font-normal">{t('children.t020')}</FieldLabel>
        <Input
          id="child-draft-pin"
          type="password"
          inputMode="numeric"
          autoComplete="new-password"
          maxLength={12}
          placeholder={draft.hasPin ? t('children.t021') : t('children.t022')}
          value={draft.pin}
          onChange={e => setDraft({ ...draft, pin: e.target.value })}
          onKeyDown={submitOnEnter}
        />
      </Field>
      <div className="flex flex-wrap items-center justify-end gap-2">
        {draft.mode === 'edit' && draft.id !== '' && (
          <Button type="button" variant="ghost" className="me-auto text-destructive" disabled={busy === 'delete'} onClick={() => setConfirmDeleteId(draft.id)}>
            {t('bank.t179')}
          </Button>
        )}
        {draft.mode === 'edit' && draft.hasPin && (
          <Button type="button" variant="outline" disabled={busy === 'clear-pin'} onClick={clearPin}>{t('children.t025')}</Button>
        )}
        <Button type="button" variant="ghost" onClick={() => { setDraft(null); setConfirmDeleteId(null); }}>{t('common.t001')}</Button>
        <Button type="button" disabled={!draft.name.trim() || busy === 'add' || busy === 'rename'} onClick={() => void submitDraft()}>
          {draft.mode === 'add' ? t('common.t012') : t('children.t026')}
        </Button>
      </div>
      {confirmDeleteId === draft.id && (
        <InlineConfirmBar
          message={t('children.t014', { p1: draft.name })}
          confirmLabel={t('bank.t179')}
          pending={busy === 'delete'}
          onConfirm={async () => {
            setConfirmDeleteId(null);
            if (await run('delete', '/api/children/delete', 'POST', { id: draft.id }, t('children.t015'))) setDraft(null);
          }}
          onCancel={() => setConfirmDeleteId(null)}
        />
      )}
    </div>
  );

  return (
    <ListGroup id="setting-children" title={t('children.t003')} hint={`${items.length} / ${MAX_CHILDREN}`}>
      {query.error && (
        <p role="alert" className="my-3 rounded-lg border border-destructive/30 bg-destructive/10 p-3 text-sm text-destructive">
          {t('children.t005')}{(query.error as any).message || t('children.t006')}
        </p>
      )}
      {items.map((child: any) =>
        draft?.mode === 'edit' && draft.id === child.id ? (
          <div key={child.id}>{form}</div>
        ) : (
          <div key={child.id} className="flex min-h-14 items-center gap-3 py-2">
            <button
              type="button"
              aria-label={t('children.t012', { p1: child.name })}
              className="flex min-w-0 flex-1 items-center gap-2 text-left"
              onClick={() => setDraft({ mode: 'edit', id: child.id, name: child.name, pin: '', hasPin: !!child.hasPin })}
            >
              <span className="truncate text-[15px] font-medium text-foreground">{child.name}</span>
              {child.active && <Badge variant="secondary">{t('children.t008')}</Badge>}
              {child.hasPin && <Lock className="size-3.5 shrink-0 text-muted-foreground" aria-label={t('children.t009')} />}
              <Pencil className="ms-auto size-3.5 shrink-0 text-muted-foreground" />
            </button>
            {!child.active && (
              <Button
                type="button"
                size="sm"
                variant="tonal"
                disabled={busy === 'switch'}
                onClick={() => run('switch', '/api/children/switch', 'POST', { id: child.id }, t('children.t010', { p1: child.name }))}
              >
                {t('children.t011')}
              </Button>
            )}
          </div>
        ),
      )}
      {!query.isLoading && items.length === 0 && <p className="py-8 text-center text-sm text-muted-foreground">{t('children.t016')}</p>}
      {draft?.mode === 'add' ? (
        form
      ) : (
        items.length < MAX_CHILDREN && (
          <ListRow
            title={<span className="inline-flex items-center gap-1.5 text-primary">{t('children.t004')}</span>}
            chevron={false}
            onClick={() => setDraft({ mode: 'add', id: '', name: '', pin: '', hasPin: false })}
          />
        )
      )}
    </ListGroup>
  );
}
