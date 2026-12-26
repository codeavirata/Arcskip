// TEMPORARY, for the move between Cloudflare accounts (December 2026): takes the old server's tables in one request and puts them in this
// database, replacing what is there. It exists only while IMPORT_SHA256 (the SHA-256 of a one-time token held by the old account) is set.
// Everything is one D1 batch, so it happens completely or not at all. Remove this file and the variable after the move.

import { sha256Hex } from './wallet.js';

export const TABLES = {
  best: ['scope', 'period', 'player', 'name', 'score', 'streak', 'ts', 'assisted'],
  runs: ['player', 'score', 'ticks', 'sim', 'seed', 'build', 'replay', 'ts', 'verified'],
  feedback: ['id', 'player', 'stars', 'comment', 'build', 'ts'],
  wallet: ['player', 'key', 'rubies', 'created'],
  ledger: ['player', 'ref', 'kind', 'delta', 'day', 'order_id', 'ts'],
  nonces: ['player', 'nonce', 'ts'],
  founders: ['order_id', 'player', 'token', 'since', 'checked'],
};

const answer = (status, body) => new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json', 'cache-control': 'no-store' } });

export async function importTables(request, env) {
  const token = request.headers.get('x-import') || '';
  if (!/^[0-9a-f]{64}$/.test(env.IMPORT_SHA256 || '') || token.length < 32 || (await sha256Hex(token)) !== env.IMPORT_SHA256) return answer(404, { error: 'not found' });
  const data = await request.json();
  const names = Object.keys(TABLES);
  if (!names.every((t) => Array.isArray(data[t]))) return answer(400, { ok: false, error: 'missing table' });
  const stmts = [];
  for (const t of names) {
    const cols = TABLES[t];
    stmts.push(env.DB.prepare(`DELETE FROM ${t}`));
    stmts.push(env.DB.prepare(`INSERT INTO ${t} (${cols.join(', ')}) SELECT ${cols.map((c) => `json_extract(value, '$.${c}')`).join(', ')} FROM json_each(?)`).bind(JSON.stringify(data[t])));
  }
  await env.DB.batch(stmts);
  // what is now stored, for comparing with the old database
  const counts = {};
  for (const t of names) counts[t] = (await env.DB.prepare(`SELECT COUNT(*) AS c FROM ${t}`).first()).c;
  const hashes = {};
  for (const t of names) hashes[t] = await tableHash(env.DB, t);
  return answer(200, { ok: true, counts, hashes });
}

/** A fingerprint of every value in a table, the same on both servers when the rows are the same. */
export async function tableHash(db, t) {
  const cols = TABLES[t];
  const rows = (await db.prepare(`SELECT ${cols.join(', ')} FROM ${t}`).all()).results || [];
  return sha256Hex(rows.map((r) => JSON.stringify(cols.map((c) => r[c]))).sort().join('\n'));
}
