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
package com.codename1.tools.advisor;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Compiles the code the engine suggests against the framework, which the engine itself does not have.
class SuggestedCodeTest {
    private static final String SCREEN = "package com.acme;\n\npublic class Screen {\n"
            + "    com.codename1.ui.Container settings;\n\n    void deleteAccount() { }\n\n    void reportAnswer() { }\n\n"
            + "    void reportContent() { }\n\n    void blockUser() { }\n\n    void place() {\n    }\n}\n";

    @Test
    void everyPieceCompiles() throws Exception {
        File core = new File(com.codename1.ui.Form.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        SourceCompiler compiler = new SourceCompiler(Collections.<File>emptyList(), Collections.singletonList(core));
        try {
            Map<String, Suggestion> code = Suggestions.code();
            assertTrue(code.size() > 5);
            for (Map.Entry<String, Suggestion> s : code.entrySet()) {
                RuleCatalog.get(s.getKey());
                String text = s.getValue().placed(SCREEN, SCREEN.indexOf("    }", SCREEN.indexOf("void place()")));
                List<SourceCompiler.Mark> errors = compiler.check("Screen.java", text);
                assertEquals(0, errors.size(), () -> s.getKey() + ": " + errors.get(0).text + "\n" + text);
            }
            text(compiler);
        } finally {
            compiler.close();
        }
    }

    /// The lines that replace one name the framework too.
    private static void text(SourceCompiler compiler) throws Exception {
        String line = "        com.codename1.security.SecureStorage.getInstance().set(\"token\", \"t\");\n";
        assertEquals(0, compiler.check("Screen.java", SCREEN.replace("void place() {\n", "void place() {\n" + line)).size());
    }
}
