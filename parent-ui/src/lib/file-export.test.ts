import assert from 'node:assert/strict';
import test from 'node:test';
import { bytesToBase64, dataUrlToBlob, exportViaBridge } from './file-export.ts';

test('bytesToBase64 与 dataUrlToBlob 支持大字节数组无栈溢出还原', async () => {
  const raw = new Uint8Array(90_000);
  for (let i = 0; i < raw.length; i++) raw[i] = (i * 31 + 7) & 0xff;
  const b64 = bytesToBase64(raw);
  const blob = dataUrlToBlob(`data:application/zip;base64,${b64}`);
  assert.ok(blob);
  assert.equal(blob.type, 'application/zip');
  const decoded = new Uint8Array(await blob.arrayBuffer());
  assert.deepEqual(decoded, raw);
});

test('exportViaBridge 拒绝旧版未声明 handled 的远端响应，避免假成功吞掉下载', () => {
  const bytes = new Uint8Array([1, 2, 3, 4]);
  const legacyRemote = exportViaBridge(
    () => JSON.stringify({ ok: true, remote: true }),
    'studyontv-logs.zip',
    'application/zip',
    bytes,
    true,
  );
  assert.equal(legacyRemote, null);

  const emptyBridge = exportViaBridge(() => '', 'studyontv-logs.zip', 'application/zip', bytes, true);
  assert.equal(emptyBridge, null);
});

test('exportViaBridge 超过 240KB 自动分片传输并可完整重组', () => {
  const raw = new Uint8Array(410_000);
  for (let i = 0; i < raw.length; i++) raw[i] = (i * 17 + 3) & 0xff;

  const actions: string[] = [];
  const chunks: Buffer[] = [];
  const outcome = exportViaBridge(
    (action, payloadJson) => {
      actions.push(action);
      const payload = JSON.parse(payloadJson);
      if (action === 'exportFileStart') {
        assert.equal(payload.filename, 'studyontv-backup.json');
        return JSON.stringify({ ok: true, handled: true, id: 'sess-1' });
      }
      if (action === 'exportFileChunk') {
        assert.equal(payload.id, 'sess-1');
        chunks.push(Buffer.from(payload.base64, 'base64'));
        return JSON.stringify({ ok: true, handled: true });
      }
      if (action === 'exportFileFinish') {
        assert.equal(payload.id, 'sess-1');
        assert.equal(payload.share, true);
        return JSON.stringify({ ok: true, handled: true, mode: 'shared' });
      }
      throw new Error(`unexpected action ${action}`);
    },
    'studyontv-backup.json',
    'application/json',
    raw,
    true,
  );

  assert.equal(outcome, 'shared');
  assert.deepEqual(actions, ['exportFileStart', 'exportFileChunk', 'exportFileChunk', 'exportFileChunk', 'exportFileFinish']);
  const rebuilt = Buffer.concat(chunks);
  assert.deepEqual(new Uint8Array(rebuilt), raw);
});

test('exportViaBridge 分片中途失败时取消暂存会话并返回 null', () => {
  const raw = new Uint8Array(300_000);
  const actions: string[] = [];
  let chunkIndex = 0;

  const outcome = exportViaBridge(
    (action) => {
      actions.push(action);
      if (action === 'exportFileStart') return JSON.stringify({ ok: true, handled: true, id: 'sess-err' });
      if (action === 'exportFileChunk') {
        chunkIndex++;
        return chunkIndex === 1
          ? JSON.stringify({ ok: true, handled: true })
          : JSON.stringify({ ok: false, handled: false, error: 'disk_full' });
      }
      if (action === 'exportFileCancel') return JSON.stringify({ ok: true, handled: true });
      return '';
    },
    'studyontv-backup.json',
    'application/json',
    raw,
    true,
  );

  assert.equal(outcome, null);
  assert.deepEqual(actions, ['exportFileStart', 'exportFileChunk', 'exportFileChunk', 'exportFileCancel']);
});
