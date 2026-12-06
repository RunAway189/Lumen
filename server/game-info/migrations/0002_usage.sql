-- Lumen game-info relay: upstream requests per UTC month (D1 binding CACHE_DB).
-- kind: "rawg" (counts against RAWG's monthly budget), "playnite" or "playnite-fail"; n: requests so far
CREATE TABLE IF NOT EXISTS usage (
  month TEXT NOT NULL,
  kind TEXT NOT NULL,
  n INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (month, kind)
);
