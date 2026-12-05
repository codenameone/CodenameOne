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
import com.codenameone.office.api.AuditQueryDto;
import com.codenameone.office.api.ExportDto;
import com.codenameone.office.api.LabelDto;
import com.codenameone.office.api.PrivacyApiServer;
import com.codenameone.office.api.PrivacyDto;
import com.codenameone.office.server.account.Accounts;

import java.util.ArrayList;
import java.util.List;

/// `/api/privacy`, document labels, export and AI checks, and the audit search.
@Component
public class PrivacyEndpoint implements PrivacyApiServer {
    private final Privacy privacy;
    private final Policies policies;

    public PrivacyEndpoint(Privacy privacy, Policies policies) {
        this.privacy = privacy;
        this.policies = policies;
    }

    @Override
    public PrivacyDto privacy() throws Exception {
        // an administrator edits the stored policy; everyone else gets theirs
        return Caller.hasRole(Accounts.ADMIN) ? privacy.settings() : privacy.forUser(Caller.name());
    }

    @Override
    public PrivacyDto update(PrivacyDto in) throws Exception {
        admin();
        return privacy.update(Caller.name(), in);
    }

    @Override
    public LabelDto label(String id) throws Exception {
        return new LabelDto(privacy.label(Caller.name(), id));
    }

    @Override
    public LabelDto setLabel(String id, LabelDto label) throws Exception {
        return new LabelDto(privacy.setLabel(Caller.name(), id, label == null ? null : label.value()));
    }

    @Override
    public ExportDto export(String id) throws Exception {
        return privacy.export(Caller.name(), id);
    }

    @Override
    public LabelDto dlpCheck(String id, LabelDto action) throws Exception {
        String found = privacy.dlpCheck(Caller.name(), id, action == null ? null : action.value());
        return new LabelDto(found == null ? "" : found);
    }

    @Override
    public LabelDto dlpChoice(String id, LabelDto choice) throws Exception {
        return new LabelDto(privacy.dlpChoice(Caller.name(), id, choice == null ? null : choice.value()));
    }

    @Override
    public LabelDto ai(String id, LabelDto level) throws Exception {
        return new LabelDto(privacy.checkAi(Caller.name(), id, level == null ? null : level.value()));
    }

    @Override
    public List<LabelDto> roster() throws Exception {
        List<LabelDto> out = new ArrayList<LabelDto>();
        for (String name : privacy.roster(Caller.name())) {
            out.add(new LabelDto(name));
        }
        return out;
    }

    @Override
    public List<AuditDto> searchAudit(AuditQueryDto query) throws Exception {
        admin();
        return policies.audit(query);
    }

    private static void admin() {
        if (!Caller.hasRole(Accounts.ADMIN)) {
            throw new ResponseStatusException(403, "Only an administrator can do that");
        }
    }
}
