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

import com.codenameone.office.api.AuditDto;
import com.codenameone.office.api.PrivacyDto;

import java.util.List;

/// The view model behind the privacy section of Server settings, the label
/// badge and the DLP prompt: everything those screens decide, kept free of
/// components so it is tested without a display.
public final class PrivacyModel {
    private PrivacyModel() {
    }

    /// `p` with one toggle changed. Changing any setting makes the policy
    /// `custom`, since it no longer matches the preset it started from.
    public static PrivacyDto toggle(PrivacyDto p, String setting, boolean on) {
        boolean links = p.studentPublicLinks();
        boolean export = p.studentExport();
        boolean print = p.studentPrint();
        boolean mark = p.watermark();
        boolean minimal = p.minimalProfile();
        boolean nearby = p.classOnlyNearby();
        boolean submissions = p.staffViewSubmissions();
        if ("studentPublicLinks".equals(setting)) {
            links = on;
        } else if ("studentExport".equals(setting)) {
            export = on;
        } else if ("studentPrint".equals(setting)) {
            print = on;
        } else if ("watermark".equals(setting)) {
            mark = on;
        } else if ("minimalProfile".equals(setting)) {
            minimal = on;
        } else if ("classOnlyNearby".equals(setting)) {
            nearby = on;
        } else if ("staffViewSubmissions".equals(setting)) {
            submissions = on;
        } else {
            return p;
        }
        return new PrivacyDto("custom", p.studentGroup(), links, p.studentAi(), p.staffAi(), export, print,
                mark, p.dlp(), minimal, nearby, submissions, p.student());
    }

    /// The watermark an export, download or print of a document carries: with the
    /// organization's watermark switch on, a Confidential document is stamped with its
    /// label, who exported it and when -- the same text the server's export check returns.
    /// Every other case answers "".
    ///
    /// #### Parameters
    ///
    /// - `p`: the organization's privacy settings, or null when unknown
    /// - `label`: the document's label
    /// - `user`: who is exporting
    /// - `when`: the time to print
    ///
    /// #### Returns
    ///
    /// the stamp, or ""
    public static String exportWatermark(PrivacyDto p, String label, String user, String when) {
        if (p == null || !p.watermark() || !"Confidential".equals(label)) {
            return "";
        }
        return label + " - " + (user == null ? "" : user) + " - " + when;
    }

    /// The text and colour role of a document's label badge; Internal when unset.
    public static String badge(String label) {
        if (label == null || label.length() == 0) {
            return "Internal";
        }
        return label;
    }

    /// Whether the badge is drawn in the warning colour.
    public static boolean badgeWarns(String label) {
        return "Confidential".equals(label) || "Restricted".equals(label);
    }

    /// What the DLP prompt says for a server answer: `blocked` is a 403 whose
    /// message names what was found; otherwise, in warn mode, the question
    /// whether to go ahead. Null when there is nothing to say.
    public static String dlpMessage(String mode, String found, boolean blocked) {
        if (blocked) {
            return found == null || found.length() == 0
                    ? "Your organization does not allow this document to leave."
                    : found;
        }
        if ("warn".equals(mode) && found != null && found.length() > 0) {
            return "This document holds " + found + ". Send it anyway?";
        }
        return null;
    }

    /// The audit rows as CSV, with a header row; every field is quoted.
    public static String auditCsv(List<AuditDto> rows) {
        StringBuilder out = new StringBuilder("time,user,action,subject,detail\n");
        for (AuditDto r : rows) {
            field(out, r.at()).append(',');
            field(out, r.actor()).append(',');
            field(out, r.action()).append(',');
            field(out, r.subject()).append(',');
            field(out, r.detail()).append('\n');
        }
        return out.toString();
    }

    private static StringBuilder field(StringBuilder out, String v) {
        out.append('"');
        if (v != null) {
            for (int i = 0; i < v.length(); i++) {
                char c = v.charAt(i);
                if (c == '"') {
                    out.append('"');
                }
                out.append(c);
            }
        }
        return out.append('"');
    }
}
