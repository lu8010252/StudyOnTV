export const SYSTEM_LANGUAGE = 'system' as const;

export const SUPPORTED_LOCALES = [
  'zh-CN',
  'zh-TW',
  'en',
  'vi',
  'ja',
  'ko',
  'es',
  'fr',
  'de',
  'ru',
  'th',
  'id',
] as const;

export type LocaleCode = (typeof SUPPORTED_LOCALES)[number];
export type LanguageSetting = typeof SYSTEM_LANGUAGE | LocaleCode;

export interface LanguageOption {
  code: LocaleCode;
  nativeLabel: string;
}

export const LANGUAGE_OPTIONS: LanguageOption[] = [
  { code: 'zh-CN', nativeLabel: '简体中文' },
  { code: 'zh-TW', nativeLabel: '繁體中文' },
  { code: 'en', nativeLabel: 'English' },
  { code: 'vi', nativeLabel: 'Tiếng Việt' },
  { code: 'ja', nativeLabel: '日本語' },
  { code: 'ko', nativeLabel: '한국어' },
  { code: 'es', nativeLabel: 'Español' },
  { code: 'fr', nativeLabel: 'Français' },
  { code: 'de', nativeLabel: 'Deutsch' },
  { code: 'ru', nativeLabel: 'Русский' },
  { code: 'th', nativeLabel: 'ไทย' },
  { code: 'id', nativeLabel: 'Bahasa Indonesia' },
];

export function matchSupportedLocale(tag?: string | null): LocaleCode | null {
  if (!tag) return null;
  const clean = tag.trim().replace(/_/g, '-');
  if (!clean) return null;
  const exact = SUPPORTED_LOCALES.find((item) => item.toLowerCase() === clean.toLowerCase());
  if (exact) return exact;
  const parts = clean.toLowerCase().split('-');
  const base = parts[0] || '';
  if (base === 'zh') {
    return parts.some((p) => p === 'tw' || p === 'hk' || p === 'mo' || p === 'hant')
      ? 'zh-TW'
      : 'zh-CN';
  }
  if (base === 'in' || base === 'id') return 'id';
  return SUPPORTED_LOCALES.find((item) => item === base) ?? null;
}

export function normalizeLanguageSetting(raw?: string | null): LanguageSetting {
  if (!raw) return SYSTEM_LANGUAGE;
  const trimmed = raw.trim();
  if (!trimmed || trimmed.toLowerCase() === SYSTEM_LANGUAGE) return SYSTEM_LANGUAGE;
  return matchSupportedLocale(trimmed) ?? SYSTEM_LANGUAGE;
}

export function detectBrowserLocale(candidates?: readonly string[]): LocaleCode {
  const list: string[] = [];
  if (candidates) {
    list.push(...candidates);
  } else if (typeof navigator !== 'undefined') {
    if (Array.isArray(navigator.languages)) list.push(...navigator.languages);
    if (navigator.language) list.push(navigator.language);
  }
  for (const tag of list) {
    const matched = matchSupportedLocale(tag);
    if (matched) return matched;
  }
  return 'en';
}

export function resolveLocaleCode(
  setting: LanguageSetting | string | null | undefined,
  browserLanguages?: readonly string[],
): LocaleCode {
  const normalized = normalizeLanguageSetting(setting);
  if (normalized !== SYSTEM_LANGUAGE) return normalized;
  return detectBrowserLocale(browserLanguages);
}

export function formatMessage(
  template: string,
  params?: Record<string, string | number | null | undefined>,
): string {
  if (!params) return template;
  return template.replace(/\{([A-Za-z0-9_]+)\}/g, (all, key) => {
    const value = params[key];
    return value === undefined || value === null ? all : String(value);
  });
}
