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
import com.codenameone.office.api.AuditDto;
import com.codenameone.office.api.AuditQueryDto;
import com.codenameone.office.api.LabelDto;
import com.codenameone.office.api.PrivacyApi;
import com.codenameone.office.api.PrivacyDto;

import java.util.Collections;
import java.util.List;

/// The privacy flows the screens run, kept apart from the components so a test
/// drives them with a fake [PrivacyApi] and fake [Prompts]: the sensitivity
/// label of an open document, the DLP warning before a share, export or
/// submission, and the administrator's audit search.
public final class PrivacyController {
    /// The labels a document can carry, least sensitive first.
    static final String[] LABELS = {"Public", "Internal", "Confidential", "Restricted"};
    /// The presets the privacy section offers.
    static final String[] PRESETS = {"school", "business", "custom"};
    /// The settings the privacy section shows as toggles, in [PrivacyModel#toggle] names.
    static final String[] TOGGLES = {"studentPublicLinks", "studentExport", "studentPrint", "watermark",
        "minimalProfile", "classOnlyNearby", "staffViewSubmissions"};

    /// The questions a flow asks the user. The screens answer with dialogs.
    public interface Prompts {
        /// Asks whether to go ahead despite `message`; answers through `answer`.
        void confirm(String message, Answer answer);

        /// Tells the user `message`, which ends the flow.
        void block(String message);
    }

    /// The answer to [Prompts#confirm].
    public interface Answer {
        /// Called once with the user's choice.
        void chosen(boolean proceed);
    }

    /// Receives a result of a server call.
    public interface Result<T> {
        /// Called once with the result, or null when the server refused.
        void done(T value);
    }

    private final PrivacyApi api;
    private final Prompts prompts;

    /// A controller over `api` that asks through `prompts`.
    public PrivacyController(PrivacyApi api, Prompts prompts) {
        this.api = api;
        this.prompts = prompts;
    }

    private static boolean ok(Response<?> r) {
        return r != null && r.getResponseCode() / 100 == 2;
    }

    /// Whether this user may change a document's label: its owner or an administrator.
    public static boolean canSetLabel(boolean owner, boolean admin) {
        return owner || admin;
    }

    /// Fetches the label of document `id` into [OrgPolicy#labelOf] and hands it on.
    public void loadLabel(final String id, final Result<String> done) {
        api.label(id, r -> {
            String v = ok(r) && r.getResponseData() != null ? r.getResponseData().value() : null;
            if (v != null) {
                OrgPolicy.setLabel(id, v);
            }
            done.done(v);
        });
    }

    /// Sets the label of document `id` on the server and, once it agrees, in
    /// [OrgPolicy#labelOf]. A refusal (not the owner, an unknown label) hands on null.
    public void setLabel(final String id, String label, final Result<String> done) {
        api.setLabel(id, new LabelDto(label), r -> {
            String v = ok(r) && r.getResponseData() != null ? r.getResponseData().value() : null;
            if (v != null) {
                OrgPolicy.setLabel(id, v);
            } else {
                prompts.block(message(r, "The label could not be changed."));
            }
            done.done(v);
        });
    }

    /// Runs `proceed` once DLP allows `action` (`share`, `export`, `submit`) on
    /// document `id`. With DLP off it runs at once. A finding under `warn` asks
    /// the user, and the answer is recorded on the server before anything else
    /// happens; under `block` the server's refusal is shown and nothing runs.
    public void guard(final String id, final String action, final Runnable proceed) {
        PrivacyDto p = OrgPolicy.privacy();
        if (p == null || p.dlp() == null || "off".equals(p.dlp()) || id == null) {
            proceed.run();
            return;
        }
        api.dlpCheck(id, new LabelDto(action), r -> {
            if (r != null && r.getResponseCode() == 403) {
                prompts.block(PrivacyModel.dlpMessage(p.dlp(), message(r, null), true));
                return;
            }
            String found = ok(r) && r.getResponseData() != null ? r.getResponseData().value() : null;
            String question = PrivacyModel.dlpMessage(p.dlp(), found, false);
            if (question == null) {
                proceed.run();
                return;
            }
            prompts.confirm(question, go -> api.dlpChoice(id, new LabelDto(action + (go ? ":proceed" : ":cancel")),
                    rr -> {
                        if (go) {
                            proceed.run();
                        }
                    }));
        });
    }

    /// The audit rows matching the filters (any may be empty), or an empty list
    /// when the server refuses.
    public void searchAudit(String user, String action, String from, String to, final Result<List<AuditDto>> done) {
        api.searchAudit(new AuditQueryDto(user, action, from, to), r -> {
            List<AuditDto> rows = ok(r) ? r.getResponseData() : null;
            if (rows == null) {
                if (r != null && r.getResponseCode() == 403) {
                    prompts.block("Only an administrator can read the audit log.");
                }
                rows = Collections.emptyList();
            }
            done.done(rows);
        });
    }

    /// Whether toggle `name` (one of [#TOGGLES]) is on in `p`.
    public static boolean isOn(PrivacyDto p, String name) {
        switch (name) {
            case "studentPublicLinks":
                return p.studentPublicLinks();
            case "studentExport":
                return p.studentExport();
            case "studentPrint":
                return p.studentPrint();
            case "watermark":
                return p.watermark();
            case "minimalProfile":
                return p.minimalProfile();
            case "classOnlyNearby":
                return p.classOnlyNearby();
            case "staffViewSubmissions":
                return p.staffViewSubmissions();
            default:
                return false;
        }
    }

    /// `p` with DLP mode `mode`; anything but `warn` or `block` is `off`.
    /// Changing the mode makes the policy `custom`, as a toggle does.
    public static PrivacyDto withDlp(PrivacyDto p, String mode) {
        String m = mode == null ? "" : mode.trim();
        if (!"warn".equals(m) && !"block".equals(m)) {
            m = "off";
        }
        if (m.equals(p.dlp())) {
            return p;
        }
        return new PrivacyDto("custom", p.studentGroup(), p.studentPublicLinks(), p.studentAi(), p.staffAi(),
                p.studentExport(), p.studentPrint(), p.watermark(), m, p.minimalProfile(), p.classOnlyNearby(),
                p.staffViewSubmissions(), p.student());
    }

    private static String message(Response<?> r, String fallback) {
        String m = r == null ? null : r.getResponseErrorMessage();
        return m == null || m.length() == 0 ? fallback : m;
    }
}
