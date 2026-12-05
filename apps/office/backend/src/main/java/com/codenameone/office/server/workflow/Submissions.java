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
package com.codenameone.office.server.workflow;

import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codenameone.office.api.SubmissionDto;
import com.codenameone.office.server.Ids;
import com.codenameone.office.server.documents.OfficeDocument;
import com.codenameone.office.server.documents.OfficeDocumentRepository;
import com.codenameone.office.server.policy.Policies;
import com.codenameone.office.server.policy.Privacy;
import com.codenameone.office.server.scim.Groups;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/// The record of submissions and who may read it. Every submission to a target is recorded,
/// whatever the target does with it. A submitter always sees their own; a lead of a group sees
/// that group's only while the privacy switch `staffViewSubmissions` applies to them, and an
/// administrator sees any group's. A student is never a reader of anybody else's. Every
/// listing of a group is audited, and a Restricted document's file name is withheld.
@Component
public class Submissions {
    /// The audit action of a lead or administrator reading a group's submissions.
    public static final String VIEWED = "submissions-view";
    /// The audit action of a refused read.
    public static final String DENIED = "submissions-denied";

    private final SubmissionRepository records;
    private final Groups groups;
    private final Privacy privacy;
    private final Policies policies;
    private final OfficeDocumentRepository documents;

    public Submissions(SubmissionRepository records, Groups groups, Privacy privacy, Policies policies,
            OfficeDocumentRepository documents) {
        this.records = records;
        this.groups = groups;
        this.privacy = privacy;
        this.policies = policies;
        this.documents = documents;
    }

    /// Records a submission once per group the submitter is a member of, and answers the ids.
    public List<String> record(String submitter, String targetName, String documentId, String fileName,
            byte[] file, String status) throws IOException {
        String version = "";
        OfficeDocument d = documentId == null || documentId.isEmpty() ? null : documents.findById(documentId);
        if (d != null) {
            version = d.getSnapshotVersion() == null ? "" : d.getSnapshotVersion();
        }
        List<String> where = new ArrayList<String>();
        for (String g : groups.groupsOf(submitter)) {
            if (!groups.isLead(g, submitter)) {
                where.add(g);
            }
        }
        if (where.isEmpty()) {
            where.add("");
        }
        Instant now = Instant.now();
        String digest = sha256(file);
        List<String> ids = new ArrayList<String>();
        for (String g : where) {
            Submission s = new Submission();
            s.setId(Ids.next());
            s.setAt(now);
            s.setSubmitter(submitter);
            s.setTargetName(targetName == null ? "" : targetName);
            s.setGroupId(g);
            s.setDocumentId(documentId == null ? "" : documentId);
            s.setFileName(fileName == null ? "" : fileName);
            s.setSize(file == null ? 0 : file.length);
            s.setDigest(digest);
            s.setVersion(version);
            s.setStatus(status);
            records.insert(s);
            ids.add(s.getId());
        }
        return ids;
    }

    /// Sets how delivery went on the rows [#record] made.
    public void settle(List<String> ids, String status) {
        for (String id : ids) {
            Submission s = records.findById(id);
            if (s != null) {
                s.setStatus(status == null ? "" : status);
                records.save(s);
            }
        }
    }

    /// The caller's own, then the groups the caller may read; each submission once.
    public List<SubmissionDto> visible(String caller) throws IOException {
        List<SubmissionDto> out = new ArrayList<SubmissionDto>();
        List<String> seen = new ArrayList<String>();
        for (Submission s : records.findBySubmitter(caller)) {
            add(out, seen, s);
        }
        if (!privacy.isStudent(caller) && privacy.forUser(caller).staffViewSubmissions()) {
            for (String g : groups.groupsOf(caller)) {
                if (groups.isLead(g, caller)) {
                    int before = out.size();
                    for (Submission s : records.findByGroupId(g)) {
                        add(out, seen, s);
                    }
                    policies.record(caller, VIEWED, g, String.valueOf(out.size() - before));
                }
            }
        }
        return out;
    }

    /// One group's, for an administrator or (while the switch allows) its lead; others get 403.
    public List<SubmissionDto> ofGroup(String caller, boolean admin, String groupId) throws IOException {
        boolean lead = groupId != null && groups.isLead(groupId, caller) && !privacy.isStudent(caller);
        if (!admin && !(lead && privacy.forUser(caller).staffViewSubmissions())) {
            policies.record(caller, DENIED, groupId == null ? "" : groupId, lead ? "switch off" : "not a lead");
            throw new ResponseStatusException(403, lead
                    ? "Your organization does not let staff view submissions"
                    : "Only a lead of the group or an administrator can view its submissions");
        }
        List<SubmissionDto> out = new ArrayList<SubmissionDto>();
        List<String> seen = new ArrayList<String>();
        for (Submission s : records.findByGroupId(groupId)) {
            add(out, seen, s);
        }
        policies.record(caller, VIEWED, groupId, String.valueOf(out.size()));
        return out;
    }

    private void add(List<SubmissionDto> out, List<String> seen, Submission s) throws IOException {
        // a submission recorded for two groups is one hand-in: listed once where both show
        String key = s.getSubmitter() + "|" + s.getAt() + "|" + s.getDigest() + "|" + s.getGroupId();
        if (seen.contains(key)) {
            return;
        }
        seen.add(key);
        String label = s.getDocumentId().isEmpty() ? "" : privacy.labelForRecords(s.getDocumentId());
        String name = Privacy.RESTRICTED.equals(label) ? "" : s.getFileName();
        String groupName = s.getGroupId().isEmpty() ? "" : groups.nameOf(s.getGroupId());
        out.add(new SubmissionDto(s.getId(), s.getAt().toString(), s.getSubmitter(), s.getTargetName(),
                s.getGroupId(), groupName == null ? "" : groupName, s.getDocumentId(), name, s.getSize(),
                s.getDigest(), s.getVersion(), s.getStatus(), label == null ? "" : label));
    }

    static String sha256(byte[] file) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(file == null ? new byte[0] : file);
            StringBuilder b = new StringBuilder();
            for (byte x : h) {
                b.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
            }
            return b.toString();
        } catch (NoSuchAlgorithmException e) {
            return "";
        }
    }
}
