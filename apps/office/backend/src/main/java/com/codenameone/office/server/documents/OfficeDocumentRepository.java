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

import com.codename1.orm.repository.CrudRepository;
import com.codename1.orm.repository.Modifying;
import com.codename1.orm.repository.Param;
import com.codename1.orm.repository.Query;
import com.codename1.orm.repository.Repository;

import java.time.Instant;
import java.util.List;

/// The documents.
@Repository(entity = OfficeDocument.class, key = String.class)
public interface OfficeDocumentRepository extends CrudRepository<OfficeDocument, String> {
    List<OfficeDocument> findByOwner(String owner);

    /// Replaces a document's log with `ops`, only while the row still holds the log
    /// snapshot version and content version the caller read (`readOps`,
    /// `readVersion`, `readContentVersion`): a
    /// compare-and-set at the database, so an append never writes back a log a fold
    /// has already merged, nor drops lines another append committed meanwhile.
    ///
    /// #### Returns
    ///
    /// 1 when the row was written, 0 when it changed since it was read
    @Modifying(clearAutomatically = true)
    @Query("update com.codenameone.office.server.documents.OfficeDocument d set d.ops = :ops, "
            + "d.updatedAt = :updatedAt where d.id = :id and d.ops = :readOps "
            + "and d.snapshotVersion = :readVersion and d.contentVersion = :readContentVersion")
    int replaceOps(@Param("id") String id, @Param("ops") String ops, @Param("updatedAt") Instant updatedAt,
            @Param("readOps") String readOps, @Param("readVersion") String readVersion,
            @Param("readContentVersion") long readContentVersion);

    /// Writes a fold: the merged snapshot, its version, the content carrying it and
    /// the log left after it (empty, or what the fold could not apply yet), only
    /// while the row still holds the log, snapshot version, content and content version
    /// the fold read. The content version is what shows a change to content kept in
    /// OfficeStorage, whose stub a same-length upload leaves as it was.
    /// An operation appended after the read changes the log, so the write is refused
    /// and the fold starts again from the row as it is now.
    ///
    /// #### Returns
    ///
    /// 1 when the row was written, 0 when it changed since it was read
    @Modifying(clearAutomatically = true)
    @Query("update com.codenameone.office.server.documents.OfficeDocument d set d.ops = :ops, "
            + "d.snapshot = :snapshot, d.snapshotVersion = :version, d.data = :data, "
            + "d.contentVersion = :contentVersion "
            + "where d.id = :id and d.ops = :readOps and d.snapshotVersion = :readVersion "
            + "and d.data = :readData and d.contentVersion = :readContentVersion")
    int replaceFolded(@Param("id") String id, @Param("ops") String ops, @Param("snapshot") String snapshot,
            @Param("version") String version, @Param("data") String data,
            @Param("contentVersion") long contentVersion, @Param("readOps") String readOps,
            @Param("readVersion") String readVersion, @Param("readData") String readData,
            @Param("readContentVersion") long readContentVersion);

    /// Writes a save: the title, the content (or its stub) and its version, only
    /// while the row still holds the content and content version the save read
    /// (`readData`, `readContentVersion`). The log and snapshot are left as they
    /// are, so a fold that lands meanwhile is never undone; it changes the content,
    /// so the save is refused and starts again from the row as it is now.
    ///
    /// #### Returns
    ///
    /// 1 when the row was written, 0 when it changed since it was read
    @Modifying(clearAutomatically = true)
    @Query("update com.codenameone.office.server.documents.OfficeDocument d set d.title = :title, "
            + "d.data = :data, d.contentVersion = :contentVersion, d.updatedAt = :updatedAt "
            + "where d.id = :id and d.data = :readData and d.contentVersion = :readContentVersion")
    int replaceContent(@Param("id") String id, @Param("title") String title, @Param("data") String data,
            @Param("contentVersion") long contentVersion, @Param("updatedAt") Instant updatedAt,
            @Param("readData") String readData, @Param("readContentVersion") long readContentVersion);

    /// Moves the row's `data` from `readData` to `data` and nothing else: content
    /// moved between stores, which is the same content at the same version.
    ///
    /// #### Returns
    ///
    /// 1 when the row was written, 0 when it changed since it was read
    @Modifying(clearAutomatically = true)
    @Query("update com.codenameone.office.server.documents.OfficeDocument d set d.data = :data "
            + "where d.id = :id and d.data = :readData")
    int replaceData(@Param("id") String id, @Param("data") String data, @Param("readData") String readData);
}
