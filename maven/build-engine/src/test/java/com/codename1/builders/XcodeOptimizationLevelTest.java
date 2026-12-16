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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class XcodeOptimizationLevelTest {
    private static final String PROJECT = "\t\t\t\tGCC_OPTIMIZATION_LEVEL = 0;\n"
            + "\t\t\t\tGCC_PREPROCESSOR_DEFINITIONS = \"DEBUG=1\";\n"
            + "\t\t\t\tGCC_OPTIMIZATION_LEVEL = 3;\n"
            + "\t\t\t\tGCC_OPTIMIZATION_LEVEL = s;\n";

    @Test
    void optimizedConfigurationsTakeTheLevelAndDebugStaysUnoptimized() {
        assertEquals("\t\t\t\tGCC_OPTIMIZATION_LEVEL = 0;\n"
                + "\t\t\t\tGCC_PREPROCESSOR_DEFINITIONS = \"DEBUG=1\";\n"
                + "\t\t\t\tGCC_OPTIMIZATION_LEVEL = z;\n"
                + "\t\t\t\tGCC_OPTIMIZATION_LEVEL = z;\n",
                XcodeOptimizationLevel.apply(PROJECT, "z"));
    }

    @Test
    void applyingTwiceChangesNothing() {
        String once = XcodeOptimizationLevel.apply(PROJECT, "z");
        assertEquals(once, XcodeOptimizationLevel.apply(once, "z"));
    }

    @Test
    void aProjectWithoutTheSettingIsUnchanged() {
        String pbx = "\t\t\t\tSDKROOT = iphoneos;\n";
        assertEquals(pbx, XcodeOptimizationLevel.apply(pbx, "z"));
    }

    @Test
    void onlyClangLevelsAreValid() {
        assertTrue(XcodeOptimizationLevel.isValid("z"));
        assertTrue(XcodeOptimizationLevel.isValid("s"));
        assertTrue(XcodeOptimizationLevel.isValid("3"));
        assertTrue(XcodeOptimizationLevel.isValid("fast"));
        assertFalse(XcodeOptimizationLevel.isValid("Oz"));
        assertFalse(XcodeOptimizationLevel.isValid("4"));
        assertFalse(XcodeOptimizationLevel.isValid(""));
    }
}
