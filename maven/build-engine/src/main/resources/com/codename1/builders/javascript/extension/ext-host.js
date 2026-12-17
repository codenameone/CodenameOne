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

// Runs the application's Java in the extension's background, in process. A Chrome service
// worker cannot start the dedicated Worker the JavaScript port normally runs the VM in, and
// the background has no document for browser_bridge.js to drive, so this file is the VM's
// host instead: it answers the ``__cn1_ext__`` host call with ext-api.js and refuses every
// other one (the background has no display; ExtensionApplication says so).
//
// Load order, in background.js or Firefox's background scripts: ext-api.js, this file,
// parparvm_runtime.js, port.js, translated_app.js, ext-start.js.
(function(global) {
  'use strict';
  if (typeof global.window === 'undefined') {
    global.window = global;
  }
  global.global = global;
  if (typeof global.getParameterByName !== 'function') {
    global.getParameterByName = function() {
      return '';
    };
  }
  var refused = {};

  function callback(id, value, error) {
    var msg = error == null
        ? { type: 'host-callback', id: id, value: value }
        : { type: 'host-callback', id: id, error: true, errorMessage: String(error) };
    // Never re-entered from inside the emit: the VM is in the middle of a drain when it emits.
    Promise.resolve().then(function() {
      global.jvm.handleMessage(msg);
    });
  }

  global.__cn1ParparDispatchMessage = function(m) {
    if (!m) {
      return;
    }
    if (m.type === 'host-call') {
      if (m.symbol === '__cn1_ext__') {
        global.cn1ExtApi.handle(m.args && m.args[0]).then(function(value) {
          callback(m.id, value == null ? null : value, null);
        }, function(e) {
          callback(m.id, null, e && e.message ? e.message : e);
        });
        return;
      }
      if (!refused[m.symbol]) {
        refused[m.symbol] = true;
        console.warn('The extension background has no display; ' + m.symbol + ' is not available there');
      }
      callback(m.id, null, 'Not available in the extension background: ' + m.symbol);
      return;
    }
    if (m.type === 'host-call-batch') {
      // Fire-and-forget display operations; nothing in the background can carry them out.
      return;
    }
    if (m.type === 'log') {
      console.log(m.message);
    } else if (m.type === 'error') {
      console.error(m.message || m.error || m);
    }
  };
})(typeof self !== 'undefined' ? self : this);
