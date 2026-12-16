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
package com.codename1.impl.javase;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.util.Locale;

/// Runs the simulator in another language with the app's storage starting empty, without touching
/// the developer's own simulator storage. This is what an agent capturing store screenshots per
/// language needs: the app's first-run state, no saved account, and no language the app remembered
/// from an earlier session overriding the device locale.
///
/// Requested by `CN1_SIMULATOR_LOCALE` / `-Dcn1.simulator.locale` (`he`, `he_IL` or `he-IL`) and
/// `CN1_SIMULATOR_FRESH_STORAGE` / `-Dcn1.simulator.freshStorage` (`true`, `1` or `false`), which
/// defaults to true when a locale is given so a language the app saved earlier cannot override it.
/// `mvn cn1:agent -Dcn1.agent.locale=he` and `gradle cn1Agent -Pcn1.agent.locale=he` pass them on.
///
/// The simulator keeps `Storage`, `FileSystemStorage` and the databases of every app in one app
/// home, `~/.cn1` (or `cn1.app.home`), shared with every other simulator running on the machine.
/// Moving that directory aside for the run and restoring it afterwards would hand another
/// simulator's writes to this run and then delete them, so a fresh-storage run is pointed at an app
/// home of its own instead, `<home>-sandbox-<pid>`, and that directory is deleted when the run
/// exits. The developer's storage is never moved, so there is nothing to restore if the run is
/// killed; a sandbox a killed run left behind is deleted by a later run once it is a day old.
final class SimulatorSandbox {
    static final String SANDBOX_INFIX = "-sandbox-";
    static final long STALE_MILLIS = 24L * 60 * 60 * 1000;

    private SimulatorSandbox() {
    }

    /// Called from `Simulator.main` before the port is loaded, so the app home it reads is ours.
    static void apply() {
        String locale = setting("CN1_SIMULATOR_LOCALE", "cn1.simulator.locale");
        if (locale != null) {
            applyLocale(locale);
        }
        if (!freshStorage(locale, setting("CN1_SIMULATOR_FRESH_STORAGE", "cn1.simulator.freshStorage"))) {
            return;
        }
        File home = new File(System.getProperty("user.home"));
        String base = System.getProperty("cn1.app.home");
        if (base == null || base.isEmpty()) {
            base = ".cn1";
        }
        File baseDir = new File(base).isAbsolute() ? new File(base) : new File(home, base);
        deleteStale(baseDir, System.currentTimeMillis());
        final File sandbox = sandboxFor(baseDir, pid());
        deleteTree(sandbox);
        // The port resolves a relative app home against user.home by concatenation
        // (user.home + separator + name), so a relative base must stay relative.
        System.setProperty("cn1.app.home", new File(base).isAbsolute()
                ? sandbox.getAbsolutePath() : sandboxFor(new File(base), pid()).getPath());
        Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
            // The Ant build compiles this port at -source 1.7: no lambdas.
            @Override
            public void run() {
                deleteTree(sandbox);
            }
        }, "cn1-simulator-sandbox-cleanup"));
        System.out.println("[cn1] app storage starts empty in " + sandbox
                + " for this run and is deleted on exit; " + baseDir + " is not touched");
    }

    /// Whether the run starts with empty storage: as asked, or by default when a locale is set.
    static boolean freshStorage(String locale, String fresh) {
        if (fresh != null) {
            return "1".equals(fresh) || "true".equalsIgnoreCase(fresh);
        }
        return locale != null;
    }

    private static String setting(String env, String property) {
        String value = System.getProperty(property);
        if (value == null || value.trim().isEmpty()) {
            value = System.getenv(env);
        }
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }

    /// Sets the JVM default locale, which is what the port's localization manager reports as the
    /// device language.
    static Locale applyLocale(String tag) {
        // BCP 47, so a script subtag (zh-Hant-TW, sr-Latn) is a script, not a country.
        Locale locale = Locale.forLanguageTag(tag.trim().replace('_', '-'));
        if (locale.getLanguage().isEmpty()) {
            throw new IllegalArgumentException("not a language tag: " + tag + " (use he, fr-CA, zh-Hant-TW)");
        }
        Locale.setDefault(locale);
        System.setProperty("user.language", locale.getLanguage());
        if (locale.getCountry().length() > 0) {
            System.setProperty("user.country", locale.getCountry());
        }
        return locale;
    }

    static File sandboxFor(File baseDir, String pid) {
        return new File(baseDir.getParentFile(), baseDir.getName() + SANDBOX_INFIX + pid);
    }

    /// Deletes sandboxes of `baseDir` that killed runs left behind, once they are a day old. Never
    /// anything but a `<base>-sandbox-<digits>` sibling, never `baseDir` itself.
    static void deleteStale(File baseDir, long now) {
        File parent = baseDir.getParentFile();
        File[] siblings = parent == null ? null : parent.listFiles();
        if (siblings == null) {
            return;
        }
        String prefix = baseDir.getName() + SANDBOX_INFIX;
        for (File f : siblings) {
            String name = f.getName();
            if (name.startsWith(prefix) && name.length() > prefix.length()
                    && name.substring(prefix.length()).matches("[0-9]+")
                    && now - f.lastModified() > STALE_MILLIS
                    && !isAlive(name.substring(prefix.length()))) {
                deleteTree(f);
            }
        }
    }

    /// Whether the run that owns a sandbox is still going. A directory's time stamp says nothing
    /// about writes to the files inside it, so age alone would delete a long run's live storage.
    /// `ProcessHandle` is reached reflectively because this source compiles at Java 8; the
    /// simulator itself runs on 11 or newer. When it cannot be asked, the run counts as alive.
    static boolean isAlive(String pid) {
        try {
            Class<?> ph = Class.forName("java.lang.ProcessHandle");
            Object opt = ph.getMethod("of", long.class).invoke(null, Long.parseLong(pid));
            Object handle = opt.getClass().getMethod("orElse", Object.class).invoke(opt, (Object) null);
            return handle != null && Boolean.TRUE.equals(ph.getMethod("isAlive").invoke(handle));
        } catch (Exception | LinkageError e) {
            return true;
        }
    }

    private static String pid() {
        // "<pid>@<host>" on every JVM we run on; Java 8 has no ProcessHandle.
        String name = ManagementFactory.getRuntimeMXBean().getName();
        int at = name.indexOf('@');
        String pid = at > 0 ? name.substring(0, at) : name;
        return pid.matches("[0-9]+") ? pid : String.valueOf(System.nanoTime());
    }

    private static void deleteTree(File f) {
        File[] children = f.isDirectory() && !java.nio.file.Files.isSymbolicLink(f.toPath()) ? f.listFiles() : null;
        if (children != null) {
            for (File c : children) {
                deleteTree(c);
            }
        }
        if (f.exists() && !f.delete()) {
            f.deleteOnExit();
        }
    }
}
