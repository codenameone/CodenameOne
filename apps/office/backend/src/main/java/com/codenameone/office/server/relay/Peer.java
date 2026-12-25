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
package com.codenameone.office.server.relay;

/// Who one connection is: kept on the connection as its attachment.
final class Peer {
    final String username;
    final String documentId;
    final String role;
    /// When the hub last read this role from the store, in milliseconds. Read and
    /// written only under the hub's lock.
    long checkedAt;
    /// Whether the peer has said hello and been sent the log. Read and written
    /// only under the hub's lock.
    boolean joined;
    /// Whether the last role check found no access at all, rather than a different role
    /// or a store that could not answer: the first ends the app's session, the others
    /// make it reconnect. Read and written only under the hub's lock.
    boolean gone;

    Peer(String username, String documentId, String role) {
        this.username = username;
        this.documentId = documentId;
        this.role = role;
        this.checkedAt = System.currentTimeMillis();
    }
}
