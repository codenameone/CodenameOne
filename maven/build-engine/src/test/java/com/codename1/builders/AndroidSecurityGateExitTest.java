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
package com.codename1.builders;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The launch gates the builder writes into the generated activity must end the app through
/// `SecurityGateExit`. A bare `System.exit` there leaves the task behind and Android restarts
/// the activity in a loop, which reads as an app stuck on startup.
class AndroidSecurityGateExitTest {

    @Test
    void generatedGatesNeverCallSystemExit() throws Exception {
        String src = new String(Files.readAllBytes(Paths.get(System.getProperty("basedir", "."),
                "src/main/java/com/codename1/builders/AndroidGradleBuilder.java")),
                StandardCharsets.UTF_8);
        // System.exit inside a string literal is generated code
        assertFalse(src.contains("System.exit(0);\\n\""),
                "generated code calls System.exit; use SecurityGateExit.terminate");
        assertTrue(src.contains("com.codename1.impl.android.SecurityGateExit.terminate(this, \\\"Device is rooted"));
        assertTrue(src.contains("com.codename1.impl.android.SecurityGateExit.terminate(__cn1Activity"));
        assertTrue(src.contains("com.codename1.impl.android.SecurityGateExit.terminate(this, \\\"Untrusted accessibility"));
    }
}
