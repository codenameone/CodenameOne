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
package com.codename1.tools.translator;

import com.codename1.tools.translator.classfile.ClassReader;
import com.codename1.tools.translator.classfile.Opcodes;
import com.codename1.tools.translator.classfile.Type;
import com.codename1.tools.translator.classfile.tree.*;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns compiled classes into a {@code .cn1ip} bundle for the on-device
 * interpreter.
 *
 * <p>The transform runs here, on the developer's machine, rather than on the
 * device. The device then never parses a class file, never decodes a constant
 * pool and never resolves a label: the bundle hands it flat int arrays whose
 * operands are already indices into its own tables. That keeps the shipped app
 * free of a class-file reader (smaller, and less to get wrong on a platform
 * with no reflection) and moves every cost that can be paid once to the side
 * that can afford it.</p>
 *
 * <p>What it does not do is reinterpret the bytecode. Opcodes are preserved
 * as-is, so the interpreter's behaviour can be checked against a real JVM
 * running the same source -- which is what the conformance tests do.</p>
 */
public class InterpBundleWriter {
    private static final int MAGIC = 0x434E3149;
    // Bumped to 4 with the field-access flags and LDC_DOUBLE raw-long-bits
    // changes: an older reader would call `Double.parseDouble` on a raw-bit
    // string like "4607182418800017408" and fail on the number, and would
    // also lose the volatile flag the runtime now needs to fence field
    // accesses. 6 added the framework version after the main class. Kept in
    // sync with InterpBundle.VERSION on the reader side.
    // 8 added a local variable table per method. It is written only when
    // setLocalNames is on: a default bundle stays version 7, byte for byte, so
    // runtimes installed before 8 existed keep accepting it.
    private static final int VERSION = 7;
    private static final int VERSION_LOCAL_NAMES = 8;

    private static final int EXTERN_CLASS = 0;
    private static final int EXTERN_METHOD = 1;
    private static final int EXTERN_FIELD = 2;

    private static final int LDC_INT = 0;
    private static final int LDC_LONG = 1;
    private static final int LDC_FLOAT = 2;
    private static final int LDC_DOUBLE = 3;
    private static final int LDC_STRING = 4;
    private static final int LDC_CLASS = 5;

    private final Map<String, Integer> stringPool = new LinkedHashMap<String, Integer>();
    private final List<String> strings = new ArrayList<String>();

    private final Map<String, Integer> externPool = new LinkedHashMap<String, Integer>();
    private final List<int[]> externs = new ArrayList<int[]>();

    private final List<ClassNode> interpreted = new ArrayList<ClassNode>();
    private final Map<String, String> sources = new LinkedHashMap<String, String>();

    /// The program's own resources -- theme.res, CSS, images -- keyed by the
    /// path an application loads them with, e.g. `/theme.res`.
    private final Map<String, byte[]> resources = new LinkedHashMap<String, byte[]>();

    /// Internal names of the classes added with addLibraryClass.
    private final java.util.Set<String> libraryNames = new java.util.LinkedHashSet<String>();
    private String mainClass;
    private String frameworkVersion;

    /** Names of the classes carried in this bundle, i.e. the interpreted set. */
    private final java.util.Set<String> interpretedNames = new java.util.HashSet<String>();

    /**
     * Adds a compiled class to the bundle. Everything it references that is not
     * also added becomes an extern -- a symbol expected to exist in the host
     * app.
     */
    public void addClass(byte[] classFile) {
        ClassNode cn = new ClassNode();
        new ClassReader(classFile).accept(cn, ClassReader.SKIP_FRAMES);
        interpreted.add(cn);
        interpretedNames.add(cn.name);
    }

    /**
     * Adds a compiled class from a cn1lib. It is interpreted like any other,
     * but marked as library code: the runtime runs it without source, where
     * the project's own classes must each have theirs in the bundle.
     */
    public void addLibraryClass(byte[] classFile) {
        addClass(classFile);
        libraryNames.add(interpreted.get(interpreted.size() - 1).name);
    }

    /** True when a source with this bundle key was already added. */
    public boolean hasSource(String fileName) {
        return sources.containsKey(fileName);
    }

    /**
     * Adds a source file. The runtime refuses to load a bundle whose
     * interpreted classes are not all covered by sources -- the App Store's
     * allowance for downloaded educational code is conditional on the user
     * being able to see and edit what runs, so this is enforced rather than
     * documented.
     *
     * <p>Two source roots may legally contain a same-key file whose contents
     * differ -- javac lets two files named {@code Common.java} in package
     * {@code p} each declare a different package-private class, so both
     * produce a class whose {@code SourceFile} attribute names
     * {@code Common.java} even though only one of the two files carries any
     * given class's real source. Silently letting the last root win would
     * make {@code requireSourcesFor} pass with the wrong text on screen,
     * which is exactly the guarantee guideline 2.5.2 asks for. Fail loudly
     * -- the loser's class has no correct source in the bundle, so the
     * bundle cannot ship.</p>
     */
    public void addSource(String fileName, String text) {
        String existing = sources.get(fileName);
        if (existing != null && !existing.equals(text)) {
            throw new IllegalStateException("two source roots supply a different "
                    + fileName + "; the bundle cannot ship both -- one class's "
                    + "declared SourceFile would name the other's contents");
        }
        sources.put(fileName, text);
    }

    /**
     * Adds a resource under the path an application would load it by.
     *
     * <p>Without these a pushed program wears the runtime host's theme, which
     * is the wrong application's design and looks like a bug in yours.</p>
     */
    public void addResource(String path, byte[] data) {
        resources.put(path.startsWith("/") ? path : "/" + path, data);
    }

    /// Whether a filename is a source extension that produces bundled classes.
    /// Java and Kotlin only; both are compiled to the same class files the
    /// interpreter runs, and their `SourceFile` attributes name a file with
    /// one of these extensions.
    static boolean isSourceFile(String name) {
        return name.endsWith(".java") || name.endsWith(".kt");
    }

    /**
     * The bundle key for a source file: {@code com/foo/Util.java}, or the bare
     * name in the default package. Matches how a class's own internal name and
     * its {@code SourceFile} attribute combine, which is how the reader looks
     * one up.
     */
    public static String sourceKey(String packageName, String fileName) {
        if (packageName == null || packageName.length() == 0) {
            return fileName;
        }
        return packageName.replace('.', '/') + "/" + fileName;
    }

    /**
     * The declared package of a source file, read from the file rather than
     * inferred from its path -- a source root is not always the package root.
     */
    public static String packageOf(String text) {
        return packageOf(text, "unknown.java");
    }

    /// Overload aware of the source file name. Only Java lexing runs the
    /// `\ uXXXX` preprocessing before tokenisation (no space in real
    /// source, split here so this comment stays a comment), so a Kotlin
    /// file whose pre-declaration annotation contains an escaped quote
    /// inside a string literal must not have that escape expanded before
    /// `stripComments` runs, or the synthetic quote turns the annotation
    /// into a real string literal that swallows the real `package` line
    /// and the push is refused as missing source.
    public static String packageOf(String text, String fileName) {
        boolean java = fileName != null && fileName.endsWith(".java");
        // Tokens, not line starts. `/* license */ package com.example;` is one
        // line of perfectly ordinary Java, and reading it as the default
        // package stored the source under a key the runtime never looks up --
        // so the push was refused for missing source that had been supplied.
        String code = stripComments(java ? decodeUnicodeEscapes(text) : text, !java);
        int i = 0;
        // Track paren depth so a `{` inside an annotation's argument list
        // (`@p.A({String.class}) package p;`) reads as an array-initializer
        // token rather than the class-body opening brace. Only the
        // top-level `{` -- the class or interface body -- means "past
        // anywhere a package declaration can appear".
        int parens = 0;
        while (i < code.length()) {
            char c = code.charAt(i);
            if (c == '(') {
                parens++;
                i++;
                continue;
            }
            if (c == ')') {
                if (parens > 0) {
                    parens--;
                }
                i++;
                continue;
            }
            if (c == '{' && parens == 0) {
                break;
            }
            // Kotlin escapes an identifier that reuses a keyword name with
            // backticks: `@file:com.foo.`package`.Ann` puts `package` inside
            // one. Treating it as the keyword would return the surrounding
            // annotation text as the package name and miss the real
            // `package real.pkg` that follows. Skip the escaped token as an
            // opaque identifier.
            if (c == '`') {
                i++;
                while (i < code.length() && code.charAt(i) != '`') {
                    i++;
                }
                if (i < code.length()) {
                    i++;
                }
                continue;
            }
            if (Character.isJavaIdentifierStart(c)) {
                int start = i;
                while (i < code.length() && Character.isJavaIdentifierPart(code.charAt(i))) {
                    i++;
                }
                String token = code.substring(start, i);
                if ("package".equals(token)) {
                    // Java terminates the declaration at `;`, so a package
                    // legally wraps across lines (`package com.\nexample;`);
                    // stopping at `\n` there would cut the name to `com.`
                    // and the source would be keyed at the wrong path.
                    // Kotlin has no semicolon and its declaration ends at
                    // the first line break -- falling back to the next `;`
                    // in the file would land inside the class body and
                    // the key would be a garbled `com.example fun ...`
                    // that nobody wrote.
                    int end = i;
                    boolean inBacktick = false;
                    while (end < code.length()) {
                        char t = code.charAt(end);
                        if (t == '`') {
                            inBacktick = !inBacktick;
                            end++;
                            continue;
                        }
                        // Kotlin backtick-escaped segments may contain
                        // characters that would otherwise be terminators --
                        // `package foo.`a{b`.Test` is a real declaration and
                        // the `{` inside the backticks is part of the name,
                        // not the class body. Skip terminator checks while
                        // inside a backtick pair.
                        if (!inBacktick) {
                            if (t == ';' || t == '{') {
                                break;
                            }
                            if (!java && (t == '\n' || t == '\r')) {
                                // Kotlin treats a newline that follows an
                                // operator (a trailing `.` here) as
                                // whitespace, because the qualified
                                // identifier cannot terminate on it --
                                // `package com.\nexample` is one name, and
                                // stopping at the newline would key the
                                // source at `com.` and the emitted
                                // `com/example/...` class would be rejected
                                // as missing its source. Skip a newline
                                // whose nearest non-whitespace predecessor
                                // is a dot.
                                int look = end - 1;
                                while (look > i && isKotlinLineWhitespace(code.charAt(look))) {
                                    look--;
                                }
                                if (look >= i && code.charAt(look) == '.') {
                                    end++;
                                    continue;
                                }
                                break;
                            }
                        }
                        end++;
                    }
                    // Kotlin escapes non-identifier segments with backticks
                    // (``package com.`is`.foo``), and kotlinc keeps whatever
                    // is inside the backticks -- spaces and all -- as the
                    // segment's name while dropping the backticks themselves.
                    // Formatting whitespace outside the backticks is not part
                    // of the name (``package com . foo`` is one identifier).
                    // Stripping every space would fold ``com.`foo bar`.baz``
                    // to ``com.foobar.baz`` while the compiler keeps the
                    // space, so the source would be keyed at a path the
                    // reader never looks up and the push would be refused.
                    return stripFormattingWhitespace(code.substring(i, end));
                }
                if ("import".equals(token) || "class".equals(token)
                        || "interface".equals(token) || "enum".equals(token)) {
                    // `String.class` inside a package annotation --
                    // `@p.A(String.class) package p;` -- is a class literal,
                    // not a type declaration; a dot preceding the token
                    // proves it. Stopping there would return the default
                    // package for a source that declares one, key it at the
                    // wrong path, and get the whole push refused as missing
                    // source. Skip the token and keep scanning for `package`.
                    if (!"class".equals(token) || !precededByDot(code, start)) {
                        // Past anything a package declaration may precede.
                        break;
                    }
                }
                continue;
            }
            i++;
        }
        return "";
    }

    /// Whether the character preceding `pos`, skipping whitespace, marks a
    /// class literal rather than a class declaration keyword.
    ///
    /// Java spells the reference `String.class`, Kotlin spells it
    /// `String::class`. Both mean "class literal here, not a type
    /// declaration"; scanning past `class` in either case is the whole
    /// point, since the file may still declare a `package` further down.
    private static boolean precededByDot(String code, int pos) {
        int j = pos - 1;
        while (j >= 0 && Character.isWhitespace(code.charAt(j))) {
            j--;
        }
        if (j < 0) {
            return false;
        }
        char c = code.charAt(j);
        // `X::class` -- the colon we land on is the second of a pair.
        return c == '.' || (c == ':' && j > 0 && code.charAt(j - 1) == ':');
    }

    /// Whether a character counts as intra-line whitespace when walking back
    /// to decide if a Kotlin newline terminates the package directive. A CR
    /// is included so `\r\n` on Windows sources is treated the same as `\n`
    /// on Unix: the char immediately before the newline can be a CR that is
    /// itself line whitespace, not the last significant token.
    private static boolean isKotlinLineWhitespace(char c) {
        return c == ' ' || c == '\t' || c == '\r';
    }

    /// Removes whitespace outside backtick-escaped segments and drops the
    /// backticks. See the caller for why: kotlinc keeps whitespace *inside*
    /// backticks as part of the segment name.
    private static String stripFormattingWhitespace(String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        boolean escaped = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '`') {
                escaped = !escaped;
                continue;
            }
            if (!escaped && Character.isWhitespace(c)) {
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    /**
     * The source with `\\uXXXX` escapes decoded, as javac decodes them first.
     *
     * <p>Java processes unicode escapes before anything else, so
     * `\\u0070ackage com.example;` is a package declaration -- odd, legal, and
     * invisible to a scanner working on the raw text. Only an odd number of
     * preceding backslashes starts an escape, which is what keeps `\\\\u0070`
     * the two characters it is.</p>
     */
    private static String decodeUnicodeEscapes(String text) {
        if (text.indexOf("\\u") < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c != '\\') {
                out.append(c);
                i++;
                continue;
            }
            int slashes = 0;
            while (i < text.length() && text.charAt(i) == '\\') {
                slashes++;
                i++;
            }
            // A run of backslashes followed by u's: only an odd run escapes.
            int us = 0;
            while (i + us < text.length() && text.charAt(i + us) == 'u') {
                us++;
            }
            if ((slashes & 1) == 1 && us > 0 && i + us + 4 <= text.length()) {
                String hex = text.substring(i + us, i + us + 4);
                try {
                    char decoded = (char) Integer.parseInt(hex, 16);
                    for (int k = 0; k < slashes - 1; k++) {
                        out.append('\\');
                    }
                    out.append(decoded);
                    i += us + 4;
                    continue;
                } catch (NumberFormatException notAnEscape) {
                    // Malformed; javac would reject the file, and this scan has
                    // no business deciding that. Left as written.
                }
            }
            for (int k = 0; k < slashes; k++) {
                out.append('\\');
            }
        }
        return out.toString();
    }

    /**
     * The source with comments and literals blanked out.
     *
     * <p>Blanked rather than removed, so nothing shifts: only the scan above
     * uses this, and it cares about what a token is, not where it sits.</p>
     *
     * <p>{@code kotlinNested} nests block comments -- Kotlin allows it, and
     * a legal source that opens with {@code /* outer /* inner *} {@code / package
     * fake; *}{@code /} would otherwise close at the inner {@code *}{@code /}
     * and expose the fake package inside the still-open outer comment. Java
     * does not nest, so the flag stays false there.</p>
     */
    private static String stripComments(String text, boolean kotlinNested) {
        StringBuilder out = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '/') {
                while (i < text.length() && text.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < text.length() && text.charAt(i + 1) == '*') {
                i += 2;
                int depth = 1;
                // Newlines inside a block comment stay in the output. A
                // Kotlin package header ends at the first line break, and a
                // `package foo /* ... newline ... */ class Test` would
                // otherwise collapse to one line and the scanner would eat
                // `class Test` as continuation of the package name. Same
                // reason a `// line` comment above keeps its trailing
                // newline: the terminator is significant to the caller even
                // when the payload is not.
                while (depth > 0 && i + 1 < text.length()) {
                    if (kotlinNested && text.charAt(i) == '/' && text.charAt(i + 1) == '*') {
                        depth++;
                        i += 2;
                    } else if (text.charAt(i) == '*' && text.charAt(i + 1) == '/') {
                        depth--;
                        i += 2;
                    } else {
                        if (text.charAt(i) == '\n' || text.charAt(i) == '\r') {
                            out.append(text.charAt(i));
                        }
                        i++;
                    }
                }
                if (depth > 0) {
                    // Unterminated -- treat the rest of the file as comment
                    // rather than fall through and mis-tokenise it, but keep
                    // any newlines the terminator scan may need.
                    while (i < text.length()) {
                        if (text.charAt(i) == '\n' || text.charAt(i) == '\r') {
                            out.append(text.charAt(i));
                        }
                        i++;
                    }
                }
                out.append(' ');
            } else if (c == '"' && i + 2 < text.length()
                    && text.charAt(i + 1) == '"' && text.charAt(i + 2) == '"') {
                // Kotlin `"""raw"""` and Java text-block `"""..."""`. Content
                // may contain a lone `"` -- treating each quote as its own
                // delimiter would expose a fake `package` inside a raw
                // string, or consume the real one that follows. The literal
                // ends at the next `"""`; nothing inside it has meaning to
                // the package scanner, but newlines still terminate a Kotlin
                // package header so they stay in the output. Java text
                // blocks process backslash escapes (`\"` is an escaped
                // quote, not the start of a closing delimiter, and `\`
                // followed by a line terminator is a line continuation);
                // Kotlin raw strings do not process escapes, so this
                // handling is Java-only.
                boolean javaEscapes = !kotlinNested;
                i += 3;
                while (i + 2 < text.length()
                        && !(text.charAt(i) == '"'
                                && text.charAt(i + 1) == '"'
                                && text.charAt(i + 2) == '"')) {
                    if (javaEscapes && text.charAt(i) == '\\'
                            && i + 1 < text.length()) {
                        // Skip the escape and the escaped character. A `\`
                        // before `"` means the closing check must not fire
                        // on the next quote; a `\` before `\n` is a line
                        // continuation whose real newline is inside the
                        // block and does not reach the outer scanner.
                        i += 2;
                        continue;
                    }
                    if (text.charAt(i) == '\n' || text.charAt(i) == '\r') {
                        out.append(text.charAt(i));
                    }
                    i++;
                }
                i = Math.min(i + 3, text.length());
                out.append(' ');
            } else if (c == '"' || c == '\'') {
                char quote = c;
                i++;
                while (i < text.length() && text.charAt(i) != quote) {
                    if (text.charAt(i) == '\\') {
                        i++;
                    }
                    i++;
                }
                i++;
                out.append(' ');
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /// Whether to keep each method's local variable names (from a
    /// `LocalVariableTable`) for a debugger. Off by default.
    public void setLocalNames(boolean on) {
        localNames = on;
    }

    private boolean localNames;

    /// The Codename One version the program was compiled against, which the
    /// device compares with its own before it runs the program. Null or empty
    /// means unknown, and the device then does not warn.
    public void setFrameworkVersion(String version) {
        frameworkVersion = version;
    }

    /** The class whose {@code main} the runtime should enter. */
    public void setMainClass(String internalName) {
        mainClass = internalName;
    }

    /// The indexes cn1:process-annotations generates, in the order a built
    /// application's stub creates them (Executor's bootstrap fragment, then the
    /// route table).
    private static final String[] GENERATED_BOOTSTRAPS = {
        "cn1app/MapperBootstrap",
        "cn1app/BinderBootstrap",
        "cn1app/DaoBootstrap",
        "cn1app/RestClientBootstrap",
        "cn1app/ProtoBootstrap",
        "cn1app/GrpcClientBootstrap",
        "cn1app/GraphQLClientBootstrap",
        "cn1app/IntentBootstrap",
        "cn1app/TelemetryBootstrap",
        "cn1app/SettingsBootstrap",
        "com/codename1/router/generated/Routes",
    };

    /**
     * Creates the generated indexes before the program's own code runs.
     *
     * <p>A built application's stub calls `new cn1app.RestClientBootstrap()`
     * and its siblings before `Display.init`; that is how
     * `RestClients.create`, the mappers, the DAOs and the routes find what
     * the annotation processor generated. A pushed program's main class is
     * the runtime's, so no stub runs, and every generated index was empty:
     * Ledge failed on its first REST client. The calls go at the start of the
     * entry class's static initializer, which the runtime runs before it
     * enters the class, so the device needs no change for them.</p>
     */
    private void runGeneratedBootstraps() {
        if (mainClass == null || mainClass.length() == 0) {
            return;
        }
        ClassNode entry = null;
        for (ClassNode cn : interpreted) {
            if (cn.name.equals(mainClass)) {
                entry = cn;
            }
        }
        if (entry == null) {
            return;
        }
        List<String> present = new ArrayList<String>();
        for (String b : GENERATED_BOOTSTRAPS) {
            if (interpretedNames.contains(b)) {
                present.add(b);
            }
        }
        if (present.isEmpty()) {
            return;
        }
        MethodNode clinit = null;
        for (MethodNode m : entry.methods) {
            if ("<clinit>".equals(m.name)) {
                clinit = m;
            }
        }
        if (clinit == null) {
            clinit = new MethodNode(Opcodes.ACC_STATIC, "<clinit>", "()V");
            clinit.instructions.add(new InsnNode(Opcodes.RETURN));
            entry.methods.add(clinit);
        }
        for (int i = present.size() - 1; i >= 0; i--) {
            String b = present.get(i);
            clinit.instructions.addFirst(new InsnNode(Opcodes.POP));
            clinit.instructions.addFirst(new MethodInsnNode(Opcodes.INVOKESPECIAL, b, "<init>", "()V", false));
            clinit.instructions.addFirst(new InsnNode(Opcodes.DUP));
            clinit.instructions.addFirst(new TypeInsnNode(Opcodes.NEW, b));
        }
        clinit.maxStack = Math.max(clinit.maxStack, 2);
    }

    /// The callbacks a port looks for on the application's main class with
    /// `main instanceof ...`: purchases, restores, push, local notifications
    /// and background fetch.
    private static final String[] MAIN_CLASS_CALLBACKS = {
        "com/codename1/payment/PurchaseCallback",
        "com/codename1/payment/PendingPurchaseCallback",
        "com/codename1/payment/RestoreCallback",
        "com/codename1/push/PushCallback",
        "com/codename1/notifications/LocalNotificationCallback",
        "com/codename1/background/BackgroundFetch",
    };

    /**
     * Drops the main-class callbacks from a pushed Lifecycle subclass.
     *
     * <p>On the device the main class is Codename One Instant's own, never the
     * pushed program, so no port ever asks the program whether it implements
     * one of these, and the store, push and notification identities are the
     * app's anyway. Kept, they make the class extend a host class and implement
     * a host interface at once, which the runtime cannot give a peer, and
     * every store-enabled application (a Lifecycle that implements
     * PurchaseCallback) was refused outright. The methods stay as ordinary
     * methods; only the declaration goes, with a note saying so.</p>
     */
    private void dropMainClassCallbacks() {
        java.util.Map<String, ClassNode> byName = new java.util.HashMap<String, ClassNode>();
        for (ClassNode cn : interpreted) {
            byName.put(cn.name, cn);
        }
        for (ClassNode cn : interpreted) {
            // The whole chain, as DevicePush.findEntryPoint walks it: a bound
            // here once left a deep hierarchy's callbacks in place, and the
            // class was refused. The visited set stops a malformed cycle.
            String sup = cn.superName;
            java.util.Set<String> visited = new java.util.HashSet<String>();
            while (sup != null && byName.containsKey(sup) && visited.add(sup)) {
                sup = byName.get(sup).superName;
            }
            if (!"com/codename1/system/Lifecycle".equals(sup) || cn.interfaces == null) {
                continue;
            }
            for (String callback : MAIN_CLASS_CALLBACKS) {
                if (cn.interfaces.remove(callback)) {
                    System.out.println("note: " + cn.name.replace('/', '.') + " implements "
                            + callback.substring(callback.lastIndexOf('/') + 1)
                            + ", which Codename One Instant does not deliver to a pushed program");
                }
            }
        }
    }

    private boolean prepared;

    /// The rewrites a pushed program needs before it is encoded: main-class
    /// callbacks dropped, generated bootstraps prepended to the entry class's
    /// static initializer. Runs once, however often the bundle is written --
    /// a second pass would create every index twice.
    void prepare() {
        if (prepared) {
            return;
        }
        prepared = true;
        dropMainClassCallbacks();
        runGeneratedBootstraps();
    }

    /// The interpreted class with this internal name, or null. For tests.
    ClassNode classNamed(String internalName) {
        for (ClassNode cn : interpreted) {
            if (cn.name.equals(internalName)) {
                return cn;
            }
        }
        return null;
    }

    /** Writes the bundle. */
    public void write(OutputStream rawOut) throws IOException {
        prepare();
        // Lambdas become real classes before anything is encoded. Neither
        // target can spin one at run time, and the ahead-of-time pass that
        // handles this for a compiled application never sees a pushed bundle.
        for (ClassNode lambda : InterpLambdaDesugar.desugar(interpreted)) {
            interpreted.add(lambda);
            interpretedNames.add(lambda.name);
            // A lambda of a library class is library code too.
            int cut = lambda.name.indexOf("$$Lambda$");
            if (cut > 0 && libraryNames.contains(lambda.name.substring(0, cut))) {
                libraryNames.add(lambda.name);
            }
        }

        // Bodies are encoded first: doing so interns every string and extern
        // they mention, so the pools are complete before they are written.
        ByteArrayOutputStream classesBuf = new ByteArrayOutputStream();
        DataOutputStream cb = new DataOutputStream(classesBuf);
        cb.writeInt(interpreted.size());
        for (ClassNode cn : interpreted) {
            writeClass(cb, cn);
        }
        cb.flush();

        DataOutputStream out = new DataOutputStream(rawOut);
        out.writeInt(MAGIC);
        out.writeInt(localNames ? VERSION_LOCAL_NAMES : VERSION);
        out.writeUTF(mainClass == null ? "" : mainClass);
        out.writeUTF(frameworkVersion == null ? "" : frameworkVersion);

        out.writeInt(strings.size());
        for (String s : strings) {
            out.writeUTF(s);
        }

        out.writeInt(externs.size());
        for (int[] e : externs) {
            out.writeInt(e[0]);
            out.writeInt(e[1]);
            out.writeInt(e[2]);
            out.writeInt(e[3]);
        }

        classesBuf.writeTo(out);

        out.writeInt(sources.size());
        for (Map.Entry<String, String> e : sources.entrySet()) {
            out.writeUTF(e.getKey());
            // Stored uncompressed: ParparVM's java.util subset has no
            // java.util.zip, so the device could not inflate it. Sources are
            // small and the transport is a local socket, so nothing is lost.
            byte[] utf8 = e.getValue().getBytes("UTF-8");
            out.writeInt(utf8.length);
            out.write(utf8);
        }

        out.writeInt(resources.size());
        for (Map.Entry<String, byte[]> e : resources.entrySet()) {
            out.writeUTF(e.getKey());
            out.writeInt(e.getValue().length);
            out.write(e.getValue());
        }

        out.writeInt(libraryNames.size());
        for (String name : libraryNames) {
            out.writeUTF(name);
        }
        out.flush();
    }


    private int intern(String s) {
        Integer existing = stringPool.get(s);
        if (existing != null) {
            return existing.intValue();
        }
        int idx = strings.size();
        strings.add(s);
        stringPool.put(s, Integer.valueOf(idx));
        return idx;
    }

    private int externClass(String internalName) {
        return extern(EXTERN_CLASS, internalName, "", "");
    }

    private int extern(int kind, String owner, String name, String desc) {
        String key = kind + "|" + owner + "|" + name + "|" + desc;
        Integer existing = externPool.get(key);
        if (existing != null) {
            return existing.intValue();
        }
        int idx = externs.size();
        externs.add(new int[]{kind, intern(owner), intern(name), intern(desc)});
        externPool.put(key, Integer.valueOf(idx));
        return idx;
    }

    /**
     * The simple name javac recorded for a class, or "" when it has none.
     *
     * <p>An anonymous class answers "" -- it has a simple name and that name is
     * empty, which is what {@code Class.getSimpleName()} reports. A class with
     * no InnerClasses entry naming itself is top-level and answers null: its
     * simple name is the last segment of its binary name, which the runtime
     * works out rather than paying for a string.</p>
     */
    private static String simpleNameOf(ClassNode cn) {
        if (cn.innerClasses == null) {
            return null;
        }
        for (Object o : cn.innerClasses) {
            com.codename1.tools.translator.classfile.tree.InnerClassNode icn = (com.codename1.tools.translator.classfile.tree.InnerClassNode) o;
            if (cn.name.equals(icn.name)) {
                // An entry with no name is an anonymous class: it has a simple
                // name, and that name is empty.
                return icn.innerName == null ? "" : icn.innerName;
            }
        }
        return null;
    }

    private void writeClass(DataOutputStream out, ClassNode cn) throws IOException {
        out.writeInt(intern(cn.name));
        out.writeInt(cn.access);
        out.writeUTF(cn.sourceFile == null ? "" : cn.sourceFile);
        // The simple name, from the InnerClasses attribute rather than from the
        // shape of the binary name. `Outer$1` is anonymous and has none,
        // `Outer$1Local` is a local class called Local, and both a nested class
        // and a top-level one may carry a `$` in their own identifier -- so
        // splitting the name cannot tell them apart, and only the attribute
        // knows.
        //
        // The flag says whether javac recorded an entry for this class at all,
        // which is what separates an anonymous class (an entry with no name,
        // whose simple name really is empty) from a top-level one (no entry,
        // whose simple name is the last segment of its binary name -- `$` and
        // all, as `Price$USD` is entitled to be called).
        String recorded = simpleNameOf(cn);
        out.writeBoolean(recorded != null);
        out.writeUTF(recorded == null ? "" : recorded);

        // A supertype is either interpreted (named, resolved after load) or an
        // extern. java/lang/Object is always an extern -- it is the host's.
        String superName = cn.superName == null ? "java/lang/Object" : cn.superName;
        boolean superInterpreted = interpretedNames.contains(superName);
        out.writeBoolean(superInterpreted);
        out.writeInt(superInterpreted ? intern(superName) : externClass(superName));

        List<String> interpIfaces = new ArrayList<String>();
        List<Integer> hostIfaces = new ArrayList<Integer>();
        if (cn.interfaces != null) {
            for (String i : cn.interfaces) {
                if (interpretedNames.contains(i)) {
                    interpIfaces.add(i);
                } else {
                    hostIfaces.add(Integer.valueOf(externClass(i)));
                }
            }
        }
        out.writeInt(interpIfaces.size());
        for (String i : interpIfaces) {
            out.writeInt(intern(i));
        }
        out.writeInt(hostIfaces.size());
        for (Integer i : hostIfaces) {
            out.writeInt(i.intValue());
        }

        List<FieldNode> instanceFields = new ArrayList<FieldNode>();
        List<FieldNode> staticFields = new ArrayList<FieldNode>();
        for (FieldNode fn : cn.fields) {
            if ((fn.access & Opcodes.ACC_STATIC) != 0) {
                staticFields.add(fn);
            } else {
                instanceFields.add(fn);
            }
        }
        out.writeInt(instanceFields.size());
        for (FieldNode fn : instanceFields) {
            out.writeInt(intern(fn.name));
            out.writeInt(intern(fn.desc));
            // Access flags carry `ACC_VOLATILE`, which the interpreter needs
            // to give the read/write a memory barrier -- otherwise a worker-
            // thread handoff through a `volatile boolean ready` would let a
            // reader observe `ready` while the writes it publishes are still
            // stale. Older bundles dropped this; older readers ignore it
            // because they read only the pairs they were built for.
            out.writeInt(fn.access);
        }
        out.writeInt(staticFields.size());
        for (FieldNode fn : staticFields) {
            out.writeInt(intern(fn.name));
            out.writeInt(intern(fn.desc));
            out.writeInt(fn.access);
            // Preserve the ConstantValue attribute (JVMS 4.7.2). javac inlines
            // the constant at every use site, so most GETSTATIC-of-a-final
            // primitive never runs -- but a caller compiled against an older
            // version where the field was not `final`, or bytecode produced
            // by instrumentation, still emits GETSTATIC. Without the
            // constant the reader would initialise the slot to 0 / null and
            // there is no <clinit> assignment to correct it.
            writeConstantValue(out, fn.value);
        }

        out.writeInt(cn.methods.size());
        for (MethodNode mn : cn.methods) {
            writeMethod(out, mn);
        }
    }

    /// A discriminated union that carries the field's ConstantValue.
    /// 0 means absent (the reader falls back to the descriptor's zero); the
    /// other tags name the ASM/JVMS representation of the constant. Boolean,
    /// byte, char and short are stored as an int per JVMS 4.7.2 -- the reader
    /// coerces on the way in using the field descriptor.
    private void writeConstantValue(DataOutputStream out, Object cv) throws IOException {
        if (cv instanceof Integer) {
            out.writeByte(1);
            out.writeInt(((Integer) cv).intValue());
        } else if (cv instanceof Long) {
            out.writeByte(2);
            out.writeLong(((Long) cv).longValue());
        } else if (cv instanceof Float) {
            out.writeByte(3);
            out.writeFloat(((Float) cv).floatValue());
        } else if (cv instanceof Double) {
            out.writeByte(4);
            out.writeDouble(((Double) cv).doubleValue());
        } else if (cv instanceof String) {
            out.writeByte(5);
            out.writeInt(intern((String) cv));
        } else {
            out.writeByte(0);
        }
    }

    private void writeMethod(DataOutputStream out, MethodNode mn) throws IOException {
        out.writeInt(intern(mn.name));
        out.writeInt(intern(mn.desc));
        out.writeInt(mn.access);
        out.writeInt(mn.maxStack);
        out.writeInt(mn.maxLocals);

        if (mn.instructions == null || mn.instructions.size() == 0) {
            out.writeInt(0);   // instruction count
            out.writeInt(0);   // code length
            out.writeInt(0);   // exception entries
            out.writeInt(0);   // line entries
            if (localNames) {
                // Version 8 only: a version 7 bundle has no local table at
                // all, and the reader skips the count for it.
                out.writeInt(0);   // local variable entries
            }
            return;
        }

        Encoded enc = encode(mn);

        out.writeInt(enc.instructionOffsets.size());
        for (Integer off : enc.instructionOffsets) {
            out.writeInt(off.intValue());
        }
        out.writeInt(enc.code.size());
        for (Integer c : enc.code) {
            out.writeInt(c.intValue());
        }
        out.writeInt(enc.exceptions.size() / 4);
        for (Integer e : enc.exceptions) {
            out.writeInt(e.intValue());
        }
        out.writeInt(enc.lines.size() / 2);
        for (Integer l : enc.lines) {
            out.writeInt(l.intValue());
        }
        if (localNames) {
            out.writeInt(enc.locals.size() / 5);
            for (Integer l : enc.locals) {
                out.writeInt(l.intValue());
            }
        }
    }

    private static final class Encoded {
        final List<Integer> code = new ArrayList<Integer>();
        final List<Integer> instructionOffsets = new ArrayList<Integer>();
        final List<Integer> exceptions = new ArrayList<Integer>();
        final List<Integer> lines = new ArrayList<Integer>();
        /// {start, end, slot, name, descriptor} per entry; instruction indices and string indices.
        final List<Integer> locals = new ArrayList<Integer>();
    }

    private Encoded encode(MethodNode mn) {
        Encoded enc = new Encoded();

        // Pass 1: assign an instruction index to every real instruction, so a
        // label can be resolved to the index of the next one. Labels, frames
        // and line markers are not instructions and do not get an index.
        Map<LabelNode, Integer> labelToIndex = new HashMap<LabelNode, Integer>();
        List<AbstractInsnNode> real = new ArrayList<AbstractInsnNode>();
        List<LabelNode> pendingLabels = new ArrayList<LabelNode>();
        for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof LabelNode) {
                pendingLabels.add((LabelNode) insn);
                continue;
            }
            if (insn instanceof LineNumberNode) {
                continue;
            }
            for (LabelNode ln : pendingLabels) {
                labelToIndex.put(ln, Integer.valueOf(real.size()));
            }
            pendingLabels.clear();
            real.add(insn);
        }
        // Labels at the very end (an exception range's exclusive end, most
        // often) resolve one past the last instruction.
        for (LabelNode ln : pendingLabels) {
            labelToIndex.put(ln, Integer.valueOf(real.size()));
        }

        // Line numbers, recorded against the index of the instruction they
        // precede.
        int idx = 0;
        for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof LineNumberNode) {
                LineNumberNode lnn = (LineNumberNode) insn;
                Integer at = labelToIndex.get(lnn.start);
                if (at != null) {
                    enc.lines.add(at);
                    enc.lines.add(Integer.valueOf(lnn.line));
                }
            }
        }

        if (localNames && mn.localVariables != null) {
            for (Object o : mn.localVariables) {
                LocalVariableNode lv = (LocalVariableNode) o;
                Integer s = labelToIndex.get(lv.start);
                Integer e = labelToIndex.get(lv.end);
                if (s != null && e != null) {
                    enc.locals.add(s);
                    enc.locals.add(e);
                    enc.locals.add(Integer.valueOf(lv.index));
                    enc.locals.add(Integer.valueOf(intern(lv.name)));
                    enc.locals.add(Integer.valueOf(intern(lv.desc)));
                }
            }
        }

        // Pass 2: emit.
        for (idx = 0; idx < real.size(); idx++) {
            enc.instructionOffsets.add(Integer.valueOf(enc.code.size()));
            emit(enc, real.get(idx), labelToIndex);
        }

        if (mn.tryCatchBlocks != null) {
            for (Object o : mn.tryCatchBlocks) {
                TryCatchBlockNode tc = (TryCatchBlockNode) o;
                Integer start = labelToIndex.get(tc.start);
                Integer end = labelToIndex.get(tc.end);
                Integer handler = labelToIndex.get(tc.handler);
                if (start == null || end == null || handler == null) {
                    continue;
                }
                enc.exceptions.add(start);
                enc.exceptions.add(end);
                enc.exceptions.add(handler);
                enc.exceptions.add(Integer.valueOf(tc.type == null ? -1 : externClass(tc.type)));
            }
        }
        return enc;
    }

    private void emit(Encoded enc, AbstractInsnNode insn, Map<LabelNode, Integer> labels) {
        int op = insn.getOpcode();
        switch (insn.getType()) {
            case AbstractInsnNode.INSN:
                enc.code.add(Integer.valueOf(op));
                break;
            case AbstractInsnNode.INT_INSN: {
                IntInsnNode i = (IntInsnNode) insn;
                enc.code.add(Integer.valueOf(op));
                enc.code.add(Integer.valueOf(i.operand));
                break;
            }
            case AbstractInsnNode.VAR_INSN: {
                VarInsnNode v = (VarInsnNode) insn;
                enc.code.add(Integer.valueOf(op));
                enc.code.add(Integer.valueOf(v.var));
                break;
            }
            case AbstractInsnNode.TYPE_INSN: {
                TypeInsnNode t = (TypeInsnNode) insn;
                enc.code.add(Integer.valueOf(op));
                enc.code.add(Integer.valueOf(externClass(t.desc)));
                break;
            }
            case AbstractInsnNode.FIELD_INSN: {
                FieldInsnNode f = (FieldInsnNode) insn;
                enc.code.add(Integer.valueOf(op));
                enc.code.add(Integer.valueOf(extern(EXTERN_FIELD, f.owner, f.name, f.desc)));
                break;
            }
            case AbstractInsnNode.METHOD_INSN: {
                MethodInsnNode m = (MethodInsnNode) insn;
                enc.code.add(Integer.valueOf(op));
                enc.code.add(Integer.valueOf(extern(EXTERN_METHOD, m.owner, m.name, m.desc)));
                break;
            }
            case AbstractInsnNode.JUMP_INSN: {
                JumpInsnNode j = (JumpInsnNode) insn;
                Integer target = labels.get(j.label);
                enc.code.add(Integer.valueOf(op));
                enc.code.add(target == null ? Integer.valueOf(-1) : target);
                break;
            }
            case AbstractInsnNode.LDC_INSN: {
                LdcInsnNode l = (LdcInsnNode) insn;
                enc.code.add(Integer.valueOf(op));
                emitLdc(enc, l.cst);
                break;
            }
            case AbstractInsnNode.IINC_INSN: {
                IincInsnNode i = (IincInsnNode) insn;
                enc.code.add(Integer.valueOf(op));
                enc.code.add(Integer.valueOf(i.var));
                enc.code.add(Integer.valueOf(i.incr));
                break;
            }
            case AbstractInsnNode.TABLESWITCH_INSN: {
                TableSwitchInsnNode t = (TableSwitchInsnNode) insn;
                // length, min, max, default, targets...
                List<Integer> body = new ArrayList<Integer>();
                body.add(Integer.valueOf(t.min));
                body.add(Integer.valueOf(t.max));
                body.add(indexOf(labels, t.dflt));
                for (Object lbl : t.labels) {
                    body.add(indexOf(labels, (LabelNode) lbl));
                }
                enc.code.add(Integer.valueOf(op));
                enc.code.add(Integer.valueOf(body.size()));
                enc.code.addAll(body);
                break;
            }
            case AbstractInsnNode.LOOKUPSWITCH_INSN: {
                LookupSwitchInsnNode l = (LookupSwitchInsnNode) insn;
                // length, default, count, (key, target)...
                List<Integer> body = new ArrayList<Integer>();
                body.add(indexOf(labels, l.dflt));
                body.add(Integer.valueOf(l.keys.length));
                for (int i = 0; i < l.keys.length; i++) {
                    body.add(Integer.valueOf(l.keys[i]));
                    body.add(indexOf(labels, (LabelNode) l.labels.get(i)));
                }
                enc.code.add(Integer.valueOf(op));
                enc.code.add(Integer.valueOf(body.size()));
                enc.code.addAll(body);
                break;
            }
            case AbstractInsnNode.MULTIANEWARRAY_INSN: {
                MultiANewArrayInsnNode m = (MultiANewArrayInsnNode) insn;
                enc.code.add(Integer.valueOf(op));
                enc.code.add(Integer.valueOf(externClass(m.desc)));
                enc.code.add(Integer.valueOf(m.dims));
                break;
            }
            case AbstractInsnNode.INVOKE_DYNAMIC_INSN: {
                // Lambdas, method references and string concatenation are
                // gone by now -- InterpLambdaDesugar rewrote them before
                // encoding started. Anything still here is a bootstrap this
                // build does not implement, and there is no runtime
                // invokedynamic to fall back on, so say which one it is.
                InvokeDynamicInsnNode indy = (InvokeDynamicInsnNode) insn;
                throw new IllegalStateException(
                        "invokedynamic against " + indy.bsm.getOwner() + "." + indy.bsm.getName()
                                + " reached the bundle writer, and neither target has a runtime "
                                + "invokedynamic. Lambdas, method references and string "
                                + "concatenation are desugared by InterpLambdaDesugar. This is "
                                + "none of them.");
            }
            default:
                throw new IllegalStateException("unhandled instruction type " + insn.getType()
                        + " (opcode " + op + ")");
        }
    }

    private static Integer indexOf(Map<LabelNode, Integer> labels, LabelNode ln) {
        Integer i = labels.get(ln);
        return i == null ? Integer.valueOf(-1) : i;
    }

    private void emitLdc(Encoded enc, Object cst) {
        if (cst instanceof Integer) {
            enc.code.add(Integer.valueOf(LDC_INT));
            enc.code.add((Integer) cst);
        } else if (cst instanceof Long) {
            // Encoded as a string so the int-array code stream stays uniform;
            // the runtime parses it once at load, not per execution.
            enc.code.add(Integer.valueOf(LDC_LONG));
            enc.code.add(Integer.valueOf(intern(cst.toString())));
        } else if (cst instanceof Float) {
            enc.code.add(Integer.valueOf(LDC_FLOAT));
            // Raw bits, not canonicalising: `floatToIntBits` collapses every
            // NaN pattern into 0x7fc00000, so an LDC of a noncanonical NaN
            // constant would arrive at the interpreter as the canonical one
            // and lose the payload the JVM preserves.
            enc.code.add(Integer.valueOf(Float.floatToRawIntBits(((Float) cst).floatValue())));
        } else if (cst instanceof Double) {
            enc.code.add(Integer.valueOf(LDC_DOUBLE));
            // Raw long bits, interned as the same "long-as-string" format
            // LDC_LONG uses. Encoding via `Double.toString` reduced every NaN
            // to "NaN" and the reader's `Double.parseDouble("NaN")` handed
            // back the canonical 0x7ff8000000000000L, so a bytecode LDC of a
            // noncanonical NaN would round-trip as the canonical one -- and
            // `doubleToRawLongBits` would then see the wrong bits.
            enc.code.add(Integer.valueOf(intern(
                    Long.toString(Double.doubleToRawLongBits(((Double) cst).doubleValue())))));
        } else if (cst instanceof String) {
            enc.code.add(Integer.valueOf(LDC_STRING));
            enc.code.add(Integer.valueOf(intern((String) cst)));
        } else if (cst instanceof Type) {
            enc.code.add(Integer.valueOf(LDC_CLASS));
            enc.code.add(Integer.valueOf(externClass(((Type) cst).getInternalName())));
        } else {
            throw new IllegalStateException("unsupported constant " + cst.getClass().getName());
        }
    }
}
