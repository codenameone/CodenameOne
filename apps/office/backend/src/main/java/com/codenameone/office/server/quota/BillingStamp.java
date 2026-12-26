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

/// When the billing hook last changed an owner's plan: the `issuedAt` of the newest
/// signed request applied for it. A request no newer than this is refused, so one captured
/// inside the hook's five-minute window cannot be sent again to undo a later change.
///
/// The id is the owner's [StorageAccount] key. The table is new, so
/// `cn1.orm.createTables` creates it on an existing database; no existing table gains a
/// column.
@Entity
public class BillingStamp {
    @Id(autoIncrement = false)
    @Column(nullable = false)
    private String id = "";

    @Column(nullable = false)
    private long issuedAt;

    /// The owner's account key.
    public String getId() {
        return id;
    }

    /// Sets the owner's account key.
    public void setId(String id) {
        this.id = id;
    }

    /// The `issuedAt` of the newest request applied, epoch ms.
    public long getIssuedAt() {
        return issuedAt;
    }

    /// Sets the `issuedAt` of the newest request applied.
    public void setIssuedAt(long issuedAt) {
        this.issuedAt = issuedAt;
    }
}
