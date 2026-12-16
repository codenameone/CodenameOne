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
package com.codenameone.office.storage;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.TextField;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Browsing into a drive folder, creating one inside it, and saving there.
@CodenameOneTest
public class FolderPickerTest {
    private static Component find(Container c, String text) {
        for (Component k : c) {
            if (k instanceof Button && text.equals(((Button) k).getText())) {
                return k;
            }
            if (k instanceof TextField && text.equals(((TextField) k).getHint())) {
                return k;
            }
        }
        return null;
    }

    private static void press(Component b) {
        if (b instanceof Button) {
            for (Object l : ((Button) b).getListeners()) {
                if (l instanceof ActionListener) {
                    ((ActionListener) l).actionPerformed(new ActionEvent(b));
                }
            }
        }
    }

    @Test
    public void opensAFolderCreatesOneInsideAndSavesThere() throws IOException {
        CloudFoldersTest.Fake f = new CloudFoldersTest.Fake()
                .answer(200, "{\"value\":[{\"id\":\"p\",\"name\":\"Plans\",\"folder\":{},"
                        + "\"parentReference\":{\"driveId\":\"D\"}}]}")
                .answer(200, "{\"value\":[]}")
                .answer(201, "{\"id\":\"q4\",\"parentReference\":{\"driveId\":\"D\"}}")
                .answer(200, "{\"value\":[]}").answer(200, "{\"value\":[]}");
        FolderPicker p = new FolderPicker(new OneDriveProvider(f, () -> "tok"));
        final String[] picked = {"none"};
        Container body = new Container();
        FolderPicker.Picked done = id -> picked[0] = id;
        p.fill(body, done);
        press(find(body, "Plans"));
        assertEquals("D|p", p.current());
        ((TextField) find(body, "Folder name")).setText("Q4");
        press(find(body, FolderPicker.NEW_FOLDER));
        assertTrue(f.calls.get(2).contains("/drives/D/items/p/children"), f.calls.get(2));
        press(find(body, FolderPicker.SAVE_HERE));
        assertEquals("D|q4", picked[0]);
        press(find(body, FolderPicker.UP));
        assertEquals("D|p", p.current());
    }
}
