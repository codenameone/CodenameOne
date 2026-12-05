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

    /// The role a group's leads hold: teacher, manager, owner.
    public static final String LEAD = "lead";
    /// The role everyone else in a group holds.
    public static final String MEMBER = "member";

    private final ScimGroupRepository groups;
    private final GroupMemberRepository members;
    private final GroupInfoRepository infos;
    private final MembershipRepository memberships;

    public Groups(ScimGroupRepository groups, GroupMemberRepository members, GroupInfoRepository infos,
            MembershipRepository memberships) {
        this.groups = groups;
        this.members = members;
        this.infos = infos;
        this.memberships = memberships;
    }

    /// Whether the group counts at all: not archived and not past the end of
    /// its term. A group with no [GroupInfo] always counts.
    public boolean groupActive(String id) {
        GroupInfo i = id == null ? null : infos.findById(id);
        if (i == null) {
            return true;
        }
        return !i.isArchived() && (i.getEndsAt() == 0L || System.currentTimeMillis() < i.getEndsAt());
    }

    /// The membership details of the member row, or null when it has none.
    public Membership details(String groupId, String username) {
        return memberships.findById(groupId + "/" + username);
    }

    /// Whether `m` is inside its active window now; a member with no details is.
    public static boolean active(Membership m) {
        if (m == null) {
            return true;
        }
        long now = System.currentTimeMillis();
        return (m.getActiveFrom() == 0L || now >= m.getActiveFrom())
                && (m.getActiveUntil() == 0L || now < m.getActiveUntil());
    }

    /// The role `username` holds in the group, or null when they are not an
    /// active member of an active group.
    public String roleIn(String groupId, String username) throws IOException {
        if (groupId == null || username == null || !groupActive(groupId)
                || !members.existsById(groupId + "/" + username)) {
            return null;
        }
        Membership m = details(groupId, username);
        if (!active(m)) {
            return null;
        }
        return m == null ? MEMBER : m.getRole();
    }

    /// Whether `username` leads the group with that id.
    public boolean isLead(String groupId, String username) throws IOException {
        return LEAD.equals(roleIn(groupId, username));
    }

    /// The group and its ancestors, nearest first; a cycle stops the walk.
    public List<String> lineage(String id) {
        List<String> out = new ArrayList<String>();
        String at = id;
        while (at != null && at.length() > 0 && !out.contains(at)) {
            out.add(at);
            GroupInfo i = infos.findById(at);
            at = i == null ? null : i.getParentId();
        }
        return out;
    }

    /// The privacy preset `username` gets from their groups: the nearest preset
    /// up each group's hierarchy, so a class inherits its school's. Empty when no
    /// group of theirs, or ancestor of one, sets a preset.
    public String presetFor(String username) throws IOException {
        for (String g : groupsOf(username)) {
            for (String at : lineage(g)) {
                GroupInfo i = infos.findById(at);
                if (i != null && i.getPolicyPreset() != null && i.getPolicyPreset().length() > 0) {
                    return i.getPolicyPreset();
                }
            }
        }
        return "";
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
            if (groupActive(m.getGroupId()) && active(details(m.getGroupId(), username))) {
                out.add(m.getGroupId());
            }
        }
        return out;
    }

    /// The user names in the group with that id.
    public List<String> membersOf(String id) throws IOException {
        List<String> out = new ArrayList<String>();
        if (!groupActive(id)) {
            return out;
        }
        for (GroupMember m : members.findByGroupId(id)) {
            if (active(details(id, m.getUsername()))) {
                out.add(m.getUsername());
            }
        }
        return out;
    }

    /// The group and every group under it, at any depth; a cycle stops the walk.
    public List<String> descendants(String id) {
        List<String> out = new ArrayList<String>();
        if (id == null || id.length() == 0) {
            return out;
        }
        out.add(id);
        for (int i = 0; i < out.size(); i++) { // NOPMD ForLoopCanBeForeach - the list grows while it is walked
            for (GroupInfo child : infos.findByParentId(out.get(i))) {
                if (!out.contains(child.getId())) {
                    out.add(child.getId());
                }
            }
        }
        return out;
    }

    /// Everybody a target naming this group reaches: its own active members
    /// and those of every active group under it, so a grade reaches all its
    /// classes. An archived group reaches nobody, and neither does what is
    /// under it through it.
    public List<String> membersUnder(String id) throws IOException {
        List<String> out = new ArrayList<String>();
        for (String g : descendants(id)) {
            if (!lineageActive(g, id)) {
                continue;
            }
            for (String m : membersOf(g)) {
                if (!out.contains(m)) {
                    out.add(m);
                }
            }
        }
        return out;
    }

    /// Whether every group from `g` up to `top` is active.
    private boolean lineageActive(String g, String top) {
        for (String at : lineage(g)) {
            if (!groupActive(at)) {
                return false;
            }
            if (at.equals(top)) {
                return true;
            }
        }
        return true;
    }

    /// The groups whose targets reach `username`: the groups they are in and
    /// every active group above those, nearest first.
    public List<String> reachedBy(String username) throws IOException {
        List<String> out = new ArrayList<String>();
        for (String g : groupsOf(username)) {
            for (String at : lineage(g)) {
                if (!groupActive(at)) {
                    break;
                }
                if (!out.contains(at)) {
                    out.add(at);
                }
            }
        }
        return out;
    }

    /// Whether `username` is in the group with that display name. `Name#lead`
    /// (any role after the `#`) asks for that role in the group, which is how an
    /// approval step names "a teacher of 7B" rather than everyone in it.
    public boolean isMember(String displayName, String username) throws IOException {
        if (displayName == null) {
            return false;
        }
        String role = null;
        String name = displayName;
        int hash = displayName.lastIndexOf('#');
        if (hash > 0) {
            role = displayName.substring(hash + 1);
            name = displayName.substring(0, hash);
        }
        String held = roleIn(idOf(name), username);
        return held != null && (role == null || role.equals(held));
    }
}
