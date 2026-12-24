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
 * You should have received a copy of the GNU General Public License
 * version 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */

// The page's end of the companion browser extension (com.codename1.extension).
//
// The extension injects a content script (bridge.js) into the application's own pages.
// Both sides talk with window.postMessage, tagged with ``cn1ext``: "page" for what this
// script sends, "ext" for what the content script sends. Nothing secret crosses here --
// guides travel from the page to the extension, and only the values the user confirmed
// travel back -- so a message any script on the page could have sent is no worse than
// what the application could do itself.
//
// Messages the extension sends wait in a queue until the application's receiving thread
// asks for the next one, so nothing is lost while the application is still booting.
(function(global) {
  'use strict';
  if (global.cn1ExtensionHost) {
    return;
  }
  // One of the extension's own pages (popup, options, side panel): ext-api.js loaded first
  // and answers every operation with the browser's extension APIs.
  if (global.cn1ExtApi) {
    global.cn1ExtensionHost = { handle: global.cn1ExtApi.handle };
    if (global.cn1HostBridge && typeof global.cn1HostBridge.register === 'function') {
      global.cn1HostBridge.register('__cn1_ext__', global.cn1ExtApi.handle);
    }
    return;
  }
  var version = null;
  var queue = [];
  var waiters = [];
  var probes = [];

  function targetOrigin() {
    var origin = global.location && global.location.origin;
    return origin && origin !== 'null' ? origin : '*';
  }

  function send(msg) {
    global.postMessage({ cn1ext: 'page', msg: msg }, targetOrigin());
  }

  function deliver(msg) {
    if (msg.type === 'ready') {
      version = msg.version ? String(msg.version) : 'unknown';
      var pending = probes;
      probes = [];
      for (var i = 0; i < pending.length; i++) {
        pending[i](version);
      }
    }
    var text = JSON.stringify(msg);
    if (waiters.length) {
      waiters.shift()(text);
    } else {
      queue.push(text);
    }
  }

  global.addEventListener('message', function(event) {
    if (event.source !== global) {
      return;
    }
    var data = event.data;
    if (!data || data.cn1ext !== 'ext' || !data.msg || typeof data.msg.type !== 'string') {
      return;
    }
    deliver(data.msg);
  });

  var host = {
    // Answers the extension version, or null when nothing answers within ``timeout`` ms.
    probe: function(timeout) {
      if (version) {
        return Promise.resolve(version);
      }
      return new Promise(function(resolve) {
        var done = false;
        var finish = function(value) {
          if (!done) {
            done = true;
            // One that timed out is not kept until an extension answers, which may be never.
            probes = probes.filter(function(p) {
              return p !== finish;
            });
            resolve(value);
          }
        };
        probes.push(finish);
        send({ type: 'hello' });
        setTimeout(function() {
          finish(version);
        }, timeout == null ? 500 : timeout);
      });
    },
    post: function(json) {
      var msg = typeof json === 'string' ? JSON.parse(json) : json;
      if (!msg || typeof msg.type !== 'string') {
        throw new Error('A browser extension message needs a type');
      }
      send(msg);
      return null;
    },
    // Resolves with the next message the extension sent, as JSON.
    next: function() {
      if (queue.length) {
        return Promise.resolve(queue.shift());
      }
      return new Promise(function(resolve) {
        waiters.push(resolve);
      });
    },
    version: function() {
      return version;
    }
  };
  // The handler for the worker's ``__cn1_ext__`` host call. browser_bridge.js registers it
  // when it builds the host bridge, because this script loads first; registering here as well
  // covers a page that loads it later.
  host.handle = function(request) {
    var op = request && request.op;
    if (op === 'context') {
      return 'app';
    }
    if (op === 'probe') {
      return host.probe(500);
    }
    if (op === 'post') {
      return host.post(request.body);
    }
    if (op === 'next') {
      return host.next();
    }
    throw new Error('Unknown browser extension operation ' + op);
  };
  global.cn1ExtensionHost = host;
  if (global.cn1HostBridge && typeof global.cn1HostBridge.register === 'function') {
    global.cn1HostBridge.register('__cn1_ext__', host.handle);
  }

  // Announce the page, so the extension can deliver what waited for the application to open
  // -- a tap in its popup, the outcome of a guide whose tab outlived the application's.
  send({ type: 'hello' });
})(typeof window !== 'undefined' ? window : this);
