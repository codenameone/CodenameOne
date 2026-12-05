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
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codenameone.office.api.GroupDto;
import com.codenameone.office.api.GroupInviteDto;
import com.codenameone.office.api.MemberDto;
import com.codenameone.office.api.RosterReportDto;
import com.codenameone.office.server.Ids;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.policy.Policies;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// Managing groups and every way into one. Whatever the path -- an
/// administrator's assignment, a CSV roster, an invite code, an approved
/// request, an LTI roster sync, identity-provider claims, SCIM -- the result is
/// the same [GroupMember] with its [Membership] recording role, source and
/// window, so every consumer ([Groups]) reads one model. People are matched by
/// account or by the external id their source gives them, never by a display
/// name. Every change is audited.
@Component
public class GroupDirectory {
    /// Membership source: an administrator or lead assigned it.
    public static final String ADMIN = "admin";
    /// Membership source: a CSV roster import.
    public static final String CSV = "csv";
    /// Membership source: an invite code.
    public static final String INVITE = "invite";
    /// Membership source: an approved request.
    public static final String REQUEST = "request";
    /// Membership source: an LTI roster sync.
    public static final String LTI = "lti";
    /// Membership source: identity-provider group claims.
    public static final String OIDC = "oidc";
    /// Membership source: a SCIM provisioning client.
    public static final String SCIM = "scim";

    static final String ADDED = "added";
    static final String CHANGED = "changed";
    static final String UNCHANGED = "unchanged";
    private static final String PENDING = "pending";
    private static final long WEEK = 7L * 24 * 60 * 60 * 1000;

    private final ScimGroupRepository groups;
    private final GroupMemberRepository members;
    private final GroupInfoRepository infos;
    private final MembershipRepository memberships;
    private final GroupInviteRepository invites;
    private final JoinRequestRepository requests;
    private final Groups model;
    private final Accounts accounts;
    private final Policies policies;

    public GroupDirectory(ScimGroupRepository groups, GroupMemberRepository members, GroupInfoRepository infos,
            MembershipRepository memberships, GroupInviteRepository invites, JoinRequestRepository requests,
            Groups model, Accounts accounts, Policies policies) {
        this.groups = groups;
        this.members = members;
        this.infos = infos;
        this.memberships = memberships;
        this.invites = invites;
        this.requests = requests;
        this.model = model;
        this.accounts = accounts;
        this.policies = policies;
    }

    private static boolean admin() {
        return Caller.hasRole(Accounts.ADMIN);
    }

    private ScimGroup group(String id) {
        ScimGroup g = id == null ? null : groups.findById(id);
        if (g == null) {
            throw new ResponseStatusException(404, "No such group");
        }
        return g;
    }

    /// Refuses unless `caller` is an administrator or leads the group.
    void manage(String caller, String id) throws IOException {
        group(id);
        if (!admin() && !model.isLead(id, caller)) {
            throw new ResponseStatusException(403, "Only a lead of the group or an administrator can manage it");
        }
    }

    private static String text(String s) {
        return s == null ? "" : s.trim();
    }

    private static String role(String r) {
        String v = text(r);
        if (v.length() == 0) {
            return Groups.MEMBER;
        }
        if (!Groups.MEMBER.equals(v) && !Groups.LEAD.equals(v)) {
            throw new ResponseStatusException(400, "A role in a group is member or lead");
        }
        return v;
    }

    GroupDto dto(ScimGroup g, String caller) throws IOException {
        GroupInfo i = infos.findById(g.getId());
        String r = model.roleIn(g.getId(), caller);
        String held = r == null ? "" : r;
        if (i == null) {
            return new GroupDto(g.getId(), g.getDisplayName(), "group", "", false, 0L, 0L, "", "", held);
        }
        return new GroupDto(g.getId(), g.getDisplayName(), i.getKind(), i.getParentId(), i.isArchived(),
                i.getStartsAt(), i.getEndsAt(), i.getPolicyPreset(), i.getExternalId(), held);
    }

    /// The caller's groups, or every group for an administrator.
    public List<GroupDto> list(String caller) throws IOException {
        List<GroupDto> out = new ArrayList<GroupDto>();
        if (admin()) {
            for (ScimGroup g : groups.findAll()) {
                out.add(dto(g, caller));
            }
            return out;
        }
        for (String id : model.groupsOf(caller)) {
            ScimGroup g = groups.findById(id);
            if (g != null) {
                out.add(dto(g, caller));
            }
        }
        return out;
    }

    /// Creates a group; administrators only.
    public GroupDto create(String caller, GroupDto in) throws IOException {
        if (!admin()) {
            throw new ResponseStatusException(403, "Only an administrator can create a group");
        }
        String name = in == null ? "" : text(in.name());
        if (name.length() == 0) {
            throw new ResponseStatusException(400, "Name the group");
        }
        if (!groups.findByDisplayName(name).isEmpty()) {
            throw new ResponseStatusException(409, "A group with that name exists");
        }
        ScimGroup g = new ScimGroup();
        g.setId(Ids.next());
        g.setDisplayName(name);
        GroupInfo i = new GroupInfo();
        i.setId(g.getId());
        apply(i, in);
        groups.insert(g);
        infos.insert(i);
        policies.record(caller, "group.create", g.getId(), name + " kind=" + i.getKind());
        return dto(g, caller);
    }

    /// Changes a group's details; the caller must manage it, and only an
    /// administrator moves it in the hierarchy or sets its preset.
    public GroupDto update(String caller, String id, GroupDto in) throws IOException {
        manage(caller, id);
        if (in == null) {
            throw new ResponseStatusException(400, "Send the group");
        }
        GroupInfo i = infos.findById(id);
        boolean fresh = i == null;
        if (fresh) {
            i = new GroupInfo();
            i.setId(id);
        }
        if (!admin() && (!text(in.parentId()).equals(i.getParentId())
                || !text(in.policyPreset()).equals(i.getPolicyPreset()))) {
            throw new ResponseStatusException(403, "Only an administrator can move a group or set its policy");
        }
        apply(i, in);
        if (fresh) {
            infos.insert(i);
        } else {
            infos.save(i);
        }
        policies.record(caller, "group.update", id, "kind=" + i.getKind() + " parent=" + i.getParentId()
                + " archived=" + i.isArchived() + " preset=" + i.getPolicyPreset());
        return dto(group(id), caller);
    }

    private void apply(GroupInfo i, GroupDto in) {
        if (in == null) {
            return;
        }
        String kind = text(in.kind());
        i.setKind(kind.length() == 0 ? "group" : kind);
        String parent = text(in.parentId());
        if (parent.length() > 0) {
            group(parent);
            if (model.lineage(parent).contains(i.getId())) {
                throw new ResponseStatusException(400, "A group cannot sit under itself");
            }
        }
        i.setParentId(parent);
        i.setArchived(in.archived());
        i.setStartsAt(in.startsAt());
        i.setEndsAt(in.endsAt());
        i.setPolicyPreset(text(in.policyPreset()));
        i.setExternalId(text(in.externalId()));
    }

    /// The members of a group, active or not; for those who manage it or are in it.
    public List<MemberDto> members(String caller, String id) throws IOException {
        group(id);
        if (!admin() && model.roleIn(id, caller) == null) {
            throw new ResponseStatusException(403, "You are not in this group");
        }
        List<MemberDto> out = new ArrayList<MemberDto>();
        for (GroupMember m : members.findByGroupId(id)) {
            out.add(member(m.getUsername(), model.details(id, m.getUsername())));
        }
        return out;
    }

    static MemberDto member(String username, Membership m) {
        if (m == null) {
            return new MemberDto(username, Groups.MEMBER, "directory", "", 0L, 0L);
        }
        return new MemberDto(username, m.getRole(), m.getSource(), m.getExternalId(), m.getActiveFrom(),
                m.getActiveUntil());
    }

    /// An administrator or lead adds a member or changes one.
    public MemberDto assign(String caller, String id, MemberDto in) throws IOException {
        manage(caller, id);
        String user = in == null ? "" : text(in.username());
        if (user.length() == 0 || !accounts.exists(user)) {
            throw new ResponseStatusException(404, "No such account");
        }
        String r = role(in.role());
        put(id, user, r, ADMIN, text(in.externalId()), in.activeFrom(), in.activeUntil(), false);
        policies.record(caller, "group.assign", id, user + " role=" + r);
        return member(user, model.details(id, user));
    }

    /// Removes a member; the caller must manage the group, or be leaving it.
    public void remove(String caller, String id, String username) throws IOException {
        if (username == null || !username.equals(caller)) {
            manage(caller, id);
        }
        drop(id, username);
        policies.record(caller, "group.remove", id, username);
    }

    /// Removes every membership record of a group, after SCIM deleted it.
    void dropGroup(String id) {
        members.deleteByGroupId(id);
        memberships.deleteByGroupId(id);
    }

    /// Removes every membership of a user, after SCIM deleted the account.
    void dropUser(String username) {
        members.deleteByUsername(username);
        for (Membership m : memberships.findByUsername(username)) {
            memberships.deleteById(m.getId());
        }
    }

    /// Makes `username` a member as a SCIM client asks, stamped with source
    /// [#SCIM] and the SCIM user id as its external id; a role a lead gave is
    /// kept.
    void provision(String id, String username, String scimId) {
        Membership old = memberships.findById(id + "/" + username);
        put(id, username, old == null ? Groups.MEMBER : old.getRole(), SCIM, scimId == null ? "" : scimId,
                0L, 0L, false);
    }

    void drop(String id, String username) {
        String key = id + "/" + username;
        if (members.existsById(key)) {
            members.deleteById(key);
        }
        if (memberships.existsById(key)) {
            memberships.deleteById(key);
        }
    }

    /// Makes `username` a member with those details, the one write every join
    /// path ends in. Answers [#ADDED], [#CHANGED] or [#UNCHANGED]; with `dryRun`
    /// it only answers.
    String put(String id, String username, String role, String source, String externalId, long from, long until,
            boolean dryRun) {
        String key = id + "/" + username;
        boolean exists = members.existsById(key);
        Membership m = memberships.findById(key);
        if (exists && m != null && m.getRole().equals(role) && m.getExternalId().equals(externalId)
                && source.equals(m.getSource())
                && m.getActiveFrom() == from && m.getActiveUntil() == until) {
            return UNCHANGED;
        }
        if (dryRun) {
            return exists ? CHANGED : ADDED;
        }
        if (!exists) {
            GroupMember g = new GroupMember();
            g.setId(key);
            g.setGroupId(id);
            g.setUsername(username);
            members.insert(g);
        }
        boolean fresh = m == null;
        if (fresh) {
            m = new Membership();
            m.setId(key);
            m.setGroupId(id);
            m.setUsername(username);
        }
        m.setSource(source);
        m.setRole(role);
        m.setExternalId(externalId);
        m.setActiveFrom(from);
        m.setActiveUntil(until);
        if (fresh) {
            memberships.insert(m);
        } else {
            memberships.save(m);
        }
        return exists ? CHANGED : ADDED;
    }

    /// The account an external id was seen with in any group, or null.
    private String byExternalId(String externalId) {
        if (externalId.length() == 0) {
            return null;
        }
        List<Membership> found = memberships.findByExternalId(externalId);
        return found.isEmpty() ? null : found.get(0).getUsername();
    }

    /// The account a roster row names: by user name, then e-mail, then an
    /// external id already known; null when it names nobody.
    String resolve(String username, String email, String externalId) {
        if (username.length() > 0 && accounts.exists(username)) {
            return username;
        }
        if (email.length() > 0) {
            String e = Accounts.email(email);
            if (accounts.exists(e)) {
                return e;
            }
        }
        String known = byExternalId(externalId);
        return known != null && accounts.exists(known) ? known : null;
    }

    /// Imports a CSV roster. The header names the columns (`email`, `username`,
    /// `external_id`, `role`; any order, any case); rows are matched to accounts
    /// and made members, so importing the same file again changes nothing.
    public RosterReportDto importCsv(String caller, String id, String csv, boolean dryRun) throws IOException {
        manage(caller, id);
        List<List<String>> rows = Csv.parse(csv == null ? "" : csv);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(400, "The roster is empty");
        }
        List<String> head = rows.get(0);
        int cu = Csv.column(head, "username");
        int ce = Csv.column(head, "email");
        int cx = Csv.column(head, "external_id");
        int cr = Csv.column(head, "role");
        if (cu < 0 && ce < 0 && cx < 0) {
            throw new ResponseStatusException(400, "The header must name email, username or external_id");
        }
        int[] counts = new int[3];
        List<String> unknown = new ArrayList<String>();
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            String x = Csv.cell(row, cx);
            String user = resolve(Csv.cell(row, cu), Csv.cell(row, ce), x);
            if (user == null) {
                unknown.add("line " + (r + 1));
                continue;
            }
            Membership old = model.details(id, user);
            String ext = x.length() == 0 && old != null ? old.getExternalId() : x;
            count(counts, put(id, user, role(Csv.cell(row, cr)), CSV, ext,
                    old == null ? 0L : old.getActiveFrom(), old == null ? 0L : old.getActiveUntil(), dryRun));
        }
        if (!dryRun) {
            policies.record(caller, "group.import", id, "added=" + counts[0] + " changed=" + counts[1]
                    + " unchanged=" + counts[2] + " unknown=" + unknown.size());
        }
        return new RosterReportDto(counts[0], counts[1], counts[2], 0, unknown, dryRun);
    }

    private static void count(int[] counts, String result) {
        if (ADDED.equals(result)) {
            counts[0]++;
        } else if (CHANGED.equals(result)) {
            counts[1]++;
        } else {
            counts[2]++;
        }
    }

    /// Brings a group's LTI members in line with a roster service's list (Names
    /// and Role Provisioning). Members are keyed by their LTI `sub`, the
    /// external id: when the platform reports a new user name for a known id the
    /// membership moves to that account, and an LTI member no longer listed is
    /// removed. Members from other sources are left alone.
    public RosterReportDto syncLti(String caller, String id, List<MemberDto> roster, boolean dryRun)
            throws IOException {
        manage(caller, id);
        int[] counts = new int[3];
        int removed = 0;
        List<String> unknown = new ArrayList<String>();
        List<String> seen = new ArrayList<String>();
        List<Membership> current = memberships.findByGroupId(id);
        List<MemberDto> rows = roster == null ? new ArrayList<MemberDto>() : roster;
        for (MemberDto in : rows) {
            String ext = text(in.externalId());
            if (ext.length() == 0) {
                unknown.add(text(in.username()));
                continue;
            }
            seen.add(ext);
            Membership prior = null;
            for (Membership m : current) {
                if (LTI.equals(m.getSource()) && ext.equals(m.getExternalId())) {
                    prior = m;
                }
            }
            String user = resolve(text(in.username()), "", "");
            if (user == null && prior != null) {
                user = prior.getUsername();
            }
            if (user == null) {
                unknown.add(ext);
                continue;
            }
            if (prior != null && !prior.getUsername().equals(user)) {
                counts[1]++;
                if (!dryRun) {
                    drop(id, prior.getUsername());
                    put(id, user, role(in.role()), LTI, ext, 0L, 0L, false);
                }
                continue;
            }
            count(counts, put(id, user, role(in.role()), LTI, ext, 0L, 0L, dryRun));
        }
        for (Membership m : current) {
            if (LTI.equals(m.getSource()) && !seen.contains(m.getExternalId())) {
                removed++;
                if (!dryRun) {
                    drop(id, m.getUsername());
                }
            }
        }
        if (!dryRun) {
            policies.record(caller, "group.lti-sync", id, "added=" + counts[0] + " changed=" + counts[1]
                    + " removed=" + removed);
        }
        return new RosterReportDto(counts[0], counts[1], counts[2], removed, unknown, dryRun);
    }

    /// Applies an identity provider's group claims (OIDC `groups`, SAML
    /// attributes, SCIM-style group names) to `username`: each claimed value
    /// that names a group, by its external id or name, makes them a member, and
    /// a membership earlier claims made that is no longer claimed is removed.
    /// Memberships from other sources are left alone.
    public void applyClaims(String username, List<String> claimed) throws IOException {
        List<String> ids = new ArrayList<String>();
        List<String> values = claimed == null ? new ArrayList<String>() : claimed;
        for (String c : values) {
            String v = text(c);
            if (v.length() == 0) {
                continue;
            }
            for (GroupInfo i : infos.findByExternalId(v)) {
                ids.add(i.getId());
            }
            String byName = model.idOf(v);
            if (byName != null && !ids.contains(byName)) {
                ids.add(byName);
            }
        }
        for (String id : ids) {
            Membership old = model.details(id, username);
            boolean member = members.existsById(id + "/" + username);
            if (!member || old != null && OIDC.equals(old.getSource())) {
                put(id, username, old == null ? Groups.MEMBER : old.getRole(), OIDC, "", 0L, 0L, false);
            }
        }
        for (Membership m : memberships.findByUsername(username)) {
            if (OIDC.equals(m.getSource()) && !ids.contains(m.getGroupId())) {
                drop(m.getGroupId(), username);
            }
        }
        policies.record(username, "group.claims", username, "groups=" + ids.size());
    }

    /// Creates an invite code; one that names no expiry lasts a week.
    public GroupInviteDto invite(String caller, String id, GroupInviteDto in) throws IOException {
        manage(caller, id);
        GroupInvite i = new GroupInvite();
        i.setId(Ids.next());
        i.setGroupId(id);
        i.setRole(role(in == null ? null : in.role()));
        long exp = in == null ? 0L : in.expiresAt();
        i.setExpiresAt(exp == 0L ? System.currentTimeMillis() + WEEK : exp);
        i.setApproval(in != null && in.approval());
        i.setCreatedBy(caller);
        invites.insert(i);
        policies.record(caller, "group.invite", id, "role=" + i.getRole() + " approval=" + i.isApproval());
        return new GroupInviteDto(i.getId(), id, i.getRole(), i.getExpiresAt(), i.isApproval());
    }

    /// Joins with an invite code: `joined`, or `pending` when it needs approval.
    public String join(String caller, String code) throws IOException {
        GroupInvite i = code == null || code.trim().length() == 0 ? null : invites.findById(code.trim());
        if (i == null || groups.findById(i.getGroupId()) == null) {
            throw new ResponseStatusException(404, "That code is not valid");
        }
        if (System.currentTimeMillis() >= i.getExpiresAt()) {
            throw new ResponseStatusException(410, "That code has expired");
        }
        if (!model.groupActive(i.getGroupId())) {
            throw new ResponseStatusException(410, "That group is archived");
        }
        if (i.isApproval()) {
            file(caller, i.getGroupId(), i.getRole(), INVITE);
            return PENDING;
        }
        put(i.getGroupId(), caller, i.getRole(), INVITE, "", 0L, 0L, false);
        policies.record(caller, "group.join", i.getGroupId(), INVITE);
        return "joined";
    }

    /// Files a request to join; a lead decides it.
    public String request(String caller, String id) throws IOException {
        group(id);
        if (!model.groupActive(id)) {
            throw new ResponseStatusException(410, "That group is archived");
        }
        file(caller, id, Groups.MEMBER, REQUEST);
        return PENDING;
    }

    private void file(String caller, String id, String role, String source) throws IOException {
        String key = id + "/" + caller;
        JoinRequest r = requests.findById(key);
        boolean fresh = r == null;
        if (fresh) {
            r = new JoinRequest();
            r.setId(key);
            r.setGroupId(id);
            r.setUsername(caller);
        }
        r.setRole(role);
        r.setSource(source);
        r.setStatus(PENDING);
        if (fresh) {
            requests.insert(r);
        } else {
            requests.save(r);
        }
        policies.record(caller, "group.request", id, source);
    }

    /// The pending requests of a group.
    public List<MemberDto> requests(String caller, String id) throws IOException {
        manage(caller, id);
        List<MemberDto> out = new ArrayList<MemberDto>();
        for (JoinRequest r : requests.findByGroupId(id)) {
            if (PENDING.equals(r.getStatus())) {
                out.add(new MemberDto(r.getUsername(), r.getRole(), r.getSource(), "", 0L, 0L));
            }
        }
        return out;
    }

    /// Approves or denies a request: `username:approve` or `username:deny`.
    public String decide(String caller, String id, String decision) throws IOException {
        manage(caller, id);
        String d = text(decision);
        int colon = d.lastIndexOf(':');
        JoinRequest r = colon <= 0 ? null : requests.findById(id + "/" + d.substring(0, colon));
        if (r == null || !PENDING.equals(r.getStatus())) {
            throw new ResponseStatusException(404, "No such request");
        }
        String verdict = d.substring(colon + 1);
        boolean approve = "approve".equals(verdict);
        if (!approve && !"deny".equals(verdict)) {
            throw new ResponseStatusException(400, "Decide approve or deny");
        }
        r.setStatus(approve ? "approved" : "denied");
        requests.save(r);
        if (approve) {
            put(id, r.getUsername(), r.getRole(), r.getSource(), "", 0L, 0L, false);
        }
        policies.record(caller, "group.decide", id, r.getUsername() + " " + verdict);
        return r.getStatus();
    }
}
