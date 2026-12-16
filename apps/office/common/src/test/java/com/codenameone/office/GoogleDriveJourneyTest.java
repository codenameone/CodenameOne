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
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentView;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.storage.ExtensionTransport;
import com.codenameone.office.storage.GoogleWebSession;
import com.codenameone.office.storage.RevisionConflictException;
import com.codenameone.office.ui.Appearance;
import com.codenameone.office.ui.OfficeScreensTest;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Google Drive in the app's own file list and Google Docs in the app's own editor, on a
/// local fake of Google -- nothing here reaches Google. The fake is two servers on
/// `localhost`: the Drive page and sign-in on one port, the API on another, so every API
/// call is a cross-origin `fetch()` as drive.google.com to clients6.google.com is, and the
/// API refuses anything not signed the way Google's web client signs: the session cookie,
/// `X-Origin`, the page's key, and `SAPISIDHASH` over the readable session cookie.
///
/// The journey: Google Drive in the sidebar asks to sign in in a small sheet; the sheet
/// closes itself once signed in; the Drive is listed with its folders; a Google Doc opens
/// in the word processor badged "Google Docs"; typing is autosaved back into the same Google
/// file; a change made meanwhile on Google is a conflict, answered with Keep both; a file
/// shared view-only says before any edit that it saves as a copy, and does.
///
/// The second journey connects through the browser extension instead: the connect sheet
/// asks for the browser, shows where to click, and notices by itself when the extension
/// pairs. The extension is the real background script and google-drive-ops.js, run in a
/// page of the fake Drive's origin (the origin a real extension's requests are given),
/// relaying the app's operations over the WebSocket to the same fake API.
@CodenameOneTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class GoogleDriveJourneyTest {
    private static final String KEY = "AIzaFakeKeyForTheLocalGoogle00000000000";
    private static final String SAPISID = "sap-123/xyz";
    private static OfficeApp app;
    private static HttpServer drive;
    private static HttpServer api;
    private static String driveBase;
    private static String apiBase;
    private static int extensionPort;
    private static final Map<String, FakeFile> files = new LinkedHashMap<String, FakeFile>();
    private static final AtomicInteger accepted = new AtomicInteger();
    private static final AtomicInteger refused = new AtomicInteger();
    private static final AtomicInteger signOuts = new AtomicInteger();
    private static final List<String> conflicts = new ArrayList<String>();
    private static int created;

    private static final class FakeFile {
        final String id;
        String name;
        final String mime;
        final String parent;
        final boolean canEdit;
        final boolean shared;
        byte[] docx;
        int version = 1;

        FakeFile(String id, String name, String mime, String parent, boolean canEdit, boolean shared, byte[] docx) {
            this.id = id;
            this.name = name;
            this.mime = mime;
            this.parent = parent;
            this.canEdit = canEdit;
            this.shared = shared;
            this.docx = docx;
        }
    }

    private static byte[] docx(String text) {
        final byte[][] out = new byte[1][];
        UserInput.onEdt(() -> {
            try {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                Document.fromString(text, Document.Format.TEXT).write(o, Document.Format.DOCX);
                out[0] = o.toByteArray();
            } catch (IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
        return out[0];
    }

    private static String text(byte[] docx) {
        final String[] out = new String[1];
        UserInput.onEdt(() -> {
            try {
                out[0] = Document.read(new ByteArrayInputStream(docx), Document.Format.DOCX).plainText();
            } catch (IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
        return out[0];
    }

    @BeforeAll
    public static void start() throws Exception {
        OfficeScreensTest.installTheme();
        String doc = "application/vnd.google-apps.document";
        files.put("DOC1", new FakeFile("DOC1", "Quarterly Plan", doc, "F1", true, false,
                docx("Quarterly figures are up")));
        files.put("DOC2", new FakeFile("DOC2", "Team notes", doc, "ROOT", true, false, docx("Notes")));
        files.put("VIEW1", new FakeFile("VIEW1", "Board minutes", doc, "ELSEWHERE", false, true,
                docx("Minutes of the board")));
        drive = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        driveBase = "http://localhost:" + drive.getAddress().getPort();
        drive.createContext("/", GoogleDriveJourneyTest::drive);
        drive.start();
        // the API on another port of the same host: another origin, the same site, as
        // clients6.google.com is to drive.google.com -- the cookies go along, CORS applies
        api = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        apiBase = "http://localhost:" + api.getAddress().getPort();
        api.createContext("/", GoogleDriveJourneyTest::api);
        api.start();
        GoogleWebSession.useHosts(driveBase + "/drive/my-drive", driveBase + "/signin?continue=",
                driveBase + "/logout", apiBase, driveBase);
        try (java.net.ServerSocket free = new java.net.ServerSocket(0)) {
            extensionPort = free.getLocalPort();
        }
        ExtensionTransport.get().unpair();
        // another test may have left it listening on the default port
        ExtensionTransport.get().stop();
        assertTrue(ExtensionTransport.get().listen(extensionPort));
        // the harness page below stands in for the extension; its origin is the fake Drive's
        ExtensionTransport.get().allowOriginsForTest(driveBase);
        com.codename1.io.Preferences.delete("office.google.web.connected");
        com.codename1.io.Preferences.delete("office.google.web.account");
        com.codename1.io.Preferences.set("office.storage", "local");
        UserInput.onEdt(() -> {
            app = new OfficeApp();
            app.init(null);
            app.start();
        });
        UserInput.settle();
    }

    @AfterAll
    public static void stop() throws Exception {
        Ask.setAnswers(null);
        ExtensionTransport.get().allowOriginsForTest();
        ExtensionTransport.get().unpair();
        ExtensionTransport.get().stop();
        drive.stop(0);
        api.stop(0);
        UserInput.onEdt(() -> com.codename1.ui.Toolbar.setGlobalToolbar(false));
        OfficeScreensTest.restoreMode();
    }

    // ---- the fake Google -------------------------------------------------------------

    private static String cookie(HttpExchange x, String name) {
        String c = x.getRequestHeaders().getFirst("Cookie");
        if (c == null) {
            return null;
        }
        for (String part : c.split(";")) {
            String p = part.trim();
            if (p.startsWith(name + "=")) {
                return p.substring(name.length() + 1);
            }
        }
        return null;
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

    private static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static void drive(HttpExchange x) throws IOException {
        String path = x.getRequestURI().getPath();
        String query = x.getRequestURI().getRawQuery();
        if (path.equals("/signin")) {
            if ("POST".equals(x.getRequestMethod())) {
                x.getRequestBody().readAllBytes();
                x.getResponseHeaders().add("Set-Cookie", "SID=s1; Path=/; Expires=Wed, 01 Jan 2031 00:00:00 GMT; HttpOnly");
                x.getResponseHeaders().add("Set-Cookie", "SAPISID=" + SAPISID
                        + "; Path=/; Expires=Wed, 01 Jan 2031 00:00:00 GMT");
                String back = query != null && query.startsWith("continue=")
                        ? java.net.URLDecoder.decode(query.substring(9), "UTF-8") : "/drive/my-drive";
                x.getResponseHeaders().add("Location", back);
                send(x, 302, null, null);
                return;
            }
            send(x, 200, "text/html", utf8("<!doctype html><html><head><title>Sign in - Google Accounts</title>"
                    + "</head><body style='font:15px sans-serif;margin:24px'><h2>Sign in</h2><p>to continue to Drive</p>"
                    + "<form method='post' action='/signin?" + (query == null ? "" : query) + "'>"
                    + "<input type='email' id='identifierId' name='identifier' placeholder='Email or phone'"
                    + " style='width:90%;padding:10px'><br><br>"
                    + "<button id='next' type='submit'>Next</button></form></body></html>"));
            return;
        }
        if (path.equals("/ext-harness")) {
            // the extension's background, as a page: its config, then the two scripts
            send(x, 200, "text/html", utf8("<!doctype html><html><head><title>extension</title><script>"
                    // what happened to the socket, for a failure message
                    + "window.__log=[];window.onerror=function(m){__log.push('error '+m);};"
                    + "(function(W){window.WebSocket=function(u){var w=new W(u);__log.push('open '+u);"
                    + "w.addEventListener('open',function(){__log.push('opened');});"
                    + "w.addEventListener('message',function(e){__log.push('in '+String(e.data).substring(0,60));});"
                    + "w.addEventListener('close',function(e){__log.push('closed '+e.code);});return w;};"
                    + "window.WebSocket.prototype=W.prototype;})(window.WebSocket);"
                    + "window.QUANTUM_OFFICE_EXTENSION={port:" + extensionPort + ",drive:'" + driveBase
                    + "',drivePage:'" + driveBase + "/drive/my-drive',api:'" + apiBase + "',browser:'firefox',"
                    // the code the toolbar button would show
                    + "showCode:function(c){window.__code=c;},"
                    + "storage:{get:function(){return Promise.resolve(localStorage.getItem('qo'));},"
                    + "set:function(t){if(t){localStorage.setItem('qo',t);}else{localStorage.removeItem('qo');}"
                    + "return Promise.resolve();}},"
                    + "cookie:function(n){var a=(document.cookie||'').split('; ');for(var i=0;i<a.length;i++){"
                    + "var p=a[i].indexOf('=');if(p>0&&a[i].substring(0,p)===n){return Promise.resolve(a[i].substring(p+1));}}"
                    + "return Promise.resolve(null);}};</script>"
                    + "<script src='/ext/google-drive-ops.js'></script><script src='/ext/background.js'></script>"
                    + "</head><body>extension</body></html>"));
            return;
        }
        if (path.equals("/ext/google-drive-ops.js") || path.equals("/ext/background.js")) {
            File f = path.endsWith("background.js") ? new File("../browser-extension/src/background.js")
                    : new File("src/main/resources/google-drive-ops.js");
            send(x, 200, "text/javascript", java.nio.file.Files.readAllBytes(f.toPath()));
            return;
        }
        if (path.equals("/logout")) {
            signOuts.incrementAndGet();
            x.getResponseHeaders().add("Set-Cookie", "SID=; Path=/; Expires=Thu, 01 Jan 1970 00:00:00 GMT");
            x.getResponseHeaders().add("Set-Cookie", "SAPISID=; Path=/; Expires=Thu, 01 Jan 1970 00:00:00 GMT");
            send(x, 200, "text/html", utf8("<html><body>Signed out</body></html>"));
            return;
        }
        if (path.startsWith("/drive")) {
            if (cookie(x, "SID") == null) {
                x.getResponseHeaders().add("Location", "/signin?continue=" + java.net.URLEncoder.encode(
                        driveBase + path, "UTF-8"));
                send(x, 302, null, null);
                return;
            }
            // Drive's page carries its web key in a script, as the real one does
            send(x, 200, "text/html", utf8("<!doctype html><html><head><title>My Drive - Google Drive</title>"
                    + "<script>var _cfg={\"apiKey\":\"" + KEY + "\"};</script></head><body>Drive</body></html>"));
            return;
        }
        send(x, 404, "text/plain", utf8("no"));
    }

    // refuses whatever Google's API would refuse from a page: no session cookie, a wrong
    // origin or key, or a SAPISIDHASH that is not sha1("<time> <SAPISID> <origin>")
    private static boolean authorised(HttpExchange x) throws IOException {
        String origin = x.getRequestHeaders().getFirst("Origin");
        String xo = x.getRequestHeaders().getFirst("X-Origin");
        String auth = x.getRequestHeaders().getFirst("Authorization");
        String q = x.getRequestURI().getRawQuery();
        if (cookie(x, "SID") == null || !driveBase.equals(origin) || !driveBase.equals(xo)
                || q == null || !q.contains("key=" + KEY) || auth == null || !auth.startsWith("SAPISIDHASH ")) {
            return false;
        }
        String v = auth.substring(12);
        int u = v.indexOf('_');
        if (u < 0) {
            return false;
        }
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-1");
            byte[] d = sha.digest(utf8(v.substring(0, u) + " " + cookie(x, "SAPISID") + " " + driveBase));
            StringBuilder hex = new StringBuilder();
            for (byte b : d) {
                hex.append(String.format("%02x", b & 0xff));
            }
            return hex.toString().equals(v.substring(u + 1)) && SAPISID.equals(cookie(x, "SAPISID"));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IOException(ex);
        }
    }

    private static String meta(FakeFile f) {
        return "{\"id\":\"" + f.id + "\",\"name\":\"" + f.name + "\",\"mimeType\":\"" + f.mime
                + "\",\"modifiedTime\":\"2026-12-1" + Math.min(f.version, 9) + "T10:00:00.000Z\",\"version\":\""
                + f.version + "\",\"parents\":[\"" + f.parent + "\"],\"capabilities\":{\"canEdit\":"
                + f.canEdit + "}}";
    }

    private static synchronized void api(HttpExchange x) throws IOException {
        String origin = x.getRequestHeaders().getFirst("Origin");
        if (origin != null) {
            x.getResponseHeaders().add("Access-Control-Allow-Origin", origin);
            x.getResponseHeaders().add("Access-Control-Allow-Credentials", "true");
        }
        if ("OPTIONS".equals(x.getRequestMethod())) {
            String h = x.getRequestHeaders().getFirst("Access-Control-Request-Headers");
            x.getResponseHeaders().add("Access-Control-Allow-Methods", "GET, POST, PATCH, PUT, DELETE");
            if (h != null) {
                x.getResponseHeaders().add("Access-Control-Allow-Headers", h);
            }
            send(x, 204, null, null);
            return;
        }
        byte[] body = x.getRequestBody().readAllBytes();
        if (!authorised(x)) {
            refused.incrementAndGet();
            send(x, 401, "application/json", utf8("{\"error\":{\"code\":401}}"));
            return;
        }
        accepted.incrementAndGet();
        String path = x.getRequestURI().getPath();
        String q = java.net.URLDecoder.decode(x.getRequestURI().getRawQuery(), "UTF-8");
        String m = x.getRequestMethod();
        if (path.equals("/drive/v3/about")) {
            send(x, 200, "application/json", utf8("{\"user\":{\"emailAddress\":\"pat@example.com\"}}"));
        } else if (path.equals("/drive/v3/files/root")) {
            send(x, 200, "application/json", utf8("{\"id\":\"ROOT\"}"));
        } else if (path.equals("/drive/v3/files") && "GET".equals(m)) {
            StringBuilder b = new StringBuilder("{\"files\":[");
            if (q.contains("application/vnd.google-apps.folder' and")) {
                b.append("{\"id\":\"F1\",\"name\":\"Plans\"}");
            } else {
                boolean shared = q.contains("sharedWithMe");
                boolean first = true;
                for (FakeFile f : files.values()) {
                    if (f.shared == shared) {
                        b.append(first ? "" : ",").append(meta(f));
                        first = false;
                    }
                }
            }
            send(x, 200, "application/json", utf8(b.append("]}").toString()));
        } else if (path.startsWith("/drive/v3/files/") && path.endsWith("/export")) {
            FakeFile f = files.get(path.substring(16, path.length() - 7));
            send(x, 200, "application/vnd.openxmlformats-officedocument.wordprocessingml.document", f.docx);
        } else if (path.startsWith("/drive/v3/files/") && "GET".equals(m)) {
            send(x, 200, "application/json", utf8(meta(files.get(path.substring(16)))));
        } else if (path.startsWith("/upload/drive/v3/files")) {
            String raw = new String(body, StandardCharsets.ISO_8859_1);
            int a = raw.indexOf("\r\n\r\n");
            String json = raw.substring(a + 4, raw.indexOf("\r\n--", a));
            int b = raw.indexOf("\r\n\r\n", raw.indexOf("\r\n--", a) + 4) + 4;
            int e = raw.lastIndexOf("\r\n--");
            byte[] data = java.util.Arrays.copyOfRange(body, b, e);
            if ("POST".equals(m)) {
                String name = json.replaceAll(".*\"name\":\"([^\"]*)\".*", "$1");
                String mime = json.replaceAll(".*\"mimeType\":\"([^\"]*)\".*", "$1");
                FakeFile f = new FakeFile("COPY" + (++created), name, mime, "ROOT", true, false, data);
                files.put(f.id, f);
                send(x, 200, "application/json", utf8("{\"id\":\"" + f.id + "\",\"version\":\"1\"}"));
            } else {
                FakeFile f = files.get(path.substring(23));
                if (!f.canEdit) {
                    send(x, 403, "application/json", utf8("{\"error\":{\"code\":403}}"));
                    return;
                }
                f.docx = data;
                f.version++;
                send(x, 200, "application/json", utf8("{\"id\":\"" + f.id + "\",\"version\":\"" + f.version + "\"}"));
            }
        } else {
            send(x, 404, "application/json", utf8("{}"));
        }
    }

    // ---- driving the app --------------------------------------------------------------

    private interface Check {
        boolean ok();
    }

    private static void waitFor(String what, Check c) {
        long end = System.currentTimeMillis() + 60000;
        while (System.currentTimeMillis() < end) {
            final boolean[] ok = new boolean[1];
            UserInput.onEdt(() -> ok[0] = c.ok());
            if (ok[0]) {
                return;
            }
            UserInput.sleep(250);
        }
        try {
            shot("timeout-" + what.replace(' ', '-'));
        } catch (Exception ignored) {
            // the failure below is the report
        }
        throw new AssertionError("timed out waiting for " + what);
    }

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

    private static Component current(String name) {
        Form f = Display.getInstance().getCurrent();
        return f == null ? null : named(f, name);
    }

    private static DocumentView view() {
        Form f = Display.getInstance().getCurrent();
        return f == null ? null : find(f);
    }

    private static DocumentView find(Component c) {
        if (c instanceof DocumentView) {
            return (DocumentView) c;
        }
        if (c instanceof com.codename1.ui.Container) {
            com.codename1.ui.Container k = (com.codename1.ui.Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                DocumentView r = find(k.getComponentAt(i));
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }

    private static void press(String name) {
        final Component[] c = new Component[1];
        waitFor(name, () -> (c[0] = current(name)) != null);
        UserInput.onEdt(() -> ((com.codename1.ui.Button) c[0]).pressed());
        UserInput.onEdt(() -> ((com.codename1.ui.Button) c[0]).released());
        UserInput.settle();
    }

    private static void type(String s) {
        for (int i = 0; i < s.length(); i++) {
            UserInput.key(s.charAt(i));
        }
        UserInput.settle();
    }

    private static void shot(String name) throws Exception {
        String dir = System.getProperty("journey.out");
        if (dir == null) {
            dir = "target/journey";
        }
        new File(dir).mkdirs();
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
        javax.imageio.ImageIO.write(b, "png", new File(dir, "google-" + name + ".png"));
    }

    private static void both(String name) throws Exception {
        UserInput.onEdt(() -> Appearance.setMode(Appearance.LIGHT));
        shot(name + "-light");
        UserInput.onEdt(() -> Appearance.setMode(Appearance.DARK));
        shot(name + "-dark");
        UserInput.onEdt(() -> Appearance.setMode(Appearance.LIGHT));
        UserInput.settle();
    }

    private static int status(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("Cookie", "SID=s1; SAPISID=" + SAPISID);
        c.setRequestProperty("Origin", driveBase);
        c.setRequestProperty("X-Origin", driveBase);
        c.setRequestProperty("Authorization", "SAPISIDHASH 1_0000");
        return c.getResponseCode();
    }

    private static final class Answers implements Ask.Answers {
        @Override
        public String value(String title) {
            return null;
        }

        @Override
        public int choice(String title, String[] labels) {
            conflicts.add(title + ": " + String.join("|", labels));
            return 0;
        }

        @Override
        public void told(String title, String t) {
            // nothing asked
        }
    }

    @Test
    @Order(1)
    public void googleDriveInOurListAndGoogleDocsInOurEditor() throws Exception {
        // the fake holds the line Google holds: a forged signature is refused
        assertEquals(401, status(apiBase + "/drive/v3/files?key=" + KEY));
        refused.set(0);

        // Google Drive in the sidebar: not signed in, so the connect sheet asks for the
        // browser (Safari is offered on a Mac), with a picture of where to click in each
        Display.getInstance().setProperty("office.os", "mac");
        press("place.google");
        waitFor("the browser choice", () -> current("Connect-browser") != null);
        both("connect-choose");
        press("Connect-safari");
        waitFor("Safari's steps", () -> current("Connect-safari-picture") != null
                && current("Connect-waiting-extension") != null);
        both("connect-safari");
        press("Connect-back");
        press("Connect-firefox");
        waitFor("Firefox's steps", () -> current("Connect-firefox-picture") != null);
        both("connect-firefox");
        press("Connect-back");
        Display.getInstance().setProperty("office.os", "");
        // without an extension: the small sign-in sheet inside the app
        press("Connect-inapp");
        waitFor("the sign-in sheet", () -> current("GoogleSignIn-browser") != null
                && ((BrowserComponent) current("GoogleSignIn-browser")).getURL() != null
                && ((BrowserComponent) current("GoogleSignIn-browser")).getURL().contains("/signin"));
        final int[] size = new int[4];
        UserInput.onEdt(() -> {
            Component sheet = current("GoogleSignIn-browser");
            size[0] = sheet.getWidth();
            size[1] = sheet.getHeight();
            size[2] = Display.getInstance().getDisplayWidth();
            size[3] = Display.getInstance().getDisplayHeight();
        });
        assertTrue(size[0] < size[2] && size[1] < size[3], "a sheet, not the whole window: " + size[0] + "x"
                + size[1] + " of " + size[2] + "x" + size[3]);
        both("signin-sheet");

        // the person signs in on Google's page; the sheet closes by itself
        UserInput.onEdt(() -> ((BrowserComponent) current("GoogleSignIn-browser")).execute(
                "document.getElementById('identifierId').value='pat@example.com';document.forms[0].submit();"));
        waitFor("the Drive listed in our own list", () -> current("GoogleSignIn-browser") == null
                && current("file-DOC1") != null);
        assertTrue(GoogleWebSession.get().isSignedIn());
        waitFor("the account", () -> "pat@example.com".equals(GoogleWebSession.get().account()));
        assertNotNull(current("file-DOC2"), "a file at the top of My Drive");
        assertNull(current("file-VIEW1"), "a shared file is under Shared with me, not My Drive");
        assertNotNull(current("place.google-shared"), "Shared with me in the sidebar");
        final String[] meta = new String[1];
        UserInput.onEdt(() -> meta[0] = current("file-DOC1").getParent().toString()
                + describe(current("file-DOC1").getParent()));
        assertTrue(meta[0].contains("In Plans - Edited"), meta[0]);
        assertNull(current("GoogleDocsWindow"), "no web page anywhere");
        both("drive-list");

        // a Google Doc opens in our word processor, badged, with Google's text
        press("file-DOC1");
        waitFor("the editor", () -> view() != null);
        final String[] seen = new String[2];
        UserInput.onEdt(() -> {
            seen[0] = view().getDocument().plainText();
            seen[1] = ((Label) current("docBadge")).getText();
        });
        assertTrue(seen[0].contains("Quarterly figures are up"), seen[0]);
        assertEquals("Google Docs", seen[1]);
        both("doc-in-editor");

        // typing is written back into the same Google file by AutoSave
        type("Q4 ");
        waitFor("the autosave in Google", () -> files.get("DOC1").version == 2);
        assertTrue(text(files.get("DOC1").docx).contains("Q4"), text(files.get("DOC1").docx));
        assertEquals(3, files.size(), "saved into the same file, no copy");
        both("doc-saved");

        // someone edits it on Google meanwhile; the next autosave asks, never overwrites
        files.get("DOC1").docx = docx("Changed on the web");
        files.get("DOC1").version = 5;
        Ask.setAnswers(new Answers());
        try {
            type("X");
            waitFor("keep both", () -> files.size() == 4);
        } finally {
            Ask.setAnswers(null);
        }
        assertEquals(1, conflicts.size(), conflicts.toString());
        assertTrue(conflicts.get(0).contains("Keep both|Replace with mine"), conflicts.get(0));
        assertEquals("Changed on the web", text(files.get("DOC1").docx).trim(), "theirs untouched");
        FakeFile copy = files.get("COPY1");
        assertEquals("Quarterly Plan (your copy)", copy.name);
        assertEquals("application/vnd.google-apps.document", copy.mime, "the copy is a Google Doc too");
        assertTrue(text(copy.docx).contains("Q4"), text(copy.docx));
        // editing goes on in the copy
        type("Y");
        waitFor("the copy saved again", () -> files.get("COPY1").version == 2);
        assertEquals(5, files.get("DOC1").version);

        // a file shared view-only says it saves as a copy before anything is typed
        UserInput.onEdt(() -> app.showFiles());
        UserInput.settle();
        press("place.google-shared");
        waitFor("shared with me", () -> current("file-VIEW1") != null);
        both("shared-list");
        press("file-VIEW1");
        waitFor("the view-only file", () -> view() != null && current("GoogleCopyNote") != null);
        both("view-only-notice");
        type("Z");
        waitFor("its copy", () -> files.size() == 5);
        assertEquals("Board minutes (your copy)", files.get("COPY2").name);
        assertEquals("Minutes of the board", text(files.get("VIEW1").docx).trim(), "the shared file untouched");

        assertEquals(0, refused.get(), "every request the app made was signed as Google's web client signs");
        assertTrue(accepted.get() > 8, String.valueOf(accepted.get()));

        // Settings, Accounts: the account and Sign out
        UserInput.onEdt(() -> {
            Form f = new Form("Accounts", new com.codename1.ui.layouts.BorderLayout());
            f.add(com.codename1.ui.layouts.BorderLayout.CENTER, com.codenameone.office.ui.CloudOnboarding.panel(
                    new com.codenameone.office.ui.CloudOnboarding.Listener() {
                        @Override
                        public void localOnly() {
                        }

                        @Override
                        public void connected() {
                        }

                        @Override
                        public void cloudDrive(String key) {
                        }
                    }));
            f.show();
        });
        UserInput.settle();
        waitFor("the account row", () -> current("Drive-google-account") != null);
        UserInput.onEdt(() -> seen[0] = ((Label) current("Drive-google-account")).getText());
        assertEquals("Signed in as pat@example.com", seen[0], "the in-app sign-in, no extension");
        both("accounts");
        press("Drive-google-signout");
        assertFalse(GoogleWebSession.get().isSignedIn());
        waitFor("Google's sign-out page", () -> signOuts.get() == 1);
    }

    private static String describe(Component c) {
        StringBuilder b = new StringBuilder();
        if (c instanceof Label) {
            b.append(((Label) c).getText()).append(' ');
        } else if (c instanceof com.codename1.components.SpanLabel) {
            b.append(((com.codename1.components.SpanLabel) c).getText()).append(' ');
        }
        if (c instanceof com.codename1.ui.Container) {
            com.codename1.ui.Container k = (com.codename1.ui.Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                b.append(describe(k.getComponentAt(i)));
            }
        }
        return b.toString();
    }

    @Test
    @Order(2)
    public void googleDriveThroughTheBrowserExtension() throws Exception {
        if (GoogleWebSession.get().isSignedIn()) {
            UserInput.onEdt(() -> GoogleWebSession.get().signOut());
        }
        UserInput.onEdt(() -> app.showFiles());
        UserInput.settle();
        int before = accepted.get();
        refused.set(0);

        // Google Drive: the browser choice, then Firefox's steps, waiting for the extension
        press("place.google");
        waitFor("the browser choice", () -> current("Connect-browser") != null);
        press("Connect-firefox");
        waitFor("waiting for Firefox", () -> current("Connect-waiting-extension") != null);
        assertFalse(GoogleWebSession.get().viaExtension());

        // the person turns the extension on: its background signs in to the (fake) Google in
        // its own browser and connects to the app
        final BrowserComponent[] ext = new BrowserComponent[1];
        UserInput.onEdt(() -> {
            ext[0] = new BrowserComponent();
            ext[0].setURL(driveBase + "/signin?continue=" + com.codename1.io.Util.encodeUrl(driveBase + "/ext-harness"));
        });
        waitFor("the browser's sign-in page", () -> ext[0].getURL() != null && ext[0].getURL().contains("/signin"));
        com.codename1.io.Util.sleep(500);
        UserInput.onEdt(() -> ext[0].execute(
                "document.getElementById('identifierId').value='pat@example.com';document.forms[0].submit();"));
        try {
            // the extension greets; the sheet shows a code, the extension the same one, and
            // the person pairs once they match
            waitFor("the pairing code", () -> current("Connect-pair-code") != null);
            final String[] codes = new String[2];
            UserInput.onEdt(() -> codes[0] = ((Label) current("Connect-pair-code")).getText());
            UserInput.onEdt(() -> ext[0].execute(20000, "callback.onSuccess(String(window.__code))",
                    v -> codes[1] = v == null ? "null" : v.getValue()));
            waitFor("the extension's code", () -> codes[1] != null);
            assertEquals(codes[0], codes[1], "the extension shows the code the app shows");
            assertTrue(codes[0].matches("[0-9]{3} [0-9]{3}"), codes[0]);
            assertFalse(ExtensionTransport.get().isPaired(), "nothing paired before the person confirms");
            both("connect-pair");
            press("Connect-pair-match");
            // the sheet notices the pairing by itself and reads the account through it
            long end = System.currentTimeMillis() + 60000;
            while (!(current("Connect-account") != null
                    && "pat@example.com".equals(((Label) current("Connect-account")).getText()))) {
                if (System.currentTimeMillis() > end) {
                    final String[] state = new String[1];
                    String probe;
                    try (java.net.Socket j = new java.net.Socket("127.0.0.1", extensionPort)) {
                        probe = "java connects";
                    } catch (java.io.IOException ex) {
                        probe = "java: " + ex;
                    }
                    final String jp = probe;
                    UserInput.onEdt(() -> ext[0].execute(20000, "fetch('http://127.0.0.1:" + extensionPort + "/')"
                            + ".then(function(r){return 'status '+r.status;},function(e){return 'fetch '+e;})"
                            + ".then(function(f){callback.onSuccess(JSON.stringify({fetch:f,port:" + extensionPort
                            + ",listening:" + ExtensionTransport.get().port() + ",java:'" + jp.replace("'", "") + "',"
                            + "href:location.href,"
                            + "ops:typeof GoogleDriveOps,ext:typeof QuantumOfficeExtension,log:(window.__log||[]).slice(0,4)}));})",
                            v -> state[0] = v == null ? "null" : v.getValue()));
                    long w = System.currentTimeMillis() + 10000;
                    while (state[0] == null && System.currentTimeMillis() < w) {
                        Thread.sleep(100);
                    }
                    shot("timeout-extension");
                    org.junit.jupiter.api.Assertions.fail("not connected through the extension; the extension page: "
                            + state[0] + "; paired " + ExtensionTransport.get().isPaired());
                }
                Thread.sleep(200);
            }
            assertTrue(ExtensionTransport.get().isPaired());
            assertTrue(GoogleWebSession.get().viaExtension());
            assertEquals("firefox", ExtensionTransport.get().browser());
            both("connect-connected");
            press("Connect-open");
            waitFor("the Drive listed through the extension", () -> current("file-DOC1") != null);
            both("extension-drive-list");

            // a save through the extension compares the version first, as the hidden browser does
            final com.codenameone.office.storage.GoogleDriveProvider drive = GoogleWebSession.get().provider(false);
            drive.list();
            byte[] notes = drive.load("DOC2");
            assertTrue(text(notes).contains("Notes"));
            files.get("DOC2").version = 9;
            assertThrows(RevisionConflictException.class, () -> drive.saveAs("DOC2", "Team notes.docx", notes));
            assertEquals(9, files.get("DOC2").version, "theirs untouched");
            assertEquals(0, refused.get(), "the extension signed every request as Google's web client does");
            assertTrue(accepted.get() > before + 4, (accepted.get() - before) + " requests");

            // Settings, Accounts names the browser; signing out unpairs and leaves its Google alone
            final String[] seen = new String[1];
            UserInput.onEdt(() -> {
                Form f = new Form("Accounts", new com.codename1.ui.layouts.BorderLayout());
                f.add(com.codename1.ui.layouts.BorderLayout.CENTER, com.codenameone.office.ui.CloudOnboarding.panel(
                        new com.codenameone.office.ui.CloudOnboarding.Listener() {
                            @Override
                            public void localOnly() {
                            }

                            @Override
                            public void connected() {
                            }

                            @Override
                            public void cloudDrive(String key) {
                            }
                        }));
                f.show();
            });
            UserInput.settle();
            waitFor("the account row", () -> current("Drive-google-account") != null);
            UserInput.onEdt(() -> seen[0] = ((Label) current("Drive-google-account")).getText());
            assertEquals("Signed in as pat@example.com, through Firefox", seen[0]);
            assertTrue(current("Drive-google-unpair") != null, "the paired browser can be unpaired");
            both("extension-accounts");
            press("Drive-google-unpair");
            assertFalse(ExtensionTransport.get().isPaired());
            waitFor("unpaired", () -> current("Drive-google-unpair") == null);
            press("Drive-google-signout");
            assertFalse(ExtensionTransport.get().isPaired());
            waitFor("the extension dropped", () -> !ExtensionTransport.get().isConnected());
        } finally {
            UserInput.onEdt(() -> ext[0].setURL("about:blank"));
        }
    }
}
