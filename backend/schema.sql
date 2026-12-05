PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS devices (
  id TEXT PRIMARY KEY,
  chat_id TEXT NOT NULL,
  name TEXT NOT NULL DEFAULT 'Fire TV',
  token_hash TEXT NOT NULL UNIQUE,
  created_at INTEGER NOT NULL,
  last_seen INTEGER,
  active INTEGER NOT NULL DEFAULT 1
);
CREATE INDEX IF NOT EXISTS idx_devices_chat ON devices(chat_id, active);

CREATE TABLE IF NOT EXISTS pairing_codes (
  code_hash TEXT PRIMARY KEY,
  device_id TEXT NOT NULL,
  token_hash TEXT NOT NULL,
  device_name TEXT NOT NULL DEFAULT 'Fire TV',
  expires_at INTEGER NOT NULL,
  consumed INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS user_preferences (
  chat_id TEXT PRIMARY KEY,
  selected_device_id TEXT
);

CREATE TABLE IF NOT EXISTS command_queue (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  device_id TEXT NOT NULL,
  action TEXT NOT NULL,
  argument TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL,
  delivered_at INTEGER
);
CREATE INDEX IF NOT EXISTS idx_queue_device ON command_queue(device_id, delivered_at, id);

CREATE TABLE IF NOT EXISTS bot_user_settings (
  chat_id TEXT PRIMARY KEY,
  last_profile TEXT NOT NULL DEFAULT 'J',
  seek_seconds INTEGER NOT NULL DEFAULT 15,
  last_app TEXT NOT NULL DEFAULT 'jiohotstar'
);
CREATE TABLE IF NOT EXISTS bot_sessions (
  chat_id TEXT PRIMARY KEY,
  step TEXT NOT NULL,
  selected_app TEXT NOT NULL DEFAULT 'jiohotstar',
  profile TEXT NOT NULL DEFAULT 'J',
  updated_at INTEGER NOT NULL
);
