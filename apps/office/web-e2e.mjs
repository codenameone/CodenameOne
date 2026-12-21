// Drives Quantum Office in a browser. Run by run-web-e2e.sh, which serves the app.
//
// The app paints into a canvas; what is on screen is read from the accessibility tree
// the port keeps beside it, and clicks go to where it says a component is.
import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
let chromium;
try {
  ({ chromium } = require('playwright'));
} catch (err) {
  console.error('[office-web] Playwright is not installed. Run `npm ci` in scripts/ and '
      + '`npx playwright install chromium`, or point NODE_PATH at a node_modules that has it.');
  process.exit(2);
}

const url = process.env.URL;
const out = process.env.OUT || 'target/web-e2e';
const startSeconds = Number(process.env.OFFICE_WEB_START_SECONDS || '150');
const stepSeconds = Number(process.env.OFFICE_WEB_STEP_SECONDS || '45');
if (!url) {
  console.error('[office-web] URL is required');
  process.exit(2);
}
fs.mkdirSync(out, { recursive: true });
const logFile = path.join(out, 'browser.log');
fs.writeFileSync(logFile, '');
const note = line => fs.appendFileSync(logFile, line + '\n');
const say = line => { console.log('[office-web] ' + line); note('# ' + line); };
const problems = [];

const browser = await chromium.launch({
  headless: true,
  // a headless page counts as hidden, and a hidden page's timers are throttled
  args: ['--disable-background-timer-throttling', '--disable-renderer-backgrounding',
    '--disable-backgrounding-occluded-windows', '--disable-features=IntensiveWakeUpThrottling']
});
const page = await browser.newPage({ viewport: { width: 1280, height: 820 } });
page.on('console', message => {
  const text = message.text();
  note(`[${message.type()}] ${text}`);
  if (/internal application error|Missing JS member|Exception/i.test(text)) {
    problems.push('the app reported an error: ' + text.split('\n')[0]);
  }
});
page.on('pageerror', err => {
  note('[pageerror] ' + err);
  problems.push('the page threw: ' + err);
});

async function components() {
  return page.evaluate(() => Array.from(
      document.querySelectorAll('#cn1-accessibility-tree [data-cn1-accessibility-id]')).map(el => {
    const box = el.getBoundingClientRect();
    return {
      role: el.getAttribute('role'),
      label: el.getAttribute('aria-label') || el.innerText || '',
      x: box.x, y: box.y, width: box.width, height: box.height
    };
  }));
}

async function waitFor(what, seconds, probe) {
  const end = Date.now() + seconds * 1000;
  for (;;) {
    const hit = await probe();
    if (hit) {
      return hit;
    }
    if (problems.length > 0) {
      throw new Error(problems[0]);
    }
    if (Date.now() > end) {
      throw new Error(`timed out after ${seconds}s waiting for ${what}`);
    }
    await page.waitForTimeout(250);
  }
}

const labelled = pattern => async () =>
    (await components()).find(c => c.width > 0 && pattern.test(c.label));

async function click(c) {
  await page.mouse.click(c.x + c.width / 2, c.y + c.height / 2);
}

async function dump(name) {
  fs.writeFileSync(path.join(out, name), JSON.stringify(await components(), null, 1));
}

let failed = false;
try {
  await page.goto(url);
  say('waiting for the file list');
  await waitFor('the file list', startSeconds, labelled(/^Open a file$/));
  await page.waitForTimeout(1000);
  await page.screenshot({ path: path.join(out, '1-home.png') });
  await dump('home-components.json');

  say('starting a document');
  await click(await waitFor('a new document', stepSeconds, labelled(/^(New |Blank )?Document\b/)));
  await waitFor('the document editor', stepSeconds, labelled(/^Share$/));
  await page.waitForTimeout(1500);
  await dump('doc-components.json');
  // the page is the largest thing below the bars; typing goes where the caret blinks,
  // once the editor has taken the keyboard (its input session starts after the click)
  await page.mouse.click(640, 420);
  await waitFor('the page to take the keyboard', stepSeconds, () => page.evaluate(
      () => document.activeElement && document.activeElement.tagName === 'TEXTAREA'));
  await page.keyboard.type('Written in a browser.', { delay: 15 });
  await page.waitForTimeout(800);
  await page.screenshot({ path: path.join(out, '2-document.png') });
  await waitFor('the save status to see the edit', stepSeconds, labelled(/not saved|unsaved|edited/i));

  say('back to the files, then a spreadsheet');
  if (!(await labelled(/^Assistant$/)())) {
    throw new Error('the assistant button has no name for a screen reader');
  }
  await click(await waitFor('the way back to the files', stepSeconds, labelled(/^All files$/)));
  const home = await waitFor('the file list or a save question', stepSeconds, async () =>
      (await labelled(/^Open a file$/)()) || (await labelled(/^(Don't save|Discard|Close without saving)$/i)()));
  if (home.label !== 'Open a file') {
    await click(home);
    await waitFor('the file list', stepSeconds, labelled(/^Open a file$/));
  }
  await click(await waitFor('a new spreadsheet', stepSeconds, labelled(/^(New |Blank )?Spreadsheet\b/)));
  await waitFor('the spreadsheet editor', stepSeconds, labelled(/^Share$/));
  await page.waitForTimeout(1500);
  await page.screenshot({ path: path.join(out, '3-sheet.png') });
  say('passed');
} catch (err) {
  failed = true;
  say('FAILED: ' + err.message);
  await page.screenshot({ path: path.join(out, 'failure.png') }).catch(() => {});
  await dump('failure-components.json').catch(() => {});
} finally {
  await browser.close();
}
process.exit(failed ? 1 : 0);
