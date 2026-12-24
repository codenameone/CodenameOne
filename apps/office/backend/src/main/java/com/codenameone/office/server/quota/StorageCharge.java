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
package com.codenameone.office.server.quota;

import com.codename1.annotations.Column;
import com.codename1.annotations.Entity;
import com.codename1.annotations.Id;

/// What one document is charged, and to whom: the ledger that makes accounting
/// idempotent. A write does not add its own difference to a counter; it asks
/// [StoragePlans#charge] to bring this row to what the document holds now, and only
/// the change of this row reaches [StorageUsage]. A retried compare-and-set, or the
/// same charge made twice, therefore moves nothing the second time; and a document
/// whose payer changed is taken off the account that was charged, not the new one.
///
/// `bytes` is the whole charge; `blobBytes` is the part of it that is the live
/// session's blobs, kept here so that a write which changes only the row (every
/// relay frame) can work the charge out from the database alone, without asking
/// the object store for the blobs' usage counter. A trashed document is charged 0
/// and keeps its `blobBytes`, so restoring it charges them again. Only storing a
/// blob, removing the document's blobs and the recount change it.
///
/// Its own table (keyed by the document id) rather than a column of the document's:
/// `cn1.orm.createTables` creates a missing table on an existing database but never
/// alters one.
@Entity
public class StorageCharge {
    @Id(autoIncrement = false)
    @Column(nullable = false)
    private String id = "";

    @Column(nullable = false, type = "VARCHAR(220)")
    private String payer = "";

    @Column(nullable = false)
    private long bytes;

    @Column(nullable = false)
    private long blobBytes;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getPayer() {
        return payer;
    }

    public void setPayer(String payer) {
        this.payer = payer;
    }

    public long getBytes() {
        return bytes;
    }

    public void setBytes(long bytes) {
        this.bytes = bytes;
    }

    public long getBlobBytes() {
        return blobBytes;
    }

    public void setBlobBytes(long blobBytes) {
        this.blobBytes = blobBytes;
    }
}
