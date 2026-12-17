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
// End-to-end check of a browser extension written in Java (an ExtensionApplication), in
// Chromium. test.sh builds this directory's project with the Maven plugin, as a user's project
// is built; this loads the extension unpacked and drives it:
//
//   node scripts/browser-extension-app/test.mjs <extension-dir>
//
// The background's Java must start, take an alarm and wake from a stopped service worker for
// a page's message; the popup's Java must draw its Form; Page must read and drive a fixture
// page; a guide the background starts must report back to it; and the side panel and options
// pages must run their Java.
import fs from 'node:fs'; import os from 'node:os'; import path from 'node:path'; import http from 'node:http';
import { createRequire } from 'node:module';
const require = createRequire(new URL('../', import.meta.url));
let chromium; try { ({ chromium } = require('playwright')); } catch (e) { ({ chromium } = require('@playwright/test')); }
const ext = process.argv[2];
const sleep = ms => new Promise(r => setTimeout(r, ms));
const server = http.createServer((req, res) => { res.setHeader('content-type', 'text/html');
  res.end('<!doctype html><h1>Hello page</h1><label for=t>Total</label><input id=t value="42.50"><ul><li>a</li><li>b</li><li>c</li></ul><button>Checkout</button>'); });
await new Promise(r => server.listen(0, '127.0.0.1', r));
const site = 'http://127.0.0.1:' + server.address().port + '/shop';
const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'cn1-e2e-'));
const ctx = await chromium.launchPersistentContext(profile, { channel: 'chromium', headless: true,
  args: ['--disable-extensions-except=' + ext, '--load-extension=' + ext] });
let failures = 0;
function check(name, ok, detail) { console.log((ok ? 'PASS ' : 'FAIL ') + name + (ok ? '' : ' -- ' + JSON.stringify(detail))); if (!ok) failures++; }
let [w] = ctx.serviceWorkers(); if (!w) w = await ctx.waitForEvent('serviceworker');
const id = new URL(w.url()).host;
const store = async () => (await ctx.serviceWorkers()[0].evaluate(() => chrome.storage.local.get(null)));
const t0 = Date.now();
let s;
for (let i = 0; i < 40; i++) { s = await store(); if (s['u:alarms']) break; await sleep(250); }
check('background Java ran onInstalled', s['u:installed'] === 'install', s);
check('alarm reached Java', s['u:alarms'] === '1', s);
console.log('  install->alarm', Date.now() - t0, 'ms');
const bgLogs = [];
// Stop the background, then wake it with a message from the popup's Java.
const cdpPage = await ctx.newPage();
const cdp = await ctx.newCDPSession(cdpPage);
await cdp.send('ServiceWorker.enable'); await cdp.send('ServiceWorker.stopAllWorkers');
await sleep(500);
const popup = await ctx.newPage();
const logs = [];
popup.on('console', m => logs.push(m.type() + ': ' + m.text().slice(0, 200)));
popup.on('pageerror', e => logs.push('pageerror: ' + e));
await popup.setViewportSize({ width: 380, height: 560 });
await popup.goto('chrome-extension://' + id + '/app/popup.html');
for (let i = 0; i < 60; i++) { s = await popup.evaluate(() => chrome.storage.local.get(null)); if (s['u:popup-opened']) break; await sleep(250); }
check('popup Java created its form', s['u:popup-opened'] === 'yes', logs.slice(0, 8));
await sleep(1500);
await popup.screenshot({ path: path.join(path.dirname(ext), 'popup.png') });
const reply = await popup.evaluate(() => chrome.runtime.sendMessage({ cn1x: 'message', type: 'ping', data: {}, source: 'page' }));
check('a stopped background wakes for a page message and Java replies', reply && reply.value === 'pong:install', reply);
// Drive a web page from the background's Java.
const drive = await popup.evaluate(u => chrome.runtime.sendMessage({ cn1x: 'message', type: 'drive', data: { url: u }, source: 'page' }), site);
check('Page.read and Page.count work', drive && drive.value && drive.value.total === '42.50' && drive.value.count === 3, drive);
const shop = ctx.pages().find(p => p.url().startsWith(site));
check('the tab was opened', !!shop, ctx.pages().map(p => p.url()));
if (shop) {
  await shop.click('button');
  const frame = shop.frames().find(f => f.url().includes('page-panel.html'));
  check('the panel is shown', !!frame);
  if (frame) { await frame.fill('input', 'remember this'); await frame.click('button'); }
  await sleep(1500);
  s = await store();
  check('a watched click reaches onPageEvent', s['u:event-click-checkout'] === 'click:Checkout:null', s);
  check('a panel button reaches onPageEvent with values', s['u:event-panel-save'] === 'panel:null:remember this', s);
  const highlighted = await shop.evaluate(() => !!document.querySelector('cn1-page'));
  check('the highlight host is in the page', highlighted);
}
// A guide started by the background's Java reports back to Java.
const gid = await popup.evaluate(u => chrome.runtime.sendMessage({ cn1x: 'message', type: 'guide', data: { url: u }, source: 'page' }), site + '?g');
const gpage = await (async () => { for (let i = 0; i < 40; i++) { const p = ctx.pages().find(p => p.url().endsWith('?g')); if (p) return p; await sleep(250); } })();
check('Extension.startGuide opens the guide tab', !!gpage && gid && gid.value, gid);
if (gpage) {
  let gp;
  for (let i = 0; i < 40 && !gp; i++) { gp = gpage.frames().find(f => f.url().includes('/panel.html')); if (!gp) await sleep(250); }
  check('the guide panel is shown', !!gp);
  if (gp) {
    await gp.waitForSelector('text=Check before sending', { timeout: 10000 }).catch(() => {});
    await gp.waitForFunction(() => !document.getElementById('next').disabled, null, { timeout: 10000 }).catch(() => {});
    await sleep(400);
    await gp.click('#next');
  }
  for (let i = 0; i < 40; i++) { s = await store(); if (s['u:guide-done']) break; await sleep(250); }
  check('onGuideStep reached Java', s['u:guide-step'] === gid.value + ':0', s['u:guide-step']);
  check('onGuideComplete reached Java with the extracted value', s['u:guide-done'] === gid.value + ':42.50', s);
}
const options = await ctx.newPage();
await options.goto('chrome-extension://' + id + '/app/options.html');
await sleep(3000);
const side = await ctx.newPage();
side.on('pageerror', e => logs.push('pageerror: ' + e));
await side.goto('chrome-extension://' + id + '/app/sidepanel.html');
for (let i = 0; i < 60; i++) { s = await store(); if (s['u:sidepanel-opened']) break; await sleep(250); }
check('side panel Java created its form', s['u:sidepanel-opened'] === 'yes', s);
await options.screenshot({ path: path.join(path.dirname(ext), 'options.png') });
console.log(logs.filter(l => !l.startsWith('log')).slice(0, 10).join('\n'));
await ctx.close(); server.close();
console.log(failures ? failures + ' FAILED' : 'All Java extension checks passed');
process.exit(failures ? 1 : 0);
