import { defineConfig, type Plugin } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';
import { fileURLToPath, URL } from 'node:url';

function oklchToSrgb(L: number, C: number, H: number, alpha?: string): string {
  const rad = (H * Math.PI) / 180;
  const a = C * Math.cos(rad);
  const b = C * Math.sin(rad);
  const l = (L + 0.3963377774 * a + 0.2158037573 * b) ** 3;
  const m = (L - 0.1055613458 * a - 0.0638541728 * b) ** 3;
  const s = (L - 0.0894841775 * a - 1.291485548 * b) ** 3;
  const toByte = (lin: number) => {
    const c = Math.min(1, Math.max(0, lin));
    const v = c <= 0.0031308 ? 12.92 * c : 1.055 * c ** (1 / 2.4) - 0.055;
    return Math.round(v * 255);
  };
  const r = toByte(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s);
  const g = toByte(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s);
  const bl = toByte(-0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s);
  if (alpha !== undefined) return `rgba(${r},${g},${bl},${alpha})`;
  return '#' + [r, g, bl].map((n) => n.toString(16).padStart(2, '0')).join('');
}

function parseCssColor(raw: string): { r: number; g: number; b: number; a: number } | null {
  const s = raw.trim();
  if (s.startsWith('#')) {
    const h = s.slice(1);
    if (h.length === 3) {
      return { r: parseInt(h[0] + h[0], 16), g: parseInt(h[1] + h[1], 16), b: parseInt(h[2] + h[2], 16), a: 1 };
    }
    if (h.length === 6) {
      return { r: parseInt(h.slice(0, 2), 16), g: parseInt(h.slice(2, 4), 16), b: parseInt(h.slice(4, 6), 16), a: 1 };
    }
    if (h.length === 8) {
      return {
        r: parseInt(h.slice(0, 2), 16),
        g: parseInt(h.slice(2, 4), 16),
        b: parseInt(h.slice(4, 6), 16),
        a: Number((parseInt(h.slice(6, 8), 16) / 255).toFixed(4)),
      };
    }
    return null;
  }
  const rgba = s.match(/^rgba?\(\s*([\d.]+)\s*,\s*([\d.]+)\s*,\s*([\d.]+)(?:\s*,\s*([\d.]+))?\s*\)$/i);
  if (rgba) {
    return {
      r: Math.round(Number(rgba[1])),
      g: Math.round(Number(rgba[2])),
      b: Math.round(Number(rgba[3])),
      a: rgba[4] !== undefined ? Number(rgba[4]) : 1,
    };
  }
  return null;
}

function replaceColorMixToRgba(css: string): string {
  const mixRe =
    /color-mix\(\s*in\s+(?:oklab|oklch|srgb)\s*,\s*(var\(--([a-zA-Z0-9_-]+)\)|#[0-9a-fA-F]{3,8}|currentcolor)\s*([\d.]+)%\s*,\s*transparent\s*\)/gi;
  return css.replace(mixRe, (full, colorExpr: string, varName: string | undefined, pctRaw: string) => {
    const ratio = Number((Number(pctRaw) / 100).toFixed(4));
    if (varName) return `rgba(var(--${varName}-rgb),calc(var(--${varName}-a,1)*${ratio}))`;
    if (colorExpr.toLowerCase() === 'currentcolor') {
      return `rgba(var(--muted-foreground-rgb),${ratio})`;
    }
    const parsed = parseCssColor(colorExpr);
    if (!parsed) return full;
    return `rgba(${parsed.r},${parsed.g},${parsed.b},${Number((parsed.a * ratio).toFixed(4))})`;
  });
}

function appendColorMixFallbacks(css: string): string {
  const marker = '@supports (color:color-mix(in lab,red,red)){';
  let out = '';
  let cursor = 0;
  while (cursor < css.length) {
    const idx = css.indexOf(marker, cursor);
    if (idx === -1) {
      out += css.slice(cursor);
      break;
    }
    out += css.slice(cursor, idx);
    const bodyStart = idx + marker.length;
    let depth = 1;
    let pos = bodyStart;
    while (pos < css.length && depth > 0) {
      if (css[pos] === '{') depth++;
      else if (css[pos] === '}') depth--;
      pos++;
    }
    const block = css.slice(idx, pos);
    const inner = css.slice(bodyStart, pos - 1);
    const fallbackInner = replaceColorMixToRgba(inner);
    out += block;
    if (fallbackInner !== inner) {
      out += `@supports not (color:color-mix(in lab,red,red)){${fallbackInner}}`;
    }
    cursor = pos;
  }
  return out;
}

/** 兼容华为/老旧 Android WebView（Chromium 95–110）：降级 oklch()、color-mix()、translate: 与 svh/dvh */
function compatLegacyWebViewCss(): Plugin {
  const oklchRe = /oklch\(\s*([\d.]+)(%?)\s+([\d.]+)\s+([\d.]+)(?:deg)?(?:\s*\/\s*([\d.]+%?))?\s*\)/g;
  const colorVarRe = /(--[a-zA-Z0-9_-]+)\s*:\s*(#[0-9a-fA-F]{3,8}|rgba?\([^)]+\))(?=[;}])/g;
  const translateRuleRe = /([^{}@]+)\{([^{}]*translate\s*:\s*var\(--tw-translate-x\)\s*var\(--tw-translate-y\)[^{}]*)\}/g;
  const viewportUnitRe = /((?:min-|max-)?height\s*:\s*)([^;}]*(?:svh|dvh)[^;}]*)/g;
  return {
    name: 'compat-legacy-webview-css',
    enforce: 'post',
    generateBundle(_options, bundle) {
      for (const asset of Object.values(bundle)) {
        if (asset.type !== 'asset' || !asset.fileName.endsWith('.css') || typeof asset.source !== 'string') {
          continue;
        }
        let css = asset.source.replace(oklchRe, (_m, lRaw, pct, cRaw, hRaw, aRaw) => {
          const L = pct === '%' ? Number(lRaw) / 100 : Number(lRaw);
          const C = Number(cRaw);
          const H = Number(hRaw);
          let alpha: string | undefined;
          if (aRaw) alpha = aRaw.endsWith('%') ? String(Number(aRaw.slice(0, -1)) / 100) : aRaw;
          return oklchToSrgb(L, C, H, alpha);
        });
        css = css.replace(colorVarRe, (full, name: string, val: string) => {
          const parsed = parseCssColor(val);
          if (!parsed) return full;
          return `${full};${name}-rgb:${parsed.r},${parsed.g},${parsed.b};${name}-a:${parsed.a}`;
        });
        css = appendColorMixFallbacks(css);
        css = css.replace(viewportUnitRe, (_m, prop: string, val: string) => {
          const fallback = val.replace(/(?:svh|dvh)/g, 'vh');
          return `${prop}${fallback};${prop}${val}`;
        });
        const translateFallbacks: string[] = [];
        css.replace(translateRuleRe, (_m, selector: string) => {
          translateFallbacks.push(`${selector.trim()}{transform:translate(var(--tw-translate-x,0),var(--tw-translate-y,0))}`);
          return _m;
        });
        if (translateFallbacks.length) {
          css += `@supports not (translate:0){${translateFallbacks.join('')}}`;
        }
        asset.source = css;
      }
    },
  };
}

export default defineConfig({
  base: './',
  plugins: [react(), tailwindcss(), compatLegacyWebViewCss()],
  resolve: { alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) } },
  build: {
    outDir: '../admin',
    emptyOutDir: true,
    sourcemap: false,
    // 兼容 Android 8/9/10 老旧系统 WebView（Chromium 69–79 不支持可选链 ?. 和空值合并 ??）
    target: 'chrome64',
    cssTarget: 'chrome95',
  },
  server: { proxy: { '/api': 'http://127.0.0.1:8099' } },
});
