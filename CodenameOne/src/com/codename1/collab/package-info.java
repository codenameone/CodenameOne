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
/// Collaborative editing: data that several people change at once, online or
/// offline, and that ends up the same for everyone.
///
/// A `CollabDocument` holds named `SharedText`, `SharedList` and `SharedMap`
/// objects. These are conflict-free replicated data types: every replica applies
/// its own edits immediately and exchanges them as `Op`s, and replicas that have
/// received the same operations hold the same content in whatever order the
/// operations arrived. No server has to order or merge anything, so the same
/// code works peer to peer, through a relay server, or offline with a sync on
/// reconnect. `OpCodec` turns operations into text for any transport and for
/// storage.
///
/// `CollabDocument.snapshot` writes the whole state as text, deleted elements
/// included, and `mergeSnapshot` or `fromSnapshot` brings it into a replica.
/// A merge gives the same result as replaying the operations the snapshot
/// covers, so a server can store a snapshot in place of a long operation log,
/// and a late joiner can load it and then receive only the newer operations.
/// Deleted elements are never dropped, because an operation from a replica
/// that was offline may still refer to one.
///
/// Undo is per replica: `CollabDocument.undo` reverts this replica's own last
/// step and leaves what others did since.
///
/// #### Not the other kinds of sync
///
/// This package is for several people editing the inside of one document. Rows of a server's
/// database kept on the device are `com.codename1.orm.sync`, one person carrying on with a task
/// on their next device is `com.codename1.continuity`, and a few settings that follow an
/// account are `com.codename1.continuity.sync`.
package com.codename1.collab;
