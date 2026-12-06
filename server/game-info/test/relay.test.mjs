import { test, beforeEach } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import worker, {
  normaliseTerm, toSearchShape, toGameShape, storeLinks, image, createLimiter, FOUND_SECONDS, MISSING_SECONDS, RATE_LIMIT,
  monthOf, budgetOf, resetUsage, monthUsage, MONTHLY_LIMIT, STORED_KINDS, fromRawgId, toRawgId, compact, hasExact, playniteResults,
  USER_AGENT, BRIEF_SECONDS, PLAYNITE_FAILURE_LIMIT, PLAYNITE_COOLDOWN_SECONDS, d1Get,
} from "../src/index.js";

const BASE = "https://lumen-game-info.example.workers.dev";
const fixture = (name) => JSON.parse(readFileSync(new URL(`./fixtures/${name}`, import.meta.url), "utf8"));
/** Playnite's real answers, as the app's parser tests keep them. */
const appFixture = (name) => JSON.parse(readFileSync(new URL(`../../../core/src/test/resources/igdb/${name}`, import.meta.url), "utf8"));
const KEY = "rawg-test-key-0123456789";

test("a search term is trimmed, single-spaced, lower case and bounded", () => {
  assert.equal(normaliseTerm("  Genshin   IMPACT \n"), "genshin impact");
  assert.equal(normaliseTerm(""), null);
  assert.equal(normaliseTerm("   "), null);
  assert.equal(normaliseTerm(42), null);
  assert.equal(normaliseTerm("a".repeat(121)), null);
  assert.equal(normaliseTerm("bad\u0000term"), null);
});

test("search results keep the negated RAWG id and name, with IGDB-style platform slugs", () => {
  assert.deepEqual(toSearchShape(fixture("search_genshin.json")), {
    data: [
      { id: -326243, name: "Genshin Impact", platforms_expanded: [{ slug: "win" }, { slug: "android" }, { slug: "ios" }, { slug: "playstation5" }] },
      { id: -999001, name: "Genshin Impact Fan Game" },
    ],
  });
  assert.deepEqual(toSearchShape(null), { data: [] });
});

test("a RAWG game becomes the Playnite-shaped game Lumen parses, with no cover or logo", () => {
  const shots = fixture("screenshots_genshin.json").results;
  const links = storeLinks(fixture("stores_genshin.json").results);
  assert.deepEqual(toGameShape(fixture("game_genshin.json"), shots, links), {
    id: -326243,
    name: "Genshin Impact",
    summary: "Step into Teyvat.\nA vast world.",
    first_release_date: 1601251200,
    genres_expanded: [{ name: "Action" }, { name: "RPG" }],
    involved_companies_expanded: [
      { developer: true, publisher: false, company_expanded: { name: "miHoYo" } },
      { developer: false, publisher: true, company_expanded: { name: "miHoYo" } },
      { developer: false, publisher: true, company_expanded: { name: "HoYoverse" } },
    ],
    artworks_expanded: [
      { url: "https://media.rawg.io/media/resize/1920/-/games/a1c/a1c4d2b4b8c1f2e1b0a4c1d2e3f4a5b6.jpg", artwork_type: 2 },
      { url: "https://media.rawg.io/media/resize/1920/-/screenshots/b2d/b2d3e4f5.jpg", artwork_type: 1 },
    ],
    screenshots_expanded: [{ url: "https://media.rawg.io/media/resize/1920/-/screenshots/aaa/aaa1.jpg", width: 1920, height: 1080 }],
    aggregated_rating: 84,
    rating: 78.4,
    websites_expanded: [{ url: "https://play.google.com/store/apps/details?id=com.miHoYo.GenshinImpact" }],
  });
});

test("a bare game keeps only what it has", () => {
  assert.deepEqual(toGameShape({ id: 7, name: "Tiny", released: "TBA", rating: 0, metacritic: null, background_image: null }), { id: -7, name: "Tiny" });
});

test("store links are only Steam and Google Play, from either RAWG store shape", () => {
  assert.deepEqual(
    storeLinks([
      { store_id: 1, url: "https://store.steampowered.com/app/1091500/" },
      { url: "https://play.google.com/store/apps/details?id=a.b", store: { id: 8 } },
      { store_id: 4, url: "https://apps.apple.com/app/id1" },
      { store_id: 8, url: "" },
      { store_id: 1, url: "http://store.steampowered.com/app/2/" },
    ]),
    ["https://store.steampowered.com/app/1091500/", "https://play.google.com/store/apps/details?id=a.b"],
  );
  assert.deepEqual(toGameShape({ id: 1, name: "x" }, [], ["https://store.steampowered.com/app/9/", "https://evil.example/app/1"]).websites_expanded, [
    { url: "https://store.steampowered.com/app/9/" },
  ]);
});

test("pictures are RAWG's CDN only, resized to 1920 wide unless already sized", () => {
  assert.equal(image("https://media.rawg.io/media/games/x/y.jpg"), "https://media.rawg.io/media/resize/1920/-/games/x/y.jpg");
  assert.equal(image("https://media.rawg.io/media/crop/600/400/games/x/y.jpg"), "https://media.rawg.io/media/crop/600/400/games/x/y.jpg");
  assert.equal(image("http://media.rawg.io/media/games/x/y.jpg"), null);
  assert.equal(image("https://evil.example/media/games/x.jpg"), null);
  assert.equal(image(null), null);
});

test("the limiter allows RATE_LIMIT requests per IP per minute", () => {
  const allow = createLimiter();
  for (let i = 0; i < RATE_LIMIT; i++) assert.equal(allow("1.2.3.4", 1000), true);
  assert.equal(allow("1.2.3.4", 1000), false);
  assert.equal(allow("5.6.7.8", 1000), true, "another IP has its own count");
  assert.equal(allow("1.2.3.4", 61_000), true, "a new minute starts over");
});

// the Worker end to end with Cloudflare's cache and fetch replaced
let upstreamCalls;
let routes;
let cached;
let pending;

beforeEach(() => {
  resetUsage();
  upstreamCalls = [];
  cached = new Map();
  pending = [];
  routes = {
    // Playnite knows no game by default, so RAWG is asked
    "/api/igdb/search": () => ({ data: [] }),
    "/api/igdb/game/119277": () => appFixture("gi_game.json"),
    "/api/games": () => fixture("search_genshin.json"),
    "/api/games/326243": () => fixture("game_genshin.json"),
    "/api/games/326243/screenshots": () => fixture("screenshots_genshin.json"),
    "/api/games/326243/stores": () => fixture("stores_genshin.json"),
  };
  globalThis.caches = {
    default: {
      match: async (request) => cached.get(request.url)?.clone(),
      put: async (request, response) => void cached.set(request.url, response),
    },
  };
  globalThis.fetch = async (url, init) => {
    upstreamCalls.push({ url, init });
    const answer = routes[new URL(url).pathname];
    if (!answer) return new Response(JSON.stringify({ detail: "Not found." }), { status: 404 });
    const body = answer();
    return body instanceof Response ? body : new Response(JSON.stringify(body), { status: 200 });
  };
});

const env = { RAWG_KEY: KEY, PLAYNITE_TIMEOUT_MS: "50" };
const rawgCalls = () => upstreamCalls.filter((c) => new URL(c.url).host === "api.rawg.io");
const playniteCalls = () => upstreamCalls.filter((c) => new URL(c.url).host === "api2.playnite.link");
const answersCached = () => [...cached.keys()].filter((k) => !k.includes("/state/")).length;
const ctx = { waitUntil: (p) => pending.push(p) };
let ipCounter = 0;
const ip = () => `10.0.0.${++ipCounter % 250}`;
const search = (term, headers = { "X-Lumen-Client": "1" }, e = env) =>
  worker.fetch(new Request(`${BASE}/api/igdb/search`, {
    method: "POST",
    headers: { "CF-Connecting-IP": ip(), "Content-Type": "application/json", ...headers },
    body: JSON.stringify({ SearchTerm: term }),
  }), e, ctx);
const game = (id, headers = { "X-Lumen-Client": "1" }, e = env) =>
  worker.fetch(new Request(`${BASE}/api/igdb/game/${id}`, { headers: { "CF-Connecting-IP": ip(), ...headers } }), e, ctx);

test("a search Playnite has nothing for asks RAWG once with the key and precise search, then comes from the cache", async () => {
  const response = await search("Genshin Impact");
  assert.equal(response.status, 200);
  assert.equal((await response.json()).data[0].id, -326243);
  assert.equal(response.headers.get("Cache-Control"), `public, max-age=${FOUND_SECONDS}`, "Playnite answered without it: RAWG's answer is kept");
  assert.equal(upstreamCalls.length, 2);
  assert.equal(playniteCalls().length, 1);
  const asked = new URL(rawgCalls()[0].url);
  assert.equal(asked.origin + asked.pathname, "https://api.rawg.io/api/games");
  assert.equal(asked.searchParams.get("search"), "genshin impact");
  assert.equal(asked.searchParams.get("search_precise"), "true");
  assert.equal(asked.searchParams.get("page_size"), "10");
  assert.equal(asked.searchParams.get("key"), KEY);
  await Promise.all(pending);

  const again = await search("  genshin   IMPACT ");
  assert.equal(again.status, 200);
  assert.equal(upstreamCalls.length, 2, "served from the cache");
});

test("a RAWG game (negative id) reads the detail, screenshots and (when needed) the store list, cached 90 days", async () => {
  const response = await game(-326243);
  assert.equal(response.status, 200);
  const body = await response.json();
  assert.equal(body.data.name, "Genshin Impact");
  assert.equal(body.data.cover_expanded, undefined, "RAWG has no covers");
  assert.deepEqual(body.data.websites_expanded, [{ url: "https://play.google.com/store/apps/details?id=com.miHoYo.GenshinImpact" }]);
  assert.deepEqual(upstreamCalls.map((c) => new URL(c.url).pathname), ["/api/games/326243", "/api/games/326243/screenshots", "/api/games/326243/stores"]);
  assert.equal(response.headers.get("Cache-Control"), `public, max-age=${FOUND_SECONDS}`);
  await Promise.all(pending);
  await game(-326243);
  assert.equal(upstreamCalls.length, 3, "served from the cache");
  assert.equal(playniteCalls().length, 0, "Playnite is not asked for RAWG ids");
});

test("store addresses already in the detail save the store list request", async () => {
  routes["/api/games/326243"] = () => ({ ...fixture("game_genshin.json"), stores: [{ url: "https://store.steampowered.com/app/1/", store: { id: 1 } }] });
  const body = await (await game(-326243)).json();
  assert.deepEqual(body.data.websites_expanded, [{ url: "https://store.steampowered.com/app/1/" }]);
  assert.equal(upstreamCalls.length, 2);
});

test("an unknown RAWG game is { data: null }, cached for 3 days", async () => {
  const response = await game(-12345);
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { data: null });
  assert.equal(response.headers.get("Cache-Control"), `public, max-age=${MISSING_SECONDS}`);
  assert.equal(upstreamCalls.length, 1);
});

test("requests without Lumen's header, wrong methods, bad terms and other paths never reach RAWG", async () => {
  assert.equal((await search("Genshin Impact", {})).status, 403);
  assert.equal((await game(1, {})).status, 403);
  assert.equal((await search("   ")).status, 400);
  assert.equal((await search("x".repeat(200))).status, 400);
  const getSearch = await worker.fetch(new Request(`${BASE}/api/igdb/search`, { headers: { "X-Lumen-Client": "1" } }), env, ctx);
  assert.equal(getSearch.status, 405);
  const postGame = await worker.fetch(new Request(`${BASE}/api/igdb/game/1`, { method: "POST", headers: { "X-Lumen-Client": "1" } }), env, ctx);
  assert.equal(postGame.status, 405);
  for (const path of ["/api/igdb/game/abc", "/api/igdb/game/12345678901", "/api/igdb/game/0", "/api/igdb/game/-0", "/api/igdb/game/--1", "/api/games", "/"]) {
    const r = await worker.fetch(new Request(BASE + path, { headers: { "X-Lumen-Client": "1" } }), env, ctx);
    assert.equal(r.status, 404, path);
  }
  assert.equal(upstreamCalls.length, 0);
});

test("RAWG failing is a 502 that never shows the key and is not cached; its rate limit is passed on", async () => {
  routes["/api/games"] = () => new Response(JSON.stringify({ error: `bad key ${KEY}` }), { status: 401 });
  const refused = await search("Genshin Impact");
  assert.equal(refused.status, 502);
  assert.ok(!(await refused.text()).includes(KEY));
  assert.equal(answersCached(), 0);

  resetUsage(); // forget the 401's pause
  cached.clear();
  routes["/api/games"] = () => new Response("{}", { status: 429, headers: { "Retry-After": "30" } });
  const limited = await search("Genshin Impact");
  assert.equal(limited.status, 429);
  assert.equal(limited.headers.get("Retry-After"), "30");

  resetUsage();
  cached.clear();
  globalThis.fetch = async () => {
    throw new Error(`network down for https://api.rawg.io/api/games?key=${KEY}`);
  };
  const down = await search("Genshin Impact");
  assert.equal(down.status, 502);
  assert.ok(!(await down.text()).includes(KEY));
  assert.equal(answersCached(), 0);
});

test("without the RAWG secret the Playnite answer is the whole answer; with Playnite failing too the relay says so", async () => {
  const noKey = { PLAYNITE_TIMEOUT_MS: "50" };
  const response = await search("Genshin Impact", { "X-Lumen-Client": "1" }, noKey);
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { data: [] });
  assert.equal(rawgCalls().length, 0);

  routes["/api/igdb/search"] = () => new Response("", { status: 500 });
  const failing = await search("Honkai Star Rail", { "X-Lumen-Client": "1" }, noKey);
  assert.equal(failing.status, 503);
  assert.equal(rawgCalls().length, 0);
  assert.equal((await game(-326243, undefined, noKey)).status, 503);
});

test("a rate limiting binding is used when configured", async () => {
  const limited = { ...env, LIMITER: { limit: async () => ({ success: false }) } };
  const response = await search("Genshin Impact", { "X-Lumen-Client": "1" }, limited);
  assert.equal(response.status, 429);
  assert.equal(upstreamCalls.length, 0);
});

test("the app's parser fixture is exactly what the relay sends (core/src/test/resources/igdb/rawg_relay_game.json)", () => {
  const relayFixture = appFixture("rawg_relay_game.json");
  const shots = fixture("screenshots_genshin.json").results;
  const links = storeLinks(fixture("stores_genshin.json").results);
  assert.deepEqual(relayFixture, { data: toGameShape(fixture("game_genshin.json"), shots, links) });
});

// RAWG usage: counting, the monthly budget, RAWG's refusals and the stats endpoint
const STATS_TOKEN = "stats-test-token-abcdef";
/**
 * A D1 database in memory: the answers and usage statements the relay uses, with expiry evaluated like the SQL.
 * [usage] holds "month|kind" -> n; [statements] every statement run.
 */
function fakeD1() {
  const rows = new Map();
  const usage = new Map();
  const statements = [];
  return {
    rows,
    usage,
    statements,
    prepare(sql) {
      return {
        bind(...args) {
          return {
            first: async () => {
              statements.push(sql);
              assert.ok(sql.startsWith("SELECT body, expires_at FROM answers"), sql);
              const [key, now] = args;
              const row = rows.get(key);
              return row && row.expires_at > now ? { body: row.body, expires_at: row.expires_at } : null;
            },
            run: async () => {
              statements.push(sql);
              if (sql.startsWith("INSERT INTO usage")) {
                assert.ok(sql.includes("ON CONFLICT (month, kind) DO UPDATE SET n = n + 1"), sql);
                const [month, kind] = args;
                usage.set(`${month}|${kind}`, (usage.get(`${month}|${kind}`) || 0) + 1);
              } else {
                assert.ok(sql.startsWith("INSERT OR REPLACE INTO answers"), sql);
                const [key, body, found, expires_at, updated_at] = args;
                rows.set(key, { body, found, expires_at, updated_at });
              }
              return { success: true };
            },
            all: async () => {
              statements.push(sql);
              assert.equal(sql, "SELECT kind, n FROM usage WHERE month = ?");
              const [month] = args;
              const results = [...usage].filter(([k]) => k.startsWith(`${month}|`)).map(([k, n]) => ({ kind: k.split("|")[1], n }));
              return { results };
            },
          };
        },
      };
    },
  };
}
const usageReads = (db) => db.statements.filter((sql) => sql.startsWith("SELECT kind")).length;
const stats = (e, auth = `Bearer ${STATS_TOKEN}`, method = "GET") =>
  worker.fetch(new Request(`${BASE}/stats`, { method, headers: auth ? { Authorization: auth } : {} }), e, ctx);

test("the month is the UTC calendar month and the budget is 90% of 20,000 unless configured", () => {
  assert.equal(monthOf(Date.UTC(2026, 11, 31, 23, 59, 59)), "2026-12");
  assert.equal(monthOf(Date.UTC(2027, 0, 1, 0, 0, 0)), "2027-01");
  assert.deepEqual(budgetOf({}), { limit: MONTHLY_LIMIT, budget: 18_000 });
  assert.deepEqual(budgetOf({ MONTHLY_LIMIT: "1000", BUDGET_SHARE: "0.5" }), { limit: 1000, budget: 500 });
  assert.deepEqual(budgetOf({ MONTHLY_LIMIT: "nonsense", BUDGET_SHARE: "7" }), { limit: MONTHLY_LIMIT, budget: MONTHLY_LIMIT });
});

test("every upstream request is one D1 count for the month; cache hits are counted in the isolate only", async () => {
  const CACHE_DB = fakeD1();
  const e = { ...env, CACHE_DB };
  await search("Genshin Impact", undefined, e);
  await Promise.all(pending);
  await search("genshin impact", undefined, e); // edge hit
  await worker.fetch(new Request(`${BASE}/api/igdb/game/-326243`, { headers: { "X-Lumen-Client": "1" } }), e, ctx);
  await Promise.all(pending);
  const month = monthOf(Date.now());
  assert.deepEqual(Object.fromEntries(CACHE_DB.usage), { [`${month}|playnite`]: 1, [`${month}|rawg`]: 4 });
  assert.deepEqual(STORED_KINDS, ["rawg", "playnite", "playnite-fail"]);
  assert.deepEqual(await monthUsage(e), { month, rawgCalls: 4, cacheHits: 1, playniteCalls: 1, playniteFailures: 0, d1Hits: 0, source: "d1" });

  routes["/api/igdb/search"] = () => new Response("", { status: 500 });
  await search("Honkai Star Rail", undefined, e);
  await Promise.all(pending);
  assert.equal(CACHE_DB.usage.get(`${month}|playnite-fail`), 1);
});

test("without D1 every count is the isolate's own", async () => {
  await search("Genshin Impact");
  await Promise.all(pending);
  await search("genshin impact");
  const month = monthOf(Date.now());
  assert.deepEqual(await monthUsage(env), { month, rawgCalls: 1, cacheHits: 1, playniteCalls: 1, playniteFailures: 0, d1Hits: 0, source: "isolate" });
});

test("the month's total is read from D1 at most once a minute and shared through the edge cache", async () => {
  const CACHE_DB = fakeD1();
  CACHE_DB.usage.set("2026-12|rawg", 1234);
  CACHE_DB.usage.set("2026-12|playnite", 50);
  CACHE_DB.usage.set("2026-11|rawg", 99_999);
  const e = { ...env, CACHE_DB };
  const now = Date.UTC(2026, 11, 5, 12);
  assert.deepEqual(await monthUsage(e, now), {
    month: "2026-12", rawgCalls: 1234, cacheHits: 0, playniteCalls: 50, playniteFailures: 0, d1Hits: 0, source: "d1",
  });
  assert.equal(usageReads(CACHE_DB), 1);
  CACHE_DB.usage.set("2026-12|rawg", 2000);
  assert.equal((await monthUsage(e, now + 59_000)).rawgCalls, 1234, "within the minute: no new read");
  resetUsage(); // another isolate: the edge cache shares the total for a minute
  assert.equal((await monthUsage(e, now + 59_000)).rawgCalls, 1234);
  assert.equal(usageReads(CACHE_DB), 1);
  cached.clear(); // the shared copy expired
  assert.equal((await monthUsage(e, now + 120_000)).rawgCalls, 2000);
  assert.equal(usageReads(CACHE_DB), 2);
});

test("D1 failing while counting never costs an answer, and the count falls back to the isolate", async () => {
  const broken = {
    prepare: () => {
      throw new Error("D1 down");
    },
  };
  const rejecting = {
    prepare: () => ({
      bind: () => ({
        first: async () => {
          throw new Error("D1 down");
        },
        run: async () => {
          throw new Error("D1 down");
        },
        all: async () => {
          throw new Error("D1 down");
        },
      }),
    }),
  };
  for (const CACHE_DB of [broken, rejecting]) {
    resetUsage();
    cached.clear();
    const e = { ...env, CACHE_DB };
    const response = await search("Genshin Impact", undefined, e);
    assert.equal(response.status, 200);
    assert.equal((await response.json()).data[0].id, -326243);
    await Promise.all(pending);
    const counted = await monthUsage(e);
    assert.equal(counted.source, "isolate");
    assert.equal(counted.rawgCalls, 1);
    assert.equal(counted.playniteCalls, 1);
  }
});

test("past the budget a new search or game is a temporary 503, never cached; cached answers still come", async () => {
  const e = { ...env, MONTHLY_LIMIT: "4", BUDGET_SHARE: "1" };
  assert.equal((await search("Genshin Impact", undefined, e)).status, 200);
  await Promise.all(pending);
  await worker.fetch(new Request(`${BASE}/api/igdb/game/-326243`, { headers: { "X-Lumen-Client": "1" } }), e, ctx);
  await Promise.all(pending);
  assert.equal(rawgCalls().length, 4, "1 search + 3 for the game: the budget is spent");

  const newSearch = await search("Honkai Star Rail", undefined, e);
  assert.equal(newSearch.status, 503);
  assert.equal(newSearch.headers.get("Retry-After"), "60");
  assert.equal(newSearch.headers.get("Cache-Control"), "no-store");
  assert.equal(newSearch.headers.get("X-Lumen-Budget"), "spent");
  const newGame = await worker.fetch(new Request(`${BASE}/api/igdb/game/-999`, { headers: { "X-Lumen-Client": "1" } }), e, ctx);
  assert.equal(newGame.status, 503);
  assert.equal(rawgCalls().length, 4, "RAWG is not asked");
  assert.equal(answersCached(), 2, "the refusals are not cached");

  assert.equal((await (await search("genshin impact", undefined, e)).json()).data[0].id, -326243, "cached answers still come");
});

test("the budget counts the whole month from D1, and a new month starts over", async () => {
  const CACHE_DB = fakeD1();
  CACHE_DB.usage.set(`${monthOf(Date.now())}|rawg`, 18_000);
  const e = { ...env, CACHE_DB };
  assert.equal((await search("Genshin Impact", undefined, e)).status, 503);
  assert.equal(rawgCalls().length, 0);

  resetUsage();
  await search("Genshin Impact"); // counted in this isolate only
  const nextMonth = new Date();
  nextMonth.setUTCMonth(nextMonth.getUTCMonth() + 1, 1);
  assert.equal((await monthUsage(env, nextMonth.getTime())).rawgCalls, 0);
});

test("RAWG refusing the key (401) or rate limiting (429) pauses RAWG requests for a while, across isolates", async () => {
  routes["/api/games"] = () => new Response("{}", { status: 401 });
  assert.equal((await search("Genshin Impact")).status, 502);
  await Promise.all(pending);
  const paused = await search("Honkai Star Rail");
  assert.equal(paused.status, 503);
  assert.equal(paused.headers.get("Retry-After"), "60", "Lumen is asked to wait at most a minute");
  assert.equal(rawgCalls().length, 1, "no second RAWG request while paused");

  resetUsage(); // another isolate in the same location reads the pause from the edge cache
  assert.equal((await search("Honkai Star Rail")).status, 503);
  assert.equal(rawgCalls().length, 1);

  resetUsage();
  cached.clear();
  routes["/api/games"] = () => new Response("{}", { status: 429, headers: { "Retry-After": "120" } });
  assert.equal((await search("Genshin Impact")).status, 429);
  assert.equal((await search("Genshin Impact")).status, 503);
  assert.equal(rawgCalls().length, 2);
});

test("stats need the bearer token, never show the key, and say nothing without a token configured", async () => {
  const e = { ...env, STATS_TOKEN };
  await search("Genshin Impact", undefined, e);
  await Promise.all(pending);
  await search("Genshin Impact", undefined, e);

  assert.equal((await stats(env)).status, 404, "no STATS_TOKEN set: no endpoint");
  assert.equal((await stats(e, null)).status, 401);
  assert.equal((await stats(e, "Bearer wrong")).status, 401);
  assert.equal((await stats(e, STATS_TOKEN)).status, 401, "the Bearer scheme is required");
  assert.equal((await stats(e, `Bearer ${STATS_TOKEN}x`)).status, 401);
  assert.equal((await stats(e, undefined, "POST")).status, 405);

  const ok = await stats(e);
  assert.equal(ok.status, 200);
  assert.equal(ok.headers.get("Cache-Control"), "no-store");
  const text = await ok.text();
  assert.ok(!text.includes(KEY));
  assert.deepEqual(JSON.parse(text), {
    month: monthOf(Date.now()), rawgCalls: 1, cacheHits: 1, d1Hits: 0, playniteCalls: 1, playniteFailures: 0, playniteCooldownSeconds: 0,
    limit: 20_000, budget: 18_000, overBudget: false, rawgBlockedSeconds: 0, d1: false, source: "isolate",
  });
  assert.equal(upstreamCalls.length, 2, "stats never ask RAWG or Playnite");
});

// Playnite first, RAWG as the fallback, the global D1 cache and the id namespaces
const PLAYNITE_SEARCH = appFixture("gi_search.json");

const cooldownMarker = () => cached.get("https://lumen-game-info-cache/state/playnite-cooldown").clone().json();

test("ids: RAWG ids are negated so they never equal an IGDB id, and come back exactly", () => {
  for (const rawgId of [1, 326243, 401805, 2_147_483_647]) {
    assert.ok(fromRawgId(rawgId) < 0);
    assert.equal(toRawgId(fromRawgId(rawgId)), rawgId);
  }
  assert.equal(fromRawgId(401805), -401805);
  assert.equal(toRawgId(119277), null, "a positive id is IGDB's");
});

test("a name matches as Lumen compares names, and only usable Playnite results are passed on", () => {
  assert.equal(compact("Genshin Impact: 2.0!"), "genshinimpact20");
  assert.equal(hasExact(PLAYNITE_SEARCH.data, "genshin impact"), true);
  assert.equal(hasExact(PLAYNITE_SEARCH.data, "genshin impact 2"), false);
  assert.equal(hasExact([{ id: 1, name: "原神" }], "原神"), true, "no Latin letters: any result counts");
  assert.equal(hasExact([], "原神"), false);
  assert.deepEqual(playniteResults({ data: [{ id: 5, name: "A" }, { id: -3, name: "B" }, { id: "7", name: "C" }, { id: 8 }, null] }), [{ id: 5, name: "A" }]);
  assert.deepEqual(playniteResults({ data: "nope" }), []);
});

test("a search Playnite knows is passed through as sent, asked with Lumen's own User-Agent; RAWG is not asked", async () => {
  routes["/api/igdb/search"] = () => PLAYNITE_SEARCH;
  const response = await search("  Genshin   IMPACT ");
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), PLAYNITE_SEARCH);
  assert.equal(response.headers.get("Cache-Control"), `public, max-age=${FOUND_SECONDS}`);
  assert.equal(rawgCalls().length, 0);
  const [asked] = playniteCalls();
  assert.equal(asked.url, "https://api2.playnite.link/api/igdb/search");
  assert.equal(asked.init.method, "POST");
  assert.deepEqual(JSON.parse(asked.init.body), { SearchTerm: "genshin impact" });
  assert.deepEqual(asked.init.headers, { Accept: "application/json", "User-Agent": USER_AGENT, "Content-Type": "application/json" });
  assert.equal(USER_AGENT, "Lumen-game-info-relay/1.0 (+https://github.com/mattxslv/Lumen)");
  assert.ok(!/playnite/i.test(USER_AGENT), "never presents itself as Playnite");
});

test("an IGDB game (positive id) is Playnite's answer passed through; Playnite's 404 is { data: null }", async () => {
  const response = await game(119277);
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), appFixture("gi_game.json"));
  assert.equal(response.headers.get("Cache-Control"), `public, max-age=${FOUND_SECONDS}`);
  assert.deepEqual(upstreamCalls.map((c) => [c.url, c.init.method]), [["https://api2.playnite.link/api/igdb/game/119277", "GET"]]);
  assert.equal(upstreamCalls[0].init.headers["User-Agent"], USER_AGENT);

  const missing = await game(5);
  assert.deepEqual(await missing.json(), { data: null });
  assert.equal(missing.headers.get("Cache-Control"), `public, max-age=${MISSING_SECONDS}`);
  routes["/api/igdb/game/6"] = () => ({ data: { id: 7, name: "Someone else" } });
  assert.deepEqual(await (await game(6)).json(), { data: null }, "an answer for another id is not taken");
  assert.equal(rawgCalls().length, 0, "RAWG doesn't know IGDB ids");
});

for (const [label, answer] of [
  ["403", () => new Response("forbidden", { status: 403 })],
  ["401", () => new Response("", { status: 401 })],
  ["500", () => new Response("", { status: 500 })],
  ["503", () => new Response("", { status: 503 })],
  ["a non-JSON answer", () => new Response("<html>", { status: 200 })],
]) {
  test(`Playnite answering ${label} falls back to RAWG, kept only days so Playnite is asked again`, async () => {
    routes["/api/igdb/search"] = answer;
    const response = await search("Genshin Impact");
    assert.equal(response.status, 200);
    assert.equal((await response.json()).data[0].id, -326243);
    assert.equal(response.headers.get("Cache-Control"), `public, max-age=${MISSING_SECONDS}`);
    assert.equal(playniteCalls().length, 1);
    assert.equal(rawgCalls().length, 1);
    assert.equal((await monthUsage(env)).playniteFailures, 1);
  });
}

test("Playnite timing out or the network failing falls back to RAWG", async (t) => {
  // AbortSignal.timeout's timer doesn't keep Node's event loop alive (Node 22 ends the test early without this)
  const keepAlive = setInterval(() => {}, 1_000);
  t.after(() => clearInterval(keepAlive));
  const realFetch = globalThis.fetch;
  globalThis.fetch = async (url, init) => {
    if (new URL(url).host !== "api2.playnite.link") return realFetch(url, init);
    upstreamCalls.push({ url, init });
    // never answers: only the relay's timeout ends it
    return new Promise((_, reject) => init.signal.addEventListener("abort", () => reject(init.signal.reason)));
  };
  const timedOut = await search("Genshin Impact");
  assert.equal(timedOut.status, 200);
  assert.equal((await timedOut.json()).data[0].id, -326243);
  assert.equal(rawgCalls().length, 1);

  globalThis.fetch = async (url, init) => {
    if (new URL(url).host === "api2.playnite.link") throw new TypeError("network down");
    return realFetch(url, init);
  };
  const down = await search("Honkai Star Rail");
  assert.equal(down.status, 200);
  assert.equal(rawgCalls().length, 2);
  assert.equal((await monthUsage(env)).playniteFailures, 2);
});

test("Playnite with results but not the game: RAWG's are added after Playnite's", async () => {
  routes["/api/igdb/search"] = () => ({ data: [{ id: 256967, name: "Genshin Impact: All That Glitters" }] });
  const body = await (await search("Genshin Impact")).json();
  assert.deepEqual(body.data.map((r) => r.id), [256967, -326243, -999001]);
  assert.equal(rawgCalls().length, 1);
});

test("Playnite with only other results and RAWG paused: those are kept an hour at the edge, not in D1", async () => {
  const CACHE_DB = fakeD1();
  const e = { ...env, CACHE_DB, MONTHLY_LIMIT: "1", BUDGET_SHARE: "1" };
  routes["/api/igdb/search"] = () => ({ data: [{ id: 256967, name: "Genshin Impact: All That Glitters" }] });
  await search("Honkai", undefined, e); // spends the budget of 1
  await Promise.all(pending);
  const response = await search("Genshin Impact", undefined, e);
  assert.equal(response.status, 200);
  assert.deepEqual((await response.json()).data, [{ id: 256967, name: "Genshin Impact: All That Glitters" }]);
  assert.equal(response.headers.get("Cache-Control"), `public, max-age=${BRIEF_SECONDS}`);
  await Promise.all(pending);
  assert.ok(!CACHE_DB.rows.has("search/genshin%20impact"));

  routes["/api/igdb/search"] = () => ({ data: [] });
  const nothing = await search("Star Rail", undefined, e);
  assert.equal(nothing.status, 503, "nothing from either: a temporary error, not a miss");
  assert.equal(nothing.headers.get("X-Lumen-Budget"), "spent");
});

test("an IGDB game while Playnite fails is a temporary 503, never cached", async () => {
  routes["/api/igdb/game/119277"] = () => new Response("", { status: 502 });
  const response = await game(119277);
  assert.equal(response.status, 503);
  assert.equal(response.headers.get("Retry-After"), "60");
  assert.equal(answersCached(), 0);
  assert.equal(rawgCalls().length, 0);
});

test("after repeated Playnite failures it is left alone for an hour, across isolates; RAWG answers meanwhile", async () => {
  routes["/api/igdb/search"] = () => new Response("forbidden", { status: 403 });
  for (let i = 0; i < PLAYNITE_FAILURE_LIMIT; i++) assert.equal((await search(`game ${i}`)).status, 200);
  await Promise.all(pending);
  assert.equal(playniteCalls().length, PLAYNITE_FAILURE_LIMIT);
  assert.equal((await search("another game")).status, 200);
  assert.equal(playniteCalls().length, PLAYNITE_FAILURE_LIMIT, "not asked while cooling down");
  assert.equal(rawgCalls().length, PLAYNITE_FAILURE_LIMIT + 1);
  assert.equal((await game(119277)).status, 503, "an IGDB game waits for Playnite");
  assert.equal(playniteCalls().length, PLAYNITE_FAILURE_LIMIT);

  resetUsage(); // another isolate reads the cool-down from the edge cache
  await search("yet another game");
  assert.equal(playniteCalls().length, PLAYNITE_FAILURE_LIMIT);
  const left = ((await cooldownMarker()).until - Date.now()) / 1000;
  assert.ok(left > PLAYNITE_COOLDOWN_SECONDS - 5 && left <= PLAYNITE_COOLDOWN_SECONDS, `${left}`);
});

test("one Playnite 429 starts the cool-down at once, for its Retry-After when longer", async () => {
  routes["/api/igdb/search"] = () => new Response("", { status: 429, headers: { "Retry-After": "7200" } });
  await search("Genshin Impact");
  await Promise.all(pending);
  await search("Honkai Star Rail");
  assert.equal(playniteCalls().length, 1);
  assert.ok((await cooldownMarker()).until - Date.now() > 7100 * 1000);
});

test("a Playnite success clears the failures in a row", async () => {
  let fail = true;
  routes["/api/igdb/search"] = () => (fail ? new Response("", { status: 500 }) : { data: [] });
  for (let i = 0; i < PLAYNITE_FAILURE_LIMIT - 1; i++) await search(`fail ${i}`);
  fail = false;
  await search("works");
  fail = true;
  for (let i = 0; i < PLAYNITE_FAILURE_LIMIT - 1; i++) await search(`fail again ${i}`);
  await search("still asked");
  assert.equal(playniteCalls().length, 2 * PLAYNITE_FAILURE_LIMIT);
});

test("the RAWG budget counts only RAWG requests: Playnite answers never spend it", async () => {
  const e = { ...env, MONTHLY_LIMIT: "3", BUDGET_SHARE: "1" };
  routes["/api/igdb/search"] = () => PLAYNITE_SEARCH;
  for (const term of ["Genshin Impact", "genshin impact!", "Genshin-Impact"]) assert.equal((await search(term, undefined, e)).status, 200);
  for (const id of [119277, 119277]) assert.equal((await game(id, undefined, e)).status, 200);
  await Promise.all(pending);
  let counted = await monthUsage(e);
  assert.equal(counted.rawgCalls, 0);
  assert.equal(counted.playniteCalls, 4, "3 searches + 1 game (the second from the cache)");

  routes["/api/igdb/search"] = () => ({ data: [] });
  for (const term of ["one", "two", "three"]) assert.equal((await search(term, undefined, e)).status, 200);
  counted = await monthUsage(e);
  assert.equal(counted.rawgCalls, 3, "only the RAWG fallbacks count");
  assert.equal((await search("four", undefined, e)).status, 503, "RAWG's budget is spent");
  routes["/api/igdb/search"] = () => PLAYNITE_SEARCH;
  assert.equal((await search("genshin impact?", undefined, e)).status, 200, "Playnite still answers past RAWG's budget");
});

test("D1: a new answer is stored for 90 days (found) or 3 days (not found) and read on an edge miss anywhere", async () => {
  const CACHE_DB = fakeD1();
  const e = { ...env, CACHE_DB };
  routes["/api/igdb/search"] = () => PLAYNITE_SEARCH;
  const before = Date.now();
  await search("Genshin Impact", undefined, e);
  await game(5, undefined, e);
  await Promise.all(pending);
  const found = CACHE_DB.rows.get("search/genshin%20impact");
  assert.deepEqual(JSON.parse(found.body), PLAYNITE_SEARCH);
  assert.equal(found.found, 1);
  assert.ok(Math.abs(found.expires_at - before - FOUND_SECONDS * 1000) < 5_000);
  const missing = CACHE_DB.rows.get("game/5");
  assert.equal(missing.found, 0);
  assert.ok(Math.abs(missing.expires_at - before - MISSING_SECONDS * 1000) < 5_000);

  cached.clear(); // another Cloudflare location: its edge cache is empty
  upstreamCalls = [];
  const hit = await search("genshin impact", undefined, e);
  assert.equal(hit.status, 200);
  assert.deepEqual(await hit.json(), PLAYNITE_SEARCH);
  assert.equal(upstreamCalls.length, 0, "D1 answered");
  const maxAge = Number(hit.headers.get("Cache-Control").match(/max-age=(\d+)/)[1]);
  assert.ok(maxAge > FOUND_SECONDS - 10 && maxAge <= FOUND_SECONDS, "the edge keeps it for what is left");
  assert.equal((await monthUsage(e)).d1Hits, 1);
  assert.ok(![...CACHE_DB.usage.keys()].some((k) => k.endsWith("|d1") || k.endsWith("|hit")), "hits cost no D1 write");
  await Promise.all(pending);
  assert.ok(cached.has("https://lumen-game-info-cache/v2/search/genshin%20impact"), "copied to the edge");
});

test("D1: an expired answer is not served; the source is asked again and the row replaced", async () => {
  const CACHE_DB = fakeD1();
  const e = { ...env, CACHE_DB };
  CACHE_DB.rows.set("game/119277", { body: JSON.stringify({ data: null }), found: 0, expires_at: Date.now() - 1, updated_at: 0 });
  assert.equal(await d1Get(e, "game/119277", Date.now()), null);
  const response = await game(119277, undefined, e);
  assert.equal((await response.json()).data.id, 119277);
  assert.equal(playniteCalls().length, 1);
  await Promise.all(pending);
  assert.equal(CACHE_DB.rows.get("game/119277").found, 1);
});

test("D1 failing: the relay carries on with the edge cache alone", async () => {
  const broken = {
    prepare: () => {
      throw new Error("D1 down");
    },
  };
  const e = { ...env, CACHE_DB: broken };
  routes["/api/igdb/search"] = () => PLAYNITE_SEARCH;
  assert.equal((await search("Genshin Impact", undefined, e)).status, 200);
  await Promise.all(pending);
  assert.equal((await search("Genshin Impact", undefined, e)).status, 200);
  assert.equal(playniteCalls().length, 1, "the edge cache answered the second time");
});

test("answers cached before Playnite came first (RAWG ids as positive numbers) are never served", async () => {
  cached.set("https://lumen-game-info-cache/game/119277", new Response(JSON.stringify({ data: { id: 119277, name: "RAWG's game 119277" } })));
  cached.set("https://lumen-game-info-cache/search/genshin%20impact", new Response(JSON.stringify({ data: [{ id: 326243, name: "Genshin Impact" }] })));
  assert.equal((await (await game(119277)).json()).data.name, "Genshin Impact");
  routes["/api/igdb/search"] = () => PLAYNITE_SEARCH;
  assert.equal((await (await search("Genshin Impact")).json()).data[0].id, 119277);
});
