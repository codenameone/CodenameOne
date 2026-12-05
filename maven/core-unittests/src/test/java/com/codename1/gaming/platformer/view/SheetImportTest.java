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
package com.codename1.gaming.platformer.view;

import com.codename1.gaming.platformer.MovementState;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Image;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// A sheet as Aseprite exports it (rows layout, 4 columns of 32x32).
class SheetImportTest extends UITestBase {
    private static String frame(int x, int y, int ms) {
        return "{\"filename\":\"f\",\"frame\":{\"x\":" + x + ",\"y\":" + y + ",\"w\":32,\"h\":32},\"rotated\":false,"
                + "\"trimmed\":false,\"duration\":" + ms + "}";
    }

    private static final String JSON = "{\"frames\":[" + frame(0, 0, 200) + "," + frame(32, 0, 200) + ","
            + frame(64, 0, 100) + "," + frame(96, 0, 100) + "," + frame(0, 32, 100) + "," + frame(32, 32, 100)
            + "," + frame(64, 32, 50) + "],\"meta\":{\"app\":\"https://www.aseprite.org/\",\"frameTags\":["
            + "{\"name\":\"idle\",\"from\":0,\"to\":1,\"direction\":\"forward\"},"
            + "{\"name\":\"Run\",\"from\":2,\"to\":5,\"direction\":\"pingpong\"},"
            + "{\"name\":\"jump\",\"from\":6,\"to\":6,\"direction\":\"forward\"},"
            + "{\"name\":\"attack\",\"from\":2,\"to\":3,\"direction\":\"forward\"}]}}";

    @Test
    void tagsBecomeClipsForTheirStates() {
        SheetImport s = SheetImport.read(Image.createImage(128, 64, 0xff00ff00), JSON);
        assertEquals(32, s.getSheet().getFrameWidth());
        ActorAnimator a = s.getAnimator();
        ActorAnimator.Clip idle = a.clipFor(MovementState.IDLE);
        assertEquals(0, idle.frameAt(0));
        assertEquals(1, idle.frameAt(12), "200 ms is 12 ticks");
        ActorAnimator.Clip run = a.clipFor(MovementState.RUNNING);
        int[] seen = new int[6];
        for (int i = 0; i < 6; i++) {
            seen[i] = run.frameAt(i * 6);
        }
        assertArrayEquals(new int[] {2, 3, 4, 5, 4, 3}, seen, "ping-pong");
        assertSame(a.clipFor(MovementState.JUMPING), a.clipFor(MovementState.FALLING), "fall falls back to jump");
        assertEquals(6, a.clipFor(MovementState.JUMPING).frameAt(1000), "jump plays once");
        assertTrue(s.getClips().containsKey("attack"));
        assertNull(SheetImport.stateFor("attack"));
    }

    @Test
    void refusesTrimmedSheets() {
        assertThrows(IllegalArgumentException.class, () -> SheetImport.read(Image.createImage(128, 64, 0),
                JSON.replaceFirst("\"trimmed\":false", "\"trimmed\":true")));
    }
}
