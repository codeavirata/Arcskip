# ArcSkip leaderboard (Cloudflare Worker)

A small public leaderboard: three boards (today, this week, all time), one best score per pilot per board, a pilot's own rank, and
rate limiting. It runs on Cloudflare Workers with a D1 database; the free plan is plenty to start.

The game talks to it through `boards/core/.../PublicBoard.kt`. Until you set the address, the in-app Ranks screen shows "no leaderboard
server connected" (and, in the test build, clearly marked sample rows so you can review the design).

## Deploy (about 10 minutes, once)

1. Install the CLI and sign in: `npm install -g wrangler` then `wrangler login`.
2. Create the database: `wrangler d1 create arcskip-leaderboard`. Copy the `database_id` it prints into `wrangler.toml`.
3. Create the tables: `wrangler d1 execute arcskip-leaderboard --remote --file=schema.sql`.
4. Publish: `wrangler deploy`. It prints the address, like `https://arcskip-leaderboard.<you>.workers.dev`.
5. Tell the build: in GitHub, Settings, Secrets and variables, Actions, add `ARCSKIP_LEADERBOARD_URL` with that address (no trailing slash),
   then run **Build APK** again. Check it first with `curl https://.../api/health`.

## The API

| Call | Purpose |
| --- | --- |
| `GET /api/leaderboard?scope=day\|week\|all&limit=50&player=ID` | top rows `{rank,name,score}`, `me` (the player's own row and rank, or null) and `total` |
| `POST /api/score` | `{player,name,score,streak,ticks,sim,seed,build,replay}`; keeps the best score per player per board |
| `GET /api/health` | `{"ok":true}` |

Day and week boards use UTC (a week starts on Monday). Ties go to whoever got the score first.

## What it does and does not protect against

It checks every field's shape, accepts only simulation versions listed in `SIM_VERSIONS` (keep it in step with `Tuning.SIM_VERSION`
when you ship a new sim), refuses scores that are impossible for the number of ticks the run lasted, limits requests per player and per
address, and filters pilot names (`BLOCKED_WORDS`).

It does **not** re-play the run, because the game's simulation is Kotlin and cannot run inside a Worker. So a determined cheater who
reads the protocol can still post a high but plausible score. Each player's best replay is stored in the `runs` table so that the
validator in `backend/validator` (which does re-simulate) can check the top of the board in a scheduled job; set `runs.verified` and
delete the rows that fail. Until you add that job, treat this board as casual, and keep prizes off it.

## Tests

`node --test test/worker.test.mjs` (Node 22.5 or newer). They run the Worker against an in-memory SQLite that stands in for D1.
