export type ExportFileResult = 'shared' | 'saved' | 'downloaded' | 'canceled';

export interface ExportFileOptions {
  filename: string;
  mimeType: string;
  blob: Blob;
  share?: boolean;
}

type BridgeInvoke = (action: string, payloadJson: string) => string;

interface NativeExportResponse {
  ok?: boolean;
  handled?: boolean;
  id?: string;
  mode?: string;
}

const SINGLE_SHOT_MAX_BYTES = 240 * 1024;
const CHUNK_RAW_BYTES = 180 * 1024;
const BLOB_REVOKE_DELAY_MS = 60_000;

export function bytesToBase64(bytes: Uint8Array): string {
  if (bytes.length === 0) return '';
  const parts: string[] = [];
  const sliceSize = 0x8000;
  for (let i = 0; i < bytes.length; i += sliceSize) {
    const slice = bytes.subarray(i, Math.min(i + sliceSize, bytes.length));
    let chunk = '';
    for (let j = 0; j < slice.length; j++) {
      chunk += String.fromCharCode(slice[j]);
    }
    parts.push(chunk);
  }
  return btoa(parts.join(''));
}

export function dataUrlToBlob(dataUrl: string): Blob | null {
  const match = /^data:([^;,]+)?(;base64)?,(.*)$/s.exec(dataUrl);
  if (!match) return null;
  const mime = match[1] || 'application/octet-stream';
  const isBase64 = Boolean(match[2]);
  const payload = match[3] || '';
  if (!isBase64) {
    return new Blob([decodeURIComponent(payload)], { type: mime });
  }
  const binary = atob(payload);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return new Blob([bytes], { type: mime });
}

function resolveNativeBridges(): BridgeInvoke[] {
  if (typeof window === 'undefined') return [];
  const win = window as unknown as {
    StudyOnTVParent?: { runtimeCall?: BridgeInvoke };
    SOTVNative?: { exportCall?: BridgeInvoke };
  };
  const bridges: BridgeInvoke[] = [];
  if (typeof win.StudyOnTVParent?.runtimeCall === 'function') {
    const parentBridge = win.StudyOnTVParent;
    bridges.push((action, payload) => parentBridge.runtimeCall!(action, payload));
  }
  if (typeof win.SOTVNative?.exportCall === 'function') {
    const deviceBridge = win.SOTVNative;
    bridges.push((action, payload) => deviceBridge.exportCall!(action, payload));
  }
  return bridges;
}

function parseBridgeResponse(raw: string): NativeExportResponse | null {
  if (!raw) return null;
  try {
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === 'object' ? (parsed as NativeExportResponse) : null;
  } catch {
    return null;
  }
}

export function exportViaBridge(
  invoke: BridgeInvoke,
  filename: string,
  mimeType: string,
  bytes: Uint8Array,
  share: boolean,
): 'shared' | 'saved' | null {
  try {
    if (bytes.length <= SINGLE_SHOT_MAX_BYTES) {
      const res = parseBridgeResponse(
        invoke('exportFile', JSON.stringify({ filename, mimeType, base64: bytesToBase64(bytes), share })),
      );
      if (res?.ok && res.handled) {
        return res.mode === 'shared' ? 'shared' : 'saved';
      }
      return null;
    }

    const start = parseBridgeResponse(
      invoke('exportFileStart', JSON.stringify({ filename, mimeType })),
    );
    const id = start?.ok && start.handled && typeof start.id === 'string' ? start.id : '';
    if (!id) return null;

    for (let offset = 0; offset < bytes.length; offset += CHUNK_RAW_BYTES) {
      const slice = bytes.subarray(offset, Math.min(offset + CHUNK_RAW_BYTES, bytes.length));
      const chunk = parseBridgeResponse(
        invoke('exportFileChunk', JSON.stringify({ id, base64: bytesToBase64(slice) })),
      );
      if (!chunk?.ok || !chunk.handled) {
        try { invoke('exportFileCancel', JSON.stringify({ id })); } catch { /* ignore */ }
        return null;
      }
    }

    const finish = parseBridgeResponse(
      invoke('exportFileFinish', JSON.stringify({ id, share })),
    );
    if (finish?.ok && finish.handled) {
      return finish.mode === 'shared' ? 'shared' : 'saved';
    }
    return null;
  } catch {
    return null;
  }
}

function isMobileBrowser(): boolean {
  if (typeof navigator === 'undefined') return false;
  const ua = navigator.userAgent || '';
  if (/Android|iPhone|iPad|iPod|Mobile|HarmonyOS/i.test(ua)) return true;
  if (typeof window !== 'undefined' && typeof window.matchMedia === 'function') {
    return window.matchMedia('(pointer: coarse)').matches && window.innerWidth <= 1024;
  }
  return false;
}

async function tryWebShare(filename: string, mimeType: string, blob: Blob): Promise<'shared' | 'canceled' | null> {
  if (!isMobileBrowser() || typeof navigator === 'undefined' || typeof File === 'undefined') return null;
  if (typeof navigator.share !== 'function' || typeof navigator.canShare !== 'function') return null;
  const file = new File([blob], filename, { type: mimeType || blob.type || 'application/octet-stream' });
  try {
    if (!navigator.canShare({ files: [file] })) return null;
    await navigator.share({ files: [file], title: filename });
    return 'shared';
  } catch (err: any) {
    if (err?.name === 'AbortError') return 'canceled';
    return null;
  }
}

function triggerBrowserDownload(filename: string, blob: Blob): void {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  a.rel = 'noopener';
  a.style.display = 'none';
  document.body.appendChild(a);
  a.click();
  a.remove();
  // 留足 60 秒再回收 blob URL，避免手机浏览器弹出下载确认框时 URL 提前失效
  setTimeout(() => URL.revokeObjectURL(url), BLOB_REVOKE_DELAY_MS);
}

/**
 * 统一文件导出入口：
 * 1. 家长端 App / 手机受控端内置 WebView：通过原生桥落盘至下载目录并拉起系统分享；
 * 2. 移动端安全上下文浏览器：优先调用 Web Share 分享文件，失败则回退下载；
 * 3. 桌面及局域网 HTTP 浏览器：标准 Blob 下载。
 */
export async function exportFile(opts: ExportFileOptions): Promise<ExportFileResult> {
  const share = opts.share !== false;
  const mimeType = opts.mimeType || opts.blob.type || 'application/octet-stream';
  const bridges = resolveNativeBridges();
  if (bridges.length > 0) {
    const bytes = new Uint8Array(await opts.blob.arrayBuffer());
    for (const invoke of bridges) {
      const nativeResult = exportViaBridge(invoke, opts.filename, mimeType, bytes, share);
      if (nativeResult) return nativeResult;
    }
  }
  if (share) {
    const shared = await tryWebShare(opts.filename, mimeType, opts.blob);
    if (shared) return shared;
  }
  triggerBrowserDownload(opts.filename, opts.blob);
  return 'downloaded';
}
