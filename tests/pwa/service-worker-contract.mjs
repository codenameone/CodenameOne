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
const context = {
    URL, Set, Request, Response, Promise, encodeURIComponent,
    self: {
        registration: {scope},
        cn1Pwa: {version:'new', startUrl:'./dashboard?installed=1#section', assets:['index.html', 'worker.js', 'translated_app_1.js', 'assets/font%20name.ttf']},
        clients: {claim:async () => { claimed = true; }},
        addEventListener: (name, handler) => handlers.set(name, handler),
        skipWaiting: () => assert.fail('must not replace the worker of an open app')
    },
    caches: {
        open: async name => {
            assert.equal(name, prefix + 'new');
            return {
                addAll: async requests => { added = requests; if (failInstall) throw Error('missing asset'); },
                match: async url => ({cached:url})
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
async function cached(url, mode = 'cors', method = 'GET') {
    let response;
    handlers.get('fetch')({request:{url, mode, method}, respondWith:promise => { response = promise; }});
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
            const r = new Response('shell of ' + url, {status:200, statusText:'OK', headers:{'X-Cached':url}});
            Object.defineProperty(r, 'redirected', {value:true});
            return r;
        }};
    };
    handlers.get('fetch')({request:{url:scope+'?theme=light', mode:'navigate', method:'GET'}, respondWith:promise => { response = promise; }});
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
    assert.equal(await cached(scope+'translated_app_1.js?v=0e0e0e0e0e0e'), null,
        'another build\'s version is not this cache\'s to answer');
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
    const realOpen = context.caches.open, realDelete = context.caches.delete;
    context.caches.open = async name => ({put: async (url, response) => { put.push(url); }, match: async () => null});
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
    delete context.self.cn1Pwa.files;
    context.fetch = async () => assert.fail('a cached resource should not require the network');
    console.log('PASS: versioned requests and verified precache');
}
