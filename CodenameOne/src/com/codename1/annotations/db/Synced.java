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

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/// Keeps an entity in step between the devices that use it and the server.
///
/// Put it on an `@Entity` in the module the application and its backend share.
/// Every write a session makes to the entity is then recorded in the
/// transaction that makes it: on a device to be sent to the server, on the
/// server to be sent to the devices allowed to see the row.
///
/// The entity needs an identifier that no database assigns, because a device
/// creates rows while it cannot ask the server for a key: normally a UUID, set
/// by the application or generated with `GenerationType.UUID`. It
/// is written through a managed session. The plain dao and a session's native SQL
/// updates are refused, since neither would be recorded. SQL that goes to the
/// `Database` itself is not looked at: what it changes in the table reaches nobody.
///
/// Devices and server know the entity by its simple class name and its fields by
/// their Java names. After a rename the server refuses the edits of an installed
/// app that has the old one.
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE)
@com.codename1.impl.SharedWithBackend
public @interface Synced {
    /// Which side wins when both changed the same field.
    SyncConflict conflict() default SyncConflict.SERVER_WINS;
    /// Java names of `int` or `long` fields that count something. Changes to one are
    /// added up instead of competing, so two devices adding 1 make 2.
    String[] counters() default {};
}
