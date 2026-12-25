import { t } from '@/i18n';
import { useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { Check, LoaderCircle } from 'lucide-react';
import { toast } from 'sonner';
import { api } from '@/api';
import { getParentShell } from '@/parent-shell';
import { copyText } from '@/lib/clipboard';
import {
  buildWrongAiPrompt,
  buildWrongExportFilename,
  buildWrongMarkdown,
  downloadMarkdownFile,
  type WrongScope,
  type WrongSubjectOverview,
} from '@/lib/wrong-export';
import type { WrongQuestionItem } from './WrongQuestionCard';
import { Button } from '@/components/ui/button';
import { Textarea } from '@/components/ui/textarea';

type Props = {
  sessionId: number;
  items: WrongQuestionItem[];
  selectedIds: string[];
  total: number;
  scope: WrongScope;
  subject: string;
  level: string;
  keyword: string;
  childName?: string;
  disabled?: boolean;
};

/** 错题本顶部「复制给 AI 分析 / 导出文档」操作条：点击直接生效，复制失败时行内展开可选文本框兜底。 */
export default function WrongExtractBar({
  sessionId,
  items,
  selectedIds,
  total,
  scope,
  subject,
  level,
  keyword,
  childName,
  disabled,
}: Props) {
  const client = useQueryClient();
  const [busyMode, setBusyMode] = useState<'copy' | 'export' | null>(null);
  const [copied, setCopied] = useState(false);
  const [fallbackText, setFallbackText] = useState('');
  const inParentApp = !!getParentShell();

  async function resolveExtractData(): Promise<{
    list: WrongQuestionItem[];
    bySubject: WrongSubjectOverview[];
  }> {
    let list: WrongQuestionItem[];
    if (selectedIds.length > 0) {
      const picked = new Set(selectedIds);
      list = items.filter(it => picked.has(it.id));
    } else if (scope === 'current' && total >= 500) {
      const params = new URLSearchParams({ all: '1' });
      if (subject !== '__all__') params.set('subject', subject);
      if (level !== '__all__') params.set('level', level);
      if (keyword) params.set('q', keyword);
      const res = await api(`/api/wrong-questions?${params.toString()}`, 'GET', undefined, 30000);
      list = Array.isArray(res?.items) ? res.items : items;
    } else {
      list = items;
    }

    let analyticsData: any = client.getQueryData(['analytics', sessionId]);
    if (!analyticsData) {
      analyticsData = await api('/api/analytics?days=14').catch(() => null);
    }
    const rawSubj: any[] = Array.isArray(analyticsData?.bySubject) ? analyticsData.bySubject : [];
    const bySubject: WrongSubjectOverview[] = rawSubj.map(s => ({
      subject: String(s.subject || s.name || t('bank.t318')),
      accuracy: Number(s.accuracy) || 0,
      wrong: Number(s.wrong ?? s.wrongCount) || 0,
      answered: Number(s.answered) || 0,
    }));
    return { list, bySubject };
  }

  async function handleCopyAi() {
    if (busyMode || items.length === 0) return;
    setBusyMode('copy');
    setFallbackText('');
    try {
      const { list, bySubject } = await resolveExtractData();
      if (!list.length) {
        toast.message(t('wrong.t038'));
        return;
      }
      const prompt = buildWrongAiPrompt({
        items: list,
        scope,
        childName,
        subject,
        level,
        keyword,
        bySubject,
      });
      const result = await copyText(prompt);
      if (result === 'ok') {
        setCopied(true);
        window.setTimeout(() => setCopied(false), 1800);
        toast.success(t('wrong.t039', { p1: list.length }));
      } else {
        setFallbackText(prompt);
        toast.message(t('wrong.t040'));
      }
    } catch (e: any) {
      toast.error(e?.message || t('wrong.t041'));
    } finally {
      setBusyMode(null);
    }
  }

  async function handleExportMarkdown() {
    if (busyMode || items.length === 0) return;
    setBusyMode('export');
    try {
      const { list, bySubject } = await resolveExtractData();
      if (!list.length) {
        toast.message(t('wrong.t038'));
        return;
      }
      const md = buildWrongMarkdown({
        items: list,
        scope,
        childName,
        subject,
        level,
        keyword,
        bySubject,
      });
      const outcome = await downloadMarkdownFile(md, buildWrongExportFilename({ childName, subject }));
      if (outcome !== 'canceled') toast.success(t('wrong.t042', { p1: list.length }));
    } catch (e: any) {
      toast.error(e?.message || t('wrong.t041'));
    } finally {
      setBusyMode(null);
    }
  }

  const targetCount = selectedIds.length > 0 ? selectedIds.length : items.length;
  const copyLabel =
    selectedIds.length > 0
      ? t('wrong.t043', { p1: targetCount })
      : t('wrong.t044');

  return (
    <>
      <div className="flex flex-wrap items-center gap-1.5">
        <Button
          type="button"
          size="sm"
          variant="ghost"
          className="text-muted-foreground"
          disabled={disabled || !!busyMode || items.length === 0}
          onClick={handleCopyAi}
        >
          {busyMode === 'copy' ? (
            <LoaderCircle className="size-3.5 animate-spin" />
          ) : copied ? (
            <Check className="size-3.5 text-status-success" />
          ) : (
            null
          )}
          {copyLabel}
        </Button>
        {!inParentApp && (
          <Button
            type="button"
            size="sm"
            variant="ghost"
            className="text-muted-foreground"
            disabled={disabled || !!busyMode || items.length === 0}
            onClick={handleExportMarkdown}
          >
            {busyMode === 'export' ? (
              <LoaderCircle className="size-3.5 animate-spin" />
            ) : (
              null
            )}
            {t('wrong.t045')}
          </Button>
        )}
      </div>

      {fallbackText && (
        <div className="mt-2.5 w-full space-y-1.5 rounded-xl border border-border/70 bg-muted/35 p-3">
          <div className="flex items-center justify-between gap-2 text-xs text-muted-foreground">
            <span>{t('wrong.t040')}</span>
            <Button
              type="button"
              size="sm"
              variant="ghost"
              className="h-6 px-2 text-xs"
              onClick={() => setFallbackText('')}
            >
              {t('bank.t094')}
            </Button>
          </div>
          <Textarea
            readOnly
            rows={6}
            value={fallbackText}
            onFocus={e => e.currentTarget.select()}
            className="bg-card font-mono text-xs"
          />
        </div>
      )}
    </>
  );
}

/** 学情页「一键复制全部错题给 AI 分析」快捷按钮：拉取全量历史曾错题并附带各学科正确率概况。 */
export function QuickCopyWrongButton({
  subject,
  scope = 'ever',
  childName,
  bySubject,
}: {
  subject?: string;
  scope?: WrongScope;
  childName?: string;
  bySubject?: WrongSubjectOverview[];
}) {
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState(false);

  async function run() {
    if (busy) return;
    setBusy(true);
    try {
      const params = new URLSearchParams({ scope, all: '1' });
      if (subject && subject !== '__all__') params.set('subject', subject);
      const res = await api(`/api/wrong-questions?${params.toString()}`, 'GET', undefined, 30000);
      const list: WrongQuestionItem[] = Array.isArray(res?.items) ? res.items : [];
      if (!list.length) {
        toast.message(t('wrong.t038'));
        return;
      }
      const prompt = buildWrongAiPrompt({
        items: list,
        scope,
        childName,
        subject: subject || '__all__',
        bySubject,
      });
      const copied = await copyText(prompt);
      if (copied === 'ok') {
        setDone(true);
        window.setTimeout(() => setDone(false), 1800);
        toast.success(t('wrong.t039', { p1: list.length }));
      } else {
        toast.error(t('wrong.t040'));
      }
    } catch (e: any) {
      toast.error(e?.message || t('wrong.t041'));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Button type="button" size="sm" variant="ghost" className="h-7 gap-1 px-2 text-xs text-muted-foreground hover:text-foreground" disabled={busy} onClick={run}>
      {busy ? <LoaderCircle className="size-3 animate-spin" /> : done ? <Check className="size-3 text-status-success" /> : null}
      {t('wrong.t044')}
    </Button>
  );
}
