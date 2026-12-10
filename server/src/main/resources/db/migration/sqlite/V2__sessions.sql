-- F1 T3 (R-23): sessions store the SHA-256 of the token, never the token.
CREATE TABLE IF NOT EXISTS sessions (token_hash VARCHAR(64) PRIMARY KEY, email VARCHAR(320) NOT NULL, created_at BIGINT NOT NULL, last_seen_at BIGINT NOT NULL);
CREATE INDEX sessions_email ON sessions (email);
