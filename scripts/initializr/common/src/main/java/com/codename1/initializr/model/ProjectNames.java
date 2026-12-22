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

/// The words a language reserves, for the main class and the package of a new project.
///
/// A name that only looks right gives a project whose first build fails, so the page
/// and the agent CLI (`cn1-create.jar`) both refuse it here, before anything is
/// generated. The main class is a Java class in every language, a Python project's
/// included; a Kotlin project also writes both names into a `.kt` file.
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

    private static boolean contains(String[] words, String word) {
        for (String w : words) {
            if (w.equals(word)) {
                return true;
            }
        }
        return false;
    }
}
