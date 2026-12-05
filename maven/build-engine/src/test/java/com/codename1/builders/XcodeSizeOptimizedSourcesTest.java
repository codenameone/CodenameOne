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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class XcodeSizeOptimizedSourcesTest {
    private static final List<String> GEN =
            XcodeSizeOptimizedSources.filePrefixes(" com.codenameone.devruntime.gen. , ");

    // The entry shapes ParparVM's project generator writes: no flags, and the
    // -fno-objc-arc one with a weak-link attribute.
    private static final String PLAIN = "\t\t0F6456DE18E9ABBC002F3D1D /* "
            + "com_codenameone_devruntime_gen_Interp_ui_Form.m */ = {isa = PBXBuildFile; fileRef = "
            + "0F6456DD18E9ABBC002F3D1D /* com_codenameone_devruntime_gen_Interp_ui_Form.m */;"
            + "settings = { };  };\n";
    private static final String NO_ARC = "\t\t0A18E9ABBC002F3D1D /* com_codenameone_devruntime_gen_X.m */"
            + " = {isa = PBXBuildFile; fileRef = 0B18E9ABBC002F3D1D /* com_codenameone_devruntime_gen_X.m */;"
            + " settings = {COMPILER_FLAGS = \"-fno-objc-arc\"; ATTRIBUTES = (Weak, ); }; };\n";

    @Test
    void prefixesBecomeFileNamePrefixes() {
        assertEquals(Collections.singletonList("com_codenameone_devruntime_gen_"), GEN);
        assertTrue(XcodeSizeOptimizedSources.filePrefixes(null).isEmpty());
        assertTrue(XcodeSizeOptimizedSources.filePrefixes(" , ").isEmpty());
    }

    @Test
    void addsTheFlagToAnEntryWithoutFlags() {
        assertEquals(PLAIN.replace("settings = { }", "settings = {COMPILER_FLAGS = \"-Oz\";  }"),
                XcodeSizeOptimizedSources.apply(PLAIN, GEN));
    }

    @Test
    void appendsToExistingFlagsSoTheyStillApply() {
        assertEquals(NO_ARC.replace("\"-fno-objc-arc\"", "\"-fno-objc-arc -Oz\""),
                XcodeSizeOptimizedSources.apply(NO_ARC, GEN));
    }

    @Test
    void leavesOtherSourcesHeadersAndReferencesAlone() {
        String other = PLAIN.replace("com_codenameone_devruntime_gen_", "com_codename1_ui_");
        String header = PLAIN.replace("Form.m", "Form.h");
        String fileRef = "\t\t0F6456DD18E9ABBC002F3D1D /* com_codenameone_devruntime_gen_Interp_ui_Form.m */"
                + " = {isa = PBXFileReference; path = \"com_codenameone_devruntime_gen_Interp_ui_Form.m\"; };\n";
        String project = other + header + fileRef;
        assertEquals(project, XcodeSizeOptimizedSources.apply(project, GEN));
    }

    @Test
    void applyingTwiceChangesNothingMore() {
        String once = XcodeSizeOptimizedSources.apply(PLAIN + NO_ARC, GEN);
        assertEquals(once, XcodeSizeOptimizedSources.apply(once, GEN));
    }

    @Test
    void noPrefixesMeansNoChange() {
        assertEquals(PLAIN, XcodeSizeOptimizedSources.apply(PLAIN, Collections.<String>emptyList()));
    }

    @Test
    void anyOfSeveralPrefixesMatches() {
        List<String> two = XcodeSizeOptimizedSources.filePrefixes("com.other.,com.codenameone.devruntime.gen.");
        assertEquals(Arrays.asList("com_other_", "com_codenameone_devruntime_gen_"), two);
        assertTrue(XcodeSizeOptimizedSources.apply(PLAIN, two).contains("\"-Oz\""));
    }
}
