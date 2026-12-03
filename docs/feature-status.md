# ArcSkip: what each phase planned, and what the app does today

Checked against the code on 2026-12-03 (sim `s3`). **Done** = works in the app a player can open. **Code only** = written and tested, but no screen, key or server uses it yet. **Not built** = does not exist.

## Phase 1: architecture and design

| Planned | Status | Note |
| --- | --- | --- |
| Deterministic sim, fixed-point maths, 120 Hz fixed step | Done | Every run uses it |
| Fairness lock (sim never sees the screen; devices differ only by a view transform) | Done | Enforced by `check-adaptive-deps.sh` |
| Tap-log replay format and canonical encoding | Done | Each run produces one |
| Golden vectors, version gate, forbidden-API scan | Done | CI and `verify-offline.sh` |
| Policy engines: revive, interstitial, banner | Done | Wired to screens in the UI overhaul |
| Policy engines: extra Daily attempt, 2x Star Shards, skin trial | Code only | No screen asks for them |
| Player profile (DataStore + Room, merge rules, economy ledger) | Not built | Only a few values in SharedPreferences |
| Adaptive audio (4 looping stems) | Not built | The game has no sound |
| OpenGL ES 3.0 neon renderer with bloom | Not built | Canvas renderer is used; it now has layered space scene and a smooth camera |
| Compose menus | Done differently | Android views instead of Compose |
| Backend topology (server, jobs, abuse handling) | Code only | Runs in tests; not deployed, in-memory storage |

## Phase 2: core physics and escalation

| Planned | Status | Note |
| --- | --- | --- |
| Orbit with shrinking ring, release, flight, capture | Done | |
| Standard / skip scoring, streak, Fever | Done | `s2`: points only when you lock onto a planet |
| Sweet Spot, Near-Miss, comet ride | Done (effects) | `s2`: no longer add points |
| Asteroids, gravity wells, comets | Done | |
| Drifting and pulsing planets, difficulty tiers | Done | |
| World generation | Done | `s3`: planets zig-zag around the centre instead of drifting to one side |
| Revive (one per run, shield) | Done | Continue button after a rewarded ad |
| Hit-stop and slow-mo | Done | |
| 72,000-tick run cap | Done | |
| Replay recorder, golden vectors, FixedStepRunner, TapLatch | Done | |
| Personal-best ghost marker | Not built | |

## Phase 3: foldables, tablets, Split-Orbit

| Planned | Status | Note |
| --- | --- | --- |
| Posture observer, layout planner, hinge guard, view transform | Done | Cannot be exercised on a plain phone; tested in unit tests and the tablet emulator |
| Tablet docked panels | Done, placeholder data | Mission and Rank panels still show sample numbers |
| Tabletop launch pad | Done | Foldable only |
| Split-Orbit Duel | Done | Needs a 600 dp wide window |
| Keyboard and gamepad input | Done | |
| Predictive back, 3-second resume countdown | Done | |
| Left/right hand setting | Done | In Settings |
| Menu and settings screens | Done | New in the UI overhaul |

## Phase 4: ads, Play Games, anti-cheat

| Planned | Status | Note |
| --- | --- | --- |
| Revive ad, interstitial, banner | Done | Labelled TEST ads in a debug build; real ads need the ad network keys |
| Remove Ads and Founder's Pack (Play Billing) | Done | Real purchases need the two products in Play Console; debug build simulates them |
| Play Games leaderboard and receipt tags | Code only | Needs the Play Games IDs; Ranks has a "Google Play Games" button once set |
| Upload outbox | Done, idle | Needs `ARCSKIP_BASE_URL` |
| Play Integrity client | Code only | Needs the Cloud project number |
| Replay validator and server | Code only | Production storage and Play sign-in exchange are not built |
| Weekly league (pods, settlement) | Code only | No screen |
| Daily Seed and Daily attempts | Code only | No Daily picker screen; the app plays free runs only |
| Missions and Star Shards | Code only | No screen |
| Skins, trails, palettes | Code only | Founder's cosmetics are granted but there is no collection or equip screen |
| Global leaderboard (Today / Week / All time) | Done | Added later; Cloudflare Worker in `cloudflare/leaderboard`, needs deploying |
