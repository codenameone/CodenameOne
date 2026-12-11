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
package com.codename1.mail.store;

import com.codename1.io.StreamConnection;
import com.codename1.mail.MailServerSettings;
import com.codename1.mail.StreamConnector;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// A mail server in memory that really accepts and serves mail: SMTP
/// delivers into per-user mailboxes, IMAP reads them. A host name starting
/// with `smtp` gets an SMTP session, anything else IMAP. Enough of both
/// protocols for the shared clients ([com.codename1.mail.smtp.SmtpConnection],
/// [ImapStore]) to round-trip messages between accounts in a test.
///
/// In memory it is a [StreamConnector]; [#listen(boolean)] also serves it on
/// a loopback port, for code that opens its own sockets (the backend's SMTP
/// transport and mail receivers). It lives outside any module's test tree so
/// the core and backend tests compile this one copy.
public final class InMemoryMailServer implements StreamConnector, AutoCloseable {
    private final List<ServerSocket> listeners = new ArrayList<ServerSocket>();
    /// One stored message.
    static final class Stored {
        final long uid;
        final Set<String> flags = new LinkedHashSet<String>();
        final byte[] data;

        Stored(long uid, byte[] data) {
            this.uid = uid;
            this.data = data;
        }
    }

    private final Map<String, Map<String, List<Stored>>> boxes =
            new LinkedHashMap<String, Map<String, List<Stored>>>();
    private long nextUid = 1;

    /// The uid the next stored message gets; uids are unique server-wide, so
    /// this is a valid UIDNEXT for every mailbox.
    synchronized long uidNext() {
        return nextUid;
    }
    private final List<String> errors = new ArrayList<String>();

    /// Settings for `user`'s IMAP access to this server.
    public MailServerSettings imap(String user) {
        return settings("imap.mem", user);
    }

    /// Settings for `user`'s SMTP access to this server.
    public MailServerSettings smtp(String user) {
        return settings("smtp.mem", user);
    }

    private MailServerSettings settings(String host, String user) {
        return new MailServerSettings(host, this).setSecurity(MailServerSettings.Security.NONE)
                .setAllowInsecureAuth(true).setCredentials(user, "secret");
    }

    /// Commands the server did not understand, for the test to assert empty.
    public synchronized List<String> errors() {
        return new ArrayList<String>(errors);
    }

    /// The messages in a user's folder, oldest first.
    public synchronized List<byte[]> messages(String user, String folder) {
        List<byte[]> out = new ArrayList<byte[]>();
        for (Stored s : folder(user, folder)) {
            out.add(s.data);
        }
        return out;
    }

    synchronized List<Stored> folder(String user, String name) {
        Map<String, List<Stored>> m = boxes.get(user);
        if (m == null) {
            m = new LinkedHashMap<String, List<Stored>>();
            m.put("INBOX", new ArrayList<Stored>());
            m.put("Sent", new ArrayList<Stored>());
            m.put("Trash", new ArrayList<Stored>());
            boxes.put(user, m);
        }
        List<Stored> f = m.get(name);
        if (f == null) {
            f = new ArrayList<Stored>();
            m.put(name, f);
        }
        return f;
    }

    synchronized Stored store(String user, String folder, byte[] data, String... flags) {
        Stored s = new Stored(nextUid++, data);
        for (String f : flags) {
            s.flags.add(f);
        }
        folder(user, folder).add(s);
        return s;
    }

    synchronized void error(String e) {
        errors.add(e);
    }

    /// Serves SMTP (or IMAP) on a loopback port until [#close()].
    ///
    /// - `smtp`: true for SMTP, false for IMAP
    ///
    /// Returns the port.
    public int listen(final boolean smtp) throws IOException {
        final ServerSocket ss = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
        synchronized (this) {
            listeners.add(ss);
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!ss.isClosed()) {
                    try {
                        final Socket s = ss.accept();
                        Thread c = new Thread(new Runnable() {
                            @Override
                            public void run() {
                                serve(s, smtp ? new SmtpSession(InMemoryMailServer.this)
                                        : new ImapSession(InMemoryMailServer.this));
                            }
                        });
                        c.setDaemon(true);
                        c.start();
                    } catch (IOException err) {
                        return;
                    }
                }
            }
        });
        t.setDaemon(true);
        t.start();
        return ss.getLocalPort();
    }

    /// Pumps one socket through a session: what the client sends is handled
    /// line by line, and whatever the session replies is written back.
    private void serve(Socket socket, Session session) {
        try {
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();
            byte[] buf = new byte[8192];
            out.write(session.drain());
            out.flush();
            int n;
            while (!session.isClosed() && (n = in.read(buf)) > 0) {
                session.write(buf, 0, n);
                out.write(session.drain());
                out.flush();
            }
        } catch (IOException err) {
            // The client went away.
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
                // closing anyway
            }
        }
    }

    @Override
    public synchronized void close() {
        for (ServerSocket ss : listeners) {
            try {
                ss.close();
            } catch (IOException ignored) {
                // closing anyway
            }
        }
        listeners.clear();
    }

    @Override
    public StreamConnection connect(String host, int port, int connectTimeoutMillis) {
        return host.startsWith("smtp") ? new SmtpSession(this) : new ImapSession(this);
    }

    /// A connection whose server side handles each line the client writes.
    abstract static class Session implements StreamConnection {
        final InMemoryMailServer server;
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private int outPos;
        private final ByteArrayOutputStream line = new ByteArrayOutputStream();
        private int rawLeft = -1;
        private ByteArrayOutputStream raw;
        private boolean closed;

        Session(InMemoryMailServer server, String greeting) {
            this.server = server;
            reply(greeting);
        }

        final void reply(String text) {
            byte[] b = (text + "\r\n").getBytes(StandardCharsets.UTF_8);
            out.write(b, 0, b.length);
        }

        final void replyBytes(byte[] b) {
            out.write(b, 0, b.length);
        }

        /// After this, the next `n` bytes go to [#literal(byte[])].
        final void expectLiteral(int n) {
            rawLeft = n;
            raw = new ByteArrayOutputStream();
        }

        final void close(boolean c) {
            closed = c;
        }

        abstract void line(String l) throws IOException;

        /// Everything replied since the last call, for a socket to send.
        synchronized byte[] drain() {
            byte[] all = out.toByteArray();
            byte[] rest = new byte[all.length - outPos];
            System.arraycopy(all, outPos, rest, 0, rest.length);
            outPos = all.length;
            return rest;
        }

        synchronized boolean isClosed() {
            return closed;
        }

        void literal(byte[] data) throws IOException {
        }

        @Override
        public synchronized int read(byte[] b, int off, int len) throws IOException {
            byte[] all = out.toByteArray();
            if (outPos >= all.length) {
                if (closed) {
                    return -1;
                }
                throw new IOException("the in-memory server has nothing to say");
            }
            int n = Math.min(len, all.length - outPos);
            System.arraycopy(all, outPos, b, off, n);
            outPos += n;
            return n;
        }

        @Override
        public synchronized void write(byte[] b, int off, int len) throws IOException {
            for (int i = off; i < off + len; i++) {
                if (rawLeft > 0) {
                    raw.write(b[i]);
                    if (--rawLeft == 0) {
                        rawLeft = -1;
                        literal(raw.toByteArray());
                    }
                    continue;
                }
                line.write(b[i]);
                byte[] l = line.toByteArray();
                int n = l.length;
                if (n >= 2 && l[n - 2] == '\r' && l[n - 1] == '\n') {
                    line.reset();
                    line(new String(l, 0, n - 2, StandardCharsets.UTF_8));
                }
            }
        }

        @Override
        public void startTls(String host) {
        }

        @Override
        public boolean isSecure() {
            return false;
        }

        @Override
        public void setReadTimeout(int millis) {
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    static final class SmtpSession extends Session {
        private String from;
        private final List<String> rcpt = new ArrayList<String>();
        private ByteArrayOutputStream data;

        SmtpSession(InMemoryMailServer server) {
            super(server, "220 smtp.mem ESMTP");
        }

        @Override
        void line(String l) {
            if (data != null) {
                if (".".equals(l)) {
                    for (String r : rcpt) {
                        server.store(r, "INBOX", data.toByteArray());
                    }
                    data = null;
                    rcpt.clear();
                    reply("250 queued");
                    return;
                }
                byte[] b = ((l.startsWith(".") ? l.substring(1) : l) + "\r\n")
                        .getBytes(StandardCharsets.UTF_8);
                data.write(b, 0, b.length);
                return;
            }
            String u = l.length() >= 4 ? l.substring(0, 4) : l;
            if ("EHLO".equalsIgnoreCase(u)) {
                reply("250-smtp.mem\r\n250-8BITMIME\r\n250 AUTH PLAIN");
            } else if (l.regionMatches(true, 0, "AUTH PLAIN", 0, 10)) {
                reply("235 ok");
            } else if (l.regionMatches(true, 0, "MAIL FROM:<", 0, 11)) {
                from = l.substring(11, l.indexOf('>'));
                reply("250 ok");
            } else if (l.regionMatches(true, 0, "RCPT TO:<", 0, 9)) {
                rcpt.add(l.substring(9, l.indexOf('>')));
                reply("250 ok");
            } else if ("DATA".equalsIgnoreCase(l)) {
                if (from == null || rcpt.isEmpty()) {
                    reply("503 no sender or recipients");
                    return;
                }
                data = new ByteArrayOutputStream();
                reply("354 go ahead");
            } else if ("RSET".equalsIgnoreCase(l) || "NOOP".equalsIgnoreCase(l)) {
                rcpt.clear();
                reply("250 ok");
            } else if ("QUIT".equalsIgnoreCase(l)) {
                reply("221 bye");
                close(true);
            } else {
                server.error("smtp: " + l);
                reply("500 unknown");
            }
        }
    }

    static final class ImapSession extends Session {
        private String user;
        private String selected;
        private String pendingTag;
        private String pendingCommand;
        private boolean authenticating;

        ImapSession(InMemoryMailServer server) {
            super(server, "* OK imap.mem ready");
        }

        @Override
        void line(String l) throws IOException {
            if (authenticating) {
                authenticating = false;
                String plain = new String(Base64.getDecoder().decode(l.trim()),
                        StandardCharsets.UTF_8);
                user = plain.split("\u0000")[1];
                reply(pendingTag + " OK signed in");
                return;
            }
            if (l.length() == 0) {
                // The CR LF that ends a command after its literal.
                return;
            }
            int sp = l.indexOf(' ');
            String tag = l.substring(0, sp);
            String cmd = l.substring(sp + 1);
            if (cmd.endsWith("}")) {
                int open = cmd.lastIndexOf('{');
                pendingTag = tag;
                pendingCommand = cmd.substring(0, open).trim();
                expectLiteral(Integer.parseInt(cmd.substring(open + 1, cmd.length() - 1)));
                reply("+ ready");
                return;
            }
            synchronized (server) {
                command(tag, cmd);
            }
        }

        @Override
        void literal(byte[] data) throws IOException {
            String cmd = pendingCommand;
            String tag = pendingTag;
            pendingCommand = null;
            // APPEND "folder" [(flags)]
            List<Object> args = ImapTokens.parse(cmd, 7, new ArrayList<byte[]>());
            String folder = ModifiedUtf7.decode((String) args.get(0));
            List<String> flags = new ArrayList<String>();
            if (args.size() > 1 && args.get(1) instanceof List) {
                for (Object f : (List<?>) args.get(1)) {
                    flags.add(String.valueOf(f));
                }
            }
            Stored s = server.store(user, folder, data, flags.toArray(new String[0]));
            reply(tag + " OK [APPENDUID 1 " + s.uid + "] appended");
        }

        private List<Stored> box() {
            return server.folder(user, selected);
        }

        private void command(String tag, String cmd) throws IOException {
            String verb = cmd.indexOf(' ') < 0 ? cmd : cmd.substring(0, cmd.indexOf(' '));
            String rest = cmd.substring(verb.length()).trim();
            if ("CAPABILITY".equalsIgnoreCase(verb)) {
                reply("* CAPABILITY IMAP4rev1 MOVE UIDPLUS SPECIAL-USE");
            } else if ("LOGIN".equalsIgnoreCase(verb)) {
                user = (String) ImapTokens.parse(rest, 0, new ArrayList<byte[]>()).get(0);
            } else if ("AUTHENTICATE".equalsIgnoreCase(verb)) {
                authenticating = true;
                pendingTag = tag;
                reply("+ ");
                return;
            } else if ("LIST".equalsIgnoreCase(verb)) {
                server.folder(user, "INBOX");
                reply("* LIST () \"/\" \"INBOX\"");
                reply("* LIST (\\Sent) \"/\" \"Sent\"");
                reply("* LIST (\\Trash) \"/\" \"Trash\"");
            } else if ("SELECT".equalsIgnoreCase(verb) || "EXAMINE".equalsIgnoreCase(verb)) {
                selected = ModifiedUtf7.decode((String) ImapTokens.parse(rest, 0,
                        new ArrayList<byte[]>()).get(0));
                reply("* " + box().size() + " EXISTS");
                reply("* OK [UIDVALIDITY 1] ok");
                reply("* OK [UIDNEXT " + server.uidNext() + "] ok");
            } else if ("FETCH".equalsIgnoreCase(verb)) {
                fetch(rest, false);
            } else if ("UID".equalsIgnoreCase(verb)) {
                uid(rest);
            } else if ("CLOSE".equalsIgnoreCase(verb) || "EXPUNGE".equalsIgnoreCase(verb)) {
                expunge(null);
            } else if ("NOOP".equalsIgnoreCase(verb)) {
                // nothing
            } else if ("LOGOUT".equalsIgnoreCase(verb)) {
                reply("* BYE");
                reply(tag + " OK bye");
                close(true);
                return;
            } else {
                server.error("imap: " + cmd);
                reply(tag + " BAD unknown");
                return;
            }
            reply(tag + " OK done");
        }

        private void uid(String rest) throws IOException {
            String verb = rest.substring(0, rest.indexOf(' '));
            String args = rest.substring(verb.length() + 1);
            if ("FETCH".equalsIgnoreCase(verb)) {
                fetch(args, true);
            } else if ("STORE".equalsIgnoreCase(verb)) {
                String[] p = args.split(" ", 3);
                boolean add = p[1].startsWith("+");
                String list = p[2].substring(1, p[2].length() - 1);
                for (Stored s : select(p[0], true)) {
                    for (String f : list.split(" ")) {
                        if (add) {
                            s.flags.add(f);
                        } else {
                            s.flags.remove(f);
                        }
                    }
                }
            } else if ("MOVE".equalsIgnoreCase(verb) || "COPY".equalsIgnoreCase(verb)) {
                int sp = args.indexOf(' ');
                String to = ModifiedUtf7.decode((String) ImapTokens.parse(args, sp + 1,
                        new ArrayList<byte[]>()).get(0));
                for (Stored s : select(args.substring(0, sp), true)) {
                    Stored copy = server.store(user, to, s.data);
                    copy.flags.addAll(s.flags);
                    if ("MOVE".equalsIgnoreCase(verb)) {
                        s.flags.add("\\Deleted");
                    }
                }
                if ("MOVE".equalsIgnoreCase(verb)) {
                    expunge(null);
                }
            } else if ("EXPUNGE".equalsIgnoreCase(verb)) {
                expunge(select(args, true));
            } else if ("SEARCH".equalsIgnoreCase(verb)) {
                StringBuilder sb = new StringBuilder("* SEARCH");
                for (Stored s : box()) {
                    if (!s.flags.contains("\\Deleted")
                            && (args.indexOf("UNSEEN") < 0 || !s.flags.contains("\\Seen"))) {
                        sb.append(' ').append(s.uid);
                    }
                }
                reply(sb.toString());
            } else {
                server.error("imap: UID " + rest);
            }
        }

        private void expunge(List<Stored> only) {
            List<Stored> box = box();
            for (int i = box.size() - 1; i >= 0; i--) {
                Stored s = box.get(i);
                if (s.flags.contains("\\Deleted") && (only == null || only.contains(s))) {
                    box.remove(i);
                    reply("* " + (i + 1) + " EXPUNGE");
                }
            }
        }

        /// The messages a sequence set (or uid set) names.
        private List<Stored> select(String set, boolean byUid) {
            List<Stored> box = box();
            List<Stored> out = new ArrayList<Stored>();
            for (String part : set.split(",")) {
                int colon = part.indexOf(':');
                String a = colon < 0 ? part : part.substring(0, colon);
                String b = colon < 0 ? part : part.substring(colon + 1);
                for (int i = 0; i < box.size(); i++) {
                    long key = byUid ? box.get(i).uid : i + 1;
                    long lo = Long.parseLong(a);
                    long hi = "*".equals(b) ? Long.MAX_VALUE : Long.parseLong(b);
                    if (key >= lo && key <= hi) {
                        out.add(box.get(i));
                    }
                }
            }
            return out;
        }

        private void fetch(String args, boolean byUid) {
            int sp = args.indexOf(' ');
            String items = args.substring(sp + 1);
            boolean whole = items.indexOf("BODY.PEEK[]") >= 0 || items.indexOf("BODY[]") >= 0;
            List<Stored> box = box();
            for (Stored s : select(args.substring(0, sp), byUid)) {
                StringBuilder flags = new StringBuilder();
                for (String f : s.flags) {
                    flags.append(flags.length() == 0 ? "" : " ").append(f);
                }
                byte[] body = whole ? s.data : header(s.data);
                reply("* " + (box.indexOf(s) + 1) + " FETCH (UID " + s.uid + " FLAGS (" + flags
                        + ") RFC822.SIZE " + s.data.length + " " + (whole ? "BODY[]" : "BODY[HEADER]")
                        + " {" + body.length + "}");
                replyBytes(body);
                reply(")");
                if (whole && items.indexOf("PEEK") < 0) {
                    s.flags.add("\\Seen");
                }
            }
        }

        private static byte[] header(byte[] data) {
            for (int i = 0; i + 3 < data.length; i++) {
                if (data[i] == '\r' && data[i + 1] == '\n' && data[i + 2] == '\r'
                        && data[i + 3] == '\n') {
                    byte[] out = new byte[i + 4];
                    System.arraycopy(data, 0, out, 0, out.length);
                    return out;
                }
            }
            return data;
        }
    }
}
