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

import com.codenameone.office.server.storage.OfficeStorage;

import java.io.IOException;

/// Opens the store of an account whose content is not hosted: the seam a bucket of
/// the account's own plugs into. Content written for such an account carries a stub
/// tail naming the account ([StoragePlans#storeTail]), and a reader asks this for the
/// store that tail names. With none registered, no account writes such a tail.
public interface StorageBackendOpener {
    /// The store `account`'s content lives in.
    ///
    /// #### Parameters
    ///
    /// - `account`: an account whose backend is not [StorageAccount#HOSTED]
    ///
    /// #### Returns
    ///
    /// its store
    OfficeStorage open(StorageAccount account) throws IOException;

    /// The bucket account `accountId` used before, whose [StoragePlans#tagOf] tag is
    /// `tag`, while its content is moved out of it: a descriptor to [#open], or null
    /// when there is none.
    ///
    /// #### Parameters
    ///
    /// - `accountId`: the account
    /// - `tag`: the tag a stub's tail carries
    ///
    /// #### Returns
    ///
    /// the earlier bucket, or null
    default StorageAccount source(String accountId, String tag) throws IOException {
        return null;
    }
}
