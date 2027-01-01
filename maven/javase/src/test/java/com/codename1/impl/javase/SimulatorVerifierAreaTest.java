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
package com.codename1.impl.javase;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.BorderLayout;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// `sim_verify` reported a "zero-size-control" for every button scrolled out of view,
/// and for the empty lead button behind a tappable card: both have empty visible
/// bounds and neither is a control nobody can tap.
@CodenameOneTest
@DisabledIfSystemProperty(named = "java.awt.headless", matches = "true")
public class SimulatorVerifierAreaTest {
    private static final Rectangle EMPTY = new Rectangle(0, 0, 0, 0);

    @Test
    public void aControlScrolledOutOfViewHasArea() {
        Button b = new Button("Insert");
        b.setWidth(120);
        b.setHeight(40);
        assertFalse(SimulatorVerifier.hasNoArea(b, EMPTY));
    }

    @Test
    public void aLeadButtonIsTappedThroughItsCard() {
        Button lead = new Button("");
        Container card = new Container(new BorderLayout());
        card.add(BorderLayout.SOUTH, lead);
        card.setLeadComponent(lead);
        card.setWidth(300);
        card.setHeight(200);
        lead.setWidth(300);
        lead.setHeight(0);
        assertFalse(SimulatorVerifier.hasNoArea(lead, EMPTY));
    }

    @Test
    public void aControlWithNoSizeIsReported() {
        Button b = new Button("Lost");
        b.setWidth(120);
        b.setHeight(0);
        assertTrue(SimulatorVerifier.hasNoArea(b, new Rectangle(0, 0, 120, 0)));
        assertTrue(SimulatorVerifier.hasNoArea(null, EMPTY));
        assertFalse(SimulatorVerifier.hasNoArea(null, new Rectangle(0, 0, 10, 10)));
    }
}
