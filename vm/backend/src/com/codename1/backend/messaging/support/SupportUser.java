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

/// A visitor the server has signed in: an account of yours, not a claim the
/// visitor typed. A conversation started or joined by a signed-in visitor is
/// tied to the account, and only that account can read it or write to it.
public final class SupportUser {
    private final String id;
    private final String name;
    private final String email;

    /// A signed-in visitor.
    ///
    /// #### Parameters
    ///
    /// - `id`: the account's stable id; required
    ///
    /// - `name`: the name to show agents, or null
    ///
    /// - `email`: the account's verified address, or null
    public SupportUser(String id, String name, String email) {
        if (id == null || id.length() == 0) {
            throw new IllegalArgumentException("an account id is required");
        }
        this.id = id;
        this.name = name;
        this.email = email;
    }

    /// The account id.
    public String getId() {
        return id;
    }

    /// The display name, or null.
    public String getName() {
        return name;
    }

    /// The verified address, or null.
    public String getEmail() {
        return email;
    }
}
