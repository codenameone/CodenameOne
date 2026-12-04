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
package com.codenameone.office.server.policy;

import com.codename1.appkit.server.Caller;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codenameone.office.api.AuditDto;
import com.codenameone.office.api.PolicyApiServer;
import com.codenameone.office.api.PolicyDto;
import com.codenameone.office.server.account.Accounts;

import java.util.List;

/// The policy half of the contract, [com.codenameone.office.api.PolicyApi]:
/// every account reads the policy, only an administrator changes it or reads
/// the audit log.
@Component
public class PolicyEndpoint implements PolicyApiServer {
    private final Policies policies;

    public PolicyEndpoint(Policies policies) {
        this.policies = policies;
    }

    @Override
    public PolicyDto policy() throws Exception {
        return policies.policy();
    }

    @Override
    public PolicyDto update(PolicyDto policy) throws Exception {
        admin();
        return policies.update(Caller.name(), policy);
    }

    @Override
    public List<AuditDto> audit() throws Exception {
        admin();
        return policies.audit();
    }

    private static void admin() {
        if (!Caller.hasRole(Accounts.ADMIN)) {
            throw new ResponseStatusException(403, "Only an administrator can do that");
        }
    }
}
