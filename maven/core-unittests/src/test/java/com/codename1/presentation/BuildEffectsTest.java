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
package com.codename1.presentation;

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Keynote's build effects and action builds: what an element looks like part way
/// through each, and that each survives a PPTX round trip.
class BuildEffectsTest extends UITestBase {
    private static SlideRenderer.ElementState at(Build b, float fraction) {
        Slide s = Decks.everything().slides.get(0);
        List<Build> one = new ArrayList<Build>();
        one.add(b);
        return SlideAnimation.states(s.withBuilds(one), 1, Math.round(b.duration * fraction))
                .get(b.elementId);
    }

    private static Build in(String effect) {
        return new Build("e", Build.ENTRANCE, effect, Build.ON_CLICK, 1000, 0, null);
    }

    private static Build act(String effect, float amount, float x, float y) {
        return new Build("e", Build.EMPHASIS, effect, Build.ON_CLICK, 1000, 0, null, amount, x, y);
    }

    @Test
    void entranceEffectsMidway() {
        SlideRenderer.ElementState d = at(in(Build.DISSOLVE), 0.4f);
        assertEquals(0, (d.alpha * 8) % 1, 1e-4, "dissolve fills in steps");
        assertTrue(d.alpha > 0 && d.alpha < 1);
        SlideRenderer.ElementState m = at(in(Build.MOVE_IN), 0.5f);
        assertTrue(m.dy > 0 && m.dy < 40 && m.alpha < 1, "move in rises into place");
        SlideRenderer.ElementState s = at(in(Build.SCALE), 0.5f);
        assertTrue(s.scale > 0.3f && s.scale < 0.7f, "scale grows from nothing: " + s.scale);
        SlideRenderer.ElementState p = at(in(Build.POP), 0.75f);
        assertTrue(p.scale > 1.05f, "pop overshoots: " + p.scale);
        assertEquals(1, at(in(Build.POP), 1).scale, 1e-4, "and settles");
    }

    @Test
    void actionBuildsMoveTurnScaleAndFade() {
        SlideRenderer.ElementState r = at(act(Build.ROTATE, 90, 0, 0), 1);
        assertEquals(90, r.rotation, 1e-3);
        SlideRenderer.ElementState half = at(act(Build.MOVE, 0, 200, 0), 0.5f);
        assertTrue(half.dx > 50 && half.dx < 150, "half way along");
        assertTrue(Math.abs(half.dy) > 5, "on an arc, not a line: " + half.dy);
        SlideRenderer.ElementState end = at(act(Build.MOVE, 0, 200, 0), 1);
        assertEquals(200, end.dx, 1e-3);
        assertEquals(0, end.dy, 1e-3);
        assertEquals(2, at(act(Build.SCALE, 2, 0, 0), 1).scale, 1e-4);
        assertEquals(0.3f, at(act(Build.OPACITY, 0.3f, 0, 0), 1).alpha, 1e-4);
        assertTrue(Math.abs(at(act(Build.JIGGLE, 0, 0, 0), 0.08f).rotation) > 1, "jiggles");
        assertEquals(0, at(act(Build.JIGGLE, 0, 0, 0), 1).rotation, 1e-3, "and settles");
        assertTrue(at(act(Build.PULSE, 0, 0, 0), 0.5f).scale > 1.1f, "pulses");
        // actions build on one another: a turn then a turn makes both
        Slide s = Decks.everything().slides.get(0);
        List<Build> two = new ArrayList<Build>();
        two.add(act(Build.ROTATE, 30, 0, 0));
        two.add(act(Build.ROTATE, 45, 0, 0).withTrigger(Build.AFTER_PREVIOUS));
        assertEquals(75, SlideAnimation.states(s.withBuilds(two), 1, 5000).get("e").rotation,
                1e-3);
    }

    @Test
    void buildsRoundTripThroughPptx() throws Exception {
        Presentation p = Decks.everything();
        Slide slide = p.slides.get(0);
        String id = slide.elements.get(0).id;
        List<Build> builds = new ArrayList<Build>();
        String[] effects = {Build.DISSOLVE, Build.MOVE_IN, Build.SCALE, Build.POP};
        for (int i = 0; i < effects.length; i++) {
            builds.add(new Build(id, Build.ENTRANCE, effects[i], Build.ON_CLICK, 700, 0, null));
        }
        builds.add(new Build(id, Build.EMPHASIS, Build.ROTATE, Build.AFTER_PREVIOUS, 800, 250,
                null, 90, 0, 0));
        builds.add(new Build(id, Build.EMPHASIS, Build.SCALE, Build.WITH_PREVIOUS, 800, 0, null,
                1.5f, 0, 0));
        builds.add(new Build(id, Build.EMPHASIS, Build.OPACITY, Build.ON_CLICK, 800, 0, null,
                0.25f, 0, 0));
        builds.add(new Build(id, Build.EMPHASIS, Build.MOVE, Build.ON_CLICK, 800, 0, null, 0,
                p.width / 4, p.height / 2));
        builds.add(new Build(id, Build.EMPHASIS, Build.JIGGLE, Build.ON_CLICK, 800, 0, null));
        builds.add(new Build(id, Build.EMPHASIS, Build.PULSE, Build.ON_CLICK, 800, 0, null));
        Presentation one = p.withSlide(0, slide.withBuilds(builds));
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        PptxWriter.write(one, bo, false);
        Presentation back = PptxReader.read(new ByteArrayInputStream(bo.toByteArray()));
        List<Build> read = back.slides.get(0).builds;
        assertEquals(builds.size(), read.size());
        for (int i = 0; i < builds.size(); i++) {
            Build a = builds.get(i);
            Build b = read.get(i);
            String what = a.kind + "/" + a.effect;
            assertEquals(a.kind, b.kind, what);
            assertEquals(a.effect, b.effect, what);
            assertEquals(a.trigger, b.trigger, what);
            assertEquals(a.duration, b.duration, what);
            assertEquals(a.delay, b.delay, what);
            assertEquals(a.amount, b.amount, 1e-3, what);
            assertEquals(a.toX, b.toX, 0.05, what);
            assertEquals(a.toY, b.toY, 0.05, what);
        }
    }
}
