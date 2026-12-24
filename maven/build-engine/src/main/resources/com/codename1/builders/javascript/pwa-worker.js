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
// Each application and each complete bundle has its own cache. A new version does not activate
// by itself while an older page still uses its worker/runtime/chunks. When the application asks
// for it (cn1-pwa.js), the page that asked reloads; pages of an older version that stay open keep
// getting their own files from their own cache, which is deleted the next time a page is opened
// after they are gone.
(function () {
    'use strict';
    var prefix = 'cn1-pwa:' + encodeURIComponent(self.registration.scope) + ':';
    var cacheName = prefix + self.cn1Pwa.version;
    var assets = new Set(self.cn1Pwa.assets.map(function (path) {
        return new URL(path, self.registration.scope).href;
    }));
    var shell = new URL('index.html', self.registration.scope);
    var startRoute;
    try {
        startRoute = new URL(self.cn1Pwa.startUrl || 'index.html', self.registration.scope);
        startRoute.search = '';
        startRoute.hash = '';
        if (startRoute.origin !== shell.origin ||
                !startRoute.pathname.startsWith(new URL(self.registration.scope).pathname)) {
            startRoute = null;
        }
    } catch (_) { startRoute = null; }
    // The file a navigation gets. Query parameters on it select application state, not another
    // copy of the shell.
    function navigated(address) {
        var url = new URL(address);
        url.search = '';
        url.hash = '';
        return url.href === self.registration.scope ||
                (!assets.has(url.href) && startRoute && url.href === startRoute.href) ? shell : url;
    }
    // A host that serves index.html as a redirect (Cloudflare Pages answers
    // /app/index.html with 301 -> /app/index/) gets that redirect followed by
    // cache.addAll, and the cached response is marked redirected. A navigation
    // request has redirect mode "manual", so Chrome rejects such a response as a
    // network error and the app never loads, while browsers without the worker
    // installed load it fine. Copying the response drops the redirected flag.
    function unredirected(response) {
        if (!response.redirected) return response;
        return new Response(response.body, {
            status: response.status,
            statusText: response.statusText,
            headers: response.headers
        });
    }
    var scopeHref = new URL(self.registration.scope).href;
    // Two lists in this version's cache: the ids of the pages that were open when it took over,
    // and the names of the caches that were there before its own. Only those belong to older
    // versions. A newer version may be downloading, or wait for its turn, at any time, and it
    // never fills its cache again: deleted, it could not start offline.
    var olderPages = new URL('cn1-older-pages', self.registration.scope).href;
    var olderCaches = new URL('cn1-older-caches', self.registration.scope).href;
    function readList(cache, url) {
        return cache.match(url).then(function (response) { return response ? response.json() : []; });
    }
    function writeList(cache, url, list) {
        return cache.put(url, new Response(JSON.stringify(list)));
    }
    function otherCaches() {
        return caches.keys().then(function (keys) {
            return keys.filter(function (key) { return key.indexOf(prefix) === 0 && key !== cacheName; });
        });
    }
    // Part of the installation. A host that goes back to an earlier build installs a version
    // whose cache may still be there, on the list of the one it replaces: it is not older now.
    function noteOlderCaches() {
        return otherCaches().then(function (keys) {
            return caches.open(cacheName).then(function (cache) {
                return writeList(cache, olderCaches, keys);
            }).then(function () {
                return Promise.all(keys.map(function (key) {
                    return caches.open(key).then(function (cache) {
                        return readList(cache, olderCaches).then(function (list) {
                            if (list.indexOf(cacheName) < 0) return null;
                            return writeList(cache, olderCaches, list.filter(function (name) { return name !== cacheName; }));
                        });
                    });
                }));
            });
        });
    }
    // The version that runs may have deleted that cache meanwhile, having read its list before.
    // What was written since is gone, and the name now stands for an empty cache: without its
    // files this version could not start offline. Failing makes the browser install it again.
    function stillComplete() {
        return caches.open(cacheName).then(function (cache) {
            return cache.keys();
        }).then(function (requests) {
            var held = new Set(requests.map(function (request) { return request.url; }));
            if (Array.from(assets).every(function (url) { return held.has(url); })) return null;
            return caches.delete(cacheName).then(function () {
                throw new Error('The cache of this version was deleted during its installation');
            });
        });
    }
    function deleteOlderCaches() {
        return caches.open(cacheName).then(function (cache) {
            return readList(cache, olderCaches).then(function (keys) {
                return Promise.all(keys.map(function (key) { return caches.delete(key); }));
            }).then(function () {
                return Promise.all([cache.delete(olderCaches), cache.delete(olderPages)]);
            });
        });
    }
    // Deletes the older versions' caches when every page that ran one of them has closed.
    function forgetClosedPages() {
        return caches.open(cacheName).then(function (cache) {
            return cache.match(olderPages).then(function (response) {
                if (!response) return null;
                return Promise.all([response.json(), self.clients.matchAll({type: 'window', includeUncontrolled: true})])
                    .then(function (known) {
                        var open = known[1].some(function (page) { return known[0].indexOf(page.id) >= 0; });
                        return open ? null : deleteOlderCaches();
                    });
            });
        });
    }
    // The bytes an older version cached for a ?v= URL. The version is a bundle's, which its shell
    // is stamped with, or the hash of the file itself. Null when no cache has them.
    function olderFile(url, version) {
        return otherCaches().then(function (keys) {
            return keys.reduce(function (found, key) {
                return found.then(function (response) { return response || cachedFile(key, url, version); });
            }, Promise.resolve(null));
        });
    }
    // Not through open(), which would create a cache that has just been deleted again.
    function inCache(key, url) {
        return caches.match(url, {cacheName: key});
    }
    function cachedFile(key, url, version) {
        return Promise.all([inCache(key, url), inCache(key, shell.href)]).then(function (cached) {
            if (!cached[0]) return null;
            return (cached[1] ? cached[1].text() : Promise.resolve('')).then(function (html) {
                if (stampOf(html) === version) return cached[0];
                return cached[0].clone().arrayBuffer().then(function (body) {
                    return crypto.subtle.digest('SHA-256', body);
                }).then(function (digest) { return hex12(digest) === version ? cached[0] : null; });
            });
        });
    }
    // Whether this version took over from the one of a page, and answers when that page reloads.
    function replaced(page) {
        var url = navigated(page.url).href;
        if (!assets.has(url)) return Promise.resolve(false);
        return caches.open(cacheName).then(function (cache) {
            return Promise.all([cache.match(url), readList(cache, olderCaches), otherCaches()]);
        }).then(function (known) {
            if (!known[0]) return false;
            return Promise.all(known[2].filter(function (key) {
                return known[1].indexOf(key) >= 0;
            }).map(function (key) {
                return inCache(key, shell.href).then(function (response) {
                    return response ? response.text() : '';
                }).then(stampOf);
            })).then(function (versions) { return versions.indexOf(page.version) >= 0; });
        });
    }
    function stampOf(html) {
        var stamp = /data-cn1-app-version\s*=\s*["']([^"']*)["']/.exec(html);
        return stamp ? stamp[1] : null;
    }
    function hex12(buffer) {
        var bytes = new Uint8Array(buffer), out = '';
        for (var i = 0; i < 6; i++) out += (bytes[i] < 16 ? '0' : '') + bytes[i].toString(16);
        return out;
    }
    // The cache answers a ?v= request with these bytes (see fetch), so they must be the bytes
    // this worker's build recorded. A host that replaced the files between this worker's
    // download and its install would otherwise fill this build's cache with the next build's
    // files: each file is checked against its recorded hash, and a mismatch fails the install
    // (the browser retries with the next sw.js). Without recorded hashes (a build with no cache
    // busting) nothing asks for a ?v= URL and the files are cached as they come.
    function verified(url, response) {
        if (!response.ok) throw new Error('Precache failed for ' + url + ': ' + response.status);
        var expected = self.cn1Pwa.files[url.substring(scopeHref.length)];
        if (!expected) {
            // The shell (index.html) carries no hash, since hosts rewrite HTML. Its build is
            // checked by its stamp instead: a shell of another build would ask for that build's
            // ?v= files, which this cache does not hold, and offline the app would not start.
            return response.clone().text().then(function (html) {
                var stamp = stampOf(html);
                if (stamp && self.cn1Pwa.bundle && stamp !== self.cn1Pwa.bundle) {
                    throw new Error('Precache of ' + url + ' is another build\'s shell');
                }
                return response;
            });
        }
        return response.clone().arrayBuffer().then(function (body) {
            return crypto.subtle.digest('SHA-256', body);
        }).then(function (digest) {
            if (hex12(digest) !== expected) {
                throw new Error('Precache of ' + url + ' does not match this build');
            }
            return response;
        });
    }
    self.addEventListener('install', function (event) {
        var hadCache = false;
        event.waitUntil(caches.keys().then(function (keys) {
            hadCache = keys.indexOf(cacheName) >= 0;
            return caches.open(cacheName);
        }).then(function (cache) {
            if (!self.cn1Pwa.files) {
                return cache.addAll(Array.from(assets).map(function (url) {
                    return new Request(url, {cache: 'reload'});
                }));
            }
            // Each file is written as soon as it checks out, so the bundle is never held in
            // memory at once; on any failure this version's cache is deleted whole, which keeps
            // the guarantee addAll gives -- a failed install leaves no partial cache behind. A
            // cache that was there before holds the same files, and a page may be using it.
            return Promise.all(Array.from(assets).map(function (url) {
                return fetch(new Request(url, {cache: 'reload'})).then(function (response) {
                    return verified(url, response);
                }).then(function (response) { return cache.put(url, response); });
            })).catch(function (error) {
                if (hadCache) throw error;
                return caches.delete(cacheName).then(function () { throw error; });
            });
        }).then(noteOlderCaches).then(stillComplete));
    });
    self.addEventListener('activate', function (event) {
        // The pages this worker controls already are the ones it took over from an older version:
        // the browser hands those over before this event, without claim(). There are none unless
        // the application asked for the switch. Uncontrolled ones are left out, since they include
        // every other page of the site.
        event.waitUntil(self.clients.matchAll({type: 'window'}).then(function (pages) {
            if (!pages.length) return deleteOlderCaches();
            return caches.open(cacheName).then(function (cache) {
                return writeList(cache, olderPages, pages.map(function (page) { return page.id; }));
            });
        }).then(function () { return self.clients.claim(); }));
    });
    self.addEventListener('message', function (event) {
        if (!event.data) return;
        // Every build that can ask for the switch has ?v= URLs, so the pages of such a build that
        // stay open name the version of each file they want (see fetch). A page of a build from
        // before those URLs gets this version's files.
        if (event.data.command === 'cn1ActivateUpdate') event.waitUntil(self.skipWaiting());
        if (event.data.command === 'cn1Version') {
            var page = event.data.page;
            event.waitUntil((page ? replaced(page) : Promise.resolve(true)).catch(function () {
                return false;
            }).then(function (yes) { event.ports[0].postMessage(yes ? self.cn1Pwa.bundle : null); }));
        }
    });
    self.addEventListener('fetch', function (event) {
        if (event.request.method !== 'GET') return;
        var url = new URL(event.request.url);
        // Never intercept unknown URLs, APIs or proxy traffic.
        if (event.request.mode === 'navigate') {
            event.waitUntil(forgetClosedPages());
            url = navigated(url.href);
        }
        // The build versions every bundle URL with ?v=<hash> (JavaScriptCacheBusting): a file's
        // own hash, or the bundle's. Such a URL names exact bytes. When they are the bytes this
        // worker cached -- the version is this bundle's, or this file's -- the cache answers,
        // so a page of this build keeps getting this build's files even after the host replaced
        // them with the next build's (a host serves the newest file whatever the query says).
        // Any other version is answered from the older build's cache that has it, for a page that
        // stayed open while another one switched to this version. Failing that it is left to the
        // network, never answered with this cache's bytes under another file's URL.
        // The page's own switches ride along on the worker's URL (worker.js?v=..&cn1TextLayer=0),
        // so other parameters do not make it a different file.
        if (url.searchParams.has('v')) {
            var plain = new URL(url.href);
            plain.search = '';
            var requested = url.searchParams.get('v');
            var path = plain.href.substring(scopeHref.length);
            var files = self.cn1Pwa.files || {};
            var current = requested === self.cn1Pwa.bundle || requested === files[path];
            // An older version may have had a file that this one has not. Nothing else that is
            // unknown here is touched, an API with a "v" parameter of its own included.
            if (!assets.has(plain.href) &&
                    (current || plain.href.indexOf(scopeHref) !== 0 || !/^[0-9a-f]{12}$/.test(requested))) {
                return;
            }
            if (!current) {
                event.respondWith(olderFile(plain.href, requested).catch(function () {
                    return null;    // a cache that cannot be read must not cost the page the file
                }).then(function (response) {
                    return response ? unredirected(response) : fetch(event.request);
                }));
                return;
            }
            event.respondWith(caches.open(cacheName).then(function (cache) {
                return cache.match(plain.href).then(function (response) {
                    return response ? unredirected(response) : fetch(event.request);
                });
            }));
            return;
        }
        if (!assets.has(url.href)) return;
        event.respondWith(caches.open(cacheName).then(function (cache) {
            return cache.match(url.href).then(function (response) {
                return response ? unredirected(response) : fetch(event.request);
            });
        }));
    });
}());
