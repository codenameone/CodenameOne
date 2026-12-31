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
package com.codename1.builders;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Local JavaScript builder backed by ParparVM's bytecode-to-JS translator.
 *
 * This is the default ParparVM-backed JavaScript pipeline used by local and
 * cloud builds.
 */
public class JavaScriptBuilder extends Executor {

    private File jsDistDir;
    private File jsOutputZip;
    private File jsDeployableArtifact;
    private File[] jsBuildArtifacts = new File[0];
    // Directory holding the JavaScript-port web assets (port.js, js/, style.css,
    // ...) for this build. Handed to the translator via the
    // -Dcodename1.javascriptport.webapp override so it bundles port.js (the
    // worker-side native bindings) even when the build runs outside a CN1
    // source checkout. Set by stageJavaScriptPort.
    private File jsPortWebApp;

    @Override
    protected String getDeviceIdCode() {
        return "\"\"";
    }

    @Override
    protected String generatePeerComponentCreationCode(String methodCallString) {
        return "PeerComponent.create(" + methodCallString + ")";
    }

    @Override
    protected String convertPeerComponentToNative(String param) {
        return "(java.awt.Component)" + param + ".getNativePeer()";
    }

    public File getJavaScriptDistDir() {
        return jsDistDir;
    }

    public File getJavaScriptOutputZip() {
        return jsOutputZip;
    }

    public File getJavaScriptDeployableArtifact() {
        return jsDeployableArtifact;
    }

    /**
     * The artifacts the translator writes BESIDE the bundle: the deployment configuration the
     * developer activates by hand, the suspension report, and the symbol map that turns the
     * minified function names in a browser profile or stack trace back into the translator's.
     *
     * <p>They are deliberately not in the bundle -- it is a web root, and the zip above unpacks
     * straight into one -- but that leaves them inside the build directory, which
     * {@code Executor.cleanup()} deletes when the build ends. A caller that wants the developer
     * to ever see them has to copy them out before then.</p>
     *
     * @return the artifacts that exist, possibly none, never null
     */
    public File[] getJavaScriptBuildArtifacts() {
        return jsBuildArtifacts.clone();
    }

    /**
     * The sidecar artifacts for {@code distDir}, by the names the translator derives from the
     * bundle directory's own name (see {@code JavascriptBundleWriter.sidecar}).
     *
     * <p>Named rather than "every sibling of the bundle" on purpose: when the rename below
     * cannot use {@code renameTo} it copies instead and leaves the original bundle sitting
     * beside the new one, and a sibling sweep would then pick up a whole second copy of the
     * application.</p>
     *
     * @param distDir the bundle directory the translator produced
     * @return the ones that exist, in a stable order
     */
    static File[] locateBuildArtifacts(File distDir) {
        File parent = distDir.getAbsoluteFile().getParentFile();
        if (parent == null) {
            return new File[0];
        }
        String prefix = distDir.getAbsoluteFile().getName() + "-";
        List<File> found = new ArrayList<File>();
        String[] names = new String[] {"cn1-security", "suspension-report.txt", "symbols.txt"};
        for (String name : names) {
            File f = new File(parent, prefix + name);
            if (f.exists()) {
                found.add(f);
            }
        }
        return found.toArray(new File[found.size()]);
    }

    @Override
    protected String hardeningPlatform(BuildRequest request) {
        return "javascript";
    }

    /**
     * The ParparVM-to-JS build unpacks parparvm-java-api.jar into the translated app (see stageJavaApi),
     * so that runtime's literals must be excluded from encryption to preserve reference equality --
     * exactly as on the native ParparVM-C targets. hardeningPlatform() is "javascript" here, which the
     * base class does not treat as ParparVM-C, so opt this builder in explicitly.
     */
    @Override
    protected boolean stagesParparVMRuntime(BuildRequest request) {
        return true;
    }

    @Override
    public boolean build(File sourceZip, BuildRequest request) throws BuildException {
        debug("Request Args: ");
        debug("-----------------");
        for (String arg : request.getArgs()) {
            debug(arg + "=" + request.getArg(arg, null));
        }
        debug("-------------------");

        try {
            File buildDir = getBuildDirectory();
            if (buildDir == null) {
                buildDir = createTmpDir();
            } else {
                buildDir.mkdirs();
            }
            tmpDir = buildDir;

            File stageClasses = new File(buildDir, "stage-classes");
            File portClasses = new File(buildDir, "port-classes");
            File translatorOut = new File(buildDir, "translator-output");
            // The staged classes are emptied first: the build directory is stable
            // across builds and unzip() only overwrites what the jar carries, so a
            // class deleted since the last build -- including a generated bootstrap
            // whose annotation was removed, which annotationFrameworksInstallSource()
            // probes this directory for -- would otherwise still be installed.
            MacOSNativeBuilder.deleteRecursively(stageClasses);
            stageClasses.mkdirs();
            portClasses.mkdirs();
            translatorOut.mkdirs();

            // Order matches the script-based JS port pipeline:
            //   1. user app (codenameone-core + java-runtime + user classes via the local-javascript jar-with-deps)
            //   2. parparvm-java-api last, so it overrides any stale java.* / com.codename1.impl.* stubs
            stageSourceJar(sourceZip, stageClasses);
            stageJavaApi(stageClasses);

            // Before the port is staged, and that is the whole point. The port's own
            // DatabaseImpl extends Database, so once it is merged into this tree every
            // application looks like a database user and nothing is ever pruned. The iOS,
            // Windows and Linux builders scan at the same point for the same reason.
            recordDatabaseUsage(stageClasses);
            // Same point and same reason: the port names every native theme, so a scan after it
            // is merged in would keep them all.
            themeReferences = JavaScriptBuildHints.scanThemeReferences(stageClasses);
            // Same point again: the port's classes would read as the application's own.
            String scannedMain = request.getPackageName() + "." + request.getMainClass();
            boolean extensionOff = JavaScriptExtension.isDisabled(request);
            ExtensionUsage extensionUsage;
            try {
                // Turned off, the companion's classes are not validated: only whether the main
                // class itself is an extension matters.
                extensionUsage = ExtensionUsage.scan(this, stageClasses, scannedMain, !extensionOff);
            } catch (IOException ex) {
                throw new BuildException("Browser extension: " + ex.getMessage(), ex);
            }
            boolean extensionApiReferenced = extensionUsage.usesBrowserExtension;
            if (extensionOff) {
                if (extensionUsage.applicationClasses.contains(scannedMain)) {
                    throw new BuildException("Browser extension: the main class extends ExtensionApplication, "
                            + "so the project is an extension, but javascript.extension=false turns the "
                            + "extension off");
                }
                // Turned off: the web application is built alone, with no second translation.
                extensionUsage = new ExtensionUsage();
            }
            String fullMainClass = request.getPackageName() + "." + request.getMainClass();
            // The main class itself extends ExtensionApplication: the project is an extension
            // and nothing else, so the one translation is the extension's.
            boolean extensionOnly = fullMainClass.equals(extensionUsage.applicationClass);
            extensionOnlyProject = extensionOnly;
            if (extensionArtifactOnly && extensionUsage.applicationClass == null
                    && !JavaScriptExtension.isWanted(request, extensionApiReferenced)) {
                // Another target asked whether there is an extension, and there is none: stop
                // before staging the port and compiling launchers. Every native macOS and iOS
                // build passes through here, nearly all of them with no extension.
                return true;
            }

            File portSources = locateJavaScriptPortSources(request);
            File portClassesStaged = stageJavaScriptPort(request, portSources, stageClasses, portClasses);

            // For every NativeInterface in the app, generate a <Interface>Impl whose
            // methods bridge to the developer's JS stub on the MAIN thread (via
            // NativeInterfaceBridge -> browser_bridge.js -> cn1_native_interfaces). The
            // launcher registers each impl with NativeLookup so create() resolves and the
            // optimizer keeps the impl (it is otherwise only reached reflectively).
            List<Class<?>> nativeInterfaces = findNativeInterfaces(stageClasses);
            List<File> generatedImpls = generateNativeInterfaceImpls(buildDir, nativeInterfaces);

            String translatorAppName = sanitizeIdentifier(request.getMainClass()) + "JavaScriptMain";
            translatingExtension = extensionOnly;
            File launcherJava = writeLauncher(buildDir, translatorAppName, request.getPackageName(), request.getMainClass(), stageClasses, nativeInterfaces, request,
                    extensionOnly ? extensionUsage.applicationSourceName : null);
            compileLauncher(launcherJava, generatedImpls, stageClasses, portClassesStaged);
            String extensionAppName = null;
            if (extensionUsage.applicationClass != null && !extensionOnly) {
                // A second launcher for the extension's own translation, beside the web
                // application's; the translator keeps only what each one's main reaches.
                extensionAppName = sanitizeIdentifier(request.getMainClass()) + "ExtensionMain";
                File extLauncher = writeLauncher(buildDir, extensionAppName, request.getPackageName(), request.getMainClass(), stageClasses, nativeInterfaces, request,
                        // Source form: a member class is Main.Addon there, not Main$Addon.
                        extensionUsage.applicationSourceName);
                compileLauncher(extLauncher, generatedImpls, stageClasses, portClassesStaged);
            }

            File parparvmCompilerJar = extractParparVMCompiler();

            if (extensionArtifactOnly) {
                return writeExtensionOnly(request, buildDir, stageClasses, parparvmCompilerJar,
                        extensionUsage, extensionApiReferenced, extensionOnly, translatorAppName,
                        extensionAppName);
            }
            if (!runByteCodeTranslator(parparvmCompilerJar, stageClasses, translatorOut, translatorAppName,
                    request.getPackageName(), request.getMainClass(), request.getVersion(), request)) {
                return false;
            }

            File distDir = locateDistDir(translatorOut, translatorAppName);
            if (distDir == null) {
                error("Translator did not produce a JS bundle under " + translatorOut, null);
                return false;
            }
            // Captured BEFORE the rename below, because the translator names these after the
            // bundle directory it wrote, and that is the name the rename replaces.
            jsBuildArtifacts = locateBuildArtifacts(distDir);
            mergeTranslatorRootResources(translatorOut, distDir);

            File finalDist = new File(translatorOut, "dist" + File.separator + request.getMainClass() + "-js");
            if (!distDir.equals(finalDist)) {
                if (finalDist.exists()) {
                    delTree(finalDist, true);
                }
                if (!distDir.renameTo(finalDist)) {
                    copyTree(distDir, finalDist);
                }
                distDir = finalDist;
            }
            jsDistDir = distDir;

            jsDeployableArtifact = JavaScriptProxyPackager.packageProxy(distDir, buildDir,
                    request.getMainClass(), request, new JavaScriptProxyPackager.Logger() {
                        public void log(String message) {
                            JavaScriptBuilder.this.log(message);
                        }
                    }, this);
            jsOutputZip = new File(buildDir, request.getMainClass() + "-js.zip");
            // Zip the dist FLAT. The bundle is meant to be unpacked directly
            // into a web root, so a "<MainClass>-js/" wrapper only forces every
            // consumer to flatten it first. (The old cloud/TeaVM bundle was flat
            // too, so this also keeps deployment scripts working across both.)
            zipDirectory(distDir, jsOutputZip, null);
            log("Wrote browser bundle to " + jsOutputZip);
            if (extensionUsage.applicationClass != null
                    || JavaScriptExtension.isWanted(request, extensionApiReferenced)) {
                File extensionBundle = null;
                if (extensionOnly) {
                    extensionBundle = distDir;
                } else if (extensionAppName != null) {
                    File extOut = new File(buildDir, "translator-extension-output");
                    extOut.mkdirs();
                    translatingExtension = true;
                    if (!runByteCodeTranslator(parparvmCompilerJar, stageClasses, extOut, extensionAppName,
                            request.getPackageName(), request.getMainClass(), request.getVersion(), request)) {
                        return false;
                    }
                    extensionBundle = locateDistDir(extOut, extensionAppName);
                    if (extensionBundle == null) {
                        error("Translator did not produce the extension's bundle under " + extOut, null);
                        return false;
                    }
                    mergeTranslatorRootResources(extOut, extensionBundle);
                }
                // The companion extension is a sidecar like the symbol map: AppBuilder copies
                // every build artifact out of the build directory before it is deleted.
                File extensionZip;
                try {
                    extensionArtifactDir = new File(buildDir, request.getMainClass() + "-extension");
                    extensionZip = JavaScriptExtension.write(this, buildDir, request.getMainClass(), request,
                            extensionUsage, extensionBundle);
                } catch (IOException ex) {
                    throw new BuildException("Browser extension: " + ex.getMessage(), ex);
                }
                File[] withExtension = Arrays.copyOf(jsBuildArtifacts, jsBuildArtifacts.length + 1);
                withExtension[jsBuildArtifacts.length] = extensionZip;
                jsBuildArtifacts = withExtension;
                log("Wrote browser extension to " + extensionZip);
            }
            return true;
        } catch (BuildException ex) {
            throw ex;
        } catch (Exception ex) {
            error("JavaScript build failed", ex);
            throw new BuildException("JavaScript build failed: " + ex.getMessage(), ex);
        }
    }

    private void stageJavaApi(File stageClasses) throws IOException {
        InputStream is = getResourceAsStream("/parparvm-java-api.jar");
        if (is == null) {
            throw new IOException("parparvm-java-api.jar is missing from the codenameone-parparvm bundle this build resolved");
        }
        try {
            unzip(is, stageClasses, stageClasses, stageClasses);
        } finally {
            is.close();
        }
    }

    private void stageSourceJar(File sourceZip, File stageClasses) throws IOException {
        if (sourceZip == null || !sourceZip.isFile()) {
            throw new IOException("Application source jar is missing: " + sourceZip);
        }
        // Another target's build (buildBrowserExtension) is handed the application's classes
        // alone, with Codename One's core as a jar of its own; a JavaScript build's source jar
        // carries both. Core goes first so the application's classes win where they overlap.
        if (extensionArtifactOnly && getCodenameOneJar() != null && getCodenameOneJar().isFile()) {
            unzip(getCodenameOneJar(), stageClasses, stageClasses, stageClasses);
        }
        unzip(sourceZip, stageClasses, stageClasses, stageClasses);
    }

    /**
     * Strip optional parts of the port webapp from the staged copy, so the
     * translator never copies them into the app's bundle.
     *
     * <p>video.js + RecordRTC (~944KB) are only ever pulled in by
     * {@code VideoJS.init()}, which {@code HTML5Implementation.captureVideo()}
     * calls behind a try/catch: without them it logs "VideoJS is not loaded,
     * using default captureVideo behaviour. Add the javascript.includeVideoJS
     * build hint..." and falls back. So the hint already described an opt-in
     * that nothing on the build side implemented -- every app paid for the
     * library whether or not it captured video. Honour the hint.
     *
     * <p>samplerate.min.js (~485KB) is unconditional dead weight: nothing
     * loads it by path. js/fontmetrics.js only probes for an already-defined
     * {@code Samplerate} global ("use libsamplerate if it is available"), and
     * no script tag, ScriptTool call or bridge ever defines one.
     */
    /**
     * True when the application references com.codename1.db, so the SQLite engine has to ship.
     * Set by {@link #recordDatabaseUsage(File)} before the port is staged, and read when the
     * port assets are pruned and when the launcher is written.
     */
    private boolean usesDatabase;

    /**
     * Records whether the application, as opposed to the framework, touches the database.
     *
     * The attribution lives in {@link Executor}: the staging tree is the application merged with
     * the framework, and Display alone references both Database and DatabaseConfig, so a scan that
     * cannot say which class made the reference reports every application as a database user and
     * ships the ~1.5MB engine to all of them.
     */
    private void recordDatabaseUsage(File stageClasses) throws IOException {
        usesDatabase = scanForDatabaseUsage(stageClasses).usesDatabase();
    }


    /**
     * Theme names the application's own classes mention, from
     * {@link JavaScriptBuildHints#scanThemeReferences(File)}; read when the port assets are pruned.
     */
    private Set<String> themeReferences = new HashSet<String>();

    private void pruneOptionalPortAssets(File webApp, BuildRequest request) {
        pruneUnusedThemes(new File(webApp, "assets"), request);
        File js = new File(webApp, "js");
        if (!js.isDirectory()) {
            return;
        }
        String includeVideoJs = request.getArg("javascript.includeVideoJS", "false");
        if (!"true".equalsIgnoreCase(includeVideoJs)) {
            File videojs = new File(js, "videojs");
            if (videojs.isDirectory()) {
                delTree(videojs, true);
                if (videojs.exists()) {
                    log("WARNING: could not delete " + videojs + "; it will ship in the bundle");
                } else {
                    debug("Omitting js/videojs (set the javascript.includeVideoJS "
                            + "build hint to bundle the video capture libraries)");
                }
            }
        }
        File samplerate = new File(js, "samplerate.min.js");
        if (samplerate.isFile() && !samplerate.delete()) {
            // Not fatal -- the bundle just carries a dead 485KB file -- but say
            // so rather than silently shipping what we claim to have pruned.
            log("WARNING: could not delete " + samplerate + "; it will ship in the bundle");
        }
        if (!usesDatabase) {
            // About 1.5MB of engine that an application which never opens a database
            // has no use for.
            String[] sqliteAssets = {"sqlite3mc.js", "sqlite3.wasm", "sqlite3-opfs-async-proxy.js"};
            for (String asset : sqliteAssets) {
                File f = new File(js, asset);
                if (f.isFile() && !f.delete()) {
                    log("WARNING: could not delete " + f + "; it will ship in the bundle");
                }
            }
            debug("Omitting the SQLite engine; this application does not use com.codename1.db");
        }
    }

    /**
     * Deletes the native themes this application cannot reach. The port bundle carries every
     * theme the runtime resolver can pick between, and the resolver's choice depends on hints
     * that are known here -- so an app that never asks for the desktop themes, or pins one, does
     * not ship the rest into its public web root.
     */
    private void pruneUnusedThemes(File assets, BuildRequest request) {
        if (!assets.isDirectory()) {
            return;
        }
        Set<String> keep = JavaScriptBuildHints.themesToShip(request, themeReferences);
        Set<String> present = new LinkedHashSet<String>();
        for (String theme : JavaScriptBuildHints.ALL_THEMES) {
            if (new File(assets, theme + ".res").isFile()) {
                present.add(theme);
            }
        }
        if (!present.containsAll(keep)) {
            // Pruning a bundle that lacks a theme the app can reach could delete the legacy pair
            // the runtime falls back to when that theme will not open; see themesToDelete.
            Set<String> missing = new LinkedHashSet<String>(keep);
            missing.removeAll(present);
            log("WARNING: the port bundle lacks the native themes " + missing + "; shipping every theme it has");
            return;
        }
        for (String theme : JavaScriptBuildHints.themesToDelete(keep, present)) {
            File f = new File(assets, theme + ".res");
            if (!f.delete()) {
                log("WARNING: could not delete " + f + "; it will ship in the bundle");
            }
        }
        debug("Native themes shipped: " + keep);
    }

    /**
     * Copies the native themes from the checkout's {@code Themes/} directory into a source-built
     * port's assets, the way maven/parparvm assembles {@code JavaScriptPort.jar}. The webapp in
     * the tree carries only the committed legacy themes -- the modern and desktop ones are
     * gitignored build outputs -- so without this a source build pruned to "the themes the app
     * can reach" was left with none of them.
     */
    private void stageCanonicalThemes(File portSources, File assets) {
        File dir = portSources;
        for (int i = 0; i < 8 && dir != null; i++) {
            File themes = new File(dir, "Themes");
            if (new File(themes, "iOS7Theme.res").isFile()) {
                assets.mkdirs();
                for (String theme : JavaScriptBuildHints.ALL_THEMES) {
                    File src = new File(themes, theme + ".res");
                    if (src.isFile()) {
                        try {
                            Files.copy(src.toPath(), new File(assets, theme + ".res").toPath(),
                                    StandardCopyOption.REPLACE_EXISTING);
                        } catch (IOException ex) {
                            log("WARNING: could not stage " + src + ": " + ex.getMessage());
                        }
                    }
                }
                return;
            }
            dir = dir.getParentFile();
        }
    }

    private File locateJavaScriptPortSources(BuildRequest request) {
        String explicit = request.getArg("javascript.portSources", null);
        if (explicit != null && explicit.trim().length() > 0) {
            File f = new File(explicit);
            if (f.isDirectory()) return f;
            log("javascript.portSources is set to " + explicit + " but the directory does not exist; falling back to auto-detection");
        }
        // Walk up the build directory and the current working directory looking for
        // a checked-out cn1 repo. The JS port lives at Ports/JavaScriptPort/src/main/java.
        List<File> roots = new ArrayList<File>();
        if (getBuildDirectory() != null) roots.add(getBuildDirectory());
        roots.add(new File(System.getProperty("user.dir")));
        for (File root : roots) {
            File hit = walkForPortSources(root);
            if (hit != null) return hit;
        }
        return null;
    }

    private static File walkForPortSources(File start) {
        File cur = start;
        for (int i = 0; cur != null && i < 12; i++) {
            File candidate = new File(cur, "Ports" + File.separator + "JavaScriptPort"
                    + File.separator + "src" + File.separator + "main" + File.separator + "java");
            if (candidate.isDirectory()) return candidate;
            cur = cur.getParentFile();
        }
        return null;
    }

    private File stageJavaScriptPort(BuildRequest request, File portSources, File stageClasses, File portClasses)
            throws Exception {
        // Recompute per build: a reused builder instance must not carry a
        // previous target's webapp path when this one has none.
        jsPortWebApp = null;
        // Prefer a pre-built JavaScriptPort.jar bundled as a plugin resource.
        InputStream bundled = getResourceAsStream("/JavaScriptPort.jar");
        if (bundled != null) {
            try {
                File jar = File.createTempFile("JavaScriptPort", ".jar");
                jar.deleteOnExit();
                FileOutputStream fos = new FileOutputStream(jar);
                try {
                    copy(bundled, fos);
                } finally {
                    fos.close();
                }
                unzip(jar, stageClasses, stageClasses, stageClasses);
                // JavaScriptPort.jar carries the port webapp under webapp/. Move it
                // OUT of the translate-input tree (stageClasses) so the translator
                // doesn't re-copy it into the bundle; it is handed to the translator
                // via -Dcodename1.javascriptport.webapp in runByteCodeTranslator.
                File stagedWebApp = new File(stageClasses, "webapp");
                if (stagedWebApp.isDirectory()) {
                    // tmpDir is this build's own work dir, so port-webapp is already
                    // build-unique; clear any stale copy before moving.
                    File dest = new File(tmpDir, "port-webapp");
                    if (dest.exists()) {
                        delTree(dest, true);
                    }
                    try {
                        Files.move(stagedWebApp.toPath(), dest.toPath());
                    } catch (IOException moveFailed) {
                        // e.g. cross-device move: fall back to copy + delete.
                        copyTree(stagedWebApp, dest);
                        delTree(stagedWebApp, true);
                    }
                    jsPortWebApp = dest;
                    pruneOptionalPortAssets(dest, request);
                }
                return stageClasses;
            } finally {
                bundled.close();
            }
        }
        if (portSources == null) {
            throw new BuildException("Cannot locate JavaScript port sources. "
                    + "Either run the build from a Codename One source checkout (so Ports/JavaScriptPort is reachable), "
                    + "or set the javascript.portSources build hint to the absolute path of "
                    + "Ports/JavaScriptPort/src/main/java");
        }
        log("Compiling JavaScript port sources from " + portSources);
        List<File> javaFiles = new ArrayList<File>();
        collectJavaFiles(portSources, javaFiles);
        if (javaFiles.isEmpty()) {
            throw new BuildException("No .java files found under " + portSources);
        }
        File sourceList = new File(tmpDir, "javascript-port-sources.txt");
        PrintWriter sw = new PrintWriter(new OutputStreamWriter(new FileOutputStream(sourceList), StandardCharsets.UTF_8));
        try {
            for (File f : javaFiles) {
                String name = f.getName();
                if ("Stub.java".equals(name)) continue;
                sw.println(f.getAbsolutePath());
            }
        } finally {
            sw.close();
        }
        portClasses.mkdirs();
        String javac = resolveJavac();
        boolean ok = exec(tmpDir, -1, javac, "-source", "8", "-target", "8",
                "-cp", stageClasses.getAbsolutePath(),
                "-d", portClasses.getAbsolutePath(),
                "@" + sourceList.getAbsolutePath());
        if (!ok) {
            throw new BuildException("Failed to compile JavaScript port sources");
        }
        copyTree(portClasses, stageClasses);
        // Source-checkout build: the webapp sits next to the sources at src/main/webapp
        // (portSources is src/main/java). Copied into this build's work directory before it is
        // used, rather than pointed at in place: pruning is a delete, and the directory here
        // belongs to somebody's checkout of this repository -- a build that never opens a
        // database would otherwise remove sqlite3.wasm from their working tree. The bundled path
        // moves its webapp out of the jar for the same reason and prunes the copy.
        File srcWebApp = new File(portSources.getParentFile(), "webapp");
        if (srcWebApp.isDirectory()) {
            File dest = new File(tmpDir, "port-webapp");
            if (dest.exists()) {
                delTree(dest, true);
            }
            copyTree(srcWebApp, dest);
            jsPortWebApp = dest;
            stageCanonicalThemes(portSources, new File(dest, "assets"));
            pruneOptionalPortAssets(dest, request);
        }
        return stageClasses;
    }

    private static void collectJavaFiles(File dir, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File f : children) {
            if (f.isDirectory()) {
                collectJavaFiles(f, out);
            } else if (f.getName().endsWith(".java")) {
                out.add(f);
            }
        }
    }

    private String resolveJavac() {
        String javaHome = System.getProperty("java.home");
        if (javaHome != null) {
            File j = new File(javaHome, "bin" + File.separator + (is_windows ? "javac.exe" : "javac"));
            if (j.canExecute()) return j.getAbsolutePath();
            // JDK is sometimes at java.home/.. on older JREs
            File j2 = new File(new File(javaHome).getParentFile(), "bin" + File.separator + (is_windows ? "javac.exe" : "javac"));
            if (j2.canExecute()) return j2.getAbsolutePath();
        }
        return "javac";
    }

    private File writeLauncher(File workDir, String launcherName, String packageName, String mainClass, File stageClasses,
                               List<Class<?>> nativeInterfaces, BuildRequest request, String extensionClass) throws IOException {
        // If the build-time SVG transcoder generated com.codename1.generated.svg.SVGRegistry
        // for this app, register the transcoded SVGs at startup -- the JS-port analogue of
        // JavaSEPort.init's reflective installGlobal(). A DIRECT call (not reflection) is
        // used so ParparVM's dead-code elimination keeps installGlobal reachable; it is
        // emitted ONLY when the class exists so apps without SVGs still compile.
        boolean hasGeneratedSvg = stageClasses != null
                && new File(stageClasses, "com/codename1/generated/svg/SVGRegistry.class").exists();
        File f = new File(workDir, launcherName + ".java");
        PrintWriter pw = new PrintWriter(new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8));
        try {
            pw.println("import com.codename1.impl.html5.ParparVMBootstrap;");
            pw.println("import com.codename1.ui.Display;");
            if (extensionClass == null) {
                pw.println("import " + packageName + "." + mainClass + ";");
            }
            pw.println();
            pw.println("public final class " + launcherName + " {");
            pw.println("    public static void main(String[] args) {");
            if (hasGeneratedSvg) {
                pw.println("        com.codename1.generated.svg.SVGRegistry.installGlobal();");
            }
            // Register the generated native interface implementations. The DIRECT
            // class references (not reflection) also keep the optimizer from culling
            // the *Impl classes, which are otherwise reached only via NativeLookup.
            if (nativeInterfaces != null) {
                for (Class<?> iface : nativeInterfaces) {
                    String ifaceName = iface.getName();
                    pw.println("        com.codename1.system.NativeLookup.register("
                            + ifaceName + ".class, " + ifaceName + "Impl.class);");
                }
            }
            // Before the bootstrap, so the switch is in force by the time anything opens a
            // database. Display does not exist yet here, hence the static call.
            pw.print(databaseLegacyStubCall(request, usesDatabase,
                    coreHasLegacySwitch(stageClasses)));
            // Stamp the hardening metadata after Display.init but BEFORE the lifecycle's init/start,
            // so Hardening.isHardened() and any crash raised during startup already carry the mapping
            // id / level (parity with iOS and Android). bootstrap(lifecycle, afterInit) invokes the
            // runnable at exactly that point; a post-bootstrap stamp would miss startup because
            // bootstrap runs init/start inline. hardeningRuntimeProperties emits
            // Display.getInstance().setProperty(...) lines.
            // The generated @Route dispatcher and annotation-framework bootstraps
            // (@Mapped, @Bindable, @Entity, the REST/gRPC/GraphQL clients, intents,
            // @OpenTelemetry), before Display.init as every other port's stub does.
            // Without these lines each of those features compiled into the web build
            // and silently did nothing. Direct references, so the translator keeps
            // the generated classes.
            pw.print(routeDispatcherInstallSource(stageClasses, "        "));
            pw.print(annotationFrameworksInstallSource(stageClasses, "        "));
            if (extensionClass != null) {
                // The hints of appProperties, before the launch: the background has no display to
                // run the callback below, and reads them in onStartup.
                // The few that need the platform are written with the page's, below.
                pw.print(AppPropertyHints.stubProperties(request, true, false));
                // An ExtensionApplication: the background never boots the display, and each
                // page boots it with a lifecycle that shows the page's form.
                pw.println("        com.codename1.impl.html5.ExtensionLauncher.launch(new " + extensionClass + "(), new Runnable() {");
            } else {
                pw.println("        ParparVMBootstrap.bootstrap(new " + mainClass + "(), new Runnable() {");
            }
            pw.println("            public void run() {");
            pw.print(hardeningRuntimeProperties(request));
            // The commerce switch, endpoint and signing key, which CommerceManager reads
            // through Display.getProperty and nothing else puts there.
            pw.print(CommerceBuildHints.stubProperties(request));
            // Hints the application lists in appProperties (AppPropertyHints).
            pw.print(AppPropertyHints.stubProperties(request, extensionClass == null, true));
            // The theme, title-bar and text-selection hints, read by the port through
            // Display.getProperty. The native theme is installed from the lifecycle's init,
            // which runs after this.
            pw.print(JavaScriptBuildHints.launcherProperties(request));
            pw.println("            }");
            pw.println("        });");
            pw.println("    }");
            pw.println("}");
        } finally {
            pw.close();
        }
        return f;
    }

    private void compileLauncher(File launcherJava, List<File> generatedImpls, File stageClasses, File portClasses) throws Exception {
        String javac = resolveJavac();
        List<String> cmd = new ArrayList<String>();
        cmd.add(javac);
        cmd.add("-source"); cmd.add("8");
        cmd.add("-target"); cmd.add("8");
        cmd.add("-cp"); cmd.add(stageClasses.getAbsolutePath() + File.pathSeparator + portClasses.getAbsolutePath());
        cmd.add("-d"); cmd.add(stageClasses.getAbsolutePath());
        cmd.add(launcherJava.getAbsolutePath());
        if (generatedImpls != null) {
            for (File impl : generatedImpls) {
                cmd.add(impl.getAbsolutePath());
            }
        }
        boolean ok = exec(tmpDir, -1, cmd.toArray(new String[cmd.size()]));
        if (!ok) {
            throw new BuildException("Failed to compile JavaScript launcher / native interface impl classes");
        }
    }

    // ----- Native interface binding --------------------------------------------------
    // Scans the staged app classes for com.codename1.system.NativeInterface subtypes and
    // generates, per interface, a <Interface>Impl whose methods delegate to
    // NativeInterfaceBridge.call* (a HOST_HOOK native). At runtime those calls suspend the
    // worker and run the developer's JS stub (cn1_native_interfaces[...][method_]) on the
    // MAIN thread, then resume the worker with the result. Mirrors the cloud builder's
    // JSStubGenerator + NativeLookup.register flow, adapted to the worker/host-call model.

    private List<Class<?>> findNativeInterfaces(File stageClasses) {
        List<Class<?>> result = new ArrayList<Class<?>>();
        URLClassLoader loader = null;
        try {
            loader = new URLClassLoader(new URL[]{ stageClasses.toURI().toURL() },
                    JavaScriptBuilder.class.getClassLoader());
            Class<?> niClass;
            try {
                niClass = loader.loadClass("com.codename1.system.NativeInterface");
            } catch (Throwable t) {
                log("com.codename1.system.NativeInterface not on the classpath; no native interfaces to bind");
                return result;
            }
            List<File> classFiles = new ArrayList<File>();
            collectClassFiles(stageClasses, classFiles);
            for (File cf : classFiles) {
                // Cheap pre-filter: only classes whose bytes mention the marker interface
                // are candidates (native interfaces extend it directly). Avoids loading the
                // thousands of unrelated core/runtime classes.
                byte[] bytes;
                try {
                    bytes = java.nio.file.Files.readAllBytes(cf.toPath());
                } catch (Throwable t) {
                    continue;
                }
                if (!new String(bytes, StandardCharsets.ISO_8859_1).contains("com/codename1/system/NativeInterface")) {
                    continue;
                }
                String cn = classNameFor(stageClasses, cf);
                if (cn == null) {
                    continue;
                }
                try {
                    Class<?> c = loader.loadClass(cn);
                    if (c.isInterface() && !c.equals(niClass) && niClass.isAssignableFrom(c)) {
                        result.add(c);
                        log("Found native interface: " + c.getName());
                    }
                } catch (Throwable ignore) {
                    // class not loadable in isolation (missing deps) -- not a native interface we can bind
                }
            }
        } catch (Throwable t) {
            log("Failed scanning for native interfaces: " + t);
        } finally {
            if (loader != null) {
                try {
                    loader.close();
                } catch (Throwable ignore) {
                }
            }
        }
        return result;
    }

    private static void collectClassFiles(File dir, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File f : children) {
            if (f.isDirectory()) {
                collectClassFiles(f, out);
            } else if (f.getName().endsWith(".class") && f.getName().indexOf('$') < 0) {
                out.add(f);
            }
        }
    }

    private static String classNameFor(File root, File classFile) {
        String rootPath = root.getAbsolutePath();
        String filePath = classFile.getAbsolutePath();
        if (!filePath.startsWith(rootPath)) {
            return null;
        }
        String rel = filePath.substring(rootPath.length());
        if (rel.startsWith(File.separator)) {
            rel = rel.substring(1);
        }
        if (!rel.endsWith(".class")) {
            return null;
        }
        rel = rel.substring(0, rel.length() - ".class".length());
        return rel.replace(File.separatorChar, '.').replace('/', '.');
    }

    private List<File> generateNativeInterfaceImpls(File buildDir, List<Class<?>> nativeInterfaces) throws IOException {
        List<File> generated = new ArrayList<File>();
        if (nativeInterfaces == null || nativeInterfaces.isEmpty()) {
            return generated;
        }
        File genDir = new File(buildDir, "generated-native-impls");
        genDir.mkdirs();
        for (Class<?> iface : nativeInterfaces) {
            File jf = writeNativeInterfaceImpl(genDir, iface);
            if (jf != null) {
                generated.add(jf);
            }
        }
        return generated;
    }

    private File writeNativeInterfaceImpl(File genDir, Class<?> iface) throws IOException {
        String pkg = iface.getPackage() != null ? iface.getPackage().getName() : "";
        String simpleImpl = iface.getSimpleName() + "Impl";

        File pkgDir = pkg.isEmpty() ? genDir : new File(genDir, pkg.replace('.', File.separatorChar));
        pkgDir.mkdirs();
        File out = new File(pkgDir, simpleImpl + ".java");

        PrintWriter pw = new PrintWriter(new OutputStreamWriter(new FileOutputStream(out), StandardCharsets.UTF_8));
        try {
            pw.print(nativeInterfaceImplSource(iface));
        } finally {
            pw.close();
        }
        return out;
    }

    /**
     * Java source of the generated {@code <Interface>Impl} that binds every method of
     * {@code iface} to the host bridge. Package visible so the binding contract can be
     * asserted without running a build.
     */
    static String nativeInterfaceImplSource(Class<?> iface) {
        String pkg = iface.getPackage() != null ? iface.getPackage().getName() : "";
        String simpleImpl = iface.getSimpleName() + "Impl";
        String registryKey = iface.getName().replace('.', '_');

        StringBuilder sb = new StringBuilder();
        if (!pkg.isEmpty()) {
            sb.append("package ").append(pkg).append(";\n\n");
        }
        sb.append("public class ").append(simpleImpl)
                .append(" implements ").append(iface.getName()).append(" {\n");
        sb.append("    private static final String __NI = \"").append(registryKey).append("\";\n\n");

        for (Method m : iface.getMethods()) {
            if (Modifier.isStatic(m.getModifiers())) {
                continue;
            }
            appendNativeInterfaceImplMethod(sb, m);
        }
        sb.append("}\n");
        return sb.toString();
    }

    /**
     * {@code isSupported()} is the contract's own "is this available here?" question, so it
     * must answer rather than throw. An Impl is generated and registered for EVERY native
     * interface in the app, so {@code NativeLookup.create()} never returns null on this port
     * and {@code isSupported()} is the only signal the developer has. Without the guard, an
     * app whose bundle carries no JS implementation for the interface got the bridge's
     * "No native interface implementation registered for ..." rejection thrown straight
     * through the standard {@code create(X.class) != null && x.isSupported()} check.
     */
    private static boolean isSupportedQuery(Method m) {
        return "isSupported".equals(m.getName())
                && m.getParameterTypes().length == 0
                && m.getReturnType() == boolean.class;
    }

    private static void appendNativeInterfaceImplMethod(StringBuilder sb, Method m) {
        Class<?>[] params = m.getParameterTypes();
        Class<?> ret = m.getReturnType();
        String methodKey = nativeInterfaceMethodKey(m);

        if (isSupportedQuery(m)) {
            sb.append("    public boolean isSupported() {\n");
            sb.append("        try {\n");
            sb.append("            return com.codename1.impl.platform.js.NativeInterfaceBridge.callBoolean(__NI, \"")
                    .append(methodKey).append("\", new Object[0]);\n");
            sb.append("        } catch (Throwable __t) {\n");
            sb.append("            return false;\n");
            sb.append("        }\n");
            sb.append("    }\n\n");
            return;
        }

        sb.append("    public ").append(ret.getCanonicalName()).append(" ").append(m.getName()).append("(");
        for (int i = 0; i < params.length; i++) {
            if (i > 0) sb.append(", ");
            sb.append(params[i].getCanonicalName()).append(" p").append(i);
        }
        sb.append(") {\n");

        // Build the boxed argument array.
        StringBuilder args = new StringBuilder();
        if (params.length == 0) {
            args.append("new Object[0]");
        } else {
            args.append("new Object[]{ ");
            for (int i = 0; i < params.length; i++) {
                if (i > 0) args.append(", ");
                args.append(boxArgExpression(params[i], "p" + i));
            }
            args.append(" }");
        }

        String call = "com.codename1.impl.platform.js.NativeInterfaceBridge.";
        String invokeArgs = "__NI, \"" + methodKey + "\", " + args.toString();

        if (ret == void.class) {
            sb.append("        ").append(call).append("callVoid(").append(invokeArgs).append(");\n");
        } else if (ret == boolean.class) {
            sb.append("        return ").append(call).append("callBoolean(").append(invokeArgs).append(");\n");
        } else if (ret == int.class) {
            sb.append("        return ").append(call).append("callInt(").append(invokeArgs).append(");\n");
        } else if (ret == long.class) {
            sb.append("        return ").append(call).append("callLong(").append(invokeArgs).append(");\n");
        } else if (ret == double.class) {
            sb.append("        return ").append(call).append("callDouble(").append(invokeArgs).append(");\n");
        } else if (ret == float.class) {
            sb.append("        return ").append(call).append("callFloat(").append(invokeArgs).append(");\n");
        } else if (ret == byte.class) {
            sb.append("        return ").append(call).append("callByte(").append(invokeArgs).append(");\n");
        } else if (ret == short.class) {
            sb.append("        return ").append(call).append("callShort(").append(invokeArgs).append(");\n");
        } else if (ret == char.class) {
            sb.append("        return ").append(call).append("callChar(").append(invokeArgs).append(");\n");
        } else if (ret == String.class) {
            sb.append("        return ").append(call).append("callString(").append(invokeArgs).append(");\n");
        } else if (ret.isArray()) {
            // Primitive arrays + String[]: callArray builds the correctly-typed
            // Java array from the JS array the host returns (componentToken picks
            // the element type).
            sb.append("        return (").append(ret.getCanonicalName()).append(") ")
                    .append(call).append("callArray(").append(invokeArgs)
                    .append(", \"").append(arrayComponentToken(ret.getComponentType())).append("\");\n");
        } else if ("com.codename1.ui.PeerComponent".equals(ret.getName())) {
            // The stub returns a native element (delivered to the worker as a
            // host-ref); wrap it as a Codename One peer component.
            sb.append("        return com.codename1.ui.PeerComponent.create(")
                    .append(call).append("callObject(").append(invokeArgs).append("));\n");
        } else {
            sb.append("        return (").append(ret.getCanonicalName()).append(") ")
                    .append(call).append("callObject(").append(invokeArgs).append(");\n");
        }
        sb.append("    }\n\n");
    }

    private static String boxArgExpression(Class<?> type, String var) {
        // Pass a PeerComponent's underlying native element (a host-ref) to the
        // stub, not the Java peer wrapper.
        if ("com.codename1.ui.PeerComponent".equals(type.getName())) {
            return var + ".getNativePeer()";
        }
        if (type == int.class) return "Integer.valueOf(" + var + ")";
        if (type == long.class) return "Long.valueOf(" + var + ")";
        if (type == double.class) return "Double.valueOf(" + var + ")";
        if (type == float.class) return "Float.valueOf(" + var + ")";
        if (type == boolean.class) return "Boolean.valueOf(" + var + ")";
        if (type == byte.class) return "Byte.valueOf(" + var + ")";
        if (type == short.class) return "Short.valueOf(" + var + ")";
        if (type == char.class) return "Character.valueOf(" + var + ")";
        return var;
    }

    // Mirrors StubGenerator's JS stub key: methodName + "_" + ("_" + xmlvmType) per param.
    private static String nativeInterfaceMethodKey(Method m) {
        StringBuilder key = new StringBuilder(m.getName()).append("_");
        for (Class<?> p : m.getParameterTypes()) {
            if ("com.codename1.ui.PeerComponent".equals(p.getName())) {
                key.append("_com_codename1_ui_PeerComponent");
            } else {
                key.append("_").append(xmlvmTypeName(p));
            }
        }
        return key.toString();
    }

    // Runtime newArray() component-class token for an array's element type.
    private static String arrayComponentToken(Class<?> component) {
        if (component == int.class) return "JAVA_INT";
        if (component == long.class) return "JAVA_LONG";
        if (component == double.class) return "JAVA_DOUBLE";
        if (component == float.class) return "JAVA_FLOAT";
        if (component == boolean.class) return "JAVA_BOOLEAN";
        if (component == byte.class) return "JAVA_BYTE";
        if (component == short.class) return "JAVA_SHORT";
        if (component == char.class) return "JAVA_CHAR";
        if (component == String.class) return "java_lang_String";
        return component.getName().replace('.', '_');
    }

    private static String xmlvmTypeName(Class<?> type) {
        if (type.isArray()) {
            return xmlvmTypeName(type.getComponentType()) + "_1ARRAY";
        }
        if (type.isPrimitive()) {
            return type.getName();
        }
        return type.getName().replace('.', '_');
    }

    private File extractParparVMCompiler() throws BuildException {
        try {
            return getResourceAsFile("/parparvm-compiler.jar", ".jar");
        } catch (IOException ex) {
            throw new BuildException("Failed to extract parparvm-compiler.jar", ex);
        }
    }

    /**
     * Set by {@link #buildBrowserExtension}: the build produces the browser extension and
     * nothing else. The web application is not translated or packaged; only the extension's own
     * translation runs (or none, for a companion-only extension).
     */
    private boolean extensionArtifactOnly;

    /** Whether the last build's main class itself extends ExtensionApplication. */
    private boolean extensionOnlyProject;

    /** Whether the project is an extension and nothing else (its main class is the extension). */
    public boolean isExtensionOnlyProject() {
        return extensionOnlyProject;
    }

    /** The unpacked extension directory the last build wrote, or null when it wrote none. */
    private File extensionArtifactDir;

    /**
     * Produces just the browser extension of the application in {@code sourceZip}, for a build
     * of another target that embeds it: the macOS and iOS builders put it inside a Safari web
     * extension. Runs the same detection, translation and packaging as a JavaScript build, so
     * the extension is the one that build ships. Answers the unpacked extension directory, or
     * null when the application has no extension (or {@code javascript.extension=false}).
     */
    public File buildBrowserExtension(File sourceZip, BuildRequest request, File buildDir) throws BuildException {
        extensionArtifactOnly = true;
        extensionArtifactDir = null;
        setBuildDirectory(buildDir);
        if (!build(sourceZip, request)) {
            throw new BuildException("The browser extension could not be built");
        }
        return extensionArtifactDir;
    }

    /** Set while the translation being run is a browser extension's, which loads it in chunks. */
    private boolean translatingExtension;

    /**
     * The extension-only half of {@link #build}: what {@link #buildBrowserExtension} needs, with
     * no web application translated beside it.
     */
    private boolean writeExtensionOnly(BuildRequest request, File buildDir, File stageClasses,
                                       File compilerJar, ExtensionUsage usage, boolean apiReferenced,
                                       boolean extensionOnly, String translatorAppName,
                                       String extensionAppName) throws Exception {
        if (usage.applicationClass == null && !JavaScriptExtension.isWanted(request, apiReferenced)) {
            return true;
        }
        File bundle = null;
        if (usage.applicationClass != null) {
            String appName = extensionOnly ? translatorAppName : extensionAppName;
            File out = new File(buildDir, "translator-extension-output");
            MacOSNativeBuilder.deleteRecursively(out);
            out.mkdirs();
            translatingExtension = true;
            if (!runByteCodeTranslator(compilerJar, stageClasses, out, appName,
                    request.getPackageName(), request.getMainClass(), request.getVersion(), request)) {
                return false;
            }
            bundle = locateDistDir(out, appName);
            if (bundle == null) {
                error("Translator did not produce the extension's bundle under " + out, null);
                return false;
            }
            mergeTranslatorRootResources(out, bundle);
        }
        try {
            JavaScriptExtension.write(this, buildDir, request.getMainClass(), request, usage, bundle);
        } catch (IOException ex) {
            throw new BuildException("Browser extension: " + ex.getMessage(), ex);
        }
        extensionArtifactDir = new File(buildDir, request.getMainClass() + "-extension");
        return true;
    }

    private boolean runByteCodeTranslator(File compilerJar, File stageClasses, File translatorOut,
                                          String translatorAppName, String packageName, String mainClass,
                                          String version, BuildRequest pageRequest) throws Exception {
        Map<String, String> env = new HashMap<String, String>();
        log("Running ByteCodeTranslator (javascript target) for " + mainClass);
        java.util.List<String> cmd = new java.util.ArrayList<String>();
        cmd.add("java");
        // Pass through extra translator JVM options (e.g. -Dparparvm.js.*
        // size/diagnostic knobs and kill switches, or a larger -Xmx) from the
        // CN1_TRANSLATOR_OPTS environment variable. The forked JVM does
        // not inherit the Maven process's -D properties, so this is the
        // only way to reach the translator for bisection / tuning.
        java.util.List<String> extraOpts = TranslatorHeap.extraJvmOptions();
        boolean heapOverridden = TranslatorHeap.specifiesHeap(extraOpts);
        // Hand the translator the JavaScript-port webapp (port.js, js/, style.css,
        // ...) so it bundles port.js -- the worker-side native bindings that make
        // Window.current() etc. resolve. Off-repo builds can't find it via the
        // translator's own source-tree walk, so we pass the copy staged from
        // JavaScriptPort.jar. An explicit override in CN1_TRANSLATOR_OPTS wins --
        // detected by an actual -D token, not a loose substring match.
        boolean webAppOverridden = false;
        for (String opt : extraOpts) {
            // Only a -Dkey=value form actually sets the property; a bare -Dkey
            // does not, so it must NOT suppress the plugin-provided value.
            if (opt.startsWith("-Dcodename1.javascriptport.webapp=")) {
                webAppOverridden = true;
                break;
            }
        }
        if (jsPortWebApp != null && jsPortWebApp.isDirectory() && !webAppOverridden) {
            extraOpts.add("-Dcodename1.javascriptport.webapp=" + jsPortWebApp.getAbsolutePath());
        }
        // The page title and the index.html opt-outs, placed before the CN1_TRANSLATOR_OPTS
        // entries: the JVM keeps the last -D for a key, so an explicit override there wins.
        extraOpts.addAll(0, JavaScriptBuildHints.translatorOptions(pageRequest));
        if (translatingExtension) {
            extraOpts.add(0, "-Dparparvm.js.chunkBytes=" + JavaScriptExtension.CHUNK_BYTES);
        }
        // Heap sized from the machine (see TranslatorHeap); a -Xmx in
        // CN1_TRANSLATOR_OPTS still takes precedence. The old fixed 512m was
        // tuned against the sample apps and made a large app fail with
        // OutOfMemoryError mid-emit unless the developer found and set
        // CN1_TRANSLATOR_OPTS by hand (issue #5511).
        int heapMB = TranslatorHeap.maxHeapMB(512);
        if (!heapOverridden) {
            cmd.add("-Xmx" + heapMB + "m");
        }
        cmd.addAll(extraOpts);
        cmd.add("-cp");
        cmd.add(compilerJar.getAbsolutePath());
        cmd.add("com.codename1.tools.translator.ByteCodeTranslator");
        cmd.add("javascript");
        cmd.add(stageClasses.getAbsolutePath());
        cmd.add(translatorOut.getAbsolutePath());
        cmd.add(translatorAppName);
        cmd.add(packageName);
        cmd.add(mainClass);
        cmd.add(version == null ? "1.0" : version);
        cmd.add("ios");
        cmd.add("none");
        int outputMark = message.length();
        if (exec(tmpDir, env, -1, cmd.toArray(new String[0]))) {
            return true;
        }
        // Name the failure rather than leaving the build to report a bare
        // "translator failed" -- an out-of-memory death is fixable by the
        // developer, but only if we say so.
        if (!heapOverridden && TranslatorHeap.looksOutOfMemory(message.substring(outputMark))) {
            error(TranslatorHeap.outOfMemoryAdvice(heapMB, true), null);
        }
        return false;
    }

    private File locateDistDir(File translatorOut, String translatorAppName) {
        File primary = new File(translatorOut, "dist" + File.separator + translatorAppName + "-js");
        if (primary.isDirectory()) return primary;
        File distRoot = new File(translatorOut, "dist");
        if (!distRoot.isDirectory()) return null;
        File[] children = distRoot.listFiles();
        if (children == null) return null;
        for (File c : children) {
            if (c.isDirectory() && new File(c, "worker.js").isFile()) {
                return c;
            }
        }
        return null;
    }

    private void mergeTranslatorRootResources(File translatorOut, File distDir) throws IOException {
        File[] children = translatorOut.listFiles();
        if (children == null) return;
        for (File c : children) {
            if (c.getName().equals("dist")) continue;
            File target = new File(distDir, c.getName());
            if (c.isDirectory()) {
                copyTree(c, target);
            } else {
                Files.copy(c.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        // getResourceAsStream resources are fetched by the host from
        // ``assets/<name>`` FIRST (port.js mirrors getResourceAsStream's
        // assets/ rewrite), falling back to the dist root only if that
        // 404s. The translator emits these bundled resources at the dist
        // ROOT, so locally the root fallback hides the problem -- but the
        // deployed website serves the app from a path where only assets/
        // is reliably present, so the root fallback also 404s and the
        // resource read fails. Relocate the resources the app fetches at
        // runtime into assets/ so the FIRST fetch succeeds everywhere:
        //   * TrueType fonts (material-design icon font + CSS-merged theme
        //     fonts such as Initializr's Inter-*.ttf),
        //   * the Initializr generator's template archives (*.zip) and
        //     pom templates (*-pom.xml), e.g. common.zip, idea.zip,
        //     eclipse.zip, barebones-*.zip / barebones-pom.xml -- without
        //     these, clicking "Generate Project" 404s the templates and
        //     fails (previously misreported as "Browser storage is full").
        // index.html, *.js, manifest.json, *.res and the generic pom.xml
        // (maven artifact metadata, not a template) are left at the root.
        File assetsDir = new File(distDir, "assets");
        assetsDir.mkdirs();
        File[] rootFiles = distDir.listFiles();
        if (rootFiles != null) {
            for (File rf : rootFiles) {
                if (!rf.isFile()) {
                    continue;
                }
                String lower = rf.getName().toLowerCase();
                boolean relocate = lower.endsWith(".ttf")
                        || lower.endsWith(".otf")
                        || lower.endsWith(".zip")
                        || lower.endsWith("-pom.xml");
                if (relocate) {
                    File dest = new File(assetsDir, rf.getName());
                    Files.move(rf.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        // BrowserComponent.setURLHierarchy(path) loads the app's bundled HTML
        // hierarchy from ``assets/cn1html/<path>`` (HTML5Implementation
        // .setBrowserPageInHierarchy). Those files ship packed in html.tar; the
        // CN1 runtime only ever unpacks it into the in-app FileSystemStorage
        // (installTar), which the browser can't fetch over HTTP for an iframe
        // src. Unpack html.tar into assets/cn1html/ so the iframe URL resolves
        // to a real served file (same-origin) -- without this the editor iframe
        // 404s. (Leave html.tar at the root too; installTar still reads it.)
        File htmlTar = new File(distDir, "html.tar");
        if (htmlTar.isFile()) {
            extractHtmlHierarchy(htmlTar, new File(assetsDir, "cn1html"));
        }
    }

    /** Unpack html.tar into {@code destDir} (used to HTTP-serve setURLHierarchy content). */
    private void extractHtmlHierarchy(File htmlTar, File destDir) throws IOException {
        destDir.mkdirs();
        org.xeustechnologies.jtar.TarInputStream tis =
                new org.xeustechnologies.jtar.TarInputStream(new java.io.BufferedInputStream(new FileInputStream(htmlTar)));
        try {
            org.xeustechnologies.jtar.TarEntry entry;
            byte[] buf = new byte[8192];
            while ((entry = tis.getNextEntry()) != null) {
                String name = entry.getName();
                if (name == null || name.length() == 0 || name.contains("..")) {
                    continue;
                }
                File out = new File(destDir, name);
                if (entry.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null) {
                    parent.mkdirs();
                }
                FileOutputStream fos = new FileOutputStream(out);
                try {
                    int n;
                    while ((n = tis.read(buf)) != -1) {
                        fos.write(buf, 0, n);
                    }
                } finally {
                    fos.close();
                }
            }
        } finally {
            tis.close();
        }
    }

    private static void copyTree(File src, File dst) throws IOException {
        if (src.isDirectory()) {
            if (!dst.exists() && !dst.mkdirs() && !dst.isDirectory()) {
                throw new IOException("Failed to create " + dst);
            }
            String[] names = src.list();
            if (names == null) return;
            for (String name : names) {
                copyTree(new File(src, name), new File(dst, name));
            }
        } else {
            File parent = dst.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            Files.copy(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /// Zips `sourceDir`. Entries go in name order with a fixed time, so two builds of the same
    /// files are byte-identical (a store compares an extension's uploads byte for byte).
    static void zipDirectory(File sourceDir, File outZip, String rootEntryName) throws IOException {
        FileOutputStream fos = new FileOutputStream(outZip);
        try {
            ZipOutputStream zos = new ZipOutputStream(fos);
            try {
                Path base = sourceDir.toPath();
                walkAndZip(sourceDir, base, rootEntryName, zos);
            } finally {
                zos.close();
            }
        } finally {
            fos.close();
        }
    }

    private static void walkAndZip(File current, Path base, String rootEntryName, ZipOutputStream zos) throws IOException {
        if (current.isDirectory()) {
            File[] children = current.listFiles();
            if (children == null) return;
            java.util.Arrays.sort(children);
            for (File c : children) {
                walkAndZip(c, base, rootEntryName, zos);
            }
            return;
        }
        String rel = base.relativize(current.toPath()).toString().replace(File.separatorChar, '/');
        // A null/empty root means "no wrapper directory", so the zip unpacks
        // straight into a web root -- which is what a deployable bundle should
        // do. Anything else nests the whole app under one directory that every
        // consumer then has to flatten by hand.
        String entryName = (rootEntryName == null || rootEntryName.isEmpty())
                ? rel
                : rootEntryName + "/" + rel;
        ZipEntry entry = new ZipEntry(entryName);
        entry.setTime(0L);
        zos.putNextEntry(entry);
        FileInputStream fis = new FileInputStream(current);
        try {
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) > 0) {
                zos.write(buf, 0, n);
            }
        } finally {
            fis.close();
        }
        zos.closeEntry();
    }

    private static String sanitizeIdentifier(String s) {
        if (s == null || s.isEmpty()) return "AppMain";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (Character.isJavaIdentifierPart(ch)) sb.append(ch); else sb.append('_');
        }
        if (sb.length() > 0 && !Character.isJavaIdentifierStart(sb.charAt(0))) {
            sb.insert(0, '_');
        }
        return sb.toString();
    }
}
