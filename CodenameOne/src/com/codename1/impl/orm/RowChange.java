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
package com.codename1.impl.orm;

/// One row a session wrote, as storage values in attribute order.
///
/// Internal ORM runtime; not an application API.
/// @hidden
@com.codename1.impl.SharedWithBackend
public final class RowChange {
    public final EntityModel model;
    /// The row before the write, or null when it was inserted.
    public final Object[] before;
    /// The row after the write, or null when it was deleted.
    public final Object[] after;
    /// The values the write replaced as its session knew them, which are older
    /// than `before` when somebody else wrote the row since it was read there.
    /// The same as `before` in the columns that were not written.
    public final Object[] seen;

    public RowChange(EntityModel model, Object[] before, Object[] after, Object[] seen) {
        this.model = model;
        this.before = before;
        this.after = after;
        this.seen = seen;
    }

    /// The identifier of the row.
    public Object key() {
        return model.identifierFromRow(after != null ? after : before);
    }
}
