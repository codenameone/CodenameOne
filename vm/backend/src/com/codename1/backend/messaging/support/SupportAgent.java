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

/// A person on the support team, as the handler resolved them for a request:
/// the name visitors see on their replies, and whether they may change the
/// desk itself (campaigns, quiet mode, the assistant, the knowledge base).
public final class SupportAgent {
    private final String name;
    private final boolean admin;

    /// #### Parameters
    ///
    /// - `name`: the name visitors see on the agent's replies
    ///
    /// - `admin`: whether the agent may change the desk's settings, send
    ///   campaigns and feed the knowledge base
    public SupportAgent(String name, boolean admin) {
        if (name == null || name.trim().length() == 0) {
            throw new IllegalArgumentException("an agent needs a name");
        }
        this.name = name.trim();
        this.admin = admin;
    }

    /// The name visitors see.
    public String getName() {
        return name;
    }

    /// Whether the agent administers the desk.
    public boolean isAdmin() {
        return admin;
    }
}
