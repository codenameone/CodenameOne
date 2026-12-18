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
package com.codename1.maven;

import com.codename1.build.shared.BuildHints;
import com.codename1.builders.MacOSBuildHints;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import static org.junit.Assert.assertTrue;

/**
 * Every {@code macos.*} hint the native macOS builder reads is a declared hint.
 *
 * <p>{@link MacOSBuildHints} builds its hint names at run time
 * ({@code "macos." + suffix}), so the source scan in
 * {@code scripts/check-build-hint-catalog.sh} cannot see them. Thirteen were
 * read and never declared: a project setting {@code macos.sandbox} or
 * {@code macos.entitlements.device.microphone} was told by its own build that
 * the hint "is not a build hint any builder reads, so it has no effect", while
 * the builder honoured it. This asks the builder itself which names it reads.</p>
 *
 * <p>It lives with the plugin rather than beside the builder because the
 * annotated hints reach the catalog through {@code cn1-build-hints.json},
 * which this module renders and {@code build-engine} does not.</p>
 */
public class MacOSHintDeclarationTest {

    @Test
    public void everyMacosHintTheBuilderReadsIsDeclared() {
        final TreeSet<String> read = new TreeSet<String>();
        MacOSBuildHints h = new MacOSBuildHints();
        h.parse(new MacOSBuildHints.HintSource() {
            @Override
            public String get(String key, String defaultValue) {
                read.add(key);
                return defaultValue;
            }
        }, "com.example");
        h.entitlementsFor("appStore");
        h.entitlementsFor("developerID");

        // The recording has to be of something: an empty one would pass.
        assertTrue("the builder read no macos.* hint at all: " + read,
                read.contains("macos.distribution") && read.contains("macos.sandbox"));
        // And the catalog has to hold the annotated hints, or every name below
        // would be reported and the real gap would be lost among them.
        assertTrue("cn1-build-hints.json is missing from the test class path",
                BuildHints.isKnown("macos.distribution"));

        List<String> undeclared = new ArrayList<String>();
        for (String key : read) {
            if (key.startsWith("macos.") && !BuildHints.isKnown(key)) {
                undeclared.add(key);
            }
        }
        assertTrue("The macOS builder reads these hints, and no annotation or catalog entry "
                + "declares them, so a build warns that each has no effect: " + undeclared,
                undeclared.isEmpty());
    }
}
