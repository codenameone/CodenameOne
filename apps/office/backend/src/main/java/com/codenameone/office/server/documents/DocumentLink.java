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
package com.codenameone.office.server.documents;

import com.codename1.annotations.Column;
import com.codename1.annotations.Entity;
import com.codename1.annotations.Id;

import java.time.Instant;

/// One public link to a document. The key is the SHA-256 of the link's token, in
/// hex: the token itself is never stored, so a copy of the database opens nothing,
/// and a request is matched by hashing what it brings and looking the hash up.
@Entity
public class DocumentLink {
    @Id(autoIncrement = false)
    // No declared type: the ORM types a key itself, with the case-sensitive
    // NO PAD collation MySQL and MariaDB need, and a declared VARCHAR drops it.
    @Column(nullable = false)
    private String id = "";

    @Column(nullable = false, type = "VARCHAR(32)")
    private String documentId = "";

    @Column(nullable = false, type = "VARCHAR(16)")
    private String role = "";

    /// When the link stops working; [Instant#EPOCH] for never.
    @Column(nullable = false)
    private Instant expiresAt = Instant.EPOCH;

    @Column(nullable = false)
    private Instant createdAt = Instant.EPOCH;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getDocumentId() {
        return documentId;
    }

    public void setDocumentId(String documentId) {
        this.documentId = documentId;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    /// Whether the link has stopped working at `now`.
    boolean isExpired(Instant now) {
        return !Instant.EPOCH.equals(expiresAt) && !now.isBefore(expiresAt);
    }
}
