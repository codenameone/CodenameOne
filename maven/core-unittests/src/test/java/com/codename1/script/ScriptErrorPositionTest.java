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

package com.codename1.script;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// Syntax errors name the exact place in the source: line, column and the offending token's
/// offsets, for JavaScript and Python alike.
public class ScriptErrorPositionTest {
    private static ScriptException compileError(ScriptEngine e, String src) {
        try {
            e.compile(src);
        } catch (ScriptException ex) {
            return ex;
        }
        fail("expected a syntax error in " + src);
        return null;
    }

    @Test
    public void javascriptErrorsCarryColumnAndOffsets() {
        String src = "var a = 1;\nvar b = (;\n";
        ScriptException ex = compileError(ScriptEngine.javascript(), src);
        assertEquals(2, ex.getLine());
        assertEquals(10, ex.getColumn());
        assertEquals(src.indexOf("(;") + 1, ex.getStartOffset());
        assertEquals(ex.getStartOffset() + 1, ex.getEndOffset());
        assertTrue(ex.getMessage().contains("(line 2)"), ex.getMessage());
    }

    @Test
    public void aMultiCharacterTokenSpansItsWholeText() {
        String src = "let x = 1 return;\n";
        ScriptException ex = compileError(ScriptEngine.javascript(), src);
        assertEquals(1, ex.getLine());
        assertEquals(src.indexOf("return") + 1, ex.getColumn());
        assertEquals("return", src.substring(ex.getStartOffset(), ex.getEndOffset()));
    }

    @Test
    public void pythonErrorsCarryColumnAndOffsets() {
        String src = "x = 1\nif x\n    print(x)\n";
        ScriptException ex = compileError(ScriptEngine.python(), src);
        assertEquals(2, ex.getLine());
        assertEquals(5, ex.getColumn(), "the missing ':' is reported where the line ends");
        assertEquals(src.indexOf("x\n    ") + 1, ex.getStartOffset());
    }

    @Test
    public void lexerErrorsCarryAColumnToo() {
        String src = "x = 1\ny = 'open\n";
        ScriptException ex = compileError(ScriptEngine.python(), src);
        assertEquals(2, ex.getLine());
        assertTrue(ex.getColumn() > 0, "column " + ex.getColumn());
        assertTrue(ex.getStartOffset() >= src.indexOf('y'), "offset " + ex.getStartOffset());
    }

    @Test
    public void runtimeErrorsKeepOnlyTheirLine() {
        ScriptException ex = new ScriptException("TypeError: x", 3, null);
        assertEquals(0, ex.getColumn());
        assertEquals(-1, ex.getStartOffset());
        assertEquals(-1, ex.getEndOffset());
    }
}
