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
import com.codenameone.office.api.StorageBackendDto;
import com.codenameone.office.api.StorageConnectDto;
import com.codenameone.office.api.StorageConnectResultDto;
import com.codenameone.office.api.StorageDisconnectDto;
import com.codenameone.office.api.StorageMigrationDto;
import com.codenameone.office.api.StoragePlanDto;
import com.codenameone.office.api.StorageProviderDto;

import java.util.List;

/// `GET /api/storage`: the caller's own storage, what the app's storage meter and
/// its upgrade prompt show.
@Component
public class StorageEndpoint implements StorageApiServer {
    private final StoragePlans plans;

    private final StorageConnections connections;

    public StorageEndpoint(StoragePlans plans, StorageConnections connections) {
        this.plans = plans;
        this.connections = connections;
    }

    @Override
    public StoragePlanDto storage() throws Exception {
        String me = Caller.name();
        // no count here: on an upgraded install the first one runs in the background
        // (Documents#countOnStartup), and a person's storage page must not wait for it
        Payer p = plans.resolve(me);
        return new StoragePlanDto(p.getKind(), p.getKey(), p.getName(), p.getPlan(), plans.used(p.getKey()),
                p.getQuotaBytes(), p.getPaidUntil(), plans.canUpgrade(p, me));
    }

    @Override
    public List<StorageProviderDto> providers() throws Exception {
        return StorageProviders.dtos();
    }

    @Override
    public StorageBackendDto backend() throws Exception {
        return connections.backendOf(Caller.name());
    }

    @Override
    public StorageConnectResultDto connect(StorageConnectDto request) throws Exception {
        return connections.connect(Caller.name(), request);
    }

    @Override
    public StorageMigrationDto migration() throws Exception {
        return connections.migrationOf(Caller.name());
    }

    @Override
    public StorageConnectResultDto disconnect(StorageDisconnectDto request) throws Exception {
        return connections.disconnect(Caller.name(), request == null ? null : request.ownerKind(),
                request == null ? null : request.ownerId());
    }
}
