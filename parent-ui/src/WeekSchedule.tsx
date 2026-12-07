import { t } from '@/i18n';
import { useEffect, useRef, useState } from 'react';
import { CalendarDays, Columns3, Paintbrush, RefreshCw, Rows3 } from 'lucide-react';
import { toast } from 'sonner';
import { Button } from '@/components/ui/button';
import {
  Field,
  FieldContent,
  FieldDescription,
  FieldLabel,
  FieldLegend,
  FieldSet,
  FieldTitle,
} from '@/components/ui/field';
import { Switch } from '@/components/ui/switch';
import { Toolbar, ToolbarGroup } from '@/components/ui/toolbar';
import { api } from './api';
import { useIsMobile } from './hooks/use-mobile';

const getDays = () => [t('schedule.t001'), t('schedule.t002'), t('schedule.t003'), t('schedule.t004'), t('schedule.t005'), t('schedule.t006'), t('schedule.t007')];
const getShortDays = () => [t('timepoints.t001'), t('timepoints.t002'), t('timepoints.t003'), t('timepoints.t004'), t('timepoints.t005'), t('timepoints.t006'), t('timepoints.t007')];
const EMPTY = '0'.repeat(48);

function range(start: string, end: string) {
  const chars = Array(48).fill('0');
  const min = (v: string) => {
    const [h, m] = v.split(':').map(Number);
    return h * 60 + m;
  };
  const a = min(start);
  const b = min(end);
  for (let i = 0; i < 48; i++) {
    const t = i * 30;
    if ((a < b && t >= a && t < b) || (a > b && (t >= a || t < b))) chars[i] = '1';
  }
  return chars.join('');
}

function build(weekday: string | null, weekend: string | null) {
  return Array.from({ length: 7 }, (_, i) => (i < 5 ? weekday : weekend) || EMPTY);
}

const getTemplates = (): [string, () => string[]][] => [
  [t('schedule.t008'), () => build(range('18:30', '20:30'), range('09:00', '20:00'))],
  [t('schedule.t009'), () => build(range('18:30', '20:30'), range('18:30', '20:30'))],
  [t('schedule.t010'), () => build(null, range('09:00', '20:00'))],
  [t('schedule.t011'), () => Array(7).fill('1'.repeat(48))],
  [t('common.t019'), () => Array(7).fill(EMPTY)],
];

function slotTime(slot: number) {
  return `${String(Math.floor(slot / 2)).padStart(2, '0')}:${slot % 2 ? '30' : '00'}`;
}

export default function WeekSchedule({
  value,
  onChange,
  holidayMode,
  onHolidayMode,
  scheduleMode = 'allow',
}: {
  value: string[];
  onChange: (v: string[]) => void;
  holidayMode: string;
  onHolidayMode: (v: string) => void;
  scheduleMode?: string;
}) {
  const isControlMode = scheduleMode === 'control';
  const isMobile = useIsMobile();
  const isCoarsePointer =
    typeof window !== 'undefined' &&
    typeof window.matchMedia === 'function' &&
    window.matchMedia('(pointer: coarse)').matches;
  const [layoutOverride, setLayoutOverride] = useState<'vertical' | 'horizontal' | null>(null);
  const isVertical = layoutOverride ? layoutOverride === 'vertical' : isMobile || isCoarsePointer;
  const [dragPaint, setDragPaint] = useState(false);

  const paint = useRef<string | null>(null);
  const verticalScrollRef = useRef<HTMLDivElement>(null);
  const [info, setInfo] = useState<any>(null);
  const [busy, setBusy] = useState(false);

  const DAYS = getDays();
  const SHORT_DAYS = getShortDays();
  const TEMPLATES = getTemplates();
  const slots = value && value.length === 7 ? value : Array(7).fill(EMPTY);
  const hours = slots.reduce((sum, day) => sum + day.split('').filter(c => c === '1').length, 0) * 0.5;

  useEffect(() => {
    api('/api/holidays').then(setInfo).catch(() => {});
  }, []);

  useEffect(() => {
    const up = () => {
      paint.current = null;
    };
    window.addEventListener('pointerup', up);
    window.addEventListener('pointercancel', up);
    return () => {
      window.removeEventListener('pointerup', up);
      window.removeEventListener('pointercancel', up);
    };
  }, []);

  // 进入竖排视图时默认滚动到 07:00（第 14 格）附近，避免一打开全是凌晨时段
  useEffect(() => {
    if (!isVertical) return;
    const container = verticalScrollRef.current;
    if (!container) return;
    const target = container.querySelector('[data-slot-row="14"]') as HTMLElement | null;
    if (target) {
      container.scrollTop = Math.max(0, target.offsetTop - 36);
    }
  }, [isVertical]);

  function set(day: number, slot: number, on: boolean) {
    const next = slots.slice();
    const chars = next[day].split('');
    chars[slot] = on ? '1' : '0';
    next[day] = chars.join('');
    onChange(next);
  }

  function down(day: number, slot: number) {
    const on = slots[day][slot] !== '1';
    paint.current = on ? '1' : '0';
    set(day, slot, on);
  }

  function move(e: React.PointerEvent) {
    if (!paint.current) return;
    const el = document.elementFromPoint(e.clientX, e.clientY)?.closest('[data-day]') as HTMLElement | null;
    if (!el) return;
    const day = Number(el.dataset.day);
    const slot = Number(el.dataset.slot);
    if (slots[day]?.[slot] !== paint.current) {
      set(day, slot, paint.current === '1');
    }
  }

  function wholeDay(day: number) {
    const has = slots[day].includes('1');
    const next = slots.slice();
    next[day] = has ? EMPTY : range('18:30', '20:00');
    onChange(next);
  }

  async function sync() {
    setBusy(true);
    try {
      const result = await api('/api/holidays/sync?year=' + new Date().getFullYear(), 'POST', {}, 20000);
      setInfo(result);
      toast.success(t('schedule.t012', { p1: result.count }));
    } catch (e: any) {
      toast.error(e.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <FieldSet className="mt-0 min-w-0 gap-3 border-t border-border/60 pt-5">
      <FieldLegend variant="label" className="mb-0">
        {isControlMode ? t('schedule.t013') : t('schedule.t014')}
      </FieldLegend>

      <Toolbar aria-label={t('schedule.t015')} className="min-w-0 flex-wrap justify-between gap-2">
        <ToolbarGroup className="min-w-0 flex-wrap">
          {TEMPLATES.map(([label, make]) => (
            <Button key={label} type="button" size="sm" variant="outline" onClick={() => onChange(make())}>
              {label}
            </Button>
          ))}
        </ToolbarGroup>
        <ToolbarGroup aria-label={t('schedule.t016')} className="ms-auto shrink-0">
          <Button
            type="button"
            size="sm"
            variant={isVertical ? 'secondary' : 'outline'}
            aria-pressed={isVertical}
            onClick={() => setLayoutOverride('vertical')}
          >
            <Columns3 className="size-3.5" />{t('schedule.t017')}</Button>
          <Button
            type="button"
            size="sm"
            variant={!isVertical ? 'secondary' : 'outline'}
            aria-pressed={!isVertical}
            onClick={() => setLayoutOverride('horizontal')}
          >
            <Rows3 className="size-3.5" />{t('schedule.t018')}</Button>
        </ToolbarGroup>
      </Toolbar>

      <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 text-xs text-muted-foreground">
        <div className="flex flex-wrap items-center gap-x-4 gap-y-1">
          <span className="flex items-center gap-1.5">
            <span className="size-2.5 rounded-sm" style={{ background: 'var(--primary)' }} />
            {isControlMode ? t('schedule.t019') : t('schedule.t020')}
          </span>
          <span className="flex items-center gap-1.5">
            <span className="size-2.5 rounded-sm" style={{ background: 'var(--secondary)' }} />
            {isControlMode ? t('schedule.t021') : t('schedule.t022')}
          </span>
        </div>
        {isVertical && (
          <label className="flex cursor-pointer items-center gap-2 text-xs text-foreground">
            <Paintbrush className="size-3.5 text-muted-foreground" />
            <span>{t('schedule.t023')}</span>
            <Switch
              aria-label={t('schedule.t024')}
              className="w-8! shrink-0"
              checked={dragPaint}
              onCheckedChange={checked => {
                paint.current = null;
                setDragPaint(checked);
              }}
            />
          </label>
        )}
      </div>

      {isVertical ? (
        <div ref={verticalScrollRef} className="week-v-wrap">
          <div className="week-v-header">
            <span className="week-v-corner">{t('schedule.t025')}</span>
            {DAYS.map((name, day) => (
              <button
                key={name}
                type="button"
                className="week-v-day-btn"
                onClick={() => wholeDay(day)}
                title={t('schedule.t026', { p1: name })}
                aria-label={t('schedule.t026', { p1: name })}
              >
                {SHORT_DAYS[day]}
              </button>
            ))}
          </div>
          <div
            className={'week-v-body' + (dragPaint ? ' drag-paint' : '')}
            onPointerMove={dragPaint ? move : undefined}
            onPointerLeave={dragPaint ? () => { paint.current = null; } : undefined}
          >
            {Array.from({ length: 48 }, (_, slot) => {
              const time = slotTime(slot);
              const isHour = slot % 2 === 0;
              return (
                <div
                  key={slot}
                  data-slot-row={slot}
                  className={'week-v-row' + (isHour ? ' is-hour' : '')}
                >
                  <span className={'week-v-time' + (isHour ? ' is-hour' : '')}>{time}</span>
                  {DAYS.map((name, day) => {
                    const on = slots[day][slot] === '1';
                    return (
                      <button
                        key={day}
                        type="button"
                        aria-label={`${name} ${time}`}
                        aria-pressed={on}
                        data-day={day}
                        data-slot={slot}
                        title={`${name} ${time}`}
                        className={'week-v-cell' + (on ? ' on' : '')}
                        onPointerDown={dragPaint ? () => down(day, slot) : undefined}
                        onClick={!dragPaint ? () => set(day, slot, !on) : undefined}
                      />
                    );
                  })}
                </div>
              );
            })}
          </div>
        </div>
      ) : (
        <div className="week-wrap min-w-0">
          <div className="week-scale">
            {[0, 6, 12, 18, 24].map(h => (
              <span key={h}>{String(h).padStart(2, '0')}:00</span>
            ))}
          </div>
          <div
            onPointerMove={move}
            onPointerLeave={() => {
              paint.current = null;
            }}
          >
            {DAYS.map((name, day) => (
              <div className="week-row" key={name}>
                <Button
                  type="button"
                  variant="ghost"
                  size="sm"
                  className="h-6 w-10 shrink-0 justify-start px-0 text-xs font-normal text-muted-foreground hover:bg-transparent hover:text-foreground"
                  onClick={() => wholeDay(day)}
                  title={t('schedule.t026', { p1: name })}
                >
                  {name}
                </Button>
                <div className="week-cells">
                  {Array.from({ length: 48 }, (_, slot) => {
                    const time = slotTime(slot);
                    const on = slots[day][slot] === '1';
                    return (
                      <Button
                        key={slot}
                        type="button"
                        variant="ghost"
                        size="sm"
                        tabIndex={-1}
                        aria-label={`${name} ${time}`}
                        aria-pressed={on}
                        data-day={day}
                        data-slot={slot}
                        onPointerDown={() => down(day, slot)}
                        className={'week-cell p-0' + (on ? ' on' : '')}
                        title={`${name} ${time}`}
                      />
                    );
                  })}
                </div>
              </div>
            ))}
          </div>
        </div>
      )}

      <FieldDescription className="text-xs">
        {isVertical
          ? dragPaint
            ? t('schedule.t027', { p1: hours })
            : t('schedule.t028', { p1: hours })
          : t('schedule.t029', { p1: hours })}
      </FieldDescription>

      <Field orientation="responsive" className="border-t border-border/60 pt-4">
        <FieldContent>
          <FieldTitle className="items-center">
            <CalendarDays className="size-4 text-muted-foreground" />{t('schedule.t030')}</FieldTitle>
          <FieldDescription className="text-xs">
            {info?.count
              ? t('schedule.t031', { p1: info.year, p2: info.count, p3: info.source ? ' · ' + info.source : '' })
              : t('schedule.t032')}
          </FieldDescription>
        </FieldContent>
        <div className="flex flex-wrap items-center gap-3">
          <Field orientation="horizontal" className="w-auto gap-2">
            <FieldLabel htmlFor="holiday-sunday" className="font-normal">{t('schedule.t033')}</FieldLabel>
            <Switch
              id="holiday-sunday"
              checked={holidayMode !== 'normal'}
              onCheckedChange={v => onHolidayMode(v ? 'sunday' : 'normal')}
            />
          </Field>
          <Button
            type="button"
            size="sm"
            variant="outline"
            onClick={sync}
            disabled={busy}
            title={t('schedule.t034')}
          >
            <RefreshCw className={busy ? 'animate-spin' : ''} />
            {busy ? t('automation.t036') : t('schedule.t035')}
          </Button>
        </div>
      </Field>
    </FieldSet>
  );
}
