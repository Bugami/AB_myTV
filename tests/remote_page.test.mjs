// Bugami/AB_myTV «تحكم عن بعد»: the phone's page (docs/remote/index.html) in a browser, offline, with ntfy played here. Its orders must be
// what the TV accepts: RemoteAuth (compiled here with tests/RemoteAuthRun.java) takes a good one once, and refuses it again, changed, signed
// with another key or too old. The TV's answer lists the apps with «افتح» and «احظر», and a lock order carries the app.
//   node tests/remote_page.test.mjs
import { chromium } from 'playwright';
import { fileURLToPath } from 'node:url';
import { execFileSync } from 'node:child_process';
import path from 'node:path';
import fs from 'node:fs';
import os from 'node:os';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
let failed = 0;
const check = (name, ok, detail = '') => { console.log((ok ? 'PASS ' : 'FAIL ') + name + (ok ? '' : '  -> ' + detail)); if (!ok) failed++; };
const TOPIC = 'abtr-' + 'abcdefghijkmnpqrstuvwxyz'.slice(0, 24);
const KEY = Buffer.from(Array.from({ length: 32 }, (_, i) => i * 7 + 3)).toString('base64url');
const OTHER = Buffer.from(Array.from({ length: 32 }, (_, i) => 255 - i)).toString('base64url');
const msgs = [];
let seq = 0;
const STATE = { apps: [{ p: 'com.google.android.youtube.tv', n: 'يوتيوب', l: false }, { p: 'com.netflix.ninja', n: 'Netflix', l: true }], pin: true, kids: false, keys: true };

const browser = await chromium.launch(process.env.CHROMIUM ? { executablePath: process.env.CHROMIUM } : {});
const ctx = await browser.newContext({ viewport: { width: 390, height: 844 } });
const post = m => msgs.push({ id: 'm' + (++seq), time: Math.floor(Date.now() / 1000), event: 'message', topic: TOPIC, message: JSON.stringify(m) });
await ctx.route('https://ntfy.sh/**', async r => {
  const u = new URL(r.request().url());
  const pub = u.pathname === '/' + TOPIC + '/publish';   // the page publishes with GET (ntfy's /publish?message=)
  if (pub || (u.pathname === '/' + TOPIC && r.request().method() === 'POST')) {
    const o = JSON.parse(pub ? u.searchParams.get('message') : r.request().postData());
    msgs.push({ id: 'm' + (++seq), time: Math.floor(Date.now() / 1000), event: 'message', topic: TOPIC, message: JSON.stringify(o) });
    // the TV, played: it answers each order as RemoteListen does
    if (o.t === 'cmd') {
      if (o.c === 'state') post({ t: 'state', once: o.once, state: STATE });
      else if (o.c === 'lock' || o.c === 'unlock') { STATE.apps.find(x => x.p === o.a).l = o.c === 'lock'; post({ t: 'done', once: o.once, ok: true, code: 'done', state: STATE }); }
      else post({ t: 'done', once: o.once, ok: true, code: o.c === 'open' ? 'opened' : 'done' });
    }
    return r.fulfill({ json: {}, headers: { 'Access-Control-Allow-Origin': '*' } });
  }
  if (u.pathname === '/' + TOPIC + '/sse') {
    const body = 'retry: 300\n\n' + msgs.map(m => `id: ${m.id}\ndata: ${JSON.stringify(m)}\n\n`).join('');
    return r.fulfill({ status: 200, body, headers: { 'Content-Type': 'text/event-stream', 'Access-Control-Allow-Origin': '*' } });
  }
  return r.fulfill({ status: 404, body: '' });
});
await ctx.route('https://bugami.github.io/**', r => r.fulfill({ path: path.join(ROOT, 'docs/remote/index.html'), contentType: 'text/html; charset=utf-8' }));
const p = await ctx.newPage();
const errors = [];
p.on('pageerror', e => errors.push(e.message));
await p.goto(`https://bugami.github.io/AB_myTV/remote/#t=${TOPIC}&k=${KEY}`);
check('the page keeps the TV\'s name and key from the QR code and takes them off the address',
  await p.evaluate(([t, k]) => localStorage.getItem('abtr.topic') === t && localStorage.getItem('abtr.key') === k && !location.hash, [TOPIC, KEY]));
const t0 = Date.now();
while (!(await p.$$('#apps li button')).length && Date.now() - t0 < 15000) await p.waitForTimeout(200);
const names = await p.$$eval('#apps li .n', l => l.map(x => x.textContent));
check('the TV\'s answer lists its apps, the locked one marked', names.join('|') === 'يوتيوب|Netflixمحظور', names.join('|'));
await p.click('[data-k="up"]');
await p.waitForTimeout(800);
await p.click('#apps li:first-child button.lock');
await p.waitForTimeout(1500);
const orders = msgs.map(m => JSON.parse(m.message)).filter(m => m.t === 'cmd');
const up = orders.find(o => o.c === 'key' && o.a === 'up'), lock = orders.find(o => o.c === 'lock');
check('▲ sends the key «up», «احظر» sends lock with the app', !!up && !!lock && lock.a === 'com.google.android.youtube.tv', JSON.stringify(orders.map(o => o.c + ':' + o.a)));
check('the list follows the lock', (await p.$$eval('#apps li .n', l => l.map(x => x.textContent))).join('|') === 'يوتيوبمحظور|Netflixمحظور');
check('no script errors', !errors.length, errors.join(' | '));
await browser.close();

// the TV's own check of the page's orders
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'remote-'));
execFileSync('javac', ['-d', tmp, path.join(ROOT, 'android/launcher/src/main/java/sa/urtv/home/RemoteAuth.java'), path.join(ROOT, 'tests/RemoteAuthRun.java')]);
const line = (o, now, change = {}) => { const x = { ...o, ...change }; return [x.ts, x.once, x.c, x.a, x.s, now].join('\t'); };
const now = up.ts + 1000;
fs.writeFileSync(path.join(tmp, 'orders.txt'), [
  line(up, now),                              // good
  line(up, now),                              // the same once again: replay
  line(lock, now, { a: 'com.netflix.ninja' }), // changed after signing
  line(lock, lock.ts + 200000),               // too old
  line(lock, now),                            // good
].join('\n'));
const out = execFileSync('java', ['-cp', tmp, 'sa.urtv.home.RemoteAuthRun', KEY, path.join(tmp, 'orders.txt')], { stdio: ['ignore', 'pipe', 'ignore'] }).toString().trim().split('\n');
check('the TV accepts a good order once, refuses it again, changed, or too old', out.join(',') === 'accepted,refused,refused,refused,accepted', out.join(','));
const other = execFileSync('java', ['-cp', tmp, 'sa.urtv.home.RemoteAuthRun', OTHER, path.join(tmp, 'orders.txt')], { stdio: ['ignore', 'pipe', 'ignore'] }).toString().trim().split('\n');
check('with another key nothing is accepted', other.every(x => x === 'refused'), other.join(','));
if (failed) { console.log(`${failed} failed`); process.exit(1); }
console.log('all remote page tests passed');
