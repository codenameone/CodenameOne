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

/// One document: who owns it, its title, its latest content and its operation
/// log.
///
/// `data` is the Base64 of the last `.cn1office` file saved. `ops` is the
/// collaboration log, one operation per line in `com.codename1.collab.OpCodec`'s
/// format; the server stores the lines as text and reads nothing of them but
/// the operation id (see [Documents#appendOps]).
@Entity
public class OfficeDocument {
    @Id(autoIncrement = false)
    // No declared type: the ORM types a key itself, with the case-sensitive
    // NO PAD collation MySQL and MariaDB need, and a declared VARCHAR drops it.
    @Column(nullable = false)
    private String id = "";

    @Column(nullable = false, type = "VARCHAR(190)")
    private String owner = "";

    // Unbounded: a sealed title (Documents.MAX_SEALED_TITLE, 16384 characters) is far
    // longer than a plain one. SQLite ignores a VARCHAR's length; PostgreSQL and MySQL
    // refused every end-to-end document saved under the VARCHAR(200) this was.
    @Column(nullable = false)
    private String title = "";

    @Column(nullable = false)
    private Instant updatedAt = Instant.EPOCH;

    /// When the owner moved the document to the trash; [Instant#EPOCH] while it
    /// is live. A trashed document is listed only in the owner's trash, and only
    /// a trashed one is ever purged.
    @Column(nullable = false)
    private Instant trashedAt = Instant.EPOCH;

    @Column(nullable = false)
    private String data = "";

    @Column(nullable = false)
    private String ops = "";

    /// Everything the log held before it was last compacted, as a
    /// `CollabDocument` snapshot; empty until the first compaction.
    @Column(nullable = false)
    private String snapshot = "";

    /// The version vector of `snapshot`: an operation it lists is already in it.
    @Column(nullable = false)
    private String snapshotVersion = "";

    /// True for an end-to-end encrypted document: `data` and every line of `ops`
    /// are ciphertext only the members can open, and the server must neither read,
    /// compact, index nor export it. False (what existing rows read as) is the
    /// document the server may process.
    @Column(nullable = false)
    private boolean endToEnd;

    // Raised on every write of the content. Content kept in OfficeStorage is only a
    // stub here (its length and directory), which a same-length upload leaves equal,
    // so a fold's compare-and-set compares this as well.
    @Column(nullable = false)
    private long contentVersion;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getOwner() {
        return owner;
    }

    public void setOwner(String owner) {
        this.owner = owner;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Instant getTrashedAt() {
        return trashedAt;
    }

    public void setTrashedAt(Instant trashedAt) {
        this.trashedAt = trashedAt;
    }

    /// Whether the document is in the trash.
    public boolean isTrashed() {
        return !Instant.EPOCH.equals(trashedAt);
    }

    public String getData() {
        return data;
    }

    public void setData(String data) {
        this.data = data;
    }

    public String getOps() {
        return ops;
    }

    public void setOps(String ops) {
        this.ops = ops;
    }

    public String getSnapshot() {
        return snapshot;
    }

    public void setSnapshot(String snapshot) {
        this.snapshot = snapshot;
    }

    public String getSnapshotVersion() {
        return snapshotVersion;
    }

    public void setSnapshotVersion(String snapshotVersion) {
        this.snapshotVersion = snapshotVersion;
    }

    /// The number of content writes this row has seen; a fold's compare-and-set
    /// compares it, since a stub alone does not show that content changed.
    ///
    /// #### Returns
    ///
    /// the content version
    public long getContentVersion() {
        return contentVersion;
    }

    /// Sets [#getContentVersion].
    ///
    /// #### Parameters
    ///
    /// - `contentVersion`: the content version
    public void setContentVersion(long contentVersion) {
        this.contentVersion = contentVersion;
    }

    public boolean isEndToEnd() {
        return endToEnd;
    }

    public void setEndToEnd(boolean endToEnd) {
        this.endToEnd = endToEnd;
    }
}
