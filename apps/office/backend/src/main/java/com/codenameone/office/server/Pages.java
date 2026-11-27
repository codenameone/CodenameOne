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
package com.codenameone.office.server;

import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.RestController;
import com.codenameone.office.server.account.RegistrationPolicy;

import java.io.IOException;

/// The pages the server renders itself: `/register`, where a browser opens an
/// account with a password, and the page a refused federated sign-in ends on.
/// Plain markup, like the sign-in page at `/login`.
///
/// The form posts to `/api/account/register`, the same call the app makes, so
/// the [RegistrationPolicy] is enforced in one place; the page only says in
/// advance what the policy is.
@RestController
public class Pages {
    public static final String REGISTER = "/register";

    private final RegistrationPolicy policy;

    public Pages(RegistrationPolicy policy) {
        this.policy = policy;
    }

    @GetMapping(REGISTER)
    public HttpServer.Response register() throws IOException {
        if (RegistrationPolicy.CLOSED.equals(policy.mode())) {
            return page(200, "Create an account", "<p role=\"status\">This server is not "
                    + "opening new accounts. Ask its administrator for one.</p>\n"
                    + "<p><a href=\"/login\">Sign in</a></p>\n");
        }
        StringBuilder body = new StringBuilder(2048);
        body.append("<form id=\"register\">\n<h2>Create an account</h2>\n");
        if (RegistrationPolicy.INVITE.equals(policy.mode())) {
            body.append("<p>Accounts here are by invitation: use the address you were "
                    + "invited at.</p>\n");
        }
        if (!policy.domains().isEmpty()) {
            body.append("<p>Addresses at ").append(escape(String.join(", ", policy.domains())))
                    .append(" only.</p>\n");
        }
        body.append("<p role=\"alert\" id=\"problem\" hidden></p>\n"
                + "<p><label for=\"email\">E-mail</label>\n<input type=\"email\" id=\"email\" "
                + "name=\"email\" required autofocus autocomplete=\"username\"></p>\n"
                + "<p><label for=\"password\">Password</label>\n<input type=\"password\" "
                + "id=\"password\" name=\"password\" required minlength=\"8\" "
                + "autocomplete=\"new-password\"></p>\n"
                + "<button type=\"submit\">Create account</button>\n</form>\n"
                + "<p id=\"done\" role=\"status\" hidden>Your account is ready. "
                + "<a href=\"/login\">Sign in</a></p>\n"
                + "<p><a href=\"/login\">Already have an account? Sign in</a></p>\n"
                + "<script>\n"
                + "document.getElementById('register').addEventListener('submit', function (e) {\n"
                + "  e.preventDefault();\n"
                + "  var problem = document.getElementById('problem');\n"
                + "  problem.hidden = true;\n"
                + "  fetch('/api/account/register', {method: 'POST', headers: "
                + "{'Content-Type': 'application/json'}, body: JSON.stringify({\n"
                + "    email: document.getElementById('email').value,\n"
                + "    password: document.getElementById('password').value})})\n"
                + "  .then(function (r) {\n"
                + "    if (r.ok) {\n"
                + "      document.getElementById('register').hidden = true;\n"
                + "      document.getElementById('done').hidden = false;\n"
                + "      return null;\n"
                + "    }\n"
                + "    return r.text().then(function (t) {\n"
                + "      var m = 'The account could not be created.';\n"
                + "      try { var j = JSON.parse(t); if (j.message) { m = j.message; } } "
                + "catch (ignored) { }\n"
                + "      problem.textContent = m;\n"
                + "      problem.hidden = false;\n"
                + "    });\n"
                + "  });\n"
                + "});\n"
                + "</script>\n");
        return page(200, "Create an account", body.toString());
    }

    /// A whole page around `body`, which is markup already escaped.
    static HttpServer.Response page(int status, String title, String body) throws IOException {
        String html = "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n"
                + "<title>" + escape(title) + "</title>\n</head>\n<body>\n" + body
                + "</body>\n</html>\n";
        return new HttpServer.Response(status, "text/html; charset=utf-8", html.getBytes("UTF-8"))
                .header("Cache-Control", "no-store");
    }

    /// Text made safe for markup and attribute values.
    static String escape(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int iter = 0; iter < text.length(); iter++) {
            char c = text.charAt(iter);
            switch (c) {
                case '<':
                    out.append("&lt;");
                    break;
                case '>':
                    out.append("&gt;");
                    break;
                case '&':
                    out.append("&amp;");
                    break;
                case '"':
                    out.append("&quot;");
                    break;
                case '\'':
                    out.append("&#39;");
                    break;
                default:
                    out.append(c);
            }
        }
        return out.toString();
    }
}
