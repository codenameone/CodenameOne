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
package com.codenameone.office.server.scim;

import com.codename1.appkit.server.Caller;
import com.codename1.backend.annotations.Component;
import com.codenameone.office.api.GroupDto;
import com.codenameone.office.api.GroupInviteDto;
import com.codenameone.office.api.GroupsApiServer;
import com.codenameone.office.api.LabelDto;
import com.codenameone.office.api.MemberDto;
import com.codenameone.office.api.RosterDto;
import com.codenameone.office.api.RosterReportDto;

import java.util.List;

/// `/api/groups`: groups, their members and every way to join one.
@Component
public class GroupEndpoint implements GroupsApiServer {
    private final GroupDirectory directory;

    public GroupEndpoint(GroupDirectory directory) {
        this.directory = directory;
    }

    private static String value(LabelDto l) {
        return l == null ? null : l.value();
    }

    @Override
    public List<GroupDto> groups() throws Exception {
        return directory.list(Caller.name());
    }

    @Override
    public GroupDto create(GroupDto group) throws Exception {
        return directory.create(Caller.name(), group);
    }

    @Override
    public GroupDto update(String id, GroupDto group) throws Exception {
        return directory.update(Caller.name(), id, group);
    }

    @Override
    public List<MemberDto> members(String id) throws Exception {
        return directory.members(Caller.name(), id);
    }

    @Override
    public List<LabelDto> reach(String id) throws Exception {
        List<LabelDto> out = new java.util.ArrayList<LabelDto>();
        for (String user : directory.reach(Caller.name(), id)) {
            out.add(new LabelDto(user));
        }
        return out;
    }

    @Override
    public MemberDto assign(String id, MemberDto member) throws Exception {
        return directory.assign(Caller.name(), id, member);
    }

    @Override
    public LabelDto remove(String id, LabelDto username) throws Exception {
        directory.remove(Caller.name(), id, value(username));
        return new LabelDto("removed");
    }

    @Override
    public RosterReportDto importRoster(String id, RosterDto roster) throws Exception {
        return directory.importCsv(Caller.name(), id, roster == null ? null : roster.csv(),
                roster != null && roster.dryRun());
    }

    @Override
    public RosterReportDto ltiSync(String id, RosterDto roster) throws Exception {
        return directory.syncLti(Caller.name(), id, roster == null ? null : roster.members(),
                roster != null && roster.dryRun());
    }

    @Override
    public GroupInviteDto invite(String id, GroupInviteDto invite) throws Exception {
        return directory.invite(Caller.name(), id, invite);
    }

    @Override
    public LabelDto join(LabelDto code) throws Exception {
        return new LabelDto(directory.join(Caller.name(), value(code)));
    }

    @Override
    public LabelDto request(String id) throws Exception {
        return new LabelDto(directory.request(Caller.name(), id));
    }

    @Override
    public List<MemberDto> requests(String id) throws Exception {
        return directory.requests(Caller.name(), id);
    }

    @Override
    public LabelDto decide(String id, LabelDto decision) throws Exception {
        return new LabelDto(directory.decide(Caller.name(), id, value(decision)));
    }
}
