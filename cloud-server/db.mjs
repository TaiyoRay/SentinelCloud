// Storage for SentinelX Cloud: one SQLite file (node:sqlite, WAL) + image blobs on disk.
import crypto from 'node:crypto';
import { DatabaseSync } from 'node:sqlite';

export const now = () => Date.now();

const SCHEMA = `
CREATE TABLE IF NOT EXISTS meta (k TEXT PRIMARY KEY, v TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS users (
  id INTEGER PRIMARY KEY,
  username TEXT NOT NULL UNIQUE,
  kdf_salt TEXT NOT NULL,          -- device-side Argon2id salt (not secret)
  auth_salt TEXT NOT NULL,         -- server-side scrypt salt for the auth key
  auth_hash TEXT NOT NULL,         -- scrypt(authKey) — the password itself never arrives
  wrapped_vk TEXT NOT NULL,        -- the vault key, encrypted by a key only devices can derive
  is_admin INTEGER NOT NULL DEFAULT 0,
  disabled INTEGER NOT NULL DEFAULT 0,
  seq INTEGER NOT NULL DEFAULT 0,  -- change counter for this account
  created_at INTEGER NOT NULL,
  last_seen INTEGER
);
CREATE TABLE IF NOT EXISTS sessions (
  token_hash TEXT PRIMARY KEY,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  device TEXT
);
CREATE TABLE IF NOT EXISTS invites (
  code TEXT PRIMARY KEY,
  created_by INTEGER,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  is_admin INTEGER NOT NULL DEFAULT 0,
  used_by INTEGER,
  used_at INTEGER,
  note TEXT
);
CREATE TABLE IF NOT EXISTS items (
  user_id INTEGER NOT NULL,
  uid TEXT NOT NULL,
  seq INTEGER NOT NULL,
  deleted INTEGER NOT NULL DEFAULT 0,
  blob TEXT,                       -- base64(iv || AES-256-GCM ciphertext), null when deleted
  updated_at INTEGER NOT NULL,
  PRIMARY KEY (user_id, uid)
);
CREATE INDEX IF NOT EXISTS items_by_seq ON items (user_id, seq);
CREATE TABLE IF NOT EXISTS blobs (
  user_id INTEGER NOT NULL,
  name TEXT NOT NULL,
  size INTEGER NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (user_id, name)
);
`;

export function openDb(file) {
  const db = new DatabaseSync(file);
  db.exec('PRAGMA journal_mode = WAL; PRAGMA synchronous = NORMAL; PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 5000;');
  db.exec(SCHEMA);
  db.secret = () => {
    const row = db.prepare("SELECT v FROM meta WHERE k = 'secret'").get();
    if (row) return Buffer.from(row.v, 'base64');
    const s = crypto.randomBytes(32);
    db.prepare("INSERT INTO meta (k, v) VALUES ('secret', ?)").run(s.toString('base64'));
    return s;
  };
  return db;
}
