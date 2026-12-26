# ArcSkip — Phase 4: ads, Play Games, anti-cheat replay validator

Native Kotlin. The simulation is plain JVM code shared by the phone and the replay validator. Phase 3 added everything
that adapts to the window; Phase 4 adds money, boards and the server that re-runs every ranked run — and keeps all of
it structurally unable to touch the physics. The sim is now `SIM_VERSION s13`: s2 changed the scoring rule below, s3 changed planet placement (a zig-zag around the middle of the corridor), s4 added planetary gravity in flight (the host planet and the next four pull the thrown orb, so paths curve), s5 added spin (about 30% of the orbit's rotation carries into the throw and keeps turning its heading the same way, fading over about a second), s6 stretched difficulty to ten levels (score thresholds 0, 10, 25, 50, 80, 120, 170, 230, 300, 400; level 10 is endless), s7 cut that spin by 15% (about 25.5% of the orbit's rotation), s8 grew the game to fifty sectors in five worlds of ten (sector 50 starts at 2,720 points), raised the run cap to 45 minutes, allowed up to three continues per run, and added three-armed rotors (world 3), twin comets (world 4) and third hazards (world 5). s13 eased the climb: bigger, slower rings, fewer and smaller asteroids, a 120 degree gap in debris rings (was 70), thinner asteroid belts, and earlier sector starts (0, 10, 25, 40, 60, 80, 105, 135, 165, 200; sector 11 at 230 and sector 50 at 2,520 points). Scores and replays from older sim versions are not accepted. A per-phase status table is in `docs/feature-status.md`.

**Building on GitHub:** `.github/workflows/build-apk.yml` (debug and signed release APK) and `.github/workflows/build-google-play.yml` (signed App Bundle, optional upload to Google Play). Secrets and one-time Play setup are in [`docs/ci.md`](docs/ci.md). *Build APK* has run on GitHub (tests, debug APK, and a release APK and App Bundle signed with a throwaway key all pass); *Build for Google Play* has not run, because it needs your keystore and Play secrets.

**Start with "Phase 4" at the end of this file** for the new modules, the server, the build properties and the list of
things that were not verified. Sections up to "What was and was not verified" describe Phases 1 to 3.

## Layout

| Path | What it is |
| --- | --- |
| `core/sim-core` | The deterministic sim. Depends on nothing. Placement changed in `s3` (planets zig-zag around the centre and always step back toward it when far out). Scoring changed in `s2`: points are awarded only when the orb locks onto a planet (1, or 3 for a skip, doubled in Fever). Near-misses, sweet spots and comets still play their effects but add no points. |
| `core/replay` | `ReplayData`, canonical JSON, seed ids, `ReplayVerifier` (the server re-run). |
| `engine/loop` | `FixedStepRunner`, `TapLatch`, `Stepper` / `GameSession` (one runner drives one sim or two), lock-free `InputQueue`. |
| `adaptive/layout` | **Pure JVM, compiled with an empty classpath.** `LayoutPlanner` (window + insets + folds + hand → `LayoutPlan`), `ViewTransform`, `HingeGuard`, `ResumeGate` (pause and 3 s countdown), `TapRouter`, `KeyMap`. |
| `adaptive/posture` | Android: `PostureObserver` (Jetpack WindowManager + cutout insets → plan), `InputBridge` (touch, multi-touch, keyboard, gamepad), `WindowSetup` (edge-to-edge, cutouts), `KeyAudit`. |
| `feature/hudcore` | Pure JVM: what the HUD shows (`HudMath`, `MultiplierHistory`, `HudDataSource`). |
| `feature/hud` | Android: Canvas `HudRenderer` (score, buttons, docked panels, tabletop deck and launch pad, overlays). |
| `feature/splitorbit` | Pure JVM: `DuelMatch` (two sims, same seed, lockstep), `DuelSession`, winner rules. |
| `engine/host` | **Pure JVM `GameHost`**: everything the game thread decides per frame (commands, plan swaps, pause/countdown, run lifecycle, Solo/Split-Orbit). Tested on a desktop. |
| `engine/render`, `app` | Android: `WorldRenderer` (ViewTransform matrix + clip + edge fade), `Starfield`, `GameSurfaceView` (thin: feeds `GameHost`, draws), `MainActivity`. |
| `tools/` | `golden` (bot, vectors), `testkit`, `android-stubs`, and the scripts below. |

## Run the checks

    tools/verify-offline.sh --android-typecheck     # needs only a JDK and a Gradle install (for its Kotlin jars)
    gradle verifySim                                 # same checks through Gradle (run `gradle wrapper` once first)
    tools/check-adaptive-deps.sh [--selftest]        # the fairness wall on its own

## The fairness lock, and how it is enforced

Every device plays the same 1080 x 1920 logical corridor, host planet 35% from the bottom. Only the starfield grows.

- `adaptive/layout` cannot import the sim: it is compiled with nothing on its classpath, and `check-adaptive-deps.sh`
  fails CI if anything under `adaptive/**` mentions the sim, replay or engine, or if the sim side mentions `adaptive`.
- The sim is never told the screen size. `WorldRenderer` converts sim units to logical units (`lx = x/65536`,
  `ly = 1248 - y/65536`) and hands the rest to one `ViewTransform` matrix. Objects beyond the window fade out over 96 units.
- A fold, rotation or resize only produces a new `LayoutPlan`. A *significant* change during a live run stops the sim
  for a 3-second countdown (the tick count, and so the replay, does not move). Nothing restarts the Activity.

## Window behaviour

| Window | Play area | Docks | Taps |
| --- | --- | --- | --- |
| Phone | Fixed corridor, centred, HUD below cutouts | Mission chip | Lower 75% of the safe area |
| Tablet / large window | Centred corridor | Missions, Multiplier graph, Rank ticker in the side margins | Whole window |
| Foldable, flat or book | Corridor on the pane chosen by `hand`; never crosses a hinge | Docks on the other pane | Whole window |
| Tabletop / flex (half-open, horizontal fold) | Top half | Telemetry deck + launch pad (haptic) on the bottom half | Whole window |
| Split-Orbit (tablets, unfolded foldables; shortest side >= 600 dp) | Two corridors, same seed | Scoreboard | Left half = P1, right half = P2 |

Controls: touch (multi-touch); Space / Enter / numpad Enter / D-pad centre / any gamepad face button taps in solo;
Esc, P, Back, Start/Select/Mode pause. Split-Orbit: A or Left Shift = P1, L or Right Shift = P2, gamepads assigned by
first press. The hand preference is the `hand` string (`left` or `right`) in the `arcskip` SharedPreferences until the
settings screen exists.

## Rules that keep it deterministic

- No `Float`, `Double`, `kotlin.math`, `System.*`, hash collections or shuffle in sim-core; CI scans for them.
- Time is a tick counter. The wall clock only decides how many ticks run.
- Changing any sim-core source, `Tuning` or a table needs a new `Tuning.SIM_VERSION`, regenerated golden vectors
  and `tools/version-gate.sh --update`. Phase 3 changed none of them.
- A duel is two independent sims: each side's tap log is a valid solo replay. Duels are never uploaded.

## What was and was not verified

| Verified here (JVM 21, Kotlin 2.0.21) | Not verified |
| --- | --- |
| 43 sim, 13 loop, 12 integration tests; 10 golden vectors in a fresh JVM (unchanged) | Gradle build: the sandbox could not download the Kotlin plugin. (Since then it has run on GitHub Actions; see `docs/ci.md`.) |
| 35 layout tests (134k checks): six worked examples from the design doc, every posture, 40,000 fuzzed windows and folds with the hinge guard | Android build and run: no SDK. The shell is type-checked against hand-written stubs only |
| 10 Split-Orbit tests, 7 HUD tests, 15 `GameHost` tests (11 behaviours mutation-tested) | Real fold, tabletop and hinge geometry from `androidx.window`, and the 3-second countdown on a device |
| 0 bytes allocated per frame in `GameHost` and per tick in both sims, in steady state | Key code values: 9 are confirmed against NDK and docs listings, the rest follow the platform's alphabet and numpad blocks; `KeyAudit` checks all 17 at startup (it throws in debuggable builds) |
| The adaptive wall scanner, with a self-test that catches 7 kinds of violation | Frame pacing, battery and the look of the HUD on real screens |

Provisional numbers: every value in `LayoutTuning` is a first guess to be tuned on devices. The docked tablet panels now read real mission progress and the rank line (`LiveHud` in `Services.kt`). (The menu, settings, shop and ranks screens now exist: see "Screens, ads, shop and the public leaderboard".)

---

# Phase 4

## New modules

| Path | Kind | What it is |
| --- | --- | --- |
| `core/policy` | pure, empty classpath | Decision engines: Second Chance Revive, interstitial pacing, banner placement, Daily attempts, 2x Star Shards, skin trial, and the `AdGate` state they share. |
| `core/wire` | pure, empty classpath | Everything both ends must agree on: upload/response JSON, score packing, receipt tags, run ids, signed seed manifests. |
| `integrity/core` | pure | Play Integrity client logic: request hash, token cache, retry, what to send when no token exists. |
| `monetization/core` | pure, sees `policy` only | `AdProvider` contract, order-independent reward sessions, `AdCoordinator`, `PurchaseCoordinator` (grant, save, acknowledge), entitlement ledger. |
| `boards/core` | pure, sees `wire` + `integrity/core` | `RunRecorder`, `UploadPlanner`, file-backed outbox, worker with backoff, `SessionManager`, `HttpUploadTransport`, `HttpLogin`. |
| `monetization/android` | Android | `AdMobProvider` (Google AdMob, Next-Gen SDK), `AdConsent` (Google's consent message), `PlayBilling` (Play Billing Library 8), `BillingCodeAudit`. |
| `integrity/android` | Android | `PlayIntegrityPort` (standard requests). |
| `boards/android` | Android | `PlayGamesPort` (Play Games Services v2: sign-in, server auth code, score submit, receipt tags). |
| `backend/validator` | pure | `ValidationService` (the server pipeline), exact re-run through `ReplayVerifier`, behavioural flags, shadow-ban book, Daily attempts, integrity decode. |
| `backend/boards` | pure | Redis-shaped board store (in-memory behind a port), rivals, weekly league pods and settlement, receipts audit. |
| `backend/server` | JVM app | JDK `HttpServer` wiring: `POST /v1/login`, `POST /v1/runs`, `POST /v1/runs/{id}/receipt`, `GET /v1/daily/{seed}/standing`, `GET /v1/league/standing`, `GET /v1/manifest/{seed}`, `GET /v1/ads/reward` (ad network callback). |

`app/Services.kt` builds all of the above and `MainActivity` drives its lifecycle.

## Screens, ads, shop and the public leaderboard

Every screen outside the game is `app/.../ui` (plain Android views over the game surface; no Compose; five tabs at the bottom: Missions, Locker, Home, Ranks, Shop; colours, fonts and shapes in `Theme.kt` and `Ui.kt`): Home, Ranks, Shop, Settings, How to
play, Pause, Game Over, and the progression screens (Daily Seed, Missions, Locker, and the weekly league card on Ranks). They only talk to the app through `UiLayer.Host`, which `MainActivity` implements by calling `GameSurfaceView`
and `Services`.

| Feature | Where it shows | How it is decided |
| --- | --- | --- |
| Continue (watch a video, keep the run) | Game Over, once per run | the game holds the death open while `ReviveOfferPolicy` and "a rewarded ad is loaded" both say yes; leaving the card settles it |
| Full-screen ad | when leaving Game Over, after 3 runs and 90 s of play | `InterstitialPolicy`; never after Pro, never in a duel |
| Banner | Home and the other menu screens | `BannerPolicy`; never in play. A fixed 320 x 50 banner in `BannerSlot`; the menu screens always leave that room |
| ArcSkip Pro / Founder's pack / Rubies | Shop | Play Billing; products `remove_forced_ads` (Pro: no ads, +25% shards, Run Report, Flight Log), `founders_pack` (Crown orb, Flame trail, Dusk palette, crest, join date, gold line on the board), `rubies_*` (consumable) |
| Global leaderboard | Ranks (Today / Week / All time) | `GET /api/leaderboard`, `POST /api/score` of `cloudflare/leaderboard` (a Cloudflare Worker + D1); Founders are drawn gold, verified by the Worker against Google Play; scores of a run played offline wait in a SQLite book on the phone (`ScoreDb`) and are sent later |

| Daily Seed | Daily | `DailyAttemptPolicy`: first run free, extra attempts by rewarded video (max per day), practice any time; same planets for everyone that UTC day |
| Missions, Star Shards | Missions | `Missions.forDay(utcDay)`; a finished mission is claimed once, optionally doubled by a video (`ShardBoostPolicy`); each run earns 1 shard per 10 points |
| Skins | Locker | `Catalog` + `Economy`: unlock with shards, equip, 3-run trial by video; Founder's items come with the pack; tints are renderer-only |
| Weekly league | Ranks (top card) | `GET /v1/league/standing`; "not connected" until `ARCSKIP_BASE_URL` is set |
| Sound | everywhere | `AudioSynth` (pure maths, no audio files) played by `GameAudio`; layers join at score 10 / 25 / 50; Settings has Sound and Music switches |
| Best marker | in play | a gold dashed ring and BEST tag on the planet where your best run ended (free play, or per Daily seed) |

**Daily Seed runs stay on the device.** The phone derives the Daily seed itself (`Seeds.dailyForDevelopment`), but the real server derives it
from a secret and would reject (and strike) such a run, so Daily runs are never uploaded. An online Daily board needs a client for the signed
seed manifest (`GET /v1/manifest/{seed}`), which is not built yet. The profile (shards, missions, skins, attempts) is plain text from
`ProfileCodec` in the app's private storage; there is no cloud copy.

**Test mode.** A debug build shows clearly labelled TEST ads (`PreviewAds.kt`), simulates
purchases on the device (no money is charged) and shows sample leaderboard rows when no `ARCSKIP_LEADERBOARD_URL` is set. A release build
never does any of this: its ads come from AdMob, and purchases always go through Google Play.

**The public leaderboard is not the verified one.** The Worker checks plausibility (score against run length, a known sim version, rate
limits, a name filter) and stores each player's best replay for a later validator job; it does not re-simulate. The verified path stays
`/v1/runs` plus Play Games. Deploy steps: `cloudflare/leaderboard/README.md`.

**Camera.** The sim re-bases every planet when the orb locks on; the renderer hides that with a spring-eased camera and short-lived ghost
copies of the planets that were left behind, and parallax layers (`Starfield`) scroll with it. This is renderer-only; the sim is not told.

## The walls

`tools/check-walls.sh` (with `--selftest`) fails CI when a module imports or depends on something outside its row in the
table at the top of that script. In short: policy, wire and the `*:core` modules compile without Android or any SDK; money,
integrity and board code never sees the sim and the sim never sees them; the validator sees only sim-core, replay and wire.
`tools/check-adaptive-deps.sh` still guards the fairness lock. Both run inside `verify-offline.sh`.

## Run the checks

    tools/verify-offline.sh --android-typecheck     # 32 source sets, every suite, both wall scanners, the Android type-check
    gradle verifySim                                 # the same checks through Gradle (not run here: see below)

Server for local development (in-memory, one process, `--dev-trust` accepts `dev:<requestHash>` integrity tokens and
`dev:<id>` login codes; never use it in production): `gradle :backend:server:run --args=--dev-trust`. Environment:
`ARCSKIP_PORT`, `ARCSKIP_PACKAGE`, `ARCSKIP_DAILY_SECRET`, `ARCSKIP_RECEIPT_SECRET`, `ARCSKIP_SESSION_SECRET`,
`ARCSKIP_EVENT_KEY`, and `ARCSKIP_GOOGLE_ACCESS_TOKEN` for the Play Integrity decode.

## Build properties (`gradle.properties` or `-P`)

`arcskip.baseUrl`, `arcskip.admobRewardedUnit`, `arcskip.admobInterstitialUnit`, `arcskip.admobBannerUnit`,
`arcskip.pgsAppId`, `arcskip.pgsServerClientId`, `arcskip.pgsBoardAllTime`, `arcskip.pgsBoardDaily`,
`arcskip.integrityCloudProject`, `arcskip.admobAppId`. They become `BuildConfig` fields and manifest placeholders; empty
values build, but the matching service stays off. The AdMob ids are the exception: empty means ArcSkip's own ids, which are written in
`app/build.gradle.kts` (they are public, every installed copy carries them). A debug build never loads real ads, because testing with them can
get the AdMob account suspended; `-Parcskip.sampleAds=true` makes it load Google's sample ads through the real SDK.

## How a run reaches a board

1. `GameSurfaceView` emits a `FinishedRun` (mode, seed id, score, streak, ticks, canonical replay JSON).
2. `RunRecorder` decides: Daily always (score above 0); Free only if it ties or beats the personal best, at most 20 a day (UTC).
   The run id (a UUID) is made once, when the run is queued.
3. The outbox uploads with a Play Integrity token bound to the request hash. A confirmed accept marks the server board done;
   a failure retries with backoff while the app is in the foreground.
4. The server checks, in order: rate limit, size and JSON, run id, idempotency, client and build, span, request hash, seed
   window, mode and seed, Daily attempts, integrity, then re-runs the whole replay at 120 Hz and compares score, streak and
   end state. A mismatch is INVALID and costs a strike; enough strikes quietly shadow the player (their runs are accepted,
   shown only to them, and answered with a decoy receipt). The reply carries a signed receipt that goes into the Play Games
   score as a tag, so a later audit can tell a genuine submission from a forged one.
5. Rewarded ads grant extra Daily attempts through the ad network's server callback (`GET /v1/ads/reward`); the phone never
   decides that an attempt was earned.

## Not verified, and not built

| Verified here (JVM 21, Kotlin 2.0.21) | Not verified or not built |
| --- | --- |
| Every earlier suite, unchanged: sim 43 tests, loop 13, integration 12, layout 35, HUD 7, Split-Orbit 10, host 15; 10 golden vectors | Running on a device or emulator. Gradle and the Android build now run on GitHub Actions (the adapters compile against the real SDKs there), but no ad, purchase, sign-in or integrity call has ever executed |
| Phase 4 suites: policy 14 tests / 117 checks, wire 8 / 62, integrity 5 / 30, monetization 16 / 140, boards 16 / 149, validator 24 / 411, boards backend 13 / 217, server 13 / 178 (109 tests, 1,304 checks) | No real ad, billing, Play Games or Play Integrity call has ever run. The first GitHub build confirmed the library versions resolve and found three wrong names in the adapters (fixed). Still unconfirmed at run time: AdMob start-up, the PGS `submitScoreImmediate` signature, the behaviour of every SDK call |
| Server over real HTTP in tests, using the phone's own `HttpUploadTransport` and `HttpLogin` | Production storage (Postgres, Redis), the production Play Games auth-code exchanger, Google OAuth for the Integrity decode, and server-side purchase verification are not implemented |
| 12 deliberate mutants of key behaviours, all caught by a suite | Behavioural heuristics are provisional and uncalibrated; deterministic and jittered bots are **not** flagged by them (only crude automation is). Only the exact re-run is strong |
| Validation cost: 30 replays averaging 4,091 ticks (about 34 s of play) took a mean 0.82 ms, p95 2.05 ms, max 2.91 ms each on this sandbox's CPU; a test asserts a mean under 100 ms. Longer runs and a production CPU will differ | Duplicate-replay memory and sink redelivery are in memory only; late uploads miss the league cutoff (Sunday 23:59:00) |
| | Free-play all-time board can be ground by choosing free seeds; Daily is the fair board |
| | Billing 8.x is used; 9.x exists. Upgrade before 8.x is retired. |
| | Background retries run only while the app is in the foreground (no WorkManager; Play Games needs an Activity) |

Provisional numbers (policy limits, strike weights, grace days, behavioural thresholds, receipt lifetime) are first guesses
to be tuned with real data; they live in the config classes (`TrustConfig`, `ServiceConfig`, `PolicyConfig`, `BehaviourConfig`), not scattered through the code.

## Website

`docs/index.html` is the game's website, with its files in `docs/site/`. It is plain HTML, CSS and JavaScript with no build step. To look at
it locally: `python3 -m http.server -d docs`. Cloudflare builds it from `main` with `npx wrangler deploy`, using `wrangler.jsonc`, for
https://arcskip.codeavirata.in/. GitHub Pages also
serves `docs/` from `main`, for the privacy policy. `app-ads.txt` is the AdMob seller file and must match the one at https://codeavirata.in/app-ads.txt.
The demo in `docs/site/game.js` is a small copy of the sim with its `s13` numbers for sectors 1 to 5, limited to 40 points a run and 5 runs a day (`DEMO_SCORE`, `DEMO_RUNS`); it is not generated from `Tuning.kt`, so
update it by hand if those numbers change. When the game is public on Google Play, replace the "coming to Google Play" lines (`index.html` and `game.js`) with a link.
