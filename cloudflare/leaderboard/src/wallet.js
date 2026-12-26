// ArcSkip Ruby wallet: the server holds the balance, the app only asks.
//
//   POST /api/wallet/register   {player, key}                -> {key}      the key signs every later request; asking again with the same key is fine
//   POST /api/wallet/sync       {player, v, ops:[...]}       -> {balance, applied, rejected}   signed
//
// Why: a Ruby balance kept only on the phone can be edited, and a request that can be replayed or changed on the way (a proxy such as
// Burp, a man in the middle) can be made to pay twice. So:
//   * the balance is the server's; the phone mirrors what the last answer said, and a failed or edited local value is overwritten by it;
//   * Rubies are only ever ADDED by (a) a Google Play purchase the server verified itself with its own service account, (b) a fixed list of
//     free rewards whose amounts the server knows (the client sends the reward's name, never an amount), (c) the shard exchange, two a day;
//   * every request is signed (HMAC-SHA256 over method, path, time, nonce and the body hash) with the key issued at registration, carries a
//     time stamp (5 minutes of slack) and a nonce that can be used once, so a captured request cannot be replayed or altered;
//   * every operation has an id and is applied once, so a retry after a dropped connection never pays or charges twice.
//   * the day the Google Play check is switched on, the phone hands over the Rubies it holds ("open", once per player, capped), because until
//     then packs were credited on the phone only. Set WALLET_OPEN_UNTIL (a date) to close that door some weeks after the switch. Apps from
//     before the hand-over (no v, or v below 2) would let the server's number erase their Rubies, so to them the wallet stays "off".
// The app additionally pins the server certificate, so the key cannot be read off the wire by a proxy in the first place.
//
// What this cannot do: a phone that is rooted and instrumented can read the key out of the app and spend its OWN balance in ways the app
// would not offer. It still cannot create Rubies, because the server never adds any it did not verify or define itself.

export const PACKS = { rubies_50: 50, rubies_110: 110, rubies_240: 240, rubies_650: 650 };
export const FOUNDERS_PRODUCT = 'founders_pack';
export const SKEW_MS = 5 * 60 * 1000;
export const MAX_SPEND = 1000;
export const MAX_OPS = 20;
export const MAX_OPEN = 3000;
const EXCHANGE_PER_DAY = 2;
const DAY_MS = 86_400_000;

const enc = new TextEncoder();
const hex = (buf) => [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, '0')).join('');
const fromHex = (s) => new Uint8Array(s.match(/../g).map((h) => parseInt(h, 16)));

export async function sha256Hex(text) {
  return hex(await crypto.subtle.digest('SHA-256', enc.encode(text)));
}

async function hmacKey(keyHex, usage) {
  return crypto.subtle.importKey('raw', fromHex(keyHex), { name: 'HMAC', hash: 'SHA-256' }, false, [usage]);
}

/** The string that is signed. Same on both sides. */
export async function signingString(method, path, ts, nonce, body) {
  return [method, path, ts, nonce, await sha256Hex(body)].join('\n');
}

export async function sign(keyHex, method, path, ts, nonce, body) {
  const k = await hmacKey(keyHex, 'sign');
  return hex(await crypto.subtle.sign('HMAC', k, enc.encode(await signingString(method, path, ts, nonce, body))));
}

/** Constant-time check through the platform's own verify. */
async function verify(keyHex, sigHex, method, path, ts, nonce, body) {
  if (!/^[0-9a-f]{64}$/.test(sigHex || '')) return false;
  const k = await hmacKey(keyHex, 'verify');
  return crypto.subtle.verify('HMAC', k, fromHex(sigHex), enc.encode(await signingString(method, path, ts, nonce, body)));
}

function reply(status, body) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' },
  });
}

const PLAYER = /^[A-Za-z0-9-]{16,64}$/;
const KEY = /^[0-9a-f]{64}$/;
const OPID = /^[A-Za-z0-9:_.-]{1,64}$/;

/** What a free reward is worth, by its name. Null when the name is not a reward the game has. */
export function rewardAmount(key, registeredAt, now) {
  if (key === 'coach') return 5;
  let m = /^gold:w([0-4])$/.exec(key);
  if (m) return 5;
  m = /^world:w([0-4])$/.exec(key);
  if (m) return 10;
  m = /^streak:d(\d{1,3})(?::\d{1,6})?$/.exec(key); // the day after the colon tells one streak from the next; how many weeks can be paid is checked in sync()
  if (m) {
    const d = parseInt(m[1], 10);
    // a streak of d days needs at least d - 1 days since the wallet was made
    if (d >= 7 && d % 7 === 0 && d <= 700 && (now - registeredAt) / DAY_MS >= d - 1) return 3;
  }
  return null;
}

/**
 * Google Play check of one purchase, through the Android Publisher API with a service account. Returns {ok, orderId} or {ok:false}.
 * `later` is set when Google gave no verdict on the purchase (no permission, bad key, rate limit, outage), so it must not be called unpaid.
 */
export async function playVerify(env, product, token, fetchFn = fetch) {
  if (!env.PLAY_SA_EMAIL || !env.PLAY_SA_KEY || !env.PLAY_PACKAGE) return { ok: false, off: true };
  try {
    return await askGoogle(env, product, token, fetchFn);
  } catch (e) {
    console.error('play check failed: ' + (e && e.name)); // the name only: a message could quote the key
    return { ok: false, later: true };
  }
}

async function askGoogle(env, product, token, fetchFn) {
  const access = await serviceToken(env, fetchFn);
  if (!access) return { ok: false, later: true };
  const url = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${encodeURIComponent(env.PLAY_PACKAGE)}/purchases/products/${encodeURIComponent(product)}/tokens/${encodeURIComponent(token)}`;
  const r = await fetchFn(url, { headers: { authorization: 'Bearer ' + access } });
  if (!r.ok) {
    // 400, 404 and 410 are about the token itself: Google does not know it as a purchase of this app
    if (r.status === 400 || r.status === 404 || r.status === 410) return { ok: false };
    console.error('play check: Google answered ' + r.status);
    return { ok: false, later: true };
  }
  const p = await r.json();
  // purchaseState 0 = purchased (1 cancelled, 2 pending); a refunded order shows as cancelled
  if (p.purchaseState !== 0 || typeof p.orderId !== 'string') return { ok: false, revoked: p.purchaseState === 1 };
  return { ok: true, orderId: p.orderId };
}

function b64url(bytes) {
  let s = '';
  for (const b of new Uint8Array(bytes)) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

async function serviceToken(env, fetchFn) {
  const now = Math.floor(Date.now() / 1000);
  const head = b64url(enc.encode(JSON.stringify({ alg: 'RS256', typ: 'JWT' })));
  const claims = b64url(enc.encode(JSON.stringify({
    iss: env.PLAY_SA_EMAIL,
    scope: 'https://www.googleapis.com/auth/androidpublisher',
    aud: 'https://oauth2.googleapis.com/token',
    iat: now,
    exp: now + 3000,
  })));
  const pem = env.PLAY_SA_KEY.replace(/\\n/g, '\n').replace(/-----[A-Z ]+-----/g, '').replace(/\s+/g, '');
  const der = Uint8Array.from(atob(pem), (c) => c.charCodeAt(0));
  const key = await crypto.subtle.importKey('pkcs8', der, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['sign']);
  const sig = b64url(await crypto.subtle.sign('RSASSA-PKCS1-v1_5', key, enc.encode(head + '.' + claims)));
  const r = await fetchFn('https://oauth2.googleapis.com/token', {
    method: 'POST',
    headers: { 'content-type': 'application/x-www-form-urlencoded' },
    body: 'grant_type=' + encodeURIComponent('urn:ietf:params:oauth:grant-type:jwt-bearer') + '&assertion=' + head + '.' + claims + '.' + sig,
  });
  if (!r.ok) {
    console.error('play check: Google sign-in answered ' + r.status);
    return null;
  }
  return (await r.json()).access_token || null;
}

function randomKey() {
  return hex(crypto.getRandomValues(new Uint8Array(32)));
}

async function register(request, env, now) {
  const text = await request.text();
  if (text.length > 512) return reply(413, { ok: false, error: 'too large' });
  let b;
  try { b = JSON.parse(text); } catch { return reply(400, { ok: false, error: 'bad json' }); }
  if (typeof b !== 'object' || b === null || typeof b.player !== 'string' || !PLAYER.test(b.player)) return reply(400, { ok: false, error: 'bad player' });
  const ip = request.headers.get('cf-connecting-ip') || 'local';
  const w = Math.floor(now / 3_600_000);
  const hits = await env.DB.prepare('SELECT n, window FROM hits WHERE k = ?').bind('wreg:' + ip).first();
  if (hits && hits.window === w && hits.n >= 30) return reply(429, { ok: false, error: 'slow down' });
  await env.DB.prepare('INSERT INTO hits (k, n, window) VALUES (?, 1, ?) ON CONFLICT(k) DO UPDATE SET n = CASE WHEN window = excluded.window THEN n + 1 ELSE 1 END, window = excluded.window').bind('wreg:' + ip, w).run();
  if (b.key !== undefined && (typeof b.key !== 'string' || !KEY.test(b.key))) return reply(400, { ok: false, error: 'bad key' });
  const key = b.key || randomKey();
  const done = await env.DB.prepare('INSERT INTO wallet (player, key, rubies, created) VALUES (?, ?, 0, ?) ON CONFLICT(player) DO NOTHING').bind(b.player, key, now).run();
  const changed = done.meta ? done.meta.changes : done.changes;
  if (changed) return reply(200, { ok: true, key });
  // The phone never saw our first answer: the same key again is simply confirmed, and a wallet nothing ever happened in can take a new one.
  const row = await env.DB.prepare('SELECT key FROM wallet WHERE player = ?').bind(b.player).first();
  if (b.key && row && row.key === b.key) return reply(200, { ok: true, key });
  if (!b.key) return reply(409, { ok: false, error: 'already registered' });
  const taken = await env.DB
    .prepare('UPDATE wallet SET key = ? WHERE player = ? AND rubies = 0 AND NOT EXISTS (SELECT 1 FROM ledger WHERE ledger.player = wallet.player)')
    .bind(key, b.player).run();
  if (taken.meta ? taken.meta.changes : taken.changes) return reply(200, { ok: true, key });
  return reply(409, { ok: false, error: 'already registered' });
}

async function sync(request, env, now) {
  const text = await request.text();
  if (text.length > 16 * 1024) return reply(413, { ok: false, error: 'too large' });
  const path = new URL(request.url).pathname;
  const ts = request.headers.get('x-ts') || '';
  const nonce = request.headers.get('x-nonce') || '';
  const sig = request.headers.get('x-sig') || '';
  let b;
  try { b = JSON.parse(text); } catch { return reply(400, { ok: false, error: 'bad json' }); }
  if (typeof b !== 'object' || b === null || typeof b.player !== 'string' || !PLAYER.test(b.player)) return reply(400, { ok: false, error: 'bad player' });
  if (!/^\d{10,16}$/.test(ts) || Math.abs(now - parseInt(ts, 10)) > SKEW_MS) return reply(401, { ok: false, error: 'stale' });
  if (!/^[0-9a-f]{16,64}$/.test(nonce)) return reply(401, { ok: false, error: 'bad nonce' });
  const db = env.DB;
  const row = await db.prepare('SELECT key, rubies, created FROM wallet WHERE player = ?').bind(b.player).first();
  if (!row) return reply(404, { ok: false, error: 'unknown player' });
  if (!(await verify(row.key, sig, 'POST', path, ts, nonce, text))) return reply(401, { ok: false, error: 'bad signature' });
  // the nonce can be used once: a replay of a captured request finds it already there
  const fresh = await db.prepare('INSERT INTO nonces (player, nonce, ts) VALUES (?, ?, ?) ON CONFLICT DO NOTHING').bind(b.player, nonce, now).run();
  if (!(fresh.meta ? fresh.meta.changes : fresh.changes)) return reply(401, { ok: false, error: 'replay' });
  await db.prepare('DELETE FROM nonces WHERE ts < ?').bind(now - 2 * SKEW_MS).run();

  const ops = Array.isArray(b.ops) ? b.ops : [];
  if (ops.length > MAX_OPS) return reply(400, { ok: false, error: 'too many ops' });
  // Can this server check purchases, and does this app know how to hand its Rubies over first?
  const play = !!(env.__verify || (env.PLAY_SA_EMAIL && env.PLAY_SA_KEY && env.PLAY_PACKAGE)) && Number.isInteger(b.v) && b.v >= 2;
  let balance = row.rubies;
  const applied = [];
  const rejected = [];
  for (const op of ops) {
    if (typeof op !== 'object' || op === null || typeof op.id !== 'string' || !OPID.test(op.id)) { rejected.push({ id: String(op && op.id), why: 'bad op' }); continue; }
    const seen = await db.prepare('SELECT delta FROM ledger WHERE player = ? AND ref = ?').bind(b.player, op.id).first();
    if (seen) { applied.push(op.id); continue; } // already done on an earlier try
    let delta = 0;
    let why = null;
    if (op.k === 'earn') {
      const amt = rewardAmount(String(op.key), row.created, now);
      if (amt === null) why = 'unknown reward';
      else if (op.id !== op.key) why = 'bad op'; // the reward's name is its id, so no second id can pay it again
      else if (String(op.key).startsWith('streak:')) {
        // a streak pays once a week at most, whatever days the app names
        const paid = (await db.prepare("SELECT COUNT(*) AS c FROM ledger WHERE player = ? AND kind = 'earn' AND ref LIKE 'streak:%'").bind(b.player).first()).c;
        if (paid >= Math.floor(((now - row.created) / DAY_MS + 1) / 7)) why = 'too soon'; else delta = amt;
      } else delta = amt;
    } else if (op.k === 'open') {
      // The phone's Rubies from before this server kept the balance. Brings the balance up to theirs, never down, once (the id is fixed).
      const until = Date.parse(env.WALLET_OPEN_UNTIL || '');
      if (op.id !== 'open') why = 'bad op';
      else if (!play) { rejected.push({ id: op.id, why: 'wallet off' }); continue; }
      else if (!Number.isInteger(op.amt) || op.amt < 0) why = 'bad amount';
      else if (now > until) why = 'open closed';
      else {
        balance = (await db.prepare('SELECT rubies FROM wallet WHERE player = ?').bind(b.player).first()).rubies;
        delta = Math.max(0, Math.min(op.amt, MAX_OPEN) - balance);
      }
    } else if (op.k === 'exchange') {
      // one Ruby for a hundred shards, twice a day; the shards themselves live on the phone, so the count of days is the only check
      const day = Math.floor(now / DAY_MS);
      const used = (await db.prepare("SELECT COUNT(*) AS c FROM ledger WHERE player = ? AND kind = 'exchange' AND day = ?").bind(b.player, day).first()).c;
      if (used >= EXCHANGE_PER_DAY) why = 'daily limit'; else delta = 1;
    } else if (op.k === 'spend') {
      if (!Number.isInteger(op.amt) || op.amt < 1 || op.amt > MAX_SPEND) why = 'bad amount';
      else if (balance < op.amt) why = 'insufficient';
      else delta = -op.amt;
    } else if (op.k === 'claim') {
      if (!play) { rejected.push({ id: op.id, why: 'wallet off' }); continue; } // the phone credits the pack itself
      const amt = PACKS[op.product];
      if (!amt || typeof op.token !== 'string' || op.token.length < 10 || op.token.length > 512) why = 'bad purchase';
      else {
        const verifier = env.__verify || ((p, t) => playVerify(env, p, t));
        const v = await verifier(op.product, op.token);
        if (v.off) { rejected.push({ id: op.id, why: 'wallet off' }); continue; }
        // no verdict: refused for now, and the phone keeps the purchase and claims it again
        if (v.later) { rejected.push({ id: op.id, why: 'try later' }); continue; }
        if (!v.ok) why = 'not paid';
        else {
          // the same order can never pay twice, whatever token or player it arrives with
          const dup = await db.prepare('SELECT 1 AS x FROM ledger WHERE order_id = ?').bind(v.orderId).first();
          if (dup) why = 'order used'; else { delta = amt; op.__order = v.orderId; }
        }
      }
    } else if (op.k === 'founder') {
      // The Founder's Pack: the server asks Google, and only a paid order makes the player a Founder. It moves to the newest pilot id that
      // presents it (a reinstall), and a refunded order is revoked by the daily check in worker.js.
      if (op.product !== FOUNDERS_PRODUCT || typeof op.token !== 'string' || op.token.length < 10 || op.token.length > 512) why = 'bad purchase';
      else {
        const verifier = env.__verify || ((p, t) => playVerify(env, p, t));
        const v = await verifier(op.product, op.token);
        if (v.off) { rejected.push({ id: op.id, why: 'wallet off' }); continue; }
        // no verdict: refused for now, and the phone keeps the purchase and claims it again
        if (v.later) { rejected.push({ id: op.id, why: 'try later' }); continue; }
        if (!v.ok) why = 'not paid';
        else {
          await db.prepare('DELETE FROM founders WHERE player = ? AND order_id <> ?').bind(b.player, v.orderId).run();
          await db.prepare('INSERT INTO founders (order_id, player, token, since, checked) VALUES (?, ?, ?, ?, ?) ON CONFLICT(order_id) DO UPDATE SET player = excluded.player, token = excluded.token, checked = excluded.checked')
            .bind(v.orderId, b.player, op.token, now, now).run();
        }
      }
    } else why = 'unknown op';
    if (why) { rejected.push({ id: op.id, why }); continue; }
    // The ledger row goes in first (its key makes a second try of the same operation a no-op), then a guarded update that cannot take the
    // balance below zero even when two requests race; if the guard refuses, the row is taken out again.
    const ins = await db.prepare('INSERT INTO ledger (player, ref, kind, delta, day, order_id, ts) VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING')
      .bind(b.player, op.id, op.k, delta, Math.floor(now / DAY_MS), op.__order || null, now).run();
    if (!(ins.meta ? ins.meta.changes : ins.changes)) { applied.push(op.id); continue; }
    const upd = await db.prepare('UPDATE wallet SET rubies = rubies + ? WHERE player = ? AND rubies + ? >= 0').bind(delta, b.player, delta).run();
    if (!(upd.meta ? upd.meta.changes : upd.changes)) {
      await db.prepare('DELETE FROM ledger WHERE player = ? AND ref = ?').bind(b.player, op.id).run();
      rejected.push({ id: op.id, why: 'insufficient' });
      continue;
    }
    applied.push(op.id);
  }
  const now2 = await db.prepare('SELECT rubies FROM wallet WHERE player = ?').bind(b.player).first();
  const isFounder = !!(await db.prepare('SELECT 1 AS x FROM founders WHERE player = ?').bind(b.player).first());
  return reply(200, { ok: true, balance: now2 ? now2.rubies : balance, applied, rejected, play, founder: isFounder });
}

export async function walletHandle(request, env, now) {
  const p = new URL(request.url).pathname;
  if (request.method !== 'POST') return reply(405, { ok: false, error: 'method' });
  if (p === '/api/wallet/register') return register(request, env, now);
  if (p === '/api/wallet/sync') return sync(request, env, now);
  return reply(404, { ok: false, error: 'not found' });
}
