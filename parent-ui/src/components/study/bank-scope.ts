import type { QueryClient } from '@tanstack/react-query';
import { toast } from 'sonner';
import { api } from '@/api';
import { t } from '@/i18n';

export type BankStat = {
  total: number;
  enabled: number;
  wrong: number;
};

export type StudyBankMeta = {
  banks: string[];
  subjects: string[];
  levels: string[];
  paused: number;
  wrong: number;
  total: number;
  enabled?: number;
  bankStats?: Record<string, BankStat>;
  activeScopeCount?: number;
};

/** 从当前孩子的 quizBanks 中过滤出仍然存在于题库表的项；空数组表示全部题库生效（与后端 effectiveBanks 一致）。 */
export function effectiveSelectedBanks(quizBanks: string[], allBanks: string[]): string[] {
  return quizBanks.filter(bank => allBanks.includes(bank));
}

export function resolveActiveChildName(stateData: any, activeChild?: string): string {
  const children = Array.isArray(stateData?.children) ? stateData.children : [];
  const targetId = typeof activeChild === 'string' ? activeChild : stateData?.activeChild;
  const matched = children.find((c: any) =>
    typeof targetId === 'string' ? c.id === targetId : Boolean(c.active),
  );
  return typeof matched?.name === 'string' ? matched.name : '';
}

/**
 * 切换单个题库开关后的下一份 quizBanks（返回 null 表示试图关掉最后一个启用题库，应阻止）：
 * - 禁止关闭最后一个启用题库（防止空数组意外放开全部题库）；
 * - 多孩模式下始终保存显式题库列表，防止新导入题库串入其他孩子。
 */
export function nextQuizBanksAfterToggle({
  bank,
  checked,
  quizBanks,
  allBanks,
  multiChild,
}: {
  bank: string;
  checked: boolean;
  quizBanks: string[];
  allBanks: string[];
  multiChild: boolean;
}): string[] | null {
  const active = effectiveSelectedBanks(quizBanks, allBanks);
  const current = active.length === 0 ? [...allBanks] : [...active];
  const next = checked
    ? Array.from(new Set([...current, bank]))
    : current.filter(item => item !== bank);
  if (next.length === 0) return null;
  if (multiChild) return next;
  const isAll = allBanks.length > 0 && allBanks.every(item => next.includes(item));
  return isAll ? [] : next;
}

/** 年级 / 学科快速筛选 chip 切换逻辑：点击「全部」清空；从「全部」点某一项时单选该项。 */
export function toggleQuickFilterChip(
  selected: string[],
  value: string,
  allValues: string[],
): string[] {
  if (!value) return [];
  if (selected.length === 0) return [value];
  if (selected.includes(value)) {
    return selected.filter(item => item !== value);
  }
  const next = [...selected, value];
  const isAll = allValues.length > 0 && allValues.every(item => next.includes(item));
  return isAll ? [] : next;
}

/**
 * 导入 / AI 出题 / 官方题库拉取完成后，自动把新题库加入当前孩子的 quizBanks：
 * - 当前孩子已有限定题库列表，且新库不在其中 -> 追加新库；
 * - 处于多孩模式且当前孩子尚未显式限定列表 -> 将已有库与新库显式写入，避免串库。
 */
export async function autoIncludeBanksForChild(
  client: QueryClient,
  sessionId: number,
  addedBanks: string[] | undefined,
  prevAllBanks?: string[],
): Promise<{ added: boolean; childName: string }> {
  const normalized = Array.from(
    new Set((addedBanks || []).map(b => String(b || '').trim() || '默认题库')),
  );
  if (!normalized.length) return { added: false, childName: '' };

  const stateData = client.getQueryData<any>(['state', sessionId]) ?? (await api('/api/state'));
  const children = Array.isArray(stateData?.children) ? stateData.children : [];
  const multiChild = children.length >= 2;
  const childName = resolveActiveChildName(stateData);
  const existing: string[] = Array.isArray(stateData?.config?.quizBanks)
    ? stateData.config.quizBanks
    : [];

  let nextBanks: string[] | null = null;
  if (existing.length > 0) {
    const missing = normalized.filter(bank => !existing.includes(bank));
    if (missing.length > 0) {
      nextBanks = Array.from(new Set([...existing, ...missing]));
    }
  } else if (multiChild) {
    const base = Array.isArray(prevAllBanks) ? prevAllBanks : [];
    nextBanks = Array.from(new Set([...base, ...normalized]));
  }

  if (!nextBanks) return { added: false, childName };

  const res = await api('/api/config', 'PUT', { quizBanks: nextBanks });
  client.setQueryData(['state', sessionId], (old: any) =>
    old ? { ...old, config: res.config } : old,
  );
  void client.invalidateQueries({ queryKey: ['state', sessionId] });
  void client.invalidateQueries({ queryKey: ['bank-meta'] });
  return { added: true, childName };
}

export async function handleBanksAddedWithToast(
  client: QueryClient,
  sessionId: number,
  message: string,
  addedBanks: string[] | undefined,
  prevAllBanks?: string[],
): Promise<void> {
  try {
    const result = await autoIncludeBanksForChild(client, sessionId, addedBanks, prevAllBanks);
    if (result.added) {
      const scopeHint = result.childName
        ? t('v4.studyAddedForChild', { p1: result.childName })
        : t('bank.addedToQuizScope');
      toast.success(message ? `${message} · ${scopeHint}` : scopeHint);
      return;
    }
  } catch (e: any) {
    if (message) toast.success(message);
    toast.error(e?.message || t('common.t008'));
    return;
  }
  if (message) toast.success(message);
}
