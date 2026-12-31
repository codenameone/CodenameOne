// Typing into the text fields of an application in the browser: fast typing, leaving a field, and
// touch. And selecting its other texts.
// Run against scripts/build-javascript-selection-fixture.sh's output:
//   node scripts/test-javascript-field-editing.mjs <dist>
// NODE_PATH may point to an existing Playwright installation; CN1_JS_CHROME names a Chrome to
// use instead of Playwright's own; CN1_JS_BROWSERS is a comma separated list of engines.
// CN1_JS_CASE runs only the cases with that in their name.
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

async function selectable(page, more = '', row = 'Row number 3') {
  await page.goto(base.replace('fieldediting&selection=off', 'selecttext' + more));
  await page.waitForFunction(row => !document.getElementById('cn1-splash')
    && [...document.querySelectorAll('[data-cn1-run]')].some(el => el.textContent === row), row, { timeout: 60000 });
  await page.waitForTimeout(700);
}
// The left edge of a letter of a text, half way down.
async function letter(page, text, index) {
  return page.evaluate(([text, index]) => {
    const node = [...document.querySelectorAll('[data-cn1-run]')].find(el => el.textContent === text).firstChild;
    const range = document.createRange();
    range.setStart(node, index);
    range.setEnd(node, index + 1);
    const box = range.getBoundingClientRect();
    return { x: box.left + 0.5, y: (box.top + box.bottom) / 2 };
  }, [text, index]);
}
async function drag(page, text, from, to) {
  const a = await letter(page, text, from), b = await letter(page, text, to);
  await page.mouse.move(a.x, a.y);
  await page.mouse.down();
  await page.mouse.move((a.x + b.x) / 2, a.y);
  await page.mouse.move(b.x, b.y);
  await page.mouse.up();
}
async function selected(page, text) {
  await page.waitForFunction(text => String(getSelection()) === text, text).catch(async () => {
    throw new Error('selected ' + JSON.stringify(await page.evaluate(() => String(getSelection()))) + ' instead of ' + JSON.stringify(text));
  });
}

const failures = [];
let ran = 0;
async function run(browser, label, options, cases) {
  const only = process.env.CN1_JS_CASE;
  await Promise.all(cases.filter(([name]) => !only || name.includes(only)).map(async ([name, body]) => {
    ran++;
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
    ['Escape and then Tab leaves the app', async page => {
      await page.evaluate(() => {
        const outside = document.createElement('button');
        outside.id = 'outside';
        document.body.appendChild(outside);
      });
      await press(page, 'Report fields');
      await page.keyboard.press('Escape');
      await page.keyboard.press('Tab');
      assert.equal(await page.evaluate(() => document.activeElement.id), 'outside');
    }],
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
      // And stays: no late answer puts an older text back.
      await page.waitForTimeout(500);
      assert.deepEqual(await active(page), { value: 'ABCDEFGHIJABCDEFGHIJ', tag: 'INPUT' });
      await page.evaluate(() => { window.__lag = 0; });
      await press(page, 'Report fields');
      await status(page, 'upper=ABCDEFGHIJABCDEFGHIJ ');
    }],
    ['a replaced page keeps its texts until the new one is painted', async page => {
      await page.goto(base.replace('fieldediting&selection=off', 'replacepage'));
      await page.waitForFunction(() => !document.getElementById('cn1-splash'), null, { timeout: 60000 });
      await page.evaluate(() => {
        const shown = text => [...document.querySelectorAll('[data-cn1-run]')].some(el => el.textContent === text);
        window.__pages = [];
        const look = () => {
          window.__pages.push((shown('The page that is replaced') ? 'old' : '')
            + (shown('The page that takes its place') ? 'new' : ''));
          requestAnimationFrame(look);
        };
        look();
      });
      await page.waitForFunction(() => window.__pages.at(-1) === 'old');
      await page.evaluate(() => { window.__pages.length = 0; });
      await press(page, 'Replace page');
      await page.waitForFunction(() => window.__pages.at(-1) === 'new');
      assert.ok((await page.evaluate(() => window.__pages)).every(shown => shown !== ''), 'no frame is without a text');
    }],
    ['nothing is prepared for a selection before a press', async page => {
      await selectable(page);
      assert.deepEqual(await page.evaluate(() => [document.querySelectorAll('[data-cn1-native-selection]').length,
        [...document.querySelectorAll('[data-cn1-run]')].filter(el => getComputedStyle(el).pointerEvents !== 'none').length]),
        [0, 0]);
    }],
    ['a drag selects from where it began', async page => {
      await selectable(page);
      await drag(page, 'Alpha beta gamma', 6, 10);
      await selected(page, 'beta');
      await page.mouse.click(600, 5);
      await selected(page, '');
    }],
    ['a drag that is over before the application answers selects all the same', async page => {
      await selectable(page);
      await page.evaluate(() => { window.__lag = 400; });
      await drag(page, 'Alpha beta gamma', 0, 10);
      await selected(page, 'Alpha beta');
    }],
    ['a drag answered after a field was pressed selects nothing', async page => {
      await selectable(page);
      await page.evaluate(() => { window.__lag = 1000; });
      await drag(page, 'Alpha beta gamma', 0, 10);
      await page.evaluate(() => {
        const field = document.body.appendChild(document.createElement('input'));
        field.style.cssText = 'position:fixed;left:600px;top:5px;width:80px;z-index:99999';
      });
      await page.mouse.click(620, 15);
      assert.equal(await page.evaluate(() => document.activeElement.tagName), 'INPUT');
      await page.waitForTimeout(8000);
      await selected(page, '');
    }],
    ['a drag backwards selects as well', async page => {
      await selectable(page);
      await drag(page, 'Alpha beta gamma', 10, 6);
      await selected(page, 'beta');
    }],
    ['a drag in text of both directions selects what it passes', async page => {
      await selectable(page, '&mixed=true', 'Row number 1');
      const text = '\u05e9\u05dc\u05d5\u05dd Alpha beta \u05e2\u05d5\u05dc\u05dd';
      await drag(page, text, 5, 11);
      await selected(page, 'Alpha ');
      await page.mouse.click(600, 5);
      await selected(page, '');
      // The left edge of these is where they end.
      await drag(page, text, 0, 3);
      await selected(page, text.slice(1, 4));
    }],
    ['a selection is kept for its menu, and a field copies its own', async page => {
      await selectable(page);
      await drag(page, 'Alpha beta gamma', 6, 10);
      await selected(page, 'beta');
      const at = await letter(page, 'Alpha beta gamma', 8);
      const answers = await page.evaluate(at => {
        const canvas = document.getElementById('codenameone-canvas');
        // The right button of a Mac with one button.
        canvas.dispatchEvent(new MouseEvent('mousedown',
          { bubbles: true, cancelable: true, button: 0, buttons: 1, ctrlKey: true, clientX: at.x, clientY: at.y }));
        const held = document.querySelectorAll('.cn1-text-held').length;
        const field = document.body.appendChild(document.createElement('textarea'));
        const copy = target => !target.dispatchEvent(new ClipboardEvent('copy',
          { bubbles: true, cancelable: true, clipboardData: new DataTransfer() }));
        const result = { text: String(getSelection()), held: held > 0, field: copy(field), page: copy(document.body) };
        field.remove();
        return result;
      }, at);
      assert.deepEqual(answers, { text: 'beta', held: true, field: false, page: true });
    }],
    ['the page stays where it is while a drag selects and after it', async page => {
      await selectable(page);
      const from = await letter(page, 'Alpha beta gamma', 0), to = await letter(page, 'Row number 1', 5);
      await page.evaluate(() => {
        const row = [...document.querySelectorAll('[data-cn1-run]')].find(el => el.textContent === 'Row number 1');
        window.__tops = new Set();
        (function look() { window.__tops.add(row.getBoundingClientRect().top); requestAnimationFrame(look); })();
      });
      await page.mouse.move(from.x, from.y);
      await page.mouse.down();
      await page.mouse.move(from.x + 20, (from.y + to.y) / 2);
      await page.mouse.move(to.x, to.y);
      await page.mouse.up();
      await page.waitForFunction(() => /^Alpha[^]*Row n/.test(String(getSelection())));
      await page.waitForTimeout(1500);
      assert.equal(await page.evaluate(() => [...window.__tops].join(' ')), String(await page.evaluate(() => [...window.__tops][0])));
      assert.match(await page.evaluate(() => String(getSelection())), /^Alpha[^]*Row n/);
    }],
    ['a selection across texts leaves out the icon between them', async page => {
      await selectable(page);
      const first = 'The first para';
      const from = await letter(page, 'Alpha beta gamma', 6);
      const to = await page.evaluate(first => {
        const box = [...document.querySelectorAll('[data-cn1-run]')].find(el => el.textContent.startsWith(first)).getBoundingClientRect();
        return { x: box.left + 60, y: (box.top + box.bottom) / 2 };
      }, first);
      await page.mouse.move(from.x, from.y);
      await page.mouse.down();
      await page.mouse.move(to.x, from.y + 5);
      await page.mouse.move(to.x, to.y);
      await page.mouse.up();
      await page.waitForFunction(() => /^beta gamma\s*The/.test(String(getSelection())));
      const held = await page.evaluate(() => [...document.querySelectorAll('.cn1-native-selection')].map(el => el.textContent).join(''));
      assert.ok(held.includes('gamma') && !/[\ue000-\uf8ff]/.test(held), held);
      assert.ok(!/[\ue000-\uf8ff]/.test(await page.evaluate(() => String(getSelection()))));
    }],
    ['a double click selects a word and a triple click the text', async page => {
      await selectable(page);
      const p = await letter(page, 'Alpha beta gamma', 8);
      await page.mouse.dblclick(p.x, p.y);
      await selected(page, 'beta');
      await page.waitForTimeout(600);
      await page.mouse.click(p.x, p.y, { clickCount: 3 });
      await selected(page, 'Alpha beta gamma');
    }],
    ['what is copied is the paragraph and not its lines', async page => {
      await selectable(page);
      const from = await letter(page, 'Alpha beta gamma', 11), to = await letter(page, 'Second paragraph', 6);
      await page.mouse.move(from.x, from.y);
      await page.mouse.down();
      await page.mouse.move(to.x, to.y, { steps: 5 });
      await page.mouse.up();
      await page.waitForFunction(() => String(getSelection()).length > 100);
      assert.equal(await page.evaluate(() => {
        const event = new ClipboardEvent('copy', { clipboardData: new DataTransfer(), bubbles: true, cancelable: true });
        document.body.dispatchEvent(event);
        return event.clipboardData.getData('text/plain');
      }), 'gamma\nThe first paragraph is long enough that it has to be broken into several lines on a page that is '
        + 'as narrow as this one, and on a wide one too, because it goes on and on without saying anything that would be '
        + 'worth reading to the end of it.\nSecond');
    }],
    ['what is not to be selected keeps its presses', async page => {
      await selectable(page);
      await press(page, 'Count presses');
      await status(page, 'Presses 1');
      await drag(page, 'Has a listener', 0, 8);
      await status(page, 'Listener pressed');
      await drag(page, 'Not to be selected', 0, 8);
      await page.waitForTimeout(500);
      await selected(page, '');
    }],
    ['a double click that is dragged on takes whole words', async page => {
      await selectable(page);
      const across = async (start, end, expected) => {
        const from = await letter(page, 'Alpha beta gamma', start), to = await letter(page, 'Alpha beta gamma', end);
        await page.mouse.click(from.x, from.y);
        await page.mouse.down({ clickCount: 2 });
        await selected(page, 'beta');
        await page.mouse.move(to.x, to.y, { steps: 4 });
        await selected(page, expected);
        await page.mouse.up({ clickCount: 2 });
        // The next click is not to be a third one.
        await page.waitForTimeout(700);
      };
      await across(8, 13, 'beta gamma');
      await across(8, 2, 'Alpha beta');
    }],
    ['a selection does not move the page', async page => {
      await selectable(page);
      const before = await letter(page, 'Row number 1', 0);
      await page.mouse.move(before.x, before.y);
      await page.mouse.down();
      await page.mouse.move(before.x + 40, before.y - 90, { steps: 6 });
      await page.waitForTimeout(400);
      assert.equal((await letter(page, 'Row number 1', 0)).y, before.y);
      await page.mouse.up();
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
            // The editor cannot open before all of it was typed.
            await page.evaluate(() => { window.__held = []; });
            await tap(page, FIRST);
            await page.waitForFunction(() => document.activeElement.className === 'cn1-keyboard-keeper');
            await page.keyboard.type('early');
            await releaseWorker(page);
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
        ...engine === 'chromium' ? [['a long press selects a word, and a swipe that starts on a text scrolls', async page => {
          await selectable(page);
          const touch = await page.context().newCDPSession(page);
          const at = await letter(page, 'Row number 1', 5);
          await touch.send('Input.synthesizeTapGesture', { ...at, duration: 1200, gestureSourceType: 'touch' });
          await selected(page, 'number');
          const top = text => page.evaluate(text => [...document.querySelectorAll('[data-cn1-run]')]
            .find(el => el.textContent === text)?.getBoundingClientRect().top, text);
          const before = await top('Row number 1');
          const finger = (type, y) => touch.send('Input.dispatchTouchEvent',
            { type, touchPoints: type === 'touchEnd' ? [] : [{ x: at.x, y }] });
          await finger('touchStart', at.y);
          // Held at the end, so that the page does not glide on.
          for (let i = 1; i <= 6; i++) await finger('touchMove', at.y - i * 10);
          await page.waitForTimeout(400);
          await finger('touchMove', at.y - 60);
          await finger('touchEnd');
          await page.waitForTimeout(800);
          // The texts are still the page's own, not painted: they can be found and selected.
          assert.ok(await top('Row number 1') < before - 10, 'the page scrolled by ' + (before - await top('Row number 1')));
          await selected(page, '');
        }],
        ...[1000, 2000].map(duration => ['a press of ' + duration + ' ms selects a word when the answer comes late', async page => {
          await selectable(page);
          const touch = await page.context().newCDPSession(page);
          const at = await letter(page, 'Row number 1', 5);
          await page.evaluate(() => { window.__lag = 400; });
          await touch.send('Input.synthesizeTapGesture', { ...at, duration, gestureSourceType: 'touch' });
          await selected(page, 'number');
        }]),
        ['a long press selects a word when the page was busy as it began', async page => {
          await selectable(page);
          const touch = await page.context().newCDPSession(page);
          const at = await letter(page, 'Row number 1', 5);
          // The finger touches while the page is busy, and the page hears of it 800 ms later.
          const busy = page.evaluate(() => { const end = performance.now() + 900; while (performance.now() < end); });
          await page.waitForTimeout(100);
          const down = touch.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [at] });
          await page.waitForTimeout(1000);
          await touch.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
          await Promise.all([busy, down]);
          await selected(page, 'number');
        }],
        ['a finger that moves and stays down selects nothing', async page => {
          await selectable(page);
          const touch = await page.context().newCDPSession(page);
          const at = await letter(page, 'Row number 1', 5);
          const finger = (type, x) => touch.send('Input.dispatchTouchEvent', { type, touchPoints: type === 'touchEnd' ? [] : [{ x, y: at.y }] });
          await page.evaluate(() => {
            let from;
            window.addEventListener('touchstart', event => { from = event.timeStamp; window.__movedAfter = null; }, true);
            window.addEventListener('touchmove', event => { window.__movedAfter ??= event.timeStamp - from; }, true);
          });
          // It has to move after the application answered and before the long press is over. On a
          // busy machine either may be too late for that, and the finger tries again.
          for (let tries = 1; ; tries++) {
            await finger('touchStart', at.x);
            await page.waitForTimeout(350);
            const answered = await page.evaluate(() => document.querySelectorAll('.cn1-text-held').length > 0);
            await finger('touchMove', at.x + 40);
            if (answered && await page.evaluate(() => window.__movedAfter < 450)) break;
            assert.ok(tries < 10, 'the finger never moved in time');
            await finger('touchEnd');
            // A press beside the texts lets go of what a long one selected.
            await page.touchscreen.tap(at.x, 5);
            await page.waitForTimeout(1000);
          }
          await page.waitForTimeout(900);
          await selected(page, '');
          await finger('touchEnd');
        }],
        ['taps are the application\'s after a selection and after a late answer', async page => {
          await selectable(page);
          const touch = await page.context().newCDPSession(page);
          const at = await letter(page, 'Row number 1', 5);
          await touch.send('Input.synthesizeTapGesture', { ...at, duration: 1200, gestureSourceType: 'touch' });
          await selected(page, 'number');
          const lead = await letter(page, 'Leads its texts', 3);
          await page.touchscreen.tap(lead.x, lead.y);
          await page.waitForFunction(() => [...document.querySelectorAll('[data-cn1-run]')].some(el => el.textContent === 'Lead pressed'));
          await page.evaluate(() => { window.__lag = 300; });
          const row = await letter(page, 'Row number 1', 5);
          await page.touchscreen.tap(row.x, row.y);
          await page.waitForTimeout(1500);
          assert.equal(await page.evaluate(() => document.querySelectorAll('.cn1-text-held').length), 0);
        }]] : [],
        ['every quick tap counts beside a web view, also when the finger is up before the answer', async page => {
          await page.goto(base.replace('fieldediting', 'quicktaps'));
          await page.waitForFunction(() => !document.getElementById('cn1-splash') && document.querySelector('iframe'),
            null, { timeout: 60000 });
          await page.waitForTimeout(700);
          const p = await boxOf(page, 'button', 1);
          for (let i = 1; i <= 6; i++) {
            if (i === 4) await page.evaluate(() => { window.__lag = 60; });
            await page.touchscreen.tap(p.x, p.y);
            await status(page, 'Taps ' + i);
            await page.waitForTimeout(i < 4 ? 300 : 900);
          }
        }],
        ...['', '&multikey=true'].map(mode => ['a letter a busy application hears of with the tap on the next field is typed once' + mode, async page => {
          if (mode) {
            await page.goto(base + mode);
            await boxOf(page, 'textbox', LINES_DONE);
            await page.waitForTimeout(700);
          }
          await tap(page, FIRST);
          await editorOpen(page);
          const next = await boxOf(page, 'textbox', LINES);
          const pause = on => page.evaluate(on => window.__worker.postMessage({ cn1TestPause: on }), on);
          // The worker gets busy with the first letters still on their way through it.
          await page.keyboard.type('abc');
          await pause(true);
          await page.touchscreen.tap(next.x, next.y);
          await page.waitForTimeout(200);
          await pause(false);
          await page.waitForTimeout(1200);
          await press(page, 'Report fields');
          await status(page, 'First=abc upper= lines= ');
        }]),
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
if (!ran) failures.push('no case is called ' + process.env.CN1_JS_CASE);
if (failures.length) {
  console.log(ran ? failures.length + ' failed' : failures[0]);
  process.exit(1);
}
