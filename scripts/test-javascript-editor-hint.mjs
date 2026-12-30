// The hint and the letters of a text field when the worker is late, the loading screen, and a
// storage that is full.
// Run against scripts/build-javascript-selection-fixture.sh's output:
//   node scripts/test-javascript-editor-hint.mjs <dist> [artifacts-dir]
// NODE_PATH may point to an existing Playwright installation; CN1_JS_CHROME names a Chrome to
// use instead of Playwright's own; CN1_JS_BROWSERS is a comma separated list of engines.
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const playwright = createRequire(import.meta.url)('playwright');
const root = path.resolve(process.argv[2]);
const artifacts = path.resolve(process.argv[3] || 'artifacts/javascript-editor-hint');
fs.mkdirSync(artifacts, { recursive: true });
const types = { '.js': 'text/javascript', '.html': 'text/html', '.css': 'text/css' };
const server = http.createServer((req, res) => {
  const name = req.url.split('?')[0];
  const file = path.resolve(root, '.' + (name === '/' ? '/index.html' : name));
  if (!file.startsWith(root + path.sep)) { res.writeHead(403).end(); return; }
  fs.readFile(file, (error, data) => {
    res.writeHead(error ? 404 : 200, { 'Content-Type': types[path.extname(file)] || 'application/octet-stream' });
    res.end(error ? 'Not found' : data);
  });
});
await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
const base = `http://127.0.0.1:${server.address().port}/`;

const failures = [];
async function check(name, body) {
  try {
    await body();
    console.log('PASS', name);
  } catch (e) {
    failures.push(name);
    console.log('FAIL', name + ':', String(e.message).split('\n').slice(0, 6).join(' '));
  }
}

await check('a write meets what was typed meanwhile', async () => {
  const source = fs.readFileSync(new URL('../vm/ByteCodeTranslator/src/javascript/browser_bridge.js', import.meta.url), 'utf8');
  const code = source.match(/ {2}function replaceEditorValue[\s\S]*?\n {2}}\n/)[0];
  const replace = new Function('global', code + 'return replaceEditorValue;')({ Event: class {} });
  const after = (current, known, value, rewrite, maxLength = -1) => {
    const el = { value: current, maxLength, dispatchEvent() {} };
    replace(el, known, value, rewrite);
    return el.value;
  };
  assert.equal(after('yogaa', 'yoga', 'YOGA', true), 'YOGAa');
  assert.equal(after('12345', '1234', '12-34', true, 5), '12-34');
  assert.equal(after('123456', '1234', '12-34', true, 6), '12-345');
  assert.equal(after('hell', 'hello', 'HELLO', true), 'hell');
  // A text the app sets by itself, while a browser fills the form in or somebody types.
  assert.equal(after('me@x.com', '', 'me@x.com', false), 'me@x.com');
  assert.equal(after('J', '', 'John', false), 'John');
  assert.equal(after('hell', 'hello', '', false), '');
});

for (const engine of (process.env.CN1_JS_BROWSERS || 'chromium').split(',')) {
  const browser = await playwright[engine].launch({ headless: true,
    ...(engine === 'chromium' ? { args: ['--js-flags=--expose-gc'] } : {}),
    ...(engine === 'chromium' && process.env.CN1_JS_CHROME ? { executablePath: process.env.CN1_JS_CHROME } : {}) });
  const reader = await browser.newPage();
  // The page says it has started a moment before its buttons are there.
  const press = (page, name) => page.waitForFunction(name => {
    const button = [...document.querySelectorAll('#cn1-accessibility-tree [role="button"]')]
      .find(el => el.getAttribute('aria-label') === name);
    if (button) button.click();
    return !!button;
  }, name);
  // Counts pixels that are clearly red, and says where they are. Only hints are red.
  async function red(png) {
    return reader.evaluate(async data => {
      const image = new Image();
      image.src = 'data:image/png;base64,' + data;
      await image.decode();
      const canvas = document.createElement('canvas');
      canvas.width = image.width; canvas.height = image.height;
      const context = canvas.getContext('2d');
      context.drawImage(image, 0, 0);
      const pixels = context.getImageData(0, 0, canvas.width, canvas.height).data;
      let count = 0, left = canvas.width, right = 0;
      for (let i = 0; i < pixels.length; i += 4) {
        if (pixels[i] > 150 && pixels[i + 1] < 110 && pixels[i + 2] < 110) {
          count++;
          const x = i / 4 % canvas.width;
          left = Math.min(left, x); right = Math.max(right, x);
        }
      }
      return { count, left, right, width: canvas.width };
    }, png.toString('base64'));
  }

  async function green(png) {
    return reader.evaluate(async data => {
      const image = new Image();
      image.src = 'data:image/png;base64,' + data;
      await image.decode();
      const canvas = document.createElement('canvas');
      canvas.width = image.width; canvas.height = image.height;
      const context = canvas.getContext('2d');
      context.drawImage(image, 0, 0);
      const pixels = context.getImageData(0, 0, canvas.width, canvas.height).data;
      let count = 0;
      for (let i = 0; i < pixels.length; i += 4) {
        if (pixels[i] < 80 && pixels[i + 1] > 200 && pixels[i + 2] < 80) {
          count++;
        }
      }
      return count;
    }, png.toString('base64'));
  }

  for (const selection of ['on', 'off']) {
    const legacy = selection === 'off';
    const label = engine + (legacy ? ' (editor on demand)' : ' (persistent editor)');
    async function open() {
      const page = await (await browser.newContext({ viewport: { width: 700, height: 900 } })).newPage();
      // __lag holds back what the page tells the worker and what the worker tells the page, as
      // when either is busy with something else. The order of messages stays what it was.
      await page.addInitScript(() => {
        window.__lag = 0;
        const Native = window.Worker;
        window.Worker = class extends Native {
          postMessage(...args) {
            if (window.__lag) setTimeout(() => super.postMessage(...args), window.__lag);
            else super.postMessage(...args);
          }
          set onmessage(handler) {
            super.onmessage = event => {
              if (window.__lag) setTimeout(() => handler.call(this, event), window.__lag);
              else handler.call(this, event);
            };
          }
        };
      });
      await page.goto(base + '?review=editorhint' + (legacy ? '&selection=off' : ''));
      await page.waitForFunction(() => !document.getElementById('cn1-splash'), null, { timeout: 60000 });
      // The fields come a moment after the page, in the page itself or as their accessible twins.
      await page.waitForFunction(() => document.querySelector(
        '.cn1-selection-editor, #cn1-accessibility-tree [role="textbox"]'), null, { timeout: 60000 });
      await page.waitForTimeout(700);
      return page;
    }
    const box = (page, name) => page.evaluate(name => {
      const el = document.querySelector(`.cn1-selection-editor[name="${name}"]`)
        // The editor on demand has no element before it is asked for; the fixture's order tells
        // the accessible twins apart.
        || [...document.querySelectorAll('#cn1-accessibility-tree [role="textbox"]')]
          [['words', 'hintPlain', 'hintIcon', 'hintIconOnly', 'hintArea', 'hintRtl', 'hintPadded', 'upper'].indexOf(name)];
      if (!el) throw new Error('no field ' + name);
      const r = el.getBoundingClientRect();
      return { x: Math.floor(r.x), y: Math.floor(r.y), width: Math.ceil(r.width), height: Math.ceil(r.height) };
    }, name);
    async function focusField(page, name) {
      const clip = await box(page, name);
      await page.mouse.click(clip.x + clip.width / 2, clip.y + clip.height / 2);
      await page.waitForFunction(() => /^(INPUT|TEXTAREA)$/.test(document.activeElement?.tagName));
      await page.waitForTimeout(500);
      return clip;
    }
    const value = page => page.evaluate(() => document.activeElement.value);

    for (const name of ['hintPlain', 'hintIcon', 'hintIconOnly', 'hintArea', 'hintRtl', 'hintPadded']) {
      await check(`${label} ${name}: the first letter takes the hint away while the worker is late`, async () => {
        const page = await open();
        const clip = await box(page, name);
        const shot = async stage => page.screenshot({ clip, caret: 'hide',
          path: `${artifacts}/${engine}-${selection}-${name}-${stage}.png` });
        const before = await red(await shot('before'));
        assert.ok(before.count > 20, 'the unfocused field shows its hint');
        await focusField(page, name);
        const focused = await red(await shot('focused'));
        assert.ok(focused.count > 20, 'the focused field shows its hint');
        assert.ok(Math.abs(focused.left - before.left) <= 2 && Math.abs(focused.right - before.right) <= 2,
          'and at the same place: ' + JSON.stringify([before, focused]));
        if (name === 'hintRtl') assert.ok(before.right > before.width * 0.8, 'at the right edge');
        await page.evaluate(() => { window.__lag = 1500; });
        await page.keyboard.type('y');
        assert.equal((await red(await shot('typed'))).count, 0, 'no hint under the typed letter');
        await page.keyboard.press('Backspace');
        const cleared = await red(await shot('cleared'));
        assert.ok(cleared.count > 20, 'an emptied field shows it again at once');
        await page.context().close();
      });
    }

    await check(`${label}: a hint follows its text and colour while it is shown`, async () => {
      const page = await open();
      await focusField(page, 'hintPlain');
      await press(page, 'Change hint');
      await page.waitForFunction(() => [...document.querySelectorAll('input')]
        .some(el => el.placeholder === 'Find a teacher'
          && getComputedStyle(el, '::placeholder').color === 'rgb(204, 0, 0)'), null, { timeout: 5000 });
      await page.context().close();
    });

    await check(`${label}: no letter is lost, whichever side is late`, async () => {
      for (const lag of [0, 30, 120, 400]) {
        for (const name of legacy ? ['hintPlain', 'hintArea'] : ['hintPlain', 'hintArea', 'upper']) {
          const page = await open();
          await focusField(page, name);
          await page.evaluate(lag => { window.__lag = lag; }, lag);
          await page.keyboard.type('yogayogayoga', { delay: 35 });
          assert.equal((await value(page)).toLowerCase(), 'yogayogayoga', `${name} at ${lag} ms`);
          const expected = name === 'upper' ? 'YOGAYOGAYOGA' : 'yogayogayoga';
          await page.waitForFunction(expected => document.activeElement.value === expected, expected,
            { timeout: 5000 + lag * 100 }).catch(async () => {
            assert.equal(await value(page), expected, `${name} at ${lag} ms`);
          });
          // The last of the messages under way when the letters were there must not undo them.
          await page.waitForTimeout(500 + lag * 6);
          assert.equal(await value(page), expected, `${name} at ${lag} ms, settled`);
          await page.evaluate(() => { window.__lag = 0; });
          // The editor on demand hands its text over when editing ends.
          if (legacy) { await page.context().close(); continue; }
          await press(page, 'Report models');
          await page.waitForFunction(() => document.documentElement.innerHTML.includes('Models '));
          const models = await page.evaluate(() => document.documentElement.innerHTML.match(/Models [^.]*\./)[0]);
          assert.ok(models.includes(expected), `the model of ${name} at ${lag} ms: ${models}`);
          await page.context().close();
        }
      }
    });
    if (!legacy) {
      // The elements that show text step back when the page gets a frame of its own. What they
      // showed has to be painted at that moment, though nothing about it has changed.
      await check(`${label}: a text is still there when the page gets a frame`, async () => {
        const page = await open();
        const clips = [await box(page, 'words'), await box(page, 'hintPlain')];
        const seen = async when => {
          for (const clip of clips) {
            const { count } = await red(await page.screenshot({ clip, path: `${artifacts}/${engine}-frame.png` }));
            assert.ok(count > 20, `${when} the frame, at ${clip.y}: ${count}`);
          }
        };
        await seen('before');
        await press(page, 'Add a frame');
        await page.waitForFunction(() => document.querySelector('iframe'));
        await page.waitForTimeout(1500);
        await seen('after');
        await press(page, 'Add a frame');
        await page.waitForFunction(() => !document.querySelector('iframe'));
        await page.waitForFunction(() => document.querySelector('iframe'));
        await page.waitForTimeout(1500);
        await seen('after another');
        await page.context().close();
      });
      await check(`${label}: a canvas readback contains the hint of an empty field, once`, async () => {
        const page = await open();
        const clip = await box(page, 'hintPlain');
        const before = await red(await page.screenshot({ clip }));
        await press(page, 'Read back');
        await page.waitForFunction(() => /Red pixels \d+/.test(document.body.innerText)
          || [...document.querySelectorAll('[aria-label]')].some(el => /Red pixels \d+/.test(el.getAttribute('aria-label'))));
        const count = await page.evaluate(() => Number((document.body.innerText + [...document.querySelectorAll('[aria-label]')]
          .map(el => el.getAttribute('aria-label')).join()).match(/Red pixels (\d+)/)[1]));
        assert.ok(count > 20, 'red pixels in the image: ' + count);
        await page.waitForTimeout(500);
        const moved = await box(page, 'hintPlain');
        const after = await red(await page.screenshot({ clip: moved, path: `${artifacts}/${engine}-readback.png` }));
        assert.ok(after.count > 20 && after.count < before.count * 1.5, JSON.stringify([before, after]));
        await page.context().close();
      });
    }
  }

  await check(`${engine}: the loading screen never takes a click and is gone after its fade`, async () => {
    const page = await browser.newPage();
    await page.route('**/translated_app*.js*', route => route.abort());
    await page.goto(base, { waitUntil: 'domcontentloaded' });
    const state = await page.evaluate(() => {
      const splash = document.getElementById('cn1-splash');
      return { text: splash.innerText.trim(), under: document.elementFromPoint(innerWidth / 2, innerHeight / 2).id,
        busy: splash.querySelector('[role="progressbar"]').getAttribute('aria-label') };
    });
    assert.ok(!/Loading/.test(state.text), state.text);
    assert.equal(state.busy, 'Loading application');
    assert.ok(!/splash/.test(state.under), state.under);
    await page.close();
    // A server's own logo, name and accent, and a logo that is not there.
    for (const [logo, kept] of [['brand.svg', true], ['missing.png', false]]) {
      const custom = await browser.newPage();
      const fill = (html, marker, value) => {
        const parts = html.split(new RegExp(`<!--/?${marker}-->`));
        assert.equal(parts.length, 3, marker);
        return parts[0] + value + parts[2];
      };
      await custom.route('**/brand.svg', route => route.fulfill({ contentType: 'image/svg+xml',
        body: '<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10"><rect width="10" height="10"/></svg>' }));
      await custom.route('**/browser_bridge.js', route => route.abort());
      let html = fs.readFileSync(path.join(root, 'index.html'), 'utf8');
      html = fill(html, 'cn1-splash-logo', `<img class="cn1-splash-logo" src="${logo}" alt="">`);
      html = fill(html, 'cn1-splash-name', '<p class="cn1-splash-name">Studio</p>');
      html = fill(html, 'cn1-splash-custom', '<style>:root:root{--cn1-splash-accent:#e91e63}</style>');
      await custom.route(base + 'studio', route => route.fulfill({ contentType: 'text/html', body: html }));
      await custom.goto(base + 'studio');
      await custom.waitForTimeout(700);
      const look = await custom.evaluate(() => ({ logo: !!document.querySelector('.cn1-splash-logo'),
        name: document.querySelector('.cn1-splash-name').innerText,
        accent: getComputedStyle(document.querySelector('.cn1-splash-pulse'), '::after').borderTopColor }));
      assert.deepEqual(look, { logo: kept, name: 'Studio', accent: 'rgb(233, 30, 99)' });
      await custom.screenshot({ path: `${artifacts}/${engine}-splash-${logo.split('.')[0]}.png` });
      await custom.close();
    }
    const started = await browser.newPage();
    await started.goto(base + '?review=editorhint');
    await started.waitForSelector('html[data-cn1-started]', { state: 'attached', timeout: 60000 });
    await started.waitForFunction(() => !document.getElementById('cn1-splash'), null, { timeout: 1000 });
    await started.close();
  });
  await check(`${engine}: a write that finds the storage full leaves what was stored`, async () => {
    const context = await browser.newContext(), page = await context.newPage();
    const says = text => page.waitForFunction(t => document.body.innerText.includes(t)
      || [...document.querySelectorAll('[aria-label]')].some(el => el.getAttribute('aria-label').includes(t)), text);
    await page.goto(base + '?review=storage');
    await page.waitForSelector('html[data-cn1-started]', { state: 'attached', timeout: 60000 });
    await press(page, 'Store a little');
    await says('Stored true');
    await page.evaluate(() => {
      for (let size = 1 << 20, i = 0; size > 1000; i++) {
        try { localStorage.setItem('filler' + i, 'x'.repeat(size)); } catch (e) { size >>= 1; }
      }
    });
    await press(page, 'Store a lot');
    await says('Stored false, kept a little');
    await context.close();
  });
  await check(`${engine}: a picture drawn into another one is there when that is shown much later`, async () => {
    const context = await browser.newContext(), page = await context.newPage();
    await page.goto(base + '?review=composed');
    await page.waitForSelector('html[data-cn1-started]', { state: 'attached', timeout: 60000 });
    // Each step is over before the next: a slow machine must not be taken for a lost picture.
    const says = text => page.waitForFunction(text => [...document.querySelectorAll('#cn1-accessibility-tree *')]
      .some(el => el.getAttribute('aria-label') === text || el.textContent === text), text, { timeout: 60000 });
    await press(page, 'Compose');
    await says('Composed');
    // Have the browser collect the pictures nobody holds. Chromium can be told to. Firefox can
    // only be left garbage, so there this shows that the picture is right, not that it was held.
    for (let i = 1; i <= 4; i++) {
      await press(page, 'Litter');
      await says('Littered ' + i);
      if (engine === 'chromium') {
        assert.ok(page.workers().length > 0);
        for (const worker of page.workers()) {
          assert.equal(await worker.evaluate(() => (typeof gc === 'function' && gc(), typeof gc)), 'function');
        }
      }
      await page.waitForTimeout(200);
    }
    await press(page, 'Show');
    await says('Shown');
    let seen = 0;
    for (let i = 0; i < 40 && seen < 19000; i++) {
      await page.waitForTimeout(250);
      seen = await green(await page.screenshot({ path: `${artifacts}/${engine}-composed.png` }));
    }
    assert.ok(seen >= 19000, 'a picture is missing: ' + seen);
    await context.close();
  });
  await check(`${engine}: a hint is painted again when its font arrives`, async () => {
    const shots = [];
    for (const late of [0, 4000]) {
      const context = await browser.newContext(), page = await context.newPage();
      await page.route('**/Handlee-Regular.ttf*', async route => {
        await new Promise(resolve => setTimeout(resolve, late));
        await route.continue();
      });
      const font = page.waitForResponse(r => r.url().includes('Handlee-Regular.ttf') && r.ok());
      await page.goto(base + '?review=hintfont');
      const field = page.locator('.cn1-selection-editor[name="hintLettered"]');
      await field.waitFor({ state: 'attached', timeout: 60000 });
      await font;
      await page.waitForTimeout(1500);
      shots.push(await page.screenshot({ clip: await field.boundingBox(), caret: 'hide',
        path: `${artifacts}/${engine}-hintfont-${late}.png` }));
      await context.close();
    }
    assert.ok(shots[0].equals(shots[1]), 'the hint kept the font it had before its own arrived');
  });
  await check(`${engine}: an Enter whose release is never heard costs the next one nothing`, async () => {
    const context = await browser.newContext(), page = await context.newPage();
    const editing = yes => page.waitForFunction(yes => /INPUT|TEXTAREA/.test(document.activeElement.tagName) === yes, yes);
    await page.goto(base + '?review=grid');
    await page.waitForSelector('html[data-cn1-started]', { state: 'attached', timeout: 60000 });
    await press(page, 'Edit the name');
    await editing(true);
    // Pressed, and never let go as far as the page can tell.
    await page.evaluate(() => document.activeElement.dispatchEvent(Object.defineProperty(
      new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', bubbles: true, cancelable: true }), 'keyCode', { value: 13 })));
    await editing(false);
    await page.waitForTimeout(1500);
    await editing(false);
    // The next one opens the cell again, as Enter does in a grid.
    await page.keyboard.press('Enter');
    await editing(true);
    await context.close();
  });
  await check(`${engine}: Enter ends the edit of a grid cell and does not open it again`, async () => {
    const context = await browser.newContext(), page = await context.newPage();
    await page.goto(base + '?review=grid');
    await page.waitForSelector('html[data-cn1-started]', { state: 'attached', timeout: 60000 });
    await press(page, 'Edit the name');
    await page.waitForFunction(() => /INPUT|TEXTAREA/.test(document.activeElement.tagName) && document.activeElement.value === 'Anna');
    await page.keyboard.press('End');
    await page.keyboard.type(' Lee', { delay: 40 });
    await page.keyboard.press('Enter');
    // Longer than it takes the framework to repeat a key it was never told is up again.
    await page.waitForTimeout(2000);
    await press(page, 'Tell');
    await page.waitForFunction(() => [...document.querySelectorAll('[aria-label]')].some(el => el.getAttribute('aria-label').includes('Name Anna Lee, editing false')));
    await context.close();
  });
  await browser.close();
}
server.close();
if (failures.length) {
  console.error(failures.length + ' failed');
  process.exit(1);
}
