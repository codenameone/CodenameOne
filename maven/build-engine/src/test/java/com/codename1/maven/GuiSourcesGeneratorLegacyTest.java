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

import com.codename1.build.SystemStreamLog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// `generate-gui-sources` leaves the GUI Builder's forms to the GUI Builder:
/// the build client's legacy generator fails the build on a form whose Java
/// carries the new `// <gui-builder-generated>` markers instead of its own.
class GuiSourcesGeneratorLegacyTest {

    @TempDir
    Path dir;

    private static final String GUI = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<component type=\"Form\" layout=\"FlowLayout\" title=\"%s\" name=\"%s\">\n"
            + "    <component type=\"Label\" name=\"hello\" text=\"Hello\" />\n"
            + "</component>\n";

    private static String legacyJava(String name) {
        return "package com.example;\n"
                + "public class " + name + " extends com.codename1.ui.Form {\n"
                + "    public " + name + "(com.codename1.ui.util.Resources resourceObjectInstance) {\n"
                + "        initGuiBuilderComponents(resourceObjectInstance);\n"
                + "    }\n"
                + "//-- DON'T EDIT BELOW THIS LINE!!!\n"
                + "    private void initGuiBuilderComponents(com.codename1.ui.util.Resources resourceObjectInstance) {\n"
                + "    }\n"
                + "//-- DON'T EDIT ABOVE THIS LINE!!!\n"
                + "}\n";
    }

    private static String guiBuilderJava(String name) {
        return "// <gui-builder-generated>\n"
                + "package com.example;\n"
                + "public class " + name + " extends com.codename1.ui.Form {\n"
                + "// </gui-builder-generated>\n"
                + "    // <gui-builder-user-code>\n"
                + "    // </gui-builder-user-code>\n"
                + "// <gui-builder-generated>\n"
                + "}\n"
                + "// </gui-builder-generated>\n";
    }

    private File src() {
        return dir.resolve("src/main/java").toFile();
    }

    private File gui() {
        return dir.resolve("src/main/guibuilder").toFile();
    }

    private void form(String name, String java) throws IOException {
        Path g = gui().toPath().resolve("com/example/" + name + ".gui");
        Files.createDirectories(g.getParent());
        Files.write(g, String.format(GUI, name, name).getBytes(StandardCharsets.UTF_8));
        if (java != null) {
            Path j = src().toPath().resolve("com/example/" + name + ".java");
            Files.createDirectories(j.getParent());
            Files.write(j, java.getBytes(StandardCharsets.UTF_8));
        }
    }

    private String java(String name) throws IOException {
        return new String(Files.readAllBytes(src().toPath().resolve("com/example/" + name + ".java")),
                StandardCharsets.UTF_8);
    }

    private GuiSourcesGenerator generator() {
        return new GuiSourcesGenerator(new SystemStreamLog(), dir.toFile(), dir.resolve("rad").toFile(),
                dir.resolve("rad-out").toFile(), dir.resolve("gen").toFile());
    }

    /// The build client checked into this repository; the plugin uses the
    /// copy under `~/.codenameone`, which is the same file.
    private static File buildClient() {
        File jar = new File("../CodeNameOneBuildClient.jar");
        assumeTrue(jar.isFile(), "the build client jar is not next to this module");
        return jar;
    }

    @Test
    void onlyFormsWhoseJavaCarriesTheGuiBuilderMarkerAreTheGuiBuilders() throws Exception {
        form("Legacy", legacyJava("Legacy"));
        form("Modern", guiBuilderJava("Modern"));
        form("NoJavaYet", null);
        form("MarkerInAString", legacyJava("MarkerInAString").replace("}\n",
                "    String s = \"// <gui-builder-generated>\";\n}\n"));
        assertEquals(Collections.singletonList("com/example/Modern.gui"),
                GuiSourcesGenerator.guiBuilderForms(src(), gui()));
        assertEquals(Collections.emptyList(),
                GuiSourcesGenerator.guiBuilderForms(src(), dir.resolve("missing").toFile()));
    }

    @Test
    void theLegacyCopyLeavesOutTheGuiBuildersFormsAndKeepsModificationTimes() throws Exception {
        form("Legacy", legacyJava("Legacy"));
        form("Modern", guiBuilderJava("Modern"));
        Path legacy = gui().toPath().resolve("com/example/Legacy.gui");
        legacy.toFile().setLastModified(1_600_000_000_000L);
        File copy = dir.resolve("copy").toFile();
        assertEquals(1, GuiSourcesGenerator.copyLegacyForms(gui(), copy,
                Collections.singleton("com/example/Modern.gui")));
        Path copied = copy.toPath().resolve("com/example/Legacy.gui");
        assertTrue(Files.isRegularFile(copied));
        assertEquals(1_600_000_000_000L, copied.toFile().lastModified());
        assertTrue(!Files.exists(copy.toPath().resolve("com/example/Modern.gui")));
    }

    @Test
    void aGuiBuilderFormNoLongerFailsTheBuildAndIsLeftAsItWas() throws Exception {
        File jar = buildClient();
        form("OnlyModern", guiBuilderJava("OnlyModern"));
        generator().generateLegacyGui(jar, src(), gui());
        assertEquals(guiBuilderJava("OnlyModern"), java("OnlyModern"));
    }

    @Test
    void aLegacyProjectIsGeneratedDespiteTheCssCompilersOlderModelClasses() throws Exception {
        // This module's class path carries the CSS compiler's copy of
        // com.codename1.ui.util.xml.comps, as the plugin's does.
        File jar = buildClient();
        String name = "Legacy" + Long.toHexString(System.nanoTime());   // the build client caches by file name
        form(name, legacyJava(name));
        generator().generateLegacyGui(jar, src(), gui());
        assertTrue(java(name).contains("gui_hello.setText(\"Hello\");"), java(name));
    }

    @Test
    void legacyFormsAreStillGeneratedBesideGuiBuilderForms() throws Exception {
        File jar = buildClient();
        String name = "Mixed" + Long.toHexString(System.nanoTime());   // the build client caches by file name
        form(name, legacyJava(name));
        form("MixedModern", guiBuilderJava("MixedModern"));
        generator().generateLegacyGui(jar, src(), gui());
        assertEquals(guiBuilderJava("MixedModern"), java("MixedModern"));
        String legacy = java(name);
        assertTrue(legacy.contains("//-- DON'T EDIT BELOW THIS LINE!!!"), legacy);
        assertTrue(legacy.contains("gui_hello.setText(\"Hello\");"), legacy);
    }
}
