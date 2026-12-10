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
package com.codename1.maven.processors;

import com.codename1.build.SystemStreamLog;
import com.codename1.maven.annotations.AnnotatedClass;
import com.codename1.maven.annotations.ClassScanner;
import com.codename1.maven.annotations.JavaSourceCompiler;
import com.codename1.maven.annotations.ProcessorContext;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/// `@PreferenceGroup`: the registrations it generates, compiled against the
/// real core, and the declarations the build refuses.
public class SettingsAnnotationProcessorTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String PREFS = "package com.example;\n"
            + "import com.codename1.annotations.settings.*;\n"
            + "@PreferenceGroup(value = \"Display\", order = 2)\n"
            + "public class DisplayPrefs {\n"
            + "    public enum Theme { LIGHT, DARK }\n"
            + "    @Preference(title = \"Dark mode\", description = \"Use dark colors\")\n"
            + "    public static boolean dark;\n"
            + "    @Preference(title = \"Font size\", min = 10, max = 24, requiresRestart = true)\n"
            + "    public static int fontSize = 14;\n"
            + "    @Preference(key = \"legacy.scale\")\n"
            + "    static double scale = 1.5;\n"
            + "    @Preference(title = \"Server\", visibility = SettingVisibility.DEBUG,\n"
            + "            choices = {\"production\", \"staging\"})\n"
            + "    public static String server = \"production\";\n"
            + "    @Preference(title = \"Theme\", visibility = SettingVisibility.ADVANCED)\n"
            + "    public static Theme theme = Theme.LIGHT;\n"
            + "    @Preference public static String nickname;\n"
            + "    @PreferenceAction(title = \"Crash now\", visibility = SettingVisibility.DEBUG)\n"
            + "    public static void crash() {\n"
            + "    }\n"
            + "}\n";

    @Test
    public void everyMemberBecomesARegistration() throws Exception {
        File classes = compile(PREFS);
        ProcessorContext ctx = run(classes, null);
        assertFalse(String.valueOf(ctx.getErrors()), ctx.hasErrors());
        assertTrue(new File(classes, "cn1app/SettingsBootstrap.class").isFile());
        assertTrue(new File(classes, "com/example/DisplayPrefsCn1Settings.class").isFile());
        String src = groupSource(classes, null);
        assertContains(src, "new com.codename1.settings.BooleanSetting(\"DisplayPrefs.dark\", \"Dark mode\", com.example.DisplayPrefs.dark)");
        assertContains(src, "new com.codename1.settings.IntSetting(\"DisplayPrefs.fontSize\", \"Font size\", com.example.DisplayPrefs.fontSize, 10, 24)");
        assertContains(src, "s.setRequiresRestart(true);");
        assertContains(src, "new com.codename1.settings.DoubleSetting(\"legacy.scale\", \"scale\", com.example.DisplayPrefs.scale, -Double.MAX_VALUE, Double.MAX_VALUE)");
        assertContains(src, "new String[] {\"production\", \"staging\"}");
        assertContains(src, "com.example.DisplayPrefs.Theme[] constants = com.example.DisplayPrefs.Theme.values();");
        assertContains(src, "com.example.DisplayPrefs.theme = constants[s.getSelectedIndex()];");
        assertContains(src, "new com.codename1.settings.TextSetting(\"DisplayPrefs.nickname\"");
        assertContains(src, "com.example.DisplayPrefs.crash();");
        assertContains(src, "s.setGroup(\"Display\");");
        assertContains(src, "s.setVisibility(2);");
        assertContains(src, "s.setVisibility(1);");
        assertFalse("reflection", src.contains("Class.forName") || src.contains("valueOf("));
    }

    @Test
    public void stripLeavesTheDebugMembersOut() throws Exception {
        Properties hints = new Properties();
        hints.setProperty(SettingsAnnotationProcessor.DEBUG_HINT, "strip");
        File classes = compile(PREFS);
        ProcessorContext ctx = run(classes, hints);
        assertFalse(String.valueOf(ctx.getErrors()), ctx.hasErrors());
        String src = groupSource(classes, hints);
        assertFalse(src, src.contains("server"));
        assertFalse(src, src.contains("crash"));
        assertContains(src, "DisplayPrefs.dark");
    }

    @Test
    public void unlockedMakesTheBootstrapShowDebugSettings() throws Exception {
        File classes = compile(PREFS);
        Properties hints = new Properties();
        hints.setProperty(SettingsAnnotationProcessor.DEBUG_HINT, "unlocked");
        ProcessorContext ctx = run(classes, hints);
        assertFalse(String.valueOf(ctx.getErrors()), ctx.hasErrors());
        List<SettingsAnnotationProcessor.Group> none = new ArrayList<SettingsAnnotationProcessor.Group>();
        assertContains(SettingsAnnotationProcessor.generateBootstrapSource(none, true),
                "Settings.setDebugUnlock(com.codename1.settings.DebugUnlock.always());");
    }

    @Test
    public void registeringBeforeDisplayInitTouchesNothing() throws Exception {
        File classes = compile(PREFS
                .replace("public class DisplayPrefs {", "public class DisplayPrefs {\n"
                        + "    public static int initialized;\n"
                        + "    static { initialized++; }"));
        ProcessorContext ctx = run(classes, null);
        assertFalse(String.valueOf(ctx.getErrors()), ctx.hasErrors());
        assertContains(groupSource(classes, null), "com.codename1.ui.Display.callWhenInitialized(new Runnable()");
        // The builders run the bootstrap before Display.init. Here no display is
        // initialized at all: register() must queue everything and leave the
        // owner class alone, since its static initializer may need the display.
        URLClassLoader loader = new URLClassLoader(new URL[] {classes.toURI().toURL()},
                getClass().getClassLoader());
        Class<?> gen = Class.forName("com.example.DisplayPrefsCn1Settings", true, loader);
        assertFalse(com.codename1.ui.Display.isInitialized());
        int before = com.codename1.settings.Settings.getAll().size();
        gen.getMethod("register").invoke(null);
        assertEquals(before, com.codename1.settings.Settings.getAll().size());
        assertTrue(com.codename1.settings.Settings.get("DisplayPrefs.fontSize") == null);
        Class<?> owner = Class.forName("com.example.DisplayPrefs", false, loader);
        // Reading the counter initializes the class: it must be the first time.
        assertEquals(1, owner.getField("initialized").getInt(null));
    }

    @Test
    public void registrationHappensOncePerProcess() throws Exception {
        File classes = compile(PREFS);
        run(classes, null);
        // Re-registering would capture the field's current (user) value as the
        // default, which is what an Android re-launch in a live process did.
        assertContains(groupSource(classes, null), "if (registered) {");
    }

    @Test
    public void aKeyUsedTwiceIsRefused() throws Exception {
        assertRefused("@Preference(key = \"same\") public static boolean a;\n"
                + "    @Preference(key = \"same\") public static int b;");
    }

    @Test
    public void controlCharactersInTextCompile() throws Exception {
        // A unicode escape for a newline would end the generated line inside the
        // literal; the build must still compile and keep the text intact.
        File classes = compile("package com.example;\n"
                + "import com.codename1.annotations.settings.*;\n"
                + "@PreferenceGroup(\"Tabs\\there\")\n"
                + "public class Escapes {\n"
                + "    @Preference(title = \"Line one\\nline two\", description = \"a\\r\\n\\tb \\u0001 \\\"q\\\" \\\\ \\u00e9\")\n"
                + "    public static boolean x;\n"
                + "}\n");
        ProcessorContext ctx = run(classes, null);
        assertFalse(String.valueOf(ctx.getErrors()), ctx.hasErrors());
        assertTrue(new File(classes, "com/example/EscapesCn1Settings.class").isFile());
        String src = groupSource(classes, null);
        assertContains(src, "\"Line one\\nline two\"");
        assertContains(src, "\\001");
    }

    @Test
    public void oneBoundLeavesTheOtherOpen() throws Exception {
        File classes = compile("package com.example;\n"
                + "import com.codename1.annotations.settings.*;\n"
                + "@PreferenceGroup\n"
                + "public class Bounds {\n"
                + "    @Preference(min = -10) public static int lo;\n"
                + "    @Preference(max = 5.5) public static double hi;\n"
                + "}\n");
        ProcessorContext ctx = run(classes, null);
        assertFalse(String.valueOf(ctx.getErrors()), ctx.hasErrors());
        String src = groupSource(classes, null);
        assertContains(src, "com.example.Bounds.lo, -10, Integer.MAX_VALUE)");
        assertContains(src, "com.example.Bounds.hi, -Double.MAX_VALUE, 5.5)");
    }

    @Test
    public void anEmptyEnumAndUnboundedLimitsAreRefused() throws Exception {
        assertRefused("public enum None { ; }\n    @Preference public static None x;");
        assertRefused("@Preference(max = Double.POSITIVE_INFINITY) public static double x;");
        assertRefused("@Preference(min = 3000000000.0) public static int x;");
    }

    @Test
    public void anInstanceFieldIsRefused() throws Exception {
        assertRefused("@Preference public boolean x;");
    }

    @Test
    public void aFinalOrPrivateFieldIsRefused() throws Exception {
        assertRefused("@Preference public static final boolean x = true;");
        assertRefused("@Preference private static boolean x;");
    }

    @Test
    public void anUnsupportedTypeIsRefused() throws Exception {
        assertRefused("@Preference public static long x;");
        assertRefused("@Preference public static java.util.List<String> x;");
    }

    @Test
    public void misplacedOptionsAreRefused() throws Exception {
        assertRefused("@Preference(min = 1, max = 5) public static boolean x;");
        assertRefused("@Preference(min = 9, max = 5) public static int x;");
        assertRefused("@Preference(min = 0.5, max = 5) public static int x;");
        assertRefused("@Preference(choices = {\"a\"}) public static int x;");
    }

    @Test
    public void aBadActionIsRefused() throws Exception {
        assertRefused("@PreferenceAction public void go() {}");
        assertRefused("@PreferenceAction public static void go(int a) {}");
        assertRefused("@PreferenceAction private static void go() {}");
    }

    @Test
    public void aStaleBootstrapIsRemoved() throws Exception {
        File classes = compile("package com.example;\npublic class Plain {\n}\n");
        Map<String, String> earlier = new LinkedHashMap<String, String>();
        earlier.put("cn1app.SettingsBootstrap", "package cn1app;\npublic final class SettingsBootstrap {\n}\n");
        JavaSourceCompiler.compile(earlier, classes, Arrays.asList(testClassesDir()));
        File stale = new File(classes, "cn1app/SettingsBootstrap.class");
        assertTrue(stale.isFile());
        run(classes, null);
        assertFalse(stale.exists());
    }

    // ------------------------------------------------------------------

    private void assertRefused(String member) throws Exception {
        File classes = compile("package com.example;\n"
                + "import com.codename1.annotations.settings.*;\n"
                + "@PreferenceGroup\n"
                + "public class Bad {\n    " + member + "\n}\n");
        ProcessorContext ctx = run(classes, null);
        assertTrue("accepted " + member, ctx.hasErrors());
        assertFalse(new File(classes, "cn1app/SettingsBootstrap.class").exists());
    }

    private static void assertContains(String source, String expected) {
        assertTrue("expected " + expected + " in:\n" + source, source.contains(expected));
    }

    private File compile(String source) throws Exception {
        File classes = tmp.newFolder();
        Map<String, String> sources = new LinkedHashMap<String, String>();
        int start = source.indexOf("public class ") + "public class ".length();
        String name = source.substring(start, source.indexOf(' ', start));
        sources.put("com.example." + name, source);
        JavaSourceCompiler.compile(sources, classes, Arrays.asList(testClassesDir()));
        return classes;
    }

    private ProcessorContext run(File classes, Properties hints) throws Exception {
        Map<String, AnnotatedClass> index = ClassScanner.scan(classes);
        SettingsAnnotationProcessor proc = new SettingsAnnotationProcessor();
        ProcessorContext ctx = context(classes, index, hints);
        proc.start(ctx);
        for (AnnotatedClass cls : index.values()) {
            if (!cls.getClassAnnotations().isEmpty()) {
                proc.processClass(cls, ctx);
            }
        }
        proc.finish(ctx);
        return ctx;
    }

    private ProcessorContext context(File classes, Map<String, AnnotatedClass> index,
            Properties hints) throws Exception {
        return new ProcessorContext(classes, tmp.newFolder(), index, new SystemStreamLog(),
                null, hints, null, null, null, null);
    }

    private String groupSource(File classes, Properties hints) throws Exception {
        Map<String, AnnotatedClass> index = ClassScanner.scan(classes);
        SettingsAnnotationProcessor proc = new SettingsAnnotationProcessor();
        ProcessorContext ctx = context(classes, index, hints);
        proc.start(ctx);
        for (AnnotatedClass cls : index.values()) {
            if (cls.getClassAnnotation(SettingsAnnotationProcessor.GROUP_DESC) != null) {
                proc.processClass(cls, ctx);
            }
        }
        return SettingsAnnotationProcessor.generateGroupSource(proc.acceptedGroups().get(0));
    }

    private static File testClassesDir() throws Exception {
        URL url = SettingsAnnotationProcessorTest.class.getProtectionDomain()
                .getCodeSource().getLocation();
        return new File(url.toURI());
    }
}
