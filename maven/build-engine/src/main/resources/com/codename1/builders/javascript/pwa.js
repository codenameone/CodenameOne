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
// Registers the service worker, independently of push subscription but after the application has
// started, and tells the application about a new version of it. A new version never takes over by itself:
// it waits until the application asks (AppUpdates.startUpdate) or its last tab closes.
(function () {
    'use strict';
    // A sandboxed frame has no origin to register one for, and there reading the property throws.
    if (self.origin === 'null' || !('serviceWorker' in navigator)) return;
    var workers = navigator.serviceWorker;
    var script = new URL('sw.js', document.baseURI).href;
    // The worker of this page's version: it loaded the page, or claimed it on a first visit.
    var ownWorker = null;
    var adopted = Promise.resolve();
    var appStarted = !!window.cn1Started;
    var tellApp = false;
    var watched = null;
    var switching = null;
    var current = null;
    var ownVersion = document.documentElement.getAttribute('data-cn1-app-version');
    var newer = null;
    var announced = [];

    // The version this page had before start() reloaded it. When that is still its version, the
    // reload changed nothing and another one would not either: an application that switches
    // without asking would reload for ever.
    var marker = 'cn1-reloaded ' + script;
    var reloadedFrom = null;
    try {
        reloadedFrom = window.sessionStorage.getItem(marker);
        window.sessionStorage.removeItem(marker);
    } catch (_) { /* storage is blocked */ }

    // The worker that controls this page. On a first visit that can be the one of another
    // application, whose scope this one's is part of: it says nothing about this one.
    function controller() {
        var worker = workers.controller;
        return worker && worker.scriptURL === script ? worker : null;
    }

    // A worker of a version that does not know the question never answers. Asked about a page,
    // one that did not replace the version of it answers null.
    function askVersion(worker, page, answered) {
        var channel = new MessageChannel();
        channel.port1.onmessage = function (answer) {
            channel.port1.close();
            answered(answer.data);
        };
        worker.postMessage({command: 'cn1Version', page: page}, [channel.port2]);
    }

    // Another tab may have switched to a newer version while this page was loading, or before a
    // worker claimed it: then none of the workers is this page's own. A page of a version the
    // worker did not replace comes from the server and is the newer one. Not so when the worker
    // claims a page that had none: it has only just been installed, after the page was loaded,
    // so any other version it has is the newer one, and it is asked for that alone.
    function adopt(worker, claimed) {
        ownWorker = worker === newer ? {} : worker;
        // It may have stopped waiting before it answered. What the application hears is what it
        // hears while that version waits, so it does not depend on when the other tab switched.
        // The worker is not asked whether it replaced this page's version: the page may come
        // from the server, with no older cache that would tell.
        if (worker === newer) announce(worker);
        if (!ownVersion || ownWorker !== worker) return;
        adopted = new Promise(function (resolve) {
            var limit = setTimeout(resolve, 3000);
            askVersion(worker, claimed ? null : {url: window.location.href, version: ownVersion}, function (version) {
                clearTimeout(limit);
                if (version && version !== ownVersion && reloadedFrom !== ownVersion) {
                    ownWorker = {};
                    announce(worker);
                }
                resolve();
            });
        });
    }
    if (controller()) adopt(controller());
    workers.addEventListener('controllerchange', function () {
        var worker = controller();
        if (!worker) return;
        if (!ownWorker) return adopt(worker, true);
        // Another tab switched, maybe before this page saw the new version waiting.
        askVersion(worker, {url: window.location.href, version: ownVersion}, function (version) {
            if (version && version !== ownVersion) announce(worker);
        });
    });

    // The worker of a newer version, once isNewer() has answered for it.
    function waiting() {
        return current && (controller() || newer === current.waiting) ? current.waiting : null;
    }

    // Whether an installed worker is of a newer version than this page. A page no worker controls
    // came from the server, on a first visit or a forced reload, and what is installed then may
    // be the version it runs, so that worker is asked. One that does not answer is no newer, and
    // one that answers late, on a slow device, is announced then.
    function isNewer(worker) {
        if (controller()) return Promise.resolve(true);
        return new Promise(function (resolve) {
            var late = false;
            var limit = setTimeout(function () { late = true; resolve(false); }, 3000);
            askVersion(worker, null, function (version) {
                clearTimeout(limit);
                if (ownVersion && version && version !== ownVersion) newer = worker;
                if (late && waiting() === worker) announce(worker);
                resolve(newer === worker);
            });
        });
    }
    function newVersionWaits() {
        var worker = current.waiting;
        return worker ? isNewer(worker).then(function () { return !!waiting(); }) : Promise.resolve(false);
    }

    // Another tab switched to the new version, so this page is what is left of the old one.
    function outdated() {
        return !!ownWorker && controller() !== ownWorker;
    }

    // Once for each new version.
    function announce(worker) {
        if (announced.indexOf(worker) >= 0) return;
        announced.push(worker);
        tellApp = true;
        tell();
    }

    // Held back until the application's start() returned: before that it has no listener.
    function tell() {
        if (!tellApp || !appStarted) return;
        tellApp = false;
        var event = new CustomEvent('cn1inbox', {detail: 'cn1-update-ready'});
        event.code = 428;
        window.dispatchEvent(event);
    }

    window.addEventListener('aftercn1start', function () {
        appStarted = true;
        tell();
    });

    function announceWaiting() {
        newVersionWaits().then(function (waits) { if (waits) announce(waiting()); });
    }

    function watch(worker) {
        if (!worker || worker === watched) return;
        watched = worker;
        worker.addEventListener('statechange', function () {
            if (worker.state === 'installed') announceWaiting();
        });
    }

    // Answers once the worker is downloaded, or has failed to be.
    function downloaded(worker) {
        return new Promise(function (resolve) {
            if (!worker || worker.state !== 'installing') return resolve();
            worker.addEventListener('statechange', resolve);
        });
    }

    // Installing the worker downloads the whole bundle again for the offline cache; started with
    // the page, that download competed with the scripts the application was waiting for and made
    // a first visit measurably slower (6.5 s to the first form instead of 3.7 s at 20 Mbit/s).
    // The port marks the start on <html data-cn1-started>; a port or an application that never
    // does still gets its offline cache, half a minute after the page loaded.
    var registering = new Promise(function (resolve) {
        var root = document.documentElement;
        function started() {
            if (!root.hasAttribute('data-cn1-started')) return false;
            // A few seconds for what the first form fetches right after it shows.
            setTimeout(resolve, 3000);
            return true;
        }
        if (!started() && typeof MutationObserver === 'function') {
            var observer = new MutationObserver(function () {
                if (started()) observer.disconnect();
            });
            observer.observe(root, {attributes: true, attributeFilter: ['data-cn1-started']});
        }
        window.addEventListener('load', function () { setTimeout(resolve, 30000); });
    }).then(function () {
        return workers.register('sw.js', {scope: './', updateViaCache: 'none'});
    });
    registering.catch(function (error) { console.warn('PWA offline setup failed', error); });

    function follow(registration) {
        if (current === registration) return;
        current = registration;
        registration.addEventListener('updatefound', function () { watch(registration.installing); });
        watch(registration.installing);
        announceWaiting();
    }

    // An earlier visit's registration is there at once, and reading it downloads nothing: a
    // version that waits since then is known before register() is called. The one found can be
    // of another application, whose scope this one's is part of.
    var scope = new URL('./', document.baseURI).href;
    var looked = workers.getRegistration(scope).then(function (found) {
        if (found && found.scope === scope) follow(found);
    }).catch(function () { /* register() is still to come */ });
    registering.then(follow, function () { /* reported above */ });

    // AppUpdates reaches this through browser_bridge.js.
    window.cn1AppUpdate = {
        // Whether a new version is ready; asks the server when none is known yet. Before
        // the worker of a first visit is registered it answers at once that there is none: the
        // page has only just come from the server, and an application that checks before it
        // shows its first form would wait for a registration that waits for that form.
        check: function () {
            return looked.then(function () { return adopted; }).then(function () {
                return !!current && newVersionWaits();
            }).then(function (waits) {
                if (!current) return outdated();
                if (waits || outdated()) return true;
                return current.update().then(function () {
                    return downloaded(current.installing);
                }).then(newVersionWaits);
            }).catch(function () { return false; });
        },
        // Switches to the new version and reloads this page, once. False when there is none.
        start: function () {
            var next = waiting();
            if (!next) {
                if (!outdated()) return false;
                try {
                    if (ownVersion) window.sessionStorage.setItem(marker, ownVersion);
                } catch (_) { /* storage is blocked */ }
                window.location.reload();
                return true;
            }
            if (next !== switching) {
                switching = next;
                next.addEventListener('statechange', function () {
                    if (next.state === 'activated') window.location.reload();
                });
                next.postMessage({command: 'cn1ActivateUpdate'});
            }
            return true;
        }
    };
}());
