import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const source = fs.readFileSync(new URL('../../maven/build-engine/src/main/resources/com/codename1/builders/javascript/pwa-worker.js', import.meta.url), 'utf8');
const scope = 'https://example.com/cn1test/';
const prefix = 'cn1-pwa:' + encodeURIComponent(scope) + ':';
const handlers = new Map();
const deleted = [];
let added;
let failInstall = false;
let claimed = false;
let skipped = false;
let openPages = [];
// What the worker notes about older versions, beside the files in its cache.
const lists = new Map(), isList = url => /\/cn1-older-(pages|caches)$/.test(url);
const context = {
    URL, Set, Request, Response, Promise, encodeURIComponent,
    self: {
        registration: {scope},
        cn1Pwa: {version:'new', startUrl:'./dashboard?installed=1#section', assets:['index.html', 'worker.js', 'translated_app_1.js', 'assets/font%20name.ttf']},
        clients: {claim:async () => { claimed = true; }, matchAll:async () => openPages},
        addEventListener: (name, handler) => handlers.set(name, handler),
        skipWaiting: async () => { skipped = true; }
    },
    caches: {
        match: async (url, {cacheName}) => (await context.caches.open(cacheName)).match(url),
        open: async name => {
            const own = name === prefix + 'new';
            assert.ok(own || name === prefix + 'old', name);
            return {
                addAll: async requests => { assert.ok(own); added = requests; if (failInstall) throw Error('missing asset'); },
                match: async url => isList(url) ? own && lists.get(url) : ({cached:url}),
                put: async (url, response) => { assert.ok(own && isList(url), url); lists.set(url, response); },
                keys: async () => added,
                delete: async url => lists.delete(url)
            };
        },
        keys: async () => [prefix+'old', prefix+'new', 'cn1-pwa:another-app:old', 'other-cache'],
        delete: async name => { deleted.push(name); }
    },
    fetch: async () => assert.fail('a cached resource should not require the network')
};
vm.runInNewContext(source, context);
async function lifecycle(name) {
    let pending;
    handlers.get(name)({waitUntil:promise => { pending = promise; }});
    assert.ok(pending, name + ' must extend the event lifetime');
    await pending;
}
await lifecycle('install');
assert.deepEqual(Array.from(added, request => request.url), ['index.html','worker.js','translated_app_1.js','assets/font%20name.ttf'].map(p => scope+p));
assert.ok(added.every(request => request.cache === 'reload'));
failInstall = true;
await assert.rejects(lifecycle('install'), /missing asset/, 'a partial cache must not install');
await lifecycle('activate');
assert.deepEqual(deleted, [prefix+'old']);
assert.ok(claimed);
assert.ok(!skipped, 'neither installing nor activating replaces the worker of an open app');
async function cached(url, mode = 'cors', method = 'GET') {
    let response;
    handlers.get('fetch')({request:{url, mode, method}, waitUntil:() => {}, respondWith:promise => { response = promise; }});
    return response ? await response : null;
}
assert.equal((await cached(scope+'?installed=1', 'navigate')).cached, scope+'index.html');
assert.equal((await cached(scope+'index.html?installed=1', 'navigate')).cached, scope+'index.html');
assert.equal((await cached(scope+'translated_app_1.js')).cached, scope+'translated_app_1.js');
assert.equal((await cached(scope+'dashboard?installed=1', 'navigate')).cached, scope+'index.html');
assert.equal(await cached(scope+'dashboard'), null, 'only navigations get the configured shell');
assert.equal(await cached(scope+'unrelated', 'navigate'), null, 'unknown routes still reach the server');
for (const url of [scope+'api/private', scope+'cn1-cors-proxy?_target=x', 'https://example.com/other/', 'https://cdn.example.com/file.js', scope+'worker.js?dynamic=1']) {
    assert.equal(await cached(url), null, url);
}
assert.equal(await cached(scope+'index.html', 'cors', 'POST'), null);
context.self.cn1Pwa.startUrl = 'https://elsewhere.example/dashboard';
vm.runInNewContext(source, context);
assert.equal(await cached('https://elsewhere.example/dashboard', 'navigate'), null);
context.self.cn1Pwa.startUrl = '/outside/dashboard';
vm.runInNewContext(source, context);
assert.equal(await cached('https://example.com/outside/dashboard', 'navigate'), null);
context.self.cn1Pwa.startUrl = './worker.js';
vm.runInNewContext(source, context);
assert.equal((await cached(scope+'worker.js', 'navigate')).cached, scope+'worker.js', 'existing files keep their own content');
// A precached shell that the host served through a redirect must not reach a
// navigation still marked redirected: Chrome rejects it as a network error.
const shellResponse = await (async () => {
    let response;
    const original = context.caches.open;
    context.caches.open = async name => {
        const cache = await original(name);
        return {...cache, match: async url => {
            if (isList(url)) return undefined;
            const r = new Response('shell of ' + url, {status:200, statusText:'OK', headers:{'X-Cached':url}});
            Object.defineProperty(r, 'redirected', {value:true});
            return r;
        }};
    };
    handlers.get('fetch')({request:{url:scope+'?theme=light', mode:'navigate', method:'GET'}, waitUntil:() => {}, respondWith:promise => { response = promise; }});
    const result = await response;
    context.caches.open = original;
    return result;
})();
assert.equal(shellResponse.redirected, false, 'a redirected cache entry must be copied before answering a navigation');
assert.equal(shellResponse.status, 200);
assert.equal(shellResponse.headers.get('X-Cached'), scope+'index.html');
assert.equal(await shellResponse.text(), 'shell of '+scope+'index.html');
console.log('PASS: atomic precache, waiting updates, scope isolation, navigation queries, API exclusion and redirected shells');

// A ?v=<hash> URL names exact bytes (JavaScriptCacheBusting). This worker's cache answers the
// versions it holds -- its bundle's and each file's own -- so an open page keeps its build's files
// after the host replaced them; any other version is another build's and is left to the network,
// never answered with this cache's bytes.
{
    context.self.cn1Pwa.startUrl = './index.html';
    context.self.cn1Pwa.bundle = 'b1b1b1b1b1b1';
    context.self.cn1Pwa.files = {'translated_app_1.js': 'f1f1f1f1f1f1'};
    vm.runInNewContext(source, context);
    context.fetch = async () => assert.fail('a version this worker holds is answered from its cache');
    assert.equal((await cached(scope+'translated_app_1.js?v=f1f1f1f1f1f1')).cached, scope+'translated_app_1.js',
        'the file\'s own version is this cache\'s copy');
    assert.equal((await cached(scope+'translated_app_1.js?v=b1b1b1b1b1b1')).cached, scope+'translated_app_1.js',
        'the bundle\'s version is this cache\'s copy');
    assert.equal((await cached(scope+'worker.js?v=b1b1b1b1b1b1&cn1bundle=b1b1b1b1b1b1&cn1TextLayer=0')).cached,
        scope+'worker.js', 'the page query on the worker URL does not make it another file');
    const realKeys = context.caches.keys;
    context.caches.keys = async () => [prefix+'new'];
    context.fetch = async request => 'network ' + request.url;
    assert.equal(await cached(scope+'translated_app_1.js?v=0e0e0e0e0e0e'), 'network '+scope+'translated_app_1.js?v=0e0e0e0e0e0e',
        'another build\'s version is not this cache\'s to answer');
    context.caches.keys = realKeys;
    assert.equal(await cached(scope+'unknown.js?v=b1b1b1b1b1b1'), null, 'a versioned URL outside the bundle is not intercepted');
    context.fetch = async () => assert.fail('a cached resource should not require the network');
}

// With recorded hashes, install checks every file it caches against them: a host that replaced
// the files between this worker's download and its install must not fill this build's cache with
// the next build's bytes, which the ?v= branch above would then serve as this build's.
{
    const {createHash, webcrypto} = await import('node:crypto');
    const hash = text => createHash('sha256').update(text).digest('hex').substring(0, 12);
    const bodies = {'index.html': 'page', 'worker.js': 'worker', 'translated_app_1.js': 'chunk A', 'assets/font%20name.ttf': 'font'};
    context.crypto = webcrypto;
    context.self.cn1Pwa.files = {};
    // index.html carries no hash: it is the shell, never asked for under a ?v=, and hosts rewrite HTML.
    for (const [path, body] of Object.entries(bodies)) if (path !== 'index.html') context.self.cn1Pwa.files[path] = hash(body);
    let put = [];
    const dropped = [];
    const realOpen = context.caches.open, realDelete = context.caches.delete, realKeys = context.caches.keys;
    context.caches.keys = async () => [prefix+'old'];
    context.caches.open = async name => ({put: async (url, response) => { if (!isList(url)) put.push(url); }, match: async () => null, keys: async () => put.map(url => ({url}))});
    context.caches.delete = async name => { dropped.push(name); put = []; };
    const serve = override => async request => new Response(
        (override && request.url.endsWith(override[0])) ? override[1] : bodies[request.url.substring(scope.length)]);
    context.fetch = serve(null);
    vm.runInNewContext(source, context);
    await lifecycle('install');
    assert.equal(put.length, Object.keys(bodies).length, 'files that match their hashes are cached');
    put = [];
    context.fetch = serve(['index.html', 'page<script>analytics()</script>']);
    vm.runInNewContext(source, context);
    await lifecycle('install');
    assert.equal(put.length, Object.keys(bodies).length, 'a host that rewrites the HTML shell still installs');
    put = [];
    context.self.cn1Pwa.bundle = 'b1b1b1b1b1b1';
    context.fetch = serve(['index.html', '<html data-cn1-app-version="b1b1b1b1b1b1">page<script>analytics()</script>']);
    vm.runInNewContext(source, context);
    await lifecycle('install');
    assert.equal(put.length, Object.keys(bodies).length, 'this build\'s shell, rewritten by the host, installs');
    put = [];
    context.fetch = serve(['index.html', '<html data-cn1-app-version="0e0e0e0e0e0e">page</html>']);
    vm.runInNewContext(source, context);
    await assert.rejects(lifecycle('install'), /another build's shell/, 'another build\'s shell fails the install');
    put = [];
    dropped.length = 0;
    context.fetch = serve(['translated_app_1.js', 'chunk B']);
    vm.runInNewContext(source, context);
    await assert.rejects(lifecycle('install'), /does not match this build/, 'a replaced file fails the install');
    assert.equal(put.length, 0, 'and nothing of it is cached');
    assert.equal(dropped.length, 1, 'the failed version\'s cache is deleted whole');
    context.caches.open = realOpen;
    context.caches.delete = realDelete;
    context.caches.keys = realKeys;
    delete context.self.cn1Pwa.files;
    context.fetch = async () => assert.fail('a cached resource should not require the network');
    console.log('PASS: versioned requests and verified precache');
}

// A new version takes over only when the application asks. The pages that ran the older version
// and stay open keep its files, by bundle version and by file hash, until they are closed.
{
    const {createHash, webcrypto} = await import('node:crypto');
    const hash = text => createHash('sha256').update(text).digest('hex').substring(0, 12);
    const stores = new Map([[prefix+'old', new Map([
        [scope+'index.html', '<html data-cn1-app-version="a0a0a0a0a0a0">'], [scope+'assets/theme.res', 'old theme'],
        [scope+'assets/dropped.res', 'dropped']])]]);
    const removed = [];
    context.crypto = webcrypto;
    context.self.cn1Pwa = {version:'new', bundle:'b1b1b1b1b1b1', startUrl:'./index.html',
        files:{'assets/theme.res': hash('new theme')}, assets:['index.html', 'assets/theme.res']};
    context.caches = {
        match: async (url, {cacheName: name}) => stores.has(name) && stores.get(name).has(url) ? new Response(stores.get(name).get(url)) : undefined,
        keys: async () => Array.from(stores.keys()),
        delete: async name => { removed.push(name); return stores.delete(name); },
        open: async name => {
            if (!stores.has(name)) stores.set(name, new Map());
            const store = stores.get(name);
            return {
                match: async url => store.has(url) ? new Response(store.get(url)) : undefined,
                put: async (url, response) => { store.set(url, await response.text()); },
                delete: async url => store.delete(url)
            };
        }
    };
    stores.set(prefix+'new', new Map([[scope+'index.html', 'new shell'], [scope+'assets/theme.res', 'new theme'],
        [scope+'cn1-older-caches', JSON.stringify([prefix+'old'])]]));
    vm.runInNewContext(source, context);
    skipped = false;
    handlers.get('message')({data:{command:'pushClientReady'}, waitUntil:() => assert.fail('not a message for the cache')});
    assert.ok(!skipped);
    let pending;
    handlers.get('message')({data:{command:'cn1ActivateUpdate'}, waitUntil:promise => { pending = promise; }});
    await pending;
    assert.ok(skipped, 'the application asked');
    openPages = [{id:'asked'}, {id:'other tab'}];
    await lifecycle('activate');
    assert.deepEqual(removed, [], 'a page that is still open needs its version\'s cache');
    context.fetch = async request => 'network ' + request.url;
    assert.equal(await (await cached(scope+'assets/theme.res?v=a0a0a0a0a0a0')).text(), 'old theme', 'by the older bundle\'s version');
    assert.equal(await (await cached(scope+'assets/theme.res?v='+hash('old theme'))).text(), 'old theme', 'by the older file\'s hash');
    assert.equal(await (await cached(scope+'assets/theme.res?v=b1b1b1b1b1b1')).text(), 'new theme');
    assert.equal(await cached(scope+'assets/theme.res?v=0e0e0e0e0e0e'), 'network '+scope+'assets/theme.res?v=0e0e0e0e0e0e');
    assert.equal(await (await cached(scope+'assets/dropped.res?v=a0a0a0a0a0a0')).text(), 'dropped', 'a file the new version no longer has');
    assert.equal(await (await cached(scope+'assets/dropped.res?v='+hash('dropped'))).text(), 'dropped');
    assert.equal(await cached(scope+'assets/dropped.res?v=b1b1b1b1b1b1'), null, 'this version never had it');
    assert.equal(await cached(scope+'api/list?v=2'), null, 'a version of the application\'s own');
    assert.equal(await cached('https://api.example.com/list?v=a0a0a0a0a0a0'), null, 'another place');
    const keys = context.caches.keys;
    context.caches.keys = async () => { throw new Error('cannot be read'); };
    assert.equal(await cached(scope+'assets/theme.res?v=a0a0a0a0a0a0'), 'network '+scope+'assets/theme.res?v=a0a0a0a0a0a0', 'a cache that fails does not cost the page the file');
    context.caches.keys = keys;
    const navigate = async () => {
        handlers.get('fetch')({request:{url:scope, mode:'navigate', method:'GET'}, waitUntil:promise => { pending = promise; }, respondWith:() => {}});
        await pending;
    };
    openPages = [{id:'other tab'}, {id:'reloaded'}];
    await navigate();
    assert.deepEqual(removed, [], 'the other tab is still open');
    openPages = [{id:'reloaded'}];
    await navigate();
    assert.deepEqual(removed, [prefix+'old'], 'the last page of the older version has closed');
    await navigate();
    assert.equal(removed.length, 1);
    assert.deepEqual(Array.from(stores.get(prefix+'new').keys()), [scope+'index.html', scope+'assets/theme.res'], 'the lists go with them');
    console.log('PASS: switching on request, older pages keep their files');
}

// Three versions in a row. While one waits for the pages of an older one to close, the next may
// already be installed: its cache is filled once, so the running version must leave it alone.
{
    const {createHash, webcrypto} = await import('node:crypto');
    const hash = text => createHash('sha256').update(text).digest('hex').substring(0, 12);
    const stores = new Map(), names = () => Array.from(stores.keys()).map(name => name.substring(prefix.length)).sort().join();
    const caches = {
        match: async (url, {cacheName: name}) => stores.has(name) && stores.get(name).has(url) ? new Response(stores.get(name).get(url)) : undefined,
        keys: async () => Array.from(stores.keys()),
        delete: async name => stores.delete(name),
        open: async name => {
            if (!stores.has(name)) stores.set(name, new Map());
            const store = stores.get(name);
            return {
                match: async url => store.has(url) ? new Response(store.get(url)) : undefined,
                put: async (url, response) => { store.set(url, await response.text()); },
                keys: async () => Array.from(store.keys(), url => ({url})),
                delete: async url => store.delete(url)
            };
        }
    };
    let pages = [], broken = false, onFetch = () => {};
    function build(version) {
        const listeners = new Map(), shell = '<html data-cn1-app-version="' + version + '">', theme = 'theme of ' + version;
        const send = async (name, event = {}) => {
            const waits = [];
            listeners.get(name)({...event, waitUntil: promise => waits.push(promise), respondWith: () => {}});
            await Promise.all(waits);
        };
        vm.runInNewContext(source, {
            URL, Set, Uint8Array, Request, Response, Promise, encodeURIComponent, caches, crypto: webcrypto,
            fetch: async request => onFetch() || new Response(request.url.endsWith('index.html') ? shell : broken ? 'half' : theme),
            self: {
                registration: {scope}, clients: {claim: async () => {}, matchAll: async () => pages},
                cn1Pwa: {version, bundle: version, startUrl: './index.html', files: {'theme.res': hash(theme)}, assets: ['index.html', 'theme.res']},
                addEventListener: (name, listener) => listeners.set(name, listener), skipWaiting: async () => {}
            }
        });
        return {install: () => send('install'), activate: () => send('activate'),
            navigate: () => send('fetch', {request: {url: scope, mode: 'navigate', method: 'GET'}}),
            say: async data => { let answer; await send('message', {data, ports: [{postMessage(value) { answer = value; }}]}); return answer; }};
    }
    const a = build('a'), b = build('b'), c = build('c');
    await a.install();
    await a.activate();
    pages = [{id: 'tab'}];
    await b.install();
    await b.activate();
    const outdated = (version, path = '') => b.say({command: 'cn1Version', page: {url: scope + path, version}});
    assert.equal(await outdated('a', '?from=mail#top'), 'b', 'a page of the version it replaced');
    assert.equal(await outdated('a', 'deep/link'), null, 'a page the server answers');
    assert.equal(await outdated('c'), null, 'a page of a newer version');
    await c.install();
    assert.equal(await outdated('c'), null, 'which waits');
    const kept = stores.get(prefix+'b').get(scope+'index.html');
    stores.get(prefix+'b').delete(scope+'index.html');
    assert.equal(await outdated('a'), null, 'without its shell the server would answer the reload');
    stores.get(prefix+'b').set(scope+'index.html', kept);
    await b.navigate();
    assert.equal(names(), 'a,b,c', 'the older page is still open');
    pages = [{id: 'reloaded'}];
    await b.navigate();
    assert.equal(names(), 'b,c', 'only the older version goes, not the one that waits');
    await c.activate();
    pages = [{id: 'reloaded again'}];
    await c.navigate();
    assert.equal(names(), 'c');
    assert.equal(stores.get(prefix+'c').get(scope+'theme.res'), 'theme of c', 'complete, so it starts offline');

    // The host goes back to "a" while "b" still keeps the files of the first "a".
    stores.clear();
    pages = [{id: 'tab'}];
    await a.install();
    await b.install();
    await b.activate();
    await build('a').install();
    pages = [{id: 'reloaded'}];
    await b.navigate();
    assert.equal(names(), 'a,b', 'the older version is the next one now');
    broken = true;
    await assert.rejects(build('a').install(), /does not match this build/);
    assert.equal(stores.get(prefix+'a').get(scope+'theme.res'), 'theme of a', 'a failed install leaves the cache that was there');
    await assert.rejects(build('d').install(), /does not match this build/);
    assert.equal(names(), 'a,b', 'and none of its own');
    assert.equal(await b.say({command: 'cn1Version'}), 'b');


    // The running version deletes that cache while it is being filled again. What is written to
    // it from then on is lost, although nothing fails.
    broken = false;
    onFetch = () => { stores.delete(prefix+'a'); };
    await assert.rejects(build('a').install(), /deleted during its installation/);
    assert.equal(names(), 'b', 'no cache that only looks like one');
    onFetch = () => {};
    await build('a').install();
    assert.equal(stores.get(prefix+'a').get(scope+'theme.res'), 'theme of a', 'the next try is complete');
    console.log('PASS: a newer version keeps its files while older pages close');
}

// The page's half: when it tells the application, and what the switch does.
{
    const page = fs.readFileSync(new URL('../../maven/build-engine/src/main/resources/com/codename1/builders/javascript/pwa.js', import.meta.url), 'utf8');
    const settle = () => new Promise(resolve => setTimeout(resolve, 5));
    const worker = (state, version = 'b') => Object.assign(new EventTarget(), {state, scriptURL: scope + 'sw.js', asked:[], postMessage(message, ports) {
        if (message.command === 'cn1Version') ports[0].postMessage(version);
        else this.asked.push(message.command);
    }});
    const become = (w, state) => { w.state = state; w.dispatchEvent(new Event('statechange')); };
    async function load(controller, registration, limit = 3000, stored = new Map(), visit = {}) {
        const window = Object.assign(new EventTarget(), {told:[], reloads:0, sessionStorage:{
            getItem: key => stored.get(key), setItem: (key, value) => stored.set(key, value), removeItem: key => stored.delete(key)}, location:{href: scope, reload() { window.reloads++; }}});
        const serviceWorker = Object.assign(new EventTarget(), {controller, registrations:0,
            register: async () => { serviceWorker.registrations++; return registration; },
            getRegistration: async () => 'found' in visit ? visit.found : registration});
        const attributes = new Set(visit.starting ? [] : ['data-cn1-started']), observers = new Set();
        class MutationObserver {
            constructor(changed) { this.changed = changed; }
            observe() { observers.add(this); }
            disconnect() { observers.delete(this); }
        }
        window.addEventListener('cn1inbox', event => window.told.push(event.detail + ' ' + event.code));
        const document = {baseURI: scope, documentElement:{getAttribute: name => name === 'data-cn1-app-version' ? 'a' : null, hasAttribute: name => attributes.has(name)}};
        // A sandboxed frame has the origin 'null', and reading its serviceWorker throws.
        const sandboxed = visit.origin === 'null';
        const navigator = sandboxed ? {get serviceWorker() { throw new Error('sandboxed'); }} : {serviceWorker};
        vm.runInNewContext(page, {self: {origin: visit.origin || new URL(scope).origin}, window, document, navigator, CustomEvent, MessageChannel, MutationObserver, Promise, URL, setTimeout: work => setTimeout(work, limit), clearTimeout, console:{warn() {}}});
        await settle();
        return {window, serviceWorker, start: () => window.dispatchEvent(new Event('aftercn1start')),
            formShows: () => { attributes.add('data-cn1-started'); observers.forEach(observer => observer.changed()); }};
    }
    const registrationOf = parts => Object.assign(new EventTarget(), {scope, active:null, waiting:null, installing:null, update: async () => {}}, parts);
    const install = (registration, w) => { registration.installing = w; registration.dispatchEvent(new Event('updatefound')); };
    const installed = (registration, w) => { registration.installing = null; registration.waiting = w; become(w, 'installed'); };

    const framed = await load(null, registrationOf({}), 3000, new Map(), {origin: 'null'});
    framed.start();
    await settle();
    assert.equal(framed.serviceWorker.registrations, 0, 'a sandboxed frame registers no worker');

    const firstWorker = worker('installing', 'a');
    const first = registrationOf({});
    const visit = await load(null, first);
    visit.start();
    install(first, firstWorker);
    installed(first, firstWorker);
    await settle();
    assert.deepEqual(visit.window.told, [], 'a first install is not an update');
    first.waiting = null;
    first.active = visit.serviceWorker.controller = firstWorker;
    visit.serviceWorker.dispatchEvent(new Event('controllerchange'));
    assert.equal(await visit.window.cn1AppUpdate.check(), false);
    assert.equal(visit.window.cn1AppUpdate.start(), false);

    const next = worker('installing');
    first.update = async () => { install(first, next); setTimeout(() => installed(first, next), 2); };
    assert.equal(await visit.window.cn1AppUpdate.check(), true, 'check waits for the download');
    assert.deepEqual(visit.window.told, ['cn1-update-ready 428'], 'and the application is told once');
    assert.deepEqual(next.asked, [], 'nothing switches by itself');
    assert.equal(visit.window.cn1AppUpdate.start(), true);
    assert.equal(visit.window.cn1AppUpdate.start(), true);
    assert.deepEqual(next.asked, ['cn1ActivateUpdate'], 'asked once');
    become(next, 'activating');
    assert.equal(visit.window.reloads, 0);
    become(next, 'activated');
    assert.equal(visit.window.reloads, 1);

    const old = worker('activated', 'a');
    const early = await load(old, registrationOf({active:old, waiting:worker('installed')}));
    assert.deepEqual(early.window.told, [], 'not before the application has started');
    early.start();
    assert.deepEqual(early.window.told, ['cn1-update-ready 428'], 'a version that was ready before');

    // A forced reload: no worker controls the page, which comes from the server.
    const reloaded = registrationOf({active:old}), shift = await load(null, reloaded);
    shift.start();
    const same = worker('installing', 'a'), later = worker('installing', 'b');
    install(reloaded, same);
    installed(reloaded, same);
    assert.equal(await shift.window.cn1AppUpdate.check(), false, 'the version the page came with');
    assert.equal(shift.window.cn1AppUpdate.start(), false);
    install(reloaded, later);
    installed(reloaded, later);
    assert.equal(await shift.window.cn1AppUpdate.check(), true, 'one that came later');
    assert.deepEqual(shift.window.told, ['cn1-update-ready 428']);
    assert.equal(shift.window.cn1AppUpdate.start(), true);
    become(later, 'activated');
    assert.equal(shift.window.reloads, 1);

    const other = await load(old, registrationOf({active:old}));
    other.serviceWorker.controller = worker('activated');
    other.serviceWorker.dispatchEvent(new Event('controllerchange'));
    assert.equal(other.window.reloads, 0, 'another tab switched, this one goes on');
    other.start();
    await settle();
    assert.deepEqual(other.window.told, ['cn1-update-ready 428'], 'and hears of it, though it never saw that version wait');
    other.serviceWorker.dispatchEvent(new Event('controllerchange'));
    await settle();
    assert.equal(other.window.told.length, 1);
    assert.equal(await other.window.cn1AppUpdate.check(), true);
    assert.equal(other.window.cn1AppUpdate.start(), true);
    assert.equal(other.window.reloads, 1);

    // The next version is ready before the one that took over has answered.
    const second = worker('installed', 'b'), third = worker('installing', 'c'), reply = second.postMessage;
    let answered;
    const lateReply = new Promise(resolve => { answered = resolve; });
    second.postMessage = (message, ports) => setTimeout(() => { reply.call(second, message, ports); answered(); }, 40);
    const both = registrationOf({active:old, waiting:second}), quick = await load(old, both);
    quick.start();
    both.waiting = null;
    quick.serviceWorker.controller = both.active = second;
    quick.serviceWorker.dispatchEvent(new Event('controllerchange'));
    install(both, third);
    installed(both, third);
    await lateReply;
    await settle();
    assert.equal(quick.window.told.length, 2, 'once for each version');

    // No worker controls the page, and another tab switches while the new version is being asked.
    const asked = worker('installed', 'b'), say = asked.postMessage;
    asked.postMessage = (message, ports) => { claimed.waiting = null; say.call(asked, message, ports); };
    const claimed = registrationOf({waiting:asked}), taken = await load(null, claimed);
    taken.start();
    assert.deepEqual(taken.window.told, []);
    taken.serviceWorker.controller = claimed.active = asked;
    taken.serviceWorker.dispatchEvent(new Event('controllerchange'));
    await settle();
    assert.deepEqual(taken.window.told, ['cn1-update-ready 428']);

    // Another tab switched while this page was loading.
    const tab = new Map(), during = await load(worker('activated', 'b'), registrationOf({active:old}), 3000, tab);
    assert.equal(await during.window.cn1AppUpdate.check(), true, 'the worker is not of this page\'s version');
    during.start();
    assert.deepEqual(during.window.told, ['cn1-update-ready 428']);
    assert.equal(during.window.cn1AppUpdate.start(), true);
    assert.equal(during.window.reloads, 1);
    const again = await load(worker('activated', 'b'), registrationOf({active:old}), 3000, tab);
    again.start();
    assert.equal(await again.window.cn1AppUpdate.check(), false, 'the reload brought the same version');
    assert.equal(again.window.cn1AppUpdate.start(), false);
    assert.deepEqual(again.window.told, []);
    assert.equal(tab.size, 0, 'which counts for that one load');

    // The worker did not replace the version of this page, which came from the server, and reloading it changes nothing.
    const served = await load(worker('activated', null), registrationOf({active:old}));
    served.start();
    assert.equal(await served.window.cn1AppUpdate.check(), false);
    assert.equal(served.window.cn1AppUpdate.start(), false);

    // An application inside the scope of another one, whose worker controls the first visit.
    const outer = Object.assign(worker('activated', 'z'), {scriptURL: 'https://example.com/sw.js'});
    const own = worker('installing', 'a'), inside = registrationOf({}), guest = await load(outer, inside);
    guest.start();
    install(inside, own);
    installed(inside, own);
    assert.equal(await guest.window.cn1AppUpdate.check(), false, 'its own first install');
    inside.waiting = null;
    inside.active = guest.serviceWorker.controller = own;
    guest.serviceWorker.dispatchEvent(new Event('controllerchange'));
    assert.equal(await guest.window.cn1AppUpdate.check(), false);
    assert.deepEqual(guest.window.told, []);

    // A waiting worker that takes longer to answer than the page waits.
    const slow = worker('installed', 'b'), answer = slow.postMessage;
    slow.postMessage = (message, ports) => setTimeout(() => answer.call(slow, message, ports), 60);
    const patient = await load(null, registrationOf({waiting:slow}), 10);
    patient.start();
    assert.equal(await patient.window.cn1AppUpdate.check(), false);
    assert.deepEqual(patient.window.told, []);
    await new Promise(resolve => setTimeout(resolve, 150));
    assert.deepEqual(patient.window.told, ['cn1-update-ready 428'], 'told once it has answered, and once');
    assert.equal(patient.window.cn1AppUpdate.start(), true);

    // The bundle is not downloaded a second time while the application loads.
    const loading = await load(null, registrationOf({}), 10, new Map(), {starting:true, found:undefined});
    let checked = null;
    loading.window.cn1AppUpdate.check().then(ready => { checked = ready; });
    await new Promise(resolve => setTimeout(resolve, 40));
    assert.equal(loading.serviceWorker.registrations, 0, 'not before the first form');
    assert.equal(checked, false, 'and a check before that form does not wait for it');
    loading.formShows();
    await settle();
    assert.equal(loading.serviceWorker.registrations, 0, 'nor right after it');
    await new Promise(resolve => setTimeout(resolve, 40));
    assert.equal(loading.serviceWorker.registrations, 1);

    // Another tab registered the worker of a version deployed since this page was loaded, and it
    // claims the page before that one has registered anything. No older cache would tell.
    const fresh = worker('activated', 'b'), plain = fresh.postMessage;
    fresh.postMessage = (message, ports) => message.page ? ports[0].postMessage(null) : plain.call(fresh, message, ports);
    const behind = await load(null, registrationOf({active:fresh}), 3000, new Map(), {starting:true, found:undefined});
    behind.start();
    behind.serviceWorker.controller = fresh;
    behind.serviceWorker.dispatchEvent(new Event('controllerchange'));
    assert.equal(await behind.window.cn1AppUpdate.check(), true);
    assert.deepEqual(behind.window.told, ['cn1-update-ready 428']);
    assert.equal(behind.window.cn1AppUpdate.start(), true);
    assert.equal(behind.window.reloads, 1);

    // An application that never shows a form still gets its offline cache.
    const formless = await load(null, registrationOf({}), 10, new Map(), {starting:true, found:undefined});
    formless.window.dispatchEvent(new Event('load'));
    await new Promise(resolve => setTimeout(resolve, 40));
    assert.equal(formless.serviceWorker.registrations, 1);

    // A version that waits since an earlier visit is known before that.
    const returning = await load(old, registrationOf({active:old, waiting:worker('installed')}), 3000, new Map(), {starting:true});
    returning.start();
    assert.equal(await returning.window.cn1AppUpdate.check(), true);
    assert.deepEqual(returning.window.told, ['cn1-update-ready 428']);
    assert.equal(returning.serviceWorker.registrations, 0);

    // The registration found is of the application around this one.
    const enclosing = registrationOf({scope:'https://example.com/', active:outer, waiting:worker('installed', 'z')});
    const nested = await load(outer, registrationOf({}), 10, new Map(), {starting:true, found:enclosing});
    nested.start();
    nested.formShows();
    assert.equal(await nested.window.cn1AppUpdate.check(), false);
    assert.deepEqual(nested.window.told, []);

    // The message reaches the application's worker as text.
    const bridge = fs.readFileSync(new URL('../../vm/ByteCodeTranslator/src/javascript/browser_bridge.js', import.meta.url), 'utf8');
    const from = bridge.indexOf('  function serializeEventForWorker('), to = bridge.indexOf('\n  }\n', from) + 5;
    const copy = vm.runInNewContext('(' + bridge.slice(from, to).trim() + ')', {});
    assert.equal(copy({type:'cn1inbox', detail:'cn1-update-ready'}).detail, 'cn1-update-ready');
    assert.equal(copy({type:'click', detail:2}).detail, 2);
    console.log('PASS: update message, check and switch in the page');
}
