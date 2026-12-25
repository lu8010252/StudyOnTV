// 生成或更新 update.json：GitHub API 不可用时，客户端通过 raw.githubusercontent / jsDelivr / 镜像读取它。
// 用法：
//   电视/手机主包：node scripts/make-update-manifest.mjs [APK 目录，默认 release-artifacts] [--notes "说明"] [--force]
//   独立家长端主包：node scripts/make-update-manifest.mjs [APK 目录，默认 release-artifacts] --parent-only [--tag parent-vX.Y.Z] [--notes "说明"]
import { createHash } from 'node:crypto';
import { existsSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const args = process.argv.slice(2);
const flag = (name) => {
  const i = args.indexOf(name);
  if (i < 0) return undefined;
  const v = args[i + 1];
  args.splice(i, 2);
  return v;
};
const takeSwitch = (name) => {
  const i = args.indexOf(name);
  if (i < 0) return false;
  args.splice(i, 1);
  return true;
};

const force = takeSwitch('--force');
const parentOnly = takeSwitch('--parent-only');
const notes = flag('--notes') ?? '';
const tagFlag = flag('--tag') ?? '';
const dir = resolve(root, args[0] || 'release-artifacts');
const manifestPath = join(root, 'update.json');
const existing = existsSync(manifestPath) ? JSON.parse(readFileSync(manifestPath, 'utf8')) : {};
const cleanNotes = notes.split(/\r?\n/).filter((line) => !/\[force\]/i.test(line)).join('\n').trim();

const buildAsset = (name, releaseTag) => {
  if (!name) return undefined;
  const fullPath = join(dir, name);
  return {
    name,
    url: `https://github.com/chadyi/StudyOnTV/releases/download/${releaseTag}/${name}`,
    sha256: createHash('sha256').update(readFileSync(fullPath)).digest('hex'),
    size: statSync(fullPath).size,
  };
};

if (parentOnly) {
  const props = readFileSync(join(root, 'app/native/parent-version.properties'), 'utf8');
  const version = props.match(/^parentVersion\s*=\s*(.+)$/m)?.[1]?.trim();
  const versionCode = Number(props.match(/^parentVersionCode\s*=\s*(\d+)$/m)?.[1]);
  if (!version || !Number.isFinite(versionCode)) {
    throw new Error('parent-version.properties 缺少 parentVersion 或 parentVersionCode');
  }
  const releaseTag = tagFlag || `parent-v${version}`;
  const files = readdirSync(dir).filter((f) => f.endsWith(`-v${version}.apk`) && f.includes('-Parent-'));
  const apkName = files[0];
  if (!apkName) throw new Error(`${dir} 里没有 *-Parent-v${version}.apk`);
  const prevParent = existing?.assets?.parent || {};
  const nextParent = {
    ...buildAsset(apkName, releaseTag),
    version,
    versionCode,
    notes: cleanNotes,
    publishedAt: new Date().toISOString(),
  };
  if (prevParent.pgyerUrl) nextParent.pgyerUrl = prevParent.pgyerUrl;
  if (prevParent.pgyerKey) nextParent.pgyerKey = prevParent.pgyerKey;
  const manifest = {
    ...existing,
    assets: {
      ...(existing.assets || {}),
      parent: nextParent,
    },
  };
  writeFileSync(manifestPath, JSON.stringify(manifest, null, 2) + '\n');
  console.log(`update.json parent → ${releaseTag} (${apkName})`);
} else {
  const gradle = readFileSync(join(root, 'app/native/app/build.gradle.kts'), 'utf8');
  const version = gradle.match(/versionName\s*=\s*"([^"]+)"/)?.[1];
  const versionCode = Number(gradle.match(/versionCode\s*=\s*(\d+)/)?.[1]);
  if (!version) throw new Error('build.gradle.kts 里找不到 versionName');
  const releaseTag = tagFlag || `v${version}`;
  const files = readdirSync(dir).filter((f) => f.endsWith(`-v${version}.apk`) && !f.includes('-EU-'));
  const pick = (marker) => files.find((f) => f.includes(marker));
  const tvAsset = buildAsset(pick('-TV-'), releaseTag);
  const mobileAsset = buildAsset(pick('-Mobile-'), releaseTag);
  const parentAsset = buildAsset(pick('-Parent-'), releaseTag) || existing?.assets?.parent;
  const assets = {};
  if (tvAsset) assets.tv = tvAsset;
  if (mobileAsset) assets.mobile = mobileAsset;
  if (parentAsset) assets.parent = parentAsset;
  if (!assets.tv && !assets.mobile) {
    throw new Error(`${dir} 里没有 *-TV-v${version}.apk / *-Mobile-v${version}.apk`);
  }
  const isForce = force || /\[force\]/i.test(notes);
  const manifest = {
    version,
    versionCode,
    force: isForce,
    notes: cleanNotes,
    publishedAt: new Date().toISOString(),
    assets,
  };
  writeFileSync(manifestPath, JSON.stringify(manifest, null, 2) + '\n');
  console.log(
    `update.json → ${releaseTag}`,
    Object.entries(assets).filter(([, a]) => a).map(([k, a]) => `${k}: ${a.name}`).join(', '),
  );
}
