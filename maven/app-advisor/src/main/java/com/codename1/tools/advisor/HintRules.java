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
import com.codename1.build.shared.HintType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/// The rules on the build hints, and the table of all that are set.
final class HintRules {
    private final Findings out;
    private final Hints hints;
    /// What encrypts with code the application brings or calls itself.
    private static final String ENCRYPTS = "(com/codename1/security/(Aes|Cipher|CryptoBatch|KeyAgreement|Secp256k1|vault/.*)"
            + "|javax/crypto/(?!Mac\\b).*|org/bouncycastle/.*)(#.*)?";

    private final ClassIndex index;
    private final Permissions permissions;
    /// What was found about each hint, in the order it was found.
    private final Map<String, List<Finding>> found = new LinkedHashMap<String, List<Finding>>();

    HintRules(Findings out, Hints hints, ClassIndex index, Permissions permissions) {
        this.out = out;
        this.hints = hints;
        this.index = index;
        this.permissions = permissions;
    }

    /// Every hint in effect, sorted by name, with the worst open finding about it. Asked for when
    /// every rule has run and the accepted findings are known: another area's rule can be about a
    /// hint too, and then its fix names the hint.
    List<HintRow> rows(List<Check> checks) {
        List<HintRow> rows = new ArrayList<HintRow>();
        for (Map.Entry<String, String> e : hints.all().entrySet()) {
            String name = e.getKey();
            BuildHints.Hint h = BuildHints.byName(name);
            List<Finding> about = new ArrayList<Finding>();
            if (found.containsKey(name)) {
                about.addAll(found.get(name));
            }
            for (Check c : checks) {
                if (name.equals(c.subject()) || c.fix() != null && name.equals(c.fix().hint())) {
                    about.add(new Finding(c, c.message()));
                }
            }
            Outcome worst = Outcome.PASS;
            String message = "";
            for (Finding f : about) {
                if (f.check.isOpen() && f.check.outcome().compareTo(worst) < 0) {
                    worst = f.check.outcome();
                    message = f.message;
                } else if (message.isEmpty() && f.check.accepted() != null) {
                    message = "Dismissed: " + f.check.accepted();
                }
            }
            rows.add(new HintRow(name, hints.originOf(name), shown(h, e.getValue()), h == null || h.doc() == null ? ""
                    : h.doc(), h == null || h.platform() == null ? "general" : h.platform(), worst, message));
        }
        return Collections.unmodifiableList(rows);
    }

    private void about(String name, Check c, String message) {
        List<Finding> l = found.get(name);
        if (l == null) {
            l = new ArrayList<Finding>();
            found.put(name, l);
        }
        l.add(new Finding(c, message));
    }

    /// A finding with what its hint's own row says about it, where the name need not be repeated.
    private static final class Finding {
        private final Check check;
        private final String message;

        Finding(Check check, String message) {
            this.check = check;
            this.message = message;
        }
    }

    void run() {
        if (BuildHints.byName("android.targetSDKVersion") == null) {
            throw new IllegalStateException("cn1-build-hints.json is missing from the advisor's class path");
        }
        for (Map.Entry<String, String> e : hints.all().entrySet()) {
            hint(e.getKey(), e.getValue());
        }
        conflicts();
        single();
        String all = "Read " + hints.all().size() + " build hints.";
        for (String id : new String[] {"HINT-UNKNOWN", "HINT-DEPRECATED", "HINT-VALUE", "HINT-CONFLICT", "HINT-RISK"}) {
            out.settle(id, all);
        }
    }

    private void hint(String name, String value) {
        BuildHints.Hint h = BuildHints.byName(name);
        String where = hints.where(name);
        if (!BuildHints.isKnown(name)) {
            String advice = BuildHints.unknownHintAdvice(name);
            about(name, out.warning("HINT-UNKNOWN", where, "No build reads " + name + ", so it does nothing.",
                    advice == null ? "Check the spelling, or remove it." : advice).with(Fix.remove(name)),
                    "No build reads this hint.");
        } else if (h != null) {
            if (h.deprecated() != null || h.aliasOf() != null) {
                String message = h.deprecated() == null ? "Rename it to " + h.aliasOf() + '.' : h.deprecated();
                Check c = out.note("HINT-DEPRECATED", where, name + " is an old spelling.", message);
                about(name, c, message);
                c.about(name);
                if (h.aliasOf() != null && value.equals(hints.get(h.aliasOf()))) {
                    c.with(Fix.remove(name));
                }
            }
            String bad = "ios.background_modes".equals(name) && !value.trim().matches("[a-z-]*(\\s*,\\s*[a-z-]*)*+")
                    ? "Modes are lower-case names separated by commas." : problem(h, value);
            if (bad != null) {
                about(name, out.warning("HINT-VALUE", where, name + '=' + shown(h, value) + ": " + bad,
                        "Use a value the build knows.").about(name), bad);
            }
            String risk = h.riskOf(value);
            if (risk != null && !"android.targetSDKVersion".equals(name)) {
                boolean blocks = h.riskBlocksRelease();
                Outcome worst = blocks ? Outcome.BLOCKER : bad != null || h.riskWhen().length() > 0
                        ? Outcome.WARNING : Outcome.NOTE;
                Check c = out.add("HINT-RISK", worst, where, name + ": " + risk, "Remove it, or dismiss this finding and "
                        + "say why the application needs it.").about(name);
                about(name, c, risk);
                if (h.type() == HintType.BOOLEAN || h.type() == HintType.ENUM) {
                    c.with(Fix.remove(name));
                }
            }
        }
    }

    /// The value, unless it is one nobody should read over a shoulder.
    private static String shown(BuildHints.Hint h, String value) {
        return h != null && h.type() == HintType.SECRET && !value.isEmpty() ? "********" : value;
    }

    private static String problem(BuildHints.Hint h, String value) {
        String v = value.trim();
        if (h.type() == HintType.BOOLEAN && !v.equalsIgnoreCase("true") && !v.equalsIgnoreCase("false")
                && h.canonicalValue(v) == null) {
            return "It takes true or false.";
        }
        if (h.type() == HintType.INT && !v.matches("-?[0-9]+")) {
            return "It takes a number.";
        }
        if (h.valuePattern() != null && !h.valuePattern().isEmpty()) {
            return Pattern.matches(h.valuePattern(), v) || h.canonicalValue(v) != null
                    && Pattern.matches(h.valuePattern(), h.canonicalValue(v)) ? null
                    : "It has to match " + h.valuePattern() + '.';
        }
        if (h.type() == HintType.ENUM && !h.values().isEmpty()) {
            String canonical = h.canonicalValue(v);
            return h.values().contains(canonical == null ? v : canonical) ? null : "It takes one of " + h.values() + '.';
        }
        return null;
    }

    private void conflicts() {
        Map<String, String> canonical = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> e : hints.all().entrySet()) {
            String name = BuildHints.canonicalName(e.getKey());
            String other = canonical.get(name);
            if (other == null) {
                canonical.put(name, e.getKey());
            } else if (!hints.get(other).equals(e.getValue())) {
                Check c = out.warning("HINT-CONFLICT", hints.where(e.getKey()), other + '=' + shown(BuildHints.byName(name), hints.get(other)) + " and "
                        + e.getKey() + '=' + shown(BuildHints.byName(name), e.getValue()) + " are one setting with two values.", "Keep the one with the value you mean.").about(name);
                about(other, c, c.message());
                about(e.getKey(), c, c.message());
            }
        }
        if (hints.on("android.disableR8") && hints.get("harden.level") != null && !"off".equals(hints.get("harden.level"))
                && !"none".equals(hints.get("harden.level"))) {
            out.warning("HINT-CONFLICT", hints.where("android.disableR8"), "android.disableR8 is on and harden.level is set. "
                    + "Hardening needs R8.", "Remove android.disableR8.").with(Fix.remove("android.disableR8"));
        }
    }

    private void single() {
        String target = "android.targetSDKVersion";
        if (hints.get(target) != null) {
            out.warning("PLAY-TARGET-PINNED", hints.where(target), target + " is pinned to " + hints.get(target)
                    + ". Play refuses an upload below the level it requires, and raises that level every year.",
                    "Remove the hint, so the build targets the level Play requires.").with(Fix.remove(target));
        }
        out.settle("PLAY-TARGET-PINNED", target + " is not set.");
        String encryption = "ios.appUsesNonExemptEncryption";
        if (hints.get(encryption) == null) {
            // The answer is a declaration to a government, so code that encrypts gets no suggestion.
            List<ClassIndex.Use> own = index.find(ENCRYPTS);
            String unset = encryption + " is not set, so every upload may wait for the answer.";
            if (own.isEmpty()) {
                out.note("EXPORT-COMPLIANCE", "", unset,
                        "Set it to false when the application uses only HTTPS and the encryption of the system.")
                        .with(Fix.set(encryption, "false"));
            } else {
                out.note("EXPORT-COMPLIANCE", permissions.where(own.get(0)), unset + " This class encrypts.",
                        "Answer Apple's questions on encryption for what the application does, and set the hint to the "
                        + "answer.").about(encryption);
            }
        }
        out.settle("EXPORT-COMPLIANCE", encryption + '=' + hints.get(encryption));
    }
}
