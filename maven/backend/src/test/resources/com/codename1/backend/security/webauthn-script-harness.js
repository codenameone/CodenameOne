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
// Runs /login/webauthn.js (argv[2]) against stubbed browser objects and prints
// one JSON line of what happened. Driven by WebAuthnScriptTest.
'use strict';
const fs = require('fs');
const source = fs.readFileSync(process.argv[2], 'utf8');
const mode = process.argv[3];
const calls = [];
const listeners = {};
const location = { href: '/login', search: mode === 'registered' ? '?success' : '' };
function buf(bytes) { return new Uint8Array(bytes).buffer; }
const answers = {
  '/ctx/webauthn/authenticate/options': { challenge: 'AAEC', rpId: 'localhost',
      allowCredentials: [{ type: 'public-key', id: 'AQI' }] },
  '/ctx/login/webauthn': mode === 'refused' ? { authenticated: false }
      : { authenticated: true, redirectUrl: '/next' },
  '/ctx/webauthn/register/options': { challenge: 'AAEC', rp: { id: 'localhost', name: 'x' },
      user: { id: 'BQY', name: 'ada', displayName: 'Ada' }, pubKeyCredParams: [],
      excludeCredentials: [{ type: 'public-key', id: 'AQI' }] },
  '/ctx/webauthn/register': { success: true },
  '/ctx/webauthn/register/AQI': {}
};
let got = null, created = null;
const window = {
  location,
  PublicKeyCredential: { isConditionalMediationAvailable: () => Promise.resolve(false) },
  AbortController: AbortController
};
window.PublicKeyCredential = window.PublicKeyCredential;
const sandbox = {
  window, console: { error: () => {} }, btoa, atob, Uint8Array, URLSearchParams, Promise,
  JSON, String, Error, AbortController, alert: (m) => calls.push({ alert: m }),
  PublicKeyCredential: window.PublicKeyCredential,
  navigator: { credentials: {
    get: (req) => { got = req; return Promise.resolve({ id: 'AQI', rawId: buf([1, 2]),
      type: 'public-key', authenticatorAttachment: 'platform',
      getClientExtensionResults: () => ({}),
      response: { authenticatorData: buf([9]), clientDataJSON: buf([123, 125]),
        signature: buf([7, 7]), userHandle: buf([5, 6]) } }); },
    create: (req) => { created = req; return Promise.resolve({ id: 'AQI', rawId: buf([1, 2]),
      type: 'public-key', getClientExtensionResults: () => ({}),
      response: { attestationObject: buf([161]), clientDataJSON: buf([123, 125]),
        getTransports: () => ['internal'] } }); }
  } },
  fetch: (url, init) => {
    calls.push({ url, method: init.method, headers: init.headers,
      body: init.body ? JSON.parse(init.body) : null });
    const value = answers[url];
    return Promise.resolve({ ok: value !== undefined, status: value === undefined ? 404 : 200,
      json: () => Promise.resolve(value) });
  }
};
const vm = require('vm');
vm.createContext(sandbox);
vm.runInContext(source, sandbox);
const button = { addEventListener: (type, fn) => { listeners[type] = fn; } };
const form = { action: '/ctx/webauthn/register/AQI',
  addEventListener: (type, fn) => { listeners['form-' + type] = fn; } };
const shown = {};
function el(name) { return { style: {}, set textContent(t) { shown[name] = t; } }; }
const success = el('success'), error = el('error');
const headers = { 'X-CSRF-TOKEN': 'tok' };
if (mode === 'register' || mode === 'registered' || mode === 'delete') {
  window.setupRegistration(headers, '/ctx', { getRegisterButton: () => button,
    getLabelInput: () => ({ value: 'Work laptop' }), getSuccess: () => success,
    getError: () => error, getDeleteForms: () => [form] });
  if (mode === 'register') { listeners.click(); }
  if (mode === 'delete') { listeners['form-submit']({ preventDefault: () => {} }); }
} else {
  window.setupLogin(headers, '/ctx', button);
  listeners.click();
}
setTimeout(() => {
  const view = (req) => req && { challenge: Array.from(new Uint8Array(req.publicKey.challenge)),
    ids: (req.publicKey.allowCredentials || req.publicKey.excludeCredentials || [])
      .map((c) => Array.from(new Uint8Array(c.id))),
    user: req.publicKey.user ? Array.from(new Uint8Array(req.publicKey.user.id)) : null,
    mediation: req.mediation || null };
  console.log(JSON.stringify({ calls, href: location.href, get: view(got), create: view(created),
    successShown: success.style.display !== 'none', error: shown.error || null }));
}, 50);
