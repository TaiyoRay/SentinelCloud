// SentinelX Cloud — a zero-knowledge sync server for the SentinelX desktop app.
//
// The server never sees a vault. Every record and image arrives already encrypted
// with a vault key that only the user's devices hold; the server keeps opaque blobs,
// a per-user change counter, and a proof-of-password (a hash of a key derived on the
// device from the password — never the password, never the encryption key).
//
// Protocol: docs/CLOUD.md in this repo. No dependencies: node:http, node:crypto and
// the built-in node:sqlite (Node 22.13+).

import http from 'node:http';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { openDb, now } from './db.mjs';

export const VERSION = '1.0.0';

const MAX_JSON = 16 * 1024 * 1024;        // one sync batch
const MAX_ITEM = 4 * 1024 * 1024;         // one encrypted record (base64)
const MAX_BLOB = 32 * 1024 * 1024;        // one encrypted image
const PULL_LIMIT_MAX = 1000;
const SESSION_DAYS = 90;
const USERNAME = /^[a-z0-9][a-z0-9._-]{2,31}$/;
const BLOB_NAME = /^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$/;
const UID = /^[A-Za-z0-9-]{8,64}$/;

// ── small helpers ─────────────────────────────────────────────────────────────

class HttpError extends Error {
  constructor(status, code, message) { super(message || code); this.status = status; this.code = code; }
}
const bad = (code, message) => new HttpError(400, code, message);

function b64bytes(value, field, exact, max) {
  if (typeof value !== 'string' || !/^[A-Za-z0-9+/_-]*={0,2}$/.test(value)) throw bad('invalid_' + field);
  const buf = Buffer.from(value, 'base64');
  if (exact !== undefined && buf.length !== exact) throw bad('invalid_' + field);
  if (max !== undefined && buf.length > max) throw bad('invalid_' + field);
  return buf;
}
const sha256 = (s) => crypto.createHash('sha256').update(s).digest('hex');
const scrypt = (key, salt) => crypto.scryptSync(key, salt, 32, { N: 16384, r: 8, p: 1 });

/** Join codes: 12 symbols without look-alikes, shown as XXXX-XXXX-XXXX. */
const CODE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
export function newJoinCode() {
  const bytes = crypto.randomBytes(12);
  let s = '';
  for (const b of bytes) s += CODE_ALPHABET[b % CODE_ALPHABET.length];
  return `${s.slice(0, 4)}-${s.slice(4, 8)}-${s.slice(8, 12)}`;
}
export const normalizeCode = (c) => String(c || '').toUpperCase().replace(/[^A-Z0-9]/g, '').replace(/(.{4})(?=.)/g, '$1-');

// ── rate limiting (in memory; one process) ────────────────────────────────────

const buckets = new Map();
function limit(key, max, windowMs) {
  const t = Date.now();
  let b = buckets.get(key);
  if (!b || b.reset <= t) { b = { n: 0, reset: t + windowMs }; buckets.set(key, b); }
  b.n++;
  if (b.n > max) throw new HttpError(429, 'rate_limited', 'Too many attempts. Wait a few minutes and try again.');
}
setInterval(() => { const t = Date.now(); for (const [k, b] of buckets) if (b.reset <= t) buckets.delete(k); }, 60_000).unref();

function clientIp(req) {
  const peer = req.socket.remoteAddress || '';
  // cloudflared reaches us through the docker proxy, so the peer is a private
  // address; only then is the Cloudflare header trusted.
  const privatePeer = /^(::ffff:)?(127\.|10\.|172\.(1[6-9]|2\d|3[01])\.|192\.168\.)|^::1$/.test(peer);
  const cf = req.headers['cf-connecting-ip'];
  return privatePeer && typeof cf === 'string' ? cf : peer;
}

// ── request plumbing ──────────────────────────────────────────────────────────

function readBody(req, max) {
  return new Promise((resolve, reject) => {
    const declared = Number(req.headers['content-length'] || 0);
    if (declared > max) { reject(new HttpError(413, 'too_large')); req.resume(); return; }
    const chunks = []; let size = 0;
    req.on('data', (c) => {
      size += c.length;
      if (size > max) { reject(new HttpError(413, 'too_large')); req.destroy(); return; }
      chunks.push(c);
    });
    req.on('end', () => resolve(Buffer.concat(chunks)));
    req.on('error', reject);
  });
}
async function readJson(req) {
  const body = await readBody(req, MAX_JSON);
  try { return body.length ? JSON.parse(body.toString('utf8')) : {}; } catch { throw bad('invalid_json'); }
}
function send(res, status, obj) {
  const body = JSON.stringify(obj);
  res.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'cache-control': 'no-store',
    'x-content-type-options': 'nosniff',
    'content-length': Buffer.byteLength(body),
  });
  res.end(body);
}

// ── the app ───────────────────────────────────────────────────────────────────

export function createServer({ dataDir, log = console.log }) {
  fs.mkdirSync(path.join(dataDir, 'blobs'), { recursive: true });
  const db = openDb(path.join(dataDir, 'cloud.db'));
  const secret = db.secret();

  const q = {
    userByName: db.prepare('SELECT * FROM users WHERE username = ?'),
    userById: db.prepare('SELECT * FROM users WHERE id = ?'),
    session: db.prepare('SELECT * FROM sessions WHERE token_hash = ?'),
    touchSession: db.prepare('UPDATE sessions SET expires_at = ? WHERE token_hash = ?'),
    touchUser: db.prepare('UPDATE users SET last_seen = ? WHERE id = ?'),
    newSession: db.prepare('INSERT INTO sessions (token_hash, user_id, created_at, expires_at, device) VALUES (?, ?, ?, ?, ?)'),
    dropSession: db.prepare('DELETE FROM sessions WHERE token_hash = ?'),
    dropOtherSessions: db.prepare('DELETE FROM sessions WHERE user_id = ? AND token_hash != ?'),
    invite: db.prepare('SELECT * FROM invites WHERE code = ?'),
    useInvite: db.prepare('UPDATE invites SET used_by = ?, used_at = ? WHERE code = ? AND used_by IS NULL'),
    newInvite: db.prepare('INSERT INTO invites (code, created_by, created_at, expires_at, is_admin, note) VALUES (?, ?, ?, ?, ?, ?)'),
    listInvites: db.prepare('SELECT i.*, u.username AS used_by_name FROM invites i LEFT JOIN users u ON u.id = i.used_by ORDER BY i.created_at DESC LIMIT 100'),
    dropInvite: db.prepare('DELETE FROM invites WHERE code = ? AND used_by IS NULL'),
    newUser: db.prepare('INSERT INTO users (username, kdf_salt, auth_salt, auth_hash, wrapped_vk, is_admin, created_at, last_seen) VALUES (?, ?, ?, ?, ?, ?, ?, ?)'),
    setPassword: db.prepare('UPDATE users SET kdf_salt = ?, auth_salt = ?, auth_hash = ?, wrapped_vk = ? WHERE id = ?'),
    setDisabled: db.prepare('UPDATE users SET disabled = ? WHERE username = ?'),
    listUsers: db.prepare(`SELECT u.username, u.is_admin, u.disabled, u.created_at, u.last_seen,
        (SELECT COUNT(*) FROM items i WHERE i.user_id = u.id AND i.deleted = 0) AS items,
        (SELECT COALESCE(SUM(LENGTH(blob)), 0) FROM items i WHERE i.user_id = u.id) AS item_bytes,
        (SELECT COALESCE(SUM(size), 0) FROM blobs b WHERE b.user_id = u.id) AS blob_bytes,
        (SELECT COUNT(*) FROM blobs b WHERE b.user_id = u.id) AS blobs
      FROM users u ORDER BY u.created_at`),
    pull: db.prepare('SELECT uid, seq, deleted, blob FROM items WHERE user_id = ? AND seq > ? ORDER BY seq LIMIT ?'),
    item: db.prepare('SELECT seq FROM items WHERE user_id = ? AND uid = ?'),
    upsertItem: db.prepare(`INSERT INTO items (user_id, uid, seq, deleted, blob, updated_at) VALUES (?, ?, ?, ?, ?, ?)
      ON CONFLICT(user_id, uid) DO UPDATE SET seq = excluded.seq, deleted = excluded.deleted, blob = excluded.blob, updated_at = excluded.updated_at`),
    bumpSeq: db.prepare('UPDATE users SET seq = seq + 1 WHERE id = ? RETURNING seq'),
    userSeq: db.prepare('SELECT seq FROM users WHERE id = ?'),
    blob: db.prepare('SELECT size FROM blobs WHERE user_id = ? AND name = ?'),
    putBlob: db.prepare('INSERT INTO blobs (user_id, name, size, created_at) VALUES (?, ?, ?, ?) ON CONFLICT(user_id, name) DO UPDATE SET size = excluded.size'),
  };

  const publicUser = (u) => ({ username: u.username, isAdmin: !!u.is_admin, createdAt: u.created_at });

  function verifyAuth(user, authKey) {
    const expected = Buffer.from(user.auth_hash, 'base64');
    const got = scrypt(authKey, Buffer.from(user.auth_salt, 'base64'));
    return crypto.timingSafeEqual(expected, got);
  }

  function issueSession(userId, device) {
    const token = crypto.randomBytes(32).toString('base64url');
    const t = now();
    q.newSession.run(sha256(token), userId, t, t + SESSION_DAYS * 86400_000, String(device || '').slice(0, 80));
    return token;
  }

  function authed(req) {
    const h = req.headers.authorization || '';
    const m = /^Bearer ([A-Za-z0-9_-]{20,})$/.exec(h);
    if (!m) throw new HttpError(401, 'unauthorized', 'Sign in again.');
    const hash = sha256(m[1]);
    const s = q.session.get(hash);
    const t = now();
    if (!s || s.expires_at < t) throw new HttpError(401, 'unauthorized', 'Your session expired. Sign in again.');
    const user = q.userById.get(s.user_id);
    if (!user || user.disabled) throw new HttpError(403, 'disabled', 'This account is disabled.');
    // Sliding expiry, written at most once an hour.
    if (s.expires_at - t < (SESSION_DAYS * 86400_000) - 3600_000) q.touchSession.run(t + SESSION_DAYS * 86400_000, hash);
    if (!user.last_seen || t - user.last_seen > 60_000) q.touchUser.run(t, user.id);
    return { user, tokenHash: hash };
  }
  const admin = (req) => {
    const a = authed(req);
    if (!a.user.is_admin) throw new HttpError(403, 'forbidden', 'Only the admin can do that.');
    return a;
  };

  function blobPath(userId, name) {
    return path.join(dataDir, 'blobs', String(userId), name);
  }

  // ── handlers ──────────────────────────────────────────────────────────────

  const routes = {
    'GET /api/v1/health': async () => ({ ok: true, version: VERSION }),

    // The KDF salt is needed before the device can derive anything. An unknown name
    // gets a stable fake salt so the answer does not reveal who has an account.
    'POST /api/v1/prelogin': async (req) => {
      limit('pre:' + clientIp(req), 60, 10 * 60_000);
      const { username } = await readJson(req);
      const name = String(username || '').trim().toLowerCase();
      const u = q.userByName.get(name);
      const salt = u ? u.kdf_salt : crypto.createHmac('sha256', secret).update('salt:' + name).digest().subarray(0, 16).toString('base64');
      return { kdfSalt: salt };
    },

    'POST /api/v1/register': async (req) => {
      limit('reg:' + clientIp(req), 20, 10 * 60_000);
      const b = await readJson(req);
      const name = String(b.username || '').trim().toLowerCase();
      if (!USERNAME.test(name)) throw bad('invalid_username', 'Usernames are 3–32 characters: letters, digits, dot, dash or underscore.');
      const kdfSalt = b64bytes(b.kdfSalt, 'kdfSalt', 16);
      const authKey = b64bytes(b.authKey, 'authKey', 32);
      const wrapped = b64bytes(b.wrappedVK, 'wrappedVK', undefined, 256);
      if (wrapped.length < 28) throw bad('invalid_wrappedVK');
      const code = normalizeCode(b.joinCode);
      const invite = q.invite.get(code);
      if (!invite || invite.used_by || invite.expires_at < now()) throw bad('invalid_join_code', 'That join code is wrong, used or expired. Ask for a new one.');
      if (q.userByName.get(name)) throw new HttpError(409, 'username_taken', 'That username is taken.');
      const authSalt = crypto.randomBytes(16);
      const t = now();
      db.exec('BEGIN IMMEDIATE');
      try {
        const r = q.newUser.run(name, kdfSalt.toString('base64'), authSalt.toString('base64'),
          scrypt(authKey, authSalt).toString('base64'), wrapped.toString('base64'), invite.is_admin ? 1 : 0, t, t);
        const userId = Number(r.lastInsertRowid);
        if (q.useInvite.run(userId, t, code).changes !== 1) throw bad('invalid_join_code', 'That join code was just used.');
        db.exec('COMMIT');
        log(`register ${name}${invite.is_admin ? ' (admin)' : ''}`);
        const user = q.userById.get(userId);
        return { token: issueSession(userId, b.device), user: publicUser(user) };
      } catch (e) { db.exec('ROLLBACK'); throw e; }
    },

    'POST /api/v1/login': async (req) => {
      const ip = clientIp(req);
      limit('login:' + ip, 40, 10 * 60_000);
      const b = await readJson(req);
      const name = String(b.username || '').trim().toLowerCase();
      const authKey = b64bytes(b.authKey, 'authKey', 32);
      const u = q.userByName.get(name);
      // Count failures per account too, so a botnet can't grind one password.
      if (!u || !verifyAuth(u, authKey)) {
        limit('fail:' + name, 10, 15 * 60_000);
        throw new HttpError(401, 'wrong_login', 'Wrong username or password.');
      }
      if (u.disabled) throw new HttpError(403, 'disabled', 'This account is disabled.');
      q.touchUser.run(now(), u.id);
      return { token: issueSession(u.id, b.device), wrappedVK: u.wrapped_vk, user: publicUser(u) };
    },

    'POST /api/v1/logout': async (req) => {
      const { tokenHash } = authed(req);
      q.dropSession.run(tokenHash);
      return { ok: true };
    },

    'GET /api/v1/me': async (req) => {
      const { user } = authed(req);
      return { user: publicUser(user), seq: user.seq };
    },

    // New password: the device re-derives, re-wraps the same vault key and proves the
    // old password. Every other device is signed out.
    'POST /api/v1/password': async (req) => {
      const { user, tokenHash } = authed(req);
      limit('pw:' + user.id, 10, 15 * 60_000);
      const b = await readJson(req);
      if (!verifyAuth(user, b64bytes(b.currentAuthKey, 'currentAuthKey', 32))) throw new HttpError(401, 'wrong_login', 'The current password is wrong.');
      const kdfSalt = b64bytes(b.kdfSalt, 'kdfSalt', 16);
      const authKey = b64bytes(b.authKey, 'authKey', 32);
      const wrapped = b64bytes(b.wrappedVK, 'wrappedVK', undefined, 256);
      const authSalt = crypto.randomBytes(16);
      q.setPassword.run(kdfSalt.toString('base64'), authSalt.toString('base64'), scrypt(authKey, authSalt).toString('base64'), wrapped.toString('base64'), user.id);
      q.dropOtherSessions.run(user.id, tokenHash);
      return { ok: true };
    },

    // ── sync ────────────────────────────────────────────────────────────────
    'GET /api/v1/sync': async (req, url) => {
      const { user } = authed(req);
      const since = Math.max(0, parseInt(url.searchParams.get('since') || '0', 10) || 0);
      const lim = Math.min(PULL_LIMIT_MAX, Math.max(1, parseInt(url.searchParams.get('limit') || '500', 10) || 500));
      const rows = q.pull.all(user.id, since, lim + 1);
      const more = rows.length > lim;
      const items = rows.slice(0, lim).map((r) => ({ uid: r.uid, seq: r.seq, deleted: !!r.deleted, blob: r.deleted ? null : r.blob }));
      const cursor = items.length ? items[items.length - 1].seq : since;
      return { items, cursor, more, head: q.userSeq.get(user.id).seq };
    },

    // Each item names the seq it was based on. If the server holds anything newer, the
    // item is refused as a conflict and the device pulls before trying again.
    'POST /api/v1/sync': async (req) => {
      const { user } = authed(req);
      const b = await readJson(req);
      if (!Array.isArray(b.items) || b.items.length > 2000) throw bad('invalid_items');
      for (const it of b.items) {
        if (!it || typeof it.uid !== 'string' || !UID.test(it.uid)) throw bad('invalid_uid');
        if (!Number.isInteger(it.baseSeq) || it.baseSeq < 0) throw bad('invalid_baseSeq');
        if (!it.deleted) {
          if (typeof it.blob !== 'string' || it.blob.length > MAX_ITEM || !/^[A-Za-z0-9+/]+={0,2}$/.test(it.blob)) throw bad('invalid_blob');
        }
      }
      const results = [];
      const t = now();
      db.exec('BEGIN IMMEDIATE');
      try {
        for (const it of b.items) {
          const cur = q.item.get(user.id, it.uid);
          if ((cur ? cur.seq : 0) !== it.baseSeq) { results.push({ uid: it.uid, ok: false, conflict: true }); continue; }
          if (!cur && it.deleted) { results.push({ uid: it.uid, ok: true, seq: 0 }); continue; }   // nothing to delete
          const seq = q.bumpSeq.get(user.id).seq;
          q.upsertItem.run(user.id, it.uid, seq, it.deleted ? 1 : 0, it.deleted ? null : it.blob, t);
          results.push({ uid: it.uid, ok: true, seq });
        }
        db.exec('COMMIT');
      } catch (e) { db.exec('ROLLBACK'); throw e; }
      return { results };
    },

    // ── images ──────────────────────────────────────────────────────────────
    'POST /api/v1/blobs/missing': async (req) => {
      const { user } = authed(req);
      const b = await readJson(req);
      if (!Array.isArray(b.names) || b.names.length > 20000) throw bad('invalid_names');
      const missing = b.names.filter((n) => typeof n === 'string' && BLOB_NAME.test(n) && !q.blob.get(user.id, n));
      return { missing };
    },
  };

  // Routes with a path parameter.
  async function blobRoute(req, res, method, name) {
    const { user } = authed(req);
    if (!BLOB_NAME.test(name)) throw bad('invalid_name');
    const file = blobPath(user.id, name);
    if (method === 'PUT') {
      const body = await readBody(req, MAX_BLOB);
      if (body.length < 28) throw bad('invalid_blob');
      fs.mkdirSync(path.dirname(file), { recursive: true });
      const tmp = file + '.part-' + crypto.randomBytes(4).toString('hex');
      fs.writeFileSync(tmp, body);
      fs.renameSync(tmp, file);
      q.putBlob.run(user.id, name, body.length, now());
      return send(res, 200, { ok: true });
    }
    if (method === 'GET') {
      if (!q.blob.get(user.id, name) || !fs.existsSync(file)) throw new HttpError(404, 'not_found');
      const stat = fs.statSync(file);
      res.writeHead(200, { 'content-type': 'application/octet-stream', 'content-length': stat.size, 'cache-control': 'no-store' });
      fs.createReadStream(file).pipe(res);
      return;
    }
    throw new HttpError(405, 'method_not_allowed');
  }

  async function adminRoute(req, res, method, rest) {
    admin(req);
    if (method === 'GET' && rest === 'users') {
      return send(res, 200, { users: q.listUsers.all().map((u) => ({
        username: u.username, isAdmin: !!u.is_admin, disabled: !!u.disabled, createdAt: u.created_at,
        lastSeen: u.last_seen, items: u.items, bytes: Number(u.item_bytes) + Number(u.blob_bytes), images: u.blobs,
      })) });
    }
    if (method === 'GET' && rest === 'invites') {
      const t = now();
      return send(res, 200, { invites: q.listInvites.all().map((i) => ({
        code: i.code, createdAt: i.created_at, expiresAt: i.expires_at, note: i.note || '', isAdmin: !!i.is_admin,
        usedBy: i.used_by_name || null, usedAt: i.used_at || null, expired: !i.used_by && i.expires_at < t,
      })) });
    }
    if (method === 'POST' && rest === 'invites') {
      const { user } = authed(req);
      const b = await readJson(req);
      const days = Math.min(30, Math.max(1, parseInt(b.days || 7, 10) || 7));
      const code = newJoinCode();
      const t = now();
      q.newInvite.run(code, user.id, t, t + days * 86400_000, 0, String(b.note || '').slice(0, 60));
      log(`invite created by ${user.username}`);
      return send(res, 200, { code, expiresAt: t + days * 86400_000 });
    }
    const del = /^invites\/([A-Z0-9-]{4,20})$/.exec(rest);
    if (method === 'DELETE' && del) {
      return send(res, 200, { ok: q.dropInvite.run(normalizeCode(del[1])).changes === 1 });
    }
    const dis = /^users\/([a-z0-9._-]{3,32})\/disabled$/.exec(rest);
    if (method === 'POST' && dis) {
      const { user } = authed(req);
      if (dis[1] === user.username) throw bad('cannot_disable_self', 'You cannot disable your own account.');
      const b = await readJson(req);
      return send(res, 200, { ok: q.setDisabled.run(b.disabled ? 1 : 0, dis[1]).changes === 1 });
    }
    throw new HttpError(404, 'not_found');
  }

  const server = http.createServer(async (req, res) => {
    const started = Date.now();
    let status = 200;
    try {
      const url = new URL(req.url, 'http://local');
      const method = req.method;
      const key = `${method} ${url.pathname}`;
      if (routes[key]) {
        const out = await routes[key](req, url);
        send(res, 200, out);
      } else if (url.pathname.startsWith('/api/v1/blobs/') && url.pathname !== '/api/v1/blobs/missing') {
        await blobRoute(req, res, method, decodeURIComponent(url.pathname.slice('/api/v1/blobs/'.length)));
      } else if (url.pathname.startsWith('/api/v1/admin/')) {
        await adminRoute(req, res, method, url.pathname.slice('/api/v1/admin/'.length));
      } else {
        throw new HttpError(404, 'not_found');
      }
    } catch (e) {
      status = e instanceof HttpError ? e.status : 500;
      if (status === 500) log('error ' + (e && e.stack || e));
      if (!res.headersSent) send(res, status, { error: e instanceof HttpError ? e.code : 'server_error', message: e instanceof HttpError ? e.message : 'Something went wrong on the server.' });
      else res.destroy();
    } finally {
      if (status >= 400 && status !== 401) log(`${req.method} ${req.url.split('?')[0]} ${status} ${Date.now() - started}ms`);
    }
  });
  server.requestTimeout = 120_000;
  server.headersTimeout = 30_000;
  return { server, db };
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const port = Number(process.env.PORT || 4700);
  const { server } = createServer({ dataDir: process.env.DATA_DIR || '/data' });
  server.listen(port, '0.0.0.0', () => console.log(`sentinel-cloud ${VERSION} on :${port}`));
  const stop = () => server.close(() => process.exit(0));
  process.on('SIGTERM', stop); process.on('SIGINT', stop);
}
