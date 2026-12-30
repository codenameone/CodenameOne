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
package com.codename1.maven;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DbDatasourcesTest {
    private final Properties properties = new Properties();
    private final Map<String, String> env = new HashMap<String, String>();

    private String resolve(String value) {
        return DbDatasources.resolve(value, properties, env);
    }

    @Test
    void resolvesPlaceholdersInsideDefaults() {
        assertEquals("x/y", resolve("${A:${B:x}/y}"));
        properties.setProperty("B", "b");
        assertEquals("b/y", resolve("${A:${B:x}/y}"));
        env.put("A", "a");
        assertEquals("a", resolve("${A:${B:x}/y}"));
        assertEquals("a and b", resolve("${A} and ${B}"));
    }

    /// The cases of the backend's `ConfigTest.expandsNestedFallbacks`.
    @Test
    void readsPlaceholdersAsTheBackendDoes() {
        properties.setProperty("base", "/data");
        properties.setProperty("set", "x");
        properties.setProperty("name", "a");
        properties.setProperty("key.a", "found");
        properties.setProperty("indirect", "${base}/i");
        properties.setProperty("loop", "${U:${loop}}");
        assertEquals("/data/uploads", resolve("${U:${base}/uploads}"));
        assertEquals("/data/b/c!", resolve("${U:${V:${base}/b}/c}!"));
        assertEquals("x", resolve("${set:${V}}"));
        assertEquals("x", resolve("${set:{\"b\":1}}"));
        assertEquals("http://h:80", resolve("${U:${V:http}://h:80}"));
        assertEquals("{\"b\":{}}", resolve("${U:{\"b\":{}}}"));
        assertEquals("pa{ss//data", resolve("${U:pa{ss}/${base}"));
        assertEquals("found", resolve("${key.${name}}"));
        assertEquals("{\"p\":\"p{w\",\"h\":\"h\"}", resolve("{\"p\":\"${U:p{w}\",\"h\":\"${U:h}\"}"));
        assertEquals("[{\"b\":\"x\"}]//data", resolve("${U:[{\"b\":\"${set}\"}]}/${base}"));
        assertEquals("/data/i", resolve("${indirect}"));
        assertNull(resolve("${U:${V}/x}"));
        assertNull(resolve("${loop}"));
        env.put("set", "");
        assertEquals("x", resolve("${set}"));
    }

    @Test
    void anEmptyDefaultIsAValueAndAMissingOneIsNot() {
        assertEquals("a", resolve("a${X:}"));
        assertEquals("a", resolve("a${X:${Y:}}"));
        assertNull(resolve("a${X}"));
        assertNull(resolve("a${X:${Y}}"));
        assertNull(resolve("${X:}"));
        assertNull(resolve(null));
        assertEquals("a${X", resolve("a${X"));
    }
}
