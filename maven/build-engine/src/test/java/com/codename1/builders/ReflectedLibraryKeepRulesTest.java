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
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/// The Android port reaches some libraries by reflection, and R8 renames their
/// members unless a keep rule names them: a release build then fails with
/// `NoSuchMethodException: <obfuscated>.create[class android.content.Context]`.
///
/// The scan finds classes loaded by name; a method looked up on an object a kept
/// class returned is covered because the table keeps whole packages, not because
/// this test sees it.
class ReflectedLibraryKeepRulesTest {

    /// Resolved from the module directory, where Maven runs the tests.
    private static final File PORT = new File("../../Ports/Android/src");

    /// Packages the port names reflectively that need no rule here: the platform
    /// and JDK are never obfuscated, the port's own classes have their own rules,
    /// gms and Firebase are kept wholesale, `re.frida` is a probe for a hostile
    /// tool, and `cn1app` is a class the builder generates and keeps itself.
    private static final String[] EXEMPT = {
        "android.", "java.", "javax.", "dalvik.", "com.codename1.",
        "com.google.android.gms.", "com.google.firebase.", "re.frida.", "cn1app."
    };

    private static final Pattern LITERAL = Pattern.compile(
            "(?:forName|loadClass)\\(\\s*\"([A-Za-z0-9_.$]+)\"(?:\\s*\\+\\s*\"([A-Za-z0-9_.$]+)\")?");
    /// A lookup whose class name is not a literal or a same-file constant. The scan
    /// cannot check one, so each file's count is pinned: a new dynamic lookup fails
    /// here until someone confirms it loads the application's own or a platform
    /// class, or adds its library to the table, and bumps the count.
    private static final Pattern DYNAMIC = Pattern.compile(
            "(?:Class\\.forName|\\.loadClass)\\(\\s*+(?!\"|[A-Z][A-Z0-9_]*\\s*\\))");
    private static final String[][] KNOWN_DYNAMIC = {
        {"AndroidImplementation.java", "2"},
        {"AndroidLocationButton.java", "1"},
        {"BackgroundFetchHandler.java", "1"},
        {"CodenameOneJobService.java", "1"},
        {"DebugEnvironmentDetector.java", "2"},
        {"InterpAndroidLinker.java", "5"},
        {"AndroidLanguageImpl.java", "1"},
        {"AndroidVisionImpl.java", "2"},
        {"AndroidNearbyBackend.java", "1"},
        {"CN1WatchSurfaceNotifier.java", "2"},
        {"BackgroundLocationBroadcastReceiver.java", "2"},
        {"BackgroundLocationHandler.java", "1"},
        {"CodenameOneBackgroundLocationActivity.java", "1"},
        {"FrameworkLocationReceiver.java", "1"},
        {"GeofenceHandler.java", "1"}
    };
    private static final Pattern BY_CONSTANT = Pattern.compile("(?:forName|loadClass)\\(\\s*([A-Z][A-Z0-9_]*)\\s*\\)");
    private static final String CONSTANT = "\\s+%s\\s*=\\s*\"([A-Za-z0-9_.$]+)\"(?:\\s*\\+\\s*\"([A-Za-z0-9_.$]+)\")?";

    @Test
    void rulesKeepEveryTableEntry() {
        String rules = AndroidGradleBuilder.reflectedLibraryKeepRules();
        assertTrue(rules.contains("-keep class androidx.camera.core.** { *; }\n"));
        assertTrue(rules.contains("-keep class androidx.lifecycle.ProcessLifecycleOwner { *; }\n"));
        assertTrue(rules.endsWith("\n\n"), "rules must end with a blank line before the next block");
    }

    /// Every class the port loads by name from a third-party library matches a rule,
    /// whether it is named by a literal (possibly split across a `+`) or by a
    /// constant in the same file.
    @Test
    void everyReflectedLibraryClassHasAKeepRule() throws IOException {
        assertTrue(PORT.isDirectory(), "Android port sources not found at " + PORT.getAbsolutePath());
        Map<String, String> classes = new TreeMap<String, String>();
        Map<String, Integer> dynamic = new TreeMap<String, Integer>();
        collect(PORT, classes, dynamic);
        Map<String, Integer> known = new TreeMap<String, Integer>();
        for (String[] k : KNOWN_DYNAMIC) {
            known.put(k[0], Integer.valueOf(k[1]));
        }
        assertEquals(known, dynamic, "a reflective lookup by a computed name changed; check what it loads");
        assertTrue(classes.containsKey("com.scottyab.rootbeer.RootBeer"),
                "scan did not see the RootBeer lookup: " + classes.keySet());
        // Play Integrity and in-app review are called directly from builder-kept
        // provider packages now; a reflective lookup creeping back would need a
        // keep rule this table no longer has.
        for (String c : classes.keySet()) {
            assertFalse(c.startsWith("com.google.android.play.core."), "reflective Play Core lookup: " + c);
        }
        assertTrue(classes.containsKey(
                "androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester"),
                "scan did not join a literal split across +");
        Set<String> missing = new TreeSet<String>();
        for (Map.Entry<String, String> e : classes.entrySet()) {
            if (!exempt(e.getKey()) && !kept(e.getKey())) {
                missing.add(e.getKey() + " (" + e.getValue() + ")");
            }
        }
        assertTrue(missing.isEmpty(),
                "add these to AndroidGradleBuilder.REFLECTED_LIBRARY_CLASSES: " + missing);
    }

    private static boolean exempt(String cls) {
        for (String p : EXEMPT) {
            if (cls.startsWith(p)) {
                return true;
            }
        }
        return false;
    }

    private static boolean kept(String cls) {
        String outer = cls.indexOf('$') > -1 ? cls.substring(0, cls.indexOf('$')) : cls;
        for (String spec : AndroidGradleBuilder.REFLECTED_LIBRARY_CLASSES) {
            if (spec.endsWith(".**") ? outer.startsWith(spec.substring(0, spec.length() - 2))
                    : spec.equals(outer)) {
                return true;
            }
        }
        return false;
    }

    private static void collect(File f, Map<String, String> out, Map<String, Integer> dynamic) throws IOException {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File k : kids) {
                    collect(k, out, dynamic);
                }
            }
            return;
        }
        if (!f.getName().endsWith(".java")) {
            return;
        }
        String src = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        Matcher m = LITERAL.matcher(src);
        while (m.find()) {
            out.put(join(m), f.getName());
        }
        Matcher dyn = DYNAMIC.matcher(src);
        int count = 0;
        while (dyn.find()) {
            count++;
        }
        if (count > 0) {
            Integer prev = dynamic.get(f.getName());
            dynamic.put(f.getName(), Integer.valueOf(count + (prev == null ? 0 : prev.intValue())));
        }
        Matcher c = BY_CONSTANT.matcher(src);
        while (c.find()) {
            Matcher d = Pattern.compile(String.format(CONSTANT, c.group(1))).matcher(src);
            assertTrue(d.find(), f.getName() + ": cannot resolve forName(" + c.group(1) + ")");
            out.put(join(d), f.getName());
        }
    }

    private static String join(Matcher m) {
        return m.group(2) == null ? m.group(1) : m.group(1) + m.group(2);
    }
}
