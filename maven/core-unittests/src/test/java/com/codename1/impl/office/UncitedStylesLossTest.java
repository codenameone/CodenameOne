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
package com.codename1.impl.office;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UncitedStylesLossTest {

    @Test
    void formatsNoCellNamesAndWhatOnlyTheyUseAreInert() {
        String xml = "<styleSheet><fills><fill><patternFill patternType=\"none\"/></fill>"
                + "<fill><patternFill patternType=\"gray125\"/></fill>"
                + "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFFFFF00\"/></patternFill></fill></fills>"
                + "<borders count=\"2\"><border/><border><left style=\"thin\"/></border></borders>"
                + "<cellXfs count=\"3\"><xf fontId=\"0\"><alignment vertical=\"bottom\" wrapText=\"0\"/></xf>"
                + "<xf fontId=\"0\" borderId=\"0\"><alignment horizontal=\"center\"/></xf>"
                + "<xf fillId=\"2\" borderId=\"1\"/></cellXfs></styleSheet>";
        Set<Integer> cited = new HashSet<Integer>();
        cited.add(Integer.valueOf(0));
        cited.add(Integer.valueOf(1));
        assertEquals("<styleSheet><fills><fill><patternFill patternType=\"none\"/></fill>"
                + "<fill><patternFill patternType=\"gray125\"/></fill></fills>"
                + "<borders count=\"2\"><border/></borders>"
                + "<cellXfs count=\"3\"><xf fontId=\"0\"></xf>"
                + "<xf fontId=\"0\" borderId=\"0\"><alignment horizontal=\"center\"/></xf></cellXfs></styleSheet>",
                PackagePassthrough.withoutUncitedStyles(xml, cited));
        // a cited format keeps its fill and border
        cited.add(Integer.valueOf(2));
        String kept = PackagePassthrough.withoutUncitedStyles(xml, cited);
        assertTrue(kept.indexOf("FFFFFF00") > 0 && kept.indexOf("<left style=\"thin\"/>") > 0);
    }
}
