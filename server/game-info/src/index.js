// Lumen's game-info relay. Game names go first to Playnite's IGDB service (api2.playnite.link: free, no monthly cap),
// whose answers are already the shape Lumen parses (`{ data: ... }` with `*_expanded` fields) and are passed through.
// When Playnite fails (error, timeout, refusal) or has no game of that name, RAWG (https://rawg.io) is asked instead, with
// the RAWG key held as the Worker secret RAWG_KEY (no key ships in the APK or the repo); RAWG's answers are turned into
// the same shape, with full image addresses on RAWG's CDN in `url` and no covers or logos (Lumen takes those from
// SteamGridDB). IGDB ids are positive; RAWG ids are sent negated (RAWG 401805 is -401805), so the two never collide.
// Every answer is cached in D1 (one global copy, binding CACHE_DB) behind the edge cache; searches by normalised term.

const RAWG = "https://api.rawg.io/api";
export const PLAYNITE = "https://api2.playnite.link";
/** The relay says who it is; it never presents itself as Playnite. */
export const USER_AGENT = "Lumen-game-info-relay/1.0 (+https://github.com/mattxslv/Lumen)";
export const FOUND_SECONDS = 90 * 24 * 3600;
export const MISSING_SECONDS = 3 * 24 * 3600;
/** A Playnite answer kept while RAWG could not be asked for more (paused, budget spent, failing): edge only. */
export const BRIEF_SECONDS = 3600;
export const PLAYNITE_TIMEOUT_MS = 5_000;
export const PLAYNITE_FAILURE_LIMIT = 3; // failures in a row before Playnite is left alone
export const PLAYNITE_COOLDOWN_SECONDS = 3600;
const PLAYNITE_COOLDOWN_MAX_SECONDS = 6 * 3600;
export const MAX_TERM_LENGTH = 120;
export const RATE_LIMIT = 60; // requests per IP per minute (Lumen asks at most about one a second)
const RATE_WINDOW_MS = 60_000;
const MAX_TRACKED_IPS = 5_000;
const SEARCH_RESULTS = 10;
const SCREENSHOTS = 10;
const IMAGE_WIDTH = 1920;
const STEAM_STORE = 1;
const GOOGLE_PLAY_STORE = 8;

/** RAWG platform slugs that differ from the IGDB slugs Lumen filters ROM matches by (core `Emulation`). */
export const PLATFORM_SLUGS = {
  pc: "win",
  "nintendo-64": "n64",
  "game-boy": "gb",
  "game-boy-color": "gbc",
  "game-boy-advance": "gba",
  "nintendo-ds": "nds",
  "nintendo-3ds": "3ds",
  gamecube: "ngc",
  playstation1: "ps",
  genesis: "genesis-slash-megadrive",
  "sega-master-system": "sms",
  "game-gear": "gamegear",
  dreamcast: "dc",
  "atari-2600": "atari2600",
  "nintendo-switch": "switch",
};

/** A search term as the cache and RAWG see it: trimmed, single spaces, lower case; null when unusable. */
export function normaliseTerm(raw) {
  if (typeof raw !== "string") return null;
  const term = raw.replace(/\s+/g, " ").trim().toLowerCase();
  // eslint-disable-next-line no-control-regex
  if (!term || term.length > MAX_TERM_LENGTH || /[\u0000-\u001f\u007f]/.test(term)) return null;
  return term;
}

/** The id Lumen sees for RAWG game [rawgId]: negated, so it never equals an IGDB id. */
export function fromRawgId(rawgId) {
  return -rawgId;
}

/** The RAWG game id behind Lumen id [id], or null for an IGDB id. */
export function toRawgId(id) {
  return id < 0 ? -id : null;
}

/** Whole letters and digits only, as Lumen's `TitleMatcher.compact` compares names. */
export function compact(name) {
  return typeof name === "string" ? name.toLowerCase().replace(/[^a-z0-9]/g, "") : "";
}

/** True when [results] has the game [term] names (what Lumen takes), or any result for a term with no Latin letters. */
export function hasExact(results, term) {
  const want = compact(term);
  if (!want) return results.length > 0;
  return results.some((r) => compact(r.name) === want);
}

/** Playnite's search results with usable ids (positive: IGDB's); anything else in the answer is dropped. */
export function playniteResults(body) {
  const results = Array.isArray(body && body.data) ? body.data : [];
  return results.filter((r) => r && typeof r === "object" && Number.isSafeInteger(r.id) && r.id > 0 && typeof r.name === "string");
}

/** RAWG's `/games` search results as Playnite-shaped results: Lumen id, name and IGDB-style platform slugs. */
export function toSearchShape(body) {
  const results = Array.isArray(body && body.results) ? body.results : [];
  return {
    data: results
      .filter((r) => Number.isInteger(r.id) && r.id > 0 && typeof r.name === "string")
      .map((r) => {
        const out = { id: fromRawgId(r.id), name: r.name };
        const platforms = (r.platforms || []).map((p) => p && p.platform && p.platform.slug).filter((s) => typeof s === "string");
        if (platforms.length) out.platforms_expanded = platforms.map((slug) => ({ slug: PLATFORM_SLUGS[slug] || slug }));
        return out;
      }),
  };
}

/** A RAWG game (`/games/{id}`), its screenshots and its store links as the Playnite-shaped game Lumen parses (Lumen id). */
export function toGameShape(game, screenshots = [], storeLinks = []) {
  const out = { id: fromRawgId(game.id), name: game.name };
  const summary = typeof game.description_raw === "string" ? game.description_raw.trim() : "";
  if (summary) out.summary = summary;
  const released = typeof game.released === "string" && /^\d{4}-\d{2}-\d{2}$/.test(game.released) ? Date.parse(`${game.released}T00:00:00Z`) : NaN;
  if (Number.isFinite(released)) out.first_release_date = Math.floor(released / 1000);
  const genres = names(game.genres);
  if (genres.length) out.genres_expanded = genres.map((name) => ({ name }));
  const companies = [
    ...names(game.developers).map((name) => ({ developer: true, publisher: false, company_expanded: { name } })),
    ...names(game.publishers).map((name) => ({ developer: false, publisher: true, company_expanded: { name } })),
  ];
  if (companies.length) out.involved_companies_expanded = companies;
  // backgrounds: RAWG's main picture first (IGDB's "key art" rank), then its second one
  const artworks = [
    [game.background_image, 2],
    [game.background_image_additional, 1],
  ].map(([u, type]) => [image(u), type]).filter(([u]) => u).map(([url, artwork_type]) => ({ url, artwork_type }));
  if (artworks.length) out.artworks_expanded = artworks;
  const shots = screenshots
    .filter((s) => s && !s.is_deleted)
    .map((s) => ({ url: image(s.image), width: s.width, height: s.height }))
    .filter((s) => s.url && Number.isInteger(s.width) && Number.isInteger(s.height))
    .slice(0, SCREENSHOTS);
  if (shots.length) out.screenshots_expanded = shots;
  if (Number.isFinite(game.metacritic) && game.metacritic > 0 && game.metacritic <= 100) out.aggregated_rating = game.metacritic;
  if (Number.isFinite(game.rating) && game.rating > 0 && game.rating <= 5) out.rating = Math.round(game.rating * 20 * 100) / 100;
  const websites = storeLinks.filter((u) => typeof u === "string" && /^https:\/\/(store\.steampowered\.com\/app\/|play\.google\.com\/store\/apps\/details\?)/.test(u));
  if (websites.length) out.websites_expanded = [...new Set(websites)].map((url) => ({ url }));
  return out;
}

/** The Steam and Google Play links among a game's stores (the detail's `stores`, or `/games/{id}/stores` results). */
export function storeLinks(stores) {
  return (Array.isArray(stores) ? stores : [])
    .filter((s) => s && [STEAM_STORE, GOOGLE_PLAY_STORE].includes(s.store_id ?? (s.store && s.store.id)))
    .map((s) => s.url)
    .filter((u) => typeof u === "string" && u.startsWith("https://"));
}

function names(list) {
  return (Array.isArray(list) ? list : []).map((x) => x && x.name).filter((n) => typeof n === "string" && n.trim()).map((n) => n.trim());
}

/** An https picture on RAWG's CDN, asked for at most 1920 px wide (RAWG's originals can be very large); else null. */
export function image(url) {
  if (typeof url !== "string" || !url.startsWith("https://media.rawg.io/media/")) return null;
  const rest = url.slice("https://media.rawg.io/media/".length);
  if (rest.startsWith("resize/") || rest.startsWith("crop/")) return url;
  return `https://media.rawg.io/media/resize/${IMAGE_WIDTH}/-/${rest}`;
}

/** A fixed-window counter per IP, kept per Worker isolate (best effort when no rate limiting binding is set up). */
export function createLimiter(limit = RATE_LIMIT, windowMs = RATE_WINDOW_MS) {
  const windows = new Map();
  return (ip, now) => {
    const current = windows.get(ip);
    if (!current || now - current.start >= windowMs) {
      if (windows.size >= MAX_TRACKED_IPS) windows.clear();
      windows.set(ip, { start: now, count: 1 });
      return true;
    }
    current.count += 1;
    return current.count <= limit;
  };
}

const limiter = createLimiter();

// --- Usage: counting, RAWG's monthly budget and RAWG's own refusals ---
//
// Upstream requests are counted in D1 (binding CACHE_DB, table `usage`, one row per month and kind): "rawg" (a RAWG
// request, the only kind the budget counts), "playnite" (a Playnite request) and "playnite-fail" (one that failed). Each
// is one `INSERT ... ON CONFLICT DO UPDATE` after the answer (ctx.waitUntil), so writes are bounded by real upstream
// calls, far inside D1's free 100,000 a day. Cache hits ("hit" edge, "d1" D1) are counted in this isolate only: they
// would cost a write each. The month's totals are read back at most once a minute per isolate, only when RAWG is about to
// be asked or /stats is read, and shared for a minute through the edge cache. Without D1 the count is this isolate's own
// (best effort). Counting never costs an answer: every D1 error is swallowed.

export const MONTHLY_LIMIT = 20_000; // RAWG's free plan
export const BUDGET_SHARE = 0.9; // stop asking RAWG for new answers past this share of the month's limit
const USAGE_REFRESH_MS = 60_000;
const USAGE_REFRESH_OVER_BUDGET_MS = 15 * 60_000; // the month's total only grows: no need to keep asking
const BLOCK_DEFAULT_SECONDS = 600; // RAWG refused the key (401) or rate limited without Retry-After
const BLOCK_MAX_SECONDS = 3600;
const STATE_CACHE = "https://lumen-game-info-cache/state";
// answers before Playnite came first had RAWG ids as positive numbers: a new prefix so none of them is served again
const ANSWER_CACHE = "https://lumen-game-info-cache/v2";
const KINDS = ["rawg", "hit", "playnite", "playnite-fail", "d1"];
/** The kinds counted in D1; the others stay in the isolate. */
export const STORED_KINDS = ["rawg", "playnite", "playnite-fail"];

/** The UTC calendar month of [now] (ms), e.g. "2026-12". */
export function monthOf(now) {
  return new Date(now).toISOString().slice(0, 7);
}

/** The RAWG requests allowed this month before new answers stop: [env] `MONTHLY_LIMIT` × `BUDGET_SHARE`. */
export function budgetOf(env) {
  const limit = positive(env.MONTHLY_LIMIT, MONTHLY_LIMIT);
  const share = Math.min(1, positive(env.BUDGET_SHARE, BUDGET_SHARE));
  return { limit, budget: Math.floor(limit * share) };
}

function positive(raw, fallback) {
  const n = Number(raw);
  return raw !== undefined && raw !== "" && Number.isFinite(n) && n > 0 ? n : fallback;
}

const zero = () => Object.fromEntries(KINDS.map((k) => [k, 0]));

/** This isolate's view of the month: D1's totals when known, plus what it counted since (and its cache hits). */
const usage = { month: null, remote: null, remoteAt: 0, refreshing: null, counts: zero(), blockedUntil: 0 };

/** Playnite's health in this isolate: failures in a row, and until when it is left alone. */
const playnite = { failures: 0, coolUntil: 0 };

/** Forgets every count, block and cool-down (tests). */
export function resetUsage() {
  Object.assign(usage, { month: null, remote: null, remoteAt: 0, refreshing: null, counts: zero(), blockedUntil: 0 });
  Object.assign(playnite, { failures: 0, coolUntil: 0 });
}

function rollMonth(now) {
  const month = monthOf(now);
  if (usage.month !== month) Object.assign(usage, { month, remote: null, remoteAt: 0, refreshing: null, counts: zero() });
  return month;
}

function record(env, ctx, kind, now = Date.now()) {
  const month = rollMonth(now);
  usage.counts[kind] += 1;
  if (!env.CACHE_DB || !STORED_KINDS.includes(kind)) return;
  try {
    const write = env.CACHE_DB.prepare(
      "INSERT INTO usage (month, kind, n) VALUES (?, ?, 1) ON CONFLICT (month, kind) DO UPDATE SET n = n + 1",
    ).bind(month, kind).run();
    ctx.waitUntil(Promise.resolve(write).catch(() => {}));
  } catch {
    // counting must never cost an answer
  }
}

/** The month's counts: { month, rawgCalls, cacheHits, playniteCalls, playniteFailures, d1Hits, source }. */
export async function monthUsage(env, now = Date.now()) {
  const month = rollMonth(now);
  if (env.CACHE_DB) {
    const { budget } = budgetOf(env);
    const interval = usage.remote && usage.remote.rawg >= budget ? USAGE_REFRESH_OVER_BUDGET_MS : USAGE_REFRESH_MS;
    if (now - usage.remoteAt >= interval) {
      usage.refreshing ||= refreshUsage(env, month, now).finally(() => (usage.refreshing = null));
      await usage.refreshing;
    }
  }
  const remote = usage.remote || {};
  const n = (kind) => (remote[kind] || 0) + usage.counts[kind];
  return {
    month,
    rawgCalls: n("rawg"),
    cacheHits: n("hit"),
    playniteCalls: n("playnite"),
    playniteFailures: n("playnite-fail"),
    d1Hits: n("d1"),
    source: usage.remote ? "d1" : "isolate",
  };
}

async function refreshUsage(env, month, now) {
  usage.remoteAt = now; // a failed read waits for the next interval too
  const key = new Request(`${STATE_CACHE}/usage-d1-${month}`);
  try {
    const shared = await caches.default.match(key);
    let totals = shared ? await shared.json() : null;
    if (!totals) {
      totals = await queryUsage(env, month);
      await caches.default.put(key, json(totals, 200, { "Cache-Control": `public, max-age=${USAGE_REFRESH_MS / 1000}` }));
    }
    // what this isolate wrote before now is in the total; its cache hits are its own and stay
    usage.remote = totals;
    for (const kind of STORED_KINDS) usage.counts[kind] = 0;
  } catch {
    // keep the last total and this isolate's own count
  }
}

async function queryUsage(env, month) {
  const { results } = await env.CACHE_DB.prepare("SELECT kind, n FROM usage WHERE month = ?").bind(month).all();
  const rows = Array.isArray(results) ? results : [];
  return Object.fromEntries(STORED_KINDS.map((k) => [k, rows.filter((r) => r.kind === k).reduce((sum, r) => sum + (Number(r.n) || 0), 0)]));
}

/** Seconds until the shared marker [name] (an edge-cache entry `{ until }`) runs out, or 0; [local] caches it. */
async function markerFor(name, local, field, now) {
  if (local[field] > now) return Math.ceil((local[field] - now) / 1000);
  const marker = await caches.default.match(new Request(`${STATE_CACHE}/${name}`));
  const until = marker ? Number((await marker.json()).until) : 0;
  if (until > now) {
    local[field] = until;
    return Math.ceil((until - now) / 1000);
  }
  return 0;
}

function setMarker(name, local, field, seconds, ctx, now) {
  local[field] = now + seconds * 1000;
  const marker = json({ until: local[field] }, 200, { "Cache-Control": `public, max-age=${seconds}` });
  ctx.waitUntil(caches.default.put(new Request(`${STATE_CACHE}/${name}`), marker).catch(() => {}));
}

/** Seconds RAWG asked us to stay away (401 bad or banned key, 429 rate limit), or 0. Shared through the edge cache. */
const blockedFor = (now) => markerFor("rawg-blocked", usage, "blockedUntil", now);

function block(status, retryAfter, ctx, now = Date.now()) {
  const asked = Number.parseInt(retryAfter, 10);
  const seconds = status === 429 && asked > 0 ? Math.min(asked, BLOCK_MAX_SECONDS) : BLOCK_DEFAULT_SECONDS;
  setMarker("rawg-blocked", usage, "blockedUntil", seconds, ctx, now);
  return seconds;
}

// --- Playnite: the first source, asked politely ---
//
// The relay names itself in its User-Agent and sends nothing else that Playnite's API does not need. Every answer is
// cached (D1, edge), a request gives up after 5 seconds, and after PLAYNITE_FAILURE_LIMIT failures in a row (or one 429)
// Playnite is left alone for an hour, shared across isolates through the edge cache; RAWG answers meanwhile.

/** Seconds Playnite is left alone for, or 0. */
export const playniteCoolingFor = (now = Date.now()) => markerFor("playnite-cooldown", playnite, "coolUntil", now);

function playniteFailed(env, ctx, status, retryAfter, now = Date.now()) {
  record(env, ctx, "playnite-fail", now);
  playnite.failures += 1;
  if (status !== 429 && playnite.failures < PLAYNITE_FAILURE_LIMIT) return;
  const asked = Number.parseInt(retryAfter, 10);
  const seconds = asked > PLAYNITE_COOLDOWN_SECONDS ? Math.min(asked, PLAYNITE_COOLDOWN_MAX_SECONDS) : PLAYNITE_COOLDOWN_SECONDS;
  playnite.failures = 0;
  setMarker("playnite-cooldown", playnite, "coolUntil", seconds, ctx, now);
}

/**
 * Playnite's JSON for [path]: `{ ok: true, body }`, `{ missing: true }` for a 404, or `{ failed: true }` (an error,
 * refusal, timeout or bad answer, or Playnite left alone for now: then nothing is asked).
 */
async function askPlaynite(env, ctx, path, searchBody) {
  if (await playniteCoolingFor()) return { failed: true };
  record(env, ctx, "playnite");
  const headers = { Accept: "application/json", "User-Agent": USER_AGENT };
  if (searchBody) headers["Content-Type"] = "application/json";
  let response;
  try {
    response = await fetch(`${PLAYNITE}${path}`, {
      method: searchBody ? "POST" : "GET",
      headers,
      body: searchBody ? JSON.stringify(searchBody) : undefined,
      signal: AbortSignal.timeout(positive(env.PLAYNITE_TIMEOUT_MS, PLAYNITE_TIMEOUT_MS)),
    });
  } catch {
    playniteFailed(env, ctx, 0);
    return { failed: true };
  }
  if (response.status === 404) {
    playnite.failures = 0;
    return { missing: true };
  }
  if (!response.ok) {
    playniteFailed(env, ctx, response.status, response.headers.get("Retry-After"));
    return { failed: true };
  }
  try {
    const body = await response.json();
    if (!body || typeof body !== "object") throw new Error("not an object");
    playnite.failures = 0;
    return { ok: true, body };
  } catch {
    playniteFailed(env, ctx, response.status);
    return { failed: true };
  }
}

// --- D1: one global copy of every answer ---
//
// Free plan: 5 million reads and 100,000 writes a day. Read on an edge-cache miss, written once per new answer. Rows run
// out at `expires_at` (ms); an expired row is simply replaced by the next answer for its key. Without the CACHE_DB
// binding, or when D1 fails, the relay carries on with the edge cache alone.

/** The stored answer for [key] that has not run out at [now]: { body (JSON text), expiresAt }, else null. */
export async function d1Get(env, key, now) {
  if (!env.CACHE_DB) return null;
  try {
    const row = await env.CACHE_DB.prepare("SELECT body, expires_at FROM answers WHERE key = ? AND expires_at > ?").bind(key, now).first();
    return row && typeof row.body === "string" ? { body: row.body, expiresAt: Number(row.expires_at) } : null;
  } catch {
    return null;
  }
}

export async function d1Put(env, key, body, found, expiresAt, now) {
  if (!env.CACHE_DB) return;
  try {
    await env.CACHE_DB.prepare(
      "INSERT OR REPLACE INTO answers (key, body, found, expires_at, updated_at) VALUES (?, ?, ?, ?, ?)",
    ).bind(key, body, found ? 1 : 0, expiresAt, now).run();
  } catch {
    // the edge cache still has it
  }
}

/** Constant-time comparison of two strings (the stats token). */
function sameSecret(a, b) {
  const x = new TextEncoder().encode(a);
  const y = new TextEncoder().encode(b);
  let diff = x.length ^ y.length;
  for (let i = 0; i < Math.max(x.length, y.length); i++) diff |= (x[i] ?? 0) ^ (y[i] ?? 0);
  return diff === 0;
}

async function stats(request, env) {
  if (!env.STATS_TOKEN) return json({ error: "not found" }, 404);
  if (request.method !== "GET") return json({ error: "method not allowed" }, 405, { Allow: "GET" });
  const auth = request.headers.get("Authorization") || "";
  if (!auth.startsWith("Bearer ") || !sameSecret(auth.slice(7), env.STATS_TOKEN)) {
    return json({ error: "unauthorized" }, 401, { "WWW-Authenticate": "Bearer" });
  }
  const now = Date.now();
  const { limit, budget } = budgetOf(env);
  const counted = await monthUsage(env, now);
  return json({
    month: counted.month,
    rawgCalls: counted.rawgCalls,
    cacheHits: counted.cacheHits,
    d1Hits: counted.d1Hits,
    playniteCalls: counted.playniteCalls,
    playniteFailures: counted.playniteFailures,
    playniteCooldownSeconds: await playniteCoolingFor(now),
    limit,
    budget,
    overBudget: counted.rawgCalls >= budget,
    rawgBlockedSeconds: await blockedFor(now),
    d1: Boolean(env.CACHE_DB),
    source: counted.source,
  }, 200, { "Cache-Control": "no-store" });
}

class UpstreamError extends Error {
  constructor(status, retryAfter) {
    super(`RAWG answered ${status}`);
    this.status = status;
    this.retryAfter = retryAfter;
  }
}

/** The relay stays away from RAWG for now (budget spent or RAWG refusing us). */
class HoldError extends Error {
  constructor(retryAfter) {
    super("RAWG paused");
    this.retryAfter = retryAfter;
  }
}

/** RAWG is not configured (no RAWG_KEY). */
class UnsetError extends Error {}

/** Past the month's budget. */
class BudgetError extends Error {}

export default {
  async fetch(request, env, ctx) {
    try {
      return await handle(request, env, ctx);
    } catch (error) {
      return errorResponse(error);
    }
  },
};

function errorResponse(error) {
  // Lumen honours Retry-After (up to 5 minutes, a few times): keep its wait short, it backs off on its own after that
  if (error instanceof HoldError) return json({ error: "game info paused" }, 503, { "Retry-After": String(Math.min(error.retryAfter, 60)) });
  if (error instanceof UnsetError) return json({ error: "RAWG_KEY is not set" }, 503);
  if (error instanceof BudgetError) {
    // a temporary error, not "nothing found": Lumen backs off and looks the game up again once the month resets,
    // instead of treating it as a definite miss for two weeks
    return json({ error: "game info paused" }, 503, { "Cache-Control": "no-store", "Retry-After": "60", "X-Lumen-Budget": "spent" });
  }
  if (error instanceof UpstreamError && error.status === 429) {
    return json({ error: "RAWG rate limit" }, 429, { "Retry-After": error.retryAfter || "60" });
  }
  // never echo upstream errors: a request URL carries the key
  return json({ error: error instanceof UpstreamError ? error.message : "relay error" }, 502);
}

async function handle(request, env, ctx) {
  const url = new URL(request.url);
  if (url.pathname === "/stats") return stats(request, env);
  if (request.headers.get("X-Lumen-Client") !== "1") return json({ error: "not a Lumen client" }, 403);
  const game = url.pathname.match(/^\/api\/igdb\/game\/(-?[1-9]\d{0,9})$/);
  const isSearch = url.pathname === "/api/igdb/search";
  if (!game && !isSearch) return json({ error: "not found" }, 404);
  if (isSearch && request.method !== "POST") return json({ error: "method not allowed" }, 405, { Allow: "POST" });
  if (game && request.method !== "GET") return json({ error: "method not allowed" }, 405, { Allow: "GET" });

  const ip = request.headers.get("CF-Connecting-IP") || "unknown";
  const allowed = env.LIMITER ? (await env.LIMITER.limit({ key: ip })).success : limiter(ip, Date.now());
  if (!allowed) return json({ error: "rate limited" }, 429, { "Retry-After": "60" });

  if (isSearch) {
    const body = await request.json().catch(() => null);
    const term = normaliseTerm(body && body.SearchTerm);
    if (!term) return json({ error: "SearchTerm required" }, 400);
    return cached(`search/${encodeURIComponent(term)}`, env, ctx, () => searchAnswer(term, env, ctx));
  }

  const id = Number(game[1]);
  const rawgId = toRawgId(id);
  return cached(`game/${id}`, env, ctx, () => (rawgId ? rawgGameAnswer(rawgId, env, ctx) : igdbGameAnswer(id, env, ctx)));
}

/**
 * Search [term]: Playnite's results when they have the game; otherwise RAWG's added after them. When RAWG can't be asked
 * now, Playnite's results (if any) are kept briefly; with none, the error says why.
 */
async function searchAnswer(term, env, ctx) {
  const asked = await askPlaynite(env, ctx, "/api/igdb/search", { SearchTerm: term });
  const igdb = asked.ok ? playniteResults(asked.body) : asked.missing ? [] : null;
  if (igdb && hasExact(igdb, term)) return { body: { data: igdb }, seconds: FOUND_SECONDS, found: true };
  let rawgResults;
  try {
    const params = new URLSearchParams({ search: term, search_precise: "true", page_size: String(SEARCH_RESULTS) });
    rawgResults = toSearchShape(await askRawg(env, ctx, `/games?${params}`)).data;
  } catch (error) {
    if (!igdb) throw error;
    // RAWG not configured: Playnite's answer is the whole answer
    if (error instanceof UnsetError) return { body: { data: igdb }, seconds: MISSING_SECONDS, found: false };
    // RAWG can't be asked now: an empty answer would read as "nothing found" for weeks, so it is the error instead;
    // Playnite's other results (Lumen checks them for an Android app's package) are kept briefly
    if (!igdb.length) throw error;
    return { body: { data: igdb }, seconds: BRIEF_SECONDS, store: false };
  }
  const data = [...(igdb || []), ...rawgResults];
  const found = hasExact(data, term);
  // a RAWG answer standing in for a failed Playnite is kept only days, so Playnite's richer one is asked for again
  return { body: { data }, seconds: found && igdb ? FOUND_SECONDS : MISSING_SECONDS, found };
}

/** An IGDB game, from Playnite only (RAWG doesn't know IGDB ids). Playnite failing is a temporary error. */
async function igdbGameAnswer(id, env, ctx) {
  const asked = await askPlaynite(env, ctx, `/api/igdb/game/${id}`);
  if (asked.failed) return json({ error: "game info unavailable" }, 503, { "Cache-Control": "no-store", "Retry-After": "60" });
  const data = asked.ok ? asked.body.data : null;
  if (!data || typeof data !== "object" || data.id !== id) return { body: { data: null }, seconds: MISSING_SECONDS, found: false };
  return { body: { data }, seconds: FOUND_SECONDS, found: true };
}

/** A RAWG game: its detail, screenshots and (when the detail has no store address) its store list. */
async function rawgGameAnswer(rawgId, env, ctx) {
  const ask = (path) => askRawg(env, ctx, path, true);
  const detail = await ask(`/games/${rawgId}`);
  if (detail === null || detail.id !== rawgId) return { body: { data: null }, seconds: MISSING_SECONDS, found: false };
  const shots = await ask(`/games/${rawgId}/screenshots?page_size=${SCREENSHOTS}`);
  let links = storeLinks(detail.stores);
  // the detail's store entries often have no address; only then ask for the store list
  if (!links.length && Array.isArray(detail.stores) && detail.stores.length) {
    const stores = await ask(`/games/${rawgId}/stores`);
    links = storeLinks(stores && stores.results);
  }
  const screenshots = shots && Array.isArray(shots.results) ? shots.results : [];
  return { body: { data: toGameShape(detail, screenshots, links) }, seconds: FOUND_SECONDS, found: true };
}

/**
 * The answer for [path]: from the edge cache, else D1 (then copied to the edge), else [produce]'s, which is stored in
 * both unless it says `store: false` (edge only) or is a Response (an error, never cached).
 */
async function cached(path, env, ctx, produce) {
  const cache = caches.default;
  const cacheKey = new Request(`${ANSWER_CACHE}/${path}`);
  const hit = await cache.match(cacheKey);
  if (hit) {
    record(env, ctx, "hit");
    return hit;
  }
  const now = Date.now();
  const stored = await d1Get(env, path, now);
  if (stored) {
    record(env, ctx, "d1");
    const seconds = Math.max(1, Math.floor((stored.expiresAt - now) / 1000));
    const response = new Response(stored.body, { status: 200, headers: { "Content-Type": "application/json", "Cache-Control": `public, max-age=${seconds}` } });
    ctx.waitUntil(cache.put(cacheKey, response.clone()));
    return response;
  }
  const answer = await produce();
  if (answer instanceof Response) return answer;
  const text = JSON.stringify(answer.body);
  const response = new Response(text, { status: 200, headers: { "Content-Type": "application/json", "Cache-Control": `public, max-age=${answer.seconds}` } });
  ctx.waitUntil(cache.put(cacheKey, response.clone()));
  if (answer.store !== false) ctx.waitUntil(d1Put(env, path, text, answer.found, now + answer.seconds * 1000, now));
  return response;
}

/**
 * RAWG's JSON for [path]; null for a 404 when [allowMissing]. Throws UnsetError without a key, HoldError while RAWG
 * refuses us, BudgetError past the month's budget, UpstreamError for any other failure (never cached).
 */
async function askRawg(env, ctx, path, allowMissing = false) {
  if (!env.RAWG_KEY) throw new UnsetError();
  const now = Date.now();
  const blocked = await blockedFor(now);
  if (blocked) throw new HoldError(blocked);
  if ((await monthUsage(env, now)).rawgCalls >= budgetOf(env).budget) throw new BudgetError();
  const separator = path.includes("?") ? "&" : "?";
  record(env, ctx, "rawg");
  const response = await fetch(`${RAWG}${path}${separator}key=${encodeURIComponent(env.RAWG_KEY)}`, {
    headers: { Accept: "application/json", "User-Agent": USER_AGENT },
  });
  if (response.status === 404 && allowMissing) return null;
  if (response.status === 401 || response.status === 429) block(response.status, response.headers.get("Retry-After"), ctx);
  if (!response.ok) throw new UpstreamError(response.status, response.headers.get("Retry-After"));
  return response.json();
}

function json(body, status = 200, headers = {}) {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json", ...headers } });
}
