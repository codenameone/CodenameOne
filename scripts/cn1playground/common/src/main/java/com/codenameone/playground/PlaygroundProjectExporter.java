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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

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
    private static final String CN1_PLUGIN_VERSION = "7.0.291";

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
        putText(entries, "common/codenameone_settings.properties", codenameOneSettings(model.appName));
        putText(entries, "common/src/main/css/theme.css", themeCss(model.css));
        putText(entries, "common/src/main/java/" + TEMPLATE_PACKAGE_PATH + "/" + TEMPLATE_APP_NAME + ".java", model.source);
        addHelpers(entries, "common/src/main/java/", model.source);
        if (model.programClass != null) {
            putText(entries, "common/src/main/java/" + TEMPLATE_PACKAGE_PATH + "/" + model.programClass + ".java",
                    model.programSource);
            addHelpers(entries, "common/src/main/java/", model.programSource);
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
                + "    pip install codenameone\n"
                + "    cn1 run\n\n"
                + "`cn1 build ios`, `cn1 build android` and the other targets build it for devices.\n"
                + "The guide is at https://www.codenameone.com/developer-guide/\n");
        return files;
    }

    /// The preview shows a form or component that was only assigned to a variable, or
    /// returned by `start()`. An application shows nothing by itself, so a program that
    /// does not call `show()` gets that rule as code of its own.
    private static String pythonMain(String script) {
        boolean start = false;
        boolean inStart = false;
        for (String line : Util.split(script, "\n")) {
            boolean topLevel = line.length() > 0 && !Character.isWhitespace(line.charAt(0)) && line.charAt(0) != '#';
            if (topLevel) {
                inStart = line.startsWith("def start(");
                start |= inStart;
            }
            if ((topLevel || inStart) && line.trim().endsWith(".show()")) {
                return script;
            }
        }
        StringBuilder out = new StringBuilder(script);
        if (!script.endsWith("\n")) {
            out.append('\n');
        }
        out.append("\n\ndef show_first(values):\n"
                + "    \"\"\"Shows the form, or the first component, among the values, unless one is showing.\"\"\"\n"
                + "    from java.com.codename1.ui import Component, Display, Form\n"
                + "    from java.com.codename1.ui.layouts import BorderLayout\n"
                + "    if Display.getInstance().getCurrent() is not None:\n"
                + "        return\n"
                + "    for value in values:\n"
                + "        if isinstance(value, Form):\n"
                + "            value.show()\n"
                + "            return\n"
                + "    for value in values:\n"
                + "        if isinstance(value, Component):\n"
                + "            value.remove()\n"
                + "            form = Form(\"" + FALLBACK_APP_NAME + "\", BorderLayout())\n"
                + "            form.add(BorderLayout.CENTER, value)\n"
                + "            form.show()\n"
                + "            return\n\n\n");
        if (start) {
            out.append("start_program = start\n\n\n"
                    + "def start():\n"
                    + "    show_first([start_program(), *globals().values()])\n");
        } else {
            out.append("show_first(list(globals().values()))\n");
        }
        return out.toString();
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

    private String codenameOneSettings(String appName) {
        return "codename1.arg.java.version=17\n"
                + "codename1.arg.nativeTheme=modern\n"
                + "codename1.arg.ios.themeMode=modern\n"
                + "codename1.arg.ios.themeGeneration=27\n"
                + "codename1.arg.and.themeMode=modern\n"
                + "codename1.mainName=" + appName + "\n"
                + "codename1.packageName=" + PACKAGE_NAME + "\n"
                + "codename1.displayName=" + appName + "\n"
                + "codename1.theme=basic\n";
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
        /** The script's own class, which the main class starts; null when the script is not one. */
        String programClass;
        String programSource;

        private ExportModel(String appName, String mainClassName, String source, String css) {
            this.appName = appName;
            this.mainClassName = mainClassName;
            this.source = source;
            this.css = css == null ? "" : css;
        }

        static ExportModel fromScript(String script, String css) throws IOException {
            String safeScript = logToConsole(script == null ? "" : script);
            String lifecycleClassName = findLifecycleClassName(safeScript);
            if (lifecycleClassName != null) {
                String source = PlaygroundRunner.addMissingImports(lifecycleClassName,
                        normalizeLifecycleSource(safeScript));
                return new ExportModel(lifecycleClassName, lifecycleClassName, source, css);
            }
            String startClass = findStartClassName(safeScript);
            if (startClass != null) {
                String launcher = "package " + PACKAGE_NAME + ";\n\n"
                        + "import com.codename1.system.Lifecycle;\n\n"
                        + "public class " + FALLBACK_APP_NAME + " extends Lifecycle {\n"
                        + "    private final " + startClass + " program = new " + startClass + "();\n\n"
                        + "    @Override\n"
                        + "    public void runApp() {\n"
                        + (findMethod(stripCommentsAndStrings(safeScript), "init", "Object") ? "        program.init(null);\n" : "")
                        + "        program.start();\n"
                        + "    }\n"
                        + "}\n";
                ExportModel model = new ExportModel(FALLBACK_APP_NAME, FALLBACK_APP_NAME, launcher, css);
                model.programClass = startClass;
                model.programSource = PlaygroundRunner.addMissingImports(startClass, normalizeLifecycleSource(safeScript));
                return model;
            }
            String source = PlaygroundRunner.addMissingImports(FALLBACK_APP_NAME,
                    buildSnippetLifecycle(safeScript));
            return new ExportModel(FALLBACK_APP_NAME, FALLBACK_APP_NAME, source, css);
        }

        /// `ctx` is the Playground's; what a script logs through it goes to the application's log.
        private static String logToConsole(String source) {
            StringBuilder out = new StringBuilder();
            int from = 0;
            for (int at = indexOfWord(source, "ctx", 0); at >= 0; at = indexOfWord(source, "ctx", at + 3)) {
                if (source.startsWith(".log(", at + 3) && !source.startsWith("ctx.log(\"Preview built", at)) {
                    out.append(source.substring(from, at)).append("com.codename1.io.Log.p");
                    from = at + "ctx.log".length();
                }
            }
            return out.append(source.substring(from)).toString();
        }

        /// The class of a script that is nothing but classes, one of them with a
        /// `void start()`: the public one, else the first.
        private static String findStartClassName(String source) {
            String cleaned = stripCommentsAndStrings(source);
            StringBuilder body = new StringBuilder();
            for (String line : Util.split(cleaned, "\n")) {
                String trimmed = line.trim();
                if (!trimmed.startsWith("import ") && !trimmed.startsWith("package ")) {
                    body.append(trimmed).append('\n');
                }
            }
            String classes = body.toString().trim();
            if (!classes.startsWith("public class ") && !classes.startsWith("class ") && !classes.startsWith("final class ")
                    || indexOfWord(classes, "void start", 0) < 0) {
                return null;
            }
            int publicClass = classes.indexOf("public class ");
            int name = publicClass >= 0 ? publicClass + "public class ".length() : indexOfWord(classes, "class", 0) + 6;
            String found = readIdentifier(classes, skipWhitespace(classes, name));
            return FALLBACK_APP_NAME.equals(found) ? null : found;
        }

        private static boolean findMethod(String cleaned, String name, String parameter) {
            int at = indexOfWord(cleaned, "void " + name, 0);
            return at >= 0 && cleaned.substring(at).startsWith("void " + name + "(" + parameter + " ");
        }

        private static String findLifecycleClassName(String source) {
            if (source == null || source.length() == 0) {
                return null;
            }
            String cleaned = stripCommentsAndStrings(source);
            int from = 0;
            while (from < cleaned.length()) {
                int classPos = indexOfWord(cleaned, "class", from);
                if (classPos < 0) {
                    return null;
                }
                int namePos = skipWhitespace(cleaned, classPos + 5);
                String className = readIdentifier(cleaned, namePos);
                if (className == null) {
                    from = classPos + 5;
                    continue;
                }
                int afterName = namePos + className.length();
                int extendsPos = indexOfWord(cleaned, "extends", afterName);
                if (extendsPos < 0) {
                    return null;
                }
                int bodyPos = cleaned.indexOf('{', afterName);
                if (bodyPos >= 0 && extendsPos > bodyPos) {
                    from = bodyPos + 1;
                    continue;
                }
                int parentPos = skipWhitespace(cleaned, extendsPos + 7);
                String parent = readIdentifier(cleaned, parentPos);
                if ("Lifecycle".equals(parent)) {
                    return className;
                }
                from = afterName;
            }
            return null;
        }

        private static int skipWhitespace(String text, int index) {
            int out = index;
            while (out < text.length() && Character.isWhitespace(text.charAt(out))) {
                out++;
            }
            return out;
        }

        private static int indexOfWord(String text, String word, int from) {
            int pos = text.indexOf(word, from);
            while (pos >= 0) {
                int before = pos - 1;
                int after = pos + word.length();
                boolean leftOk = before < 0 || !isIdentifierPart(text.charAt(before));
                boolean rightOk = after >= text.length() || !isIdentifierPart(text.charAt(after));
                if (leftOk && rightOk) {
                    return pos;
                }
                pos = text.indexOf(word, pos + 1);
            }
            return -1;
        }

        private static String readIdentifier(String text, int from) {
            if (from < 0 || from >= text.length()) {
                return null;
            }
            char first = text.charAt(from);
            if (!isIdentifierStart(first)) {
                return null;
            }
            int end = from + 1;
            while (end < text.length() && isIdentifierPart(text.charAt(end))) {
                end++;
            }
            return text.substring(from, end);
        }

        private static boolean isIdentifierStart(char ch) {
            return isAsciiLetter(ch) || ch == '_' || ch == '$';
        }

        private static boolean isIdentifierPart(char ch) {
            return isAsciiLetter(ch) || isAsciiDigit(ch) || ch == '_' || ch == '$';
        }

        private static boolean isAsciiLetter(char ch) {
            return (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z');
        }

        private static boolean isAsciiDigit(char ch) {
            return ch >= '0' && ch <= '9';
        }

        private static String stripCommentsAndStrings(String source) {
            StringBuilder out = new StringBuilder(source.length());
            int i = 0;
            while (i < source.length()) {
                char ch = source.charAt(i);
                if (ch == '"' || ch == '\'') {
                    i = skipQuoted(source, i);
                    out.append(' ');
                    continue;
                }
                if (ch == '/' && i + 1 < source.length()) {
                    char next = source.charAt(i + 1);
                    if (next == '/') {
                        i = skipLineComment(source, i + 2);
                        out.append('\n');
                        continue;
                    }
                    if (next == '*') {
                        i = skipBlockComment(source, i + 2);
                        out.append(' ');
                        continue;
                    }
                }
                out.append(ch);
                i++;
            }
            return out.toString();
        }

        private static int skipQuoted(String text, int startQuote) {
            char quote = text.charAt(startQuote);
            int i = startQuote + 1;
            while (i < text.length()) {
                char ch = text.charAt(i);
                if (ch == '\\') {
                    i += 2;
                    continue;
                }
                if (ch == quote) {
                    return i + 1;
                }
                i++;
            }
            return text.length();
        }

        private static int skipLineComment(String text, int from) {
            int i = from;
            while (i < text.length()) {
                char ch = text.charAt(i);
                if (ch == '\n' || ch == '\r') {
                    return i;
                }
                i++;
            }
            return text.length();
        }

        private static int skipBlockComment(String text, int from) {
            int i = from;
            while (i + 1 < text.length()) {
                if (text.charAt(i) == '*' && text.charAt(i + 1) == '/') {
                    return i + 2;
                }
                i++;
            }
            return text.length();
        }

        private static String normalizeLifecycleSource(String script) {
            String withoutPackage = removePackageDeclaration(script).trim();
            return "package " + PACKAGE_NAME + ";\n\n" + withoutPackage + "\n";
        }

        private static String buildSnippetLifecycle(String script) {
            Set<String> imports = new LinkedHashSet<String>();
            StringBuilder body = new StringBuilder();
            String detectedFormVar = null;
            String detectedContainerVar = null;
            String[] lines = Util.split(script, "\n");
            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.startsWith("import ")) {
                    imports.add(trimmed.endsWith(";") ? trimmed : trimmed + ";");
                    continue;
                }
                if (trimmed.startsWith("package ")) {
                    continue;
                }
                // Skip a bare trailing component-identifier line - the playground
                // runner accepts that as the implicit return value, but the
                // generated Lifecycle source has no use for it (it shows the
                // detected Form / wraps the detected Container instead).
                if ("root;".equals(trimmed)
                        || "form;".equals(trimmed)
                        || "ctx.log(\"Preview built successfully\");".equals(trimmed)) {
                    continue;
                }
                String formVar = detectDeclaredVariableName(trimmed, "Form");
                if (formVar == null) {
                    formVar = detectDeclaredVariableName(trimmed, "com.codename1.ui.Form");
                }
                if (formVar != null) {
                    detectedFormVar = formVar;
                }
                String containerVar = detectDeclaredVariableName(trimmed, "Container");
                if (containerVar == null) {
                    containerVar = detectDeclaredVariableName(trimmed, "com.codename1.ui.Container");
                }
                if (containerVar != null) {
                    detectedContainerVar = containerVar;
                }
                body.append("        ").append(line).append('\n');
            }
            StringBuilder out = new StringBuilder();
            out.append("package ").append(PACKAGE_NAME).append(";\n\n");
            out.append("import com.codename1.system.Lifecycle;\n");
            for (String importLine : imports) {
                out.append(importLine).append('\n');
            }
            out.append("\npublic class ").append(FALLBACK_APP_NAME).append(" extends Lifecycle {\n");
            out.append("    @Override\n");
            out.append("    public void runApp() {\n");
            if (body.length() == 0) {
                out.append("        // Add snippet code here.\n");
            } else {
                out.append(body);
            }
            out.append("\n");
            if (detectedFormVar != null) {
                out.append("        ").append(detectedFormVar).append(".show();\n");
            } else if (detectedContainerVar != null) {
                out.append("        if (").append(detectedContainerVar).append(" != null) {\n")
                    .append("            com.codename1.ui.Form playgroundForm = new com.codename1.ui.Form(\"Playground Snippet\", new com.codename1.ui.layouts.BorderLayout());\n")
                    .append("            playgroundForm.add(com.codename1.ui.layouts.BorderLayout.CENTER, ").append(detectedContainerVar).append(");\n")
                    .append("            playgroundForm.show();\n")
                    .append("        }\n");
            } else {
                out.append("        // No top-level Form/Container variable was detected. Show a Form here.\n");
            }
            out.append("    }\n");
            out.append("}\n");
            return out.toString();
        }

        private static String detectDeclaredVariableName(String line, String typeName) {
            String normalized = line;
            if (normalized.startsWith("final ")) {
                normalized = normalized.substring("final ".length()).trim();
            }
            String prefix = typeName + " ";
            if (!normalized.startsWith(prefix)) {
                return null;
            }
            int eq = normalized.indexOf('=');
            if (eq < 0) {
                return null;
            }
            String name = normalized.substring(prefix.length(), eq).trim();
            if (name.length() == 0) {
                return null;
            }
            if (!isIdentifierStart(name.charAt(0))) {
                return null;
            }
            for (int i = 1; i < name.length(); i++) {
                if (!isIdentifierPart(name.charAt(i))) {
                    return null;
                }
            }
            return name;
        }

        private static String removePackageDeclaration(String source) {
            String[] lines = Util.split(source, "\n");
            StringBuilder out = new StringBuilder();
            for (String line : lines) {
                if (line.trim().startsWith("package ")) {
                    continue;
                }
                out.append(line).append('\n');
            }
            return out.toString();
        }
    }
}
