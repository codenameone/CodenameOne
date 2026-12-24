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

import com.codename1.orm.repository.CrudRepository;
import com.codename1.orm.repository.Modifying;
import com.codename1.orm.repository.Param;
import com.codename1.orm.repository.Query;
import com.codename1.orm.repository.Repository;

/// [StorageCharge] rows.
@Repository(entity = StorageCharge.class, key = String.class)
public interface StorageChargeRepository extends CrudRepository<StorageCharge, String> {
    /// Moves a document's charge to `payer`/`bytes`/`blobBytes`, only if it is still
    /// `readPayer`/`readBytes`/`readBlobBytes`.
    @Modifying(clearAutomatically = true)
    @Query("update com.codenameone.office.server.quota.StorageCharge c set c.payer = :payer, "
            + "c.bytes = :bytes, c.blobBytes = :blobBytes where c.id = :id and c.payer = :readPayer "
            + "and c.bytes = :readBytes and c.blobBytes = :readBlobBytes")
    int replaceCharge(@Param("id") String id, @Param("payer") String payer, @Param("bytes") long bytes,
            @Param("blobBytes") long blobBytes, @Param("readPayer") String readPayer,
            @Param("readBytes") long readBytes, @Param("readBlobBytes") long readBlobBytes);
}
