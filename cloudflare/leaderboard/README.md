# ArcSkip leaderboard (Cloudflare Worker)

A small public leaderboard: three boards (today, this week, all time), one best score per pilot per board, a pilot's own rank, and
rate limiting. It runs on Cloudflare Workers with a D1 database; the free plan is plenty to start.

The game talks to it through `boards/core/.../PublicBoard.kt`. Until you set the address, the in-app Ranks screen shows "no leaderboard
server connected" (and, in the test build, clearly marked sample rows so you can review the design).

## Where it runs

At `https://arcskip.codeavirata.in/api/...`, in the Cloudflare account that holds codeavirata.in. The website uses the same address; a route
sends only `/api/` here. Cloudflare builds this folder from GitHub (`npx wrangler deploy`, root directory `cloudflare/leaderboard`) on every
push to `main`, so a merge is a release. The two Google secrets (below) live only in Cloudflare; a release never touches them.

The first address, `arcskip-leaderboard.gandhar-amitsingh.workers.dev`, is built into older copies of the game and passes calls on to this one:
see `../old-address`.

The game's build takes the address from the GitHub setting `ARCSKIP_LEADERBOARD_URL` (Settings, Secrets and variables, Actions; no trailing
slash, no `/api`). Check the server with `curl https://arcskip.codeavirata.in/api/health`.

To set it up from nothing in another account: `wrangler d1 create arcskip-leaderboard`, put the id in `wrangler.jsonc`,
`wrangler d1 execute arcskip-leaderboard --remote --file=schema.sql`, `wrangler deploy`.

## The API

| Call | Purpose |
| --- | --- |
| `GET /api/leaderboard?scope=day\|week\|all&limit=50&player=ID` | top rows `{rank,name,score,founder?}`, `me` (the player's own row and rank, or null) and `total`. `founder: true` is set only for a pilot whose Founder's Pack the Worker verified with Google Play (see below) |
| `POST /api/score` | `{player,name,score,streak,ticks,sim,seed,build,replay,late?,at?}`; keeps the best score per player per board. `late: 1` marks a run that waited on the phone for a connection and `at` when it was played: it counts for the day and the week only if they are not over. From 100 points on a replay that agrees with the score is required |
| `GET /api/leaderboard?...&board=assisted` | the Assisted board: runs that used a continue (`rev` > 0). The main board holds only runs without one |
| `POST /api/wallet/register`, `POST /api/wallet/sync` | the Ruby wallet (below) |
| `GET /api/health` | `{"ok":true}` |

Day and week boards use UTC (a week starts on Monday). Ties go to whoever got the score first.

## What it does and does not protect against

It checks every field's shape, accepts only simulation versions listed in `SIM_VERSIONS` (keep it in step with `Tuning.SIM_VERSION`
when you ship a new sim), refuses scores that are impossible for the number of ticks the run lasted, checks from 100 points on that the replay tells the same story
(score, length, streak, seed, continues, enough taps), limits requests per player and per
address, and filters pilot names (`BLOCKED_WORDS`).

It does **not** re-play the run, because the game's simulation is Kotlin and cannot run inside a Worker. So a determined cheater who
reads the protocol can still post a high but plausible score. Each player's best replay is stored in the `runs` table so that the
validator in `backend/validator` (which does re-simulate) can check the top of the board in a scheduled job; set `runs.verified` and
delete the rows that fail. Until you add that job, treat this board as casual, and keep prizes off it.

## Tests

`node --test test/*.test.mjs` (Node 22.5 or newer). They run the Worker against an in-memory SQLite that stands in for D1.

## The Ruby wallet (server-held balance)

Rubies are money-adjacent, so the **server** holds the balance (`src/wallet.js`); the phone mirrors it and replaces its copy with the
server's number after each sync. What that gives you:

* **No Rubies out of thin air.** The server only adds Rubies for (a) a Google Play purchase it verified itself with the Android Publisher
  API, using the pack table in `PACKS`, (b) a free reward from a fixed list whose size the *server* knows (the app sends the reward's name,
  never an amount), (c) at most two shard exchanges a day, (d) once per player, the Rubies the phone already held when the check was turned on
  (at most 3000, and only until `WALLET_OPEN_UNTIL`). A Play order can pay once, whatever player or token it arrives with.
* **Signed, fresh, single-use requests.** Each `sync` carries `x-ts`, `x-nonce` and `x-sig` = HMAC-SHA256 over method, path, time, nonce and the
  body's SHA-256, keyed with a 256-bit key issued once at registration. A proxy (Burp, a man in the middle) that edits the body breaks the
  signature; one that replays a request finds the nonce already used; a request kept for later is older than 5 minutes.
* **Every operation applies once.** Operations have ids; a retry after a dropped connection never pays or charges twice, and the balance can
  never go below zero even when two requests race.
* **Pinned connection.** The app accepts the server only when the normal certificate check passes *and* a certificate in the chain has a public
  key listed in `arcskip.leaderboardPins` (see below). Without that, a proxy whose certificate the phone was made to trust could read the key.

### The Founder's glow

A pilot who bought the Founder's Pack is drawn in gold on every player's board. The phone sends one wallet operation,
`{"k":"founder","product":"founders_pack","token":<Play purchase token>}`; the Worker asks Google (the same Android Publisher call as for a
Ruby pack) and, only if Google says the purchase is paid, stores the order in `founders`. The app never says "I am a Founder": a modified
app cannot make itself gold, because the Worker needs a token that Google confirms. One order belongs to one pilot (a reinstall that
claims it again moves it). A scheduled run (`[triggers] crons` in `wrangler.jsonc`, 03:17 UTC) asks Google again about each Founder not
checked for 20 hours and removes the glow only when Google says the purchase was **cancelled or refunded**; an outage of Google's API
changes nothing. Without the Play service account (step 2 below) the claim is answered `wallet off`: nobody is gold on other phones, and a
Founder still sees their own line gold on their own device.

### Turn it on

1. In Google Cloud, create a service account, enable the **Google Play Android Developer API**, and in Play Console, Users and permissions,
   invite the service account's e-mail with permission to **view financial data** and **manage orders**.
2. Set the Worker's secrets (never commit them): `wrangler secret put PLAY_SA_EMAIL`, `wrangler secret put PLAY_SA_KEY` (the `private_key`
   field of the JSON key, with its `\n` line breaks), and set `PLAY_PACKAGE` to `app.arcskip` (a plain variable in `wrangler.jsonc` is fine).
   **First deploy this version of the Worker and release an app that has the hand-over.** Until
   then packs were credited on the phone only; the hand-over passes them to the server once. Set `WALLET_OPEN_UNTIL` to about two months ahead.
   Older apps are told the wallet is off, so they keep their own Rubies.
3. Re-run `schema.sql` (it adds `wallet`, `ledger`, `nonces` and `founders`).
4. Pin the certificate. Run `tools/print-pins.sh <your-worker-host>` on a normal network; it prints the pin of every certificate in the chain.
   Put the leaf's pin **and** the issuing CA's pin (comma separated) in the GitHub variable `ARCSKIP_LEADERBOARD_PINS`, then rebuild. Keep the CA
   pin as the backup: a routine certificate renewal then does not lock installed apps out. If you leave it empty the app uses system trust only.

If Google gives no verdict on a purchase (401 or 403 when the service account may not see orders, 429, 5xx, a bad key, an outage), the claim is
answered `try later`, not `not paid`: the phone keeps the purchase and claims it again. The Worker's log then says which status Google gave.
Google refunds a purchase that is not acknowledged within three days, so look into it quickly.

Until step 2 is done the Worker answers `play: false`, the app keeps its Rubies locally exactly as before, and a purchase is credited on the
phone. The moment the Worker can verify purchases the phone starts taking the server's balance.

### What it cannot do

A phone that is rooted and instrumented can read the signing key out of the app and then spend its **own** balance in ways the app would not
offer, or unlock cosmetics locally before the next sync corrects the balance. It still cannot create Rubies. Closing that last gap needs the
server to also own what was unlocked, and a Play Integrity check on the registration call; both are the next steps if cheating shows up.
A reinstall starts a new pilot id, so Rubies bought before it stay with the old id until the account is linked to Play Games (not built).
