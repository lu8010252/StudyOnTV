import { Fragment, createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import zhCN from './locales/zh-CN.json';
import en from './locales/en.json';
import {
  LANGUAGE_OPTIONS,
  SYSTEM_LANGUAGE,
  formatMessage,
  normalizeLanguageSetting,
  resolveLocaleCode,
  type LanguageSetting,
  type LocaleCode,
} from './locale-meta';

export type MessageKey = keyof typeof zhCN;
export type MessageParams = Record<string, string | number | null | undefined>;
type Dictionary = Record<string, string>;

const STORAGE_KEY = 'sotv_ui_language';
const cache: Partial<Record<LocaleCode, Dictionary>> = {
  'zh-CN': zhCN,
  en,
};

async function loadLocalePack(code: LocaleCode): Promise<Dictionary> {
  if (cache[code]) return cache[code]!;
  let mod: { default: Dictionary };
  switch (code) {
    case 'zh-TW': mod = await import('./locales/zh-TW.json'); break;
    case 'vi': mod = await import('./locales/vi.json'); break;
    case 'ja': mod = await import('./locales/ja.json'); break;
    case 'ko': mod = await import('./locales/ko.json'); break;
    case 'es': mod = await import('./locales/es.json'); break;
    case 'fr': mod = await import('./locales/fr.json'); break;
    case 'de': mod = await import('./locales/de.json'); break;
    case 'ru': mod = await import('./locales/ru.json'); break;
    case 'th': mod = await import('./locales/th.json'); break;
    case 'id': mod = await import('./locales/id.json'); break;
    case 'zh-CN': return zhCN;
    case 'en':
    default: return en;
  }
  cache[code] = mod.default;
  return mod.default;
}

function readStoredSetting(): LanguageSetting {
  try {
    return normalizeLanguageSetting(window.localStorage.getItem(STORAGE_KEY));
  } catch {
    return SYSTEM_LANGUAGE;
  }
}

function persistSetting(value: LanguageSetting) {
  try {
    if (value === SYSTEM_LANGUAGE) window.localStorage.removeItem(STORAGE_KEY);
    else window.localStorage.setItem(STORAGE_KEY, value);
  } catch {
    // 忽略无痕模式或受限环境下的存储异常
  }
}

let activeCode: LocaleCode = resolveLocaleCode(readStoredSetting());
const listeners = new Set<() => void>();

function notifyListeners() {
  for (const fn of listeners) fn();
}

export function setActiveLocale(code: LocaleCode) {
  activeCode = code;
  if (typeof document !== 'undefined') document.documentElement.lang = code;
  if (!cache[code]) {
    void loadLocalePack(code).then(() => notifyListeners()).catch(() => {});
  }
  notifyListeners();
}

export function getActiveLocale(): LocaleCode {
  return activeCode;
}

export function t(key: MessageKey | string, params?: MessageParams): string {
  const dict = cache[activeCode];
  const raw =
    dict && Object.prototype.hasOwnProperty.call(dict, key)
      ? dict[key]
      : (en[key as MessageKey] ?? zhCN[key as MessageKey] ?? key);
  return formatMessage(raw, params);
}

interface I18nContextValue {
  setting: LanguageSetting;
  locale: LocaleCode;
  setLanguage: (next: LanguageSetting) => void;
  syncFromDevice: (deviceLang?: string | null) => void;
  t: (key: MessageKey | string, params?: MessageParams) => string;
}

const I18nContext = createContext<I18nContextValue>({
  setting: SYSTEM_LANGUAGE,
  locale: activeCode,
  setLanguage: () => {},
  syncFromDevice: () => {},
  t,
});

export function I18nProvider({ children }: { children: ReactNode }) {
  const [setting, setSettingState] = useState<LanguageSetting>(() => readStoredSetting());
  const [tick, setTick] = useState(0);
  const locale = resolveLocaleCode(setting);

  useEffect(() => {
    const onTick = () => setTick((n) => n + 1);
    listeners.add(onTick);
    return () => { listeners.delete(onTick); };
  }, []);

  useEffect(() => {
    setActiveLocale(locale);
  }, [locale]);

  const setLanguage = useCallback((next: LanguageSetting) => {
    const clean = normalizeLanguageSetting(next);
    persistSetting(clean);
    setSettingState(clean);
  }, []);

  const syncFromDevice = useCallback((deviceLang?: string | null) => {
    if (!deviceLang) return;
    const clean = normalizeLanguageSetting(deviceLang);
    persistSetting(clean);
    setSettingState((prev) => (prev === clean ? prev : clean));
  }, []);

  const value = useMemo<I18nContextValue>(
    () => ({ setting, locale, setLanguage, syncFromDevice, t }),
    [setting, locale, tick, setLanguage, syncFromDevice],
  );

  return (
    <I18nContext.Provider value={value}>
      <Fragment key={`${locale}:${tick}`}>{children}</Fragment>
    </I18nContext.Provider>
  );
}

export function useI18n() {
  return useContext(I18nContext);
}

export function useT() {
  return useContext(I18nContext).t;
}

export { LANGUAGE_OPTIONS, SYSTEM_LANGUAGE, normalizeLanguageSetting, resolveLocaleCode };
export type { LanguageSetting, LocaleCode };
