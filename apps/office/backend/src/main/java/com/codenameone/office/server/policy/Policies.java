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

import com.codenameone.office.api.AuditQueryDto;
import com.codenameone.office.server.settings.ServerSetting;
import com.codenameone.office.server.settings.ServerSettingRepository;
import com.codenameone.office.server.settings.ServerSettings;

import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codename1.backend.annotations.Value;
import com.codenameone.office.api.AuditDto;
import com.codenameone.office.api.PolicyDto;
import com.codenameone.office.server.Ids;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Reads, validates and stores the organization policy, enforces the parts of
/// it the server itself can (sharing, legal hold), and keeps the audit log.
/// The clients enforce the rest (macros, AI, branding) from what
/// [#policy()] answers.
@Component
public class Policies {
    public static final String SHARING_INTERNAL = "internal";
    public static final String SHARING_DOMAINS = "domains";
    public static final String SHARING_OPEN = "open";

    /// Audit actions.
    public static final String POLICY_CHANGED = "policy";
    public static final String SHARED = "share";
    public static final String UNSHARED = "unshare";
    public static final String DELETED = "delete";
    public static final String TRASHED = "trash";
    public static final String RESTORED = "restore";
    public static final String PURGED = "purge";
    public static final String INVITED = "invite";

    private static final String[] SHARINGS = {SHARING_INTERNAL, SHARING_DOMAINS, SHARING_OPEN};
    private static final String[] MACROS = {"disabled", "signed", "allowed"};
    /// The AI setting of a server whose administrator chose none: every model is
    /// allowed, which the client treats exactly as an unmanaged install.
    public static final String AI_ANY = "any";
    private static final String[] AIS = {AI_ANY, "none", "local", "org"};
    private static final int MAX_LOGO = 256 * 1024;

    private final PolicySettingRepository settings;
    private final AuditEntryRepository audit;
    private final String storageResidency;
    private final ServerSettingRepository server;

    public Policies(PolicySettingRepository settings, AuditEntryRepository audit, ServerSettingRepository server,
            @Value("${office.storage.residency:}") String storageResidency) {
        this.storageResidency = storageResidency == null ? "" : storageResidency;
        this.settings = settings;
        this.audit = audit;
        this.server = server;
    }

    /// The policy in force; a server nobody configured is open, allows macros
    /// and AI, and is unbranded.
    public PolicyDto policy() {
        Map<String, String> v = new HashMap<>();
        for (PolicySetting s : settings.findAll()) {
            v.put(s.getId(), s.getValue());
        }
        // the server name an administrator stored names the organization until it is given its own
        ServerSetting name = server.findById(ServerSettings.NAME);
        return new PolicyDto(text(v, "orgName", name == null ? "" : name.getValue()), text(v, "logoUrl", ""), text(v, "logoData", ""),
                text(v, "primaryColor", ""), text(v, "accentColor", ""), text(v, "fontFamily", ""),
                text(v, "sharing", SHARING_OPEN), text(v, "allowedDomains", ""),
                flag(v, "publicLinks", true), text(v, "macros", "allowed"), text(v, "ai", AI_ANY),
                text(v, "aiEndpoint", ""), flag(v, "endToEndDefault", false),
                number(v, "retentionDays", 0), flag(v, "legalHold", false),
                text(v, "residency", storageResidency), text(v, "macroSigningKeys", ""));
    }

    /// Replaces the policy; 400 naming the first field that is not valid.
    @Transactional(rollbackFor = IOException.class)
    public PolicyDto update(String admin, PolicyDto p) throws IOException {
        if (p == null) {
            throw new ResponseStatusException(400, "Send the policy to store");
        }
        oneOf("sharing", p.sharing(), SHARINGS);
        oneOf("macros", p.macros(), MACROS);
        oneOf("ai", p.ai(), AIS);
        color("primaryColor", p.primaryColor());
        color("accentColor", p.accentColor());
        if ("org".equals(p.ai()) && (p.aiEndpoint() == null || !p.aiEndpoint().startsWith("https://"))) {
            throw new ResponseStatusException(400, "An organization AI endpoint must be an https:// URL");
        }
        if (p.retentionDays() < 0) {
            throw new ResponseStatusException(400, "retentionDays cannot be negative");
        }
        if (p.logoData() != null && p.logoData().length() > MAX_LOGO) {
            throw new ResponseStatusException(400, "The logo is larger than 256 KB");
        }
        put("orgName", p.orgName());
        put("logoUrl", p.logoUrl());
        put("logoData", p.logoData());
        put("primaryColor", p.primaryColor());
        put("accentColor", p.accentColor());
        put("fontFamily", p.fontFamily());
        put("sharing", p.sharing());
        put("allowedDomains", p.allowedDomains());
        put("publicLinks", String.valueOf(p.publicLinks()));
        put("macros", p.macros());
        put("ai", p.ai());
        put("aiEndpoint", p.aiEndpoint());
        put("endToEndDefault", String.valueOf(p.endToEndDefault()));
        put("retentionDays", String.valueOf(p.retentionDays()));
        put("legalHold", String.valueOf(p.legalHold()));
        put("residency", p.residency());
        if (p.macroSigningKeys() != null && p.macroSigningKeys().length() > MAX_LOGO) {
            throw new ResponseStatusException(400, "macroSigningKeys is too long");
        }
        put("macroSigningKeys", p.macroSigningKeys());
        record(admin, POLICY_CHANGED, "org", "sharing=" + p.sharing() + " macros=" + p.macros()
                + " ai=" + p.ai() + " legalHold=" + p.legalHold());
        return policy();
    }

    /// 403 unless the policy lets a document be shared with `target`, an
    /// account on this server. `internal` and `open` both allow any account
    /// here: no share ever reaches outside the server.
    public void checkShare(String target) {
        PolicyDto p = policy();
        if (SHARING_DOMAINS.equals(p.sharing()) && !domainAllowed(target, p.allowedDomains())) {
            throw new ResponseStatusException(403,
                    "Your organization only allows sharing with " + p.allowedDomains());
        }
    }

    /// 403 while the organization is under legal hold.
    public void checkDelete() {
        if (policy().legalHold()) {
            throw new ResponseStatusException(403,
                    "Documents cannot be deleted while your organization is under legal hold");
        }
    }

    /// Whether the domain of `email` is one of the comma separated `domains`,
    /// compared without regard to ASCII case.
    public static boolean domainAllowed(String email, String domains) {
        int at = email == null ? -1 : email.lastIndexOf('@');
        if (at < 0 || domains == null) {
            return false;
        }
        String domain = email.substring(at + 1);
        int from = 0;
        while (from <= domains.length()) {
            int comma = domains.indexOf(',', from);
            int end = comma < 0 ? domains.length() : comma;
            String one = domains.substring(from, end).trim();
            if (one.length() > 0 && one.equalsIgnoreCase(domain)) {
                return true;
            }
            from = end + 1;
        }
        return false;
    }

    /// Appends a line to the audit log.
    public void record(String actor, String action, String subject, String detail) throws IOException {
        AuditEntry e = new AuditEntry();
        e.setId(Ids.next());
        e.setAt(Instant.now());
        e.setActor(actor == null ? "" : actor);
        e.setAction(action);
        e.setSubject(subject == null ? "" : subject);
        e.setDetail(detail == null ? "" : detail);
        audit.insert(e);
    }

    /// The audit log, newest first.
    public List<AuditDto> audit() {
        List<AuditEntry> all = new ArrayList<>(audit.findAll());
        all.sort((a, b) -> b.getAt().compareTo(a.getAt()));
        List<AuditDto> out = new ArrayList<>(all.size());
        for (AuditEntry e : all) {
            out.add(new AuditDto(e.getAt().toString(), e.getActor(), e.getAction(),
                    e.getSubject(), e.getDetail()));
        }
        return out;
    }

    /// The audit log filtered by actor, action and a range of time; every
    /// field of `q` that is empty matches everything.
    public List<AuditDto> audit(AuditQueryDto q) {
        List<AuditDto> out = new ArrayList<>();
        for (AuditDto e : audit()) {
            if (q != null && (!empty(q.user()) && !q.user().equalsIgnoreCase(e.actor())
                    || !empty(q.action()) && !q.action().equals(e.action())
                    || !empty(q.from()) && e.at().compareTo(q.from()) < 0
                    || !empty(q.to()) && e.at().compareTo(q.to()) > 0 && !e.at().startsWith(q.to()))) {
                continue;
            }
            out.add(e);
        }
        return out;
    }

    private static boolean empty(String s) {
        return s == null || s.isEmpty();
    }

    private void put(String key, String value) {
        PolicySetting s = settings.findById(key);
        String v = value == null ? "" : value;
        if (s == null) {
            s = new PolicySetting();
            s.setId(key);
            s.setValue(v);
            settings.insert(s);
        } else {
            s.setValue(v);
            settings.save(s);
        }
    }

    private static void oneOf(String field, String value, String[] allowed) {
        for (String a : allowed) {
            if (a.equals(value)) {
                return;
            }
        }
        throw new ResponseStatusException(400, field + " must be one of " + String.join(", ", allowed));
    }

    private static void color(String field, String value) {
        if (value == null || value.length() == 0) {
            return;
        }
        boolean ok = value.length() == 7 && value.charAt(0) == '#';
        for (int i = 1; ok && i < 7; i++) {
            char c = value.charAt(i);
            ok = c >= '0' && c <= '9' || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F';
        }
        if (!ok) {
            throw new ResponseStatusException(400, field + " must be a #rrggbb color");
        }
    }

    private static String text(Map<String, String> v, String key, String def) {
        String s = v.get(key);
        return s == null || s.length() == 0 ? def : s;
    }

    private static boolean flag(Map<String, String> v, String key, boolean def) {
        String s = v.get(key);
        return s == null || s.length() == 0 ? def : "true".equals(s);
    }

    private static int number(Map<String, String> v, String key, int def) {
        String s = v.get(key);
        if (s == null || s.length() == 0) {
            return def;
        }
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9' || n > 100_000_000) {
                return def;
            }
            n = n * 10 + (c - '0');
        }
        return n;
    }
}
