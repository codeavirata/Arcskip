// Run with:  node --test test/
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { handle } from '../src/worker.js';
import { sign, rewardAmount, playVerify } from '../src/wallet.js';
import { fakeD1 } from './fake-d1.mjs';

const T = Date.UTC(2026, 11, 3, 10, 0, 0);
const P = 'player-000000000001';
const mkEnv = (extra = {}) => ({ DB: fakeD1(), SIM_VERSIONS: 's11', ...extra });
const nonceOf = (n) => n.toString(16).padStart(32, '0');
let counter = 1;

async function register(e, player = P, ip = '1.1.1.1') {
  const r = await handle(new Request('https://x/api/wallet/register', { method: 'POST', body: JSON.stringify({ player }), headers: { 'cf-connecting-ip': ip } }), e, T);
  return { status: r.status, body: await r.json() };
}

async function sync(e, key, ops, { now = T, ts = String(now), nonce = nonceOf(counter++), player = P, tamper = null, badSig = false, v = 2 } = {}) {
  const body = JSON.stringify({ player, v, ops });
  let sig = await sign(key, 'POST', '/api/wallet/sync', ts, nonce, body);
  if (badSig) sig = sig.replace(/^./, sig[0] === '0' ? '1' : '0');
  const sent = tamper ? tamper(body) : body;
  const r = await handle(new Request('https://x/api/wallet/sync', { method: 'POST', body: sent, headers: { 'x-ts': ts, 'x-nonce': nonce, 'x-sig': sig } }), e, now);
  return { status: r.status, body: await r.json(), nonce };
}

test('register: a key once per player', async () => {
  const e = mkEnv();
  const a = await register(e);
  assert.equal(a.status, 200);
  assert.match(a.body.key, /^[0-9a-f]{64}$/);
  const b = await register(e);
  assert.equal(b.status, 409, 'a second registration cannot take the key');
  assert.equal((await register(e, 'short')).status, 400);
});

test('requests must be signed, fresh and used once', async () => {
  const e = mkEnv();
  const { body: { key } } = await register(e);
  assert.equal((await sync(e, key, [])).status, 200);
  assert.equal((await sync(e, key, [], { badSig: true })).body.error, 'bad signature');
  assert.equal((await sync(e, 'f'.repeat(64), [])).body.error, 'bad signature', 'the wrong key');
  assert.equal((await sync(e, key, [], { ts: String(T - 6 * 60_000) })).body.error, 'stale', 'too old');
  assert.equal((await sync(e, key, [], { ts: String(T + 6 * 60_000) })).body.error, 'stale', 'from the future');
  // changing the body on the way (what a proxy does) breaks the signature
  const t = await sync(e, key, [{ id: 'spend:1', k: 'spend', amt: 1, why: 'x' }], { tamper: (b) => b.replace('"amt":1', '"amt":0') });
  assert.equal(t.body.error, 'bad signature');
  // an exact copy of a request that already went through is refused
  const first = await sync(e, key, [], { nonce: nonceOf(9999) });
  assert.equal(first.status, 200);
  const again = await sync(e, key, [], { nonce: nonceOf(9999) });
  assert.equal(again.body.error, 'replay');
  assert.equal((await sync(e, key, [], { player: 'player-000000000002' })).status, 404, 'unknown player');
});

test('free rewards are named, fixed in value and paid once', async () => {
  const e = mkEnv();
  const { body: { key } } = await register(e);
  const r = await sync(e, key, [
    { id: 'coach', k: 'earn', key: 'coach' },
    { id: 'gold:w0', k: 'earn', key: 'gold:w0' },
    { id: 'world:w0', k: 'earn', key: 'world:w0', amt: 9999 }, // an amount sent by the app is ignored
    { id: 'made-up', k: 'earn', key: 'jackpot' },
  ]);
  assert.equal(r.body.balance, 5 + 5 + 10);
  assert.deepEqual(r.body.rejected, [{ id: 'made-up', why: 'unknown reward' }]);
  const again = await sync(e, key, [{ id: 'coach', k: 'earn', key: 'coach' }]);
  assert.equal(again.body.balance, 20, 'the same reward pays once, however often it is sent');
  assert.deepEqual(again.body.applied, ['coach']);
  assert.equal(rewardAmount('streak:d70', T - 3 * 86_400_000, T), null, 'a 70 day streak on a wallet three days old is refused');
  assert.equal(rewardAmount('streak:d7', T - 7 * 86_400_000, T), 3);
  assert.equal(rewardAmount('streak:d8', T - 70 * 86_400_000, T), null, 'only whole weeks');
});

test('exchange: two Rubies a day', async () => {
  const e = mkEnv();
  const { body: { key } } = await register(e);
  const r = await sync(e, key, [1, 2, 3].map((i) => ({ id: 'ex:' + i, k: 'exchange' })));
  assert.equal(r.body.balance, 2);
  assert.deepEqual(r.body.rejected, [{ id: 'ex:3', why: 'daily limit' }]);
  const next = await sync(e, key, [{ id: 'ex:4', k: 'exchange' }], { now: T + 86_400_000 });
  assert.equal(next.body.balance, 3, 'the next day allows more');
});

test('spend: never below zero, applied once, even for a retry', async () => {
  const e = mkEnv();
  const { body: { key } } = await register(e);
  await sync(e, key, [{ id: 'coach', k: 'earn', key: 'coach' }]);
  const a = await sync(e, key, [{ id: 'cont:1', k: 'spend', amt: 3, why: 'continue' }]);
  assert.equal(a.body.balance, 2);
  const retry = await sync(e, key, [{ id: 'cont:1', k: 'spend', amt: 3, why: 'continue' }]);
  assert.equal(retry.body.balance, 2, 'a retry after a dropped answer does not charge twice');
  const over = await sync(e, key, [{ id: 'cont:2', k: 'spend', amt: 3, why: 'continue' }]);
  assert.deepEqual(over.body.rejected, [{ id: 'cont:2', why: 'insufficient' }]);
  assert.equal(over.body.balance, 2);
  assert.deepEqual((await sync(e, key, [{ id: 's:0', k: 'spend', amt: 0 }, { id: 's:-1', k: 'spend', amt: -5 }, { id: 's:big', k: 'spend', amt: 5000 }])).body.rejected.map((x) => x.why), ['bad amount', 'bad amount', 'bad amount']);
});

test('purchases: the server asks Google, the app only names the product and token', async () => {
  const paid = new Map([['tok-aaaaaaaaaaaa', { ok: true, orderId: 'GPA.1' }], ['tok-bbbbbbbbbbbb', { ok: true, orderId: 'GPA.1' }]]);
  const e = mkEnv({ __verify: async (product, token) => paid.get(token) || { ok: false } });
  const { body: { key } } = await register(e);
  const good = await sync(e, key, [{ id: 'play:1', k: 'claim', product: 'rubies_110', token: 'tok-aaaaaaaaaaaa' }]);
  assert.equal(good.body.balance, 110, 'the amount comes from the server table');
  const forged = await sync(e, key, [{ id: 'play:2', k: 'claim', product: 'rubies_650', token: 'tok-forgedforged' }]);
  assert.deepEqual(forged.body.rejected, [{ id: 'play:2', why: 'not paid' }]);
  assert.equal(forged.body.balance, 110);
  const sameOrder = await sync(e, key, [{ id: 'play:3', k: 'claim', product: 'rubies_110', token: 'tok-bbbbbbbbbbbb' }]);
  assert.deepEqual(sameOrder.body.rejected, [{ id: 'play:3', why: 'order used' }], 'an order pays once');
  const wrong = await sync(e, key, [{ id: 'play:4', k: 'claim', product: 'gems_9999', token: 'tok-aaaaaaaaaaaa' }]);
  assert.equal(wrong.body.rejected[0].why, 'bad purchase');
});

test('purchases with no Google service account configured are refused, never granted', async () => {
  const e = mkEnv();
  const { body: { key } } = await register(e);
  const r = await sync(e, key, [{ id: 'play:1', k: 'claim', product: 'rubies_50', token: 'tok-aaaaaaaaaaaa' }]);
  assert.deepEqual(r.body.rejected, [{ id: 'play:1', why: 'wallet off' }]);
  assert.equal(r.body.balance, 0);
  assert.deepEqual(await playVerify({}, 'rubies_50', 'x'), { ok: false, off: true });
});

test('Google answers are read strictly: only a purchased state counts', async () => {
  const env = { PLAY_SA_EMAIL: 'a@b.iam.gserviceaccount.com', PLAY_PACKAGE: 'app.arcskip', PLAY_SA_KEY: 'unused' };
  // the service-account step needs a real key; the order check is what matters here
  const { generateKeyPairSync } = await import('node:crypto');
  const { privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
  env.PLAY_SA_KEY = privateKey.export({ type: 'pkcs8', format: 'pem' });
  const calls = [];
  const mk = (purchase) => async (url, init) => {
    calls.push(String(url));
    if (String(url).startsWith('https://oauth2.googleapis.com/token')) return new Response(JSON.stringify({ access_token: 'at' }), { status: 200 });
    return new Response(JSON.stringify(purchase), { status: 200 });
  };
  assert.deepEqual(await playVerify(env, 'rubies_50', 'tok', mk({ purchaseState: 0, orderId: 'GPA.9' })), { ok: true, orderId: 'GPA.9' });
  assert.equal((await playVerify(env, 'rubies_50', 'tok', mk({ purchaseState: 1, orderId: 'GPA.9' }))).ok, false, 'cancelled or refunded');
  assert.equal((await playVerify(env, 'rubies_50', 'tok', mk({ purchaseState: 2 }))).ok, false, 'pending');
  assert.ok(calls.some((u) => u.includes('/applications/app.arcskip/purchases/products/rubies_50/tokens/tok')));
});

test('no verdict from Google is "later", never "not paid"', async () => {
  const { generateKeyPairSync } = await import('node:crypto');
  const { privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
  const env = { PLAY_SA_EMAIL: 'a@b.iam.gserviceaccount.com', PLAY_PACKAGE: 'app.arcskip', PLAY_SA_KEY: privateKey.export({ type: 'pkcs8', format: 'pem' }) };
  const google = (signIn, check) => async (url) => (String(url).startsWith('https://oauth2.googleapis.com/token')
    ? new Response(JSON.stringify({ access_token: 'at' }), { status: signIn })
    : new Response('{}', { status: check }));
  const ask = (fetchFn, over = {}) => playVerify({ ...env, ...over }, 'rubies_50', 'tok', fetchFn);
  for (const status of [400, 404, 410]) assert.deepEqual(await ask(google(200, status)), { ok: false }, 'a bad token: ' + status);
  for (const status of [401, 403, 429, 500, 503]) assert.deepEqual(await ask(google(200, status)), { ok: false, later: true }, 'no verdict: ' + status);
  assert.deepEqual(await ask(google(401, 200)), { ok: false, later: true }, 'Google sign-in refused');
  assert.deepEqual(await ask(async () => { throw new TypeError('network'); }), { ok: false, later: true }, 'unreachable');
  assert.deepEqual(await ask(google(200, 200), { PLAY_SA_KEY: '{"private_key":"whole file"}' }), { ok: false, later: true }, 'a malformed key');
});

test('a claim Google could not check stays open and is credited on the next try', async () => {
  let verdict = { ok: false, later: true };
  const e = mkEnv({ __verify: async () => verdict });
  const { body: { key } } = await register(e);
  const claim = { id: 'play:1', k: 'claim', product: 'rubies_50', token: 'tok-aaaaaaaaaaaa' };
  const founder = { id: 'founder:1', k: 'founder', product: 'founders_pack', token: 'tok-bbbbbbbbbbbb' };
  const first = await sync(e, key, [claim, founder, { id: 'coach', k: 'earn', key: 'coach' }]);
  assert.deepEqual(first.body.rejected, [{ id: 'play:1', why: 'try later' }, { id: 'founder:1', why: 'try later' }]);
  assert.deepEqual(first.body.applied, ['coach'], 'the rest of the batch still goes through');
  verdict = { ok: true, orderId: 'GPA.1' };
  const second = await sync(e, key, [claim]);
  assert.deepEqual(second.body.applied, ['play:1']);
  assert.ok(second.body.balance > first.body.balance);
});

// ---- Founder's Pack -----------------------------------------------------------------------------------------------------------------

const boardOf = async (e, q = 'scope=all') => (await (await handle(new Request('https://x/api/leaderboard?' + q, { headers: { 'cf-connecting-ip': '9.9.9.9' } }), e, T)).json());
const submitScore = (e, player, score = 20) => handle(new Request('https://x/api/score', { method: 'POST', body: JSON.stringify({ player, name: 'Nova' + score, score, streak: 2, ticks: 3000, sim: 's11', seed: 'Gabc123', build: 5 }), headers: { 'cf-connecting-ip': '2.2.2.2' } }), e, T);

test('founder: only a paid order makes a Founder, and the board shows the flag', async () => {
  const paid = new Map([['tok-founder-0001', { ok: true, orderId: 'GPA.F1' }]]);
  const e = mkEnv({ __verify: async (product, token) => (product === 'founders_pack' ? paid.get(token) : null) || { ok: false } });
  const { body: { key } } = await register(e);
  await submitScore(e, P, 30);
  assert.equal((await boardOf(e)).entries[0].founder, undefined, 'nobody is a Founder yet');
  const forged = await sync(e, key, [{ id: 'f:1', k: 'founder', product: 'founders_pack', token: 'tok-forged-00001' }]);
  assert.deepEqual(forged.body.rejected, [{ id: 'f:1', why: 'not paid' }]);
  assert.equal(forged.body.founder, false);
  const wrongProduct = await sync(e, key, [{ id: 'f:2', k: 'founder', product: 'rubies_50', token: 'tok-founder-0001' }]);
  assert.equal(wrongProduct.body.rejected[0].why, 'bad purchase', 'a Ruby order cannot make a Founder');
  const ok = await sync(e, key, [{ id: 'f:3', k: 'founder', product: 'founders_pack', token: 'tok-founder-0001' }]);
  assert.deepEqual(ok.body.applied, ['f:3']);
  assert.equal(ok.body.founder, true);
  assert.equal(ok.body.balance, 0, 'a Founder claim never pays Rubies');
  const b = await boardOf(e);
  assert.equal(b.entries[0].founder, true);
  assert.equal(b.me, null, 'no player given, no own row');
  const mine = await boardOf(e, 'scope=all&player=' + P);
  assert.equal(mine.me.founder, true);
});

test('founder: a reinstall (new pilot id) takes the glow over; one order is one Founder', async () => {
  const e = mkEnv({ __verify: async () => ({ ok: true, orderId: 'GPA.F2' }) });
  const A = 'player-00000000000a', B = 'player-00000000000b';
  const ka = (await register(e, A, '3.3.3.3')).body.key;
  const kb = (await register(e, B, '4.4.4.4')).body.key;
  await submitScore(e, A, 40); await submitScore(e, B, 50);
  assert.equal((await sync(e, ka, [{ id: 'f:1', k: 'founder', product: 'founders_pack', token: 'tok-founder-0002' }], { player: A })).body.founder, true);
  assert.equal((await sync(e, kb, [{ id: 'f:2', k: 'founder', product: 'founders_pack', token: 'tok-founder-0002' }], { player: B })).body.founder, true);
  const rows = (await boardOf(e)).entries;
  assert.deepEqual(rows.map((r) => !!r.founder), [true, false], 'B (score 50) is the Founder now, A is not');
});

test('founder: without a Google service account the claim is refused and nobody is flagged', async () => {
  const e = mkEnv();
  const { body: { key } } = await register(e);
  const r = await sync(e, key, [{ id: 'f:1', k: 'founder', product: 'founders_pack', token: 'tok-founder-0003' }]);
  assert.deepEqual(r.body.rejected, [{ id: 'f:1', why: 'wallet off' }]);
  assert.equal(r.body.founder, false);
});

test('founder: the daily check removes a refunded order and keeps the rest, and an outage removes nobody', async () => {
  const state = new Map([['tok-founder-0004', { ok: true, orderId: 'GPA.F4' }], ['tok-founder-0005', { ok: true, orderId: 'GPA.F5' }]]);
  const e = mkEnv({ __verify: async (_p, t) => state.get(t) || { ok: false } });
  const A = 'player-00000000000a', B = 'player-00000000000b';
  const ka = (await register(e, A, '3.3.3.3')).body.key;
  const kb = (await register(e, B, '4.4.4.4')).body.key;
  await sync(e, ka, [{ id: 'f:1', k: 'founder', product: 'founders_pack', token: 'tok-founder-0004' }], { player: A });
  await sync(e, kb, [{ id: 'f:2', k: 'founder', product: 'founders_pack', token: 'tok-founder-0005' }], { player: B });
  const { recheckFounders } = await import('../src/worker.js');
  const later = T + 25 * 3_600_000;
  state.set('tok-founder-0004', { ok: false, revoked: true });  // refunded
  state.set('tok-founder-0005', { ok: false });                 // Google unreachable
  assert.equal(await recheckFounders(e, later), 1);
  const left = await e.DB.prepare('SELECT player FROM founders').all();
  assert.deepEqual((left.results || []).map((r) => r.player), [B], 'only the refunded one lost it');
  assert.equal(await recheckFounders(e, later), 0, 'checked just now, so not asked again yet... or still unreachable, so nothing changes');
});

test('register: the same key again is confirmed, and an unused wallet can take a new one', async () => {
  const e = mkEnv();
  const reg = async (key) => { const r = await handle(new Request('https://x/api/wallet/register', { method: 'POST', body: JSON.stringify({ player: P, key }) }), e, T); return { status: r.status, body: await r.json() }; };
  const a = 'a'.repeat(64);
  const b = 'b'.repeat(64);
  assert.equal((await reg('nope')).status, 400);
  assert.equal((await reg(a)).body.key, a, 'the phone chooses its key');
  assert.equal((await reg(a)).status, 200, 'the answer was lost: asking again works');
  assert.equal((await reg(b)).body.key, b, 'nothing ever happened in it, so a phone that lost its key can start over');
  await sync(e, b, [{ id: 'coach', k: 'earn', key: 'coach' }]);
  assert.equal((await reg(a)).status, 409, 'a used wallet cannot be taken');
  assert.equal((await sync(e, b, [])).body.balance, 5);
});

test('hand-over: the phone\'s Rubies are credited once, never downwards, capped, and only while the door is open', async () => {
  const on = { __verify: async () => ({ ok: true, orderId: 'GPA.7' }), WALLET_OPEN_UNTIL: '2027-02-01' };
  const e = mkEnv(on);
  const { body: { key } } = await register(e);
  assert.equal((await sync(e, key, [], { v: null })).body.play, false, 'an app that cannot hand over keeps its own Rubies');
  assert.equal((await sync(e, key, [{ id: 'play:1', k: 'claim', product: 'rubies_50', token: 'tok-aaaaaaaaaaaa' }], { v: 1 })).body.rejected[0].why, 'wallet off');
  await sync(e, key, [{ id: 'coach', k: 'earn', key: 'coach' }]);
  assert.equal((await sync(e, key, [{ id: 'open', k: 'open', amt: 650 }])).body.balance, 650, 'brought up to what the phone holds');
  assert.equal((await sync(e, key, [{ id: 'open', k: 'open', amt: 2000 }])).body.balance, 650, 'once');
  assert.equal((await sync(e, key, [{ id: 'open2', k: 'open', amt: 2000 }])).body.rejected[0].why, 'bad op');
  const f = mkEnv(on);
  const k2 = (await register(f)).body.key;
  assert.equal((await sync(f, k2, [{ id: 'open', k: 'open', amt: 1_000_000 }])).body.balance, 3000, 'capped');
  const g = mkEnv({ ...on, WALLET_OPEN_UNTIL: '2026-01-01' });
  const k3 = (await register(g)).body.key;
  assert.equal((await sync(g, k3, [{ id: 'open', k: 'open', amt: 650 }])).body.rejected[0].why, 'open closed');
  const h = mkEnv();
  const k4 = (await register(h)).body.key;
  assert.equal((await sync(h, k4, [{ id: 'open', k: 'open', amt: 650 }])).body.rejected[0].why, 'wallet off');
});

test('streaks: a second streak pays again, but never more than one a week', async () => {
  const e = mkEnv();
  const { body: { key } } = await register(e);
  const at = (d) => T + d * 86_400_000;
  const earn = (id, d) => sync(e, key, [{ id, k: 'earn', key: id }], { now: at(d) });
  assert.equal((await earn('streak:d7:20800', 6)).body.balance, 3);
  assert.equal((await earn('streak:d7:20801', 7)).body.rejected[0].why, 'too soon', 'another day in the name does not pay twice');
  assert.equal((await earn('streak:d7:20815', 20)).body.balance, 6, 'a new streak after a lost one');
  assert.equal((await sync(e, key, [{ id: 'other', k: 'earn', key: 'coach' }])).body.rejected[0].why, 'bad op', 'a reward has one id');
});
