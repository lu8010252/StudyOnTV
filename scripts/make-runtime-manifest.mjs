// 生成热更内核清单 runtime.json：供设备通过 GitHub Raw / jsDelivr / 镜像拉取，与蒲公英双源互备。
// 用法：node scripts/make-runtime-manifest.mjs [APK 目录，默认 release-artifacts] [--tag runtime-v1.0.0] [--notes "说明"]
import { createHash } from 'node:crypto';
import { existsSync, readFileSync, statSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const args = process.argv.slice(2);
const flag = (name) => {
  const i = args.indexOf(name);
  if (i < 0) return '';
  const v = args[i + 1] || '';
  args.splice(i, 2);
  return v;
};

const dir = resolve(root, args[0] || 'release-artifacts');
const notes = flag('--notes');
const explicitUrl = flag('--url');
const propsText = readFileSync(join(root, 'app/native/runtime-version.properties'), 'utf8');
const prop = (k) => propsText.match(new RegExp(`^${k}\\s*=\\s*(.+)$`, 'm'))?.[1]?.trim() || '';
const runtimeVersion = prop('runtimeVersion');
const runtimeCode = Number(prop('runtimeCode'));
const hostApi = Number(prop('hostApi') || '1');
if (!runtimeVersion || !runtimeCode) throw new Error('runtime-version.properties 缺少 runtimeVersion 或 runtimeCode');

const tag = flag('--tag') || `runtime-v${runtimeVersion}`;
const apkName = `StudyOnTV-Runtime-v${runtimeVersion}.apk`;
const apkPath = join(dir, apkName);
if (!existsSync(apkPath)) throw new Error(`找不到热更安装包：${apkPath}`);

const sha256 = createHash('sha256').update(readFileSync(apkPath)).digest('hex');
const cleanNotes = notes
  .replace(/\[hostApi\s*=\s*\d+(?:\s*-\s*\d+)?]/gi, '')
  .replace(/\[runtimeCode\s*=\s*\d+]/gi, '')
  .trim();

const manifest = {
  runtimeVersion,
  runtimeCode,
  minHostApi: hostApi,
  maxHostApi: hostApi,
  notes: cleanNotes,
  publishedAt: new Date().toISOString(),
  apk: {
    name: apkName,
    url: explicitUrl || `https://raw.githubusercontent.com/chadyi/StudyOnTV/runtime-dist/${apkName}`,
    sha256,
    size: statSync(apkPath).size,
  },
};

writeFileSync(join(root, 'runtime.json'), JSON.stringify(manifest, null, 2) + '\n', 'utf8');
console.log(`runtime.json -> v${runtimeVersion} (#${runtimeCode}, hostApi=${hostApi}, sha256=${sha256.slice(0, 12)})`);
