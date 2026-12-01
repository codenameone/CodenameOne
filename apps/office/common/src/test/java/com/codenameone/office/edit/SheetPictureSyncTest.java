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

import com.codename1.collab.Op;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.SheetPicture;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Pictures on a sheet reach every replica: an insert, a move or resize, a delete, and
/// concurrent edits of each, converging on the same pictures everywhere.
@CodenameOneTest
public class SheetPictureSyncTest {
    private static final byte[] RED = {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};
    private static final byte[] BLUE = {(byte) 0x89, 'P', 'N', 'G', 4, 5, 6, 7};

    private static CollaborationTest.Replica[] pair() throws Exception {
        OfficeFile f = new OfficeFile(PartKind.SHEET, "Shared");
        CollaborationTest.Replica a = new CollaborationTest.Replica(f, "a");
        a.file.setPartData("root", a.editor.save());
        a.session.prepareSave();
        CollaborationTest.Replica b = new CollaborationTest.Replica(OfficeFile.read(a.file.toBytes()), "b");
        return new CollaborationTest.Replica[] {a, b};
    }

    private static Sheet sheet(CollaborationTest.Replica r) {
        return ((PartEditors.SheetEditor) r.editor).getWorkbook().getSheet(0);
    }

    private static void exchange(CollaborationTest.Replica a, CollaborationTest.Replica b) {
        List<Op> fromA = new ArrayList<Op>(a.outbox);
        List<Op> fromB = new ArrayList<Op>(b.outbox);
        a.outbox.clear();
        b.outbox.clear();
        a.session.receive(fromB);
        b.session.receive(fromA);
    }

    private static String dump(Sheet s) {
        StringBuilder b = new StringBuilder();
        for (SheetPicture p : s.getPictures()) {
            b.append(p.getRow()).append(',').append(p.getColumn()).append(' ').append(p.getRows()).append('x')
                    .append(p.getColumns()).append(' ').append(p.getMime()).append(' ').append(p.getName())
                    .append(' ').append(Arrays.toString(p.getData())).append('\n');
        }
        return b.toString();
    }

    private static void converged(CollaborationTest.Replica[] rs) {
        assertEquals(dump(sheet(rs[0])), dump(sheet(rs[1])), "the replicas' pictures differ");
    }

    @Test
    public void insertMoveAndDeleteReachTheOtherReplica() throws Exception {
        CollaborationTest.Replica[] rs = pair();
        sheet(rs[0]).addPicture(new SheetPicture(RED, "image/png", 2, 1, 4, 3).withName("logo"));
        exchange(rs[0], rs[1]);
        assertEquals(1, sheet(rs[1]).getPictures().size(), "the picture did not arrive");
        SheetPicture got = sheet(rs[1]).getPictures().get(0);
        assertTrue(Arrays.equals(RED, got.getData()), "the image bytes did not arrive");
        assertEquals("logo", got.getName());
        converged(rs);

        // a move and resize on the other replica comes back as the same picture
        Sheet sb = sheet(rs[1]);
        List<SheetPicture> l = sb.getPictures();
        l.set(0, l.get(0).withPlace(5, 4, 2, 2));
        sb.setPictures(l);
        exchange(rs[0], rs[1]);
        assertEquals(1, sheet(rs[0]).getPictures().size(), "a move added a picture");
        assertEquals(5, sheet(rs[0]).getPictures().get(0).getRow());
        assertEquals(2, sheet(rs[0]).getPictures().get(0).getColumns());
        converged(rs);

        // a row inserted above it on one replica moves it on both
        sheet(rs[0]).insertRows(0, 1);
        exchange(rs[0], rs[1]);
        assertEquals(6, sheet(rs[1]).getPictures().get(0).getRow(), "the picture did not follow its row");
        converged(rs);

        sheet(rs[0]).setPictures(new ArrayList<SheetPicture>());
        exchange(rs[0], rs[1]);
        assertEquals(0, sheet(rs[1]).getPictures().size(), "the delete did not arrive");
    }

    @Test
    public void concurrentEditsConverge() throws Exception {
        CollaborationTest.Replica[] rs = pair();
        // two inserts at once both land
        sheet(rs[0]).addPicture(new SheetPicture(RED, "image/png", 0, 0, 2, 2));
        sheet(rs[1]).addPicture(new SheetPicture(BLUE, "image/jpeg", 3, 3, 2, 2));
        exchange(rs[0], rs[1]);
        assertEquals(2, sheet(rs[0]).getPictures().size());
        converged(rs);

        // both move the same picture at once: one move wins on both
        for (int i = 0; i < 2; i++) {
            Sheet s = sheet(rs[i]);
            List<SheetPicture> l = s.getPictures();
            int red = Arrays.equals(RED, l.get(0).getData()) ? 0 : 1;
            l.set(red, l.get(red).withPlace(7 + i, 1, 2, 2));
            s.setPictures(l);
        }
        exchange(rs[0], rs[1]);
        assertEquals(2, sheet(rs[0]).getPictures().size());
        converged(rs);

        // one moves a picture while the other deletes the other one: both edits stand
        Sheet s0 = sheet(rs[0]);
        List<SheetPicture> l0 = s0.getPictures();
        int red0 = Arrays.equals(RED, l0.get(0).getData()) ? 0 : 1;
        l0.set(red0, l0.get(red0).withPlace(1, 6, 3, 3));
        s0.setPictures(l0);
        Sheet s1 = sheet(rs[1]);
        List<SheetPicture> l1 = s1.getPictures();
        l1.remove(Arrays.equals(BLUE, l1.get(0).getData()) ? 0 : 1);
        s1.setPictures(l1);
        exchange(rs[0], rs[1]);
        converged(rs);
        assertEquals(1, sheet(rs[0]).getPictures().size(), "the delete was lost");
        SheetPicture left = sheet(rs[1]).getPictures().get(0);
        assertTrue(Arrays.equals(RED, left.getData()));
        assertEquals(6, left.getColumn(), "the move was lost");
    }
}
