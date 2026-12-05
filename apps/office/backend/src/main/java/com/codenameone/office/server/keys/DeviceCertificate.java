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
package com.codenameone.office.server.keys;

import com.codename1.annotations.Column;
import com.codename1.annotations.Entity;
import com.codename1.annotations.Id;

/// One device certificate of an account chain, a row of its own: a chain of many
/// devices is many 7K lines, which no single text column holds on every database
/// (MySQL's TEXT stops at 64K), while one line always fits.
@Entity
public class DeviceCertificate {
    @Id(autoIncrement = false)
    // No declared type: the ORM types a key itself, with the case-sensitive
    // NO PAD collation MySQL and MariaDB need, and a declared VARCHAR drops it.
    @Column(nullable = false)
    private String id = "";

    @Column(nullable = false, type = "VARCHAR(190)")
    private String username = "";

    @Column(nullable = false)
    private long seq;

    @Column(nullable = false)
    private String line = "";

    /// The username, a slash and the SHA-256 of the line.
    public String getId() {
        return id;
    }

    /// Sets the id.
    public void setId(String id) {
        this.id = id;
    }

    /// The account the certificate belongs to.
    public String getUsername() {
        return username;
    }

    /// Sets the account.
    public void setUsername(String username) {
        this.username = username;
    }

    /// The order the server first saw the line in.
    public long getSeq() {
        return seq;
    }

    /// Sets the order.
    public void setSeq(long seq) {
        this.seq = seq;
    }

    /// The certificate line.
    public String getLine() {
        return line;
    }

    /// Sets the line.
    public void setLine(String line) {
        this.line = line;
    }
}
