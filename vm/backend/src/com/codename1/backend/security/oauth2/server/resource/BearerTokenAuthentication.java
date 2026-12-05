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
package com.codename1.backend.security.oauth2.server.resource;

import com.codename1.backend.security.AbstractAuthenticationToken;
import com.codename1.backend.security.GrantedAuthority;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/// Who an opaque bearer token said the request is from, as its
/// introspection answered.
public final class BearerTokenAuthentication extends AbstractAuthenticationToken {
    private final String token;
    private final Map<String, Object> attributes;
    private final String name;

    /// Named after the token's `sub`, or its `client_id` when it has none.
    public BearerTokenAuthentication(String token, Map<String, Object> attributes,
                                     Collection<? extends GrantedAuthority> authorities) {
        super(authorities);
        this.token = token;
        this.attributes = Collections.unmodifiableMap(new LinkedHashMap<String, Object>(attributes));
        Object sub = attributes.get("sub");
        Object client = attributes.get("client_id");
        this.name = sub instanceof String ? (String) sub : client instanceof String ? (String) client : null;
        super.setAuthenticated(true);
    }

    /// What introspection answered for the token.
    public Map<String, Object> getTokenAttributes() {
        return attributes;
    }

    @Override
    public Object getPrincipal() {
        return name;
    }

    @Override
    public Object getCredentials() {
        return token;
    }

    @Override
    public String getName() {
        return name;
    }
}
