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

import com.codename1.backend.Base64;
import com.codename1.backend.Config;
import com.codename1.backend.Tcp;
import com.codename1.backend.mail.FetchedMail;
import com.codename1.backend.mail.MailAuthenticationException;
import com.codename1.backend.mail.MailException;
import com.codename1.backend.mail.MailReceiver;
import com.codename1.backend.mail.MimeParser;
import com.codename1.impl.backend.WireBuffer;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// An IMAP4rev1 mailbox (RFC 3501): the small part of it a reader needs.
///
/// - Sign-in with `LOGIN`, `AUTHENTICATE PLAIN` or `AUTHENTICATE XOAUTH2`
///   (when `cn1.mail.store.accessToken` is set), and only over TLS unless
///   `allowInsecureAuth` is set.
/// - `STARTTLS`, with injected cleartext refused as in SMTP.
/// - [#fetch] selects the folder, runs `UID SEARCH UNSEEN` or `ALL` and then
///   `UID FETCH <uid> BODY.PEEK[]` per message, which leaves its read mark
///   alone; [#markSeen] sets it.
/// - [#markSeen] and [#delete] act on the folder of the last [#fetch].
///   [#delete] flags the message `\Deleted` and EXPUNGEs, which also removes
///   any other message already flagged so in that folder.
///
/// A `NO` or `BAD` reply is a [MailException] carrying the server's text.
public final class ImapStore extends StoreConnection implements MailReceiver {
    private int tag;
    private String selected;
    private final List<String> untagged = new ArrayList<String>();
    private final List<byte[]> literals = new ArrayList<byte[]>();
    /// The bytes held in [#literals] for the command under way. A server may send
    /// any number of untagged literals before its tagged reply, so the total is
    /// held to `maxMessageSize`, not only each one.
    private long literalBytes;

    private ImapStore(Tcp tcp, String host, String caFile, boolean allowInsecureAuth,
            int maxMessageSize) {
        super(tcp, host, caFile, allowInsecureAuth, maxMessageSize);
    }

    /// Connects and signs in with the `cn1.mail.store.*` settings
    /// [com.codename1.backend.mail.MailReceivers] documents.
    public static ImapStore open(Config config) throws IOException {
        String host = host(config);
        String security = security(config);
        int port = config.getInt("cn1.mail.store.port",
                "tls".equalsIgnoreCase(security) ? 993 : 143);
        Tcp tcp = connect(config, host, port, security);
        ImapStore s = new ImapStore(tcp, host, config.get("cn1.mail.store.caFile"),
                config.getBoolean("cn1.mail.store.allowInsecureAuth", false),
                config.getInt("cn1.mail.store.maxMessageSize", 52428800));
        try {
            String greeting = s.readLine();
            boolean preauth = greeting.regionMatches(true, 0, "* PREAUTH", 0, 9);
            if (!preauth && !greeting.regionMatches(true, 0, "* OK", 0, 4)) {
                throw new MailException("The mail server refused the connection: "
                        + quote(greeting));
            }
            if ("starttls".equalsIgnoreCase(security) && !preauth) {
                s.run("STARTTLS", "STARTTLS", null, false);
                s.upgrade();
            }
            String user = config.get("cn1.mail.store.username");
            if (user != null && !preauth) {
                s.checkAuthAllowed();
                s.signIn(config, user);
            }
            return s;
        } catch (IOException err) {
            s.closeSocket();
            throw err;
        }
    }

    private void signIn(Config config, String user) throws IOException {
        String token = config.get("cn1.mail.store.accessToken");
        String password = config.get("cn1.mail.store.password", "");
        if (token != null) {
            run("AUTHENTICATE XOAUTH2", "the sign-in", Base64.encode(WireBuffer.utf8("user="
                    + user + "\001auth=Bearer " + token + "\001\001")), true);
            return;
        }
        String mechanism = config.get("cn1.mail.store.auth", "login");
        if ("plain".equalsIgnoreCase(mechanism)) {
            run("AUTHENTICATE PLAIN", "the sign-in", Base64.encode(WireBuffer.utf8("\000"
                    + user + "\000" + password)), true);
        } else if ("login".equalsIgnoreCase(mechanism)) {
            run("LOGIN " + quoted(user) + " " + quoted(password), "the sign-in", null, true);
        } else {
            throw new MailAuthenticationException("cn1.mail.store.auth=" + mechanism
                    + " is not a mechanism this client has; it has login and plain", 0);
        }
    }

    /// An IMAP quoted string. A line break cannot be quoted, and is refused.
    static String quoted(String value) throws MailException {
        StringBuilder sb = new StringBuilder(value.length() + 2);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\r' || c == '\n' || c == 0) {
                throw new MailException("An IMAP argument may not contain a line break");
            }
            if (c == '"' || c == '\\') {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.append('"').toString();
    }

    /// Sends a tagged command and reads to its completion, collecting the
    /// untagged lines and literals. `continuation` answers the server's first
    /// `+`; later ones get an empty line, which is how XOAUTH2 asks for the
    /// verdict after reporting a failure.
    private void run(String command, String what, String continuation, boolean auth)
            throws IOException {
        untagged.clear();
        literals.clear();
        literalBytes = 0;
        tag++;
        String t = "A" + tag;
        command(t + " " + command);
        boolean answered = false;
        while (true) {
            String l = response();
            if (l.startsWith("+")) {
                if (continuation != null && !answered) {
                    command(continuation);
                    answered = true;
                } else {
                    command("");
                }
            } else if (l.startsWith(t + " ")) {
                String status = l.substring(t.length() + 1);
                if (status.regionMatches(true, 0, "OK", 0, 2)) {
                    return;
                }
                String msg = "The mail server refused " + what + ": " + quote(status);
                if (auth) {
                    throw new MailAuthenticationException(msg, 0);
                }
                throw new MailException(msg);
            } else if (l.startsWith("*")) {
                untagged.add(l);
            } else {
                throw new MailException("Malformed reply from the mail server: " + quote(l));
            }
        }
    }

    /// One response line; a `{n}` at its end is a literal of exactly n bytes,
    /// read into [#literals], after which the line continues.
    private String response() throws IOException {
        String l = readLine();
        StringBuilder whole = null;
        while (l.endsWith("}")) {
            int open = l.lastIndexOf('{');
            if (open < 0) {
                break;
            }
            long n = 0;
            for (int i = open + 1; i < l.length() - 1; i++) {
                char c = l.charAt(i);
                if (c < '0' || c > '9' || n > maxMessageSize) {
                    throw new MailException("Malformed literal from the mail server");
                }
                n = n * 10 + (c - '0');
            }
            literalBytes += n;
            if (n > maxMessageSize || literalBytes > maxMessageSize) {
                throw new MailException("A message is larger than "
                        + "cn1.mail.store.maxMessageSize");
            }
            literals.add(wire.readFully((int) n));
            if (whole == null) {
                whole = new StringBuilder(l);
            } else {
                whole.append(l);
            }
            l = readLine();
        }
        if (whole == null) {
            return l;
        }
        return whole.append(l).toString();
    }

    private void select(String folder) throws IOException {
        String name = folder == null ? "INBOX" : folder;
        for (int i = 0; i < name.length(); i++) {
            if (name.charAt(i) > 126) {
                throw new MailException("Folder names outside ASCII are not supported: "
                        + name);
            }
        }
        run("SELECT " + quoted(name), "SELECT " + name, null, false);
        selected = name;
    }

    @Override
    public List<FetchedMail> fetch(String folder, boolean unseenOnly) throws IOException {
        select(folder);
        run(unseenOnly ? "UID SEARCH UNSEEN" : "UID SEARCH ALL", "SEARCH", null, false);
        List<String> uids = new ArrayList<String>();
        for (String l : untagged) {
            if (l.regionMatches(true, 0, "* SEARCH", 0, 8)) {
                int i = 8;
                while (i < l.length()) {
                    int sp = l.indexOf(' ', i);
                    int end = sp < 0 ? l.length() : sp;
                    if (end > i) {
                        uids.add(number(l.substring(i, end)));
                    }
                    i = end + 1;
                }
            }
        }
        List<FetchedMail> out = new ArrayList<FetchedMail>(uids.size());
        for (String uid : uids) {
            run("UID FETCH " + uid + " BODY.PEEK[]", "FETCH", null, false);
            // A message expunged by another session since the search answers
            // no FETCH, and is skipped.
            if (!literals.isEmpty()) {
                out.add(new FetchedMail(uid, MimeParser.parse(literals.get(0))));
            }
        }
        return out;
    }

    private static String number(String s) throws MailException {
        if (s.length() > 10) {
            throw new MailException("Malformed uid from the mail server: " + quote(s));
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                throw new MailException("Malformed uid: " + quote(s));
            }
        }
        return s;
    }

    private String uid(String uid) throws MailException {
        if (selected == null) {
            throw new MailException("No folder is selected; fetch first");
        }
        return number(uid);
    }

    @Override
    public void markSeen(String uid) throws IOException {
        run("UID STORE " + uid(uid) + " +FLAGS (\\Seen)", "STORE", null, false);
    }

    @Override
    public void delete(String uid) throws IOException {
        run("UID STORE " + uid(uid) + " +FLAGS (\\Deleted)", "STORE", null, false);
        run("EXPUNGE", "EXPUNGE", null, false);
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        try {
            run("LOGOUT", "LOGOUT", null, false);
        } finally {
            closeSocket();
        }
    }
}
