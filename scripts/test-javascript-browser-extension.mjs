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

// End-to-end check of the companion browser extension (javascript.extension) in Chromium.
//
//   node scripts/test-javascript-browser-extension.mjs [extension-dir]
//
// A built extension directory must have been built with appUrls http://localhost/* and
// guideHosts http://127.0.0.1/*; its homepage_url is replaced with this run's address.
//
// With no argument it assembles the extension from the build-engine resources and a manifest
// equivalent to the one JavaScriptExtension writes for appUrls=http://localhost/* and
// guideHosts=http://127.0.0.1/*. The "application" is a fixture page on localhost that loads
// the JavaScript port's real js/cn1-extension-host.js and drives it as the Java side does; the
// guided "site" is two fixture pages on 127.0.0.1. Both are served by this script.
import fs from 'node:fs';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

let chromium;
try {
  ({ chromium } = await import('playwright'));
} catch (e) {
  ({ chromium } = await import('@playwright/test'));
}

const repo = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const runtime = path.join(repo, 'maven/build-engine/src/main/resources/com/codename1/builders/javascript/extension');
const hostScript = path.join(repo, 'Ports/JavaScriptPort/src/main/webapp/js/cn1-extension-host.js');

function assemble(homepage) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'cn1-ext-'));
  for (const f of fs.readdirSync(runtime)) {
    fs.copyFileSync(path.join(runtime, f), path.join(dir, f));
  }
  const manifest = {
    manifest_version: 3,
    name: 'CN1 Extension Test',
    version: '1.0',
    homepage_url: homepage,
    action: { default_popup: 'popup.html' },
    background: { service_worker: 'background.js' },
    permissions: ['storage'],
    host_permissions: ['http://localhost/*', 'http://127.0.0.1/*'],
    content_scripts: [
      { matches: ['http://localhost/*'], js: ['bridge.js'], run_at: 'document_start' },
      { matches: ['http://127.0.0.1/*'], js: ['locator.js', 'guide.js'], run_at: 'document_idle' }
    ],
    web_accessible_resources: [{ resources: ['panel.html'], matches: ['http://127.0.0.1/*'] }],
    content_security_policy: { extension_pages: "script-src 'self'; object-src 'self'; img-src 'self' data:" }
  };
  fs.writeFileSync(path.join(dir, 'manifest.json'), JSON.stringify(manifest, null, 2));
  return dir;
}

const APP = `<!DOCTYPE html><html><body><h1>App</h1>
<script src="/cn1-extension-host.js"></script>
<script>
  // Stands in for the Java side: HTML5ExtensionBridge pulls messages with next().
  window.received = [];
  (async function pump() {
    for (;;) {
      const m = await window.cn1ExtensionHost.next();
      if (m == null) return;
      window.received.push(JSON.parse(m));
    }
  })();
</script></body></html>`;

const PAGE1 = `<!DOCTYPE html><html><body><h1>Portal</h1>
<nav><a href="/page2.html" role="button">Keys</a></nav></body></html>`;

const PAGE2 = `<!DOCTYPE html><html><body><h1>Keys</h1><div id="out"></div>
<script>
  setTimeout(function() {
    document.getElementById('out').innerHTML =
      '<p>Key created successfully</p><dl><dt>Issuer</dt><dd>someone</dd><dt>Key ID</dt><dd> KEY-ABC123 </dd></dl>';
  }, 600);
</script></body></html>`;

// A built extension, copied so that the popup's Open button can point at this run's port.
function fromBuild(src, homepage) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'cn1-ext-'));
  fs.cpSync(src, dir, { recursive: true });
  const file = path.join(dir, 'manifest.json');
  const manifest = JSON.parse(fs.readFileSync(file, 'utf8'));
  manifest.homepage_url = homepage;
  fs.writeFileSync(file, JSON.stringify(manifest, null, 2));
  return dir;
}

function serve() {
  const server = http.createServer((req, res) => {
    const url = req.url.split('?')[0];
    const body = { '/': APP, '/index.html': APP, '/page1.html': PAGE1, '/page2.html': PAGE2 }[url];
    if (url === '/cn1-extension-host.js') {
      res.writeHead(200, { 'content-type': 'text/javascript' });
      res.end(fs.readFileSync(hostScript));
    } else if (body) {
      res.writeHead(200, { 'content-type': 'text/html' });
      res.end(body);
    } else {
      res.writeHead(404);
      res.end();
    }
  });
  return new Promise((resolve) => server.listen(0, '0.0.0.0', () => resolve(server)));
}

let failures = 0;
function check(cond, what) {
  console.log((cond ? 'PASS ' : 'FAIL ') + what);
  if (!cond) failures++;
}

async function until(fn, what, timeout = 8000) {
  const end = Date.now() + timeout;
  let last;
  while (Date.now() < end) {
    last = await fn();
    if (last) return last;
    await new Promise((r) => setTimeout(r, 100));
  }
  throw new Error('Timed out waiting for ' + what + ' (last: ' + JSON.stringify(last) + ')');
}

const server = await serve();
const port = server.address().port;
const appUrl = `http://localhost:${port}/`;
const extDir = process.argv[2] ? fromBuild(path.resolve(process.argv[2]), appUrl) : assemble(appUrl);

// The popup's render time is judged against a twin of popup.html that loads the same stylesheet
// and scripts but runs none of the popup: popup.js is swapped for a script that only stamps the
// time. Both are extension pages in this one browser, so whatever makes a runner slow at loading
// a page slows both, and the ratio is what is left: the popup's own state round trip and render.
// An absolute bound ("< 100 ms") measured the runner instead -- 306.8 ms on a nightly where the
// same code took 30.8 ms on a pull request the same morning.
const BARE_POPUP = 'cn1-test-bare-popup.html';
{
  const popupHtml = fs.readFileSync(path.join(extDir, 'popup.html'), 'utf8');
  const bare = popupHtml.replace(/<script src="popup\.js[^"]*"><\/script>/,
      '<script src="cn1-test-bare-popup.js"></script>');
  if (bare === popupHtml) {
    throw new Error('popup.html has no <script src="popup.js"> to stand a bare twin in for');
  }
  fs.writeFileSync(path.join(extDir, BARE_POPUP), bare);
  fs.writeFileSync(path.join(extDir, 'cn1-test-bare-popup.js'),
      'document.body.dataset.renderMs = performance.now().toFixed(1);\n');
}

function median(values) {
  const s = values.slice().sort((a, b) => a - b);
  const m = s.length >> 1;
  return s.length % 2 ? s[m] : (s[m - 1] + s[m]) / 2;
}

const siteUrl = `http://127.0.0.1:${port}`;
const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'cn1-ext-profile-'));
const context = await chromium.launchPersistentContext(profile, {
  channel: 'chromium',
  headless: true,
  args: [`--disable-extensions-except=${extDir}`, `--load-extension=${extDir}`]
});

try {
  let [worker] = context.serviceWorkers();
  if (!worker) worker = await context.waitForEvent('serviceworker');
  const extId = worker.url().split('/')[2];

  const app = await context.newPage();
  await app.goto(appUrl);

  // 1. Detection.
  const version = await app.evaluate(() => window.cn1ExtensionHost.probe(3000));
  check(version === '1.0', 'probe reports the extension version (' + version + ')');

  // 2. Badge.
  await app.evaluate(() => window.cn1ExtensionHost.post(JSON.stringify({ type: 'badge', text: '7', color: '#ff0000' })));
  const badge = await until(() => worker.evaluate(() => chrome.action.getBadgeText({})), 'badge');
  check(badge === '7', 'badge text set from the app');

  // 3. Surfaces: a timeline and a live activity, rendered by the popup.
  await app.evaluate(() => {
    const H = window.cn1ExtensionHost;
    H.post(JSON.stringify({ type: 'surface.timeline', kind: 'orders', images: {}, timeline: {
      v: 1, kind: 'orders',
      layouts: { default: { t: 'col', ch: [
        { t: 'text', text: 'Orders', fw: 'bold' },
        { t: 'text', text: '${count} open', action: { id: 'openOrders', p: { tab: 'open' } } }
      ] } },
      entries: [{ date: 0, state: { count: '3' } }]
    } }));
    H.post(JSON.stringify({ type: 'surface.activity.start', id: 'la1', images: {}, activity: {
      v: 1, type: 'delivery', state: { eta: '12 min' },
      content: { t: 'row', ch: [{ t: 'text', text: 'Arriving in ${eta}' },
        { t: 'prog', value: 0.4, w: 80 }] }
    } }));
    H.post(JSON.stringify({ type: 'surface.activity.update', id: 'la1', state: { eta: '5 min' } }));
  });
  await new Promise((r) => setTimeout(r, 300));
  // Interleaved, alternating which page goes first, so a cold first extension page or a burst of
  // load on the runner lands on both series rather than on one.
  async function renderedMs(file) {
    const p = await context.newPage();
    await p.goto(`chrome-extension://${extId}/${file}`);
    await p.waitForSelector('body[data-render-ms]');
    const ms = Number(await p.getAttribute('body', 'data-render-ms'));
    await p.close();
    return ms;
  }
  const popupMs = [];
  const bareMs = [];
  for (let round = 0; round < 9; round++) {
    if (round % 2) {
      popupMs.push(await renderedMs('popup.html'));
      bareMs.push(await renderedMs(BARE_POPUP));
    } else {
      bareMs.push(await renderedMs(BARE_POPUP));
      popupMs.push(await renderedMs('popup.html'));
    }
  }
  const renderRatio = median(popupMs) / median(bareMs);
  console.log(`popup render ms ${popupMs.join(' ')} | bare page ms ${bareMs.join(' ')}`);
  // The popup's own work is one message to the worker and a few cards of DOM: measured 1.3x-2.5x
  // a bare page on a host at load 113 on 16 cores. A popup that waits on the application, which it
  // must not (it renders from storage), is many times a page load, so 5x guards without judging.
  check(renderRatio < 5, `popup renders within 5x a bare page with its assets (median ${median(popupMs)} ms`
      + ` / ${median(bareMs)} ms = ${renderRatio.toFixed(2)}x)`);
  const popup = await context.newPage();
  await popup.goto(`chrome-extension://${extId}/popup.html`);
  await popup.waitForSelector('body[data-render-ms]');
  const popupText = await popup.innerText('#popup');
  check(popupText.includes('3 open'), 'popup renders the timeline with its state');
  check(popupText.includes('Arriving in 5 min'), 'popup renders the updated live activity');
  await popup.click('text=3 open');
  const action = await until(() => app.evaluate(() => window.received.find((m) => m.type === 'surface.action')), 'surface.action');
  check(action.source === 'orders' && action.action === 'openOrders' && action.params.tab === 'open',
      'popup action reaches the app with its parameters');

  // 4. A guide across two pages: highlight, manual step, waitFor, extract, input, file, review.
  const guide = {
    v: 1, id: 'keys', title: 'Create a key', start: `${siteUrl}/page1.html`, returnToApp: true,
    steps: [
      { id: 'open', title: 'Open keys', text: 'Click Keys', url: `${siteUrl}/page1.html`,
        highlight: { by: 'role', value: 'button', name: 'Keys' } },
      { id: 'read', title: 'Read the key', url: `${siteUrl}/page2.html`,
        waitFor: { by: 'text', value: 'Key created', partial: true },
        values: [
          { kind: 'extract', name: 'keyId', locator: { by: 'label', value: 'Key ID' }, pattern: 'KEY-([A-Z0-9]+)' },
          { kind: 'input', name: 'note', label: 'Note', required: false },
          { kind: 'file', name: 'p8', label: 'Drop the key', accept: '.p8', required: true }
        ] }
    ]
  };
  const pagePromise = context.waitForEvent('page');
  await app.evaluate((g) => window.cn1ExtensionHost.post(JSON.stringify({ type: 'guide.start', session: 's1', guide: g })), guide);
  const site = await pagePromise;
  await site.waitForLoadState();
  const panelFrame = async () => until(() => site.frames().find((f) => f.url().startsWith(`chrome-extension://${extId}/panel.html`)), 'panel frame');
  let panel = await panelFrame();
  await panel.waitForSelector('text=Open keys');
  check(true, 'guide panel opens on the guided site at step 1');
  const step0 = await until(() => app.evaluate(() => window.received.find((m) => m.type === 'guide.step' && m.step === 0)), 'step 0');
  check(!!step0, 'app hears guide.step 0');

  // The user does the clicking: follow the link, then press Next in the panel.
  await site.click('text=Keys');
  await site.waitForURL('**/page2.html');
  panel = await panelFrame();
  await panel.waitForSelector('text=Open keys');
  await panel.click('#next');
  await panel.waitForSelector('text=Read the key');
  check(await panel.isDisabled('#next'), 'Next waits for the awaited element, the extract and the file');
  await panel.waitForSelector('text=ABC123', { timeout: 5000 });
  check(true, 'extract reads the value beside its label, through the pattern group');
  await panel.fill('input[name=note]', 'from test');
  await panel.setInputFiles('.drop input[type=file]', { name: 'AuthKey.p8', mimeType: 'text/plain', buffer: Buffer.from('secret-key') });
  await panel.waitForSelector('text=Check before sending', { timeout: 5000 });
  check(true, 'guide advances to review once the step is complete');
  await panel.fill('input[name=keyId]', 'ABC999');
  await panel.waitForFunction(() => !document.getElementById('next').disabled);
  await new Promise((r) => setTimeout(r, 400));
  await panel.click('#next');
  const done = await until(() => app.evaluate(() => window.received.find((m) => m.type === 'guide.complete')), 'guide.complete');
  check(done.values.keyId === 'ABC999', 'a value corrected in review is what the app receives');
  check(done.values.note === 'from test', 'typed input reaches the app');
  check(Buffer.from(done.values.p8, 'base64').toString() === 'secret-key', 'dropped file reaches the app as Base64');
  await until(() => site.evaluate(() => !document.querySelector('cn1-guide')), 'overlay removal');
  check(true, 'overlay is removed when the guide ends');

  // 5. Closing the guide tab cancels the guide.
  const p2 = context.waitForEvent('page');
  await app.evaluate((g) => window.cn1ExtensionHost.post(JSON.stringify({ type: 'guide.start', session: 's2', guide: g })), guide);
  const site2 = await p2;
  await site2.waitForLoadState();
  await site2.close();
  const closed = await until(() => app.evaluate(() => window.received.find((m) => m.type === 'guide.cancelled' && m.session === 's2')), 'cancel on close');
  check(closed.reason === 'closed', 'closing the guide tab cancels with reason closed');

  // 6. A guide for a site the extension was not built for is refused.
  await app.evaluate((g) => window.cn1ExtensionHost.post(JSON.stringify({ type: 'guide.start', session: 's3',
      guide: Object.assign({}, g, { start: 'https://example.com/' }) })), guide);
  const refused = await until(() => app.evaluate(() => window.received.find((m) => m.type === 'guide.cancelled' && m.session === 's3')), 'refusal');
  check(/guideHosts/.test(refused.reason), 'a guide outside guideHosts is refused with the reason');

  // 7. Messages for a closed app wait for its next page.
  await app.close();
  const popup2 = await context.newPage();
  await popup2.goto(`chrome-extension://${extId}/popup.html`);
  await popup2.waitForSelector('body[data-render-ms]');
  const p4 = context.waitForEvent('page');
  await popup2.evaluate(() => chrome.runtime.sendMessage({ cn1: 'popup.action', source: 'orders', action: 'later', params: {} }).catch(() => {}));
  const reopened = await p4;
  await reopened.waitForLoadState();
  const later = await until(() => reopened.evaluate(() => (window.received || []).find((m) => m.type === 'surface.action' && m.action === 'later')), 'pending delivery');
  check(!!later, 'an action for a closed app opens it and is delivered after it says hello');
} catch (e) {
  failures++;
  console.log('FAIL ' + (e && e.stack ? e.stack : e));
} finally {
  await context.close();
  server.close();
}
console.log(failures ? `${failures} check(s) failed` : 'All browser extension checks passed');
process.exit(failures ? 1 : 0);
