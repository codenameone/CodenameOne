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

import com.codename1.io.FileSystemStorage;
import com.codename1.io.Preferences;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.Resources;
import com.codenameone.office.storage.CloudAccounts;
import com.codenameone.office.storage.Http;
import com.codenameone.office.storage.RedirectCatcher;
import com.codenameone.office.storage.SignInException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Connecting Google Drive or OneDrive never ends at an error: with no client id built in
/// the app walks the person through registering their own, a pasted id is checked before
/// anything is sent, and every failure leads to the step that fixes it. Every provider
/// call is answered by a fake; nothing reaches Google or Microsoft.
@CodenameOneTest
public class ConnectDriveTest {
    private static final String GOOD_ID = "123456789012-abc123def.apps.googleusercontent.com";
    private static final String GOOD_SECRET = "GOCSPX-abcDEF_123";

    private static final class Fake implements Http {
        final List<String> calls = new ArrayList<String>();
        final List<Reply> replies = new ArrayList<Reply>();

        Fake answer(int status, String body) throws IOException {
            replies.add(new Reply(status, body.getBytes("UTF-8")));
            return this;
        }

        @Override
        public synchronized Reply send(String method, String url, Map<String, String> headers, byte[] body)
                throws IOException {
            calls.add(method + " " + url);
            if (replies.isEmpty()) {
                throw new IOException("No response from " + url);
            }
            return replies.remove(0);
        }
    }

    private static final class MapVault implements CloudAccounts.Vault {
        final Map<String, String> m = new HashMap<String, String>();

        @Override
        public synchronized String get(String key) {
            return m.get(key);
        }

        @Override
        public synchronized void set(String key, String value) {
            if (value == null) {
                m.remove(key);
            } else {
                m.put(key, value);
            }
        }
    }

    // a browser that answers at once, or waits until the sign-in is cancelled
    private static final class Browser extends RedirectCatcher {
        final boolean hold;
        volatile String opened;
        private final Object lock = new Object();
        private boolean cancelled;

        Browser(boolean hold) {
            this.hold = hold;
        }

        @Override
        public String redirectUri() {
            return "http://127.0.0.1:47811/";
        }

        @Override
        public String await(String authUrl) throws IOException {
            opened = authUrl;
            if (!hold) {
                return "/?code=c&state=" + param(authUrl).get("state");
            }
            synchronized (lock) {
                long end = System.currentTimeMillis() + 10000;
                while (!cancelled && System.currentTimeMillis() < end) {
                    try {
                        lock.wait(50);
                    } catch (InterruptedException ex) {
                        break;
                    }
                }
            }
            throw new SignInException(SignInException.Kind.CANCELLED, "Sign-in was cancelled.");
        }

        @Override
        public void cancel() {
            synchronized (lock) {
                cancelled = true;
                lock.notifyAll();
            }
        }
    }

    private MapVault vault;

    @BeforeEach
    public void setUp() throws Exception {
        clear();
        vault = new MapVault();
        edt(() -> {
            try {
                Resources nat = Resources.open("/AndroidMaterialTheme.res");
                UIManager.getInstance().setThemeProps(nat.getTheme(nat.getThemeResourceNames()[0]));
                Resources app = Resources.open("/theme.res");
                UIManager.getInstance().addThemeProps(app.getTheme(app.getThemeResourceNames()[0]));
            } catch (IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
    }

    @AfterEach
    public void tearDown() throws Exception {
        CloudAccounts.cancelSignIn();
        CloudAccounts.use(null, null, null);
        clear();
        edt(() -> Appearance.setMode(Appearance.LIGHT));
    }

    private static void clear() {
        CN.setProperty("office.os", "");
        for (String k : new String[] {"google", "microsoft"}) {
            CN.setProperty("office." + k + ".clientId", "");
            Preferences.delete("office.cloud." + k + ".userClientId");
            Preferences.delete("office.cloud." + k + ".connected");
            Preferences.delete("office.advertised.office." + k + ".clientId");
        }
    }

    @Test
    public void pastedIdsAreCheckedBeforeAnythingIsSent() {
        assertNull(ConnectDrive.checkClientId("google", GOOD_ID));
        assertNull(ConnectDrive.checkClientId("google", "  " + GOOD_ID + "\n"));
        assertNotNull(ConnectDrive.checkClientId("google", "abc.apps.googleusercontent.com"));
        assertNotNull(ConnectDrive.checkClientId("google", "123-ABC.apps.googleusercontent.com"));
        assertNotNull(ConnectDrive.checkClientId("google", ""));
        assertNull(ConnectDrive.checkClientId("microsoft", "1a2b3c4d-1111-2222-3333-123456789abc"));
        assertNotNull(ConnectDrive.checkClientId("microsoft", "1a2b3c4d-1111-2222-3333-123456789ab"));
        assertNotNull(ConnectDrive.checkClientId("microsoft", GOOD_ID));
        assertNull(ConnectDrive.checkSecret(GOOD_SECRET));
        assertNotNull(ConnectDrive.checkSecret("GOCSPX- spaced"));
        assertNotNull(ConnectDrive.checkSecret("secret"));
    }

    @Test
    public void everyFailureHasANextStep() {
        for (String key : new String[] {"google", "microsoft"}) {
            for (SignInException.Kind k : SignInException.Kind.values()) {
                for (boolean own : new boolean[] {true, false}) {
                    String[] n = ConnectDrive.nextStep(key, k, own);
                    assertEquals(4, n.length);
                    assertTrue(n[3].equals("retry") || n[3].startsWith("step:"), key + k + n[3]);
                    if (n[3].startsWith("step:")) {
                        int step = Integer.parseInt(n[3].substring(5));
                        assertTrue(step <= ConnectDrive.provider(key, "http://127.0.0.1:1/").getSteps().size());
                    }
                }
            }
        }
        assertEquals("step:1", ConnectDrive.nextStep("google", SignInException.Kind.API_DISABLED, true)[3]);
        assertEquals("step:5", ConnectDrive.nextStep("google", SignInException.Kind.BAD_CLIENT, true)[3]);
    }

    @Test
    public void theGuideNamesTheExactValuesAndPages() {
        ConnectDrive.Provider g = ConnectDrive.provider("google", "http://127.0.0.1:47811/");
        String all = "";
        for (ConnectDrive.Step s : g.getSteps()) {
            all += s.getTitle() + " " + s.getUrl() + " " + String.join("|", s.getValues()) + "\n";
        }
        assertTrue(all.contains("apis/library/drive.googleapis.com"), all);
        assertTrue(all.contains("Desktop app"), all);
        assertTrue(all.contains("test user"), all);
        ConnectDrive.Provider m = ConnectDrive.provider("microsoft", "http://localhost:47811/");
        String ms = String.join("|", m.getSteps().get(0).getValues());
        assertTrue(ms.contains("|http://localhost"), ms);
        assertFalse(ms.contains("47811"), "Entra ignores the loopback port: " + ms);
        assertTrue(ms.contains("personal Microsoft accounts"), ms);
    }

    @Test
    public void thePersonsOwnClientIsKeptAndTheBuiltInOneWins() {
        CloudAccounts.use(new Fake(), vault, new Browser(false));
        CloudAccounts g = CloudAccounts.google();
        assertFalse(g.isConfigured());
        g.setUserClient(GOOD_ID, GOOD_SECRET);
        assertTrue(g.isConfigured());
        assertTrue(g.usesUserClient());
        assertEquals(GOOD_ID, CloudAccounts.google().clientId(), "kept across instances");
        assertEquals(GOOD_SECRET, vault.get("office.cloud.google.userClientSecret"));
        assertNull(Preferences.get("office.cloud.google.userClientSecret", (String) null), "never in Preferences");
        CN.setProperty("office.google.clientId", "built.apps.example");
        assertEquals("built.apps.example", g.clientId());
        assertFalse(g.usesUserClient());
        CN.setProperty("office.google.clientId", "");
        g.clearUserClient();
        assertFalse(g.isConfigured());
        assertNull(vault.get("office.cloud.google.userClientSecret"));
        assertEquals("http://localhost:47811/", CloudAccounts.microsoft().redirectUri());
    }

    @Test
    public void withNoClientIdTheGuideSetsOneUpAndSignsIn() throws Exception {
        Fake f = new Fake()
                .answer(200, "{\"access_token\":\"A\",\"refresh_token\":\"R\",\"expires_in\":3600}")
                .answer(403, "{\"error\":{\"errors\":[{\"reason\":\"accessNotConfigured\"}]}}");
        Browser b = new Browser(false);
        CloudAccounts.use(f, vault, b);
        CN.setProperty("office.os", "mac");
        final boolean[] opened = new boolean[1];
        edt(() -> ConnectDrive.show(CloudAccounts.google(), () -> opened[0] = true));
        // no client id: Drive for desktop first, registering a client folded under Advanced
        waitFor("Connect-install");
        assertTrue(text().contains("Drive for desktop"), text());
        assertTrue(find("Connect-advanced-body").isHidden(), "the client setup starts folded");
        press("Connect-advanced");
        assertFalse(find("Connect-advanced-body").isHidden());
        assertTrue(text().contains("Google Cloud") || text().contains("registered"), text());
        shot("connect-advanced");
        press("Connect-start");
        waitFor("Connect-step-0");
        assertTrue(text().contains("Quantum Office"), text());
        shot("connect-step");
        for (int i = 1; i <= 5; i++) {
            press("Connect-next");
            waitFor("Connect-step-" + i);
        }
        Button go = (Button) find("Connect-go");
        assertFalse(go.isEnabled(), "nothing typed yet");
        type("Connect-clientId", "not-an-id");
        assertTrue(text().contains("ends in .apps.googleusercontent.com"), text());
        assertFalse(go.isEnabled());
        type("Connect-clientId", GOOD_ID);
        type("Connect-secret", GOOD_SECRET);
        assertTrue(go.isEnabled(), text());
        shot("connect-paste");
        press("Connect-go");
        // the Drive API is off in the person's project: the step that turns it on
        waitFor("Connect-failure");
        assertTrue(text().contains("Turn on the Google Drive API"), text());
        assertEquals(GOOD_ID, param(b.opened).get("client_id"));
        shot("connect-api-disabled");
        press("Connect-next-step");
        waitFor("Connect-step-1");

        // turned on: the next sign-in names the account and opens the drive
        f.answer(200, "{\"access_token\":\"A\",\"refresh_token\":\"R\",\"expires_in\":3600}")
                .answer(200, "{\"user\":{\"emailAddress\":\"pat@example.com\"}}");
        for (int i = 2; i <= 5; i++) {
            press("Connect-next");
            waitFor("Connect-step-" + i);
        }
        assertEquals(GOOD_ID, ((TextField) find("Connect-clientId")).getText(), "what was pasted is kept");
        type("Connect-secret", GOOD_SECRET);
        press("Connect-go");
        waitFor("Connect-success");
        assertEquals("pat@example.com", ((Label) find("Connect-account")).getText());
        shot("connect-success");
        press("Connect-open");
        assertTrue(opened[0]);
        assertTrue(CloudAccounts.google().isSignedIn());
    }

    @Test
    public void googleWithoutAClientIdInstallsDriveForDesktopAndNoticesIt() throws Exception {
        FileSystemStorage fs = FileSystemStorage.getInstance();
        final String home = fs.getAppHomePath() + "connect-drive-home/";
        fs.mkdir(home);
        String cs = home + "Library/CloudStorage/";
        String acct = cs + "GoogleDrive-pat@example.com/";
        for (String d : new String[] {acct + "My Drive/", acct, cs}) {
            if (fs.exists(d)) {
                fs.delete(d);
            }
        }
        CN.setProperty("office.home", home);
        // the guide for a platform Drive for desktop exists on; the tests run on Linux
        CN.setProperty("office.os", "mac");
        try {
            CloudAccounts.use(new Fake(), vault, new Browser(false));
            final boolean[] opened = new boolean[1];
            edt(() -> {
                Form host = new Form("Quantum Office");
                host.show();
            });
            edt(() -> ConnectDrive.show(CloudAccounts.google(), () -> opened[0] = true));
            waitFor("Connect-install");
            edt(() -> {
                // a sheet over the window on a desktop, never a full screen with a back arrow
                assertTrue(Display.getInstance().getCurrent() instanceof com.codename1.ui.Dialog);
                assertNull(Display.getInstance().getCurrent().getBackCommand(), "no back arrow");
            });
            assertNotNull(find("Connect-dot-0"), "a step indicator");
            assertNotNull(find("Connect-dot-2"));
            assertNotNull(find("Connect-illustration"));
            assertTrue(text().contains("Install Drive"), text());
            assertNull(find("Connect-clientId"), "no OAuth fields up front");
            shot("connect-install");
            press("Connect-recheck");
            waitFor("Connect-looking");
            assertNotNull(find("Connect-not-found"), "said plainly that it is not there yet");
            shot("connect-looking");
            // Drive for desktop signs in and mounts its folder: the sheet notices by itself
            fs.mkdir(cs);
            fs.mkdir(acct);
            fs.mkdir(acct + "My Drive/");
            waitFor("Connect-success");
            assertEquals("pat@example.com", ((Label) find("Connect-account")).getText());
            assertNotNull(find("Connect-check"));
            Thread.sleep(700);
            shot("connect-drive-ready");
            press("Connect-open");
            assertTrue(opened[0]);
        } finally {
            CN.setProperty("office.home", "");
            CN.setProperty("office.os", "");
        }
    }

    @Test
    public void withABuiltInIdItWaitsForTheBrowserAndCancelIsNotADeadEnd() throws Exception {
        CN.setProperty("office.google.clientId", "built.apps.example");
        Browser b = new Browser(true);
        CloudAccounts.use(new Fake(), vault, b);
        edt(() -> ConnectDrive.show(CloudAccounts.google(), null));
        waitFor("Connect-waiting");
        assertTrue(text().contains("Finish signing in in your browser"), text());
        assertNotNull(find("Connect-reopen"));
        assertNull(find("Connect-start"), "no setup guide when the build has an id");
        shot("connect-waiting");
        press("Connect-cancel");
        waitFor("Connect-failure");
        assertTrue(text().contains("Sign in again"), text());
        shot("connect-cancelled");
    }

    @Test
    public void anUnreachableProviderSaysCheckTheNetwork() throws Exception {
        CloudAccounts.use(new Fake(), vault, new Browser(false));
        CloudAccounts.microsoft().setUserClient("1a2b3c4d-1111-2222-3333-123456789abc", null);
        edt(() -> {
            Form f = new Form();
            f.show();
        });
        edt(() -> ConnectDrive.show(CloudAccounts.microsoft(), null));
        waitFor("Connect-failure");
        // the fake token endpoint did not answer: the network step
        assertTrue(text().contains("No connection"), text());
    }

    // ---- helpers ----

    // runs on the EDT and rethrows here: a throw on the EDT would open the simulator's
    // error dialog and block every later call
    private static void edt(Runnable r) {
        final Throwable[] t = new Throwable[1];
        CN.callSeriallyAndWait(() -> {
            try {
                r.run();
            } catch (Throwable ex) { //NOPMD AvoidCatchingThrowable - carried to the test thread
                t[0] = ex;
            }
        });
        if (t[0] instanceof RuntimeException) {
            throw (RuntimeException) t[0];
        }
        if (t[0] instanceof Error) {
            throw (Error) t[0];
        }
        if (t[0] != null) {
            throw new IllegalStateException(t[0]);
        }
    }

    // the map of a URL's query: name to the decoded value
    private static Map<String, String> param(String url) {
        Map<String, String> m = new HashMap<String, String>();
        int q = url.indexOf('?');
        for (String kv : url.substring(q + 1).split("&")) {
            int eq = kv.indexOf('=');
            if (eq > 0) {
                try {
                    m.put(kv.substring(0, eq), java.net.URLDecoder.decode(kv.substring(eq + 1), "UTF-8"));
                } catch (java.io.UnsupportedEncodingException ex) {
                    throw new IllegalStateException(ex);
                }
            }
        }
        return m;
    }

    private static void waitFor(String bodyName) throws Exception {
        long end = System.currentTimeMillis() + 10000;
        while (System.currentTimeMillis() < end) {
            final boolean[] ok = new boolean[1];
            edt(() -> ok[0] = find(bodyName) != null);
            if (ok[0]) {
                return;
            }
            Thread.sleep(30);
        }
        throw new AssertionError("never showed " + bodyName + ": " + text());
    }

    private static void press(String name) throws Exception {
        press(name, true);
    }

    private static void press(String name, boolean required) throws Exception {
        edt(() -> {
            Button b = (Button) find(name);
            if (b == null) {
                if (required) {
                    throw new AssertionError("no " + name + " in " + text());
                }
                return;
            }
            b.pressed();
            b.released();
        });
    }

    private static void type(String name, String value) throws Exception {
        edt(() -> ((TextField) find(name)).setText(value));
    }

    private static Component find(String name) {
        Form f = Display.getInstance().getCurrent();
        return f == null ? null : find(f, name);
    }

    private static Component find(Container c, String name) {
        if (name.equals(c.getName())) {
            return c;
        }
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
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
        return null;
    }

    private static String text() {
        StringBuilder sb = new StringBuilder();
        Form f = Display.getInstance().getCurrent();
        if (f != null) {
            collect(f, sb);
        }
        return sb.toString();
    }

    private static void collect(Container c, StringBuilder sb) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof TextArea) {
                sb.append(((TextArea) k).getText()).append('\n');
            } else if (k instanceof Label) {
                sb.append(((Label) k).getText()).append('\n');
            }
            if (k instanceof Container) {
                collect((Container) k, sb);
            }
        }
    }

    // light and dark captures of the current screen, for review; not held against goldens
    private static void shot(String name) throws Exception {
        String dir = System.getProperty("journey.out", "target/screens");
        File out = new File(dir);
        assertTrue(out.isDirectory() || out.mkdirs(), "cannot write " + out);
        for (boolean dark : new boolean[] {false, true}) {
            final Image[] img = new Image[1];
            edt(() -> Appearance.setMode(dark ? Appearance.DARK : Appearance.LIGHT));
            for (int pass = 0; pass < 3; pass++) {
                Thread.sleep(60);
                edt(() -> Display.getInstance().getCurrent().revalidate());
            }
            edt(() -> {
                Form f = Display.getInstance().getCurrent();
                Image screen = Image.createImage(Display.getInstance().getDisplayWidth(),
                        Display.getInstance().getDisplayHeight(), 0xff000000);
                f.paintComponent(screen.getGraphics(), true);
                img[0] = screen;
            });
            int w = img[0].getWidth();
            int h = img[0].getHeight();
            BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            bi.setRGB(0, 0, w, h, img[0].getRGB(), 0, w);
            ImageIO.write(bi, "png", new File(out, name + (dark ? "-dark" : "-light") + ".png"));
        }
        edt(() -> Appearance.setMode(Appearance.LIGHT));
    }
}
