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
// Scenario driver for the __cn1_oauth_popup__ host bridge and the oauth-redirect.js
// page. JavascriptOAuthPopupBridgeTest slices the bridge out of browser_bridge.js and
// puts it, and the page script, where the markers below are, so the code under test is
// the shipped code. Each scenario prints "name=PASS" or "name=FAIL: detail".
'use strict';

process.on('unhandledRejection', (reason) => {
  console.log('harness=FAIL: unhandled rejection ' + String(reason && reason.stack || reason));
  process.exit(1);
});

const ORIGIN = 'https://app.example.com';
const AUTH = 'https://accounts.example.com/o/auth?client_id=c&state=S1&redirect_uri=x';
const REDIRECT = ORIGIN + '/oauth-redirect.html?code=C1&state=S1';

function listeners() {
  const map = {};
  return {
    add(type, fn) { (map[type] = map[type] || []).push(fn); },
    remove(type, fn) { map[type] = (map[type] || []).filter((f) => f !== fn); },
    fire(type, event) { (map[type] || []).slice().forEach((f) => f(event)); },
    count(type) { return (map[type] || []).length; }
  };
}

const channels = [];
class FakeChannel {
  constructor(name) { this.name = name; this.onmessage = null; channels.push(this); }
  postMessage(data) {
    channels.filter((c) => c !== this && c.name === this.name && c.onmessage)
      .forEach((c) => setTimeout(() => c.onmessage({ data: data }), 0));
  }
  close() { const i = channels.indexOf(this); if (i >= 0) channels.splice(i, 1); }
}

const winEvents = listeners();
const docEvents = listeners();
let blockPopups = false;
const opened = [];
const global = {
  location: { origin: ORIGIN },
  addEventListener: (t, f) => winEvents.add(t, f),
  removeEventListener: (t, f) => winEvents.remove(t, f),
  BroadcastChannel: FakeChannel,
  document: {
    addEventListener: (t, f) => docEvents.add(t, f),
    removeEventListener: (t, f) => docEvents.remove(t, f)
  },
  open(url) {
    if (blockPopups) return null;
    const popup = { url: url, closed: false, close() { this.closed = true; } };
    opened.push(popup);
    return popup;
  }
};
const handlers = {};
const hostBridge = { register(name, fn) { handlers[name] = fn; } };

// CN1_OAUTH_POPUP_SOURCE

const bridge = handlers.__cn1_oauth_popup__;

// Runs oauth-redirect.js as the popup page at `href`, with `opener` as window.opener.
function runRedirectPage(href, opener) {
  const u = new URL(href);
  const win = {
    location: { href: href, origin: u.origin, pathname: u.pathname },
    opener: opener,
    BroadcastChannel: FakeChannel,
    history: { replaceState() {} },
    setTimeout: setTimeout,
    close() {}
  };
  const page = PAGE_SOURCE;
  new Function('window', page)(win);
}

function post(data, origin) {
  winEvents.fire('message', { data: data, origin: origin });
}

function report(name, ok, detail) {
  console.log(name + '=' + (ok ? 'PASS' : 'FAIL: ' + detail));
}

async function scenarios() {
  report('supported', bridge({ op: 'supported' }) === true, 'not supported');

  let r = bridge({ op: 'open', url: 'javascript:alert(1)' });
  report('refusesNonHttps', r.status === 2, JSON.stringify(r));

  r = bridge({ op: 'open', url: AUTH.replace('state=S1&', ''), timeoutMs: 5000 });
  report('refusesNoState', r.status === 2 && opened.length === 0, JSON.stringify(r));

  // A redirect from another origin or with another state is ignored; the right one wins.
  let p = bridge({ op: 'open', url: AUTH, timeoutMs: 5000 });
  post({ type: 'cn1-oauth-redirect', url: REDIRECT }, 'https://evil.example.com');
  post({ type: 'cn1-oauth-redirect', url: ORIGIN + '/oauth-redirect.html?code=X&state=OTHER' }, ORIGIN);
  post({ type: 'cn1-oauth-redirect', url: REDIRECT }, ORIGIN);
  r = await p;
  report('openerMessage', r.status === 0 && r.text === REDIRECT, JSON.stringify(r));
  report('listenersReleased', winEvents.count('message') === 0 && winEvents.count('focus') === 0,
      'message ' + winEvents.count('message'));

  // The real redirect page: through a severed opener, only the channel carries it.
  p = bridge({ op: 'open', url: AUTH, timeoutMs: 5000 });
  runRedirectPage(REDIRECT, null);
  r = await p;
  report('pageThroughChannel', r.status === 0 && r.text === REDIRECT, JSON.stringify(r));

  // The page through the opener posts to its own origin only.
  let target = null;
  runRedirectPage(REDIRECT, { postMessage(data, to) { target = to; } });
  report('pageTargetsOwnOrigin', target === ORIGIN, String(target));

  // The page of another origin cannot reach this sign-in over the channel either: a
  // BroadcastChannel is per origin, and the bridge checks the state as well.
  p = bridge({ op: 'open', url: AUTH, timeoutMs: 300 });
  r = await p;
  report('timeout', r.status === 1 && opened[opened.length - 1].closed, JSON.stringify(r));

  // Closed by the user: focus returns and nothing arrives within the grace.
  p = bridge({ op: 'open', url: AUTH, timeoutMs: 10000 });
  opened[opened.length - 1].closed = true;
  winEvents.fire('focus', {});
  r = await p;
  report('closedIsCancel', r.status === 1, JSON.stringify(r));

  // A redirect during the grace still wins.
  p = bridge({ op: 'open', url: AUTH, timeoutMs: 10000 });
  opened[opened.length - 1].closed = true;
  winEvents.fire('focus', {});
  post({ type: 'cn1-oauth-redirect', url: REDIRECT }, ORIGIN);
  r = await p;
  report('redirectBeatsGrace', r.status === 0, JSON.stringify(r));

  // Blocked: the bridge arms a listener, the next tap opens the popup, await answers.
  blockPopups = true;
  r = bridge({ op: 'open', url: AUTH, timeoutMs: 5000 });
  report('blockedReported', r.status === 3 && docEvents.count('click') === 1, JSON.stringify(r));
  blockPopups = false;
  const before = opened.length;
  docEvents.fire('pointerup', {});
  report('tapOpens', opened.length === before + 1 && docEvents.count('click') === 0
      && docEvents.count('pointerup') === 0, 'opened ' + (opened.length - before));
  p = bridge({ op: 'await', url: AUTH, timeoutMs: 5000 });
  post({ type: 'cn1-oauth-redirect', url: REDIRECT }, ORIGIN);
  r = await p;
  report('awaitAfterTap', r.status === 0 && r.text === REDIRECT, JSON.stringify(r));

  // The tap's sign-in is over before the application asks: it is told once, and only once.
  blockPopups = true;
  bridge({ op: 'open', url: AUTH, timeoutMs: 5000 });
  blockPopups = false;
  docEvents.fire('pointerup', {});
  post({ type: 'cn1-oauth-redirect', url: REDIRECT }, ORIGIN);
  r = await bridge({ op: 'await', url: AUTH, timeoutMs: 5000 });
  const again = await bridge({ op: 'await', url: AUTH, timeoutMs: 5000 });
  report('awaitAfterTheEnd', r.status === 0 && r.text === REDIRECT && again.status === 1,
      JSON.stringify(r) + JSON.stringify(again));

  // Enter on the prompt's button is as good as a tap; a letter is not.
  blockPopups = true;
  bridge({ op: 'open', url: AUTH, timeoutMs: 5000 });
  blockPopups = false;
  const keyed = opened.length;
  docEvents.fire('keydown', { type: 'keydown', key: 'a' });
  const letter = opened.length - keyed;
  docEvents.fire('keydown', { type: 'keydown', key: 'Enter' });
  report('enterOpens', letter === 0 && opened.length === keyed + 1 && docEvents.count('keydown') === 0,
      letter + ' ' + (opened.length - keyed));
  post({ type: 'cn1-oauth-redirect', url: REDIRECT }, ORIGIN);
  await bridge({ op: 'await', url: AUTH, timeoutMs: 5000 });

  // Await before the tap reaches the page waits for it.
  blockPopups = true;
  bridge({ op: 'open', url: AUTH, timeoutMs: 5000 });
  blockPopups = false;
  p = bridge({ op: 'await', url: AUTH, timeoutMs: 5000 });
  docEvents.fire('click', {});
  setTimeout(() => post({ type: 'cn1-oauth-redirect', url: REDIRECT }, ORIGIN), 10);
  r = await p;
  report('awaitBeforeTap', r.status === 0, JSON.stringify(r));

  // The tap's popup is blocked too: that sign-in fails, and the next one waits for its
  // own tap instead of answering with the old failure.
  blockPopups = true;
  bridge({ op: 'open', url: AUTH, timeoutMs: 5000 });
  docEvents.fire('click', {});
  r = await bridge({ op: 'await', url: AUTH, timeoutMs: 5000 });
  const firstBlocked = r.status === 2;
  bridge({ op: 'open', url: AUTH, timeoutMs: 5000 });
  blockPopups = false;
  p = bridge({ op: 'await', url: AUTH, timeoutMs: 5000 });
  docEvents.fire('click', {});
  setTimeout(() => post({ type: 'cn1-oauth-redirect', url: REDIRECT }, ORIGIN), 10);
  r = await p;
  report('blockedTwiceThenRetry', firstBlocked && r.status === 0, JSON.stringify(r));
  process.exit(0);
}

scenarios();
