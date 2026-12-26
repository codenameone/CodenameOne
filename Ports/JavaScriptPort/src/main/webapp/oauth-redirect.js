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
// The redirect page of SystemBrowser's popup sign-in on the web. Posts this page's
// URL (which carries the code and state) to the application that opened the popup,
// on two channels: window.opener, which a provider's Cross-Origin-Opener-Policy can
// sever, and a same-origin BroadcastChannel, which it cannot. Both are restricted to
// this page's own origin; the application checks the state. See __cn1_oauth_popup__
// in browser_bridge.js.
(function(win) {
  'use strict';
  var message = { type: 'cn1-oauth-redirect', url: String(win.location.href) };
  try {
    if (win.opener && win.opener !== win) {
      win.opener.postMessage(message, win.location.origin);
    }
  } catch (err) {
    // A severed or cross-origin opener; the channel below still carries it.
  }
  try {
    if (typeof win.BroadcastChannel === 'function') {
      var channel = new win.BroadcastChannel('cn1-oauth-redirect');
      channel.postMessage(message);
      channel.close();
    }
  } catch (err) {
    // No channel; the opener path above is all there is.
  }
  // Drop the code from the address bar before anything else can read it from history.
  try {
    win.history.replaceState(null, '', win.location.pathname);
  } catch (err) {
    // Not fatal.
  }
  win.setTimeout(function() {
    try { win.close(); } catch (err) { /* left open; the page says so */ }
  }, 300);
})(window);
