// 四端多语言资源静态守卫：校验 key 100% 对齐、占位符一致、无空值、Android XML 转义合法、无漏翻残留
import { existsSync, readFileSync } from 'node:fs';
import { join, resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const parentUiDir = dirname(fileURLToPath(import.meta.url));
const repoRoot = resolve(parentUiDir, '..');

export const LOCALES = [
  'zh-CN', 'zh-TW', 'en', 'vi', 'ja', 'ko',
  'es', 'fr', 'de', 'ru', 'th', 'id',
];

const ANDROID_DIRS = {
  en: 'values',
  'zh-CN': 'values-zh-rCN',
  'zh-TW': 'values-zh-rTW',
  vi: 'values-vi',
  ja: 'values-ja',
  ko: 'values-ko',
  es: 'values-es',
  fr: 'values-fr',
  de: 'values-de',
  ru: 'values-ru',
  th: 'values-th',
  id: 'values-in',
};

// 除简/繁中文与日语汉字外，不应大面积残留中文字符（允许极少数示例词如普通话音色名）
const NON_HAN_LOCALES = new Set(['en', 'vi', 'ko', 'es', 'fr', 'de', 'ru', 'th', 'id']);
const HAN_RE = /[\u4e00-\u9fff]/;
// 中文特有量词/前后缀（如「周」「份」「道」「还有」「的链接。」），其它语种语序中允许置空
const ALLOW_EMPTY_KEYS = new Set([
  'records.t015', 'records.t078', 'timepoints.t011', 'timepoints.t012', 'grading.t028', 'device.t071',
]);

function extractBraces(str) {
  return [...String(str).matchAll(/\{([A-Za-z0-9_]+)\}/g)].map((m) => m[1]).sort();
}

function extractFormatSpecs(str) {
  return [...String(str).matchAll(/%\d+\$[sd]/g)].map((m) => m[0]).sort();
}

function checkJsonSurface(label, dir, failures) {
  const basePath = join(dir, 'zh-CN.json');
  if (!existsSync(basePath)) {
    failures.push(`[i18n:${label}] 缺少源语言文件 zh-CN.json`);
    return 0;
  }
  const base = JSON.parse(readFileSync(basePath, 'utf8'));
  const baseKeys = Object.keys(base);

  for (const lc of LOCALES) {
    const file = join(dir, `${lc}.json`);
    if (!existsSync(file)) {
      failures.push(`[i18n:${label}] 缺少语言文件 ${lc}.json`);
      continue;
    }
    let dict;
    try {
      dict = JSON.parse(readFileSync(file, 'utf8'));
    } catch (err) {
      failures.push(`[i18n:${label}] ${lc}.json JSON 解析失败：${err.message}`);
      continue;
    }
    const keys = Object.keys(dict);
    const keySet = new Set(keys);
    const baseSet = new Set(baseKeys);
    const missing = baseKeys.filter((k) => !keySet.has(k));
    const extra = keys.filter((k) => !baseSet.has(k));
    if (missing.length) failures.push(`[i18n:${label}] ${lc}.json 缺少 ${missing.length} 个 key（如 ${missing.slice(0, 3).join(', ')}）`);
    if (extra.length) failures.push(`[i18n:${label}] ${lc}.json 存在 ${extra.length} 个多余 key（如 ${extra.slice(0, 3).join(', ')}）`);

    let hanLeaks = 0;
    for (const k of baseKeys) {
      if (!(k in dict)) continue;
      const val = dict[k];
      if (typeof val !== 'string' || (!val.trim() && !ALLOW_EMPTY_KEYS.has(k))) {
        failures.push(`[i18n:${label}] ${lc}.json:${k} 为空`);
        continue;
      }
      const expectedPh = extractBraces(base[k]).join(',');
      const actualPh = extractBraces(val).join(',');
      if (expectedPh !== actualPh) {
        failures.push(`[i18n:${label}] ${lc}.json:${k} 占位符不一致（期望 [${expectedPh}]，实际 [${actualPh}]）`);
      }
      if (NON_HAN_LOCALES.has(lc) && HAN_RE.test(val) && val === base[k]) {
        hanLeaks++;
      }
    }
    if (hanLeaks > 0) {
      failures.push(`[i18n:${label}] ${lc}.json 存在 ${hanLeaks} 条未翻译的中文原文`);
    }
  }
  return baseKeys.length;
}

function parseAndroidStrings(xmlText, fileLabel, failures) {
  const map = new Map();
  // 检查未转义的裸 &
  if (/&(?!(?:amp|lt|gt|quot|apos|#\d+|#x[0-9a-fA-F]+);)/.test(xmlText)) {
    failures.push(`[i18n:${fileLabel}] 存在未转义的 '&'，必须写作 '&amp;'`);
  }
  const re = /<string\s+name="([A-Za-z0-9_]+)"[^>]*>([\s\S]*?)<\/string>/g;
  for (const m of xmlText.matchAll(re)) {
    const [, name, body] = m;
    if (map.has(name)) failures.push(`[i18n:${fileLabel}] 重复的 string name="${name}"`);
    // AAPT2 要求非引号包裹的字符串里的单引号必须转义为 \'
    const trimmed = body.trim();
    const quoted = trimmed.startsWith('"') && trimmed.endsWith('"');
    if (!quoted && /(^|[^\\])'/.test(body)) {
      failures.push(`[i18n:${fileLabel}] name="${name}" 存在未转义单引号（请改为 \\'）`);
    }
    map.set(name, body);
  }
  return map;
}

function checkAndroidSurface(label, resDir, failures) {
  const baseFile = join(resDir, 'values', 'strings.xml');
  if (!existsSync(baseFile)) {
    failures.push(`[i18n:${label}] 缺少默认 values/strings.xml`);
    return 0;
  }
  const baseMap = parseAndroidStrings(readFileSync(baseFile, 'utf8'), `${label}/values/strings.xml`, failures);
  const baseKeys = [...baseMap.keys()];

  for (const lc of LOCALES) {
    const dirName = ANDROID_DIRS[lc];
    const file = join(resDir, dirName, 'strings.xml');
    if (!existsSync(file)) {
      failures.push(`[i18n:${label}] 缺少 ${dirName}/strings.xml`);
      continue;
    }
    const curMap = parseAndroidStrings(readFileSync(file, 'utf8'), `${label}/${dirName}/strings.xml`, failures);
    const missing = baseKeys.filter((k) => !curMap.has(k));
    const extra = [...curMap.keys()].filter((k) => !baseMap.has(k));
    if (missing.length) failures.push(`[i18n:${label}] ${dirName}/strings.xml 缺少 ${missing.length} 项（如 ${missing.slice(0, 3).join(', ')}）`);
    if (extra.length) failures.push(`[i18n:${label}] ${dirName}/strings.xml 多余 ${extra.length} 项（如 ${extra.slice(0, 3).join(', ')}）`);

    for (const k of baseKeys) {
      if (!curMap.has(k)) continue;
      const val = curMap.get(k);
      if (!val.trim()) failures.push(`[i18n:${label}] ${dirName}/strings.xml:${k} 为空`);
      const exp = extractFormatSpecs(baseMap.get(k)).join(',');
      const act = extractFormatSpecs(val).join(',');
      if (exp !== act) {
        failures.push(`[i18n:${label}] ${dirName}/strings.xml:${k} 格式化占位符不一致（期望 [${exp}]，实际 [${act}]）`);
      }
    }
  }
  return baseKeys.length;
}

export function runI18nGuard(failures) {
  const counts = {
    parentUi: checkJsonSurface('parent-ui', join(parentUiDir, 'src/i18n/locales'), failures),
    appWeb: checkJsonSurface('app/web', join(repoRoot, 'app/web/assets/i18n'), failures),
    appNative: checkAndroidSurface(':app', join(repoRoot, 'app/native/app/src/main/res'), failures),
    parentNative: checkAndroidSurface(':parent', join(repoRoot, 'app/native/parent/src/main/res'), failures),
  };
  return counts;
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const failures = [];
  const counts = runI18nGuard(failures);
  if (failures.length) {
    console.error('i18n-guard 检查未通过：');
    for (const f of failures) console.error('  ✗', f);
    process.exit(1);
  }
  console.log(`PASS i18n-guard (${LOCALES.length} locales: parent-ui ${counts.parentUi}, app/web ${counts.appWeb}, :app ${counts.appNative}, :parent ${counts.parentNative})`);
}
