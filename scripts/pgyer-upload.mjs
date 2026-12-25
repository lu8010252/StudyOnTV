// 通过蒲公英官方 getCOSToken + COS 直传接口上传 APK，避免海外 GitHub Runner 直连 www.pgyer.com 触发 504。
// 用法：node scripts/pgyer-upload.mjs <apk路径> --out <结果json路径> [--notes-file <说明文件>]
import { readFileSync, writeFileSync } from 'node:fs';
import { basename } from 'node:path';

const HOSTS = ['https://api.pgyer.com', 'https://www.pgyer.com'];
const apiKey = (process.env.PGYER_API_KEY || '').trim();
const args = process.argv.slice(2);
const flag = (name) => {
  const i = args.indexOf(name);
  if (i < 0) return '';
  const v = args[i + 1] || '';
  args.splice(i, 2);
  return v;
};

const outPath = flag('--out');
const notesFile = flag('--notes-file');
const apkPath = args[0] || '';
if (!apiKey) throw new Error('缺少环境变量 PGYER_API_KEY');
if (!apkPath) throw new Error('缺少 APK 文件路径参数');
const notes = notesFile ? readFileSync(notesFile, 'utf8').trim() : '';

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function requestJson(path, init) {
  let lastErr = null;
  for (let attempt = 1; attempt <= 3; attempt++) {
    for (const host of HOSTS) {
      try {
        const res = await fetch(`${host}${path}`, { ...init, signal: AbortSignal.timeout(45000) });
        const text = await res.text();
        if (!res.ok) throw new Error(`HTTP ${res.status}: ${text.slice(0, 200)}`);
        return JSON.parse(text);
      } catch (e) {
        lastErr = new Error(`${host}${path} 失败: ${e.message}`);
      }
    }
    if (attempt < 3) await sleep(attempt * 3000);
  }
  throw lastErr;
}

async function getCosToken() {
  const body = new URLSearchParams({ _api_key: apiKey, buildType: 'android', oversea: '1' });
  if (notes) body.set('buildUpdateDescription', notes);
  const res = await requestJson('/apiv2/app/getCOSToken', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: body.toString(),
  });
  if (res.code !== 0 || !res.data?.endpoint || !res.data?.params) {
    throw new Error(`getCOSToken 异常: ${JSON.stringify(res).slice(0, 300)}`);
  }
  return res.data;
}

async function uploadToCos(tokenData) {
  const apkBytes = readFileSync(apkPath);
  let lastErr = null;
  for (let attempt = 1; attempt <= 3; attempt++) {
    try {
      const form = new FormData();
      for (const [k, v] of Object.entries(tokenData.params)) {
        form.append(k, String(v));
      }
      // 腾讯云 COS 要求 file 字段放在表单最后
      form.append('file', new Blob([apkBytes], { type: 'application/vnd.android.package-archive' }), basename(apkPath));
      const res = await fetch(tokenData.endpoint, {
        method: 'POST',
        body: form,
        signal: AbortSignal.timeout(180000),
      });
      if (res.status !== 204 && !res.ok) {
        const text = await res.text().catch(() => '');
        throw new Error(`COS HTTP ${res.status}: ${text.slice(0, 200)}`);
      }
      return;
    } catch (e) {
      lastErr = e;
      if (attempt < 3) await sleep(attempt * 3000);
    }
  }
  throw lastErr;
}

async function waitBuildInfo(buildKey) {
  const qs = new URLSearchParams({ _api_key: apiKey, buildKey }).toString();
  for (let i = 0; i < 24; i++) {
    await sleep(3000);
    const res = await requestJson(`/apiv2/app/buildInfo?${qs}`, { method: 'GET' });
    if (res.code === 0) return res;
    if (res.code !== 1246 && res.code !== 1247) {
      throw new Error(`buildInfo 异常: ${JSON.stringify(res).slice(0, 300)}`);
    }
  }
  throw new Error(`等待蒲公英解析超时: buildKey=${buildKey}`);
}

async function resolveAppKey(infoData, buildKey) {
  const direct = String(infoData?.appKey || '').trim();
  if (direct) return direct;
  const targetId = String(infoData?.buildIdentifier || '').trim();
  const targetShortcut = String(infoData?.buildShortcutUrl || '').trim();
  try {
    for (let page = 1; page <= 3; page++) {
      const body = new URLSearchParams({ _api_key: apiKey, page: String(page) }).toString();
      const res = await requestJson('/apiv2/app/listMy', {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        body,
      });
      const list = Array.isArray(res?.data?.list) ? res.data.list : [];
      if (!list.length) break;
      const hit = list.find(
        (item) =>
          (targetId && item.buildIdentifier === targetId) ||
          (targetShortcut && item.buildShortcutUrl === targetShortcut) ||
          (buildKey && item.buildKey === buildKey),
      );
      if (hit?.appKey) return String(hit.appKey).trim();
    }
  } catch (e) {
    console.warn(`WARN listMy resolveAppKey failed: ${e.message}`);
  }
  return '';
}

const tokenData = await getCosToken();
const buildKey = String(tokenData.key || tokenData.params.key || '').trim();
if (!buildKey) throw new Error('getCOSToken 未返回 buildKey');
console.log(`Uploading ${basename(apkPath)} to Pgyer COS...`);
await uploadToCos(tokenData);
const info = await waitBuildInfo(buildKey);
if (info?.data && !info.data.appKey) {
  const appKey = await resolveAppKey(info.data, buildKey);
  if (appKey) info.data.appKey = appKey;
}
if (outPath) writeFileSync(outPath, JSON.stringify(info, null, 2) + '\n', 'utf8');
console.log(`OK Pgyer ${basename(apkPath)} -> ${info.data?.buildShortcutUrl || buildKey} (v${info.data?.buildVersion || '?'}, appKey=${info.data?.appKey || 'unknown'})`);
