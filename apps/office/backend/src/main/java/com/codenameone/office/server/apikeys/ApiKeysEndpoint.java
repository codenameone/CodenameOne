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
package com.codenameone.office.server.apikeys;

import com.codename1.appkit.server.Caller;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.ResponseStatusException;
import com.codenameone.office.api.ApiKeyDto;
import com.codenameone.office.api.ApiKeysApiServer;
import com.codenameone.office.server.account.Accounts;

import java.util.List;

/// The key-management half of the contract, [com.codenameone.office.api.ApiKeysApi].
/// The security chain already refuses API-key callers here; the check below keeps
/// that true should the chain ever change.
@Component
public class ApiKeysEndpoint implements ApiKeysApiServer {
    private final ApiKeys keys;

    public ApiKeysEndpoint(ApiKeys keys) {
        this.keys = keys;
    }

    @Override
    public List<ApiKeyDto> list() throws Exception {
        sessionOnly();
        return keys.list(Caller.name(), Caller.hasRole(Accounts.ADMIN));
    }

    @Override
    public ApiKeyDto create(ApiKeyDto key) throws Exception {
        sessionOnly();
        if (key == null) {
            throw new ResponseStatusException(400, "Name the key and its scopes");
        }
        return keys.create(Caller.name(), key.name(), key.scopes(), key.documentId());
    }

    @Override
    public ApiKeyDto revoke(String id) throws Exception {
        sessionOnly();
        return keys.revoke(Caller.name(), Caller.hasRole(Accounts.ADMIN), id);
    }

    private static void sessionOnly() {
        if (ApiKeys.current() != null) {
            throw new ResponseStatusException(403, "API keys cannot manage API keys");
        }
    }
}
