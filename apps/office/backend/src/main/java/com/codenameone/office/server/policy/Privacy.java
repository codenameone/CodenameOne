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
import com.codenameone.office.api.ExportDto;
import com.codenameone.office.api.PrivacyDto;
import com.codenameone.office.api.ShareDto;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.documents.OfficeDocument;
import com.codenameone.office.server.scim.Groups;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/// The school and business privacy guards. Every path by which content leaves
/// the server -- a share, a public link, an export, an assistant, a submission
/// -- calls one of the `check` methods first, so a client that skips its own
/// checks gains nothing.
///
/// The order of a check is fixed: the document's label, then what the caller's
/// role allows, then the DLP scan of the content. Every refusal and every DLP
/// finding is audited.
@Component
public class Privacy {
    public static final String SCHOOL = "school";
    public static final String BUSINESS = "business";
    public static final String CUSTOM = "custom";

    public static final String PUBLIC = "Public";
    public static final String INTERNAL = "Internal";
    public static final String CONFIDENTIAL = "Confidential";
    public static final String RESTRICTED = "Restricted";

    public static final String STUDENT_ROLE = "STUDENT";
    /// How another student appears to a student under the minimal-profile setting.
    public static final String HIDDEN_STUDENT = "A student";

    public static final String CHANGED = "privacy";
    public static final String LABELED = "label";
    public static final String REFUSED = "refused";
    public static final String DLP_WARNED = "dlp-warn";
    public static final String DLP_BLOCKED = "dlp-block";
    public static final String DLP_PROCEEDED = "dlp-proceed";
    public static final String DLP_CANCELLED = "dlp-cancel";
    public static final String EXPORTED = "export";
    public static final String AI_USED = "ai";

    private static final String[] PRESETS = {SCHOOL, BUSINESS, CUSTOM};
    private static final String[] LABELS = {PUBLIC, INTERNAL, CONFIDENTIAL, RESTRICTED};
    private static final String[] AI_LEVELS = {"off", "local", "server", "cloud"};
    private static final String[] DLP_MODES = {"off", "warn", "block"};
    private static final String[] DLP_ACTIONS = {"share", "export", "submit"};
    private static final String KEY = "privacy.";

    private final PolicySettingRepository settings;
    private final DocumentLabelRepository labels;
    private final Policies policies;
    private final Documents documents;
    private final Groups groups;

    public Privacy(PolicySettingRepository settings, DocumentLabelRepository labels, Policies policies,
            Documents documents, Groups groups) {
        this.settings = settings;
        this.labels = labels;
        this.policies = policies;
        this.documents = documents;
        this.groups = groups;
    }

    /// The stored policy, as an administrator edits it.
    public PrivacyDto settings() {
        String preset = text("preset", CUSTOM);
        if (SCHOOL.equals(preset) || BUSINESS.equals(preset)) {
            return preset(preset, text("studentGroup", "students"), false);
        }
        return new PrivacyDto(CUSTOM, text("studentGroup", "students"), flag("studentPublicLinks", true),
                text("studentAi", "server"), text("staffAi", "cloud"), flag("studentExport", true),
                flag("studentPrint", true), flag("watermark", false), text("dlp", "off"),
                flag("minimalProfile", false), flag("classOnlyNearby", false),
                flag("staffViewSubmissions", false), false);
    }

    /// The policy as it applies to `username`; `student` says which half binds.
    public PrivacyDto forUser(String username) throws IOException {
        PrivacyDto p = settings();
        // a group of theirs, or an ancestor of one, with its own preset wins
        String fromGroup = groups.presetFor(username);
        if (SCHOOL.equals(fromGroup) || BUSINESS.equals(fromGroup)) {
            return preset(fromGroup, p.studentGroup(), isStudent(username));
        }
        return new PrivacyDto(p.preset(), p.studentGroup(), p.studentPublicLinks(), p.studentAi(),
                p.staffAi(), p.studentExport(), p.studentPrint(), p.watermark(), p.dlp(),
                p.minimalProfile(), p.classOnlyNearby(), p.staffViewSubmissions(), isStudent(username));
    }

    /// What a preset fixes. A school keeps students off public links and
    /// third-party AI, stops their exports, blocks on DLP and keeps the trash
    /// a year; a business allows what a staff member needs and only warns.
    static PrivacyDto preset(String name, String group, boolean student) {
        if (SCHOOL.equals(name)) {
            return new PrivacyDto(SCHOOL, group, false, "local", "server", false, false, true, "block",
                    true, true, true, student);
        }
        return new PrivacyDto(BUSINESS, group, true, "server", "cloud", true, true, true, "warn",
                false, false, false, student);
    }

    /// Stores a new policy; a preset other than custom replaces every field.
    public PrivacyDto update(String admin, PrivacyDto in) throws IOException {
        if (in == null) {
            throw new ResponseStatusException(400, "Send the privacy policy to store");
        }
        String preset = in.preset() == null || in.preset().isEmpty() ? CUSTOM : in.preset();
        oneOf("preset", preset, PRESETS);
        String group = in.studentGroup() == null ? "" : in.studentGroup().trim();
        PrivacyDto p = CUSTOM.equals(preset) ? in : preset(preset, group, false);
        oneOf("studentAi", p.studentAi(), AI_LEVELS);
        oneOf("staffAi", p.staffAi(), AI_LEVELS);
        oneOf("dlp", p.dlp(), DLP_MODES);
        if ("cloud".equals(p.studentAi())) {
            throw new ResponseStatusException(400, "Students cannot be given third-party cloud AI");
        }
        put("preset", preset);
        put("studentGroup", group);
        put("studentPublicLinks", String.valueOf(p.studentPublicLinks()));
        put("studentAi", p.studentAi());
        put("staffAi", p.staffAi());
        put("studentExport", String.valueOf(p.studentExport()));
        put("studentPrint", String.valueOf(p.studentPrint()));
        put("watermark", String.valueOf(p.watermark()));
        put("dlp", p.dlp());
        put("minimalProfile", String.valueOf(p.minimalProfile()));
        put("classOnlyNearby", String.valueOf(p.classOnlyNearby()));
        put("staffViewSubmissions", String.valueOf(p.staffViewSubmissions()));
        if (SCHOOL.equals(preset) && policies.policy().retentionDays() == 0) {
            // schools keep deleted work for a school year before it is purged
            PolicySetting r = new PolicySetting();
            r.setId("retentionDays");
            r.setValue("365");
            if (settings.findById("retentionDays") == null) {
                settings.insert(r);
            } else {
                settings.save(r);
            }
        }
        policies.record(admin, CHANGED, "org", "preset=" + preset + " dlp=" + p.dlp()
                + " studentAi=" + p.studentAi() + " staffAi=" + p.staffAi());
        return settings();
    }

    /// Whether `username` is a student: a member of the student group, or the
    /// caller holding the `STUDENT` role.
    public boolean isStudent(String username) throws IOException {
        if (username == null) {
            return false;
        }
        if (username.equals(Caller.name()) && Caller.hasRole(STUDENT_ROLE)) {
            return true;
        }
        String group = settings().studentGroup();
        return group != null && !group.isEmpty() && groups.isMember(group, username);
    }

    /// The classmates of `username`: everyone who shares a class with them,
    /// where a class is any group they are in other than the organization-wide
    /// student group -- a group the teacher made, an LTI course's members, a
    /// SCIM group. Under the Classroom preset a student's nearby picker offers
    /// these names only. The caller is not listed.
    public List<String> roster(String username) throws IOException {
        List<String> out = new ArrayList<String>();
        if (username == null) {
            return out;
        }
        String studentGroup = settings().studentGroup();
        String skip = studentGroup == null || studentGroup.isEmpty() ? null : groups.idOf(studentGroup);
        for (String id : groups.groupsOf(username)) {
            if (id.equals(skip)) {
                continue;
            }
            for (String member : groups.membersOf(id)) {
                if (!member.equals(username) && !out.contains(member)) {
                    out.add(member);
                }
            }
        }
        return out;
    }

    /// A document's label; Internal when none was set.
    public String label(String username, String id) throws IOException {
        documents.role(username, id);
        return labelOf(id);
    }

    /// A document's label for the server's own records, read without the access check
    /// [#label] makes: a group lead listing submissions is not a reader of the documents.
    public String labelForRecords(String id) {
        return labelOf(id);
    }

    String labelOf(String id) {
        DocumentLabel l = labels.findById(id);
        return l == null ? INTERNAL : l.getValue();
    }

    /// Labels a document. Only its owner or an administrator may.
    public String setLabel(String username, String id, String value) throws IOException {
        String role = documents.role(username, id);
        if (!Documents.OWNER.equals(role) && !Caller.hasRole(Accounts.ADMIN)) {
            throw new ResponseStatusException(403, "Only the owner or an administrator can label a document");
        }
        oneOf("label", value, LABELS);
        DocumentLabel l = labels.findById(id);
        if (l == null) {
            l = new DocumentLabel();
            l.setId(id);
            l.setValue(value);
            labels.insert(l);
        } else {
            l.setValue(value);
            labels.save(l);
        }
        policies.record(username, LABELED, id, value);
        return value;
    }

    /// Before a share with `target` (an e-mail or a group).
    public void checkShare(String username, String id, String target) throws IOException {
        if (RESTRICTED.equals(labelOf(id)) && outside(username, target)) {
            refuse(username, id, "A Restricted document cannot be shared outside your organization");
        }
        dlp(username, id, "share");
    }

    /// Before a public link is created: the label, the organization's policy and the
    /// student settings decide whether the document may have one at all.
    public void checkLink(String username, String id) throws IOException {
        String label = labelOf(id);
        if (RESTRICTED.equals(label) || CONFIDENTIAL.equals(label)) {
            refuse(username, id, "A " + label + " document cannot have a public link");
        }
        if (!policies.policy().publicLinks() || !Policies.SHARING_OPEN.equals(policies.policy().sharing())) {
            refuse(username, id, "Your organization does not allow public links");
        }
        if (isStudent(username) && !settings().studentPublicLinks()) {
            refuse(username, id, "Students cannot create public links");
        }
        dlp(username, id, "share");
    }

    /// Before an export, download or print: the content and its watermark.
    public ExportDto export(String username, String id) throws IOException {
        String label = labelOf(id);
        if (RESTRICTED.equals(label)) {
            refuse(username, id, "A Restricted document cannot be exported");
        }
        if (isStudent(username) && !settings().studentExport()) {
            refuse(username, id, "Students cannot export documents");
        }
        OfficeDocument d = readable(username, id);
        if (d == null) {
            throw new ResponseStatusException(409, "This document is end-to-end encrypted; export it on the device");
        }
        dlp(username, id, "export");
        String mark = "";
        if (CONFIDENTIAL.equals(label) && settings().watermark()) {
            mark = label + " - " + username + " - " + Instant.now().toString();
        }
        policies.record(username, EXPORTED, id, mark.isEmpty() ? label : mark);
        return new ExportDto(d.getData(), label, mark);
    }

    /// Before content goes to an assistant at `level` (`local`, `server`, `cloud`).
    public String checkAi(String username, String id, String level) throws IOException {
        oneOf("level", level, AI_LEVELS);
        if ("off".equals(level)) {
            return level;
        }
        if (RESTRICTED.equals(labelOf(id)) && !"local".equals(level)) {
            refuse(username, id, "A Restricted document cannot be sent to an assistant");
        }
        boolean student = isStudent(username);
        String allowed = student ? settings().studentAi() : settings().staffAi();
        if (student && "cloud".equals(level) || rank(level) > rank(allowed)) {
            refuse(username, id, "Your organization does not allow " + level + " AI"
                    + (student ? " for students" : ""));
        }
        if (!"local".equals(level)) {
            dlp(username, id, "ai");
        }
        policies.record(username, AI_USED, id, level);
        return level;
    }

    /// Before a document is handed in through LTI.
    public void checkSubmit(String username, String id) throws IOException {
        if (RESTRICTED.equals(labelOf(id))) {
            refuse(username, id, "A Restricted document cannot be submitted outside the server");
        }
        dlp(username, id, "submit");
    }

    private void dlp(String username, String id, String action) throws IOException {
        if ("off".equals(settings().dlp())) {
            return;
        }
        verdict(username, id, action, scan(username, id));
    }

    private String scan(String username, String id) throws IOException {
        OfficeDocument d = readable(username, id);
        if (d == null) {
            // the server cannot read an end-to-end document; the device checks it
            return null;
        }
        String found = Dlp.scan(Dlp.documentText(d.getData()));
        if (found == null) {
            found = Dlp.scan(d.getOps());
        }
        if (found == null) {
            found = Dlp.scan(d.getSnapshot());
        }
        return found;
    }

    /// The warning the client shows before `action`, asked ahead of the action
    /// itself: what DLP finds, or null when it finds nothing or is off. Under
    /// `block` this refuses (and records) exactly as the action would. Reading
    /// the document requires access to it, which `readable` checks.
    public String dlpCheck(String username, String id, String action) throws IOException {
        oneOf("action", action, DLP_ACTIONS);
        if ("off".equals(settings().dlp())) {
            return null;
        }
        String found = scan(username, id);
        if (found != null && "block".equals(settings().dlp())) {
            verdict(username, id, action, found);
        }
        return found;
    }

    /// Records what the user answered a DLP warning: `share:proceed`,
    /// `export:cancel` and so on. Returns the choice as recorded.
    public String dlpChoice(String username, String id, String choice) throws IOException {
        int colon = choice == null ? -1 : choice.indexOf(':');
        String action = colon < 0 ? "" : choice.substring(0, colon);
        String answer = colon < 0 ? "" : choice.substring(colon + 1);
        boolean proceed = "proceed".equals(answer);
        if (!proceed && !"cancel".equals(answer)) {
            throw new ResponseStatusException(400, "A choice is action:proceed or action:cancel");
        }
        oneOf("action", action, DLP_ACTIONS);
        // only someone who can read the document has a choice to record
        readable(username, id);
        policies.record(username, proceed ? DLP_PROCEEDED : DLP_CANCELLED, id, action);
        return choice;
    }

    /// DLP over the file that is about to leave, as a submission sends it: an
    /// exported DOCX, XLSX or PPTX is read through its XML parts.
    public void checkFile(String username, String id, byte[] file, String action) throws IOException {
        if ("off".equals(settings().dlp())) {
            return;
        }
        verdict(username, id, action, Dlp.scan(Dlp.fileText(file)));
    }

    /// Before any submission: the document's label and DLP over the document
    /// the file came from (when there is one), then DLP over the file itself.
    public void checkSubmit(String username, String id, byte[] file) throws IOException {
        if (id != null && !id.isEmpty()) {
            checkSubmit(username, id);
        }
        checkFile(username, id == null ? "" : id, file, "submit");
    }

    /// What `viewer` may see of the names on a document's share list. With the
    /// minimal-profile setting on, a student who does not own the document sees
    /// other students only as [#HIDDEN_STUDENT]; staff and owners see everyone.
    public List<ShareDto> visibleShares(String viewer, String id, List<ShareDto> shares) throws IOException {
        if (!settings().minimalProfile() || !isStudent(viewer)
                || Documents.OWNER.equals(documents.role(viewer, id))) {
            return shares;
        }
        List<ShareDto> out = new ArrayList<ShareDto>(shares.size());
        for (ShareDto s : shares) {
            String name = s.username();
            if (name != null && !name.equals(viewer) && !name.startsWith(Groups.PREFIX) && isStudent(name)) {
                name = HIDDEN_STUDENT;
            }
            out.add(new ShareDto(name, s.role()));
        }
        return out;
    }

    private void verdict(String username, String id, String action, String found) throws IOException {
        if (found == null) {
            return;
        }
        String mode = settings().dlp();
        if ("block".equals(mode)) {
            policies.record(username, DLP_BLOCKED, id, action + ": " + found);
            throw new ResponseStatusException(403, "This document holds " + found
                    + "; your organization does not allow it to leave");
        }
        policies.record(username, DLP_WARNED, id, action + ": " + found);
    }

    private OfficeDocument readable(String username, String id) throws IOException {
        try {
            return documents.requireProcessable(username, id);
        } catch (ResponseStatusException e) {
            if (e.getStatus() == 409) {
                return null;
            }
            throw e;
        }
    }

    private boolean outside(String username, String target) {
        if (target == null || target.startsWith(Groups.PREFIX)) {
            return false;
        }
        String domains = policies.policy().allowedDomains();
        if (domains != null && !domains.trim().isEmpty() && Policies.domainAllowed(target, domains)) {
            return false;
        }
        int at = username.lastIndexOf('@');
        return at < 0 || !Policies.domainAllowed(target, username.substring(at + 1));
    }

    private void refuse(String username, String id, String why) throws IOException {
        policies.record(username, REFUSED, id, why);
        throw new ResponseStatusException(403, why);
    }

    private static int rank(String level) {
        for (int i = 0; i < AI_LEVELS.length; i++) {
            if (AI_LEVELS[i].equals(level)) {
                return i;
            }
        }
        return 0;
    }

    private static void oneOf(String field, String value, String[] allowed) {
        for (String a : allowed) {
            if (a.equals(value)) {
                return;
            }
        }
        throw new ResponseStatusException(400, field + " must be one of " + String.join(", ", allowed));
    }

    private String text(String key, String def) {
        PolicySetting s = settings.findById(KEY + key);
        return s == null || s.getValue().isEmpty() ? def : s.getValue();
    }

    private boolean flag(String key, boolean def) {
        PolicySetting s = settings.findById(KEY + key);
        return s == null || s.getValue().isEmpty() ? def : "true".equals(s.getValue());
    }

    private void put(String key, String value) {
        PolicySetting s = settings.findById(KEY + key);
        String v = value == null ? "" : value;
        if (s == null) {
            s = new PolicySetting();
            s.setId(KEY + key);
            s.setValue(v);
            settings.insert(s);
        } else {
            s.setValue(v);
            settings.save(s);
        }
    }
}
