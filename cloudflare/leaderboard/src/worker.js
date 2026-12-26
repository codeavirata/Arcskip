// ArcSkip public leaderboard: a Cloudflare Worker over a D1 database.
//
//   GET  /api/leaderboard?scope=day|week|all&limit=50&player=ID   top rows, plus the caller's own row and rank
//   POST /api/score                                               a finished run: keeps the player's best per period
//   POST /api/feedback                                            private feedback: {player, stars 1-5, comment, build}
//   POST /api/wallet/register, /api/wallet/sync                   the Ruby balance, kept on the server (see wallet.js)
//   GET  /api/health                                              {"ok":true}
//
// What it checks: the shape of every field, the simulation version, that the score is physically plausible for the number of
// simulation ticks the run lasted, and a per-player and per-address rate limit. What it cannot check: whether the replay really
// produces that score. That needs the Kotlin simulation (backend/validator in this repository), which cannot run inside a Worker.
// The best replay of each player is stored in `runs` so a validator can re-check the top of the board in a batch job.

import { walletHandle, playVerify, FOUNDERS_PRODUCT } from './wallet.js';
import { importTables } from './import.js';

const MAX_BODY = 96 * 1024;
const MAX_SCORE = 100000;
const RUN_CAP_TICKS = 324000;    // Tuning.RUN_CAP_TICKS
const MIN_TICKS_PER_POINT = 5;   // a catch is worth at most 6 points (a skip in fever) and takes far longer than 30 ticks
const MIN_TICKS_PER_POINT_LONG = 20; // over a whole run of 100 points or more: 6 a second. Our best bots reach 1.7.
const REPLAY_FROM = 100;         // from this score on, a submission must carry a replay that agrees with it
const MAX_POINTS_PER_TAP = 6;    // a skip in fever
const SUBMITS_PER_HOUR_PLAYER = 120;
const SUBMITS_PER_HOUR_IP = 600;
const READS_PER_MINUTE_IP = 120;
const FEEDBACK_PER_DAY_PLAYER = 5;
const FEEDBACK_PER_DAY_IP = 30;

const JSON_HEADERS = {
  'content-type': 'application/json; charset=utf-8',
  'access-control-allow-origin': '*',
  'access-control-allow-headers': 'content-type, x-ts, x-nonce, x-sig',
  'access-control-allow-methods': 'GET, POST, OPTIONS',
};

function reply(status, body, extra = {}) {
  return new Response(JSON.stringify(body), { status, headers: { ...JSON_HEADERS, ...extra } });
}

/** UTC date as YYYY-MM-DD. */
export function dayId(ms) {
  return new Date(ms).toISOString().slice(0, 10);
}

/** UTC date of the Monday that starts the week containing [ms]. */
export function weekId(ms) {
  const d = new Date(ms);
  const dow = (d.getUTCDay() + 6) % 7; // Monday = 0
  return dayId(Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate() - dow));
}

export function periodFor(scope, ms) {
  return scope === 'day' || scope === 'xday' ? dayId(ms) : scope === 'week' || scope === 'xweek' ? weekId(ms) : 'all';
}

/** 3 to 16 letters, digits, spaces, dashes or underscores; anything else is dropped. Null when nothing usable is left or a blocked word is in it. */
export function cleanName(raw, blocked = '') {
  if (typeof raw !== 'string') return null;
  const n = raw.replace(/[^A-Za-z0-9 _-]/g, '').replace(/\s+/g, ' ').trim().slice(0, 16);
  if (n.length < 3) return null;
  const flat = n.toLowerCase().replace(/[^a-z0-9]/g, '');
  for (const w of blocked.split(',')) {
    const x = w.trim().toLowerCase();
    if (x && flat.includes(x)) return null;
  }
  return n;
}

function isInt(v, lo, hi) {
  return Number.isInteger(v) && v >= lo && v <= hi;
}

/** Returns an error string, or null when the submission is acceptable. */
export function checkSubmission(b, env) {
  if (typeof b !== 'object' || b === null) return 'bad body';
  if (typeof b.player !== 'string' || !/^[A-Za-z0-9-]{16,64}$/.test(b.player)) return 'bad player';
  if (cleanName(b.name, env.BLOCKED_WORDS || '') === null) return 'bad name';
  if (!isInt(b.score, 1, MAX_SCORE)) return 'bad score';
  if (!isInt(b.streak, 0, b.score)) return 'bad streak';
  if (!isInt(b.ticks, 1, RUN_CAP_TICKS)) return 'bad ticks';
  if (typeof b.sim !== 'string' || !(env.SIM_VERSIONS || 's11,s12,s13').split(',').map((s) => s.trim()).includes(b.sim)) return 'unsupported sim';
  if (typeof b.seed !== 'string' || !/^[A-Za-z0-9]{1,40}$/.test(b.seed)) return 'bad seed';
  if (!isInt(b.build, 0, 10_000_000)) return 'bad build';
  if (b.rev !== undefined && !isInt(b.rev, 0, 200)) return 'bad rev';
  if (b.late !== undefined && b.late !== 1) return 'bad late';
  if (b.at !== undefined && !Number.isSafeInteger(b.at)) return 'bad at';
  if (b.replay !== undefined && (typeof b.replay !== 'string' || b.replay.length > 64 * 1024)) return 'bad replay';
  if (b.ticks < b.score * (b.score >= REPLAY_FROM ? MIN_TICKS_PER_POINT_LONG : MIN_TICKS_PER_POINT)) return 'implausible';
  if (b.score >= REPLAY_FROM && b.replay === undefined) return 'replay needed';
  if (b.score >= REPLAY_FROM && !replayMatches(b)) return 'replay mismatch';
  return null;
}

/**
 * Does the replay that came with a score tell the same story? It must be a real run's record: the same score, streak, length, seed, version and
 * number of continues, and enough taps for the points. This stops a made-up number; a made-up run still needs the simulation to catch it.
 */
export function replayMatches(b) {
  let r;
  try { r = JSON.parse(b.replay); } catch { return false; }
  const end = r && r.end;
  if (typeof end !== 'object' || end === null || !Array.isArray(r.rev)) return false;
  if (end.score !== b.score || end.tick !== b.ticks || end.streak !== b.streak || r.seed_id !== b.seed || r.sim !== b.sim || r.mode !== 'FREE') return false;
  if (r.rev.length !== (b.rev || 0)) return false;
  // Every planet is reached by one tap and is worth at most MAX_POINTS_PER_TAP. Long runs pack their taps as base64 text of one byte or more each.
  const taps = Array.isArray(r.taps) ? r.taps.length : typeof r.taps === 'string' ? Math.floor((r.taps.length * 3) / 4) : 0;
  return taps * MAX_POINTS_PER_TAP >= b.score && end.catches <= taps;
}

/** Returns an error string, or null when the feedback is acceptable. The comment is plain text of at most 600 characters (may be empty). */
export function checkFeedback(b) {
  if (typeof b !== 'object' || b === null) return 'bad body';
  if (typeof b.player !== 'string' || !/^[A-Za-z0-9-]{16,64}$/.test(b.player)) return 'bad player';
  if (!isInt(b.stars, 1, 5)) return 'bad stars';
  if (typeof b.comment !== 'string' || b.comment.length > 600) return 'bad comment';
  if (!isInt(b.build, 0, 10_000_000)) return 'bad build';
  return null;
}

async function feedback(request, env, now) {
  const ip = request.headers.get('cf-connecting-ip') || 'local';
  const text = await request.text();
  if (text.length > 4096) return reply(413, { ok: false, error: 'too large' });
  let b;
  try { b = JSON.parse(text); } catch { return reply(400, { ok: false, error: 'bad json' }); }
  const bad = checkFeedback(b);
  if (bad) return reply(400, { ok: false, error: bad });
  const db = env.DB;
  if (await limited(db, 'fip:' + ip, FEEDBACK_PER_DAY_IP, 86_400_000, now)) return reply(429, { ok: false, error: 'slow down' }, { 'retry-after': '3600' });
  if (await limited(db, 'fp:' + b.player, FEEDBACK_PER_DAY_PLAYER, 86_400_000, now)) return reply(429, { ok: false, error: 'slow down' }, { 'retry-after': '3600' });
  // control characters are dropped; the text is stored as typed otherwise and only ever read by the developer
  const comment = b.comment.replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f]/g, '').trim();
  await db.prepare('INSERT INTO feedback (player, stars, comment, build, ts) VALUES (?, ?, ?, ?, ?)').bind(b.player, b.stars, comment, b.build, now).run();
  return reply(200, { ok: true });
}

async function limited(db, key, max, windowMs, now) {
  const w = Math.floor(now / windowMs);
  const row = await db.prepare('SELECT n, window FROM hits WHERE k = ?').bind(key).first();
  if (row && row.window === w) {
    if (row.n >= max) return true;
    await db.prepare('UPDATE hits SET n = n + 1 WHERE k = ?').bind(key).run();
  } else {
    await db.prepare('INSERT INTO hits (k, n, window) VALUES (?, 1, ?) ON CONFLICT(k) DO UPDATE SET n = 1, window = excluded.window').bind(key, w).run();
  }
  return false;
}

async function rankOf(db, scope, period, score, ts) {
  const r = await db
    .prepare('SELECT COUNT(*) AS c FROM best WHERE scope = ? AND period = ? AND (score > ? OR (score = ? AND ts < ?))')
    .bind(scope, period, score, score, ts)
    .first();
  return (r ? r.c : 0) + 1;
}

async function submit(request, env, now) {
  const ip = request.headers.get('cf-connecting-ip') || 'local';
  const text = await request.text();
  if (text.length > MAX_BODY) return reply(413, { ok: false, error: 'too large' });
  let b;
  try { b = JSON.parse(text); } catch { return reply(400, { ok: false, error: 'bad json' }); }
  const bad = checkSubmission(b, env);
  if (bad) return reply(400, { ok: false, error: bad });
  const db = env.DB;
  if (await limited(db, 'ip:' + ip, SUBMITS_PER_HOUR_IP, 3_600_000, now)) return reply(429, { ok: false, error: 'slow down' }, { 'retry-after': '600' });
  if (await limited(db, 'p:' + b.player, SUBMITS_PER_HOUR_PLAYER, 3_600_000, now)) return reply(429, { ok: false, error: 'slow down' }, { 'retry-after': '600' });

  const name = cleanName(b.name, env.BLOCKED_WORDS || '');
  const stmts = [];
  // A run that used a continue is ranked on its own board ('x' scopes); the main board holds only runs without one.
  const assisted = b.rev > 0;
  // late: 1 marks a run played on the phone some time ago and sent now (it was offline); at says when it was played. It counts for the day
  // and the week only when they are still the ones it was played in, so an old run cannot appear on today's board. Without at: all-time only.
  const scopes = assisted ? ['xday', 'xweek', 'xall'] : ['day', 'week', 'all'];
  const played = b.at !== undefined && b.at <= now && b.at > now - 8 * 86_400_000 ? b.at : null;
  const open = (scope) => scope.endsWith('all') || b.late !== 1 || (played !== null && periodFor(scope, played) === periodFor(scope, now));
  for (const scope of scopes.filter(open)) {
    stmts.push(
      db.prepare(
        `INSERT INTO best (scope, period, player, name, score, streak, ts, assisted) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
         ON CONFLICT(scope, period, player) DO UPDATE SET name = excluded.name, score = excluded.score, streak = excluded.streak, ts = excluded.ts, assisted = excluded.assisted
         WHERE excluded.score > best.score`,
      ).bind(scope, periodFor(scope, now), b.player, name, b.score, b.streak, now, assisted ? 1 : 0),
    );
  }
  stmts.push(db.prepare('UPDATE best SET name = ? WHERE player = ? AND name <> ?').bind(name, b.player, name));
  stmts.push(
    db.prepare(
      `INSERT INTO runs (player, score, ticks, sim, seed, build, replay, ts, verified) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0)
       ON CONFLICT(player) DO UPDATE SET score = excluded.score, ticks = excluded.ticks, sim = excluded.sim, seed = excluded.seed,
         build = excluded.build, replay = excluded.replay, ts = excluded.ts, verified = 0
       WHERE excluded.score > runs.score`,
    ).bind(b.player, b.score, b.ticks, b.sim, b.seed, b.build, b.replay ?? null, now),
  );
  await db.batch(stmts);
  const allScope = assisted ? 'xall' : 'all';
  const mine = await db.prepare('SELECT score, ts FROM best WHERE scope = ? AND period = ? AND player = ?').bind(allScope, 'all', b.player).first();
  const rank = mine ? await rankOf(db, allScope, 'all', mine.score, mine.ts) : null;
  return reply(200, { ok: true, rank });
}

async function leaderboard(url, request, env, now) {
  const base = url.searchParams.get('scope') || 'all';
  if (!['day', 'week', 'all'].includes(base)) return reply(400, { error: 'bad scope' });
  const boardName = url.searchParams.get('board') || 'main';
  if (!['main', 'assisted'].includes(boardName)) return reply(400, { error: 'bad board' });
  const scope = boardName === 'assisted' ? 'x' + base : base;
  const limit = Math.min(100, Math.max(1, parseInt(url.searchParams.get('limit') || '50', 10) || 50));
  const player = url.searchParams.get('player') || '';
  const db = env.DB;
  const ip = request.headers.get('cf-connecting-ip') || 'local';
  if (await limited(db, 'r:' + ip, READS_PER_MINUTE_IP, 60_000, now)) return reply(429, { error: 'slow down' }, { 'retry-after': '30' });
  const period = periodFor(scope, now);
  const top = await db
    .prepare('SELECT name, score, assisted, (SELECT 1 FROM founders f WHERE f.player = best.player) AS founder FROM best WHERE scope = ? AND period = ? ORDER BY score DESC, ts ASC LIMIT ?')
    .bind(scope, period, limit)
    .all();
  const entries = (top.results || []).map((r, i) => ({ rank: i + 1, name: r.name, score: r.score, ...(r.assisted ? { assisted: true } : {}), ...(r.founder ? { founder: true } : {}) }));
  const total = (await db.prepare('SELECT COUNT(*) AS c FROM best WHERE scope = ? AND period = ?').bind(scope, period).first())?.c ?? 0;
  let me = null;
  if (/^[A-Za-z0-9-]{16,64}$/.test(player)) {
    const row = await db.prepare('SELECT name, score, ts, assisted, (SELECT 1 FROM founders f WHERE f.player = best.player) AS founder FROM best WHERE scope = ? AND period = ? AND player = ?').bind(scope, period, player).first();
    if (row) me = { rank: await rankOf(db, scope, period, row.score, row.ts), name: row.name, score: row.score, ...(row.assisted ? { assisted: true } : {}), ...(row.founder ? { founder: true } : {}) };
  }
  return reply(200, { entries, me, total, scope: base, board: boardName, period }, { 'cache-control': 'private, max-age=10' });
}

/** The address Cloudflare shows for a request that a Worker in another account or zone made. Outside clients cannot arrive from it. */
const WORKER_CLIENT_IP = '2a06:98c0:3600::103';

/**
 * Older builds of the game call the old address, whose Worker (cloudflare/old-address) passes the call on to this one. Without this, all those
 * players would share one address and one rate limit. The player's own address in x-player-ip is believed only when Cloudflare itself says the
 * call came from a Worker of the zone named in FORWARDED_BY.
 */
export function withPlayerIp(request, env) {
  const ip = request.headers.get('x-player-ip');
  if (!ip || !env.FORWARDED_BY || request.headers.get('cf-connecting-ip') !== WORKER_CLIENT_IP || request.headers.get('cf-worker') !== env.FORWARDED_BY) return request;
  const r = new Request(request);
  r.headers.set('cf-connecting-ip', ip);
  return r;
}

export async function handle(request, env, now = Date.now()) {
  request = withPlayerIp(request, env);
  const url = new URL(request.url);
  if (request.method === 'OPTIONS') return new Response(null, { status: 204, headers: JSON_HEADERS });
  try {
    if (url.pathname === '/api/health') return reply(200, { ok: true });
    if (url.pathname === '/api/leaderboard' && request.method === 'GET') return await leaderboard(url, request, env, now);
    if (url.pathname === '/api/score' && request.method === 'POST') return await submit(request, env, now);
    if (url.pathname === '/api/feedback' && request.method === 'POST') return await feedback(request, env, now);
    if (url.pathname.startsWith('/api/wallet/')) return await walletHandle(request, env, now);
    if (url.pathname === '/api/_import' && request.method === 'POST') return await importTables(request, env);
    return reply(404, { error: 'not found' });
  } catch (e) {
    return reply(500, { error: 'server error' });
  }
}

/**
 * Daily job (a cron trigger): asks Google again about the oldest Founder orders and takes the glow off a refunded or charged-back one.
 * A failed or unreachable check changes nothing, so an outage never removes anyone.
 */
export async function recheckFounders(env, now = Date.now(), limit = 50) {
  const rows = await env.DB.prepare('SELECT order_id, token FROM founders WHERE checked < ? ORDER BY checked ASC LIMIT ?').bind(now - 20 * 3_600_000, limit).all();
  let removed = 0;
  for (const r of rows.results || []) {
    const verifier = env.__verify || ((p, t) => playVerify(env, p, t));
    const v = await verifier(FOUNDERS_PRODUCT, r.token);
    if (v.off) break;
    if (v.ok) await env.DB.prepare('UPDATE founders SET checked = ? WHERE order_id = ?').bind(now, r.order_id).run();
    else if (v.revoked) { await env.DB.prepare('DELETE FROM founders WHERE order_id = ?').bind(r.order_id).run(); removed++; }
  }
  return removed;
}

export default {
  fetch(request, env) {
    return handle(request, env);
  },
  scheduled(event, env, ctx) {
    ctx.waitUntil(recheckFounders(env));
  },
};
