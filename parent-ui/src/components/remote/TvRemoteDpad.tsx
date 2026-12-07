import { t } from '@/i18n';
import { useRef } from 'react';
import { ChevronDown, ChevronLeft, ChevronRight, ChevronUp, Hand } from 'lucide-react';
import { useViewPref } from '@/lib/view-prefs';

type Props = {
  disabled?: boolean;
  onKey: (keyCode: number) => void;
};

/** 成熟电视遥控器圆形方向键 + Apple TV 风格触控手势切换。 */
export default function TvRemoteDpad({ disabled, onKey }: Props) {
  const [touchMode, setTouchMode] = useViewPref<boolean>(
    'tvRemote.touchMode',
    false,
    (v): v is boolean => typeof v === 'boolean',
  );
  const startRef = useRef<{ x: number; y: number } | null>(null);

  const handleTouchStart = (x: number, y: number) => {
    startRef.current = { x, y };
  };

  const handleTouchEnd = (x: number, y: number) => {
    const origin = startRef.current;
    startRef.current = null;
    if (!origin || disabled) return;
    const dx = x - origin.x;
    const dy = y - origin.y;
    const absX = Math.abs(dx);
    const absY = Math.abs(dy);
    if (absX < 24 && absY < 24) {
      onKey(23); // OK
      return;
    }
    if (absX > absY) onKey(dx > 0 ? 22 : 21);
    else onKey(dy > 0 ? 20 : 19);
  };

  return (
    <div className="flex flex-col items-center gap-2.5">
      <div className="inline-flex rounded-full bg-secondary p-0.5 text-xs">
        <button
          type="button"
          onClick={() => setTouchMode(false)}
          className={`rounded-full px-3 py-1 font-medium transition-colors ${
            !touchMode ? 'bg-card text-foreground shadow-xs' : 'text-muted-foreground'
          }`}
        >{t('remote.t059')}</button>
        <button
          type="button"
          onClick={() => setTouchMode(true)}
          className={`rounded-full px-3 py-1 font-medium transition-colors ${
            touchMode ? 'bg-card text-foreground shadow-xs' : 'text-muted-foreground'
          }`}
        >{t('remote.t060')}</button>
      </div>

      {touchMode ? (
        <div
          role="application"
          aria-label={t('remote.t061')}
          onPointerDown={e => {
            if (e.button !== 0 && e.pointerType === 'mouse') return;
            e.currentTarget.setPointerCapture?.(e.pointerId);
            handleTouchStart(e.clientX, e.clientY);
          }}
          onPointerUp={e => {
            handleTouchEnd(e.clientX, e.clientY);
          }}
          onPointerCancel={() => {
            startRef.current = null;
          }}
          className="flex h-48 w-full max-w-[260px] touch-none select-none flex-col items-center justify-center gap-2 rounded-3xl border border-border bg-secondary/70 text-muted-foreground active:bg-secondary"
        >
          <Hand className="size-6 opacity-60" />
          <span className="text-xs">{t('remote.t062')}</span>
        </div>
      ) : (
        <div className="relative flex size-48 touch-manipulation select-none items-center justify-center rounded-full border border-border bg-secondary/75 shadow-inner">
          <button
            type="button"
            disabled={disabled}
            aria-label={t('remote.t063')}
            onClick={() => onKey(19)}
            className="absolute top-2 left-1/2 flex size-12 -translate-x-1/2 touch-manipulation select-none items-center justify-center rounded-full text-foreground transition-colors hover:bg-card/80 active:scale-95 active:bg-card disabled:opacity-40"
          >
            <ChevronUp className="size-6" />
          </button>
          <button
            type="button"
            disabled={disabled}
            aria-label={t('remote.t064')}
            onClick={() => onKey(20)}
            className="absolute bottom-2 left-1/2 flex size-12 -translate-x-1/2 touch-manipulation select-none items-center justify-center rounded-full text-foreground transition-colors hover:bg-card/80 active:scale-95 active:bg-card disabled:opacity-40"
          >
            <ChevronDown className="size-6" />
          </button>
          <button
            type="button"
            disabled={disabled}
            aria-label={t('remote.t065')}
            onClick={() => onKey(21)}
            className="absolute top-1/2 left-2 flex size-12 -translate-y-1/2 touch-manipulation select-none items-center justify-center rounded-full text-foreground transition-colors hover:bg-card/80 active:scale-95 active:bg-card disabled:opacity-40"
          >
            <ChevronLeft className="size-6" />
          </button>
          <button
            type="button"
            disabled={disabled}
            aria-label={t('remote.t066')}
            onClick={() => onKey(22)}
            className="absolute top-1/2 right-2 flex size-12 -translate-y-1/2 touch-manipulation select-none items-center justify-center rounded-full text-foreground transition-colors hover:bg-card/80 active:scale-95 active:bg-card disabled:opacity-40"
          >
            <ChevronRight className="size-6" />
          </button>
          <button
            type="button"
            disabled={disabled}
            aria-label={t('remote.t067')}
            onClick={() => onKey(23)}
            className="flex size-20 touch-manipulation select-none items-center justify-center rounded-full border border-border bg-card text-sm font-semibold text-foreground shadow-sm transition-transform active:scale-95 disabled:opacity-40"
          >
            OK
          </button>
        </div>
      )}
    </div>
  );
}
