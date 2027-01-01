// Bugami/AB_myTV «تحكم عن بعد»: the phone's page (docs/remote/index.html) in a browser, offline, with the public message server played here
// and the TV's part done as RemoteListen does it, with the TV's own Sealed.java (tests/fake_link.mjs): its orders must open with the TV's
// key, count once, and not open with another; the TV's answer lists the apps with «افتح» and «احظر»; a lock order carries the app.
//   node tests/remote_page.test.mjs
import { chromium } from 'playwright';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import { FAKE_MQTT, wire, deliver, sealedTv } from './fake_link.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
let failed = 0;
const check = (name, ok, detail = '') => { console.log((ok ? 'PASS ' : 'FAIL ') + name + (ok ? '' : '  -> ' + detail)); if (!ok) failed++; };
const TOPIC = 'abtr-' + 'abcdefghijkmnpqrstuvwxyz'.slice(0, 24);
const KEY = Buffer.from(Array.from({ length: 32 }, (_, i) => i * 7 + 3)).toString('base64url');
const NAME = 'abtv/' + TOPIC;
const tv = sealedTv(ROOT, KEY), stranger = sealedTv(ROOT, Buffer.alloc(32, 7).toString('base64url'));
const STATE = { apps: [{ p: 'com.google.android.youtube.tv', n: 'يوتيوب', l: false }, { p: 'com.netflix.ninja', n: 'Netflix', l: true }], pin: true, kids: false, keys: true };
const orders = [], raw = [];

const browser = await chromium.launch(process.env.CHROMIUM ? { executablePath: process.env.CHROMIUM } : {});
const ctx = await browser.newContext({ viewport: { width: 390, height: 844 } });
await ctx.route('https://bugami.github.io/**', r => {
  const u = new URL(r.request().url());
  if (u.pathname.endsWith('/mqtt-5.10.1.min.js')) return r.fulfill({ body: FAKE_MQTT, contentType: 'text/javascript' });
  return r.fulfill({ path: path.join(ROOT, 'docs', u.pathname.replace('/AB_myTV/', '').replace(/\/$/, '/index.html')), contentType: u.pathname.endsWith('.js') ? 'text/javascript' : 'text/html; charset=utf-8' });
});
const p = await ctx.newPage();
const errors = [];
p.on('pageerror', e => errors.push(e.message));
// the TV, played as RemoteListen: open, check fresh, answer sealed
await wire(p, async (t, sealed) => {
  if (t !== NAME) return;
  raw.push(sealed);
  const text = await tv.open(sealed);
  if (!text) return;
  const o = JSON.parse(text);
  if (o.t !== 'cmd' || !(await tv.fresh(o.ts, o.once, Date.now()))) return;
  orders.push(o);
  let a;
  if (o.c === 'state') a = { t: 'state', once: o.once, state: STATE };
  else if (o.c === 'lock' || o.c === 'unlock') { STATE.apps.find(x => x.p === o.a).l = o.c === 'lock'; a = { t: 'done', once: o.once, ok: true, code: 'done', state: STATE }; }
  else a = { t: 'done', once: o.once, ok: true, code: o.c === 'open' ? 'opened' : 'done' };
  a.ts = Date.now();
  await deliver(p, NAME, await tv.seal(JSON.stringify(a)));
});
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
const up = orders.find(o => o.c === 'key' && o.a === 'up'), lock = orders.find(o => o.c === 'lock');
check('▲ sends the key «up», «احظر» sends lock with the app, each sealed', !!up && !!lock && lock.a === 'com.google.android.youtube.tv' && raw.every(s => /^s1\./.test(s) && !s.includes('youtube')),
  JSON.stringify(orders.map(o => o.c + ':' + o.a)));
check('the list follows the lock', (await p.$$eval('#apps li .n', l => l.map(x => x.textContent))).join('|') === 'يوتيوبمحظور|Netflixمحظور');
check('an order does not open with another key', (await stranger.open(raw[0])) === null);
check('the same order again, or one made two minutes ago, is not done', !(await tv.fresh(up.ts, up.once, Date.now())) && !(await tv.fresh(Date.now() - 120000, 'abcdefghij', Date.now())));
check('no script errors', !errors.length, errors.join(' | '));
await browser.close();
tv.close(); stranger.close();
if (failed) { console.log(`${failed} failed`); process.exit(1); }
console.log('all remote page tests passed');
