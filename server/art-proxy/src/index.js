// Lumen's SteamGridDB proxy (D-6). Holds one SteamGridDB API key as the Worker secret SGDB_KEY, so Lumen gets SteamGridDB
// art without a personal key and no key ships in the APK. Only the read endpoints Lumen uses are open, inputs are
// checked, answers are cached at the edge, and SteamGridDB's JSON is returned unchanged (image URLs stay on SteamGridDB's
// CDN: the worker never carries image bytes).

const SGDB = "https://www.steamgriddb.com/api/v2";
export const FOUND_SECONDS = 7 * 24 * 3600;
export const EMPTY_SECONDS = 24 * 3600;
export const MAX_TERM_LENGTH = 100;
export const RATE_LIMIT = 120; // requests per IP per minute (Lumen asks at most about one a second)
const RATE_WINDOW_MS = 60_000;
const MAX_TRACKED_IPS = 5_000;

// query parameters SteamGridDB's image endpoints take, each with the values allowed through
const LIST = (item, max) => new RegExp(`^${item}(?:,${item}){0,${max - 1}}$`);
export const IMAGE_PARAMS = {
  styles: LIST("[a-z_]{1,24}", 8),
  dimensions: LIST("\\d{2,4}x\\d{2,4}", 8),
  mimes: LIST("image/(?:png|jpeg|webp|vnd\\.microsoft\\.icon)", 4),
  types: LIST("(?:static|animated)", 2),
  nsfw: /^(?:true|false|any)$/,
  humor: /^(?:true|false|any)$/,
  epilepsy: /^(?:true|false|any)$/,
  page: /^\d{1,2}$/,
};

const ID = "(\\d{1,10})";
const ROUTES = [
  { pattern: new RegExp(`^/api/v2/(grids|heroes|logos|icons)/game/${ID}$`), params: IMAGE_PARAMS, path: (m) => `/${m[1]}/game/${m[2]}` },
  { pattern: new RegExp(`^/api/v2/games/steam/${ID}$`), params: {}, path: (m) => `/games/steam/${m[1]}` },
  { pattern: new RegExp(`^/api/v2/games/id/${ID}$`), params: {}, path: (m) => `/games/id/${m[1]}` },
  { pattern: /^\/api\/v2\/search\/autocomplete\/([^/]+)$/, params: {}, path: (m) => searchPath(m[1]) },
];

/**
 * The SteamGridDB path and query for a request URL, or `{ status, error }` when it isn't one Lumen may make. The query is
 * rebuilt from allowed parameters in a fixed order, so it is also the cache key.
 */
export function upstreamFor(requestUrl) {
  const url = new URL(requestUrl);
  for (const route of ROUTES) {
    const match = url.pathname.match(route.pattern);
    if (!match) continue;
    const path = route.path(match);
    if (path === null) return { status: 400, error: "bad search term" };
    const query = new URLSearchParams();
    for (const [name, value] of url.searchParams) {
      const allowed = route.params[name];
      if (!allowed) return { status: 400, error: `parameter not allowed: ${name.slice(0, 32)}` };
      if (!allowed.test(value) || query.has(name)) return { status: 400, error: `bad value for ${name}` };
      query.set(name, value);
    }
    query.sort();
    const qs = query.toString();
    return { path: qs ? `${path}?${qs}` : path };
  }
  return { status: 404, error: "not found" };
}

function searchPath(raw) {
  let term;
  try {
    term = decodeURIComponent(raw).trim();
  } catch {
    return null;
  }
  // eslint-disable-next-line no-control-regex
  if (!term || term.length > MAX_TERM_LENGTH || /[\u0000-\u001f\u007f]/.test(term)) return null;
  // "." and ".." stay unencoded and would climb SteamGridDB's path (with the proxy's key) and the cache key's
  if (term === "." || term === "..") return null;
  return `/search/autocomplete/${encodeURIComponent(term.toLowerCase())}`;
}

/** How long an answer is cached: found art for a week, an empty list or an unknown game for a day, anything else never. */
export function cacheSecondsFor(status, body) {
  if (status === 404) return EMPTY_SECONDS;
  if (status !== 200 || !body || body.success !== true) return 0;
  const data = body.data;
  const empty = data === null || data === undefined || (Array.isArray(data) && data.length === 0);
  return empty ? EMPTY_SECONDS : FOUND_SECONDS;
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

export default {
  async fetch(request, env, ctx) {
    try {
      return await handle(request, env, ctx);
    } catch {
      return json({ success: false, errors: ["proxy error"] }, 502);
    }
  },
};

async function handle(request, env, ctx) {
  if (request.method !== "GET") return json({ success: false, errors: ["method not allowed"] }, 405, { Allow: "GET" });
  if (request.headers.get("X-Lumen-Client") !== "1") return json({ success: false, errors: ["not a Lumen client"] }, 403);

  const ip = request.headers.get("CF-Connecting-IP") || "unknown";
  const allowed = env.LIMITER ? (await env.LIMITER.limit({ key: ip })).success : limiter(ip, Date.now());
  if (!allowed) return json({ success: false, errors: ["rate limited"] }, 429, { "Retry-After": "60" });

  const target = upstreamFor(request.url);
  if (target.error) return json({ success: false, errors: [target.error] }, target.status);

  const cache = caches.default;
  const cacheKey = new Request(`https://lumen-art-cache${target.path}`);
  const hit = await cache.match(cacheKey);
  if (hit) return hit;

  if (!env.SGDB_KEY) return json({ success: false, errors: ["SGDB_KEY is not set"] }, 503);
  const upstream = await fetch(SGDB + target.path, {
    headers: { Authorization: `Bearer ${env.SGDB_KEY}`, Accept: "application/json", "User-Agent": "Lumen art proxy" },
  });
  if (upstream.status === 429) {
    return json({ success: false, errors: ["SteamGridDB rate limit"] }, 429, { "Retry-After": upstream.headers.get("Retry-After") || "60" });
  }
  // a refused key or SteamGridDB failing is the proxy's problem, never passed on as the client's
  if (upstream.status !== 200 && upstream.status !== 404) return json({ success: false, errors: [`SteamGridDB answered ${upstream.status}`] }, 502);

  const text = await upstream.text();
  let body = null;
  try {
    body = JSON.parse(text);
  } catch {
    return json({ success: false, errors: ["SteamGridDB answered with something other than JSON"] }, 502);
  }
  const seconds = cacheSecondsFor(upstream.status, body);
  const headers = { "Content-Type": "application/json" };
  if (seconds > 0) headers["Cache-Control"] = `public, max-age=${seconds}`;
  const response = new Response(text, { status: upstream.status, headers });
  if (seconds > 0) ctx.waitUntil(cache.put(cacheKey, response.clone()));
  return response;
}

function json(body, status = 200, headers = {}) {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json", ...headers } });
}
