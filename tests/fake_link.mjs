// Bugami/AB_myTV: what the phone pages' tests share: a fake MQTT for the browser (served in place of docs/lib/mqtt-5.10.1.min.js, its
// messages carried by the test, as a public server would) and the TV's Sealed.java in a child process (tests/SealedRun.java), so the
// pages' sealing is checked against the TV's own.
import { spawn, execFileSync } from 'node:child_process';
import path from 'node:path';
import fs from 'node:fs';
import os from 'node:os';
import readline from 'node:readline';

export const FAKE_MQTT = `window.mqtt = {connect(url, o){
  const h = {}, c = {on(e, f){ (h[e] = h[e] || []).push(f); return c; }, subscribe(t, cb){ window.__mqttSub(t); cb && setTimeout(() => cb(null), 0); },
    publish(t, m){ window.__mqttPub(t, String(m)); }, end(){}};
  window.__mqttDeliver = (t, m) => (h.message || []).forEach(f => f(t, m));
  setTimeout(() => (h.connect || []).forEach(f => f()), 50);
  return c; }};`;

// a bus: the pages' publishes come to onPub; deliver(page, topic, text) hands one to a page's subscription
export async function wire(page, onPub) {
  await page.exposeFunction('__mqttSub', () => {});
  await page.exposeFunction('__mqttPub', (t, m) => onPub(t, m));
}
export const deliver = (page, t, m) => page.evaluate(([t, m]) => window.__mqttDeliver && window.__mqttDeliver(t, { toString: () => m }), [t, m]);

// the TV's Sealed, one line in and one out
export function sealedTv(root, key) {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'sealed-'));
  execFileSync('javac', ['-d', tmp, path.join(root, 'android/launcher/src/main/java/sa/urtv/home/Sealed.java'), path.join(root, 'tests/SealedRun.java')], { stdio: 'ignore' });
  const p = spawn('java', ['-cp', tmp, 'sa.urtv.home.SealedRun', key], { stdio: ['pipe', 'pipe', 'ignore'] });
  const rl = readline.createInterface({ input: p.stdout });
  const queue = [];
  rl.on('line', l => { const r = queue.shift(); if (r) r(l.replace(/\\n/g, '\n')); });
  const ask = line => new Promise(res => { queue.push(res); p.stdin.write(line + '\n'); });
  return { open: s => ask('open ' + s).then(t => t === 'NULL' ? null : t), seal: t => ask('seal ' + t), fresh: (ts, once, now) => ask(`fresh ${ts} ${once} ${now}`).then(x => x === 'yes'), close: () => p.kill() };
}
