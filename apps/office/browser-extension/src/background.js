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

// The Quantum Office extension's background script. It runs google-drive-ops.js, loaded
// before it unchanged, with this browser's own Google session, and relays the app's
// {id, op, args} messages to it over a WebSocket on 127.0.0.1. It opens no window and
// reads nothing but Drive. See ../README.md for pairing and the message contract.
(function (root) {
    'use strict';

    var B = typeof browser !== 'undefined' ? browser : root.chrome;
    // a test page sets this before loading the script; an installed extension never does
    var CFG = root.QUANTUM_OFFICE_EXTENSION || {};
    var PORT = CFG.port || 47812;
    var DRIVE = CFG.drive || 'https://drive.google.com';
    var DRIVE_PAGE = CFG.drivePage || DRIVE + '/drive/my-drive';
    var API = CFG.api || 'https://clients6.google.com';
    var TOKEN_KEY = 'quantumOfficeToken';
    var CODE_KEY = 'quantumOfficeCode';

    var socket = null;
    var delay = 1000;
    var pageKey = null;
    var timer = null;
    // an unpaired extension retries often, so the app's connect step sees it within seconds
    var paired = false;

    function browserName() {
        if (CFG.browser) {
            return CFG.browser;
        }
        var u = B && B.runtime && B.runtime.getURL ? B.runtime.getURL('') : '';
        return u.indexOf('moz-extension:') === 0 ? 'firefox' : u.indexOf('safari-web-extension:') === 0 ? 'safari' : 'other';
    }

    function storage() {
        if (CFG.storage) {
            return CFG.storage;
        }
        return {
            get: function () {
                return B.storage.local.get(TOKEN_KEY).then(function (v) {
                    return v ? v[TOKEN_KEY] || null : null;
                });
            },
            set: function (t) {
                var o = {};
                o[TOKEN_KEY] = t;
                return t ? B.storage.local.set(o) : B.storage.local.remove(TOKEN_KEY);
            }
        };
    }

    // the pairing code the app asked the person to compare: on the toolbar button's badge,
    // in its popup, and as a notification where the browser has them (Firefox; Safari's
    // web extensions do not)
    function showCode(code) {
        if (CFG.showCode) {
            CFG.showCode(code);
            return;
        }
        var o = {};
        o[CODE_KEY] = code;
        var stored = code ? B.storage.local.set(o) : B.storage.local.remove(CODE_KEY);
        var action = B.action || B.browserAction;
        if (action && action.setBadgeText) {
            action.setBadgeText({text: code ? '?' : ''});
            if (code && action.setBadgeBackgroundColor) {
                action.setBadgeBackgroundColor({color: '#ff6a00'});
            }
        }
        if (code && B.notifications && B.notifications.create) {
            B.notifications.create('quantum-office-code', {type: 'basic', title: 'Quantum Office',
                message: 'Pairing code: ' + code + '. Check that Quantum Office shows the same code.'});
        } else if (!code && B.notifications && B.notifications.clear) {
            B.notifications.clear('quantum-office-code');
        }
        return stored;
    }

    function cookie(name) {
        if (CFG.cookie) {
            return CFG.cookie(name);
        }
        return B.cookies.get({url: DRIVE + '/', name: name}).then(function (c) {
            return c ? c.value : null;
        });
    }

    function failure(code, message) {
        var e = new Error(message);
        e.code = code;
        return e;
    }

    // Drive's public web key, read from the Drive page as the hidden browser reads it; a
    // redirect there is the sign-in page
    function key() {
        if (pageKey) {
            return Promise.resolve(pageKey);
        }
        return fetch(DRIVE_PAGE, {credentials: 'include', redirect: 'manual'}).then(function (r) {
            if (r.type === 'opaqueredirect' || r.status === 401 || (r.status >= 300 && r.status < 400)) {
                throw failure('signedOut', 'Google asked to sign in again.');
            }
            return r.text();
        }).then(function (t) {
            var m = t.match(/AIza[0-9A-Za-z_-]{35}/);
            pageKey = m ? m[0] : null;
            return pageKey;
        });
    }

    function handle(message) {
        return key().then(function (k) {
            return root.GoogleDriveOps.create({api: API, origin: DRIVE, key: k, cookie: cookie,
                fetch: function (u, o) {
                    return fetch(u, o);
                }}).handle(message);
        }).then(function (reply) {
            if (!reply.ok && reply.error && reply.error.code === 'signedOut') {
                pageKey = null;
            }
            return reply;
        }, function (e) {
            return {id: message.id, ok: false, error: {code: e.code || 'network', status: 0,
                message: String(e.message || e)}};
        });
    }

    // Google checks a request's Origin against X-Origin; the background's own is the
    // extension's, so the requests this background sends (tab -1: no tab) carry Drive's
    function originRule() {
        var dnr = B && B.declarativeNetRequest;
        if (!dnr || !dnr.updateSessionRules) {
            return Promise.resolve();
        }
        var host = API.replace(/^https?:\/\//, '').replace(/[:/].*$/, '');
        return dnr.updateSessionRules({removeRuleIds: [1], addRules: [{id: 1, priority: 1,
            action: {type: 'modifyHeaders', requestHeaders: [{header: 'Origin', operation: 'set', value: DRIVE}]},
            condition: {requestDomains: [host], tabIds: [-1]}}]}).catch(function () {
            // the browser lacks session rules; X-Origin still carries Drive's origin
        });
    }

    function later() {
        if (timer) {
            return;
        }
        timer = setTimeout(function () {
            timer = null;
            connect();
        }, delay);
        delay = Math.min(delay * 2, paired ? 30000 : 4000);
    }

    function connect() {
        if (socket) {
            return;
        }
        var ws;
        try {
            ws = new WebSocket('ws://127.0.0.1:' + PORT + '/');
        } catch (e) {
            later();
            return;
        }
        socket = ws;
        ws.onopen = function () {
            storage().get().then(function (token) {
                paired = !!token;
                ws.send(JSON.stringify({type: 'hello', token: token, browser: browserName(), version: 1}));
            });
        };
        ws.onmessage = function (ev) {
            var m;
            try {
                m = JSON.parse(ev.data);
            } catch (e) {
                return;
            }
            if (m.type === 'confirm') {
                showCode(m.code);
            } else if (m.type === 'paired') {
                delay = 1000;
                paired = true;
                showCode(null);
                storage().set(m.token);
            } else if (m.type === 'rejected') {
                showCode(null);
            } else if (m.type === 'unpaired') {
                paired = false;
                storage().set(null);
            } else if (m.type === 'reset') {
                pageKey = null;
            } else if (m.type === 'ping') {
                ws.send(JSON.stringify({type: 'pong'}));
            } else if (m.op) {
                handle(m).then(function (reply) {
                    if (socket === ws) {
                        ws.send(JSON.stringify(reply));
                    }
                });
            }
        };
        ws.onclose = function () {
            if (socket === ws) {
                socket = null;
            }
            later();
        };
        ws.onerror = function () {
            // onclose follows
        };
    }

    if (B && B.alarms) {
        // a background the browser put to sleep wakes here and reconnects
        B.alarms.create('quantum-office-connect', {periodInMinutes: 1});
        B.alarms.onAlarm.addListener(function () {
            delay = 1000;
            connect();
        });
    }
    if (B && B.runtime && B.runtime.onStartup) {
        B.runtime.onStartup.addListener(connect);
    }
    originRule().then(connect);

    root.QuantumOfficeExtension = {
        // for the test page: the connection's state
        connected: function () {
            return socket !== null && socket.readyState === 1;
        }
    };
})(typeof globalThis !== 'undefined' ? globalThis : this);
