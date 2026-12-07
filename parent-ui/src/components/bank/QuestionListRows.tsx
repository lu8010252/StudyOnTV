import { t } from '@/i18n';
import { ChevronRight, Copy, Image as ImageIcon, Pencil, Play, Trash2 } from 'lucide-react';
import { resolveMediaUrl } from '@/api';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Checkbox } from '@/components/ui/checkbox';
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table';
import { MathText, Stars, answerOf, dot, labels, questionImages } from './shared';

type Props = {
  items: any[];
  selected: string[];
  allSelected: boolean;
  togglePending?: boolean;
  onToggle: (id: string) => void;
  onToggleEnabled: (id: string, enabled: boolean) => void;
  onSelectAll: (checked: boolean) => void;
  onOpen: (id: string) => void;
  onEdit: (q?: any, copy?: boolean) => void;
  onRemove: (q: any) => void;
};

function firstPreviewMedia(q: any): string {
  const imgs = questionImages(q);
  if (imgs.length) return imgs[0];
  if (Array.isArray(q?.optionImages)) {
    const found = q.optionImages.find(
      (s: any) => typeof s === 'string' && /^(\/api\/media\/|https?:\/\/|data:image\/)/.test(s.trim()),
    );
    if (found) return found.trim();
  }
  return '';
}

export default function QuestionListRows(props: Props) {
  const { items, selected, allSelected } = props;
  return (
    <>
      <div className="hidden md:block">
        <Table className="min-w-[880px] text-sm">
          <TableHeader className="bg-muted/50 text-xs text-muted-foreground">
            <TableRow className="hover:bg-transparent">
              <TableHead className="w-10 px-3">
                <Checkbox
                  aria-label={t('bank.t310')}
                  checked={allSelected}
                  onCheckedChange={checked => props.onSelectAll(checked === true)}
                />
              </TableHead>
              <TableHead className="px-3">{t('bank.t311')}</TableHead>
              <TableHead className="w-20 px-3">{t('bank.t055')}</TableHead>
              <TableHead className="w-20 px-3">{t('bank.t046')}</TableHead>
              <TableHead className="w-20 px-3">{t('bank.t048')}</TableHead>
              <TableHead className="w-28 px-3">{t('common.t003')}</TableHead>
              <TableHead className="w-24 px-3">{t('bank.t059')}</TableHead>
              <TableHead className="w-[18%] px-3">{t('bank.t160')}</TableHead>
              <TableHead className="w-40 px-3 text-right">{t('bank.t312')}</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {items.map((q: any) => {
              const thumb = firstPreviewMedia(q);
              return (
                <TableRow
                  key={q.id}
                  className={q.enabled === false ? 'cursor-pointer opacity-75' : 'cursor-pointer'}
                  onClick={() => props.onOpen(q.id)}
                >
                  <TableCell className="px-3" onClick={e => e.stopPropagation()}>
                    <Checkbox
                      aria-label={t('bank.t313')}
                      checked={selected.includes(q.id)}
                      onCheckedChange={() => props.onToggle(q.id)}
                    />
                  </TableCell>
                  <TableCell className="max-w-0 px-3">
                    <div className="flex min-w-0 items-center gap-2">
                      <span className={'size-1.5 shrink-0 rounded-full ' + (dot[q.type] || dot.single)} />
                      <MathText text={q.q} className="truncate" />
                      {q.enabled === false && (
                        <Badge variant="outline" className="shrink-0 px-1.5 py-0 text-[10px]">{t('bank.t176')}</Badge>
                      )}
                      {thumb && (
                        <span className="inline-flex shrink-0 items-center gap-1" title={t('bank.t314')}>
                          <img
                            src={resolveMediaUrl(thumb)}
                            alt=""
                            loading="lazy"
                            className="size-5 rounded border bg-muted/20 object-cover"
                          />
                          <ImageIcon className="size-3.5 text-muted-foreground sr-only" aria-label={t('bank.t314')} />
                        </span>
                      )}
                    </div>
                  </TableCell>
                  <TableCell className="px-3">
                    <Badge variant="secondary">{labels[q.type] || t('automation.t001')}</Badge>
                  </TableCell>
                  <TableCell className="px-3 text-muted-foreground">{q.subject || '—'}</TableCell>
                  <TableCell className="px-3 text-muted-foreground">{q.level || '—'}</TableCell>
                  <TableCell className="px-3 text-muted-foreground">
                    <span className="block max-w-24 truncate" title={q.bank || '默认题库'}>
                      {q.bank || '默认题库'}
                    </span>
                  </TableCell>
                  <TableCell className="px-3">
                    <Stars n={q.difficulty || 2} />
                  </TableCell>
                  <TableCell className="px-3">
                    <MathText text={answerOf(q)} className="truncate text-muted-foreground" />
                  </TableCell>
                  <TableCell className="px-3" onClick={e => e.stopPropagation()}>
                    <div className="flex items-center justify-end gap-1">
                      {q.enabled === false && (
                        <Button
                          size="sm"
                          variant="outline"
                          className="h-8 px-2 text-xs"
                          disabled={props.togglePending}
                          onClick={() => props.onToggleEnabled(q.id, true)}
                        >
                          <Play className="size-3.5" />{t('bank.t175')}</Button>
                      )}
                      <Button
                        size="icon"
                        variant="ghost"
                        className="size-8"
                        aria-label={t('bank.t199')}
                        onClick={() => props.onEdit(q)}
                      >
                        <Pencil />
                      </Button>
                      <Button
                        size="icon"
                        variant="ghost"
                        className="size-8"
                        aria-label={t('bank.t315')}
                        onClick={() => props.onEdit(q, true)}
                      >
                        <Copy />
                      </Button>
                      <Button
                        size="icon"
                        variant="ghost"
                        className="size-8"
                        aria-label={t('bank.t316')}
                        onClick={() => props.onRemove(q)}
                      >
                        <Trash2 className="text-destructive/60" />
                      </Button>
                    </div>
                  </TableCell>
                </TableRow>
              );
            })}
          </TableBody>
        </Table>
      </div>

      <div className="divide-y divide-border/60 md:hidden">
        {items.map((q: any) => {
          const thumb = firstPreviewMedia(q);
          return (
            <div
              key={q.id}
              onClick={() => props.onOpen(q.id)}
              className="space-y-1.5 px-4 py-3.5 transition-colors active:bg-accent/60"
            >
              <div className="flex items-center gap-2">
                <span onClick={e => e.stopPropagation()} className="flex items-center">
                  <Checkbox
                    aria-label={t('bank.t313')}
                    checked={selected.includes(q.id)}
                    onCheckedChange={() => props.onToggle(q.id)}
                  />
                </span>
                <Badge variant="secondary" className="h-5 px-1.5 text-[11px] font-normal">
                  {labels[q.type] || t('automation.t001')}
                </Badge>
                <Stars n={q.difficulty || 2} />
                {q.enabled === false && (
                  <Badge variant="outline" className="h-5 px-1.5 text-[10px]">{t('bank.t154')}</Badge>
                )}
                <ChevronRight className="ms-auto size-4 shrink-0 text-muted-foreground/50" />
              </div>
              <div className="flex items-start gap-2.5">
                <MathText text={q.q} className="min-w-0 flex-1 text-[14.5px] font-medium leading-snug" />
                {thumb && (
                  <img
                    src={resolveMediaUrl(thumb)}
                    alt={t('bank.t317')}
                    loading="lazy"
                    className="size-11 shrink-0 rounded-lg bg-secondary object-contain"
                  />
                )}
              </div>
              <MathText text={t('bank.t069') + answerOf(q)} className="truncate text-xs text-muted-foreground" />
              <div className="flex items-center gap-2 pt-0.5" onClick={e => e.stopPropagation()}>
                <span className="min-w-0 flex-1 truncate text-xs text-muted-foreground/80">
                  {q.subject || t('bank.t318')}
                  {q.level ? ' · ' + q.level : ''}
                  {' · ' + (q.bank || '默认题库')}
                </span>
                <div className="flex shrink-0 items-center gap-0.5">
                  {q.enabled === false && (
                    <Button
                      size="sm"
                      variant="ghost"
                      className="h-7 px-2 text-xs"
                      disabled={props.togglePending}
                      onClick={() => props.onToggleEnabled(q.id, true)}
                    >
                      <Play className="size-3.5" />{t('bank.t175')}</Button>
                  )}
                  <Button size="icon" variant="ghost" className="size-7 text-muted-foreground" aria-label={t('bank.t199')} onClick={() => props.onEdit(q)}>
                    <Pencil className="size-3.5" />
                  </Button>
                  <Button size="icon" variant="ghost" className="size-7 text-muted-foreground" aria-label={t('bank.t319')} onClick={() => props.onEdit(q, true)}>
                    <Copy className="size-3.5" />
                  </Button>
                  <Button size="icon" variant="ghost" className="size-7 text-destructive/80" aria-label={t('bank.t316')} onClick={() => props.onRemove(q)}>
                    <Trash2 className="size-3.5" />
                  </Button>
                </div>
              </div>
            </div>
          );
        })}
      </div>
    </>
  );
}
