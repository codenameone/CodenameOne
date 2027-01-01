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

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

final class JavascriptBundleWriter {
    private static final String RESOURCE_ROOT = "/javascript/";

    /// The suspension analysis' report, named here because this class is what removes the copy
    /// an older build left inside the bundle.
    static final String SUSPENSION_REPORT = "suspension-report.txt";

    private JavascriptBundleWriter() {
    }

    static void write(File outputDirectory, List<ByteCodeClass> classes) throws IOException {
        writeRuntime(outputDirectory);
        writeTranslatedClasses(outputDirectory, classes);
        copyJavaScriptPortWebAppAssets(outputDirectory);
        writeWorker(outputDirectory);
        writeBrowserBridge(outputDirectory);
        writeIndex(outputDirectory);
        removeLegacyArtifacts(outputDirectory);
        JavascriptSecurityHeaders.write(outputDirectory);
        // vm_protocol.md and jso-bridge-dispatch-ids.txt are developer
        // artifacts, and this output directory becomes the app's PUBLIC web
        // root. vm_protocol.md documents the worker boundary and is checked in
        // at vm/ByteCodeTranslator/src/javascript/vm_protocol.md, so copying it
        // into every deployed app just published documentation that nobody
        // reads from there. jso-bridge-dispatch-ids.txt is a sidecar for the
        // OPT-IN dispatch-id mangler (-Dparparvm.js.manglesigs=1) and nothing
        // reads the emitted file at all. Emit both only when asked.
        if (emitDiagnostics()) {
            writeProtocol(outputDirectory);
            writeJsoBridgeManifest(outputDirectory, classes);
        }
    }

    /**
     * {@code -Dparparvm.js.diagnostics=1} (or {@code =true}) re-enables the
     * developer-only artifacts alongside the bundle. The value is parsed rather
     * than merely tested for presence, so an explicit {@code =0} / {@code
     * =false} still keeps them out of what is, for this target, a public web
     * root.
     */
    static boolean emitDiagnostics() {
        String v = System.getProperty("parparvm.js.diagnostics");
        return "1".equals(v) || "true".equalsIgnoreCase(v);
    }

    /**
     * Where an artifact that is <em>about</em> the bundle belongs: the
     * directory the bundle directory itself sits in, never inside it.
     *
     * <p>The output directory is the application's public web root -- it is
     * what gets uploaded, and what the build server zips flat for the
     * developer to unpack into one. Anything written there is published, so
     * a build report or a host configuration file put there either ships to
     * every visitor or has to be deleted by hand before every deploy. One
     * level up is the build's own {@code dist} directory, which is where the
     * person reading the report already is and which nothing uploads.</p>
     *
     * @param outputDirectory the directory the bundle is written to
     * @return the sibling directory, or the output directory itself when it
     * has no parent, which cannot happen for a real translation
     */
    static File sidecarDirectory(File outputDirectory) {
        File absolute = outputDirectory.getAbsoluteFile();
        File parent = absolute.getParentFile();
        return parent == null ? absolute : parent;
    }

    /**
     * One artifact beside the bundle, named after it.
     *
     * <p>The name carries the bundle directory's own name because the
     * sidecar directory is shared: {@code handleJavascriptOutput} puts every
     * bundle of a destination in the same {@code dist}, so two applications
     * translated into one destination coexist as {@code App1-js} and {@code
     * App2-js}. Inside the bundle a fixed name could not collide; outside it,
     * a fixed name means the second build silently overwrites the first
     * application's configuration -- and the Content-Security-Policy is
     * hashed from the page it was generated for, so the survivor would block
     * the other application's inline script. Naming each sidecar
     * {@code <bundle>-<name>} keeps them apart and sorts them next to the
     * bundle they belong to.</p>
     *
     * @param outputDirectory the directory the bundle is written to
     * @param name the artifact's name within the bundle's namespace
     * @return the path to write, beside the bundle directory
     */
    static File sidecar(File outputDirectory, String name) {
        return new File(sidecarDirectory(outputDirectory),
                outputDirectory.getAbsoluteFile().getName() + "-" + name);
    }

    /**
     * Deletes what earlier builds wrote INTO the bundle.
     *
     * <p>These artifacts used to be written to the output directory itself,
     * and {@code handleJavascriptOutput} only calls {@code mkdirs()} on an
     * existing destination -- it never cleans it. A developer who rebuilds
     * over a bundle produced before they moved therefore keeps publishing the
     * exact files moving them was meant to stop publishing, and the build
     * gives no sign of it: the new copies appear beside the bundle and look
     * right.</p>
     *
     * <p>Only the names this class and {@link JavascriptSecurityHeaders}
     * wrote are removed, and the directory only when nothing else is left in
     * it, so anything a developer put there themselves is untouched.</p>
     *
     * @param outputDirectory the directory the bundle is written to
     */
    static void removeLegacyArtifacts(File outputDirectory) {
        File report = new File(outputDirectory, SUSPENSION_REPORT);
        if (report.isFile() && !report.delete()) {
            System.out.println("Warning: could not delete stale " + report.getAbsolutePath()
                    + " -- delete it before deploying, it is not part of the application");
        }
        File legacy = new File(outputDirectory, JavascriptSecurityHeaders.DEPLOYMENT_DIRECTORY);
        if (!legacy.isDirectory()) {
            return;
        }
        String[] generated = JavascriptSecurityHeaders.generatedFiles();
        for (int iter = 0; iter < generated.length; iter++) {
            File f = new File(legacy, generated[iter]);
            if (f.isFile() && !f.delete()) {
                System.out.println("Warning: could not delete stale " + f.getAbsolutePath());
            }
        }
        // Fails, harmlessly, when the developer kept something of their own in
        // there -- which is the one case where removing the directory would be
        // the wrong thing to do anyway.
        if (!legacy.delete()) {
            System.out.println("Warning: " + legacy.getAbsolutePath() + " is not empty and was"
                    + " left in the bundle -- it is host configuration, not part of the"
                    + " application, and should not be uploaded");
        }
    }

    /**
     * Emit a sidecar manifest listing every signature-based dispatch id
     * (``cn1_s_<method>_<sig>``) that corresponds to a method declared on
     * a JSO bridge class — i.e. any class transitively assignable to
     * ``com_codename1_html5_js_JSObject``. The mangle script reads this
     * file to keep these dispatch ids unmangled, otherwise call sites
     * end up reaching ``invokeJsoBridge`` with a ``$``-prefixed mangled
     * member name and the host throws ``Missing JS member $X for host
     * receiver`` at the first DOM bridge call.
     *
     * <p>The structural-optimization landing made the translator switch
     * from per-class ``cn1_<class>_<method>_<sig>`` ids to a class-free
     * ``cn1_s_<method>_<sig>`` form for INVOKEVIRTUAL / INVOKEINTERFACE
     * call sites. The legacy form was naturally name-spaced by the
     * class portion (the mangle script uses ``cn1_<jsoClass>_*`` as
     * the exclusion key), but the new form drops the class entirely
     * and flows alongside ordinary identifiers — without a manifest
     * the mangle pass can't tell which sig-based ids belong to JSO
     * bridge interfaces.
     */
    private static void writeJsoBridgeManifest(File outputDirectory, List<ByteCodeClass> classes) throws IOException {
        Map<String, ByteCodeClass> byName = new HashMap<String, ByteCodeClass>();
        for (ByteCodeClass cls : classes) {
            byName.put(cls.getClsName(), cls);
        }
        Set<String> dispatchIds = new TreeSet<String>();
        for (ByteCodeClass cls : classes) {
            if (!isJsoBridgeClass(cls, byName)) {
                continue;
            }
            for (BytecodeMethod m : cls.getMethods()) {
                if (m.isEliminated() || m.isStatic()) {
                    continue;
                }
                String name = m.getMethodName();
                String desc = m.getSignature();
                if (name == null || desc == null) {
                    continue;
                }
                dispatchIds.add(JavascriptNameUtil.dispatchMethodIdentifier(name, desc));
            }
        }
        StringBuilder out = new StringBuilder();
        for (String id : dispatchIds) {
            out.append(id).append('\n');
        }
        Util.writeUtf8(new File(outputDirectory, "jso-bridge-dispatch-ids.txt"), out.toString());
    }

    private static boolean isJsoBridgeClass(ByteCodeClass cls, Map<String, ByteCodeClass> byName) {
        Set<String> seen = new HashSet<String>();
        Deque<ByteCodeClass> stack = new ArrayDeque<ByteCodeClass>();
        stack.push(cls);
        while (!stack.isEmpty()) {
            ByteCodeClass current = stack.pop();
            if (!seen.add(current.getClsName())) {
                continue;
            }
            if ("com_codename1_html5_js_JSObject".equals(current.getClsName())) {
                return true;
            }
            String base = current.getBaseClass();
            if (base != null) {
                ByteCodeClass baseObj = byName.get(JavascriptNameUtil.sanitizeClassName(base));
                if (baseObj != null) {
                    stack.push(baseObj);
                }
            }
            if (current.getBaseInterfaces() != null) {
                for (String iface : current.getBaseInterfaces()) {
                    ByteCodeClass ifaceObj = byName.get(JavascriptNameUtil.sanitizeClassName(iface));
                    if (ifaceObj != null) {
                        stack.push(ifaceObj);
                    }
                }
            }
        }
        return false;
    }

    private static void writeRuntime(File outputDirectory) throws IOException {
        writeResource(outputDirectory, "parparvm_runtime.js", "parparvm_runtime.js");
    }

    /**
     * Cap on how large any single emitted class-definitions file may grow
     * before we start a new chunk. Cloudflare Pages rejects uploads with any
     * individual file larger than ~25 MiB, so we stay comfortably under that
     * while keeping the chunk count small. The chunks are concatenated at
     * load time via the worker's generated importScripts list.
     */
    private static final int CLASS_CHUNK_MAX_BYTES = 20 * 1024 * 1024;

    private static void writeTranslatedClasses(File outputDirectory, List<ByteCodeClass> classes) throws IOException {
        List<ByteCodeClass> sorted = new ArrayList<ByteCodeClass>(classes);
        Collections.sort(sorted, new Comparator<ByteCodeClass>() {
            @Override
            public int compare(ByteCodeClass a, ByteCodeClass b) {
                int priorityDiff = bootstrapPriority(a) - bootstrapPriority(b);
                if (priorityDiff != 0) {
                    return priorityDiff;
                }
                return a.getClsName().compareTo(b.getClsName());
            }
        });

        // Stream class bodies into bounded chunks. We materialise every chunk
        // but the last one as translated_app_NN.js; the final chunk lands at
        // translated_app.js and carries the jvm.setMain(...) tail so that
        // call always runs after every class has been registered (writeWorker
        // imports translated_app.js last).
        // A browser extension asks for smaller chunks (parparvm.js.chunkBytes): Mozilla's add-on
        // validator refuses to parse any script over 5 MB and rejects the upload. Chunks are
        // measured before minification, which only ever shrinks them.
        int chunkMaxBytes = Integer.getInteger("parparvm.js.chunkBytes", CLASS_CHUNK_MAX_BYTES).intValue();
        if (chunkMaxBytes < 64 * 1024) {
            chunkMaxBytes = CLASS_CHUNK_MAX_BYTES;
        }
        List<StringBuilder> chunks = new ArrayList<StringBuilder>();
        StringBuilder current = new StringBuilder();
        chunks.add(current);
        JavascriptMethodGenerator.resetAllocationFunctions();
        for (ByteCodeClass cls : sorted) {
            String code = cls.generateJavascriptCode(classes);
            if (current.length() > 0 && current.length() + code.length() > chunkMaxBytes) {
                current = new StringBuilder();
                chunks.add(current);
            }
            current.append(code).append('\n');
        }

        StringBuilder tail = chunks.get(chunks.size() - 1);
        // After every class registration (this is the last chunk, and it loads last), so
        // each allocation function can capture its classDef at load; see
        // JavascriptMethodGenerator.newObjectExpression.
        JavascriptMethodGenerator.appendAllocationFunctions(tail);
        ByteCodeClass mainClass = ByteCodeClass.getMainClass();
        if (mainClass != null) {
            tail.append("jvm.setMain(\"").append(mainClass.getClsName()).append("\", \"")
                    .append(JavascriptNameUtil.methodIdentifier(mainClass.getClsName(), "main", "([Ljava/lang/String;)V"))
                    .append("\");\n");
        }

        // Lead chunks use zero-padded suffixes so writeWorker's lexicographic
        // scan of top-level *.js files imports them in the intended order
        // (they're all independent class definitions so the relative order
        // among them doesn't matter for correctness, but stable ordering
        // keeps debug output deterministic).
        // Materialise every chunk, then minify the long generated function
        // identifiers across the WHOLE bundle with one shared mapping (a function
        // defined in one chunk may be called from another). esbuild is not in the
        // pipeline, so without this the ``cn1_<pkg>_<Class>_<method>_<sig>``
        // identifiers (avg ~45 chars, the largest single contributor to bundle
        // size) ship verbatim at every definition and call site.
        java.util.List<String> chunkStrings = new java.util.ArrayList<String>(chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            // Drop each builder as it materialises. Holding the whole bundle
            // simultaneously as StringBuilders and as Strings doubles the
            // translator's peak for no benefit, and on a large app that
            // doubling is the difference between finishing and dying with
            // OutOfMemoryError (issue #5511).
            chunkStrings.add(chunks.get(i).toString());
            chunks.set(i, null);
        }
        // A reused output directory may hold leading chunks of an earlier translation with a
        // different chunk limit; writeWorker imports every translated_app_<n>.js it finds, so
        // the stale ones would load before this translation's main.
        File[] previous = outputDirectory.listFiles();
        if (previous != null) {
            for (File f : previous) {
                String n = f.getName();
                if (n.startsWith("translated_app_") && n.endsWith(".js")
                        && isDigits(n.substring(15, n.length() - 3)) && !f.delete()) {
                    throw new IOException("Cannot delete the stale chunk " + f);
                }
            }
        }
        writeSymbolMap(outputDirectory, minifyGeneratedIdentifiers(chunkStrings));
        aliasHotCn1Identifiers(chunkStrings);
        mangleDispatchIds(chunkStrings, classes);
        mangleInstanceFieldProps(chunkStrings, classes);

        // hoistStringConstants emits top-level ``const _q<alias>="..."`` string
        // aliases. The chunks are concatenated into one worker scope via
        // importScripts, so the alias namespace must be GLOBAL across chunks --
        // resetting the alias counter per chunk made two chunks each declare
        // e.g. ``const _q0O`` with different values, a SyntaxError ("redeclaration
        // of const") that only surfaced once a bundle was large enough to split
        // (the Playground). Thread one shared counter so each chunk gets a
        // disjoint alias range, exactly as a single un-split chunk would.
        int[] aliasCounter = new int[]{0};
        int leadCount = chunkStrings.size() - 1;
        for (int i = 0; i < leadCount; i++) {
            String suffix = leadCount >= 10 ? String.format("_%02d", i + 1) : String.format("_%d", i + 1);
            Util.writeUtf8(new File(outputDirectory, "translated_app" + suffix + ".js"), minifyJs(hoistStringConstants(chunkStrings.get(i), aliasCounter)));
            // Once a chunk is on disk nothing reads it again, so release it
            // rather than keeping the entire bundle resident until the last
            // write. hoistStringConstants and minifyJs each materialise another
            // copy of the chunk they are given, so this is where the emit phase
            // is at its most memory-hungry.
            chunkStrings.set(i, null);
        }
        Util.writeUtf8(new File(outputDirectory, "translated_app.js"), minifyJs(hoistStringConstants(chunkStrings.get(chunkStrings.size() - 1), aliasCounter)));
    }

    /**
     * Renames the translator's generated function identifiers
     * ({@code cn1_<pkg>_<Class>_<method>_<sig>}) to short {@code $M*} symbols,
     * consistently across every chunk. These are bundle-internal: definitions,
     * direct/static/special call sites, and method-table values. The only
     * string reference is {@code jvm.setMain("...","cn1_..._main_...")} consumed
     * via {@code global[this.mainMethod]} -- the whole-token rewrite updates that
     * string in lockstep with its definition, so dispatch still resolves.
     *
     * <p>Safe because: the renamed set is exactly the identifiers that have a
     * {@code function[*] cn1_X(} definition in the bundle (so runtime-provided
     * natives, which are bindNative'd and never defined here, keep their names);
     * virtual dispatch keys are the distinct {@code cn1_s_*} strings (not in the
     * set); field names carry no signature suffix and are never function
     * definitions; and {@code $M} is a fresh prefix the mangler never emits.
     * Kill switch: {@code -Dparparvm.js.minify.idents.off}.
     */
    private static java.util.Map<String, String> minifyGeneratedIdentifiers(java.util.List<String> chunkStrings) {
        if (System.getProperty("parparvm.js.minify.idents.off") != null) {
            return java.util.Collections.emptyMap();
        }
        com.codename1.tools.translator.regex.Pattern defPattern = com.codename1.tools.translator.regex.Pattern.compile(
                "function\\*?\\s+(cn1_[A-Za-z0-9_]+)\\s*\\(");
        java.util.TreeSet<String> defs = new java.util.TreeSet<String>();
        for (String chunk : chunkStrings) {
            com.codename1.tools.translator.regex.Matcher m = defPattern.matcher(chunk);
            while (m.find()) {
                String name = m.group(1);
                // Constructors / class initialisers are reconstructed by string at
                // runtime (global["cn1_"+className+"___INIT__"], the clinit id, etc.,
                // in parparvm_runtime.js), so renaming them would break global[]
                // resolution. Keep their conventional names.
                if (name.contains("___INIT__") || name.contains("___CLINIT__")) {
                    continue;
                }
                defs.add(name);
            }
        }
        if (defs.isEmpty()) {
            return java.util.Collections.emptyMap();
        }
        // Any cn1_ token referenced as a string literal must NOT be renamed:
        //  - in the app bundle: jvm.setMain's main method, field-list manifests;
        //  - in the runtime/port JS: bindNative([...]) override targets and any
        //    global["cn1_..."] / nativeMethods[...] lookup. The JS<->worker bridge
        //    overrides native methods by reassigning the global of that exact name
        //    (CN1 has no reflection/serialization; this naming IS the binding), so
        //    a renamed static native stub would bypass its override and return its
        //    placeholder (e.g. null) -> NPE. Scan the bundle AND the runtime sources
        //    so every bridge-resolved name keeps its canonical identifier.
        // Chunks are machine-generated (no comments / prose), so the
        // quote-state scanner is reliable there. The hand-written bridge JS
        // (port.js etc.) is NOT safe for it: apostrophes inside comments
        // desync the in-string tracker and real literals get missed -- which
        // silently un-protected bindCiFallback targets and broke the
        // screenshot runner (lambda2RunBridge:missingDispatch). Use the
        // regex-based quoted-token collector for those sources instead.
        java.util.Set<String> stringTokens = collectStringLiteralCn1Tokens(chunkStrings);
        java.util.Set<String> bridgeTokens = collectBridgeReferencedCn1Tokens();
        stringTokens.addAll(bridgeTokens);
        // installNativeBindings overrides BOTH global[name] and the CONSTRUCTED
        // global[name + "__impl"] (the static-method body) -- see parparvm_runtime.js.
        // The "__impl" variant never appears as a literal string, so add it for every
        // protected base name; otherwise a renamed static-native body bypasses its
        // override and returns its placeholder (e.g. null) -> NPE.
        java.util.Set<String> excluded = new java.util.HashSet<String>(stringTokens);
        // Open world: code translated later calls kept classes' functions by name.
        if (JavascriptOpenWorld.isEnabled()) {
            for (String d : defs) {
                if (JavascriptOpenWorld.keepsFunction(d)) {
                    excluded.add(d);
                }
            }
        }
        for (String t : stringTokens) {
            excluded.add(t + "__impl");
        }
        // Authoritative: every native method the translator emitted (the bridge's
        // override targets, by name) -- more reliable than scanning runtime JS text.
        excluded.addAll(JavascriptMethodGenerator.NATIVE_METHOD_IDENTIFIERS);
        // The runtime's bindNative fast paths call the pure-Java delegate twins
        // (getImpl/valueOfHeap/...) as BARE identifiers -- invisible to the
        // string-literal scans above -- so protect them from renaming explicitly.
        excluded.addAll(JavascriptMethodGenerator.RUNTIME_DELEGATE_IDENTIFIERS);
        // Field names the allocation functions write as bare keys: renaming is whole-token.
        excluded.addAll(JavascriptMethodGenerator.ALLOCATION_FUNCTION_KEYS);
        defs.removeAll(excluded);
        // Prefix protection: some bridge names are CONSTRUCTED at runtime by string
        // concatenation, so the full identifier never appears as a literal -- only
        // its stem does. The screenshot runner (port.js) builds
        //   "cn1_..._Cn1ssDeviceRunner_lambda_" + methodName + "_" + i + "_" + sig
        // so the scanned literal is the stem ".._lambda_" while the generated def is
        // ".._lambda_runNextTest_2_<sig>". Treat every scanned cn1_ string token as a
        // prefix and protect any def that extends it at an identifier-segment boundary
        // (the next char is '_', or the stem already ends in '_'), so the constructed
        // name still resolves after minification. Over-protecting only forgoes size;
        // under-protecting breaks a name-resolved bridge -> wedge.
        // Only class-qualified stems are eligible as prefixes. The generic
        // construction roots "cn1_" (4, completes to ___INIT__/___CLINIT__, already
        // skipped above) and "cn1_s_" (6, dispatch-ids resolved via the _qX table,
        // never a function def) are short and would over-match -- "cn1_" as a prefix
        // matches EVERY def and would disable all minification. A length floor keeps
        // those out while admitting genuine fully-qualified stems (the only real one,
        // the screenshot runner's lambda stem, is 77 chars).
        final int MIN_PREFIX_PROTECT_LEN = 16;
        if (!defs.isEmpty()) {
            // Stems come from the bridge sources only. The bundle's own cn1_ literals are
            // complete names -- jvm.setMain's main method, and above all every instance
            // field's property name in the f: lists -- and the exact-match protection above
            // covers them. Used as stems they protected every method whose name extends a
            // field's: a field ``strokeWidth`` protected ``strokeWidth_R_double`` and
            // ``strokeWidth_double``, the getter and setter a transpiled Dart property
            // always has, which left 5,211 functions of the Flutter gallery unminified.
            java.util.List<String> prefixTokens = new java.util.ArrayList<String>();
            for (String t : bridgeTokens) {
                if (t.length() >= MIN_PREFIX_PROTECT_LEN) {
                    prefixTokens.add(t);
                }
            }
            if (!prefixTokens.isEmpty()) {
                java.util.Iterator<String> it = defs.iterator();
                while (it.hasNext()) {
                    String d = it.next();
                    for (String t : prefixTokens) {
                        if (d.length() > t.length() && d.startsWith(t)
                                && (t.endsWith("_") || d.charAt(t.length()) == '_')) {
                            it.remove();
                            break;
                        }
                    }
                }
            }
        }
        if (defs.isEmpty()) {
            return java.util.Collections.emptyMap();
        }
        java.util.Map<String, String> map = new java.util.HashMap<String, String>(defs.size() * 2);
        int idx = 0;
        for (String d : defs) {
            map.put(d, shortIdentifier(idx++));
        }
        for (int i = 0; i < chunkStrings.size(); i++) {
            chunkStrings.set(i, renameTokens(chunkStrings.get(i), map));
        }
        return map;
    }


    /**
     * Writes the short names {@link #minifyGeneratedIdentifiers} gave the
     * bundle's functions, beside the bundle as {@code <bundle>-symbols.txt}.
     *
     * <p>A browser profiler and a stack trace name a function by its
     * definition, so after minification they read {@code $Mabc} instead of
     * {@code cn1_com_foo_Bar_baz_int}. One line per function -- the short
     * name, a tab, the translator's name -- lets the developer translate a
     * profile or a trace back. The other renaming passes never reach a
     * function's own name: the hot-call aliases are {@code var}s holding the
     * function object, whose name stays the {@code $M} one, and the
     * dispatch-id and field manglers rewrite strings and properties.</p>
     *
     * <p>It goes beside the bundle, never in it: the bundle is the public web
     * root, and the map is megabytes nobody but the developer reads. A build
     * that did not minify deletes the file instead, so a map left by an
     * earlier build is never read against a bundle it does not describe.</p>
     */
    private static void writeSymbolMap(File outputDirectory, java.util.Map<String, String> map) throws IOException {
        File out = sidecar(outputDirectory, "symbols.txt");
        if (map.isEmpty()) {
            if (out.exists() && !out.delete()) {
                throw new IOException("Could not delete stale symbol map " + out);
            }
            return;
        }
        java.util.TreeMap<String, String> byShort = new java.util.TreeMap<String, String>();
        for (java.util.Map.Entry<String, String> e : map.entrySet()) {
            byShort.put(e.getValue(), e.getKey());
        }
        StringBuilder sb = new StringBuilder(map.size() * 64);
        for (java.util.Map.Entry<String, String> e : byShort.entrySet()) {
            sb.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        }
        Util.writeUtf8(out, sb.toString());
    }

    /**
     * Mangles signature-based dispatch-id STRING VALUES
     * ({@code "cn1_s_<method>_<sig>"}, avg ~40 chars, ~13k occurrences /
     * ~650 KB) to short {@code "$s<n>"} strings, consistently across the
     * methods-map keys in {@code _Z({m:{...}})} class defs and every
     * call-site / hoisted-const occurrence. Dispatch is a closed world
     * inside the bundle -- {@code jvm.resolveVirtual} just matches the
     * call-site string against the map key -- so any consistent renaming
     * is sound EXCEPT where a name crosses the bundle boundary:
     *
     * <ul>
     * <li>JSO-bridge dispatch ids: {@code invokeJsoBridge} derives the
     *     host member name from the id, and the mangle sidecar manifest
     *     protects them -- excluded via the same class walk that builds
     *     {@code jso-bridge-dispatch-ids.txt};</li>
     * <li>ids referenced (or constructed by prefix) in the runtime /
     *     port.js / browser bridge sources -- bindNative targets,
     *     fallback overrides, the screenshot runner's constructed
     *     lambda ids;</li>
     * <li>dispatch ids of native methods: {@code overrideMethodMaps}
     *     reconstructs {@code "cn1_s_" + ...} from the bound name at
     *     runtime, so their map keys must keep canonical spelling.</li>
     * </ul>
     *
     * Kill switch: {@code -Dparparvm.js.manglesigs.off}.
     */
    private static void mangleDispatchIds(List<String> chunkStrings, List<ByteCodeClass> classes) {
        // OPT-IN ONLY (-Dparparvm.js.manglesigs=1): measured a mere ~22 KB
        // (the _q hoist already deduplicates these strings, so the win is
        // just shorter hoist-table values) while a missed bridge-resolved
        // id wedges the screenshot suite at boot. Not worth the fragility
        // as a default; kept for future work on the exclusion set.
        if (!"1".equals(System.getProperty("parparvm.js.manglesigs"))) {
            return;
        }
        // 1. Collect every quoted cn1_s_* literal across the chunks.
        com.codename1.tools.translator.regex.Pattern lit = com.codename1.tools.translator.regex.Pattern.compile("\"(cn1_s_[A-Za-z0-9_]+)\"");
        Map<String, Integer> counts = new HashMap<String, Integer>();
        for (String chunk : chunkStrings) {
            com.codename1.tools.translator.regex.Matcher m = lit.matcher(chunk);
            while (m.find()) {
                String id = m.group(1);
                Integer c = counts.get(id);
                counts.put(id, c == null ? 1 : c + 1);
            }
        }
        if (counts.isEmpty()) {
            return;
        }
        // 2. Exclusions.
        Set<String> excluded = new HashSet<String>();
        Map<String, ByteCodeClass> byName = new HashMap<String, ByteCodeClass>();
        for (ByteCodeClass cls : classes) {
            byName.put(cls.getClsName(), cls);
        }
        for (ByteCodeClass cls : classes) {
            boolean jso = isJsoBridgeClass(cls, byName);
            for (BytecodeMethod m : cls.getMethods()) {
                if (m.isEliminated()) {
                    continue;
                }
                String name = m.getMethodName();
                String desc = m.getSignature();
                if (name == null || desc == null) {
                    continue;
                }
                if (jso || m.isNative()) {
                    excluded.add(JavascriptNameUtil.dispatchMethodIdentifier(name, desc));
                }
            }
        }
        Set<String> bridgeTokens = collectBridgeReferencedCn1Tokens();
        List<String> bridgePrefixes = new ArrayList<String>();
        for (String t : bridgeTokens) {
            if (t.startsWith("cn1_s_")) {
                excluded.add(t);
                if (t.length() >= 10) {
                    bridgePrefixes.add(t); // runtime-constructed extensions keep canonical too
                }
            } else if (t.startsWith("cn1_")) {
                // bindNative / bindCiFallback override targets are FULL method
                // ids; overrideMethodMaps reconstructs their dispatch id at
                // runtime as "cn1_s_" + name minus the longest matching class
                // prefix. Mirror that derivation so the override's map key
                // keeps its canonical spelling.
                String stripped = t.endsWith("__impl") ? t.substring(0, t.length() - 6) : t;
                String bestClass = null;
                for (String clsName : byName.keySet()) {
                    String prefix = "cn1_" + clsName + "_";
                    if (stripped.startsWith(prefix)
                            && (bestClass == null || clsName.length() > bestClass.length())) {
                        bestClass = clsName;
                    }
                }
                if (bestClass != null) {
                    excluded.add("cn1_s_" + stripped.substring(("cn1_" + bestClass + "_").length()));
                }
            }
        }
        List<String> winners = new ArrayList<String>();
        outer:
        for (String id : counts.keySet()) {
            if (excluded.contains(id)) {
                continue;
            }
            for (String pre : bridgePrefixes) {
                if (id.length() > pre.length() && id.startsWith(pre)
                        && (pre.endsWith("_") || id.charAt(pre.length()) == '_')) {
                    continue outer;
                }
            }
            winners.add(id);
        }
        if (winners.isEmpty()) {
            return;
        }
        // Deterministic: highest total byte weight gets the shortest id.
        Collections.sort(winners, (x, y) -> {
            long sx = (long) counts.get(x) * x.length();
            long sy = (long) counts.get(y) * y.length();
            if (sx != sy) {
                return Long.compare(sy, sx);
            }
            return x.compareTo(y);
        });
        Map<String, String> map = new HashMap<String, String>(winners.size() * 2);
        int idx = 0;
        for (String w : winners) {
            map.put('"' + w + '"', "\"$s" + base26(idx++) + '"');
        }
        // 3. Rewrite quoted occurrences across every chunk in one scan.
        com.codename1.tools.translator.regex.Pattern any = com.codename1.tools.translator.regex.Pattern.compile("\"cn1_s_[A-Za-z0-9_]+\"");
        for (int i = 0; i < chunkStrings.size(); i++) {
            String chunk = chunkStrings.get(i);
            com.codename1.tools.translator.regex.Matcher m = any.matcher(chunk);
            StringBuffer sb = new StringBuffer(chunk.length());
            while (m.find()) {
                String repl = map.get(m.group());
                m.appendReplacement(sb, com.codename1.tools.translator.regex.Matcher.quoteReplacement(repl != null ? repl : m.group()));
            }
            m.appendTail(sb);
            chunkStrings.set(i, sb.toString());
        }
    }

    /** {@code $M} + base-26 (a..z, aa..) — a prefix the bytecode mangler never produces. */
    private static String shortIdentifier(int n) {
        StringBuilder sb = new StringBuilder();
        do {
            sb.insert(0, (char) ('a' + (n % 26)));
            n = n / 26 - 1;
        } while (n >= 0);
        return "$M" + sb;
    }

    /**
     * Single O(n) pass replacing each maximal identifier token present in
     * {@code map}, but NEVER inside a string/template literal -- string-referenced
     * names are excluded from {@code map} (see caller) and their string spellings
     * must be left intact. Tokens are {@code [A-Za-z0-9_$]} runs.
     */
    /**
     * Call-site aliasing for the {@code cn1_*} identifiers the renamer must
     * NOT touch (constructors / clinits resolved via {@code global["cn1_"+...]},
     * names string-referenced by the bridge, native override targets). Those
     * keep their canonical GLOBAL name -- but every in-code call site can go
     * through a short alias instead: {@code $Ja=cn1_long_name} once, then
     * {@code $Ja(...)} at each of the N call sites. At ~1.7 MB these
     * unminified tokens are the single largest bundle contributor.
     *
     * <p>Late binding is preserved: the emitted {@code __cn1Al} registry maps
     * canonical name to alias, and every code path that reassigns a
     * {@code cn1_*} global (installNativeBindings in the runtime, bindNative /
     * bindCiFallback in port.js) refreshes the alias through
     * {@code global.__cn1RefreshAlias}. Definition sites and string literals
     * keep the canonical spelling.
     *
     * <p>Kill switch: {@code -Dparparvm.js.alias.off}.
     */
    private static void aliasHotCn1Identifiers(java.util.List<String> chunkStrings) {
        if (System.getProperty("parparvm.js.alias.off") != null) {
            return;
        }
        // Bundle-defined tokens alias by direct reference (function
        // hoisting); runtime-bound names (native impls installed by the
        // bridge AFTER the app chunks load) alias via a ``global.`` read --
        // a property access cannot throw ReferenceError on a missing name,
        // and installNativeBindings refreshes the alias when the real
        // implementation lands. Aliased call sites only execute once the
        // app runs, which is strictly after bindings install.
        com.codename1.tools.translator.regex.Pattern defPattern = com.codename1.tools.translator.regex.Pattern.compile(
                "function\\*?\\s+(cn1_[A-Za-z0-9_]+)\\s*\\(");
        java.util.Set<String> defs = new java.util.HashSet<String>();
        for (String chunk : chunkStrings) {
            com.codename1.tools.translator.regex.Matcher m = defPattern.matcher(chunk);
            while (m.find()) {
                defs.add(m.group(1));
            }
        }
        // Count call-site occurrences (outside strings, not the def itself).
        java.util.Map<String, Integer> counts = new java.util.HashMap<String, Integer>();
        for (String chunk : chunkStrings) {
            countCn1CallSites(chunk, null, counts);
        }
        // Pick winners: net saving must clear the alias-table overhead.
        java.util.List<String> winners = new java.util.ArrayList<String>();
        for (java.util.Map.Entry<String, Integer> e : counts.entrySet()) {
            String t = e.getKey();
            int n = e.getValue();
            int aliasLen = 4; // estimate; actual $J + base26
            int saving = n * (t.length() - aliasLen)
                    - (2 * t.length() + 2 * aliasLen + 16); // var decl + registry entry
            if (n >= 2 && saving > 64) {
                winners.add(t);
            }
        }
        if (winners.isEmpty()) {
            return;
        }
        // Deterministic order: biggest saving first gets the shortest alias.
        java.util.Collections.sort(winners, (x, y) -> {
            long sx = (long) counts.get(x) * x.length();
            long sy = (long) counts.get(y) * y.length();
            if (sx != sy) {
                return Long.compare(sy, sx);
            }
            return x.compareTo(y);
        });
        java.util.Map<String, String> aliasMap = new java.util.LinkedHashMap<String, String>();
        int idx = 0;
        // Bisection knob: cap how many (saving-ranked) names alias.
        int aliasMax = Util.integerProperty("parparvm.js.alias.max", Integer.MAX_VALUE);
        for (String w : winners) {
            if (idx >= aliasMax) {
                break;
            }
            aliasMap.put(w, "$J" + base26(idx++));
        }
        for (int i = 0; i < chunkStrings.size(); i++) {
            chunkStrings.set(i, renameCallSites(chunkStrings.get(i), aliasMap));
        }
        StringBuilder tail = new StringBuilder();
        tail.append("\nvar __cn1Al={");
        boolean first = true;
        for (java.util.Map.Entry<String, String> e : aliasMap.entrySet()) {
            if (!first) {
                tail.append(',');
            }
            first = false;
            tail.append('"').append(e.getKey()).append("\":\"").append(e.getValue()).append('"');
        }
        tail.append("};\n");
        for (java.util.Map.Entry<String, String> e : aliasMap.entrySet()) {
            tail.append("var ").append(e.getValue()).append('=');
            if (!defs.contains(e.getKey())) {
                // runtime-bound: avoid ReferenceError on the load-time read
                tail.append("global.");
            }
            tail.append(e.getKey()).append(";\n");
        }
        int last = chunkStrings.size() - 1;
        chunkStrings.set(last, chunkStrings.get(last) + tail);
    }

    /**
     * Mangles INSTANCE-field property names ({@code cn1_<class>_<field>},
     * ~4.4k of them, ~240KB of hoist-table declarations) to short
     * {@code "$f<n>"} strings, consistently across the {@code f:[[prop,
     * desc]]} class-def entries and every {@code obj["cn1_<class>_<field>"]}
     * access site. The property NAME is an arbitrary bundle-internal
     * object key -- {@code initInstanceFields} just copies whatever string
     * the class def lists, and every access reads the same key -- so any
     * consistent renaming is sound. Static fields use a different scheme
     * ({@code _S["class"][rawName]}, not the {@code cn1_} prop form) and
     * are untouched.
     *
     * <p>Exclusions: a field the JS bridge pokes by its {@code cn1_} name
     * (caught by {@link #collectBridgeReferencedCn1Tokens()}) keeps its
     * canonical name -- the host accesses {@code obj["cn1_..."]} directly,
     * not through the bundle's renaming. Kill switch:
     * {@code -Dparparvm.js.manglefields.off}.
     *
     * <p>Runs before {@code hoistStringConstants}, so a still-hot mangled
     * name is re-aliased to {@code _qN} by the hoist pass as usual.
     */
    private static void mangleInstanceFieldProps(List<String> chunkStrings, List<ByteCodeClass> classes) {
        // OPT-IN ONLY (-Dparparvm.js.manglefields=1). Mangling instance
        // field property names is a large win (~278KB scoped to non-java_*
        // classes) but UNSAFE as a default: the runtime and port.js
        // fallback shims poke instance fields of both java_* core classes
        // AND CN1 UI classes (Component/Form/Display internals) by name
        // through paths the literal bridge-token scan cannot fully
        // capture, and a missed field fails SILENTLY (HashMap lookup
        // miss, or a wait/notify deadlock when a sync flag splits) rather
        // than with a diagnosable error. Until the host-poked field set is
        // exhaustively enumerated, keep this off by default. The java_*
        // scope exclusion below + the bridge-token exclusion catch the
        // known cases but are not proven complete.
        if (!"1".equals(System.getProperty("parparvm.js.manglefields"))) {
            return;
        }
        // Authoritative set: every instance field declared in any class,
        // as the cn1_<class>_<field> property the emitter uses.
        Set<String> props = new HashSet<String>();
        for (ByteCodeClass c : classes) {
            if (c == null || c.getClsName() == null) {
                continue;
            }
            // Exclude java_* core classes wholesale: the runtime
            // (parparvm_runtime.js) and host fast-paths access String /
            // StringBuilder / collection internals by name through paths
            // the literal bridge-token scan does not fully capture (named
            // const refs, inherited Entry fields, etc.), and a single
            // missed field corrupts e.g. HashMap lookups. CN1/app classes
            // -- which hold the vast majority of fields -- are not
            // runtime-field-coupled and remain manglable.
            String cn = c.getClsName();
            if (cn.startsWith("java_") || cn.startsWith("javax_")) {
                continue;
            }
            for (ByteCodeField f : c.getFields()) {
                if (f == null || f.isStaticField() || f.getFieldName() == null) {
                    continue;
                }
                props.add(JavascriptNameUtil.fieldProperty(c.getClsName(), f.getFieldName()));
            }
        }
        if (props.isEmpty()) {
            return;
        }
        // Exclude bridge-poked field names (host accesses them by literal
        // cn1_ key, not through this renaming).
        props.removeAll(collectBridgeReferencedCn1Tokens());
        if (props.isEmpty()) {
            return;
        }
        // Deterministic ordering for stable output across runs.
        List<String> ordered = new ArrayList<String>(props);
        Collections.sort(ordered);
        Map<String, String> map = new HashMap<String, String>(ordered.size() * 2);
        int idx = 0;
        for (String prop : ordered) {
            map.put('"' + prop + '"', "\"$f" + base26(idx++) + '"');
        }
        // Single quoted-occurrence rewrite per chunk. Field props appear
        // ONLY as quoted strings (bracket access + f: def entries), never
        // as code identifiers, so a string-literal match is exact and
        // cannot collide with method-id / class-name tokens (those carry a
        // signature suffix the field-prop set never contains).
        com.codename1.tools.translator.regex.Pattern any = com.codename1.tools.translator.regex.Pattern.compile("\"cn1_[A-Za-z0-9_]+\"");
        for (int i = 0; i < chunkStrings.size(); i++) {
            String chunk = chunkStrings.get(i);
            com.codename1.tools.translator.regex.Matcher m = any.matcher(chunk);
            StringBuffer sb = new StringBuffer(chunk.length());
            while (m.find()) {
                String repl = map.get(m.group());
                m.appendReplacement(sb, com.codename1.tools.translator.regex.Matcher.quoteReplacement(repl != null ? repl : m.group()));
            }
            m.appendTail(sb);
            chunkStrings.set(i, sb.toString());
        }
    }

    private static String base26(int n) {
        StringBuilder sb = new StringBuilder();
        n++;
        while (n > 0) {
            n--;
            sb.insert(0, (char) ('a' + (n % 26)));
            n /= 26;
        }
        return sb.toString();
    }

    /**
     * Count cn1_* tokens outside string literals, excluding definition
     * sites, property positions, and -- critically -- TOP-LEVEL statement
     * positions: the alias vars initialise in the LAST chunk's tail, so a
     * reference executed during an earlier chunk's evaluation (``_Z({...,
     * c: cn1_X___CLINIT__})`` registrations and similar) would read the
     * hoisted-but-unassigned alias as ``undefined``. Only sites inside a
     * function body (which run strictly after every chunk has evaluated)
     * may alias.
     */
    private static void countCn1CallSites(String src, java.util.Set<String> defs,
            java.util.Map<String, Integer> counts) {
        int n = src.length();
        int i = 0;
        char inString = 0;
        int functionDepth = 0;
        boolean[] braceIsFunction = new boolean[256];
        int braceDepth = 0;
        while (i < n) {
            char c = src.charAt(i);
            if (inString != 0) {
                if (c == '\\' && i + 1 < n) {
                    i += 2;
                    continue;
                }
                if (c == inString) {
                    inString = 0;
                }
                i++;
                continue;
            }
            if (c == '"' || c == '\'' || c == '`') {
                inString = c;
                i++;
                continue;
            }
            if (c == '{') {
                boolean fnBody = isFunctionBodyOpen(src, i);
                if (braceDepth < braceIsFunction.length) {
                    braceIsFunction[braceDepth] = fnBody;
                }
                braceDepth++;
                if (fnBody) {
                    functionDepth++;
                }
                i++;
                continue;
            }
            if (c == '}') {
                braceDepth--;
                if (braceDepth >= 0 && braceDepth < braceIsFunction.length && braceIsFunction[braceDepth]) {
                    functionDepth--;
                    braceIsFunction[braceDepth] = false;
                }
                i++;
                continue;
            }
            if (c == 'c' && src.startsWith("cn1_", i)
                    && (i == 0 || !isIdentChar(src.charAt(i - 1)))) {
                int j = i + 4;
                while (j < n && isIdentChar(src.charAt(j))) {
                    j++;
                }
                String token = src.substring(i, j);
                if (functionDepth > 0
                        && (defs == null || defs.contains(token)) && !isDefSite(src, i) && !isPropertyPosition(src, i, j)) {
                    Integer cur = counts.get(token);
                    counts.put(token, cur == null ? 1 : cur + 1);
                }
                i = j;
                continue;
            }
            i++;
        }
    }

    /**
     * True when the ``{`` at {@code i} opens a function BODY: the
     * preceding non-space char is the ``)`` of a parameter list whose
     * opener is preceded by ``function`` (possibly with ``*`` and a
     * name). Object literals, blocks, and control-flow braces return
     * false.
     */
    private static boolean isFunctionBodyOpen(String src, int i) {
        int k = i - 1;
        while (k >= 0 && Character.isWhitespace(src.charAt(k))) {
            k--;
        }
        if (k < 0 || src.charAt(k) != ')') {
            return false;
        }
        int depth = 0;
        // cn1-rule: BracketsByHand - the brackets are those of a parameter list of our own output, which has no
        // defaults
        while (k >= 0) {
            char d = src.charAt(k);
            if (d == ')') {
                depth++;
            } else if (d == '(') {
                depth--;
                if (depth == 0) {
                    break;
                }
            }
            k--;
        }
        k--;
        while (k >= 0 && Character.isWhitespace(src.charAt(k))) {
            k--;
        }
        // optional function name
        while (k >= 0 && isIdentChar(src.charAt(k))) {
            k--;
        }
        while (k >= 0 && Character.isWhitespace(src.charAt(k))) {
            k--;
        }
        if (k >= 0 && src.charAt(k) == '*') {
            k--;
            while (k >= 0 && Character.isWhitespace(src.charAt(k))) {
                k--;
            }
        }
        return k >= 7 && src.regionMatches(k - 7, "function", 0, 8)
                && (k == 7 || !isIdentChar(src.charAt(k - 8)));
    }

    private static boolean isIdentChar(char d) {
        return (d >= 'a' && d <= 'z') || (d >= 'A' && d <= 'Z')
                || (d >= '0' && d <= '9') || d == '_' || d == '$';
    }

    /**
     * True when the token is a member access ({@code obj.cn1_x}) or an
     * object-literal key ({@code cn1_x: ...}) -- property NAMES must keep
     * their canonical spelling; only variable references may alias.
     */
    private static boolean isPropertyPosition(String src, int i, int j) {
        int k = i - 1;
        while (k >= 0 && (src.charAt(k) == ' ' || src.charAt(k) == '\t' || src.charAt(k) == '\n')) {
            k--;
        }
        if (k >= 0 && src.charAt(k) == '.') {
            return true;
        }
        int m = j;
        while (m < src.length() && (src.charAt(m) == ' ' || src.charAt(m) == '\t')) {
            m++;
        }
        return m < src.length() && src.charAt(m) == ':';
    }

    /** True when the token starting at {@code i} is preceded by the function keyword. */
    private static boolean isDefSite(String src, int i) {
        int k = i - 1;
        while (k >= 0 && (src.charAt(k) == ' ' || src.charAt(k) == '\t' || src.charAt(k) == '\n')) {
            k--;
        }
        if (k >= 0 && src.charAt(k) == '*') {
            k--;
            while (k >= 0 && (src.charAt(k) == ' ' || src.charAt(k) == '\t')) {
                k--;
            }
        }
        return k >= 7 && src.regionMatches(k - 7, "function", 0, 8)
                && (k == 7 || !isIdentChar(src.charAt(k - 8)));
    }

    /**
     * Rewrite alias-mapped cn1_* tokens outside strings, sparing
     * definition sites, property positions, and top-level statement
     * positions (see countCn1CallSites for why top-level must keep the
     * canonical name).
     */
    private static String renameCallSites(String src, java.util.Map<String, String> aliasMap) {
        int n = src.length();
        StringBuilder out = new StringBuilder(n);
        int i = 0;
        char inString = 0;
        int functionDepth = 0;
        boolean[] braceIsFunction = new boolean[256];
        int braceDepth = 0;
        while (i < n) {
            char c = src.charAt(i);
            if (inString != 0) {
                out.append(c);
                if (c == '\\' && i + 1 < n) {
                    out.append(src.charAt(i + 1));
                    i += 2;
                    continue;
                }
                if (c == inString) {
                    inString = 0;
                }
                i++;
                continue;
            }
            if (c == '"' || c == '\'' || c == '`') {
                inString = c;
                out.append(c);
                i++;
                continue;
            }
            if (c == '{') {
                boolean fnBody = isFunctionBodyOpen(src, i);
                if (braceDepth < braceIsFunction.length) {
                    braceIsFunction[braceDepth] = fnBody;
                }
                braceDepth++;
                if (fnBody) {
                    functionDepth++;
                }
                out.append(c);
                i++;
                continue;
            }
            if (c == '}') {
                braceDepth--;
                if (braceDepth >= 0 && braceDepth < braceIsFunction.length && braceIsFunction[braceDepth]) {
                    functionDepth--;
                    braceIsFunction[braceDepth] = false;
                }
                out.append(c);
                i++;
                continue;
            }
            if (c == 'c' && src.startsWith("cn1_", i)
                    && (i == 0 || !isIdentChar(src.charAt(i - 1)))) {
                int j = i + 4;
                while (j < n && isIdentChar(src.charAt(j))) {
                    j++;
                }
                String token = src.substring(i, j);
                String alias = aliasMap.get(token);
                if (alias != null && functionDepth > 0 && !isDefSite(src, i) && !isPropertyPosition(src, i, j)) {
                    out.append(alias);
                } else {
                    out.append(token);
                }
                i = j;
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    private static String renameTokens(String src, java.util.Map<String, String> map) {
        int n = src.length();
        StringBuilder out = new StringBuilder(n);
        int i = 0;
        char inString = 0;
        while (i < n) {
            char c = src.charAt(i);
            if (inString != 0) {
                out.append(c);
                if (c == '\\' && i + 1 < n) {
                    out.append(src.charAt(i + 1));
                    i += 2;
                    continue;
                }
                if (c == inString) {
                    inString = 0;
                }
                i++;
                continue;
            }
            if (c == '"' || c == '\'' || c == '`') {
                inString = c;
                out.append(c);
                i++;
                continue;
            }
            boolean idStart = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_' || c == '$';
            if (idStart) {
                int j = i + 1;
                while (j < n) {
                    char d = src.charAt(j);
                    if ((d >= 'a' && d <= 'z') || (d >= 'A' && d <= 'Z')
                            || (d >= '0' && d <= '9') || d == '_' || d == '$') {
                        j++;
                    } else {
                        break;
                    }
                }
                String token = src.substring(i, j);
                String repl = map.get(token);
                out.append(repl != null ? repl : token);
                i = j;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /**
     * Collect every {@code cn1_*} identifier token that appears inside a string or
     * template literal across all chunks. These are names referenced by string at
     * runtime (setMain's main method, serialized field manifests, reflection), so
     * they must not be renamed in code.
     */
    private static java.util.Set<String> collectStringLiteralCn1Tokens(java.util.List<String> chunkStrings) {
        java.util.Set<String> tokens = new java.util.HashSet<String>();
        for (String src : chunkStrings) {
            int n = src.length();
            int i = 0;
            char inString = 0;
            while (i < n) {
                char c = src.charAt(i);
                if (inString != 0) {
                    if (c == '\\' && i + 1 < n) {
                        i += 2;
                        continue;
                    }
                    if (c == inString) {
                        inString = 0;
                        i++;
                        continue;
                    }
                    if (c == 'c' && src.startsWith("cn1_", i)
                            && (i == 0 || !isIdentChar(src.charAt(i - 1)))) {
                        int j = i + 4;
                        while (j < n && isIdentChar(src.charAt(j))) {
                            j++;
                        }
                        tokens.add(src.substring(i, j));
                        i = j;
                        continue;
                    }
                    i++;
                    continue;
                }
                if (c == '"' || c == '\'' || c == '`') {
                    inString = c;
                }
                i++;
            }
        }
        return tokens;
    }

    /**
     * Strips the translator's pretty-printing indentation and blank lines from the
     * emitted application JS. The translator emits one statement per line with
     * generous indentation for readability; for a deployed bundle that is ~20% dead
     * weight that the browser must still download and parse. We keep one statement
     * per line (newlines preserved) so the transform is safe regardless of ASI or
     * {@code //} comments -- only leading/trailing line whitespace and empty lines
     * are removed. Set {@code -Dparparvm.js.pretty=true} to keep the readable form
     * for debugging the generated code.
     */
    private static String minifyJs(String code) {
        if (System.getProperty("parparvm.js.pretty") != null) {
            return code;
        }
        int n = code.length();
        StringBuilder out = new StringBuilder(n);
        int i = 0;
        while (i < n) {
            int eol = code.indexOf('\n', i);
            if (eol < 0) {
                eol = n;
            }
            int start = i;
            int end = eol;
            while (start < end && code.charAt(start) <= ' ') {
                start++;
            }
            while (end > start && code.charAt(end - 1) <= ' ') {
                end--;
            }
            if (end > start) {
                out.append(code, start, end).append('\n');
            }
            i = eol + 1;
        }
        return out.toString();
    }

    /**
     * Identifier-character set used to detect hoistable string bodies.
     * A body matches if every char satisfies these rules AND length >= 4.
     * The character set deliberately excludes anything that needs JS
     * escaping ({@code \"}, {@code \\}, etc.) so a literal text-level
     * substitution of {@code "BODY"} -> alias is byte-equivalent to a
     * JS-aware rewrite -- the hoist pass cannot accidentally truncate or
     * splice an escaped string.
     */
    /// True when the double-quoted literal at {@code [open, close]} is the key of a
    /// member access -- {@code x["name"]}, {@code f()["name"]}, {@code a[0]["name"]} --
    /// and is a valid identifier, so {@code x.name} means the same. An array literal
    /// ({@code = ["name"]}, {@code (["name"]}) has no operand before the bracket.
    private static final Set<String> OPERATOR_KEYWORDS = new HashSet<String>(Arrays.asList(
            "return", "typeof", "in", "of", "case", "void", "delete", "else", "do",
            "new", "throw", "yield", "await", "instanceof"));

    private static boolean isMemberKey(String src, int open, int close) {
        if (open < 2 || close <= open + 1 || close + 1 >= src.length() || src.charAt(open - 1) != '['
                || src.charAt(close + 1) != ']') {
            return false;
        }
        char first = src.charAt(open + 1);
        if (first >= '0' && first <= '9') {
            return false;
        }
        char before = src.charAt(open - 2);
        if (before == ')' || before == ']') {
            return true;
        }
        // An identifier operand, not a number: ``1["x"]`` would become ``1.x``.
        int k = open - 2;
        while (k >= 0 && isHoistableIdentChar(src.charAt(k))) {
            k--;
        }
        if (k == open - 2) {
            return false;
        }
        // A keyword is not an operand: ``return["a"]`` is an array literal, and
        // ``return.a`` would not parse.
        if (OPERATOR_KEYWORDS.contains(src.substring(k + 1, open - 1))) {
            return false;
        }
        char lead = src.charAt(k + 1);
        return !(lead >= '0' && lead <= '9') && (k < 0 || src.charAt(k) != '.' || k == 0
                || isHoistableIdentChar(src.charAt(k - 1)) || src.charAt(k - 1) == ')'
                || src.charAt(k - 1) == ']');
    }

    private static boolean isHoistableIdentChar(char c) {
        // The translator's mangle scheme also emits {@code $}-prefixed
        // names ({@code $a}, {@code $XX}, ...) and these appear inside
        // quoted strings as args to {@code _O("$Xx")} class lookups
        // and dispatch-id args to {@code cn1_iv*}. They share the same
        // safety property as {@code [A-Za-z0-9_]} bodies (no escape
        // sequences possible), so include {@code $} in the hoistable
        // alphabet to widen coverage.
        return (c >= 'a' && c <= 'z')
                || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9')
                || c == '_'
                || c == '$';
    }

    /**
     * Repeated long string literals (mostly JNI-form dispatch ids like
     * {@code "cn1_s_getHeight_R_int"} -- ~750 occurrences -- and the
     * shorter {@code "com_codename1_html5_js_JSObject"} markers used by
     * runtime helpers) make up roughly 100 KiB of the emitted bundle.
     * Hoist the most-used pure-identifier strings to const aliases at
     * the head of the chunk and substitute the literal occurrences with
     * the alias name.
     *
     * <p>Why pure identifiers only: a body containing escape characters
     * could theoretically be the rest of a different string after an
     * escape sequence we don't decode, so restricting to
     * {@code [A-Za-z0-9_]+} keeps the byte-level substitution provably
     * safe -- the literal {@code "BODY"} cannot appear inside a
     * different JS string, regex, or template, because every other
     * string-bearing token contains either a closing delimiter or an
     * escape we'd notice.
     *
     * <p>Why a const alias prelude: esbuild minification is not part of
     * the JS-port build pipeline, so identifiers and string literals
     * ship verbatim. A {@code const} declared at top of the chunk is in
     * scope for every translated method body and the {@code _Z(...)}
     * class registrations that follow, with no runtime overhead beyond
     * a one-time const binding.
     *
     * <p>Aliases use the {@code _q*} prefix, which the byte-code-to-JS
     * mangle scheme has never produced (see existing usages of
     * {@code _O}, {@code _L}, {@code _Z} in parparvm_runtime.js); the
     * generator names start with {@code $} or a letter.
     */
    /**
     * True when the quoted literal at {@code src[open..close]} is the key of
     * an object literal: what precedes it is {@code {} or {@code ,} and what
     * follows is {@code :}. A ternary's {@code ? "a" : "b"} is preceded by
     * {@code ?} and a {@code case "a":} by a keyword, so neither qualifies.
     */
    private static boolean isObjectKeyPosition(String src, int open, int close, StringBuilder emitted) {
        int n = src.length();
        int next = close + 1;
        while (next < n && Character.isWhitespace(src.charAt(next))) {
            next++;
        }
        if (next >= n || src.charAt(next) != ':') {
            return false;
        }
        int prev = emitted.length() - 1;
        while (prev >= 0 && Character.isWhitespace(emitted.charAt(prev))) {
            prev--;
        }
        if (prev < 0) {
            return false;
        }
        char before = emitted.charAt(prev);
        return before == '{' || before == ',';
    }

    static String hoistStringConstants(String src, int[] aliasCounter) {
        // First pass: walk the source, find every "..." literal that is
        // a pure identifier of length >= 4. Skip single-quoted strings
        // and template literals (JS-port currently emits a few of each
        // -- see iOS7Theme CSS strings -- and we mustn't recurse into
        // their content). We don't strip comments because the translator
        // never emits comments.
        int n = src.length();
        Map<String, Integer> counts = new HashMap<String, Integer>();
        int i = 0;
        while (i < n) {
            char c = src.charAt(i);
            if (c == '"') {
                int j = i + 1;
                boolean pure = true;
                while (j < n) {
                    char d = src.charAt(j);
                    if (d == '\\') {
                        pure = false;
                        j += 2;
                        continue;
                    }
                    if (d == '"') {
                        break;
                    }
                    if (!isHoistableIdentChar(d)) {
                        pure = false;
                    }
                    j++;
                }
                if (j >= n) {
                    break;
                }
                int bodyLen = j - i - 1;
                if (pure && bodyLen >= 4 && !isMemberKey(src, i, j)) {
                    String body = src.substring(i + 1, j);
                    Integer prev = counts.get(body);
                    counts.put(body, prev == null ? 1 : prev + 1);
                }
                i = j + 1;
            } else if (c == '\'') {
                // Skip single-quoted string body without inspecting it.
                int j = i + 1;
                while (j < n) {
                    char d = src.charAt(j);
                    if (d == '\\') { j += 2; continue; }
                    if (d == '\'') break;
                    j++;
                }
                if (j >= n) break;
                i = j + 1;
            } else if (c == '`') {
                // Skip template literal body. Interpolations ${...} are
                // JS code that may contain its own quoted strings; we
                // don't recurse for simplicity. Translated_app.js only
                // contains a handful of plain `...` literals (no ${}).
                int j = i + 1;
                while (j < n) {
                    char d = src.charAt(j);
                    if (d == '\\') { j += 2; continue; }
                    if (d == '`') break;
                    j++;
                }
                if (j >= n) break;
                i = j + 1;
            } else {
                i++;
            }
        }

        // Pick aliases for the bodies whose hoist net is positive,
        // sorted by descending byte savings so the highest-value strings
        // get the shortest aliases.
        List<Map.Entry<String, Integer>> sorted = new ArrayList<Map.Entry<String, Integer>>(counts.entrySet());
        Collections.sort(sorted, new Comparator<Map.Entry<String, Integer>>() {
            @Override
            public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) {
                long sa = (long) (a.getKey().length() - 1) * a.getValue();
                long sb = (long) (b.getKey().length() - 1) * b.getValue();
                if (sa != sb) {
                    return sa < sb ? 1 : -1;
                }
                return a.getKey().compareTo(b.getKey());
            }
        });
        Map<String, String> aliases = new HashMap<String, String>();
        StringBuilder prelude = new StringBuilder();
        // Continue the alias sequence from where prior chunks left off so the
        // top-level ``const`` names stay unique across the whole (importScripts-
        // concatenated) bundle, not just within this chunk.
        int aliasIdx = aliasCounter[0];
        for (Map.Entry<String, Integer> e : sorted) {
            String body = e.getKey();
            int uses = e.getValue();
            if (uses < 2) {
                continue;
            }
            String alias = computeAlias(aliasIdx);
            int aliasLen = alias.length();
            // Each occurrence saves (body.length() + 2 - aliasLen) bytes
            // (literal "BODY" -> alias). One-time cost is the const
            // entry: ',ALIAS="BODY"' = aliasLen + body.length() + 4.
            long saving = (long) (body.length() + 2 - aliasLen) * uses
                    - (aliasLen + body.length() + 4);
            if (saving <= 0) {
                continue;
            }
            aliases.put(body, alias);
            if (prelude.length() == 0) {
                prelude.append("const ");
            } else {
                prelude.append(',');
            }
            prelude.append(alias).append("=\"").append(body).append('"');
            aliasIdx++;
        }
        // Publish the advanced counter so the next chunk starts past this one's
        // aliases (keeps the const names unique across the concatenated bundle).
        aliasCounter[0] = aliasIdx;
        // No early return when nothing is aliased: the pass below also writes
        // member keys as dotted accesses, which every chunk needs.
        if (!aliases.isEmpty()) {
            prelude.append(";\n");
        }

        // Second pass: rebuild the file, substituting "BODY" -> alias
        // wherever we previously matched a hoistable double-quoted body.
        // Walk the same way we did for counting so we never substitute
        // inside single-quoted, template, or unhoistable strings.
        StringBuilder out = new StringBuilder(src.length());
        out.append(prelude);
        i = 0;
        while (i < n) {
            char c = src.charAt(i);
            if (c == '"') {
                int j = i + 1;
                boolean pure = true;
                while (j < n) {
                    char d = src.charAt(j);
                    if (d == '\\') {
                        pure = false;
                        j += 2;
                        continue;
                    }
                    if (d == '"') {
                        break;
                    }
                    if (!isHoistableIdentChar(d)) {
                        pure = false;
                    }
                    j++;
                }
                if (j >= n) {
                    out.append(src, i, n);
                    break;
                }
                int bodyLen = j - i - 1;
                String alias = null;
                if (pure && bodyLen >= 4) {
                    String body = src.substring(i + 1, j);
                    alias = aliases.get(body);
                }
                if (pure && isMemberKey(src, i, j)) {
                    // ``o["name"]`` becomes ``o.name``, never ``o[_qN]``. A
                    // top-level const of another script is not a constant
                    // to V8: the keyed load through it stayed generic, and
                    // V8 could no longer scalar-replace an object whose
                    // fields were read that way (valueEscape 20% slower).
                    out.setLength(out.length() - 1);
                    out.append('.').append(src, i + 1, j);
                    i = j + 2;
                    continue;
                }
                if (alias != null) {
                    // A quoted literal in key position -- ``{"count": 0`` or
                    // ``, "count": 0`` -- needs the computed form. A bare
                    // alias there is not a reference to the constant but a
                    // property literally named after it: the static field
                    // map ``s: {"count": 0}`` became ``s: {_q1p: 0}``, the
                    // field ``count`` had no default at all, and a static
                    // never assigned before its first read was undefined
                    // where Java says 0 -- an array index that stored
                    // nowhere, a double that turned NaN on its first +=.
                    if (isObjectKeyPosition(src, i, j, out)) {
                        out.append('[').append(alias).append(']');
                    } else {
                        out.append(alias);
                    }
                } else {
                    out.append(src, i, j + 1);
                }
                i = j + 1;
            } else if (c == '\'') {
                int j = i + 1;
                while (j < n) {
                    char d = src.charAt(j);
                    if (d == '\\') { j += 2; continue; }
                    if (d == '\'') break;
                    j++;
                }
                if (j >= n) { out.append(src, i, n); break; }
                out.append(src, i, j + 1);
                i = j + 1;
            } else if (c == '`') {
                int j = i + 1;
                while (j < n) {
                    char d = src.charAt(j);
                    if (d == '\\') { j += 2; continue; }
                    if (d == '`') break;
                    j++;
                }
                if (j >= n) { out.append(src, i, n); break; }
                out.append(src, i, j + 1);
                i = j + 1;
            } else if (c == ',') {
                // Object-key alias rewrite: when an unquoted body that
                // already has an alias appears as a key inside an object
                // literal (``,KEY:VAL``), rewrite it to the computed
                // form ``,[ALIAS]:VAL``. Saves
                // ``len(KEY) - len(ALIAS) - 2`` bytes per occurrence.
                //
                // Why ``,`` only and not ``{``: ``{ KEY: ... }`` is also
                // valid as a *block* containing a labeled statement, and
                // the translator emits both. After ``,`` we're always
                // inside a list context (function args, array, obj
                // literal); only obj literals accept ``KEY:`` shape, so
                // matching after ``,`` is unambiguous. This skips the
                // first key of each object literal but keeps every
                // subsequent key, which is enough to recover most of
                // the byte savings on the ``_Z({m:{a:fn,b:fn,...}})``
                // class-table entries that dominate the obj-key uses.
                out.append(c);
                int peek = i + 1;
                while (peek < n) {
                    char d = src.charAt(peek);
                    if (!isHoistableIdentChar(d)) break;
                    peek++;
                }
                int bodyLen = peek - i - 1;
                if (bodyLen >= 4 && peek < n && src.charAt(peek) == ':') {
                    String body = src.substring(i + 1, peek);
                    String alias = aliases.get(body);
                    if (alias != null && (long) (body.length() - alias.length() - 2) > 0) {
                        out.append('[').append(alias).append(']');
                        i = peek;
                        continue;
                    }
                }
                i++;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /**
     * Generate an alias name for the given index, drawing from a base-62
     * digit stream prefixed with {@code _q}. The prefix has never been
     * emitted by the translator's identifier scheme, so collisions with
     * generator-emitted locals or class-method short names are
     * structurally impossible -- {@code parparvm_runtime.js} uses
     * {@code _O}, {@code _L}, {@code _T}, {@code _I}, {@code _Z} and
     * the per-method renamer uses single ASCII letters and {@code $X}.
     */
    private static String computeAlias(int idx) {
        // Base-62 digits: 0-9 a-z A-Z. Single suffix gives 62 aliases
        // (_q0 .. _qZ); double suffix gives 62*62 = 3844 more.
        String digits = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
        if (idx < 62) {
            return "_q" + digits.charAt(idx);
        }
        idx -= 62;
        if (idx < 62 * 62) {
            return "_q" + digits.charAt(idx / 62) + digits.charAt(idx % 62);
        }
        idx -= 62 * 62;
        return "_q" + digits.charAt(idx / (62 * 62)) + digits.charAt((idx / 62) % 62) + digits.charAt(idx % 62);
    }

    private static int bootstrapPriority(ByteCodeClass cls) {
        String name = cls.getClsName();
        if ("java_lang_Object".equals(name)) {
            return 0;
        }
        if ("java_lang_Class".equals(name)) {
            return 1;
        }
        if ("java_lang_String".equals(name)) {
            return 2;
        }
        if ("java_lang_Throwable".equals(name)) {
            return 3;
        }
        if (name.startsWith("java_lang_String_")) {
            return 4;
        }
        if (name.startsWith("java_lang_")) {
            return 5;
        }
        return 10;
    }

    private static void writeWorker(File outputDirectory) throws IOException {
        List<String> nativeScripts = new ArrayList<String>();
        List<String> classChunkScripts = new ArrayList<String>();
        File[] files = outputDirectory.listFiles();
        if (files != null) {
            for (File file : files) {
                String name = file.getName();
                if (!name.endsWith(".js")) {
                    continue;
                }
                if ("parparvm_runtime.js".equals(name)
                        || "translated_app.js".equals(name)
                        || "worker.js".equals(name)
                        || "sw.js".equals(name)
                        || "browser_bridge.js".equals(name)
                        // The OAuth popup's redirect page script. It runs on load and ends by
                        // calling close(), which inside a worker terminates the worker: the VM
                        // stopped silently after its first host call and the app sat on its
                        // loading screen. It belongs to oauth-redirect.html alone.
                        || "oauth-redirect.js".equals(name)) {
                    continue;
                }
                // translated_app_NN.js are class-definition chunks split off
                // from translated_app.js for Cloudflare Pages' per-file size
                // limit. Group them separately so they load *before*
                // translated_app.js (which contains the trailing jvm.setMain
                // call) but *after* other runtime helpers / native shims.
                if (name.startsWith("translated_app_") && name.endsWith(".js")) {
                    classChunkScripts.add(name);
                } else if (isNativeInterfaceStub(file)) {
                    // Native-interface implementations run on the MAIN thread (index.html),
                    // not in the worker -- they need DOM access. Skip them here.
                    continue;
                } else {
                    nativeScripts.add(name);
                }
            }
        }
        // Deterministic order across OSes — listFiles() doesn't guarantee any.
        Collections.sort(nativeScripts);
        Collections.sort(classChunkScripts);

        StringBuilder imports = new StringBuilder();
        imports.append("importScripts('parparvm_runtime.js');\n");
        for (String script : nativeScripts) {
            imports.append("importScripts('").append(script).append("');\n");
        }
        for (String script : classChunkScripts) {
            imports.append("importScripts('").append(script).append("');\n");
        }
        imports.append("importScripts('translated_app.js');\n");

        String worker = loadResource("worker.js").replace("/*__IMPORTS__*/", imports.toString().trim());
        Util.writeUtf8(new File(outputDirectory, "worker.js"), worker);
    }

    private static void writeIndex(File outputDirectory) throws IOException {
        String index = loadResource("index.html");
        StringBuilder stubs = new StringBuilder();
        for (String stub : collectNativeInterfaceStubs(outputDirectory)) {
            stubs.append("<script src=\"").append(stub).append("\"></script>\n");
        }
        index = index.replace("<!--__NATIVE_INTERFACE_STUBS__-->", stubs.toString().trim());
        index = applyPageSettings(index,
                System.getProperty(PAGE_TITLE_PROPERTY),
                Boolean.parseBoolean(Util.systemProperty(ALLOW_TRANSLATION_PROPERTY, "false")),
                !"false".equalsIgnoreCase(Util.systemProperty(DARKREADER_LOCK_PROPERTY, "true")));
        index = applySplashSettings(index, SplashSettings.fromSystemProperties());
        Util.writeUtf8(new File(outputDirectory, "index.html"), index);
    }

    /// The application's display name, which becomes the page title. The builders pass the
    /// `codename1.displayName` of the project; without it the page keeps the generic title.
    static final String PAGE_TITLE_PROPERTY = "codename1.javascript.title";

    /// `true` lets the browser offer machine translation of the page (the
    /// `javascript.allowBrowserTranslation` build hint). Off by default: an application renders
    /// its own text into a canvas and a DOM text layer, and a translator rewriting that layer
    /// under the running app -- or loading the page through a translation proxy -- breaks it.
    static final String ALLOW_TRANSLATION_PROPERTY = "codename1.javascript.allowBrowserTranslation";

    /// `false` drops the Dark Reader opt-out (the `javascript.darkreaderLock` build hint). The app
    /// paints its own palette, including its own dark mode, so an extension recolouring the DOM
    /// around the canvas only produces a page that disagrees with itself.
    static final String DARKREADER_LOCK_PROPERTY = "codename1.javascript.darkreaderLock";

    static final String DEFAULT_PAGE_TITLE = "Codename One JavaScript Port";

    /// Fills the page-level placeholders of the `index.html` template.
    ///
    /// Only `<meta>` tags and an attribute are added, never inline script or style, so the CSP
    /// hashes [JavascriptSecurityHeaders] computes from this page afterwards are unaffected.
    ///
    /// The viewport is unconditional: without it every mobile browser lays the page out on a
    /// ~980px virtual viewport and scales it down, so the app starts as a shrunken desktop page.
    /// It carries no `user-scalable=no` or `maximum-scale`, so the page does not forbid scaling
    /// -- browser zoom and accessibility zoom still work. It does not make PINCH zoom available
    /// over the app, and is not meant to: the canvas claims every touch gesture
    /// (`touch-action: none` in the port's style.css) so an application's own two-finger
    /// gestures -- an image viewer, a map -- reach it instead of zooming the page.
    static String applyPageSettings(String index, String title, boolean allowTranslation, boolean darkReaderLock) {
        StringBuilder meta = new StringBuilder();
        meta.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">");
        if (!allowTranslation) {
            meta.append("\n<meta name=\"google\" content=\"notranslate\">");
        }
        if (darkReaderLock) {
            meta.append("\n<meta name=\"darkreader-lock\">");
        }
        boolean named = title != null && title.trim().length() > 0;
        String pageTitle = named ? title.trim() : DEFAULT_PAGE_TITLE;
        // The loading screen names the application, never the generic title.
        String splashName = named ? "<p class=\"cn1-splash-name\">" + escapeHtml(pageTitle) + "</p>" : "";
        return index
                .replace("__HTML_ATTRS__", allowTranslation ? "" : " translate=\"no\"")
                .replace("<!--__HEAD_META__-->", meta.toString())
                .replace("<!--__APP_NAME__-->", splashName)
                .replace("__APP_TITLE__", escapeHtml(pageTitle));
    }

    /// Prefix of the translator properties the `javascript.splash.*` build hints become.
    static final String SPLASH_PROPERTY_PREFIX = "codename1.javascript.splash.";

    /// Local storage key an application writes, through the
    /// `platformHint.javascript.splashAppearance` property, to have the next launch's loading
    /// screen follow its own light/dark choice instead of the browser's. `HTML5Implementation`
    /// writes it; the inline script [#splashTheme(SplashSettings)] emits reads it before the
    /// first paint.
    static final String SPLASH_APPEARANCE_STORAGE_KEY = "cn1.splashAppearance";

    /// The loading screen's look: the logo and the colours for each appearance. Every value is
    /// validated here, because each one is written verbatim into the page's CSS or markup.
    static final class SplashSettings {
        /// `auto` (follow the browser, or the app's remembered choice), `light` or `dark`.
        final String appearance;
        final String background;
        final String text;
        final String accent;
        final String darkBackground;
        final String darkText;
        final String darkAccent;
        /// A URL relative to the bundle root, or null for no logo.
        final String logo;

        SplashSettings(String appearance, String background, String text, String accent,
                String darkBackground, String darkText, String darkAccent, String logo) {
            // With no appearance and no dark colour named, the splash stays light: an existing
            // light app must not gain a dark loading screen ahead of its white first form just
            // because the browser prefers dark. Naming any dark colour is what says the app has
            // a dark appearance, and makes `auto` the default.
            boolean darkNamed = notBlank(darkBackground) || notBlank(darkText) || notBlank(darkAccent);
            this.appearance = appearance(appearance, darkNamed ? "auto" : "light");
            this.background = color("background", background, "#ffffff");
            this.text = color("textColor", text, "#666666");
            this.accent = color("accentColor", accent, "#0072ff");
            this.darkBackground = color("darkBackground", darkBackground, "#121212");
            this.darkText = color("darkTextColor", darkText, "#b3b3b3");
            this.darkAccent = color("darkAccentColor", darkAccent, "#4da3ff");
            this.logo = logo(logo);
        }

        static SplashSettings defaults() {
            return new SplashSettings(null, null, null, null, null, null, null, null);
        }

        static SplashSettings fromSystemProperties() {
            return new SplashSettings(prop("appearance"), prop("background"), prop("textColor"),
                    prop("accentColor"), prop("darkBackground"), prop("darkTextColor"),
                    prop("darkAccentColor"), prop("logo"));
        }

        private static String prop(String name) {
            return System.getProperty(SPLASH_PROPERTY_PREFIX + name);
        }

        private static boolean notBlank(String v) {
            return v != null && v.trim().length() > 0;
        }

        private static String appearance(String value, String def) {
            if (value == null || value.trim().length() == 0) {
                return def;
            }
            String v = value.trim();
            if (v.equalsIgnoreCase("auto") || v.equalsIgnoreCase("light") || v.equalsIgnoreCase("dark")) {
                return asciiLower(v);
            }
            throw new IllegalArgumentException("javascript.splash.appearance must be auto, light or dark, not '"
                    + value + "'");
        }

        /// A hex colour (`#rgb`, `#rgba`, `#rrggbb`, `#rrggbbaa`) or a CSS colour keyword. Nothing
        /// else: `rgb(...)` and friends would need a parser to be sure they cannot close the
        /// declaration, and the hex forms express every colour they can.
        private static String color(String hint, String value, String def) {
            if (value == null || value.trim().length() == 0) {
                return def;
            }
            String v = value.trim();
            boolean ok;
            if (v.charAt(0) == '#') {
                int n = v.length() - 1;
                ok = n == 3 || n == 4 || n == 6 || n == 8;
                for (int i = 1; ok && i < v.length(); i++) {
                    char c = v.charAt(i);
                    ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
                }
            } else {
                // A name has to be a real one: a misspelt name, or a keyword such as `inherit`,
                // makes the variable invalid where it is used, and the page falls back to a
                // transparent background with no error anywhere.
                ok = CSS_COLOR_NAMES.indexOf("," + asciiLower(v) + ",") >= 0;
            }
            if (!ok) {
                throw new IllegalArgumentException("javascript.splash." + hint
                        + " must be a hex colour such as #1e1e1e or a CSS named colour, not '" + value + "'");
            }
            return v;
        }

        /// The CSS named colours (CSS Color Module Level 4), plus `transparent`.
        private static final String CSS_COLOR_NAMES = ",transparent,aliceblue,antiquewhite,aqua,"
                + "aquamarine,azure,beige,bisque,black,blanchedalmond,blue,blueviolet,brown,burlywood,"
                + "cadetblue,chartreuse,chocolate,coral,cornflowerblue,cornsilk,crimson,cyan,darkblue,"
                + "darkcyan,darkgoldenrod,darkgray,darkgreen,darkgrey,darkkhaki,darkmagenta,"
                + "darkolivegreen,darkorange,darkorchid,darkred,darksalmon,darkseagreen,darkslateblue,"
                + "darkslategray,darkslategrey,darkturquoise,darkviolet,deeppink,deepskyblue,dimgray,"
                + "dimgrey,dodgerblue,firebrick,floralwhite,forestgreen,fuchsia,gainsboro,ghostwhite,"
                + "gold,goldenrod,gray,green,greenyellow,grey,honeydew,hotpink,indianred,indigo,ivory,"
                + "khaki,lavender,lavenderblush,lawngreen,lemonchiffon,lightblue,lightcoral,lightcyan,"
                + "lightgoldenrodyellow,lightgray,lightgreen,lightgrey,lightpink,lightsalmon,"
                + "lightseagreen,lightskyblue,lightslategray,lightslategrey,lightsteelblue,lightyellow,"
                + "lime,limegreen,linen,magenta,maroon,mediumaquamarine,mediumblue,mediumorchid,"
                + "mediumpurple,mediumseagreen,mediumslateblue,mediumspringgreen,mediumturquoise,"
                + "mediumvioletred,midnightblue,mintcream,mistyrose,moccasin,navajowhite,navy,oldlace,"
                + "olive,olivedrab,orange,orangered,orchid,palegoldenrod,palegreen,paleturquoise,"
                + "palevioletred,papayawhip,peachpuff,peru,pink,plum,powderblue,purple,rebeccapurple,"
                + "red,rosybrown,royalblue,saddlebrown,salmon,sandybrown,seagreen,seashell,sienna,"
                + "silver,skyblue,slateblue,slategray,slategrey,snow,springgreen,steelblue,tan,teal,"
                + "thistle,tomato,turquoise,violet,wheat,white,whitesmoke,yellow,yellowgreen,";

        /// `none` (or nothing) for no logo; otherwise a path inside the bundle. The file is not
        /// checked: the translator runs before the bundle is complete (the default icon is
        /// written by the builder afterwards). A missing one costs nothing visible: index.html
        /// drops a logo that fails to load. Restricted to
        /// plain path characters so it can go into a `src` attribute as it is, and never `..`
        /// or a scheme, so it cannot point the page at another origin.
        private static String logo(String value) {
            if (value == null || value.trim().length() == 0 || value.trim().equalsIgnoreCase("none")) {
                return null;
            }
            String v = value.trim();
            boolean ok = v.charAt(0) != '/' && v.indexOf("..") < 0;
            for (int i = 0; ok && i < v.length(); i++) {
                char c = v.charAt(i);
                ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                        || c == '/' || c == '.' || c == '-' || c == '_';
            }
            if (!ok) {
                throw new IllegalArgumentException("javascript.splash.logo must be a path inside the web "
                        + "bundle (letters, digits, '/', '.', '-', '_'), not '" + value + "'");
            }
            return v;
        }
    }

    private static String asciiLower(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            out.append(c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c);
        }
        return out.toString();
    }

    /// Fills the loading screen's placeholders: its colours and its logo.
    ///
    /// This adds an inline `<style>` and, in `auto` mode, an inline `<script>`. Both are fine for
    /// the Content-Security-Policy: [JavascriptSecurityHeaders] hashes the page after this writes
    /// it. A template the developer replaced without the placeholders is left alone.
    static String applySplashSettings(String index, SplashSettings splash) {
        String logo = splash.logo == null ? ""
                : "<img class=\"cn1-splash-logo\" src=\"" + splash.logo + "\" alt=\"\">";
        return index
                .replace("<!--__SPLASH_THEME__-->", splashTheme(splash))
                .replace("<!--__SPLASH_LOGO__-->", logo);
    }

    /// The `--cn1-splash-*` variables for the chosen appearance mode.
    ///
    /// In `auto` mode the browser's `prefers-color-scheme` decides, unless the application
    /// remembered a choice of its own ([#SPLASH_APPEARANCE_STORAGE_KEY]); the script that reads
    /// it runs in `<head>`, before the body exists, so the first frame is already the right
    /// colour. The variables also colour `html`, which stays behind the canvas until the first
    /// form paints over it -- the gap where a dark app used to flash white.
    static String splashTheme(SplashSettings s) {
        String light = vars(s.background, s.text, s.accent);
        String dark = vars(s.darkBackground, s.darkText, s.darkAccent);
        StringBuilder out = new StringBuilder();
        if ("auto".equals(s.appearance)) {
            out.append("<script>try{var a=localStorage.getItem(\"").append(SPLASH_APPEARANCE_STORAGE_KEY)
                    .append("\");if(a===\"light\"||a===\"dark\"){document.documentElement.setAttribute(")
                    .append("\"data-cn1-appearance\",a);}}catch(e){}</script>\n");
            out.append("<style>\n:root{").append(light).append("}\n")
                    .append("@media (prefers-color-scheme: dark){:root:not([data-cn1-appearance=\"light\"]){")
                    .append(dark).append("}}\n")
                    .append(":root[data-cn1-appearance=\"dark\"]{").append(dark).append("}\n")
                    .append("</style>");
        } else {
            out.append("<style>\n:root{").append("dark".equals(s.appearance) ? dark : light)
                    .append("}\n</style>");
        }
        return out.toString();
    }

    private static String vars(String background, String text, String accent) {
        return "--cn1-splash-background:" + background + ";--cn1-splash-text:" + text
                + ";--cn1-splash-accent:" + accent + ";";
    }

    private static String escapeHtml(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&': out.append("&amp;"); break;
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '"': out.append("&quot;"); break;
                case '\'': out.append("&#39;"); break;
                default: out.append(c);
            }
        }
        return out.toString();
    }

    /**
     * Native-interface JS implementations self-register into
     * {@code cn1_native_interfaces} (they end with {@code })(cn1_get_native_interfaces());}).
     * They run on the MAIN thread so their DOM access works, and are dispatched from the
     * worker via the host-call bridge. Identify them by that content marker so the worker
     * importScripts list excludes them and index.html loads them on the page instead.
     */
    private static List<String> collectNativeInterfaceStubs(File outputDirectory) {
        List<String> stubs = new ArrayList<String>();
        File[] files = outputDirectory.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.getName().endsWith(".js") && isNativeInterfaceStub(file)) {
                    stubs.add(file.getName());
                }
            }
        }
        Collections.sort(stubs);
        return stubs;
    }

    private static boolean isNativeInterfaceStub(File jsFile) {
        String name = jsFile.getName();
        if ("parparvm_runtime.js".equals(name)
                || "translated_app.js".equals(name)
                || "worker.js".equals(name)
                || "sw.js".equals(name)
                || "port.js".equals(name)
                || "browser_bridge.js".equals(name)
                || name.startsWith("translated_app_")) {
            return false;
        }
        try {
            String content = Util.readUtf8(jsFile);
            return content.contains("cn1_get_native_interfaces");
        } catch (IOException ex) {
            return false;
        }
    }

    private static void writeBrowserBridge(File outputDirectory) throws IOException {
        writeResource(outputDirectory, "browser_bridge.js", "browser_bridge.js");
    }

    private static void writeProtocol(File outputDirectory) throws IOException {
        writeResource(outputDirectory, "vm_protocol.md", "vm_protocol.md");
    }

    /**
     * The files under {@code js/} that only a database-using application needs.
     *
     * <p>Together these are about 1.5 MB, and they were being copied into the public web root of
     * every application built for this port -- most of which never open a database. The payload is
     * loaded lazily at runtime ({@code importScripts} inside {@code SQLiteNative.init}), so it
     * never cost page-load time; it cost deployment size, in an artifact people upload to static
     * hosting.</p>
     */
    private static final String[] SQLITE_ASSETS = {
        "sqlite3mc.js",
        "sqlite3.wasm",
        "sqlite3-opfs-async-proxy.js",
        "README-sqlite3mc.md"
    };

    /**
     * The identifier prefix every {@code SQLiteNative} native call is emitted under.
     *
     * <p>Built through the mangler rather than written out, so it cannot drift from the names the
     * generator actually emits. A stale literal here would be the dangerous direction of wrong:
     * the scan would stop matching, decide no application uses SQLite, and quietly drop the engine
     * from builds that need it.</p>
     */
    static String sqliteNativePrefix() {
        return "cn1_" + JavascriptNameUtil.sanitizeClassName(
                "com/codename1/impl/html5/database/SQLiteNative") + "_";
    }

    /**
     * Decides which optional assets this application does not need.
     *
     * <p>The question is asked of the emitted bundle, not of a model of it: {@code
     * writeTranslatedClasses} has already run, and the dead-code pass drops every {@code
     * SQLiteNative} method from an application that never opens a database. If none of those
     * names appears in the translated output, nothing in the application can reach the engine and
     * shipping it is dead weight.</p>
     *
     * <p><b>Fails toward shipping.</b> If the translated output cannot be read for any reason this
     * returns an empty set and everything is copied. Shipping an engine that is never loaded costs
     * download size on a deployment; failing to ship one that is needed is an application whose
     * databases do not open, discovered by a user. Those are not symmetrical.</p>
     */
    static Set<String> optionalAssetsToSkip(File outputDirectory) {
        Set<String> skip = new HashSet<String>();
        if (translatedOutputReferences(outputDirectory, sqliteNativePrefix()) == REFERENCE_ABSENT) {
            for (String name : SQLITE_ASSETS) {
                skip.add(name);
            }
        }
        if (translatedOutputReferences(outputDirectory, cryptoGpuNativePrefix()) == REFERENCE_ABSENT) {
            skip.add(CRYPTO_GPU_ASSET);
        }
        return skip;
    }

    /**
     * The WebGPU kernels of {@code CryptoBatch}, about 460 KB of WGSL and tables. The GPU natives
     * of {@code HTML5CryptoEngine} are reached only through the batch entry points of
     * {@code CryptoEngine}, which only {@code CryptoBatch} calls, so an application that never
     * runs a batch keeps none of them and does not need the file. The same fail-toward-shipping
     * rule as the SQLite engine applies; a batch whose kernels are missing would only be slower,
     * since {@code port.js} falls back to the CPU when the file does not load.
     */
    static final String CRYPTO_GPU_ASSET = "cn1_crypto_gpu.js";

    /** The identifier prefix the GPU natives of {@code HTML5CryptoEngine} are emitted under. */
    static String cryptoGpuNativePrefix() {
        return "cn1_" + JavascriptNameUtil.sanitizeClassName("com/codename1/impl/html5/HTML5CryptoEngine") + "_gpu";
    }

    /** The marker appears in the emitted application. */
    static final int REFERENCE_PRESENT = 1;

    /** The application was emitted and does not mention the marker. */
    static final int REFERENCE_ABSENT = 0;

    /** The emitted output could not be read, so nothing is known. Never treat this as absent. */
    static final int REFERENCE_UNKNOWN = -1;

    /**
     * Whether any emitted {@code translated_app*.js} mentions {@code marker}.
     *
     * <p>An {@code int} rather than a nullable {@code Boolean}. The third state is the whole point
     * of this method, and a {@code Boolean} carrying it auto-unboxes to a NullPointerException at
     * the first caller who forgets -- which is what SpotBugs reports as NP_BOOLEAN_RETURN_NULL.
     * The same three-answer shape is used by {@code SecureStorage.entryState} and
     * {@code ProtectionReport}.</p>
     *
     * @return {@link #REFERENCE_PRESENT}, {@link #REFERENCE_ABSENT} or {@link #REFERENCE_UNKNOWN}
     */
    static int translatedOutputReferences(File outputDirectory, String marker) {
        File[] files = outputDirectory.listFiles();
        if (files == null) {
            return REFERENCE_UNKNOWN;
        }
        boolean sawTranslatedOutput = false;
        for (File file : files) {
            String name = file.getName();
            if (!name.startsWith("translated_app") || !name.endsWith(".js")) {
                continue;
            }
            sawTranslatedOutput = true;
            try {
                String text = Util.readUtf8(file);
                if (text.indexOf(marker) >= 0) {
                    return REFERENCE_PRESENT;
                }
            } catch (IOException unreadable) {
                return REFERENCE_UNKNOWN;
            }
        }
        // No translated output at all means this was not a translation, and the caller has no
        // basis to drop anything.
        return sawTranslatedOutput ? REFERENCE_ABSENT : REFERENCE_UNKNOWN;
    }

    private static void copyJavaScriptPortWebAppAssets(File outputDirectory) throws IOException {
        File webApp = locateJavaScriptPortWebApp();
        if (webApp == null) {
            return;
        }
        Set<String> none = Collections.<String>emptySet();
        Util.copyIfPresent(new File(webApp, "js"), new File(outputDirectory, "js"),
                optionalAssetsToSkip(outputDirectory));
        Util.copyIfPresent(new File(webApp, "css"), new File(outputDirectory, "css"), none);
        Util.copyIfPresent(new File(webApp, "assets"), new File(outputDirectory, "assets"), none);
        Util.copyIfPresent(new File(webApp, "style.css"), new File(outputDirectory, "style.css"), none);
        Util.copyIfPresent(new File(webApp, "progress.gif"), new File(outputDirectory, "progress.gif"), none);
        Util.copyIfPresent(new File(webApp, "manifest.json"), new File(outputDirectory, "manifest.json"), none);
        Util.copyIfPresent(new File(webApp, "sw.js"), new File(outputDirectory, "sw.js"), none);
        Util.copyIfPresent(new File(webApp, "port.js"), new File(outputDirectory, "port.js"), none);
        // SystemBrowser's popup sign-in redirects here (HTML5SystemBrowser).
        Util.copyIfPresent(new File(webApp, "oauth-redirect.html"), new File(outputDirectory, "oauth-redirect.html"), none);
        Util.copyIfPresent(new File(webApp, "oauth-redirect.js"), new File(outputDirectory, "oauth-redirect.js"), none);
    }

    private static File locateJavaScriptPortWebApp() {
        String override = System.getProperty("codename1.javascriptport.webapp");
        if (override != null && !override.trim().isEmpty()) {
            File path = new File(override.trim());
            if (path.isDirectory()) {
                return path;
            }
        }

        File current = new File("").getAbsoluteFile();
        while (current != null) {
            File candidate = new File(current, "Ports/JavaScriptPort/src/main/webapp");
            if (candidate.isDirectory()) {
                return candidate;
            }
            current = current.getParentFile();
        }
        return null;
    }

    private static void writeResource(File outputDirectory, String targetName, String resourceName) throws IOException {
        Util.writeUtf8(new File(outputDirectory, targetName), loadResource(resourceName));
    }

    private static String loadResource(String resourceName) throws IOException {
        InputStream input = JavascriptBundleWriter.class.getResourceAsStream(RESOURCE_ROOT + resourceName);
        if (input == null) {
            throw new IOException("Missing javascript backend resource " + resourceName);
        }
        try {
            // Decoded once, whole: decoding fixed-size chunks splits a multi-byte
            // character that straddles a chunk boundary into two replacement chars.
            return Util.utf8(Util.readFully(input));
        } finally {
            input.close();
        }
    }

    /**
     * Every {@code cn1_*} token referenced as a string literal by the
     * hand-written bridge JS (parparvm_runtime.js, browser_bridge.js and
     * the JavaScript port's port.js). These are names the bridge resolves
     * by string at runtime -- and, in the {@code bindNative} /
     * {@code bindCiFallback} case, REPLACES with {@code function*}
     * overrides. The suspension analysis must treat the named methods as
     * suspending: a translated caller that skipped {@code yield*} (because
     * the static body looked synchronous) would receive the installed
     * override's raw generator object as its "result" and the override
     * body would never run.
     */
    static Set<String> collectBridgeReferencedCn1Tokens() {
        return collectBridgeCn1Tokens(false);
    }

    /**
     * The subset of {@link #collectBridgeReferencedCn1Tokens()} whose bodies
     * the bridge can REPLACE at runtime, which is the only reason a name needs
     * to be suspending.
     *
     * These two questions look like one and are not, and conflating them broke
     * nine theme screenshots:
     *
     * - "the bridge NAMES this method" decides whether the emitted identifier
     *   may be renamed, whether its {@code m:} entry may be pruned, and
     *   whether the call may be devirtualized. A name the bridge merely LOOKS
     *   UP still needs every one of those protections, or
     *   {@code jvm.resolveVirtual(cls, "cn1_s_...")} stops finding it.
     * - "the bridge REPLACES this method" decides whether callers must
     *   {@code yield*}. Only a replacement can turn out to be a generator.
     *
     * So the narrowing lives HERE and nowhere else. Do not push it back into
     * the shared collector: five other call sites depend on the wide set, four
     * of them on by default -- {@code minifyGeneratedIdentifiers},
     * {@code mangleDispatchIds}, {@code mangleInstanceFieldProps} and the
     * devirtualization exclusions in this file and in
     * {@link JavascriptMethodGenerator}.
     */
    static Set<String> collectBridgeReplacedCn1Tokens() {
        return collectBridgeCn1Tokens(true);
    }

    /**
     * Scrapes {@code cn1_*} string literals out of the hand-written bridge JS
     * (parparvm_runtime.js, browser_bridge.js, port.js).
     *
     * With {@code replacedOnly}, a token is dropped when EVERY occurrence of
     * it is a {@code resolveVirtual} argument. Such a name is looked up and
     * called, and the result is driven through {@code cn1_ivAdapt} /
     * {@code adaptVirtualResult}, both of which tolerate a plain function; a
     * REPLACEMENT instead assigns to {@code classDef.methods[...]}, and every
     * such site in the bridge is scoped to one class.
     *
     * The test is deliberately all-or-nothing. One assignment, one
     * {@code bindNative} array entry, one mention anywhere else, and the token
     * stays. That keeps a name reached through a variable
     * ({@code const id = "cn1_s_..."; cls.methods[id] = fn}) protected,
     * because the literal feeding the variable is not itself a lookup.
     *
     * It is worth 10 tokens out of 705, but they are the expensive ones:
     * {@code toString}, {@code equals}, {@code hashCode} and {@code run}
     * between them seeded most of the bridge-referenced suspending set.
     */
    private static Set<String> collectBridgeCn1Tokens(boolean replacedOnly) {
        Set<String> tokens = new HashSet<String>();
        List<String> sources = new ArrayList<String>();
        for (String res : new String[]{ "parparvm_runtime.js", "browser_bridge.js" }) {
            try {
                sources.add(loadResource(res));
            } catch (IOException ignore) {
                // resource absent -- skip
            }
        }
        try {
            File webApp = locateJavaScriptPortWebApp();
            if (webApp != null) {
                File portJs = new File(webApp, "port.js");
                if (portJs.exists()) {
                    sources.add(Util.readUtf8(portJs));
                }
            }
        } catch (IOException | RuntimeException portJsUnavailable) {
            // port.js unavailable -- skip (bridge-name protection degrades
            // to the in-bundle string scan only)
        }
        com.codename1.tools.translator.regex.Pattern literal = com.codename1.tools.translator.regex.Pattern.compile("[\"'](cn1_[A-Za-z0-9_]+)[\"']");
        com.codename1.tools.translator.regex.Pattern lookup = com.codename1.tools.translator.regex.Pattern.compile(
                "resolveVirtual\\s*\\([^,()]*,\\s*[\"'](cn1_[A-Za-z0-9_]+)[\"']");
        Map<String, int[]> counts = new HashMap<String, int[]>();
        for (String src : sources) {
            com.codename1.tools.translator.regex.Matcher m = literal.matcher(src);
            while (m.find()) {
                bump(counts, m.group(1), 0);
            }
            if (replacedOnly) {
                com.codename1.tools.translator.regex.Matcher l = lookup.matcher(src);
                while (l.find()) {
                    bump(counts, l.group(1), 1);
                }
                countLookupOnlyConstants(src, counts);
            }
        }
        for (Map.Entry<String, int[]> entry : counts.entrySet()) {
            int[] seen = entry.getValue();
            if (seen[0] > seen[1]) {
                tokens.add(entry.getKey());
            }
        }
        return tokens;
    }

    /**
     * Counts a {@code const ID = "cn1_..."} declaration as a lookup when every
     * other mention of {@code ID} in the same source is the method argument of
     * a {@code resolveVirtual} call. port.js names its hot UI lookups this way
     * ({@code layoutContainer}, {@code shouldRenderSelection}), and counting
     * the literal as a mention made each one signature-wide suspending: via
     * {@code Display.shouldRenderSelection()} that reached
     * {@code Component.getStyle()} and most of the paint path.
     *
     * Only {@code const}, which cannot be reassigned, and only when no use is
     * anything else: an identifier that also feeds an assignment such as
     * {@code cls.methods[id] = fn} keeps its token. Uses are matched by name
     * over the whole source, so a shadowing name elsewhere can only add uses
     * that are not lookups, which keeps the token -- the safe direction.
     */
    private static void countLookupOnlyConstants(String src, Map<String, int[]> counts) {
        com.codename1.tools.translator.regex.Pattern decl = com.codename1.tools.translator.regex.Pattern.compile(
                "const\\s+([A-Za-z_$][A-Za-z0-9_$]*)\\s*=\\s*[\"'](cn1_[A-Za-z0-9_]+)[\"']\\s*;");
        com.codename1.tools.translator.regex.Matcher d = decl.matcher(src);
        while (d.find()) {
            String id = d.group(1);
            int uses = 0;
            int lookups = 0;
            int from = 0;
            while (true) {
                int at = src.indexOf(id, from);
                if (at < 0) {
                    break;
                }
                from = at + id.length();
                if (isIdentChar(src, at - 1) || isIdentChar(src, from) || at == d.start(1)) {
                    continue;
                }
                uses++;
                if (isResolveVirtualMethodArgument(src, at, from)) {
                    lookups++;
                }
            }
            if (uses > 0 && uses == lookups) {
                bump(counts, d.group(2), 1);
            }
        }
    }

    private static boolean isIdentChar(String src, int i) {
        if (i < 0 || i >= src.length()) {
            return false;
        }
        char c = src.charAt(i);
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }

    // ``resolveVirtual(<receiver without , or parens>, ID)``, the same shape the
    // literal lookup pattern accepts.
    private static boolean isResolveVirtualMethodArgument(String src, int start, int end) {
        int after = skipSpaceAndComments(src, end);
        if (after >= src.length() || src.charAt(after) != ')') {
            return false;
        }
        int i = start - 1;
        while (i >= 0 && Character.isWhitespace(src.charAt(i))) {
            i--;
        }
        if (i < 0 || src.charAt(i) != ',') {
            return false;
        }
        i--;
        while (i >= 0 && src.charAt(i) != '(') {
            char c = src.charAt(i);
            if (c == ',' || c == ')' || c == ';' || c == '\n') {
                return false;
            }
            i--;
        }
        String head = "resolveVirtual";
        int j = i - 1;
        while (j >= 0 && Character.isWhitespace(src.charAt(j))) {
            j--;
        }
        return j + 1 >= head.length() && src.startsWith(head, j + 1 - head.length());
    }

    /**
     * Classifies the wrapper argument of a {@code bindNative([...], WRAPPER)}
     * call whose name array ends at {@code close}.
     *
     * {@link WrapperKind#UNKNOWN} means it cannot tell, which the caller must
     * treat as "leave suspending".
     *
     * One level of indirection is resolved, because the crypto bindings pass a
     * factory result ({@code cn1CryptoAesBinding("aesEncrypt")}) rather than a
     * literal: the named function is located and its first {@code return
     * function} decides. Deeper indirection is deliberately not chased.
     */
    private static WrapperKind classifyBindNativeWrapper(String src, int close) {
        int i = skipSpaceAndComments(src, close + 1);
        if (i >= src.length() || src.charAt(i) != ',') {
            return WrapperKind.UNKNOWN;
        }
        i = skipSpaceAndComments(src, i + 1);
        if (src.startsWith("function", i)) {
            return kindAt(src, i);
        }
        // ``ident(`` -- a factory. Resolve its declaration once.
        int j = i;
        while (j < src.length() && (Character.isLetterOrDigit(src.charAt(j)) || src.charAt(j) == '_'
                || src.charAt(j) == '$')) {
            j++;
        }
        if (j == i || j >= src.length() || src.charAt(j) != '(') {
            return WrapperKind.UNKNOWN;
        }
        int decl = src.indexOf("function " + src.substring(i, j) + "(");
        if (decl < 0) {
            return WrapperKind.UNKNOWN;
        }
        int ret = src.indexOf("return function", decl);
        if (ret < 0) {
            return WrapperKind.UNKNOWN;
        }
        return kindAt(src, ret + "return ".length());
    }

    /** What kind of wrapper the {@code function} keyword at {@code i} opens. */
    private static WrapperKind kindAt(String src, int i) {
        return isGeneratorAt(src, i) ? WrapperKind.GENERATOR : WrapperKind.PLAIN;
    }

    /**
     * Three states, not a nullable Boolean: "cannot tell" is a real answer
     * here and must not be confused with either of the other two.
     */
    private enum WrapperKind { GENERATOR, PLAIN, UNKNOWN }

    /** True when the {@code function} keyword at {@code i} is a generator. */
    private static boolean isGeneratorAt(String src, int i) {
        int k = i + "function".length();
        while (k < src.length() && Character.isWhitespace(src.charAt(k))) {
            k++;
        }
        return k < src.length() && src.charAt(k) == '*';
    }

    /** Advances past JS whitespace, {@code //} and block comments. */
    private static int skipSpaceAndComments(String src, int i) {
        while (i < src.length()) {
            char c = src.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (src.startsWith("//", i)) {
                int nl = src.indexOf('\n', i);
                i = nl < 0 ? src.length() : nl + 1;
            } else if (src.startsWith("/*", i)) {
                int endC = src.indexOf("*/", i);
                i = endC < 0 ? src.length() : endC + 2;
            } else {
                return i;
            }
        }
        return i;
    }

    private static void bump(Map<String, int[]> counts, String token, int slot) {
        int[] seen = counts.get(token);
        if (seen == null) {
            seen = new int[2];
            counts.put(token, seen);
        }
        seen[slot]++;
    }

    /**
     * Collects the {@code cn1_...} method tokens of native bridge bindings
     * whose wrapper is a plain {@code function} (NOT {@code function*}).
     * Such a wrapper runs straight through with no {@code yield}, so the
     * native is SYNCHRONOUS -- the suspension analysis must not seed it (or
     * its callers) as suspending, and the emitter calls it directly rather
     * than {@code yield*}-ing it. A {@code function*} wrapper conversely
     * yields (host bridge / scheduler hand-off) and stays suspending.
     *
     * The plain-{@code function}-vs-{@code function*} distinction is the
     * single source of truth: a yield-bearing wrapper accidentally written
     * as a plain {@code function} is a JS syntax error caught at load, and a
     * yield-free wrapper left as {@code function*} merely keeps the old
     * (correct but slower) suspending behaviour.
     */
    static Set<String> collectSyncNativeTokens() {
        Set<String> tokens = new HashSet<String>();
        List<String> sources = new ArrayList<String>();
        for (String res : new String[]{ "parparvm_runtime.js", "browser_bridge.js" }) {
            try {
                sources.add(loadResource(res));
            } catch (IOException ignore) {
                // resource absent -- skip
            }
        }
        try {
            File webApp = locateJavaScriptPortWebApp();
            if (webApp != null) {
                File portJs = new File(webApp, "port.js");
                if (portJs.exists()) {
                    sources.add(Util.readUtf8(portJs));
                }
            }
        } catch (IOException | RuntimeException portJsUnavailable) {
            // port.js unavailable -- skip
        }
        com.codename1.tools.translator.regex.Pattern call = com.codename1.tools.translator.regex.Pattern.compile("bindNative\\s*\\(\\s*\\[");
        com.codename1.tools.translator.regex.Pattern literal = com.codename1.tools.translator.regex.Pattern.compile("[\"'](cn1_[A-Za-z0-9_]+)[\"']");
        for (String src : sources) {
            com.codename1.tools.translator.regex.Matcher m = call.matcher(src);
            while (m.find()) {
                int bracket = m.end() - 1;                 // at '['
                int close = src.indexOf(']', bracket);      // names list end (cn1_ tokens never contain ']')
                if (close < 0) {
                    continue;
                }
                // Classify the wrapper that is the ARGUMENT of this call. The
                // original scan took the next ``function`` anywhere after the
                // ``]``, which walks past the end of the bindNative call and
                // reads an unrelated declaration -- it classified aesEncrypt
                // (wrapper ``cn1CryptoAesBinding("aesEncrypt")``, a generator)
                // as a synchronous native by matching ``function
                // cn1CryptoRsaBinding(op)`` several lines below.
                //
                // Getting this wrong is unsound in BOTH directions, so it has
                // to be accurate rather than conservative: call a generator
                // synchronously and the runtime raises ``cn1_ivs ... (CHA
                // unsound)``; ``yield*`` a plain function and it raises "is
                // not iterable". Skipping comments matters for the same
                // reason -- SQLiteNative.isCipherAvailable documents itself
                // between the ``],`` and its plain ``function``.
                if (classifyBindNativeWrapper(src, close) != WrapperKind.PLAIN) {
                    continue;   // unknown, or a generator -> leave it suspending
                }
                com.codename1.tools.translator.regex.Matcher lit = literal.matcher(src.substring(bracket + 1, close));
                while (lit.find()) {
                    tokens.add(lit.group(1));
                }
            }
        }
        return tokens;
    }

    // A nonempty run of ASCII digits. Not String.matches: the translator translates itself, and
    // ParparVM's java.lang.String has no regular expressions.
    private static boolean isDigits(String s) {
        if (s.length() == 0) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }
}
