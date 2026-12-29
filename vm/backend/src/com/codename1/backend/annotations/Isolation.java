/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.backend.annotations;

/// Isolation requested for one physical transaction. DEFAULT inherits the engine's
/// setting, except on MySQL and MariaDB while a `SyncServer` is open on the pool:
/// there it is READ_COMMITTED where the setting is REPEATABLE_READ or
/// READ_UNCOMMITTED.
///
/// MySQL, MariaDB and SQL Server support all four levels. SQLite supports
/// SERIALIZABLE only. PostgreSQL rejects READ_UNCOMMITTED here rather than silently
/// substituting READ_COMMITTED. Oracle has two: REPEATABLE_READ runs as SERIALIZABLE,
/// and READ_UNCOMMITTED as READ_COMMITTED.
public enum Isolation {
    DEFAULT, READ_UNCOMMITTED, READ_COMMITTED, REPEATABLE_READ, SERIALIZABLE
}
