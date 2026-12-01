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
package com.codename1.art;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class FigmaClientRetryTest {

    @Test
    void aRefusalSaysHowLongFigmaAsksToWait() {
        // 398598 seconds is what a Starter-plan token was told after a few whole-file reads.
        assertEquals("Figma asks to wait 4 days", FigmaClient.retryAfter("398598"));
        assertEquals("Figma asks to wait 30 seconds", FigmaClient.retryAfter("30"));
        assertEquals("Figma asks to wait 10 minutes", FigmaClient.retryAfter("600"));
        assertEquals("Figma asks to wait 5 hours", FigmaClient.retryAfter("18000"));
        assertEquals("try again later", FigmaClient.retryAfter(null));
        assertEquals("try again later", FigmaClient.retryAfter("Wed, 21 Oct 2015 07:28:00 GMT"));
    }
}
