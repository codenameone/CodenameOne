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

    /// Whether Java `source` uses `name` as an identifier of its own scope: a type it names or
    /// declares, an annotation, the type an import brings in. A name after a dot (`x.Name`,
    /// `java.util.Name` outside an import) belongs to another scope and does not count, and
    /// neither do comments, string literals or the package declaration. Nor does a Java
    /// method's name, declared or called (`void start()`, `start()`): methods have a namespace
    /// of their own, so a class may share one's name. A variable still counts, as it obscures
    /// a type of its name: where both are in scope, `start.x()` reads the variable.
    public static boolean usesName(String source, String name) {
        return usesName(source, name, false);
    }

    /// [#usesName(String, String)] for a Java or a Kotlin source. Kotlin's block comments nest,
    /// and its strings hold code: `"${Log.tag}"` and `"$Log"` use Log. In Java both are text.
    public static boolean usesName(String source, String name, boolean kotlin) {
        if (source.indexOf(name) < 0) {
            return false;
        }
        return new NameScan(source, name, kotlin, false).code(0, source.length());
    }

    /// Whether `source` imports a type by the simple name `name`: `import a.b.Name;`, or
    /// Kotlin's `import a.b.C as Name`. Such an import shadows a class of the file's own
    /// package by that name, and an import on demand of one.
    public static boolean importsName(String source, String name) {
        return importsName(source, name, false);
    }

    /// [#importsName(String, String)] for a Java or a Kotlin source. Only code counts: an
    /// import in a comment or a string brings nothing in. A static import counts too: of a
    /// name written like a class (`import static java.util.Map.Entry;`) it brings in a
    /// member type, which shadows as a type import does. A static method of that name would
    /// not, and the source alone cannot tell the two apart.
    public static boolean importsName(String source, String name, boolean kotlin) {
        if (source.indexOf(name) < 0) {
            return false;
        }
        return new NameScan(source, name, kotlin, true).code(0, source.length());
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
    /// Kotlin's `import a.B as C` brings in C, not B, and an import may end in a comment.
    private static boolean endsImport(String source, int end) {
        int i = end;
        while (i < source.length() && (source.charAt(i) == ' ' || source.charAt(i) == '\t')) {
            i++;
        }
        return i == source.length() || source.charAt(i) == ';' || source.charAt(i) == '\n'
                || source.charAt(i) == '\r' || source.startsWith("//", i) || source.startsWith("/*", i);
    }

    /// One pass of [#usesName(String, String, boolean)] over a source.
    private static final class NameScan {
        private final String source;
        private final String name;
        private final boolean kotlin;
        /// Only an import that brings the name in counts ([#importsName(String, String, boolean)]).
        private final boolean imports;
        /// Set when a Kotlin string's template uses the name.
        private boolean found;
        /// Java's code tokens since its statement or block began, by offset, which
        /// [#isMethodName(int, int)] reads backwards. Comments and literals are not among
        /// them, so the token before a word is the one that says what the word is.
        private int[] tokenStart = new int[32];
        private int[] tokenEnd = new int[32];
        private int tokens;
        private int braces;
        private int parens;
        /// After the word `enum`, until its body opens.
        private boolean enumPending;
        /// The brace and parenthesis depth of each enum body whose constants are being
        /// read, innermost last: a constant's class body may declare an enum of its own.
        private int[] enumBodies = new int[8];
        private int enums;

        NameScan(String source, String name, boolean kotlin, boolean imports) {
            this.source = source;
            this.name = name;
            this.kotlin = kotlin;
            this.imports = imports;
        }

        /// Whether the code from `from` to `to` uses the name.
        boolean code(int from, int to) {
            int i = from;
            // 0 in code, 1 in an import, 2 in the package declaration, until ';' or a line end.
            int statement = 0;
            // No token yet since ';' or a line end. Only there do `import` and `package` open a
            // declaration: Kotlin's `import` is a soft keyword, and `repo.import(x)` a call.
            boolean first = true;
            while (i < to) {
                char c = source.charAt(i);
                if (c == '/' && i + 1 < to && source.charAt(i + 1) == '/') {
                    int end = source.indexOf('\n', i);
                    i = end < 0 || end > to ? to : end;
                } else if (c == '/' && i + 1 < to && source.charAt(i + 1) == '*') {
                    i = commentEnd(i + 2, to);
                } else if (c == '"') {
                    i = stringEnd(i, to);
                    if (found) {
                        return true;
                    }
                    first = false;
                } else if (c == '\'') {
                    i = quotedEnd(source, i);
                    first = false;
                } else if (c == '\n') {
                    statement = 0;
                    first = true;
                    i++;
                } else if (isIdentifierPart(c)) {
                    int start = i;
                    while (i < to && isIdentifierPart(source.charAt(i))) {
                        i++;
                    }
                    int length = i - start;
                    boolean opens = first;
                    first = false;
                    if (opens && length == 6 && source.startsWith("import", start)) {
                        statement = 1;
                    } else if (opens && length == 7 && source.startsWith("package", start)) {
                        statement = 2;
                    } else if (length == name.length() && source.startsWith(name, start)) {
                        if (statement == 1 ? endsImport(source, i)
                                : !imports && statement == 0 && !afterDot(source, start)
                                && (kotlin || !afterColons() && !isMethodName(start, i))) {
                            return true;
                        }
                    } else if (length == 4 && source.startsWith("enum", start)) {
                        enumPending = true;
                    }
                    push(start, i);
                } else {
                    if (c == ';') {
                        statement = 0;
                        first = true;
                    } else if (!Character.isWhitespace(c)) {
                        first = false;
                    }
                    if (!kotlin && !Character.isWhitespace(c)) {
                        symbol(c, i);
                    }
                    i++;
                }
            }
            return false;
        }

        /// Records a Java symbol outside comments and literals. A block's braces and a
        /// statement's `;` begin the next statement; one in a `for` header does not.
        private void symbol(char c, int at) {
            if (c == '{') {
                braces++;
                tokens = 0;
                if (enumPending) {
                    enumPending = false;
                    if (enums * 2 == enumBodies.length) {
                        enumBodies = grow(enumBodies, enums * 2);
                    }
                    enumBodies[enums * 2] = braces;
                    enumBodies[enums * 2 + 1] = parens;
                    enums++;
                }
            } else if (c == '}') {
                if (inEnumConstants()) {
                    enums--;
                }
                braces--;
                tokens = 0;
            } else if (c == ';' && parens <= 0) {
                if (inEnumConstants()) {
                    enums--;
                }
                tokens = 0;
            } else {
                if (c == '(') {
                    parens++;
                } else if (c == ')') {
                    parens--;
                }
                push(at, at + 1);
            }
        }

        private void push(int start, int end) {
            if (kotlin) {
                return;
            }
            if (tokens == tokenStart.length) {
                tokenStart = grow(tokenStart, tokens);
                tokenEnd = grow(tokenEnd, tokens);
            }
            tokenStart[tokens] = start;
            tokenEnd[tokens] = end;
            tokens++;
        }

        private static int[] grow(int[] values, int length) {
            int[] grown = new int[length * 2];
            System.arraycopy(values, 0, grown, 0, length);
            return grown;
        }

        /// Whether the scan is in the list of an enum's constants, outside their arguments
        /// and class bodies: every word followed by `(` there is a constant, a field.
        private boolean inEnumConstants() {
            return enums > 0 && enumBodies[enums * 2 - 2] == braces && enumBodies[enums * 2 - 1] == parens;
        }

        /// Whether the word after the last token is the member of a method reference
        /// (`A::name`, `this::name`), a method or `new`: the name of nothing in this scope.
        private boolean afterColons() {
            return tokens >= 2 && isSymbol(tokens - 1, ':') && isSymbol(tokens - 2, ':')
                    && tokenStart[tokens - 1] == tokenEnd[tokens - 2];
        }

        private boolean isSymbol(int k, char c) {
            return k >= 0 && source.charAt(tokenStart[k]) == c;
        }

        private boolean isWord(int k) {
            return k >= 0 && isIdentifierPart(source.charAt(tokenStart[k]));
        }

        /// Whether the Java word from `start` to `end` names a method, declared or called: the
        /// word followed by `(` where a type's name cannot be. A type's name is followed by `(`
        /// only after `new` (type arguments and annotations may come between), after `@`, after
        /// `record`, as an enum constant, which is a field, and in a record pattern. Patterns are
        /// Java 21 and a generated project compiles at 17 or lower, so only the outermost is
        /// read (`case`, `instanceof`), not one nested in another's parenthesis. Where the
        /// tokens since the statement began cannot settle it, the word
        /// counts as a use: a name refused that was free costs a rename, while one allowed
        /// that was taken costs the project's first build.
        private boolean isMethodName(int start, int end) {
            int next = skipSpace(end);
            if (next >= source.length() || source.charAt(next) != '(' || inEnumConstants()) {
                return false;
            }
            int k = tokens - 1;
            while (k >= 0) {
                int at = tokenStart[k];
                char t = source.charAt(at);
                if (isIdentifierPart(t)) {
                    int annotation = annotationAt(k);
                    if (annotation < 0) {
                        String word = source.substring(at, tokenEnd[k]);
                        return !"new".equals(word) && !"record".equals(word) && !"case".equals(word)
                                && !"instanceof".equals(word);
                    }
                    k = annotation - 1;
                } else if (t == '@') {
                    return false;
                } else if (t == ')') {
                    // An annotation's arguments, or a cast's or a condition's parenthesis.
                    int open = matching(k, '(', ')');
                    if (open < 0) {
                        return false;
                    }
                    int annotation = isWord(open - 1) ? annotationAt(open - 1) : -1;
                    if (annotation < 0) {
                        return true;
                    }
                    k = annotation - 1;
                } else if (t == '>' && !(isSymbol(k - 1, '-') && tokenEnd[k - 1] == at)) {
                    // Type arguments, unless nothing opens them: then a comparison or a shift.
                    int open = matching(k, '<', '>');
                    if (open < 0) {
                        return true;
                    }
                    k = open - 1;
                } else {
                    // A dot, an operator, `->`, `(` or `,`: a call.
                    return true;
                }
            }
            // The statement begins with it: a call.
            return true;
        }

        /// The token of the `@` that opens the annotation named by the word at `k` (`@A`,
        /// `@a.b.A`), or -1 when that word names no annotation.
        private int annotationAt(int k) {
            int first = k;
            while (isSymbol(first - 1, '.') && isWord(first - 2)) {
                first -= 2;
            }
            return isSymbol(first - 1, '@') ? first - 1 : -1;
        }

        /// The token that opens the bracket closed at `k`, or -1 when the statement's tokens
        /// do not hold it.
        private int matching(int k, char open, char close) {
            int depth = 0;
            for (int j = k; j >= 0; j--) {
                char t = source.charAt(tokenStart[j]);
                if (t == close) {
                    depth++;
                } else if (t == open) {
                    depth--;
                    if (depth == 0) {
                        return j;
                    }
                }
            }
            return -1;
        }

        /// The index of the first code character at or after `from`, past white space and
        /// comments.
        private int skipSpace(int from) {
            int i = from;
            while (i < source.length()) {
                if (Character.isWhitespace(source.charAt(i))) {
                    i++;
                } else if (source.startsWith("//", i)) {
                    int end = source.indexOf('\n', i);
                    i = end < 0 ? source.length() : end;
                } else if (source.startsWith("/*", i)) {
                    i = commentEnd(i + 2, source.length());
                } else {
                    return i;
                }
            }
            return i;
        }

        /// The index just past the block comment whose text starts at `from`.
        private int commentEnd(int from, int to) {
            int depth = 1;
            int i = from;
            while (i < to) {
                if (source.startsWith("*/", i)) {
                    depth--;
                    if (depth == 0) {
                        return i + 2;
                    }
                    i += 2;
                } else if (kotlin && source.startsWith("/*", i)) {
                    depth++;
                    i += 2;
                } else {
                    i++;
                }
            }
            return to;
        }

        /// The index just past the string opened at `start`: a quoted string, a Java text
        /// block or a Kotlin raw string. A Kotlin template that uses the name sets [#found].
        private int stringEnd(int start, int to) {
            boolean raw = source.startsWith("\"\"\"", start);
            if (!kotlin) {
                if (!raw) {
                    return quotedEnd(source, start);
                }
                // A text block takes escapes: \""" is a quote and two more inside it.
                int i = start + 3;
                while (i < to) {
                    if (source.charAt(i) == '\\') {
                        i += 2;
                    } else if (source.startsWith("\"\"\"", i)) {
                        return i + 3;
                    } else {
                        i++;
                    }
                }
                return to;
            }
            int i = start + (raw ? 3 : 1);
            while (i < to) {
                char c = source.charAt(i);
                if (raw && source.startsWith("\"\"\"", i)) {
                    // """a"""" is the text a": a raw string ends at the last of its quotes.
                    int end = i + 3;
                    while (end < to && source.charAt(end) == '"') {
                        end++;
                    }
                    return end;
                } else if (!raw && (c == '"' || c == '\n')) {
                    return i + 1;
                } else if (!raw && c == '\\') {
                    i += 2;
                } else if (c == '$' && i + 1 < to && source.charAt(i + 1) == '{') {
                    int close = templateEnd(i + 2, to);
                    if (found || code(i + 2, close)) {
                        found = true;
                        return to;
                    }
                    i = close + 1;
                } else if (c == '$' && i + 1 < to && isIdentifierPart(source.charAt(i + 1))
                        && !(source.charAt(i + 1) >= '0' && source.charAt(i + 1) <= '9')) {
                    int wordStart = i + 1;
                    int wordEnd = wordStart;
                    while (wordEnd < to && isIdentifierPart(source.charAt(wordEnd)) && source.charAt(wordEnd) != '$') {
                        wordEnd++;
                    }
                    if (!imports && wordEnd - wordStart == name.length() && source.startsWith(name, wordStart)) {
                        found = true;
                        return to;
                    }
                    i = wordEnd;
                } else {
                    i++;
                }
            }
            return to;
        }

        /// The index of the brace that closes a Kotlin template whose code starts at `from`.
        private int templateEnd(int from, int to) {
            int depth = 1;
            int i = from;
            while (i < to) {
                char c = source.charAt(i);
                if (c == '"') {
                    i = stringEnd(i, to);
                } else if (c == '\'') {
                    i = quotedEnd(source, i);
                } else if (c == '{') {
                    depth++;
                    i++;
                } else if (c == '}') {
                    depth--;
                    if (depth == 0) {
                        return i;
                    }
                    i++;
                } else {
                    i++;
                }
            }
            return to;
        }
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
