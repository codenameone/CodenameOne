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
package com.codenameone.office.api;

import com.codename1.annotations.Mapped;

import java.util.List;

/// `POST /api/storage/connect`: connect `provider` (an id from the provider list)
/// with `fields`, for the caller's own account (`ownerKind` empty or `user`), a group
/// they lead (`group` and its id) or the organization (`org`, administrators).
/// The fields carry secrets, so [#toString] never prints their values.
@Mapped
public record StorageConnectDto(String provider, String ownerKind, String ownerId,
        List<StorageFieldValueDto> fields) {
    public StorageConnectDto {
        fields = fields == null ? null
                : java.util.Collections.unmodifiableList(new java.util.ArrayList<StorageFieldValueDto>(fields));
    }

    @Override
    public List<StorageFieldValueDto> fields() {
        return fields == null ? null : new java.util.ArrayList<StorageFieldValueDto>(fields);
    }

    @Override
    public String toString() {
        return "StorageConnectDto[provider=" + provider + ", ownerKind=" + ownerKind + ", ownerId=" + ownerId
                + ", fields=" + fields + "]";
    }
}
