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
package com.codename1.backend.security;

import com.codename1.backend.HttpServer;

/// The browser script Spring Security serves at `/login/webauthn.js`, with the
/// same two entry points, so a page written for Spring's works unchanged:
///
/// ```html
/// <script src="/login/webauthn.js"></script>
/// <script>
///   setupLogin({"X-CSRF-TOKEN": "..."}, "", document.getElementById("passkey"));
/// </script>
/// ```
///
/// - `setupLogin(headers, contextPath, signinButton)`: a click asks for the
/// options, has the browser sign with a passkey, posts the answer to
/// `/login/webauthn` and goes to the `redirectUrl` it is answered with. Where the
/// browser offers passkeys in the username field's autofill (conditional
/// mediation), that request is started at once and a click aborts it. A
/// sign-in that fails goes to `contextPath + "/login?error"`, as Spring's does.
/// - `setupRegistration(headers, contextPath, ui)`: `ui` has Spring's getters --
/// `getRegisterButton()`, `getLabelInput()`, `getSuccess()`, `getError()`,
/// `getErrorPopup()`? and `getDeleteForms()` -- any of which may be absent. A
/// registration or a removal that works goes to
/// `contextPath + "/webauthn/register?success"`.
///
/// `headers` are added to every request: the CSRF header, for a chain that
/// checks it. Binary values cross as base64url, as the endpoints expect.
final class WebAuthnScript {
    static final String PATH = "/login/webauthn.js";

    private static final String SOURCE = ""
            + "(function () {\n"
            + "  'use strict';\n"
            + "  function enc(buf) {\n"
            + "    var b = new Uint8Array(buf), s = '';\n"
            + "    for (var i = 0; i < b.length; i++) { s += String.fromCharCode(b[i]); }\n"
            + "    return btoa(s).replace(/\\+/g, '-').replace(/\\//g, '_').replace(/=+$/, '');\n"
            + "  }\n"
            + "  function dec(text) {\n"
            + "    var s = text.replace(/-/g, '+').replace(/_/g, '/');\n"
            + "    while (s.length % 4) { s += '='; }\n"
            + "    var bin = atob(s), out = new Uint8Array(bin.length);\n"
            + "    for (var i = 0; i < bin.length; i++) { out[i] = bin.charCodeAt(i); }\n"
            + "    return out.buffer;\n"
            + "  }\n"
            + "  function ids(list) {\n"
            + "    return (list || []).map(function (c) {\n"
            + "      var copy = {}; for (var k in c) { copy[k] = c[k]; }\n"
            + "      copy.id = dec(c.id); return copy;\n"
            + "    });\n"
            + "  }\n"
            + "  function send(method, url, headers, body) {\n"
            + "    var h = {'Content-Type': 'application/json'};\n"
            + "    for (var k in (headers || {})) { h[k] = headers[k]; }\n"
            + "    return fetch(url, {method: method, headers: h, credentials: 'same-origin',\n"
            + "      body: body === undefined ? undefined : JSON.stringify(body)});\n"
            + "  }\n"
            + "  function supported() {\n"
            + "    return !!(window.PublicKeyCredential && navigator.credentials);\n"
            + "  }\n"
            + "  var pending = null;\n"
            + "  function authenticate(headers, contextPath, conditional) {\n"
            + "    if (pending) { pending.abort(); }\n"
            + "    var abort = window.AbortController ? new AbortController() : null;\n"
            + "    pending = abort;\n"
            + "    return send('POST', contextPath + '/webauthn/authenticate/options', headers)\n"
            + "      .then(function (r) {\n"
            + "        if (!r.ok) { throw new Error('Could not fetch authentication options: HTTP ' + r.status); }\n"
            + "        return r.json();\n"
            + "      })\n"
            + "      .then(function (options) {\n"
            + "        var publicKey = {}; for (var k in options) { publicKey[k] = options[k]; }\n"
            + "        publicKey.challenge = dec(options.challenge);\n"
            + "        if (options.allowCredentials) { publicKey.allowCredentials = ids(options.allowCredentials); }\n"
            + "        var request = {publicKey: publicKey};\n"
            + "        if (conditional) { request.mediation = 'conditional'; }\n"
            + "        if (abort) { request.signal = abort.signal; }\n"
            + "        return navigator.credentials.get(request);\n"
            + "      })\n"
            + "      .then(function (cred) {\n"
            + "        var r = cred.response;\n"
            + "        return send('POST', contextPath + '/login/webauthn', headers, {\n"
            + "          id: cred.id, rawId: enc(cred.rawId), credType: cred.type,\n"
            + "          response: {authenticatorData: enc(r.authenticatorData),\n"
            + "            clientDataJSON: enc(r.clientDataJSON), signature: enc(r.signature),\n"
            + "            userHandle: r.userHandle ? enc(r.userHandle) : null},\n"
            + "          clientExtensionResults: cred.getClientExtensionResults ? cred.getClientExtensionResults() : {},\n"
            + "          authenticatorAttachment: cred.authenticatorAttachment || null\n"
            + "        });\n"
            + "      })\n"
            + "      .then(function (r) { return r.json().catch(function () { return null; }); })\n"
            + "      .then(function (answer) {\n"
            + "        if (!answer || !answer.authenticated || !answer.redirectUrl) {\n"
            + "          throw new Error('Authentication failed');\n"
            + "        }\n"
            + "        return answer.redirectUrl;\n"
            + "      });\n"
            + "  }\n"
            + "  function signIn(headers, contextPath, conditional) {\n"
            + "    return authenticate(headers, contextPath, conditional).then(function (url) {\n"
            + "      window.location.href = url;\n"
            + "    }, function (err) {\n"
            + "      // A conditional request is aborted by a click, and refused quietly\n"
            + "      // when the user picks nothing: neither is a failed sign-in.\n"
            + "      if (conditional || (err && err.name === 'AbortError')) { return; }\n"
            + "      console.error(err);\n"
            + "      window.location.href = contextPath + '/login?error';\n"
            + "    });\n"
            + "  }\n"
            + "  window.setupLogin = function (headers, contextPath, signinButton) {\n"
            + "    if (signinButton) {\n"
            + "      signinButton.addEventListener('click', function () {\n"
            + "        if (!supported()) { alert('WebAuthn is not supported'); return; }\n"
            + "        signIn(headers, contextPath, false);\n"
            + "      });\n"
            + "    }\n"
            + "    if (supported() && PublicKeyCredential.isConditionalMediationAvailable) {\n"
            + "      PublicKeyCredential.isConditionalMediationAvailable().then(function (yes) {\n"
            + "        if (yes) { signIn(headers, contextPath, true); }\n"
            + "      });\n"
            + "    }\n"
            + "  };\n"
            + "  function register(headers, contextPath, label) {\n"
            + "    return send('POST', contextPath + '/webauthn/register/options', headers)\n"
            + "      .then(function (r) {\n"
            + "        if (!r.ok) { throw new Error('Could not fetch registration options: HTTP ' + r.status); }\n"
            + "        return r.json();\n"
            + "      })\n"
            + "      .then(function (options) {\n"
            + "        var publicKey = {}; for (var k in options) { publicKey[k] = options[k]; }\n"
            + "        publicKey.challenge = dec(options.challenge);\n"
            + "        var user = {}; for (var u in options.user) { user[u] = options.user[u]; }\n"
            + "        user.id = dec(options.user.id);\n"
            + "        publicKey.user = user;\n"
            + "        if (options.excludeCredentials) { publicKey.excludeCredentials = ids(options.excludeCredentials); }\n"
            + "        return navigator.credentials.create({publicKey: publicKey});\n"
            + "      })\n"
            + "      .then(function (cred) {\n"
            + "        var r = cred.response;\n"
            + "        return send('POST', contextPath + '/webauthn/register', headers, {publicKey: {\n"
            + "          credential: {id: cred.id, rawId: enc(cred.rawId), type: cred.type,\n"
            + "            response: {attestationObject: enc(r.attestationObject),\n"
            + "              clientDataJSON: enc(r.clientDataJSON),\n"
            + "              transports: r.getTransports ? r.getTransports() : []},\n"
            + "            clientExtensionResults: cred.getClientExtensionResults ? cred.getClientExtensionResults() : {},\n"
            + "            authenticatorAttachment: cred.authenticatorAttachment || null},\n"
            + "          label: label}});\n"
            + "      })\n"
            + "      .then(function (r) { return r.json().catch(function () { return null; }); })\n"
            + "      .then(function (answer) {\n"
            + "        if (!answer || !answer.success) {\n"
            + "          throw new Error('Registration failed' + (answer && answer.error ? ': ' + answer.error : ''));\n"
            + "        }\n"
            + "      });\n"
            + "  }\n"
            + "  function get(ui, name) { return ui && typeof ui[name] === 'function' ? ui[name]() : null; }\n"
            + "  function show(el, on) { if (el) { el.style.display = on ? '' : 'none'; } }\n"
            + "  window.setupRegistration = function (headers, contextPath, ui) {\n"
            + "    var error = get(ui, 'getError'), popup = get(ui, 'getErrorPopup') || error;\n"
            + "    function fail(message) {\n"
            + "      if (error) { error.textContent = message; }\n"
            + "      show(popup, true);\n"
            + "    }\n"
            + "    show(get(ui, 'getSuccess'), false);\n"
            + "    show(popup, false);\n"
            + "    if (!supported()) { fail('WebAuthn is not supported'); return; }\n"
            + "    if (new URLSearchParams(window.location.search).has('success')) {\n"
            + "      show(get(ui, 'getSuccess'), true);\n"
            + "    }\n"
            + "    var button = get(ui, 'getRegisterButton');\n"
            + "    if (button) {\n"
            + "      button.addEventListener('click', function () {\n"
            + "        show(popup, false);\n"
            + "        var input = get(ui, 'getLabelInput');\n"
            + "        register(headers, contextPath, input ? input.value : '').then(function () {\n"
            + "          window.location.href = contextPath + '/webauthn/register?success';\n"
            + "        }, function (err) { console.error(err); fail(err.message); });\n"
            + "      });\n"
            + "    }\n"
            + "    (get(ui, 'getDeleteForms') || []).forEach(function (form) {\n"
            + "      form.addEventListener('submit', function (event) {\n"
            + "        event.preventDefault();\n"
            + "        send('DELETE', form.action, headers).then(function (r) {\n"
            + "          if (!r.ok) { throw new Error('Could not remove the passkey: HTTP ' + r.status); }\n"
            + "          window.location.href = contextPath + '/webauthn/register?success';\n"
            + "        }).catch(function (err) { console.error(err); fail(err.message); });\n"
            + "      });\n"
            + "    });\n"
            + "  };\n"
            + "})();\n";

    private WebAuthnScript() {
    }

    /// The script, as `GET /login/webauthn.js` answers it.
    static HttpServer.Response response() {
        java.util.Map<String, String> headers = new java.util.LinkedHashMap<String, String>();
        headers.put("Cache-Control", "no-cache");
        try {
            return new HttpServer.Response(200, "text/javascript;charset=utf-8",
                    SOURCE.getBytes("UTF-8"), headers);
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
