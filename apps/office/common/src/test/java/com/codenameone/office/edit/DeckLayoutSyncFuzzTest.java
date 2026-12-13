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

import com.codename1.presentation.Fill;
import com.codename1.presentation.LineStyle;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.PresentationModel;
import com.codename1.presentation.ShapeElement;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.collab.Op;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/// Slide layouts and the master are shared: replicas editing them at random, hearing each
/// other at random, end with the same layouts, master and slides.
@CodenameOneTest
public class DeckLayoutSyncFuzzTest {

    private static PresentationModel model(CollaborationTest.Replica r) {
        return ((PartEditors.DeckEditor) r.editor).getModel();
    }

    private static void round(CollaborationTest.Replica[] rs) {
        List<List<Op>> said = new ArrayList<List<Op>>();
        for (CollaborationTest.Replica r : rs) {
            said.add(new ArrayList<Op>(r.outbox));
            r.outbox.clear();
        }
        for (int to = 0; to < rs.length; to++) {
            for (int from = 0; from < rs.length; from++) {
                if (from != to && !said.get(from).isEmpty()) {
                    rs[to].session.receive(said.get(from));
                }
            }
        }
    }

    private static Slide master(int bg, float y) {
        return new Slide("m1", "Master", Fill.solid(bg), Arrays.<SlideElement>asList(
                new ShapeElement("mt", "Title", "rect", 40, y, 880, 80, 0, false, false,
                        Fill.NO_FILL, LineStyle.NONE, null, ShapeElement.TITLE, null)),
                null, null, null, false);
    }

    private static void edit(Random rnd, PresentationModel m, int tag) {
        Presentation p = m.getPresentation();
        int n = p.getLayouts().size();
        int what = rnd.nextInt(5);
        if (what == 0 || n == 0) {
            Slide l = new Slide("l" + tag, "L" + tag, Fill.solid(0xff000000 | rnd.nextInt(0xffffff)),
                    new ArrayList<SlideElement>(), null, null, null, false);
            m.setPresentation(p.withLayoutChanged(n, l));
        } else if (what == 1) {
            m.setPresentation(p.withLayoutChanged(rnd.nextInt(n), null));
        } else if (what == 2) {
            int i = rnd.nextInt(n);
            m.setPresentation(p.withLayoutChanged(i, p.getLayouts().get(i).withLayout("R" + tag)));
        } else if (what == 3) {
            m.setPresentation(p.withMasterChanged(master(0xff000000 | rnd.nextInt(0xffffff),
                    rnd.nextInt(300))));
        } else if (!p.getSlides().isEmpty()) {
            m.setPresentation(p.withLayoutApplied(0, p.getLayouts().get(rnd.nextInt(n)).layout));
        }
    }

    private static String dump(PresentationModel m) {
        Presentation p = m.getPresentation();
        return p.getLayouts() + " / " + p.getMaster() + " / " + p.getSlides();
    }

    @Test
    public void twoReplicasConvergeAfterLayoutEdits() throws Exception {
        for (long seed = 1; seed <= 60; seed++) {
            byte[] bytes = new OfficeFile(PartKind.DECK, "D").toBytes();
            CollaborationTest.Replica[] rs = {
                new CollaborationTest.Replica(OfficeFile.read(bytes), "a"),
                new CollaborationTest.Replica(OfficeFile.read(bytes), "b")};
            Random rnd = new Random(seed);
            for (int step = 0; step < 20; step++) {
                edit(rnd, model(rs[rnd.nextInt(2)]), step);
                if (rnd.nextInt(3) == 0) {
                    round(rs);
                }
            }
            round(rs);
            assertNotNull(model(rs[0]).getPresentation());
            assertEquals(dump(model(rs[0])), dump(model(rs[1])), "seed " + seed);
            assertEquals(model(rs[0]).getPresentation().getLayouts(),
                    model(rs[1]).getPresentation().getLayouts(), "seed " + seed);
        }
    }

    private static Slide layout(String id, int bg) {
        return new Slide(id, "N" + id, Fill.solid(bg), Arrays.<SlideElement>asList(
                new ShapeElement(id + "t", "Title", "rect", 40, 40, 880, 80, 0, false, false,
                        Fill.NO_FILL, LineStyle.NONE, null, ShapeElement.TITLE, null),
                new ShapeElement(id + "b", "Body", "rect", 40, 140, 880, 300, 0, false, false,
                        Fill.NO_FILL, LineStyle.NONE, null, ShapeElement.BODY, null)),
                null, null, null, false);
    }

    private static CollaborationTest.Replica[] sharedDeck(int layouts) throws Exception {
        byte[] bytes = new OfficeFile(PartKind.DECK, "D").toBytes();
        CollaborationTest.Replica[] rs = {
            new CollaborationTest.Replica(OfficeFile.read(bytes), "a"),
            new CollaborationTest.Replica(OfficeFile.read(bytes), "b")};
        PresentationModel m = model(rs[0]);
        Presentation p = m.getPresentation();
        for (int i = 0; i < layouts; i++) {
            p = p.withLayoutChanged(i, layout("x" + i, 0xff000000 | i));
        }
        m.setPresentation(p.withMasterChanged(master(0xff101010, 20)));
        round(rs);
        assertEquals(dump(model(rs[0])), dump(model(rs[1])));
        return rs;
    }

    private static Slide moved(Slide l, int element, float y) {
        List<SlideElement> els = new ArrayList<SlideElement>(l.elements);
        SlideElement e = els.get(element);
        els.set(element, e.withBounds(e.x, y, e.width, e.height));
        return l.withElements(els);
    }

    /// Replicas each editing their own layouts, and the master, between rounds: nobody's
    /// edit is lost, where a single shared value kept only one replica's set.
    @Test
    public void disjointLayoutEditsAreAllKept() throws Exception {
        for (long seed = 1; seed <= 40; seed++) {
            CollaborationTest.Replica[] rs = sharedDeck(6);
            Random rnd = new Random(seed);
            float[] expect = new float[6];
            for (int step = 0; step < 24; step++) {
                int who = rnd.nextInt(2);
                PresentationModel m = model(rs[who]);
                Presentation p = m.getPresentation();
                // replica a owns the even layouts, b the odd ones
                int i = who + 2 * rnd.nextInt(3);
                float y = 100 + step;
                m.setPresentation(p.withLayoutChanged(i, moved(p.getLayouts().get(i), 0, y)));
                expect[i] = y;
                if (who == 1 && rnd.nextInt(4) == 0) {
                    m.setPresentation(m.getPresentation().withMaster(master(0xff202020, y)));
                }
                if (rnd.nextInt(5) == 0) {
                    round(rs);
                }
            }
            round(rs);
            assertEquals(dump(model(rs[0])), dump(model(rs[1])), "seed " + seed);
            for (int i = 0; i < 6; i++) {
                if (expect[i] != 0) {
                    assertEquals(expect[i], model(rs[0]).getPresentation().getLayouts().get(i).elements.get(0).y,
                            0.001f, "seed " + seed + " layout " + i);
                }
            }
        }
    }

    /// Two replicas moving different placeholders of one layout at once both keep their move.
    @Test
    public void samePlaceholderLayoutEditsMergePerPlaceholder() throws Exception {
        CollaborationTest.Replica[] rs = sharedDeck(2);
        PresentationModel a = model(rs[0]);
        PresentationModel b = model(rs[1]);
        a.setPresentation(a.getPresentation().withLayoutChanged(1, moved(a.getPresentation().getLayouts().get(1), 0, 77)));
        b.setPresentation(b.getPresentation().withLayoutChanged(1, moved(b.getPresentation().getLayouts().get(1), 1, 222)));
        round(rs);
        for (CollaborationTest.Replica r : rs) {
            Slide l = model(r).getPresentation().getLayouts().get(1);
            assertEquals(77f, l.elements.get(0).y, 0.001f);
            assertEquals(222f, l.elements.get(1).y, 0.001f);
        }
    }
}
