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
package com.codename1.backend.support;

import com.codename1.backend.HttpServer;
import com.codename1.backend.security.AnonymousAuthenticationToken;
import com.codename1.backend.security.Authentication;
import com.codename1.backend.security.SecurityContext;
import com.codename1.backend.security.SecurityContextHolder;

/// Tells the support handler who is signed in to your server. Set one with
/// `SupportHandler.setIdentity`, and a visitor who is signed in to your app
/// or site chats as their account rather than as an anonymous visitor.
///
/// The handler asks on the visitor requests it serves. An app sends its own
/// session token, as it does to the rest of your server. The web widget
/// signs in through a popup on your server's own origin, because a browser
/// does not send a site's cookies to a frame embedded in another site.
public interface SupportIdentity {
    /// The account behind a request, or null when it isn't signed in.
    SupportUser resolve(HttpServer.Request request);

    /// Reads the account from the security context, which your security
    /// configuration fills for each request: the authentication's name is
    /// the account id, and an address-shaped name is also its email.
    static SupportIdentity securityContext() {
        return new SupportIdentity() {
            @Override
            public SupportUser resolve(HttpServer.Request request) {
                SecurityContext ctx = SecurityContextHolder.getContext();
                Authentication a = ctx == null ? null : ctx.getAuthentication();
                if (a == null || !a.isAuthenticated() || a.getName() == null
                        || a instanceof AnonymousAuthenticationToken) {
                    return null;
                }
                String n = a.getName();
                return new SupportUser(n, n, n.indexOf('@') > 0 ? n : null);
            }
        };
    }
}
