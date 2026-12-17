package com.codename1.certificatewizard;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CertificateWizardStructureTest {
    /// Runs the harness, in a JVM of its own because it ends in `System.exit`. This used to
    /// only name the class, so the harness compiled, was never run, and its checks went stale
    /// while this stayed green.
    @Test
    void theStructureHarnessPasses() throws Exception {
        List<String> command = new ArrayList<String>();
        command.add(new File(System.getProperty("java.home"), "bin/java").getPath());
        command.add("-cp");
        command.add(System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")));
        command.add(CertificateWizardStructureHarness.class.getName());
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        process.getOutputStream().close();
        StringBuilder failed = new StringBuilder();
        try (java.io.BufferedReader in = new java.io.BufferedReader(
                new java.io.InputStreamReader(process.getInputStream(), "UTF-8"))) {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.contains("FAIL") || line.contains("Exception")) {
                    failed.append(line).append('\n');
                }
            }
        }
        assertEquals(0, process.waitFor(), failed.toString());
    }
}
