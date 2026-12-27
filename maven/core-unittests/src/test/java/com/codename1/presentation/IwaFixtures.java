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
package com.codename1.presentation;

import com.codename1.presentation.KeynoteReaderTest.Archive;
import com.codename1.presentation.KeynoteReaderTest.Pb;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/// Keynote and Pages packages for tests outside this package. No real file of either format is
/// in the tree, so these are the synthetic ones the reader tests build.
public final class IwaFixtures {
    private IwaFixtures() {
    }

    /// A deck of shapes, text, a picture and slide thumbnails.
    public static byte[] keynote() throws IOException {
        return KeynoteReaderTest.pack(KeynoteReaderTest.deck(5), true);
    }

    /// A document body of two formatted paragraphs, an anchored picture and a text box.
    public static byte[] pages() throws IOException {
        Archive a = new Archive();
        a.add(50, 2001, new Pb().v(1, 3).s(3, "A text box whose text is longer than the body is"));
        a.add(51, 2001, new Pb().s(3, "Hello world\nSecond\ufffc line").m(8,
                new Pb().m(1, new Pb().v(1, 0).ref(2, 61)).m(1, new Pb().v(1, 5))));
        a.add(61, 2021, new Pb().m(11, new Pb().v(1, 1).f(3, 20)));
        Map<String, byte[]> e = new LinkedHashMap<String, byte[]>();
        e.put("Index/Document.iwa", KeynoteReaderTest.iwa(a.raw()));
        e.put("preview.jpg", KeynoteReaderTest.THUMB);
        return KeynoteReaderTest.zip(e);
    }
}
