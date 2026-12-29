// Typing into the text fields of an application in the browser: fast typing, leaving a field, and
// touch.
// Run against scripts/build-javascript-selection-fixture.sh's output:
//   node scripts/test-javascript-field-editing.mjs <dist>
// NODE_PATH may point to an existing Playwright installation; CN1_JS_CHROME names a Chrome to
// use instead of Playwright's own; CN1_JS_BROWSERS is a comma separated list of engines.
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const playwright = createRequire(import.meta.url)('playwright');
const root = path.resolve(process.argv[2]);
const types = { '.js': 'text/javascript', '.html': 'text/html', '.css': 'text/css' };
// Lets a test pause the threads of the worker. What arrives meanwhile waits in its order, as it
// does behind the work of a busy worker.
function pausable(runtime) {
  const drain = /\n  drain\(\) \{\n/;
  assert.match(runtime, drain, 'the scheduler of parparvm_runtime.js has changed');
  return `self.addEventListener('message', event => {
  if (!event.data || event.data.cn1TestPause === undefined) return;
  event.stopImmediatePropagation();
  self.cn1TestPaused = event.data.cn1TestPause;
  if (!self.cn1TestPaused) self.cn1TestScheduler.drain();
});
` + runtime.replace(drain, match => match + '    self.cn1TestScheduler = this;\n    if (self.cn1TestPaused) return;\n');
}
const server = http.createServer((req, res) => {
  const name = req.url.split('?')[0];
  const file = path.resolve(root, '.' + (name === '/' ? '/index.html' : name));
  if (!file.startsWith(root + path.sep)) { res.writeHead(403).end(); return; }
  fs.readFile(file, (error, data) => {
    res.writeHead(error ? 404 : 200, { 'Content-Type': types[path.extname(file)] || 'application/octet-stream' });
    res.end(error ? 'Not found' : name === '/parparvm_runtime.js' ? pausable(String(data)) : data);
  });
});
await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
const base = `http://127.0.0.1:${server.address().port}/?review=fieldediting&selection=off`;

const failures = [];
async function run(browser, label, options, cases) {
  await Promise.all(cases.map(async ([name, body]) => {
    const context = await browser.newContext(options);
    try {
      const page = await context.newPage();
      page.setDefaultTimeout(15000);
      // __lag holds back what the page and the worker tell each other, as when either is busy.
      // __held, while it is an array, collects what the worker says until releaseWorker().
      // __focused records the element focused while a touch is still being delivered: the only
      // moment at which Safari on a phone opens the keyboard.
      await page.addInitScript(() => {
        window.__lag = 0;
        window.__held = null;
        window.__focused = [];
        const Native = window.Worker;
        window.Worker = class extends Native {
          constructor(...args) { super(...args); window.__worker = this; }
          postMessage(...args) {
            if (window.__lag) setTimeout(() => super.postMessage(...args), window.__lag);
            else super.postMessage(...args);
          }
          set onmessage(handler) {
            super.onmessage = event => {
              if (window.__held) window.__held.push(() => handler.call(this, event));
              else if (window.__lag) setTimeout(() => handler.call(this, event), window.__lag);
              else handler.call(this, event);
            };
          }
        };
        let touching = false;
        window.addEventListener('touchend', () => {
          touching = true;
          setTimeout(() => { touching = false; }, 0);
        }, true);
        document.addEventListener('focusin', e => {
          if (touching) window.__focused.push(e.target.tagName);
        }, true);
      });
      await page.goto(base);
      await page.waitForFunction(() => !document.getElementById('cn1-splash'), null, { timeout: 60000 });
      // The splash goes before the worker has described the form, and a case can hold back what the
      // worker says from its first line on.
      await boxOf(page, 'textbox', LINES_DONE);
      await page.waitForTimeout(700);
      await body(page);
      console.log('PASS', label, name);
    } catch (e) {
      failures.push(label + ' ' + name);
      const line = /field-editing\.mjs:(\d+)/g, lines = [...String(e.stack).matchAll(line)].map(m => m[1]);
      console.log('FAIL', label, name + ':', String(e.message).split('\n').slice(0, 6).join(' '),
        lines.length ? 'at line ' + lines.join(', ') : '');
    } finally {
      await context.close();
    }
  }));
}

// The worker describes the form when it gets to it, which on a busy machine is after the splash went.
const boxOf = async (page, role, index) => (await page.waitForFunction(([role, index]) => {
  const el = [...document.querySelectorAll(`#cn1-accessibility-tree [role="${role}"]`)][index];
  const r = el && el.getBoundingClientRect();
  return r && r.width > 0 && { x: r.x + r.width / 2, y: r.y + r.height / 2 };
}, [role, index])).jsonValue();
const FIRST = 0, UPPER = 1, LINES = 2, LINES_DONE = 3;
const active = page => page.evaluate(() => {
  const el = document.activeElement;
  return el && el.classList.contains('cn1-edit-string') ? { value: el.value, tag: el.tagName } : null;
});
const editorOpen = page => page.waitForFunction(() =>
  document.activeElement && document.activeElement.classList.contains('cn1-edit-string'));
const releaseWorker = page => page.evaluate(() => {
  const held = window.__held;
  window.__held = null;
  held.forEach(deliver => deliver());
});
const press = (page, name) => page.waitForFunction(name => {
  const button = [...document.querySelectorAll('#cn1-accessibility-tree [role="button"]')]
    .find(el => el.getAttribute('aria-label').toLowerCase() === name.toLowerCase()); // Android's are capitals
  if (button) button.click();
  return !!button;
}, name);
const status = (page, text) => page.waitForFunction(text =>
  (document.getElementById('cn1-accessibility-tree').textContent
    + [...document.querySelectorAll('#cn1-accessibility-tree [aria-label]')]
      .map(el => el.getAttribute('aria-label')).join('\n')).includes(text), text, { timeout: 6000 })
  .catch(async () => { throw new Error('no "' + text + '" in ' + await page.evaluate(() =>
    [...document.querySelectorAll('#cn1-accessibility-tree [aria-label]')]
      .map(el => el.getAttribute('aria-label')).join(' / '))); });

const typing = open => [0, 40, 150].map(lag => ['fast typing keeps the field and every letter, lag ' + lag, async page => {
  await open(page, FIRST);
  await editorOpen(page);
  await page.evaluate(lag => { window.__lag = lag; }, lag);
  const text = 'the quick brown fox jumps over the lazy dog';
  await page.keyboard.type(text, { delay: 12 });
  await page.waitForTimeout(400 + lag * 8);
  assert.deepEqual(await active(page), { value: text, tag: 'INPUT' });
  await page.evaluate(() => { window.__lag = 0; });
  await press(page, 'Report fields');
  await status(page, 'First=' + text + ' ');
}]);

for (const engine of (process.env.CN1_JS_BROWSERS || 'chromium').split(',')) {
  const browser = await playwright[engine].launch({ headless: true,
    ...(engine === 'chromium' && process.env.CN1_JS_CHROME ? { executablePath: process.env.CN1_JS_CHROME } : {}) });
  const click = async (page, index) => {
    const p = await boxOf(page, 'textbox', index);
    await page.mouse.click(p.x, p.y);
  };
  await run(browser, engine, { viewport: { width: 700, height: 900 } }, [
    ...typing(click),
    ['a press right after a letter finds the letter, however busy the worker is', async page => {
      await click(page, FIRST);
      await editorOpen(page);
      await page.keyboard.type('de');
      await page.waitForTimeout(700);
      const pause = on => page.evaluate(on => window.__worker.postMessage({ cn1TestPause: on }), on);
      await pause(true);
      await page.keyboard.type('f');
      await press(page, 'Report fields');
      await page.waitForTimeout(100);
      await pause(false);
      await status(page, 'First=def ');
    }],
    ['a text the application changes reaches the field', async page => {
      await click(page, UPPER);
      await editorOpen(page);
      for (const lag of [0, 40]) {
        await page.evaluate(lag => { window.__lag = lag; }, lag);
        await page.keyboard.type('abcdefghij', { delay: 15 });
      }
      // Every letter takes the worker some round trips: late is fine, never is not.
      await page.waitForFunction(() => document.activeElement.value === 'ABCDEFGHIJABCDEFGHIJ', null,
        { timeout: 20000 }).catch(() => {});
      assert.deepEqual(await active(page), { value: 'ABCDEFGHIJABCDEFGHIJ', tag: 'INPUT' });
      await page.evaluate(() => { window.__lag = 0; });
      await press(page, 'Report fields');
      await status(page, 'upper=ABCDEFGHIJABCDEFGHIJ ');
    }],
    ['stopEditing right after the field opened ends the editing', async page => {
      await press(page, 'Open and stop');
      await status(page, 'Stopped editing=false ended=1');
      assert.equal(await active(page), null);
    }],
    ['Enter follows the field being edited, not the first one the editor served', async page => {
      await click(page, LINES);
      await editorOpen(page);
      await page.keyboard.type('ab');
      await page.keyboard.press('Enter');
      await page.keyboard.type('c');
      assert.equal((await active(page)).value, 'ab\nc');
      await click(page, LINES_DONE);
      await page.waitForFunction(() => document.activeElement.tagName === 'TEXTAREA'
        && document.activeElement.value === '');
      await page.keyboard.type('def');
      await page.keyboard.press('Enter');
      await status(page, 'Lines done def');
      await click(page, LINES);
      await page.waitForFunction(() => document.activeElement.value === 'ab\nc');
      await page.keyboard.press('End');
      await page.keyboard.press('Enter');
      await page.waitForTimeout(500);
      assert.equal((await active(page))?.value.split('\n').length, 3);
    }],
    ['a click on a button right after the field opened leaves it, with its text', async page => {
      await click(page, FIRST);
      await editorOpen(page);
      await page.keyboard.type('abc');
      const p = await boxOf(page, 'button', 1);
      await page.mouse.click(p.x, p.y);
      await status(page, 'First=abc ');
      assert.equal(await active(page), null);
    }],
  ]);
  if (engine !== 'firefox') { // Playwright has no mobile Firefox
    for (const device of engine === 'webkit' ? ['iPhone 14'] : ['Pixel 7', 'iPhone 14']) {
      const { defaultBrowserType, ...options } = playwright.devices[device];
      const tap = async (page, index) => {
        const p = await boxOf(page, 'textbox', index);
        await page.touchscreen.tap(p.x, p.y);
      };
      await run(browser, engine + ' ' + device, options, [
        ...typing(tap),
        ['one tap opens the field', async page => {
          await tap(page, LINES);
          await editorOpen(page);
          assert.equal((await active(page)).tag, 'TEXTAREA');
          if (device.startsWith('iPhone')) {
            assert.ok((await page.evaluate(() => window.__focused)).length > 0,
              'something is focused while the finger lifts');
          }
        }],
        ...device.startsWith('iPhone') ? [
          ['a quick tap on a busy page is no long press', async page => {
            // The finger is up at once, and the page hears of it 700ms later.
            await page.evaluate(() => document.addEventListener('touchstart', () => {
              const until = performance.now() + 700;
              while (performance.now() < until);
            }, { capture: true, once: true }));
            await tap(page, FIRST);
            await editorOpen(page);
            assert.ok((await page.evaluate(() => window.__focused)).length > 0,
              'something is focused while the finger lifts');
          }],
          ['what is typed before the editor is open is not lost', async page => {
            await page.evaluate(() => { window.__lag = 15; });
            await tap(page, FIRST);
            await page.keyboard.type('early');
            await editorOpen(page);
            await page.waitForTimeout(1500);
            assert.deepEqual(await active(page), { value: 'early', tag: 'INPUT' });
          }],
          ['a paste before the editor is open keeps its lines and its place', async page => {
            // The editor cannot open before everything below was typed.
            await page.evaluate(() => { window.__held = []; });
            await tap(page, LINES);
            await page.waitForFunction(() => document.activeElement.className === 'cn1-keyboard-keeper');
            await page.keyboard.type('a');
            await page.evaluate(() => {
              const keeper = document.activeElement;
              if (keeper.className !== 'cn1-keyboard-keeper') throw new Error('the editor was open already');
              const data = new DataTransfer();
              data.setData('text/plain', 'b\nc');
              const paste = new ClipboardEvent('paste', { clipboardData: data, bubbles: true, cancelable: true });
              if (!paste.clipboardData) Object.defineProperty(paste, 'clipboardData', { value: data });
              keeper.dispatchEvent(paste);
              keeper.value = 'd'; // an input method
            });
            await page.keyboard.type('e');
            await releaseWorker(page);
            await editorOpen(page);
            await page.waitForTimeout(1500);
            assert.deepEqual(await active(page), { value: 'ab\ncde', tag: 'TEXTAREA' });
          }],
          ['the arrows over the keyboard go from field to field', async page => {
            await tap(page, FIRST);
            await editorOpen(page);
            await page.keyboard.type('abc');
            // What an arrow does: the focus goes to the next element that can have it.
            const step = back => page.evaluate(back => {
              const all = [...document.querySelectorAll('input,textarea')].filter(el => el.tabIndex >= 0);
              all[all.indexOf(document.activeElement) + (back ? -1 : 1)].focus();
            }, back);
            await step(false);
            await page.waitForTimeout(1200);
            await editorOpen(page);
            await page.keyboard.type('x');
            await page.waitForTimeout(500);
            assert.equal((await active(page))?.value, 'X');
            await step(true);
            await page.waitForTimeout(1200);
            assert.equal((await active(page))?.value, 'abc');
          }],
          ['a tap beside the fields closes the editor', async page => {
            await tap(page, FIRST);
            await editorOpen(page);
            await page.touchscreen.tap(200, 640);
            await page.waitForTimeout(1500);
            assert.equal(await page.evaluate(() => /cn1-(edit-string|keyboard-keeper)/.test(document.activeElement.className)), false);
          }],
        ] : [],
        ['a tap on a button right after the field opened presses it', async page => {
          await tap(page, FIRST);
          await editorOpen(page);
          await page.keyboard.type('abc');
          const p = await boxOf(page, 'button', 1);
          await page.touchscreen.tap(p.x, p.y);
          await status(page, 'First=abc ');
        }],
        ['a tap on the next field moves to it', async page => {
          await tap(page, FIRST);
          await editorOpen(page);
          await page.keyboard.type('abc');
          await tap(page, LINES);
          // The editor itself: letters typed before it is open wait for it, and the button below does not.
          await page.waitForFunction(() => document.activeElement.tagName === 'TEXTAREA'
            && document.activeElement.classList.contains('cn1-edit-string'));
          await page.keyboard.type('def');
          await press(page, 'Report fields');
          await status(page, 'First=abc upper= lines=def ');
        }],
      ]);
    }
  }
  await browser.close();
}
server.close();
if (failures.length) {
  console.log(failures.length + ' failed');
  process.exit(1);
}
