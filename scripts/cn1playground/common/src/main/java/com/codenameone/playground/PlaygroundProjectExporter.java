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
package com.codenameone.playground;

import com.codename1.components.ToastBar;
import com.codename1.io.Log;
import com.codename1.io.Util;
import com.codename1.util.StringUtil;
import net.sf.zipme.ZipEntry;
import net.sf.zipme.ZipInputStream;
import net.sf.zipme.ZipOutputStream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.codename1.ui.CN.execute;
import static com.codename1.ui.CN.getResourceAsStream;
import static com.codename1.ui.CN.openFileOutputStream;

final class PlaygroundProjectExporter {
    private static final String PACKAGE_NAME = "com.cn1.playground.snippet";
    private static final String FALLBACK_APP_NAME = "PlaygroundSnippet";
    private static final String FALLBACK_PROJECT_NAME = "playgroundsnippet";
    private static final String TEMPLATE_PACKAGE = "com.example.myapp";
    private static final String TEMPLATE_APP_NAME = "MyAppName";
    private static final String TEMPLATE_APP_NAME_LOWER = "myappname";
    private static final String TEMPLATE_PACKAGE_PATH = TEMPLATE_PACKAGE.replace('.', '/');
    private static final String CN1_PLUGIN_VERSION = "7.0.294";

    private static final String[] HELPERS = {"GameScripting", "GpuScripting"};

    void export(String script, PlaygroundLanguage language, String css) {
        try {
            ExportModel model = model(script, language, css);
            Map<String, byte[]> files = projectFiles(model, language);
            String filePath = model.appName.toLowerCase() + ".zip";
            try (OutputStream output = openFileOutputStream(filePath)) {
                writeEntries(output, files);
            }
            execute(filePath);
            ToastBar.showInfoMessage("Downloaded " + model.appName + ".zip");
        } catch (IOException ex) {
            Log.e(ex);
            ToastBar.showErrorMessage("Error creating project zip: " + ex.getMessage());
        }
    }

    /// The files of the project a download holds, by path.
    Map<String, byte[]> projectFiles(String script, PlaygroundLanguage language, String css) throws IOException {
        return projectFiles(model(script, language, css), language);
    }

    private Map<String, byte[]> projectFiles(ExportModel model, PlaygroundLanguage language) throws IOException {
        return language == PlaygroundLanguage.PYTHON ? pythonProject(model) : javaProject(model);
    }

    private static ExportModel model(String script, PlaygroundLanguage language, String css) throws IOException {
        return language == PlaygroundLanguage.PYTHON
                ? new ExportModel(FALLBACK_APP_NAME, FALLBACK_APP_NAME, pythonMain(script), css)
                : ExportModel.fromScript(script, css);
    }

    private Map<String, byte[]> javaProject(ExportModel model) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<String, byte[]>();

        copyZipResource("/idea.zip", entries);
        copyZipResource("/common.zip", entries);

        putText(entries, ".gitignore", "**/target/\n.idea/\n*.iml\n.DS_Store\nThumbs.db\n");
        putText(entries, "README.md", readme(model.appName));
        putText(entries, "common/pom.xml", readResourceToString("/barebones-pom.xml"));
        putText(entries, "common/src/main/css/theme.css", themeCss(model.css));
        putText(entries, "common/src/main/java/" + TEMPLATE_PACKAGE_PATH + "/" + TEMPLATE_APP_NAME + ".java", model.source);
        addHelpers(entries, "common/src/main/java/", model.source);
        if (model.source.indexOf(PlaygroundJavaProgram.CONTEXT) >= 0) {
            putText(entries, "common/src/main/java/com/codenameone/playground/PlaygroundContext.java",
                    PlaygroundJavaProgram.CONTEXT_SOURCE);
        }

        Map<String, byte[]> files = new LinkedHashMap<String, byte[]>();
        for (Map.Entry<String, byte[]> fileEntry : entries.entrySet()) {
            String path = applyPathReplacements(fileEntry.getKey(), model);
            files.put(path, applyDataReplacements(path, fileEntry.getValue(), model));
        }
        return files;
    }

    /// The drawing helpers are the Playground's own classes: a program that uses one
    /// takes its source along.
    private void addHelpers(Map<String, byte[]> files, String sourceRoot, String source) throws IOException {
        for (String helper : HELPERS) {
            if (source.indexOf(helper) >= 0) {
                putText(files, sourceRoot + "com/codenameone/playground/" + helper + ".java",
                        readResourceToString("/" + helper + ".java.txt"));
            }
        }
    }

    private static void writeEntries(OutputStream out, Map<String, byte[]> files) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> file : files.entrySet()) {
                zos.putNextEntry(new ZipEntry(file.getKey()));
                zos.write(file.getValue());
                zos.closeEntry();
            }
        }
    }

    /// The project `cn1 new` creates (pyproject.toml, src/main.py, css/theme.css), with
    /// the program as its main module. The template's rules are the Initializr's: a
    /// `.txt` entry loses the suffix and has its placeholders filled.
    private Map<String, byte[]> pythonProject(ExportModel model) throws IOException {
        Map<String, byte[]> template = new LinkedHashMap<String, byte[]>();
        copyZipResource("/python-project.zip", template);
        Map<String, byte[]> files = new LinkedHashMap<String, byte[]>();
        for (Map.Entry<String, byte[]> e : template.entrySet()) {
            String name = e.getKey();
            byte[] data = e.getValue();
            if (name.endsWith(".txt")) {
                name = name.substring(0, name.length() - ".txt".length());
                String text = StringUtil.newString(data);
                text = StringUtil.replaceAll(text, "__NAME__", FALLBACK_PROJECT_NAME);
                text = StringUtil.replaceAll(text, "__PACKAGE__", PACKAGE_NAME);
                text = StringUtil.replaceAll(text, "__DISPLAY_NAME__", model.appName);
                data = text.getBytes("UTF-8");
            }
            if ("gitignore".equals(name)) {
                name = ".gitignore";
            }
            files.put(name, data);
        }
        putText(files, "src/main.py", model.source);
        addHelpers(files, "java/", model.source);
        if (model.css.trim().length() > 0) {
            putText(files, "css/theme.css", StringUtil.newString(files.get("css/theme.css"))
                    + "\n/* Playground CSS */\n" + model.css + "\n");
        }
        putText(files, "README.md", "# " + model.appName + "\n\n"
                + "A Codename One app written in Python. You need Python 3.9 or newer.\n\n"
                + "    pip install -U codenameone\n"
                + "    cn1 run\n\n"
                + "`cn1 build ios`, `cn1 build android` and the other targets build it for devices.\n"
                + "The guide is at https://www.codenameone.com/developer-guide/\n");
        return files;
    }

    /// The preview shows a form or component that was only assigned to a variable, or
    /// returned by `start()`. An application shows nothing by itself, so a program that
    /// does not call `show()` gets that rule as code of its own.
    private static String pythonMain(String script) {
        List<PlaygroundPythonCode.Line> lines = PlaygroundPythonCode.lines(script);
        // The start() of the module, and whether something else may be called that.
        PlaygroundPythonCode.Line start = null;
        boolean startAssigned = false;
        for (PlaygroundPythonCode.Line line : lines) {
            if (line.scope == null) {
                if (line.indent == 0 && line.defines("start")) {
                    start = line;
                }
                startAssigned |= line.defines("start") && line.indent > 0 || line.mayAssign("start");
            }
            startAssigned |= line.declares("global", "start");
        }
        if (startAssigned) {
            start = null;
        }
        if (!startAssigned && showsForm(lines, start)) {
            return script;
        }
        StringBuilder out = new StringBuilder(script);
        if (!script.endsWith("\n")) {
            out.append('\n');
        }
        String showFirst = unused("show_first", script);
        String startProgram = unused("start_program", script);
        // A program may have a list, an isinstance or a globals of its own.
        String builtins = "";
        for (PlaygroundPythonCode.Line line : lines) {
            for (String name : new String[] {"isinstance", "callable"}) {
                if (PlaygroundJavaProgram.indexOfWord(line.code, name, 0) >= 0) {
                    builtins = unused("builtins", script);
                }
            }
        }
        if (builtins.length() > 0) {
            out.append("\n\nimport builtins").append("builtins".equals(builtins) ? "" : " as " + builtins).append('\n');
            builtins += ".";
        }
        String globals = "globals()";
        for (PlaygroundPythonCode.Line line : lines) {
            if (PlaygroundJavaProgram.indexOfWord(line.code, "globals", 0) >= 0) {
                String sys = unused("sys", script);
                globals = sys + ".modules[__name__].__dict__";
                out.append("\n\nimport sys").append("sys".equals(sys) ? "" : " as " + sys).append('\n');
                break;
            }
        }
        // What start() returns is shown whatever it showed before, as in the preview: a
        // component of the form that is showing is taken out of it.
        out.append("\n\ndef " + showFirst + "(result=None):\n"
                + "    \"\"\"Shows the result, or else the program's first form or component unless one is showing.\"\"\"\n"
                + "    from java.com.codename1.ui import Component, Display, Form\n"
                + "    from java.com.codename1.ui.layouts import BorderLayout\n"
                + "    current = Display.getInstance().getCurrent()\n"
                + "    if current is not None and (not " + builtins + "isinstance(result, Component)\n"
                + "            or result.getComponentForm() == current\n"
                + "            and (" + builtins + "isinstance(result, Form) or result == current.getContentPane())):\n"
                + "        return\n"
                + "    values = [result] if " + builtins + "isinstance(result, Component) else [*" + globals + ".values()]\n"
                + "    for value in values:\n"
                + "        if " + builtins + "isinstance(value, Form):\n"
                + "            value.show()\n"
                + "            return\n"
                + "    for value in values:\n"
                + "        if " + builtins + "isinstance(value, Component):\n"
                + "            value.remove()\n"
                + "            form = Form(\"" + FALLBACK_APP_NAME + "\", BorderLayout())\n"
                + "            form.add(BorderLayout.CENTER, value)\n"
                + "            form.show()\n"
                + "            return\n\n\n");
        if (start != null || startAssigned) {
            out.append(start != null ? startProgram + " = start\n\n\n"
                    : startProgram + " = " + globals + ".get(\"start\")\n\n\n");
            // The application's call only: the program's own calls are for its own start().
            out.append("def start():\n"
                    + "    global start\n"
                    + "    start = " + startProgram + "\n"
                    + "    " + showFirst + "(" + startProgram + "()"
                    + (start != null ? "" : " if " + builtins + "callable(" + startProgram + ") else None") + ")\n");
        } else {
            out.append(showFirst + "()\n");
        }
        return out.toString();
    }

    /// Whether it is certain that the program shows the form the preview does: a variable
    /// that was given a new Form is shown by a statement nothing skips, and start(), which
    /// runs last and so decides where there is one, answers nothing else.
    private static boolean showsForm(List<PlaygroundPythonCode.Line> lines, PlaygroundPythonCode.Line start) {
        int bodyIndent = 0;
        PlaygroundPythonCode.Line last = null;
        List<String> forms = new ArrayList<String>();
        for (PlaygroundPythonCode.Line line : lines) {
            if (start != null && line.scope == start) {
                bodyIndent = last == null ? line.indent : bodyIndent;
                last = line;
            }
        }
        String shown = null;
        for (PlaygroundPythonCode.Line line : lines) {
            if (start != null && isInside(line, start) && PlaygroundJavaProgram.indexOfWord(line.code, "return", 0) >= 0
                    && !(line == last && line.indent == bodyIndent && shown != null
                    && ("return".equals(line.code) || "return None".equals(line.code) || line.code.equals("return " + shown)))) {
                return false;
            }
            if (line.scope != start) {
                continue;
            }
            for (int i = forms.size() - 1; i >= 0; i--) {
                if (line.mayAssign(forms.get(i))) {
                    if (forms.get(i).equals(shown)) {
                        return false;
                    }
                    forms.remove(i);
                }
            }
            if (line.indent != bodyIndent) {
                continue;
            }
            int is = line.code.indexOf('=');
            String name = is < 0 ? "" : line.code.substring(0, is).trim();
            if (name.length() > 0 && line.valueOf(name) > 0 && line.code.substring(is + 1).trim().startsWith("Form(")) {
                forms.add(name);
            } else if (line.code.endsWith(".show()")
                    && forms.contains(line.code.substring(0, line.code.length() - ".show()".length()))) {
                shown = line.code.substring(0, line.code.length() - ".show()".length());
            }
        }
        for (PlaygroundPythonCode.Line line : lines) {
            // A function that start() calls may give the variable another form to return.
            if (start != null && shown != null && line.scope != start
                    && (line.declares("nonlocal", shown) || line.declares("global", shown))) {
                return false;
            }
        }
        return shown != null;
    }

    private static boolean isInside(PlaygroundPythonCode.Line line, PlaygroundPythonCode.Line scope) {
        PlaygroundPythonCode.Line at = line.scope;
        while (at != null && at != scope) {
            at = at.scope;
        }
        return at != null;
    }

    /// The name, made longer until the program does not have it.
    private static String unused(String name, String script) {
        String out = name;
        while (script.indexOf(out) >= 0) {
            out += "_"; // NOPMD StringGrowthInLoop - adds _ until a name is free
        }
        return out;
    }

    private void copyZipResource(String resourcePath, Map<String, byte[]> entries) throws IOException {
        try (ZipInputStream zis = new ZipInputStream(getResourceAsStream(resourcePath))) {
            ZipEntry entry = zis.getNextEntry();
            while (entry != null) {
                // The backend module is for projects that asked the Initializr for a server.
                if (!entry.isDirectory() && !entry.getName().startsWith("backend/")) {
                    entries.put(entry.getName(), readToBytesNoClose(zis));
                }
                zis.closeEntry();
                entry = zis.getNextEntry();
            }
        }
    }

    private void putText(Map<String, byte[]> entries, String path, String text) throws IOException {
        entries.put(path, text.getBytes("UTF-8"));
    }

    private String applyPathReplacements(String path, ExportModel model) {
        String packagePath = PACKAGE_NAME.replace('.', '/');
        String replaced = path;
        replaced = StringUtil.replaceAll(replaced, TEMPLATE_PACKAGE_PATH, packagePath);
        replaced = StringUtil.replaceAll(replaced, TEMPLATE_APP_NAME, model.appName);
        replaced = StringUtil.replaceAll(replaced, TEMPLATE_APP_NAME_LOWER, model.appName.toLowerCase());
        return replaced;
    }

    private byte[] applyDataReplacements(String path, byte[] data, ExportModel model) throws IOException {
        if (!isTextFile(path)) {
            return data;
        }
        String content = StringUtil.newString(data);
        content = StringUtil.replaceAll(content, TEMPLATE_PACKAGE, PACKAGE_NAME);
        content = StringUtil.replaceAll(content, TEMPLATE_APP_NAME, model.appName);
        content = StringUtil.replaceAll(content, TEMPLATE_APP_NAME_LOWER, model.appName.toLowerCase());
        if ("pom.xml".equals(path)) {
            content = replaceTagValue(content, "cn1.plugin.version", CN1_PLUGIN_VERSION);
            content = replaceTagValue(content, "cn1.version", CN1_PLUGIN_VERSION);
        }
        if ("common/pom.xml".equals(path)) {
            content = StringUtil.replaceAll(content, "<source>1.8</source>", "<source>17</source>");
            content = StringUtil.replaceAll(content, "<target>1.8</target>", "<target>17</target>");
        }
        if (".idea/misc.xml".equals(path)) {
            content = removeXmlAttribute(content, "project-jdk-name");
            content = removeXmlAttribute(content, "project-jdk-type");
            content = setXmlAttribute(content, "languageLevel", "JDK_17");
        }
        if ("common/codenameone_settings.properties".equals(path)) {
            content = replaceProperty(content, "codename1.arg.java.version", "17");
        }
        if ("android/pom.xml".equals(path) || "ios/pom.xml".equals(path) || "javascript/pom.xml".equals(path)) {
            content = hardenPlatformModulePomAgainstDoubleJarAttach(content);
        }
        if ("javase/pom.xml".equals(path)) {
            content = normalizeJavasePom(content);
        }
        return content.getBytes("UTF-8");
    }

    private static boolean isTextFile(String path) {
        return path.endsWith(".xml")
                || path.endsWith(".properties")
                || path.endsWith(".java")
                || path.endsWith(".kt")
                || path.endsWith(".json")
                || path.endsWith(".launch")
                || path.endsWith(".css")
                || path.endsWith(".xsd")
                || path.endsWith(".md")
                || path.endsWith(".adoc")
                || path.endsWith(".bat")
                || path.endsWith(".cmd")
                || path.endsWith(".sh")
                || "mvnw".equals(path);
    }

    private static String replaceTagValue(String xml, String tagName, String value) {
        String open = "<" + tagName + ">";
        String close = "</" + tagName + ">";
        int start = xml.indexOf(open);
        if (start < 0) {
            return xml;
        }
        int valueStart = start + open.length();
        int end = xml.indexOf(close, valueStart);
        if (end < 0) {
            return xml;
        }
        return xml.substring(0, valueStart) + value + xml.substring(end);
    }

    private static String removeXmlAttribute(String xml, String attributeName) {
        String pattern = attributeName + "=\"";
        int pos = xml.indexOf(pattern);
        if (pos < 0) {
            return xml;
        }
        int valueStart = pos + pattern.length();
        int valueEnd = xml.indexOf('"', valueStart);
        if (valueEnd < 0) {
            return xml;
        }
        int removeStart = pos;
        while (removeStart > 0 && xml.charAt(removeStart - 1) == ' ') {
            removeStart--;
        }
        return xml.substring(0, removeStart) + xml.substring(valueEnd + 1);
    }

    private static String setXmlAttribute(String xml, String attributeName, String value) {
        String pattern = attributeName + "=\"";
        int pos = xml.indexOf(pattern);
        if (pos < 0) {
            return xml;
        }
        int valueStart = pos + pattern.length();
        int valueEnd = xml.indexOf('"', valueStart);
        if (valueEnd < 0) {
            return xml;
        }
        return xml.substring(0, valueStart) + value + xml.substring(valueEnd);
    }

    private static String replaceProperty(String content, String key, String value) {
        String linePrefix = key + "=";
        int start = content.indexOf(linePrefix);
        if (start < 0) {
            return content + "\n" + linePrefix + value;
        }
        int end = content.indexOf('\n', start);
        if (end < 0) {
            return content.substring(0, start) + linePrefix + value;
        }
        return content.substring(0, start) + linePrefix + value + content.substring(end);
    }

    private static String hardenPlatformModulePomAgainstDoubleJarAttach(String pom) {
        String pluginBlock =
                "<plugin>\n" +
                "                <groupId>org.apache.maven.plugins</groupId>\n" +
                "                <artifactId>maven-jar-plugin</artifactId>\n" +
                "                <version>3.4.1</version>\n" +
                "                <executions>\n" +
                "                    <execution>\n" +
                "                        <id>default-jar</id>\n" +
                "                        <phase>none</phase>\n" +
                "                    </execution>\n" +
                "                </executions>\n" +
                "            </plugin>\n";
        if (pom.indexOf("<artifactId>maven-jar-plugin</artifactId>") >= 0) {
            if (pom.indexOf("<id>default-jar</id>") >= 0 && pom.indexOf("<phase>none</phase>") >= 0) {
                return pom;
            }
            int pluginsTag = pom.indexOf("<plugins>\n");
            if (pluginsTag >= 0) {
                int firstPluginStart = pom.indexOf("<plugin>", pluginsTag);
                if (firstPluginStart >= 0) {
                    return pom.substring(0, firstPluginStart) + pluginBlock + pom.substring(firstPluginStart);
                }
            }
            return pom;
        }
        return StringUtil.replaceAll(pom,
                "<plugins>\n",
                "<plugins>\n" + pluginBlock);
    }

    private static String normalizeJavasePom(String pom) {
        pom = removeDependencyBlock(pom, "com.codenameone", "codenameone-core", "provided");
        pom = removeDependencyBlock(pom, "com.codenameone", "codenameone-javase", "provided");
        return pom;
    }

    private static String removeDependencyBlock(String xml, String groupId, String artifactId, String scope) {
        String block =
                "<dependency>\n" +
                "          <groupId>" + groupId + "</groupId>\n" +
                "          <artifactId>" + artifactId + "</artifactId>\n" +
                "          <scope>" + scope + "</scope>\n" +
                "      </dependency>\n";
        return StringUtil.replaceAll(xml, block, "");
    }

    private static String readResourceToString(String resourcePath) throws IOException {
        try (InputStream inputStream = getResourceAsStream(resourcePath)) {
            return StringUtil.newString(readToBytesNoClose(inputStream));
        }
    }

    private static byte[] readToBytesNoClose(InputStream is) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        Util.copyNoClose(is, bos, 8192);
        bos.close();
        return bos.toByteArray();
    }

    private String themeCss(String css) {
        String base = "#Constants {\n  includeNativeBool: true;\n}\n";
        if (css == null || css.trim().isEmpty()) {
            return base;
        }
        return base + "\n/* Playground CSS */\n" + css + "\n";
    }

    private String readme(String appName) {
        return "# Codename One Project\n\n"
                + "This is a multi-module Maven project for a Codename One app.\n"
                + "You can write the app in Java and/or Kotlin, and build for Android, iOS, desktop, and web.\n\n"
                + "## Getting Started\n\n"
                + "You selected a Java template. Start here:\n"
                + "https://shannah.github.io/cn1-maven-archetypes/cn1app-archetype-tutorial/getting-started.html\n\n"
                + "## IntelliJ Users\n\n"
                + "This project should work in IntelliJ out of the box.\n"
                + "You usually don't need to copy or tweak any project files.\n\n"
                + "## Help and Support\n\n"
                + "- Codename One website: https://www.codenameone.com\n"
                + "- Codename One GitHub: https://github.com/codenameone/CodenameOne\n";
    }

    private static final class ExportModel {
        final String appName;
        final String mainClassName;
        /** The main class, or the main module. */
        final String source;
        final String css;

        private ExportModel(String appName, String mainClassName, String source, String css) {
            this.appName = appName;
            this.mainClassName = mainClassName;
            this.source = source;
            this.css = css == null ? "" : css;
        }

        static ExportModel fromScript(String script, String css) throws IOException {
            PlaygroundJavaProgram program = PlaygroundJavaProgram.of(script == null ? "" : script, PACKAGE_NAME,
                    FALLBACK_APP_NAME);
            return new ExportModel(program.mainClass, program.mainClass, program.source, css);
        }
    }
}
