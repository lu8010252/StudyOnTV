export const DICTATION_MAX_ITEMS = 100;
export const DICTATION_MAX_ITEM_LENGTH = 120;

export type DictationStateName = 'idle' | 'playing' | 'paused' | 'answers';
export type DictationLanguage = 'auto' | 'zh-CN' | 'en-US';

export type DictationStatus = {
  sessionId: number;
  state: DictationStateName;
  currentIndex: number;
  total: number;
  currentItem: string;
  repeatIndex: number;
  repeatCount: number;
  intervalSeconds: number;
  language: DictationLanguage;
  waitingManual: boolean;
  updatedAt: number;
  items: string[];
  lastItems: string[];
  lastRepeatCount: number;
  lastIntervalSeconds: number;
  lastLanguage: DictationLanguage;
};

function shouldSplitSingleLineByComma(text: string): boolean {
  if (/[。！？.!?]$/.test(text)) return false;
  const parts = text
    .split(/[，,]/)
    .map(part => part.trim())
    .filter(Boolean);
  if (parts.length < 2) return false;
  return parts.every(part => part.length <= 24 && !/[。！？.!?]/.test(part));
}

/** 解析词句列表：多行输入保留句内逗号按行拆分；单行词表按顿号/分号/短词逗号拆分。 */
export function parseDictationItems(rawText: string): string[] {
  const lines = rawText
    .replace(/\r\n?/g, '\n')
    .split('\n')
    .map(line => line.trim())
    .filter(Boolean);
  if (lines.length === 0) return [];
  let parts: string[];
  if (lines.length > 1) {
    parts = lines;
  } else {
    const single = lines[0];
    if (/[、；;]/.test(single)) {
      parts = single.split(/[、；;]/);
    } else if (/[，,]/.test(single) && shouldSplitSingleLineByComma(single)) {
      parts = single.split(/[，,]/);
    } else {
      parts = [single];
    }
  }
  return parts
    .map(item => item.trim().slice(0, DICTATION_MAX_ITEM_LENGTH))
    .filter(Boolean)
    .slice(0, DICTATION_MAX_ITEMS);
}

let previewDictation: DictationStatus = {
  sessionId: 0,
  state: 'idle',
  currentIndex: 0,
  total: 0,
  currentItem: '',
  repeatIndex: 0,
  repeatCount: 2,
  intervalSeconds: 8,
  language: 'auto',
  waitingManual: false,
  updatedAt: 0,
  items: [],
  lastItems: ['apple', 'banana', '床前明月光，疑是地上霜。'],
  lastRepeatCount: 2,
  lastIntervalSeconds: 8,
  lastLanguage: 'auto',
};

export function handlePreviewDictation(route: string, method: string, body: any): DictationStatus | null {
  if (route === '/api/runtime-ext/parent/dictation') return structuredClone(previewDictation);
  if (route === '/api/runtime-ext/parent/dictation/start' && method === 'POST') {
    const list: string[] = Array.isArray(body?.items)
      ? body.items.map((x: any) => String(x || '').trim()).filter(Boolean).slice(0, DICTATION_MAX_ITEMS)
      : [];
    if (!list.length) throw new Error('请先输入要听写的词句');
    const rc = Math.min(3, Math.max(1, Number(body?.repeatCount) || 2));
    const iv = Number(body?.intervalSeconds) <= 0 ? 0 : Math.min(60, Math.max(3, Number(body?.intervalSeconds) || 8));
    const lang: DictationLanguage = body?.language === 'zh-CN' || body?.language === 'en-US' ? body.language : 'auto';
    previewDictation = {
      ...previewDictation,
      sessionId: previewDictation.sessionId + 1,
      state: 'playing',
      currentIndex: 0,
      total: list.length,
      currentItem: list[0],
      repeatIndex: 1,
      repeatCount: rc,
      intervalSeconds: iv,
      language: lang,
      waitingManual: iv === 0,
      updatedAt: Date.now(),
      items: list,
      lastItems: list,
      lastRepeatCount: rc,
      lastIntervalSeconds: iv,
      lastLanguage: lang,
    };
    return structuredClone(previewDictation);
  }
  if (route === '/api/runtime-ext/parent/dictation/control' && method === 'POST') {
    const act = body?.action;
    if (act === 'pause' && previewDictation.state === 'playing') previewDictation = { ...previewDictation, state: 'paused' };
    else if (act === 'resume' && previewDictation.state === 'paused') previewDictation = { ...previewDictation, state: 'playing' };
    else if (act === 'prev' && previewDictation.items.length) {
      const i = Math.max(0, previewDictation.currentIndex - 1);
      previewDictation = { ...previewDictation, state: 'playing', currentIndex: i, currentItem: previewDictation.items[i], repeatIndex: 1 };
    } else if (act === 'next' && previewDictation.items.length) {
      if (previewDictation.currentIndex + 1 < previewDictation.items.length) {
        const i = previewDictation.currentIndex + 1;
        previewDictation = { ...previewDictation, state: 'playing', currentIndex: i, currentItem: previewDictation.items[i], repeatIndex: 1 };
      } else {
        previewDictation = { ...previewDictation, state: 'answers', currentItem: '', waitingManual: false };
      }
    } else if (act === 'repeat' && previewDictation.items.length) {
      previewDictation = { ...previewDictation, state: 'playing', repeatIndex: 1 };
    } else if (act === 'finish') {
      previewDictation = { ...previewDictation, state: 'answers', currentItem: '', waitingManual: false };
    } else if (act === 'close') {
      previewDictation = { ...previewDictation, state: 'idle', currentIndex: 0, currentItem: '', repeatIndex: 0, waitingManual: false };
    }
    return structuredClone(previewDictation);
  }
  return null;
}
