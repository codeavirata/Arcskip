# The old leaderboard address

Until December 2026 the leaderboard ran in another Cloudflare account, at `arcskip-leaderboard.gandhar-amitsingh.workers.dev`. That address is
built into every copy of the game up to at least build 117, and an installed game cannot be told a new one. So the Worker there stays on and
passes every call to the real server (`../leaderboard`, at `https://arcskip.codeavirata.in/api/...`). It stores nothing itself.

Do not switch it off while anyone still plays one of those builds: they would lose the boards, their Ruby balance and purchase checks.
