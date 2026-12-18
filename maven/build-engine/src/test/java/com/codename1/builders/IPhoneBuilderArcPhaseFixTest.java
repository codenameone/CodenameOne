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
package com.codename1.builders;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The per-file -fobjc-arc fix-up for port natives that require ARC.
///
/// A local iOS build of an app with no pods and no extension never ran the
/// project fix-up script, so CN1Vision.m and friends compiled with ARC off and
/// failed with "requires ARC". These tests hold the two halves of the fix: the
/// script runs whenever such a native is used, and the script's file list names
/// every port native that says it requires ARC.
public class IPhoneBuilderArcPhaseFixTest {

    private static File root() {
        File dir = new File("").getAbsoluteFile();
        while (dir != null && !new File(dir, "Ports/iOSPort/nativeSources").isDirectory()) {
            dir = dir.getParentFile();
        }
        assertTrue(dir != null, "repository root not found");
        return dir;
    }

    private static String builderSource() throws Exception {
        return new String(Files.readAllBytes(new File(root(),
                "maven/build-engine/src/main/java/com/codename1/builders/IPhoneBuilder.java").toPath()),
                StandardCharsets.UTF_8);
    }

    @Test
    public void eachArcNativeAloneNeedsTheFixUp() {
        assertTrue(IPhoneBuilder.needsArcPhaseFix(true, false, false, false));
        assertTrue(IPhoneBuilder.needsArcPhaseFix(false, true, false, false));
        assertTrue(IPhoneBuilder.needsArcPhaseFix(false, false, true, false));
        assertTrue(IPhoneBuilder.needsArcPhaseFix(false, false, false, true));
        assertFalse(IPhoneBuilder.needsArcPhaseFix(false, false, false, false));
    }

    @Test
    public void theFixUpRunsWithoutPodsOrExtensions() throws Exception {
        String src = builderSource();
        Matcher m = Pattern.compile("boolean needsXcodeProjectMutation =([^;]*);").matcher(src);
        assertTrue(m.find(), "needsXcodeProjectMutation not found");
        String condition = m.group(1);
        assertTrue(condition.contains("needsArcPhaseFix("),
                "the Xcode project fix-up must run when an ARC native is used: " + condition);
        assertTrue(condition.contains("installLocalizedStringsScript"),
                "the Xcode project fix-up must run when localized strings are installed: " + condition);
    }

    @Test
    public void everyRequiresArcNativeIsInTheFixUpList() throws Exception {
        String src = builderSource();
        Matcher list = Pattern.compile("arc_sources = \\[([^\\]]*)\\]").matcher(src);
        assertTrue(list.find(), "arc_sources list not found");
        String names = list.group(1);
        File[] natives = new File(root(), "Ports/iOSPort/nativeSources").listFiles();
        assertTrue(natives != null);
        List<String> missing = new ArrayList<String>();
        for (File f : natives) {
            String n = f.getName();
            if (!n.endsWith(".m") && !n.endsWith(".mm")) {
                continue;
            }
            String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            if (text.contains("requires ARC") && !names.contains("'" + n + "'")) {
                missing.add(n);
            }
        }
        assertTrue(missing.isEmpty(), "port natives that require ARC but get no -fobjc-arc: " + missing);
    }
}
