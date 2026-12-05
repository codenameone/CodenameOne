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

import com.codename1.backend.security.Authentication;
import com.codename1.backend.security.AuthenticationProvider;
import com.codename1.backend.security.GrantedAuthority;
import com.codename1.backend.security.SimpleGrantedAuthority;
import com.codename1.backend.security.oauth2.core.OAuth2Parameters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// Authenticates a bearer token by introspecting it. Each scope the token
/// was granted becomes a `SCOPE_` authority, as it does for a JWT.
public final class OpaqueTokenAuthenticationProvider implements AuthenticationProvider {
    private final OpaqueTokenIntrospector introspector;

    public OpaqueTokenAuthenticationProvider(OpaqueTokenIntrospector introspector) {
        if (introspector == null) {
            throw new IllegalArgumentException("introspector cannot be null");
        }
        this.introspector = introspector;
    }

    @Override
    public Authentication authenticate(Authentication authentication) {
        if (!(authentication instanceof BearerTokenAuthenticationToken)) {
            return null;
        }
        BearerTokenAuthenticationToken bearer = (BearerTokenAuthenticationToken) authentication;
        Map<String, Object> claims = introspector.introspect(bearer.getToken());
        List<GrantedAuthority> authorities = new ArrayList<GrantedAuthority>();
        Object scope = claims.get("scope");
        if (scope instanceof String) {
            // Not String.split: the compiled runtime has no regex there.
            for (String one : OAuth2Parameters.scopes((String) scope)) {
                authorities.add(new SimpleGrantedAuthority("SCOPE_" + one));
            }
        }
        BearerTokenAuthentication result = new BearerTokenAuthentication(bearer.getToken(), claims,
                authorities);
        result.setDetails(bearer.getDetails());
        return result;
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return BearerTokenAuthenticationToken.class.isAssignableFrom(authentication);
    }
}
