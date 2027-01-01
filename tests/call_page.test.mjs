// Bugami/AB_myTV «اتصال من الجوال»: the phone's page (docs/call/index.html) calls the TV's page (assets/call/tv.html) in one browser,
// offline. The public message server is played here (tests/fake_link.mjs), and the TV's part in Java (CallListen: open the sealed offer,
// seal the answer) is done by the TV's own Sealed.java. The call must connect, the TV must show the phone's picture, a message sealed
// with another key must not open, and «إنهاء» on the phone must reach the TV.
//   node tests/call_page.test.mjs
import { chromium } from 'playwright';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import fs from 'node:fs';
import { FAKE_MQTT, wire, deliver, sealedTv } from './fake_link.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
let failed = 0;
const check = (name, ok, detail = '') => { console.log((ok ? 'PASS ' : 'FAIL ') + name + (ok ? '' : '  -> ' + detail)); if (!ok) failed++; };
const TOPIC = 'abtv-' + 'abcdefghijkmnpqrstuvwxyz'.slice(0, 24);
const KEY = Buffer.from(Array.from({ length: 32 }, (_, i) => i * 5 + 1)).toString('base64url');
const NAME = 'abtv/' + TOPIC;
const tv = sealedTv(ROOT, KEY), stranger = sealedTv(ROOT, Buffer.alloc(32, 9).toString('base64url'));
const sent = [];   // [topic, sealed] the phone published

const browser = await chromium.launch({ args: ['--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream'],
  ...(process.env.CHROMIUM ? { executablePath: process.env.CHROMIUM } : {}) });
const phoneCtx = await browser.newContext({ viewport: { width: 390, height: 844 } });
await phoneCtx.route('https://bugami.github.io/**', r => {
  const u = new URL(r.request().url());
  if (u.pathname.endsWith('/mqtt-5.10.1.min.js')) return r.fulfill({ body: FAKE_MQTT, contentType: 'text/javascript' });
  return r.fulfill({ path: path.join(ROOT, 'docs', u.pathname.replace('/AB_myTV/', '').replace(/\/$/, '/index.html')), contentType: u.pathname.endsWith('.js') ? 'text/javascript' : 'text/html; charset=utf-8' });
});
const phone = await phoneCtx.newPage();
const phoneErrors = [];
phone.on('pageerror', e => phoneErrors.push(e.message));
await wire(phone, (t, m) => sent.push([t, m]));
await phone.goto(`https://bugami.github.io/AB_myTV/call/#t=${TOPIC}&k=${KEY}`);
check('the phone keeps the TV\'s name and key from the QR code and takes them off the address',
  await phone.evaluate(([t, k]) => localStorage.getItem('abtv.topic') === t && localStorage.getItem('abtv.key') === k && !location.hash, [TOPIC, KEY]));
await phone.fill('#name', 'أبو عبدالله');
await phone.dispatchEvent('#name', 'change');
await phone.click('#call');
let t0 = Date.now();
while (!sent.length && Date.now() - t0 < 15000) await phone.waitForTimeout(200);
const [topicSent, offerSealed] = sent[0] || [];
check('the phone sends on the TV\'s name, sealed (no SDP in the clear)', topicSent === NAME && /^s1\./.test(offerSealed || '') && !/v=0|a=candidate/.test(offerSealed || ''), String(offerSealed).slice(0, 80));
const offerText = offerSealed ? await tv.open(offerSealed) : null;
const offer = offerText ? JSON.parse(offerText) : {};
check('the TV\'s Sealed opens it: an offer with the name, the time and a packed SDP',
  offer.t === 'offer' && offer.n === 'أبو عبدالله' && Math.abs(Date.now() - offer.ts) < 60000 && /^z:/.test(offer.sdp || ''), String(offerText).slice(0, 100));
check('a message sealed with another key does not open', (await stranger.open(offerSealed)) === null);
check('CallListen\'s check: the offer is fresh once, not twice', (await tv.fresh(offer.ts, 'offer:' + offer.id, Date.now())) && !(await tv.fresh(offer.ts, 'offer:' + offer.id, Date.now())));

// the TV: its page as CallActivity loads it, with CallListen.send's sealing done by the TV's Sealed
const tvCtx = await browser.newContext({ viewport: { width: 1280, height: 720 } });
const tvPage = await tvCtx.newPage();
const tvErrors = [];
let ended = false;
tvPage.on('pageerror', e => tvErrors.push(e.message));
await tvPage.exposeFunction('__send', async m => {
  const o = JSON.parse(m); o.ts = Date.now(); o.from = 'tv';
  await deliver(phone, NAME, await tv.seal(JSON.stringify(o)));
});
await tvPage.exposeFunction('__end', () => { ended = true; });
await tvPage.addInitScript(o => { window.CallHost = { offer: () => o, send: m => window.__send(m), end: () => window.__end() }; }, offerText || '{}');
await tvPage.goto('file://' + path.join(ROOT, 'android/launcher/src/main/assets/call/tv.html'));
check('the TV rings with the caller\'s name', (await tvPage.textContent('#rname')) === 'أبو عبدالله');

t0 = Date.now();
let st = {};
while (Date.now() - t0 < 25000) {
  st = { phone: await phone.textContent('#state'),
         tv: await tvPage.evaluate(() => { const v = document.getElementById('v'); return { w: v.videoWidth, ring: document.getElementById('ring').classList.contains('hide') }; }) };
  if (st.tv.w > 0 && st.tv.ring && /متصل/.test(st.phone)) break;
  await tvPage.waitForTimeout(300);
}
check('the call connects: the TV shows the phone\'s picture, the ring is gone, the phone says so', st.tv && st.tv.w > 0 && st.tv.ring && /متصل/.test(st.phone), JSON.stringify(st));

const before = sent.length;
await phone.click('#call');   // «إنهاء»
await phone.waitForTimeout(500);
const byeText = sent.length > before ? await tv.open(sent[sent.length - 1][1]) : null;
const bye = byeText ? JSON.parse(byeText) : {};
check('«إنهاء» on the phone sends bye for this call, sealed (CallListen closes the TV\'s screen with it)', bye.t === 'bye' && bye.id === offer.id && bye.from === 'phone', String(byeText));
check('no script errors', !phoneErrors.length && !tvErrors.length, [...phoneErrors, ...tvErrors].join(' | '));
check('the TV page does not end by itself while connected', !ended);

await browser.close();
tv.close(); stranger.close();
const java = fs.readFileSync(path.join(ROOT, 'android/launcher/src/main/java/sa/urtv/home/CallTopic.java'), 'utf8');
check('the phone page reads the name the TV makes (abtv- and 24 letters)', java.includes('abtv-[a-z0-9]{24}') && fs.readFileSync(path.join(ROOT, 'docs/call/index.html'), 'utf8').includes('abtv-[a-z0-9]{24}'));
if (failed) { console.log(`${failed} failed`); process.exit(1); }
console.log('all call page tests passed');
