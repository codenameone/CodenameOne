// Run after JavaScriptPwaTest with -Dcn1.pwa.fixture=/absolute/fixture/path.
// Uses the repository's scripts/package.json Playwright dependency.
import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import http from 'node:http';
import {createHash} from 'node:crypto';
import {createRequire} from 'node:module';
const require = createRequire(new URL('../../scripts/package.json', import.meta.url));
const {chromium} = require(process.env.CN1_PLAYWRIGHT_MODULE || 'playwright');
const fixture = path.resolve(process.argv[2]);
let version = 1;
const hash = text => createHash('sha256').update(text).digest('hex').substring(0, 12);
const bundle = /data-cn1-app-version="([^"]*)"/.exec(await fs.readFile(path.join(fixture, 'index.html'), 'utf8'))[1];
const server = http.createServer(async (req, res) => {
    try {
        const url = new URL(req.url, 'http://localhost');
        const prefix = url.pathname.startsWith('/second/') ? '/second/' : '/cn1test/';
        if (!url.pathname.startsWith(prefix)) { res.writeHead(404).end(); return; }
        let relative = decodeURIComponent(url.pathname.slice(prefix.length)) || 'index.html';
        if (relative === 'dashboard' || relative === 'deep') relative = 'index.html';
        if (relative.split('/').includes('..')) { res.writeHead(400).end(); return; }
        let body = await fs.readFile(path.join(fixture, relative));
        if (version === 2 && prefix === '/cn1test/') {
            // The worker checks each precached file against the hash its build recorded, so
            // the second build's worker has to record the second build's theme.
            if (relative === 'sw.js') body = Buffer.from(body.toString().replace(/"version":\s*"[a-f0-9]+"/, '"version":"second-build"')
                .replace(hash('theme-v1'), hash('theme-v2')).replaceAll(bundle, 'second-build'));
            if (relative === 'index.html') body = Buffer.from(body.toString().replace(`data-cn1-app-version="${bundle}"`, 'data-cn1-app-version="second-build"'));
            if (relative === 'assets/theme.res') body = Buffer.from('theme-v2');
        }
        const ext = path.extname(relative);
        const type = {'.js':'application/javascript', '.html':'text/html', '.json':'application/manifest+json', '.png':'image/png'}[ext] || 'application/octet-stream';
        res.writeHead(200, {'Content-Type':type, 'Cache-Control':'no-store'}).end(body);
    } catch { res.writeHead(404).end(); }
});
await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
const origin = `http://127.0.0.1:${server.address().port}`;
const browser = await chromium.launch({headless:true});
const context = await browser.newContext();
// waitForFunction() takes the promise of an async function for a true answer, so it cannot wait
// for one. This does.
const eventually = async (page, what, answers) => {
    const until = Date.now() + 15000;
    while (!await page.evaluate(answers)) {
        assert.ok(Date.now() < until, what);
        await new Promise(resolve => setTimeout(resolve, 100));
    }
};
const waitForControl = async page => {
    // cn1-pwa.js registers the worker only once the port has marked the application started
    // (or half a minute after load); this fixture has no port, so the test marks it.
    await page.evaluate(() => document.documentElement.setAttribute('data-cn1-started', ''));
    await page.waitForFunction(() => !!navigator.serviceWorker.controller, null, {timeout:15000});
};
try {
    const page = await context.newPage();
    await page.goto(origin + '/cn1test/dashboard?installed=1');
    await waitForControl(page);
    const cdp = await context.newCDPSession(page);
    const manifest = await cdp.send('Page.getAppManifest');
    assert.equal(manifest.errors.length, 0, JSON.stringify(manifest.errors));
    const install = await cdp.send('Page.getInstallabilityErrors');
    assert.deepEqual(install.installabilityErrors, []);
    const second = await context.newPage();
    await second.goto(origin + '/second/');
    await waitForControl(second);
    const keys = await page.evaluate(() => caches.keys());
    assert.equal(keys.filter(key => key.startsWith('cn1-pwa:')).length, 2, 'separate caches per deployment');
    await context.setOffline(true);
    await page.reload();
    await page.goto(origin + '/cn1test/index.html?installed=1');
    await page.goto(origin + '/cn1test/dashboard?installed=1');
    await page.reload();
    for (const resource of ['worker.js', 'translated_app.js', 'translated_app_1.js', 'assets/theme.res', 'assets/font%20with%20spaces.ttf']) {
        assert.equal(await page.evaluate(async name => (await fetch(name)).status, resource), 200, resource);
    }
    assert.equal(await page.evaluate(async () => {
        try { await fetch('api/private-data'); return 'unexpected cache'; } catch { return 'offline'; }
    }), 'offline');
    await context.setOffline(false);
    version = 2;
    await page.evaluate(async () => { const registration = await navigator.serviceWorker.ready; await registration.update(); });
    await eventually(page, 'the new version waits', async () => !!(await navigator.serviceWorker.ready).waiting);
    assert.equal(await page.evaluate(async () => (await fetch('assets/theme.res')).text()), 'theme-v1', 'old tab stays on old bundle');
    await page.close();
    const updated = await context.newPage();
    await updated.goto(origin + '/cn1test/');
    await waitForControl(updated);
    await eventually(updated, 'the new version runs', async () => (await (await fetch('assets/theme.res')).text()) === 'theme-v2');
    const currentKeys = await updated.evaluate(() => caches.keys());
    assert.equal(currentKeys.filter(key => key.startsWith('cn1-pwa:')).length, 2, 'only own obsolete cache deleted');
    assert.equal(await second.evaluate(async () => (await fetch('assets/theme.res')).text()), 'theme-v1');
    await context.setOffline(true);
    await updated.reload();
    assert.equal(await updated.evaluate(async () => (await fetch('assets/theme.res')).text()), 'theme-v2');
    // The application hears of a new version, and switches to it when it asks to.
    version = 1;
    const user = await browser.newContext();
    await user.addInitScript(() => {
        window.told = [];
        window.addEventListener('cn1inbox', event => window.told.push(event.detail + ' ' + event.code));
        sessionStorage.setItem('loads', Number(sessionStorage.getItem('loads')) + 1);
    });
    const started = async tab => { await waitForControl(tab); await tab.evaluate(() => window.dispatchEvent(new Event('aftercn1start'))); };
    const told = tab => tab.evaluate(() => window.told);
    const ask = (tab, what) => tab.evaluate(name => window.cn1AppUpdate[name](), what);
    const theme = tab => tab.evaluate(async v => (await fetch('assets/theme.res?v=' + v)).text(), bundle);
    const loads = tab => tab.evaluate(() => Number(sessionStorage.getItem('loads')));
    const app = await user.newPage(), other = await user.newPage();
    await app.goto(origin + '/cn1test/');
    await started(app);
    assert.equal(await ask(app, 'check'), false, 'the server has nothing newer');
    assert.equal(await ask(app, 'start'), false);
    assert.deepEqual(await told(app), [], 'a first install is not an update');
    await other.goto(origin + '/cn1test/');
    await started(other);
    version = 2;
    assert.equal(await ask(app, 'check'), true);
    await app.waitForFunction(() => window.told.length === 1);
    assert.deepEqual(await told(app), ['cn1-update-ready 428']);
    assert.deepEqual(await told(other), ['cn1-update-ready 428'], 'every tab hears of it');
    await app.reload();
    await waitForControl(app);
    await app.waitForTimeout(500);
    assert.deepEqual(await told(app), [], 'not before the application has started');
    await started(app);
    assert.deepEqual(await told(app), ['cn1-update-ready 428'], 'a version that waited since before the start');
    assert.equal(await theme(app), 'theme-v1', 'nothing changes until the application asks');
    const before = await loads(app);
    assert.equal(await ask(app, 'start'), true);
    await app.waitForFunction(() => document.documentElement.getAttribute('data-cn1-app-version') === 'second-build');
    await app.waitForTimeout(1000);
    assert.equal(await loads(app), before + 1, 'the page reloads once');
    await started(app);
    assert.deepEqual(await told(app), []);
    assert.equal(await ask(app, 'check'), false);
    assert.equal(await loads(other), 1, 'the other tab does not reload');
    assert.equal(await theme(other), 'theme-v1', 'and keeps its own version\'s files');
    assert.equal(await ask(other, 'check'), true, 'a tab of the older version still has an update');
    await Promise.all([other.waitForEvent('load'), ask(other, 'start')]);
    assert.equal(await other.evaluate(() => document.documentElement.getAttribute('data-cn1-app-version')), 'second-build');
    await app.reload();
    await eventually(app, 'the older version\'s cache is deleted', async () => (await caches.keys()).length === 1);
    // An application that switches without asking, on a page the worker leaves to the server. Such
    // a page is newer than its worker after a deployment, and must not reload for ever.
    version = 1;
    const eagerly = () => {
        sessionStorage.setItem('loads', Number(sessionStorage.getItem('loads')) + 1);
        window.addEventListener('load', () => window.cn1AppUpdate.check().then(ready => ready && window.cn1AppUpdate.start()));
    };
    for (const [address, cleared] of [['deep', false], ['', true]]) {
        version = 1;
        const eager = await browser.newContext(), first = await eager.newPage();
        await first.goto(origin + '/cn1test/');
        await waitForControl(first);
        if (cleared) await first.evaluate(async () => { for (const key of await caches.keys()) await caches.delete(key); });
        await eager.addInitScript(eagerly);
        version = 2;
        const tab = await eager.newPage();
        await tab.goto(origin + '/cn1test/' + address);
        // The page may reload under any of these questions.
        const until = Date.now() + 15000;
        let switched = false, count = 0;
        while (!switched && count <= 5 && Date.now() < until) {
            await new Promise(resolve => setTimeout(resolve, 100));
            count = await loads(tab).catch(() => count);
            switched = await tab.evaluate(async () => (await (await fetch('assets/theme.res')).text()) === 'theme-v2' &&
                document.documentElement.getAttribute('data-cn1-app-version') === 'second-build' &&
                !(await navigator.serviceWorker.ready).waiting).catch(() => false);
        }
        assert.ok(count <= 5, 'it keeps reloading');
        assert.ok(switched, 'it switches');
        await new Promise(resolve => setTimeout(resolve, 1000));
        await tab.waitForLoadState();
        count = await loads(tab);
        assert.ok(count <= 3, 'reloaded ' + count + ' times');
        await eager.close();
    }
    console.log('PASS: update event, switch on request, one reload, other tabs keep their version');
    console.log('PASS: manifest/installability, subpath offline reload, chunks/resources, API exclusion, waiting update, cache isolation');
} finally {
    await browser.close();
    await new Promise(resolve => server.close(resolve));
}
