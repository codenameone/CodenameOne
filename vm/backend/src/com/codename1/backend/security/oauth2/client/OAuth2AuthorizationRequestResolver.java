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
package com.codename1.backend.security.oauth2.client;

import com.codename1.backend.HttpServer;

/// Decides whether a request starts a sign-in at an identity provider, and
/// what is asked of the provider when it does.
public interface OAuth2AuthorizationRequestResolver {
    /// The request to send the browser away with, or null when `request` does
    /// not start a sign-in.
    OAuth2AuthorizationRequest resolve(HttpServer.Request request);

    /// The authorization request for an explicitly named registration, whatever
    /// the path -- Spring's overload, for a flow that starts somewhere other
    /// than `/oauth2/authorization/{id}`. Null when it cannot be resolved; a
    /// resolver that only reads the path answers null here.
    default OAuth2AuthorizationRequest resolve(HttpServer.Request request,
                                               String clientRegistrationId) {
        return null;
    }
}
