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
package com.codename1.initializr.model;

/// Names a new project's main class and package cannot take.
///
/// A name that only looks right gives a project whose first build fails. The words a
/// language reserves are refused here as the name is typed, by the page and by the agent
/// CLI (`cn1-create.jar`) alike. The main class is a Java class in every language, a
/// Python project's included; a Kotlin project also writes both names into a `.kt` file.
///
/// A name the template's own code already uses (`Form` beside `import com.codename1.ui.*`,
/// `Log` beside `import com.codename1.io.Log`, a class of the template's package) depends
/// on the template, so the generator refuses it while it reads the template's sources,
/// with [#usesName(String, String)].
public final class ProjectNames {
    /// The Java keywords and literals: no class or package may be named after one.
    private static final String[] JAVA_RESERVED = {
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
        "continue", "default", "do", "double", "else", "enum", "extends", "false", "final", "finally",
        "float", "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long",
        "native", "new", "null", "package", "private", "protected", "public", "return", "short",
        "static", "strictfp", "super", "switch", "synchronized", "this", "throw", "throws",
        "transient", "true", "try", "void", "volatile", "while"
    };

    /// Names Java 10 and later refuse for a type, though a package may use them.
    private static final String[] JAVA_RESTRICTED_TYPE_NAMES = {"var", "yield", "record", "sealed", "permits"};

    /// Kotlin's hard keywords that Java does not reserve.
    private static final String[] KOTLIN_KEYWORDS = {
        "as", "fun", "in", "is", "object", "typealias", "typeof", "val", "var", "when"
    };

    private ProjectNames() {
    }

    /// Whether `word` is a Java keyword or literal. Case matters: `Int` is free.
    public static boolean isJavaReservedWord(String word) {
        return contains(JAVA_RESERVED, word);
    }

    /// The language that refuses `name` as the main class, `"Java"` or `"Kotlin"`, or
    /// null when neither does. Kotlin is asked only for a Kotlin project.
    public static String classNameReservedBy(String name, boolean kotlin) {
        if (contains(JAVA_RESERVED, name) || contains(JAVA_RESTRICTED_TYPE_NAMES, name)) {
            return "Java";
        }
        return kotlin && contains(KOTLIN_KEYWORDS, name) ? "Kotlin" : null;
    }

    /// The language that refuses `segment` as one part of a package, or null.
    public static String packageSegmentReservedBy(String segment, boolean kotlin) {
        if (contains(JAVA_RESERVED, segment)) {
            return "Java";
        }
        return kotlin && contains(KOTLIN_KEYWORDS, segment) ? "Kotlin" : null;
    }

    /// The first part of a dot-separated package that a language refuses, or null.
    public static String reservedPackageSegment(String packageName, boolean kotlin) {
        int start = 0;
        while (start <= packageName.length()) {
            int dot = packageName.indexOf('.', start);
            int end = dot < 0 ? packageName.length() : dot;
            String segment = packageName.substring(start, end);
            if (packageSegmentReservedBy(segment, kotlin) != null) {
                return segment;
            }
            if (dot < 0) {
                return null;
            }
            start = dot + 1;
        }
        return null;
    }

    /// Whether Java or Kotlin `source` uses `name` as an identifier of its own scope: a type
    /// it names or declares, an annotation, the type an import brings in. A name after a dot
    /// (`x.Name`, `java.util.Name` outside an import) belongs to another scope and does not
    /// count, and neither do comments, string literals or the package declaration.
    public static boolean usesName(String source, String name) {
        if (source.indexOf(name) < 0) {
            return false;
        }
        int n = source.length();
        int i = 0;
        // 0 in code, 1 in an import, 2 in the package declaration, until ';' or a line end.
        int statement = 0;
        while (i < n) {
            char c = source.charAt(i);
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                int end = source.indexOf('\n', i);
                i = end < 0 ? n : end;
            } else if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                int end = source.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
            } else if (c == '"' && source.startsWith("\"\"\"", i)) {
                int end = source.indexOf("\"\"\"", i + 3);
                i = end < 0 ? n : end + 3;
            } else if (c == '"' || c == '\'') {
                i = quotedEnd(source, i);
            } else if (c == ';' || c == '\n') {
                statement = 0;
                i++;
            } else if (isIdentifierPart(c)) {
                int start = i;
                while (i < n && isIdentifierPart(source.charAt(i))) {
                    i++;
                }
                int length = i - start;
                if (length == 6 && source.startsWith("import", start)) {
                    statement = 1;
                } else if (length == 7 && source.startsWith("package", start)) {
                    statement = 2;
                } else if (length == name.length() && source.startsWith(name, start)) {
                    if (statement == 1 ? endsImport(source, i) : statement == 0 && !afterDot(source, start)) {
                        return true;
                    }
                }
            } else {
                i++;
            }
        }
        return false;
    }

    /// Whether `source` imports a type by the simple name `name`: `import a.b.Name;`, or
    /// Kotlin's `import a.b.C as Name`. Such an import shadows a class of the file's own
    /// package by that name, and an import on demand of one.
    public static boolean importsName(String source, String name) {
        int from = 0;
        while (true) {
            int at = source.indexOf("import ", from);
            if (at < 0) {
                return false;
            }
            int end = at;
            while (end < source.length() && source.charAt(end) != ';' && source.charAt(end) != '\n') {
                end++;
            }
            boolean lineStart = at == 0 || source.charAt(at - 1) == '\n';
            if (lineStart && usesName(source.substring(at, end), name)) {
                return true;
            }
            from = end;
        }
    }

    /// The index just past the literal opened by the quote at `start`.
    private static int quotedEnd(String source, int start) {
        char quote = source.charAt(start);
        int i = start + 1;
        while (i < source.length()) {
            char c = source.charAt(i);
            if (c == '\\') {
                i += 2;
            } else if (c == quote || c == '\n') {
                return i + 1;
            } else {
                i++;
            }
        }
        return i;
    }

    /// Whether the word ending at `end` is the last of an import: the name it brings in.
    /// Kotlin's `import a.B as C` brings in C, not B.
    private static boolean endsImport(String source, int end) {
        int i = end;
        while (i < source.length() && (source.charAt(i) == ' ' || source.charAt(i) == '\t')) {
            i++;
        }
        return i == source.length() || source.charAt(i) == ';' || source.charAt(i) == '\n'
                || source.charAt(i) == '\r';
    }

    private static boolean afterDot(String source, int start) {
        int i = start - 1;
        while (i >= 0 && (source.charAt(i) == ' ' || source.charAt(i) == '\t')) {
            i--;
        }
        return i >= 0 && source.charAt(i) == '.';
    }

    /// Java and Kotlin identifier characters. Anything outside ASCII counts, so that a
    /// letter of another script never splits a word in two.
    private static boolean isIdentifierPart(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_' || c == '$'
                || c > 127;
    }

    private static boolean contains(String[] words, String word) {
        for (String w : words) {
            if (w.equals(word)) {
                return true;
            }
        }
        return false;
    }
}
