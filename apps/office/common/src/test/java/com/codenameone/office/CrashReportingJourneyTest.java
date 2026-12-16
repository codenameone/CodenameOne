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
package com.codenameone.office;

import com.codename1.crash.CrashProtection;
import com.codename1.crash.CrashTestHook;
import com.codename1.io.Preferences;
import com.codename1.io.Storage;
import com.codename1.io.Util;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.crash.CrashReports;
import com.codenameone.office.crash.CrashReportsSetting;
import com.codenameone.office.ui.Appearance;
import com.codenameone.office.ui.OfficeScreensTest;
import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Crash reporting in the running app: an exception the EDT handler consumes is still
/// captured and scrubbed, the document stays open, nothing leaves the device until the
/// person agrees, and the consent banner is offered once.
///
/// Uploads go to a local fake server only; the endpoint is replaced before the app installs
/// crash protection, and uploads are switched off after every test.
@CodenameOneTest
public class CrashReportingJourneyTest {
    private static OfficeApp app;
    private static HttpServer fake;
    private static final List<String> RECEIVED = Collections.synchronizedList(new ArrayList<String>());

    @BeforeAll
    public static void start() throws Exception {
        fake = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        fake.createContext("/", ex -> {
            try (InputStream in = ex.getRequestBody()) {
                RECEIVED.add(new String(Util.readInputStream(in), "UTF-8"));
            }
            ex.sendResponseHeaders(200, -1);
            ex.close();
        });
        fake.start();
        // before anything installs crash protection: no test may reach the real service
        CrashTestHook.endpoint("http://127.0.0.1:" + fake.getAddress().getPort() + "/crash");
        CrashProtection.setEnabled(false);
        OfficeScreensTest.installTheme();
        UserInput.onEdt(() -> {
            app = new OfficeApp();
            app.init(null);
            app.start();
        });
        UserInput.settle();
    }

    @AfterAll
    public static void stop() throws Exception {
        UserInput.onEdt(() -> com.codename1.ui.Toolbar.setGlobalToolbar(false));
        OfficeScreensTest.restoreMode();
        fake.stop(0);
        // the fake is gone; later tests in this JVM upload nowhere, as before this class
        CrashTestHook.blockUploads();
    }

    @BeforeEach
    public void clean() {
        CrashProtection.setEnabled(false);
        UserInput.onEdt(CrashReports::resetForTesting);
        deleteStored();
        RECEIVED.clear();
    }

    @AfterEach
    public void off() {
        CrashProtection.setEnabled(false);
        UserInput.onEdt(CrashReports::resetForTesting);
        deleteStored();
    }

    private static List<String> stored() {
        List<String> out = new ArrayList<String>();
        String[] all = Storage.getInstance().listEntries();
        if (all != null) {
            for (String n : all) {
                if (n != null && n.startsWith(CrashTestHook.STORAGE_PREFIX)) {
                    out.add(n);
                }
            }
        }
        return out;
    }

    private static void deleteStored() {
        for (String n : stored()) {
            Storage.getInstance().deleteStorageFile(n);
        }
    }

    private static String read(String name) throws Exception {
        try (InputStream in = Storage.getInstance().createInputStream(name)) {
            return new String(Util.readInputStream(in), "UTF-8");
        }
    }

    // an exception escaping an EDT task, as a broken command handler throws one
    private static void crashOnEdt(final String message) {
        CN.callSerially(() -> {
            throw new IllegalStateException(message);
        });
        UserInput.settle();
    }

    private static String openDeck(String file) throws Exception {
        final String path = KeyFixture.write(file, "Slide one");
        final String[] problem = new String[1];
        UserInput.onEdt(() -> problem[0] = app.openPath(path));
        UserInput.settle();
        assertNull(problem[0], "the deck opens");
        final String[] title = new String[1];
        UserInput.onEdt(() -> title[0] = app.journeyShell().getTitle());
        return title[0];
    }

    @Test
    public void aConsumedEdtExceptionIsCapturedScrubbedAndTheDocumentStaysOpen() throws Exception {
        assertFalse(Display.getInstance().isSimulator(), "crash protection is inert in the simulator; "
                + "this test needs the plain JavaSE port");
        String title = openDeck("Board minutes.key");
        assertTrue(title.length() >= 3, title);
        Form docForm = Display.getInstance().getCurrent();
        String home = System.getProperty("user.home");
        crashOnEdt("could not save " + title + " to " + home + "/Documents/Board minutes.key for "
                + "jane.doe@example.com via https://office.example.com/api");

        // still up: the EDT runs, the same window, no error dialog over it
        final boolean[] ran = new boolean[1];
        UserInput.onEdt(() -> ran[0] = true);
        assertTrue(ran[0]);
        assertSame(docForm, Display.getInstance().getCurrent(), "the document stays open");
        assertFalse(Display.getInstance().getCurrent() instanceof Dialog);
        assertNotNull(app.journeyShell(), "the editor is still there");

        List<String> s = stored();
        assertEquals(1, s.size(), "the consumed exception was captured: " + s);
        String json = read(s.get(0));
        assertTrue(json.contains("IllegalStateException"), json);
        assertFalse(json.contains("Board minutes"), "the title is masked: " + json);
        assertFalse(json.contains(home), "the path is masked: " + json);
        assertFalse(json.contains("jane.doe") || json.contains("office.example.com"), json);
        assertTrue(json.contains("[private]") && json.contains("[path]") && json.contains("[url]"), json);
        // disabled by default: nothing was sent
        Thread.sleep(500);
        assertTrue(RECEIVED.isEmpty(), "uploaded while off: " + RECEIVED);
    }

    @Test
    public void nothingUploadsWhileDisabledAndTheSwitchSendsWhatWasKept() throws Exception {
        assertFalse(CrashProtection.isEnabled(), "off by default");
        crashOnEdt("first");
        crashOnEdt("second");
        Thread.sleep(1000);
        assertTrue(RECEIVED.isEmpty(), "uploaded while off: " + RECEIVED);
        assertEquals(2, stored().size(), "kept on the device");

        // positive control: the Settings row on, and what was kept reaches the fake
        UserInput.onEdt(() -> new CrashReportsSetting().set(true));
        long end = System.currentTimeMillis() + 15000;
        while (RECEIVED.size() < 2 && System.currentTimeMillis() < end) {
            Thread.sleep(100);
        }
        assertEquals(2, RECEIVED.size(), "both reports sent once switched on");
        assertTrue(RECEIVED.get(0).contains("IllegalStateException"), RECEIVED.get(0));
        assertTrue(Preferences.get(CrashReports.DECIDED_KEY, false), "the switch is an answer");
    }

    @Test
    public void theBannerIsOfferedOnceAndTheChoicePersists() throws Exception {
        openDeck("Banner deck.key");
        crashOnEdt("one");
        Container banner = CrashReports.getBanner();
        assertNotNull(banner, "offered after the first crash");
        Form f = Display.getInstance().getCurrent();
        assertSame(f, banner.getComponentForm(), "on the open document's window, not a dialog");
        assertEquals(1, count(f, CrashReports.BANNER));
        windowShots("editor");

        crashOnEdt("two");
        assertSame(banner, CrashReports.getBanner(), "not offered twice");
        assertEquals(1, count(f, CrashReports.BANNER));

        // Not now: gone, decided, uploads stay off
        click(f, CrashReports.BANNER + ".later");
        assertNull(CrashReports.getBanner());
        assertEquals(0, count(f, CrashReports.BANNER));
        assertTrue(Preferences.get(CrashReports.DECIDED_KEY, false));
        assertFalse(CrashProtection.isEnabled());

        // a later run: the answer is kept and nothing is asked again
        UserInput.onEdt(CrashReports::forgetRunForTesting);
        crashOnEdt("three");
        assertNull(CrashReports.getBanner(), "never asked again after a choice");

        // Send reports: on, and still on after a restart (it is a stored preference)
        UserInput.onEdt(CrashReports::resetForTesting);
        crashOnEdt("four");
        click(Display.getInstance().getCurrent(), CrashReports.BANNER + ".send");
        assertTrue(CrashProtection.isEnabled());
        assertTrue(Preferences.get(CrashReports.ENABLED_KEY, false), "persisted for the next start");
        assertTrue(new CrashReportsSetting().get(), "Settings shows it on");
        UserInput.onEdt(CrashReports::forgetRunForTesting);
        crashOnEdt("five");
        assertNull(CrashReports.getBanner());
    }

    @Test
    public void withNoEditorOpenTheBannerSitsOverTheFileList() throws Exception {
        UserInput.onEdt(() -> app.closeOpenFile());
        UserInput.settle();
        assertNull(app.journeyShell(), "no editor open");
        Form home = Display.getInstance().getCurrent();
        crashOnEdt("on the file list");
        Container banner = CrashReports.getBanner();
        assertNotNull(banner, "offered on the file list too");
        assertSame(home, banner.getComponentForm());
        assertSame(home, Display.getInstance().getCurrent(), "not a dialog: the file list stays usable");
        windowShots("home");
        click(home, CrashReports.BANNER + ".later");
        assertNull(CrashReports.getBanner());
        assertEquals(0, count(home, CrashReports.BANNER), "Not now removes it");
        assertTrue(Preferences.get(CrashReports.DECIDED_KEY, false));
        assertFalse(CrashProtection.isEnabled());
    }

    private static void click(Form f, String name) {
        UserInput.onEdt(() -> {
            Button b = (Button) find(f, name);
            assertNotNull(b, name);
            b.pressed();
            b.released();
        });
        UserInput.settle();
    }

    private static int count(Container c, String name) {
        final int[] n = new int[1];
        UserInput.onEdt(() -> n[0] = countIn(c, name));
        return n[0];
    }

    private static int countIn(Container c, String name) {
        int n = 0;
        for (Component k : c) {
            if (name.equals(k.getName())) {
                n++;
            }
            if (k instanceof Container) {
                n += countIn((Container) k, name);
            }
        }
        if (c instanceof Form) {
            n += countIn(((Form) c).getLayeredPane(), name);
        }
        return n;
    }

    private static Component find(Container c, String name) {
        for (Component k : c) {
            if (name.equals(k.getName())) {
                return k;
            }
            if (k instanceof Container) {
                Component r = find((Container) k, name);
                if (r != null) {
                    return r;
                }
            }
        }
        return c instanceof Form ? find(((Form) c).getLayeredPane(), name) : null;
    }

    // the window as it is on screen, banner and all, light and dark
    private static void windowShots(String name) {
        for (boolean dark : new boolean[] {false, true}) {
            UserInput.onEdt(() -> Appearance.setMode(dark ? Appearance.DARK : Appearance.LIGHT));
            UserInput.settle();
            UserInput.onEdt(() -> {
                Form f = Display.getInstance().getCurrent();
                Image img = Image.createImage(f.getWidth(), f.getHeight(), dark ? 0xff000000 : 0xffffffff);
                f.paintComponent(img.getGraphics(), true);
                save("crash-banner-" + name + "-" + (dark ? "dark" : "light"), img);
            });
        }
        UserInput.onEdt(() -> Appearance.setMode(Appearance.LIGHT));
        UserInput.settle();
    }

    static void save(String name, Image img) {
        try {
            File out = new File(System.getProperty("journey.out", "target/screens"), "crash-reports");
            out.mkdirs();
            int w = img.getWidth();
            int h = img.getHeight();
            BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            bi.setRGB(0, 0, w, h, img.getRGB(), 0, w);
            ImageIO.write(bi, "png", new File(out, name + ".png"));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
