/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.backend.mvc;

import com.codename1.backend.HttpServer;
import com.codename1.backend.security.CsrfToken;
import com.codename1.impl.backend.security.SecuritySupport;

import java.util.LinkedHashMap;
import java.util.Map;

/// Request-owned model shared by a controller and its compiled view.
public final class Model {
    private final Map<String, Object> values = new LinkedHashMap<String, Object>();

    public Model() {}

    Model(HttpServer.Request request) {
        values.put("_csrf", new DeferredCsrf(request));
    }

    // Keep the deferred value in the map so merging models does not resolve it or lose it.
    private static final class DeferredCsrf {
        private final HttpServer.Request request;
        private CsrfToken token;
        private boolean resolved;

        DeferredCsrf(HttpServer.Request request) {
            this.request = request;
        }

        CsrfToken get() {
            if (!resolved) {
                token = SecuritySupport.csrfToken(request);
                resolved = true;
            }
            return token;
        }

        String parameterName() {
            if (resolved) {
                return token == null ? null : token.getParameterName();
            }
            return SecuritySupport.csrfParameterName(request);
        }
    }

    /// The name of the CSRF parameter, or null when there is no token. Asking
    /// for the name never makes the token, so it starts no session.
    public String csrfParameterName() {
        Object value = values.get("_csrf");
        if (value instanceof DeferredCsrf) {
            return ((DeferredCsrf) value).parameterName();
        }
        return value instanceof CsrfToken ? ((CsrfToken) value).getParameterName() : null;
    }

    public Model addAttribute(String name, Object value) {
        values.put(name, value);
        return this;
    }

    public Object getAttribute(String name) {
        Object value = values.get(name);
        return value instanceof DeferredCsrf ? ((DeferredCsrf) value).get() : value;
    }

    public boolean containsAttribute(String name) {
        return values.containsKey(name);
    }

    public Model addAllAttributes(Model other) {
        values.putAll(other.values);
        return this;
    }
}
