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

/// One storage vendor an account owner can connect a bucket of their own from, as
/// `GET /api/storage/providers` lists them.
///
/// `endpointTemplate` shows where requests go (`https://<account>.r2.cloudflarestorage.com`,
/// `https://s3.<region>.wasabisys.com`, or "" when the person types the endpoint);
/// `region` is the fixed region the provider uses, or "" when a field names it.
/// `steps` are short instructions in order, `signupUrl` and `keysUrl` the vendor pages
/// they point at, and `freeTier` a one-line fact, or "" when there is none to state.
@Mapped
public record StorageProviderDto(String id, String name, String endpointTemplate, String region,
        List<StorageFieldDto> fields, List<String> steps, String signupUrl, String keysUrl, String freeTier) {
    public StorageProviderDto {
        fields = fields == null ? null
                : java.util.Collections.unmodifiableList(new java.util.ArrayList<StorageFieldDto>(fields));
        steps = steps == null ? null
                : java.util.Collections.unmodifiableList(new java.util.ArrayList<String>(steps));
    }

    @Override
    public List<StorageFieldDto> fields() {
        return fields == null ? null : new java.util.ArrayList<StorageFieldDto>(fields);
    }

    @Override
    public List<String> steps() {
        return steps == null ? null : new java.util.ArrayList<String>(steps);
    }
}
