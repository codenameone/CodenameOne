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

import java.io.File;
import java.util.Collections;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/// A class directory is read by exact name. On a case insensitive file
/// system (macOS, Windows) the file `Route$Landmark.class` also answers to
/// `Route$LANDMARK.class`, so `Route.LANDMARK`, an int constant, was taken
/// for the nested class: the generated interop named a class that does not
/// exist and the application's build failed in javac. The Dash template's
/// `CityRoute` has exactly that pair.
public class ClassPathReaderTest {
    /// The shape that broke: a nested class and a constant spelled with the
    /// same letters.
    public static final class Route {
        public static final int LANDMARK = 0;

        public static final class Landmark {
            public int kind;
        }
    }

    @Test
    public void aConstantIsNotTakenForANestedClassOfTheSameLetters() throws Exception {
        File classes = new File(Route.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        ClassPathReader reader = new ClassPathReader(com.codename1.python.transpiler.jvm.JvmClassSource.of(Collections.singletonList(classes)));
        String route = Route.class.getName().replace('.', '/');
        assertNotNull(reader.find(route + "$Landmark"), "the nested class is found");
        assertNull(reader.find(route + "$LANDMARK"), "a name differing only in case is no class");
    }
}
