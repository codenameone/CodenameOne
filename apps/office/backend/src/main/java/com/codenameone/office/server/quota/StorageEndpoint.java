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

import com.codename1.appkit.server.Caller;
import com.codename1.backend.annotations.Component;
import com.codenameone.office.api.StorageApiServer;
import com.codenameone.office.api.StoragePlanDto;
import com.codenameone.office.server.documents.Documents;

/// `GET /api/storage`: the caller's own storage, what the app's storage meter and
/// its upgrade prompt show.
@Component
public class StorageEndpoint implements StorageApiServer {
    private final StoragePlans plans;
    private final Documents documents;

    public StorageEndpoint(StoragePlans plans, Documents documents) {
        this.plans = plans;
        this.documents = documents;
    }

    @Override
    public StoragePlanDto storage() throws Exception {
        String me = Caller.name();
        documents.ensureCounted();
        Payer p = plans.resolve(me);
        return new StoragePlanDto(p.getKind(), p.getKey(), p.getName(), p.getPlan(), plans.used(p.getKey()),
                p.getQuotaBytes(), p.getPaidUntil(), plans.canUpgrade(p, me));
    }
}
