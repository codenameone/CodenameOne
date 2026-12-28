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
package com.codename1.annotations.db;

/// What happens when a device and the server changed the same field of a
/// [Synced] entity independently. Changes to different fields always merge.
///
/// It also decides when a device deletes a row that changed on the server since
/// the device last saw it. A row that was deleted on the server stays deleted
/// either way: what a device changed in it goes to the device's conflict list.
///
/// This is the default of the entity. The server's `SyncRules.deviceWins` can
/// decide otherwise for a single write and field.
@com.codename1.impl.SharedWithBackend
public enum SyncConflict {
    /// The server's value stays, and the device's goes to its conflict list. A
    /// changed row is not deleted either, and the device is told in the same way.
    SERVER_WINS,
    /// The device's value is written, and the one it replaced goes to the
    /// device's conflict list. Only a reference to a row that is gone, or that the
    /// user does not read, is not written: there the server's stays. A device's delete takes the row with whatever
    /// changed on the server, and nothing is reported.
    CLIENT_WINS
}
