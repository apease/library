-- Home Library shared schema, version 2 (version 2 added sub_location).
--
-- The `book` table is the same on Android (Room) and Ubuntu (sqlite3), with
-- two platform-only columns noted below. Column names are also the JSON
-- field names used on the sync wire (see docs/sync-protocol.md).

PRAGMA user_version = 2;

CREATE TABLE IF NOT EXISTS book (
    id               TEXT    NOT NULL PRIMARY KEY,      -- UUID v4, lower-case
    title            TEXT    NOT NULL CHECK (length(trim(title)) > 0),
    subtitle         TEXT,
    authors          TEXT    NOT NULL DEFAULT '[]',     -- JSON array of strings
    publisher        TEXT    NOT NULL DEFAULT '',
    published_year   INTEGER,
    isbn13           TEXT    CHECK (isbn13 IS NULL OR length(isbn13) = 13),
    isbn10           TEXT    CHECK (isbn10 IS NULL OR length(isbn10) = 10),
    upc              TEXT    CHECK (upc IS NULL OR length(upc) = 12),
    page_count       INTEGER CHECK (page_count IS NULL OR page_count > 0),
    cover_url        TEXT,
    location         TEXT    NOT NULL
                     CHECK (location IN ('home', 'work', 'ranch', 'loaned', 'other')),
    location_detail  TEXT,
    sub_location     TEXT,                              -- room within the location, e.g. 'bedroom'
    notes            TEXT,
    source           TEXT    NOT NULL DEFAULT 'manual'
                     CHECK (source IN ('openlibrary', 'googlebooks', 'manual')),
    created_at       INTEGER NOT NULL,                  -- Unix epoch milliseconds
    updated_at       INTEGER NOT NULL,                  -- Unix epoch milliseconds
    updated_by       TEXT    NOT NULL,                  -- device_id of last editor
    deleted          INTEGER NOT NULL DEFAULT 0 CHECK (deleted IN (0, 1)),

    -- Android only: 1 while the row has local changes not yet acknowledged
    -- by the sync server.
    dirty            INTEGER NOT NULL DEFAULT 0 CHECK (dirty IN (0, 1)),
    -- Ubuntu only: sync sequence number of the last write to this row.
    server_seq       INTEGER NOT NULL DEFAULT 0,

    CHECK (location NOT IN ('loaned', 'other')
           OR length(trim(coalesce(location_detail, ''))) > 0)
);

CREATE INDEX IF NOT EXISTS book_isbn13     ON book (isbn13);
CREATE INDEX IF NOT EXISTS book_title      ON book (title COLLATE NOCASE);
CREATE INDEX IF NOT EXISTS book_location   ON book (location);
CREATE INDEX IF NOT EXISTS book_dirty      ON book (dirty) WHERE dirty = 1;
CREATE INDEX IF NOT EXISTS book_server_seq ON book (server_seq);

-- Ubuntu only: key/value sync state. Keys: `server_id` (UUID, created once
-- per database), `last_seq` (highest server_seq issued).
CREATE TABLE IF NOT EXISTS sync_meta (
    key    TEXT NOT NULL PRIMARY KEY,
    value  TEXT NOT NULL
);

-- Ubuntu only: phones allowed to sync. The token itself is never stored,
-- only its SHA-256 hex digest.
CREATE TABLE IF NOT EXISTS paired_device (
    token_sha256   TEXT    NOT NULL PRIMARY KEY,
    label          TEXT    NOT NULL,
    device_id      TEXT,                                -- learned on first sync
    created_at     INTEGER NOT NULL,
    last_sync_at   INTEGER,
    revoked        INTEGER NOT NULL DEFAULT 0 CHECK (revoked IN (0, 1))
);
