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

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins {@code Object.getClass()} and the behavior of Class objects as map keys
 * (issue #5482, where the reporter observed {@code getClass()} apparently returning
 * null while a dictionary load was allocating heavily).
 *
 * <p>Class objects are not ordinary heap objects in ParparVM: they are static
 * {@code struct clazz} instances, and {@code getClassImpl} hands the struct back
 * directly. That makes their identity, hash, and virtual {@code toString} dispatch worth
 * regression coverage independently of whatever else the reporter's program was doing.</p>
 *
 * <p>Also checks heap membership directly for real class descriptors (issue #5881).
 * Correct Java output under allocation churn alone cannot prove that a static-final
 * class literal has not silently erased another object's heap entry.</p>
 */
class GetClassIntegrationTest {

    @Test
    void classObjectsPreserveHeapAndBehaveLikeTheJvmUnderAllocationChurn() throws Exception {
        Parser.cleanup();

        Path sourceDir = Files.createTempDirectory("get-class-sources");
        Path classesDir = Files.createTempDirectory("get-class-classes");
        Path javaApiDir = Files.createTempDirectory("get-class-java-api");

        Path source = sourceDir.resolve("GetClassApp.java");
        Files.write(source, loadSource("GetClassApp.java").getBytes(StandardCharsets.UTF_8));

        CompilerHelper.CompilerConfig config = selectCompiler();
        if (config == null) {
            fail("No compatible compiler available for the getClass integration test");
        }
        assertTrue(CompilerHelper.isJavaApiCompatible(config),
                "JDK " + config.jdkVersion + " must target matching bytecode level for JavaAPI");

        CompilerHelper.compileJavaAPI(javaApiDir, config);

        List<String> compileArgs = new ArrayList<>();
        compileArgs.add("-source");
        compileArgs.add(config.targetVersion);
        compileArgs.add("-target");
        compileArgs.add(config.targetVersion);
        if (CompilerHelper.useClasspath(config)) {
            compileArgs.add("-classpath");
            compileArgs.add(javaApiDir.toString());
        } else {
            compileArgs.add("-bootclasspath");
            compileArgs.add(javaApiDir.toString());
            compileArgs.add("-Xlint:-options");
        }
        compileArgs.add("-d");
        compileArgs.add(classesDir.toString());
        compileArgs.add(source.toString());

        assertEquals(0, CompilerHelper.compile(config.jdkHome, compileArgs),
                "GetClassApp should compile against the JavaAPI");

        Map<String, String> expected = parseCases(runJavaMain(config, classesDir, javaApiDir));
        assertFalse(expected.isEmpty(), "JVM run should emit cases");

        CompilerHelper.copyDirectory(javaApiDir, classesDir);

        Path outputDir = Files.createTempDirectory("get-class-output");
        // With casts and array stores checked, as backend builds are: only there can
        // a class object be refused as a java.lang.Class by them.
        String checked = System.getProperty("cn1.checkedCasts");
        System.setProperty("cn1.checkedCasts", "true");
        try {
            CleanTargetIntegrationTest.runTranslator(classesDir, outputDir, "GetClassApp");
        } finally {
            if (checked == null) {
                System.clearProperty("cn1.checkedCasts");
            } else {
                System.setProperty("cn1.checkedCasts", checked);
            }
        }

        Path distDir = outputDir.resolve("dist");
        Path cmakeLists = distDir.resolve("CMakeLists.txt");
        assertTrue(Files.exists(cmakeLists), "Translator should emit a CMake project");
        CleanTargetIntegrationTest.replaceLibraryWithExecutableTarget(cmakeLists, "GetClassApp-src");

        // Run the heap invariant in a fresh process before VM startup, without
        // allocator/collector timing. Append to the real runtime translation unit
        // so the test can also inspect its private immortal-root registries.
        Path nativeSources = distDir.resolve("GetClassApp-src");
        Path runtime = nativeSources.resolve("cn1_globals.c");
        String runtimeSource = new String(Files.readAllBytes(runtime), StandardCharsets.UTF_8);
        Files.write(runtime, (runtimeSource + "\n" + loadSource("GcHeapRemovalTest.c"))
                .getBytes(StandardCharsets.UTF_8));
        Path nativeMain = nativeSources.resolve("GetClassApp.c");
        String mainSource = new String(Files.readAllBytes(nativeMain), StandardCharsets.UTF_8);
        String mainSignature = "int main(int argc, char *argv[]) {";
        assertTrue(mainSource.contains(mainSignature), "Generated native main should exist");
        mainSource = mainSource.replace(mainSignature,
                "extern int cn1TestHeapRemoval(void);\n" + mainSignature
                        + "\n    if (argc == 2 && strcmp(argv[1], \"--test-heap-removal\") == 0)"
                        + " return cn1TestHeapRemoval();");
        Files.write(nativeMain, mainSource.getBytes(StandardCharsets.UTF_8));

        Path buildDir = distDir.resolve("build");
        Files.createDirectories(buildDir);
        CleanTargetIntegrationTest.runCommand(Arrays.asList(
                "cmake",
                "-S", distDir.toString(),
                "-B", buildDir.toString(),
                "-DCMAKE_C_COMPILER=clang",
                "-DCMAKE_OBJC_COMPILER=clang"
        ), distDir);
        CleanTargetIntegrationTest.runCommand(Arrays.asList("cmake", "--build", buildDir.toString()), distDir);

        Path executable = buildDir.resolve("GetClassApp");
        String heapOutput = CleanTargetIntegrationTest.runCommand(
                Arrays.asList(executable.toString(), "--test-heap-removal"), buildDir);
        assertTrue(heapOutput.contains("HEAP_REMOVAL_OK: 32 descriptors"),
                "Every real descriptor must preserve the heap. Output: " + heapOutput);
        String parparOutput = CleanTargetIntegrationTest.runCommand(
                Arrays.asList(executable.toString()), buildDir);
        assertTrue(parparOutput.contains("DONE"),
                "ParparVM run should complete. Output: " + parparOutput);

        Map<String, String> actual = parseCases(parparOutput);
        assertEquals(expected.keySet(), actual.keySet(), "ParparVM should emit the same cases");

        List<String> differences = new ArrayList<>();
        for (Map.Entry<String, String> entry : expected.entrySet()) {
            if (!entry.getValue().equals(actual.get(entry.getKey()))) {
                differences.add(entry.getKey()
                        + "\n    jvm     : " + entry.getValue()
                        + "\n    parparvm: " + actual.get(entry.getKey()));
            }
        }
        assertTrue(differences.isEmpty(),
                "Class object behavior diverged from the JVM:\n" + String.join("\n", differences));

        // Stated explicitly so a regression names the reported symptom rather than a
        // generic diff.
        assertEquals("true", actual.get("notNull"), "getClass() must never return null");
        assertEquals("0", actual.get("churnFailures"),
                "getClass() must stay correct while the heap churns");
    }

    private Map<String, String> parseCases(String output) {
        Map<String, String> cases = new LinkedHashMap<>();
        for (String line : output.split("\\R")) {
            if (!line.startsWith("CASE|")) {
                continue;
            }
            String body = line.substring("CASE|".length());
            int separator = body.indexOf('|');
            assertTrue(separator > 0, "Malformed case line: " + line);
            cases.put(body.substring(0, separator), body.substring(separator + 1));
        }
        return cases;
    }

    private String loadSource(String name) throws Exception {
        java.io.InputStream in = GetClassIntegrationTest.class
                .getResourceAsStream("/com/codename1/tools/translator/" + name);
        assertNotNull(in, name + " test resource should exist");
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            return reader.lines().collect(Collectors.joining("\n")) + "\n";
        }
    }

    private String runJavaMain(CompilerHelper.CompilerConfig config, Path classesDir, Path javaApiDir)
            throws Exception {
        String javaExe = config.jdkHome.resolve("bin").resolve(CompilerHelper.executableName("java")).toString();
        ProcessBuilder pb = new ProcessBuilder(
                javaExe,
                "-cp",
                classesDir + System.getProperty("path.separator") + javaApiDir,
                "GetClassApp"
        );
        pb.redirectErrorStream(true);

        Process process = pb.start();
        String output;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            output = reader.lines().collect(Collectors.joining("\n"));
        }
        assertEquals(0, process.waitFor(), "JVM run should exit cleanly. Output: " + output);
        return output;
    }

    private CompilerHelper.CompilerConfig selectCompiler() {
        String[] preferredTargets = {"11", "17", "21", "25", "1.8"};
        for (String target : preferredTargets) {
            List<CompilerHelper.CompilerConfig> configs = CompilerHelper.getAvailableCompilers(target);
            for (CompilerHelper.CompilerConfig config : configs) {
                if (CompilerHelper.isJavaApiCompatible(config)) {
                    return config;
                }
            }
        }
        return null;
    }
}
