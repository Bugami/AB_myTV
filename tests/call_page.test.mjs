// Bugami/AB_myTV «اتصال من الجوال»: the phone's page (docs/call/index.html) calls the TV's page (assets/call/tv.html) in one browser,
// offline: ntfy is played here (the offer and the answer go through it as on the real server), the phone has a fake camera, and the TV's
// CallHost is a stub. The call must connect, the TV must show the phone's picture, and «إنهاء» on the phone must reach the TV.
//   node tests/call_page.test.mjs
import { chromium } from 'playwright';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import fs from 'node:fs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
let failed = 0;
const check = (name, ok, detail = '') => { console.log((ok ? 'PASS ' : 'FAIL ') + name + (ok ? '' : '  -> ' + detail)); if (!ok) failed++; };
const TOPIC = 'abtv-' + 'abcdefghijkmnpqrstuvwxyz'.slice(0, 24);
const msgs = [];   // what was posted to the topic, as ntfy keeps it
let seq = 0;

const browser = await chromium.launch({ args: ['--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream'],
  ...(process.env.CHROMIUM ? { executablePath: process.env.CHROMIUM } : {}) });
const ntfy = async r => {
  const u = new URL(r.request().url());
  const pub = u.pathname === '/' + TOPIC + '/publish';   // the pages publish with GET (ntfy's /publish?message=)
  if (pub || (u.pathname === '/' + TOPIC && r.request().method() === 'POST')) {
    const body = pub ? u.searchParams.get('message') || '' : r.request().postData() || '';
    msgs.push({ id: 'm' + (++seq), time: Math.floor(Date.now() / 1000), event: 'message', topic: TOPIC, message: body });
    return r.fulfill({ json: msgs[msgs.length - 1], headers: { 'Access-Control-Allow-Origin': '*' } });
  }
  if (u.pathname === '/' + TOPIC + '/sse') {   // what is there now, then the stream ends (EventSource comes back by itself)
    const body = 'retry: 300\n\n' + msgs.map(m => `id: ${m.id}\ndata: ${JSON.stringify(m)}\n\n`).join('');
    return r.fulfill({ status: 200, body, headers: { 'Content-Type': 'text/event-stream', 'Access-Control-Allow-Origin': '*' } });
  }
  return r.fulfill({ status: 404, body: '' });
};

// the phone
const phoneCtx = await browser.newContext({ viewport: { width: 390, height: 844 } });
await phoneCtx.route('https://ntfy.sh/**', ntfy);
await phoneCtx.route('https://bugami.github.io/**', r => r.fulfill({ path: path.join(ROOT, 'docs/call/index.html'), contentType: 'text/html; charset=utf-8' }));
const phone = await phoneCtx.newPage();
const phoneErrors = [];
phone.on('pageerror', e => phoneErrors.push(e.message));
await phone.goto('https://bugami.github.io/AB_myTV/call/#t=' + TOPIC);
check('the phone keeps the TV\'s name from the QR code and takes it off the address', await phone.evaluate(t => localStorage.getItem('abtv.topic') === t && !location.hash, TOPIC));
await phone.fill('#name', 'أبو عبدالله');
await phone.dispatchEvent('#name', 'change');
await phone.click('#call');
const t0 = Date.now();
while (!msgs.some(m => m.message.includes('"offer"')) && Date.now() - t0 < 15000) await phone.waitForTimeout(200);
const offerMsg = msgs.find(m => m.message.includes('"offer"'));
check('the phone sends its offer to the topic, under 4 KB', !!offerMsg && offerMsg.message.length < 4096, offerMsg ? offerMsg.message.length : 'none');
const offer = offerMsg ? JSON.parse(offerMsg.message) : {};
check('the offer carries the name and a packed SDP', offer.n === 'أبو عبدالله' && /^z:/.test(offer.sdp || ''), JSON.stringify(offer).slice(0, 120));

// the TV: its page as CallActivity loads it, with CallHost from Java played here
const tvCtx = await browser.newContext({ viewport: { width: 1280, height: 720 } });
await tvCtx.route('https://ntfy.sh/**', ntfy);
const tv = await tvCtx.newPage();
const tvErrors = [];
let ended = false;
tv.on('pageerror', e => tvErrors.push(e.message));
await tv.exposeFunction('__send', m => { msgs.push({ id: 'm' + (++seq), time: Math.floor(Date.now() / 1000), event: 'message', topic: TOPIC, message: m }); });
await tv.exposeFunction('__end', () => { ended = true; });
await tv.addInitScript(o => { window.CallHost = { offer: () => o, send: m => window.__send(m), end: () => window.__end() }; }, offerMsg ? offerMsg.message : '{}');
await tv.goto('file://' + path.join(ROOT, 'android/launcher/src/main/assets/call/tv.html'));
check('the TV rings with the caller\'s name', (await tv.textContent('#rname')) === 'أبو عبدالله');

const t1 = Date.now();
let st = {};
while (Date.now() - t1 < 25000) {
  st = { phone: await phone.textContent('#state'),
         tv: await tv.evaluate(() => { const v = document.getElementById('v'); return { w: v.videoWidth, ring: document.getElementById('ring').classList.contains('hide') }; }) };
  if (st.tv.w > 0 && st.tv.ring && /متصل/.test(st.phone)) break;
  await tv.waitForTimeout(300);
}
const ans = msgs.find(m => m.message.includes('"answer"'));
check('the TV answers on the topic by itself, under 4 KB', !!ans && ans.message.length < 4096, ans ? ans.message.length : 'none');
check('the call connects: the TV shows the phone\'s picture, the ring is gone, the phone says so', st.tv && st.tv.w > 0 && st.tv.ring && /متصل/.test(st.phone), JSON.stringify(st));

await phone.click('#call');   // «إنهاء»
await phone.waitForTimeout(500);
const bye = msgs.find(m => m.message.includes('"bye"'));
check('«إنهاء» on the phone sends bye for this call (CallListen closes the TV\'s screen with it)', !!bye && JSON.parse(bye.message).id === offer.id && JSON.parse(bye.message).from === 'phone', bye ? bye.message : 'none');
check('no script errors', !phoneErrors.length && !tvErrors.length, [...phoneErrors, ...tvErrors].join(' | '));
check('the TV page does not end by itself while connected', !ended);

await browser.close();
const java = fs.readFileSync(path.join(ROOT, 'android/launcher/src/main/java/sa/urtv/home/CallTopic.java'), 'utf8');
check('the phone page reads the name the TV makes (abtv- and 24 letters)', java.includes('abtv-[a-z0-9]{24}') && fs.readFileSync(path.join(ROOT, 'docs/call/index.html'), 'utf8').includes('abtv-[a-z0-9]{24}'));
if (failed) { console.log(`${failed} failed`); process.exit(1); }
console.log('all call page tests passed');
