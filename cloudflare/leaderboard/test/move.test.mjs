// The move between Cloudflare accounts: the one-time import, and calls passed on by the Worker at the old address.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { handle } from '../src/worker.js';
import { sha256Hex, sign } from '../src/wallet.js';
import { TABLES, tableHash } from '../src/import.js';
import oldAddress from '../../old-address/src/worker.js';
import { fakeD1 } from './fake-d1.mjs';

const T = Date.UTC(2026, 11, 26, 10, 0, 0);
const P = 'player-000000000001';
const KEY = 'ab'.repeat(32);
const TOKEN = 'cd'.repeat(32);
const WORKER_IP = '2a06:98c0:3600::103';

async function dump(db) {
  const out = {};
  for (const [t, cols] of Object.entries(TABLES)) out[t] = (await db.prepare(`SELECT ${cols.join(', ')} FROM ${t}`).all()).results;
  return out;
}
function filled() {
  const db = fakeD1();
  db.raw.exec(`INSERT INTO best VALUES ('all','all','${P}','Nova',120,9,1766000000000,0), ('xall','all','${P}','Nova',150,9,1766000000001,1);
    INSERT INTO runs VALUES ('${P}',120,9000,'s12','Gabc',112,'{"q":"it''s \\"x\\"","n":[1,2.5]}',1766000000000,0), ('player-000000000002',5,900,'s11','G1',5,NULL,1,0);
    INSERT INTO feedback (id, player, stars, comment, build, ts) VALUES (7,'${P}',5,'good
 गेम ✨',112,1);
    INSERT INTO wallet VALUES ('${P}','${KEY}',42,1766000000000);
    INSERT INTO ledger VALUES ('${P}','coach','earn',5,20000,NULL,1), ('${P}','c1','claim',50,20000,'GPA.1',2);
    INSERT INTO nonces VALUES ('${P}','ff',3);
    INSERT INTO founders VALUES ('GPA.9','${P}','tok',4,5);`);
  return db;
}
const send = (e, data, token = TOKEN) => handle(new Request('https://x/api/_import', { method: 'POST', body: JSON.stringify(data), headers: { 'x-import': token } }), e, T);

test('import: every row arrives unchanged, and a second import replaces the first', async () => {
  const old = filled();
  const e = { DB: fakeD1(), SIM_VERSIONS: 's11', IMPORT_SHA256: await sha256Hex(TOKEN) };
  e.DB.raw.exec("INSERT INTO wallet VALUES ('someone-else-0000001','x',1,1)");
  const data = await dump(old);
  for (let i = 0; i < 2; i++) {
    const r = await send(e, data);
    assert.equal(r.status, 200);
    const b = await r.json();
    for (const t of Object.keys(TABLES)) assert.equal(b.hashes[t], await tableHash(old, t), t);
    assert.deepEqual(b.counts, { best: 2, runs: 2, feedback: 1, wallet: 1, ledger: 2, nonces: 1, founders: 1 });
  }
  assert.deepEqual(await dump(e.DB), data);
});

test('import: shut without the variable or with a wrong token, and a broken import changes nothing', async () => {
  const data = await dump(filled());
  assert.equal((await send({ DB: fakeD1() }, data)).status, 404);
  const e = { DB: filled(), IMPORT_SHA256: await sha256Hex(TOKEN) };
  assert.equal((await send(e, data, 'ef'.repeat(32))).status, 404);
  assert.equal((await send(e, { ...data, wallet: undefined })).status, 400);
  assert.equal((await send(e, { ...data, wallet: [{ player: 'p', key: 'k', rubies: -1, created: 1 }] })).status, 500);
  assert.deepEqual(await dump(e.DB), data);
});

test('old address: a signed wallet call passes through, and players keep their own rate limit', async () => {
  const e = { DB: filled(), SIM_VERSIONS: 's11', FORWARDED_BY: 'old.workers.dev' };
  const real = globalThis.fetch;
  // stands in for Cloudflare: a call made by a Worker arrives from one shared address, with the zone's name on it
  globalThis.fetch = (u, init) => {
    assert.ok(u.startsWith('https://arcskip.codeavirata.in/api/'));
    const r = new Request(u, init);
    r.headers.set('cf-connecting-ip', WORKER_IP);
    r.headers.set('cf-worker', 'old.workers.dev');
    return handle(r, e, T);
  };
  try {
    const body = JSON.stringify({ player: P, v: 2, ops: [{ id: 's1', k: 'spend', amt: 2 }] });
    const sig = await sign(KEY, 'POST', '/api/wallet/sync', String(T), 'a'.repeat(32), body);
    const r = await oldAddress.fetch(new Request('https://old/api/wallet/sync', { method: 'POST', body, headers: { 'x-ts': String(T), 'x-nonce': 'a'.repeat(32), 'x-sig': sig, 'cf-connecting-ip': '5.5.5.5' } }));
    assert.equal(r.status, 200);
    assert.equal((await r.json()).balance, 40);
    const board = await oldAddress.fetch(new Request('https://old/api/leaderboard?scope=all&player=' + P, { headers: { 'cf-connecting-ip': '5.5.5.5' } }));
    assert.equal((await board.json()).me.score, 120);
    assert.ok(e.DB.raw.prepare("SELECT 1 FROM hits WHERE k = 'r:5.5.5.5'").get());
    globalThis.fetch = async () => { throw new Error('down'); };
    assert.equal((await oldAddress.fetch(new Request('https://old/api/health'))).status, 503);
  } finally { globalThis.fetch = real; }
});

test('a client cannot choose its own rate-limit address', async () => {
  const e = { DB: fakeD1(), FORWARDED_BY: 'old.workers.dev' };
  await handle(new Request('https://x/api/leaderboard', { headers: { 'cf-connecting-ip': '6.6.6.6', 'cf-worker': 'old.workers.dev', 'x-player-ip': '7.7.7.7' } }), e, T);
  await handle(new Request('https://x/api/leaderboard', { headers: { 'cf-connecting-ip': WORKER_IP, 'cf-worker': 'else.workers.dev', 'x-player-ip': '7.7.7.7' } }), e, T);
  assert.deepEqual(e.DB.raw.prepare('SELECT k FROM hits ORDER BY k').all().map((r) => r.k), ['r:' + WORKER_IP, 'r:6.6.6.6']);
});
