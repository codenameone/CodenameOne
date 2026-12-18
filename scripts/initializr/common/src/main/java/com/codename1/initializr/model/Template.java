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

public enum Template {
    BAREBONES(false, "/barebones-src.zip", "/barebones-css.zip", "/barebones-pom.xml", "com.example.myapp", "MyAppName", null,
            null, new String[0]),
    // The same two libraries kotlin-pom.xml's kotlin profile declares (at the Gradle
    // Kotlin version, see GeneratorModel.KOTLIN_VERSION). The Kotlin Gradle plugin
    // itself is added to the plugins {} block by GeneratorModel.
    KOTLIN(true, "/kotlin-src.zip", "/barebones-css.zip", "/kotlin-pom.xml", "com.example.myapp", "MyAppName", null,
            null, new String[] {
                    "implementation(\"org.jetbrains.kotlin:kotlin-stdlib:" + GeneratorModel.KOTLIN_VERSION + "\")",
                    "implementation(\"org.jetbrains:annotations:13.0\")"
            }),
    // An empty app in Python: the project `cn1 new` creates (pyproject.toml and
    // src/main.py), built by the cn1 command rather than Maven or Gradle. Its
    // files are python-project.zip, derived from the CLI's own template by
    // scripts/sync-initializr-python.py.
    PYTHON(false, "/python-project.zip", null, null, "com.example.myapp", "MyAppName", null,
            "A Python project is built by the cn1 command (pip install codenameone), not by Gradle.",
            new String[0]),
    // A whole application rather than a starting point: a ride-hailing app with a
    // rider, a driver and an admin mode, and the server it talks to. It is the
    // project in scripts/wayline, which CI builds and tests; the resources named
    // here are derived from it by `scripts/sync-initializr-template.py wayline`
    // and never edited by hand.
    //
    // Its preview is a resource of its own, read when the template is chosen,
    // and not an image of the theme: the theme is loaded at start-up, so a
    // preview kept there is paid for by everyone who opens the page, whichever
    // template they pick.
    //
    // Its `shared` module is what makes it Maven only. The contract the app and
    // the server both compile against is a module of its own, and a Gradle project
    // from the Initializr is a single project with nowhere to put one.
    WAYLINE(false, "/wayline-src.zip", "/wayline-css.zip", "/wayline-pom.xml",
            "com.codenameone.examples.wayline", "Wayline", "/wayline-preview.jpg",
            "The ride-hailing template is an app, a server and the contract module they share; "
                    + "an Initializr Gradle project is a single project.",
            new String[0], "/wayline-modules.zip", "/wayline-settings.properties"),
    // The same kind of template as WAYLINE: a food-delivery app with a customer,
    // a courier, a restaurant and an admin mode, and its server. It is the project
    // in scripts/savor, and its resources come from
    // `scripts/sync-initializr-template.py savor`.
    SAVOR(false, "/savor-src.zip", "/savor-css.zip", "/savor-pom.xml",
            "com.codenameone.examples.savor", "Savor", "/savor-preview.jpg",
            "The food-delivery template is an app, a server and the contract module they share; "
                    + "an Initializr Gradle project is a single project.",
            new String[0], "/savor-modules.zip", "/savor-settings.properties"),
    // A commerce platform: a storefront, a merchant back office with a point of
    // sale and an admin console, and its server. It is the project in
    // scripts/bazaar, and its resources come from
    // `scripts/sync-initializr-template.py bazaar`.
    BAZAAR(false, "/bazaar-src.zip", "/bazaar-css.zip", "/bazaar-pom.xml",
            "com.codenameone.examples.bazaar", "Bazaar", "/bazaar-preview.jpg",
            "The commerce template is an app, a server and the contract module they share; "
                    + "an Initializr Gradle project is a single project.",
            new String[0], "/bazaar-modules.zip", "/bazaar-settings.properties"),
    // A card battler: a real-time arena, and the rules in
    // `shared`, which the app and the server both run. It is the project in
    // scripts/skirmish; its resources come from
    // `scripts/sync-initializr-template.py skirmish`. Its look is painted art, so it
    // has no colour scheme to choose.
    SKIRMISH(false, "/skirmish-src.zip", "/skirmish-css.zip", "/skirmish-pom.xml",
            "com.codenameone.examples.skirmish", "Skirmish", "/skirmish-preview.jpg",
            "The card-battle template is an app, a server and the modules they share; "
                    + "an Initializr Gradle project is a single project.",
            new String[0], "/skirmish-modules.zip", "/skirmish-settings.properties"),
    // An endless runner: deterministic rules shared by the app and the server, a
    // track editor, leaderboards the server re-simulates and live races. It is the
    // project in scripts/dash; its resources come from
    // `scripts/sync-initializr-template.py dash`. Its look is painted art, so it
    // has no colour scheme to choose.
    DASH(false, "/dash-src.zip", "/dash-css.zip", "/dash-pom.xml",
            "com.codenameone.examples.dash", "Dash", "/dash-preview.jpg",
            "The runner template is an app, a server and the modules they share; "
                    + "an Initializr Gradle project is a single project.",
            new String[0], "/dash-modules.zip", "/dash-settings.properties"),
    // A first-person team paintball shooter: deterministic rules shared by the
    // app and the server, server-authoritative matches with client prediction,
    // parties, crews and replays. It is the project in scripts/splat; its
    // resources come from `scripts/sync-initializr-template.py splat`. Like DASH,
    // its look is painted art, so it has no colour scheme to choose.
    SPLAT(false, "/splat-src.zip", "/splat-css.zip", "/splat-pom.xml",
            "com.codenameone.examples.splat", "Splat", "/splat-preview.jpg",
            "The paintball template is an app, a server and the modules they share; "
                    + "an Initializr Gradle project is a single project.",
            new String[0], "/splat-modules.zip", "/splat-settings.properties"),
    // A twin-stick arena shooter in cut paper and ink: no rules module (the server
    // holds scores to plausibility bounds instead of re-simulating them), daily
    // seeds, boards, a shop and achievements. It is the project in
    // scripts/papercut; its resources come from
    // `scripts/sync-initializr-template.py papercut`. Its look is drawn art, so it
    // has no colour scheme to choose.
    PAPERCUT(false, "/papercut-src.zip", "/papercut-css.zip", "/papercut-pom.xml",
            "com.codenameone.examples.papercut", "Papercut", "/papercut-preview.jpg",
            "The arena shooter template is an app, a server and the contract module they share; "
                    + "an Initializr Gradle project is a single project.",
            new String[0], "/papercut-modules.zip", "/papercut-settings.properties"),
    // A platformer with a level editor, AI-generated and solver-proven levels, ghosts
    // and leaderboards whose runs the server replays. It is the project in
    // scripts/ledge; its resources come from
    // `scripts/sync-initializr-template.py ledge`. Its look is drawn art, so it has
    // no colour scheme to choose.
    LEDGE(false, "/ledge-src.zip", "/ledge-css.zip", "/ledge-pom.xml",
            "com.codenameone.examples.ledge", "Ledge", "/ledge-preview.jpg",
            "The platformer template is an app, a server and the contract module they share; "
                    + "an Initializr Gradle project is a single project.",
            new String[0], "/ledge-modules.zip", "/ledge-settings.properties"),
    // A Texas Hold'em battle royale with friends for virtual coins: a 3D table, a
    // poker face trainer on the camera, a shop and private tables, with the poker
    // engine in shared so the server deals and judges every hand. It is the project
    // in scripts/tells; its resources come from
    // `scripts/sync-initializr-template.py tells`. Its look is drawn art, so it has
    // no colour scheme to choose.
    TELLS(false, "/tells-src.zip", "/tells-css.zip", "/tells-pom.xml",
            "com.codenameone.examples.tells", "Tells", "/tells-preview.jpg",
            "The poker template is an app, a server and the engine module they share; "
                    + "an Initializr Gradle project is a single project.",
            new String[0], "/tells-modules.zip", "/tells-settings.properties"),
    // The same kind of template as WAYLINE: an end-to-end encrypted messaging app
    // (chats, groups, media, calls) and its server. It is the project in
    // scripts/parley, and its resources come from
    // `scripts/sync-initializr-template.py parley`.
    PARLEY(false, "/parley-src.zip", "/parley-css.zip", "/parley-pom.xml",
            "com.codenameone.examples.parley", "Parley", "/parley-preview.jpg",
            "The messaging template is an app, a server and the contract module they share; "
                    + "an Initializr Gradle project is a single project.",
            new String[0], "/parley-modules.zip", "/parley-settings.properties"),
    // A third of the same kind: a bank with a customer and an admin mode, and its
    // server -- a ledger, transfers, cards, an exchange and the security around
    // them. It is the project in scripts/bastion, and its resources come from
    // `scripts/sync-initializr-template.py bastion`.
    BASTION(false, "/bastion-src.zip", "/bastion-css.zip", "/bastion-pom.xml",
            "com.codenameone.examples.bastion", "Bastion", "/bastion-preview.jpg",
            "The banking template is an app, a server and the contract module they share; "
                    + "an Initializr Gradle project is a single project.",
            new String[0], "/bastion-modules.zip", "/bastion-settings.properties"),
    // The same kind of template as WAYLINE: a video streaming service (catalog,
    // player, creator studio, moderation, admin) and its server. It is the
    // project in scripts/reel, and its resources come from
    // `scripts/sync-initializr-template.py reel`.
    REEL(false, "/reel-src.zip", "/reel-css.zip", "/reel-pom.xml",
            "com.codenameone.examples.reel", "Reel", "/reel-preview.jpg",
            "The streaming template is an app, a server and the contract module they share; "
                    + "an Initializr Gradle project is a single project.",
            new String[0], "/reel-modules.zip", "/reel-settings.properties"),
    // The same kind of template as WAYLINE: a fitness studio (members, trainers,
    // the front desk and the owner) and its server. It is the project in
    // scripts/pulse, and its resources come from
    // `scripts/sync-initializr-template.py pulse`.
    PULSE(false, "/pulse-src.zip", "/pulse-css.zip", "/pulse-pom.xml",
            "com.codenameone.examples.pulse", "Pulse", "/pulse-preview.jpg",
            "The fitness studio template is an app, a server and the contract module they share; "
                    + "an Initializr Gradle project is a single project.",
            new String[0], "/pulse-modules.zip", "/pulse-settings.properties"),
    // The same kind of template as WAYLINE: an appointment booking app (clients,
    // providers, the front desk and the owner) and its server. It is the project
    // in scripts/slate, and its resources come from
    // `scripts/sync-initializr-template.py slate`.
    SLATE(false, "/slate-src.zip", "/slate-css.zip", "/slate-pom.xml",
            "com.codenameone.examples.slate", "Slate", "/slate-preview.jpg",
            "The booking template is an app, a server and the contract module they share; "
                    + "an Initializr Gradle project is a single project.",
            new String[0], "/slate-modules.zip", "/slate-settings.properties"),
    // The same kind of template as WAYLINE: field service and inspections
    // (technicians and the dispatch desk) and its server, with the scheduling
    // engine in the `shared` module both halves depend on. It is the project in
    // scripts/fieldline, and its resources come from
    // `scripts/sync-initializr-template.py fieldline`.
    FIELDLINE(false, "/fieldline-src.zip", "/fieldline-css.zip", "/fieldline-pom.xml",
            "com.codenameone.examples.fieldline", "Fieldline", "/fieldline-preview.jpg",
            "The field service template is an app, a server and the module they share, "
                    + "which holds the contract and the scheduling engine; an Initializr Gradle project is a single project.",
            new String[0], "/fieldline-modules.zip", "/fieldline-settings.properties"),
    // The same kind of template as WAYLINE: language learning (learners and
    // the creators who publish courses and run live classes) and its server,
    // with the contract in the `shared` module both halves depend on. It is the
    // project in scripts/lingo, and its resources come from
    // `scripts/sync-initializr-template.py lingo`.
    LINGO(false, "/lingo-src.zip", "/lingo-css.zip", "/lingo-pom.xml",
            "com.codenameone.examples.lingo", "Lingo", "/lingo-preview.jpg",
            "The language learning template is an app, a server and the contract module they share; "
                    + "an Initializr Gradle project is a single project.",
            new String[0], "/lingo-modules.zip", "/lingo-settings.properties"),
    // The same kind of template as WAYLINE: a social network an admin composes
    // from a schema (microblog, friends feed, pin board or forum) and its
    // CDN-friendly server, with the contract in the `shared` module both halves
    // depend on. It is the project in scripts/plaza, and its resources come from
    // `scripts/sync-initializr-template.py plaza`.
    PLAZA(false, "/plaza-src.zip", "/plaza-css.zip", "/plaza-pom.xml",
            "com.codenameone.examples.plaza", "Plaza", "/plaza-preview.jpg",
            "The social network template is an app, a server and the contract module they share; "
                    + "an Initializr Gradle project is a single project.",
            new String[0], "/plaza-modules.zip", "/plaza-settings.properties"),
    // The Python editions of the full-stack templates above: the same project with the app
    // written in Python, as scripts/python-template.py assembles it from scripts/<name>.
    // Everything the edition shares with its Java template (the stylesheet, the resources,
    // `shared`, `backend`) is read from that template; what is its own is a <name>-python-src.zip
    // (the entry class and src/main/python), a pom and settings with the Python profile, and a
    // <name>-python-extra.zip (python-backend and the journey test). All four come from
    // `scripts/sync-initializr-template.py <name> --python`.
    BASTION_PYTHON(BASTION, "/bastion-python-src.zip", "/bastion-python-pom.xml", "/bastion-python-settings.properties",
            "/bastion-python-extra.zip"),
    DASH_PYTHON(DASH, "/dash-python-src.zip", "/dash-python-pom.xml", "/dash-python-settings.properties",
            "/dash-python-extra.zip"),
    FIELDLINE_PYTHON(FIELDLINE, "/fieldline-python-src.zip", "/fieldline-python-pom.xml", "/fieldline-python-settings.properties",
            "/fieldline-python-extra.zip"),
    LEDGE_PYTHON(LEDGE, "/ledge-python-src.zip", "/ledge-python-pom.xml", "/ledge-python-settings.properties",
            "/ledge-python-extra.zip"),
    LINGO_PYTHON(LINGO, "/lingo-python-src.zip", "/lingo-python-pom.xml", "/lingo-python-settings.properties",
            "/lingo-python-extra.zip"),
    PAPERCUT_PYTHON(PAPERCUT, "/papercut-python-src.zip", "/papercut-python-pom.xml", "/papercut-python-settings.properties",
            "/papercut-python-extra.zip"),
    PARLEY_PYTHON(PARLEY, "/parley-python-src.zip", "/parley-python-pom.xml", "/parley-python-settings.properties",
            "/parley-python-extra.zip"),
    PLAZA_PYTHON(PLAZA, "/plaza-python-src.zip", "/plaza-python-pom.xml", "/plaza-python-settings.properties",
            "/plaza-python-extra.zip"),
    SKIRMISH_PYTHON(SKIRMISH, "/skirmish-python-src.zip", "/skirmish-python-pom.xml", "/skirmish-python-settings.properties",
            "/skirmish-python-extra.zip"),
    SLATE_PYTHON(SLATE, "/slate-python-src.zip", "/slate-python-pom.xml", "/slate-python-settings.properties",
            "/slate-python-extra.zip"),
    TELLS_PYTHON(TELLS, "/tells-python-src.zip", "/tells-python-pom.xml", "/tells-python-settings.properties",
            "/tells-python-extra.zip");

    /// The resource holding the picture shown for a template that has no live
    /// preview, or null for one that has.
    public final String IMAGE_NAME;
    public final boolean IS_KOTLIN;
    public final String SOURCE_ZIP;
    public final String CSS;
    public final String POM_XML;
    public final String SOURCE_PACKAGE;
    public final String SOURCE_MAIN_CLASS;
    /// Why this template cannot be generated as a Gradle project, or null when it can.
    public final String GRADLE_UNSUPPORTED_REASON;
    /// Kotlin DSL lines for the `dependencies {}` block of a Gradle project's
    /// build.gradle.kts -- the Gradle form of what the template's pom declares.
    public final String[] GRADLE_DEPENDENCIES;
    /// The modules of a full-stack template, a zip laid out as the project is --
    /// `shared/...`, `backend/...` -- or null for a template that is an app alone.
    /// Its `backend/` replaces the generic server every other project gets.
    public final String MODULES_ZIP;
    /// Build hints the template's application needs on top of a plain project's
    /// `codenameone_settings.properties`, or null.
    public final String SETTINGS;
    /// For a Python edition, the Java template it is the edition of; null for every other.
    public final Template BASE;
    /// For a Python edition, a zip of the files it adds to the project root: the Python
    /// server and the journey test. Null for every other.
    public final String EXTRA_ZIP;

    Template(boolean isKotlin, String sourceZip, String css, String pomXml, String sourcePackage, String sourceMainClass,
             String imageName, String gradleUnsupportedReason, String[] gradleDependencies) {
        this(isKotlin, sourceZip, css, pomXml, sourcePackage, sourceMainClass, imageName,
                gradleUnsupportedReason, gradleDependencies, null, null);
    }

    Template(boolean isKotlin, String sourceZip, String css, String pomXml, String sourcePackage, String sourceMainClass,
             String imageName, String gradleUnsupportedReason, String[] gradleDependencies, String modulesZip, String settings) {
        IS_KOTLIN = isKotlin;
        SOURCE_ZIP = sourceZip;
        CSS = css;
        POM_XML = pomXml;
        SOURCE_PACKAGE = sourcePackage;
        SOURCE_MAIN_CLASS = sourceMainClass;
        IMAGE_NAME = imageName;
        GRADLE_UNSUPPORTED_REASON = gradleUnsupportedReason;
        GRADLE_DEPENDENCIES = gradleDependencies;
        MODULES_ZIP = modulesZip;
        SETTINGS = settings;
        BASE = null;
        EXTRA_ZIP = null;
    }

    /// A Python edition of `base`: what it shares with the Java template is the base's.
    Template(Template base, String sourceZip, String pomXml, String settings, String extraZip) {
        IS_KOTLIN = false;
        SOURCE_ZIP = sourceZip;
        CSS = base.CSS;
        POM_XML = pomXml;
        SOURCE_PACKAGE = base.SOURCE_PACKAGE;
        SOURCE_MAIN_CLASS = base.SOURCE_MAIN_CLASS;
        IMAGE_NAME = base.IMAGE_NAME;
        GRADLE_UNSUPPORTED_REASON = base.GRADLE_UNSUPPORTED_REASON;
        GRADLE_DEPENDENCIES = base.GRADLE_DEPENDENCIES;
        MODULES_ZIP = base.MODULES_ZIP;
        SETTINGS = settings;
        BASE = base;
        EXTRA_ZIP = extraZip;
    }

    /// The Java template this one is a Python edition of, or the template itself.
    public Template base() {
        return BASE == null ? this : BASE;
    }

    /// Whether this is the Python edition of a full-stack template.
    public boolean isPythonEdition() {
        return BASE != null;
    }


    /// Whether the template is an app together with its server: the project is
    /// then Maven, has the `backend` and `shared` modules, and targets Java 17.
    public boolean isFullStack() {
        return MODULES_ZIP != null;
    }

    /// Whether the developer can choose a colour scheme for the template: false for
    /// one whose look is art and not a palette its stylesheet declares.
    public boolean hasColorScheme() {
        Template t = base();
        return t != SKIRMISH && t != DASH && t != SPLAT && t != PAPERCUT && t != LEDGE
                && t != TELLS;
    }

    /// Whether the project is a Python one: `cn1 new`'s layout, no Maven or Gradle.
    public boolean isPython() {
        return this == PYTHON;
    }

    public boolean supportsGradle() {
        return GRADLE_UNSUPPORTED_REASON == null;
    }
}
