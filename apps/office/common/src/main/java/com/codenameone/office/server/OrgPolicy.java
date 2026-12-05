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

import com.codenameone.office.api.PolicyDto;
import com.codenameone.office.api.PrivacyDto;

import java.util.HashSet;
import java.util.Set;

/// The organization policy of the server the app is signed in to, as the
/// commands enforce it. With no server, or before the policy arrives, nothing
/// is restricted: an app that is not managed behaves exactly as it always did.
///
/// Each check answers null when the action may go ahead, else the message to
/// show. The server enforces sharing and legal hold itself; the checks here
/// are for what only the client can see (running a macro, which AI is used).
public final class OrgPolicy {
    private static PolicyDto current;
    private static PrivacyDto privacy;
    private static Set<String> classRoster = new HashSet<String>();
    private static final java.util.Map<String, String> LABELS = new java.util.HashMap<String, String>();

    private OrgPolicy() {
    }

    /// The policy in force, or null when the app is not managed.
    public static PolicyDto get() {
        return current;
    }

    /// Replaces the policy (null when signing out).
    public static void set(PolicyDto policy) {
        current = policy;
        // the organization's look goes with its policy: applied when it arrives,
        // reverted when signing out sets null
        com.codenameone.office.ui.Branding.apply(policy);
    }

    /// The privacy policy the server applies to this account, or null when the
    /// app is not managed (or the server predates privacy policies).
    public static PrivacyDto privacy() {
        return privacy;
    }

    /// Replaces the privacy policy (null when signing out).
    public static void setPrivacy(PrivacyDto p) {
        privacy = p;
    }

    /// The user ids of the student's classmates, which the Classroom preset
    /// limits nearby sharing and co-editing to. A device in range is matched by
    /// the id it advertises (`NearbyIdentity`), not by its display name.
    public static void setClassRoster(Set<String> devices) {
        classRoster = devices == null ? new HashSet<String>() : new HashSet<String>(devices);
    }

    /// The sensitivity label of document `id` as last read from or set on the
    /// server; `Internal` (the server's default) when it is not known. The
    /// export, print, public-link and AI checks are asked with this.
    public static String labelOf(String id) {
        String l = id == null ? null : LABELS.get(id);
        return l == null ? "Internal" : l;
    }

    /// Records the label of document `id` (null forgets it).
    public static void setLabel(String id, String label) {
        if (id == null) {
            return;
        }
        if (label == null) {
            LABELS.remove(id);
        } else {
            LABELS.put(id, label);
        }
    }

    /// The AI level this account may use: `off`, `local`, `server` or `cloud`.
    public static String aiLevel() {
        if (privacy == null) {
            return "cloud";
        }
        String level = privacy.student() ? privacy.studentAi() : privacy.staffAi();
        return level == null ? "cloud" : level;
    }

    /// Whether the AI panel is shown at all.
    public static boolean aiPanelVisible() {
        return !"off".equals(aiLevel());
    }

    /// Null when a document labelled `label` may be exported (downloaded in
    /// another format), else the message to show.
    public static String exportRefusal(String label) {
        if ("Restricted".equals(label)) {
            return "A Restricted document cannot leave Office.";
        }
        if (privacy != null && privacy.student() && !privacy.studentExport()) {
            return "Your school does not allow students to export documents.";
        }
        return null;
    }

    /// Null when a document labelled `label` may be printed, else the message.
    public static String printRefusal(String label) {
        if ("Restricted".equals(label)) {
            return "A Restricted document cannot be printed.";
        }
        if (privacy != null && privacy.student() && !privacy.studentPrint()) {
            return "Your school does not allow students to print.";
        }
        return null;
    }

    /// Whether the share dialog offers "anyone with the link" for a document
    /// labelled `label`.
    public static boolean publicLinkOffered(String label) {
        if ("Restricted".equals(label) || "Confidential".equals(label)) {
            return false;
        }
        if (current != null && !current.publicLinks()) {
            return false;
        }
        return privacy == null || !privacy.student() || privacy.studentPublicLinks();
    }

    /// Whether the nearby device `name` may be offered: with the class-only
    /// setting, a student sees only devices on the class roster.
    public static boolean nearbyAllowed(String name) {
        if (privacy == null || !privacy.student() || !privacy.classOnlyNearby()) {
            return true;
        }
        // matched on the stable user id the device advertises, never on the
        // display name: a renamed classmate still matches, and a stranger who
        // types a classmate's name does not
        String id = com.codenameone.office.nearby.NearbyIdentity.userId(name);
        return id != null && classRoster.contains(id);
    }

    /// Whether the named macro may run, verifying its detached `signature`
    /// against the organization's `macroSigningKeys` when the policy runs
    /// signed macros only. Null when it may run, else the message to show.
    public static String macroRefusal(String name, String source, String signature) {
        String m = current == null ? null : current.macros();
        if (!"signed".equals(m)) {
            return macroRefusal(false);
        }
        if (signature == null || signature.trim().length() == 0) {
            return "Your organization only allows signed macros, and " + name + " is not signed.";
        }
        if (!com.codenameone.office.script.MacroSigning.verify(name, source, signature,
                current.macroSigningKeys())) {
            return "The signature on " + name + " is not valid: the macro was changed after it was "
                    + "signed, or it was not signed by your organization. It was not run.";
        }
        return null;
    }

    /// Whether a macro may run; `signed` is whether its source carries a
    /// signature the app verified.
    public static String macroRefusal(boolean signed) {
        String m = current == null ? null : current.macros();
        if ("disabled".equals(m)) {
            return "Your organization has turned macros off.";
        }
        if ("signed".equals(m) && !signed) {
            return "Your organization only allows signed macros, and this one is not signed.";
        }
        return null;
    }

    /// Whether the AI assistant may use a model of `kind` (`system`,
    /// `downloaded`, `endpoint`) at `endpointUrl`.
    /// `any`, what a server answers when its administrator set no AI policy, matches
    /// none of the cases below and so is exactly as unrestricted as no policy.
    public static String aiRefusal(String kind, String endpointUrl) {
        String level = aiLevel();
        if ("off".equals(level)) {
            return "Your organization has turned the AI assistant off for your account.";
        }
        if ("local".equals(level) && "endpoint".equals(kind)) {
            return "Your organization only allows AI that runs on this device.";
        }
        String a = current == null ? null : current.ai();
        if ("none".equals(a)) {
            return "Your organization has turned the AI assistant off.";
        }
        if ("local".equals(a) && "endpoint".equals(kind)) {
            return "Your organization only allows AI that runs on this device.";
        }
        if ("org".equals(a)) {
            String allowed = current.aiEndpoint();
            if (!"endpoint".equals(kind) || endpointUrl == null || allowed == null
                    || !endpointUrl.startsWith(allowed)) {
                return "Your organization only allows its own AI service, " + allowed + ".";
            }
        }
        return null;
    }

    /// Whether new documents should be end-to-end encrypted by default.
    public static boolean endToEndByDefault() {
        return current != null && current.endToEndDefault();
    }

    /// The organization's name for the shell header, or null.
    public static String orgName() {
        String n = current == null ? null : current.orgName();
        return n == null || n.length() == 0 ? null : n;
    }

    /// The primary brand color as `0xRRGGBB`, or -1 when none is set.
    public static int primaryColor() {
        return color(current == null ? null : current.primaryColor());
    }

    /// The accent brand color as `0xRRGGBB`, or -1 when none is set.
    public static int accentColor() {
        return color(current == null ? null : current.accentColor());
    }

    /// Parses `#rrggbb` to `0xRRGGBB`; -1 when it is not one.
    public static int color(String hex) {
        if (hex == null || hex.length() != 7 || hex.charAt(0) != '#') {
            return -1;
        }
        int v = 0;
        for (int i = 1; i < 7; i++) {
            char c = hex.charAt(i);
            int d;
            if (c >= '0' && c <= '9') {
                d = c - '0';
            } else if (c >= 'a' && c <= 'f') {
                d = c - 'a' + 10;
            } else if (c >= 'A' && c <= 'F') {
                d = c - 'A' + 10;
            } else {
                return -1;
            }
            v = v * 16 + d;
        }
        return v;
    }
}
