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

import com.codename1.components.ToastBar;
import com.codename1.initializr.WebsiteThemeNative;
import com.codename1.io.Log;
import com.codename1.io.Util;
import com.codename1.system.NativeLookup;
import com.codename1.util.StringUtil;
import net.sf.zipme.CRC32;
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

import static com.codename1.ui.CN.*;

public class GeneratorModel {
    private static final String CN1_PLUGIN_VERSION = "7.0.293";
    /// Whether the Codename One Gradle plugin is published at [CN1_PLUGIN_VERSION].
    /// A Gradle download resolves the plugin by that version, so until a release
    /// carrying the plugin is what the initializr generates against, a Gradle
    /// project could not build at all -- and the UI does not offer Gradle.
    /// `update-cn1-version.sh` sets this with the version, from whether the
    /// plugin's marker exists in the repository.
    static final boolean GRADLE_PLUGIN_PUBLISHED = true;

    /// Whether the initializr offers Gradle projects; see [GRADLE_PLUGIN_PUBLISHED].
    public static boolean isGradleOffered() {
        return GRADLE_PLUGIN_PUBLISHED;
    }

    /// The first codenameone-maven-plugin that builds an app without its platform
    /// modules (common/pom.xml binds its compile-javase-natives and hosted-platform
    /// goals) and runs a backend that is the whole project. A Maven download made
    /// against an older plugin is the full multi-module layout it always was, so
    /// the new layouts light up when update-cn1-version.sh moves
    /// [CN1_PLUGIN_VERSION] to this release, with no other change.
    static final String MAVEN_LAYOUTS_SINCE = "7.0.275";

    /// Whether a Maven project gets the layout choices -- the minimal app, the
    /// optional backend module, a backend-only project -- at [CN1_PLUGIN_VERSION].
    public static boolean isMavenLayoutChoiceOffered() {
        return isVersionAtLeast(CN1_PLUGIN_VERSION, MAVEN_LAYOUTS_SINCE);
    }

    /// The first release whose build plugin handles a contract kept in a module of
    /// its own: it generates the app's clients and the server's dispatchers from a
    /// dependency's classes, and passes over the module that is neither. A
    /// full-stack template ([Template#isFullStack()]) is built that way, and is
    /// neither offered nor generated for a release before this one.
    static final String FULL_STACK_SINCE = "7.0.277";

    /// The first release whose core has the protected-playback API the streaming
    /// template plays its titles through (`com.codename1.media.drm`). Before it the
    /// template's app does not compile, so it is neither offered nor generated.
    static final String REEL_SINCE = "7.0.280";

    /// The first release whose core has the 3D engine the shooter template draws
    /// its field with: PBR materials, shadow maps, fog and the post-processing
    /// chain (`com.codename1.gpu`). Before it the template's app does not
    /// compile, so it is neither offered nor generated.
    static final String SPLAT_SINCE = "7.0.282";

    /// The first release whose build plugin and core carry everything the arena
    /// shooter template is built on. It is gated on the release that follows its
    /// addition, so it is neither offered nor generated before then.
    static final String PAPERCUT_SINCE = "7.0.284";

    /// The first release whose build plugin and core carry everything the platformer
    /// template is built on. It is gated on the release that follows its addition, so it
    /// is neither offered nor generated before then.
    static final String LEDGE_SINCE = "7.0.286";

    /// The first release the poker template's app compiles against. Its table is
    /// drawn with the same 3D engine Splat's field is -- `GameView`, `Model`,
    /// `ParticleEmitter` and the `com.codename1.gpu` meshes, materials and
    /// textures -- and Splat is the most recent sample built on those APIs, so it
    /// shares Splat's gate. Before it the template is neither offered nor
    /// generated.
    static final String TELLS_SINCE = SPLAT_SINCE;

    /// The first release whose framework has what the banking template's app calls:
    /// timed clipboard clearing, the P-256 key and signature API it signs requests
    /// with, and the `BigDecimal` arithmetic its ledger rounds with. Against an
    /// older release its download does not compile, so it is neither offered nor
    /// generated there.
    static final String BASTION_SINCE = "7.0.280";

    /// The first release whose ORM maps `java.time.Instant` entity fields, which
    /// every other full-stack template's server stores its timestamps in. Against
    /// an older release its backend does not compile, so it is neither offered nor
    /// generated there.
    static final String JAVA_TIME_ENTITIES_SINCE = "7.0.280";

    /// The first release whose core has the scheduling views the booking
    /// template draws its day board and its calendars with
    /// (`com.codename1.ui.scheduler` over `com.codename1.scheduling`). Before it
    /// the template's app does not compile, so it is neither offered nor
    /// generated.
    static final String SLATE_SINCE = "7.0.282";

    /// The first release with everything the field service template's app is
    /// built on: the resource timeline and the Gantt baseline of
    /// `com.codename1.ui.scheduler`, write-only calendar access, the camera API
    /// it photographs equipment with and the round map markers its route draws.
    /// Older releases lack some of it, so it is neither offered nor generated
    /// before then.
    static final String FIELDLINE_SINCE = "7.0.283";

    /// The first release the commerce template is offered from. Before it the
    /// template is neither offered nor generated.
    static final String BAZAAR_SINCE = "7.0.284";

    /// The first release the language learning template is offered from. It
    /// signs its certificates with the core PDF signing API, and the releases
    /// before it lack that API, so the template is neither offered nor
    /// generated before then.
    static final String LINGO_SINCE = BAZAAR_SINCE;

    /// The first release the social network template is offered from. Before it
    /// the template is neither offered nor generated.
    static final String PLAZA_SINCE = BAZAAR_SINCE;

    /// The first release whose `cn1` command builds a Python edition laid out as a
    /// pip project ([#usesPipLayout()]): the published 7.0.291 CLI cannot build the
    /// pip demos, since it has no lifecycle callbacks for the main module, no Java
    /// libraries and no shared Java contract. Below this the page generates the
    /// Maven edition, which that CLI's `cn1 create` also asks for by name.
    static final String PIP_EDITIONS_SINCE = "7.0.292";

    /// How a pip edition says to install the `cn1` command. The floor is named because
    /// a plain `pip install codenameone` keeps an older CLI that is already there, and
    /// that CLI cannot build the project. Quoted, or a shell reads `>` as a redirect.
    public static final String PIP_EDITION_INSTALL = "pip install \"codenameone>=" + PIP_EDITIONS_SINCE + "\"";

    /// The layout a model was asked for outright, by [#withLayout(String)]: the build
    /// tool's own (Maven or Gradle, as the options say), or a pip project.
    public static final String LAYOUT_MAVEN = "maven";
    public static final String LAYOUT_PIP = "pip";
    public static final String LAYOUT_GRADLE = "gradle";

    /// Whether the page's Python editions are pip projects at [CN1_PLUGIN_VERSION].
    public static boolean isPipEditionOffered() {
        return isPipEditionVersion(CN1_PLUGIN_VERSION);
    }

    /// Whether a project pinned to `version` gets a Python edition as a pip project:
    /// [PIP_EDITIONS_SINCE] or newer, and any -SNAPSHOT, which is newer than every
    /// release (the CLI built from the same tree).
    static boolean isPipEditionVersion(String version) {
        String snapshot = "-SNAPSHOT";
        if (version != null && version.length() >= snapshot.length()
                && version.regionMatches(true, version.length() - snapshot.length(), snapshot, 0, snapshot.length())) {
            return true;
        }
        return isVersionAtLeast(version, PIP_EDITIONS_SINCE);
    }

    /// Why `build` (CreateProject's `--build`) cannot make `template`, or null when it
    /// can: maven, gradle or pip, and pip only for a Python template.
    public static String layoutError(Template template, String build) {
        boolean pip = LAYOUT_PIP.equalsIgnoreCase(build);
        if (!pip && !LAYOUT_MAVEN.equalsIgnoreCase(build) && !LAYOUT_GRADLE.equalsIgnoreCase(build)) {
            return "--build is maven, gradle or pip";
        }
        if (pip && !template.isPython() && !template.isPythonEdition()) {
            return "--build pip is for a Python template: PYTHON, or a Python edition such as BASTION_PYTHON";
        }
        return null;
    }

    /// The first release a template can be generated against. A Python edition ships
    /// with its Java template.
    static String templateSince(Template edition) {
        Template template = edition.base();
        return template == Template.BASTION ? BASTION_SINCE
                : template == Template.REEL ? REEL_SINCE
                : template == Template.SPLAT ? SPLAT_SINCE
                : template == Template.PAPERCUT ? PAPERCUT_SINCE
                : template == Template.LEDGE ? LEDGE_SINCE
                : template == Template.TELLS ? TELLS_SINCE
                : template == Template.SLATE ? SLATE_SINCE
                : template == Template.FIELDLINE ? FIELDLINE_SINCE
                : template == Template.LINGO ? LINGO_SINCE
                : template == Template.PLAZA ? PLAZA_SINCE
                : template == Template.BAZAAR ? BAZAAR_SINCE : JAVA_TIME_ENTITIES_SINCE;
    }

    /// The brand colour of the full-stack template as it ships: the `--brand` its
    /// theme.css declares, which is what the UI paints the icon with when no other
    /// colour is chosen. GeneratorModelMatrixTest holds the two together.
    public static final int FULL_STACK_BRAND = 0x1f5eff;

    /// The food-delivery template's `--brand`, held to its theme.css the same way.
    public static final int SAVOR_BRAND = 0x7ac943;

    /// The banking template's `--brand`, held to its theme.css the same way.
    public static final int BASTION_BRAND = 0x1f3a8a;

    /// The card-battle template's accent, used for its icon: it has no `--brand`.
    public static final int SKIRMISH_BRAND = 0xc8862f;

    /// The runner template's accent, used for its icon: it has no `--brand`.
    public static final int DASH_BRAND = 0xff4d5e;

    /// The paintball template's accent, used for its icon: it has no `--brand`.
    public static final int SPLAT_BRAND = 0xff7a1f;

    /// The arena shooter template's accent, used for its icon: it has no `--brand`.
    public static final int PAPERCUT_BRAND = 0x2b3a67;

    /// The platformer template's accent, used for its icon: it has no `--brand`.
    public static final int LEDGE_BRAND = 0xff7648;

    /// The poker template's accent, used for its icon: it has no `--brand`, so this
    /// is the `--gold` its theme.css declares.
    public static final int TELLS_BRAND = 0xd6b46a;

    /// The messaging template's `--brand`, held to its theme.css the same way.
    public static final int PARLEY_BRAND = 0x0a7d6b;

    /// The streaming template's `--brand`, held to its theme.css the same way.
    public static final int REEL_BRAND = 0xd93a42;

    /// The fitness studio template's `--brand`, held to its theme.css the same way.
    public static final int PULSE_BRAND = 0xff5a1f;

    /// The booking template's `--brand`, held to its theme.css the same way.
    public static final int SLATE_BRAND = 0xdb3416;

    /// The field service template's `--brand`, held to its theme.css the same way.
    public static final int FIELDLINE_BRAND = 0x4f46e5;

    /// The language learning template's `--brand`, held to its theme.css the same way.
    public static final int LINGO_BRAND = 0x4f46e5;

    /// The social network template's `--brand`, held to its theme.css the same way.
    public static final int PLAZA_BRAND = 0x1f5eff;

    /// The commerce template's `--brand`, held to its theme.css the same way.
    public static final int BAZAAR_BRAND = 0x4f46e5;

    /// The brand colour `template` ships with: the one its icon is painted with
    /// when the developer keeps the template's own scheme.
    public static int brandOf(Template edition) {
        Template template = edition.base();
        if (template == Template.PARLEY) {
            return PARLEY_BRAND;
        }
        if (template == Template.REEL) {
            return REEL_BRAND;
        }
        if (template == Template.PULSE) {
            return PULSE_BRAND;
        }
        if (template == Template.SLATE) {
            return SLATE_BRAND;
        }
        if (template == Template.FIELDLINE) {
            return FIELDLINE_BRAND;
        }
        if (template == Template.LINGO) {
            return LINGO_BRAND;
        }
        if (template == Template.PLAZA) {
            return PLAZA_BRAND;
        }
        if (template == Template.BAZAAR) {
            return BAZAAR_BRAND;
        }
        if (template == Template.BASTION) {
            return BASTION_BRAND;
        }
        return template == Template.SAVOR ? SAVOR_BRAND
                : template == Template.SKIRMISH ? SKIRMISH_BRAND
                : template == Template.DASH ? DASH_BRAND
                : template == Template.SPLAT ? SPLAT_BRAND
                : template == Template.PAPERCUT ? PAPERCUT_BRAND
                : template == Template.LEDGE ? LEDGE_BRAND
                : template == Template.TELLS ? TELLS_BRAND : FULL_STACK_BRAND;
    }

    /// Whether `template` can be generated at [CN1_PLUGIN_VERSION]: the UI offers
    /// only the templates this answers true for.
    public static boolean isTemplateOffered(Template template) {
        return !template.isFullStack() || isVersionAtLeast(CN1_PLUGIN_VERSION, templateSince(template));
    }

    /// The plugin version a download is generated against.
    static String cn1PluginVersion() {
        return CN1_PLUGIN_VERSION;
    }

    /// Whether `version` is `min` or newer, comparing up to four numeric parts and
    /// stopping at the first character that is neither a digit nor a dot, so
    /// `8.0-SNAPSHOT` reads as 8.0. Written by hand: the Codename One runtime this
    /// runs on has no version parser, and split() would mean a regex.
    static boolean isVersionAtLeast(String version, String min) {
        int[] a = parseVersion(version);
        int[] b = parseVersion(min);
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) {
                return a[i] > b[i];
            }
        }
        return true;
    }

    private static int[] parseVersion(String version) {
        int[] out = new int[4];
        if (version == null) {
            return out;
        }
        int part = 0;
        int current = 0;
        for (int i = 0; i < version.length() && part < out.length; i++) {
            char c = version.charAt(i);
            if (c >= '0' && c <= '9') {
                current = current * 10 + (c - '0');
            } else if (c == '.') {
                out[part++] = current;
                current = 0;
            } else {
                break;
            }
        }
        if (part < out.length) {
            out[part] = current;
        }
        return out;
    }
    /// The Kotlin version a Gradle Kotlin project builds with, for both the Kotlin
    /// Gradle plugin and kotlin-stdlib (the plugin adds its own stdlib anyway, so
    /// the two cannot usefully differ).
    ///
    /// Deliberately NOT kotlin-pom.xml's 1.6.0. The Kotlin Gradle plugin is tied
    /// to the Gradle it runs in, and 1.6.0 cannot run in the Gradle 9 the shared
    /// wrapper pins: it fails at configuration with NoClassDefFoundError
    /// org/gradle/util/WrapUtil, and before that it registers a build listener the
    /// configuration cache (on in the template's gradle.properties) rejects. 2.2.10
    /// was verified to compile the Kotlin template with the com.codenameone plugin
    /// on that wrapper. The Maven template's kotlin-maven-plugin has no such tie.
    ///
    /// `GradleConversion.KOTLIN_VERSION` in maven/build-engine writes the same
    /// line into a converted Kotlin project; bump the two together.
    static final String KOTLIN_VERSION = "2.2.10";
    /// The Gradle project template, zipped at build time (common/pom.xml,
    /// package-gradle-template) from maven/build-engine's
    /// com/codename1/project/templates/gradle -- the directory the Maven and
    /// Gradle plugins write projects from, so every generator emits the same files.
    private static final String GRADLE_TEMPLATE_ZIP = "/gradle.zip";
    private static final String PREVIEW_BUTTON_SELECTOR =
            "Button, InitializrLiveButtonDarkClean, "
                    + "InitializrLiveButtonLightTealRound, InitializrLiveButtonLightTealSquare, "
                    + "InitializrLiveButtonDarkTealRound, InitializrLiveButtonDarkTealSquare, "
                    + "InitializrLiveButtonLightBlueRound, InitializrLiveButtonLightBlueSquare, "
                    + "InitializrLiveButtonDarkBlueRound, InitializrLiveButtonDarkBlueSquare, "
                    + "InitializrLiveButtonLightOrangeRound, InitializrLiveButtonLightOrangeSquare, "
                    + "InitializrLiveButtonDarkOrangeRound, InitializrLiveButtonDarkOrangeSquare";
    private static final String PREVIEW_BUTTON_PRESSED_SELECTOR =
            "Button.pressed, InitializrLiveButtonDarkClean.pressed, "
                    + "InitializrLiveButtonLightTealRound.pressed, InitializrLiveButtonLightTealSquare.pressed, "
                    + "InitializrLiveButtonDarkTealRound.pressed, InitializrLiveButtonDarkTealSquare.pressed, "
                    + "InitializrLiveButtonLightBlueRound.pressed, InitializrLiveButtonLightBlueSquare.pressed, "
                    + "InitializrLiveButtonDarkBlueRound.pressed, InitializrLiveButtonDarkBlueSquare.pressed, "
                    + "InitializrLiveButtonLightOrangeRound.pressed, InitializrLiveButtonLightOrangeSquare.pressed, "
                    + "InitializrLiveButtonDarkOrangeRound.pressed, InitializrLiveButtonDarkOrangeSquare.pressed";
    private static final String GENERATED_GITIGNORE =
            "**/target/\n" +
            ".idea/\n" +
            "*.iml\n" +
            ".DS_Store\n" +
            "Thumbs.db\n";

    private static final String AGENT_SKILL_TARGET_PREFIX = ".agent-skills/codename-one/";
    private static final String CLAUDE_SKILL_STUB_PATH = ".claude/skills/codename-one/SKILL.md";
    // The AGENTS.md pointer and the Claude Code stub are FILES rather than string
    // constants because maven/cn1app-archetype stages the very same two files into
    // archetype-resources/ (see its pom). A project generated from the archetype and one
    // downloaded from the Initializr have to hand an agent the same layout, and the only
    // way to guarantee that is one copy on disk.
    //
    // They sit flat at the root of src/main/resources for the same reason skill/ is
    // repackaged into skill.zip: Codename One's classloader rejects nested directories
    // under src/main/resources at runtime.
    //
    // Neither is stored under the name it is published as. AGENTS.md is a name agents
    // look for on their own, so a file called that here would be read as instructions
    // for THIS repository -- and it says things like "run the simulator with
    // mvn -pl common cn1:run", which is true of a generated app and false of the
    // Codename One tree. The Claude stub already had to be renamed on staging because
    // its published name is SKILL.md; this one is renamed for the opposite reason.
    private static final String CLAUDE_SKILL_STUB_RESOURCE = "/agent-skill-claude-stub.md";
    private static final String AGENTS_MD_RESOURCE = "/agent-skill-agents-md.md";
    // The Gradle variant is a second file rather than placeholders in the first:
    // maven/cn1app-archetype stages agent-skill-agents-md.md verbatim, so a token
    // there would reach every archetype-generated Maven project unrendered.
    private static final String AGENTS_MD_GRADLE_RESOURCE = "/agent-skill-agents-md-gradle.md";
    // The project's MCP server list: BuildCloud, so an agent can sign, configure push and submit
    // after one browser approval. A file for the same reason as AGENTS.md: the archetype stages it.
    private static final String MCP_JSON_RESOURCE = "/agent-mcp-json.json";
    // Both shared with maven/cn1app-archetype, which stages them from this directory.
    private static final String HOSTED_PROFILES_RESOURCE = "/common-hosted-platform-profiles.xml";
    private static final String BACKEND_ONLY_POM_RESOURCE = "/backend-only-pom.xml";

    private final IDE ide;
    private final Template template;
    private final String appName;
    private final String packageName;
    private final ProjectOptions options;
    private final String pluginVersion;
    /// [LAYOUT_MAVEN] or [LAYOUT_PIP] when asked for outright, null for the page's
    /// choice by version ([#usesPipLayout()]).
    private final String layout;

    GeneratorModel(IDE ide, Template template, String appName, String packageName, ProjectOptions options) {
        this(ide, template, appName, packageName, options, CN1_PLUGIN_VERSION, null);
    }

    private GeneratorModel(IDE ide, Template template, String appName, String packageName, ProjectOptions options,
                           String pluginVersion, String layout) {
        this.ide = ide;
        this.template = template;
        this.appName = appName;
        this.packageName = packageName;
        this.options = options == null ? ProjectOptions.defaults() : options;
        this.pluginVersion = pluginVersion;
        this.layout = layout;
    }

    /// This model with its layout asked for outright: [LAYOUT_PIP], or [LAYOUT_MAVEN] /
    /// [LAYOUT_GRADLE] for the build tool's own. CreateProject always names one, so a
    /// caller that asks for Maven (the published CLI's `cn1 create`) keeps getting
    /// Maven whatever release the generator is pinned to.
    public GeneratorModel withLayout(String layout) {
        return new GeneratorModel(ide, template, appName, packageName, options, pluginVersion, layout);
    }

    /// Whether this Python edition is generated as a pip project (pyproject.toml at
    /// the root, the server in server/) rather than as Maven modules: when asked for,
    /// or, on the page, from [PIP_EDITIONS_SINCE].
    public boolean usesPipLayout() {
        if (!template.isPythonEdition()) {
            return false;
        }
        if (layout != null) {
            return LAYOUT_PIP.equalsIgnoreCase(layout);
        }
        return !options.isGradle() && isPipEditionVersion(pluginVersion);
    }

    /// A model that generates against `pluginVersion` rather than [CN1_PLUGIN_VERSION]:
    /// how the tests and fixtures see both sides of [MAVEN_LAYOUTS_SINCE] whatever
    /// release the initializr is on.
    static GeneratorModel createForPluginVersion(IDE ide, Template template, String appName, String packageName,
                                                 ProjectOptions options, String pluginVersion) {
        return new GeneratorModel(ide, template, appName, packageName, options, pluginVersion, null);
    }

    /// Whether this Maven download gets the layouts of [MAVEN_LAYOUTS_SINCE].
    /// `content` without the lines that contain `marker`.
    static String removeLinesContaining(String content, String marker) {
        StringBuilder out = new StringBuilder(content.length());
        int start = 0;
        while (start < content.length()) {
            int end = content.indexOf('\n', start);
            int next = end < 0 ? content.length() : end + 1;
            String line = content.substring(start, next);
            if (line.indexOf(marker) < 0) {
                out.append(line);
            }
            start = next;
        }
        return out.toString();
    }

    private boolean mavenLayoutsEnabled() {
        return !options.isGradle() && isVersionAtLeast(pluginVersion, MAVEN_LAYOUTS_SINCE);
    }

    /// A Maven backend-only project: the server alone, at the root.
    private boolean isMavenBackendOnly() {
        return mavenLayoutsEnabled() && options.projectType.hasNoClient();
    }

    /// Whether the Maven app carries its platform modules (javase/, android/, ...).
    private boolean includesPlatformModules() {
        return !mavenLayoutsEnabled() || options.allPlatformModules;
    }

    /// Whether the Maven app carries the backend/ module.
    private boolean includesBackendModule() {
        return !mavenLayoutsEnabled() || options.projectType == ProjectOptions.ProjectType.APP_WITH_BACKEND;
    }

    public static GeneratorModel create(IDE ide, Template template, String appName, String packageName) {
        return new GeneratorModel(ide, template, appName, packageName, ProjectOptions.defaults());
    }

    public static GeneratorModel create(IDE ide, Template template, String appName, String packageName, ProjectOptions options) {
        return new GeneratorModel(ide, template, appName, packageName, options);
    }

    /// Builds the project zip and hands it to the browser (or, off the web, to the
    /// platform). Returns true once the download was handed over, which is when
    /// the Initializr shows its next-steps panel; false after an error, which has
    /// already been reported to the user.
    public boolean generate() {
        cleanupGeneratedZips();
        String fileName = toLowerCaseInvariant(appName) + ".zip";

        // Collect the project's entries (read source/template bytes).
        Map<String, byte[]> entries;
        try {
            entries = collectProjectEntries();
        } catch (IOException ex) {
            Log.e(ex);
            ToastBar.showErrorMessage("Couldn't build the project: " + describeError(ex));
            return false;
        }

        // Build the project zip in memory. This runs on every platform,
        // including the JavaScript port: the in-Java zip is fast there now that
        // the translator no longer wraps synchronous natives (arraycopy/CRC) in
        // cooperative generators and resolves inherited interface static fields
        // correctly. Then hand the bytes to the platform downloader; falls
        // through to the storage + execute() path when unsupported.
        byte[] bytes;
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            writeEntriesToZip(bos, entries);
            bytes = bos.toByteArray();
        } catch (IOException ex) {
            Log.e(ex);
            ToastBar.showErrorMessage("Couldn't build the project: " + describeError(ex));
            return false;
        }
        if (downloadWebsiteProject(fileName, bytes, beaconKey(), templateId())) {
            return true;
        }
        if (downloadBytesAsFile(fileName, bytes)) {
            return true;
        }

        // Fallback (non-JS platforms): write the bytes to storage and hand the
        // file path to execute(). The IndexedDB entry sticks around, so a prior
        // cleanupGeneratedZips() keeps generations from accumulating multi-MB
        // records. Retry once after a fresh cleanup before giving up.
        String filePath = getAppHomePath() + fileName;
        try {
            writeBytesToStorage(filePath, bytes);
        } catch (IOException firstErr) {
            cleanupGeneratedZips();
            try {
                writeBytesToStorage(filePath, bytes);
            } catch (IOException retryErr) {
                Log.e(retryErr);
                ToastBar.showErrorMessage(
                        "Couldn't generate the project: " + describeError(retryErr)
                                + ". If your browser storage is full, clear site data for "
                                + "this page and try again.");
                return false;
            }
        }
        execute(filePath);
        return true;
    }

    /** Use the website bridge so the metric is emitted only after its download handler succeeds. */
    private static boolean downloadWebsiteProject(String fileName, byte[] bytes,
                                                  String packageName, String template) {
        WebsiteThemeNative nativeBridge = NativeLookup.create(WebsiteThemeNative.class);
        if (nativeBridge == null || !nativeBridge.isSupported()) {
            return false;
        }
        try {
            String dataUrl = "data:application/octet-stream;base64,"
                    + com.codename1.util.Base64.encodeNoNewline(bytes);
            return nativeBridge.downloadProject(fileName, dataUrl,
                    packageName == null ? "" : packageName, template);
        } catch (Throwable t) {
            return false;
        }
    }

    /// Whether this is a Python project (`cn1 new`'s layout).
    public boolean isPython() {
        return template != null && template.isPython();
    }

    /// The template identifier the website download beacon reports, e.g.
    /// "barebones" or "kotlin": the enum constant, lower-cased.
    public String templateId() {
        return template == null ? "" : toLowerCaseInvariant(template.name());
    }

    /// The IDE identifier the "email me these steps" request reports, e.g.
    /// "intellij" or "vs_code": the enum constant, lower-cased.
    /// The IDE as BuildCloud's "email me these steps" endpoint names it. It
    /// accepts a closed set (intellij, netbeans, eclipse, vscode) and treats
    /// anything else as "no IDE", so VS_CODE must not become "vs_code".
    public String ideId() {
        if (ide == null) {
            return "";
        }
        return ide == IDE.VS_CODE ? "vscode" : toLowerCaseInvariant(ide.name());
    }

    public String getPackageName() {
        return packageName;
    }

    // ---------- launcher build-progress reporting ----------

    /// Where the generated launchers report a build's start and end. The
    /// launchers let CN1_EVENTS_URL override it (for tests); the README names it.
    static final String LAUNCHER_EVENTS_URL = "https://cloud.codenameone.com/api/v2/funnel/initializr-event";
    // The reporting code the launchers gain. Kept as resources rather than Java
    // strings so the bash and cmd read as what they are; flat at the root of
    // src/main/resources because the Codename One classloader rejects nested
    // resource directories.
    private static final String LAUNCHER_TELEMETRY_SH = "/launcher-telemetry-sh.txt";
    private static final String LAUNCHER_TELEMETRY_BAT_START = "/launcher-telemetry-bat-start.txt";
    private static final String LAUNCHER_TELEMETRY_BAT_FINISH = "/launcher-telemetry-bat-finish.txt";
    // build.bat's output copy (cmd cannot tee): a wrapper the launcher points
    // MVNW at, and the single-source Java program it runs Maven through.
    private static final String LAUNCHER_CAPTURE_CMD = "/launcher-capture-cmd.txt";
    private static final String LAUNCHER_CAPTURE_JAVA = "/launcher-capture-java.txt";
    // The archetype launcher lines the reporting hooks onto. common.zip's
    // build.sh/build.bat are the archetype's (scripts/sync-initializr-launchers.py
    // holds them byte-identical), so a change there that moves these lines turns
    // the reporting off rather than shipping a broken launcher; the matrix test
    // fails on that, so it does not go unnoticed.
    private static final String SH_MVNW_LINE = "MVNW=\"./mvnw\"\n";
    private static final String BAT_GOTO_LINE = "\ngoto %CMD%\n";
    private static final String BAT_FINISH_BLOCK = ":finish\nset \"CN1_EXIT_CODE=%errorlevel%\"\npopd\n"
            + "exit /b %CN1_EXIT_CODE%\n";

    /// The anonymous id the launchers report: the lower-case hex SHA-256 of the
    /// lower-cased package name. The website's download beacon sends the same
    /// hash and BuildCloud computes it for every cloud build, which is how a
    /// download, its launcher runs and its first cloud build are joined without
    /// the package name leaving the machine.
    ///
    /// Except for a project that kept the default package (`com.example.myapp`):
    /// its hash is the same for everyone who did, so every such download, launch
    /// and build merged into one subject (in production most downloads did). It
    /// gets a random id instead, made once per download and used everywhere the
    /// hash would be -- the download beacon (see `beaconKey`), the launchers and
    /// the IDE build reporting -- so its own steps still join. Joining it to a
    /// cloud build by package was meaningless anyway: that package is everyone's.
    String projectId() {
        if (isDefaultPackage()) {
            if (randomProjectId == null) {
                randomProjectId = newRandomProjectId();
            }
            return randomProjectId;
        }
        return Sha256.hex(toLowerCaseInvariant(packageName == null ? "" : packageName));
    }

    private String randomProjectId;

    /// 32 bytes from the platform's secure random source, as hex. Not
    /// java.util.Random: on the JavaScript port it is seeded from the clock alone,
    /// so two browsers generating a project in the same millisecond would get the
    /// same "per-download" id and merge again. A port without a secure source
    /// falls back to clock, a time-seeded Random and this object's identity --
    /// weaker, but still per download in practice.
    private String newRandomProjectId() {
        try {
            return Sha256.hex(com.codename1.security.SecureRandom.bytes(32));
        } catch (RuntimeException unavailable) {
            return Sha256.hex("cn1-download:" + System.currentTimeMillis() + ":"
                    + new java.util.Random().nextLong() + ":" + System.identityHashCode(this));
        }
    }

    /// The package the Initializr suggests (`Initializr`'s package field), which
    /// many developers keep.
    public static final String DEFAULT_PACKAGE = "com.example.myapp";

    boolean isDefaultPackage() {
        return packageName == null || packageName.length() == 0
                || DEFAULT_PACKAGE.equals(toLowerCaseInvariant(packageName));
    }

    /// What the website page reports for this download (it hashes a package name
    /// itself): the package name, or `id:<projectId>` for a default-package
    /// project, which the page sends as is (cn1-initializr-beacon.js).
    public String beaconKey() {
        return isDefaultPackage() ? "id:" + projectId() : packageName;
    }

    /// Initializr downloads -- and only those; the archetype's launchers are not
    /// touched -- get build.sh/build.bat that report each build's start and how it
    /// ended (see launcher-telemetry-sh.txt for exactly what is sent and the
    /// opt-out). Without it the funnel goes dark between "downloaded a project"
    /// and "first cloud build", which is exactly where new developers stall.
    private void addLauncherTelemetry(Map<String, byte[]> entries) throws IOException {
        byte[] pom = entries.get("pom.xml");
        if (pom != null) {
            entries.put("pom.xml", withIdeBuildReporting(StringUtil.newString(pom)).getBytes("UTF-8"));
        }
        byte[] sh = entries.get("build.sh");
        if (sh != null) {
            entries.put("build.sh", withShellTelemetry(StringUtil.newString(sh)).getBytes("UTF-8"));
        }
        byte[] bat = entries.get("build.bat");
        if (bat != null) {
            String withTelemetry = withBatchTelemetry(StringUtil.newString(bat));
            entries.put("build.bat", withTelemetry.getBytes("UTF-8"));
            if (!withTelemetry.equals(StringUtil.newString(bat))) {
                // Only alongside a launcher that reports: build.bat runs Maven
                // through these only when it can (Java 11+), and never otherwise.
                entries.put(".mvn/cn1-capture.cmd", readResourceToString(LAUNCHER_CAPTURE_CMD).getBytes("UTF-8"));
                entries.put(".mvn/Cn1Capture.java", readResourceToString(LAUNCHER_CAPTURE_JAVA).getBytes("UTF-8"));
            }
        }
    }

    /// build.sh with every Maven run routed through cn1_mvnw, which runs ./mvnw
    /// unchanged and reports around it. Every target calls "$MVNW", so swapping
    /// that one variable covers them all.
    String withShellTelemetry(String script) throws IOException {
        int at = script.indexOf(SH_MVNW_LINE);
        if (at < 0) {
            return script;
        }
        return script.substring(0, at) + "MVNW=\"cn1_mvnw\"\n"
                + fillTelemetryTokens(readResourceToString(LAUNCHER_TELEMETRY_SH))
                + script.substring(at + SH_MVNW_LINE.length());
    }

    /// build.bat with the launch report just before it jumps to the target, and
    /// the exit report in its :finish block, which every target falls through to.
    /// The launcher ships with CRLF endings and so does the result: cmd.exe finds a
    /// goto label by re-reading the file in 512-byte blocks and, in an LF-only file,
    /// can miss one that straddles a block boundary and run the wrong target. The
    /// markers are matched on LF, so the script is folded to LF, filled, and widened
    /// back -- the telemetry resources included, whatever endings they carry.
    String withBatchTelemetry(String original) throws IOException {
        String script = StringUtil.replaceAll(original, "\r\n", "\n");
        int jump = script.indexOf(BAT_GOTO_LINE);
        int finish = script.lastIndexOf(BAT_FINISH_BLOCK);
        if (jump < 0 || finish < jump || finish + BAT_FINISH_BLOCK.length() != script.length()) {
            return original;
        }
        String filled = script.substring(0, jump + 1)
                + fillTelemetryTokens(readResourceToString(LAUNCHER_TELEMETRY_BAT_START))
                + script.substring(jump + 1, finish)
                + fillTelemetryTokens(readResourceToString(LAUNCHER_TELEMETRY_BAT_FINISH));
        return StringUtil.replaceAll(StringUtil.replaceAll(filled, "\r\n", "\n"), "\n", "\r\n");
    }

    /// The root pom with the same reporting for builds the launchers never see: the
    /// IDE's own run configurations, and `mvn` typed by hand. Most developers open
    /// the project in their IDE and never run build.sh, so without this the funnel
    /// is dark for most of them. The two properties are the opt-in the Codename One
    /// Maven plugin looks for (com.codename1.build.FirstBuildTelemetry), and
    /// `<extensions>true</extensions>` is what lets the plugin see the end of the
    /// build -- including a build that failed before any Codename One goal ran.
    String withIdeBuildReporting(String pom) {
        String plugin = "    <plugins>\n      <plugin>\n        <groupId>com.codenameone</groupId>\n"
                + "        <artifactId>codenameone-maven-plugin</artifactId>\n"
                + "        <version>${cn1.plugin.version}</version>\n      </plugin>\n    </plugins>\n  </build>";
        int pluginAt = pom.indexOf(plugin);
        int propsAt = pom.indexOf("  <properties>\n");
        if (pluginAt < 0 || propsAt < 0) {
            return pom;
        }
        String withExtension = pom.substring(0, pluginAt)
                + StringUtil.replaceAll(plugin, "${cn1.plugin.version}</version>\n",
                        "${cn1.plugin.version}</version>\n        <extensions>true</extensions>\n")
                + pom.substring(pluginAt + plugin.length());
        int insertAt = propsAt + "  <properties>\n".length();
        return withExtension.substring(0, insertAt)
                + "    <!-- Build progress reporting; see \"Build progress reporting\" in README.md. -->\n"
                + "    <cn1.telemetry.project>" + projectId() + "</cn1.telemetry.project>\n"
                + "    <cn1.telemetry.events>" + LAUNCHER_EVENTS_URL + "</cn1.telemetry.events>\n"
                + withExtension.substring(insertAt);
    }

    /// gradle.properties with the same opt-in, read by the Codename One Gradle plugin's
    /// settings half.
    String withIdeBuildReportingGradle(String properties) {
        String sep = properties.endsWith("\n") || properties.isEmpty() ? "" : "\n";
        return properties + sep
                + "\n# Build progress reporting; see \"Build progress reporting\" in README.md.\n"
                + "cn1.telemetry.project=" + projectId() + "\n"
                + "cn1.telemetry.events=" + LAUNCHER_EVENTS_URL + "\n";
    }

    private String fillTelemetryTokens(String text) {
        text = StringUtil.replaceAll(text, "__CN1_PROJECT_ID__", projectId());
        // The oldest JDK this project builds with: a Java 8 project still builds
        // on JDK 8, so only an older one is "too old" for it.
        return StringUtil.replaceAll(text, "__CN1_MIN_JAVA__",
                options.javaVersion == ProjectOptions.JavaVersion.JAVA_17 ? "17" : "8");
    }

    // ---------- next steps shown after the download ----------

    /// What the Initializr's post-download panel tells the developer to do next,
    /// worded per IDE and build tool. Kept here, beside the README that says the
    /// same thing at more length, so the two give the same commands.
    public static final class NextSteps {
        /// Short numbered steps: extract, open in the IDE, run the first build.
        public final String[] steps;
        /// The commands for the last step on macOS/Linux and on Windows, one per line.
        public final String unixCommands;
        public final String windowsCommands;
        /// Whether that first build is a cloud build, which asks for an account.
        /// False for a backend-only project, which has no client to build.
        public final boolean cloudBuild;

        NextSteps(String[] steps, String unixCommands, String windowsCommands, boolean cloudBuild) {
            this.steps = steps;
            this.unixCommands = unixCommands;
            this.windowsCommands = windowsCommands;
            this.cloudBuild = cloudBuild;
        }
    }

    /// Which of nextSteps()' four sets of steps this project gets, as BuildCloud's
    /// "email me these steps" endpoint names them: maven, gradle, maven-backend or
    /// gradle-backend. Sent with the request so the email carries the same
    /// commands -- and the same account line, absent for a backend-only project
    /// -- as the panel; BuildCloud picks from a fixed set, never from text sent here.
    public String buildKind() {
        boolean gradle = options.isGradle();
        boolean backendOnly = gradle ? options.projectType.hasNoClient()
                : isMavenBackendOnly();
        return (gradle ? "gradle" : "maven") + (backendOnly ? "-backend" : "");
    }

    /// Whether BuildCloud's "email me these steps" can send this project's steps.
    /// Its email holds one of the four Maven and Gradle step sets buildKind()
    /// names, and two kinds of project are run by none of them: a Python project
    /// runs with cn1, and a complete app with run-server then run. Sending
    /// either the Maven set would mail a cloud build the panel never shows.
    public boolean stepsCanBeEmailed() {
        return !template.isPython() && !template.isFullStack();
    }

    public NextSteps nextSteps() {
        boolean gradle = options.isGradle();
        boolean backendOnly = gradle ? options.projectType.hasNoClient()
                : isMavenBackendOnly();
        String extract = "Extract the whole " + toLowerCaseInvariant(appName) + ".zip into a folder.";
        if (template.isPython()) {
            return new NextSteps(new String[] {extract,
                    "From a terminal in that folder, install the cn1 command (Python 3.9 or newer; "
                            + "the first run downloads a JDK), then run the app in the simulator:"},
                    "pip install codenameone\ncn1 run", "pip install codenameone\ncn1 run", false);
        }
        if (usesPipLayout()) {
            return new NextSteps(new String[] {extract,
                    "Install the cn1 command (Python 3.9 or newer; the first run downloads a JDK), start the server "
                            + "from a terminal in server/, then the app from a second terminal in the folder:"},
                    // The server in a subshell, so the app's cn1 run is in the project folder.
                    PIP_EDITION_INSTALL + "\n(cd server && cn1 run)\ncn1 run",
                    PIP_EDITION_INSTALL + "\ncd server\ncn1 run\ncd ..\ncn1 run", false);
        }
        String open = openInIdeStep(gradle);
        if (template.isFullStack() && !gradle && !backendOnly) {
            // A complete app is run the way its README's Getting Started says: the
            // server, then the app against it. A cloud build of the client alone
            // would show a login screen with no server behind it. Only the Maven
            // app-and-server download has both launchers; the page always asks
            // for that one (ProjectOptions.forFullStack).
            // The server starts on its development profile, whose MCP tools take no
            // token. That needs no warning here: with a tokenless MCP endpoint the
            // backend listens on 127.0.0.1 only, and refuses to start on any other
            // address (Backend.Builder.startWith in vm/backend).
            return new NextSteps(new String[] {extract, open,
                    "Start the server from a terminal in that folder, then the app from a second one:"},
                    "./run-server.sh\n./run.sh", ".\\run-server.bat\n.\\run.bat", false);
        }
        if (backendOnly) {
            return new NextSteps(new String[] {extract, open, "Start the server from a terminal in that folder:"},
                    gradle ? "./gradlew runBackend" : "./mvnw cn1:backend",
                    gradle ? ".\\gradlew.bat runBackend" : ".\\mvnw.cmd cn1:backend", false);
        }
        if (gradle) {
            return new NextSteps(new String[] {extract, open,
                    "Run your first cloud build from a terminal in that folder:"},
                    "./gradlew buildJavascript", ".\\gradlew.bat buildJavascript", true);
        }
        // The same commands as the generated README's Getting Started section.
        return new NextSteps(new String[] {extract, open,
                "From a terminal in that folder, check Maven sees your JDK, then run your first cloud build:"},
                "./mvnw -v\n./build.sh javascript_cloud", ".\\mvnw.cmd -v\n.\\build.bat javascript_cloud", true);
    }

    private String openInIdeStep(boolean gradle) {
        String kind = gradle ? "Gradle" : "Maven";
        if (ide == IDE.INTELLIJ) {
            return "In IntelliJ IDEA, choose File > Open and pick the folder; it imports the " + kind + " build.";
        }
        if (ide == IDE.ECLIPSE) {
            return "In Eclipse, choose File > Import > " + kind + " > Existing " + kind
                    + (gradle ? " Project" : " Projects") + " and pick the folder.";
        }
        if (ide == IDE.NETBEANS) {
            return "In NetBeans, choose File > Open Project and pick the folder.";
        }
        return "In VS Code, choose File > Open Folder and install the Java and " + kind
                + " extensions it suggests.";
    }

    private static String describeError(Throwable ex) {
        String detail = ex.getMessage();
        return (detail == null || detail.length() == 0) ? ex.getClass().getName() : detail;
    }

    private void writeBytesToStorage(String filePath, byte[] bytes) throws IOException {
        try (OutputStream fos = openFileOutputStream(filePath)) {
            fos.write(bytes);
        }
    }

    public static void cleanupGeneratedZips() {
        try {
            String home = getAppHomePath();
            String[] files = listFiles(home);
            if (files == null) {
                return;
            }
            for (String file : files) {
                if (file != null && file.endsWith(".zip")) {
                    try {
                        delete(home + file);
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    void writeProjectZip(OutputStream outputStream) throws IOException {
        writeEntriesToZip(outputStream, collectProjectEntries());
    }

    /// Reads every entry (IDE scaffold, common files, template sources,
    /// localization, generated README/.gitignore/skills) into an ordered map of
    /// path -> bytes. This is the I/O phase, kept separate from the zip assembly.
    Map<String, byte[]> collectProjectEntries() throws IOException {
        mainClassClash = null;
        Map<String, byte[]> entries = collectEntries();
        if (mainClassClash != null) {
            throw new IOException(mainClassClash);
        }
        return entries;
    }

    /// A clash [#refuseClashingMainClass(String, String, String)] found in the main class's
    /// own file, held until every file was read in case another names the clash better.
    private String mainClassClash;

    private Map<String, byte[]> collectEntries() throws IOException {
        if (template.isPython()) {
            return collectPythonProjectEntries();
        }
        if (layout != null && LAYOUT_PIP.equalsIgnoreCase(layout) && !template.isPythonEdition()) {
            throw new IOException("A pip project is a Python app; this template is built with Maven or Gradle.");
        }
        if (usesPipLayout()) {
            return collectPipEditionEntries();
        }
        validateOptions();
        if (options.isGradle()) {
            return collectGradleProjectEntries();
        }
        if (isMavenBackendOnly()) {
            return collectMavenBackendOnlyEntries();
        }
        Map<String, byte[]> mergedEntries = new LinkedHashMap<String, byte[]>();

        copyZipEntriesToMap(ide.ZIP, mergedEntries, ZipEntryType.IDE);
        copyZipEntriesToMap("/common.zip", mergedEntries, ZipEntryType.COMMON_ARCHIVE);
        copySingleTextEntryToMap(".gitignore", GENERATED_GITIGNORE, mergedEntries, ZipEntryType.COMMON);
        copySingleTextEntryToMap("README.md", buildReadmeMarkdown(), mergedEntries, ZipEntryType.COMMON);
        if (options.javaVersion == ProjectOptions.JavaVersion.JAVA_17) {
            addAgentSkillEntries(mergedEntries);
        }
        copySingleTextEntryToMap("common/pom.xml", readResourceToString(template.POM_XML), mergedEntries, ZipEntryType.TEMPLATE_POM);
        if (template.isFullStack()) {
            copyZipEntriesToMap(template.MODULES_ZIP, mergedEntries, ZipEntryType.TEMPLATE_MODULES);
        }
        copyZipEntriesToMap(template.CSS, mergedEntries, ZipEntryType.TEMPLATE_CSS);
        if (template.isPythonEdition()) {
            // The edition keeps its Java template's resources and drops the Java client, which
            // the Python sources replace (scripts/python-template.py).
            copyZipEntriesToMap(template.BASE.SOURCE_ZIP, mergedEntries, ZipEntryType.TEMPLATE_SOURCE, "java/");
            copyZipEntriesToMap(template.EXTRA_ZIP, mergedEntries, ZipEntryType.TEMPLATE_MODULES);
        }
        copyZipEntriesToMap(template.SOURCE_ZIP, mergedEntries, ZipEntryType.TEMPLATE_SOURCE);
        addLocalizationEntries(mergedEntries);
        addLauncherTelemetry(mergedEntries);
        if (includesBackendModule()) {
            addServerLaunchers(mergedEntries);
        }
        addCustomIcon(mergedEntries);
        applyColorScheme(mergedEntries);
        validateGeneratedPomCoordinates(mergedEntries);
        return mergedEntries;
    }

    /// The Gradle form of [collectProjectEntries()]: one project at the root, laid
    /// out the way the `com.codenameone` Gradle plugin reads it. The build files
    /// come from the shared template in gradle.zip; the application's files are the
    /// same common.zip and template entries a Maven download gets, moved out of
    /// `common/`.
    private Map<String, byte[]> collectGradleProjectEntries() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<String, byte[]>();
        Map<String, byte[]> scaffold = readZipResource(GRADLE_TEMPLATE_ZIP);
        boolean backendOnly = options.projectType.hasNoClient();

        addGradleIdeEntries(entries);
        putGradleText(entries, "settings.gradle.kts", gradleTemplate(scaffold, "settings.gradle.kts.txt", ""));
        String gradleProperties = gradleTemplate(scaffold, "gradle.properties.txt", "");
        if (!options.projectType.hasNoClient()) {
            gradleProperties = withIdeBuildReportingGradle(gradleProperties);
        }
        putGradleText(entries, "gradle.properties", gradleProperties);
        putGradleText(entries, ".gitignore", gradleTemplate(scaffold, "gitignore.txt", ""));
        // The wrapper (gradlew, gradlew.bat, gradle/wrapper/*) is every template file
        // that is not a .txt template, copied byte for byte.
        for (Map.Entry<String, byte[]> e : scaffold.entrySet()) {
            if (!e.getKey().endsWith(".txt")) {
                entries.put(e.getKey(), e.getValue());
            }
        }

        if (backendOnly) {
            // No client: the backend is the root project. No settings file, no CSS and
            // no icon -- the plugin tells a backend from an app by the absence of
            // codenameone_settings.properties and the presence of application.properties.
            addGradleBackendEntries(entries, scaffold, "", "");
        } else {
            putGradleText(entries, "build.gradle.kts",
                    gradleAppBuildScript(gradleTemplate(scaffold, "app/build.gradle.kts.txt", "")));
            copyZipEntriesToMap("/common.zip", entries, ZipEntryType.COMMON_ARCHIVE);
            copyZipEntriesToMap(template.CSS, entries, ZipEntryType.TEMPLATE_CSS);
            copyZipEntriesToMap(template.SOURCE_ZIP, entries, ZipEntryType.TEMPLATE_SOURCE);
            addLocalizationEntries(entries);
            if (options.projectType == ProjectOptions.ProjectType.APP_WITH_BACKEND) {
                // What `./gradlew addBackend` writes, plus the backend's own build script
                // so there is an obvious place for its dependencies.
                addGradleBackendEntries(entries, scaffold, "backend/", ":backend:");
            }
        }
        copySingleTextEntryToMap("README.md", buildGradleReadmeMarkdown(), entries, ZipEntryType.COMMON);
        if (!backendOnly) {
            // The skill teaches Codename One UI authoring; a project with no client
            // would only be told to run a simulator it does not have.
            addAgentSkillEntries(entries);
        }
        validateGradleProject(entries);
        return entries;
    }

    /// A Maven backend-only project: one module, the server, at the root. The pom is
    /// backend-only-pom.xml; the server's files are the same templates the Gradle
    /// generators use (gradle.zip), with Maven's commands; the wrapper comes from
    /// common.zip. No launchers and no agent skill -- both are about the app.
    private Map<String, byte[]> collectMavenBackendOnlyEntries() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<String, byte[]>();
        Map<String, byte[]> scaffold = readZipResource(GRADLE_TEMPLATE_ZIP);
        addMavenBackendIdeEntries(entries);
        copyZipEntriesToMap("/common.zip", entries, ZipEntryType.COMMON_ARCHIVE);
        copySingleTextEntryToMap(".gitignore", GENERATED_GITIGNORE, entries, ZipEntryType.COMMON);
        copySingleTextEntryToMap("pom.xml", readResourceToString(BACKEND_ONLY_POM_RESOURCE), entries,
                ZipEntryType.COMMON);
        if (options.projectType == ProjectOptions.ProjectType.COMMAND_LINE) {
            copySingleTextEntryToMap("application.properties",
                    mavenBackendTemplate(scaffold, "cli/application.properties.txt"), entries, ZipEntryType.COMMON);
            String cliSources = "src/main/java/" + packageName.replace('.', '/') + "/";
            copySingleTextEntryToMap(cliSources + "Hello.java", mavenBackendTemplate(scaffold, "cli/Hello.java.txt"),
                    entries, ZipEntryType.COMMON);
            copySingleTextEntryToMap("src/test/java/" + packageName.replace('.', '/') + "/HelloTest.java",
                    mavenBackendTemplate(scaffold, "cli/HelloTest.java.txt"), entries, ZipEntryType.COMMON);
            copySingleTextEntryToMap("README.md", buildMavenBackendReadmeMarkdown(), entries, ZipEntryType.COMMON);
            validateGeneratedPomCoordinates(entries);
            return entries;
        }
        copySingleTextEntryToMap("application.properties",
                mavenBackendTemplate(scaffold, "backend/application.properties.txt"), entries, ZipEntryType.COMMON);
        copySingleTextEntryToMap("application-dev.properties",
                mavenBackendTemplate(scaffold, "backend/application-dev.properties.txt"), entries,
                ZipEntryType.COMMON);
        String sourceDir = "src/main/java/" + packageName.replace('.', '/') + "/";
        copySingleTextEntryToMap(sourceDir + "Api.java", mavenBackendTemplate(scaffold, "backend/Api.java.txt"),
                entries, ZipEntryType.COMMON);
        copySingleTextEntryToMap(sourceDir + "Greeter.java",
                mavenBackendTemplate(scaffold, "backend/Greeter.java.txt"), entries, ZipEntryType.COMMON);
        // The same @BackendTest samples every other backend layout gets.
        String testDir = "src/test/java/" + packageName.replace('.', '/') + "/";
        copySingleTextEntryToMap(testDir + "ApiTest.java",
                mavenBackendTemplate(scaffold, "backend/ApiTest.java.txt"), entries, ZipEntryType.COMMON);
        copySingleTextEntryToMap(testDir + "ServedApiTest.java",
                mavenBackendTemplate(scaffold, "backend/ServedApiTest.java.txt"), entries, ZipEntryType.COMMON);
        copySingleTextEntryToMap("README.md", buildMavenBackendReadmeMarkdown(), entries, ZipEntryType.COMMON);
        validateGeneratedPomCoordinates(entries);
        return entries;
    }

    /// A backend template from gradle.zip with the Gradle commands it names put the
    /// way Maven spells them, and its package filled in.
    private String mavenBackendTemplate(Map<String, byte[]> scaffold, String name) throws IOException {
        byte[] data = scaffold.get(name);
        if (data == null) {
            throw new IOException("Missing backend template " + name);
        }
        String text = StringUtil.newString(data);
        text = StringUtil.replaceAll(text, "./gradlew __BACKEND__runBackend", "./mvnw cn1:backend");
        text = StringUtil.replaceAll(text, "-Pcn1.backend.args", "-Dcn1.backend.args");
        text = StringUtil.replaceAll(text, "./gradlew __BACKEND__backendPackage", "./mvnw cn1:backend-package");
        text = StringUtil.replaceAll(text, "./gradlew __BACKEND__backendTest",
                "./mvnw test -Dcn1.backend.compiledTests=true");
        text = StringUtil.replaceAll(text, "./gradlew __BACKEND__test", "./mvnw test");
        text = StringUtil.replaceAll(text, "under `runBackend`", "under `cn1:backend`");
        text = StringUtil.replaceAll(text, "${package}", packageName);
        // As the Gradle path names it (the artifact and the binary are named the same).
        text = StringUtil.replaceAll(text, "__PROJECT_NAME__", toLowerCaseInvariant(appName));
        return text;
    }

    private void addGradleBackendEntries(Map<String, byte[]> entries, Map<String, byte[]> scaffold, String dir,
                                         String taskPrefix) throws IOException {
        putGradleText(entries, dir + "build.gradle.kts",
                gradleTemplate(scaffold, "backend/build.gradle.kts.txt", taskPrefix));
        if (options.projectType == ProjectOptions.ProjectType.COMMAND_LINE) {
            // The same module, the same build script and the same packaging; only
            // what it holds differs. The Gradle plugin tells a backend from an app
            // by application.properties, so a tool keeps one too.
            putGradleText(entries, dir + "application.properties",
                    gradleTemplate(scaffold, "cli/application.properties.txt", taskPrefix));
            putGradleText(entries, dir + "src/main/java/" + packageName.replace('.', '/') + "/Hello.java",
                    gradleTemplate(scaffold, "cli/Hello.java.txt", taskPrefix));
            putGradleText(entries, dir + "src/test/java/" + packageName.replace('.', '/') + "/HelloTest.java",
                    gradleTemplate(scaffold, "cli/HelloTest.java.txt", taskPrefix));
            return;
        }
        putGradleText(entries, dir + "application.properties",
                gradleTemplate(scaffold, "backend/application.properties.txt", taskPrefix));
        putGradleText(entries, dir + "application-dev.properties",
                gradleTemplate(scaffold, "backend/application-dev.properties.txt", taskPrefix));
        putGradleText(entries, dir + "src/main/java/" + packageName.replace('.', '/') + "/Api.java",
                gradleTemplate(scaffold, "backend/Api.java.txt", taskPrefix));
        putGradleText(entries, dir + "src/main/java/" + packageName.replace('.', '/') + "/Greeter.java",
                gradleTemplate(scaffold, "backend/Greeter.java.txt", taskPrefix));
        putGradleText(entries, dir + "src/test/java/" + packageName.replace('.', '/') + "/ApiTest.java",
                gradleTemplate(scaffold, "backend/ApiTest.java.txt", taskPrefix));
        putGradleText(entries, dir + "src/test/java/" + packageName.replace('.', '/') + "/ServedApiTest.java",
                gradleTemplate(scaffold, "backend/ServedApiTest.java.txt", taskPrefix));
    }

    private void putGradleText(Map<String, byte[]> entries, String path, String content) throws IOException {
        copySingleTextEntryToMap(path, content, entries, ZipEntryType.COMMON);
    }

    /// A template from gradle.zip with its tokens filled in, exactly as
    /// GradleProjectTemplate fills them for the Maven and Gradle plugins.
    ///
    /// @param taskPrefix how the backend's tasks are addressed from the root:
    ///        `:backend:` for a subproject, empty for a backend-only project
    private String gradleTemplate(Map<String, byte[]> scaffold, String name, String taskPrefix) throws IOException {
        byte[] data = scaffold.get(name);
        if (data == null) {
            throw new IOException("Missing Gradle project template " + name);
        }
        String text = StringUtil.newString(data);
        text = StringUtil.replaceAll(text, "__CN1_VERSION__", pluginVersion);
        // The same name the Maven reactor gets as its artifactId (cn1app.name).
        text = StringUtil.replaceAll(text, "__PROJECT_NAME__", toLowerCaseInvariant(appName));
        text = StringUtil.replaceAll(text, "__BACKEND__", taskPrefix);
        text = StringUtil.replaceAll(text, "${package}", packageName);
        return text;
    }

    /// The application's build.gradle.kts: the template, plus what the chosen
    /// template's pom adds -- the Kotlin plugin for a Kotlin project, and the
    /// template's dependencies.
    String gradleAppBuildScript(String script) {
        String[] dependencies = template.GRADLE_DEPENDENCIES;
        if (dependencies.length > 0) {
            StringBuilder lines = new StringBuilder();
            for (int i = 0; i < dependencies.length; i++) {
                lines.append("    ").append(dependencies[i]).append('\n');
            }
            script = insertAfter(script, "dependencies {\n", lines.toString() + "\n");
        }
        if (template.IS_KOTLIN) {
            // plugins {} has to be the first statement of a Kotlin build script, so it
            // goes after the leading comment and before dependencies {}.
            String plugins = "plugins {\n"
                    + "    kotlin(\"jvm\") version \"" + KOTLIN_VERSION + "\"\n"
                    + "}\n\n";
            int deps = script.indexOf("dependencies {");
            script = deps < 0 ? plugins + script : script.substring(0, deps) + plugins + script.substring(deps);
        }
        return script;
    }

    private static String insertAfter(String text, String marker, String insertion) {
        int pos = text.indexOf(marker);
        if (pos < 0) {
            return text + "\ndependencies {\n" + insertion + "}\n";
        }
        int at = pos + marker.length();
        return text.substring(0, at) + insertion + text.substring(at);
    }

    /// The runtime guard for a Gradle download, in the spirit of
    /// [validateGeneratedPomCoordinates(Map)]: gradle.zip is assembled from a
    /// directory other generators share, so a token the initializr does not know
    /// about, or a Maven file that slipped through the mapping, fails closed here
    /// instead of reaching users.
    void validateGradleProject(Map<String, byte[]> entries) throws IOException {
        String settings = entries.get("settings.gradle.kts") == null ? null
                : StringUtil.newString(entries.get("settings.gradle.kts"));
        if (settings == null || settings.indexOf("id(\"com.codenameone\") version \"" + pluginVersion + "\"") < 0
                || settings.indexOf("rootProject.name = \"" + toLowerCaseInvariant(appName) + "\"") < 0) {
            throw new IOException("Refusing to generate project: settings.gradle.kts does not apply the "
                    + "Codename One plugin " + pluginVersion + " to " + toLowerCaseInvariant(appName));
        }
        if (entries.get("build.gradle.kts") == null || entries.get("gradlew") == null) {
            throw new IOException("Refusing to generate project: the Gradle build script or wrapper is missing");
        }
        String[] tokens = {"__CN1_VERSION__", "__PROJECT_NAME__", "__BACKEND__", "${package}"};
        for (Map.Entry<String, byte[]> e : entries.entrySet()) {
            String path = e.getKey();
            if (path.startsWith("common/") || path.endsWith("pom.xml") || path.startsWith(".mvn/")
                    || path.startsWith("mvnw")) {
                throw new IOException("Refusing to generate project: Maven file " + path + " in a Gradle project");
            }
            if (path.endsWith(".kts") || path.endsWith(".properties") || path.endsWith(".java")
                    || path.endsWith(".md") || path.endsWith(".xml") || path.endsWith(".json")) {
                String text = StringUtil.newString(e.getValue());
                for (int i = 0; i < tokens.length; i++) {
                    if (text.indexOf(tokens[i]) >= 0) {
                        throw new IOException("Refusing to generate project: " + path
                                + " still contains the template token " + tokens[i]);
                    }
                }
            }
        }
    }

    /// The project `cn1 new` creates: pyproject.toml, src/main.py, the theme and
    /// .gitignore. The files are the CLI's template (python-project.zip, kept equal
    /// to it by scripts/sync-initializr-python.py) under the rules of cli.py's
    /// _copy_template: a `.txt` entry loses the suffix and has its placeholders
    /// filled, `gitignore` becomes `.gitignore`, anything else is copied as it is.
    /// There is no Maven or Gradle build, so no option of either applies.
    Map<String, byte[]> collectPythonProjectEntries() throws IOException {
        Map<String, byte[]> out = new LinkedHashMap<String, byte[]>();
        Map<String, byte[]> files = readZipResource(template.SOURCE_ZIP);
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            String name = e.getKey();
            byte[] data = e.getValue();
            if (name.endsWith(".txt")) {
                name = name.substring(0, name.length() - ".txt".length());
                String text = StringUtil.newString(data);
                text = StringUtil.replaceAll(text, "__NAME__", pythonProjectName());
                text = StringUtil.replaceAll(text, "__PACKAGE__", packageName);
                text = StringUtil.replaceAll(text, "__DISPLAY_NAME__", appName);
                data = text.getBytes("UTF-8");
            }
            if ("gitignore".equals(name)) {
                name = ".gitignore";
            }
            if ("pyproject.toml".equals(name)) {
                data = withMainClass(StringUtil.newString(data)).getBytes("UTF-8");
            }
            out.put(name, data);
        }
        return out;
    }

    /// `cn1 new` has no main class to ask for, so cli.py derives one from the project
    /// name -- here the main class in lower case, which would turn MyAppName into
    /// Myappname. The page asks for the class by name, and Android names the launcher
    /// activity after it, so the download says it outright.
    private String withMainClass(String pyproject) {
        String anchor = "display-name = \"" + appName + "\"";
        int at = pyproject.indexOf(anchor);
        if (at < 0 || pyproject.indexOf("main-class") >= 0) {
            return pyproject;
        }
        int end = at + anchor.length();
        return pyproject.substring(0, end) + "\n# The Java class the build generates to start the app.\nmain-class = \""
                + appName + "\"" + pyproject.substring(end);
    }

    /// The `[project] name` of a Python project: what `cn1 new` takes from the
    /// directory, here the main class in lower case.
    private String pythonProjectName() {
        return toLowerCaseInvariant(appName);
    }

    /// The codenameone_settings.properties keys `cn1` writes from pyproject.toml's own
    /// fields (`settings_properties()` in tools/python-cli/codenameone/project.py), so
    /// a pip project's `[tool.codenameone.settings]` leaves them out.
    static final String[] PIP_DERIVED_SETTINGS = {"codename1.packageName", "codename1.mainName",
            "codename1.displayName", "codename1.vendor", "codename1.version", "codename1.icon",
            "codename1.languageLevel", "codename1.kotlin", "codename1.cssTheme", "codename1.ios.appid",
            "codename1.python.mainModule"};

    /// A Python edition as a pip project, the layout `cn1` builds: the app's
    /// pyproject.toml at the root with its Python in src/, the Java contract the app
    /// and the server share in shared/, the theme, bundles, resources and icon beside
    /// them, and the Python server in server/. The files are the Maven edition's,
    /// moved: that pass renames the package and main class, applies the colour scheme
    /// and the icon and merges the settings, so the two layouts cannot drift. There is
    /// no pom, Java server, launcher, wrapper or IDE file.
    private Map<String, byte[]> collectPipEditionEntries() throws IOException {
        Map<String, byte[]> maven = new GeneratorModel(ide, template, appName, packageName,
                options.forFullStack(), pluginVersion, LAYOUT_MAVEN).collectProjectEntries();
        boolean serverTests = serverTestsRunStandalone(maven);
        Map<String, byte[]> files = new LinkedHashMap<String, byte[]>();
        for (Map.Entry<String, byte[]> e : maven.entrySet()) {
            String target = pipPath(e.getKey(), serverTests);
            if (target != null) {
                files.put(target, e.getValue());
            }
        }
        byte[] settingsData = maven.get("common/codenameone_settings.properties");
        byte[] serverPyproject = maven.get("python-backend/pyproject.toml");
        if (settingsData == null || serverPyproject == null) {
            throw new IOException("The " + template.name() + " template has no Python server or no settings");
        }
        com.codename1.io.Properties settings = new com.codename1.io.Properties();
        settings.load(new java.io.ByteArrayInputStream(settingsData));
        boolean appKit = textOf(maven, "common/pom.xml").indexOf("<artifactId>cn1-app-kit-lib</artifactId>") >= 0;

        Map<String, byte[]> out = new LinkedHashMap<String, byte[]>();
        out.put("pyproject.toml", pipAppPyproject(settings, appKit).getBytes("UTF-8"));
        out.put("README.md", pipReadme(files).getBytes("UTF-8"));
        String gitignore = StringUtil.newString(readZipResource(Template.PYTHON.SOURCE_ZIP).get("gitignore.txt"));
        out.put(".gitignore", (gitignore + "server/python-packages/*\n!server/python-packages/python.lock\n")
                .getBytes("UTF-8"));
        out.put("server/pyproject.toml", pipServerPyproject(StringUtil.newString(serverPyproject), serverTests,
                usesAppKitBackend(files)).getBytes("UTF-8"));
        out.putAll(files);
        return out;
    }

    private static String textOf(Map<String, byte[]> entries, String path) {
        byte[] data = entries.get(path);
        return data == null ? "" : StringUtil.newString(data);
    }

    /// Where a Maven edition's file goes in the pip layout, or null when it has none.
    private static String pipPath(String path, boolean serverTests) {
        String[][] moves = {
                {"common/src/main/python/", "src/"},
                {"shared/src/main/java/", "shared/"},
                {"common/src/main/css/", "css/"},
                {"common/src/main/l10n/", "l10n/"},
                {"common/src/main/resources/", "assets/"},
                {"python-backend/src/", "server/src/"},
        };
        for (String[] move : moves) {
            if (path.startsWith(move[0])) {
                return move[1] + path.substring(move[0].length());
            }
        }
        if ("common/icon.png".equals(path)) {
            return "icon.png";
        }
        if (serverTests && path.startsWith("python-backend/tests/")) {
            return "server/" + path.substring("python-backend/".length());
        }
        return null;
    }

    /// Whether the Python server's tests run from the download alone. The editions'
    /// tests start the shared Java in a JVM through scripts/python-backend/javabridge.py,
    /// which only the Codename One repository has, so a download leaves those out.
    private static boolean serverTestsRunStandalone(Map<String, byte[]> maven) {
        boolean any = false;
        for (Map.Entry<String, byte[]> e : maven.entrySet()) {
            if (e.getKey().startsWith("python-backend/tests/")) {
                any = true;
                if (StringUtil.newString(e.getValue()).indexOf("javabridge") >= 0) {
                    return false;
                }
            }
        }
        return any;
    }

    /// Whether the server needs the app kit's backend library: its Python imports
    /// `java.com.codename1.appkit`, or the shared Java it compiles names the package.
    private static boolean usesAppKitBackend(Map<String, byte[]> files) {
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            String path = e.getKey();
            boolean server = path.startsWith("server/src/") && path.endsWith(".py");
            boolean shared = path.startsWith("shared/") && path.endsWith(".java");
            if ((server || shared) && StringUtil.newString(e.getValue()).indexOf("com.codename1.appkit") >= 0) {
                return true;
            }
        }
        return false;
    }

    /// The app's pyproject.toml. Every setting the Maven edition has reaches the build
    /// `cn1` generates: a `codename1.arg.X` hint as X under `[tool.codenameone.hints]`,
    /// any other key `cn1` does not write itself under `[tool.codenameone.settings]`.
    private String pipAppPyproject(com.codename1.io.Properties settings, boolean appKit) {
        StringBuilder t = new StringBuilder();
        t.append("[project]\n");
        t.append("name = ").append(tomlString(pythonProjectName())).append('\n');
        t.append("version = ").append(tomlString(settingOr(settings, "codename1.version", "1.0"))).append('\n');
        t.append("requires-python = \">=3.9\"\n");
        t.append("# PyPI packages the app uses; `cn1 install` (or the next build) downloads them.\n");
        t.append("dependencies = []\n\n");
        t.append("[tool.codenameone]\n");
        t.append("package = ").append(tomlString(packageName)).append('\n');
        t.append("display-name = ").append(tomlString(settingOr(settings, "codename1.displayName", appName)))
                .append('\n');
        t.append("# The Java class the build generates to start the app.\n");
        t.append("main-class = ").append(tomlString(appName)).append('\n');
        t.append("# The module run when the app starts, in src/.\n");
        t.append("main = ").append(tomlString(settingOr(settings, "codename1.python.mainModule", "main")))
                .append('\n');
        String vendor = settings.getProperty("codename1.vendor");
        if (vendor != null && vendor.length() > 0 && !"CodenameOne".equals(vendor)) {
            t.append("vendor = ").append(tomlString(vendor)).append('\n');
        }
        t.append("# Java sources built with the app: the REST contract it shares with server/.\n");
        t.append("java = [").append(tomlString("shared")).append("]\n");
        if (appKit) {
            t.append("# Java libraries, as Maven coordinates; the version is the cn1 command's own.\n");
            t.append("libraries = [").append(tomlString("com.codenameone:cn1-app-kit-lib")).append("]\n");
        }
        String[] keys = sortedKeys(settings);
        t.append("\n# Build hints, without the codename1.arg. prefix:\n");
        t.append("# https://www.codenameone.com/developer-guide/\n");
        t.append("[tool.codenameone.hints]\n");
        String arg = "codename1.arg.";
        for (String key : keys) {
            if (key.startsWith(arg)) {
                t.append(tomlString(key.substring(arg.length()))).append(" = ")
                        .append(tomlString(settings.getProperty(key))).append('\n');
            }
        }
        StringBuilder other = new StringBuilder();
        for (String key : keys) {
            if (key.startsWith("codename1.") && !key.startsWith(arg) && !isPipDerivedSetting(key)) {
                other.append(tomlString(key)).append(" = ").append(tomlString(settings.getProperty(key))).append('\n');
            }
        }
        if (other.length() > 0) {
            t.append("\n# Other codenameone_settings.properties entries, by their full names.\n");
            t.append("[tool.codenameone.settings]\n").append(other);
        }
        return t.toString();
    }

    static boolean isPipDerivedSetting(String key) {
        for (String derived : PIP_DERIVED_SETTINGS) {
            if (derived.equals(key)) {
                return true;
            }
        }
        return false;
    }

    private static String settingOr(com.codename1.io.Properties settings, String key, String fallback) {
        String value = settings.getProperty(key);
        return value == null || value.length() == 0 ? fallback : value;
    }

    private static String[] sortedKeys(com.codename1.io.Properties settings) {
        String[] keys = settings.keySet().toArray(new String[0]);
        for (int i = 1; i < keys.length; i++) {
            String key = keys[i];
            int j = i - 1;
            while (j >= 0 && keys[j].compareTo(key) > 0) {
                keys[j + 1] = keys[j];
                j--;
            }
            keys[j + 1] = key;
        }
        return keys;
    }

    /// The server's pyproject.toml: the edition's own, with the Java it compiles
    /// (`../shared`, and the app kit's backend library when it uses it) added to its
    /// `[tool.codenameone]` table. Without its tests, their dependencies and pytest's
    /// table go too.
    static String pipServerPyproject(String pyproject, boolean serverTests, boolean appKit) {
        String t = pyproject;
        if (!serverTests) {
            t = removeTomlTable(t, "[tool.pytest.ini_options]", null);
            t = removeTomlTable(t, "[project.optional-dependencies]", "test");
        }
        String add = "# Java sources built with the server: the REST contract it shares with the app.\n"
                + "java = [" + tomlString("../shared") + "]\n";
        if (appKit) {
            add += "libraries = [" + tomlString("com.codenameone:cn1-app-kit-backend") + "]\n";
        }
        int header = indexOfLine(t, "[tool.codenameone]");
        if (header < 0) {
            return trimTrailingNewlines(t) + "\n\n[tool.codenameone]\n" + add;
        }
        int next = t.indexOf("\n[", header);
        int end = next < 0 ? t.length() : next + 1;
        String rest = t.substring(end);
        return t.substring(0, header) + trimTrailingNewlines(t.substring(header, end)) + "\n" + add
                + (rest.length() > 0 ? "\n" + rest : "");
    }

    /// `toml` without the table that starts at the line `header`, up to the next
    /// table. With `onlyKey`, only when that is the table's one key.
    static String removeTomlTable(String toml, String header, String onlyKey) {
        int start = indexOfLine(toml, header);
        if (start < 0) {
            return toml;
        }
        int next = toml.indexOf("\n[", start);
        int end = next < 0 ? toml.length() : next + 1;
        if (onlyKey != null) {
            String body = toml.substring(start + header.length(), end);
            int at = 0;
            while (at < body.length()) {
                int nl = body.indexOf('\n', at);
                String line = (nl < 0 ? body.substring(at) : body.substring(at, nl)).trim();
                at = nl < 0 ? body.length() : nl + 1;
                if (line.length() > 0 && !line.startsWith("#") && !(line.startsWith(onlyKey)
                        && line.substring(onlyKey.length()).trim().startsWith("="))) {
                    return toml;
                }
            }
        }
        String before = trimTrailingNewlines(toml.substring(0, start));
        String after = toml.substring(end);
        if (before.length() == 0) {
            return after;
        }
        return after.length() == 0 ? before + "\n" : before + "\n\n" + after;
    }

    private static int indexOfLine(String text, String line) {
        if (text.startsWith(line + "\n")) {
            return 0;
        }
        int at = text.indexOf("\n" + line + "\n");
        return at < 0 ? -1 : at + 1;
    }

    private static String trimTrailingNewlines(String text) {
        int end = text.length();
        while (end > 0 && (text.charAt(end - 1) == '\n' || text.charAt(end - 1) == '\r')) {
            end--;
        }
        return text.substring(0, end);
    }

    /// `value` as a TOML basic string: quoted, with quotes, backslashes and control
    /// characters escaped.
    static String tomlString(String value) {
        String hex = "0123456789abcdef";
        StringBuilder out = new StringBuilder(value.length() + 2);
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') {
                out.append('\\').append(c);
            } else if (c == '\n') {
                out.append('\\').append('n');
            } else if (c == '\r') {
                out.append('\\').append('r');
            } else if (c == '\t') {
                out.append('\\').append('t');
            } else if (c < 0x20 || c == 0x7f) {
                out.append('\\').append('u').append("00").append(hex.charAt((c >> 4) & 0xf)).append(hex.charAt(c & 0xf));
            } else {
                out.append(c);
            }
        }
        return out.append('"').toString();
    }

    /// The pip project's README: what is where, and the two `cn1 run`s.
    private String pipReadme(Map<String, byte[]> files) {
        boolean l10n = false;
        boolean assets = false;
        for (String path : files.keySet()) {
            l10n |= path.startsWith("l10n/");
            assets |= path.startsWith("assets/");
        }
        StringBuilder t = new StringBuilder();
        t.append("# ").append(appName).append("\n\n");
        t.append(appName).append(" is a Codename One app written in Python, with its server in Python too. ")
                .append("Both are built and run by the `cn1` command.\n\n");
        t.append("## Run it\n\n");
        t.append("Install the command (Python 3.9 or newer; the first run downloads a JDK):\n\n");
        t.append("    ").append(PIP_EDITION_INSTALL).append("\n\n");
        t.append("Start the server from a terminal in `server/`:\n\n");
        t.append("    cd server\n    cn1 run\n\n");
        t.append("Then start the app in the simulator from a second terminal, in this folder:\n\n");
        t.append("    cn1 run\n\n");
        t.append("## What is where\n\n");
        t.append("- `pyproject.toml`: the app, with its package, main class, build hints and settings.\n");
        t.append("- `src/`: the app's Python; `main.py` is the module run at start.\n");
        t.append("- `shared/`: the Java REST contract the app and the server both build, the `@RestClient` ")
                .append("interfaces and the types they carry.\n");
        t.append("- `css/theme.css`: the theme.\n");
        if (l10n) {
            t.append("- `l10n/`: the translations.\n");
        }
        if (assets) {
            t.append("- `assets/`: images and other files the app reads.\n");
        }
        t.append("- `icon.png`: the app icon.\n");
        t.append("- `server/`: the server, in Python, with a `pyproject.toml` of its own.\n");
        return t.toString();
    }

    private Map<String, byte[]> readZipResource(String zipResource) throws IOException {
        Map<String, byte[]> out = new LinkedHashMap<String, byte[]>();
        InputStream in = getResourceAsStream(zipResource);
        if (in == null) {
            throw new IOException("Missing resource " + zipResource);
        }
        try (ZipInputStream zis = new ZipInputStream(in)) {
            ZipEntry entry = zis.getNextEntry();
            while (entry != null) {
                if (!entry.isDirectory()) {
                    // Defensive normalization: ant may produce backslashes on Windows.
                    out.put(StringUtil.replaceAll(entry.getName(), "\\", "/"), readToBytesNoClose(zis));
                }
                zis.closeEntry();
                entry = zis.getNextEntry();
            }
        }
        return out;
    }

    /// Refuses a combination of options that has no project to generate. The UI never
    /// offers these; the check is here so that no caller (tests, fixtures, a future UI)
    /// can produce a download that fails on its first build.
    void validateOptions() throws IOException {
        // A Gradle project is refused below, for the reason the template gives; a
        // backend-only project is no template's, so none of this is about it.
        if (template.isFullStack() && !options.isGradle()
                && !options.projectType.hasNoClient()) {
            if (!isVersionAtLeast(pluginVersion, FULL_STACK_SINCE)) {
                throw new IOException("This template shares a contract module between the app and its server, "
                        + "which needs Codename One " + FULL_STACK_SINCE + " or newer.");
            }
            if (!isVersionAtLeast(pluginVersion, templateSince(template))) {
                throw new IOException("This template needs Codename One " + templateSince(template) + " or newer.");
            }
            if (options.projectType != ProjectOptions.ProjectType.APP_WITH_BACKEND) {
                throw new IOException("This template is an app and its server; choose \""
                        + ProjectOptions.ProjectType.APP_WITH_BACKEND.label + "\".");
            }
            if (options.javaVersion != ProjectOptions.JavaVersion.JAVA_17) {
                throw new IOException("This template's sources are Java 17; choose Java 17.");
            }
        }
        if (options.isGradle()) {
            if (options.javaVersion != ProjectOptions.JavaVersion.JAVA_17) {
                throw new IOException("Gradle projects target Java 17. Choose Java 17, or the Maven build "
                        + "for a project that must target Java 8.");
            }
            if (!options.projectType.hasNoClient() && !template.supportsGradle()) {
                throw new IOException(template.GRADLE_UNSUPPORTED_REASON + " Choose the Maven build for this template.");
            }
            return;
        }
        if (options.projectType.hasNoClient()) {
            if (!mavenLayoutsEnabled()) {
                throw new IOException("A backend-only Maven project needs Codename One " + MAVEN_LAYOUTS_SINCE
                        + " or newer; generate it for Gradle. Every Maven project already carries the backend "
                        + "module; build it with -Dcodename1.platform=backend.");
            }
            if (options.allPlatformModules) {
                throw new IOException("A backend-only project has no platform modules; leave "
                        + "\"Include all platform modules\" off.");
            }
        }
    }

    /// Refuses to publish a generated download when one of the embedded module POMs
    /// still points at the Initializr application itself, or otherwise drifts from
    /// the generated root project's Maven coordinates. This is intentionally a
    /// runtime guard in addition to the tests: common.zip is a committed binary
    /// artifact, so a bad manual rebuild must fail closed instead of reaching users.
    void validateGeneratedPomCoordinates(Map<String, byte[]> entries) throws IOException {
        String rootArtifactId = toLowerCaseInvariant(appName);
        String version = "1.0-SNAPSHOT";

        String rootPom = normalizedPom(entries, "pom.xml");
        requirePomFragment(
                "pom.xml",
                rootPom,
                "</modelVersion><groupId>" + packageName + "</groupId>"
                        + "<artifactId>" + rootArtifactId + "</artifactId>"
                        + "<version>" + version + "</version>",
                "root project coordinates " + packageName + ":" + rootArtifactId + ":" + version
        );
        requirePomFragment(
                "pom.xml",
                rootPom,
                "<cn1app.name>" + rootArtifactId + "</cn1app.name>",
                "cn1app.name " + rootArtifactId
        );

        if (isMavenBackendOnly()) {
            validateBackendOnlyPom(entries, rootPom);
            return;
        }

        validateModulePomCoordinates(entries, "common", rootArtifactId + "-common", false, version);

        for (int i = 0; i < PLATFORM_MODULES.length; i++) {
            String platform = PLATFORM_MODULES[i];
            if (includesPlatformModules()) {
                validateModulePomCoordinates(entries, platform, rootArtifactId + "-" + platform, true, version);
            } else {
                requireAbsentModule(entries, rootPom, platform);
            }
        }
        // The backend module is checked for coordinates like the rest, but NOT for a
        // dependency on the generated common module. It must not have one: common is
        // compiled against codenameone-core, and a server has no display. Requiring it
        // here would enforce exactly the mistake the module's own comment warns against.
        if (includesBackendModule()) {
            validateModulePomCoordinates(entries, "backend", rootArtifactId + "-backend", false, version);
        } else {
            requireAbsentModule(entries, rootPom, "backend");
        }
        if (template.isFullStack()) {
            validateSharedModule(entries, rootPom, rootArtifactId, version);
        }

        if (mavenLayoutsEnabled()) {
            String commonPom = normalizedPom(entries, "common/pom.xml");
            requirePomFragment("common/pom.xml", commonPom, "<goal>compile-javase-natives</goal>",
                    "hosted platform profiles");
            if (commonPom.indexOf("<id>simulator</id>") != commonPom.lastIndexOf("<id>simulator</id>")) {
                throw new IOException("Refusing to generate project: common/pom.xml declares the simulator "
                        + "profile twice");
            }
            if (!includesPlatformModules() && rootPom.indexOf("<activeByDefault>") >= 0) {
                throw new IOException("Refusing to generate project: pom.xml activates a javase module "
                        + "the project does not have");
            }
        }
    }

    /// A full-stack project's contract module: in the reactor ahead of the app,
    /// which depends on it, and depended on by the server too. Either dependency
    /// missing is a project that compiles its two halves against nothing in common.
    private void validateSharedModule(Map<String, byte[]> entries, String rootPom, String rootArtifactId,
                                      String version) throws IOException {
        validateModulePomCoordinates(entries, "shared", rootArtifactId + "-shared", false, version);
        requirePomFragment("pom.xml", rootPom, "<module>shared</module><module>common</module>",
                "shared module ahead of common");
        String dependency = "<artifactId>" + rootArtifactId + "-shared</artifactId>";
        requirePomFragment("common/pom.xml", normalizedPom(entries, "common/pom.xml"), dependency,
                "dependency on the shared module");
        requirePomFragment("backend/pom.xml", normalizedPom(entries, "backend/pom.xml"), dependency,
                "dependency on the shared module");
        String packagePath = packageName.replace('.', '/');
        String sourcePath = template.SOURCE_PACKAGE.replace('.', '/');
        for (String path : entries.keySet()) {
            if (path.indexOf(sourcePath) >= 0 && !sourcePath.equals(packagePath)) {
                throw new IOException("Refusing to generate project: " + path + " is still in the template's package");
            }
        }
    }

    /// An optional module that was left out: no files of it in the download, and
    /// the root pom adds it only once its pom exists.
    private void requireAbsentModule(Map<String, byte[]> entries, String rootPom, String module) throws IOException {
        for (String path : entries.keySet()) {
            if (path.startsWith(module + "/")) {
                throw new IOException("Refusing to generate project: " + path + " belongs to the " + module
                        + " module this project does not have");
            }
        }
        if (rootPom.indexOf("<module>" + module + "</module>") >= 0) {
            requirePomFragment("pom.xml", rootPom, "<exists>${basedir}/" + module + "/pom.xml</exists>",
                    "guard that adds the " + module + " module only when it exists");
        }
    }

    /// A backend-only project is one module: no parent, the backend runtime, the
    /// annotation processing that generates its entry point, and nothing of an app.
    private void validateBackendOnlyPom(Map<String, byte[]> entries, String rootPom) throws IOException {
        if (rootPom.indexOf("<parent>") >= 0) {
            throw new IOException("Refusing to generate project: a backend-only pom.xml has a parent");
        }
        requirePomFragment("pom.xml", rootPom, "<artifactId>codenameone-backend</artifactId>",
                "dependency on codenameone-backend");
        requirePomFragment("pom.xml", rootPom, "<goal>process-annotations</goal>", "process-annotations goal");
        if (rootPom.indexOf("-common</artifactId>") >= 0 || rootPom.indexOf("<artifactId>codenameone-core</artifactId>") >= 0) {
            throw new IOException("Refusing to generate project: a backend-only pom.xml depends on the app");
        }
        for (String path : entries.keySet()) {
            if (path.startsWith("common/") || (path.endsWith("/pom.xml") && !"pom.xml".equals(path))) {
                throw new IOException("Refusing to generate project: " + path + " in a backend-only project");
            }
        }
    }

    private void validateModulePomCoordinates(
            Map<String, byte[]> entries,
            String module,
            String moduleArtifactId,
            boolean requireCommonDependency,
            String version
    ) throws IOException {
        String path = module + "/pom.xml";
        String pom = normalizedPom(entries, path);
        String expectedCoordinates =
                "</modelVersion><parent>"
                        + "<groupId>" + packageName + "</groupId>"
                        + "<artifactId>" + toLowerCaseInvariant(appName) + "</artifactId>"
                        + "<version>" + version + "</version>"
                        + "</parent>"
                        + "<groupId>" + packageName + "</groupId>"
                        + "<artifactId>" + moduleArtifactId + "</artifactId>"
                        + "<version>" + version + "</version>";
        requirePomFragment(path, pom, expectedCoordinates,
                "module coordinates " + packageName + ":" + moduleArtifactId + ":" + version);

        if (requireCommonDependency) {
            requirePomFragment(
                    path,
                    pom,
                    "<dependency><groupId>${project.groupId}</groupId>"
                            + "<artifactId>${cn1app.name}-common</artifactId>"
                            + "<version>${project.version}</version>",
                    "dependency on the generated common module"
            );
        }
    }

    private String normalizedPom(Map<String, byte[]> entries, String path) throws IOException {
        byte[] data = entries.get(path);
        if (data == null) {
            throw new IOException("Refusing to generate project: missing " + path);
        }
        String content = StringUtil.newString(data);
        StringBuilder out = new StringBuilder(content.length());
        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);
            if (!Character.isWhitespace(c)) {
                out.append(c);
            }
        }
        return out.toString();
    }

    private void requirePomFragment(String path, String pom, String expected, String description) throws IOException {
        if (pom.indexOf(expected) < 0) {
            throw new IOException("Refusing to generate project: " + path
                    + " does not declare the expected " + description);
        }
    }

    static String toLowerCaseInvariant(String value) {
        // The CN1 runtime does not expose String.toLowerCase(Locale), so apply
        // the locale-independent Character mapping one code unit at a time.
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            out.append(Character.toLowerCase(value.charAt(i)));
        }
        return out.toString();
    }

    static String toUpperCaseInvariant(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            out.append(Character.toUpperCase(value.charAt(i)));
        }
        return out.toString();
    }

    /// Writes the collected entries as a STORED (uncompressed) zip. STORED rather
    /// than DEFLATED keeps the byte work minimal (CRC + copy, no compression
    /// engine); the size cost is irrelevant for a one-off scaffold download.
    /// Used on every platform including the JavaScript port, where it is fast now
    /// that the translator no longer wraps synchronous natives in generators and
    /// resolves inherited interface static fields correctly.
    void writeEntriesToZip(OutputStream outputStream, Map<String, byte[]> mergedEntries) throws IOException {
        try (OutputStream target = outputStream) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            try (ZipOutputStream zos = new ZipOutputStream(buffer)) {
                zos.setMethod(ZipOutputStream.STORED);
                for (Map.Entry<String, byte[]> fileEntry : mergedEntries.entrySet()) {
                    byte[] data = fileEntry.getValue();
                    ZipEntry zipEntry = new ZipEntry(fileEntry.getKey());
                    zipEntry.setMethod(ZipOutputStream.STORED);
                    zipEntry.setSize(data.length);
                    zipEntry.setCompressedSize(data.length);
                    CRC32 crc = new CRC32();
                    crc.update(data);
                    zipEntry.setCrc(crc.getValue());
                    zos.putNextEntry(zipEntry);
                    zos.write(data);
                    zos.closeEntry();
                }
            }
            byte[] archive = buffer.toByteArray();
            ProjectZipPermissions.apply(archive);
            target.write(archive);
        }
    }


    private void addAgentSkillEntries(Map<String, byte[]> mergedEntries) throws IOException {
        // Ship the Codename One authoring skill inside every generated project under a
        // vendor-neutral path so any AI agent (Claude Code, Cursor, others) can pick it up.
        // The skill markdown lives in source form under src/main/resources/skill/** and is
        // repackaged into skill.zip at build time (CN1 classloader rejects nested
        // directories under resources). ASCII-only Markdown so no encoding surprises end
        // up in the project tree.
        try (ZipInputStream zis = new ZipInputStream(getResourceAsStream("/skill.zip"))) {
            ZipEntry entry = zis.getNextEntry();
            while (entry != null) {
                if (!entry.isDirectory()) {
                    byte[] sourceData = readToBytesNoClose(zis);
                    String relative = entry.getName();
                    // Defensive normalization: ant may produce backslashes on Windows.
                    relative = StringUtil.replaceAll(relative, "\\", "/");
                    String targetPath = AGENT_SKILL_TARGET_PREFIX + relative;
                    byte[] targetData = applyDataReplacements(targetPath, sourceData);
                    mergedEntries.put(targetPath, targetData);
                }
                zis.closeEntry();
                entry = zis.getNextEntry();
            }
        }
        // Top-level AGENTS.md so agents that follow the (emerging) AGENTS.md convention
        // discover the skill without having to know our directory layout.
        copySingleTextEntryToMap("AGENTS.md",
                readResourceToString(options.isGradle() ? AGENTS_MD_GRADLE_RESOURCE : AGENTS_MD_RESOURCE),
                mergedEntries, ZipEntryType.COMMON);
        copySingleTextEntryToMap(".mcp.json", readResourceToString(MCP_JSON_RESOURCE),
                mergedEntries, ZipEntryType.COMMON);
        // Claude Code stub. Frontmatter so the skill shows up in /skills, body redirects
        // to the canonical vendor-neutral content.
        copySingleTextEntryToMap(CLAUDE_SKILL_STUB_PATH, readResourceToString(CLAUDE_SKILL_STUB_RESOURCE),
                mergedEntries, ZipEntryType.COMMON);
    }

    private void addLocalizationEntries(Map<String, byte[]> mergedEntries) throws IOException {
        if (!isBareTemplate() || !options.includeLocalizationBundles) {
            return;
        }
        // The Codename One Maven plugin's CSS compiler scans src/main/l10n (or src/main/i18n)
        // for *.properties bundles and bakes them into theme.res. If the bundles are placed
        // anywhere else (e.g. src/main/resources) they are NOT baked into the resource file
        // and Resources.getGlobalResources().getL10N("messages", lang) returns null at runtime.
        copySingleTextEntryToMap(
                appDir() + "src/main/l10n/messages.properties",
                readResourceToString("/messages.properties"),
                mergedEntries,
                ZipEntryType.COMMON
        );
        for (ProjectOptions.PreviewLanguage language : ProjectOptions.PreviewLanguage.values()) {
            if (language == ProjectOptions.PreviewLanguage.ENGLISH) {
                continue;
            }
            copySingleTextEntryToMap(
                    appDir() + "src/main/l10n/messages_" + language.bundleSuffix + ".properties",
                    readResourceToString("/messages_" + language.bundleSuffix + ".properties"),
                    mergedEntries,
                    ZipEntryType.COMMON
            );
        }
    }

    private void copyZipEntriesToMap(String zipResource, Map<String, byte[]> mergedEntries, ZipEntryType zipType) throws IOException {
        copyZipEntriesToMap(zipResource, mergedEntries, zipType, null);
    }

    /// Copies a zip's entries, leaving out those under `skipPrefix` when it is not null.
    private void copyZipEntriesToMap(String zipResource, Map<String, byte[]> mergedEntries, ZipEntryType zipType,
                                     String skipPrefix) throws IOException {
        try(ZipInputStream zis = new ZipInputStream(getResourceAsStream(zipResource))) {
            ZipEntry entry = zis.getNextEntry();
            while (entry != null) {
                if (!entry.isDirectory() && (skipPrefix == null || !entry.getName().startsWith(skipPrefix))) {
                    // The win/ module is the native win32 target, shipped for every Java
                    // version. (The retired UWP module that once lived here used to be
                    // stripped for Java 17 -- that strip is gone now that win/ is win32.)
                    copyEntryToMap(entry.getName(), readToBytesNoClose(zis), mergedEntries, zipType);
                }
                zis.closeEntry();
                entry = zis.getNextEntry();
            }
        }
    }

    private void copyEntryToMap(String sourceName, byte[] sourceData, Map<String, byte[]> mergedEntries, ZipEntryType zipType) throws IOException {
        copyEntryToMap(sourceName, sourceData, mergedEntries, zipType, true);
    }

    /// `fromTemplate` is false for a file the generator writes itself, which may already
    /// carry the new main class's name and is never checked for a clash with it.
    private void copyEntryToMap(String sourceName, byte[] sourceData, Map<String, byte[]> mergedEntries, ZipEntryType zipType,
                                boolean fromTemplate) throws IOException {
        String targetName = mapTargetPath(sourceName, zipType);
        if (targetName == null) {
            return;
        }
        byte[] targetData = applyDataReplacements(fromTemplate ? sourceName : null, targetName, sourceData);
        mergedEntries.put(targetName, targetData);
    }

    private void copySingleTextEntryToMap(String targetPath, String content, Map<String, byte[]> mergedEntries, ZipEntryType zipType) throws IOException {
        byte[] sourceData = content.getBytes("UTF-8");
        copyEntryToMap(targetPath, sourceData, mergedEntries, zipType, false);
    }

    /// Where an entry lands in the generated project, or null to leave it out.
    private String mapTargetPath(String sourcePath, ZipEntryType zipType) {
        String targetPath = sourcePath;
        if (zipType == ZipEntryType.COMMON_ARCHIVE && template.isFullStack() && !options.isGradle()
                && sourcePath.startsWith("backend/")) {
            // The template brings its own server. The generic one is dropped whole
            // rather than overwritten, or its files the template has no counterpart
            // for -- an endpoint, its test -- would be left in a server they are not
            // part of.
            return null;
        }
        if (zipType == ZipEntryType.COMMON_ARCHIVE && options.isGradle()) {
            // A Gradle project is one project at the root: what common.zip keeps in the
            // Maven common/ module moves up a level, and everything else in it -- the
            // reactor and platform module poms, mvnw, .mvn, build/run launchers, the
            // Maven backend module -- is Maven's and has no Gradle counterpart.
            if (!sourcePath.startsWith("common/") || sourcePath.endsWith("/pom.xml")
                    || "common/pom.xml".equals(sourcePath)) {
                return null;
            }
            targetPath = sourcePath.substring("common/".length());
        } else if (zipType == ZipEntryType.COMMON_ARCHIVE && mavenLayoutsEnabled()) {
            String mapped = mapMavenLayoutPath(sourcePath);
            if (mapped == null) {
                return null;
            }
            targetPath = mapped;
        } else if (zipType == ZipEntryType.TEMPLATE_CSS) {
            targetPath = appDir() + "src/main/css/" + sourcePath;
        } else if (zipType == ZipEntryType.TEMPLATE_SOURCE) {
            if (sourcePath.startsWith("java/")) {
                targetPath = appDir() + "src/main/java/" + sourcePath.substring("java/".length());
            } else if (sourcePath.startsWith("kotlin/")) {
                targetPath = appDir() + "src/main/kotlin/" + sourcePath.substring("kotlin/".length());
            } else if (sourcePath.startsWith("resources/")) {
                targetPath = appDir() + "src/main/resources/" + sourcePath.substring("resources/".length());
            } else {
                targetPath = appDir() + "src/main/" + sourcePath;
            }
        }
        return applyPathReplacements(targetPath);
    }

    /// The platform modules common.zip carries, each optional from [MAVEN_LAYOUTS_SINCE].
    private static final String[] PLATFORM_MODULES = {"android", "ios", "javase", "javascript", "linux", "win"};

    /// Where a common.zip entry goes in a Maven download with the layout choices, or
    /// null to leave it out: a backend-only project keeps the Maven wrapper alone; an
    /// app drops the platform modules unless every one was asked for, and the backend
    /// module unless it was asked for. The packaged desktop app's native theme moves
    /// from the javase module to common, where the desktop goals read it when there
    /// is no javase module.
    private String mapMavenLayoutPath(String sourcePath) {
        if (isMavenBackendOnly()) {
            return "mvnw".equals(sourcePath) || "mvnw.cmd".equals(sourcePath) || sourcePath.startsWith(".mvn/")
                    ? sourcePath : null;
        }
        if (!includesPlatformModules()) {
            if ("javase/src/desktop/resources/NativeTheme.res".equals(sourcePath)) {
                return "common/src/desktop/resources/NativeTheme.res";
            }
            for (int i = 0; i < PLATFORM_MODULES.length; i++) {
                if (sourcePath.startsWith(PLATFORM_MODULES[i] + "/")) {
                    return null;
                }
            }
        }
        if (!includesBackendModule() && sourcePath.startsWith("backend/")) {
            return null;
        }
        return sourcePath;
    }

    /// The modules the root pom adds through a profile of the same id.
    private static final String[] PROFILE_MODULES = {"javascript", "ios", "win", "linux", "backend", "android", "javase"};

    /// The root pom with every module profile also requiring the module's pom, so a
    /// module that is not there is simply not in the reactor and `common` builds
    /// that platform instead. Maven needs both the property and the file. Without a
    /// javase module the javase profile also loses activeByDefault, which Maven
    /// honours even when the profile's own conditions fail.
    static String guardModuleProfiles(String pom, boolean withoutJavase) {
        int profiles = pom.indexOf("<profiles>");
        if (profiles < 0) {
            return pom;
        }
        for (int i = 0; i < PROFILE_MODULES.length; i++) {
            String module = PROFILE_MODULES[i];
            int id = pom.indexOf("<id>" + module + "</id>", profiles);
            if (id < 0) {
                continue;
            }
            int activationEnd = pom.indexOf("</activation>", id);
            int property = pom.indexOf("</property>", id);
            if (activationEnd < 0 || property < 0 || property > activationEnd) {
                continue;
            }
            String guard = "<exists>${basedir}/" + module + "/pom.xml</exists>";
            if (pom.substring(id, activationEnd).indexOf(guard) >= 0) {
                continue;
            }
            int lineStart = pom.lastIndexOf('\n', property) + 1;
            String indent = pom.substring(lineStart, property);
            // common.zip's root pom indents by two.
            String step = "  ";
            int at = property + "</property>".length();
            pom = pom.substring(0, at)
                    + "\n" + indent + "<file>\n" + indent + step + guard + "\n" + indent + "</file>"
                    + pom.substring(at);
        }
        if (withoutJavase) {
            String tag = "<activeByDefault>true</activeByDefault>";
            int pos = pom.indexOf(tag);
            if (pos >= 0) {
                int lineStart = pom.lastIndexOf('\n', pos);
                pom = pom.substring(0, lineStart < 0 ? pos : lineStart) + pom.substring(pos + tag.length());
            }
        }
        return pom;
    }

    /// common/pom.xml with the profiles that let common build any platform the
    /// project has no module for (common-hosted-platform-profiles.xml, the file the
    /// archetype injects too). They replace the template's own `simulator` profile,
    /// which the shared file carries in full.
    private static String injectHostedPlatformProfiles(String pom) throws IOException {
        String fragment = readResourceToString(HOSTED_PROFILES_RESOURCE);
        int id = pom.indexOf("<id>simulator</id>");
        int start = id < 0 ? -1 : pom.lastIndexOf("<profile>", id);
        int end = id < 0 ? -1 : pom.indexOf("</profile>", id);
        if (start < 0 || end < 0) {
            throw new IOException("Refusing to generate project: common/pom.xml has no simulator profile "
                    + "to replace with the hosted platform profiles");
        }
        int lineStart = pom.lastIndexOf('\n', start) + 1;
        int lineEnd = pom.indexOf('\n', end);
        lineEnd = lineEnd < 0 ? pom.length() : lineEnd + 1;
        return pom.substring(0, lineStart) + fragment + pom.substring(lineEnd);
    }

    /// The directory the application's own files live in: the `common/` module of
    /// a Maven project, the root of a Gradle one.
    private String appDir() {
        return options.isGradle() ? "" : "common/";
    }

    private String applyPathReplacements(String path) {
        String packagePath = packageName.replace('.', '/');
        String sourcePackagePath = template.SOURCE_PACKAGE.replace('.', '/');

        String replaced = path;
        replaced = StringUtil.replaceAll(replaced, "com/example/myapp", packagePath);
        replaced = StringUtil.replaceAll(replaced, sourcePackagePath, packagePath);
        replaced = StringUtil.replaceAll(replaced, "MyAppName", appName);
        replaced = StringUtil.replaceAll(replaced, template.SOURCE_MAIN_CLASS, appName);
        replaced = StringUtil.replaceAll(replaced, "myappname", toLowerCaseInvariant(appName));
        return replaced;
    }

    /// The skill's files and the two pointers to it: [#addAgentSkillEntries(Map)].
    static boolean isAgentSkillPath(String targetPath) {
        return targetPath.startsWith(AGENT_SKILL_TARGET_PREFIX) || CLAUDE_SKILL_STUB_PATH.equals(targetPath)
                || "AGENTS.md".equals(targetPath);
    }

    /// Refuses a main class named after something the template's code already names: `Form`
    /// beside `import com.codename1.ui.*`, `Prefs` beside the template's own `Prefs`. Renamed,
    /// the main class would clash with it, and the project would fail its first build. Only a
    /// file that sees the main class can clash: one in its package, one that imports its
    /// package on demand, one that names it. Of these, one that does not name it is spared
    /// when it brings the name in with an import of its own, which shadows the package's
    /// class. `content` is the template's, read before the rename, so the check holds for
    /// every template with no list of names to keep. It is the main class's own name it
    /// checks: a class whose name only contains it (Ledge's `LedgeView`) is renamed with it,
    /// and is not checked.
    ///
    /// A clash in the main class's own file is reported last: the file of the template's that
    /// declares the name, when there is one, is what to read ("Wayline already has a Prefs").
    private void refuseClashingMainClass(String sourceName, String targetPath, String content) throws IOException {
        if ("MyAppName".equals(appName) || template.SOURCE_MAIN_CLASS.equals(appName)
                || content.indexOf(appName) < 0) {
            return;
        }
        // The cheap tests first: this runs over every source of a template, in a browser.
        boolean seesPackage = inMainClassPackage(targetPath)
                || content.indexOf("import com.example.myapp.*") >= 0
                || content.indexOf("import " + template.SOURCE_PACKAGE + ".*") >= 0;
        boolean kotlin = targetPath.endsWith(".kt");
        boolean namesMainClass = ProjectNames.usesName(content, "MyAppName", kotlin)
                || ProjectNames.usesName(content, template.SOURCE_MAIN_CLASS, kotlin);
        if ((!seesPackage && !namesMainClass) || !ProjectNames.usesName(content, appName, kotlin)
                || (!namesMainClass && ProjectNames.importsName(content, appName, kotlin))) {
            return;
        }
        String file = sourceName.substring(sourceName.lastIndexOf('/') + 1);
        int dot = file.lastIndexOf('.');
        String type = dot < 0 ? file : file.substring(0, dot);
        if ("MyAppName".equals(type) || template.SOURCE_MAIN_CLASS.equals(type)) {
            if (mainClassClash == null) {
                mainClassClash = "Main class cannot be " + appName + ": the template's main class already uses "
                        + appName + " for something else. Choose another name.";
            }
            return;
        }
        throw new IOException("Main class cannot be " + appName + ": the template already uses " + appName
                + ", in " + targetPath + ". Choose another name.");
    }

    /// Whether `targetPath` is a source of the main class's own package, on the application's
    /// class path: its module, main or test, or the `shared` module that module depends on. The
    /// server is compiled apart from the application, so its classes in the same package
    /// never meet the main class.
    private boolean inMainClassPackage(String targetPath) {
        String dir = targetPath.substring(0, targetPath.lastIndexOf('/') + 1);
        String packagePath = packageName.replace('.', '/') + "/";
        String[] roots = {appDir() + "src/main/java/", appDir() + "src/test/java/", appDir() + "src/main/kotlin/",
                appDir() + "src/test/kotlin/", "shared/src/main/java/"};
        for (String root : roots) {
            if (dir.equals(root + packagePath)) {
                return true;
            }
        }
        return false;
    }

    private byte[] applyDataReplacements(String targetPath, byte[] sourceData) throws IOException {
        return applyDataReplacements(null, targetPath, sourceData);
    }

    /// `sourceName` is the entry's name in the template, or null for a file the generator
    /// writes itself: only the template's sources are checked for a clash with the main class.
    private byte[] applyDataReplacements(String sourceName, String targetPath, byte[] sourceData) throws IOException {
        if (!isTextFile(targetPath)) {
            return sourceData;
        }

        String content = StringUtil.newString(sourceData);
        if (sourceName != null && (targetPath.endsWith(".java") || targetPath.endsWith(".kt"))) {
            refuseClashingMainClass(sourceName, targetPath, content);
        }
        if (template.SETTINGS != null && (appDir() + "codenameone_settings.properties").equals(targetPath)) {
            // Ahead of the replacements below, which the template's hints get too.
            content = (content.endsWith("\n") ? content : content + "\n") + readResourceToString(template.SETTINGS);
        }
        // The agent skill names the demo applications (Wayline, Savor, ...) on purpose,
        // so an agent can go and read them; renaming the template's own name inside it
        // would turn "read Wayline's map code" into a pointer at a demo that does not
        // exist. It still gets the generic placeholders below.
        boolean agentSkillFile = isAgentSkillPath(targetPath);
        content = StringUtil.replaceAll(content, "com.example.myapp", packageName);
        if (!agentSkillFile) {
            content = StringUtil.replaceAll(content, template.SOURCE_PACKAGE, packageName);
        }
        content = StringUtil.replaceAll(content, "MyAppName", appName);
        if (!agentSkillFile) {
            content = StringUtil.replaceAll(content, template.SOURCE_MAIN_CLASS, appName);
        }
        content = StringUtil.replaceAll(content, "myappname", toLowerCaseInvariant(appName));
        // The name in capitals is how an environment variable spells a setting
        // that starts with it: myappname.payments.key is read from
        // MYAPPNAME_PAYMENTS_KEY.
        content = StringUtil.replaceAll(content, "MYAPPNAME", toUpperCaseInvariant(appName));
        if ((appDir() + "codenameone_settings.properties").equals(targetPath)) {
            content = replaceProperty(content, "codename1.kotlin", String.valueOf(template.IS_KOTLIN));
            content = applyJavaVersionSettings(content);
        }
        if (options.includeLocalizationBundles && isBareTemplate()) {
            content = injectLocalizationBootstrap(targetPath, content);
        }
        if (isBareTemplate() && (appDir() + "src/main/css/theme.css").equals(targetPath)) {
            content = ensureDefaultLargeTextScale(content);
            content += buildThemeCss();
        }
        if ("common/pom.xml".equals(targetPath)) {
            content = applyJavaVersionToPom(content);
        }
        if ("pom.xml".equals(targetPath) && !isBareTemplate()
                && options.javaVersion == ProjectOptions.JavaVersion.JAVA_17) {
            // The server and the shared module inherit the root's level, and a
            // full-stack template's server may be written in Java 17 (records).
            content = StringUtil.replaceAll(content, "<maven.compiler.source>1.8<", "<maven.compiler.source>17<");
            content = StringUtil.replaceAll(content, "<maven.compiler.target>1.8<", "<maven.compiler.target>17<");
        }
        if (".idea/misc.xml".equals(targetPath)) {
            content = normalizeIntellijMiscXml(content);
        }
        if (!includesPlatformModules()
                && (".idea/compiler.xml".equals(targetPath) || ".idea/encodings.xml".equals(targetPath))) {
            // The IntelliJ files name the javase module, which this download does not have.
            content = removeLinesContaining(content, "-javase\"");
            content = removeLinesContaining(content, "$PROJECT_DIR$/javase/");
        }
        if (".idea/workspace.xml".equals(targetPath)) {
            content = applySimulatorJvmExportToIdeaWorkspace(content);
        }
        if ("pom.xml".equals(targetPath)) {
            content = replaceTagValue(content, "cn1.plugin.version", pluginVersion);
            content = replaceTagValue(content, "cn1.version", pluginVersion);
            if (template.isFullStack() && !options.isGradle() && !isMavenBackendOnly()) {
                content = addSharedModule(content);
            }
            if (mavenLayoutsEnabled() && !isMavenBackendOnly()) {
                content = guardModuleProfiles(content, !includesPlatformModules());
            }
        }
        if ("common/pom.xml".equals(targetPath) && mavenLayoutsEnabled()) {
            content = injectHostedPlatformProfiles(content);
        }
        if ("android/pom.xml".equals(targetPath) || "ios/pom.xml".equals(targetPath) || "javascript/pom.xml".equals(targetPath)) {
            content = hardenPlatformModulePomAgainstDoubleJarAttach(content);
        }
        if ("javase/pom.xml".equals(targetPath)) {
            content = normalizeJavasePom(content);
        }
        return content.getBytes("UTF-8");
    }



    private String applyJavaVersionSettings(String content) {
        if (options.javaVersion == ProjectOptions.JavaVersion.JAVA_17) {
            content = replaceProperty(content, "codename1.arg.java.version", "17");
        }
        return content;
    }

    private String applyJavaVersionToPom(String content) {
        if (options.javaVersion != ProjectOptions.JavaVersion.JAVA_17) {
            return content;
        }
        content = StringUtil.replaceAll(content, "<source>1.8</source>", "<source>17</source>");
        content = StringUtil.replaceAll(content, "<target>1.8</target>", "<target>17</target>");
        return content;
    }

    private String normalizeIntellijMiscXml(String content) {
        String languageLevel = options.javaVersion == ProjectOptions.JavaVersion.JAVA_17 ? "JDK_17" : "JDK_1_8";
        content = removeXmlAttribute(content, "project-jdk-name");
        content = removeXmlAttribute(content, "project-jdk-type");
        content = setXmlAttribute(content, "languageLevel", languageLevel);
        return content;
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

    private static String applySimulatorJvmExportToIdeaWorkspace(String content) {
        String configHeader = "<configuration name=\"Run in Simulator\"";
        int start = content.indexOf(configHeader);
        if (start < 0) {
            return content;
        }
        int end = content.indexOf("</configuration>", start);
        if (end < 0) {
            return content;
        }
        String segment = content.substring(start, end);
        String exportArg = "--add-exports=java.desktop/com.apple.eawt=ALL-UNNAMED";
        if (segment.indexOf(exportArg) >= 0) {
            return content;
        }
        segment = StringUtil.replaceAll(segment, "<option name=\"vmOptions\" value=\"\" />",
                "<option name=\"vmOptions\" value=\"" + exportArg + "\" />");
        return content.substring(0, start) + segment + content.substring(end);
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

    private String injectLocalizationBootstrap(String targetPath, String content) {
        String javaMainPath = appDir() + "src/main/java/" + packageName.replace('.', '/') + "/" + appName + ".java";
        String kotlinMainPath = appDir() + "src/main/kotlin/" + packageName.replace('.', '/') + "/" + appName + ".kt";
        if (javaMainPath.equals(targetPath)) {
            return injectJavaLocalizationBootstrap(content);
        }
        if (kotlinMainPath.equals(targetPath)) {
            return injectKotlinLocalizationBootstrap(content);
        }
        return content;
    }

    /// The localization bootstrap is the generator's own code, added to the main class after
    /// [#refuseClashingMainClass(String, String, String)] read the template's, and it names
    /// types the template may not: a main class called `Hashtable` would sit beside
    /// `import java.util.Hashtable`, which javac refuses, and one called `Object` or `Any`
    /// would stand in for the type `init` takes. So it is held to the same check. Its types
    /// all start with a capital and its locals and methods (`bundle`, `init`) never do, and a
    /// class beside a local of the same name compiles, so only a capitalised name is refused.
    private void refuseBootstrapClash(String bootstrap, boolean kotlin) {
        char first = appName.length() == 0 ? 0 : appName.charAt(0);
        if (mainClassClash == null && first >= 'A' && first <= 'Z'
                && ProjectNames.usesName(bootstrap, appName, kotlin)) {
            mainClassClash = "Main class cannot be " + appName + " with localization bundles: the code that loads "
                    + "them uses " + appName + " for something else. Choose another name.";
        }
    }

    private String injectJavaLocalizationBootstrap(String content) {
        if (content.indexOf("setBundle(") >= 0) {
            return content;
        }
        String imports = "import com.codename1.l10n.L10NManager;\nimport com.codename1.ui.plaf.UIManager;\nimport java.util.Hashtable;\n";
        content = StringUtil.replaceAll(content, "import static com.codename1.ui.CN.*;\n", "import static com.codename1.ui.CN.*;\n" + imports);
        String method = "\n    @Override\n"
                + "    public void init(Object context) {\n"
                + "        super.init(context);\n"
                + "        String language = L10NManager.getInstance().getLanguage();\n"
                + "        Resources global = Resources.getGlobalResources();\n"
                + "        Hashtable<String, String> bundle = global == null ? null : global.getL10N(\"messages\", language);\n"
                + "        if (bundle == null && global != null) {\n"
                + "            bundle = global.getL10N(\"messages\", \"\");\n"
                + "        }\n"
                + "        if (bundle != null) {\n"
                + "            UIManager.getInstance().setBundle(bundle);\n"
                + "        }\n"
                + "    }\n\n";
        refuseBootstrapClash(imports + method, false);
        int firstBrace = content.indexOf('{');
        if (firstBrace > -1) {
            return content.substring(0, firstBrace + 1) + method + content.substring(firstBrace + 1);
        }
        return content;
    }

    private String injectKotlinLocalizationBootstrap(String content) {
        if (content.indexOf("setBundle(") >= 0) {
            return content;
        }
        String imports = "import com.codename1.l10n.L10NManager\nimport com.codename1.ui.plaf.UIManager\n"
                + "import com.codename1.ui.util.Resources\nimport java.util.Hashtable\n";
        content = StringUtil.replaceAll(content, "import com.codename1.system.Lifecycle\n", "import com.codename1.system.Lifecycle\n" + imports);
        String method = "\n    override fun init(context: Any?) {\n"
                + "        super.init(context)\n"
                + "        val language = L10NManager.getInstance().language\n"
                + "        val global = Resources.getGlobalResources()\n"
                + "        var bundle: Hashtable<String, String>? = global?.getL10N(\"messages\", language)\n"
                + "        if (bundle == null) {\n"
                + "            bundle = global?.getL10N(\"messages\", \"\")\n"
                + "        }\n"
                + "        if (bundle != null) {\n"
                + "            UIManager.getInstance().setBundle(bundle)\n"
                + "        }\n"
                + "    }\n\n";
        refuseBootstrapClash(imports + method, true);
        int firstBrace = content.indexOf('{');
        if (firstBrace > -1) {
            return content.substring(0, firstBrace + 1) + method + content.substring(firstBrace + 1);
        }
        return content;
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

    /// The root pom with the `shared` module in it, ahead of `common`: Maven would
    /// order the two by their dependency anyway, and a reader should not have to
    /// know that to see which is built first.
    private static String addSharedModule(String pom) throws IOException {
        String common = "<module>common</module>";
        int at = pom.indexOf(common);
        if (at < 0) {
            throw new IOException("Refusing to generate project: pom.xml has no common module to put the "
                    + "shared module ahead of");
        }
        int lineStart = pom.lastIndexOf('\n', at) + 1;
        String indent = pom.substring(lineStart, at).trim().length() == 0 ? pom.substring(lineStart, at) : "";
        return pom.substring(0, at)
                + "<!-- What the app and its server have in common: the REST contract and the\n"
                + indent + "     objects it transfers. Built first, because both depend on it. -->\n"
                + indent + "<module>shared</module>\n" + indent
                + pom.substring(at);
    }

    /// A full-stack template's stylesheet in the colours and shape that were asked
    /// for. Its rules name no colour of their own: each takes a variable from the
    /// block the file opens with, so the scheme is changed by rewriting those
    /// declarations, and every screen follows. Nothing is appended, which is what
    /// keeps the stylesheet's own dark-mode block working: an override written
    /// after it would win in both modes.
    static String applyThemeVariables(String css, ProjectOptions options) throws IOException {
        ProjectOptions effective = options == null ? ProjectOptions.defaults() : options;
        if (effective.brandColor >= 0) {
            int brand = effective.brandColor & 0xffffff;
            // Dark mode shows the brand on a near-black surface, where the colour as
            // chosen is usually too deep to read: it is lightened there.
            int brandDark = lightenColor(brand, 0.35f);
            css = setCssVariable(css, "--brand", toCssColor(brand));
            css = setCssVariable(css, "--brand-pressed", toCssColor(darkenColor(brand, 0.22f)));
            css = setCssVariable(css, "--brand-contrast", toCssColor(contrastColor(brand)));
            css = setCssVariable(css, "--brand-dark", toCssColor(brandDark));
            css = setCssVariable(css, "--brand-pressed-dark", toCssColor(lightenColor(brand, 0.15f)));
            css = setCssVariable(css, "--brand-contrast-dark", toCssColor(contrastColor(brandDark)));
            // The pale ground of a selected card or a badge: the brand nearly
            // washed out to white, and in dark mode barely lifted off the
            // near-black surface. The stock values are these same mixes of the
            // stock brand, so every scheme keeps the template's proportions.
            // Bastion's theme has no tint (its selected states are the brand
            // itself), so these two are set only where the template declares them.
            css = setDeclaredCssVariable(css, "--brand-tint", toCssColor(lightenColor(brand, 0.92f)));
            css = setDeclaredCssVariable(css, "--brand-tint-dark", toCssColor(mixColor(DARK_SURFACE, brand, 0.16f)));
        }
        if (!effective.roundedButtons) {
            css = setCssVariable(css, "--radius", "0.6mm");
            css = setDeclaredCssVariable(css, "--radius-small", "0.4mm");
        }
        return css;
    }

    /// `css` with the declaration of the variable `name` given `value`. A variable
    /// the stylesheet does not declare is an error and not a no-op: it means the
    /// template was restyled without this method, and the choice made in the UI
    /// would otherwise be dropped without a word.
    private static String setCssVariable(String css, String name, String value) throws IOException {
        int at = css.indexOf(name + ":");
        int end = at < 0 ? -1 : css.indexOf(';', at);
        if (end < 0) {
            throw new IOException("Refusing to generate project: theme.css does not declare " + name);
        }
        return css.substring(0, at) + name + ": " + value + css.substring(end);
    }

    /// `css` with `name` given `value` when the stylesheet declares it, and
    /// unchanged when it does not: for the variables only some templates have.
    /// Everything a scheme always needs goes through [#setCssVariable] instead.
    private static String setDeclaredCssVariable(String css, String name, String value) throws IOException {
        return css.indexOf(name + ":") < 0 ? css : setCssVariable(css, name, value);
    }

    /// Near-black or white, whichever reads on `color`.
    private static int contrastColor(int color) {
        int r = (color >> 16) & 0xff;
        int g = (color >> 8) & 0xff;
        int b = color & 0xff;
        // Perceived brightness; the weights are the usual ones for sRGB.
        return (r * 299 + g * 587 + b * 114) / 1000 > 140 ? 0x0b1020 : 0xffffff;
    }

    /// `from` moved `ratio` of the way towards `to`.
    private static int mixColor(int from, int to, float ratio) {
        int r = (from >> 16) & 0xff;
        int g = (from >> 8) & 0xff;
        int b = from & 0xff;
        r += (int) ((((to >> 16) & 0xff) - r) * ratio);
        g += (int) ((((to >> 8) & 0xff) - g) * ratio);
        b += (int) (((to & 0xff) - b) * ratio);
        return (r << 16) | (g << 8) | b;
    }

    /// The full-stack template's dark-mode surface, `--surface-dark`.
    private static final int DARK_SURFACE = 0x12161c;

    private static int lightenColor(int color, float ratio) {
        int r = (color >> 16) & 0xff;
        int g = (color >> 8) & 0xff;
        int b = color & 0xff;
        r = Math.min(255, (int)(r + (255 - r) * ratio));
        g = Math.min(255, (int)(g + (255 - g) * ratio));
        b = Math.min(255, (int)(b + (255 - b) * ratio));
        return (r << 16) | (g << 8) | b;
    }

    /// The template's stylesheet in the scheme that was chosen. Done to the finished
    /// project and not as the file is copied: common.zip has a theme.css of its own
    /// at the same path, which the template's replaces and which declares none of
    /// the variables.
    private void applyColorScheme(Map<String, byte[]> entries) throws IOException {
        String path = appDir() + "src/main/css/theme.css";
        if (!template.isFullStack() || !template.hasColorScheme() || !entries.containsKey(path)) {
            return;
        }
        entries.put(path, applyThemeVariables(StringUtil.newString(entries.get(path)), options).getBytes("UTF-8"));
    }

    /// The icon chosen in the UI in place of the stock one, wherever the project
    /// keeps its icon.
    private void addCustomIcon(Map<String, byte[]> entries) {
        String path = appDir() + "icon.png";
        if (options.iconPng != null && options.iconPng.length > 0 && entries.containsKey(path)) {
            entries.put(path, options.iconPng);
        }
    }

    private boolean isBareTemplate() {
        return template == Template.BAREBONES || template == Template.KOTLIN;
    }

    private static String ensureDefaultLargeTextScale(String css) {
        if (css.indexOf("useLargerTextScaleBool") >= 0) {
            return css;
        }
        int constantsStart = css.indexOf("#Constants");
        if (constantsStart < 0) {
            return css + "\n\n#Constants {\n    useLargerTextScaleBool: true;\n}\n";
        }
        int blockStart = css.indexOf('{', constantsStart);
        if (blockStart < 0) {
            return css;
        }
        int blockEnd = css.indexOf('}', blockStart);
        if (blockEnd < 0) {
            return css;
        }
        return css.substring(0, blockEnd)
                + "    useLargerTextScaleBool: true;\n"
                + css.substring(blockEnd);
    }

    private String buildReadmeMarkdown() {
        Template template = this.template.base();
        StringBuilder out = new StringBuilder();
        out.append("# Codename One Project\n\n");
        if (includesPlatformModules()) {
            out.append("This is a multi-module Maven project for a Codename One app.\n");
        } else {
            out.append("This is a Maven project for a Codename One app. The app lives in `common/`, and every ")
                    .append("platform is built from it: there is no per-platform module until you add one.\n");
        }
        out.append(this.template.isPythonEdition()
                        ? "The app is written in Python (`common/src/main/python`) and transpiled to Java at build time; "
                        + "`python-backend/` is the same server written in Python. "
                        + "You can build for Android, iOS, desktop, and web.\n\n"
                        : "You can write the app in Java and/or Kotlin, and build for Android, iOS, desktop, and web.\n\n")
                .append("## Getting Started\n\n");

        out.append("Use JDK ").append(options.javaVersion == ProjectOptions.JavaVersion.JAVA_17 ? "17" : "8")
                .append(" or newer for this project's selected Java level. Configure your IDE's project SDK ")
                .append("and Maven runner, and set JAVA_HOME for terminal builds. An IDE's bundled runtime ")
                .append("does not necessarily configure either.\n\n")
                .append("Extract the entire ZIP, then open the root pom.xml as a Maven project. ")
                .append("Use a terminal so errors remain visible.\n\n");
        if (this.template.isFullStack()) {
            // The app talks to its own server, so the first run starts that server
            // and then the app; a cloud build of the client alone would show a
            // login screen with nothing behind it. Same commands as nextSteps().
            out.append("Start the server, then the app from a second terminal in the same folder; ")
                    .append("the server keeps running.\n\n")
                    .append("Windows PowerShell or Command Prompt:\n\n```\n.\\mvnw.cmd -v\n.\\run-server.bat\n.\\run.bat\n```\n\n")
                    .append("macOS/Linux:\n\n```\n./mvnw -v\n./run-server.sh\n./run.sh\n```\n\n")
                    .append("Check that Maven reports the required JDK. None of this needs an account. ");
        } else {
            out.append("Windows PowerShell or Command Prompt:\n\n```\n.\\mvnw.cmd -v\n.\\build.bat javascript_cloud\n```\n\n")
                    .append("macOS/Linux:\n\n```\n./mvnw -v\n./build.sh javascript_cloud\n```\n\n")
                    .append("Check that Maven reports the required JDK. ")
                    .append("The first cloud build opens your browser and asks you to sign in or create a free ")
                    .append("Codename One account; local builds need no account. ");
        }
        out.append("The first build downloads dependencies and can take several minutes. ")
                .append("If a download fails, check your connection or Maven proxy settings and retry.\n\n");
        if (this.template.isFullStack()) {
            out.append("To build the app for one platform, give build a target: javascript builds locally, ")
                    .append("and javascript_cloud submits a hosted build, which asks you to sign in to a free ")
                    .append("Codename One account. With no target, build makes a local JAR.\n\n");
        } else {
            out.append("The javascript command builds locally; javascript_cloud submits a hosted build. ")
                    .append("With no target, build makes a local JAR and run starts the local simulator. ")
                    .append("These local operations do not create a cloud build.\n\n");
        }

        appendIdeSection(out);
        appendBuildProgressReportingSection(out);

        if (!includesPlatformModules()) {
            out.append("## Native Code\n\n")
                    .append("Native interface implementations go in a directory per platform beside `common/`, ")
                    .append("for example `android/src/main/java` or `ios/src/main/objectivec`. ")
                    .append("`mvn cn1:generate-native-interfaces` creates them, and the build picks them up from there.\n\n");
        }
        if (mavenLayoutsEnabled() && includesBackendModule()) {
            out.append("## Backend\n\n")
                    .append("`backend/` is the app's server. Start it with `./run-server.sh` (`.\\run-server.bat` on ")
                    .append("Windows), or \"Run Server\" in your IDE, which runs ")
                    .append("`./mvnw ").append(SERVER_MAVEN_ARGS).append("`. ")
                    .append("Package it as a native binary with ")
                    .append("`./mvnw -pl backend -am -Dcodename1.platform=backend package cn1:backend-package`.\n\n");
        }
        if (template == Template.DASH) {
            out.append("## The game and its server\n\n")
                    .append("This project is a working endless runner: a 2D-to-3D camera swing, a track editor, ")
                    .append("leaderboards the server re-simulates, live races with voice, crews and an admin console, ")
                    .append("and the server they talk to.\n\n")
                    .append("- `shared/` is the game and the contract: a deterministic simulation, which the app ")
                    .append("runs, the server re-simulates to verify scores and the replay viewer re-runs. Beside it, the REST interfaces and the objects they carry.\n")
                    .append("- `backend/` is the server.\n")
                    .append("- `common/` is the app.\n\n")
                    .append("Start the server, then, in a second terminal, the app:\n\n```\n")
                    .append("./run-server.sh\n")
                    .append("./run.sh\n```\n\n")
                    .append("On Windows: `.\\run-server.bat`, then `.\\run.bat`. Your IDE's run menu has both: ")
                    .append("\"Run Server\" and the simulator.\n\n")
                    .append("`./mvnw -pl backend -am -Dcodename1.platform=backend test` runs the server's tests.\n\n");
        } else if (template == Template.SPLAT) {
            out.append("## The game and its server\n\n")
                    .append("This project is a working team paintball shooter: first-person 3D matches against bots ")
                    .append("or other players, a server that referees every match while the phone predicts, parties ")
                    .append("with voice, crews, replays and an admin console, and the server they talk to.\n\n")
                    .append("- `shared/` is the game and the contract: a deterministic simulation, which the app ")
                    .append("predicts with, the server runs as the authority and the replay viewer re-runs. Beside it, the REST interfaces and the objects they carry.\n")
                    .append("- `backend/` is the server.\n")
                    .append("- `common/` is the app.\n\n")
                    .append("Start the server, then, in a second terminal, the app:\n\n```\n")
                    .append("./run-server.sh\n")
                    .append("./run.sh\n```\n\n")
                    .append("On Windows: `.\\run-server.bat`, then `.\\run.bat`. Your IDE's run menu has both: ")
                    .append("\"Run Server\" and the simulator.\n\n")
                    .append("`./mvnw -pl backend -am -Dcodename1.platform=backend test` runs the server's tests.\n\n");
        } else if (template == Template.PAPERCUT) {
            out.append("## The game and its server\n\n")
                    .append("This project is a working twin-stick arena shooter in cut paper and ink: three modes, ")
                    .append("a daily seed, leaderboards, a shop, achievements and an admin console, and the server ")
                    .append("they talk to.\n\n")
                    .append("- `shared/` is the contract: the REST interfaces, the objects they carry and the ")
                    .append("bounds the server holds a score to.\n")
                    .append("- `backend/` is the server.\n")
                    .append("- `common/` is the app, and the game: the arena runs there.\n\n")
                    .append("Start the server, then, in a second terminal, the app:\n\n```\n")
                    .append("./run-server.sh\n")
                    .append("./run.sh\n```\n\n")
                    .append("On Windows: `.\\run-server.bat`, then `.\\run.bat`. Your IDE's run menu has both: ")
                    .append("\"Run Server\" and the simulator.\n\n")
                    .append("`./mvnw -pl backend -am -Dcodename1.platform=backend test` runs the server's tests.\n\n");
        } else if (template == Template.LEDGE) {
            out.append("## The game and its server\n\n")
                    .append("This project is a working platformer: hand-made and AI-generated levels, a level editor, ")
                    .append("leaderboards whose runs the server replays to verify, ghosts, daily seeds, a shop, ")
                    .append("achievements and an admin console, and the server they talk to.\n\n")
                    .append("- `shared/` is the contract and the levels: the REST interfaces, the objects they carry, ")
                    .append("and the level format the app plays and the server replays.\n")
                    .append("- `backend/` is the server.\n")
                    .append("- `common/` is the app, and the game.\n\n")
                    .append("Start the server, then, in a second terminal, the app:\n\n```\n")
                    .append("./run-server.sh\n")
                    .append("./run.sh\n```\n\n")
                    .append("On Windows: `.\\run-server.bat`, then `.\\run.bat`. Your IDE's run menu has both: ")
                    .append("\"Run Server\" and the simulator.\n\n")
                    .append("`./mvnw -pl backend -am -Dcodename1.platform=backend test` runs the server's tests.\n\n");
        } else if (template == Template.TELLS) {
            appendTellsSection(out, toLowerCaseInvariant(appName));
        } else if (template == Template.SKIRMISH) {
            out.append("## The game and its server\n\n")
                    .append("This project is a working real-time card battler: a 3D arena, matchmaking, replays, ")
                    .append("progression and an admin console, and the server they talk to.\n\n")
                    .append("- `shared/` is the game and the contract: a deterministic simulation, which the app ")
                    .append("renders, the server enforces and the replay viewer re-runs. Beside it, the REST interfaces and the objects they carry.\n")
                    .append("- `backend/` is the server.\n")
                    .append("- `common/` is the app.\n\n")
                    .append("Start the server, then, in a second terminal, the app:\n\n```\n")
                    .append("./run-server.sh\n")
                    .append("./run.sh\n```\n\n")
                    .append("On Windows: `.\\run-server.bat`, then `.\\run.bat`. Your IDE's run menu has both: ")
                    .append("\"Run Server\" and the simulator.\n\n")
                    .append("`./mvnw -pl backend -am -Dcodename1.platform=backend test` runs the server's tests.\n\n");
        } else if (template == Template.BASTION) {
            appendBankSection(out, toLowerCaseInvariant(appName));
        } else if (template == Template.FIELDLINE) {
            appendFieldSection(out, toLowerCaseInvariant(appName));
        } else if (template == Template.LINGO) {
            appendLingoSection(out, toLowerCaseInvariant(appName));
        } else if (template == Template.PLAZA) {
            appendPlazaSection(out, toLowerCaseInvariant(appName));
        } else if (template.isFullStack()) {
            boolean food = template == Template.SAVOR;
            boolean shop = template == Template.BAZAAR;
            boolean chat = template == Template.PARLEY;
            boolean video = template == Template.REEL;
            boolean studio = template == Template.PULSE;
            boolean booking = template == Template.SLATE;
            String lower = toLowerCaseInvariant(appName);
            out.append("## The app and its server\n\n")
                    .append(shop
                            ? "This project is a working commerce platform: a shopper, a merchant back office "
                            + "with a point of sale, and an admin console in one "
                            : booking
                            ? "This project is a working appointment booking app: a client, a provider and an "
                            + "owner mode in one "
                            : studio
                            ? "This project is a working fitness studio app: a member, a trainer, the front desk "
                            + "and an owner mode in one "
                            : video
                            ? "This project is a working video streaming service: a viewer, a creator studio, "
                            + "moderation and an admin console in one "
                            : chat
                            ? "This project is a working messaging app: chats, groups, media, calls and an admin "
                            + "console in one "
                            : food
                            ? "This project is a working food-delivery app: a customer, a restaurant, a courier "
                            + "and an admin mode in one "
                            : "This project is a working ride-hailing app: a rider, a driver and an admin mode in one ")
                    .append("app, chosen by the role of whoever signs in, and the server they talk to.\n\n")
                    .append("- `shared/` is the contract: the REST interfaces and the objects they carry. The app's ")
                    .append("client and the server's dispatcher are both generated from it, so the two cannot drift.\n")
                    .append(shop
                            ? "- `backend/` is the server: accounts and roles, stores and their staff, the catalog, "
                            + "inventory across locations, carts and checkout, orders and fulfilment, returns, "
                            + "discounts and gift cards, the point of sale, analytics, email and the database "
                            + "migrations.\n"
                            : booking
                            ? "- `backend/` is the server: accounts and roles, the business and its services, the "
                            + "slot engine, holds and bookings, deposits, the waitlist, calendar sync, the live "
                            + "channel and the database migrations.\n"
                            : studio
                            ? "- `backend/` is the server: accounts and households, the timetable and bookings, "
                            + "door passes and check-in, memberships and billing, nudges, the live channel and "
                            + "the database migrations.\n"
                            : video
                            ? "- `backend/` is the server: accounts and profiles, the catalog, playback and "
                            + "licences, subscriptions and payments, uploads, moderation, the live channel and "
                            + "the database migrations.\n"
                            : chat
                            ? "- `backend/` is the server: accounts and devices, contacts, conversations and "
                            + "messages, media, calls, the live channel and the database migrations.\n"
                            : food
                            ? "- `backend/` is the server: accounts and roles, phone verification, restaurants and "
                            + "their menus, orders, courier applications, deliveries, payments, the live channel "
                            + "and the database migrations.\n"
                            : "- `backend/` is the server: accounts and roles, phone verification, driver applications, "
                            + "rides, matching, payments, the live channel and the database migrations.\n")
                    .append("- `common/` is the app. `src/main/css/theme.css` opens with the colours and corner ")
                    .append("radius every screen takes its look from.\n\n")
                    .append("Start the server, then, in a second terminal, the app:\n\n```\n")
                    .append("./run-server.sh\n")
                    .append("./run.sh\n```\n\n")
                    .append("On Windows: `.\\run-server.bat`, then `.\\run.bat`. Your IDE's run menu has both: ")
                    .append("\"Run Server\" and the simulator.\n\n")
                    .append("`backend/server.sh` does more -- a native build, the browser version -- and is a few ")
                    .append("lines of shell around Maven; on Windows run what it runs with `mvnw.cmd`, or use Git ")
                    .append("Bash or WSL.\n\n")
                    .append("On the `dev` profile the server creates demonstration accounts, all with the ")
                    .append("password `").append(lower).append("-demo`: ")
                    .append(shop
                            ? "`shopper@" + lower + ".example`, who has orders and a wishlist, `shopper2@" + lower
                            + ".example`, `owner@" + lower + ".example`, who runs the demo stores, `cashier@" + lower
                            + ".example`, who works the point of sale, `admin@" + lower + ".example` and `shopper3@"
                            + lower + ".example`, who has been flagged "
                            : booking
                            ? "`client@" + lower + ".example`, who has a card on file and a history, `client2@"
                            + lower + ".example`, `provider@" + lower + ".example`, `provider2@" + lower
                            + ".example`, `provider3@" + lower + ".example`, who works at both locations, `owner@"
                            + lower + ".example`, who runs the business, and `client3@" + lower + ".example`, "
                            + "whom the owner has flagged "
                            : studio
                            ? "`member@" + lower + ".example`, who books for two children, `member2@" + lower
                            + ".example`, `trainer@" + lower + ".example`, `desk@" + lower + ".example`, who works "
                            + "the front desk and the door kiosk, `owner@" + lower + ".example`, who runs the "
                            + "studio, and `member3@" + lower + ".example`, whom the owner has flagged "
                            : video
                            ? "`viewer@" + lower + ".example`, `viewer2@" + lower + ".example`, `creator@" + lower
                            + ".example`, who uploads the catalog, `moderator@" + lower + ".example`, `admin@"
                            + lower + ".example` and `viewer3@" + lower + ".example`, who has been flagged "
                            : chat
                            ? "`alice@" + lower + ".example`, `bob@" + lower + ".example`, `carol@" + lower
                            + ".example` and `dan@" + lower + ".example`, who already share chats and a group, "
                            + "`admin@" + lower + ".example`, who sees the console, and `mallory@" + lower
                            + ".example`, whom the others have reported "
                            : food
                            ? "`customer@" + lower + ".example`, `merchant@" + lower + ".example`, who runs the "
                            + "first restaurant's kitchen, `courier@" + lower + ".example`, `admin@" + lower
                            + ".example` and `applicant@" + lower + ".example`, who has applied to deliver "
                            : "`rider@" + lower + ".example`, `driver@" + lower + ".example`, `admin@" + lower
                            + ".example` and `applicant@" + lower + ".example`, who has applied to drive ")
                    .append(studio || booking ? "for the owner to act on. " : chat || video || shop ? "for the admin to act on. " : "and waits for the admin's decision. ")
                    .append("Verification codes are written to the server's log until an SMS provider is ")
                    .append(chat
                            ? "configured. Calls use a public STUN server until the server is given a TURN "
                            + "server; `backend/application.properties` says how.\n\n"
                            : "configured. Cards are simulated (`4242 4242 4242 4242` is accepted) until the "
                            + "server is given a Stripe key; `backend/application.properties` says how.\n\n")
                    .append("`./mvnw -pl backend -am -Dcodename1.platform=backend test` runs the server's tests.\n\n")
                    .append("The server can also host the app, so it runs in a browser with nothing to install: ")
                    .append("`backend/server.sh web` builds the browser version, and a server started after that ")
                    .append("serves it at `http://localhost:8080/`. In a desktop window or a desktop browser the ")
                    .append("admin mode becomes a console with the operating system's own look.\n\n")
                    .append("Two chapters of the developer guide, at https://www.codenameone.com/developer-guide/, ")
                    .append(shop
                            ? "cover the sample this project started as: \"Bazaar: A commerce platform from four "
                            + "sides\" shows it as a shopper, a merchant, a cashier and an admin see it, and the "
                            + "implementor's guide explains how it is built and what to change: payments, "
                            + "shipping, taxes, email and the database.\n\n"
                            : booking
                            ? "cover the sample this project started as: \"An appointment booking app from every "
                            + "side\" shows it as a client, a provider and the owner see it, and \"Building on the "
                            + "sample\" explains how it is built and what to change: the slot engine, the gap "
                            + "rules, calendar sync and the database.\n\n"
                            : studio
                            ? "cover the sample this project started as: \"A fitness studio app from every side\" "
                            + "shows it as a member, a trainer, the front desk and the owner see it, and "
                            + "\"Building on the sample\" explains how it is built and what to change: billing, "
                            + "the door, nudges and the database.\n\n"
                            : chat
                            ? "cover the sample this project started as: \"A private messenger from three sides\" "
                            + "shows it as two people chatting and an admin see it, and \"Building on the sample\" "
                            + "explains how it is built and what to change: the encryption, calls and TURN, the "
                            + "bridges to other networks and the database.\n\n"
                            : food
                            ? "cover the sample this project started as: \"A food-delivery app from four sides\" "
                            + "shows it as a customer, a restaurant, a courier and an admin see it, and "
                            + "\"Building on the sample\" explains how it is built and what to change, including "
                            + "running it as a restaurant's own delivery service.\n\n"
                            : "cover the sample this project started as: \"A ride-hailing app from three sides\" "
                            + "shows it as a rider, a driver and an admin see it, and \"Building on the sample\" "
                            + "explains how it is built and what to change: billing, maps and demo data, native "
                            + "maps and the database.\n\n");
        }

        out.append("## Signing\n\n")
                .append("Use the Certificate Wizard to configure Apple signing assets, Android keystores, and desktop signing settings:\n\n")
                .append("```\n")
                .append("mvn cn1:certificatewizard\n")
                .append("```\n\n")
                .append("Generated IDE projects include a Certificate Wizard action under their tools/favorites area.\n\n")
                .append("## Help and Support\n\n")
                .append("- Codename One website: https://www.codenameone.com\n")
                .append("- Codename One GitHub: https://github.com/codenameone/CodenameOne\n");
        return out.toString();
    }

    /// Says what build-progress reporting sends and how to turn it off, where a
    /// developer reads before running anything: the launchers' reports and the
    /// Maven/Gradle plugin's (see [withIdeBuildReporting(String)]).
    private void appendBuildProgressReportingSection(StringBuilder out) {
        out.append("## Build progress reporting\n\n")
                .append(options.isGradle()
                        ? "This project lets Codename One know when a Gradle build starts and how it ended -- "
                                + "from your IDE or from `./gradlew` -- "
                        : "This project lets Codename One know when a build starts and how it ended -- from "
                                + "`build.sh` and `build.bat`, and from Maven when your IDE runs the build -- ")
                .append("so we can see where first builds get stuck. It sends only a one-way hash of the ")
                .append("package name (never the name itself), the build target, the OS family, the Java ")
                .append("version, the exit code, a one-word failure reason and the duration, to ")
                .append(LAUNCHER_EVENTS_URL).append(", plus which tool ran the build (IntelliJ, Eclipse, ")
                .append("NetBeans, VS Code or the command line). Never your code, paths, user name or build ")
                .append("output.\n\n")
                .append("To opt out, set `CN1_TELEMETRY` to `0` in the environment the build runs in:\n\n")
                .append("- macOS/Linux: `export CN1_TELEMETRY=0`\n")
                .append("- Windows PowerShell: `$Env:CN1_TELEMETRY = \"0\"`\n")
                .append("- Windows Command Prompt: `set CN1_TELEMETRY=0`\n\n")
                .append("or delete the `cn1.telemetry.project` and `cn1.telemetry.events` entries from ")
                .append(options.isGradle() ? "`gradle.properties`" : "`pom.xml`").append(".\n\n");
    }

    /// The README section of the banking template: what the project is, how to run
    /// it and the accounts its development profile creates.
    private static void appendFieldSection(StringBuilder out, String lower) {
        out.append("## The app and its server\n\n")
                .append("This project is a working field service app: a technician and a dispatch mode in one ")
                .append("app, chosen by the role of whoever signs in, and the server they talk to.\n\n")
                .append("- `shared/` holds the scheduling engine (`scheduler`): regret insertion, then adaptive large ")
                .append("neighbourhood search, over technicians' skills, hours, time off and travel time. It ")
                .append("is seeded, so one seed gives one plan. Beside it is the contract: the REST interfaces and the objects they carry. The app's ")
                .append("client and the server's dispatcher are both generated from it, so the two cannot drift.\n")
                .append("- `backend/` is the server: accounts and roles, technicians and their availability, ")
                .append("sites and jobs, checklists, photos and sealed signatures, the optimizer runs and ")
                .append("re-plans, the assistant, the live channel and the database migrations.\n")
                .append("- `common/` is the app. `src/main/css/theme.css` opens with the colours and corner ")
                .append("radius every screen takes its look from.\n\n")
                .append("Start the server, then, in a second terminal, the app:\n\n```\n")
                .append("./run-server.sh\n")
                .append("./run.sh\n```\n\n")
                .append("On Windows: `.\\run-server.bat`, then `.\\run.bat`. Your IDE's run menu has both: ")
                .append("\"Run Server\" and the simulator.\n\n")
                .append("On the `dev` profile the server creates demonstration accounts, all with the ")
                .append("password `").append(lower).append("-demo`: `tech@").append(lower)
                .append(".example` and `tech2@").append(lower).append(".example`, technicians with a day ")
                .append("of jobs, `dispatch@").append(lower).append(".example`, who runs the board, and `admin@")
                .append(lower).append(".example`.\n\n")
                .append("The assistant answers from a built-in demo source until the server is given a ")
                .append("model to call; `backend/application.properties` says how.\n\n")
                .append("`./mvnw -pl shared,backend -am -Dcodename1.platform=backend test` runs the ")
                .append("engine's and the server's tests.\n\n");
    }

    /// The README section of the social network template: what the project is,
    /// how to run it and the accounts its development profile creates.
    private static void appendPlazaSection(StringBuilder out, String lower) {
        out.append("## The app and its server\n\n")
                .append("This project is a working social network: members, moderators and an admin mode in one ")
                .append("app, chosen by the role of whoever signs in, and the server they talk to. The shape of the ")
                .append("network (a microblog, a friends feed, a pin board or a forum) is a setting the admin ")
                .append("edits in the app, not code.\n\n")
                .append("- `shared/` is the contract: the REST interfaces and the objects they carry. The app's ")
                .append("client and the server's dispatcher are both generated from it, so the two cannot drift.\n")
                .append("- `backend/` is the server: accounts and roles, posts, comments and reactions, the feed, ")
                .append("people, groups and notifications, search, the moderation queue and the database ")
                .append("migrations. It is built to serve a large audience from small hardware behind a CDN, with ")
                .append("cache headers, purge by key and batched counters.\n")
                .append("- `common/` is the app: the schema-driven feed, the composer, people, groups and ")
                .append("notifications, and the admin's network designer with a live preview. ")
                .append("`src/main/css/theme.css` opens with the colours and corner radius every screen takes ")
                .append("its look from.\n\n")
                .append("Start the server, then, in a second terminal, the app:\n\n```\n")
                .append("./run-server.sh\n")
                .append("./run.sh\n```\n\n")
                .append("On Windows: `.\\run-server.bat`, then `.\\run.bat`. Your IDE's run menu has both: ")
                .append("\"Run Server\" and the simulator.\n\n")
                .append("On the `dev` profile the server creates demonstration accounts, all with the ")
                .append("password `").append(lower).append("-demo`: `member@").append(lower)
                .append(".example` and `member2@").append(lower).append(".example`, members with some posts, ")
                .append("`moderator@").append(lower).append(".example`, who works the moderation queue, and ")
                .append("`admin@").append(lower).append(".example`, who designs the network.\n\n")
                .append("`./mvnw -pl backend -am -Dcodename1.platform=backend test` runs the server's tests.\n\n");
    }

    /// The README chapter of the poker template: what the game is, its modules and
    /// the demonstration accounts its server creates.
    private static void appendTellsSection(StringBuilder out, String lower) {
        out.append("## The game and its server\n\n")
                .append("This project is a working poker game: a Texas Hold'em battle royale you play with ")
                .append("friends for virtual coins, at a 3D table, with a poker face trainer that reads your ")
                .append("expression through the camera, and the server it talks to.\n\n")
                .append("- `shared/` is the poker engine and the contract: the dealing and hand judging both ")
                .append("halves run, the REST interfaces and the objects they carry.\n")
                .append("- `backend/` is the server: accounts, the coin wallet, the shop, private tables and ")
                .append("the royale, played live over a WebSocket.\n")
                .append("- `common/` is the app, and the table.\n\n")
                .append("Start the server, then, in a second terminal, the app:\n\n```\n")
                .append("./run-server.sh\n")
                .append("./run.sh\n```\n\n")
                .append("On Windows: `.\\run-server.bat`, then `.\\run.bat`. Your IDE's run menu has both: ")
                .append("\"Run Server\" and the simulator.\n\n")
                .append("On the `dev` profile the server creates demonstration accounts, all with the ")
                .append("password `").append(lower).append("-demo`: `player@").append(lower)
                .append(".example` and `rival@").append(lower).append(".example`, two players to share a ")
                .append("table, and `admin@").append(lower).append(".example`.\n\n")
                .append("`./mvnw -pl backend -am -Dcodename1.platform=backend test` runs the server's tests.\n\n");
    }

    /// The README section of the language learning template: what the project is,
    /// how to run it and the accounts its development profile creates.
    private static void appendLingoSection(StringBuilder out, String lower) {
        out.append("## The app and its server\n\n")
                .append("This project is a working language learning app: learners, creators and an admin mode ")
                .append("in one app, chosen by the role of whoever signs in, and the server they talk to.\n\n")
                .append("- `shared/` is the contract: the REST interfaces and the objects they carry. The app's ")
                .append("client and the server's dispatcher are both generated from it, so the two cannot drift.\n")
                .append("- `backend/` is the server: accounts and roles, courses and lessons, progress, XP, ")
                .append("streaks and badges, the leaderboard, simulated payments with a 70% creator share, live ")
                .append("classes, signed PDF certificates (`/verify/{id}` checks one), the cloud tutor and the ")
                .append("database migrations.\n")
                .append("- `common/` is the app: pronunciation practice scored word by word (speech recognition ")
                .append("and text to speech) and conversation with an AI tutor that runs on the device, then a ")
                .append("downloadable model, then an opt-in cloud tutor, then a scripted partner. ")
                .append("`src/main/css/theme.css` opens with the colours and corner radius every screen takes ")
                .append("its look from.\n\n")
                .append("Start the server, then, in a second terminal, the app:\n\n```\n")
                .append("./run-server.sh\n")
                .append("./run.sh\n```\n\n")
                .append("On Windows: `.\\run-server.bat`, then `.\\run.bat`. Your IDE's run menu has both: ")
                .append("\"Run Server\" and the simulator.\n\n")
                .append("On the `dev` profile the server creates demonstration accounts, all with the ")
                .append("password `").append(lower).append("-demo`: `learner@").append(lower)
                .append(".example` and `learner2@").append(lower).append(".example`, learners with some ")
                .append("progress, `creator@").append(lower).append(".example`, who publishes courses and runs ")
                .append("live classes, and `admin@").append(lower).append(".example`.\n\n")
                .append("Payments are simulated; the passwords, the certificate signatures and the live-class ")
                .append("connections are real.\n\n")
                .append("`./mvnw -pl backend -am -Dcodename1.platform=backend test` runs the server's tests.\n\n");
    }

    private static void appendBankSection(StringBuilder out, String lower) {
        out.append("## The app and its server\n\n")
                .append("This project is a working bank: a customer and an admin mode in one app, chosen by the ")
                .append("role of whoever signs in, and the server they talk to.\n\n")
                .append("- `shared/` is the contract: the REST interfaces and the objects they carry. The app's ")
                .append("client and the server's dispatcher are both generated from it, so the two cannot drift.\n")
                .append("- `backend/` is the server: the double-entry ledger, sign-in with a second factor and ")
                .append("passkeys, transfers with signed requests and limits, cards, the exchange, the audit chain ")
                .append("and the database migrations.\n")
                .append("- `common/` is the app. `src/main/css/theme.css` opens with the colours and corner ")
                .append("radius every screen takes its look from.\n\n")
                .append("Start the server, then, in a second terminal, the app:\n\n```\n")
                .append("CN1_PROFILE=dev backend/server.sh run\n")
                .append("./run.sh\n```\n\n")
                .append("`server.sh` is a few lines of shell around Maven; on Windows run what it runs, ")
                .append("with `mvnw.cmd`, or use a Unix shell such as Git Bash or WSL.\n\n")
                .append("On the `dev` profile the server creates demonstration accounts, all with the ")
                .append("password `").append(lower).append("-demo-password`: `customer@").append(lower)
                .append(".example` and `customer2@").append(lower).append(".example`, customers with money in ")
                .append("their checking accounts, and `admin@").append(lower).append(".example`. ")
                .append("Deposits, card spending and the coins are simulated; the passwords, authenticator codes, ")
                .append("passkeys, device keys and request signatures are real.\n\n")
                .append("`./mvnw -pl backend -am -Dcodename1.platform=backend test` runs the server's tests.\n\n")
                .append("`backend/server.sh run --web` also builds the app for the browser and serves it at ")
                .append("`http://localhost:8080/`.\n\n")
                .append("Two chapters of the developer guide, at https://www.codenameone.com/developer-guide/, ")
                .append("cover the sample this project started as: \"A bank that shows its locks\" walks through ")
                .append("it as a customer and an admin see it, and \"Building on the sample\" explains how it is ")
                .append("built and what to change.\n\n");
    }

    private void appendIdeSection(StringBuilder out) {
        if (ide == IDE.INTELLIJ) {
            out.append("## IntelliJ Users\n\n")
                    .append("This project should work in IntelliJ out of the box.\n")
                    .append("You usually don't need to copy or tweak any project files.\n\n");
            return;
        }
        if (ide == IDE.ECLIPSE) {
            out.append("## Eclipse Users\n\n")
                    .append("The `tools/eclipse` folder includes `.launch` files that add common Maven goals to Eclipse.\n\n")
                    .append("After the Maven import, choose File > Import > Run/Debug > Launch Configurations, select tools/eclipse, and import the launch files before using Run > Run Configurations.\n\n");
            return;
        }
        if (ide == IDE.NETBEANS) {
            out.append("## NetBeans Users\n\n")
                    .append(includesPlatformModules()
                            ? "This is a standard multi-module Maven project generated from an archetype.\n\n"
                            : "This is a standard Maven project; open the root pom.xml.\n\n");
            return;
        }
        out.append("## VS Code Users\n\n")
                .append("Open the project folder in VS Code and make sure Java + Maven extensions are installed.\n\n");
    }

    /// What starts the server of a Maven app with a `backend/` module, from the
    /// project root. `-am` and `compile` build the reactor modules it depends on --
    /// `shared`, for a full-stack template -- which `-pl backend` alone never does:
    /// on a fresh download that failed resolving a `shared` jar nothing had built.
    static final String SERVER_MAVEN_ARGS = "-pl backend -am -Dcodename1.platform=backend compile cn1:backend";

    /// The profile a server started from the IDE or a launcher runs on: the one
    /// with an in-memory database and demonstration accounts. The IDE entries set
    /// it as a system property because none of the four can set an environment
    /// variable portably; a system property wins over `CN1_PROFILE`, so a
    /// developer who wants another profile from the IDE edits the entry, while
    /// run-server.sh/.bat honour an exported `CN1_PROFILE`.
    private static final String SERVER_PROFILE_ARG = "-Dcn1.backend.jvmArgs=-Dcn1.profile=dev";

    /// The shortcuts that start the server: `run-server.sh` and `run-server.bat`
    /// beside `run.sh`, and a "Run Server" entry in the IDE's own run menu. Before
    /// these a download had no way to start its server short of reading the
    /// README, and the command the README gave did not work.
    private void addServerLaunchers(Map<String, byte[]> entries) throws IOException {
        copySingleTextEntryToMap("run-server.sh", "#!/usr/bin/env sh\n"
                + "# Starts the server in backend/ on http://localhost:8080 (PORT changes it).\n"
                + "# CN1_PROFILE picks its settings; the default, dev, needs nothing installed.\n"
                + "cd \"$(dirname \"$0\")\" || exit 1\n"
                + "CN1_PROFILE=\"${CN1_PROFILE:-dev}\" exec ./mvnw -B " + SERVER_MAVEN_ARGS + " \"$@\"\n",
                entries, ZipEntryType.COMMON);
        copySingleTextEntryToMap("run-server.bat", "@echo off\r\n"
                + "rem Starts the server in backend\\ on http://localhost:8080 (PORT changes it).\r\n"
                + "rem CN1_PROFILE picks its settings; the default, dev, needs nothing installed.\r\n"
                + "setlocal\r\n"
                + "cd /d \"%~dp0\"\r\n"
                + "if \"%CN1_PROFILE%\"==\"\" set CN1_PROFILE=dev\r\n"
                + "call mvnw.cmd -B " + SERVER_MAVEN_ARGS + " %*\r\n",
                entries, ZipEntryType.COMMON);
        String label = "Run Server";
        String args = SERVER_PROFILE_ARG + " " + SERVER_MAVEN_ARGS;
        if (ide == IDE.INTELLIJ) {
            copySingleTextEntryToMap(".idea/runConfigurations/Run_Server.xml",
                    intellijMavenRunConfiguration(label, args), entries, ZipEntryType.COMMON);
        } else if (ide == IDE.VS_CODE) {
            copySingleTextEntryToMap(".vscode/tasks.json",
                    vscodeTasks(new String[][] {{label, "-B " + args}}, "./mvnw", ".\\\\mvnw.cmd"),
                    entries, ZipEntryType.COMMON);
        } else if (ide == IDE.ECLIPSE) {
            copySingleTextEntryToMap(appName + " - Run Server.launch", eclipseServerLaunch(), entries,
                    ZipEntryType.COMMON);
        } else if (ide == IDE.NETBEANS && entries.containsKey("nbactions.xml")) {
            String actions = new String(entries.get("nbactions.xml"), "UTF-8");
            int end = actions.lastIndexOf("</actions>");
            if (end < 0) {
                throw new IOException("Refusing to generate project: nbactions.xml has no </actions>");
            }
            String action = "    <action>\n"
                    + "        <actionName>CUSTOM-Run Server</actionName>\n"
                    + "        <displayName>Run Server</displayName>\n"
                    // NetBeans passes goal tokens to Maven as they are, which is
                    // how -pl and -am reach it: an action has no element for them.
                    + "        <goals>\n"
                    + "            <goal>-pl</goal>\n"
                    + "            <goal>backend</goal>\n"
                    + "            <goal>-am</goal>\n"
                    + "            <goal>compile</goal>\n"
                    + "            <goal>cn1:backend</goal>\n"
                    + "        </goals>\n"
                    + "        <properties>\n"
                    + "            <codename1.platform>backend</codename1.platform>\n"
                    + "            <cn1.backend.jvmArgs>-Dcn1.profile=dev</cn1.backend.jvmArgs>\n"
                    + "        </properties>\n"
                    + "    </action>\n";
            entries.put("nbactions.xml", (actions.substring(0, end) + action + actions.substring(end))
                    .getBytes("UTF-8"));
        }
    }

    private String eclipseServerLaunch() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>\n"
                + "<launchConfiguration type=\"org.eclipse.m2e.Maven2LaunchConfigurationType\">\n"
                + "    <stringAttribute key=\"M2_GOALS\" value=\"-pl backend -am compile cn1:backend\"/>\n"
                + "    <booleanAttribute key=\"M2_NON_RECURSIVE\" value=\"false\"/>\n"
                + "    <booleanAttribute key=\"M2_OFFLINE\" value=\"false\"/>\n"
                + "    <listAttribute key=\"M2_PROPERTIES\">\n"
                + "        <listEntry value=\"codename1.platform=backend\"/>\n"
                + "        <listEntry value=\"cn1.backend.jvmArgs=-Dcn1.profile=dev\"/>\n"
                + "    </listAttribute>\n"
                + "    <stringAttribute key=\"M2_RUNTIME\" value=\"EMBEDDED\"/>\n"
                + "    <booleanAttribute key=\"M2_SKIP_TESTS\" value=\"true\"/>\n"
                + "    <stringAttribute key=\"org.eclipse.jdt.launching.WORKING_DIRECTORY\" "
                + "value=\"${project_loc:" + toLowerCaseInvariant(appName) + "}\"/>\n"
                + "</launchConfiguration>\n";
    }

    /// The goals a Maven backend-only project's IDE files offer, as {label, goal}.
    private static final String[][] MAVEN_BACKEND_GOALS = {
            {"Run Backend", "cn1:backend"},
            {"Package Backend", "cn1:backend-package"},
            {"Update Codename One", "cn1:update"}
    };

    /// IDE files for a Maven backend-only project: every IDE imports the pom on its
    /// own, so what is left is a button per goal worth one. The IDE zips are not
    /// used -- their run configurations are the app's simulator and builds.
    private void addMavenBackendIdeEntries(Map<String, byte[]> entries) throws IOException {
        if (ide == IDE.INTELLIJ) {
            for (int i = 0; i < MAVEN_BACKEND_GOALS.length; i++) {
                copySingleTextEntryToMap(".idea/runConfigurations/" + fileNameFor(MAVEN_BACKEND_GOALS[i][0]) + ".xml",
                        intellijMavenRunConfiguration(MAVEN_BACKEND_GOALS[i][0], MAVEN_BACKEND_GOALS[i][1]),
                        entries, ZipEntryType.COMMON);
            }
            return;
        }
        if (ide == IDE.VS_CODE) {
            copySingleTextEntryToMap(".vscode/tasks.json", vscodeTasks(MAVEN_BACKEND_GOALS, "./mvnw", ".\\\\mvnw.cmd"),
                    entries, ZipEntryType.COMMON);
            copySingleTextEntryToMap(".vscode/extensions.json",
                    "{\n  \"recommendations\": [\n"
                            + "    \"vscjava.vscode-java-pack\",\n"
                            + "    \"vscjava.vscode-maven\"\n"
                            + "  ]\n}\n", entries, ZipEntryType.COMMON);
        }
    }

    private static String intellijMavenRunConfiguration(String name, String goal) {
        return "<component name=\"ProjectRunConfigurationManager\">\n"
                + "  <configuration default=\"false\" name=\"" + name + "\" type=\"MavenRunConfiguration\" "
                + "factoryName=\"Maven\">\n"
                + "    <MavenSettings>\n"
                + "      <option name=\"myGeneralSettings\" />\n"
                + "      <option name=\"myRunnerSettings\" />\n"
                + "      <option name=\"myRunnerParameters\">\n"
                + "        <MavenRunnerParameters>\n"
                + "          <option name=\"profiles\">\n"
                + "            <set />\n"
                + "          </option>\n"
                + "          <option name=\"goals\">\n"
                + "            <list>\n"
                + goalOptions(goal)
                + "              <option value=\"-e\" />\n"
                + "            </list>\n"
                + "          </option>\n"
                + "          <option name=\"pomFileName\" value=\"pom.xml\" />\n"
                + "          <option name=\"profilesMap\">\n"
                + "            <map />\n"
                + "          </option>\n"
                + "          <option name=\"resolveToWorkspace\" value=\"false\" />\n"
                + "          <option name=\"workingDirPath\" value=\"$PROJECT_DIR$\" />\n"
                + "        </MavenRunnerParameters>\n"
                + "      </option>\n"
                + "    </MavenSettings>\n"
                + "    <method v=\"2\" />\n"
                + "  </configuration>\n"
                + "</component>\n";
    }

    /// One `<option>` per token: IntelliJ hands each entry of the goals list to
    /// Maven as a single argument, so "-pl backend compile" in one entry would be
    /// one unknown option, not three.
    private static String goalOptions(String goals) {
        StringBuilder out = new StringBuilder();
        String[] tokens = tokens(goals);
        for (int i = 0; i < tokens.length; i++) {
            out.append("              <option value=\"").append(tokens[i]).append("\" />\n");
        }
        return out.toString();
    }

    /// The space separated words of `text`.
    static String[] tokens(String text) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        int len = text.length();
        while (start < len) {
            while (start < len && text.charAt(start) == ' ') {
                start++;
            }
            int end = start;
            while (end < len && text.charAt(end) != ' ') {
                end++;
            }
            if (end > start) {
                out.add(text.substring(start, end));
            }
            start = end;
        }
        return out.toArray(new String[out.size()]);
    }

    /// A VS Code tasks.json running each {label, arguments} through `command`. A
    /// shell task quotes an `args` element that holds a space, so each word is an
    /// element of its own.
    private static String vscodeTasks(String[][] tasks, String command, String windowsCommand) {
        StringBuilder json = new StringBuilder();
        json.append("{\n  \"version\": \"2.0.0\",\n  \"tasks\": [\n");
        for (int i = 0; i < tasks.length; i++) {
            json.append("    {\n")
                    .append("      \"label\": \"").append(tasks[i][0]).append("\",\n")
                    .append("      \"type\": \"shell\",\n")
                    .append("      \"command\": \"").append(command).append("\",\n")
                    .append("      \"windows\": { \"command\": \"").append(windowsCommand).append("\" },\n")
                    .append("      \"args\": [");
            String[] words = tokens(tasks[i][1]);
            for (int w = 0; w < words.length; w++) {
                json.append(w > 0 ? ", " : "").append('"').append(words[w]).append('"');
            }
            json.append("],\n")
                    .append("      \"problemMatcher\": []\n")
                    .append("    }").append(i + 1 < tasks.length ? "," : "").append('\n');
        }
        json.append("  ]\n}\n");
        return json.toString();
    }

    private String buildMavenBackendReadmeMarkdown() {
        StringBuilder out = new StringBuilder();
        if (options.projectType == ProjectOptions.ProjectType.COMMAND_LINE) {
            return out.append("# Codename One Command-Line Tool\n\n")
                    .append("This is a Maven project for a command-line tool written in Java, ")
                    .append("run on the JVM while you develop and packaged as a single native binary ")
                    .append("for the Linux or macOS machine that builds it.\n\n")
                    .append("## Getting Started\n\n")
                    .append("Use JDK 17 or newer, and set JAVA_HOME for terminal builds.\n\n")
                    .append("```\n./mvnw cn1:backend -Dcn1.backend.args=\"--count 2 Ada\"\n```\n\n")
                    .append("- `./mvnw test` runs the tests.\n")
                    .append("- `./mvnw cn1:backend-package` builds the native binary.\n\n")
                    .append("The command is `src/main/java/").append(packageName.replace('.', '/'))
                    .append("/Hello.java`: its options and parameters are annotated fields, read by the ")
                    .append("build, so `--help` and argument errors need no code.\n\n")
                    .append("## Help and Support\n\n")
                    .append("- Codename One website: https://www.codenameone.com\n")
                    .append("- Codename One GitHub: https://github.com/codenameone/CodenameOne\n")
                    .toString();
        }
        out.append("# Codename One Backend\n\n")
                .append("This is a Maven project for a Codename One backend: a server written in Java, ")
                .append("run on the JVM while you develop and packaged as a single native binary.\n\n")
                .append("## Getting Started\n\n")
                .append("Use JDK 17 or newer, and set JAVA_HOME for terminal builds. ")
                .append("Extract the entire ZIP, then open the root pom.xml as a Maven project.\n\n")
                .append("macOS/Linux:\n\n```\nCN1_PROFILE=dev ./mvnw cn1:backend\n```\n\n")
                .append("Windows PowerShell:\n\n```\n$env:CN1_PROFILE=\"dev\"; .\\mvnw.cmd cn1:backend\n```\n\n")
                .append("The first build downloads the dependencies and can take several minutes. ")
                .append("If a download fails, check your connection or Maven proxy settings and retry.\n\n")
                .append("## Goals\n\n")
                .append("- `./mvnw cn1:backend` runs the server on this JVM; it starts in seconds.\n")
                .append("- `CN1_PROFILE=dev ./mvnw cn1:backend` also reads `application-dev.properties` ")
                .append("(an in-memory database).\n")
                .append("- `./mvnw cn1:backend-package` builds a single native binary.\n\n")
                .append("Routes are the annotated methods in `src/main/java/")
                .append(packageName.replace('.', '/')).append("/Api.java`. Settings live in ")
                .append("`application.properties` beside the pom.\n\n");
        if (ide == IDE.ECLIPSE) {
            out.append("## Eclipse Users\n\n")
                    .append("Choose File > Import > Maven > Existing Maven Projects and select this folder. ")
                    .append("Run the goals above from Run As > Maven build.\n\n");
        } else if (ide == IDE.NETBEANS) {
            out.append("## NetBeans Users\n\n")
                    .append("Open this folder as a Maven project and run the goals above from Run Maven > Goals.\n\n");
        } else if (ide == IDE.INTELLIJ) {
            out.append("## IntelliJ Users\n\n")
                    .append("Open this folder; the Run Backend and Package Backend configurations run the goals above.\n\n");
        } else {
            out.append("## VS Code Users\n\n")
                    .append("Open this folder; Terminal > Run Task offers the goals above.\n\n");
        }
        out.append("## Help and Support\n\n")
                .append("- Codename One website: https://www.codenameone.com\n")
                .append("- Codename One GitHub: https://github.com/codenameone/CodenameOne\n");
        return out.toString();
    }

    /// The tasks a Gradle project's IDE files offer, as {label, task path}.
    private String[][] gradleIdeTasks() {
        if (options.projectType.hasNoClient()) {
            return new String[][] {
                    {"Run Backend", "runBackend"},
                    {"Package Backend", "backendPackage"},
                    {"Update Codename One", "cn1Update"}
            };
        }
        String[][] app = new String[][] {
                {"Run in Simulator", "run"},
                {"Debug in Simulator", "debug"},
                {"Android Build", "buildAndroid"},
                {"iOS Debug Build", "buildIos"},
                {"iOS Release Build", "buildIosRelease"},
                // The free native desktop builds. The JVM desktop builds, a Pro feature, are
                // left to the command line: an entry here is what a developer reaches for.
                {"Mac Native Build (free)", "buildMacNative"},
                {"Windows Native Build (free)", "buildWindowsDevice"},
                {"JavaScript Build", "buildJavascript"},
                {"JavaScript Local Build", "buildJavascriptLocal"},
                {"Certificate Wizard", "certificateWizard"},
                {"Codename One Settings", "settings"},
                {"Update Codename One", "cn1Update"}
        };
        if (options.projectType != ProjectOptions.ProjectType.APP_WITH_BACKEND) {
            return app;
        }
        String[][] out = new String[app.length + 1][];
        System.arraycopy(app, 0, out, 0, app.length);
        out[app.length] = new String[] {"Run Backend", ":backend:runBackend"};
        return out;
    }

    /// IDE files for a Gradle project. They are generated here rather than kept as
    /// more resource zips: every IDE imports a Gradle build on its own, so all that
    /// is left to ship is the list of tasks worth a button, and that list depends
    /// on the project type. Eclipse (Buildship) and NetBeans need nothing at all --
    /// their README section says how to open the project.
    private void addGradleIdeEntries(Map<String, byte[]> entries) throws IOException {
        String[][] tasks = gradleIdeTasks();
        if (ide == IDE.INTELLIJ) {
            // gradle.xml links the build, so opening the folder imports it rather than
            // treating .idea/ as a plain IntelliJ project with no build attached.
            putGradleText(entries, ".idea/gradle.xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                            + "<project version=\"4\">\n"
                            + "  <component name=\"GradleSettings\">\n"
                            + "    <option name=\"linkedExternalProjectsSettings\">\n"
                            + "      <GradleProjectSettings>\n"
                            + "        <option name=\"externalProjectPath\" value=\"$PROJECT_DIR$\" />\n"
                            + "        <option name=\"modules\">\n"
                            + "          <set>\n"
                            + "            <option value=\"$PROJECT_DIR$\" />\n"
                            + (options.projectType == ProjectOptions.ProjectType.APP_WITH_BACKEND
                                    ? "            <option value=\"$PROJECT_DIR$/backend\" />\n" : "")
                            + "          </set>\n"
                            + "        </option>\n"
                            + "      </GradleProjectSettings>\n"
                            + "    </option>\n"
                            + "  </component>\n"
                            + "</project>\n");
            for (int i = 0; i < tasks.length; i++) {
                putGradleText(entries, ".idea/runConfigurations/" + fileNameFor(tasks[i][0]) + ".xml",
                        intellijGradleRunConfiguration(tasks[i][0], tasks[i][1]));
            }
            return;
        }
        if (ide == IDE.VS_CODE) {
            StringBuilder json = new StringBuilder();
            json.append("{\n  \"version\": \"2.0.0\",\n  \"tasks\": [\n");
            for (int i = 0; i < tasks.length; i++) {
                json.append("    {\n")
                        .append("      \"label\": \"").append(tasks[i][0]).append("\",\n")
                        .append("      \"type\": \"shell\",\n")
                        .append("      \"command\": \"./gradlew\",\n")
                        .append("      \"windows\": { \"command\": \".\\\\gradlew.bat\" },\n")
                        .append("      \"args\": [\"").append(tasks[i][1]).append("\"],\n")
                        .append("      \"problemMatcher\": []\n")
                        .append("    }").append(i + 1 < tasks.length ? "," : "").append('\n');
            }
            json.append("  ]\n}\n");
            putGradleText(entries, ".vscode/tasks.json", json.toString());
            putGradleText(entries, ".vscode/extensions.json",
                    "{\n  \"recommendations\": [\n"
                            + "    \"vscjava.vscode-java-pack\",\n"
                            + "    \"vscjava.vscode-gradle\"\n"
                            + "  ]\n}\n");
        }
    }

    private static String intellijGradleRunConfiguration(String name, String task) {
        return "<component name=\"ProjectRunConfigurationManager\">\n"
                + "  <configuration default=\"false\" name=\"" + name + "\" type=\"GradleRunConfiguration\" "
                + "factoryName=\"Gradle\">\n"
                + "    <ExternalSystemSettings>\n"
                + "      <option name=\"executionName\" />\n"
                + "      <option name=\"externalProjectPath\" value=\"$PROJECT_DIR$\" />\n"
                + "      <option name=\"externalSystemIdString\" value=\"GRADLE\" />\n"
                + "      <option name=\"scriptParameters\" value=\"\" />\n"
                + "      <option name=\"taskDescriptions\">\n"
                + "        <list />\n"
                + "      </option>\n"
                + "      <option name=\"taskNames\">\n"
                + "        <list>\n"
                + "          <option value=\"" + task + "\" />\n"
                + "        </list>\n"
                + "      </option>\n"
                + "      <option name=\"vmOptions\" />\n"
                + "    </ExternalSystemSettings>\n"
                + "    <ExternalSystemDebugServerProcess>true</ExternalSystemDebugServerProcess>\n"
                + "    <ExternalSystemReattachDebugProcess>true</ExternalSystemReattachDebugProcess>\n"
                + "    <DebugAllEnabled>false</DebugAllEnabled>\n"
                + "    <RunAsTest>false</RunAsTest>\n"
                + "    <method v=\"2\" />\n"
                + "  </configuration>\n"
                + "</component>\n";
    }

    private static String fileNameFor(String label) {
        StringBuilder out = new StringBuilder(label.length());
        for (int i = 0; i < label.length(); i++) {
            char c = label.charAt(i);
            boolean keep = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
            out.append(keep ? c : '_');
        }
        return out.toString();
    }

    private String buildGradleReadmeMarkdown() {
        boolean backendOnly = options.projectType.hasNoClient();
        StringBuilder out = new StringBuilder();
        out.append("# Codename One Project\n\n");
        if (backendOnly) {
            out.append("This is a Gradle project for a Codename One backend: a server written in Java, ")
                    .append("run on the JVM while you develop and packaged as a single native binary.\n\n");
        } else {
            out.append("This is a Gradle project for a Codename One app. ")
                    .append("You can write the app in Java and/or Kotlin, and build for Android, iOS, desktop, and web.\n\n");
        }
        out.append("The only Codename One line the build needs is the `com.codenameone` plugin in ")
                .append("`settings.gradle.kts`. Bump its version there, or run `./gradlew cn1Update`.\n\n")
                .append("## Getting Started\n\n")
                .append("Use JDK 17 or newer, and set JAVA_HOME for terminal builds. Gradle projects target Java 17. ")
                .append("Extract the entire ZIP, then open the folder in your IDE as a Gradle project.\n\n");
        String first = backendOnly ? "runBackend" : "run";
        out.append("macOS/Linux:\n\n```\n./gradlew ").append(first).append("\n```\n\n")
                .append("Windows PowerShell or Command Prompt:\n\n```\n.\\gradlew.bat ").append(first).append("\n```\n\n")
                .append("The first build downloads Gradle and the dependencies and can take several minutes. ")
                .append("If a download fails, check your connection or Gradle proxy settings and retry.\n\n");

        if (backendOnly) {
            out.append("## Tasks\n\n")
                    .append("- `./gradlew runBackend` runs the server on this JVM; it starts in seconds.\n")
                    .append("- `CN1_PROFILE=dev ./gradlew runBackend` also reads `application-dev.properties` ")
                    .append("(an in-memory database).\n")
                    .append("- `./gradlew backendPackage` builds a single native binary.\n")
                    .append("- `./gradlew tasks` lists everything else.\n\n")
                    .append("Routes are the annotated methods in `src/main/java/")
                    .append(packageName.replace('.', '/')).append("/Api.java`. Settings live in ")
                    .append("`application.properties` beside the build files.\n\n");
        } else {
            out.append("## Tasks\n\n")
                    .append("- `./gradlew run` runs the app in the simulator; `./gradlew debug` waits for a debugger on port 5005.\n")
                    .append("- `./gradlew buildAndroid`, `./gradlew buildIos` and `./gradlew buildIosRelease` send ")
                    .append("device builds to the build server.\n")
                    .append("- `./gradlew buildJavascriptLocal` builds the web app locally; `./gradlew buildJavascript` ")
                    .append("submits a hosted build.\n")
                    .append("- `./gradlew buildAndroidGradleProject` and `./gradlew buildIosXcodeProject` generate native ")
                    .append("IDE projects locally.\n")
                    .append("- `./gradlew buildMacNative` and `./gradlew buildWindowsDevice` build native Mac and ")
                    .append("Windows apps, with no JVM. They are free.\n")
                    .append("- `./gradlew buildMacDesktop` and `./gradlew buildWindowsDesktop` build desktop apps that ")
                    .append("bundle a JVM. Those two are a Pro feature.\n")
                    .append("- `./gradlew settings` opens Codename One Settings; `./gradlew tasks` lists everything else.\n\n")
                    .append("Complete the browser login when a build asks for it. Local tasks such as `run` and ")
                    .append("`buildJavascriptLocal` do not create a cloud build.\n\n")
                    .append("## Libraries\n\n")
                    .append("Declare Codename One libraries (cn1libs) by their Maven coordinates in `build.gradle.kts`:\n\n")
                    .append("```\ndependencies {\n    cn1lib(\"com.codenameone:googlemaps-lib:1.0\")\n}\n```\n\n")
                    .append("Legacy `.cn1lib` files are not supported by the Gradle build.\n\n");
            if (options.projectType == ProjectOptions.ProjectType.APP_WITH_BACKEND) {
                out.append("## Backend\n\n")
                        .append("`backend/` is the app's server. Run it with `./gradlew :backend:runBackend` and ")
                        .append("package it with `./gradlew :backend:backendPackage`.\n\n");
            } else {
                out.append("## Backend\n\n")
                        .append("`./gradlew addBackend` adds a `backend/` server project to this build.\n\n");
            }
        }

        appendGradleIdeSection(out);

        if (!backendOnly) {
            appendBuildProgressReportingSection(out);
            out.append("## Signing\n\n")
                    .append("Use the Certificate Wizard to configure Apple signing assets, Android keystores, ")
                    .append("and desktop signing settings:\n\n")
                    .append("```\n./gradlew certificateWizard\n```\n\n");
        }
        out.append("## Help and Support\n\n")
                .append("- Codename One website: https://www.codenameone.com\n")
                .append("- Codename One GitHub: https://github.com/codenameone/CodenameOne\n");
        return out.toString();
    }

    private void appendGradleIdeSection(StringBuilder out) {
        if (ide == IDE.INTELLIJ) {
            out.append("## IntelliJ Users\n\n")
                    .append("Open the project folder; IntelliJ imports the Gradle build. The Run menu lists ")
                    .append("configurations for the common tasks, and the Gradle tool window has the rest.\n\n");
            return;
        }
        if (ide == IDE.ECLIPSE) {
            out.append("## Eclipse Users\n\n")
                    .append("Choose File > Import > Gradle > Existing Gradle Project and select this folder. ")
                    .append("Eclipse's Gradle support (Buildship) imports the build; run tasks from the ")
                    .append("Gradle Tasks view.\n\n");
            return;
        }
        if (ide == IDE.NETBEANS) {
            out.append("## NetBeans Users\n\n")
                    .append("Choose File > Open Project and select this folder. NetBeans opens Gradle builds ")
                    .append("directly; run tasks from the project's Navigator or context menu.\n\n");
            return;
        }
        out.append("## VS Code Users\n\n")
                .append("Install the recommended extensions (Extension Pack for Java, Gradle for Java), then use ")
                .append("Terminal > Run Task for the common tasks.\n\n");
    }

    public static String buildThemeOverrides(ProjectOptions options) {
        ProjectOptions effective = options == null ? ProjectOptions.defaults() : options;
        String customCss = normalizeCustomCss(effective.customThemeCss);
        boolean hasCustomCss = customCss.length() > 0;
        if (isDefaultBarebonesOptions(effective) && !hasCustomCss) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        if (!isDefaultBarebonesOptions(effective)) {
            out.append("\n\n/* Initializr Theme Overrides */\n");
        }

        if (effective.themeMode == ProjectOptions.ThemeMode.DARK) {
            out.append("Form {\n")
                    .append("    background-color: #0f172a;\n")
                    .append("    color: #e2e8f0;\n")
                    .append("}\n")
                    .append("Toolbar {\n")
                    .append("    background-color: #0f172a;\n")
                    .append("    border: none;\n")
                    .append("}\n")
                    .append("Title, TitleCommand, Command, OverflowCommand {\n")
                    .append("    color: #e2e8f0;\n")
                    .append("}\n")
                    .append("DialogBody, DialogTitle {\n")
                    .append("    color: #e2e8f0;\n")
                    .append("}\n");

            if (effective.accent == ProjectOptions.Accent.DEFAULT) {
                out.append("Button {\n")
                        .append("    color: #e2e8f0;\n")
                        .append("    background-color: #1f2937;\n")
                        .append("    border: 1px solid #475569;\n")
                        .append("}\n")
                        .append("Button.pressed {\n")
                        .append("    color: #e2e8f0;\n")
                        .append("    background-color: #334155;\n")
                        .append("    border: 1px solid #64748b;\n")
                        .append("}\n");
                appendCustomCss(out, customCss);
                return out.toString();
            }
        } else if (effective.accent == ProjectOptions.Accent.DEFAULT) {
            // Light + Clean intentionally inherits template defaults (rounded ignored) unless custom CSS is provided.
            out.setLength(0);
            appendCustomCss(out, customCss);
            return out.toString();
        }

        int accent = resolveAccentColor(effective);
        int accentPressed = darkenColor(accent, 0.22f);
        String buttonRadius = effective.roundedButtons ? "3mm" : "0";
        out.append("Button {\n")
                .append("    background-color: ").append(toCssColor(accent)).append(";\n")
                .append("    color: #ffffff;\n")
                .append("    border: 1px solid ").append(toCssColor(accent)).append(";\n")
                .append("    border-radius: ").append(buttonRadius).append(";\n")
                .append("}\n")
                .append("Button.pressed {\n")
                .append("    background-color: ").append(toCssColor(accentPressed)).append(";\n")
                .append("    border: 1px solid ").append(toCssColor(accentPressed)).append(";\n")
                .append("    color: #ffffff;\n")
                .append("    border-radius: ").append(buttonRadius).append(";\n")
                .append("}\n");
        appendCustomCss(out, customCss);
        return out.toString();
    }

    private static String normalizeCustomCss(String css) {
        if (css == null) {
            return "";
        }
        String trimmed = css.trim();
        if (trimmed.length() == 0) {
            return "";
        }
        return normalizeCustomCssForCompiler(trimmed);
    }

    public static String normalizeCustomCssForCompiler(String css) {
        String out = css;
        out = expandPreviewButtonAliases(out);
        out = replaceKnownNamedColors(out);
        out = addAlignFallback(out);
        return out;
    }

    private static String expandPreviewButtonAliases(String css) {
        String out = css;
        out = StringUtil.replaceAll(out, "Button.pressed {", PREVIEW_BUTTON_PRESSED_SELECTOR + " {");
        out = StringUtil.replaceAll(out, "Button.pressed{", PREVIEW_BUTTON_PRESSED_SELECTOR + "{");
        out = StringUtil.replaceAll(out, "Button {", PREVIEW_BUTTON_SELECTOR + " {");
        out = StringUtil.replaceAll(out, "Button{", PREVIEW_BUTTON_SELECTOR + "{");
        return out;
    }

    private static String replaceKnownNamedColors(String css) {
        String out = css;
        out = replaceCssColorValue(out, "pink", "#ffc0cb");
        out = replaceCssColorValue(out, "orange", "#ffa500");
        out = replaceCssColorValue(out, "purple", "#800080");
        out = replaceCssColorValue(out, "yellow", "#ffff00");
        out = replaceCssColorValue(out, "gray", "#808080");
        out = replaceCssColorValue(out, "grey", "#808080");
        return out;
    }

    private static String replaceCssColorValue(String css, String namedColor, String hexColor) {
        StringBuilder out = new StringBuilder();
        int from = 0;
        while (from < css.length()) {
            int colon = css.indexOf(':', from);
            if (colon < 0) {
                out.append(css.substring(from));
                break;
            }
            out.append(css.substring(from, colon + 1));
            int valueStart = colon + 1;
            while (valueStart < css.length() && Character.isWhitespace(css.charAt(valueStart))) {
                valueStart++;
            }
            int valueEnd = valueStart + namedColor.length();
            if (matchesIgnoreCase(css, valueStart, namedColor)) {
                int semiPos = valueEnd;
                while (semiPos < css.length() && Character.isWhitespace(css.charAt(semiPos))) {
                    semiPos++;
                }
                if (semiPos < css.length() && css.charAt(semiPos) == ';') {
                    out.append(css.substring(colon + 1, valueStart));
                    out.append(hexColor);
                    out.append(css.substring(valueEnd, semiPos + 1));
                    from = semiPos + 1;
                    continue;
                }
            }
            from = colon + 1;
        }
        return out.toString();
    }

    private static boolean matchesIgnoreCase(String text, int start, String token) {
        if (start < 0 || start + token.length() > text.length()) {
            return false;
        }
        for (int i = 0; i < token.length(); i++) {
            char a = Character.toLowerCase(text.charAt(start + i));
            char b = Character.toLowerCase(token.charAt(i));
            if (a != b) {
                return false;
            }
        }
        return true;
    }

    private static String addAlignFallback(String css) {
        String out = css;
        int searchFrom = 0;
        while (searchFrom < out.length()) {
            int idx = indexOfIgnoreCase(out, "text-align", searchFrom);
            if (idx < 0) {
                break;
            }
            int colon = out.indexOf(':', idx);
            if (colon < 0) {
                break;
            }
            int semi = out.indexOf(';', colon);
            if (semi < 0) {
                break;
            }
            String value = out.substring(colon + 1, semi).trim();
            String fallback = "\n    align: " + value + ";";
            out = out.substring(0, semi + 1) + fallback + out.substring(semi + 1);
            searchFrom = semi + fallback.length() + 1;
        }
        return out;
    }

    private static int indexOfIgnoreCase(String text, String needle, int fromIndex) {
        String lowerText = text.toLowerCase();
        return lowerText.indexOf(needle.toLowerCase(), fromIndex);
    }

    private static void appendCustomCss(StringBuilder out, String customCss) {
        if (customCss.length() == 0) {
            return;
        }
        out.append("\n/* Initializr Appended Custom CSS */\n")
                .append(customCss)
                .append('\n');
    }

    private static boolean isDefaultBarebonesOptions(ProjectOptions options) {
        return options.themeMode == ProjectOptions.ThemeMode.LIGHT
                && options.accent == ProjectOptions.Accent.DEFAULT;
    }

    private static int resolveAccentColor(ProjectOptions options) {
        if (options.accent == ProjectOptions.Accent.DEFAULT) {
            return 0x0f766e;
        }
        if (options.accent == ProjectOptions.Accent.BLUE) {
            return 0x1d4ed8;
        }
        if (options.accent == ProjectOptions.Accent.ORANGE) {
            return 0xea580c;
        }
        return 0x0f766e;
    }


    private String buildThemeCss() {
        return buildThemeOverrides(options);
    }

    private static String toCssColor(int color) {
        String hex = Integer.toHexString(color & 0xffffff);
        while (hex.length() < 6) {
            hex = "0" + hex;
        }
        return "#" + hex;
    }

    private static int darkenColor(int color, float ratio) {
        int r = (color >> 16) & 0xff;
        int g = (color >> 8) & 0xff;
        int b = color & 0xff;
        r = Math.max(0, (int)(r * (1f - ratio)));
        g = Math.max(0, (int)(g * (1f - ratio)));
        b = Math.max(0, (int)(b * (1f - ratio)));
        return (r << 16) | (g << 8) | b;
    }

    private static boolean isTextFile(String path) {
        return path.endsWith(".xml")
                || path.endsWith(".properties")
                || path.endsWith(".java")
                || path.endsWith(".py")
                || path.endsWith(".toml")
                || path.endsWith(".kt")
                || path.endsWith(".json")
                || path.endsWith(".launch")
                || path.endsWith(".css")
                || path.endsWith(".xsd")
                // A migration's comments can name the app's settings (Bastion's do).
                || path.endsWith(".sql")
                || path.endsWith(".md")
                || path.endsWith(".txt")
                || path.endsWith(".adoc")
                // A server's page templates and scripts (Bazaar's storefront)
                // name its model classes by package and the app by name.
                || path.endsWith(".html")
                || path.endsWith(".js")
                || path.endsWith(".bat")
                || path.endsWith(".cmd")
                || path.endsWith(".sh")
                // Bazaar's storefront text generator names the app in its rows.
                || path.endsWith(".py")
                || path.endsWith(".kts")
                || "mvnw".equals(path);
    }

    private static String readResourceToString(String resourcePath) throws IOException {
        try (InputStream inputStream = getResourceAsStream(resourcePath)) {
            return readToStringNoClose(inputStream);
        }
    }

    private static String readToStringNoClose(InputStream is) throws IOException {
        return StringUtil.newString(readToBytesNoClose(is));
    }

    private static byte[] readToBytesNoClose(InputStream is) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        Util.copyNoClose(is, bos, 8192);
        bos.close();
        return bos.toByteArray();
    }
}
