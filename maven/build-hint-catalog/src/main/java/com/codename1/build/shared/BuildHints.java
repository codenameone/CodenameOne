/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.build.shared;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The single source of truth for Codename One build hints.
 *
 * <p>A build hint is a {@code codename1.arg.<name>=<value>} entry that reaches
 * a builder as {@code BuildRequest.getArg(name, default)}. Historically the set
 * of hints was described in five places that drifted apart: a prose AsciiDoc
 * table in the developer guide, a runtime scraper of that table in the Settings
 * tool, a fifteen-entry schema in the simulator, a fourteen-entry separator map
 * in the Maven plugin, and a hand-written reference shipped to coding agents.
 * None of them was checked against the builders, so a hint could be documented
 * and unread, or read and undocumented, or simply misspelled in the reference
 * with nothing to catch it.</p>
 *
 * <p>This table replaces all five. It is Java rather than a data file because
 * its consumers span five classpaths with no JSON library in common &mdash; the
 * Java&nbsp;5 core, the Java&nbsp;7 JavaSE port, the Java&nbsp;8 Maven plugin
 * and build daemon, and the Java&nbsp;17 Settings tool &mdash; and because a
 * catalog that javac itself checks is the same argument the annotation feature
 * rests on.</p>
 *
 * <p><b>Keep this file in sync with the BuildDaemon copy.</b> Like
 * {@link PlatformFeatureCatalog}, this class is mirrored into the out-of-repo
 * build service; a single {@code .java} file is the sync unit.</p>
 *
 * <p>Registration is split into one method per group rather than a single
 * static block on purpose: a class initializer carrying every entry would
 * exceed the JVM's 64KB per-method bytecode limit.</p>
 */
public final class BuildHints {

    /** Prefix every build hint carries inside a settings or library properties file. */
    public static final String ARG_PREFIX = "codename1.arg.";

    private static final List<Hint> ENTRIES;
    private static final Map<String, Hint> BY_NAME;
    /** Whether the annotated hints' data file was on the class path; without it the catalog is partial. */
    private static final boolean ANNOTATED_LOADED;

    static {
        List<Hint> h = new ArrayList<Hint>();
        BuildHintsIos.register(h);
        BuildHintsAndroid.register(h);
        BuildHintsApple.register(h);
        BuildHintsDesktop.register(h);
        BuildHintsGeneral.register(h);
        BuildHintsDynamic.register(h);
        BuildHintsExternal.register(h);
        // The hints the annotations expose, read from the generated data file.
        // A rendering of the annotations for the consumers that cannot read
        // bytecode -- the Settings editor above all -- and not a second
        // statement of them. Anything that CAN read bytecode reads the
        // annotations directly and never comes here.
        List<Hint> annotated = BuildHintsJson.load();
        ANNOTATED_LOADED = !annotated.isEmpty();
        h.addAll(annotated);

        Map<String, Hint> byName = new LinkedHashMap<String, Hint>();
        for (Hint entry : h) {
            if (byName.put(entry.name(), entry) != null) {
                throw new IllegalStateException("Duplicate build hint: " + entry.name());
            }
        }
        ENTRIES = Collections.unmodifiableList(h);
        BY_NAME = Collections.unmodifiableMap(byName);
    }

    private BuildHints() {
    }

    /** Every catalogued hint, in registration order. */
    public static List<Hint> entries() {
        return ENTRIES;
    }

    /**
     * Looks up a hint by its bare name.
     *
     * @param name the hint name, with or without the {@link #ARG_PREFIX}
     * @return the hint, or null when the catalog does not describe it
     */
    public static Hint byName(String name) {
        if (name == null) {
            return null;
        }
        return BY_NAME.get(strip(name));
    }

    /** The stable ID an unknown-hint warning carries, for agents and tools to key on. */
    public static final String UNKNOWN_HINT_ID = "CN1-HINT-UNKNOWN";

    /**
     * Whether a builder reads this hint: a declared name, or a name one of the
     * dynamic families ({@code android.permission.*}, {@code var.*}...) covers.
     */
    public static boolean isKnown(String name) {
        String bare = strip(name);
        if (bare == null || BY_NAME.containsKey(bare)) {
            return bare != null;
        }
        for (Hint h : ENTRIES) {
            if (h.isDynamic() && h.pattern() != null && globMatches(h.pattern(), bare)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The warning for a hint no builder reads, naming the closest declared hint
     * when one is near enough to be a misspelling; null for a known hint. An
     * undeclared hint is accepted and silently does nothing, so a typo ships as
     * "no setting at all" unless something says so.
     */
    public static String unknownHintAdvice(String name) {
        // Without the annotated hints the catalog is missing every hint declared by an
        // annotation, and warning would name real hints as unknown. A class path that
        // lacks cn1-build-hints.json (the Gradle plugin's, for one) gets no advice.
        return ANNOTATED_LOADED ? advice(name) : null;
    }

    /** The advice for a name, judged against whatever the catalog holds. */
    static String advice(String name) {
        if (isKnown(name)) {
            return null;
        }
        String bare = strip(name);
        String best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (Hint h : ENTRIES) {
            if (h.isDynamic()) {
                continue;
            }
            int d = distance(bare.toLowerCase(java.util.Locale.ROOT), h.name().toLowerCase(java.util.Locale.ROOT));
            if (d < bestDistance) {
                bestDistance = d;
                best = h.name();
            }
        }
        StringBuilder out = new StringBuilder();
        out.append('[').append(UNKNOWN_HINT_ID).append("] ").append(ARG_PREFIX).append(bare)
                .append(" is not a build hint any builder reads, so it has no effect.");
        if (best != null && bestDistance <= Math.max(2, bare.length() / 4)) {
            out.append(" Did you mean ").append(ARG_PREFIX).append(best).append('?');
        } else {
            out.append(" Check the name against the build hints table in the developer guide.");
        }
        return out.toString();
    }

    /** A family pattern where each {@code *} stands for one or more characters. */
    static boolean globMatches(String glob, String name) {
        StringBuilder re = new StringBuilder();
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '*') {
                re.append(".+");
            } else {
                re.append(java.util.regex.Pattern.quote(String.valueOf(c)));
            }
        }
        return name.matches(re.toString());
    }

    /** Levenshtein distance; the names are short, so the quadratic table is fine. */
    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }

    /** Removes the {@link #ARG_PREFIX} if present. */
    public static String strip(String name) {
        if (name != null && name.startsWith(ARG_PREFIX)) {
            return name.substring(ARG_PREFIX.length());
        }
        return name;
    }

    /**
     * The string that joins two values of this hint when a cn1lib appends to a
     * project's value, and that splits an annotation's {@code String[]} back
     * into wire form.
     *
     * <p>Returns the empty string for a hint the catalog does not describe,
     * which is the historical bare-concatenation behaviour that the XML
     * fragment hints depend on.</p>
     */
    public static String separatorFor(String name) {
        Hint entry = byName(name);
        if (entry == null || entry.separator() == null) {
            return "";
        }
        return entry.separator();
    }

    /**
     * Resolves an alias to the hint whose value it overrides. A few Android
     * hints have a short {@code and.} spelling that takes precedence over the
     * {@code android.} one; both names denote a single effective setting, so
     * conflict detection has to collapse them.
     *
     * @return the aliased hint, or the argument itself when it is not an alias
     */
    public static Hint resolve(Hint entry) {
        if (entry == null || entry.aliasOf() == null) {
            return entry;
        }
        Hint target = byName(entry.aliasOf());
        return target == null ? entry : target;
    }

    /** The hint a name ultimately denotes, following an alias if there is one. */
    public static String canonicalName(String name) {
        Hint entry = byName(name);
        if (entry == null) {
            return strip(name);
        }
        return resolve(entry).name();
    }

    /**
     * The type vocabulary the Settings tool searches and validates by. Derived
     * so it can no longer drift from {@link HintType}.
     *
     * @return one of BOOLEAN, INTEGER, VERSION, ENUM, XML, PATH, URL, CSV,
     *         SECRET, TEXT
     */
    public static String settingsType(HintType type) {
        switch (type) {
            case BOOLEAN: return "BOOLEAN";
            case INT: return "INTEGER";
            case VERSION: return "VERSION";
            case ENUM: return "ENUM";
            case XML: return "XML";
            case PATH: return "PATH";
            case URL: return "URL";
            case STRING_LIST: return "CSV";
            case SECRET: return "SECRET";
            default: return "TEXT";
        }
    }

    /**
     * The widget the simulator's Build Hint editor renders. Derived so it can
     * no longer drift from {@link HintType}.
     *
     * @return one of TextField, TextArea, Checkbox, Select
     */
    public static String editorWidget(HintType type) {
        switch (type) {
            case BOOLEAN: return "Checkbox";
            case ENUM: return "Select";
            case TEXT_BLOCK:
            case STRING_LIST:
            case XML: return "TextArea";
            default: return "TextField";
        }
    }

    /**
     * One build hint.
     *
     * <p>Built fluently. Only {@link #name} is required; everything else
     * defaults to "plain string, no default, not annotated", which is the
     * correct shallow description of a hint nobody has curated yet.</p>
     */
    public static final class Hint {
        private final String name;
        private String aliasOf;
        private String deprecated;
        private String risk;
        private String riskWhen = "";
        private boolean riskBlocksRelease;
        private HintGroup group = HintGroup.NONE;
        private String attr;
        private HintType type = HintType.STRING;
        private String enumName;
        private final List<String> values = new ArrayList<String>();
        private final Map<String, String> valueAliases = new LinkedHashMap<String, String>();
        private final List<String> valueLabels = new ArrayList<String>();
        private final List<String> valueConstants = new ArrayList<String>();
        private String unsetConstant;
        private String valuePattern;
        private String def;
        private String separator;
        private String platform = "general";
        private boolean dynamic;
        private String pattern;
        private boolean external;
        private boolean enterpriseOnly;
        private String link;
        private String doc = "";

        Hint(String name) {
            if (name == null || name.length() == 0) {
                throw new IllegalArgumentException("Build hint name is required");
            }
            this.name = name;
        }

        /** Marks this hint as an override alias of another. */
        public Hint aliasOf(String other) {
            this.aliasOf = other;
            return this;
        }

        /** Records that this hint is deprecated, naming what replaces it. */
        public Hint deprecated(String reason) {
            this.deprecated = reason;
            return this;
        }

        /**
         * Records what goes wrong in a store build that sets this hint, for the
         * App Advisor and the Settings editor to show beside the value.
         *
         * @param blocksRelease whether a build that sets it must not be published
         * @param whenValue regular expression the whole value matches when the
         *        risk applies, or an empty string for any value
         * @param why the consequence and what to do instead
         */
        public Hint risk(boolean blocksRelease, String whenValue, String why) {
            this.riskBlocksRelease = blocksRelease;
            this.riskWhen = whenValue;
            this.risk = why;
            return this;
        }

        /** Assigns the annotation type and the attribute name it is exposed as. */
        public Hint annotatedAs(HintGroup g, String attribute) {
            this.group = g;
            this.attr = attribute;
            return this;
        }

        /** Sets the group without exposing the hint as an annotation attribute. */
        public Hint group(HintGroup g) {
            this.group = g;
            return this;
        }

        public Hint type(HintType t) {
            this.type = t;
            return this;
        }

        /**
         * Extra wire values the runtime accepts for an already-declared domain,
         * each mapped to the canonical value it means.
         *
         * <p>Deliberately separate from {@link #values}: these do NOT become enum
         * constants, because two constants for one behaviour is an API that asks
         * a question with no right answer. They exist so that validation accepts
         * what the runtime accepts &mdash; {@code ios.themeMode=flat} and
         * {@code and.themeMode=material} are real, documented spellings, and
         * rejecting them told a developer their working configuration was
         * invalid &mdash; and so a migration can render one as the canonical
         * constant rather than refusing it.</p>
         *
         * @param pairs alias then canonical, repeated
         */
        public Hint valueAliases(String... pairs) {
            if (pairs.length % 2 != 0) {
                throw new IllegalArgumentException(
                        "Build hint " + name + ": valueAliases takes alias/canonical pairs");
            }
            for (int i = 0; i < pairs.length; i += 2) {
                if (!values.contains(pairs[i + 1])) {
                    throw new IllegalArgumentException("Build hint " + name + " aliases "
                            + pairs[i] + " to " + pairs[i + 1] + ", which is not in its domain");
                }
                valueAliases.put(pairs[i], pairs[i + 1]);
            }
            return this;
        }

        /**
         * Declares a closed value domain. Values are in <em>wire</em> form, i.e.
         * exactly what the builder compares against, never the enum constant
         * name.
         */
        public Hint values(String enumTypeName, String... wireValues) {
            this.type = HintType.ENUM;
            this.enumName = enumTypeName;
            this.values.clear();
            for (String v : wireValues) {
                if (v.indexOf(',') >= 0) {
                    throw new IllegalArgumentException(
                            "Build hint " + name + " value '" + v + "' contains a comma, which the "
                                    + "simulator's Build Hint editor uses to delimit its value list");
                }
                this.values.add(v);
            }
            return this;
        }

        /** Optional human labels for the value domain, parallel to the values. */
        /// The enum CONSTANT names, positionally matching {@link #values()}.
        ///
        /// Recorded rather than derived from the wire value: `Toggle.ON` sends
        /// `true`, and upper-casing the value would look for a constant called
        /// TRUE that does not exist. The annotation processor resolves a
        /// constant through this table, so a mismatch is not a wrong value on
        /// the wire but a build error.
        public Hint valueConstants(String... constants) {
            this.valueConstants.clear();
            Collections.addAll(this.valueConstants, constants);
            return this;
        }

        /// A regular expression the whole value must match, or null.
        public Hint valuePattern(String regex) {
            this.valuePattern = regex == null || regex.length() == 0 ? null : regex;
            return this;
        }

        /// The constant that means "not set", which sends nothing at all.
        public Hint unsetConstant(String constant) {
            this.unsetConstant = constant;
            return this;
        }

        public Hint valueLabels(String... labels) {
            this.valueLabels.clear();
            Collections.addAll(this.valueLabels, labels);
            return this;
        }

        /**
         * The builder's own default, i.e. the second argument of the
         * {@code getArg} call that reads this hint.
         */
        public Hint def(String value) {
            this.def = value;
            return this;
        }

        /**
         * The string that joins appended values. Empty string means the values
         * abut directly, which is what the XML-fragment hints want.
         */
        public Hint separator(String sep) {
            this.separator = sep;
            return this;
        }

        public Hint platform(String p) {
            this.platform = p;
            return this;
        }

        /** Declares an open-ended family of hints matching a name pattern. */
        public Hint dynamic(String namePattern) {
            this.dynamic = true;
            this.pattern = namePattern;
            return this;
        }

        /**
         * Marks a hint that is read outside this repository, by a build-daemon
         * lane whose source is not mirrored here. Such a hint has no in-repo
         * consumer and that is not evidence it is dead.
         */
        public Hint external() {
            this.external = true;
            return this;
        }

        public Hint enterpriseOnly() {
            this.enterpriseOnly = true;
            return this;
        }

        public Hint link(String url) {
            this.link = url;
            return this;
        }

        /** One paragraph, reused verbatim by the docs, the javadoc and the UI. */
        public Hint doc(String text) {
            this.doc = text == null ? "" : text;
            return this;
        }

        public String name() { return name; }
        public String aliasOf() { return aliasOf; }
        public String deprecated() { return deprecated; }
        /** What a store build risks by setting this hint, or null. */
        public String risk() { return risk; }
        /** The regular expression of the values the risk applies to; empty for all. */
        public String riskWhen() { return riskWhen; }
        /** Whether the risk is one that must be removed before publishing. */
        public boolean riskBlocksRelease() { return riskBlocksRelease; }

        /** The risk of setting this hint to a value, or null when there is none. What an XML comment holds is not set. */
        public String riskOf(String value) {
            return risk != null && value != null && (riskWhen.length() == 0
                    || java.util.regex.Pattern.compile(riskWhen, java.util.regex.Pattern.DOTALL)
                            .matcher(value.replaceAll("(?s)<!--.*?-->", "").trim()).matches()) ? risk : null;
        }
        public HintGroup group() { return group; }
        public String attr() { return attr; }
        public HintType type() { return type; }
        public String enumName() { return enumName; }
        public List<String> values() { return Collections.unmodifiableList(values); }

        /** Accepted spellings that are not their own value, alias to canonical. */
        public Map<String, String> valueAliases() {
            return Collections.unmodifiableMap(valueAliases);
        }

        /**
         * The canonical form of {@code value}, or null when the domain does not
         * accept it. Case-insensitive, matching every reader of these hints.
         */
        public String canonicalValue(String value) {
            if (value == null) {
                return null;
            }
            for (String allowed : values) {
                if (allowed.equalsIgnoreCase(value)) {
                    return allowed;
                }
            }
            for (Map.Entry<String, String> e : valueAliases.entrySet()) {
                if (e.getKey().equalsIgnoreCase(value)) {
                    return e.getValue();
                }
            }
            return null;
        }
        public List<String> valueLabels() { return Collections.unmodifiableList(valueLabels); }
        public List<String> valueConstants() {
            return Collections.unmodifiableList(valueConstants);
        }
        public String unsetConstant() { return unsetConstant; }

        /// The enum constant that sends `wire`, or null when nothing does.
        ///
        /// Recorded, never derived. Upper-casing the wire value works only while
        /// the constant happens to be its spelling: Toggle.ON sends "true" and
        /// AndroidMinSdk.API_23 sends "23", and a derivation produced TRUE and
        /// V23 -- constants that do not exist. Null rather than a guess, so a
        /// caller refuses instead of writing something that will not compile.
        public String constantFor(String wire) {
            int i = values.indexOf(wire);
            return i >= 0 && i < valueConstants.size() ? valueConstants.get(i) : null;
        }
        public String valuePattern() { return valuePattern; }
        public String def() { return def; }
        public String separator() { return separator; }
        public String platform() { return platform; }
        public boolean isDynamic() { return dynamic; }
        public String pattern() { return pattern; }
        public boolean isExternal() { return external; }
        public boolean isEnterpriseOnly() { return enterpriseOnly; }
        public String link() { return link; }
        public String doc() { return doc; }

        /** Whether this hint is exposed as an annotation attribute. */
        public boolean isAnnotated() {
            return attr != null && group.isAnnotated();
        }

        /** The full settings-file key, including the {@link #ARG_PREFIX}. */
        public String propertyKey() {
            return ARG_PREFIX + name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /**
     * Reads the generated build hint data file.
     *
     * <p>Nested rather than its own file on purpose. The repository ignores
     * every path with a {@code build} directory segment in it, and this package
     * has one in its NAME, so a new file here is silently untracked: git add
     * skips it, the module builds locally from the working tree, and CI fails on
     * a file nobody can see is missing.</p>
     *
     * <p>Hand-written parser rather than a JSON library: this module has no
     * dependencies beyond JUnit on purpose, because the build service shares it.
     * It reads the subset the generator writes -- an array of objects whose
     * values are strings or arrays of strings -- and nothing else.</p>
     */
    static final class BuildHintsJson {

        private BuildHintsJson() {
        }


        /** Where the generator writes it, on the classpath of whoever needs it. */
        static final String RESOURCE = "/cn1-build-hints.json";

        /** Every hint the data file describes, or an empty list when it is absent. */
        static List<BuildHints.Hint> load() {
            InputStream in = BuildHints.class.getResourceAsStream(RESOURCE);
            if (in == null) {
                return new ArrayList<BuildHints.Hint>();
            }
            try {
                return parse(readAll(in));
            } catch (IOException ex) {
                throw new IllegalStateException("Could not read " + RESOURCE, ex);
            } finally {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // read-only stream
                }
            }
        }

        static String readAll(InputStream in) throws IOException {
            BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        }

        /** The array of hint objects `json` holds. */
        static List<BuildHints.Hint> parse(String json) {
            List<BuildHints.Hint> out = new ArrayList<BuildHints.Hint>();
            Cursor c = new Cursor(json);
            c.skipWhitespace();
            c.expect('[');
            c.skipWhitespace();
            if (c.peek() == ']') {
                return out;
            }
            while (true) {
                out.add(toHint(c.readObject()));
                c.skipWhitespace();
                char ch = c.next();
                if (ch == ']') {
                    return out;
                }
                if (ch != ',') {
                    throw new IllegalStateException("Expected , or ] at " + c.at);
                }
                c.skipWhitespace();
            }
        }

        private static BuildHints.Hint toHint(Map<String, Object> o) {
            BuildHints.Hint h = new BuildHints.Hint(str(o, "name"));
            h.annotatedAs(HintGroup.valueOf(str(o, "group")), str(o, "attr"));
            List<String> values = list(o, "values");
            if (!values.isEmpty()) {
                h.values(str(o, "enum"), values.toArray(new String[values.size()]));
                List<String> aliases = list(o, "valueAliases");
                if (!aliases.isEmpty()) {
                    h.valueAliases(aliases.toArray(new String[aliases.size()]));
                }
                List<String> labels = list(o, "valueLabels");
                if (!labels.isEmpty()) {
                    h.valueLabels(labels.toArray(new String[labels.size()]));
                }
                List<String> constants = list(o, "valueConstants");
                if (!constants.isEmpty()) {
                    h.valueConstants(constants.toArray(new String[constants.size()]));
                }
                String unset = str(o, "unsetConstant");
                if (unset != null) {
                    h.unsetConstant(unset);
                }
            }
            // AFTER the domain: values() sets the type to ENUM, so a Toggle-backed
            // BOOLEAN hint written the other way round comes back as an enum.
            String type = str(o, "type");
            if (type != null) {
                h.type(HintType.valueOf(type));
            }
            String pattern = str(o, "valuePattern");
            if (pattern != null) {
                h.valuePattern(pattern);
            }
            String separator = str(o, "separator");
            if (separator != null) {
                h.separator(separator);
            }
            String platform = str(o, "platform");
            if (platform != null) {
                h.platform(platform);
            }
            String aliasOf = str(o, "aliasOf");
            if (aliasOf != null) {
                h.aliasOf(aliasOf);
            }
            String deprecated = str(o, "deprecated");
            if (deprecated != null) {
                h.deprecated(deprecated);
            }
            String risk = str(o, "risk");
            if (risk != null) {
                String when = str(o, "riskWhen");
                h.risk(o.containsKey("riskBlocksRelease"), when == null ? "" : when, risk);
            }
            if (o.containsKey("external")) {
                h.external();
            }
            if (o.containsKey("enterpriseOnly")) {
                h.enterpriseOnly();
            }
            String link = str(o, "link");
            if (link != null) {
                h.link(link);
            }
            String doc = str(o, "doc");
            return h.doc(doc == null ? "" : doc);
        }

        private static String str(Map<String, Object> o, String key) {
            Object v = o.get(key);
            return v instanceof String ? (String) v : null;
        }

        @SuppressWarnings("unchecked")
        private static List<String> list(Map<String, Object> o, String key) {
            Object v = o.get(key);
            return v instanceof List ? (List<String>) v : new ArrayList<String>();
        }

        /** A position in the text, with just enough to read the emitted subset. */
        private static final class Cursor {
            private final String s;
            private int at;

            Cursor(String s) {
                this.s = s;
            }

            void skipWhitespace() {
                while (at < s.length() && Character.isWhitespace(s.charAt(at))) {
                    at++;
                }
            }

            char peek() {
                return at < s.length() ? s.charAt(at) : '\0';
            }

            char next() {
                return at < s.length() ? s.charAt(at++) : '\0';
            }

            void expect(char c) {
                if (next() != c) {
                    throw new IllegalStateException("Expected " + c + " at " + (at - 1));
                }
            }

            Map<String, Object> readObject() {
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                skipWhitespace();
                expect('{');
                skipWhitespace();
                if (peek() == '}') {
                    next();
                    return out;
                }
                while (true) {
                    skipWhitespace();
                    String key = readString();
                    skipWhitespace();
                    expect(':');
                    skipWhitespace();
                    out.put(key, peek() == '[' ? readArray() : readValue());
                    skipWhitespace();
                    char c = next();
                    if (c == '}') {
                        return out;
                    }
                    if (c != ',') {
                        throw new IllegalStateException("Expected , or } at " + (at - 1));
                    }
                }
            }

            List<String> readArray() {
                List<String> out = new ArrayList<String>();
                expect('[');
                skipWhitespace();
                if (peek() == ']') {
                    next();
                    return out;
                }
                while (true) {
                    skipWhitespace();
                    out.add(readString());
                    skipWhitespace();
                    char c = next();
                    if (c == ']') {
                        return out;
                    }
                    if (c != ',') {
                        throw new IllegalStateException("Expected , or ] at " + (at - 1));
                    }
                }
            }

            Object readValue() {
                if (peek() == '"') {
                    return readString();
                }
                if (s.startsWith("true", at)) {
                    at += 4;
                    return Boolean.TRUE;
                }
                if (s.startsWith("false", at)) {
                    at += 5;
                    return Boolean.FALSE;
                }
                if (s.startsWith("null", at)) {
                    at += 4;
                    return null;
                }
                throw new IllegalStateException("Unexpected value at " + at);
            }

            String readString() {
                expect('"');
                StringBuilder sb = new StringBuilder();
                while (true) {
                    char c = next();
                    if (c == '"') {
                        return sb.toString();
                    }
                    if (c != '\\') {
                        sb.append(c);
                        continue;
                    }
                    char esc = next();
                    switch (esc) {
                        case 'n': sb.append('\n'); break;
                        case 't': sb.append('\t'); break;
                        case 'r': sb.append('\r'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'u':
                            sb.append((char) Integer.parseInt(s.substring(at, at + 4), 16));
                            at += 4;
                            break;
                        default: sb.append(esc);
                    }
                }
            }
        }
    }
}
