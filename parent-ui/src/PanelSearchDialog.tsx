import { useEffect, useRef, useState } from 'react';
import { Search, X } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Dialog, DialogContent, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { InputGroup, InputGroupAddon, InputGroupButton, InputGroupInput } from '@/components/ui/input-group';
import { t } from './i18n';
import { searchHits, type SearchEntry } from './panel-search';

const SHORTCUT = /Mac|iPhone|iPad/.test(navigator.platform) ? '⌘K' : 'Ctrl K';

/** 面板全局搜索：设置分区、其它页面和常用功能都在里面，选中后跳过去并按需滚动到具体设置项。 */
export default function PanelSearchDialog({
  onJump,
  localOnly,
}: {
  onJump: (entry: SearchEntry) => void;
  localOnly: boolean;
}) {
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState('');
  const jumpingRef = useRef(false);
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        setOpen(true);
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, []);
  const hits = searchHits(query, localOnly);
  const jump = (entry: SearchEntry) => {
    jumpingRef.current = true;
    setOpen(false);
    setQuery('');
    onJump(entry);
  };
  return (
    <>
      {/* 手机上也要露出文字：只放一个放大镜，家长不知道这里能找功能 */}
      <Button
        variant="ghost"
        className="h-11 w-full min-w-0 justify-start gap-2.5 bg-card px-4 font-normal text-muted-foreground hover:bg-card md:h-10 md:w-72"
        onClick={() => setOpen(true)}
      >
        <Search className="size-[18px]" />
        <span className="min-w-0 flex-1 truncate text-start text-[15px] md:text-sm">{t('app.t127')}</span>
        <kbd className="hidden font-sans text-xs md:inline">{SHORTCUT}</kbd>
      </Button>
      <Dialog open={open} onOpenChange={setOpen}>
        <DialogContent
          className="top-20 bottom-auto my-0 max-h-[70vh] gap-3 sm:max-w-lg"
          onCloseAutoFocus={e => {
            if (jumpingRef.current) {
              e.preventDefault();
              jumpingRef.current = false;
            }
          }}
        >
          <DialogHeader>
            <DialogTitle>{t('app.t128')}</DialogTitle>
          </DialogHeader>
          <InputGroup className="h-10">
            <InputGroupAddon>
              <Search />
            </InputGroupAddon>
            <InputGroupInput
              aria-label={t('app.t129')}
              placeholder={t('app.t130')}
              value={query}
              autoFocus
              onChange={e => setQuery(e.target.value)}
              onKeyDown={e => {
                if (e.key === 'Enter' && hits[0]) {
                  e.preventDefault();
                  jump(hits[0]);
                } else if (e.key === 'Escape') {
                  setOpen(false);
                }
              }}
            />
            {query && (
              <InputGroupAddon align="inline-end">
                <InputGroupButton size="icon-xs" aria-label={t('common.t016')} onClick={() => setQuery('')}>
                  <X />
                </InputGroupButton>
              </InputGroupAddon>
            )}
          </InputGroup>
          {query.trim() && (
            <div role="listbox" aria-label={t('app.t131')} className="max-h-72 overflow-y-auto rounded-xl border border-border/70">
              {hits.length ? (
                hits.map(entry => (
                  <button
                    key={entry.id}
                    type="button"
                    role="option"
                    aria-selected={false}
                    className="flex w-full items-center gap-2 px-3 py-2.5 text-left text-sm hover:bg-accent"
                    onClick={() => jump(entry)}
                  >
                    <span className="min-w-0 truncate">{entry.title}</span>
                    <span className="ms-auto shrink-0 text-xs text-muted-foreground">{entry.where}</span>
                  </button>
                ))
              ) : (
                <p className="px-3 py-6 text-center text-xs text-muted-foreground">{t('app.t132')}</p>
              )}
            </div>
          )}
        </DialogContent>
      </Dialog>
    </>
  );
}
