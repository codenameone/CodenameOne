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

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExtensionUsageTest {
    private static final String STUBS =
            "package com.codename1.extension;\n"
            + "public abstract class ExtensionApplication { public com.codename1.ui.Form createPopup() { return null; }\n"
            + "  public com.codename1.ui.Form createOptions() { return null; }\n"
            + "  public com.codename1.ui.Form createSidePanel() { return null; } }\n";

    private static void source(File src, String path, String code) throws IOException {
        File f = new File(src, path);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), code.getBytes(StandardCharsets.UTF_8));
    }

    /** Compiles the stubs and {@code app} into {@code out}, as a build's classes would be. */
    private static File compile(File dir, String... app) throws IOException {
        File src = new File(dir, "src");
        File out = new File(dir, "classes");
        out.mkdirs();
        source(src, "com/codename1/ui/Form.java", "package com.codename1.ui; public class Form {}");
        source(src, "com/codename1/extension/ExtensionApplication.java", STUBS);
        source(src, "com/codename1/extension/Extension.java", "package com.codename1.extension;\n"
                + "public final class Extension { public static void setAlarm(String n, double d, double p) {}\n"
                + "  public static void notify(String i, String t, String m) {}\n"
                + "  public static void addContextMenu(String i, String t, String c) {}\n"
                + "  public static com.codename1.extension.BrowserTab getActiveTab() { return null; } }");
        source(src, "com/codename1/extension/BrowserTab.java", "package com.codename1.extension; public class BrowserTab {}");
        source(src, "com/codename1/extension/Page.java", "package com.codename1.extension; public class Page {}");
        // Stubbed rather than taken from the class path, which a copy of this test may not have.
        source(src, "com/codename1/extension/BrowserExtension.java",
                "package com.codename1.extension; public final class BrowserExtension {}");
        for (int i = 0; i < app.length; i += 2) {
            source(src, app[i], app[i + 1]);
        }
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        java.util.List<String> args = new java.util.ArrayList<String>();
        args.add("-d");
        args.add(out.getPath());
        Files.walk(src.toPath()).filter(p -> p.toString().endsWith(".java")).forEach(p -> args.add(p.toString()));
        assertEquals(0, javac.run(null, null, null, args.toArray(new String[0])));
        return out;
    }

    @Test
    void findsTheApplicationItsPagesAndPermissions(@TempDir File dir) throws Exception {
        File classes = compile(dir,
                "com/example/Base.java", "package com.example;\n"
                + "public abstract class Base extends com.codename1.extension.ExtensionApplication {\n"
                + "  public com.codename1.ui.Form createOptions() { return new com.codename1.ui.Form(); } }",
                "com/example/Notes.java", "package com.example;\n"
                + "public class Notes extends Base {\n"
                + "  public com.codename1.ui.Form createPopup() { return new com.codename1.ui.Form(); }\n"
                + "  void go() throws InterruptedException { com.codename1.extension.Extension.setAlarm(\"a\", 1, 0);\n"
                + "    Object p = new com.codename1.extension.Page(); synchronized (p) { p.notify(); } } }");
        ExtensionUsage u = ExtensionUsage.scan(new JavaScriptBuilder(), classes);
        assertEquals("com.example.Notes", u.applicationClass);
        assertTrue(u.pages.contains("popup"));
        assertTrue(u.pages.contains("options"), "a page an abstract superclass creates counts");
        assertFalse(u.pages.contains("sidepanel"));
        assertTrue(u.usesPage);
        assertTrue(u.permissions.contains("alarms"));
        assertTrue(u.permissions.contains("scripting"));
        assertFalse(u.permissions.contains("notifications"), "Object.notify() is not Extension.notify");
        assertFalse(u.permissions.contains("tabs"), "only what is called");

        BuildRequest r = new BuildRequest();
        r.setDisplayName("Notes");
        r.setPackageName("com.example");
        r.setVersion("1.0");
        r.putArgument("javascript.extension.commands", "toggle:Ctrl+Shift+Y,refresh");
        r.putArgument("javascript.extension.optionalHosts", "https://*.example.com/*");
        JSONObject m = new JSONObject(JavaScriptExtension.manifest(r, u));
        assertFalse(m.has("homepage_url"), "no web application is needed");
        assertFalse(m.has("content_scripts"));
        assertEquals("sw.js", m.getJSONObject("background").getString("service_worker"));
        JSONArray scripts = m.getJSONObject("background").getJSONArray("scripts");
        assertEquals("ext-context.js", scripts.getString(0));
        assertEquals("ext-start.js", scripts.getString(scripts.length() - 1));
        assertEquals("app/popup.html", m.getJSONObject("action").getString("default_popup"));
        assertEquals("app/options.html", m.getJSONObject("options_ui").getString("page"));
        assertTrue(m.getJSONArray("permissions").toString().contains("\"alarms\""));
        assertEquals("Ctrl+Shift+Y", m.getJSONObject("commands").getJSONObject("toggle")
                .getJSONObject("suggested_key").getString("default"));
        assertEquals("https://*.example.com/*", m.getJSONArray("optional_host_permissions").getString(0));
    }

    /// The browser hands `onContextMenu` a tab without an address unless the extension may read it.
    @Test
    void aContextMenuAsksForTheTabItIsOpenedIn(@TempDir File dir) throws Exception {
        File classes = compile(dir,
                "com/example/Notes.java", "package com.example;\n"
                + "public class Notes extends com.codename1.extension.ExtensionApplication {\n"
                + "  void go() { com.codename1.extension.Extension.addContextMenu(\"save\", \"Save\", \"page\"); } }");
        ExtensionUsage u = ExtensionUsage.scan(new JavaScriptBuilder(), classes);
        assertTrue(u.permissions.contains("contextMenus"));
        assertTrue(u.permissions.contains("activeTab"));
        assertFalse(u.permissions.contains("tabs"), "the browsing history is not needed");
        assertFalse(u.permissions.contains("scripting"));
    }

    @Test
    void twoApplicationsAreABuildError(@TempDir File dir) throws Exception {
        File classes = compile(dir,
                "com/example/A.java", "package com.example; public class A extends com.codename1.extension.ExtensionApplication {}",
                "com/example/B.java", "package com.example; public class B extends com.codename1.extension.ExtensionApplication {}");
        IOException e = assertThrows(IOException.class, () -> ExtensionUsage.scan(new JavaScriptBuilder(), classes));
        assertTrue(e.getMessage().contains("com/example/A"), e.getMessage());
    }

    @Test
    void anAbstractApplicationIsNotTheEntryPoint(@TempDir File dir) throws Exception {
        File classes = compile(dir,
                "com/example/A.java", "package com.example; public abstract class A extends com.codename1.extension.ExtensionApplication {}");
        assertNull(ExtensionUsage.scan(new JavaScriptBuilder(), classes).applicationClass);
    }

    @Test
    void anApplicationUnderTheFrameworkNamespaceIsStillFound(@TempDir File dir) throws Exception {
        File classes = compile(dir,
                "com/codename1/notes/Notes.java", "package com.codename1.notes;\n"
                + "public class Notes extends com.codename1.extension.ExtensionApplication {\n"
                + "  void go() { com.codename1.extension.Extension.setAlarm(\"a\", 1, 0); } }");
        ExtensionUsage u = ExtensionUsage.scan(new JavaScriptBuilder(), classes);
        assertEquals("com.codename1.notes.Notes", u.applicationClass);
        assertTrue(u.permissions.contains("alarms"));
    }

    @Test
    void aWebMainUnderTheFrameworkNamespaceIsTheApplicationsOwn(@TempDir File dir) throws Exception {
        File classes = compile(dir,
                "com/codename1/notes/Main.java", "package com.codename1.notes;\n"
                + "public class Main { Object b() { return com.codename1.extension.BrowserExtension.class; } }");
        assertFalse(ExtensionUsage.scan(new JavaScriptBuilder(), classes).usesBrowserExtension, "without the main class it is framework code");
        assertTrue(ExtensionUsage.scan(new JavaScriptBuilder(), classes, "com.codename1.notes.Main", true).usesBrowserExtension);
    }

    @Test
    void turnedOffTwoApplicationsAreNotAnError(@TempDir File dir) throws Exception {
        File classes = compile(dir,
                "com/example/A.java", "package com.example;\n"
                + "public class A extends com.codename1.extension.ExtensionApplication { }",
                "com/example/B.java", "package com.example;\n"
                + "public class B extends com.codename1.extension.ExtensionApplication { }");
        assertThrows(IOException.class, () -> ExtensionUsage.scan(new JavaScriptBuilder(), classes));
        ExtensionUsage u = ExtensionUsage.scan(new JavaScriptBuilder(), classes, "com.example.Main", false);
        assertEquals(2, u.applicationClasses.size());
    }

    @Test
    void theLauncherNamesAMemberClassInSourceForm(@TempDir File dir) throws Exception {
        File nested = compile(new File(dir, "n"),
                "com/example/Main.java", "package com.example;\n"
                + "public class Main { public static class Addon extends com.codename1.extension.ExtensionApplication { } }");
        ExtensionUsage u = ExtensionUsage.scan(new JavaScriptBuilder(), nested);
        assertEquals("com.example.Main$Addon", u.applicationClass);
        assertEquals("com.example.Main.Addon", u.applicationSourceName);
        // A top-level class whose name holds a dollar keeps it.
        File dollar = compile(new File(dir, "d"),
                "com/example/Notes$Addon.java", "package com.example;\n"
                + "public class Notes$Addon extends com.codename1.extension.ExtensionApplication { }");
        assertEquals("com.example.Notes$Addon", ExtensionUsage.scan(new JavaScriptBuilder(), dollar).applicationSourceName);
    }

    @Test
    void frameworkCallsAndTextDoNotCount(@TempDir File dir) throws Exception {
        File classes = compile(dir,
                "com/codename1/extension/Helper.java", "package com.codename1.extension;\n"
                + "class Helper { void go() { Extension.setAlarm(\"a\", 1, 0); Object p = new Page(); } }",
                "com/example/Main.java", "package com.example;\n"
                + "public class Main { String help = \"com/codename1/extension/BrowserExtension\"; }");
        ExtensionUsage u = ExtensionUsage.scan(new JavaScriptBuilder(), classes);
        assertFalse(u.usesBrowserExtension, "a string that spells the name is not a use");
        assertFalse(u.usesPage);
        assertTrue(u.permissions.isEmpty(), u.permissions.toString());
    }

    @Test
    void versionedCopiesAreNotSecondApplications(@TempDir File dir) throws Exception {
        File classes = compile(dir,
                "com/example/A.java", "package com.example; public class A extends com.codename1.extension.ExtensionApplication {}");
        File versioned = new File(classes, "META-INF/versions/11/com/example/A.class");
        versioned.getParentFile().mkdirs();
        Files.copy(new File(classes, "com/example/A.class").toPath(), versioned.toPath());
        assertEquals("com.example.A", ExtensionUsage.scan(new JavaScriptBuilder(), classes).applicationClass);
    }

    @Test
    void rejectsBadCommands() {
        for (String bad : new String[]{"x:Shift+Y", "x:Ctrl+Shift+Alt+Y", "_x:Ctrl+Y",
                "a:Ctrl+A,b:Ctrl+B,c:Ctrl+C,d:Ctrl+D,e:Ctrl+E"}) {
            BuildRequest r = new BuildRequest();
            r.putArgument("javascript.extension.commands", bad);
            assertThrows(IOException.class, () -> JavaScriptExtension.commands(r), bad);
        }
    }

    @Test
    void commandsWithoutShortcutsAreNotLimited() throws Exception {
        BuildRequest r = new BuildRequest();
        r.putArgument("javascript.extension.commands", "a,b,c,d,e:Ctrl+E");
        assertEquals(5, JavaScriptExtension.commands(r).size());
        // Command and MacCtrl exist only on a Mac: the Mac gets them, everyone else Ctrl.
        r.putArgument("javascript.extension.commands", "a:MacCtrl+Y,b:Ctrl+Y");
        Map<String, Object> mac = JavaScriptExtension.commands(r);
        assertEquals("{default=Ctrl+Y, mac=MacCtrl+Y}", String.valueOf(((Map<?, ?>) mac.get("a")).get("suggested_key")));
        assertEquals("{default=Ctrl+Y}", String.valueOf(((Map<?, ?>) mac.get("b")).get("suggested_key")));
    }

    @Test
    void externalizesInlineScripts(@TempDir File dir) throws Exception {
        String html = ExtensionPages.externalize("<p><script>a()</script><script src=\"x.js\"></script>"
                + "<script>\nb()\n</script>", dir);
        assertEquals("<p><script src=\"inline-1.js\"></script><script src=\"x.js\"></script>"
                + "<script src=\"inline-2.js\"></script>", html);
        assertEquals("\nb()\n", new String(Files.readAllBytes(new File(dir, "inline-2.js").toPath()),
                StandardCharsets.UTF_8));
    }
}
