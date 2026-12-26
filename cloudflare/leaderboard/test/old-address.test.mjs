// Calls passed on by the Worker at the old address (cloudflare/old-address).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { handle } from '../src/worker.js';
import { sign } from '../src/wallet.js';
import oldAddress from '../../old-address/src/worker.js';
import { fakeD1 } from './fake-d1.mjs';

const T = Date.UTC(2026, 11, 26, 10, 0, 0);
const P = 'player-000000000001';
const KEY = 'ab'.repeat(32);
const WORKER_IP = '2a06:98c0:3600::103';

function filled() {
  const db = fakeD1();
  db.raw.exec(`INSERT INTO best VALUES ('all','all','${P}','Nova',120,9,1766000000000,0);
    INSERT INTO wallet VALUES ('${P}','${KEY}',42,1766000000000);`);
  return db;
}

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
