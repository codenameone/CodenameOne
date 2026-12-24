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
package com.codenameone.office.server;

import com.codenameone.office.storage.CloudException;

/// A write the server refused because the paying account is full. What was being saved
/// is kept on this device ([#getKeptAs]) and goes up when there is space again.
public class StorageFullException extends CloudException {
    private static final long serialVersionUID = 1L;
    private final transient StorageFull full;
    private final String keptAs;

    /// The refusal.
    ///
    /// #### Parameters
    ///
    /// - `full`: why, as the server described it
    /// - `keptAs`: the id the document is kept on this device under, or null when nothing
    ///   needed keeping (a restore)
    public StorageFullException(StorageFull full, String keptAs) {
        super(413, "Your storage is full");
        this.full = full;
        this.keptAs = keptAs;
    }

    /// Why the write was refused.
    public StorageFull getFull() {
        return full;
    }

    /// The id the document is kept under on this device, or null.
    public String getKeptAs() {
        return keptAs;
    }
}
