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
package com.codenameone.devruntime;

import com.codename1.impl.interp.InterpPairingSecret;
import com.codename1.io.Preferences;
import com.codename1.io.Socket;
import com.codename1.io.SocketConnection;
import com.codename1.io.Util;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/// "Try a sample push": this app plays the computer, for someone who has none
/// -- an App Store reviewer, for one.
///
/// It speaks the desktop push tool's side of the protocol to this app's own
/// receiver over loopback, so the sample goes through exactly what a computer's
/// push does: a six-digit code shown here the way the desktop prints it, the
/// ordinary pairing prompt where the person types it, the Once/Always approval,
/// and then the run, with its source under "View and edit source". Nothing is
/// trusted on the strength of being local -- the receiver cannot tell this
/// sender from a computer, which is the point.
///
/// The receiver dials out, so on iOS this listens on loopback and the
/// receiver's dial loop finds it. On Android the receiver listens on the push
/// port itself, so this connects to it instead; the desktop speaks first either
/// way, so the exchange is the same.
///
/// The bundle is `cn1-sample-push.cn1ip`, built from `sample-push/` when the
/// app is built, by the writer a desktop push uses.
public final class SamplePush {
    static final String BUNDLE = "/cn1-sample-push.cn1ip";
    private static final int PORT = 18234;
    private static final String PREF_PEER = "cn1SamplePushPeer";
    private static final String PEER_NAME = "Sample push (this app)";
    /// Longer than the pairing and approval prompts' own deadlines, so those
    /// end the exchange first and say why.
    private static final long SESSION_TIMEOUT_MS = 5 * 60 * 1000L;

    private static final int STATE_PAIR = 0;
    private static final int STATE_PUSH = 1;
    private static final int STATE_DONE = 2;

    private static final Object LOCK = new Object();
    private static SamplePush active;

    private final String code;
    private final byte[] bundle;
    private final String peerId;
    private final long startedAt = System.currentTimeMillis();
    private int state = STATE_PAIR;
    private byte[] secret;
    private String deviceId;
    private Socket.StopListening listener;

    private SamplePush(String code, byte[] bundle, String peerId) {
        this.code = code;
        this.bundle = bundle;
        this.peerId = peerId;
    }

    /// Accepted loopback connections, handed to the session in progress.
    public static class Connection extends SocketConnection {
        public void connectionEstablished(InputStream is, OutputStream os) {
            SamplePush s = current();
            if (s != null) {
                s.serve(is, os);
            } else {
                Util.cleanup(is);
                Util.cleanup(os);
            }
        }

        public void connectionError(int errorCode, String message) {
            // A failed accept; the listener keeps going until the session ends.
        }
    }

    /// Starts from the pairing screen, on the event thread.
    static void start() {
        if (current() != null) {
            Dialog.show("Sample push", "A sample push is already waiting for the pairing prompt.",
                    "OK", null);
            return;
        }
        byte[] bundle = readBundle();
        if (bundle == null) {
            Dialog.show("Sample push", "This build has no sample bundle.", "OK", null);
            return;
        }
        String code = newCode();
        System.out.println("CN1SS:SAMPLE code shown");
        boolean go = Dialog.show("Sample push",
                "This app will now act as your computer and send a sample program.\n\n"
                + "Pairing code:  " + code + "\n\n"
                + "Remember it, tap Continue, then type it in the pairing prompt that"
                + " appears, tap Pair, and choose Once or Always.",
                "Continue", "Cancel");
        if (!go) {
            return;
        }
        final SamplePush s = new SamplePush(code, bundle, peerId());
        synchronized (LOCK) {
            if (active != null) {
                return;
            }
            active = s;
        }
        new Thread(new Runnable() {
            public void run() {
                s.run();
            }
        }, "cn1-sample-push").start();
    }

    /// A test hook like the editor's: `cn1-sample-push-autorun` in the first
    /// file system root starts a sample push once, which still stops at the
    /// pairing prompt for a person to answer.
    static void autorunIfAsked() {
        com.codename1.io.FileSystemStorage fs = com.codename1.io.FileSystemStorage.getInstance();
        String root = fs.getRoots()[0];
        String marker = root + (root.endsWith("/") ? "" : "/") + "cn1-sample-push-autorun";
        if (fs.exists(marker)) {
            fs.delete(marker);
            System.out.println("CN1SS:SAMPLE autorun");
            DeviceRuntimeForm.showPushScreen();
            Display.getInstance().callSerially(new Runnable() {
                public void run() {
                    start();
                }
            });
        }
    }

    private static SamplePush current() {
        synchronized (LOCK) {
            return active;
        }
    }

    private void run() {
        try {
            if (DeviceRuntimeService.getInstance().isListening()) {
                dialReceiver();
            } else if (Socket.isLoopbackServerSocketSupported()) {
                listener = Socket.listenLoopback(PORT, Connection.class);
                System.out.println("CN1SS:SAMPLE listening on loopback");
                waitUntilDone();
            } else {
                finish(false, "this device cannot reach its own receiver");
            }
        } catch (Throwable t) {
            finish(false, String.valueOf(t.getMessage()));
        }
    }

    /// Android: the receiver is the listener, so connect to it, one frame per
    /// connection, as the desktop does when it finds a device by scanning.
    private void dialReceiver() {
        while (!isDone()) {
            final boolean[] over = new boolean[1];
            SocketConnection sc = new SocketConnection() {
                public void connectionEstablished(InputStream is, OutputStream os) {
                    try {
                        serve(is, os);
                    } finally {
                        markOver(over);
                    }
                }

                public void connectionError(int errorCode, String message) {
                    markOver(over);
                }
            };
            Socket.connect("127.0.0.1", PORT, sc);
            synchronized (over) {
                while (!over[0] && !timedOut()) {
                    waitOn(over);
                }
            }
            if (timedOut()) {
                finish(false, "nobody answered the pairing prompt in time");
            }
        }
    }

    private static void markOver(boolean[] over) {
        synchronized (over) {
            over[0] = true;
            over.notifyAll();
        }
    }

    private static void waitOn(Object o) {
        try {
            o.wait(500);
        } catch (InterruptedException e) {
            // re-tested by the caller
        }
    }

    private void waitUntilDone() {
        synchronized (LOCK) {
            while (active == this && !timedOut()) {
                waitOn(LOCK);
            }
        }
        if (timedOut()) {
            finish(false, "nobody answered the pairing prompt in time");
        }
    }

    private boolean timedOut() {
        return System.currentTimeMillis() - startedAt > SESSION_TIMEOUT_MS;
    }

    private boolean isDone() {
        synchronized (this) {
            return state == STATE_DONE;
        }
    }

    /// One frame on one connection: the pairing first, then the push, as the
    /// desktop does for a computer the device does not know.
    synchronized void serve(InputStream is, OutputStream os) {
        DataInputStream in = new DataInputStream(is);
        DataOutputStream out = new DataOutputStream(os);
        try {
            if (state == STATE_PAIR) {
                pair(in, out);
            } else if (state == STATE_PUSH) {
                push(in, out);
            }
        } catch (IOException e) {
            finish(false, "the connection to the receiver broke: " + e.getMessage());
        } finally {
            Util.cleanup(is);
            Util.cleanup(os);
        }
    }

    private void pair(DataInputStream in, DataOutputStream out) throws IOException {
        out.writeInt(DeviceRuntimeService.MAGIC);
        out.writeInt(DeviceRuntimeService.PROTOCOL_V3);
        out.writeInt(DeviceRuntimeService.FRAME_PAIR);
        out.writeUTF(peerId);
        out.writeUTF(PEER_NAME);
        out.flush();
        if (in.readByte() != 1) {
            finish(false, in.readUTF());
            return;
        }
        deviceId = in.readUTF();
        String challenge = in.readUTF();
        secret = InterpPairingSecret.derive(code, peerId, deviceId);
        out.writeUTF(InterpPairingSecret.respond(secret, challenge));
        out.flush();
        boolean ok = in.readByte() == 1;
        String message = in.readUTF();
        if (!ok) {
            finish(false, message);
            return;
        }
        System.out.println("CN1SS:SAMPLE paired");
        state = STATE_PUSH;
    }

    private void push(DataInputStream in, DataOutputStream out) throws IOException {
        String desktopChallenge = InterpPairingSecret.challenge();
        out.writeInt(DeviceRuntimeService.MAGIC);
        out.writeInt(DeviceRuntimeService.PROTOCOL_V3);
        out.writeInt(DeviceRuntimeService.FRAME_PUSH);
        out.writeUTF(peerId);
        out.writeUTF(desktopChallenge);
        out.flush();
        if (in.readByte() != 1) {
            finish(false, in.readUTF());
            return;
        }
        String answeringDevice = in.readUTF();
        String challenge = in.readUTF();
        String proof = in.readUTF();
        // The same check the desktop makes: the bundle goes only to the device
        // that was paired, proven by the secret.
        if (!answeringDevice.equals(deviceId) || !InterpPairingSecret.matches(proof,
                InterpPairingSecret.respondAsDevice(secret, desktopChallenge))) {
            finish(false, "the receiver did not authenticate");
            return;
        }
        out.writeUTF(InterpPairingSecret.respond(secret, challenge, bundle));
        out.writeInt(bundle.length);
        out.write(bundle);
        out.flush();
        boolean ok = in.readByte() == 1;
        String message = in.readUTF();
        System.out.println("CN1SS:SAMPLE push " + (ok ? "ran: " : "failed: ") + message);
        finish(ok, message);
    }

    private void finish(boolean ok, final String message) {
        synchronized (this) {
            if (state == STATE_DONE) {
                return;
            }
            state = STATE_DONE;
        }
        if (listener != null) {
            listener.stop();
        }
        synchronized (LOCK) {
            if (active == this) {
                active = null;
            }
            LOCK.notifyAll();
        }
        if (!ok) {
            Display.getInstance().callSerially(new Runnable() {
                public void run() {
                    Dialog.show("Sample push", "The sample was not run: " + message, "OK", null);
                }
            });
        }
    }

    private static byte[] readBundle() {
        InputStream is = Display.getInstance().getResourceAsStream(SamplePush.class, BUNDLE);
        if (is == null) {
            return null;
        }
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) {
                bo.write(buf, 0, n);
            }
            return bo.toByteArray();
        } catch (IOException e) {
            return null;
        } finally {
            Util.cleanup(is);
        }
    }

    /// Six digits from the secure source, as the desktop's code is.
    private static String newCode() {
        byte[] r = com.codename1.security.SecureRandom.bytes(4);
        int v = ((r[0] & 0x7f) << 24) | ((r[1] & 0xff) << 16) | ((r[2] & 0xff) << 8) | (r[3] & 0xff);
        String s = "00000" + (v % 1000000);
        return s.substring(s.length() - 6);
    }

    /// Stable across taps, so the device keeps one pairing for the sample
    /// rather than one per try. Hex, as the receiver requires.
    private static String peerId() {
        String id = Preferences.get(PREF_PEER, null);
        if (id == null || !DeviceRuntimePairing.isWellFormedPeerId(id)) {
            id = InterpPairingSecret.challenge().substring(0, 32);
            Preferences.set(PREF_PEER, id);
        }
        return id;
    }
}
