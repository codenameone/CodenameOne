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
package com.codename1.doclet.hugo;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.tools.DocumentationTool;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The Python reference: the client sources rendered as Python code calls them.
 * Every type reference carries Python's spelling, a member row says it is
 * Python so the template writes {@code def name(self, x: int) -> str}, and a
 * type page carries the line that imports it.
 */
class HugoDocletPythonTest {

    @TempDir
    static Path workspace;

    private static Path out;
    private static Path index;

    @BeforeAll
    static void generate() throws IOException {
        Path src = workspace.resolve("src");
        write(src, "p/Listener.java",
                "package p;",
                "/// Called back with a value.",
                "public interface Listener {",
                "    /// Receives it.",
                "    void on(String value);",
                "}");
        write(src, "p/Widget.java",
                "package p;",
                "import java.util.List;",
                "import java.util.Map;",
                "/// A widget.",
                "public class Widget {",
                "    /// The default width.",
                "    public static final int WIDTH = 4;",
                "    /// Makes one.",
                "    public Widget(String name) {}",
                "    /// Measures it.",
                "    public double measure(long a, boolean b, byte[] data) { return 0; }",
                "    /// Lists names.",
                "    public List<String> names(Map<String, Integer> counts) { return null; }",
                "    /// Listens.",
                "    public void listen(Listener l) {}",
                "    /// A factory.",
                "    public static Widget create() { return null; }",
                "    /// Nested.",
                "    public static class Part {}",
                "}");
        write(src, "p/package-info.java",
                "/// Widgets.",
                "package p;");
        out = workspace.resolve("out");
        index = workspace.resolve("python-search.json");
        DocumentationTool tool = ToolProvider.getSystemDocumentationTool();
        try (StandardJavaFileManager manager = tool.getStandardFileManager(null, null, null)) {
            List<Path> paths = new ArrayList<>();
            for (String file : List.of("p/Listener.java", "p/Widget.java", "p/package-info.java")) {
                paths.add(src.resolve(file));
            }
            Iterable<? extends JavaFileObject> units = manager.getJavaFileObjectsFromPaths(paths);
            List<String> options = List.of("-d", out.toString(), "--search-index", index.toString(),
                    "-sourcepath", src.toString(), "-protected", "-quiet",
                    "--audience", "python", "--url-root", "/python/api/");
            assertTrue(tool.getTask(null, manager, null, HugoDoclet.class, options, units).call(),
                    "the doclet run failed");
        }
    }

    private static void write(Path root, String relative, String... lines) throws IOException {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
    }

    private static String page(String relative) throws IOException {
        return Files.readString(out.resolve(relative), StandardCharsets.UTF_8);
    }

    @Test
    void spellsEveryTypeAsPythonSeesIt() throws IOException {
        String widget = page("p/Widget.md");
        assertTrue(widget.contains("\"label\": \"float\""), widget);
        assertTrue(widget.contains("\"label\": \"int\""), widget);
        assertTrue(widget.contains("\"label\": \"bool\""), widget);
        assertTrue(widget.contains("\"label\": \"bytes\""), widget);
        assertTrue(widget.contains("\"label\": \"list[str]\""), widget);
        assertTrue(widget.contains("\"label\": \"dict[str, int]\""), widget);
        assertTrue(widget.contains("\"label\": \"None\""), widget);
        assertFalse(widget.contains("\"label\": \"String\""), widget);
        assertFalse(widget.contains("\"label\": \"double\""), widget);
    }

    @Test
    void aSingleMethodInterfaceAlsoTakesAFunction() throws IOException {
        assertTrue(page("p/Widget.md").contains("\"label\": \"Listener | Callable\""));
    }

    @Test
    void marksRowsPythonAndStaticMethodsAsStaticmethod() throws IOException {
        String widget = page("p/Widget.md");
        assertTrue(widget.contains("\"python\": true"), widget);
        assertTrue(widget.contains("\"modifiers\": \"@staticmethod\""), widget);
        assertFalse(widget.contains("\"modifiers\": \"public"), widget);
    }

    @Test
    void aTypePageCarriesItsImportAndANestedTypeImportsItsOuterOne() throws IOException {
        assertTrue(page("p/Widget.md").contains("\"pyImport\": \"from java.p import Widget\""));
        assertTrue(page("p/Widget.Part.md").contains("\"pyImport\": \"from java.p import Widget\""));
    }

    @Test
    void pagesAndIndexAreLabelledPythonUnderTheirOwnRoot() throws IOException {
        String widget = page("p/Widget.md");
        assertTrue(widget.contains("\"audience\": \"python\""), widget);
        assertTrue(widget.contains("\"url\": \"/python/api/p/Widget/\""), widget);
        String search = Files.readString(index, StandardCharsets.UTF_8);
        assertTrue(search.contains("\"audience\":\"python\""), search);
    }
}
