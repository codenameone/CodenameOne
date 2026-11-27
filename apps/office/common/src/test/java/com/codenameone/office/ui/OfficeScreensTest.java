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
package com.codenameone.office.ui;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.CN;
import com.codename1.ui.util.Resources;
import com.codename1.ui.Form;
import com.codename1.ui.Display;
import com.codename1.ui.Image;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.animations.CommonTransitions;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.edit.PartEditor;
import com.codenameone.office.edit.PartEditors;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.server.LiveEditing;
import com.codenameone.office.sync.CollabSession;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The suite's screens, painted without a window and held against the
/// goldens in `apps/office/screenshots`.
///
/// Every capture is written to `target/screens`, which CI keeps as an
/// artifact. A screen with no golden passes and is only captured: that is how
/// one is made -- take the capture from a CI run, look at it, and commit it
/// as the golden. The goldens come from CI's Linux machines, since text is
/// drawn a little differently on each system.
///
/// The comparison is loose on purpose, as the Wayline sample's is: a pixel
/// counts as different only when a channel is far off, and a screen fails
/// only when a twentieth of it is. It is here to notice a screen that
/// changed, not a glyph.
@CodenameOneTest
public class OfficeScreensTest {
    private static final File OUT = new File("target/screens");
    private static final File GOLDENS = new File("../screenshots");

    /// The app's theme over a native one that has dark styles, as a device
    /// build merges them: the app's theme says `includeNativeBool`.
    @BeforeAll
    public static void installTheme() throws Exception {
        CN.callSeriallyAndWait(() -> {
            try {
                Resources nat = Resources.open("/AndroidMaterialTheme.res");
                UIManager.getInstance().setThemeProps(nat.getTheme(nat.getThemeResourceNames()[0]));
                Resources app = Resources.open("/theme.res");
                UIManager.getInstance().addThemeProps(app.getTheme(app.getThemeResourceNames()[0]));
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
    }

    private static PartEditor editor(PartKind kind) {
        return editor(new OfficeFile(kind, "Screen"));
    }

    private static PartEditor editor(OfficeFile file) {
        try {
            return PartEditors.open(file.getRoot().getKind(), file.getRoot().getData());
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static Form form(String title, PartEditor editor) {
        Form f = new Form(title, new BorderLayout());
        f.add(BorderLayout.CENTER, editor.getComponent());
        Appearance.decorate(editor.getComponent());
        return f;
    }

    /// Shows `f`, captures the screen, writes the capture and holds it
    /// against its golden. The screen is the simulator's, whatever size its
    /// skin gives it; a golden of another size fails.
    private static void shot(String name, boolean dark, Supplier<Form> make) throws Exception {
        Form[] shown = new Form[1];
        CN.callSeriallyAndWait(() -> {
            CN.setDarkMode(Boolean.valueOf(dark));
            UIManager.getInstance().refreshTheme();
            Form f = make.get();
            f.setTransitionInAnimator(CommonTransitions.createEmpty());
            f.setTransitionOutAnimator(CommonTransitions.createEmpty());
            f.show();
            shown[0] = f;
        });
        // the form paints on the EDT's next passes, not inside show()
        for (int pass = 0; pass < 5; pass++) {
            Thread.sleep(100);
            CN.callSeriallyAndWait(() -> shown[0].revalidate());
        }
        Image[] captured = new Image[1];
        CN.callSeriallyAndWait(() -> captured[0] = Display.getInstance().captureScreen());
        Image img = captured[0];
        int width = img.getWidth();
        int height = img.getHeight();
        int[] got = img.getRGB();
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, width, height, got, 0, width);
        assertTrue(OUT.isDirectory() || OUT.mkdirs(), "cannot write " + OUT);
        ImageIO.write(out, "png", new File(OUT, name + ".png"));
        File golden = new File(GOLDENS, name + ".png");
        if (!golden.isFile()) {
            return;
        }
        BufferedImage want = ImageIO.read(golden);
        assertEquals(want.getWidth(), width, name + ": width changed");
        assertEquals(want.getHeight(), height, name + ": height changed");
        int[] expected = want.getRGB(0, 0, width, height, null, 0, width);
        int off = 0;
        for (int iter = 0; iter < expected.length; iter++) {
            if (far(expected[iter], got[iter])) {
                off++;
            }
        }
        assertTrue(off * 20L <= expected.length, name + ": " + off + " of " + expected.length
                + " pixels differ from the golden");
    }

    private static boolean far(int a, int b) {
        return Math.abs(((a >> 16) & 0xff) - ((b >> 16) & 0xff)) > 60
                || Math.abs(((a >> 8) & 0xff) - ((b >> 8) & 0xff)) > 60
                || Math.abs((a & 0xff) - (b & 0xff)) > 60;
    }

    @Test
    public void theEditorsInTheLightTheme() throws Exception {
        for (PartKind kind : PartKind.values()) {
            shot("editor-" + kind.getId() + "-light", false, () -> form("Screen", editor(kind)));
        }
    }

    @Test
    public void theEditorsInTheDarkTheme() throws Exception {
        for (PartKind kind : PartKind.values()) {
            shot("editor-" + kind.getId() + "-dark", true, () -> form("Screen", editor(kind)));
        }
    }

    /// A shared spreadsheet with two others in it, one of them on a cell,
    /// while the connection is down and two edits wait on the device.
    @Test
    public void aSharedSpreadsheetWithCollaborators() throws Exception {
        shot("live-sheet-offline", false, OfficeScreensTest::sharedSheet);
    }

    private static Form sharedSheet() {
        OfficeFile file = new OfficeFile(PartKind.SHEET, "Budget");
        PartEditor editor = editor(file);
        Form f = form("Budget", editor);
        CollabSession[] session = new CollabSession[1];
        LiveEditing live = new LiveEditing(f, editor, session);
        CollabSession s = CollabSession.start(file, editor, "me", null);
        live.joined(s, "editor");
        Map<String, Object> peers = new HashMap<String, Object>();
        peers.put("type", "peers");
        peers.put("users", Arrays.asList("dana@office.example", "omar@office.example"));
        live.presence(peers);
        Map<String, Object> dana = new HashMap<String, Object>();
        dana.put("type", "presence");
        dana.put("user", "dana@office.example");
        dana.put("cell", "2:1");
        live.presence(dana);
        live.unsaved(2);
        live.state("offline");
        return f;
    }
}
