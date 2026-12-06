# Lumen game-info relay

A Cloudflare Worker that gives Lumen details, covers, backgrounds and screenshots for games that aren't on Steam.

## Sources and order

1. **IGDB through Playnite's service** (`api2.playnite.link`), first: free, no monthly cap, and its answers are already
   the shape Lumen parses, so they are passed through unchanged. The relay identifies itself honestly
   (`User-Agent: Lumen-game-info-relay/1.0 (+https://github.com/mattxslv/Lumen)`) and sends only what the API needs
   (`Accept`, and `Content-Type` for a search); it never presents itself as Playnite.
2. **[RAWG](https://rawg.io)**, as the fallback: when Playnite fails (a 5xx, 401/403/429, no answer within 5 seconds,
   the network, an unreadable answer) or has no game of that exact name (compared as Lumen does: letters and digits
   only). RAWG's results are added after Playnite's. The relay holds one RAWG API key as the Worker secret `RAWG_KEY`,
   so players never need a key and no key ships in the APK or this repository. RAWG has no covers or logos: Lumen takes
   those from SteamGridDB through the artwork server (`server/art-proxy`).

**Ids.** IGDB ids are positive. RAWG ids are sent negated (RAWG 401805 is `-401805`), so they never collide in the
app; `GET /api/igdb/game/-401805` asks RAWG for game 401805, a positive id asks Playnite.

**Courtesy towards Playnite.** Every answer is cached globally (D1) for 90 days (3 days when nothing was found), with
the edge cache in front, so a name is asked about at most once a quarter. After 3 failures in a row, or one 429,
Playnite is left alone for an hour (its `Retry-After` when longer, at most 6 hours), shared across isolates through the
edge cache; RAWG answers searches meanwhile, and an IGDB game gets a temporary 503.

Credit: Lumen shows "Game info from IGDB (via Playnite's service) and RAWG", with RAWG's link as its terms ask, in
Settings > Help > About & credits and in the README.

## Endpoints

All require the header `X-Lumen-Client: 1`. They keep the shape the app already parses (Playnite's IGDB backend:
`{ "data": ... }` with `*_expanded` fields); RAWG's pictures are full `https://media.rawg.io/...` addresses in `url`.

- `POST /api/igdb/search` with `{"SearchTerm": "<name>"}`: Playnite `POST /api/igdb/search` with the normalised term;
  if that has no exact match, also RAWG `/games?search=<term>&search_precise=true&page_size=10`. RAWG results: `-id`,
  `name`, `platforms_expanded` (`slug`, mapped to IGDB's platform slugs where they differ, so ROM matches by console
  keep working). Playnite's results with anything but a positive integer id are dropped.
- `GET /api/igdb/game/<igdbId>`: Playnite `GET /api/igdb/game/<igdbId>`, passed through (`{"data": null}` when Playnite
  doesn't know it; a temporary 503 when Playnite fails).
- `GET /api/igdb/game/-<rawgId>`: RAWG `/games/{id}` and `/games/{id}/screenshots` (and `/games/{id}/stores` only when the
  detail lists stores without addresses). `description_raw` → `summary`, `released` → `first_release_date`,
  developers and publishers, genres, `background_image` / `background_image_additional` → backgrounds, screenshots,
  `metacritic` → critic score, `rating` (0-5) → players' score (0-100), Steam and Google Play store links →
  `websites_expanded` (Lumen reads the Steam app id and the Android package from them). An unknown id is `{"data": null}`.

Answers are cached for 90 days (3 days when nothing was found, or when RAWG stood in for a failing Playnite, so
Playnite's richer answer is asked for again); searches are cached by their normalised term (trimmed, single spaces,
lower case). The cache is D1 (one global copy, binding `CACHE_DB`) with the edge cache in front; without the binding,
or if D1 fails, the edge cache alone. When RAWG can't be asked (paused, budget spent, failing) but Playnite gave some
results, those are kept at the edge for an hour only. Errors are never cached and never include the key. Each IP may
make 60 requests a minute.

- `GET /stats` with `Authorization: Bearer <STATS_TOKEN>`: this month's (UTC) usage, e.g.
  `{"month":"2026-12","rawgCalls":1234,"cacheHits":5678,"d1Hits":910,"playniteCalls":4321,"playniteFailures":3,"playniteCooldownSeconds":0,"limit":20000,"budget":18000,"overBudget":false,"rawgBlockedSeconds":0,"d1":true,"source":"d1"}`.
  401 without the right token; 404 when no `STATS_TOKEN` is set. It never asks RAWG or Playnite and never shows the key.

## Usage and budget

RAWG's free plan allows 20,000 requests a month, and a key used past that can be cut off. So the relay counts them
(only RAWG requests count against the budget; Playnite's never do):

- **Counting.** Each RAWG request, each Playnite request and each failed Playnite request adds one to its row in D1's
  `usage` table (`month`, `kind`, `n`; migration `0002_usage.sql`) with an atomic
  `INSERT ... ON CONFLICT DO UPDATE SET n = n + 1`, written after the answer is sent. Writes are bounded by real upstream
  calls, far inside D1's free 100,000 a day, and atomic increments lose nothing between isolates. Cache hits (edge and
  D1) would cost a write each, so they are counted per isolate only (`cacheHits`, `d1Hits` in `/stats` are this
  isolate's). A D1 error never costs an answer; it is ignored.
- **Reading the month's total.** `SELECT kind, n FROM usage WHERE month = ?`, only when the worker is about to ask RAWG
  or for `/stats`, at most once a minute per isolate (every 15 minutes once over budget), shared for a minute through
  the edge cache. Without the `CACHE_DB` binding (or while D1 fails) each isolate counts only its own requests, which
  undercounts.
- **Budget.** Past `BUDGET_SHARE` (0.9) × `MONTHLY_LIMIT` (20,000) = 18,000 RAWG requests in the month, a search or game
  that isn't cached gets a temporary `503` (`Retry-After: 60`, `Cache-Control: no-store`, header `X-Lumen-Budget:
  spent`), so RAWG isn't asked. Cached answers are still served, and Playnite is still asked. It starts over on the 1st (UTC). Lumen backs off (up
  to a day per game) and looks those games up again after the reset. Change the vars in `wrangler.toml` (then deploy) to move the line.
- **RAWG refusing.** A 401 (bad or blocked key) pauses RAWG requests for 10 minutes; a 429 for its `Retry-After` (at
  most an hour, 10 minutes without one). The pause is shared through the edge cache. Meanwhile uncached requests get a
  503 with `Retry-After` of at most 60 seconds. Lumen itself retries a failing relay a few times, then leaves it alone for 1
  minute, doubling up to 30, and backs each game off (15 minutes, doubling up to a day).

## Deploy (one time)

You need Node.js 18 or newer and the same free Cloudflare account as the artwork server.

1. Get a RAWG API key: sign up at https://rawg.io, then open https://rawg.io/apidocs and get a key. Use it only for
   this relay.
2. From this folder, sign in (once), create the D1 cache, store the key as a secret and deploy:
   ```
   cd server/game-info
   npx wrangler login
   npx wrangler d1 create lumen-game-info
   ```
   Put the `database_id` it prints into `wrangler.toml` (`[[d1_databases]]`, replacing the placeholder of zeros), then:
   ```
   npx wrangler d1 migrations apply lumen-game-info --remote
   npx wrangler secret put RAWG_KEY
   npx wrangler deploy
   ```
   `wrangler secret put` asks for the value; paste the key. It is stored encrypted by Cloudflare and never written to a
   file here. `wrangler deploy` prints the address, e.g. `https://lumen-game-info.<your-account>.workers.dev`. To run
   without D1, delete the `[[d1_databases]]` block: the relay then uses the edge cache only. Later schema changes are new
   files in `migrations/`, applied with the same `migrations apply` command.
3. Check it (expects `{"data":[{"id":119277,"name":"Genshin Impact",...}]}`, Playnite's answer):
   ```
   curl -X POST -H "X-Lumen-Client: 1" -H "Content-Type: application/json" -d "{\"SearchTerm\":\"Genshin Impact\"}" https://lumen-game-info.<your-account>.workers.dev/api/igdb/search
   ```
4. Lumen's build takes the address from `lumen.gameInfoServerUrl` in the root `gradle.properties` (set to
   `https://lumen-game-info.mattxslv.workers.dev`). If the printed address differs, change that line, or build with
   `-Plumen.gameInfoServerUrl=https://...`. Empty means no game info for games that aren't on Steam.

The `[[ratelimits]]` block in `wrangler.toml` needs Wrangler 4.36 or newer; without the binding the worker counts per
isolate instead.

## Usage counting and stats (one time)

Counting needs nothing beyond the D1 database above (the `migrations apply` step creates the `usage` table too). The
relay's only secrets are `RAWG_KEY` and `STATS_TOKEN`.

1. A stats password of your choice (keep it; you need it to read `/stats`):
   ```
   npx wrangler secret put STATS_TOKEN
   ```
   For example paste the output of `node -e "console.log(require('crypto').randomBytes(24).toString('base64url'))"`.
2. Read the stats:
   ```
   curl -H "Authorization: Bearer <STATS_TOKEN>" https://lumen-game-info.mattxslv.workers.dev/stats
   ```
   `"source":"d1"` means the upstream counts are the whole month's across Cloudflare; `"isolate"` means D1 isn't bound
   or the read failed. New counts take up to a minute to show.

To read the counts yourself:
```
npx wrangler d1 execute lumen-game-info --remote --command "SELECT month, kind, n FROM usage ORDER BY month, kind"
```

## Costs

- Playnite's service: no cost and no cap; the relay asks about each name or game at most once per cache period.
- RAWG's free plan: 20,000 requests a month, used only as the fallback. A RAWG game costs 2-3 requests the first time
  any player asks for it, and a search 1; after that D1 answers for 90 days. RAWG's free plan is for non-commercial
  use with credit.
- Cloudflare Workers free plan: 100,000 requests a day, at most 5 subrequests per request here (1 to Playnite, 3 to
  RAWG). D1's free plan: 5 million reads and 100,000 writes a day (one read per edge-cache miss and at most one usage
  read a minute per isolate; one write per new answer and one per upstream request). The edge cache is free too.

## Rotate the key

`npx wrangler secret put RAWG_KEY` and paste the new key. It takes effect at once; no deploy is needed. Cached answers
stay valid (they don't contain the key).

## Test

`npm test` (or `node --test`): the RAWG to Lumen mapping on fixture JSON, Playnite's answers passed through (the app's
own Playnite fixtures), the fallback to RAWG on 401/403/5xx/timeout/network/no match, Playnite's cool-down, the id
encoding, the D1 cache (hit, miss, expiry, failure) and the edge cache, the rate limit, the usage count, the budget
(RAWG only), RAWG's 401/429 pause and the stats password, with Cloudflare's cache, D1 and fetch replaced. No network,
account or key needed.
