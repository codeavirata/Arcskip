// Run with:  node --test test/        (Node 22.5 or newer: it uses the built-in node:sqlite as a stand-in for D1)
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { handle, dayId, weekId, cleanName, checkSubmission, checkFeedback } from '../src/worker.js';

import { fakeD1 } from './fake-d1.mjs';

const T = Date.UTC(2026, 11, 3, 10, 0, 0); // Thursday 3 Dec 2026
const env = () => ({ DB: fakeD1(), SIM_VERSIONS: 's11', BLOCKED_WORDS: 'badword' });
const pid = (n) => 'player-' + String(n).padStart(12, '0');
const body = (o = {}) => ({ player: pid(1), name: 'Nova', score: 20, streak: 4, ticks: 3000, sim: 's11', seed: 'Gabc123', build: 5, replay: '{"v":1}', ...o });
const post = (e, o, now = T, ip = '1.1.1.1') =>
  handle(new Request('https://x/api/score', { method: 'POST', body: JSON.stringify(o), headers: { 'cf-connecting-ip': ip } }), e, now);
const get = (e, q, now = T, ip = '1.1.1.1') => handle(new Request('https://x/api/leaderboard?' + q, { headers: { 'cf-connecting-ip': ip } }), e, now);

test('periods: day is the UTC date, week starts on Monday', () => {
  assert.equal(dayId(T), '2026-12-03');
  assert.equal(weekId(T), '2026-11-30');
  assert.equal(weekId(Date.UTC(2026, 11, 6, 23, 59)), '2026-11-30'); // Sunday still belongs to that week
  assert.equal(weekId(Date.UTC(2026, 11, 7, 0, 0)), '2026-12-07');   // the next Monday starts a new one
});

test('names are cleaned and blocked words refused', () => {
  assert.equal(cleanName('  Nova<script> 7 '), 'Novascript 7');
  assert.equal(cleanName('ab'), null);
  assert.equal(cleanName(5), null);
  assert.equal(cleanName('Bad_Word99', 'badword'), null);
  assert.equal(cleanName('A'.repeat(40)), 'A'.repeat(16));
});

test('submission checks: shape, sim version and plausibility', () => {
  const e = { SIM_VERSIONS: 's11' };
  assert.equal(checkSubmission(body(), e), null);
  assert.equal(checkSubmission(body({ score: 0 }), e), 'bad score');
  assert.equal(checkSubmission(body({ streak: 99 }), e), 'bad streak');
  assert.equal(checkSubmission(body({ sim: 's1' }), e), 'unsupported sim');
  assert.equal(checkSubmission(body({ player: 'short' }), e), 'bad player');
  assert.equal(checkSubmission(body({ ticks: 400000 }), e), 'bad ticks');
  assert.equal(checkSubmission(body({ score: 900, ticks: 3000 }), e), 'implausible');
  assert.equal(checkSubmission(body({ replay: 5 }), e), 'bad replay');
  assert.equal(checkSubmission(body({ rev: 201 }), e), 'bad rev');
  assert.equal(checkSubmission(body({ rev: 'x' }), e), 'bad rev');
  assert.equal(checkSubmission(body({ rev: 3 }), e), null);
  assert.equal(checkSubmission(body({ rev: 40 }), e), null, 'Rubies allow many continues');
  assert.equal(checkSubmission(null, e), 'bad body');
});

test('a score is stored for the day, the week and all time; a lower one later changes nothing', async () => {
  const e = env();
  let r = await post(e, body());
  assert.equal(r.status, 200);
  assert.deepEqual(await r.json(), { ok: true, rank: 1 });
  r = await post(e, body({ score: 8, ticks: 2000 }), T + 1000);
  assert.equal(r.status, 200);
  const board = await (await get(e, 'scope=all')).json();
  assert.equal(board.entries.length, 1);
  assert.equal(board.entries[0].score, 20);
  assert.equal(board.total, 1);
  for (const s of ['day', 'week']) assert.equal((await (await get(e, 'scope=' + s)).json()).entries[0].score, 20);
  assert.equal(e.DB.raw.prepare('SELECT replay FROM runs').get().replay, '{"v":1}');
});

test('ranking: higher first, earlier wins a tie, the caller gets their own line and rank', async () => {
  const e = env();
  await post(e, body({ player: pid(1), name: 'Nova', score: 30, ticks: 4000 }), T);
  await post(e, body({ player: pid(2), name: 'Kite', score: 50, ticks: 6000 }), T + 10);
  await post(e, body({ player: pid(3), name: 'Dune', score: 30, ticks: 4000 }), T + 20);
  await post(e, body({ player: pid(4), name: 'Echo', score: 5, ticks: 900 }), T + 30);
  const b = await (await get(e, 'scope=all&limit=2&player=' + pid(3))).json();
  assert.deepEqual(b.entries.map((x) => x.name), ['Kite', 'Nova']);
  assert.deepEqual(b.entries.map((x) => x.rank), [1, 2]);
  assert.equal(b.total, 4);
  assert.deepEqual(b.me, { rank: 3, name: 'Dune', score: 30 });
  const none = await (await get(e, 'scope=all&player=' + pid(9))).json();
  assert.equal(none.me, null);
});

test('day and week boards start fresh; all time keeps everything', async () => {
  const e = env();
  await post(e, body({ score: 40, ticks: 5000 }), T);
  const tomorrow = T + 86_400_000;
  assert.equal((await (await get(e, 'scope=day', tomorrow)).json()).entries.length, 0);
  assert.equal((await (await get(e, 'scope=week', tomorrow)).json()).entries.length, 1); // Fri is the same week
  const nextWeek = Date.UTC(2026, 11, 8, 9, 0, 0);
  assert.equal((await (await get(e, 'scope=week', nextWeek)).json()).entries.length, 0);
  assert.equal((await (await get(e, 'scope=all', nextWeek)).json()).entries.length, 1);
});

test('renaming updates every row of the player', async () => {
  const e = env();
  await post(e, body({ name: 'Nova' }), T);
  await post(e, body({ name: 'Nova Two', score: 3, streak: 1, ticks: 600 }), T + 5);
  for (const s of ['day', 'week', 'all']) assert.equal((await (await get(e, 'scope=' + s)).json()).entries[0].name, 'Nova Two');
});

test('bad requests are refused and nothing is stored', async () => {
  const e = env();
  assert.equal((await post(e, body({ sim: 's8' }))).status, 400);
  assert.equal((await post(e, body({ name: 'badword' }))).status, 400);
  assert.equal((await handle(new Request('https://x/api/score', { method: 'POST', body: '{nope' }), e, T)).status, 400);
  assert.equal((await handle(new Request('https://x/api/score', { method: 'POST', body: 'x'.repeat(200_000) }), e, T)).status, 413);
  assert.equal((await get(e, 'scope=month')).status, 400);
  assert.equal((await handle(new Request('https://x/nope'), e, T)).status, 404);
  assert.equal((await (await handle(new Request('https://x/api/health'), e, T)).json()).ok, true);
  assert.equal(e.DB.raw.prepare('SELECT COUNT(*) AS c FROM best').get().c, 0);
});

test('rate limits: a player and an address are slowed down, and the window resets', async () => {
  const e = env();
  let last;
  for (let i = 0; i < 121; i++) last = await post(e, body({ score: 1 + (i % 3), streak: 0, ticks: 100 }), T + i, '9.9.9.' + (i % 250));
  assert.equal(last.status, 429);
  assert.equal((await post(e, body(), T + 3_700_000, '9.9.9.1')).status, 200);
  const f = env();
  for (let i = 0; i < 120; i++) await get(f, 'scope=all', T + i, '5.5.5.5');
  assert.equal((await get(f, 'scope=all', T + 200, '5.5.5.5')).status, 429);
  assert.equal((await get(f, 'scope=all', T + 200, '6.6.6.6')).status, 200);
});

test('a run that used a continue is ranked on its own board; the main board holds only clean runs', async () => {
  const e = env();
  assert.equal((await post(e, body({ score: 30, rev: 2 }))).status, 200);
  assert.equal((await post(e, body({ player: pid(2), name: 'Clean', score: 25 }))).status, 200);
  let main = await (await get(e, 'scope=all&player=' + pid(1))).json();
  assert.equal(main.entries.length, 1, 'the assisted run is not on the main board');
  assert.equal(main.entries[0].name, 'Clean');
  assert.equal(main.me, null, 'and the assisted player has no main-board line');
  let side = await (await get(e, 'scope=all&board=assisted&player=' + pid(1))).json();
  assert.equal(side.board, 'assisted');
  assert.equal(side.entries.length, 1);
  assert.equal(side.entries[0].name, 'Nova');
  assert.equal(side.entries[0].assisted, true);
  assert.equal(side.me.rank, 1);
  // day and week boards split the same way
  assert.equal((await (await get(e, 'scope=day&board=assisted')).json()).entries.length, 1);
  assert.equal((await (await get(e, 'scope=day')).json()).entries.length, 1);
  // a clean run by the same player lands on the main board without touching the assisted line
  assert.equal((await post(e, body({ score: 10, ticks: 2000 }), T + 1000)).status, 200);
  main = await (await get(e, 'scope=all&player=' + pid(1))).json();
  assert.equal(main.me.score, 10);
  side = await (await get(e, 'scope=all&board=assisted&player=' + pid(1))).json();
  assert.equal(side.me.score, 30);
  assert.equal((await get(e, 'scope=all&board=bogus')).status, 400);
});

const fb = (e, o, now = T, ip = '1.1.1.1') =>
  handle(new Request('https://x/api/feedback', { method: 'POST', body: JSON.stringify(o), headers: { 'cf-connecting-ip': ip } }), e, now);
const fbody = (o = {}) => ({ player: pid(1), stars: 4, comment: 'Fun, but the red rocks come too fast.', build: 5, ...o });

test('feedback: stored privately, validated, and limited per player per day', async () => {
  const e = env();
  const r = await fb(e, fbody());
  assert.equal(r.status, 200);
  const row = e.DB.raw.prepare('SELECT stars, comment, build FROM feedback').get();
  assert.equal(row.stars, 4);
  assert.match(row.comment, /red rocks/);
  assert.equal(checkFeedback(fbody({ stars: 0 })), 'bad stars');
  assert.equal(checkFeedback(fbody({ stars: 6 })), 'bad stars');
  assert.equal(checkFeedback(fbody({ comment: 'x'.repeat(601) })), 'bad comment');
  assert.equal(checkFeedback(fbody({ player: 'short' })), 'bad player');
  assert.equal((await fb(e, fbody({ stars: 9 }))).status, 400);
  for (let i = 0; i < 4; i++) await fb(e, fbody());
  assert.equal((await fb(e, fbody())).status, 429, 'the sixth in a day is refused');
  assert.equal((await fb(e, fbody(), T + 86_400_000 + 1000)).status, 200, 'a new day starts again');
  const none = await handle(new Request('https://x/api/feedback'), e, T);
  assert.equal(none.status, 404, 'GET is not a feedback call');
});

test('a late run (played offline) counts for all time only, never for today or this week', async () => {
  const e = env();
  assert.equal(checkSubmission(body({ late: 2 }), { SIM_VERSIONS: 's11' }), 'bad late');
  assert.equal((await post(e, body({ late: 1, score: 25 }))).status, 200);
  assert.equal((await (await get(e, 'scope=all')).json()).entries.length, 1);
  assert.equal((await (await get(e, 'scope=day')).json()).entries.length, 0);
  assert.equal((await (await get(e, 'scope=week')).json()).entries.length, 0);
});

test('a high score needs a replay that tells the same story', () => {
  const e = env();
  const run = (o = {}, r = {}) => {
    const b = body({ score: 150, streak: 6, ticks: 9000, sim: 's11', seed: 'Gabc123', ...o });
    const taps = Array.from({ length: 60 }, () => 150);
    return { ...b, replay: JSON.stringify({ end: { catches: 59, hash: '0', score: 150, streak: 6, tick: 9000, why: 'AST' }, hz: 120, mode: 'FREE', rev: [], seed_id: 'Gabc123', sim: 's11', taps, v: 1, ...r }) };
  };
  assert.equal(checkSubmission(run(), e), null);
  assert.equal(checkSubmission(run({}, { taps: 'A'.repeat(120) }), e), null, 'long runs pack their taps as text');
  assert.equal(checkSubmission({ ...run(), replay: undefined }, e), 'replay needed');
  assert.equal(checkSubmission({ ...run(), replay: '{"v":1}' }, e), 'replay mismatch');
  assert.equal(checkSubmission(run({ score: 160 }), e), 'replay mismatch', 'another score');
  assert.equal(checkSubmission(run({ rev: 1 }), e), 'replay mismatch', 'a continue the replay does not have');
  assert.equal(checkSubmission(run({}, { taps: [1, 2, 3] }), e), 'replay mismatch', 'too few taps for the points');
  assert.equal(checkSubmission(run({ ticks: 2000 }), e), 'implausible');
});

test('a run sent late still counts for the day and week it was played in, if they are not over', async () => {
  const e = env();
  const noon = Date.UTC(2026, 11, 3, 12, 0, 0); // a Thursday
  const scopes = () => e.DB.raw.prepare('SELECT scope FROM best ORDER BY scope').all().map((r) => r.scope);
  assert.equal((await post(e, body({ late: 1, at: noon - 3_600_000 }), noon)).status, 200);
  assert.deepEqual(scopes(), ['all', 'day', 'week']);
  e.DB.raw.exec('DELETE FROM best');
  await post(e, body({ late: 1, at: noon - 86_400_000 }), noon);
  assert.deepEqual(scopes(), ['all', 'week'], 'yesterday: this week only');
  e.DB.raw.exec('DELETE FROM best');
  await post(e, body({ late: 1, at: noon - 7 * 86_400_000 }), noon);
  assert.deepEqual(scopes(), ['all'], 'last week');
  e.DB.raw.exec('DELETE FROM best');
  await post(e, body({ late: 1, at: noon + 86_400_000 }), noon);
  assert.deepEqual(scopes(), ['all'], 'a time in the future is not believed');
  assert.equal(checkSubmission(body({ at: 'x' }), e), 'bad at');
});
