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

import com.codename1.collab.CollabDocument;
import com.codename1.collab.OpId;
import com.codename1.collab.SharedText;
import com.codename1.io.Preferences;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.util.ImageIO;
import com.codenameone.office.edit.EditorProbe;
import com.codenameone.office.edit.PartEditor;
import com.codenameone.office.edit.PartEditors;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.server.LiveEditing;
import com.codenameone.office.server.LiveProbe;
import com.codenameone.office.server.OfficeServer;
import com.codenameone.office.server.RelayTransport;
import com.codenameone.office.server.ServerStorageProvider;
import com.codenameone.office.sync.CollabSession;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/// One real Office client in a JVM of its own, for the two-client collaboration test: the
/// JavaSE port (under Xvfb), the real `OfficeApp`, signed in to a real server, opening
/// documents from its home screen with a click and editing them through the editors.
///
/// It takes one command per line on standard input, tab separated, and answers each on
/// standard output with one line, `@@OK <payload>` or `@@ERR <reason>`, newlines in the
/// payload written as `\n`. Everything else the app prints goes to standard error.
/// Each process needs its own `-Duser.home`: preferences, tokens, device keys and the
/// pending-edit log all live under it.
public final class CollabClient {
    private static PrintStream answers;
    private static OfficeApp app;

    private CollabClient() {
    }

    /// Runs commands until `quit` or the end of input.
    public static void main(String[] args) throws Exception {
        answers = new PrintStream(new FileOutputStream(java.io.FileDescriptor.out), true, "UTF-8");
        System.setOut(System.err);
        Display.init(null);
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line;
        while ((line = in.readLine()) != null) {
            String[] c = line.split("\t", -1);
            if ("quit".equals(c[0])) {
                answer(true, "bye");
                break;
            }
            try {
                answer(true, run(c));
            } catch (Throwable t) { // NOPMD AvoidCatchingThrowable - every failure is an answer, never a hang
                java.io.StringWriter sw = new java.io.StringWriter();
                t.printStackTrace(new java.io.PrintWriter(sw));
                answer(false, sw.toString());
            }
        }
        System.exit(0);
    }

    private static void answer(boolean ok, String payload) {
        String p = payload == null ? "" : payload.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "");
        answers.println((ok ? "@@OK " : "@@ERR ") + p);
    }

    private interface EdtTask<T> {
        T run() throws Exception;
    }

    // runs on the EDT and hands back the result or what it threw
    private static <T> T edt(final EdtTask<T> task) throws Exception {
        final AtomicReference<Object> result = new AtomicReference<Object>();
        final AtomicReference<Throwable> failure = new AtomicReference<Throwable>();
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        CN.callSerially(() -> {
            try {
                result.set(task.run());
            } catch (Throwable t) { // NOPMD AvoidCatchingThrowable - thrown on the EDT it raises a modal dialog no one dismisses
                failure.set(t);
            } finally {
                done.countDown();
            }
        });
        if (!done.await(20, java.util.concurrent.TimeUnit.SECONDS)) {
            // a modal dialog or a wait on the EDT: say where, or the test only sees silence
            StringBuilder b = new StringBuilder("the EDT did not come back");
            for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
                if (e.getKey().getName().startsWith("EDT")) {
                    for (StackTraceElement el : e.getValue()) {
                        b.append("\n  at ").append(el);
                    }
                }
            }
            Form f = CN.getCurrentForm();
            if (f != null) {
                b.append("\nshowing ").append(f.getClass().getSimpleName()).append(":");
                texts(f, b);
            }
            throw new IOException(b.toString());
        }
        if (failure.get() != null) {
            throw new IllegalStateException("on the EDT", failure.get());
        }
        @SuppressWarnings("unchecked")
        T t = (T) result.get();
        return t;
    }

    private static String run(String[] c) throws Exception {
        switch (c[0]) {
            case "signin":
                return signIn(c[1], c[2], c[3]);
            case "create":
                return create(PartKind.valueOf(c[1]), c[2], "1".equals(c[3]));
            case "share":
                return edt(() -> String.valueOf(listed().shareWith(c[1], c[2], c[3])));
            case "link":
                return edt(() -> listed().createLink(c[1], c[2], 0));
            case "start":
                return start();
            case "open":
                return open(c[1]);
            case "state":
                return edt(() -> {
                    RelayTransport r = app.journeyRelay();
                    return r == null ? "none" : r.getState();
                });
            case "caret":
                edt(() -> {
                    EditorProbe.caret(app.journeyEditor(), Integer.parseInt(c[1]), Integer.parseInt(c[2]));
                    return null;
                });
                return "";
            case "type":
                return type(Integer.parseInt(c[1]), c[2], Integer.parseInt(c[3]));
            case "delete":
                edt(() -> {
                    EditorProbe.delete(app.journeyEditor(), Integer.parseInt(c[1]), Integer.parseInt(c[2]),
                            Integer.parseInt(c[3]));
                    return null;
                });
                return String.valueOf(System.currentTimeMillis());
            case "cell":
                edt(() -> {
                    EditorProbe.cell(app.journeyEditor(), Integer.parseInt(c[1]), Integer.parseInt(c[2]), c[3]);
                    return null;
                });
                return String.valueOf(System.currentTimeMillis());
            case "addSlide":
                return edt(() -> EditorProbe.addSlide(app.journeyEditor(), Integer.parseInt(c[1])));
            case "slideText":
                edt(() -> {
                    EditorProbe.slideText(app.journeyEditor(), Integer.parseInt(c[1]), c[2]);
                    return null;
                });
                return String.valueOf(System.currentTimeMillis());
            case "dump":
                return edt(() -> EditorProbe.dump(app.journeyEditor()));
            case "await":
                return await(c[1], Long.parseLong(c[2]));
            case "unacked":
                return edt(() -> {
                    CollabSession s = app.journeySession();
                    return s == null ? "-1" : String.valueOf(s.unacknowledged());
                });
            case "presence":
                return edt(() -> {
                    LiveEditing l = app.journeyLive();
                    return l == null ? "" : LiveProbe.status(l) + "\n" + LiveProbe.others(l);
                });
            case "caretOf":
                return edt(() -> String.valueOf(caretOf(c[1])));
            case "shot":
                return shot(c[1]);
            case "close":
                return close();
            case "anon":
                return anonymous(c[1], c[2], c[3]);
            default:
                throw new IllegalArgumentException("unknown command " + c[0]);
        }
    }

    // the app's own sign-in, then the device setup the sign-in dialog does: an account's
    // first device makes its recovery key (the dialog that shows it has no one to read it)
    private static String signIn(final String origin, final String email, final String password)
            throws Exception {
        final AtomicReference<String> outcome = new AtomicReference<String>();
        final OfficeServer.Failed failed = (status, message) -> outcome.set("failed " + status + ": " + message);
        edt(() -> {
            OfficeServer.connect(origin, () -> OfficeServer.signIn(email, password,
                    () -> outcome.set("ok"), failed), failed);
            return null;
        });
        long until = System.currentTimeMillis() + 30000;
        while (outcome.get() == null && System.currentTimeMillis() < until) {
            Thread.sleep(20);
        }
        if (!"ok".equals(outcome.get())) {
            throw new IOException("sign-in: " + outcome.get());
        }
        // the server advertises its socket by its own address, which would go around a
        // proxy standing in for this client's network: the socket takes the origin's
        String ws = Preferences.get("office.server.ws", "");
        int path = ws.indexOf("/ws/");
        if (path > 0 && origin.startsWith("http://")) {
            Preferences.set("office.server.ws", "ws://" + origin.substring(7) + ws.substring(path));
        }
        // on the EDT, as the app does it: the provider reads the device identity on a
        // thread of its own and hands it over on the EDT
        final int setup = edt(() -> {
            ServerStorageProvider p = new ServerStorageProvider();
            int state = p.deviceSetup();
            if (state == ServerStorageProvider.DEVICE_FIRST) {
                p.createRecoveryKey();
            }
            // the device's keys are published as it lists, so a document can be shared with it
            p.list();
            return state;
        });
        Preferences.set("office.storage", "server");
        return OfficeServer.user() + " " + setup;
    }

    private static String create(PartKind kind, String title, boolean serverProcessed) throws Exception {
        final OfficeFile file = new OfficeFile(kind, title);
        edt(() -> {
            PartEditor e = PartEditors.open(file);
            if (kind == PartKind.DOCUMENT) {
                EditorProbe.caret(e, 0, -1);
                EditorProbe.docView(e).typeText("Shared from the start.");
            } else if (kind == PartKind.SHEET) {
                EditorProbe.cell(e, 0, 0, "Item");
                EditorProbe.cell(e, 0, 1, "Cost");
            }
            file.setPartData(file.getRoot().getId(), e.save());
            return null;
        });
        // a new provider reads the device's keys on a background thread; the app's provider
        // has long had them by the time anyone creates a document, so this one waits too, or
        // the save is kept on the device under an outbox entry the server does not know
        final ServerStorageProvider p = edt(ServerStorageProvider::new);
        final java.util.concurrent.CountDownLatch keys = new java.util.concurrent.CountDownLatch(1);
        edt(() -> {
            p.whenKeysReady(keys::countDown);
            return null;
        });
        if (!keys.await(30, java.util.concurrent.TimeUnit.SECONDS)) {
            throw new IOException("the device's keys did not load");
        }
        return edt(() -> {
            String id = p.save(null, title, file.toBytes());
            if (serverProcessed) {
                p.setServerProcessing(id, title, true, file.toBytes());
            }
            return id;
        });
    }

    private static String start() throws Exception {
        edt(() -> {
            app = new OfficeApp();
            app.init(null);
            app.start();
            return null;
        });
        long until = System.currentTimeMillis() + 60000;
        while (System.currentTimeMillis() < until) {
            boolean home = edt(() -> {
                Form f = CN.getCurrentForm();
                return f != null && find(f, "file-") != null;
            });
            if (home) {
                return "home";
            }
            Thread.sleep(50);
        }
        throw new IOException("the home screen never listed a server document; showing " + currentTitle());
    }

    private static String currentTitle() throws Exception {
        return edt(() -> {
            Form f = CN.getCurrentForm();
            return f == null ? "nothing" : f.getClass().getSimpleName() + " " + f.getTitle();
        });
    }

    // the offset in its paragraph where `user`'s caret is drawn here, from their latest
    // presence frame, as the editor places it; -1 when there is none
    private static int caretOf(String user) {
        LiveEditing l = app.journeyLive();
        Map<String, Object> frame = l == null ? null : LiveProbe.others(l).get(user);
        Object part = frame == null ? null : frame.get("part");
        Object anchor = frame == null ? null : frame.get("anchor");
        CollabDocument doc = app.journeySession().getDocument();
        if (!(part instanceof String) || !(anchor instanceof String) || !doc.has((String) part)) {
            return -1;
        }
        if (((String) anchor).length() == 0) {
            return 0;
        }
        SharedText t = doc.getText((String) part);
        OpId id = OpId.parse((String) anchor);
        int i = id == null ? -1 : t.indexOf(id);
        return i < 0 ? -1 : i + 1;
    }

    // a provider that has listed the files, as the one behind the app's share dialog has:
    // which documents are sealed, and so need their key sent, it learns from the list
    private static ServerStorageProvider listed() throws IOException {
        ServerStorageProvider p = new ServerStorageProvider();
        p.list();
        return p;
    }

    // the text a form shows, read off the EDT only to explain a hang
    private static void texts(Container c, StringBuilder b) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k instanceof com.codename1.ui.Label) {
                b.append(" [").append(((com.codename1.ui.Label) k).getText()).append(']');
            } else if (k instanceof com.codename1.ui.TextArea) {
                b.append(" [").append(((com.codename1.ui.TextArea) k).getText()).append(']');
            } else if (k instanceof Container) {
                texts((Container) k, b);
            }
        }
    }

    private static Component find(Container c, String namePrefix) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k.getName() != null && k.getName().startsWith(namePrefix)) {
                return k;
            }
            if (k instanceof Container) {
                Component in = find((Container) k, namePrefix);
                if (in != null) {
                    return in;
                }
            }
        }
        return null;
    }

    // a click on the document's card in the home screen, as a person opens it; done once
    // the live channel says the document has caught up with the server
    private static String open(final String id) throws Exception {
        final long t0 = System.currentTimeMillis();
        edt(() -> {
            Form f = CN.getCurrentForm();
            Component lead = find(f, "file-" + id);
            if (lead == null) {
                throw new IllegalStateException("no card for " + id + " on " + f.getTitle());
            }
            Component card = lead.getParent();
            int x = card.getAbsoluteX() + card.getWidth() / 2;
            int y = card.getAbsoluteY() + card.getHeight() / 2;
            f.pointerPressed(x, y);
            f.pointerReleased(x, y);
            return null;
        });
        long until = t0 + 30000;
        while (System.currentTimeMillis() < until) {
            String state = edt(() -> {
                RelayTransport r = app.journeyRelay();
                return r == null || app.journeySession() == null ? "none" : r.getState();
            });
            if ("live".equals(state)) {
                return String.valueOf(System.currentTimeMillis() - t0);
            }
            Thread.sleep(20);
        }
        throw new IOException("the document never went live; showing " + currentTitle());
    }

    // one character at a time, as keys are pressed, from the end of paragraph `para`
    private static String type(final int para, final String text, int delay) throws Exception {
        edt(() -> {
            EditorProbe.caret(app.journeyEditor(), para, -1);
            return null;
        });
        long first = 0;
        for (int i = 0; i < text.length(); i++) {
            final String ch = text.substring(i, i + 1);
            edt(() -> {
                EditorProbe.type(app.journeyEditor(), ch);
                return null;
            });
            if (i == 0) {
                first = System.currentTimeMillis();
            }
            if (delay > 0) {
                Thread.sleep(delay);
            }
        }
        return first + " " + System.currentTimeMillis();
    }

    // when the open model first holds `text`; the time on this host's clock, which the
    // other client shares
    private static String await(final String text, long timeout) throws Exception {
        long until = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < until) {
            String d = edt(() -> EditorProbe.dump(app.journeyEditor()));
            if (d.indexOf(text) >= 0) {
                return String.valueOf(System.currentTimeMillis());
            }
            Thread.sleep(5);
        }
        throw new IOException("never saw \"" + text + "\"");
    }

    private static String shot(String path) throws Exception {
        final AtomicReference<Image> img = new AtomicReference<Image>();
        edt(() -> {
            Form f = CN.getCurrentForm();
            f.revalidate();
            Image i = Image.createImage(f.getWidth(), f.getHeight(), 0xffffffff);
            // the whole form, its glass pane (where the others' carets are) included
            f.paintComponent(i.getGraphics(), true);
            if (f.getGlassPane() != null) {
                f.getGlassPane().paint(i.getGraphics(), new com.codename1.ui.geom.Rectangle(0, 0, f.getWidth(),
                        f.getHeight()));
            }
            img.set(i);
            return null;
        });
        try (OutputStream o = new FileOutputStream(path)) {
            ImageIO.getImageIO().save(img.get(), o, ImageIO.FORMAT_PNG, 1);
        }
        return path;
    }

    private static String close() throws Exception {
        edt(() -> {
            app.closeOpenFile();
            return null;
        });
        long until = System.currentTimeMillis() + 30000;
        while (System.currentTimeMillis() < until) {
            if (edt(() -> app.journeyEditor() == null && find(CN.getCurrentForm(), "file-") != null)) {
                return "closed";
            }
            Thread.sleep(20);
        }
        throw new IOException("the document did not close; showing " + currentTitle());
    }

    // a person with nothing but a public link: no account, no token
    private static String anonymous(String origin, String link, String id) throws Exception {
        StringBuilder out = new StringBuilder();
        String[] got = http("GET", link, null);
        out.append("get ").append(got[0]).append('\n');
        String data = got[1].replaceAll("(?s).*\"data\"\\s*:\\s*\"([^\"]*)\".*", "$1");
        final OfficeFile file = OfficeFile.read(Base64.getDecoder().decode(data));
        out.append(edt(() -> EditorProbe.dump(PartEditors.open(file))));
        out.append("\nput ").append(http("PUT", link, "{\"title\":\"\",\"data\":\"" + data + "\"}")[0]);
        out.append("\nticket ").append(http("POST", origin + "/api/documents/" + id + "/ticket", "{}")[0]);
        out.append("\ndocument ").append(http("GET", origin + "/api/documents/" + id, null)[0]);
        return out.toString();
    }

    private static String[] http(String method, String url, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = c.getOutputStream()) {
                o.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        if (in != null) {
            try (InputStream i = in) {
                i.transferTo(b);
            }
        }
        return new String[]{String.valueOf(code), new String(b.toByteArray(), StandardCharsets.UTF_8)};
    }
}
