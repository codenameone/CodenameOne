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

import com.codename1.build.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/// Reviews one application.
public final class Advisor {
    private Advisor() {
    }

    /// Runs every rule. `urls` are fetched, with the hosts the sources name, only when `network` is set.
    static Report review(Project project, boolean network, List<String> urls, Log log) throws IOException {
        if (project.classes().isEmpty()) {
            throw new UsageException("There are no compiled classes in " + project.module()
                    + ". Compile the project first.");
        }
        Findings out = new Findings();
        Hints hints = Hints.read(project, log);
        ClassIndex index = ClassIndex.read(project.classes(), project.libraries());
        if (index.applicationClasses() == 0) {
            // A build that failed leaves the resources it copied. Nothing asks for anything there.
            throw new UsageException("There is no class in " + project.classes() + ". Compile the project first.");
        }
        Sources sources = Sources.read(project.root(), project.sourceDirs());
        Permissions permissions = Permissions.read(project, hints, index, sources, log);
        new PermissionRules(out, hints, index, sources, permissions).run();
        if (project.mergedManifest() == null) {
            out.notChecked("ANDROID-LIBRARY-PERMISSIONS", "What Gradle dependencies add is known only from a built project, "
                    + "and there is none.", "Build the Android project locally, or pass its merged manifest with "
                    + "-Dadvisor.manifest=<file>.");
        } else {
            libraries(out, permissions);
        }
        new StoreRules(out, hints, index, sources).run();
        if (sources.count() == 0) {
            out.unread(StoreRules.TEXT_RULES, "There are no sources under src/main to read.",
                    "Run it on the project the sources are in.");
        }
        HintRules hintRules = new HintRules(out, hints, index, permissions);
        hintRules.run();
        orientation(out, hints, index, sources);
        for (String[] f : new String[][] {{"nfc", "com/codename1/nfc/.*"}, {"home", "com/codename1/home/.*"},
            {"wearable", "com/codename1/(wearable|wear|watch)/.*"}}) {
            if (!index.find(f[1]).isEmpty()) {
                out.feature(f[0]);
            }
        }
        new CapabilityRules(out, project, hints, permissions).run();
        new ListingRules(out, project, hints).run();
        if (network) {
            List<String> all = new ArrayList<String>(urls);
            for (String u : ListingRules.urls(project)) {
                if (!all.contains(u)) {
                    all.add(u);
                }
            }
            NetworkRules.run(out, all, sources.hosts());
        } else {
            NetworkRules.skip(out);
        }
        Accepted.apply(out, project);
        new Places(project, hints, sources).fill(out.all());
        for (Rule r : RuleCatalog.all()) {
            if (!out.hasRow(r.id())) {
                throw new IllegalStateException("Rule " + r.id() + " gave no answer");
            }
        }
        String name = hints.setting("codename1.displayName");
        String pkg = hints.setting("codename1.packageName");
        return new Report(name == null ? project.root().getName() : name, pkg == null ? "" : pkg, out.features(),
                out.sorted(), permissions.all(), hintRules.rows(out.all()), Manual.items(out), targets(hints, permissions));
    }

    private static void libraries(Findings out, Permissions permissions) {
        for (Permission p : permissions.all()) {
            for (Permission.Reason r : p.reasons()) {
                // One granted without a question is often what the library itself stands on.
                if (Permissions.FROM_GRADLE.equals(r.text()) && p.level() != Permission.Level.NORMAL
                        && !p.name().endsWith(".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")) {
                    out.note("ANDROID-LIBRARY-PERMISSIONS", r.where(), "The last local build has " + p.name() + ", and nothing "
                            + "here asks for it, so a Gradle dependency added it or that build is old. " + p.danger(),
                            "Build again. If it is still there and no feature needs it, remove it in the manifest with "
                            + "tools:node=\"remove\".").about(p.name());
                }
            }
        }
        out.settle("ANDROID-LIBRARY-PERMISSIONS", "Compared the merged manifest with what the application asks for.");
    }

    private static void orientation(Findings out, Hints hints, ClassIndex index, Sources sources) {
        String hint = "ios.interface_orientation";
        String value = hints.get(hint, "");
        List<ClassIndex.Use> lock = index.find("com/codename1/ui/(Display|CN)#lockOrientation|.*#setRequestedOrientation");
        boolean portrait = value.contains("Portrait");
        boolean landscape = value.contains("Landscape");
        List<Sources.Hit> manifest = sources.grep("android:screenOrientation\\s*=\\s*\"(?!unspecified|full|sensor\"|user\")");
        if (!lock.isEmpty() || !manifest.isEmpty() || portrait != landscape) {
            out.note("ORIENTATION-LOCK", !lock.isEmpty() ? Permissions.where(lock.get(0), sources)
                    : manifest.isEmpty() ? hints.where(hint) : manifest.get(0).where,
                    "The screen is held one way. Android 16 ignores that on tablets and foldables, and Play rates large "
                    + "screens.", "Check the layout on a tablet and a foldable, both ways.");
        }
        out.settle("ORIENTATION-LOCK", "No class locks it, and " + hint + " does not.");
    }

    private static Set<Target> targets(Hints hints, Permissions permissions) {
        Set<Target> t = EnumSet.allOf(Target.class);
        if (permissions.ios().watch() == null && !hints.on("android.wear")) {
            t.remove(Target.WATCH);
        }
        if (permissions.ios().tv() == null && !hints.on("android.tv")) {
            t.remove(Target.TV);
        }
        return t;
    }
}
