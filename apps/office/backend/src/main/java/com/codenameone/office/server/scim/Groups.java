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

import com.codename1.backend.annotations.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// Group membership as the rest of the server asks about it. A share target or a
/// workflow assignee written `group:<name>` names a group by its display name;
/// membership is read on every check, so a member added later has access at once
/// and a member removed loses it.
@Component
public class Groups {
    /// The prefix that marks a group where a user name is expected.
    public static final String PREFIX = "group:";

    private final ScimGroupRepository groups;
    private final GroupMemberRepository members;

    public Groups(ScimGroupRepository groups, GroupMemberRepository members) {
        this.groups = groups;
        this.members = members;
    }

    /// The id of the group with that display name, or null.
    public String idOf(String displayName) throws IOException {
        if (displayName == null) {
            return null;
        }
        List<ScimGroup> found = groups.findByDisplayName(displayName);
        return found.isEmpty() ? null : found.get(0).getId();
    }

    /// The display name of the group, or null.
    public String nameOf(String id) throws IOException {
        ScimGroup g = id == null ? null : groups.findById(id);
        return g == null ? null : g.getDisplayName();
    }

    /// The ids of the groups `username` is in.
    public List<String> groupsOf(String username) throws IOException {
        List<String> out = new ArrayList<String>();
        if (username == null) {
            return out;
        }
        for (GroupMember m : members.findByUsername(username)) {
            out.add(m.getGroupId());
        }
        return out;
    }

    /// The user names in the group with that id.
    public List<String> membersOf(String id) throws IOException {
        List<String> out = new ArrayList<String>();
        for (GroupMember m : members.findByGroupId(id)) {
            out.add(m.getUsername());
        }
        return out;
    }

    /// Whether `username` is in the group with that display name.
    public boolean isMember(String displayName, String username) throws IOException {
        String id = idOf(displayName);
        return id != null && username != null && members.existsById(id + "/" + username);
    }
}
