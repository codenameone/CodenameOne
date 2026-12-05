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

import java.util.Map;

/// Asks what an opaque access token grants: the resource server's half of
/// RFC 7662 token introspection. [RemoteOpaqueTokenIntrospector] asks an
/// authorization server's introspection endpoint.
public interface OpaqueTokenIntrospector {
    /// The claims of an active token: `sub`, `scope`, `client_id`, `exp` and
    /// whatever else the authorization server answers, without `active`.
    ///
    /// @throws InvalidBearerTokenException when the token is not active
    /// @throws com.codename1.backend.security.AuthenticationServiceException
    /// when the authorization server could not be asked
    Map<String, Object> introspect(String token);
}
