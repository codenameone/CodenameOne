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
package com.codename1.settings;

import com.codename1.settings.hints.HintDescriptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class HintDescriptionsTest {
    @Test
    public void markupIsReadAsItsWords() {
        assertEquals("Left alone, this follows release rather than a fixed value.",
                HintDescriptions.plain("Left alone, this follows [#release] rather than a fixed value."));
        assertEquals("Described in this issue",
                HintDescriptions.plain("Described in https://github.com/codenameone/CodenameOne/issues/1480[this issue]"));
        assertEquals("a file: URL tests a local scripts/ai-natives/build.sh output.",
                HintDescriptions.plain("a `file:` URL tests a local `scripts/ai-natives/build.sh` output."));
        assertEquals("See signing and ios.teamId.",
                HintDescriptions.plain("See <<signing-section,signing>> and <<ios.teamId>>."));
    }

    @Test
    public void sourceLineBreaksAreNotLayout() {
        assertEquals("Whether to include the debug version. Left alone, it follows the build.",
                HintDescriptions.plain("Whether to include the debug version.\n Left alone, it follows the build."));
    }

    @Test
    public void aBareUrlAndPlainBracketsAreKept() {
        assertEquals("See https://example.com/a for the list [optional].",
                HintDescriptions.plain("See https://example.com/a for the list [optional]."));
        assertEquals("", HintDescriptions.plain(null));
    }
}
