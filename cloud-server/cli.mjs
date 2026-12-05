// Admin commands, run inside the container:
//   docker exec sentinel-cloud node cli.mjs invite --admin        first admin's join code
//   docker exec sentinel-cloud node cli.mjs invite [--days 7]     ordinary join code
//   docker exec sentinel-cloud node cli.mjs users                 who has an account
//   docker exec sentinel-cloud node cli.mjs snapshot              consistent copy for the nightly backup
//   docker exec sentinel-cloud node cli.mjs remove-user NAME --yes  delete an account and all its data
import fs from 'node:fs';
import path from 'node:path';
import { openDb, now } from './db.mjs';
import { newJoinCode } from './server.mjs';

const db = openDb(path.join(process.env.DATA_DIR || '/data', 'cloud.db'));
const [cmd, ...args] = process.argv.slice(2);
const flag = (name) => args.includes(name);
const opt = (name, dflt) => { const i = args.indexOf(name); return i >= 0 ? args[i + 1] : dflt; };

if (cmd === 'invite') {
  const days = Math.min(30, Math.max(1, parseInt(opt('--days', '7'), 10) || 7));
  const code = newJoinCode();
  const t = now();
  db.prepare('INSERT INTO invites (code, created_by, created_at, expires_at, is_admin, note) VALUES (?, NULL, ?, ?, ?, ?)')
    .run(code, t, t + days * 86400_000, flag('--admin') ? 1 : 0, flag('--admin') ? 'admin (cli)' : 'cli');
  console.log(code);
} else if (cmd === 'users') {
  for (const u of db.prepare('SELECT username, is_admin, disabled, created_at, last_seen FROM users ORDER BY created_at').all())
    console.log(`${u.username}${u.is_admin ? ' [admin]' : ''}${u.disabled ? ' [disabled]' : ''}  created ${new Date(u.created_at).toISOString()}  last seen ${u.last_seen ? new Date(u.last_seen).toISOString() : '-'}`);
} else if (cmd === 'remove-user') {
  const name = String(args[0] || '').toLowerCase();
  const u = db.prepare('SELECT id, username FROM users WHERE username = ?').get(name);
  if (!u) { console.log('no such user'); process.exit(1); }
  if (!flag('--yes')) { console.log(`would delete ${u.username} and all their data; add --yes`); process.exit(2); }
  db.exec('BEGIN');
  for (const t of ['items', 'blobs', 'sessions']) db.prepare(`DELETE FROM ${t} WHERE user_id = ?`).run(u.id);
  db.prepare('UPDATE invites SET used_by = NULL WHERE used_by = ?').run(u.id);
  db.prepare("UPDATE invites SET expires_at = 0 WHERE used_by IS NULL AND used_at IS NOT NULL").run();
  db.prepare('DELETE FROM users WHERE id = ?').run(u.id);
  db.exec('COMMIT');
  fs.rmSync(path.join(process.env.DATA_DIR || '/data', 'blobs', String(u.id)), { recursive: true, force: true });
  console.log(`removed ${u.username}`);
} else if (cmd === 'snapshot') {
  // restic copies files as they are; a live WAL database can be caught mid-write.
  // VACUUM INTO writes a self-contained, consistent copy to back up instead.
  const dir = path.join(process.env.DATA_DIR || '/data', 'snapshot');
  fs.mkdirSync(dir, { recursive: true });
  const tmp = path.join(dir, 'cloud.db.tmp');
  fs.rmSync(tmp, { force: true });
  db.exec(`VACUUM INTO '${tmp.replace(/'/g, "''")}'`);
  fs.renameSync(tmp, path.join(dir, 'cloud.db'));
  console.log('snapshot ok');
} else {
  console.log('usage: node cli.mjs invite [--admin] [--days N] | users | snapshot | remove-user NAME --yes');
  process.exit(2);
}
