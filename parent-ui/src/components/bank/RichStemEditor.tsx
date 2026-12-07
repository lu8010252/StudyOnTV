import { t } from '@/i18n';
import { useRef, useState } from 'react';
import { Bold, Code, Eye, Highlighter, ImagePlus, Italic, List, Pencil, Sigma, Underline } from 'lucide-react';
import { toast } from 'sonner';
import { resolveMediaUrl } from '@/api';
import { Button } from '@/components/ui/button';
import { Textarea } from '@/components/ui/textarea';
import { MathText } from './shared';

type Props = {
  value: string;
  onChange: (value: string) => void;
  placeholder?: string;
  rows?: number;
  images?: string[];
  onPasteImages?: (files: File[]) => void;
  onPickImages?: () => void;
  canAddImage?: boolean;
};

/** 富文本编辑框：支持加粗/斜体/下划线/高亮/列表/公式工具栏、快捷键、粘贴截图与实时预览 */
export default function RichStemEditor({
  value,
  onChange,
  placeholder,
  rows = 4,
  images = [],
  onPasteImages,
  onPickImages,
  canAddImage = false,
}: Props) {
  const ref = useRef<HTMLTextAreaElement>(null);
  const [preview, setPreview] = useState(false);
  const [showLatexBar, setShowLatexBar] = useState(false);
  const hasLatex = /\$|\\[\[(]|\\begin\{/.test(value);

  const latexSnippets: Array<{ label: string; before: string; after: string; fallback: string; title: string }> = [
    { label: t('bank.t331'), before: '$', after: '$', fallback: 'x^2 + y^2 = z^2', title: t('bank.t332') },
    { label: t('bank.t333'), before: '\n$$\n', after: '\n$$\n', fallback: '\\frac{-b \\pm \\sqrt{b^2-4ac}}{2a}', title: t('bank.t334') },
    { label: t('bank.t335'), before: '$\\frac{', after: '}{2}$', fallback: '1', title: t('bank.t336') },
    { label: t('bank.t337'), before: '$\\sqrt{', after: '}$', fallback: 'x', title: t('bank.t338') },
    { label: t('bank.t339'), before: '$x^{', after: '}$', fallback: '2', title: t('bank.t340') },
    { label: t('bank.t341'), before: '$a_{', after: '}$', fallback: 'n', title: t('bank.t341') },
    { label: '×', before: '$\\times$', after: '', fallback: '', title: t('bank.t342') },
    { label: '÷', before: '$\\div$', after: '', fallback: '', title: t('bank.t343') },
    { label: '°', before: '$90^{\\circ}$', after: '', fallback: '', title: t('bank.t344') },
    { label: t('bank.t345'), before: '$$\n\\begin{cases}\n', after: '\n\\end{cases}\n$$', fallback: 'x + y = 5 \\\\\nx - y = 1', title: t('bank.t346') },
  ];

  function replaceRange(
    el: HTMLTextAreaElement,
    from: number,
    to: number,
    replacement: string,
    selectStart: number,
    selectEnd: number,
  ) {
    el.focus();
    try {
      if (typeof el.setRangeText === 'function') {
        el.setRangeText(replacement, from, to, 'end');
        el.setSelectionRange(selectStart, selectEnd);
        el.dispatchEvent(new Event('input', { bubbles: true }));
        if (el.value !== value) onChange(el.value);
        requestAnimationFrame(() => {
          if (document.activeElement === el) el.setSelectionRange(selectStart, selectEnd);
        });
        return;
      }
    } catch {}
    const next = value.slice(0, from) + replacement + value.slice(to);
    onChange(next);
    requestAnimationFrame(() => {
      el.focus();
      el.setSelectionRange(selectStart, selectEnd);
    });
  }

  function wrap(before: string, after: string, fallback: string) {
    const el = ref.current;
    if (!el) return;
    const start = el.selectionStart ?? value.length;
    const end = el.selectionEnd ?? value.length;
    const selected = value.slice(start, end) || fallback;
    const replacement = before + selected + after;
    const s = start + before.length;
    replaceRange(el, start, end, replacement, s, s + selected.length);
  }

  function insertLinePrefix(prefix: string) {
    const el = ref.current;
    if (!el) return;
    const start = el.selectionStart ?? value.length;
    const end = el.selectionEnd ?? value.length;
    const lineStart = start > 0 ? value.lastIndexOf('\n', start - 1) + 1 : 0;
    const lineEndIdx = value.indexOf('\n', end);
    const lineEnd = lineEndIdx < 0 ? value.length : lineEndIdx;
    const block = value.slice(lineStart, lineEnd);
    const lines = (block || t('bank.t347')).split('\n').map(l => (l.startsWith(prefix) ? l : prefix + l));
    const replaced = lines.join('\n');
    replaceRange(el, lineStart, lineEnd, replaced, lineStart, lineStart + replaced.length);
  }

  function handleKeyDown(e: React.KeyboardEvent<HTMLTextAreaElement>) {
    if (!(e.ctrlKey || e.metaKey)) return;
    const k = e.key.toLowerCase();
    if (k === 'b') {
      e.preventDefault();
      wrap('**', '**', t('bank.t348'));
    } else if (k === 'i') {
      e.preventDefault();
      wrap('*', '*', t('bank.t349'));
    } else if (k === 'u') {
      e.preventDefault();
      wrap('__', '__', t('bank.t350'));
    }
  }

  function handlePaste(e: React.ClipboardEvent<HTMLTextAreaElement>) {
    if (!onPasteImages) return;
    const files: File[] = [];
    for (const item of Array.from(e.clipboardData?.items || [])) {
      if (item.kind === 'file' && item.type.startsWith('image/')) {
        const file = item.getAsFile();
        if (file) files.push(file);
      }
    }
    if (!files.length) return;
    if (!canAddImage) {
      if (!e.clipboardData?.getData('text/plain')) {
        e.preventDefault();
        toast.info(t('bank.t351'));
      }
      return;
    }
    e.preventDefault();
    onPasteImages(files);
  }

  return (
    <div className="overflow-hidden rounded-md border bg-background">
      <div className="flex flex-wrap items-center gap-0.5 border-b bg-muted/40 px-1.5 py-1">
        {!preview && (
          <>
            <Button type="button" size="icon" variant="ghost" className="size-7" title={t('bank.t352')} aria-label={t('bank.t353')} onClick={() => wrap('**', '**', t('bank.t348'))}>
              <Bold className="size-3.5" />
            </Button>
            <Button type="button" size="icon" variant="ghost" className="size-7" title={t('bank.t354')} aria-label={t('bank.t355')} onClick={() => wrap('*', '*', t('bank.t349'))}>
              <Italic className="size-3.5" />
            </Button>
            <Button type="button" size="icon" variant="ghost" className="size-7" title={t('bank.t356')} aria-label={t('bank.t357')} onClick={() => wrap('__', '__', t('bank.t350'))}>
              <Underline className="size-3.5" />
            </Button>
            <Button type="button" size="icon" variant="ghost" className="size-7" title={t('bank.t358')} aria-label={t('bank.t358')} onClick={() => wrap('==', '==', t('bank.t359'))}>
              <Highlighter className="size-3.5" />
            </Button>
            <Button type="button" size="icon" variant="ghost" className="size-7" title={t('bank.t360')} aria-label={t('bank.t360')} onClick={() => wrap('`', '`', 'code')}>
              <Code className="size-3.5" />
            </Button>
            <Button type="button" size="icon" variant="ghost" className="size-7" title={t('bank.t361')} aria-label={t('bank.t361')} onClick={() => insertLinePrefix('- ')}>
              <List className="size-3.5" />
            </Button>
            <Button
              type="button"
              size="sm"
              variant={showLatexBar ? 'secondary' : 'ghost'}
              className="h-7 gap-1 px-2 text-xs"
              title={t('bank.t362')}
              aria-label={t('bank.t363')}
              onClick={() => setShowLatexBar(v => !v)}
            >
              <Sigma className="size-3.5" />
              LaTeX
            </Button>
            {onPickImages && (
              <Button
                type="button"
                size="sm"
                variant="ghost"
                className="h-7 gap-1 px-2 text-xs"
                disabled={!canAddImage}
                title={t('bank.t364')}
                onClick={onPickImages}
              >
                <ImagePlus className="size-3.5" />{t('bank.t365')}</Button>
            )}
          </>
        )}
        <Button
          type="button"
          size="sm"
          variant={preview ? 'secondary' : 'ghost'}
          className="ms-auto h-7 gap-1 px-2 text-xs"
          onClick={() => setPreview(v => !v)}
        >
          {preview ? <><Pencil className="size-3.5" />{t('bank.t178')}</> : <><Eye className="size-3.5" />{t('bank.t366')}</>}
        </Button>
      </div>
      {!preview && showLatexBar && (
        <div className="flex flex-wrap items-center gap-1 border-b bg-muted/20 px-2 py-1.5">
          {latexSnippets.map(s => (
            <Button
              key={s.label}
              type="button"
              size="sm"
              variant="outline"
              className="h-6 px-2 text-[11px]"
              title={s.title}
              onClick={() => wrap(s.before, s.after, s.fallback)}
            >
              {s.label}
            </Button>
          ))}
        </div>
      )}
      {preview ? (
        <div className="min-h-24 space-y-3 p-3 text-sm leading-6">
          {value.trim() ? (
            <MathText text={value} className="whitespace-pre-wrap" />
          ) : (
            <p className="text-muted-foreground">{t('bank.t367')}</p>
          )}
          {images.length > 0 && (
            <div className="flex flex-wrap gap-2">
              {images.map((src, i) => (
                <img key={i} src={resolveMediaUrl(src)} alt={t('bank.t249', { p1: i + 1 })} className="max-h-36 rounded-md border object-contain" />
              ))}
            </div>
          )}
        </div>
      ) : (
        <>
          <Textarea
            ref={ref}
            rows={rows}
            value={value}
            placeholder={placeholder}
            onChange={e => onChange(e.target.value)}
            onKeyDown={handleKeyDown}
            onPaste={handlePaste}
            className="resize-y rounded-none border-0 shadow-none focus-visible:ring-0"
          />
          {hasLatex && (
            <div className="border-t bg-muted/20 px-3 py-2 text-xs">
              <div className="mb-1 text-[11px] font-medium text-muted-foreground">{t('bank.t368')}</div>
              <MathText text={value} className="whitespace-pre-wrap text-sm leading-6 text-foreground" />
            </div>
          )}
        </>
      )}
    </div>
  );
}
