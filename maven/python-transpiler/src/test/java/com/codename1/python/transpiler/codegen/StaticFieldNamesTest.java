/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
package com.codename1.python.transpiler.codegen;

import com.codename1.python.transpiler.ast.Node;
import com.codename1.python.transpiler.codegen.fixture.Constants;
import com.codename1.python.transpiler.jvm.JvmClassSource;
import com.codename1.python.transpiler.parser.Parser;
import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A program carries the constants it spells. `FontImage` has thousands of them,
/// and all of them went into every program that drew one icon.
class StaticFieldNamesTest {
    private static final String IMPORT =
            "from java.com.codename1.python.transpiler.codegen.fixture import Constants\n";

    @Test
    void onlyTheConstantsTheProgramSpells() throws Exception {
        String out = generate("print(Constants.FIRST)\n");
        assertTrue(out.contains("Constants.FIRST"), "the one it uses");
        assertEquals(-1, out.indexOf("Constants.SECOND"), "one it does not");
    }

    @Test
    void allOfThemForALookupByName() throws Exception {
        for (String use : new String[] {"getattr(Constants, 'SEC' + 'OND')", "hasattr(Constants, 'SECOND')",
            "list(map(getattr, [Constants], ['SECOND']))"}) {
            assertTrue(generate("print(" + use + ")\n").contains("Constants.SECOND"), use);
        }
        assertTrue(generate("import builtins\nprint(builtins.__dict__['getattr'](Constants, 'SEC' + 'OND'))\n")
                .contains("Constants.SECOND"), "a lookup function that is looked up itself");
        assertTrue(generate("from operator import attrgetter as get\nprint(get('SECOND')(Constants))\n")
                .contains("Constants.SECOND"), "attrgetter");
    }

    @Test
    void theOnesAFormatStringReads() throws Exception {
        String out = generate("print('{{x}} {0.SECOND:>4}'.format(Constants))\n");
        assertTrue(out.contains("Constants.SECOND"), "the field in the format string");
        assertEquals(-1, out.indexOf("Constants.FIRST"), "the one it does not name");
        assertTrue(generate("print('{0.in_}'.format(Constants))\n").contains("Constants.in"), "one named by a Python keyword");
    }

    @Test
    void allOfThemForAFormatStringInPieces() throws Exception {
        for (String format : new String[] {"'{0.' + 'SECOND}'", "'{0.%s}' % 'SECOND'"}) {
            assertTrue(generate("fmt = " + format + "\nprint(fmt.format(Constants))\n").contains("Constants.SECOND"), format);
        }
        assertEquals(-1, generate("print(Constants.FIRST, '{')\n").indexOf("Constants.SECOND"), "a brace alone");
    }

    private static String generate(String program) throws Exception {
        File classes = new File(Constants.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        ClassPathReader cp = new ClassPathReader(JvmClassSource.of(Collections.singletonList(classes)));
        Map<String, Node.Module> trees = new LinkedHashMap<String, Node.Module>();
        trees.put("app.py", Parser.parse(IMPORT + program, "app.py"));
        return JavaInteropGenerator.generate(trees, cp, "gen");
    }
}
