import { test, beforeEach } from "node:test";
import assert from "node:assert/strict";
import worker, { upstreamFor, cacheSecondsFor, createLimiter, FOUND_SECONDS, EMPTY_SECONDS, RATE_LIMIT } from "../src/index.js";

const BASE = "https://lumen-art.example.workers.dev";

test("passes Lumen's image requests through with their filters in a fixed order", () => {
  assert.deepEqual(
    upstreamFor(`${BASE}/api/v2/logos/game/5352446?types=static&nsfw=false&humor=false&epilepsy=false`),
    { path: "/logos/game/5352446?epilepsy=false&humor=false&nsfw=false&types=static" },
  );
  assert.deepEqual(
    upstreamFor(`${BASE}/api/v2/grids/game/42?dimensions=1024x1024,512x512&types=static`),
    { path: "/grids/game/42?dimensions=1024x1024%2C512x512&types=static" },
  );
  assert.deepEqual(upstreamFor(`${BASE}/api/v2/heroes/game/7`), { path: "/heroes/game/7" });
  assert.deepEqual(upstreamFor(`${BASE}/api/v2/icons/game/7?mimes=image/png`), { path: "/icons/game/7?mimes=image%2Fpng" });
  assert.deepEqual(upstreamFor(`${BASE}/api/v2/games/steam/2062430`), { path: "/games/steam/2062430" });
  assert.deepEqual(upstreamFor(`${BASE}/api/v2/games/id/5352446`), { path: "/games/id/5352446" });
});

test("a search term is decoded, bounded and re-encoded", () => {
  assert.deepEqual(upstreamFor(`${BASE}/api/v2/search/autocomplete/BALL%20x%20PIT`), { path: "/search/autocomplete/ball%20x%20pit" });
  assert.equal(upstreamFor(`${BASE}/api/v2/search/autocomplete/${"a".repeat(101)}`).status, 400);
  assert.equal(upstreamFor(`${BASE}/api/v2/search/autocomplete/%20%20`).status, 400);
  assert.equal(upstreamFor(`${BASE}/api/v2/search/autocomplete/bad%0Aterm`).status, 400);
  assert.equal(upstreamFor(`${BASE}/api/v2/search/autocomplete/%E0%A4%A`).status, 400);
  assert.equal(upstreamFor(`${BASE}/api/v2/search/autocomplete/x?page=1`).status, 400);
});

test("a search term can't climb SteamGridDB's path or the cache key", () => {
  for (const term of ["..%20", "%20..", "%20.", ".%20", "%2e%2E%20", "%2E%09"]) {
    const target = upstreamFor(`${BASE}/api/v2/search/autocomplete/${term}`);
    assert.equal(target.status, 400, term);
  }
  // a dot inside a real name is fine, and so is a name made of more dots
  assert.deepEqual(upstreamFor(`${BASE}/api/v2/search/autocomplete/...`), { path: "/search/autocomplete/..." });
  assert.deepEqual(upstreamFor(`${BASE}/api/v2/search/autocomplete/Mr.%20Driller`), { path: "/search/autocomplete/mr.%20driller" });
  for (const term of ["...", "Mr.%20Driller", "a%2F..%2Fb"]) {
    const { path } = upstreamFor(`${BASE}/api/v2/search/autocomplete/${term}`);
    assert.ok(new URL(`https://www.steamgriddb.com/api/v2${path}`).pathname.startsWith("/api/v2/search/autocomplete/"), term);
  }
});

test("anything else is refused", () => {
  for (const path of [
    "/api/v2/logos/game/abc",
    "/api/v2/logos/game/12345678901",
    "/api/v2/logos/steam/2062430",
    "/api/v2/grids/game/1/extra",
    "/api/v2/games/steam/-1",
    "/api/v2/users/me",
    "/api/v2/",
    "/",
  ]) {
    assert.equal(upstreamFor(BASE + path).status, 404, path);
  }
  assert.equal(upstreamFor(`${BASE}/api/v2/logos/game/1?key=x`).status, 400);
  assert.equal(upstreamFor(`${BASE}/api/v2/logos/game/1?types=gif`).status, 400);
  assert.equal(upstreamFor(`${BASE}/api/v2/logos/game/1?nsfw=true&nsfw=false`).status, 400);
  assert.equal(upstreamFor(`${BASE}/api/v2/grids/game/1?dimensions=600x900;drop`).status, 400);
  assert.equal(upstreamFor(`${BASE}/api/v2/grids/game/1?page=100`).status, 400);
  assert.equal(upstreamFor(`${BASE}/api/v2/games/steam/1?nsfw=false`).status, 400);
});

test("found art is cached for a week, an empty answer or unknown game for a day, errors never", () => {
  assert.equal(cacheSecondsFor(200, { success: true, data: [{ url: "https://cdn2.steamgriddb.com/x.png" }] }), FOUND_SECONDS);
  assert.equal(cacheSecondsFor(200, { success: true, data: { id: 1 } }), FOUND_SECONDS);
  assert.equal(cacheSecondsFor(200, { success: true, data: [] }), EMPTY_SECONDS);
  assert.equal(cacheSecondsFor(404, { success: false, errors: ["Game not found"] }), EMPTY_SECONDS);
  assert.equal(cacheSecondsFor(200, { success: false }), 0);
  assert.equal(cacheSecondsFor(500, null), 0);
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
let upstreamAnswer;
let cached;
let pending;

beforeEach(() => {
  upstreamCalls = [];
  cached = new Map();
  pending = [];
  upstreamAnswer = () => new Response(JSON.stringify({ success: true, data: [{ id: 1, url: "https://cdn2.steamgriddb.com/logo/a.png" }] }), { status: 200 });
  globalThis.caches = {
    default: {
      match: async (request) => cached.get(request.url)?.clone(),
      put: async (request, response) => void cached.set(request.url, response),
    },
  };
  globalThis.fetch = async (url, init) => {
    upstreamCalls.push({ url, init });
    return upstreamAnswer();
  };
});

const env = { SGDB_KEY: "0123456789abcdef0123456789abcdef" };
const ctx = { waitUntil: (p) => pending.push(p) };
let ipCounter = 0;
const call = (path, headers = { "X-Lumen-Client": "1" }) =>
  worker.fetch(new Request(BASE + path, { headers: { "CF-Connecting-IP": `10.0.0.${++ipCounter % 250}`, ...headers } }), env, ctx);

test("the key goes only to SteamGridDB and the JSON comes back unchanged, then from the cache", async () => {
  const response = await call("/api/v2/logos/game/5352446?types=static");
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { success: true, data: [{ id: 1, url: "https://cdn2.steamgriddb.com/logo/a.png" }] });
  assert.equal(upstreamCalls.length, 1);
  assert.equal(upstreamCalls[0].url, "https://www.steamgriddb.com/api/v2/logos/game/5352446?types=static");
  assert.equal(upstreamCalls[0].init.headers.Authorization, `Bearer ${env.SGDB_KEY}`);
  assert.equal(response.headers.get("Cache-Control"), `public, max-age=${FOUND_SECONDS}`);
  assert.equal(response.headers.get("Access-Control-Allow-Origin"), null, "no CORS: Lumen is not a browser");
  await Promise.all(pending);

  const again = await call("/api/v2/logos/game/5352446?types=static");
  assert.equal(again.status, 200);
  assert.equal(upstreamCalls.length, 1, "served from the cache");
});

test("requests without Lumen's header, other methods and refused paths never reach SteamGridDB", async () => {
  assert.equal((await call("/api/v2/logos/game/1", {})).status, 403);
  const post = await worker.fetch(new Request(`${BASE}/api/v2/logos/game/1`, { method: "POST", headers: { "X-Lumen-Client": "1" } }), env, ctx);
  assert.equal(post.status, 405);
  assert.equal((await call("/api/v2/users/me")).status, 404);
  assert.equal(upstreamCalls.length, 0);
});

test("SteamGridDB refusing the key or failing is a 502 and is not cached; its rate limit is passed on", async () => {
  upstreamAnswer = () => new Response(JSON.stringify({ success: false, errors: ["Authentication Required"] }), { status: 401 });
  const refused = await call("/api/v2/heroes/game/2");
  assert.equal(refused.status, 502);
  assert.equal(cached.size, 0);

  upstreamAnswer = () => new Response("{}", { status: 429, headers: { "Retry-After": "30" } });
  const limited = await call("/api/v2/heroes/game/2");
  assert.equal(limited.status, 429);
  assert.equal(limited.headers.get("Retry-After"), "30");
  assert.equal(cached.size, 0);
});

test("an unknown Steam app is passed on as SteamGridDB's 404 and cached for a day", async () => {
  upstreamAnswer = () => new Response(JSON.stringify({ success: false, errors: ["Game not found"] }), { status: 404 });
  const response = await call("/api/v2/games/steam/999999999");
  assert.equal(response.status, 404);
  assert.equal(response.headers.get("Cache-Control"), `public, max-age=${EMPTY_SECONDS}`);
});

test("without the secret the proxy says so instead of calling SteamGridDB", async () => {
  const response = await worker.fetch(new Request(`${BASE}/api/v2/logos/game/1`, { headers: { "X-Lumen-Client": "1" } }), {}, ctx);
  assert.equal(response.status, 503);
  assert.equal(upstreamCalls.length, 0);
});

test("a rate limiting binding is used when configured", async () => {
  const limited = { ...env, LIMITER: { limit: async () => ({ success: false }) } };
  const response = await worker.fetch(new Request(`${BASE}/api/v2/logos/game/1`, { headers: { "X-Lumen-Client": "1" } }), limited, ctx);
  assert.equal(response.status, 429);
  assert.equal(upstreamCalls.length, 0);
});
