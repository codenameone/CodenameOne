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
/// Working offline with the server's own entities.
///
/// An entity in the module the app and its server share is marked
/// [com.codename1.annotations.db.Synced]. The device then keeps a copy of the
/// rows its user may see. The app reads and writes that copy with an ordinary
/// [com.codename1.orm.session.Session], connected or not, and an [EntitySync]
/// carries the changes both ways whenever there is a network.
///
/// ```java
/// @Entity
/// @Synced
/// class Job {
///     @Id(autoIncrement = false)
///     String id;
///     String status;
/// }
///
/// EntitySync open(EntityManager entities, String userId) throws IOException {
///     Session session = entities.openSession();
///     try {
///         session.createTables();
///     } finally {
///         session.close();
///     }
///     EntitySync sync = EntitySync.open(entities, "https://api.example.com/sync", userId);
///     sync.start();
///     return sync;
/// }
///
/// // Works the same in a basement:
/// void finish(EntityManager entities, String jobId) {
///     Session session = entities.openSession();
///     try {
///         session.beginTransaction();
///         Job job = session.find(Job.class, jobId);
///         if (job != null) {   // it may have been given to somebody else
///             job.status = "done";
///         }
///         session.commitTransaction();
///     } finally {
///         session.close();   // rolls back what was not committed
///     }
/// }
/// ```
///
/// Each local transaction reaches the server once and as a whole. Two people
/// changing different fields of a row keep both changes. When they change the
/// same field one value wins, and the other is kept as an [EditConflict] for a
/// person to look at. A change the server refuses stays on the device as a
/// [RefusedEdit] with the reason.
package com.codename1.orm.sync;
