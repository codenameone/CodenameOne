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
package com.codename1.tools.advisor;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.imageio.ImageIO;

/// A small project on disk that no rule has a finding for, until a test spoils something.
///
/// Its classes are written with ASM: a rule reads only which API a class names, and compiling
/// against the framework would tie these tests to a build of it.
final class Fixture {
    private static final String RUNTIME = "com/codename1/androidcompat/android/Web";

    private final File root;
    private final StringBuilder settings = new StringBuilder("codename1.displayName=Fixture\n"
            + "codename1.packageName=com.acme.fixture\ncodename1.version=1.0\n");
    private final List<String> arguments = new ArrayList<String>();
    private final List<String> calls = new ArrayList<String>();
    private final List<String> interfaces = new ArrayList<String>();
    private final List<String> classes = new ArrayList<String>();
    private final List<String> runtime = new ArrayList<String>();
    private final StringBuilder source = new StringBuilder("package com.acme.fixture;\nclass Main {\n"
            + "    String privacy = \"Privacy policy\";\n");

    Fixture(File root) throws IOException {
        this.root = root;
        picture("common/icon.png", 512, 512, true, "png");
        file("common/cn1-metadata/apple/age_rating.properties", "sharedLocation=false\ndatingAndRelationships=false\n");
        hint("ios.appUsesNonExemptEncryption", "false");
    }

    /// Writes a picture that is opaque, or one that is clear and so has an alpha channel.
    private Fixture picture(String path, int w, int h, boolean opaque, String format) throws IOException {
        ImageIO.write(new BufferedImage(w, h, opaque ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB),
                format, at(path));
        return this;
    }

    File root() {
        return root;
    }

    private File at(String path) throws IOException {
        File f = new File(root, path);
        Files.createDirectories(f.getParentFile().toPath());
        return f;
    }

    Fixture file(String path, String text) throws IOException {
        Files.write(at(path).toPath(), text.getBytes(StandardCharsets.UTF_8));
        return this;
    }

    Fixture setting(String line) {
        settings.append(line).append('\n');
        return this;
    }

    Fixture hint(String name, String value) {
        return setting("codename1.arg." + name + '=' + value);
    }

    /// Adds a line to the application's source.
    Fixture source(String line) {
        source.append("    ").append(line).append('\n');
        return this;
    }

    /// Makes the application's class call `owner#method`, with null for `owner#method(null)` and with
    /// a text or null for `owner#method(either)`.
    Fixture call(String api) {
        calls.add(api);
        return this;
    }

    /// Makes the main class implement a type, which nothing else in it mentions.
    Fixture implementing(String type) {
        interfaces.add(type);
        return this;
    }

    Fixture argument(String... a) {
        Collections.addAll(arguments, a);
        return this;
    }

    /// One step of a case: `call x`, `class Name parent [x]` (another class of it, which calls x), `runtime x` (the runtime of a layer calls it), `src x`, `hint k=v`, `set k=v`, `file path|text`, `rm path`, `png path w h`,
    /// `clear path w h` (a transparent PNG), `jpg path w h` or
    /// `arg --name value`, where `@` in a value stands for the project's directory.
    Fixture step(String step) throws IOException {
        int space = step.indexOf(' ');
        String what = step.substring(0, space);
        String rest = step.substring(space + 1);
        if ("call".equals(what)) {
            return call(rest);
        } else if ("runtime".equals(what)) {
            runtime.add(rest);
            return this;
        } else if ("class".equals(what)) {
            classes.add(rest);
            return this;
        } else if ("src".equals(what)) {
            return source(rest);
        } else if ("hint".equals(what)) {
            return setting("codename1.arg." + rest);
        } else if ("set".equals(what)) {
            return setting(rest);
        } else if ("file".equals(what)) {
            return file(rest.substring(0, rest.indexOf('|')), rest.substring(rest.indexOf('|') + 1));
        } else if ("png".equals(what) || "clear".equals(what) || "jpg".equals(what)) {
            String[] p = rest.split(" ");
            return picture(p[0], Integer.parseInt(p[1]), Integer.parseInt(p[2]), !"clear".equals(what),
                    "jpg".equals(what) ? "jpg" : "png");
        } else if ("rm".equals(what)) {
            Files.delete(at(rest).toPath());
            return this;
        } else if ("arg".equals(what)) {
            return argument(rest.replace("@", root.getPath()).split(" "));
        }
        throw new IllegalArgumentException(step);
    }

    /// Writes the project, and answers the arguments that review it.
    String[] write() throws IOException {
        file("common/codenameone_settings.properties", settings.toString());
        file("common/src/main/java/com/acme/fixture/Main.java", source + "}\n");
        Files.write(at("common/target/classes/com/acme/fixture/Main.class").toPath(), classFile("com/acme/fixture/Main", "java/lang/Object", interfaces, calls));
        for (String c : classes) {
            String[] parts = c.split(" ");
            String name = "com/acme/fixture/" + parts[0];
            Files.write(at("common/target/classes/" + name + ".class").toPath(), classFile(name, parts[1],
                    Collections.<String>emptyList(), Arrays.asList(parts).subList(2, parts.length)));
        }
        if (!runtime.isEmpty()) {
            Files.write(at("common/target/classes/" + RUNTIME + ".class").toPath(),
                    classFile(RUNTIME, "java/lang/Object", Collections.<String>emptyList(), runtime));
        }
        List<String> all = new ArrayList<String>();
        all.add("--project");
        all.add(root.getPath());
        all.addAll(arguments);
        return all.toArray(new String[0]);
    }

    Report review() throws IOException {
        Options o = Options.parse(write());
        return Advisor.review(o.project(), o.network(), o.urls(), Options.quiet());
    }

    private static byte[] classFile(String name, String parent, List<String> interfaces, List<String> calls) {
        ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        w.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, name, null, parent,
                interfaces.toArray(new String[0]));
        w.visitSource("Main.java", null);
        MethodVisitor m = w.visitMethod(Opcodes.ACC_STATIC, "run", "()V", null, null);
        m.visitCode();
        for (int i = 0; i < calls.size(); i++) {
            Label l = new Label();
            m.visitLabel(l);
            m.visitLineNumber(i + 1, l);
            String api = calls.get(i);
            int hash = api.indexOf('#');
            boolean nothing = api.endsWith("(null)");
            if (api.endsWith("(either)")) {
                // c ? "text" : null, the way javac writes it.
                Label other = new Label();
                Label both = new Label();
                m.visitInsn(Opcodes.ICONST_0);
                m.visitJumpInsn(Opcodes.IFEQ, other);
                m.visitLdcInsn("text");
                m.visitJumpInsn(Opcodes.GOTO, both);
                m.visitLabel(other);
                m.visitInsn(Opcodes.ACONST_NULL);
                m.visitLabel(both);
                api = api.substring(0, api.length() - "(either)".length());
                nothing = true;
            } else if (api.endsWith("(false)") || api.endsWith("(audio)")) {
                boolean media = api.endsWith("(audio)");
                m.visitInsn(media ? Opcodes.ICONST_1 : Opcodes.ICONST_0);
                if (media) {
                    m.visitInsn(Opcodes.ICONST_0);
                    m.visitInsn(Opcodes.ICONST_0);
                }
                m.visitMethodInsn(Opcodes.INVOKESTATIC, api.substring(0, hash), api.substring(hash + 1, api.indexOf('(')),
                        media ? "(ZZZ)V" : "(Z)V", false);
                continue;
            } else if (nothing) {
                m.visitInsn(Opcodes.ACONST_NULL);
                api = api.substring(0, api.length() - "(null)".length());
            }
            m.visitMethodInsn(Opcodes.INVOKESTATIC, api.substring(0, hash), api.substring(hash + 1),
                    nothing ? "(Ljava/lang/String;)V" : "()V", false);
        }
        m.visitInsn(Opcodes.RETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        w.visitEnd();
        return w.toByteArray();
    }

    /// The outcomes a rule gave, worst first.
    static List<Outcome> outcomes(Report r, String id) {
        List<Outcome> out = new ArrayList<Outcome>();
        for (Check c : r.checks()) {
            if (c.rule().id().equals(id)) {
                out.add(c.outcome());
            }
        }
        Collections.sort(out);
        return out;
    }
}
