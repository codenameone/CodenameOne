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
package com.codename1.impl.interp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The device runtime's own guarantees, as distinct from "does it execute
 * bytecode correctly" -- that is the conformance suite's job.
 *
 * <p>These are the properties that make it safe to hand a phone to a stranger
 * with a socket open: a runaway program can be stopped, a program cannot hold
 * the event thread indefinitely, runaway recursion is a diagnosable error
 * rather than a process death, failures name the user's own source lines, and
 * code whose source cannot be shown does not run at all.</p>
 */
class InterpRuntimeContractTest {

    private static InterpRuntime load(String className, String source) throws Exception {
        Path dir = Files.createTempDirectory("interp-contract");
        Path src = dir.resolve(className + ".java");
        Files.write(src, source.getBytes(StandardCharsets.UTF_8));
        javax.tools.JavaCompiler javac = javax.tools.ToolProvider.getSystemJavaCompiler();
        int rc = javac.run(null, null, null, "-g", "-nowarn", "-XDstringConcat=inline",
                "-d", dir.toString(), src.toString());
        if (rc != 0) {
            throw new IllegalStateException("fixture did not compile");
        }
        byte[] bundleBytes = InterpTestHarness.buildBundle(dir, className, source);
        InterpBundle bundle = InterpBundleReader.read(new ByteArrayInputStream(bundleBytes));
        ReflectionInterpLinker linker = new ReflectionInterpLinker();
        ProxyInterpObjectFactory factory = new ProxyInterpObjectFactory(linker);
        InterpRuntime rt = new InterpRuntime(bundle, linker, factory);
        factory.attach(rt);
        return rt;
    }

    /**
     * The package a source declares is read as Java reads it, not by looking at
     * what a line starts with. `/* license *""/ package com.example;` is one
     * ordinary line, and taking it for the default package stored the source
     * under a key the runtime never looks up -- so the push was refused for
     * missing source that had been supplied.
     */
    @Test
    @DisplayName("a package declaration is found past comments and on one line")
    void thePackageIsParsedRatherThanPatternMatched() throws Exception {
        assertEquals("com.example", packageOf(
                "/* license */ package com.example;\npublic class A {}\n"));
        assertEquals("com.example", packageOf(
                "// a comment\n\npackage   com.example  ;\npublic class A {}\n"));
        assertEquals("com.example", packageOf(
                "/*\n * a block\n */\npackage com.example;\n"));
        assertEquals("", packageOf("public class A {}\n"));
        assertEquals("", packageOf("// package com.example;\npublic class A {}\n"));
        // javac decodes \\uXXXX before it reads anything else, so this is a
        // package declaration -- odd, legal, and invisible to a raw scan.
        assertEquals("com.example",
                packageOf("\\u0070ackage com.example;\npublic class A {}\n"));
        assertEquals("", packageOf("\\\\u0070ackage com.example;\npublic class A {}\n"));
        // Kotlin's package declaration has no semicolon; a `;`-only terminator
        // used to skip through the class body and return a garbled key that
        // the reader looked up against nothing.
        assertEquals("com.example",
                packageOfKotlin("package com.example\n\nclass A { fun f() {} }\n"));
        assertEquals("com.example",
                packageOfKotlin("/* license */\npackage com.example\n\nfun main() {}\n"));
        // A Kotlin source may escape reserved-word segments with backticks --
        // `package com.`is`.foo` -- but kotlinc's SourceFile attribute names
        // the file at `com/is/Foo.kt`. Storing it under the raw path with
        // backticks left the reader looking for a source the writer did not
        // key, and the entire push was refused as missing source.
        assertEquals("com.is.foo",
                packageOfKotlin("package com.`is`.foo\n\nfun main() {}\n"));
        // Whitespace *inside* backticks is part of the escaped segment;
        // kotlinc keeps it, so the writer has to as well. Stripping every
        // space folded `com.`foo bar`.baz` to `com.foobar.baz` and the
        // reader then asked for a key nobody had written.
        assertEquals("com.foo bar.baz",
                packageOfKotlin("package com.`foo bar`.baz\n\nfun main() {}\n"));
        // A `package-info.java` may carry an annotation whose argument is a
        // class literal (`@Foo(String.class) package p;`). The `class` in
        // `String.class` is not a type declaration -- the preceding dot
        // proves it -- so the scanner must not stop there. Stopping used to
        // return the default package for a file that declared one, key its
        // source at the wrong path, and get the whole push refused.
        assertEquals("p", packageOf(
                "@p.A(String.class)\npackage p;\n"));
        // Kotlin spells the class literal with `::class`. Same problem, same
        // fix: the `class` after `::` is the literal, not a declaration.
        assertEquals("p", packageOfKotlin(
                "@file:A(String::class)\npackage p\n\nfun main() {}\n"));
        // Kotlin's `"""..."""` raw strings (and Java text blocks) contain
        // lone `"` characters. Treating each quote as its own delimiter
        // exposed a fake `package` word inside the literal and stored the
        // source at the wrong key; the whole push was then refused as
        // missing source. The scanner has to recognise the triple-quote as
        // one token.
        assertEquals("real.p", packageOfKotlin(
                "@file:Tag(\"\"\"x\" package fake \"\"\")\npackage real.p\n\nfun main() {}\n"));
        // A `package-info.java` annotation whose argument is an array
        // initializer -- `@p.A({String.class}) package p;` -- contains a
        // `{` before the package keyword. Stopping at the first `{`
        // returned the default package for a file that declared one;
        // paren tracking lets the scanner recognise the brace as part of
        // the annotation's array value rather than the class body.
        assertEquals("p", packageOf(
                "@p.A({String.class})\npackage p;\n"));
        // Kotlin annotations may name themselves through backtick-escaped
        // identifiers -- `@file:com.foo.`package`.Ann` -- and the word
        // inside the backticks is *not* the package keyword. Recognising
        // it as such returned garbled text from the annotation line as
        // the package and refused the real `package real.pkg` on the
        // next line as source-less.
        assertEquals("real.pkg", packageOfKotlin(
                "@file:com.foo.`package`.Ann\npackage real.pkg\n\nfun main() {}\n"));
        // Java's backslash-u preprocessing runs before tokenisation and
        // would decode an escape spelled 005c u 0022 (a quote) into a bare
        // quote before comments and strings are stripped. Kotlin does not
        // preprocess -- the escape only lives inside a string literal.
        // Running the Java expansion on a Kotlin source turns that inner
        // escape into a synthetic quote delimiter that swallows the real
        // `package` line and refuses the push.
        String kotlin = "@file:Suppress(\"" + "\\" + "u0022 package fake\")\n"
                + "package real.p\n\nfun main() {}\n";
        assertEquals("real.p", packageOfKotlin(kotlin));
        // Kotlin block comments nest -- a legal source can open one comment
        // inside another. A non-nesting scanner would close the outer at
        // the inner `*/` and read `package fake;` as the declaration.
        assertEquals("real.pkg", packageOfKotlin(
                "/* outer /* inner */ package fake; */ package real.pkg\n\nfun main() {}\n"));
        // A Kotlin package header ends at the first line break, and the
        // line break can live inside a block comment. Blanking the whole
        // comment with a single space would drop the newline and the
        // scanner would keep eating `class Test` as part of the package
        // name (`fooclassTest`).
        assertEquals("foo", packageOfKotlin(
                "package foo /*\n comment */ class Test\n"));
        // A Java package declaration terminates at `;`, so a line break
        // inside the name is legal (`package com.\nexample;`). Stopping
        // at the newline would key the source at `com/` and refuse the
        // real `com/example/...` classes as missing source.
        assertEquals("com.example", packageOf(
                "package com.\nexample;\npublic class A {}\n"));
        // Java text blocks process backslash escapes, so `\"""` inside
        // the block is an escaped quote followed by two quotes -- the
        // block stays open. Treating the three quotes as the closing
        // delimiter would expose the fake `package` word after the
        // block and refuse `real/package-info.java` as missing source.
        assertEquals("real", packageOf(
                "@Foo(\"\"\"\n" + "text \\\"\"\" package fake \"\"\")\n"
                + "package real;\n"));
        // A Kotlin backtick-escaped segment may contain characters that
        // are terminators outside the escape: `package foo.`a{b`.Test`
        // has `{` inside the backticks and kotlinc keeps it as part of
        // the package name. Stopping at `{` would cut the name to `foo`
        // and refuse the class as missing source.
        assertEquals("foo.a{b", packageOfKotlin(
                "package foo.`a{b`\n\nclass Test\n"));
        // Kotlin treats a newline following a `.` as whitespace -- the
        // qualified identifier can't end on a dot, so the header keeps
        // reading on the next line. Stopping at the newline would key
        // the source at `com/` and refuse the emitted `com/example/...`
        // class as missing its source.
        assertEquals("com.example", packageOfKotlin(
                "package com.\nexample\n\nclass A\n"));
        // Same shape but with a CRLF pair -- Windows-authored sources
        // reach the scanner with `\r\n`, and the check has to look past
        // the trailing `\r` when deciding whether the last significant
        // token was a dot.
        assertEquals("com.example", packageOfKotlin(
                "package com.\r\nexample\r\n\r\nclass A\r\n"));
    }

    private static String packageOf(String source) throws Exception {
        Class<?> writer = Class.forName("com.codename1.tools.translator.InterpBundleWriter");
        return (String) writer.getMethod("packageOf", String.class).invoke(null, source);
    }

    private static String packageOfKotlin(String source) throws Exception {
        Class<?> writer = Class.forName("com.codename1.tools.translator.InterpBundleWriter");
        return (String) writer.getMethod("packageOf", String.class, String.class)
                .invoke(null, source, "Foo.kt");
    }

    /**
     * A package-private method is overridden only from inside its own package
     * (JVMS 5.4.5). A public method of the same signature in another package is
     * a different method that happens to share a name, and dispatch that
     * followed the receiver ran it instead -- silently changing what a library
     * class does when a program subclasses it from its own package.
     */
    @Test
    @DisplayName("a package-private method is not overridden from another package")
    void packagePrivateMethodsAreNotOverriddenAcrossPackages() throws Throwable {
        Path dir = Files.createTempDirectory("interp-packages");
        String aSource = "package a;\n"
                + "public class A {\n"
                + "  String label() { return \"a\"; }\n"
                + "  public String value() { return \"v:\" + label(); }\n"
                + "}\n";
        String bSource = "package b;\n"
                + "public class B extends a.A {\n"
                + "  public String label() { return \"b\"; }\n"
                + "  public static String call() { return new B().value(); }\n"
                + "  public static String own() { return new B().label(); }\n"
                + "  public static void main(String[] args) { }\n"
                + "}\n";
        Files.createDirectories(dir.resolve("a"));
        Files.createDirectories(dir.resolve("b"));
        Path aFile = dir.resolve("a/A.java");
        Path bFile = dir.resolve("b/B.java");
        Files.write(aFile, aSource.getBytes(StandardCharsets.UTF_8));
        Files.write(bFile, bSource.getBytes(StandardCharsets.UTF_8));
        javax.tools.JavaCompiler javac = javax.tools.ToolProvider.getSystemJavaCompiler();
        int rc = javac.run(null, null, null, "-g", "-nowarn", "-XDstringConcat=inline",
                "-d", dir.toString(), aFile.toString(), bFile.toString());
        assertEquals(0, rc, "the two-package fixture should compile");

        byte[] bundleBytes = InterpTestHarness.buildBundle(dir, "b/B",
                new String[]{"a/A.java", "b/B.java"}, new String[]{aSource, bSource});
        InterpBundle bundle = InterpBundleReader.read(new ByteArrayInputStream(bundleBytes));
        ReflectionInterpLinker linker = new ReflectionInterpLinker();
        ProxyInterpObjectFactory factory = new ProxyInterpObjectFactory(linker);
        InterpRuntime rt = new InterpRuntime(bundle, linker, factory);
        factory.attach(rt);

        InterpClass b = bundle.findClass("b/B");
        // The JVM answers "v:a" here -- B.label() does not override a's -- and
        // "b" for the call B makes on itself.
        assertEquals("v:a", rt.invoke(b.declaredMethod("call", "()Ljava/lang/String;"),
                null, new Object[0]));
        assertEquals("b", rt.invoke(b.declaredMethod("own", "()Ljava/lang/String;"),
                null, new Object[0]));
    }

    /**
     * `invokevirtual A.m` on `abstract class A implements I {}` where I.m is
     * abstract must still resolve; reflection's virtual dispatch will run
     * the concrete override on the receiver. Filtering abstracts out of the
     * interface-candidate pool made this throw NoSuchMethodException and
     * killed any pushed call to a method inherited only through an
     * interface via an abstract superclass.
     */
    @Test
    @DisplayName("class-owner resolution finds an interface method inherited only as abstract")
    void classOwnerResolutionFindsInheritedAbstractInterfaceMethod() throws Throwable {
        ReflectionInterpLinker linker = new ReflectionInterpLinker();
        Object r = linker.invokeVirtual(new SiblingConcrete(),
                "com/codename1/impl/interp/InterpRuntimeContractTest$SiblingAbstract",
                "compute", "()I", new Object[0]);
        assertEquals(Integer.valueOf(42), r);
    }

    interface SiblingProducer {
        int compute();
    }

    abstract static class SiblingAbstract implements SiblingProducer {
    }

    static class SiblingConcrete extends SiblingAbstract {
        public int compute() { return 42; }
    }

    /**
     * `invokevirtual B.m` on `class A { private int m() {} } class B extends A
     * implements I { }` where `I` declares `m` resolves to `A.m` (private) --
     * and the JVM then raises IllegalAccessError because private methods
     * aren't inherited. The linker was walking the superclass chain, hitting
     * the private declaration, calling `setAccessible(true)` and invoking it,
     * silently running a method the JVM refuses to.
     */
    @Test
    @DisplayName("class-owner resolution refuses to inherit a superclass's private method")
    void inheritedPrivateMethodsAreRejectedRatherThanCalled() throws Throwable {
        ReflectionInterpLinker linker = new ReflectionInterpLinker();
        try {
            linker.invokeVirtual(new PrivateSubject(),
                    "com/codename1/impl/interp/InterpRuntimeContractTest$PrivateSubject",
                    "hidden", "()I", new Object[0]);
            throw new AssertionError("private-on-superclass call should have been refused");
        } catch (IllegalAccessError expected) {
            // The linker matched the JVM's behaviour rather than bypassing
            // it via setAccessible; nothing more to check.
        }
    }

    static class PrivateBase {
        @SuppressWarnings("unused")
        private int hidden() { return 7; }
    }

    static class PrivateSubject extends PrivateBase {
    }

    /**
     * JVMS 5.4.3.2 selects a superinterface's field ahead of a superclass's,
     * so <code>B extends A implements I</code> with private static
     * <code>A.X</code> and public static <code>I.X</code> resolves
     * <code>B.X</code> as <code>I.X</code>. The linker used to walk the
     * superclass chain first, find <code>A.X</code>, and answer with it via
     * <code>setAccessible</code> -- a value valid Java can never observe.
     */
    @Test
    @DisplayName("field resolution prefers a superinterface's field over the superclass's")
    void fieldResolutionPrefersSuperinterfaceOverSuperclass() throws Throwable {
        ReflectionInterpLinker linker = new ReflectionInterpLinker();
        Object value = linker.getStatic(
                "com/codename1/impl/interp/InterpRuntimeContractTest$FieldSubject",
                "X", "I");
        assertEquals(9, ((Integer) value).intValue(),
                "resolution should have selected I.X, not the private A.X");
    }

    static class FieldBase {
        @SuppressWarnings("unused")
        private static int X = 3;
    }

    interface FieldMixin {
        int X = 9;
    }

    static class FieldSubject extends FieldBase implements FieldMixin {
    }

    /**
     * Descriptors carry a return type but <code>getDeclaredMethod</code> does
     * not: a pushed call to <code>String value()</code> would otherwise bind
     * to an installed <code>Object value()</code> when the host revision
     * broadened the return, and the interpreter would then treat the returned
     * object as if the descriptor still held. JVMS 5.4.3.3 requires all three
     * parts to match, so a mismatch is <code>NoSuchMethodError</code>.
     */
    @Test
    @DisplayName("method resolution refuses a candidate whose return type differs")
    void methodResolutionRefusesADifferentReturnType() throws Throwable {
        ReflectionInterpLinker linker = new ReflectionInterpLinker();
        try {
            linker.invokeVirtual(new ReturnBroadener(),
                    "com/codename1/impl/interp/InterpRuntimeContractTest$ReturnBroadener",
                    "value", "()Ljava/lang/String;", new Object[0]);
            throw new AssertionError("bind against Object return should have been refused");
        } catch (NoSuchMethodException expected) {
            // JVMS 5.4.3.3 -- name and parameters agree but the return does not.
        }
    }

    static class ReturnBroadener {
        public Object value() { return "installed"; }
    }

    /**
     * Field resolution has the same three-part identity as method resolution.
     * Binding a pushed <code>Ljava/lang/String;</code> read against an
     * installed <code>Object</code> field returns storage of the wrong shape
     * -- and where the change crosses the primitive/reference line the caller
     * reads a raw slot as an object reference. The linker skips a candidate
     * whose declared type does not match the descriptor.
     */
    @Test
    @DisplayName("field resolution refuses a candidate whose type differs")
    void fieldResolutionRefusesADifferentType() throws Throwable {
        ReflectionInterpLinker linker = new ReflectionInterpLinker();
        try {
            linker.getStatic(
                    "com/codename1/impl/interp/InterpRuntimeContractTest$FieldBroadener",
                    "x", "Ljava/lang/String;");
            throw new AssertionError("bind against String field should have been refused");
        } catch (NoSuchFieldException expected) {
            // The declared type is Object, not String -- JVMS 5.4.3.2 refuses.
        }
    }

    static class FieldBroadener {
        @SuppressWarnings("unused")
        public static Object x = "installed";
    }

    /**
     * If a host method changed from instance to static between the bundle's
     * compile and the installed framework, <code>Method.invoke(target, ...)</code>
     * would ignore the receiver and quietly run it as a class-level call. The
     * JVM raises <code>IncompatibleClassChangeError</code>; the linker mirrors
     * that at both <code>invokevirtual</code> and <code>invokespecial</code>
     * sites (and already refuses the opposite at <code>invokestatic</code>).
     */
    @Test
    @DisplayName("virtual invocation refuses a method that became static")
    void virtualInvocationRefusesAMethodThatBecameStatic() throws Throwable {
        ReflectionInterpLinker linker = new ReflectionInterpLinker();
        try {
            linker.invokeVirtual(new NowStatic(),
                    "com/codename1/impl/interp/InterpRuntimeContractTest$NowStatic",
                    "run", "()V", new Object[0]);
            throw new AssertionError("virtual bind to a static should have been refused");
        } catch (IncompatibleClassChangeError expected) {
            // JVMS 5.4.3.3 -- invokevirtual against a static is an ICCE.
        }
    }

    static class NowStatic {
        public static void run() {
        }
    }

    /**
     * The same shape as the method static/instance check, one level up:
     * a bundle compiled against a public/protected method the installed
     * framework has since made private would otherwise bind through
     * <code>invokevirtual</code>, since <code>setAccessible(true)</code>
     * would gladly call the private declaration. The JVM raises
     * <code>IllegalAccessError</code> (nestmate access requires
     * <code>invokespecial</code>); the linker mirrors that at
     * <code>invokeVirtual</code>, and leaves <code>invokeSpecial</code>
     * unaffected because super / init / nestmate targets are its whole
     * purpose.
     */
    @Test
    @DisplayName("virtual invocation refuses a method that became private")
    void virtualInvocationRefusesAMethodThatBecamePrivate() throws Throwable {
        ReflectionInterpLinker linker = new ReflectionInterpLinker();
        try {
            linker.invokeVirtual(new NowPrivate(),
                    "com/codename1/impl/interp/InterpRuntimeContractTest$NowPrivate",
                    "run", "()V", new Object[0]);
            throw new AssertionError("virtual bind to a private method should have been refused");
        } catch (IllegalAccessError expected) {
            // JVMS 5.4.3.3 -- invokevirtual against a private method is an IAE.
        }
    }

    static class NowPrivate {
        @SuppressWarnings("unused")
        private void run() {
        }
    }

    /**
     * Same shape for statics: a host static method the installed framework
     * has since narrowed to private is only callable from inside the
     * declaring class; pushed code is not that, so
     * <code>invokeStatic</code> raises <code>IllegalAccessError</code> too.
     */
    @Test
    @DisplayName("static invocation refuses a static method that became private")
    void staticInvocationRefusesAMethodThatBecamePrivate() throws Throwable {
        ReflectionInterpLinker linker = new ReflectionInterpLinker();
        try {
            linker.invokeStatic(
                    "com/codename1/impl/interp/InterpRuntimeContractTest$NowPrivateStatic",
                    "run", "()V", new Object[0]);
            throw new AssertionError("static bind to a private method should have been refused");
        } catch (IllegalAccessError expected) {
            // JVMS 5.4.4 -- invokestatic from outside the declaring class of
            // a private method is IllegalAccessError.
        }
    }

    static class NowPrivateStatic {
        @SuppressWarnings("unused")
        private static void run() {
        }
    }

    /**
     * A field that changed instance/static between the bundle's compile and
     * the installed framework must not bind through the opposite access
     * opcode: <code>Field.get(target)</code> silently ignores the receiver
     * on a static slot, and <code>Field.get(null)</code> on an instance
     * slot throws an uninformative NPE. The JVM raises
     * <code>IncompatibleClassChangeError</code>; the linker mirrors that
     * at both the get/set instance sites (<code>GETFIELD/PUTFIELD</code>)
     * and the get/set static sites (<code>GETSTATIC/PUTSTATIC</code>).
     */
    @Test
    @DisplayName("static field access refuses an instance field")
    void staticFieldAccessRefusesAnInstanceField() throws Throwable {
        ReflectionInterpLinker linker = new ReflectionInterpLinker();
        try {
            linker.getStatic(
                    "com/codename1/impl/interp/InterpRuntimeContractTest$WasStatic",
                    "value", "I");
            throw new AssertionError("static read of an instance field should have been refused");
        } catch (IncompatibleClassChangeError expected) {
            // JVMS 5.4.3.2 -- static access of an instance field is an ICCE.
        }
    }

    @Test
    @DisplayName("instance field access refuses a static field")
    void instanceFieldAccessRefusesAStaticField() throws Throwable {
        ReflectionInterpLinker linker = new ReflectionInterpLinker();
        try {
            linker.getField(new WasInstance(),
                    "com/codename1/impl/interp/InterpRuntimeContractTest$WasInstance",
                    "value", "I");
            throw new AssertionError("instance read of a static field should have been refused");
        } catch (IncompatibleClassChangeError expected) {
            // JVMS 5.4.3.2 -- instance access of a static field is an ICCE.
        }
    }

    static class WasStatic {
        @SuppressWarnings("unused")
        public int value = 3;
    }

    static class WasInstance {
        @SuppressWarnings("unused")
        public static int value = 3;
    }

    /**
     * A host field whose access modifier the installed framework has since
     * narrowed to <code>private</code> must not bind. <code>setAccessible</code>
     * would otherwise let the read/write through silently, and the JVM
     * raises <code>IllegalAccessError</code> for GET/PUT against a private
     * field from outside the declaring class. Field access has no
     * <code>invokespecial</code>-equivalent legitimate route.
     */
    @Test
    @DisplayName("field access refuses a field that became private")
    void fieldAccessRefusesAFieldThatBecamePrivate() throws Throwable {
        ReflectionInterpLinker linker = new ReflectionInterpLinker();
        try {
            linker.getStatic(
                    "com/codename1/impl/interp/InterpRuntimeContractTest$WasPublicField",
                    "value", "I");
            throw new AssertionError("read of a now-private field should have been refused");
        } catch (IllegalAccessError expected) {
            // JVMS 6.5.getstatic -- private outside declaring class is IAE.
        }
    }

    static class WasPublicField {
        @SuppressWarnings("unused")
        private static int value = 3;
    }

    /**
     * Same shape for constructors: <code>getDeclaredConstructor</code> finds
     * it, but <code>setAccessible</code> would let <code>new Host(...)</code>
     * succeed against a stale binding when the constructor is now private.
     */
    @Test
    @DisplayName("construct refuses a constructor that became private")
    void constructRefusesAConstructorThatBecamePrivate() throws Throwable {
        ReflectionInterpLinker linker = new ReflectionInterpLinker();
        try {
            linker.construct(WasPublicCtor.class, "()V", new Object[0]);
            throw new AssertionError("new on a now-private constructor should have been refused");
        } catch (IllegalAccessError expected) {
            // JVMS 6.5.invokespecial for <init> -- private outside declaring class is IAE.
        }
    }

    static class WasPublicCtor {
        private WasPublicCtor() {
        }
    }

    /**
     * A pushed class literal handed to a host method's {@code Object}
     * parameter is passed through as the {@link InterpClass} token itself,
     * so token identity survives -- a {@code List<Class>} that stores
     * {@code Pushed.class} and reads it back gets the same reference.
     * <code>String.valueOf(Pushed.class)</code> and
     * <code>System.out.println(Pushed.class)</code> would otherwise call
     * <code>InterpClass.toString()</code> directly (not the interpreter's
     * class-call handling) and print
     * <code>com.codename1.impl.interp.InterpClass@1a2b3c</code>. The
     * <code>toString()</code> override lines the interpreted answer up
     * with what {@link java.lang.Class#toString} produces on the JVM.
     */
    @Test
    @DisplayName("InterpClass.toString formats like Class.toString for host consumers")
    void interpClassToStringMatchesClassToString() throws Throwable {
        InterpClass ordinary = new InterpClass("com/example/Pushed");
        assertEquals("class com.example.Pushed", ordinary.toString());
        InterpClass iface = new InterpClass("com/example/Marker");
        iface.accessFlags = 0x0200;
        assertEquals("interface com.example.Marker", iface.toString());
        InterpClass arr = ordinary.arrayType();
        assertEquals("class [Lcom.example.Pushed;", arr.toString());
    }


    /**
     * A pushed program that never returns has to be stoppable, or the Stop
     * button is decoration and the only recovery is killing the app. The
     * existing BeanShell playground has no such check.
     */
    @Test
    @DisplayName("a runaway loop can be cancelled from another thread")
    void aRunawayLoopCanBeCancelled() throws Exception {
        final InterpRuntime rt = load("Spin",
                "public class Spin { public static void main(String[] a) {"
                + " long n = 0; while (true) { n++; } }}");
        rt.setEdtBudgetMs(0);

        final AtomicReference<Throwable> outcome = new AtomicReference<Throwable>();
        Thread runner = new Thread(new Runnable() {
            public void run() {
                try {
                    rt.runMain(new String[0]);
                } catch (Throwable t) {
                    outcome.set(t);
                }
            }
        });
        runner.start();
        Thread.sleep(300);
        rt.requestCancel();
        runner.join(15000);

        assertTrue(!runner.isAlive(), "the interpreter did not stop when asked");
        Throwable t = outcome.get();
        assertNotNull(t, "cancelling should surface as a throwable");
        assertTrue(unwrap(t) instanceof InterpCancelled,
                "expected cancellation, got " + unwrap(t));
    }

    /**
     * Holding the event thread is the failure users actually hit. The budget
     * turns it into an error naming the elapsed time rather than a frozen app.
     */
    @Test
    @DisplayName("a program that never yields is stopped by the EDT budget")
    void theEdtBudgetStopsANonYieldingProgram() throws Throwable {
        InterpRuntime rt = load("Hog",
                "public class Hog { public static void main(String[] a) {"
                + " long n = 0; while (true) { n++; } }}");
        rt.setEdtBudgetMs(250);

        long started = System.currentTimeMillis();
        final InterpRuntime runtime = rt;
        Throwable e = runWhereTheBudgetApplies(new Runnable() {
            public void run() {
                try {
                    runtime.runMain(new String[0]);
                } catch (RuntimeException re) {
                    throw re;
                } catch (Throwable t) {
                    throw new IllegalStateException(t);
                }
            }
        });
        assertNotNull(e, "expected the EDT budget to fire");
        assertTrue(unwrap(e) instanceof InterpCancelled,
                "expected cancellation, got " + unwrap(e));
        long elapsed = System.currentTimeMillis() - started;
        assertTrue(elapsed < 15000,
                "the budget should fire promptly, took " + elapsed + "ms");
        assertTrue(e.getMessage().indexOf("without yielding") > 0,
                "the message should explain why, was: " + e.getMessage());
    }

    /// Time the host spent is not the program's to answer for.
    ///
    /// `invokeAndBlock`, a network read or a dialog can sit for seconds, and
    /// the budget is about interpreted code that never yields. Suppressing the
    /// check for the duration of a host call is not enough: the entry clock
    /// kept running, so the first checkpoint after a long call tripped on time
    /// the host had spent and every program that waited for anything died on
    /// its next loop.
    @Test
    @DisplayName("time inside a host call is not charged to the EDT budget")
    void aLongHostCallDoesNotSpendTheBudget() throws Throwable {
        InterpRuntime rt = load("Waiter",
                "public class Waiter {"
                + " public static void main(String[] a) {"
                + "   try { Thread.sleep(1500); } catch (InterruptedException e) { }"
                + "   int n = 0; for (int i = 0; i < 20000; i++) { n += i; }"
                + "   System.out.println(n); } }");
        rt.setEdtBudgetMs(800);

        final InterpRuntime runtime = rt;
        Throwable e = runWhereTheBudgetApplies(new Runnable() {
            public void run() {
                try {
                    runtime.runMain(new String[0]);
                } catch (RuntimeException re) {
                    throw re;
                } catch (Throwable t) {
                    throw new IllegalStateException(t);
                }
            }
        });
        assertNull(e, "waiting on the host should not spend the budget, got "
                + (e == null ? "" : String.valueOf(unwrap(e))));
    }

    /// The budget covers one entry into the interpreter, not the session.
    ///
    /// A real application's callbacks arrive long after its main returned --
    /// every button press is one -- and each is a fresh entry. Measuring from
    /// the start of the run instead made the budget expire once and stay
    /// expired, so every later callback failed instantly with "ran without
    /// yielding" having executed nothing.
    @Test
    @DisplayName("a callback long after main still gets a full budget")
    void theBudgetIsPerEntryNotPerSession() throws Throwable {
        InterpRuntime rt = load("Later",
                "public class Later {"
                + " public static void main(String[] a) { }"
                + " public static int work() {"
                + "   int n = 0; for (int i = 0; i < 200000; i++) { n += i; } return n; } }");
        rt.setEdtBudgetMs(2000);
        rt.runMain(new String[0]);

        // Longer than the budget, so a session-wide clock would already be spent.
        Thread.sleep(2200);

        InterpClass c = rt.getBundle().findClass("Later");
        InterpMethod work = c.declaredMethod("work", "()I");
        assertNotNull(work, "work() should be present");
        Object result = rt.invoke(work, null, new Object[0]);
        // Computed the same way rather than hard-coded, so the assertion says
        // "the same as Java" instead of encoding an arithmetic slip.
        int expected = 0;
        for (int i = 0; i < 200000; i++) {
            expected += i;
        }
        assertEquals(Integer.valueOf(expected), result,
                "the callback should run to completion");
    }

    /**
     * Recursion that catches its own StackOverflowError and recurses again
     * takes no back edge, and back edges were the only place progress was
     * counted -- so the Stop button had nothing to act on and the event thread
     * was held for good.
     */
    @Test
    @DisplayName("recursion that swallows its own overflow can still be stopped")
    void recursionWithoutBackEdgesIsStillCancellable() throws Throwable {
        final InterpRuntime rt = load("Swallow",
                "public class Swallow {"
                + " static int f(int n) {"
                + "   try { return f(n + 1); }"
                + "   catch (StackOverflowError e) { return f(n + 1); } }"
                + " public static void main(String[] a) { f(0); } }");
        final AtomicReference<Throwable> outcome = new AtomicReference<Throwable>();
        // A small stack on purpose: the interpreter's own Java stack then
        // overflows before the interpreted depth cap, as it did on CI runners
        // (whose default is smaller than a desktop's), and the cancellation
        // has to survive a real StackOverflowError raised while it is built.
        Thread runner = new Thread(null, new Runnable() {
            public void run() {
                try {
                    rt.runMain(new String[0]);
                } catch (Throwable t) {
                    outcome.set(t);
                }
            }
        }, "swallow", 256 * 1024);
        runner.start();
        Thread.sleep(300);
        rt.requestCancel();
        runner.join(15000);
        assertTrue(!runner.isAlive(), "the interpreter did not stop when asked");
        assertTrue(unwrap(outcome.get()) instanceof InterpCancelled,
                "expected cancellation, got " + unwrap(outcome.get()));
    }

    /** Runaway recursion must be diagnosable, not a native stack overflow. */
    @Test
    @DisplayName("unbounded recursion raises a StackOverflowError with an interpreted trace")
    void unboundedRecursionIsBounded() throws Throwable {
        InterpRuntime rt = load("Deep",
                "public class Deep { static int f(int n) { return f(n + 1); }"
                + " public static void main(String[] a) { System.out.println(f(0)); } }");
        rt.setEdtBudgetMs(0);
        rt.setMaxDepth(64);

        try {
            rt.runMain(new String[0]);
            throw new AssertionError("expected the depth cap to fire");
        } catch (InterpThrowable e) {
            assertTrue(e.getThrown() instanceof StackOverflowError,
                    "expected StackOverflowError, got " + e.getThrown());
            String[] stack = e.getInterpretedStack();
            assertTrue(stack.length > 0, "an interpreted trace should be captured");
            assertTrue(stack[0].startsWith("Deep.f("),
                    "innermost frame should be the recursing method, was " + stack[0]);
            assertTrue(stack[0].indexOf("Deep.java:") > 0,
                    "the frame should name the user's source line, was " + stack[0]);
        }
    }

    /**
     * A failure has to point at the user's code. A real stack trace would name
     * the interpreter's frames, which tells the user nothing about their bug.
     */
    @Test
    @DisplayName("an uncaught failure reports the user's own source lines")
    void failuresNameUserSourceLines() throws Throwable {
        InterpRuntime rt = load("Boom",
                "public class Boom {\n"
                + "  static int div(int a, int b) {\n"
                + "    return a / b;\n"
                + "  }\n"
                + "  public static void main(String[] args) {\n"
                + "    System.out.println(div(1, 0));\n"
                + "  }\n"
                + "}\n");
        rt.setEdtBudgetMs(0);

        try {
            rt.runMain(new String[0]);
            throw new AssertionError("expected an ArithmeticException");
        } catch (InterpThrowable e) {
            assertTrue(e.getThrown() instanceof ArithmeticException,
                    "expected ArithmeticException, got " + e.getThrown());
            String trace = e.getInterpretedStackTrace();
            assertTrue(trace.indexOf("Boom.div(Boom.java:3)") > 0,
                    "trace should point at the division, was:\n" + trace);
            assertTrue(trace.indexOf("Boom.main(Boom.java:6)") > 0,
                    "trace should include the caller, was:\n" + trace);
        }
    }

    /**
     * `catch (E e) { throw e; }` is Java's usual pattern for filtering. The
     * IDE has to see the site the exception was originally raised at, not the
     * `throw e` a handler happened to run through, because the rethrow site is
     * uninformative -- it is where a caller decided not to handle the failure,
     * not where the failure happened.
     */
    @Test
    @DisplayName("a rethrown exception keeps the original throw site in its trace")
    void rethrowPreservesOriginalStack() throws Throwable {
        InterpRuntime rt = load("Rethrow",
                "public class Rethrow {\n"
                + "  static void inner() { throw new IllegalStateException(\"boom\"); }\n"
                + "  static void middle() {\n"
                + "    try { inner(); }\n"
                + "    catch (IllegalStateException e) { throw e; }\n"
                + "  }\n"
                + "  public static void main(String[] a) { middle(); }\n"
                + "}\n");
        rt.setEdtBudgetMs(0);

        try {
            rt.runMain(new String[0]);
            throw new AssertionError("expected the exception to escape");
        } catch (Throwable outer) {
            Throwable e = outer instanceof InterpThrowable ? ((InterpThrowable) outer).getCause() : outer;
            if (e == null) {
                e = outer;
            }
            String[] stack = rt.interpretedStackFor(e);
            assertTrue(stack != null && stack.length > 0,
                    "the rethrown exception should still carry the interpreted stack");
            assertTrue(stack[0].startsWith("Rethrow.inner("),
                    "the innermost frame should be the original throw site, was " + stack[0]);
        }
    }

    /**
     * Apple allows an app to download and run code only where the user can see
     * and edit the source (guideline 2.5.2). The runtime enforces that rather
     * than relying on the tool chain to have included it.
     */
    @Test
    @DisplayName("a bundle without sources is refused")
    void aBundleWithoutSourcesIsRefused() throws Exception {
        Path dir = Files.createTempDirectory("interp-nosource");
        String source = "public class Bare { public static void main(String[] a) {} }";
        Path src = dir.resolve("Bare.java");
        Files.write(src, source.getBytes(StandardCharsets.UTF_8));
        javax.tools.ToolProvider.getSystemJavaCompiler()
                .run(null, null, null, "-g", "-nowarn", "-d", dir.toString(), src.toString());

        Class<?> writerClass = Class.forName("com.codename1.tools.translator.InterpBundleWriter");
        Object writer = writerClass.getDeclaredConstructor().newInstance();
        Class.forName("com.codename1.tools.translator.InterpBundleFiles").getMethod("addClassFile", writerClass, java.io.File.class)
                .invoke(null, writer, dir.resolve("Bare.class").toFile());
        writerClass.getMethod("setMainClass", String.class).invoke(writer, "Bare");
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        writerClass.getMethod("write", java.io.OutputStream.class).invoke(writer, bos);

        final byte[] bundleBytes = bos.toByteArray();
        java.io.IOException e = assertThrows(java.io.IOException.class,
                new org.junit.jupiter.api.function.Executable() {
                    public void execute() throws Throwable {
                        InterpBundleReader.read(new ByteArrayInputStream(bundleBytes));
                    }
                });
        assertTrue(e.getMessage().indexOf("source") >= 0,
                "the refusal should say why, was: " + e.getMessage());
    }

    /**
     * A bundle built by a newer SDK than the installed app must fail with a
     * clear message. The app ships on a store cadence and the SDK does not, so
     * this mismatch is normal rather than exceptional.
     */
    @Test
    @DisplayName("a bundle from an unknown format version is refused by version")
    void anUnknownFormatVersionIsRefused() throws Exception {
        Path dir = Files.createTempDirectory("interp-version");
        String source = "public class V { public static void main(String[] a) {} }";
        Files.write(dir.resolve("V.java"), source.getBytes(StandardCharsets.UTF_8));
        javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "-g", "-nowarn", "-d", dir.toString(), dir.resolve("V.java").toString());
        byte[] good = InterpTestHarness.buildBundle(dir, "V", source);

        final byte[] tampered = good.clone();
        // Bytes 4..7 are the version, immediately after the magic word.
        tampered[4] = 0;
        tampered[5] = 0;
        tampered[6] = 0;
        tampered[7] = 99;

        java.io.IOException e = assertThrows(java.io.IOException.class,
                new org.junit.jupiter.api.function.Executable() {
                    public void execute() throws Throwable {
                        InterpBundleReader.read(new ByteArrayInputStream(tampered));
                    }
                });
        assertTrue(e.getMessage().indexOf("version") >= 0,
                "the refusal should mention the version, was: " + e.getMessage());
    }

    /**
     * An interpreted class implementing a host interface has to be usable
     * <em>as</em> that interface by host code that has never heard of it. This
     * is the half of the object-factory problem that reflection solves
     * completely; extending a host class is the half that needs a per-platform
     * mechanism.
     */
    @Test
    @DisplayName("an interpreted class implementing a host interface is callable from host code")
    void anInterpretedClassCanImplementAHostInterface() throws Throwable {
        InterpRuntime rt = load("Callback",
                "import java.util.concurrent.Callable;\n"
                + "public class Callback implements Callable<String> {\n"
                + "  private final String tag;\n"
                + "  public Callback(String tag) { this.tag = tag; }\n"
                + "  public String call() { return \"called:\" + tag; }\n"
                + "  public static Object make() { return new Callback(\"x\"); }\n"
                + "  public static void main(String[] a) {}\n"
                + "}\n");
        rt.setEdtBudgetMs(0);

        InterpClass c = rt.getBundle().findClass("Callback");
        assertNotNull(c, "the bundle should contain the class");
        InterpMethod make = c.declaredMethod("make", "()Ljava/lang/Object;");
        assertNotNull(make, "make() should be present");

        Object peer = rt.invoke(make, null, new Object[0]);
        assertTrue(peer instanceof java.util.concurrent.Callable,
                "the peer should be usable as the host interface, was "
                        + (peer == null ? "null" : peer.getClass().getName()));
        // Host code calling through the interface, with no knowledge of the
        // interpreter, must reach the interpreted body.
        assertEquals("called:x", ((java.util.concurrent.Callable) peer).call());
    }

    /// A deviation from the JVM, asserted so it stays a known one.
    ///
    /// The interpreter represents every reference array as `Object[]`. Nothing
    /// records the component type an `anewarray` was given, so `instanceof`
    /// against an array type is answered by inspecting the elements -- which
    /// makes an empty array satisfy any component type, where the JVM would
    /// compare the array's own runtime type and say no.
    ///
    /// It is the safe direction of the two. Answering `false` for an empty
    /// array would break the cast in every generated `values()`, and an enum
    /// with no constants is far more ordinary than code that asks whether an
    /// `Object[]` is a `Color[]`.
    @Test
    @DisplayName("an empty array satisfies any component type -- a known deviation")
    void emptyArrayInstanceOfIsPermissive() throws Exception {
        InterpTestHarness.Result[] r = InterpTestHarness.runBoth("EmptyArrayCast",
                "public class EmptyArrayCast {"
                + " static class E {}"
                + " public static void main(String[] a) {"
                + " System.out.println(new Object[0] instanceof E[]);"
                + "}}");
        assertEquals("false", r[0].output.trim(), "the JVM compares the array's own type");
        assertEquals("true", r[1].output.trim(),
                "the interpreter has no component type to compare and inspects elements");
    }

    /// A class initializer that throws must not leave the class looking
    /// initialized.
    ///
    /// The obvious implementation is one boolean set before `<clinit>` runs --
    /// which is genuinely necessary, since an initializer that reaches back
    /// into its own class has to be let through or it recurses forever. What
    /// that boolean cannot express is failure: leave it set after the
    /// initializer throws and every later read of a static field returns
    /// whatever half of the initializer managed to assign, and the program
    /// misbehaves somewhere far away instead of reporting the class as broken.
    ///
    /// The first touch surfaces ExceptionInInitializerError, as the JVM does,
    /// and every touch after it says the class is unusable.
    @Test
    @DisplayName("a class whose initializer throws stays broken")
    void aFailedClassInitializerIsSticky() throws Throwable {
        InterpRuntime rt = load("InitFails",
                "public class InitFails {"
                + " static class Boom { static int V; static { V = 7;"
                + "   if (V > 0) { throw new IllegalStateException(\"boom\"); } } }"
                + " public static void main(String[] a) {"
                + "  for (int i = 0; i < 2; i++) {"
                + "   try { System.out.println(i + \":\" + Boom.V); }"
                + "   catch (Throwable t) { System.out.println(i + \":\" + t.getClass().getName()); }"
                + "  }"
                + "}}");
        rt.setEdtBudgetMs(0);

        java.io.PrintStream originalOut = System.out;
        java.io.ByteArrayOutputStream captured = new java.io.ByteArrayOutputStream();
        try {
            System.setOut(new java.io.PrintStream(captured, true, "UTF-8"));
            rt.runMain(new String[0]);
        } finally {
            System.setOut(originalOut);
        }
        String out = captured.toString("UTF-8").trim();
        assertTrue(out.startsWith("0:java.lang.ExceptionInInitializerError"),
                "the initializer's own failure should reach the caller, got: " + out);
        assertTrue(out.endsWith("1:java.lang.NoClassDefFoundError"),
                "a second touch must report the class as unusable, not hand back "
                        + "the fields the failed initializer assigned; got: " + out);
    }

    /// Two classes may name the same source file, and both sources must ship.
    ///
    /// `Util.java` in `a` and `Util.java` in `b` is ordinary. The bundle used to
    /// key sources by file name, so the second overwrote the first and the
    /// runtime refused the whole program with "bundle is missing the source file
    /// Util.java" -- for a file that was sitting in the tree it was handed.
    /// Since showing the source is the condition under which this app is allowed
    /// to run pushed code at all, losing one is not a cosmetic bug.
    @Test
    @DisplayName("same-named sources in different packages both survive the bundle")
    void sourcesAreKeyedByPackage() throws Exception {
        Path dir = Files.createTempDirectory("interp-source-keys");
        Path src = dir.resolve("src");
        Files.createDirectories(src.resolve("a"));
        Files.createDirectories(src.resolve("b"));
        Files.write(src.resolve("a/Util.java"),
                "package a;\npublic class Util { public static int v() { return 1; } }\n"
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(src.resolve("b/Util.java"),
                "package b;\npublic class Util { public static int v() { return 2; } }\n"
                        .getBytes(StandardCharsets.UTF_8));
        Path classes = dir.resolve("classes");
        Files.createDirectories(classes);
        int rc = javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "-g", "-nowarn", "-d", classes.toString(),
                src.resolve("a/Util.java").toString(), src.resolve("b/Util.java").toString());
        assertEquals(0, rc, "fixture did not compile");

        Class<?> writerClass = Class.forName("com.codename1.tools.translator.InterpBundleWriter");
        Object writer = writerClass.getDeclaredConstructor().newInstance();
        Class.forName("com.codename1.tools.translator.InterpBundleFiles").getMethod("addClassFile", writerClass, java.io.File.class)
                .invoke(null, writer, classes.resolve("a/Util.class").toFile());
        Class.forName("com.codename1.tools.translator.InterpBundleFiles").getMethod("addClassFile", writerClass, java.io.File.class)
                .invoke(null, writer, classes.resolve("b/Util.class").toFile());
        Class.forName("com.codename1.tools.translator.InterpBundleFiles").getMethod("addSourceTree", writerClass, java.io.File.class).invoke(null, writer, src.toFile());
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        writerClass.getMethod("write", java.io.OutputStream.class).invoke(writer, bos);

        // Reading is itself the assertion for the load-bearing half: the reader
        // refuses a bundle whose classes have no source.
        InterpBundle bundle = InterpBundleReader.read(new ByteArrayInputStream(bos.toByteArray()));
        assertNotNull(bundle.getSource("a/Util.java"), "a's source was dropped");
        assertNotNull(bundle.getSource("b/Util.java"), "b's source was dropped");
        assertTrue(bundle.getSource("a/Util.java").contains("package a;"));
        assertTrue(bundle.getSource("b/Util.java").contains("package b;"));
    }

    /// A `static final X = 42` needs to survive the bundle even for callers
    /// that read it through GETSTATIC. javac inlines the constant at every
    /// use site in the same compilation unit, but a caller compiled against
    /// an older non-final version -- or instrumentation bytecode -- still
    /// emits `getstatic C.X`, and the reader used to leave the slot at the
    /// descriptor's default (0 for `int`, null for `String`) because no
    /// `<clinit>` assigns the ConstantValue attribute. Serialise it
    /// alongside the field row so the interpreted GETSTATIC sees the
    /// value the compiler declared.
    @Test
    @DisplayName("a static final constant survives the bundle and reads through GETSTATIC")
    void constantValueStaticFieldsSurviveTheBundle() throws Exception {
        Path dir = Files.createTempDirectory("interp-constants");
        String src = "public class K {"
                + "  public static final int I = 42;"
                + "  public static final long L = 100L;"
                + "  public static final String S = \"hi\";"
                + "  public static int i() { return I; }"
                + "  public static long l() { return L; }"
                + "  public static String s() { return S; }"
                + "}";
        Path srcFile = dir.resolve("K.java");
        Files.write(srcFile, src.getBytes(StandardCharsets.UTF_8));
        int rc = javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "-g", "-nowarn", "-d", dir.toString(), srcFile.toString());
        assertEquals(0, rc, "fixture did not compile");
        byte[] bundleBytes = InterpTestHarness.buildBundle(dir, "K", src);
        InterpBundle bundle = InterpBundleReader.read(new ByteArrayInputStream(bundleBytes));
        InterpClass k = bundle.findClass("K");
        // The reader assigned the ConstantValue when it decoded the static
        // rows, so a direct staticValue reads the declared literal.
        assertEquals(Integer.valueOf(42), k.staticValue("I"),
                "int constant lost across the bundle");
        assertEquals(Long.valueOf(100L), k.staticValue("L"),
                "long constant lost across the bundle");
        assertEquals("hi", k.staticValue("S"),
                "String constant lost across the bundle");
    }

    /// Two source roots may legally contain a same-key file whose contents
    /// differ -- javac lets two `Common.java` in `p` each declare a different
    /// package-private class, so both produce a class whose `SourceFile`
    /// attribute names `Common.java` even though only one of the two files
    /// carries any given class's real source. Silently letting the last root
    /// win would make `requireSourcesFor` pass with the wrong text on screen,
    /// exactly the guarantee guideline 2.5.2 asks for. The writer refuses
    /// rather than shipping a bundle where one class's `SourceFile` names
    /// the other's contents.
    @Test
    @DisplayName("colliding source keys across roots are refused")
    void collidingSourceKeysAcrossRootsAreRefused() throws Exception {
        Class<?> writerClass = Class.forName("com.codename1.tools.translator.InterpBundleWriter");
        Object writer = writerClass.getDeclaredConstructor().newInstance();
        java.lang.reflect.Method addSource =
                writerClass.getMethod("addSource", String.class, String.class);
        addSource.invoke(writer, "p/Common.java", "package p; class A {}");
        try {
            addSource.invoke(writer, "p/Common.java", "package p; class B {}");
            throw new AssertionError("colliding source should have been refused");
        } catch (java.lang.reflect.InvocationTargetException wrapped) {
            Throwable cause = wrapped.getCause();
            assertTrue(cause instanceof IllegalStateException,
                    "expected IllegalStateException, got " + cause);
            assertTrue(cause.getMessage().contains("p/Common.java"),
                    "the message should name the file, was: " + cause.getMessage());
        }
    }

    /// A source file goes to the source section, not to both.
    ///
    /// `addResourceTree` used to reject only `.java`, so a Kotlin project's
    /// `.kt` files landed in both the source section (via `addSourceTree`) and
    /// the resource section as well. That doubled the source payload and a
    /// Kotlin-heavy program could cross the service's 64 MiB bundle limit even
    /// though the executable half would fit; extending the exclusion to every
    /// source extension keeps the two sections disjoint.
    @Test
    @DisplayName("addResourceTree does not double a Kotlin source into the resource section")
    void kotlinSourcesDoNotShipTwice() throws Exception {
        Path dir = Files.createTempDirectory("interp-src-once");
        Files.write(dir.resolve("Foo.kt"),
                "package example\n\nfun main() {}\n".getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("theme.res"), new byte[]{1, 2, 3});

        Class<?> writerClass = Class.forName("com.codename1.tools.translator.InterpBundleWriter");
        Object writer = writerClass.getDeclaredConstructor().newInstance();
        Class.forName("com.codename1.tools.translator.InterpBundleFiles").getMethod("addResourceTree", writerClass, java.io.File.class).invoke(null, writer, dir.toFile());

        java.lang.reflect.Field resourcesField = writerClass.getDeclaredField("resources");
        resourcesField.setAccessible(true);
        java.util.Map<?, ?> resources = (java.util.Map<?, ?>) resourcesField.get(writer);
        assertTrue(resources.containsKey("/theme.res"),
                "non-source resources should still be collected");
        for (Object key : resources.keySet()) {
            String k = (String) key;
            assertTrue(!k.endsWith(".kt") && !k.endsWith(".java"),
                    "a source file leaked into the resource section: " + k);
        }
    }

    /// A class literal for a pushed type has no host class object behind it, so
    /// the token on the stack is the interpreter's own. The bytecode does not
    /// know that and goes on calling `java.lang.Class` methods on it, which no
    /// linker can serve -- a reflective one rejects the receiver and a native
    /// one has no clazz pointer for a class the device was never built with.
    @Test
    @DisplayName("Class methods work on a class literal for a pushed type")
    void classLiteralsAnswerTheUsualQuestions() throws Exception {
        InterpTestHarness.Result[] r = InterpTestHarness.runBoth("ClassOps",
                "public class ClassOps {"
                + " interface Marker {}"
                + " static class Thing implements Marker {}"
                + " public static void main(String[] a) {"
                + "  System.out.println(Thing.class.getName());"
                + "  System.out.println(Thing.class.getSimpleName());"
                + "  System.out.println(Marker.class.isInterface());"
                + "  System.out.println(Thing.class.isInstance(new Thing()));"
                + "  System.out.println(new Thing().getClass().getSimpleName());"
                + "  System.out.println(Thing.class.equals(Thing.class));"
                + "}}");
        assertEquals(r[0].output, r[1].output,
                "the interpreter should answer Class the way the JVM does");
    }

    /// `new Entry[1][]` names its component `[LEntry;`, not `Entry`, so a
    /// bundle-membership test that did not look through the brackets asked the
    /// host to load a class only the bundle has.
    @Test
    @DisplayName("arrays of a pushed type allocate in the interpreter at every rank")
    void arraysOfInterpretedTypesAllocate() throws Exception {
        InterpTestHarness.Result[] r = InterpTestHarness.runBoth("ArrayRanks",
                "public class ArrayRanks {"
                + " static class Entry { int v; Entry(int v) { this.v = v; } }"
                + " public static void main(String[] a) {"
                + "  Entry[] one = new Entry[2];"
                + "  one[0] = new Entry(7);"
                + "  System.out.println(one.length + \":\" + one[0].v + \":\" + one[1]);"
                + "  Entry[][] partial = new Entry[2][];"
                + "  partial[0] = one;"
                + "  System.out.println(partial.length + \":\" + partial[0][0].v + \":\" + partial[1]);"
                + "  Entry[][] full = new Entry[2][3];"
                + "  full[1][2] = new Entry(9);"
                + "  System.out.println(full.length + \":\" + full[1].length + \":\" + full[1][2].v);"
                + "}}");
        assertEquals(r[0].output, r[1].output,
                "allocating an array of a pushed type should not reach the host loader");
    }

    /// JLS 12.4.1: initializing a class initializes the superinterfaces that
    /// declare a default method -- and only those. Initializing all of them
    /// would run initializers Java never runs, which is as wrong as running
    /// them late.
    @Test
    @DisplayName("an interface with a default method is initialized with its implementor")
    void defaultBearingInterfacesInitializeWithTheClass() throws Exception {
        InterpTestHarness.Result[] r = InterpTestHarness.runBoth("IfaceInit",
                "public class IfaceInit {"
                + " static String log = \"\";"
                + " static String note(String s) { log = log + s; return s; }"
                + " interface WithDefault { String V = note(\"D\"); default int x() { return 1; } }"
                + " interface Plain { String V = note(\"P\"); }"
                + " static class C implements WithDefault, Plain {}"
                + " public static void main(String[] a) {"
                + "  new C();"
                + "  System.out.println(\"after new C: \" + log);"
                + "  System.out.println(Plain.V);"
                + "  System.out.println(\"after reading Plain.V: \" + log);"
                + "}}");
        assertEquals(r[0].output, r[1].output,
                "interface initialization order should match the JVM's");
    }

    /// `B.Z` where an interface declares Z compiles to a field reference owned
    /// by B, which declares no such field. Searching only the superclass chain
    /// answered with B and produced the field's *default* value -- a wrong
    /// number rather than an error, which is the worst way to be wrong.
    @Test
    @DisplayName("statics declared by an interface resolve through implementors")
    void interfaceStaticsResolveThroughImplementors() throws Exception {
        InterpTestHarness.Result[] r = InterpTestHarness.runBoth("IfaceStatics",
                "public class IfaceStatics {"
                + " interface I { int Z = 7; String S = \"seven\"; }"
                + " static class B implements I {}"
                + " static class C extends B {}"
                + " public static void main(String[] a) {"
                + "  System.out.println(B.Z + \":\" + B.S + \":\" + C.Z);"
                + "}}");
        assertEquals(r[0].output, r[1].output);
    }

    /// `B.m()` where B inherits a static m from A records B as the owner. The
    /// vtable holds instance methods only, by design, so the lookup missed and
    /// fell through to the host -- which has never heard of B.
    @Test
    @DisplayName("a static method inherited from an interpreted class resolves")
    void inheritedStaticMethodsResolve() throws Exception {
        InterpTestHarness.Result[] r = InterpTestHarness.runBoth("StaticInherit",
                "public class StaticInherit {"
                + " static class A { static int twice(int v) { return v * 2; } }"
                + " static class B extends A {}"
                + " public static void main(String[] a) {"
                + "  System.out.println(B.twice(21));"
                + "}}");
        assertEquals(r[0].output, r[1].output);
    }

    /// An interpreted object with no peer reaches host code as itself, and host
    /// code puts it in a HashMap. Identity equality there is not a missing
    /// nicety: keys the program considers equal hash differently and every
    /// lookup misses, quietly.
    @Test
    @DisplayName("equals and hashCode reach the interpreted overrides")
    void equalsAndHashCodeAreDelegated() throws Exception {
        InterpTestHarness.Result[] r = InterpTestHarness.runBoth("EqualsKeys",
                "import java.util.HashMap;"
                + "public class EqualsKeys {"
                + " static class Key {"
                + "  final int v;"
                + "  Key(int v) { this.v = v; }"
                + "  public boolean equals(Object o) { return o instanceof Key && ((Key)o).v == v; }"
                + "  public int hashCode() { return v; }"
                + " }"
                + " public static void main(String[] a) {"
                + "  HashMap<Key,String> m = new HashMap<Key,String>();"
                + "  m.put(new Key(1), \"one\");"
                + "  System.out.println(m.get(new Key(1)));"
                + "  System.out.println(new Key(2).equals(new Key(2)));"
                + "}}");
        assertEquals(r[0].output, r[1].output);
    }

    /// `super.toString()` in an override used to dispatch straight back into
    /// that override: unbounded recursion reported as a stack overflow, in code
    /// that reads as ordinary Java.
    @Test
    @DisplayName("super.toString does not recurse into the override")
    void superToStringReachesObject() throws Throwable {
        InterpRuntime rt = load("SuperToString",
                "public class SuperToString {"
                + " static class T { public String toString() { return \"T:\" + super.toString().length(); } }"
                + " public static void main(String[] a) {"
                + "  System.out.println(new T().toString().startsWith(\"T:\"));"
                + "}}");
        rt.setEdtBudgetMs(0);
        java.io.PrintStream out = System.out;
        java.io.ByteArrayOutputStream captured = new java.io.ByteArrayOutputStream();
        try {
            System.setOut(new java.io.PrintStream(captured, true, "UTF-8"));
            rt.runMain(new String[0]);
        } finally {
            System.setOut(out);
        }
        assertEquals("true", captured.toString("UTF-8").trim());
    }

    /// wait/notify on an object of a pushed-only class: the wrapper is a real
    /// Java object with a real monitor, and a synchronized block on a peerless
    /// object locks that same wrapper. Without this the runtime reported the
    /// methods as not implemented, so ordinary producer/consumer code failed.
    @Test
    @DisplayName("wait and notify work on a pushed-only class")
    void waitAndNotifyWorkOnPushedObjects() throws Exception {
        InterpTestHarness.Result[] r = InterpTestHarness.runBoth("WaitNotify",
                "public class WaitNotify {"
                + " static class Lock {}"
                + " static boolean ready;"
                + " public static void main(String[] a) throws Exception {"
                + "  final Lock lock = new Lock();"
                + "  Thread t = new Thread(new Runnable() { public void run() {"
                + "     synchronized (lock) { ready = true; lock.notifyAll(); } } });"
                + "  synchronized (lock) {"
                + "   t.start();"
                + "   while (!ready) { lock.wait(2000); }"
                + "  }"
                + "  System.out.println(\"woken:\" + ready);"
                + "}}");
        assertEquals(r[0].output, r[1].output);
    }

    /// Object is recorded as an extern and no interpreted class lists it as an
    /// interpreted supertype, so the hierarchy walk answered false for
    /// `x instanceof Object` -- true of every non-null reference there has been.
    @Test
    @DisplayName("a pushed object is an instance of Object")
    void everythingIsAnObject() throws Exception {
        InterpTestHarness.Result[] r = InterpTestHarness.runBoth("ObjectInstance",
                "public class ObjectInstance {"
                + " static class Thing {}"
                + " public static void main(String[] a) {"
                + "  Object o = new Thing();"
                + "  System.out.println((o instanceof Object) + \":\" + (((Object)new Thing()) != null));"
                + "}}");
        assertEquals(r[0].output, r[1].output);
    }

    /// JLS 12.4.2 wraps a non-Error initializer failure, which is how Java code
    /// catches it. An Error passes through unwrapped, as the spec says.
    @Test
    @DisplayName("a non-Error initializer failure arrives as ExceptionInInitializerError")
    void initializerFailuresAreWrapped() throws Exception {
        InterpTestHarness.Result[] r = InterpTestHarness.runBoth("InitWrap",
                "public class InitWrap {"
                + " static class Boom { static int V; static { V = 1; if (V > 0) {"
                + "   throw new IllegalStateException(\"boom\"); } } }"
                + " public static void main(String[] a) {"
                + "  try { System.out.println(Boom.V); }"
                + "  catch (ExceptionInInitializerError e) {"
                + "   System.out.println(\"wrapped:\" + e.getException().getClass().getName()); }"
                + "}}");
        assertEquals(r[0].output, r[1].output);
    }

    /// A deviation from the JVM, asserted so it stays a known one.
    ///
    /// An array of a pushed-only type is an `Object[]` -- there is no host class
    /// to allocate one of -- so the instance carries no component type and a
    /// store into it cannot be checked. Java throws ArrayStoreException here.
    /// Closing it means a wrapper object around every interpreted array,
    /// threaded through every array opcode and every crossing into host code:
    /// see the developer guide for why that is written down rather than done.
    @Test
    @DisplayName("an aliased pushed-type array accepts a foreign element -- a known deviation")
    void arrayStoreIsUncheckedForPushedTypes() throws Exception {
        InterpTestHarness.Result[] r = InterpTestHarness.runBoth("ArrayStoreDeviation",
                "public class ArrayStoreDeviation {"
                + " static class A {}"
                + " static class B {}"
                + " public static void main(String[] x) {"
                + "  Object[] alias = new A[1];"
                + "  try { alias[0] = new B(); System.out.println(\"stored\"); }"
                + "  catch (ArrayStoreException e) { System.out.println(\"refused\"); }"
                + "}}");
        assertEquals("refused", r[0].output.trim(), "the JVM checks the component type");
        assertEquals("stored", r[1].output.trim(),
                "the interpreter has no component type to check");
    }

    /// Runs on the thread the wall-clock budget applies to.
    ///
    /// The budget is the event thread's rule -- a worker computing for ten
    /// seconds blocks nothing -- so a test of it has to be on the event thread
    /// whenever there is one. Surefire reuses the JVM, so whether Display has
    /// been initialized depends on which tests ran first, and asserting from
    /// whatever thread JUnit happens to use would pass or fail on that.
    private static Throwable runWhereTheBudgetApplies(final Runnable body) {
        final Throwable[] thrown = new Throwable[1];
        Runnable capture = new Runnable() {
            public void run() {
                try {
                    body.run();
                } catch (Throwable t) {
                    thrown[0] = t;
                }
            }
        };
        if (com.codename1.ui.Display.isInitialized()) {
            com.codename1.ui.Display.getInstance().callSeriallyAndWait(capture);
        } else {
            capture.run();
        }
        return thrown[0];
    }

    private static Throwable unwrap(Throwable t) {
        if (t instanceof InterpThrowable) {
            Object thrown = ((InterpThrowable) t).getThrown();
            if (thrown instanceof Throwable) {
                return (Throwable) thrown;
            }
        }
        return t;
    }
}
