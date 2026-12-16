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
package com.codename1.backend.security.oauth2.server.authorization;

import com.codename1.backend.security.Authentication;
import java.util.Map;

/// Records facts about the signed-in principal on an authorization when it is
/// granted, for a token customizer to read later through
/// [OAuth2TokenContext#getPrincipalAttributes()].
///
/// Spring Authorization Server stored the whole `Authentication` on the
/// authorization, so a customizer could ask what kind of principal signed in
/// -- an application's own user, a social login, a first-party OIDC session --
/// and read its subject. The backend keeps only the principal's name on the
/// authorization, and the name is often an email address, which another account
/// can hold later. A server that must tell them apart records what it needs
/// here instead:
///
/// ```java
/// as.principalAttributes(authentication -> {
///     Object principal = authentication.getPrincipal();
///     return principal instanceof MyUser
///             ? Collections.singletonMap("sub", (Object) ((MyUser) principal).getSubject())
///             : null;
/// });
/// ```
///
/// The map is stored with the authorization, so it outlives the session and is
/// what every refresh of that authorization sees. Its values must be strings,
/// numbers, booleans, or lists and maps of those; anything else is refused when
/// the authorization is granted.
public interface PrincipalAttributes {
    /// The attributes to record for `authentication`; null or empty for none.
    /// @param authentication the signed-in principal granting the authorization
    /// @return the attributes to store with the authorization
    Map<String, Object> attributesOf(Authentication authentication);
}
