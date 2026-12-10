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
package com.codename1.maven.processors;

import com.codename1.maven.annotations.AbstractAnnotationProcessor;
import com.codename1.maven.annotations.AnnotatedClass;
import com.codename1.maven.annotations.AnnotationValues;
import com.codename1.maven.annotations.FieldInfo;
import com.codename1.maven.annotations.JavaSourceCompiler;
import com.codename1.maven.annotations.MethodInfo;
import com.codename1.maven.annotations.ProcessingException;
import com.codename1.maven.annotations.ProcessorContext;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/// Build-time `@PreferenceGroup` processor.
///
/// For every class annotated `@PreferenceGroup` it generates
/// `<SimpleName>Cn1Settings` beside it, whose static `register()` creates one
/// `com.codename1.settings.Setting` per `@Preference` field and
/// `@PreferenceAction` method, loads each field from `Preferences` once the
/// display is initialized (`Display.callWhenInitialized`; registration itself
/// waits too, so the owner's static initializer never runs before init), and writes the field
/// back on every change -- plain field assignments and method calls,
/// no reflection. A single `cn1app.SettingsBootstrap` calls every `register()`;
/// the per-build application stub instantiates it before `Display.init` (see
/// `Executor.annotationFrameworksInstallSource`) and the JavaSE port finds it
/// by name for the simulator.
///
/// The `settings.debug` build hint is read from the project settings:
/// `strip` leaves every `SettingVisibility.DEBUG` member out of the generated
/// code, so nothing in the build references the debug settings, and
/// `unlocked` makes the bootstrap show them from the start, for a tester build.
public final class SettingsAnnotationProcessor extends AbstractAnnotationProcessor {

    public static final String GROUP_DESC = "Lcom/codename1/annotations/settings/PreferenceGroup;";
    public static final String PREFERENCE_DESC = "Lcom/codename1/annotations/settings/Preference;";
    public static final String ACTION_DESC = "Lcom/codename1/annotations/settings/PreferenceAction;";

    static final String BOOTSTRAP_BINARY = "cn1app.SettingsBootstrap";
    static final String BOOTSTRAP_SIMPLE = "SettingsBootstrap";

    /// The build hint, as it appears in `codenameone_settings.properties`.
    static final String DEBUG_HINT = "codename1.arg.settings.debug";

    private static final String S = "com.codename1.settings.";

    /// One accepted `@PreferenceGroup` class.
    static final class Group {
        AnnotatedClass cls;
        String generatedBinary;
        String generatedSimple;
        String pkg;
        String title;
        int order;
        final List<Member> members = new ArrayList<Member>();
    }

    /// One `@Preference` field or `@PreferenceAction` method.
    static final class Member {
        boolean action;
        String name;
        String descriptor;
        /// For an enum field, its source name.
        String enumSource;
        AnnotationValues values;
        int visibility;
    }

    private final List<Group> accepted = new ArrayList<Group>();

    /// The groups accepted so far, for a test.
    List<Group> acceptedGroups() {
        return accepted;
    }

    @Override
    public Set<String> getAnnotationDescriptors() {
        return Collections.singleton(GROUP_DESC);
    }

    @Override
    public void start(ProcessorContext ctx) throws ProcessingException {
        accepted.clear();
    }

    @Override
    public void processClass(AnnotatedClass cls, ProcessorContext ctx) throws ProcessingException {
        AnnotationValues group = cls.getClassAnnotation(GROUP_DESC);
        if (group == null || cls.isSynthetic()) {
            return;
        }
        if (!BuildHintAnnotationProcessor.hasBackingSource(cls, ctx.getCompileSourceRoots(),
                ctx.getSourceEncoding())) {
            return;
        }
        if (cls.isInterface() || cls.isAnnotation()) {
            ctx.error(cls, "@PreferenceGroup belongs on a class, not on " + cls.getBinaryName());
            return;
        }
        if (!cls.isNameableInPackage()) {
            ctx.error(cls, "@PreferenceGroup class " + cls.getBinaryName() + " must be reachable "
                    + "from its own package (not private and not nested in a private class)");
            return;
        }
        boolean strip = "strip".equals(debugHint(ctx));
        Group g = new Group();
        g.cls = cls;
        String binary = cls.getBinaryName();
        int dot = binary.lastIndexOf('.');
        g.pkg = dot < 0 ? "" : binary.substring(0, dot);
        g.generatedSimple = binary.substring(dot + 1).replace('$', '_') + "Cn1Settings";
        g.generatedBinary = g.pkg.length() == 0 ? g.generatedSimple : g.pkg + "." + g.generatedSimple;
        g.title = group.getStringOrDefault("value", "");
        g.order = group.getIntOrDefault("order", 0);

        boolean ok = true;
        for (FieldInfo f : cls.getFields()) {
            AnnotationValues pref = f.getAnnotation(PREFERENCE_DESC);
            if (pref == null) {
                continue;
            }
            String where = cls.getBinaryName() + "." + f.getName();
            if (!f.isStatic()) {
                ctx.error(cls, "@Preference field " + where + " must be static: a setting has one "
                        + "value for the whole application");
                ok = false;
                continue;
            }
            if (f.isPrivate() || f.isFinal()) {
                ctx.error(cls, "@Preference field " + where + " must be neither private nor final, "
                        + "so the generated code can keep it current");
                ok = false;
                continue;
            }
            Member m = new Member();
            m.name = f.getName();
            m.descriptor = f.getDescriptor();
            m.values = pref;
            m.visibility = visibility(pref);
            if (!checkType(m, where, cls, ctx)) {
                ok = false;
                continue;
            }
            if (!(strip && m.visibility == 2)) {
                g.members.add(m);
            }
        }
        for (MethodInfo mi : cls.getMethods()) {
            AnnotationValues act = mi.getAnnotation(ACTION_DESC);
            if (act == null) {
                continue;
            }
            String where = cls.getBinaryName() + "." + mi.getName() + "()";
            if (!mi.isStatic() || mi.isPrivate() || !"()V".equals(mi.getDescriptor())) {
                ctx.error(cls, "@PreferenceAction method " + where + " must be static, not private, "
                        + "take no parameters and return void");
                ok = false;
                continue;
            }
            Member m = new Member();
            m.action = true;
            m.name = mi.getName();
            m.values = act;
            m.visibility = visibility(act);
            if (!(strip && m.visibility == 2)) {
                g.members.add(m);
            }
        }
        if (ok) {
            accepted.add(g);
        }
    }

    private static String debugHint(ProcessorContext ctx) {
        Properties p = ctx.getProjectSettings();
        return p == null ? "" : p.getProperty(DEBUG_HINT, "").trim();
    }

    private static int visibility(AnnotationValues v) {
        Object o = v.get("visibility");
        String name = o instanceof String[] && ((String[]) o).length == 2 ? ((String[]) o)[1] : "NORMAL";
        if ("DEBUG".equals(name)) {
            return 2;
        }
        return "ADVANCED".equals(name) ? 1 : 0;
    }

    private static boolean checkType(Member m, String where, AnnotatedClass cls, ProcessorContext ctx) {
        String d = m.descriptor;
        double min = number(m.values.get("min"), -Double.MAX_VALUE);
        double max = number(m.values.get("max"), Double.MAX_VALUE);
        boolean ranged = min != -Double.MAX_VALUE || max != Double.MAX_VALUE;
        List<String> choices = strings(m.values.get("choices"));
        if (Double.isNaN(min) || Double.isNaN(max) || Double.isInfinite(min) || Double.isInfinite(max)) {
            ctx.error(cls, "@Preference " + where + " needs finite min and max");
            return false;
        }
        if (ranged && !("I".equals(d) || "D".equals(d))) {
            ctx.error(cls, "@Preference " + where + " sets min/max, which apply to int and double fields only");
            return false;
        }
        if (ranged && min > max) {
            ctx.error(cls, "@Preference " + where + " has min " + min + " above max " + max);
            return false;
        }
        if ("I".equals(d) && (min != -Double.MAX_VALUE && !wholeInt(min)
                || max != Double.MAX_VALUE && !wholeInt(max))) {
            ctx.error(cls, "@Preference " + where + " is an int; min and max must be whole numbers within int range");
            return false;
        }
        if (!choices.isEmpty() && !"Ljava/lang/String;".equals(d)) {
            ctx.error(cls, "@Preference " + where + " lists choices, which apply to String fields only "
                    + "(an enum field offers its constants by itself)");
            return false;
        }
        if ("Z".equals(d) || "I".equals(d) || "D".equals(d) || "Ljava/lang/String;".equals(d)) {
            return true;
        }
        if (d.startsWith("L") && d.endsWith(";")) {
            AnnotatedClass type = ctx.lookupWithDependencies(d.substring(1, d.length() - 1));
            if (type != null && type.isEnum()) {
                int constants = 0;
                for (com.codename1.maven.annotations.FieldInfo f : type.getFields()) {
                    if ((f.getAccess() & org.objectweb.asm.Opcodes.ACC_ENUM) != 0) {
                        constants++;
                    }
                }
                if (constants == 0) {
                    // The generated picker needs at least one value to show.
                    ctx.error(cls, "@Preference " + where + " is an enum with no constants");
                    return false;
                }
                m.enumSource = type.getSourceName();
                return true;
            }
        }
        ctx.error(cls, "@Preference " + where + " has a type the settings screen cannot edit; use "
                + "boolean, int, double, String or an enum");
        return false;
    }

    @Override
    public void finish(ProcessorContext ctx) throws ProcessingException {
        if (ctx.hasErrors()) {
            return;
        }
        if (accepted.isEmpty()) {
            // A bootstrap an earlier build left behind would go on registering
            // settings the project no longer declares: the builders install
            // whatever bootstrap class is present.
            File stale = new File(ctx.getOutputClassDir(),
                    BOOTSTRAP_BINARY.replace('.', File.separatorChar) + ".class");
            if (stale.isFile() && !stale.delete()) {
                ctx.getLog().warn("cn1: could not remove the stale " + stale);
            }
            return;
        }
        Collections.sort(accepted, new Comparator<Group>() {
            @Override
            public int compare(Group a, Group b) {
                if (a.order != b.order) {
                    return a.order < b.order ? -1 : 1;
                }
                return a.cls.getBinaryName().compareTo(b.cls.getBinaryName());
            }
        });
        // Two declarations on one key would share one stored value, and the
        // settings screen would show only the one registered last.
        Map<String, String> keys = new LinkedHashMap<String, String>();
        for (Group g : accepted) {
            String owner = g.cls.getSourceName();
            String simpleOwner = owner.substring(owner.lastIndexOf('.') + 1);
            for (Member m : g.members) {
                String key = m.action ? simpleOwner + "." + m.name + "()"
                        : m.values.getStringOrDefault("key", "");
                if (key.length() == 0) {
                    key = simpleOwner + "." + m.name;
                }
                String where = owner + "." + m.name;
                String earlier = keys.put(key, where);
                if (earlier != null) {
                    ctx.error(g.cls, "@Preference " + where + " uses the key \"" + key + "\", already used by "
                            + earlier + "; set key to tell them apart");
                }
            }
        }
        if (ctx.hasErrors()) {
            return;
        }
        Map<String, String> sources = new LinkedHashMap<String, String>();
        for (Group g : accepted) {
            sources.put(g.generatedBinary, generateGroupSource(g));
        }
        sources.put(BOOTSTRAP_BINARY, generateBootstrapSource(accepted, "unlocked".equals(debugHint(ctx))));
        try {
            List<File> cp = new ArrayList<File>();
            cp.add(ctx.getOutputClassDir());
            for (String element : ctx.getCompileClasspath()) {
                cp.add(new File(element));
            }
            JavaSourceCompiler.compile(sources, ctx.getOutputClassDir(), cp);
        } catch (IOException ioe) {
            throw new ProcessingException("Could not compile the generated settings registrations: "
                    + ioe.getMessage(), ioe);
        }
        ctx.getLog().info("cn1: generated " + accepted.size() + " settings group(s) + " + BOOTSTRAP_BINARY);
    }

    /// The bootstrap's source. Package-visible so a test can read it.
    static String generateBootstrapSource(List<Group> groups, boolean unlocked) {
        StringBuilder sb = new StringBuilder(512);
        sb.append("package cn1app;\n\n");
        sb.append("// Auto-generated by cn1:process-annotations from @PreferenceGroup. Do not edit.\n");
        sb.append("@SuppressWarnings({\"all\"})\n");
        sb.append("public final class ").append(BOOTSTRAP_SIMPLE).append(" {\n");
        sb.append("    public ").append(BOOTSTRAP_SIMPLE).append("() {\n");
        if (unlocked) {
            sb.append("        ").append(S).append("Settings.setDebugUnlock(").append(S)
                    .append("DebugUnlock.always());\n");
        }
        for (Group g : groups) {
            sb.append("        ").append(g.generatedBinary).append(".register();\n");
        }
        sb.append("    }\n");
        sb.append("}\n");
        return sb.toString();
    }

    /// One group's registration source. Package-visible so a test can read it.
    static String generateGroupSource(Group g) {
        String owner = g.cls.getSourceName();
        StringBuilder sb = new StringBuilder(2048);
        if (g.pkg.length() > 0) {
            sb.append("package ").append(g.pkg).append(";\n\n");
        }
        sb.append("// Auto-generated by cn1:process-annotations from @PreferenceGroup on ")
                .append(owner).append(". Do not edit.\n");
        sb.append("@SuppressWarnings({\"all\"})\n");
        sb.append("public final class ").append(g.generatedSimple).append(" {\n");
        sb.append("    private ").append(g.generatedSimple).append("() {\n    }\n\n");
        // Everything waits for Display.init: the bootstrap runs before it on a
        // device, and reading a field here would run the owner's static
        // initializer, which may open resources, create images or read
        // Preferences -- none of which exists yet.
        sb.append("    public static void register() {\n");
        sb.append("        com.codename1.ui.Display.callWhenInitialized(new Runnable() {\n");
        sb.append("            public void run() {\n");
        sb.append("                registerNow();\n");
        sb.append("            }\n");
        sb.append("        });\n");
        sb.append("    }\n\n");
        // Once per process. Android runs the bootstraps again when the app is
        // reopened in a live process; by then each field holds the user's value,
        // and registering again would record that value as the default.
        sb.append("    private static boolean registered;\n\n");
        sb.append("    static void registerNow() {\n");
        sb.append("        if (registered) {\n");
        sb.append("            return;\n");
        sb.append("        }\n");
        sb.append("        registered = true;\n");
        String simpleOwner = owner.substring(owner.lastIndexOf('.') + 1);
        for (Member m : g.members) {
            sb.append("        {\n");
            String title = m.values.getStringOrDefault("title", "");
            if (title.length() == 0) {
                title = m.name;
            }
            String ref = owner + "." + m.name;
            if (m.action) {
                sb.append("            final ").append(S).append("ActionSetting s = new ").append(S)
                        .append("ActionSetting(").append(quote(simpleOwner + "." + m.name + "()")).append(", ")
                        .append(quote(title)).append(", new Runnable() {\n");
                sb.append("                public void run() {\n");
                sb.append("                    ").append(ref).append("();\n");
                sb.append("                }\n");
                sb.append("            });\n");
            } else {
                String key = m.values.getStringOrDefault("key", "");
                if (key.length() == 0) {
                    key = simpleOwner + "." + m.name;
                }
                appendField(sb, m, ref, quote(key), quote(title));
            }
            if (g.title.length() > 0) {
                sb.append("            s.setGroup(").append(quote(g.title)).append(");\n");
            }
            String description = m.values.getStringOrDefault("description", "");
            if (description.length() > 0) {
                sb.append("            s.setDescription(").append(quote(description)).append(");\n");
            }
            if (m.visibility != 0) {
                sb.append("            s.setVisibility(").append(m.visibility).append(");\n");
            }
            int order = m.values.getIntOrDefault("order", 0);
            if (order != 0) {
                sb.append("            s.setOrder(").append(order).append(");\n");
            }
            if (m.values.getBoolOrDefault("requiresRestart", false)) {
                sb.append("            s.setRequiresRestart(true);\n");
            }
            sb.append("            ").append(S).append("Settings.add(s);\n");
            sb.append("        }\n");
        }
        sb.append("    }\n");
        sb.append("}\n");
        return sb.toString();
    }

    private static void appendField(StringBuilder sb, Member m, String ref, String key, String title) {
        String d = m.descriptor;
        // Each bound is independent: setting only min leaves max open.
        double min = number(m.values.get("min"), -Double.MAX_VALUE);
        double max = number(m.values.get("max"), Double.MAX_VALUE);
        List<String> choices = strings(m.values.get("choices"));
        String type;
        String read = "s.get()";
        if ("Z".equals(d)) {
            type = "BooleanSetting";
            sb.append("            final ").append(S).append(type).append(" s = new ").append(S).append(type)
                    .append("(").append(key).append(", ").append(title).append(", ").append(ref).append(");\n");
        } else if ("I".equals(d)) {
            type = "IntSetting";
            String lo = min == -Double.MAX_VALUE ? "Integer.MIN_VALUE" : String.valueOf((long) min);
            String hi = max == Double.MAX_VALUE ? "Integer.MAX_VALUE" : String.valueOf((long) max);
            sb.append("            final ").append(S).append(type).append(" s = new ").append(S).append(type)
                    .append("(").append(key).append(", ").append(title).append(", ").append(ref).append(", ")
                    .append(lo).append(", ").append(hi).append(");\n");
        } else if ("D".equals(d)) {
            type = "DoubleSetting";
            String lo = min == -Double.MAX_VALUE ? "-Double.MAX_VALUE" : String.valueOf(min);
            String hi = max == Double.MAX_VALUE ? "Double.MAX_VALUE" : String.valueOf(max);
            sb.append("            final ").append(S).append(type).append(" s = new ").append(S).append(type)
                    .append("(").append(key).append(", ").append(title).append(", ").append(ref).append(", ")
                    .append(lo).append(", ").append(hi).append(");\n");
        } else if ("Ljava/lang/String;".equals(d) && !choices.isEmpty()) {
            type = "ChoiceSetting";
            sb.append("            final ").append(S).append(type).append(" s = new ").append(S).append(type)
                    .append("(").append(key).append(", ").append(title).append(", ").append(ref)
                    .append(", new String[] {");
            for (int i = 0; i < choices.size(); i++) {
                sb.append(i == 0 ? "" : ", ").append(quote(choices.get(i)));
            }
            sb.append("}, null);\n");
        } else if ("Ljava/lang/String;".equals(d)) {
            type = "TextSetting";
            sb.append("            final ").append(S).append(type).append(" s = new ").append(S).append(type)
                    .append("(").append(key).append(", ").append(title).append(", ").append(ref).append(");\n");
        } else {
            // An enum: the constants by name, the field set back by position, so
            // nothing is looked up by name at run time.
            type = "ChoiceSetting";
            String e = m.enumSource;
            sb.append("            final ").append(e).append("[] constants = ").append(e).append(".values();\n");
            sb.append("            String[] names = new String[constants.length];\n");
            sb.append("            for (int i = 0; i < constants.length; i++) {\n");
            sb.append("                names[i] = constants[i].name();\n");
            sb.append("            }\n");
            sb.append("            final ").append(S).append(type).append(" s = new ").append(S).append(type)
                    .append("(").append(key).append(", ").append(title).append(", ").append(ref)
                    .append(" == null ? names[0] : ").append(ref).append(".name(), names, null);\n");
            read = "constants[s.getSelectedIndex()]";
        }
        // registerNow runs after Display.init, so Preferences has its storage.
        sb.append("            ").append(ref).append(" = ").append(read).append(";\n");
        sb.append("            s.addChangeListener(new ").append(S).append("SettingListener() {\n");
        sb.append("                public void settingChanged(").append(S).append("Setting changed) {\n");
        sb.append("                    ").append(ref).append(" = ").append(read).append(";\n");
        sb.append("                }\n");
        sb.append("            });\n");
    }

    private static boolean wholeInt(double v) {
        return v == Math.floor(v) && v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE;
    }

    private static double number(Object value, double absent) {
        return value instanceof Number ? ((Number) value).doubleValue() : absent;
    }

    private static List<String> strings(Object value) {
        List<String> out = new ArrayList<String>();
        if (value instanceof List) {
            for (Object item : (List<?>) value) {
                if (item instanceof String) {
                    out.add((String) item);
                }
            }
        }
        return out;
    }

    private static String quote(String value) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c == '\n') {
                sb.append("\\n");
            } else if (c == '\r') {
                sb.append("\\r");
            } else if (c == '\t') {
                sb.append("\\t");
            } else if (c < 0x20 || c == 0x7f) {
                // Octal, never a unicode escape: javac decodes those before it
                // reads the literal, so a newline written that way ends the line.
                sb.append(String.format("\\%03o", (int) c));
            } else if (c > 0x7e) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.append('"').toString();
    }
}
