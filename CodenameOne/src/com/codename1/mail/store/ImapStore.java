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
package com.codename1.mail.store;

import com.codename1.io.StreamConnection;
import com.codename1.mail.MailServerSettings;
import com.codename1.impl.backend.StrictBase64;
import com.codename1.mail.FetchedMail;
import com.codename1.mail.MailAuthenticationException;
import com.codename1.mail.MailException;
import com.codename1.mail.MailReceiver;
import com.codename1.mail.MimeParser;
import com.codename1.impl.backend.WireBuffer;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// An IMAP4rev1 mailbox (RFC 3501): the small part of it a reader needs.
///
/// - Sign-in with `LOGIN`, `AUTHENTICATE PLAIN` or `AUTHENTICATE XOAUTH2`
///   (when [com.codename1.mail.MailServerSettings#setAccessToken(String, String)] was used), and only over TLS unless
///   `allowInsecureAuth` is set.
/// - `STARTTLS`, with injected cleartext refused as in SMTP.
/// - [#fetch] selects the folder, runs `UID SEARCH UNSEEN NOT DELETED` or
///   `UID SEARCH NOT DELETED` and then
///   `UID FETCH <uid> BODY.PEEK[]` per message, which leaves its read mark
///   alone; [#markSeen] sets it.
/// - [#markSeen] and [#delete] act on the folder of the last [#fetch].
///   [#delete] flags the message `\Deleted`. When the server advertises
///   UIDPLUS (RFC 4315) it then removes that message alone with
///   `UID EXPUNGE <uid>`. Without UIDPLUS the message is only flagged: a bare
///   EXPUNGE would also remove every message another client flagged
///   `\Deleted` and has not yet expunged. It is removed when [#close] ends
///   the session (IMAP `CLOSE`), when a [#fetch] of another folder closes this
///   one, or when [#expunge] is called, and each removes every flagged message
///   in the folder. A flagged message is not fetched again meanwhile.
/// - A message larger than [com.codename1.mail.MailServerSettings#getMaxMessageSize()] is drained from
///   the connection without being kept and listed as skipped
///   ([FetchedMail#getSkipped]); the rest of the folder is still read.
///
/// A `NO` or `BAD` reply is a [MailException] carrying the server's text.
@com.codename1.impl.SharedWithBackend
public final class ImapStore extends StoreConnection implements MailReceiver {
    private int tag;
    private String selected;
    private final List<Untagged> untagged = new ArrayList<Untagged>();
    /// The literal bytes read for the command under way, kept or drained. A
    /// server may send any number of untagged literals before its tagged reply,
    /// so the total is held to `maxMessageSize` (plus one oversized literal,
    /// which is drained) and passing it ends the session.
    private long literalBytes;
    /// Whether an oversized literal was already drained for this command; a
    /// second one is a hostile server, not a large message.
    private boolean drained;
    /// Null until CAPABILITY is asked, then whether it lists UIDPLUS.
    private Boolean uidPlus;
    /// A message was flagged `\Deleted` without UIDPLUS, so [#close] sends CLOSE.
    private boolean pendingExpunge;

    /// One untagged response: the line with its literals cut out, and the
    /// literal that followed `BODY[]` in it, if any.
    private static final class Untagged {
        final String line;
        byte[] body;
        boolean bodyTooLarge;

        Untagged(String line) {
            this.line = line;
        }
    }

    private ImapStore(StreamConnection tcp, String host, boolean allowInsecureAuth,
            int maxMessageSize) {
        super(tcp, host, allowInsecureAuth, maxMessageSize);
    }

    /// Connects and signs in as the settings describe.
    ///
    /// #### Parameters
    ///
    /// - `settings`: the server and credentials
    ///
    /// #### Returns
    ///
    /// the signed-in store
    ///
    /// #### Throws
    ///
    /// - `IOException`: if it cannot connect or sign in
    ///
    /// On the server, `com.codename1.backend.mail.MailReceivers` builds the
    /// settings from the `cn1.mail.store.*` configuration.
    public static ImapStore open(MailServerSettings settings) throws IOException {
        StreamConnection tcp = connect(settings, settings.getPort(993, 143));
        ImapStore s = new ImapStore(tcp, settings.getHost(), settings.isAllowInsecureAuth(),
                settings.getMaxMessageSize());
        try {
            String greeting = s.readLine();
            boolean preauth = greeting.regionMatches(true, 0, "* PREAUTH", 0, 9);
            if (!preauth && !greeting.regionMatches(true, 0, "* OK", 0, 4)) {
                throw new MailException("The mail server refused the connection: "
                        + quote(greeting));
            }
            if (settings.getSecurity() == MailServerSettings.Security.STARTTLS && !preauth) {
                s.run("STARTTLS", "STARTTLS", null, false);
                s.upgrade();
            }
            String user = settings.getUsername();
            if (user != null && !preauth) {
                s.checkAuthAllowed();
                s.signIn(settings, user);
            }
            return s;
        } catch (IOException err) {
            s.closeSocket();
            throw err;
        }
    }

    private void signIn(MailServerSettings settings, String user) throws IOException {
        String token = settings.getAccessToken();
        String password = settings.getPassword() == null ? "" : settings.getPassword();
        if (token != null) {
            run("AUTHENTICATE XOAUTH2", "the sign-in", StrictBase64.encode(WireBuffer.utf8("user="
                    + user + "\001auth=Bearer " + token + "\001\001")), true);
            return;
        }
        String mechanism = settings.getAuthMechanism() == null ? "login" : settings.getAuthMechanism();
        if ("plain".equalsIgnoreCase(mechanism)) {
            run("AUTHENTICATE PLAIN", "the sign-in", StrictBase64.encode(WireBuffer.utf8("\000"
                    + user + "\000" + password)), true);
        } else if ("login".equalsIgnoreCase(mechanism)) {
            run("LOGIN " + quoted(user) + " " + quoted(password), "the sign-in", null, true);
        } else {
            throw new MailAuthenticationException("The sign-in mechanism " + mechanism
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
        literalBytes = 0;
        drained = false;
        tag++;
        String t = "A" + tag;
        command(t + " " + command);
        boolean answered = false;
        while (true) {
            Untagged u = new Untagged(null);
            String l = response(u);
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
                Untagged done = new Untagged(l);
                done.body = u.body;
                done.bodyTooLarge = u.bodyTooLarge;
                untagged.add(done);
            } else {
                throw new MailException("Malformed reply from the mail server: " + quote(l));
            }
        }
    }

    /// One response line; a `{n}` at its end is a literal of exactly n bytes,
    /// after which the line continues. A literal right after `BODY[]` is kept in
    /// `into`, or drained and marked too large; any other literal is drained.
    private String response(Untagged into) throws IOException {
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
                if (c < '0' || c > '9' || n > Integer.MAX_VALUE) {
                    throw new MailException("Malformed literal from the mail server");
                }
                n = n * 10 + (c - '0');
            }
            boolean body = endsWithBody(l, open);
            if (n > maxMessageSize) {
                if (drained || !body) {
                    throw new MailException("The mail server sent more than "
                            + "the maximum message size in one reply");
                }
                drained = true;
                drain(n);
                into.body = null;
                into.bodyTooLarge = true;
            } else {
                literalBytes += n;
                if (literalBytes > maxMessageSize) {
                    throw new MailException("The mail server sent more than "
                            + "the maximum message size in one reply");
                }
                byte[] data = wire.readFully((int) n);
                if (body) {
                    into.body = data;
                }
            }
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

    /// Reads and discards `n` literal bytes, a block at a time.
    private void drain(long n) throws IOException {
        long left = n;
        while (left > 0) {
            int chunk = (int) Math.min(left, 65536);
            wire.readFully(chunk);
            left -= chunk;
        }
    }

    /// Whether the text before the `{` at `open` ends with `BODY[]`.
    private static boolean endsWithBody(String l, int open) {
        int end = open;
        while (end > 0 && l.charAt(end - 1) == ' ') {
            end--;
        }
        return end >= 6 && l.regionMatches(true, end - 6, "BODY[]", 0, 6);
    }

    private void select(String folder) throws IOException {
        String name = folder == null ? "INBOX" : folder;
        for (int i = 0; i < name.length(); i++) {
            if (name.charAt(i) > 126) {
                throw new MailException("Folder names outside ASCII are not supported: "
                        + name);
            }
        }
        if (pendingExpunge && selected != null && !selected.equals(name)) {
            // SELECT closes the current folder without expunging it (RFC 3501
            // 6.4.2), so a delete flagged there would be lost: CLOSE it first.
            run("CLOSE", "CLOSE", null, false);
            pendingExpunge = false;
        }
        run("SELECT " + quoted(name), "SELECT " + name, null, false);
        selected = name;
    }

    @Override
    public List<FetchedMail> fetch(String folder, boolean unseenOnly) throws IOException {
        select(folder);
        // A message flagged for deletion but not yet expunged is not handed out again.
        run(unseenOnly ? "UID SEARCH UNSEEN NOT DELETED" : "UID SEARCH NOT DELETED", "SEARCH", null, false);
        List<String> uids = new ArrayList<String>();
        for (Untagged u : untagged) {
            String l = u.line;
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
            // Only the FETCH response carrying BODY[] for this uid counts; a
            // server may send unsolicited FETCH responses (flag changes, other
            // messages) in the same reply. A message expunged by another
            // session since the search answers none, and is left out.
            for (Untagged u : untagged) {
                if ((u.body != null || u.bodyTooLarge) && isFetch(u.line)
                        && uid.equals(fetchUid(u.line))) {
                    if (u.bodyTooLarge) {
                        out.add(new FetchedMail(uid, null, Pop3Store.TOO_LARGE));
                    } else {
                        out.add(new FetchedMail(uid, MimeParser.parse(u.body)));
                    }
                    break;
                }
            }
        }
        return out;
    }

    /// Whether `l` is `* <n> FETCH ...`.
    private static boolean isFetch(String l) {
        if (!l.startsWith("* ")) {
            return false;
        }
        int i = 2;
        while (i < l.length() && l.charAt(i) >= '0' && l.charAt(i) <= '9') {
            i++;
        }
        return i > 2 && l.regionMatches(true, i, " FETCH ", 0, 7);
    }

    /// The value of the `UID` item of a FETCH response, or null.
    private static String fetchUid(String l) {
        int i = 0;
        while (true) {
            int at = indexOfIgnoreCase(l, "UID ", i);
            if (at < 0) {
                return null;
            }
            char before = at == 0 ? ' ' : l.charAt(at - 1);
            if (before == '(' || before == ' ') {
                int s = at + 4;
                int e = s;
                while (e < l.length() && l.charAt(e) >= '0' && l.charAt(e) <= '9') {
                    e++;
                }
                if (e > s) {
                    return l.substring(s, e);
                }
            }
            i = at + 4;
        }
    }

    private static int indexOfIgnoreCase(String l, String what, int from) {
        for (int i = from; i + what.length() <= l.length(); i++) {
            if (l.regionMatches(true, i, what, 0, what.length())) {
                return i;
            }
        }
        return -1;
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
        String n = uid(uid);
        run("UID STORE " + n + " +FLAGS (\\Deleted)", "STORE", null, false);
        if (hasUidPlus()) {
            run("UID EXPUNGE " + n, "UID EXPUNGE", null, false);
        } else {
            pendingExpunge = true;
        }
    }

    /// Removes every message flagged `\Deleted` in the folder of the last
    /// [#fetch], including any another client flagged. Needed only when the
    /// server lacks UIDPLUS and the messages must go before [#close].
    public void expunge() throws IOException {
        if (selected == null) {
            throw new MailException("No folder is selected; fetch first");
        }
        run("EXPUNGE", "EXPUNGE", null, false);
        pendingExpunge = false;
    }

    private boolean hasUidPlus() throws IOException {
        if (uidPlus == null) {
            run("CAPABILITY", "CAPABILITY", null, false);
            boolean found = false;
            for (Untagged u : untagged) {
                String l = u.line;
                if (l.regionMatches(true, 0, "* CAPABILITY ", 0, 13)) {
                    int i = 13;
                    while (i < l.length()) {
                        int sp = l.indexOf(' ', i);
                        int end = sp < 0 ? l.length() : sp;
                        if (end - i == 7 && l.regionMatches(true, i, "UIDPLUS", 0, 7)) {
                            found = true;
                        }
                        i = end + 1;
                    }
                }
            }
            uidPlus = Boolean.valueOf(found);
        }
        return uidPlus.booleanValue();
    }

    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        try {
            if (pendingExpunge) {
                run("CLOSE", "CLOSE", null, false);
                pendingExpunge = false;
            }
            run("LOGOUT", "LOGOUT", null, false);
        } finally {
            closeSocket();
        }
    }
}
