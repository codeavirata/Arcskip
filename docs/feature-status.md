# ArcSkip: what each phase planned, and what the app does today

Checked against the code on 2026-12-03 (sim `s12`). **Done** = works in the app a player can open. **Code only** = written and tested, but no screen, key or server uses it yet. **Not built** = does not exist.

## Phase 1: architecture and design

| Planned | Status | Note |
| --- | --- | --- |
| Deterministic sim, fixed-point maths, 120 Hz fixed step | Done | Every run uses it |
| Fairness lock (sim never sees the screen; devices differ only by a view transform) | Done | Enforced by `check-adaptive-deps.sh` |
| Tap-log replay format and canonical encoding | Done | Each run produces one |
| Golden vectors, version gate, forbidden-API scan | Done | CI and `verify-offline.sh` |
| Policy engines: revive, interstitial, banner | Done | Wired to screens in the UI overhaul |
| Policy engines: extra Daily attempt, 2x Star Shards, skin trial | Done | Daily screen, Missions screen and Locker use them (rewarded video) |
| Player profile (economy ledger, shards, missions, skins, Daily attempts, best markers) | Done, on this device | Pure `ProfileCodec` text kept in app storage. Not DataStore/Room, and no cloud merge yet |
| Adaptive audio | Done, unheard by tests | Made from maths, no audio files: pad and bass, an arpeggio at score 10, drums at 25, a lead at 50, plus sound effects. Sound and Music switches in Settings. Checked by a signal test; the tune itself must be judged by ear |
| OpenGL ES 3.0 neon renderer with bloom | Not built | Canvas renderer is used; it has a layered space scene, a smooth camera and skin tints. A GL rewrite is a separate, large job |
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
| World generation | Done | `s3`: planets zig-zag around the centre instead of drifting to one side. `s4`: planets pull the thrown orb (curved, gravity-bent flight paths). `s5`: the orbit's rotation becomes spin that keeps bending the throw, and the orb visibly spins. `s6`: ten levels (was five): harder rings and spacing, a second hazard in a gap from level 6, faster and stronger hazards, a "LEVEL n" banner; level 10 never ends. `s7`: spin 15% weaker (25.5% of the orbit's rotation instead of 30%). `s8`: fifty sectors in five worlds of ten, three-armed rotors, twin comets, third hazards. `s9`: planets sit closer from sector 3 on and rings last longer, so the tap window (the stretch of an orbit in which a release captures the next planet) stays between about 170 and 230 ms in the middle sectors instead of falling to 50 ms; measured with a sim-forking oracle, not with real players. `s10`: the best-throw arc is aimed with the exact tangent (it was 12 degrees off) and follows the next planet, with 4 degrees of jitter instead of 35 and a measured 12 degree bias for the pull of the planet the orb leaves (a bot releasing at the arc centre now captures the next planet about 95 percent of the time, was about 65); asteroids, rotors and wells sit on the flight line instead of beside it; the distance between neighbouring planets is capped; continues are no longer limited to three (Rubies). `s11`: six new hazards for the high sectors, each in its own place so sectors 1 to 10 play exactly as in s10: asteroid belts (sector 11 on, drifting rock fields with a gap to slip through), hide-and-seek planets (21 on, a planet fades out while the orb flies and is back before it arrives), black holes (21 on, a dark disc that bends the flight and kills on the core), space pirates (31 on, a ship that fires along a telegraphed line), and from 41 all of them more often. A gap holds one of these or the ordinary hazards, never both. Measured with the autopilot bot at fixed tiers, belts and hide-and-seek gaps fail about 1.5 to 2 times as often as an ordinary gap, pirates about as often, holes less often `s12`: eighteen hazards in five worlds, each in the world where it belongs: asteroid field, debris ring (a band round a planet with a 70 degree gap), solar flare pulse, drift mine (world 1); orbital tether, gravity well, sweeping beacon, split gate (world 2); rotors, space pirates, EMP disruptor, ricochet shield (world 3); twin comets, ion storm corridor, phase barrier, magnetic repulsor (world 4); black holes and singularity cascades (world 5). Large hazards own their gap; the shield absorbs one hit except on a black hole core. The hazards are drawn as instrument symbols (a dark core, a 1.5 to 2 dp rim) and each one's drawn shape is its hit shape. The six loadouts (Neutron Star, Glowing Firewall, Valkyrie Interceptor, Sovereign Crown, Solar Eclipse, Quantum Prism) were already in `s13`: an easier climb: bigger and slower rings, fewer and smaller asteroids, a wider gap in debris rings (120 degrees), thinner belts, and sectors that start sooner. |
| Revive (shield) | Done | Continue button after a rewarded ad, or for Rubies; three a run at most, none in the Daily Seed. A run waiting for the answer is saved and recorded at the next start if the app is closed |
| Hit-stop and slow-mo | Done | |
| 324,000-tick (45 minute) run cap | Done | |
| Replay recorder, golden vectors, FixedStepRunner, TapLatch | Done | |
| Personal-best ghost marker | Done | A gold dashed ring and BEST tag on the planet where your best run ended (free play, and per Daily seed) |

## Phase 3: foldables, tablets, Split-Orbit

| Planned | Status | Note |
| --- | --- | --- |
| Posture observer, layout planner, hinge guard, view transform | Done | Cannot be exercised on a plain phone; tested in unit tests and the tablet emulator |
| Tablet docked panels | Done | Mission panel shows today's real missions and progress; rank line shows your leaderboard rank or best score |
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
| ArcSkip Pro (`remove_forced_ads`) | Done | One purchase. No banners or full-screen ads, +25% Star Shards on every finished run (`Economy.runShardsFor`), the Run Report after each run and the Flight Log on the Pilot card (`FlightLog`, counters on the device). Real purchases need the product in Play Console; debug build simulates them |
| Founder's Pack (`founders_pack`) | Done | One purchase, items you cannot buy with shards or Rubies: Founder Crown orb (style 7: gold sphere, turning halo, crown), Founder Flame trail, Founder Dusk palette, a gold Founder crest on the Pilot card, and the date you joined. On the Ranks board a Founder's line glows gold (breathing border, gold bar, a glint that sweeps across, a crown on the rank, sparks for the top three; still, at full glow, when system animations are off). Every player sees it once the Worker has verified the purchase with Google Play (needs the Play service account); until then only the Founder's own line is gold, on their own device |
| Rubies | Done | Consumable packs plus the free exchange; for orbs, trails, palettes and continues. Never change the physics |
| Play Games leaderboard and receipt tags | Code only | Needs the Play Games IDs; Ranks has a "Google Play Games" button once set |
| Scores on the phone (SQLite) | Done | Every finished run goes into `arcskip_scores.db` first (`ScoreDb`, rules in `ScoreOutbox`). A Free run that beats everything sent so far waits there for a connection and is sent later (marked `late`, so it counts only for the all-time board); only the best waiting score is sent. With no connection the Ranks screen shows the pilot's best runs on the phone, with WAITING on the unsent ones |
| Upload outbox | Done, idle | Needs `ARCSKIP_BASE_URL` |
| Play Integrity client | Code only | Needs the Cloud project number |
| Replay validator and server | Code only | Production storage and the Play sign-in exchange are not built (needs your server and credentials) |
| Weekly league (pods, settlement) | Done (screen), needs server | Card on the Ranks screen reads `GET /v1/league/standing`; shows "not connected" until a server address is set |
| Daily Seed and Daily attempts | Done, on this device | Daily screen: free first run, extra attempts by video, practice. The seed is derived on the phone, so Daily scores are not uploaded; the online Daily board needs the server's signed manifest (client fetch not built) |
| Missions and Star Shards | Done | Three daily missions, claim, 2x by video; shards from runs (1 per 10 points) |
| Skins, trails, palettes | Done | Locker: unlock with shards, equip, 3-run trial by video; Founder's items unlock with the pack. Tints change colour only, never play |
| Global leaderboard (Today / Week / All time) | Done | Added later; Cloudflare Worker in `cloudflare/leaderboard`, needs deploying |

## Profile line, guided first run, Rubies, feedback and share

- **Ranks**: "Signed in as <Google name>" (Play Games v2 `getPlayersClient().currentPlayer`); the name is also the leaderboard name unless the player typed their own. No avatar yet.
- **Guided first run**: four-card overlay on the first Play tap (skippable, replay in Settings). Overlay only: sim, replays and scores are untouched. Finishing it pays 5 Rubies once.
- **Rubies** (`Economy`): 100 Star Shards = 1 Ruby, two a day, one way only. Premium orbs, trails and palettes cost 80 to 250 Rubies. A continue costs 5 Rubies, the second in the same run 15 and the third 35 (`Economy.continueCost`); there is no video and no score threshold, and the number is the same on the card, in the policy check and in the wallet spend (three continues a run at most however they are paid, and none in the Daily Seed). Runs that used any continue go to the separate Assisted board on the server; the main board holds only runs without one. Free: first gold in a world 5, finished world 10 (silver on every sector), each full week of Daily streak 3.
- **Ruby packs**: consumable Play products `rubies_50`, `rubies_110`, `rubies_240`, `rubies_650` (INR 49, 99, 199, 499). Create them in the Play Console. Granted once per order id, then consumed. Not yet server-verified and not restored after a reinstall (needs the server ledger plus a Google service account).
- **Feedback**: private stars and comment, `POST /api/feedback` on the leaderboard Worker (new `feedback` table: run `schema.sql` again). Never rewarded. "Rate on Google Play" opens the store page for everyone alike.
- **Share**: Settings and the Game Over share button; the first share each UTC day pays 10 Star Shards.
