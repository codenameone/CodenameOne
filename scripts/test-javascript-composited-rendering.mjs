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
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */

/*
 * What a user of the JavaScript port actually sees, measured on the COMPOSITED page.
 *
 * The screenshot suite cannot catch this class of bug by construction: its capture reads the
 * app's own canvas back, and doing so suspends the DOM text layer, so it never sees the page a
 * browser shows -- the canvas, the text layer over it and whatever the input path did to both.
 * Issues #5910 and #5912 were exactly that shape and came back more than once while that suite
 * stayed green. Every check here drives real input and reads the browser's own screenshot or the
 * output canvas from outside the app.
 *
 * Checks, against scripts/javascript/composited-app (the Initializr Hello World plus one long
 * SpanLabel, the app both issues were reported against):
 *
 *   desktop, per browser (Chromium and Firefox by default):
 *     - a wheel scroll leaves the Toolbar exactly where it was and moves the content (#5910:
 *       the wheel used to scroll the Form itself, taking the Toolbar with it and leaving a
 *       blank band at the bottom);
 *     - a Dialog is drawn over its form, tinted, not over a blank page (#5910);
 *     - a mouse drag scrolls the content (the move events never reached the app);
 *     - a click on a string Picker puts its native <select> on the page, opens the list where
 *       the browser can, and a choice made there reaches the Picker (it failed with "Option is
 *       not defined"; also run on the phone);
 *     - the arrow keys move a ComboBox popup's selection and Escape closes it (Bootstrap
 *       cancelled those keys on the accessibility tree's listbox element);
 *     - sound plays, completes, pauses and refuses a broken clip through the Media API, and
 *       a clip the browser blocks before any gesture plays from the port's prompt (#6509);
 *   phone (Chromium with touch emulation):
 *     - a swipe scrolls the content (#5912: it did nothing at all);
 *     - a swipe, a wheel and a mouse drag read no pixels back from the display: this app
 *       has no native peers, and a read-back takes Chrome's canvas off the GPU (#6123);
 *     - a tap on the hamburger opens the side menu, and a tap on a button fires it (#5912);
 *     - with the side menu open, none of the form's DOM text floats over the menu's shade.
 *   iOS user agent (Chromium presenting itself as an iPhone):
 *     - a tap and a mouse click each fire a button (every press threw "document is not
 *       defined" in a branch only an iOS user agent takes).
 *
 * Usage:
 *   node scripts/test-javascript-composited-rendering.mjs <bundle-dir> [artifacts-dir]
 *
 * Environment:
 *   CN1_COMPOSITED_BROWSERS  desktop browsers, comma separated (default "chromium,firefox")
 *   CN1_COMPOSITED_TIMEOUT   boot timeout in seconds (default 180)
 *   CN1_COMPOSITED_ONLY      groups to run, comma separated: desktop, media, phone, ios
 *                            (default all, which is what CI runs)
 */
import fs from 'fs';
import http from 'http';
import path from 'path';
import { createRequire } from 'module';

const require = createRequire(import.meta.url);
const { chromium, firefox, webkit, devices } = require('playwright');

const bundleDir = process.argv[2] ? path.resolve(process.argv[2]) : null;
const outDir = process.argv[3] || path.resolve('artifacts/javascript-composited');
if (!bundleDir || !fs.existsSync(path.join(bundleDir, 'index.html'))) {
  console.error('usage: test-javascript-composited-rendering.mjs <bundle-dir> [artifacts-dir]');
  process.exit(2);
}
fs.mkdirSync(outDir, { recursive: true });
const bootTimeout = Number(process.env.CN1_COMPOSITED_TIMEOUT || '180') * 1000;
const desktopBrowsers = (process.env.CN1_COMPOSITED_BROWSERS || 'chromium,firefox')
  .split(',').map((s) => s.trim()).filter(Boolean);

const GROUPS = ['desktop', 'media', 'phone', 'ios'];
const only = (process.env.CN1_COMPOSITED_ONLY || GROUPS.join(','))
  .split(',').map((s) => s.trim()).filter(Boolean);
if (!only.length || only.some((g) => !GROUPS.includes(g))) {
  console.error(`CN1_COMPOSITED_ONLY takes ${GROUPS.join(', ')}`);
  process.exit(2);
}
const wanted = (group) => only.includes(group);

const TYPES = {
  '.html': 'text/html', '.js': 'text/javascript', '.mjs': 'text/javascript', '.css': 'text/css',
  '.wasm': 'application/wasm', '.json': 'application/json', '.png': 'image/png', '.gif': 'image/gif',
  '.ttf': 'font/ttf', '.otf': 'font/otf'
};
const server = http.createServer((req, res) => {
  let p = decodeURIComponent(req.url.split('?')[0]);
  if (p === '/') p = '/index.html';
  const file = path.join(bundleDir, path.normalize(p));
  if (!file.startsWith(bundleDir)) { res.writeHead(403); res.end(); return; }
  fs.readFile(file, (err, data) => {
    if (err) { res.writeHead(404); res.end(); return; }
    res.writeHead(200, { 'Content-Type': TYPES[path.extname(file)] || 'application/octet-stream' });
    res.end(data);
  });
});
await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
const url = `http://127.0.0.1:${server.address().port}/`;

const failures = [];
function check(ok, label, detail) {
  console.log(`${ok ? 'PASS' : 'FAIL'} ${label}${detail ? ' -- ' + detail : ''}`);
  if (!ok) failures.push(label);
}

async function boot(page, logs, query = '', firstText = 'hello world') {
  page.on('console', (m) => logs.push(`${m.type()}: ${m.text()}`));
  page.on('pageerror', (e) => logs.push(`pageerror: ${e.message}`));
  await page.goto(url + query);
  await page.waitForFunction(() => window.cn1Started, null, { timeout: bootTimeout });
  // The first form paints over a few frames after the lifecycle reports it started.
  // Case-insensitive: the Android theme a phone user agent gets upper-cases button labels.
  await page.waitForFunction((t) => Array.from(document.querySelectorAll('#cn1-text-layer span'))
    .some((s) => s.textContent.trim().toLowerCase() === t), firstText, { timeout: bootTimeout });
  await page.waitForTimeout(1500);
}

function span(page, text) {
  return page.evaluate((t) => {
    const s = Array.from(document.querySelectorAll('#cn1-text-layer span'))
      .find((e) => e.textContent.trim().toLowerCase() === t.toLowerCase()
        || e.textContent.toLowerCase().startsWith(t.toLowerCase()));
    if (!s) return null;
    const r = s.getBoundingClientRect();
    return { x: r.x + r.width / 2, y: r.y + r.height / 2, top: r.y, bottom: r.y + r.height };
  }, text);
}

// Pixels of the output canvas, read from the page rather than by the app, in CSS coordinates.
function canvasPixels(page, points) {
  return page.evaluate((pts) => {
    const c = document.getElementById('codenameone-canvas');
    const ctx = c.getContext('2d');
    const scale = c.width / c.clientWidth;
    const top = c.getBoundingClientRect().top;
    return pts.map(([x, y]) => Array.from(ctx.getImageData(Math.round(x * scale),
      Math.round((y - top) * scale), 1, 1).data));
  }, points);
}

// Pixel read-backs of the display while a pointer is used. An application without native
// peers has nothing a pointer could fall through to, so it must read nothing back: each
// touchstart and wheel event used to cost a worker round trip and a getImageData on the
// display canvas, and Chrome answers repeated read-backs by taking that canvas off the GPU
// for good -- a nine-row form then scrolled at ~12fps on a budget Android phone (#6123).
// Both are counted: the worker's __cn1_surface_read__ requests catch the port asking, and a
// direct getImageData on the display canvas catches any bridge path that reads it in place.
// Installed after boot and read before the test itself samples pixels (canvasPixels).
function watchReadbacks(page) {
  return page.evaluate(() => {
    const state = { surfaceReads: 0, displayReads: 0 };
    const worker = window.__parparWorker;
    if (!worker) throw new Error('no __parparWorker to observe');
    worker.addEventListener('message', (e) => {
      const d = e.data || {};
      if (d.symbol === '__cn1_surface_read__') state.surfaceReads++;
    });
    const original = CanvasRenderingContext2D.prototype.getImageData;
    CanvasRenderingContext2D.prototype.getImageData = function(...args) {
      if (this.canvas && this.canvas.id === 'codenameone-canvas') state.displayReads++;
      return original.apply(this, args);
    };
    window.__cn1ReadbackWatch = state;
  });
}

async function checkNoReadbacks(page, label) {
  const r = await page.evaluate(() => window.__cn1ReadbackWatch);
  check(r && r.surfaceReads === 0 && r.displayReads === 0,
    `${label} reads no pixels back from the display (no native peers)`,
    r ? `${r.surfaceReads} surface read request(s), ${r.displayReads} display getImageData call(s)` : 'watch missing');
}

function luminance(px) {
  return 0.2126 * px[0] + 0.7152 * px[1] + 0.0722 * px[2];
}

// Fraction of differing bytes between two PNG screenshots of the same size, over a band of rows.
// Decoding PNG here would need a dependency the workflow does not install, so the comparison is
// done in the page, which can decode them for free.
async function diffFraction(page, a, b, band) {
  return page.evaluate(async ({ a, b, band }) => {
    const load = (b64) => new Promise((res) => { const i = new Image(); i.onload = () => res(i); i.src = 'data:image/png;base64,' + b64; });
    const [ia, ib] = await Promise.all([load(a), load(b)]);
    const w = ia.width;
    const y0 = Math.max(0, Math.floor(band[0] * ia.height / window.innerHeight));
    const y1 = Math.min(ia.height, Math.ceil(band[1] * ia.height / window.innerHeight));
    const cv = document.createElement('canvas'); cv.width = w; cv.height = ia.height;
    const cx = cv.getContext('2d');
    cx.drawImage(ia, 0, 0); const da = cx.getImageData(0, y0, w, y1 - y0).data;
    cx.clearRect(0, 0, w, ia.height); cx.drawImage(ib, 0, 0); const db = cx.getImageData(0, y0, w, y1 - y0).data;
    let diff = 0;
    for (let i = 0; i < da.length; i += 4) {
      if (Math.abs(da[i] - db[i]) + Math.abs(da[i + 1] - db[i + 1]) + Math.abs(da[i + 2] - db[i + 2]) > 24) diff++;
    }
    return diff / (da.length / 4);
  }, { a: a.toString('base64'), b: b.toString('base64'), band });
}

// Fraction of pixels in a band that differ from the band's most common colour: near zero for an
// empty stretch of background, well above it where text is drawn.
async function bandContent(page, png, band) {
  return page.evaluate(async ({ a, band }) => {
    const img = await new Promise((res) => { const i = new Image(); i.onload = () => res(i); i.src = 'data:image/png;base64,' + a; });
    const y0 = Math.floor(band[0] * img.height / window.innerHeight);
    const y1 = Math.ceil(band[1] * img.height / window.innerHeight);
    const cv = document.createElement('canvas'); cv.width = img.width; cv.height = img.height;
    const cx = cv.getContext('2d'); cx.drawImage(img, 0, 0);
    const d = cx.getImageData(0, y0, img.width, y1 - y0).data;
    const counts = new Map();
    for (let i = 0; i < d.length; i += 4) { const k = (d[i] << 16) | (d[i + 1] << 8) | d[i + 2]; counts.set(k, (counts.get(k) || 0) + 1); }
    let top = 0; for (const v of counts.values()) { if (v > top) top = v; }
    return 1 - top / (d.length / 4);
  }, { a: png.toString('base64'), band });
}

// A string Picker takes the port's native path unless the application forces the lightweight
// popup, and that path built its <select> with "new Option(...)" evaluated in the worker, where
// there is no DOM: every such Picker answered a click with "Option is not defined" and never
// opened. The click here is a real one, and the choice is made on the <select> the way a
// browser reports one, with a change event.
// Opens a string Picker with a press on `at`, checks the list stays open, chooses `pick` and
// checks the value, the list's removal and where focus goes afterwards. Returns where it
// pressed, or null when it found nothing to press.
async function choose(name, page, press, logs, { face, at, options, pick, result }) {
  const shows = await span(page, face);
  check(!!shows, `${name}: the Picker shows its value`);
  const target = await span(page, at);
  // A press target that is not on the screen is a failure too: a caller that ignores the
  // result would otherwise test nothing and pass.
  check(!shows || !!target, `${name}: what the press lands on (${at}) is on the screen`);
  if (!shows || !target) {
    return null;
  }
  await page.evaluate(() => { window.__cn1ShowPicker = []; });
  await press(Math.round(target.x), Math.round(target.y));
  const select = page.locator('select.cn1-string-picker');
  let shown = true;
  try {
    await select.waitFor({ state: 'attached', timeout: 10000 });
  } catch (err) {
    shown = false;
  }
  const failed = logs.filter((l) => /is not defined|Exception/.test(l));
  check(shown, `${name}: a click on a string Picker puts its <select> on the page`,
    failed.length ? failed[0].slice(0, 200) : '');
  if (!shown) {
    return target;
  }
  // Browsers without showPicker() leave the list one more click away; where it exists it
  // has to succeed, since the click that asked for it is still a live gesture.
  // Attaching the select precedes layout/focus and showPicker in the worker. Wait for
  // that same click's result; DOM attachment alone does not mean show() has finished.
  try {
    await page.waitForFunction(() => !('showPicker' in HTMLSelectElement.prototype)
      || window.__cn1ShowPicker.length > 0, null, { timeout: 10000 });
  } catch (err) {
    // Keep the assertion below: a missing or failed call still fails this check.
  }
  const opened = await page.evaluate(() => ({ has: 'showPicker' in HTMLSelectElement.prototype, calls: window.__cn1ShowPicker }));
  check(!opened.has || (opened.calls.length === 1 && opened.calls[0] === 'opened'),
    `${name}: the list opens on the first click`, opened.has ? JSON.stringify(opened.calls) : 'no showPicker() in this browser');
  // The focus change the press made reaches the accessibility tree a moment later (about
  // 130 ms), and the tree defers a change for at most 2 s while something else holds focus.
  // Polled for past both, so a list that closes fails as soon as it does.
  for (let i = 0; i < 30 && shown; i++) {
    await page.waitForTimeout(100);
    shown = await select.count() === 1;
  }
  check(shown, `${name}: the list stays open after the press that focused the Picker`);
  if (!shown) {
    return target;
  }
  const listed = await select.locator('option').allTextContents();
  check(listed.join(',') === options, `${name}: the <select> lists the Picker's strings`, listed.join(','));
  check(await select.inputValue() === '0', `${name}: the <select> starts on the Picker's value`);
  await select.selectOption({ label: pick });
  let chosen = true;
  try {
    await page.waitForFunction((text) => Array.from(document.querySelectorAll('#cn1-text-layer span'))
      .some((s) => s.textContent.trim().toLowerCase() === text), result, { timeout: 10000 });
  } catch (err) {
    chosen = false;
  }
  check(chosen, `${name}: choosing an option sets the Picker's value`);
  check(await detached(select), `${name}: the <select> is removed once a choice is made`);
  // The list held DOM focus. Removed, it left focus on the page body, where Tab starts over
  // from the top and a screen reader loses its place; the Picker's element has to get it back.
  await focusBack(name, page, pick, 'focus goes back to the Picker after a choice');
  return target;
}

// A list closed with no choice: the blur a browser gives when its popup is dismissed. Nothing
// in the form changes, so nothing else would bring focus back from the page body. `target` is
// where choose() found the Picker: the text layer holds what was painted last, and the first
// Picker is not repainted when the second one changes.
async function cancel(name, page, press, target, face) {
  if (!target) {
    check(false, `${name}: the Picker was found before a cancel`);
    return;
  }
  await press(Math.round(target.x), Math.round(target.y));
  const select = page.locator('select.cn1-string-picker');
  let shown = true;
  try {
    await select.waitFor({ state: 'attached', timeout: 10000 });
  } catch (err) {
    shown = false;
  }
  check(shown, `${name}: the list opens again`);
  if (!shown) {
    return;
  }
  await page.waitForTimeout(500);
  await page.evaluate(() => document.querySelector('select.cn1-string-picker')?.blur());
  check(await detached(select), `${name}: a list closed without a choice is removed`);
  // The Picker's element is named for its value, so this also says the value was kept.
  await focusBack(name, page, face, 'focus goes back to the Picker, still on its value, after a cancel');
}

// The list also closes when the user goes somewhere else: a field of the page around an
// embedded application (a chat box), a BrowserComponent's frame. Focus is given back to the
// Picker only from a page left with nothing focused, never taken from where the user went.
async function elsewhere(name, page, press, target) {
  if (!target) {
    check(false, `${name}: the Picker was found before a click elsewhere`);
    return;
  }
  await press(Math.round(target.x), Math.round(target.y));
  const select = page.locator('select.cn1-string-picker');
  let shown = true;
  try {
    await select.waitFor({ state: 'attached', timeout: 10000 });
  } catch (err) {
    shown = false;
  }
  check(shown, `${name}: the list opens before a click elsewhere`);
  if (!shown) {
    return;
  }
  await page.waitForTimeout(500);
  await page.evaluate(() => {
    const input = document.createElement('input');
    input.id = 'cn1-test-elsewhere';
    input.style.cssText = 'position:fixed;left:8px;bottom:8px;width:160px;height:28px;z-index:2147483647';
    document.body.appendChild(input);
  });
  await page.locator('#cn1-test-elsewhere').click();
  check(await detached(select), `${name}: a click on a field elsewhere closes the list`);
  // Well past the accessibility tree's next updates, which is when focus given back lands.
  await page.waitForTimeout(2500);
  const where = await page.evaluate(() => {
    const a = document.activeElement;
    return a ? `${a.tagName}#${a.id || ''}` : 'none';
  });
  check(where === 'INPUT#cn1-test-elsewhere', `${name}: focus stays in the field the user clicked`, where);
  await page.evaluate(() => document.getElementById('cn1-test-elsewhere')?.remove());
}

// Waits for `locator` to leave the page.
async function detached(locator) {
  try {
    await locator.waitFor({ state: 'detached', timeout: 5000 });
    return true;
  } catch (err) {
    return false;
  }
}

// Waits for DOM focus on the accessibility element whose name holds `label`.
async function focusBack(name, page, label, what) {
  let back = true;
  try {
    await page.waitForFunction((text) => {
      const a = document.activeElement;
      return !!a && /^cn1-a11y-/.test(a.id || '')
        && ((a.getAttribute('aria-label') || '') + ' ' + (a.textContent || '')).indexOf(text) >= 0;
    }, label, { timeout: 3000 });
  } catch (err) {
    back = false;
  }
  const where = await page.evaluate(() => {
    const a = document.activeElement;
    return a ? `${a.tagName}#${a.id || ''} ${a.getAttribute('aria-label') || ''}` : 'none';
  });
  check(back, `${name}: ${what}`, where);
}

async function picker(name, page, press) {
  const logs = [];
  await page.addInitScript(() => {
    window.__cn1ShowPicker = [];
    const original = HTMLSelectElement.prototype.showPicker;
    if (original) {
      HTMLSelectElement.prototype.showPicker = function() {
        try {
          original.call(this);
          window.__cn1ShowPicker.push('opened');
        } catch (e) {
          window.__cn1ShowPicker.push(String(e));
          throw e;
        }
      };
    }
  });
  await boot(page, logs, '?screen=picker', 'picked nothing');
  // Focus starts on another control, so the first press below also moves focus onto the Picker.
  // The accessibility tree follows that change by focusing the Picker's own element, which
  // blurred the <select> the same press had opened, and a blurred list closes as cancelled.
  const other = await span(page, 'Elsewhere');
  check(!!other, `${name}: the button ahead of the Picker is on the screen`);
  if (other) {
    await press(Math.round(other.x), Math.round(other.y));
    await page.waitForTimeout(300);
  }
  const first = await choose(name, page, press, logs,
    { face: 'One', at: 'One', options: 'One,Two,Three', pick: 'Two', result: 'picked two' });
  // A Picker leading a row: the press lands on the row's label, and the row takes the focus.
  await choose(`${name} (leading a row)`, page, press, logs,
    { face: 'Small', at: 'Size', options: 'Small,Medium,Large', pick: 'Medium', result: 'measured medium' });
  await cancel(name, page, press, first, 'Two');
  await elsewhere(name, page, press, first);
  await page.screenshot({ path: path.join(outDir, `${name}-picker.png`) });
  const errors = logs.filter((l) => /is not defined|Exception/.test(l));
  check(errors.length === 0, `${name}: the Picker raises no error`, errors.length ? errors[0].slice(0, 200) : '');
  fs.writeFileSync(path.join(outDir, `${name}-picker-console.txt`), logs.join('\n'));
}

// The keyboard in a list. The accessibility tree mirrors a Codename One list as an element
// with the role "listbox" and focuses it, and Bootstrap, which the page loads, cancels Up,
// Down, Escape and Space on every element with that role: the keys stopped at the document, so
// the arrows did not move a ComboBox popup's selection and Escape did not close it.
async function comboKeys(name, page) {
  const logs = [];
  await boot(page, logs, '?screen=combo', 'chose nothing');
  const waitText = async (text) => {
    try {
      await page.waitForFunction((t) => Array.from(document.querySelectorAll('#cn1-text-layer span'))
        .some((s) => s.textContent.trim().toLowerCase() === t), text, { timeout: 10000 });
      return true;
    } catch (err) {
      return false;
    }
  };
  const face = await span(page, 'Alpha');
  check(!!face, `${name}: the ComboBox shows its value`);
  if (face) {
    const closed = await page.screenshot();
    const band = [Math.ceil(face.bottom) + 30, 440];
    await page.mouse.click(face.x, face.y);
    await page.waitForTimeout(1500);
    await page.keyboard.press('ArrowDown');
    await page.waitForTimeout(300);
    await page.keyboard.press('ArrowDown');
    await page.waitForTimeout(300);
    await page.keyboard.press('Enter');
    check(await waitText('chose gamma'), `${name}: the arrow keys move a ComboBox popup's selection`,
      logs.filter((l) => /Exception/.test(l)).slice(0, 1).join(''));
    await page.waitForTimeout(1000);
    const reopenAt = await span(page, 'Gamma');
    if (reopenAt) {
      await page.mouse.click(reopenAt.x, reopenAt.y);
      await page.waitForTimeout(1500);
      const open = await page.screenshot({ path: path.join(outDir, `${name}-combo-open.png`) });
      const opened = await diffFraction(page, closed, open, band);
      check(opened > 0.02, `${name}: a click opens the ComboBox popup`, `${(opened * 100).toFixed(2)}% changed`);
      await page.keyboard.press('ArrowDown');
      await page.waitForTimeout(300);
      await page.keyboard.press('Escape');
      await page.waitForTimeout(1500);
      const after = await page.screenshot({ path: path.join(outDir, `${name}-combo-escaped.png`) });
      const left = await diffFraction(page, closed, after, band);
      check(left < 0.01, `${name}: Escape closes a ComboBox popup`, `${(left * 100).toFixed(2)}% of the popup's area still differs`);
      const kept = await span(page, 'Chose Gamma');
      check(!!kept, `${name}: Escape leaves the ComboBox's value alone`);
    } else {
      check(false, `${name}: the ComboBox shows the chosen value`);
    }
  }
  fs.writeFileSync(path.join(outDir, `${name}-combo-console.txt`), logs.join('\n'));
}

async function within(ms, test) {
  for (const end = Date.now() + ms; Date.now() < end;) {
    if (await test()) return true;
    await new Promise((r) => setTimeout(r, 100));
  }
  return false;
}

// Sound through com.codename1.media (#6509). The page's own media elements are watched as well:
// the app's word that a clip completed has to match an element that really played and ended.
// `blocked` starts one before any gesture and has play() refuse it: 'autoplay' then plays from the
// prompt, 'pauseprompt' pauses while the prompt is up and 'pausepromptnow' as it comes in,
// 'replayprompt' plays again as soon as that pause has called the first play off, 'toggleprompt' plays, pauses and plays
// before the first refusal, which only the second play may ask about. Every time the port has to hear
// the refusal and offer its prompt. The refusal is made here: a browser's own policy cannot be
// relied on, because every page.evaluate() counts as a gesture to it.
async function media(name, browserType, blocked) {
  const browser = await browserType.launch();
  const logs = [];
  try {
    const page = await browser.newPage({ viewport: { width: 700, height: 600 } });
    await page.addInitScript(([refuse, mute]) => {
      window.__cn1Media = { ended: 0, refused: 0, silent: 0, told: [] };
      window.__cn1Audio = [];
      const begin = AudioBufferSourceNode.prototype.start;
      AudioBufferSourceNode.prototype.start = function(when) {
        const data = this.buffer.getChannelData(0);
        const is = { when, seconds: this.buffer.duration, loudest: data.reduce((m, v) => Math.max(m, Math.abs(v)), 0),
          sound: (data.findLastIndex((v) => v !== 0) - data.findIndex((v) => v !== 0) + 1) / this.buffer.sampleRate,
          rate: this.playbackRate.value, loop: this.loop, ended: false };
        this.addEventListener('ended', () => { is.ended = true; });
        window.__cn1Audio.push(is);
        return begin.apply(this, arguments);
      };
      // What a page around the app hears, to know when its user is being asked.
      window.addEventListener('cn1userprompt', () => { window.__cn1Media.told.push('asked'); });
      window.addEventListener('cn1userpromptresponse', (e) => { window.__cn1Media.told.push(e.detail); });
      let pressed = !refuse;
      window.addEventListener('pointerdown', (e) => { pressed = pressed || e.isTrusted; }, true);
      const play = HTMLMediaElement.prototype.play;
      HTMLMediaElement.prototype.play = function() {
        if (!pressed) {
          window.__cn1Media.refused++;
          return Promise.reject(new DOMException('no gesture yet', 'NotAllowedError'));
        }
        if (this.src && !this.__cn1Watched && (this.muted || !this.volume)) window.__cn1Media.silent++;
        // With no sound device, as on a CI runner, Firefox ends an audible clip with a decode
        // error partway through. What the app asked for is recorded above, before this.
        if (mute) this.muted = true;
        if (this.src && !this.__cn1Watched) {
          this.__cn1Watched = true;
          this.addEventListener('ended', () => { window.__cn1Media.ended++; });
        }
        return play.call(this);
      };
    }, [!!blocked, name === 'firefox']);
    const label = `${name}${blocked ? ` (blocked ${blocked})` : ''}`;
    // Text over a form a sheet has covered is painted on the canvas; the accessibility tree
    // still has the control and where it is.
    const find = async (text) => await span(page, text) || page.evaluate((t) => {
      const e = Array.from(document.querySelectorAll('#cn1-accessibility-tree *'))
        .find((n) => (n.getAttribute('aria-label') || n.textContent).trim() === t && n.offsetWidth);
      if (!e) return null;
      const r = e.getBoundingClientRect();
      return { x: r.x + r.width / 2, y: r.y + r.height / 2 };
    }, text);
    const press = async (text) => {
      await within(10000, () => find(text));
      let at = await find(text);
      check(!!at, `${label}: "${text}" is on the screen`);
      // A sheet slides in: wait for the text to stop before pressing it.
      for (let i = 0, last = at; last && i < 50; i++) {
        await page.waitForTimeout(150);
        at = await find(text);
        if (!at || (at.x === last.x && at.y === last.y)) break;
        last = at;
      }
      if (at) await page.mouse.click(Math.round(at.x), Math.round(at.y));
    };
    let from = 0;
    const says = (text) => within(15000, () => logs.slice(from).some((l) => l.endsWith(`MEDIA: ${text}`)));
    await boot(page, logs, blocked ? `?screen=media&${blocked}` : '?screen=media',
      blocked && blocked !== 'pausepromptnow' ? 'play now' : 'media');
    if (blocked) {
      const paused = blocked.startsWith('pauseprompt');
      if (blocked !== 'pausepromptnow') check(await within(15000, () => span(page, 'Play Now')), `${label}: a refused clip brings up the prompt`);
      const refusals = blocked === 'toggleprompt' ? 2 : 1;
      // The replay makes its second attempt by itself, maybe before this looks.
      check(await within(15000, async () => {
        const refused = await page.evaluate(() => window.__cn1Media.refused);
        return blocked === 'replayprompt' ? refused >= refusals : refused === refusals;
      }), `${label}: every play was refused`);
      if (!paused && blocked !== 'replayprompt') await press('Play Now');
      if (blocked === 'autoplay') {
        check(await says('Clip completed'), `${label}: the clip plays from the prompt`);
      } else if (blocked === 'replayprompt') {
        check(await says('Prompt paused'), `${label}: the pause finishes before the newer play`);
        check(await within(15000, async () => await page.evaluate(() => window.__cn1Media.refused) === 2),
          `${label}: the newer play was refused as well`);
        await page.waitForTimeout(1500);
        await press('Play Now');
        check(await says('Replay true'), `${label}: the newer play has a prompt that works`);
        check(await within(10000, async () => !await find('Play Now')), `${label}: and no prompt comes back`);
      } else if (blocked === 'toggleprompt') {
        check(await says('Toggle true'), `${label}: play, pause, play ends up playing`);
        check(await says('Toggle paused true'), `${label}: and can still be paused`);
      } else {
        check(await says('Prompt paused'), `${label}: a pause made while the prompt is up finishes unanswered`);
        // The form under the sheet takes no press until the sheet has gone.
        check(await within(10000, async () => !await find('Play Now')), `${label}: the prompt closes`);
        await page.waitForTimeout(500);
        await press('Resume tone');
        check(await says('Tone resumed true'), `${label}: the media still plays afterwards`);
      }
    } else {
      await press('Play clip');
      check(await says('Clip completed'), `${label}: a clip plays and completes`);
      check((await page.evaluate(() => window.__cn1Media.ended)) === 1, `${label}: an element on the page played it`);
      await press('Hold tone');
      check(await says('Tone true'), `${label}: playAsync() reports that it plays`);
      await press('Release tone');
      check(await says('Tone paused true'), `${label}: pauseAsync() reports that it stopped`);
      await press('Toggle tone');
      check(await says('Toggle true'), `${label}: play, pause, play ends up playing`);
      check(await says('Toggle paused true'), `${label}: and can still be paused`);
      await press('Drop tone');
      check(await says('Drop settled'), `${label}: a pause cut short by cleanup() still settles`);
      from = logs.length;
      await press('Play clip');
      check(await says('Clip completed'), `${label}: a clip plays on the element cleanup() gave back`);
      await press('Bad clip');
      check(await says('Broken refused'), `${label}: a broken clip is an IOException`);
      // Web Audio: a SoundPool, and the output of the audio graph. What the page was asked to play
      // is watched here, because a pool that fell back to media elements would sound as well.
      const heardBy = () => page.evaluate(() => window.__cn1Audio.splice(0));
      await heardBy();
      await press('Play effects');
      check(await says('Effects true true true -1'), `${label}: a pool plays as many voices as it has`);
      check(await says('Bad effect refused'), `${label}: a broken effect is an IOException`);
      check(await says('Effect ended true'), `${label}: the end of an effect is reported`);
      const effects = await heardBy();
      // The first is played twice, the second until it is stopped.
      check(effects.length === 3 && effects.every((e) => e.ended && e.loudest > 0.2),
        `${label}: the page played the effects`, JSON.stringify(effects));
      check(effects.filter((e) => e.loop).length === 1 && effects.filter((e) => e.rate === 2).length === 1,
        `${label}: with their rate and loop`, JSON.stringify(effects));
      await press('Play graph');
      check(await says('Graph ended'), `${label}: an audio graph plays to its end`);
      await within(5000, () => page.evaluate(() => window.__cn1Audio.every((b) => b.ended)));
      const blocks = await heardBy();
      check(blocks.every((b) => b.ended), `${label}: closing the context at the end cuts nothing off`,
        `${blocks.filter((b) => !b.ended).length} of ${blocks.length} blocks`);
      const loud = blocks.filter((b) => b.loudest > 0).reduce((n, b) => n + b.sound, 0);
      // The least the output hands over is 128 samples, 2.7 ms: missing the last of them has to show.
      check(Math.abs(loud - 0.3) < 0.0015, `${label}: the page played all of the graph's sound`, `${loud} of 0.3 s`);
      // The tone peaks at 8000 of 32768. A length alone would accept what nobody can hear.
      const peak = Math.max(...blocks.map((b) => b.loudest));
      check(peak > 0.2 && peak < 0.3, `${label}: as loud as it was made`, `a peak of ${peak}`);
      const gaps = blocks.filter((b, i) => i > 0 && Math.abs(b.when - blocks[i - 1].when - blocks[i - 1].seconds) > 0.001).length;
      check(gaps <= 1, `${label}: its blocks join`, `${gaps} gaps in ${blocks.length} blocks`);
    }
    // One answer for each question, and before the next question.
    const told = { autoplay: ['asked', true], toggleprompt: ['asked', true], replayprompt: ['asked', false, 'asked', true],
      pauseprompt: ['asked', false], pausepromptnow: ['asked', false] }[blocked] || [];
    const heard = async () => JSON.stringify(await page.evaluate(() => window.__cn1Media.told));
    check(await within(5000, async () => await heard() === JSON.stringify(told)),
      `${label}: the page hears when a prompt opens and closes`, await heard());
    check((await page.evaluate(() => window.__cn1Media.silent)) === 0, `${label}: nothing played muted or at no volume`);
    // A MEDIA line is the app reporting an answer, such as a play the pause called off.
    const errors = logs.filter((l) => !l.includes('MEDIA: ') && /is not a function|is not defined|Exception/.test(l));
    check(errors.length === 0, `${label}: no script error while playing`, errors.length ? errors[0].slice(0, 200) : '');
    await page.screenshot({ path: path.join(outDir, `${name}-media${blocked ? `-${blocked}` : ''}.png`) });
  } finally {
    fs.writeFileSync(path.join(outDir, `${name}-media${blocked ? `-${blocked}` : ''}.log`), logs.join('\n'));
    await browser.close();
  }
}

async function desktop(name, browserType) {
  const browser = await browserType.launch();
  try {
    // Dialog first, on a fresh page: the wheel below scrolls the button out of view.
    {
      const logs = [];
      const page = await browser.newPage({ viewport: { width: 1000, height: 450 } });
      await boot(page, logs);
      const corners = [[6, 440], [994, 440], [994, 70]];
      const before = await canvasPixels(page, corners);
      const button = await span(page, 'Hello World');
      await page.mouse.click(button.x, button.y);
      await page.waitForTimeout(2500);
      await page.screenshot({ path: path.join(outDir, `${name}-dialog.png`) });
      const after = await canvasPixels(page, corners);
      const painted = after.every((px) => px[3] === 255);
      const tinted = after.every((px, i) => px[3] === 255 && luminance(px) < luminance(before[i]) - 15);
      check(painted, `${name}: the form stays painted around a Dialog`,
        `alpha around the dialog: ${after.map((p) => p[3]).join(',')}`);
      check(tinted, `${name}: the form around a Dialog is tinted`,
        `luminance ${before.map(luminance).map(Math.round).join(',')} -> ${after.map(luminance).map(Math.round).join(',')}`);
      fs.writeFileSync(path.join(outDir, `${name}-dialog-console.txt`), logs.join('\n'));
      await page.close();
    }
    {
      const logs = [];
      const page = await browser.newPage({ viewport: { width: 1000, height: 450 } });
      await boot(page, logs);
      const title = await span(page, 'Hi World');
      const toolbarBottom = Math.max(20, Math.floor(title.bottom));
      const a = await page.screenshot({ path: path.join(outDir, `${name}-scroll-0.png`) });
      await watchReadbacks(page);
      await page.mouse.move(500, 300);
      for (let i = 0; i < 8; i++) { await page.mouse.wheel(0, 120); await page.waitForTimeout(120); }
      await page.waitForTimeout(1500);
      await checkNoReadbacks(page, `${name}: the wheel`);
      const b = await page.screenshot({ path: path.join(outDir, `${name}-scroll-1.png`) });
      const toolbarDiff = await diffFraction(page, a, b, [0, toolbarBottom]);
      const contentDiff = await diffFraction(page, a, b, [toolbarBottom + 20, 440]);
      check(toolbarDiff < 0.01, `${name}: the Toolbar stays put while the content scrolls`,
        `${(toolbarDiff * 100).toFixed(2)}% of the toolbar band changed`);
      check(contentDiff > 0.05, `${name}: the wheel scrolls the content`,
        `${(contentDiff * 100).toFixed(2)}% of the content changed`);
      // Past the end of the page the wheel used to scroll the Form itself, leaving a blank band
      // in the form's background colour -- painted, just empty -- so this looks for text there.
      const content = await bandContent(page, b, [330, 440]);
      check(content > 0.01, `${name}: the bottom of the page still shows content after scrolling`,
        `${(content * 100).toFixed(2)}% of the bottom band is not background`);
      fs.writeFileSync(path.join(outDir, `${name}-scroll-console.txt`), logs.join('\n'));
      await page.close();
    }
    {
      // A mouse drag scrolls too. The move listeners were registered in a way the worker
      // bridge never delivered, so the press and release arrived and every move between them
      // was lost -- a drag moved nothing on any platform.
      const logs = [];
      const page = await browser.newPage({ viewport: { width: 1000, height: 450 } });
      await boot(page, logs);
      const title = await span(page, 'Hi World');
      const a = await page.screenshot();
      await watchReadbacks(page);
      await page.mouse.move(600, 400);
      await page.mouse.down();
      for (let i = 1; i <= 15; i++) { await page.mouse.move(600, 400 - i * 15); await page.waitForTimeout(20); }
      await page.mouse.up();
      await page.waitForTimeout(1500);
      const b = await page.screenshot({ path: path.join(outDir, `${name}-drag.png`) });
      const moved = await diffFraction(page, a, b, [Math.floor(title.bottom) + 20, 440]);
      check(moved > 0.05, `${name}: a mouse drag scrolls the content`, `${(moved * 100).toFixed(2)}% changed`);
      // More presses from the same point: the first one of a page never probed (see the
      // phone swipe).
      for (let k = 0; k < 2; k++) {
        await page.mouse.move(600, 400);
        await page.mouse.down();
        for (let i = 1; i <= 15; i++) { await page.mouse.move(600, 400 - i * 15); await page.waitForTimeout(20); }
        await page.mouse.up();
        await page.waitForTimeout(1000);
      }
      await checkNoReadbacks(page, `${name}: three mouse drags`);
      fs.writeFileSync(path.join(outDir, `${name}-drag-console.txt`), logs.join('\n'));
      await page.close();
    }
    {
      const page = await browser.newPage({ viewport: { width: 1000, height: 450 } });
      await picker(name, page, (x, y) => page.mouse.click(x, y));
      await page.close();
    }
    {
      const page = await browser.newPage({ viewport: { width: 1000, height: 450 } });
      await comboKeys(name, page);
      await page.close();
    }
  } finally {
    await browser.close();
  }
}

// An iPhone or iPad is told apart by its user agent, and the branches that takes are ones no
// other device runs. One of them asked the document a question on every pointer press, from
// the worker, which has no document: the press threw "document is not defined" and nothing on
// the page could be tapped or clicked. Chromium wearing an iPhone's user agent takes the same
// branches, which is enough to catch that; it says nothing about Safari's own behaviour.
async function iosUserAgent() {
  const browser = await chromium.launch();
  try {
    const context = await browser.newContext({ ...devices['iPhone 13'] });
    const inputs = [
      ['a tap', (page, x, y) => page.touchscreen.tap(x, y)],
      // A trackpad or mouse attached to an iPad, and "Request Desktop Website" in reverse.
      ['a mouse click', (page, x, y) => page.mouse.click(x, y)]
    ];
    for (const [what, press] of inputs) {
      const logs = [];
      const page = await context.newPage();
      await boot(page, logs);
      const vp = page.viewportSize();
      const before = await canvasPixels(page, [[6, vp.height - 6]]);
      const button = await span(page, 'Hello World');
      await press(page, Math.round(button.x), Math.round(button.y));
      await page.waitForTimeout(2500);
      const slug = what.replace(/[^a-z]+/g, '-');
      await page.screenshot({ path: path.join(outDir, `ios-user-agent-${slug}.png`) });
      const after = await canvasPixels(page, [[6, vp.height - 6]]);
      const errors = logs.filter((l) => /is not defined|Exception/.test(l));
      check(luminance(after[0]) < luminance(before[0]) - 15 && after[0][3] === 255,
        `iOS user agent: ${what} on a button fires it`,
        `corner luminance ${Math.round(luminance(before[0]))} -> ${Math.round(luminance(after[0]))}`);
      check(errors.length === 0, `iOS user agent: ${what} raises no error`, errors.length ? errors[0].slice(0, 200) : '');
      fs.writeFileSync(path.join(outDir, `ios-user-agent-${slug}-console.txt`), logs.join('\n'));
      await page.close();
    }
  } finally {
    await browser.close();
  }
}

async function phone() {
  const browser = await chromium.launch();
  try {
    const context = await browser.newContext({ ...devices['Pixel 7'] });
    {
      const logs = [];
      const page = await context.newPage();
      await boot(page, logs);
      const vp = page.viewportSize();
      const title = await span(page, 'Hi World');
      const band = [Math.floor(title.bottom) + 30, vp.height - 10];
      const a = await page.screenshot({ path: path.join(outDir, 'phone-swipe-0.png') });
      const cdp = await context.newCDPSession(page);
      await watchReadbacks(page);
      const x = Math.round(vp.width / 2);
      const y0 = Math.round(vp.height * 0.8);
      const y1 = Math.round(vp.height * 0.3);
      await cdp.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x, y: y0 }] });
      for (let i = 1; i <= 15; i++) {
        await cdp.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: [{ x, y: Math.round(y0 + (y1 - y0) * i / 15) }] });
        await page.waitForTimeout(16);
      }
      await cdp.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
      await page.waitForTimeout(2000);
      const b = await page.screenshot({ path: path.join(outDir, 'phone-swipe-1.png') });
      const moved = await diffFraction(page, a, b, band);
      check(moved > 0.05, 'phone: a swipe scrolls the content', `${(moved * 100).toFixed(2)}% changed`);
      // More swipes from the same point: the probe never ran on the first press of a page,
      // and a single gesture passed with the read-back still in place (measured on #6123's
      // build: one read per press from the second on).
      for (let k = 0; k < 2; k++) {
        await cdp.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x, y: y0 }] });
        for (let i = 1; i <= 15; i++) {
          await cdp.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: [{ x, y: Math.round(y0 + (y1 - y0) * i / 15) }] });
          await page.waitForTimeout(16);
        }
        await cdp.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
        await page.waitForTimeout(1000);
      }
      await checkNoReadbacks(page, 'phone: three swipes');
      fs.writeFileSync(path.join(outDir, 'phone-swipe-console.txt'), logs.join('\n'));
      await page.close();
    }
    {
      const logs = [];
      const page = await context.newPage();
      await boot(page, logs);
      const vp = page.viewportSize();
      const title = await span(page, 'Hi World');
      const a = await page.screenshot();
      // The hamburger sits at the left end of the Toolbar, level with the title.
      await page.touchscreen.tap(22, Math.round(title.y));
      await page.waitForTimeout(2500);
      const b = await page.screenshot({ path: path.join(outDir, 'phone-menu.png') });
      const opened = await diffFraction(page, a, b, [title.bottom + 10, vp.height - 10]);
      check(opened > 0.2, 'phone: a tap on the hamburger opens the side menu', `${(opened * 100).toFixed(2)}% changed`);
      // The form's text beside the open menu is under the menu's shade. The DOM text layer
      // sits above the whole canvas, so any of the form's runs still in the DOM would float
      // over the shade, crisp and untinted; they have to be drawn on the canvas instead.
      const floating = await page.evaluate(() => Array.from(document.querySelectorAll('#cn1-text-layer span'))
        .filter((s) => { const r = s.getBoundingClientRect(); return r.width > 0 && r.right > window.innerWidth * 0.9
          && getComputedStyle(s).visibility !== 'hidden'; })
        .map((s) => s.textContent.slice(0, 20)));
      check(floating.length === 0, 'phone: the form\'s text stays under the side menu\'s shade',
        floating.length ? `DOM text over the shade: ${JSON.stringify(floating.slice(0, 5))}` : '');
      fs.writeFileSync(path.join(outDir, 'phone-menu-console.txt'), logs.join('\n'));
      await page.close();
    }
    {
      const logs = [];
      const page = await context.newPage();
      await boot(page, logs);
      const vp = page.viewportSize();
      const before = await canvasPixels(page, [[6, vp.height - 6]]);
      const button = await span(page, 'Hello World');
      await page.touchscreen.tap(Math.round(button.x), Math.round(button.y));
      await page.waitForTimeout(2500);
      await page.screenshot({ path: path.join(outDir, 'phone-dialog.png') });
      const after = await canvasPixels(page, [[6, vp.height - 6]]);
      check(luminance(after[0]) < luminance(before[0]) - 15 && after[0][3] === 255,
        'phone: a tap on a button fires it', `corner luminance ${Math.round(luminance(before[0]))} -> ${Math.round(luminance(after[0]))}`);
      fs.writeFileSync(path.join(outDir, 'phone-dialog-console.txt'), logs.join('\n'));
      await page.close();
    }
    {
      // A touch the browser cancels (palm rejection, focus loss) ends with touchcancel and no
      // touchend. It must not act as a release -- the button under the finger stays unfired --
      // but it must end the touch: left unanswered, the port kept the touch down and took every
      // later touch for an extra finger, so the tap below did nothing and touch input stayed dead.
      const logs = [];
      const page = await context.newPage();
      await boot(page, logs);
      const vp = page.viewportSize();
      const cdp = await context.newCDPSession(page);
      const button = await span(page, 'Hello World');
      const before = await canvasPixels(page, [[6, vp.height - 6]]);
      await cdp.send('Input.dispatchTouchEvent', { type: 'touchStart',
        touchPoints: [{ x: Math.round(button.x), y: Math.round(button.y) }] });
      await page.waitForTimeout(300);
      await cdp.send('Input.dispatchTouchEvent', { type: 'touchCancel', touchPoints: [] });
      await page.waitForTimeout(2500);
      const cancelled = await canvasPixels(page, [[6, vp.height - 6]]);
      check(Math.abs(luminance(cancelled[0]) - luminance(before[0])) < 15,
        'phone: a cancelled touch does not fire what it was pressing', `corner luminance ${Math.round(luminance(before[0]))} -> ${Math.round(luminance(cancelled[0]))}`);
      await page.touchscreen.tap(Math.round(button.x), Math.round(button.y));
      await page.waitForTimeout(2500);
      const after = await canvasPixels(page, [[6, vp.height - 6]]);
      check(luminance(after[0]) < luminance(before[0]) - 15 && after[0][3] === 255,
        'phone: a tap after a cancelled touch still fires', `corner luminance ${Math.round(luminance(before[0]))} -> ${Math.round(luminance(after[0]))}`);
      fs.writeFileSync(path.join(outDir, 'phone-cancel-console.txt'), logs.join('\n'));
      await page.close();
    }
    {
      const page = await context.newPage();
      await picker('phone', page, (x, y) => page.touchscreen.tap(x, y));
      await page.close();
    }
  } finally {
    await browser.close();
  }
}

try {
  const types = { chromium, firefox, webkit };
  for (const name of desktopBrowsers) {
    if (!types[name]) { check(false, `unknown browser ${name}`); continue; }
    if (wanted('desktop')) await desktop(name, types[name]);
    if (wanted('media')) {
      await Promise.all([media(name, types[name], ''), media(name, types[name], 'autoplay'),
        media(name, types[name], 'pauseprompt'), media(name, types[name], 'toggleprompt'), media(name, types[name], 'pausepromptnow'),
        media(name, types[name], 'replayprompt')]);
    }
  }
  if (wanted('phone')) await phone();
  if (wanted('ios')) await iosUserAgent();
} catch (err) {
  check(false, 'the run completed', err && err.stack ? err.stack : String(err));
} finally {
  server.close();
}

if (failures.length) {
  console.error(`\n${failures.length} check(s) failed; screenshots and console logs are in ${outDir}`);
  process.exit(1);
}
console.log('\nAll composited rendering and input checks passed.');
