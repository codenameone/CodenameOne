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
package com.codenameone.office.server.support;

import com.codename1.annotations.Column;
import com.codename1.annotations.Entity;
import com.codename1.annotations.Id;

import java.time.Instant;

/// How one account's conversation stands, kept beside its messages so the
/// administrators' list reads one row per account rather than every message.
@Entity
public class SupportConversation {
    @Id(autoIncrement = false)
    // No declared type: the ORM types a key itself, with the case-sensitive
    // NO PAD collation MySQL and MariaDB need, and a declared VARCHAR drops it.
    @Column(nullable = false)
    private String owner = "";

    /// The start of the latest message, for the list.
    @Column(nullable = false, type = "VARCHAR(190)")
    private String lastBody = "";

    @Column(nullable = false)
    private Instant lastAt = Instant.EPOCH;

    @Column(nullable = false)
    private boolean lastFromSupport;

    /// The user's messages no administrator has read.
    @Column(nullable = false)
    private int unreadForSupport;

    /// The replies the user has not read.
    @Column(nullable = false)
    private int unreadForUser;

    /// The app the user last wrote from.
    @Column(nullable = false, type = "VARCHAR(190)")
    private String client = "";

    public String getOwner() {
        return owner;
    }

    public void setOwner(String owner) {
        this.owner = owner;
    }

    public String getLastBody() {
        return lastBody;
    }

    public void setLastBody(String lastBody) {
        this.lastBody = lastBody;
    }

    public Instant getLastAt() {
        return lastAt;
    }

    public void setLastAt(Instant lastAt) {
        this.lastAt = lastAt;
    }

    public boolean isLastFromSupport() {
        return lastFromSupport;
    }

    public void setLastFromSupport(boolean lastFromSupport) {
        this.lastFromSupport = lastFromSupport;
    }

    public int getUnreadForSupport() {
        return unreadForSupport;
    }

    public void setUnreadForSupport(int unreadForSupport) {
        this.unreadForSupport = unreadForSupport;
    }

    public int getUnreadForUser() {
        return unreadForUser;
    }

    public void setUnreadForUser(int unreadForUser) {
        this.unreadForUser = unreadForUser;
    }

    public String getClient() {
        return client;
    }

    public void setClient(String client) {
        this.client = client;
    }
}
