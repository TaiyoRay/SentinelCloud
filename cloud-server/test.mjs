// node --test --no-warnings test.mjs   (Node 22.13+; runs in the node:22-alpine image)
import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import crypto from 'node:crypto';
import { createServer, normalizeCode } from './server.mjs';
import { now } from './db.mjs';

const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'sxc-'));
const { server, db } = createServer({ dataDir: dir, log: () => {} });
await new Promise((r) => server.listen(0, '127.0.0.1', r));
const base = `http://127.0.0.1:${server.address().port}/api/v1`;

const b64 = (n) => crypto.randomBytes(n).toString('base64');
async function call(method, p, body, token, raw) {
  const res = await fetch(base + p, {
    method,
    headers: { ...(token ? { authorization: 'Bearer ' + token } : {}), ...(raw ? {} : { 'content-type': 'application/json' }) },
    body: raw ?? (body ? JSON.stringify(body) : undefined),
  });
  const ct = res.headers.get('content-type') || '';
  return { status: res.status, body: ct.includes('json') ? await res.json() : Buffer.from(await res.arrayBuffer()) };
}
function cliInvite(admin) {
  const code = 'TEST-' + crypto.randomBytes(3).toString('hex').toUpperCase().slice(0, 4) + '-ABCD';
  db.prepare('INSERT INTO invites (code, created_at, expires_at, is_admin) VALUES (?, ?, ?, ?)').run(normalizeCode(code), now(), now() + 86400_000, admin ? 1 : 0);
  return code;
}
const cred = () => ({ kdfSalt: b64(16), authKey: b64(32), wrappedVK: b64(60) });

const ray = cred(), dev = cred();
let rayToken, devToken;

test('health', async () => {
  const r = await call('GET', '/health');
  assert.equal(r.status, 200); assert.equal(r.body.ok, true);
});

test('register needs a valid, unused join code', async () => {
  assert.equal((await call('POST', '/register', { joinCode: 'NOPE-NOPE-NOPE', username: 'ray', ...ray })).status, 400);
  const code = cliInvite(true);
  const r = await call('POST', '/register', { joinCode: code.toLowerCase().replace(/-/g, ' '), username: 'Ray', ...ray });
  assert.equal(r.status, 200, JSON.stringify(r.body));
  assert.equal(r.body.user.username, 'ray'); assert.equal(r.body.user.isAdmin, true);
  rayToken = r.body.token;
  assert.equal((await call('POST', '/register', { joinCode: code, username: 'other', ...cred() })).status, 400, 'code is single-use');
});

test('prelogin hides who exists; login checks the auth key', async () => {
  const a = await call('POST', '/prelogin', { username: 'ray' });
  assert.equal(a.body.kdfSalt, ray.kdfSalt);
  const f1 = await call('POST', '/prelogin', { username: 'ghost' });
  const f2 = await call('POST', '/prelogin', { username: 'ghost' });
  assert.equal(Buffer.from(f1.body.kdfSalt, 'base64').length, 16);
  assert.equal(f1.body.kdfSalt, f2.body.kdfSalt, 'fake salt is stable');
  assert.equal((await call('POST', '/login', { username: 'ray', authKey: b64(32) })).status, 401);
  const ok = await call('POST', '/login', { username: 'ray', authKey: ray.authKey, device: 'laptop' });
  assert.equal(ok.status, 200); assert.equal(ok.body.wrappedVK, ray.wrappedVK);
});

test('admin makes join codes; a normal user cannot', async () => {
  const inv = await call('POST', '/admin/invites', { days: 3, note: 'Devesh' }, rayToken);
  assert.equal(inv.status, 200); assert.match(inv.body.code, /^[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}$/);
  const r = await call('POST', '/register', { joinCode: inv.body.code, username: 'devesh', ...dev });
  assert.equal(r.status, 200); assert.equal(r.body.user.isAdmin, false);
  devToken = r.body.token;
  assert.equal((await call('POST', '/admin/invites', {}, devToken)).status, 403);
  const list = await call('GET', '/admin/invites', null, rayToken);
  assert.equal(list.body.invites.find((i) => i.code === inv.body.code).usedBy, 'devesh');
  assert.equal((await call('POST', '/register', { joinCode: inv.body.code, username: 'devesh2', ...cred() })).status, 400);
});

test('sync: push, pull, conflict, tombstone, accounts are separate', async () => {
  const blob = b64(100);
  let r = await call('POST', '/sync', { items: [{ uid: 'aaaaaaaa-1', baseSeq: 0, blob }, { uid: 'aaaaaaaa-2', baseSeq: 0, blob }] }, devToken);
  assert.deepEqual(r.body.results.map((x) => x.ok), [true, true]);
  const seq1 = r.body.results[0].seq;
  // stale base → conflict
  r = await call('POST', '/sync', { items: [{ uid: 'aaaaaaaa-1', baseSeq: 0, blob }] }, devToken);
  assert.equal(r.body.results[0].conflict, true);
  // right base → new seq
  r = await call('POST', '/sync', { items: [{ uid: 'aaaaaaaa-1', baseSeq: seq1, blob: b64(50) }] }, devToken);
  assert.equal(r.body.results[0].ok, true);
  // delete
  const pulled = await call('GET', '/sync?since=0', null, devToken);
  const two = pulled.body.items.find((i) => i.uid === 'aaaaaaaa-2');
  r = await call('POST', '/sync', { items: [{ uid: 'aaaaaaaa-2', baseSeq: two.seq, deleted: true }] }, devToken);
  assert.equal(r.body.results[0].ok, true);
  const after = await call('GET', '/sync?since=' + pulled.body.cursor, null, devToken);
  assert.deepEqual(after.body.items.map((i) => [i.uid, i.deleted]), [['aaaaaaaa-2', true]]);
  // paging
  const page = await call('GET', '/sync?since=0&limit=1', null, devToken);
  assert.equal(page.body.items.length, 1); assert.equal(page.body.more, true);
  // ray sees none of devesh's items
  assert.equal((await call('GET', '/sync?since=0', null, rayToken)).body.items.length, 0);
  // garbage refused
  assert.equal((await call('POST', '/sync', { items: [{ uid: '../x', baseSeq: 0, blob }] }, devToken)).status, 400);
});

test('images: upload, missing list, download, isolated per account', async () => {
  const bytes = crypto.randomBytes(4000);
  assert.deepEqual((await call('POST', '/blobs/missing', { names: ['IMG_1.webp', 'bad/../x'] }, devToken)).body.missing, ['IMG_1.webp']);
  assert.equal((await call('PUT', '/blobs/IMG_1.webp', null, devToken, bytes)).status, 200);
  assert.deepEqual((await call('POST', '/blobs/missing', { names: ['IMG_1.webp'] }, devToken)).body.missing, []);
  const got = await call('GET', '/blobs/IMG_1.webp', null, devToken);
  assert.ok(Buffer.compare(got.body, bytes) === 0);
  assert.equal((await call('GET', '/blobs/IMG_1.webp', null, rayToken)).status, 404);
  assert.equal((await call('GET', '/blobs/..%2Fcloud.db', null, devToken)).status, 400);
});

test('password change keeps the account and signs out other devices', async () => {
  const second = await call('POST', '/login', { username: 'devesh', authKey: dev.authKey });
  const next = cred();
  assert.equal((await call('POST', '/password', { currentAuthKey: b64(32), ...next }, devToken)).status, 401);
  assert.equal((await call('POST', '/password', { currentAuthKey: dev.authKey, ...next }, devToken)).status, 200);
  assert.equal((await call('GET', '/me', null, second.body.token)).status, 401, 'other session ended');
  assert.equal((await call('GET', '/me', null, devToken)).status, 200, 'this session kept');
  assert.equal((await call('POST', '/login', { username: 'devesh', authKey: next.authKey })).status, 200);
  Object.assign(dev, next);
});

test('admin can disable an account; disabled accounts cannot sync', async () => {
  assert.equal((await call('POST', '/admin/users/devesh/disabled', { disabled: true }, rayToken)).body.ok, true);
  assert.equal((await call('GET', '/sync?since=0', null, devToken)).status, 403);
  assert.equal((await call('POST', '/admin/users/devesh/disabled', { disabled: false }, rayToken)).body.ok, true);
  const users = (await call('GET', '/admin/users', null, rayToken)).body.users;
  assert.deepEqual(users.map((u) => u.username), ['ray', 'devesh']);
  assert.equal(users[1].items, 1);
});

test('login is rate limited per account', async () => {
  let last;
  for (let i = 0; i < 12; i++) last = await call('POST', '/login', { username: 'ray', authKey: b64(32) });
  assert.equal(last.status, 429);
});

test.after(() => { server.close(); fs.rmSync(dir, { recursive: true, force: true }); });
