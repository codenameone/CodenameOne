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

import com.codename1.gaming.GameCamera;
import com.codename1.gaming.platformer.MovementState;
import com.codename1.gaming.platformer.WorldEvent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PlatformViewLogicTest {

    @Test
    void cameraStaysStillInsideTheDeadZoneAndFollowsOutsideIt() {
        GameCamera cam = new GameCamera();
        cam.setViewSize(200, 100);
        cam.setBounds(0, 0, 2000, 500);
        cam.setLookAhead(0);
        cam.setSmoothing(0);
        cam.snapTo(500, 250);
        double x0 = cam.getViewX();
        cam.follow(505, 250, 1, 1 / 60.0);
        assertEquals(x0, cam.getViewX(), 1e-9, "inside the dead zone");
        cam.follow(700, 250, 1, 1 / 60.0);
        assertTrue(cam.getViewX() > x0 + 150, "followed out of the dead zone");
    }

    @Test
    void cameraNeverLeavesTheLevel() {
        GameCamera cam = new GameCamera();
        cam.setViewSize(200, 100);
        cam.setBounds(0, 0, 1000, 300);
        cam.snapTo(5, 5);
        assertEquals(0, cam.getViewX(), 1e-9);
        assertEquals(0, cam.getViewY(), 1e-9);
        cam.snapTo(5000, 5000);
        assertEquals(800, cam.getViewX(), 1e-9);
        assertEquals(200, cam.getViewY(), 1e-9);
        cam.setBounds(0, 0, 100, 50);
        cam.snapTo(0, 0);
        assertEquals(-50, cam.getViewX(), 1e-9, "a level narrower than the view is centered");
        assertEquals(-50, cam.getViewY(), 1e-9, "a level shorter than the view keeps its floor on the bottom edge");
    }

    @Test
    void shakeFadesOut() {
        GameCamera cam = new GameCamera();
        cam.setViewSize(200, 100);
        cam.setBounds(-10000, -10000, 10000, 10000);
        cam.setSmoothing(0);
        cam.setLookAhead(0);
        cam.snapTo(0, 0);
        double base = cam.getViewX();
        cam.shake(10, 0.5);
        boolean moved = false;
        for (int i = 0; i < 10; i++) {
            cam.follow(0, 0, 1, 1 / 60.0);
            moved |= Math.abs(cam.getViewX() - base) > 0.01;
        }
        assertTrue(moved);
        for (int i = 0; i < 60; i++) {
            cam.follow(0, 0, 1, 1 / 60.0);
        }
        assertEquals(base, cam.getViewX(), 1e-9);
    }

    @Test
    void animatorBorrowsRelatedClips() {
        ActorAnimator a = new ActorAnimator()
                .set(MovementState.IDLE, 10, true, 0, 1)
                .set(MovementState.WALKING, 5, true, 2, 3, 4)
                .set(MovementState.JUMPING, 1, false, 7);
        ActorAnimator.Track t = new ActorAnimator.Track();
        t.tick(MovementState.RUNNING);
        assertEquals(2, a.frameFor(t), "running borrows walking");
        for (int i = 0; i < 5; i++) {
            t.tick(MovementState.RUNNING);
        }
        assertEquals(3, a.frameFor(t));
        t.tick(MovementState.GLIDING);
        assertEquals(7, a.frameFor(t), "gliding borrows jumping");
        t.tick(MovementState.SWIMMING);
        assertEquals(7, a.frameFor(t), "swimming -> falling -> jumping");
        t.tick(MovementState.CROUCHING);
        assertEquals(0, a.frameFor(t), "crouching falls back to idle");
        for (MovementState s : MovementState.values()) {
            assertNotNull(a.clipFor(s), s.name());
        }
    }

    @Test
    void nonLoopingClipsHoldTheLastFrame() {
        ActorAnimator.Clip c = new ActorAnimator.Clip(new int[] {4, 5, 6}, 2, false);
        assertEquals(4, c.frameAt(0));
        assertEquals(6, c.frameAt(100));
        ActorAnimator.Clip l = new ActorAnimator.Clip(new int[] {4, 5, 6}, 2, true);
        assertEquals(4, l.frameAt(6));
    }

    @Test
    void feedbackPlaysSoundsAndShakesOnlyForThePlayer() {
        final List<String> played = new ArrayList<String>();
        Feedback.Sink sink = new Feedback.Sink() {
            @Override
            public void sound(String name, double x, double y) {
                played.add(name);
            }

            @Override
            public void burst(double x, double y, int count, int color) {
                played.add("burst" + count);
            }
        };
        Feedback f = new Feedback();
        GameCamera cam = new GameCamera();
        cam.setViewSize(100, 100);
        cam.setBounds(-1000, -1000, 1000, 1000);
        cam.setSmoothing(0);
        cam.snapTo(0, 0);
        f.react(new WorldEvent(WorldEvent.HURT, 0, 0, "slime", null), false, cam, sink);
        assertEquals(0, f.getFlash(), "an enemy's hurt does not flash");
        f.react(new WorldEvent(WorldEvent.HURT, 0, 0, "hero", null), true, cam, sink);
        assertTrue(played.contains("hurt"));
        assertNotEquals(0, f.getFlash());
        f.update(1);
        assertEquals(0, f.getFlash(), "faded");
        f.setIntensity(0);
        f.react(new WorldEvent(WorldEvent.COMPLETE, 0, 0, "hero", null), true, cam, sink);
        assertEquals(0, f.getFlash(), "reduce motion");
        assertTrue(played.contains("complete"), "sound still plays");
    }
}
