-- ArcSkip public leaderboard. Run once:  npx wrangler d1 execute arcskip-leaderboard --remote --file=schema.sql

-- One row per player per period: the best score they set in it. scope is 'day', 'week' or 'all'; period is the UTC date of the day,
-- the UTC date of that week's Monday, or the word 'all'. Old day and week rows are simply never read again.
CREATE TABLE IF NOT EXISTS best (
  scope  TEXT    NOT NULL,
  period TEXT    NOT NULL,
  player TEXT    NOT NULL,
  name   TEXT    NOT NULL,
  score  INTEGER NOT NULL,
  streak INTEGER NOT NULL,
  ts     INTEGER NOT NULL,
  -- 1 when the run used a continue (a video or shards); the board marks those lines. An existing database needs:
  --   ALTER TABLE best ADD COLUMN assisted INTEGER NOT NULL DEFAULT 0;
  assisted INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (scope, period, player)
) WITHOUT ROWID;
CREATE INDEX IF NOT EXISTS best_rank ON best (scope, period, score DESC, ts ASC);

-- The replay of each player's best all-time run, kept so a stricter check can re-simulate it later. verified: 0 not checked, 1 ok, 2 failed.
CREATE TABLE IF NOT EXISTS runs (
  player   TEXT PRIMARY KEY,
  score    INTEGER NOT NULL,
  ticks    INTEGER NOT NULL,
  sim      TEXT    NOT NULL,
  seed     TEXT    NOT NULL,
  build    INTEGER NOT NULL,
  replay   TEXT,
  ts       INTEGER NOT NULL,
  verified INTEGER NOT NULL DEFAULT 0
) WITHOUT ROWID;

-- Fixed-window request counters for rate limiting.
CREATE TABLE IF NOT EXISTS hits (
  k      TEXT PRIMARY KEY,
  n      INTEGER NOT NULL,
  window INTEGER NOT NULL
) WITHOUT ROWID;

-- Private feedback from the in-app dialog (stars and a comment). Never shown to other players, never rewarded.
CREATE TABLE IF NOT EXISTS feedback (
  id      INTEGER PRIMARY KEY AUTOINCREMENT,
  player  TEXT    NOT NULL,
  stars   INTEGER NOT NULL,
  comment TEXT    NOT NULL,
  build   INTEGER NOT NULL,
  ts      INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS feedback_ts ON feedback (ts DESC);

-- Ruby wallet (see src/wallet.js). The balance is the server's; the key signs the player's requests; the ledger makes every operation
-- apply once; a Play order can pay only once.
CREATE TABLE IF NOT EXISTS wallet (
  player  TEXT PRIMARY KEY,
  key     TEXT    NOT NULL,
  rubies  INTEGER NOT NULL DEFAULT 0 CHECK (rubies >= 0),
  created INTEGER NOT NULL
) WITHOUT ROWID;
CREATE TABLE IF NOT EXISTS ledger (
  player   TEXT    NOT NULL,
  ref      TEXT    NOT NULL,
  kind     TEXT    NOT NULL,
  delta    INTEGER NOT NULL,
  day      INTEGER NOT NULL,
  order_id TEXT,
  ts       INTEGER NOT NULL,
  PRIMARY KEY (player, ref)
) WITHOUT ROWID;
CREATE UNIQUE INDEX IF NOT EXISTS ledger_order ON ledger (order_id) WHERE order_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ledger_day ON ledger (player, kind, day);
CREATE TABLE IF NOT EXISTS nonces (
  player TEXT    NOT NULL,
  nonce  TEXT    NOT NULL,
  ts     INTEGER NOT NULL,
  PRIMARY KEY (player, nonce)
) WITHOUT ROWID;

-- Founders: players whose Founder's Pack purchase the server verified with Google Play. The board shows them with a gold glow.
-- order_id is the Play order, so a reinstall (a new pilot id) takes the glow over from the old id; token is kept to re-check the order daily
-- (a refunded order is revoked). since is the day the order was first seen (ms).
CREATE TABLE IF NOT EXISTS founders (
  order_id TEXT PRIMARY KEY,
  player   TEXT NOT NULL UNIQUE,
  token    TEXT NOT NULL,
  since    INTEGER NOT NULL,
  checked  INTEGER NOT NULL
) WITHOUT ROWID;
