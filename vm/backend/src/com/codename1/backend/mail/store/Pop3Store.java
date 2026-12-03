/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.backend.mail.store;

import com.codename1.backend.ByteSink;
import com.codename1.backend.Config;
import com.codename1.backend.Tcp;
import com.codename1.backend.mail.FetchedMail;
import com.codename1.backend.mail.MailAuthenticationException;
import com.codename1.backend.mail.MailException;
import com.codename1.backend.mail.MailReceiver;
import com.codename1.backend.mail.MimeParser;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// A POP3 mailbox (RFC 1939), with STLS (RFC 2595) and UIDL.
///
/// POP3 has one folder, `INBOX`, and no read mark: `unseenOnly` is ignored
/// and [#markSeen] does nothing, so a reader that must not see a message
/// twice deletes it or remembers its uid. A [#delete] takes effect when the
/// session ends with QUIT in [#close]; a dropped connection deletes nothing.
///
/// A message larger than `cn1.mail.store.maxMessageSize` is read through
/// without being kept and listed as skipped ([FetchedMail#getSkipped]).
public final class Pop3Store extends StoreConnection implements MailReceiver {
    private final Map<String, Integer> numbers = new HashMap<String, Integer>();
    private final ByteSink line = new ByteSink(256);
    static final String TOO_LARGE = "larger than cn1.mail.store.maxMessageSize";

    private Pop3Store(Tcp tcp, String host, String caFile, boolean allowInsecureAuth,
            int maxMessageSize) {
        super(tcp, host, caFile, allowInsecureAuth, maxMessageSize);
    }

    /// Connects and signs in with the `cn1.mail.store.*` settings
    /// [com.codename1.backend.mail.MailReceivers] documents.
    public static Pop3Store open(Config config) throws IOException {
        String host = host(config);
        String security = security(config);
        int port = config.getInt("cn1.mail.store.port",
                "tls".equalsIgnoreCase(security) ? 995 : 110);
        Tcp tcp = connect(config, host, port, security);
        Pop3Store s = new Pop3Store(tcp, host, config.get("cn1.mail.store.caFile"),
                config.getBoolean("cn1.mail.store.allowInsecureAuth", false),
                config.getInt("cn1.mail.store.maxMessageSize", 52428800));
        try {
            s.ok(s.readLine(), "the connection");
            if ("starttls".equalsIgnoreCase(security)) {
                s.ok(s.call("STLS"), "STLS");
                s.upgrade();
            }
            String user = config.get("cn1.mail.store.username");
            if (user != null) {
                s.checkAuthAllowed();
                String pass = config.get("cn1.mail.store.password", "");
                String r = s.call("USER " + user);
                if (isOk(r)) {
                    r = s.call("PASS " + pass);
                }
                if (!isOk(r)) {
                    throw new MailAuthenticationException("The mail server refused the "
                            + "sign-in: " + quote(r), 0);
                }
            }
            return s;
        } catch (IOException err) {
            s.closeSocket();
            throw err;
        }
    }

    private String call(String command) throws IOException {
        if (command.indexOf('\r') >= 0 || command.indexOf('\n') >= 0) {
            throw new MailException("A POP3 argument may not contain a line break");
        }
        command(command);
        return readLine();
    }

    private static boolean isOk(String reply) {
        return reply.startsWith("+OK");
    }

    private void ok(String reply, String what) throws IOException {
        if (!isOk(reply)) {
            throw new MailException("The mail server refused " + what + ": " + quote(reply));
        }
    }

    @Override
    public List<FetchedMail> fetch(String folder, boolean unseenOnly) throws IOException {
        if (folder != null && !"INBOX".equalsIgnoreCase(folder)) {
            throw new MailException("POP3 has only the folder INBOX, not " + folder);
        }
        ok(call("STAT"), "STAT");
        ok(call("UIDL"), "UIDL");
        numbers.clear();
        List<String> order = new ArrayList<String>();
        while (true) {
            String l = readLine();
            if (".".equals(l)) {
                break;
            }
            int sp = l.indexOf(' ');
            if (sp <= 0) {
                throw new MailException("Malformed UIDL line: " + quote(l));
            }
            String uid = l.substring(sp + 1).trim();
            numbers.put(uid, Integer.valueOf(parseNumber(l.substring(0, sp))));
            order.add(uid);
        }
        List<FetchedMail> out = new ArrayList<FetchedMail>(order.size());
        for (String uid : order) {
            ok(call("RETR " + numbers.get(uid)), "RETR");
            byte[] raw = readMultiline();
            if (raw == null) {
                out.add(new FetchedMail(uid, null, TOO_LARGE));
            } else {
                out.add(new FetchedMail(uid, MimeParser.parse(raw)));
            }
        }
        return out;
    }

    private static int parseNumber(String s) throws MailException {
        int n = 0;
        if (s.length() == 0 || s.length() > 9) {
            throw new MailException("Malformed message number: " + quote(s));
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                throw new MailException("Malformed message number: " + quote(s));
            }
            n = n * 10 + (c - '0');
        }
        return n;
    }

    /// The body of a multi-line reply, up to the lone dot, dot-unstuffed and
    /// with CR LF line ends; null when it is larger than `maxMessageSize`. An
    /// oversized body is still read through to its dot, without keeping it, so
    /// the session stays in step for the next command.
    private byte[] readMultiline() throws IOException {
        ByteSink msg = new ByteSink(4096);
        boolean tooLarge = false;
        while (true) {
            readRawLine(line);
            byte[] b = line.bytes();
            int n = line.length();
            if (n == 1 && b[0] == '.') {
                break;
            }
            int from = n > 0 && b[0] == '.' ? 1 : 0;
            if (tooLarge || msg.length() + n > maxMessageSize) {
                tooLarge = true;
                msg.reset();
                continue;
            }
            msg.put(b, from, n - from);
            msg.put('\r');
            msg.put('\n');
        }
        if (tooLarge) {
            return null;
        }
        byte[] result = new byte[msg.length()];
        System.arraycopy(msg.bytes(), 0, result, 0, result.length);
        return result;
    }

    /// Does nothing: POP3 keeps no read mark.
    @Override
    public void markSeen(String uid) {
        // POP3 has no seen flag; see the class documentation.
    }

    @Override
    public void delete(String uid) throws IOException {
        Integer n = numbers.get(uid);
        if (n == null) {
            throw new MailException("No message with uid " + uid + " was fetched in this "
                    + "session");
        }
        ok(call("DELE " + n), "DELE");
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        try {
            ok(call("QUIT"), "QUIT");
        } finally {
            closeSocket();
        }
    }
}
