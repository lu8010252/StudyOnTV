import type { WrongQuestionItem } from '@/components/wrong-book/WrongQuestionCard';
import { exportFile, type ExportFileResult } from './file-export.ts';

export type WrongScope = 'current' | 'ever';

export interface WrongSubjectOverview {
  subject: string;
  accuracy: number;
  wrong: number;
  answered: number;
}

export interface WrongExportOptions {
  items: WrongQuestionItem[];
  scope: WrongScope;
  childName?: string;
  subject?: string;
  level?: string;
  keyword?: string;
  bySubject?: WrongSubjectOverview[];
  now?: Date;
}

const TYPE_NAMES: Record<string, string> = {
  single: '单选题',
  multiple: '多选题',
  boolean: '判断题',
  text: '填空题',
  subjective: '主观题',
};

/** 把题干/选项/解析里的富文本标签转成干净纯文本，保留 $...$ 数学公式并标注配图。 */
export function cleanWrongText(raw?: string | null): string {
  if (!raw) return '';
  return String(raw)
    .replace(/<img\b[^>]*>/gi, '[含配图]')
    .replace(/<br\s*\/?>/gi, '\n')
    .replace(/<\/(p|div|li|h[1-6]|tr)>/gi, '\n')
    .replace(/<[^>]+>/g, '')
    .replace(/&nbsp;/gi, ' ')
    .replace(/&lt;/gi, '<')
    .replace(/&gt;/gi, '>')
    .replace(/&quot;/gi, '"')
    .replace(/&#39;/gi, "'")
    .replace(/&amp;/gi, '&')
    .replace(/\r\n?/g, '\n')
    .replace(/[ \t]+\n/g, '\n')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
}

function formatDate(d: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function formatDateTag(d: Date): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}${pad(d.getMonth() + 1)}${pad(d.getDate())}`;
}

function scopeLabel(scope: WrongScope): string {
  return scope === 'ever' ? '历史全部曾错题' : '当前未掌握错题';
}

function subjectFilterLabel(subject?: string): string {
  if (!subject || subject === '__all__') return '';
  return subject === '__uncategorized__' ? '未分类' : subject;
}

function formatQuestionBlock(item: WrongQuestionItem, index: number): string {
  const typeLabel = TYPE_NAMES[item.type] || item.type || '题目';
  const tags = [item.subject || '未分类', item.level || '', typeLabel].filter(Boolean).join(' · ');
  const isRecovered = item.lastCorrect === true || item.lastCorrect === 1;
  const statusText = isRecovered ? '最近已答对' : '尚未掌握';
  const wrongTimes = Math.max(1, Number(item.wrongCount) || 0);
  const answered = Math.max(wrongTimes, Number(item.answered) || 0);

  const lines: string[] = [];
  lines.push(`### ${index + 1}. [${tags}] 错 ${wrongTimes} 次 / 共答 ${answered} 次 · ${statusText}`);
  lines.push(`**题目**：${cleanWrongText(item.q) || '（无题干）'}`);

  if (Array.isArray(item.options) && item.options.length > 0 && item.type !== 'text' && item.type !== 'subjective') {
    const cleanedOpts = item.options.map((opt, idx) => {
      const label = String.fromCharCode(65 + idx);
      const text = cleanWrongText(opt);
      return `- ${label}. ${text || '[图片选项]'}`;
    });
    lines.push('**选项**：');
    lines.push(...cleanedOpts);
  }

  const wrongAns = cleanWrongText(item.lastWrongAnswer);
  if (wrongAns) lines.push(`**孩子最近错答**：${wrongAns}`);

  const ans = cleanWrongText(item.answer);
  if (ans) lines.push(`**正确答案**：${ans}`);

  const exp = cleanWrongText(item.explain);
  if (exp) lines.push(`**解析**：${exp}`);

  return lines.join('\n');
}

function buildOverviewLines(opts: WrongExportOptions): string[] {
  const now = opts.now ?? new Date();
  const lines: string[] = [];
  const metaParts: string[] = [];
  if (opts.childName?.trim()) metaParts.push(`孩子：${opts.childName.trim()}`);
  metaParts.push(`范围：${scopeLabel(opts.scope)}`);
  metaParts.push(`共 ${opts.items.length} 道错题`);
  metaParts.push(`导出时间：${formatDate(now)}`);
  lines.push(`- ${metaParts.join(' ｜ ')}`);

  const filters: string[] = [];
  const subj = subjectFilterLabel(opts.subject);
  if (subj) filters.push(`学科=${subj}`);
  if (opts.level && opts.level !== '__all__') filters.push(`年级=${opts.level}`);
  if (opts.keyword?.trim()) filters.push(`关键词=${opts.keyword.trim()}`);
  if (filters.length) lines.push(`- 筛选条件：${filters.join('，')}`);

  const subjStats = (opts.bySubject || []).filter(s => s && Number(s.answered) > 0);
  if (subjStats.length > 0) {
    const summary = subjStats
      .map(s => `${s.subject} 正确率 ${Math.round(Number(s.accuracy) || 0)}%（待巩固 ${Number(s.wrong) || 0} 题 / 累计答 ${Number(s.answered) || 0} 次）`)
      .join('；');
    lines.push(`- 各学科概况：${summary}`);
  }
  return lines;
}

/** 生成可直接粘贴给 DeepSeek / 豆包 / ChatGPT 等大模型的错题诊断提示词与全部错题明细。 */
export function buildWrongAiPrompt(opts: WrongExportOptions): string {
  const sections: string[] = [
    '下面是我家孩子在「题了个题」里的错题明细，请帮我做一份清晰、具体的错因分析报告：',
    '1. 按学科和知识点归类，找出最薄弱的 3–5 个核心知识点，并标出对应题号；',
    '2. 分析高频失分原因（如概念混淆、审题漏条件、计算/拼写粗心、解题方法不熟等），如有「孩子最近错答」请结合与正确答案的偏差指出错在哪里；',
    '3. 对反复出错的题，给出通俗易懂的讲解思路或记忆口诀，方便家长口头辅导；',
    '4. 给出未来 1 周、每天 5–10 分钟可落地的针对性巩固建议。',
    '',
    '## 基本信息',
    ...buildOverviewLines(opts),
    '',
    '## 错题明细',
    ...opts.items.map((item, idx) => formatQuestionBlock(item, idx)),
  ];
  return sections.join('\n');
}

/** 生成适合家长本地阅读、打印或直接作为文件上传给 AI 的 Markdown 错题集。 */
export function buildWrongMarkdown(opts: WrongExportOptions): string {
  const subj = subjectFilterLabel(opts.subject);
  const titleParts = ['错题分析清单', opts.childName?.trim() || '', subj].filter(Boolean);
  const sections: string[] = [
    `# ${titleParts.join(' · ')}`,
    '',
    ...buildOverviewLines(opts),
    '',
    '> 提示：可直接把本文件发送给 DeepSeek、豆包或 ChatGPT，让 AI 按知识点聚类分析错因并生成一周巩固计划。',
    '',
    '## 错题明细',
    '',
    opts.items.map((item, idx) => formatQuestionBlock(item, idx)).join('\n\n'),
    '',
  ];
  return sections.join('\n');
}

export function buildWrongExportFilename(opts: Pick<WrongExportOptions, 'childName' | 'subject' | 'now'>): string {
  const now = opts.now ?? new Date();
  const safe = (v?: string) => String(v || '').trim().replace(/[\\/:*?"<>|\s]+/g, '-').replace(/^-+|-+$/g, '');
  const parts = ['wrong-questions', safe(opts.childName), safe(subjectFilterLabel(opts.subject)), formatDateTag(now)].filter(Boolean);
  return `${parts.join('-')}.md`;
}

export async function downloadMarkdownFile(content: string, filename: string): Promise<ExportFileResult> {
  const blob = new Blob(['\uFEFF' + content], { type: 'text/markdown;charset=utf-8' });
  return exportFile({ filename, mimeType: 'text/markdown;charset=utf-8', blob });
}
