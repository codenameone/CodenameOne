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
package com.codenameone.office.sync;


import com.codename1.collab.CollabDocument;
import com.codename1.collab.Op;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.PresentationModel;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.Document;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Two replicas of a deck editing at once, with operations arriving one at a time.
@CodenameOneTest
public class DeckSyncConcurrentTest {

    @Test
    public void aSlideHalfArrivedSurvivesALocalEdit() throws Exception {
        CollabDocument a = new CollabDocument("a");
        Presentation start = new Presentation();
        PresentationModel ma = new PresentationModel(start);
        ma.addSlide(0);
        DeckSync sa = new DeckSync(ma, a, "root/");
        sa.seed();
        CollabDocument b = CollabDocument.fromSnapshot("b", a.snapshot());
        PresentationModel mb = new PresentationModel(new Presentation());
        DeckSync sb = new DeckSync(mb, b, "root/");
        sb.load();
        assertEquals(1, mb.getSlideCount());

        // both add a slide; b receives a's operations up to the slide's place in the list, not
        // yet its shell, and edits its notes before the rest arrives
        String fromA = ma.addSlide(1);
        String fromB = mb.addSlide(1);
        List<Op> aOps = a.opsSince(b.getVersion());
        int place = 0;
        while (com.codename1.collab.OpCodec.encode(aOps.get(place)).indexOf("root/slides") < 0) {
            place++;
        }
        b.receiveAll(aOps.subList(0, place + 1));
        assertEquals(2, mb.getSlideCount(), "the half-arrived slide is not shown yet");
        mb.setNotes(0, Document.fromString("Notes by b", Document.Format.TEXT).blocks);
        b.receiveAll(aOps.subList(place + 1, aOps.size()));
        a.receiveAll(b.opsSince(a.getVersion()));

        assertEquals(3, ma.getSlideCount(), "a keeps both new slides");
        assertEquals(3, mb.getSlideCount(), "b keeps both new slides");
        assertEquals(1, count(ma, fromB), "b's slide reached a");
        assertEquals(1, count(mb, fromA), "a's slide reached b");
    }

    private static int count(PresentationModel m, String id) {
        int n = 0;
        for (int i = 0; i < m.getSlideCount(); i++) {
            if (m.getSlide(i).id.equals(id)) {
                n++;
            }
        }
        return n;
    }
}
