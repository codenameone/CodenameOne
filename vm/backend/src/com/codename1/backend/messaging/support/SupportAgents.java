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
package com.codename1.backend.messaging.support;

import com.codename1.backend.HttpServer;
import com.codename1.backend.security.AnonymousAuthenticationToken;
import com.codename1.backend.security.Authentication;
import com.codename1.backend.security.GrantedAuthority;
import com.codename1.backend.security.SecurityContextHolder;

/// Tells the support handler which of your server's signed-in users are on
/// the support team. Set one with `SupportHandler.setAgents`, and agents sign
/// in to the inbox with their ordinary account: no separate agent password,
/// and removing the role from an account takes the inbox away at once.
///
/// Tokens added with `SupportHandler.addAgent` keep working beside it, for a
/// desk with no accounts of its own.
public interface SupportAgents {
    /// The agent behind an agent request, or null when the request's user is
    /// not on the team.
    SupportAgent resolve(HttpServer.Request request);

    /// Reads agents from the security context your security configuration
    /// fills for each request: an authenticated user holding `agentAuthority`
    /// is an agent, and one holding `adminAuthority` an administrator too.
    ///
    /// ```java
    /// support.setAgents(SupportAgents.securityContext("ROLE_SUPPORT", "ROLE_SUPPORT_ADMIN"));
    /// ```
    ///
    /// #### Parameters
    ///
    /// - `agentAuthority`: the authority that makes a user an agent
    ///
    /// - `adminAuthority`: the authority that makes an agent an
    ///   administrator, or null for none
    static SupportAgents securityContext(final String agentAuthority, final String adminAuthority) {
        return new SupportAgents() {
            @Override
            public SupportAgent resolve(HttpServer.Request request) {
                Authentication a = SecurityContextHolder.getContext().getAuthentication();
                if (a == null || !a.isAuthenticated() || a.getName() == null
                        || a instanceof AnonymousAuthenticationToken || a.getAuthorities() == null) {
                    return null;
                }
                boolean agent = false;
                boolean admin = false;
                for (GrantedAuthority g : a.getAuthorities()) {
                    String n = g == null ? null : g.getAuthority();
                    agent |= n != null && n.equals(agentAuthority);
                    admin |= n != null && n.equals(adminAuthority);
                }
                return agent || admin ? new SupportAgent(a.getName(), admin) : null;
            }
        };
    }
}
