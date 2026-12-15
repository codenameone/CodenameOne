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

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.BrowserComponent;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentView;
import com.codenameone.office.ui.GoogleDocsWindow;
import com.codenameone.office.ui.OfficeScreensTest;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A Google Docs shortcut opens the real document in the app's browser, with no wizard: the
/// person signs in once on Google's own page (the field to fill ringed on that page), the
/// session holds for the next window, and "Open a copy here" downloads the document on that
/// session into the native editor. Google is a local fake that behaves as Google does where it
/// matters: the document and its export want the sign-in cookie, and the export redirects to a
/// second origin, the download host, which wants a token in the address and no cookie.
@CodenameOneTest
public class GoogleDocsJourneyTest {
    private static OfficeApp app;
    private static HttpServer docs;
    private static HttpServer content;
    private static String docsBase;
    private static String contentBase;
    private static byte[] docx;
    private static final AtomicInteger exportsWithoutCookie = new AtomicInteger();
    private static final AtomicInteger downloadsWithGoogleCookie = new AtomicInteger();

    @BeforeAll
    public static void start() throws Exception {
        OfficeScreensTest.installTheme();
        UserInput.onEdt(() -> {
            try {
                Document d = Document.fromString("Quarterly figures are up", Document.Format.TEXT);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                d.write(out, Document.Format.DOCX);
                docx = out.toByteArray();
            } catch (IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
        content = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        contentBase = "http://127.0.0.1:" + content.getAddress().getPort();
        content.createContext("/", GoogleDocsJourneyTest::content);
        content.start();
        // the document host on another name for the same machine: a second origin
        docs = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        docsBase = "http://localhost:" + docs.getAddress().getPort();
        docs.createContext("/", GoogleDocsJourneyTest::docs);
        docs.start();
        UserInput.onEdt(() -> {
            app = new OfficeApp();
            app.init(null);
            app.start();
        });
        UserInput.settle();
    }

    @AfterAll
    public static void stop() throws Exception {
        docs.stop(0);
        content.stop(0);
        UserInput.onEdt(() -> com.codename1.ui.Toolbar.setGlobalToolbar(false));
        OfficeScreensTest.restoreMode();
    }

    private static boolean signedIn(HttpExchange x) {
        String c = x.getRequestHeaders().getFirst("Cookie");
        return c != null && c.contains("SID=signed-in");
    }

    private static void send(HttpExchange x, int code, String type, byte[] body) throws IOException {
        if (type != null) {
            x.getResponseHeaders().add("Content-Type", type);
        }
        x.sendResponseHeaders(code, body == null ? -1 : body.length);
        if (body != null) {
            OutputStream o = x.getResponseBody();
            o.write(body);
            o.close();
        }
        x.close();
    }

    private static void redirect(HttpExchange x, int code, String to) throws IOException {
        x.getResponseHeaders().add("Location", to);
        send(x, code, null, null);
    }

    private static byte[] html(String title, String body) {
        return ("<!doctype html><html><head><title>" + title + "</title></head><body style='font:16px sans-serif;"
                + "margin:40px'>" + body + "</body></html>").getBytes(StandardCharsets.UTF_8);
    }

    private static void docs(HttpExchange x) throws IOException {
        String path = x.getRequestURI().getPath();
        String query = x.getRequestURI().getRawQuery();
        if (path.equals("/signin")) {
            if ("POST".equals(x.getRequestMethod())) {
                x.getRequestBody().readAllBytes();
                x.getResponseHeaders().add("Set-Cookie",
                        "SID=signed-in; Path=/; Expires=Wed, 01 Jan 2031 00:00:00 GMT; HttpOnly");
                String back = query != null && query.startsWith("continue=")
                        ? java.net.URLDecoder.decode(query.substring(9), "UTF-8") : "/drive/my-drive";
                redirect(x, 302, back);
                return;
            }
            send(x, 200, "text/html", html("Sign in - Google Accounts", "<h2>Sign in</h2>"
                    + "<form method='post' action='/signin?" + (query == null ? "" : query) + "'>"
                    + "<input type='email' id='identifierId' name='identifier' placeholder='Email or phone'>"
                    + "<div id='identifierNext'><button type='submit'>Next</button></div></form>"));
            return;
        }
        if (!signedIn(x)) {
            if (path.endsWith("/export")) {
                exportsWithoutCookie.incrementAndGet();
            }
            redirect(x, 302, "/signin?continue=" + java.net.URLEncoder.encode(x.getRequestURI().toString(), "UTF-8"));
            return;
        }
        if (path.equals("/document/d/DOC1/edit")) {
            send(x, 200, "text/html", html("Quarterly Plan - Google Docs",
                    "<div id='doc'>Quarterly figures are up</div>"));
        } else if (path.equals("/document/d/DOC1/export") && "format=docx".equals(query)) {
            redirect(x, 307, contentBase + "/download/DOC1.docx?token=t0k3n");
        } else if (path.startsWith("/drive")) {
            send(x, 200, "text/html", html("My Drive - Google Drive",
                    "<a href='/document/d/DOC1/edit'>Quarterly Plan</a>"));
        } else {
            send(x, 404, "text/plain", "no".getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void content(HttpExchange x) throws IOException {
        if (x.getRequestHeaders().getFirst("Cookie") != null
                && x.getRequestHeaders().getFirst("Cookie").contains("SID=")) {
            downloadsWithGoogleCookie.incrementAndGet();
        }
        if (x.getRequestURI().getPath().equals("/download/DOC1.docx")
                && "token=t0k3n".equals(x.getRequestURI().getRawQuery())) {
            x.getResponseHeaders().add("Content-Disposition", "attachment; filename=\"Quarterly Plan.docx\"");
            send(x, 200, "application/vnd.openxmlformats-officedocument.wordprocessingml.document", docx);
        } else {
            send(x, 403, "text/plain", "forbidden".getBytes(StandardCharsets.UTF_8));
        }
    }

    private interface Check {
        boolean ok();
    }

    private static void waitFor(String what, Check c) {
        long end = System.currentTimeMillis() + 45000;
        while (System.currentTimeMillis() < end) {
            final boolean[] ok = new boolean[1];
            UserInput.onEdt(() -> ok[0] = c.ok());
            if (ok[0]) {
                return;
            }
            UserInput.sleep(250);
        }
        try {
            Shots.window("timeout-" + what.replace(' ', '-'));
        } catch (Exception ignored) {
            // the failure below is the report
        }
        throw new AssertionError("timed out waiting for " + what);
    }

    private static BrowserComponent browser() {
        Form f = Display.getInstance().getCurrent();
        assertEquals("GoogleDocsWindow", f.getName(), "the document opens in the app's browser");
        return (BrowserComponent) named(f, "GoogleDocs-browser");
    }

    private static DocumentView view(Component c) {
        if (c instanceof DocumentView) {
            return (DocumentView) c;
        }
        if (c instanceof com.codename1.ui.Container) {
            com.codename1.ui.Container k = (com.codename1.ui.Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                DocumentView r = view(k.getComponentAt(i));
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }

    // callable on the EDT, unlike UserInput.byName
    private static Component named(Component c, String name) {
        if (name.equals(c.getName())) {
            return c;
        }
        if (c instanceof com.codename1.ui.Container) {
            com.codename1.ui.Container k = (com.codename1.ui.Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                Component r = named(k.getComponentAt(i), name);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }

    private static String js(final String expr) {
        final String[] out = new String[1];
        UserInput.onEdt(() -> out[0] = browser().executeAndReturnString(expr));
        return out[0];
    }

    private static String cookies(final String url) {
        final String[] out = new String[1];
        final boolean[] done = new boolean[1];
        UserInput.onEdt(() -> browser().getCookies(url, v -> {
            out[0] = v;
            done[0] = true;
        }));
        long end = System.currentTimeMillis() + 10000;
        while (!done[0] && System.currentTimeMillis() < end) {
            UserInput.sleep(100);
            UserInput.onEdt(() -> { });
        }
        assertTrue(done[0], "the browser answered");
        return out[0];
    }

    private static String shortcut() throws IOException {
        File f = new File("target/journey/Quarterly Plan.gdoc").getAbsoluteFile();
        f.getParentFile().mkdirs();
        FileOutputStream o = new FileOutputStream(f);
        o.write(("{\"url\": \"" + docsBase + "/document/d/DOC1/edit\", \"doc_id\": \"DOC1\", "
                + "\"email\": \"someone@example.com\"}").getBytes(StandardCharsets.UTF_8));
        o.close();
        return "file://" + f.getAbsolutePath();
    }

    @Test
    public void aGoogleDocOpensInTheAppsBrowserAndACopyOpensInTheEditor() throws Exception {
        final String path = shortcut();
        final String[] problem = new String[1];
        UserInput.onEdt(() -> problem[0] = app.openPath(path));
        UserInput.settle();
        assertNull(problem[0], "the shortcut opens");
        assertFalse(Display.getInstance().getCurrent() instanceof Dialog, "no dialog, no wizard");
        assertNull(UserInput.byName("Connect-stepper"), "not the Connect Drive wizard");
        browser();

        // Google asks to sign in: its own page, with the field to fill ringed on the page
        waitFor("the sign-in page", () -> browser().getURL() != null && browser().getURL().contains("/signin"));
        waitFor("the pointer at the sign-in field", () -> "true".equals(browser().executeAndReturnString(
                "String(!!document.getElementById('cn1-signin-pointer')"
                + " && document.querySelectorAll('#cn1-signin-pointer .cn1-ring').length >= 2)")));
        Shots.window("google-signin-pointer");
        assertEquals("false", js("String(!!document.getElementById('cn1-signin-pointer')"
                + " && document.getElementById('cn1-signin-pointer').style.pointerEvents !== 'none')"),
                "the pointer never takes a click from the page");

        // the person signs in on the page
        UserInput.onEdt(() -> browser().execute("document.getElementById('identifierId').value='someone@example.com';"
                + "document.forms[0].submit();"));
        waitFor("the document", () -> browser().getURL() != null && browser().getURL().contains("/document/d/DOC1/edit")
                && "Quarterly figures are up".equals(browser().executeAndReturnString(
                        "(document.getElementById('doc')||{}).textContent||''")));
        assertNotNull(UserInput.byName("GoogleDocs-copy"), "the copy button is there");
        assertTrue(UserInput.byName("GoogleDocs-copy").isVisible(), "a document offers a copy here");
        assertTrue(cookies(docsBase + "/document/d/DOC1/edit").contains("SID=signed-in"),
                "the browser holds the session");
        Shots.window("google-doc-open");

        // a second window on the same session: straight to the document, no sign-in
        UserInput.onEdt(() -> app.openGoogle(docsBase + "/document/d/DOC1/edit", "Quarterly Plan"));
        waitFor("the document in a second window", () -> browser().getURL() != null
                && browser().getURL().contains("/document/d/DOC1/edit")
                && "Quarterly figures are up".equals(browser().executeAndReturnString(
                        "(document.getElementById('doc')||{}).textContent||''")));
        assertFalse(browser().getURL().contains("/signin"));

        // Open a copy here: downloaded on the browser's session, through the redirect
        int before = exportsWithoutCookie.get();
        final Component copy = UserInput.byName("GoogleDocs-copy");
        UserInput.onEdt(() -> ((com.codename1.ui.Button) copy).pressed());
        UserInput.onEdt(() -> ((com.codename1.ui.Button) copy).released());
        waitFor("the copy in the editor", () -> view(Display.getInstance().getCurrent()) != null);
        UserInput.settle();
        assertEquals(before, exportsWithoutCookie.get(), "the export went with the session's cookie");
        assertEquals(0, downloadsWithGoogleCookie.get(), "the download host never saw the Google cookie");
        final String[] text = new String[1];
        UserInput.onEdt(() -> text[0] = view(Display.getInstance().getCurrent()).getDocument().plainText());
        assertTrue(text[0].contains("Quarterly figures are up"), "the document's text: " + text[0]);
        Shots.window("google-copy-in-editor");
    }

    @Test
    public void exportAddressesFollowTheDocumentKind() {
        assertEquals("https://docs.google.com/document/d/abc/export?format=docx",
                GoogleDocsWindow.exportUrl("https://docs.google.com/document/d/abc/edit#heading=h.1"));
        assertEquals("https://docs.google.com/spreadsheets/d/x-Y_1/export?format=xlsx",
                GoogleDocsWindow.exportUrl("https://docs.google.com/spreadsheets/d/x-Y_1/edit?gid=0"));
        assertEquals("https://docs.google.com/presentation/d/p/export?format=pptx",
                GoogleDocsWindow.exportUrl("https://docs.google.com/presentation/d/p"));
        assertNull(GoogleDocsWindow.exportUrl("https://drive.google.com/drive/my-drive"));
        assertNull(GoogleDocsWindow.exportUrl(null));
    }

    // the window as the person sees it: the CEF page is a native peer, so the screen is read
    // rather than the form painted
    static final class Shots {
        static void window(String name) throws Exception {
            String dir = System.getProperty("journey.out");
            if (dir == null) {
                return;
            }
            UserInput.settle();
            final int[] px = UserInput.snapshot();
            final int[] wh = new int[2];
            UserInput.onEdt(() -> {
                wh[0] = Math.max(1, Display.getInstance().getCurrent().getWidth());
                wh[1] = Math.max(1, Display.getInstance().getCurrent().getHeight());
            });
            java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(wh[0], wh[1],
                    java.awt.image.BufferedImage.TYPE_INT_ARGB);
            b.setRGB(0, 0, wh[0], wh[1], px, 0, wh[0]);
            javax.imageio.ImageIO.write(b, "png", new File(dir, name + ".png"));
            CN.callSerially(() -> { });
        }
    }
}
