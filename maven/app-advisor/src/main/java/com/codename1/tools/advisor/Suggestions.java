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
package com.codename1.tools.advisor;

import com.codename1.build.shared.BuildHints;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// Works out the suggested fix of each finding that has a place.
final class Suggestions {
    private static final Pattern ADDRESS = Pattern.compile("(http|ws)://([^/\"\\s:]+)(:\\d+)?");
    private static final Pattern LOCAL = Pattern.compile("(?i)localhost|[\\d.]+|.*\\.local|\\[.*");
    private static final Pattern STORED = Pattern.compile("(?:[\\w.]+\\.)?Preferences\\.set\\((.+)\\);\\s*");
    private static final Pattern NAMES = Pattern.compile("\\[([A-Za-z, ]+)\\]");
    private static final String DISPLAY = "com.codename1.ui.CN";
    private static final String BUTTON = "com.codename1.ui.Button";
    private static final String DIALOG = "com.codename1.ui.Dialog";

    /// Code for what an application lacks: the rule, a title, the imports and the lines. `settings`
    /// is a container of the application, which has to be there for the code to compile.
    private static final String[][] CODE = {
        {"IAP-NO-RESTORE", "A button that restores purchases", BUTTON + " com.codename1.payment.Purchase",
            "Button restore = new Button(\"Restore purchases\");",
            "restore.addActionListener(e -> Purchase.getInAppPurchase().restore());",
            "settings.add(restore);"},
        {"SUB-NO-MANAGE", "A button that opens the subscription", BUTTON + " com.codename1.payment.Purchase",
            "if (Purchase.getInAppPurchase().isManageSubscriptionsSupported()) {",
            "    Button manage = new Button(\"Manage subscription\");",
            "    manage.addActionListener(e -> Purchase.getInAppPurchase().manageSubscriptions(null));",
            "    settings.add(manage);", "}"},
        {"SUB-NO-DISCLOSURE", "The renewal, beside the price", "com.codename1.components.SpanLabel",
            "settings.add(new SpanLabel(\"The subscription renews automatically until you cancel it. \"",
            "        + \"You can cancel at any time in the store's settings.\"));"},
        {"NO-PRIVACY-LINK", "A button that opens the privacy policy", BUTTON + ' ' + DISPLAY,
            "Button privacy = new Button(\"Privacy policy\");",
            "privacy.addActionListener(e -> CN.execute(\"https://www.example.com/privacy\"));",
            "settings.add(privacy);"},
        {"NO-ACCOUNT-DELETION", "A button that deletes the account", BUTTON + ' ' + DIALOG,
            "Button delete = new Button(\"Delete account\");",
            "delete.addActionListener(e -> {",
            "    if (Dialog.show(\"Delete account\", \"This deletes your account and everything in it.\", \"Delete\", \"Cancel\")) {",
            "        deleteAccount(); // Has to delete it on the server too.",
            "    }", "});", "settings.add(delete);"},
        {"AI-NO-CONSENT", "A question before the first request", DIALOG + " com.codename1.io.Preferences",
            "if (!Preferences.get(\"aiConsent\", false)) {",
            "    if (!Dialog.show(\"Use the AI assistant?\", \"Your question goes to an AI service. Do you agree?\", \"I agree\", \"No\")) {",
            "        return;", "    }", "    Preferences.set(\"aiConsent\", true);", "}"},
        {"AI-NO-REPORT", "A button that reports an answer", BUTTON,
            "Button report = new Button(\"Report this answer\");",
            "report.addActionListener(e -> reportAnswer());", "settings.add(report);"},
        {"UGC-MODERATION", "Buttons that report and block", BUTTON,
            "Button report = new Button(\"Report content\");",
            "report.addActionListener(e -> reportContent());",
            "Button block = new Button(\"Block user\");",
            "block.addActionListener(e -> blockUser());",
            "settings.addAll(report, block);"},
        {"DEEPLINK-VALIDATE", "A question before the link acts", DIALOG,
            "if (!Dialog.show(\"Open this link?\", \"It came from outside the application.\", \"Continue\", \"Cancel\")) {",
            "    return;", "}"},
    };

    private final Hints hints;
    private final String settings;

    /// @param settings the path of the settings file, as the report has it
    Suggestions(Hints hints, String settings) {
        this.hints = hints;
        this.settings = settings;
    }

    /// The suggestion for a finding, or null when only the developer can know what to write.
    ///
    /// @param text what is in the file of the finding's place; empty for one to make
    Suggestion of(Check c, String text) {
        Place p = c.change();
        String id = c.rule().id();
        if (p == null) {
            return null;
        }
        if (c.fix() != null) {
            return hint(c.fix(), p, text);
        }
        // A note on a local address is about one a sign-in returns to, which is right as it is.
        if (("CLEARTEXT".equals(id) || "LOCAL-BACKEND".equals(id) && c.outcome() != Outcome.NOTE) && p.line() > 0) {
            return address(p, text);
        }
        if ("INSECURE-TOKEN".equals(id) && p.isThere()) {
            Matcher m = STORED.matcher(p.text());
            return m.matches() ? Suggestion.line("Keep it in SecureStorage, and read it from there too", false, p.line(),
                    p.text(), "com.codename1.security.SecureStorage.getInstance().set(" + m.group(1) + ");") : null;
        }
        if ("LOGS-PII".equals(id) && p.isThere() && p.text().matches("([\\w.]+\\.)?Log\\.p\\([^;]*\\);")) {
            // What is left of an if would take the next statement for its own.
            return Suggestion.line("Take the line out", true, p.line(), p.text(), isBody(text, p.line()) ? "{ }" : null);
        }
        if ("AGE-RATING-DECLARATIONS".equals(id)) {
            Matcher m = NAMES.matcher(c.message());
            if (m.find()) {
                String[] keys = m.group(1).split(", *");
                String[] values = new String[keys.length];
                Arrays.fill(values, "false");
                return Suggestion.settings("Answer for your application: true or false", false, text, keys, values);
            }
        }
        if ("EXPORT-COMPLIANCE".equals(id)) {
            return Suggestion.settings("Your answer: true or false", false, text,
                    new String[] {BuildHints.ARG_PREFIX + "ios.appUsesNonExemptEncryption"}, new String[] {""});
        }
        if (p.path().matches(".*\\.(java|kt)")) {
            return p.path().endsWith(".java") ? code().get(id) : null;
        }
        return null;
    }

    /// The code for what an application lacks, by rule.
    static Map<String, Suggestion> code() {
        Map<String, Suggestion> out = new LinkedHashMap<String, Suggestion>();
        for (String[] s : CODE) {
            out.put(s[0], Suggestion.code(s[1], Arrays.asList(s[2].split(" ")), Arrays.asList(s).subList(3, s.length)));
        }
        return out;
    }

    /// The same edit [AdvisorSession#apply] makes. One set by an annotation, a library or the command
    /// line is not in the file, so it has none.
    private Suggestion hint(Fix fix, Place p, String text) {
        if (!p.path().equals(settings) || !p.path().endsWith(".properties")) {
            return null;
        }
        Hints.Origin o = hints.originOf(fix.hint());
        if (o != null && ("annotation".equals(o.kind()) || Hints.OVERRIDE.equals(o.kind())
                || fix.value() == null && "library".equals(o.kind()))) {
            return null;
        }
        SettingsFile file = SettingsFile.parse(text);
        String arg = BuildHints.ARG_PREFIX + fix.hint();
        String beside = "codename1." + fix.hint();
        String key = Hints.isEntryPoint(fix.hint()) && file.lineOf(arg) == 0 && file.lineOf(beside) > 0 ? beside : arg;
        boolean words = fix.needsText();
        String value = fix.value() == null && words ? "" : fix.value();
        return Suggestion.settings(words ? "Say what your application does with it" : value == null ? "Remove the hint"
                : "Set the hint", !words, text, new String[] {key}, new String[] {value});
    }

    /// Whether a line is all that a condition or a loop above it does.
    private static boolean isBody(String text, int line) {
        List<String> all = Suggestion.lines(text);
        for (int i = Math.min(line - 1, all.size()) - 1; i >= 0; i--) {
            String l = all.get(i).replaceAll("//.*|/\\*.*?\\*/", "").trim();
            if (!l.isEmpty()) {
                return l.endsWith(")") || l.endsWith("->") || l.matches("(.*\\W)?(else|do)");
            }
        }
        return false;
    }

    private static Suggestion address(Place p, String text) {
        List<String> all = Suggestion.lines(text);
        String line = p.line() <= all.size() ? all.get(p.line() - 1) : "";
        Matcher m = ADDRESS.matcher(line);
        if (!m.find()) {
            return null;
        }
        boolean local = LOCAL.matcher(m.group(2)).matches();
        // A port that answers in the clear does not answer encrypted.
        String to = m.group(1) + "s://" + (local ? "api.example.com" : m.group(2));
        // Of several addresses this changes the first, so the rest of the line is the developer's.
        boolean only = !m.find(m.end());
        m.find(0);
        return Suggestion.line(local ? "Use the public address of your server" : "Use the encrypted address",
                !local && only && m.group(3) == null, p.line(), line, line.substring(0, m.start()) + to + line.substring(m.end()));
    }
}
