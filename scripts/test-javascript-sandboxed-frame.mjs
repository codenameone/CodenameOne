/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License
 * version 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */

// A JavaScript-port app inside a sandboxed frame with an opaque origin, which is how a page shows
// an app it does not trust: <iframe sandbox="allow-scripts">.
//
//   node scripts/test-javascript-sandboxed-frame.mjs [bundle-dir [x,y ...]]
//
// With no argument it runs the port's real browser_bridge.js over a fixture worker.js that loads a
// script, a file and a versioned address the way the VM does, and reports what it saw. With a built
// bundle it starts that app and waits for its canvas to be painted, then taps each x,y given and
// expects every tap to change the picture. In both cases the frame must be unable to read the
// embedding site's cookies or storage.
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

let chromium;
try {
  ({ chromium } = await import('playwright'));
} catch (e) {
  ({ chromium } = await import('@playwright/test'));
}

const repo = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const bundle = process.argv[2] ? path.resolve(process.argv[2]) : null;
const taps = process.argv.slice(3).map((at) => at.split(',').map(Number));
const port = fs.readFileSync(path.join(repo, 'Ports/JavaScriptPort/src/main/webapp/port.js'), 'utf8');
const bundleUrl = /function cn1BundleUrl\(path\) \{[\s\S]*?\n\}\n/.exec(port);
if (!bundleUrl) {
  throw new Error('cn1BundleUrl is not in port.js; this test runs the real one');
}

const fixture = {
  '/app/index.html': ['text/html', '<!doctype html><html data-cn1-app-version="abc"><body><canvas id="codenameone-canvas">'
    + '</canvas><script src="browser_bridge.js"></script></body></html>'],
  '/app/browser_bridge.js': ['text/javascript',
    fs.readFileSync(path.join(repo, 'vm/ByteCodeTranslator/src/javascript/browser_bridge.js'), 'utf8')],
  '/app/worker.js': ['text/javascript', bundleUrl[0] + `
importScripts('part.js?v=1');
(async function () {
  var seen = { part: self.partLoaded === true, bundleUrl: cn1BundleUrl('assets/a.txt') };
  seen.fetched = await (await fetch('assets/a.txt')).text();
  seen.requested = await new Promise(function (done) {
    var x = new XMLHttpRequest();
    x.open('GET', 'assets/a.txt', true);
    x.onload = function () { done(x.responseText); };
    x.onerror = function () { done('error'); };
    x.send();
  });
  await fetch('/seen?' + encodeURIComponent(JSON.stringify(seen)));
})().catch(function (e) { fetch('/seen?' + encodeURIComponent(JSON.stringify({ error: String(e) }))); });
`],
  '/app/part.js': ['text/javascript', 'self.partLoaded = true;'],
  '/app/assets/a.txt': ['text/plain', 'asset'],
};

const types = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.png': 'image/png', '.json': 'application/json' };
let report;
const seen = new Promise((resolve) => { report = resolve; });
const server = http.createServer((req, res) => {
  const at = req.url.split('?')[0];
  if (at === '/') {
    res.writeHead(200, { 'Content-Type': 'text/html', 'Set-Cookie': 'signin=secret' });
    res.end('<!doctype html><body><iframe sandbox="allow-scripts" src="/app/index.html" width="390" height="844"></iframe></body>');
    return;
  }
  // What a host has to send with a bundle it frames this way.
  const headers = { 'Access-Control-Allow-Origin': '*', 'Content-Security-Policy': 'sandbox allow-scripts' };
  if (at === '/seen') {
    report(JSON.parse(decodeURIComponent(req.url.split('?')[1])));
    res.writeHead(204, headers);
    res.end();
    return;
  }
  let body = bundle ? null : fixture[at];
  if (bundle && at.startsWith('/app/')) {
    const file = path.join(bundle, path.normalize(decodeURIComponent(at.substring(5))));
    if (file.startsWith(bundle + path.sep) && fs.existsSync(file) && fs.statSync(file).isFile()) {
      body = [types[path.extname(file)] || 'application/octet-stream', fs.readFileSync(file)];
    }
  }
  res.writeHead(body ? 200 : 404, { ...headers, 'Content-Type': body ? body[0] : 'text/plain' });
  res.end(body ? body[1] : '');
});
await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
const address = `http://127.0.0.1:${server.address().port}`;

const browser = await chromium.launch();
const failures = [];
try {
  // As high as the frame: a tap under the window's edge reaches nothing.
  const page = await browser.newPage({ viewport: { width: 480, height: 900 } });
  const errors = [];
  page.on('pageerror', (e) => errors.push(String(e)));
  await page.goto(address + '/');
  await page.evaluate(() => localStorage.setItem('signin', 'secret'));
  const frame = page.frames().find((f) => f.url().includes('/app/')) || await page.waitForEvent('framenavigated');
  const limit = new Promise((resolve) => setTimeout(() => resolve({ error: 'nothing reported in 30 seconds' }), 30000));
  if (bundle) {
    await frame.waitForFunction(() => {
      const c = document.getElementById('codenameone-canvas');
      if (!c || !c.width || !window.__parparWorker) {
        return false;
      }
      const d = c.getContext('2d').getImageData(0, 0, c.width, Math.min(c.height, 200)).data;
      return d.some((v) => v !== 0 && v !== 255);
    }, null, { timeout: 45000 }).catch((e) => failures.push('the app painted nothing: ' + e.message));
    const picture = () => frame.evaluate(() => document.getElementById('codenameone-canvas').toDataURL());
    // A screen's transition is over when two pictures in a row are the same.
    const settled = async () => {
      let last = await picture();
      for (let i = 0; i < 60; i++) {
        await page.waitForTimeout(250);
        const now = await picture();
        if (now === last) {
          return now;
        }
        last = now;
      }
      return last;
    };
    const box = await page.locator('iframe').boundingBox();
    let shown = taps.length && !failures.length ? await settled() : null;
    for (const [x, y] of failures.length ? [] : taps) {
      await page.mouse.click(box.x + x, box.y + y);
      let now = shown;
      for (let i = 0; i < 40 && now === shown; i++) {
        await page.waitForTimeout(250);
        now = await picture();
      }
      if (now === shown) {
        failures.push(`a tap at ${x},${y} changed nothing`);
        break;
      }
      shown = await settled();
    }
  } else {
    const got = await Promise.race([seen, limit]);
    const want = { part: true, bundleUrl: address + '/app/assets/a.txt?v=abc', fetched: 'asset', requested: 'asset' };
    for (const key of Object.keys(want)) {
      if (got[key] !== want[key]) {
        failures.push(`${key}: expected ${want[key]}, got ${got[key]} (${got.error || 'no error'})`);
      }
    }
  }
  const reach = await frame.evaluate(() => {
    const out = { origin: self.origin };
    for (const [name, read] of [['cookie', () => document.cookie], ['storage', () => localStorage.getItem('signin')],
      ['parent', () => parent.document.title]]) {
      try {
        out[name] = 'read ' + read();
      } catch (e) {
        out[name] = 'refused';
      }
    }
    return out;
  });
  for (const [key, value] of Object.entries({ origin: 'null', cookie: 'refused', storage: 'refused', parent: 'refused' })) {
    if (reach[key] !== value) {
      failures.push(`the frame's ${key}: expected ${value}, got ${reach[key]}`);
    }
  }
  if (errors.length) {
    failures.push('page errors: ' + errors.slice(0, 3).join(' | '));
  }
} finally {
  await browser.close();
  server.close();
}
if (failures.length) {
  console.error('FAILED\n  ' + failures.join('\n  '));
  process.exit(1);
}
console.log(bundle ? `OK: the app starts in a sandboxed frame${taps.length ? ` and answers ${taps.length} taps` : ''}` : 'OK: the worker starts in a sandboxed frame');
