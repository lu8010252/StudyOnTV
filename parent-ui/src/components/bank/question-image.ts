import { t } from '@/i18n';

const MAX_DATA_URL_LENGTH = 450000;

export function isSvgFile(file: File): boolean {
  return file.type === 'image/svg+xml' || /\.svg$/i.test(file.name || '');
}

/** 净化客户端上传的 SVG：剥离脚本、事件属性、外嵌容器与危险协议，再转为 Base64 Data URL */
export function sanitizeSvgToDataUrl(raw: string): string {
  let cleaned = String(raw || '').replace(/^\uFEFF/, '').trim();
  if (!/<svg[\s>]/i.test(cleaned) || !/<\/svg>/i.test(cleaned)) {
    throw new Error(t('bank.invalidSvg'));
  }
  cleaned = cleaned
    .replace(/<!DOCTYPE[^>]*>/gi, '')
    .replace(/<script\b[\s\S]*?<\/script\s*>/gi, '')
    .replace(/<script\b[^>]*\/?>/gi, '')
    .replace(/<foreignObject\b[\s\S]*?<\/foreignObject\s*>/gi, '')
    .replace(/<foreignObject\b[^>]*\/?>/gi, '')
    .replace(/<(iframe|object|embed)\b[\s\S]*?<\/\1\s*>/gi, '')
    .replace(/<(iframe|object|embed)\b[^>]*\/?>/gi, '')
    .replace(/\son[a-z]+\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)/gi, '')
    .replace(/\s(?:xlink:)?href\s*=\s*(?:"\s*(?:javascript|vbscript|data:text\/html)[^"]*"|'\s*(?:javascript|vbscript|data:text\/html)[^']*'|(?:javascript|vbscript|data:text\/html)[^\s>]*)/gi, '');
  if (!/<svg[\s>]/i.test(cleaned)) {
    throw new Error(t('bank.invalidSvg'));
  }
  const bytes = new TextEncoder().encode(cleaned);
  let bin = '';
  for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
  const dataUrl = `data:image/svg+xml;base64,${btoa(bin)}`;
  if (dataUrl.length > MAX_DATA_URL_LENGTH) {
    throw new Error(t('bank.t150'));
  }
  return dataUrl;
}

/** 客户端压缩配图：SVG 净化直出，位图限制最大边长并转为 WebP / JPEG Data URL，确保不超过后端 500KB 限制 */
export async function compressImageFile(file: File): Promise<string> {
  if (isSvgFile(file)) {
    return sanitizeSvgToDataUrl(await file.text());
  }
  const isHeic =
    /heic|heif/i.test(file.type || '') || /\.(heic|heif)$/i.test(file.name || '');
  if (!file.type.startsWith('image/') && !isHeic) {
    throw new Error(t('bank.t146'));
  }
  const url = URL.createObjectURL(file);
  try {
    const img = await new Promise<HTMLImageElement>((resolve, reject) => {
      const el = new Image();
      el.onload = () => resolve(el);
      el.onerror = () =>
        reject(
          new Error(
            isHeic
              ? t('bank.t147')
              : t('bank.t148'),
          ),
        );
      el.src = url;
    });
    const encode = (maxEdge: number, quality: number, mime: string) => {
      const ratio = Math.min(1, maxEdge / Math.max(img.naturalWidth || 1, img.naturalHeight || 1));
      const w = Math.max(1, Math.round((img.naturalWidth || 1) * ratio));
      const h = Math.max(1, Math.round((img.naturalHeight || 1) * ratio));
      const canvas = document.createElement('canvas');
      try {
        canvas.width = w;
        canvas.height = h;
        const ctx = canvas.getContext('2d');
        if (!ctx) throw new Error(t('bank.t149'));
        if (mime === 'image/jpeg') {
          ctx.fillStyle = '#ffffff';
          ctx.fillRect(0, 0, w, h);
        }
        ctx.drawImage(img, 0, 0, w, h);
        const dataUrl = canvas.toDataURL(mime, quality);
        return dataUrl.startsWith('data:' + mime) ? dataUrl : '';
      } finally {
        canvas.width = 0;
        canvas.height = 0;
      }
    };
    const attempts: [number, number, string][] = [
      [1200, 0.84, 'image/webp'],
      [1200, 0.82, 'image/jpeg'],
      [960, 0.72, 'image/jpeg'],
      [720, 0.62, 'image/jpeg'],
    ];
    for (const [edge, quality, mime] of attempts) {
      const dataUrl = encode(edge, quality, mime);
      if (dataUrl && dataUrl.length <= MAX_DATA_URL_LENGTH) return dataUrl;
    }
    throw new Error(t('bank.t150'));
  } finally {
    URL.revokeObjectURL(url);
  }
}

export function formatImageHint(src: string): string {
  if (src.startsWith('/api/media/')) return t('bank.t151');
  if (src.startsWith('data:image/svg+xml')) {
    const kb = Math.max(1, Math.round((src.length * 3) / 4 / 1024));
    return `SVG · ${kb} KB`;
  }
  if (src.startsWith('data:image/')) {
    const kb = Math.max(1, Math.round((src.length * 3) / 4 / 1024));
    return `${kb} KB`;
  }
  return t('bank.t152');
}
