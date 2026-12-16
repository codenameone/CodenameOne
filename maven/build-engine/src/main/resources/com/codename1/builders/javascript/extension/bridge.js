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

// Runs in the Codename One web application's own pages (the javascript.extension.appUrls
// build hint) and carries messages between the page (js/cn1-extension-host.js) and the
// extension's background. Only messages the page posts to itself are accepted, and only
// ones tagged for the extension.
(function() {
  'use strict';
  var ext = (typeof browser !== 'undefined' && browser.runtime) ? browser : chrome;
  var origin = location.origin && location.origin !== 'null' ? location.origin : '*';

  // This script starts before the page's own scripts, so a message from the extension can
  // arrive before js/cn1-extension-host.js listens; posted then, it would be lost. Hold them
  // until the page has spoken (its host script says hello as it loads).
  var pageListening = false;
  var held = [];

  function toPage(msg) {
    if (!pageListening) {
      held.push(msg);
      return;
    }
    window.postMessage({ cn1ext: 'ext', msg: msg }, origin);
  }

  window.addEventListener('message', function(event) {
    if (event.source !== window) {
      return;
    }
    var data = event.data;
    if (!data || data.cn1ext !== 'page' || !data.msg || typeof data.msg.type !== 'string') {
      return;
    }
    if (!pageListening) {
      pageListening = true;
      held.splice(0).forEach(toPage);
    }
    ext.runtime.sendMessage({ cn1: 'from-page', msg: data.msg }).then(function(answer) {
      if (answer && answer.type) {
        toPage(answer);
      }
    }, function() {
      // The extension was updated or removed under a running page; nothing to deliver to.
    });
  });

  ext.runtime.onMessage.addListener(function(request) {
    if (request && request.cn1 === 'to-page' && request.msg) {
      toPage(request.msg);
    }
    return false;
  });
})();
