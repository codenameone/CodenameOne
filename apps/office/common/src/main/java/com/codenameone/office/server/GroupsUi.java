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
package com.codenameone.office.server;

import com.codename1.io.rest.Response;
import com.codenameone.office.api.GroupDto;
import com.codenameone.office.api.GroupInviteDto;
import com.codenameone.office.api.GroupsApi;
import com.codenameone.office.api.LabelDto;
import com.codenameone.office.api.MemberDto;
import com.codenameone.office.api.RosterDto;
import com.codenameone.office.api.RosterReportDto;
import com.codenameone.office.commands.Ask;

import java.util.ArrayList;
import java.util.List;

/// Groups on the server: classes, departments, teams and the hierarchy between
/// them. Lists the caller's groups (every group for an administrator) as a tree,
/// shows a group's members with their role and where the membership came from,
/// and lets a lead or an administrator add and remove members, create invite
/// codes, approve join requests and import a CSV roster after a dry-run
/// preview. Anyone can join with a code.
///
/// Every prompt goes through `Ask`, and the server through the `GroupsApi`
/// handed in, so a test drives the whole flow with scripted answers and a stub
/// API. The server decides who may do what; a refusal is shown, not hidden.
public final class GroupsUi {
    static final String TITLE = "Groups";
    static final String[] ACTIONS = {"Members", "Add member", "Remove member", "Create invite code",
        "Join requests", "Import CSV roster"};

    private final GroupsApi api;

    /// A controller over an API.
    ///
    /// #### Parameters
    ///
    /// - `api`: the groups API of the signed-in server
    GroupsUi(GroupsApi api) {
        this.api = api;
    }

    /// Opens the groups list of the signed-in server.
    public static void show() {
        GroupsApi a = OfficeServer.isSignedIn() ? OfficeServer.groups() : null;
        if (a == null) {
            Ask.tell(TITLE, "Sign in to a server to see your groups.");
            return;
        }
        new GroupsUi(a).list();
    }

    /// Asks for an invite code and joins its group.
    public static void joinWithCode() {
        GroupsApi a = OfficeServer.isSignedIn() ? OfficeServer.groups() : null;
        if (a == null) {
            Ask.tell("Join a group", "Sign in to a server to join a group.");
            return;
        }
        new GroupsUi(a).join();
    }

    /// The groups in tree order, each followed by its children; a group whose
    /// parent is not in the list is a root. A cycle cannot loop.
    ///
    /// #### Parameters
    ///
    /// - `groups`: the groups as the server lists them
    ///
    /// #### Returns
    ///
    /// the ordered groups
    public static List<GroupDto> tree(List<GroupDto> groups) {
        List<GroupDto> out = new ArrayList<GroupDto>();
        for (GroupDto g : groups) {
            if (parentIn(g, groups) == null) {
                walk(g, groups, out);
            }
        }
        // anything a cycle kept out of the walk still shows
        for (GroupDto g : groups) {
            walk(g, groups, out);
        }
        return out;
    }

    private static void walk(GroupDto g, List<GroupDto> all, List<GroupDto> out) {
        if (out.contains(g)) {
            return;
        }
        out.add(g);
        for (GroupDto c : all) {
            if (g.id() != null && g.id().equals(c.parentId())) {
                walk(c, all, out);
            }
        }
    }

    private static GroupDto parentIn(GroupDto g, List<GroupDto> all) {
        if (g.parentId() == null || g.parentId().length() == 0 || g.parentId().equals(g.id())) {
            return null;
        }
        for (GroupDto p : all) {
            if (g.parentId().equals(p.id())) {
                return p;
            }
        }
        return null;
    }

    static int depth(GroupDto g, List<GroupDto> all) {
        int d = 0;
        GroupDto p = parentIn(g, all);
        while (p != null && d < all.size()) {
            d++;
            p = parentIn(p, all);
        }
        return d;
    }

    /// One line of the groups list: indented by depth, with kind, the caller's
    /// role and whether it is archived.
    ///
    /// #### Parameters
    ///
    /// - `g`: the group
    /// - `all`: every listed group, for the depth
    ///
    /// #### Returns
    ///
    /// the line
    public static String describe(GroupDto g, List<GroupDto> all) {
        StringBuilder b = new StringBuilder();
        for (int i = depth(g, all); i > 0; i--) {
            b.append("    ");
        }
        b.append(g.name() == null || g.name().length() == 0 ? "Unnamed group" : g.name());
        if (g.kind() != null && g.kind().length() > 0) {
            b.append(" (").append(g.kind()).append(')');
        }
        if (g.role() != null && g.role().length() > 0) {
            b.append(" - ").append(g.role());
        }
        if (g.archived()) {
            b.append(", archived");
        }
        return b.toString();
    }

    /// One line of a members list: user, role and the source of the membership.
    ///
    /// #### Parameters
    ///
    /// - `m`: the member
    ///
    /// #### Returns
    ///
    /// the line
    public static String describe(MemberDto m) {
        StringBuilder b = new StringBuilder(m.username()).append(" - ")
                .append(m.role() == null || m.role().length() == 0 ? "member" : m.role());
        if (m.source() != null && m.source().length() > 0) {
            b.append(", from ").append(m.source());
        }
        return b.toString();
    }

    /// What an import did, or would do on a dry run.
    ///
    /// #### Parameters
    ///
    /// - `r`: the server's report
    ///
    /// #### Returns
    ///
    /// the summary
    public static String describe(RosterReportDto r) {
        StringBuilder b = new StringBuilder(r.dryRun() ? "The import would add " : "Added ")
                .append(r.added()).append(", change ").append(r.changed()).append(" and leave ")
                .append(r.unchanged()).append(" as they are");
        if (r.removed() > 0) {
            b.append(", removing ").append(r.removed());
        }
        b.append('.');
        if (r.unknown() != null && !r.unknown().isEmpty()) {
            b.append(" No account matches: ");
            for (int i = 0; i < r.unknown().size(); i++) {
                b.append(i == 0 ? "" : ", ").append(r.unknown().get(i));
            }
            b.append('.');
        }
        return b.toString();
    }

    private static boolean failed(Response<?> r, String title) {
        if (r != null && r.getResponseCode() / 100 == 2) {
            return false;
        }
        Ask.tell(title, "The server refused (" + (r == null ? 0 : r.getResponseCode()) + ").");
        return true;
    }

    /// Lists the groups, then offers what can be done with the one picked.
    public void list() {
        api.groups(r -> {
            if (failed(r, TITLE)) {
                return;
            }
            List<GroupDto> all = r.getResponseData();
            if (all == null || all.isEmpty()) {
                Ask.tell(TITLE, "You are not in any group yet. Join one with the code you were given.");
                return;
            }
            List<GroupDto> ordered = tree(all);
            String[] labels = new String[ordered.size()];
            for (int i = 0; i < labels.length; i++) {
                labels[i] = describe(ordered.get(i), all);
            }
            int i = Ask.pick(TITLE, "Choose a group", labels);
            if (i >= 0) {
                act(ordered.get(i));
            }
        });
    }

    /// Offers the actions on one group.
    ///
    /// #### Parameters
    ///
    /// - `g`: the group
    public void act(GroupDto g) {
        int a = Ask.pick(g.name(), "What would you like to do?", ACTIONS);
        String id = g.id();
        switch (a) {
            case 0:
                members(id, g.name());
                break;
            case 1:
                add(id);
                break;
            case 2:
                remove(id);
                break;
            case 3:
                invite(id);
                break;
            case 4:
                requests(id);
                break;
            case 5:
                importCsv(id);
                break;
            default:
                break;
        }
    }

    void members(String id, String name) {
        api.members(id, r -> {
            if (failed(r, name)) {
                return;
            }
            List<MemberDto> ms = r.getResponseData();
            StringBuilder b = new StringBuilder();
            for (MemberDto m : ms) {
                b.append(describe(m)).append('\n');
            }
            Ask.tell(name, ms.isEmpty() ? "Nobody is in this group yet." : b.toString().trim());
        });
    }

    void add(String id) {
        String entered = Ask.value("Add member", "User name or e-mail", null);
        if (entered == null || entered.trim().length() == 0) {
            return;
        }
        final String user = entered.trim();
        int role = Ask.pick("Add member", "Role in the group", new String[] {"Member", "Lead"});
        if (role < 0) {
            return;
        }
        api.assign(id, new MemberDto(user, role == 1 ? "lead" : "member", "admin", "", 0L, 0L), r -> {
            if (!failed(r, "Add member")) {
                Ask.tell("Add member", user + " is now in the group.");
            }
        });
    }

    void remove(String id) {
        api.members(id, r -> {
            if (failed(r, "Remove member")) {
                return;
            }
            List<MemberDto> ms = r.getResponseData();
            if (ms.isEmpty()) {
                Ask.tell("Remove member", "Nobody is in this group yet.");
                return;
            }
            String[] labels = new String[ms.size()];
            for (int i = 0; i < labels.length; i++) {
                labels[i] = describe(ms.get(i));
            }
            int i = Ask.pick("Remove member", "Choose who leaves the group", labels);
            if (i < 0) {
                return;
            }
            final String user = ms.get(i).username();
            if (Ask.confirm("Remove member", user + " loses access to what is shared with this group.", "Remove")) {
                api.remove(id, new LabelDto(user), rr -> {
                    if (!failed(rr, "Remove member")) {
                        Ask.tell("Remove member", user + " was removed.");
                    }
                });
            }
        });
    }

    void invite(String id) {
        int kind = Ask.pick("Create invite code", "Who gets in with the code",
                new String[] {"Anyone with the code", "Anyone with the code, after I approve"});
        if (kind < 0) {
            return;
        }
        api.invite(id, new GroupInviteDto(null, id, "member", 0L, kind == 1), r -> {
            if (!failed(r, "Create invite code")) {
                Ask.tell("Create invite code", "Share this code: " + r.getResponseData().code()
                        + ". It works for a week.");
            }
        });
    }

    void requests(String id) {
        api.requests(id, r -> {
            if (failed(r, "Join requests")) {
                return;
            }
            List<MemberDto> ms = r.getResponseData();
            if (ms.isEmpty()) {
                Ask.tell("Join requests", "No request is waiting.");
                return;
            }
            for (MemberDto m : ms) {
                int v = Ask.pick("Join requests", m.username() + " asks to join.", new String[] {"Approve", "Deny"});
                if (v < 0) {
                    return;
                }
                api.decide(id, new LabelDto(m.username() + ":" + (v == 0 ? "approve" : "deny")),
                        rr -> failed(rr, "Join requests"));
            }
        });
    }

    void importCsv(String id) {
        final String csv = Ask.value("Import CSV roster",
                "Paste the roster: a header row (email, username, role) and one row per person", null);
        if (csv == null || csv.trim().length() == 0) {
            return;
        }
        // a dry run first; the real import only once the preview was confirmed
        api.importRoster(id, new RosterDto(csv, null, true), r -> {
            if (failed(r, "Import CSV roster")) {
                return;
            }
            if (Ask.confirm("Import CSV roster", describe(r.getResponseData()), "Import")) {
                api.importRoster(id, new RosterDto(csv, null, false), rr -> {
                    if (!failed(rr, "Import CSV roster")) {
                        Ask.tell("Import CSV roster", describe(rr.getResponseData()));
                    }
                });
            }
        });
    }

    /// Joins a group with an invite code.
    public void join() {
        String code = Ask.value("Join a group", "The code you were given", null);
        if (code == null || code.trim().length() == 0) {
            return;
        }
        api.join(new LabelDto(code.trim()), r -> {
            if (failed(r, "Join a group")) {
                return;
            }
            String v = r.getResponseData() == null ? null : r.getResponseData().value();
            Ask.tell("Join a group", "pending".equals(v) ? "Your request was sent. A group lead will approve it."
                    : "You joined the group.");
        });
    }
}
