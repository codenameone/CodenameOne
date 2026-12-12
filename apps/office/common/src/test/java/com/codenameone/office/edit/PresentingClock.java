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
package com.codenameone.office.edit;

/// Reaches `Presenting`'s package-private clock from the journey tests, so the control
/// bar's auto-hide is driven by an explicit tick rather than by waiting.
public final class PresentingClock {
    private PresentingClock() {
    }

    /// Freezes the show's clock at `millis`.
    public static void set(Presenting p, long millis) {
        p.setClock(millis);
    }

    /// Runs the show's auto-hide check against the frozen clock.
    public static void tick(Presenting p) {
        p.tickControls();
    }

    /// Freezes a presenter display's clock at `millis`.
    public static void set(PresenterView v, long millis) {
        v.setClock(millis);
    }

    /// Drags a presenter display's divider to an absolute x.
    public static void dragDivider(PresenterView v, int absoluteX) {
        v.dragDividerTo(absoluteX);
    }
}
