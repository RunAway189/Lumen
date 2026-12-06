-- Lumen game-info relay: one global copy of every answer (D1 binding CACHE_DB).
-- key: "search/<normalised term, URI-encoded>" or "game/<Lumen id>" (IGDB ids positive, RAWG ids negated)
-- body: the JSON answer as sent to Lumen; found: 1 when it has the game; expires_at / updated_at: ms since the epoch
CREATE TABLE IF NOT EXISTS answers (
  key TEXT PRIMARY KEY NOT NULL,
  body TEXT NOT NULL,
  found INTEGER NOT NULL DEFAULT 0,
  expires_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS answers_expires_at ON answers (expires_at);
