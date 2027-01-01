// Bugami/AB_myTV: the phone pages' line to the TV (docs/call, docs/remote): a public MQTT server over WebSocket (EMQX's, else HiveMQ's;
// the TV listens on both, Relay.java), this TV's secret name (abtv/NAME), and every message sealed with the key from the TV's QR code:
// AES-256-GCM, «s1.IV.CIPHERTEXT» in base64url, the same as Sealed.java. Needs mqtt-5.10.1.min.js (MIT, docs/lib/mqtt-LICENSE.md) first.
'use strict';
const AbtvLink = (() => {
  const BROKERS = ['wss://broker.emqx.io:8084/mqtt', 'wss://broker.hivemq.com:8884/mqtt'];
  const b64u = buf => { let s = ''; new Uint8Array(buf).forEach(b => s += String.fromCharCode(b)); return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, ''); };
  const unb64u = s => Uint8Array.from(atob(s.replace(/-/g, '+').replace(/_/g, '/') + '='.repeat((4 - s.length % 4) % 4)), c => c.charCodeAt(0));
  const importKey = k => crypto.subtle.importKey('raw', unb64u(k), {name: 'AES-GCM'}, false, ['encrypt', 'decrypt']);
  async function seal(key, text){
    const iv = crypto.getRandomValues(new Uint8Array(12));
    const ct = await crypto.subtle.encrypt({name: 'AES-GCM', iv}, key, new TextEncoder().encode(text));
    return 's1.' + b64u(iv) + '.' + b64u(ct);
  }
  async function open(key, s){
    try{
      const p = String(s).split('.');
      if(p.length !== 3 || p[0] !== 's1') return null;
      return new TextDecoder().decode(await crypto.subtle.decrypt({name: 'AES-GCM', iv: unb64u(p[1])}, key, unb64u(p[2])));
    }catch(e){ return null; }
  }
  // the first server that takes us; onMsg gets each message that opens with the key (parsed), onState 'up'|'down'
  async function connect(name, keyB64, onMsg, onState){
    const key = await importKey(keyB64), topic = 'abtv/' + name;
    for(const url of BROKERS){
      const c = await new Promise(res => {
        let done = false;
        const client = mqtt.connect(url, {connectTimeout: 7000, reconnectPeriod: 3000, clean: true, clientId: 'abtvp-' + Math.random().toString(36).slice(2, 12)});
        const give = ok => { if(done) return; done = true; if(!ok){ try{ client.end(true); }catch(e){} } res(ok ? client : null); };
        setTimeout(() => give(false), 8000);
        client.on('connect', () => client.subscribe(topic, e => give(!e)));
        client.on('error', () => {});
      });
      if(!c) continue;
      c.on('message', async (t, m) => { const text = await open(key, m.toString()); if(text == null) return; try{ onMsg(JSON.parse(text)); }catch(e){} });
      c.on('offline', () => onState && onState('down'));
      c.on('connect', () => { c.subscribe(topic); onState && onState('up'); });
      onState && onState('up');
      return {server: url.replace(/^wss:\/\/([^:/]+).*$/, '$1'),
              send: async obj => { c.publish(topic, await seal(key, JSON.stringify(obj))); },
              close: () => { try{ c.end(true); }catch(e){} }};
    }
    return null;
  }
  return {connect, seal, open, importKey};
})();
