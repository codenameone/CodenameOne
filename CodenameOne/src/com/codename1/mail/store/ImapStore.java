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
import java.util.Collections;
import java.util.List;

/// An IMAP4rev1 mailbox (RFC 3501), for a mail client on a device and for a
/// server reading an inbox.
///
/// A client lists mailboxes with [#listFolders()] (names in modified UTF-7
/// are decoded, and RFC 6154 special uses are reported), opens one with
/// [#openFolder(String)], pages its headers with [#listMessages(int, int)] or
/// catches up with [#listMessagesAfter(long)], reads a message with
/// [#fetchMessage(String)], and changes it with [#setFlags(String, boolean, String[])],
/// [#copy(String, String)], [#move(String, String)] and [#delete(String)].
/// [#append(String, String[], byte[])] files sent mail and drafts. [#idle()] waits
/// for new mail on a connection kept for it.
///
/// - Sign-in with `LOGIN`, `AUTHENTICATE PLAIN` or `AUTHENTICATE XOAUTH2`
///   (when [com.codename1.mail.MailServerSettings#setAccessToken(String, String)] was used), and only over TLS unless
///   `allowInsecureAuth` is set.
/// - `STARTTLS`, with injected cleartext refused as in SMTP.
/// - [#fetch] (the [MailReceiver] side) selects the folder, runs `UID SEARCH UNSEEN NOT DELETED` or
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
    /// Null until CAPABILITY is asked, and again after STARTTLS and sign-in,
    /// which change what a server offers (RFC 3501 6.2.1).
    private List<String> capabilities;
    /// The configured read timeout, restored after IDLE lifts it.
    private int readTimeout;
    /// The text after the tag of the last command's OK, with its response code.
    private String lastStatus;
    private MailboxStatus status;
    private final Object idleLock = new Object();
    /// The tag of the IDLE under way, or null.
    private String idleTag;
    private boolean idleContinued;
    private boolean idleDoneRequested;
    private boolean idleDoneSent;
    /// A message was flagged `\Deleted` without UIDPLUS, so [#close] sends CLOSE.
    private boolean pendingExpunge;

    /// One untagged response: the line with its literals cut out, and the
    /// literal that followed `BODY[]` in it, if any.
    private static final class Untagged {
        final String line;
        byte[] body;
        boolean bodyTooLarge;
        /// Every literal in the line, in order; null for one drained as too large.
        List<byte[]> literals = new ArrayList<byte[]>();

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
        s.readTimeout = settings.getReadTimeout();
        try {
            String greeting = s.readLine();
            boolean preauth = greeting.regionMatches(true, 0, "* PREAUTH", 0, 9);
            if (!preauth && !greeting.regionMatches(true, 0, "* OK", 0, 4)) {
                throw new MailException("The mail server refused the connection: "
                        + quote(greeting));
            }
            if (preauth && settings.getSecurity() == MailServerSettings.Security.STARTTLS) {
                // A PREAUTH greeting ends the chance to STARTTLS (RFC 9051 7.1.4),
                // and anyone on the wire can send one to keep the session in the
                // clear. A client that requires TLS must hang up (RFC 9051 6.2.1).
                throw new MailException("The mail server skipped STARTTLS with a PREAUTH "
                        + "greeting; the connection was dropped rather than used in the clear");
            }
            if (settings.getSecurity() == MailServerSettings.Security.STARTTLS) {
                s.run("STARTTLS", "STARTTLS", null, false);
                s.upgrade();
                s.capabilities = null;
            }
            String user = settings.getUsername();
            if (user != null && !preauth) {
                s.checkAuthAllowed();
                s.signIn(settings, user);
                s.capabilities = null;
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
        run(command, what, continuation, null, auth);
    }

    /// As above; `literal`, when not null, is written raw after the server's
    /// first `+`, followed by the CR LF that ends the command.
    private void run(String command, String what, String continuation, byte[] literal,
            boolean auth) throws IOException {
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
                if (literal != null && !answered) {
                    writeRaw(literal);
                    command("");
                    answered = true;
                } else if (continuation != null && !answered) {
                    command(continuation);
                    answered = true;
                } else {
                    // Deliberate: a failed XOAUTH2 or OAUTHBEARER login sends a
                    // challenge carrying the error, and RFC 7628 requires an
                    // empty response before the server's tagged NO.
                    command("");
                }
            } else if (l.startsWith(t + " ")) {
                String status = l.substring(t.length() + 1);
                if (status.regionMatches(true, 0, "OK", 0, 2)) {
                    lastStatus = status;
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
                done.literals = u.literals;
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
                into.literals.add(null);
                into.body = null;
                into.bodyTooLarge = true;
            } else {
                literalBytes += n;
                if (literalBytes > maxMessageSize) {
                    throw new MailException("The mail server sent more than "
                            + "the maximum message size in one reply");
                }
                byte[] data = wire.readFully((int) n);
                into.literals.add(data);
                if (body) {
                    into.body = data;
                }
            }
            if (whole == null) {
                whole = new StringBuilder(l);
            } else {
                whole.append(l);
            }
            // Empty literals cost nothing above, so the text and the count
            // need their own limit or {0} lines would grow this forever.
            if (whole.length() > maxMessageSize || into.literals.size() > 100000) {
                throw new MailException("The mail server sent more than "
                        + "the maximum message size in one reply");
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

    private MailboxStatus select(String folder) throws IOException {
        String name = folder == null ? "INBOX" : folder;
        if (pendingExpunge && selected != null && !selected.equals(name)) {
            // SELECT closes the current folder without expunging it (RFC 3501
            // 6.4.2), so a delete flagged there would be lost: CLOSE it first.
            run("CLOSE", "CLOSE", null, false);
            pendingExpunge = false;
        }
        run("SELECT " + quoted(ModifiedUtf7.encode(name)), "SELECT " + name, null, false);
        selected = name;
        int exists = 0;
        long validity = 0;
        long next = 0;
        for (Untagged u : untagged) {
            String l = u.line;
            if (l.length() > 9 && l.regionMatches(true, l.length() - 7, " EXISTS", 0, 7)) {
                exists = (int) longValue(l.substring(2, l.length() - 7));
            }
            validity = Math.max(validity, responseCode(l, "UIDVALIDITY"));
            next = Math.max(next, responseCode(l, "UIDNEXT"));
        }
        status = new MailboxStatus(name, exists, validity, next);
        return status;
    }

    /// The number in a `[CODE n]` response code of `l`, or 0.
    private static long responseCode(String l, String code) {
        int at = indexOfIgnoreCase(l, "[" + code + " ", 0);
        if (at < 0) {
            return 0;
        }
        int s = at + code.length() + 2;
        int e = s;
        while (e < l.length() && l.charAt(e) >= '0' && l.charAt(e) <= '9') {
            e++;
        }
        return e > s ? longValue(l.substring(s, e)) : 0;
    }

    private static long longValue(String s) {
        long v = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9' || v > Long.MAX_VALUE / 10 - 10) {
                return 0;
            }
            v = v * 10 + (c - '0');
        }
        return v;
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
            FetchedMail m = body(uid);
            if (m != null) {
                out.add(m);
            }
        }
        return out;
    }

    /// The whole message `uid`, or null when it is gone.
    private FetchedMail body(String uid) throws IOException {
        run("UID FETCH " + uid + " BODY.PEEK[]", "FETCH", null, false);
        // Only the FETCH response carrying BODY[] for this uid counts; a
        // server may send unsolicited FETCH responses (flag changes, other
        // messages) in the same reply. A message expunged by another
        // session since the search answers none, and is left out.
        for (Untagged u : untagged) {
            if ((u.body != null || u.bodyTooLarge) && isFetch(u.line)
                    && uid.equals(fetchUid(u.line))) {
                if (u.bodyTooLarge) {
                    return new FetchedMail(uid, null, Pop3Store.TOO_LARGE);
                }
                return new FetchedMail(uid, MimeParser.parse(u.body));
            }
        }
        return null;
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
        if (hasCapability("UIDPLUS")) {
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

    /// Whether the server offers `name`, such as `IDLE`, `MOVE` or `UIDPLUS`.
    ///
    /// #### Parameters
    ///
    /// - `name`: the capability, compared without case
    ///
    /// #### Returns
    ///
    /// true when offered
    ///
    /// #### Throws
    ///
    /// - `IOException`: if the server cannot be asked
    public boolean hasCapability(String name) throws IOException {
        if (capabilities == null) {
            run("CAPABILITY", "CAPABILITY", null, false);
            List<String> found = new ArrayList<String>();
            for (Untagged u : untagged) {
                String l = u.line;
                if (l.regionMatches(true, 0, "* CAPABILITY ", 0, 13)) {
                    List<Object> words = ImapTokens.parse(l, 13, u.literals);
                    for (Object w : words) {
                        if (w instanceof String) {
                            found.add((String) w);
                        }
                    }
                }
            }
            capabilities = found;
        }
        for (String c : capabilities) {
            if (c.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    /// Every mailbox on the server.
    ///
    /// #### Returns
    ///
    /// the mailboxes, in the order the server listed them
    ///
    /// #### Throws
    ///
    /// - `IOException`: if the server refuses or the connection fails
    public List<MailFolder> listFolders() throws IOException {
        run("LIST \"\" \"*\"", "LIST", null, false);
        List<MailFolder> out = new ArrayList<MailFolder>();
        for (Untagged u : untagged) {
            if (!u.line.regionMatches(true, 0, "* LIST ", 0, 7)) {
                continue;
            }
            List<Object> v = ImapTokens.parse(u.line, 7, u.literals);
            if (v.size() < 3 || !(v.get(0) instanceof List)) {
                throw new MailException("Malformed LIST reply: " + quote(u.line));
            }
            List<String> attributes = new ArrayList<String>();
            for (Object a : (List<?>) v.get(0)) {
                if (a instanceof String) {
                    attributes.add((String) a);
                }
            }
            String delimiter = v.get(1) instanceof String ? (String) v.get(1) : null;
            String raw = text(v.get(2));
            if (raw == null) {
                continue;
            }
            out.add(new MailFolder(ModifiedUtf7.decode(raw), delimiter,
                    Collections.unmodifiableList(attributes)));
        }
        return out;
    }

    /// A string value: an atom, a quoted string or a literal read as UTF-8.
    private static String text(Object value) {
        if (value instanceof String) {
            return (String) value;
        }
        if (value instanceof byte[]) {
            byte[] b = (byte[]) value;
            try {
                return new String(b, 0, b.length, "UTF-8");
            } catch (java.io.UnsupportedEncodingException err) {
                return null;
            }
        }
        return null;
    }

    /// Opens a mailbox; later calls that take a uid act on it.
    ///
    /// #### Parameters
    ///
    /// - `folder`: the name as [MailFolder#getName()] gives it; null for the inbox
    ///
    /// #### Returns
    ///
    /// the message count and the values a cache keys on
    ///
    /// #### Throws
    ///
    /// - `IOException`: if there is no such mailbox or the connection fails
    public MailboxStatus openFolder(String folder) throws IOException {
        return select(folder);
    }

    private static final String SUMMARY_ITEMS = "(UID FLAGS RFC822.SIZE INTERNALDATE "
            + "BODY.PEEK[HEADER.FIELDS (FROM TO CC REPLY-TO SUBJECT DATE MESSAGE-ID "
            + "IN-REPLY-TO REFERENCES CONTENT-TYPE)])";

    /// A page of the open mailbox, newest first, without bodies.
    ///
    /// #### Parameters
    ///
    /// - `offset`: how many of the newest messages to skip
    ///
    /// - `count`: the most to return
    ///
    /// #### Returns
    ///
    /// the summaries, newest first; empty past the oldest message
    ///
    /// #### Throws
    ///
    /// - `IOException`: if no mailbox is open or the connection fails
    public List<MessageSummary> listMessages(int offset, int count) throws IOException {
        if (status == null) {
            throw new MailException("No folder is open; call openFolder first");
        }
        int last = status.getExists() - offset;
        int first = Math.max(1, last - count + 1);
        if (last < 1 || count < 1) {
            return new ArrayList<MessageSummary>();
        }
        run("FETCH " + first + ":" + last + " " + SUMMARY_ITEMS, "FETCH", null, false);
        List<MessageSummary> out = summaries();
        Collections.reverse(out);
        return out;
    }

    /// The messages of the open mailbox with a uid above `uid`, oldest first:
    /// what arrived since a cache last looked.
    ///
    /// #### Parameters
    ///
    /// - `uid`: the highest uid already known, or 0 for all
    ///
    /// #### Returns
    ///
    /// the summaries, oldest first
    ///
    /// #### Throws
    ///
    /// - `IOException`: if no mailbox is open or the connection fails
    public List<MessageSummary> listMessagesAfter(long uid) throws IOException {
        if (status == null) {
            throw new MailException("No folder is open; call openFolder first");
        }
        run("UID FETCH " + (uid + 1) + ":* " + SUMMARY_ITEMS, "FETCH", null, false);
        List<MessageSummary> out = summaries();
        // "n:*" always matches the highest uid, even when it is below n.
        for (int i = out.size() - 1; i >= 0; i--) {
            if (longValue(out.get(i).getUid()) <= uid) {
                out.remove(i);
            }
        }
        return out;
    }

    private List<MessageSummary> summaries() throws IOException {
        List<MessageSummary> out = new ArrayList<MessageSummary>();
        for (Untagged u : untagged) {
            if (!isFetch(u.line)) {
                continue;
            }
            List<Object> v = ImapTokens.parse(u.line, 2, u.literals);
            if (v.size() < 3 || !(v.get(2) instanceof List)) {
                continue;
            }
            List<?> items = (List<?>) v.get(2);
            String uid = null;
            List<String> flags = new ArrayList<String>();
            long size = -1;
            String date = null;
            byte[] headers = null;
            for (int i = 0; i + 1 < items.size(); i += 2) {
                String key = items.get(i) instanceof String ? (String) items.get(i) : "";
                Object value = items.get(i + 1);
                if ("UID".equalsIgnoreCase(key)) {
                    uid = text(value);
                } else if ("FLAGS".equalsIgnoreCase(key) && value instanceof List) {
                    for (Object f : (List<?>) value) {
                        if (f instanceof String) {
                            flags.add((String) f);
                        }
                    }
                } else if ("RFC822.SIZE".equalsIgnoreCase(key)) {
                    String n = text(value);
                    size = n == null ? -1 : longValue(n);
                } else if ("INTERNALDATE".equalsIgnoreCase(key)) {
                    date = text(value);
                } else if (key.regionMatches(true, 0, "BODY[HEADER", 0, 11)
                        && value instanceof byte[]) {
                    headers = (byte[]) value;
                }
            }
            // An unsolicited FETCH (a flag change elsewhere) has no headers.
            if (uid == null || headers == null) {
                continue;
            }
            out.add(new MessageSummary(number(uid), Collections.unmodifiableList(flags), size,
                    date, MimeParser.parse(headers)));
        }
        return out;
    }

    /// The whole message `uid` from the open mailbox.
    ///
    /// #### Parameters
    ///
    /// - `uid`: from [MessageSummary#getUid()]
    ///
    /// #### Returns
    ///
    /// the message, a placeholder naming the limit when it is larger than the
    /// maximum message size, or null when it no longer exists
    ///
    /// #### Throws
    ///
    /// - `IOException`: if no mailbox is open or the connection fails
    public FetchedMail fetchMessage(String uid) throws IOException {
        return body(uid(uid));
    }

    /// Sets or clears flags on a message of the open mailbox.
    ///
    /// #### Parameters
    ///
    /// - `uid`: the message
    ///
    /// - `add`: true to set the flags, false to clear them
    ///
    /// - `flags`: such as `\Seen`, `\Flagged`, `\Answered` or a keyword
    ///
    /// #### Throws
    ///
    /// - `IOException`: if a flag is malformed or the server refuses
    public void setFlags(String uid, boolean add, String[] flags) throws IOException {
        run("UID STORE " + uid(uid) + (add ? " +FLAGS.SILENT " : " -FLAGS.SILENT ")
                + flagList(flags), "STORE", null, false);
    }

    /// `(\Seen $Label)`, each flag checked to be an IMAP flag.
    private static String flagList(String[] flags) throws MailException {
        StringBuilder sb = new StringBuilder("(");
        for (int i = 0; i < flags.length; i++) {
            String f = flags[i];
            int start = f.startsWith("\\") ? 1 : 0;
            if (f.length() <= start) {
                throw new MailException("Not an IMAP flag: " + quote(f));
            }
            for (int j = start; j < f.length(); j++) {
                char c = f.charAt(j);
                if (c <= ' ' || c > '~' || "(){%*\"\\]".indexOf(c) >= 0) {
                    throw new MailException("Not an IMAP flag: " + quote(f));
                }
            }
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(f);
        }
        return sb.append(')').toString();
    }

    /// Copies a message of the open mailbox into another.
    ///
    /// #### Parameters
    ///
    /// - `uid`: the message
    ///
    /// - `folder`: the destination
    ///
    /// #### Returns
    ///
    /// the copy's uid there, or null when the server does not report it
    ///
    /// #### Throws
    ///
    /// - `IOException`: if the server refuses or the connection fails
    public String copy(String uid, String folder) throws IOException {
        run("UID COPY " + uid(uid) + " " + quoted(ModifiedUtf7.encode(folder)), "COPY", null,
                false);
        return copiedUid();
    }

    /// Moves a message of the open mailbox into another: MOVE where the server
    /// has it (RFC 6851), otherwise a copy and a delete.
    ///
    /// #### Parameters
    ///
    /// - `uid`: the message
    ///
    /// - `folder`: the destination
    ///
    /// #### Returns
    ///
    /// the message's uid there, or null when the server does not report it
    ///
    /// #### Throws
    ///
    /// - `IOException`: if the server refuses or the connection fails
    public String move(String uid, String folder) throws IOException {
        if (hasCapability("MOVE")) {
            run("UID MOVE " + uid(uid) + " " + quoted(ModifiedUtf7.encode(folder)), "MOVE",
                    null, false);
            return copiedUid();
        }
        String copied = copy(uid, folder);
        delete(uid);
        return copied;
    }

    /// The new uid of a `[COPYUID validity from to]` code, tagged or untagged.
    private String copiedUid() {
        String code = codeValue(lastStatus, "COPYUID");
        for (int i = 0; code == null && i < untagged.size(); i++) {
            code = codeValue(untagged.get(i).line, "COPYUID");
        }
        if (code == null) {
            return null;
        }
        int sp = code.lastIndexOf(' ');
        return sp < 0 ? null : code.substring(sp + 1);
    }

    /// The text of a `[CODE ...]` response code in `l`, or null.
    private static String codeValue(String l, String code) {
        if (l == null) {
            return null;
        }
        int at = indexOfIgnoreCase(l, "[" + code + " ", 0);
        if (at < 0) {
            return null;
        }
        int end = l.indexOf(']', at);
        return end < 0 ? null : l.substring(at + code.length() + 2, end);
    }

    /// Stores a message in a mailbox, as a client keeps sent mail and drafts.
    ///
    /// #### Parameters
    ///
    /// - `folder`: the mailbox
    ///
    /// - `flags`: the flags to give it, such as `\Seen` or `\Draft`; may be empty
    ///
    /// - `message`: the RFC 5322 bytes, as [com.codename1.mail.MimeWriter] writes them
    ///
    /// #### Returns
    ///
    /// the stored message's uid, or null when the server does not report it
    ///
    /// #### Throws
    ///
    /// - `IOException`: if the server refuses or the connection fails
    public String append(String folder, String[] flags, byte[] message) throws IOException {
        String list = flags == null || flags.length == 0 ? "" : flagList(flags) + " ";
        run("APPEND " + quoted(ModifiedUtf7.encode(folder)) + " " + list + "{"
                + message.length + "}", "APPEND", null, message, false);
        String code = codeValue(lastStatus, "APPENDUID");
        if (code == null) {
            return null;
        }
        int sp = code.lastIndexOf(' ');
        return sp < 0 ? null : code.substring(sp + 1);
    }

    /// Asks the server for news of the open mailbox.
    ///
    /// #### Returns
    ///
    /// true when it reported new, removed or changed messages
    ///
    /// #### Throws
    ///
    /// - `IOException`: if the connection fails
    public boolean noop() throws IOException {
        run("NOOP", "NOOP", null, false);
        for (Untagged u : untagged) {
            if (isChange(u.line)) {
                return true;
            }
        }
        return false;
    }

    /// Whether `l` is `* n EXISTS`, `* n EXPUNGE` or `* n FETCH ...`.
    private static boolean isChange(String l) {
        return isFetch(l) || l.regionMatches(true, l.length() - 7, " EXISTS", 0, 7)
                || l.regionMatches(true, l.length() - 8, " EXPUNGE", 0, 8);
    }

    /// Waits for the open mailbox to change, with IDLE (RFC 2177). It blocks
    /// until the server reports new, removed or changed messages, or until
    /// another thread calls [#stopIdle()].
    ///
    /// Give the connection to IDLE alone: nothing else can be sent while it
    /// waits. Servers end an IDLE after 30 minutes, so stop and restart it
    /// sooner than that. A server without the capability is polled with
    /// [#noop()] instead.
    ///
    /// #### Returns
    ///
    /// true when the mailbox changed, false when stopped
    ///
    /// #### Throws
    ///
    /// - `IOException`: if the server has no IDLE, no mailbox is open or the
    ///   connection fails
    public boolean idle() throws IOException {
        if (selected == null) {
            throw new MailException("No folder is open; call openFolder first");
        }
        if (!hasCapability("IDLE")) {
            throw new MailException("The mail server does not offer IDLE; poll with noop()");
        }
        untagged.clear();
        literalBytes = 0;
        drained = false;
        tag++;
        String t = "A" + tag;
        synchronized (idleLock) {
            idleTag = t;
            idleDoneSent = false;
            idleContinued = false;
            idleDoneRequested = false;
            command(t + " IDLE");
        }
        boolean changed = false;
        boolean waiting = false;
        try {
            while (true) {
                Untagged u = new Untagged(null);
                String l = response(u);
                if (l.startsWith("+")) {
                    if (!waiting) {
                        waiting = true;
                        tcp.setReadTimeout(0);
                        synchronized (idleLock) {
                            idleContinued = true;
                            if (idleDoneRequested) {
                                sendDone();
                            }
                        }
                    }
                } else if (l.startsWith(t + " ")) {
                    String result = l.substring(t.length() + 1);
                    if (!result.regionMatches(true, 0, "OK", 0, 2)) {
                        throw new MailException("The mail server refused IDLE: "
                                + quote(result));
                    }
                    return changed;
                } else if (l.startsWith("*")) {
                    if (isChange(l)) {
                        changed = true;
                        sendDone();
                    }
                } else {
                    throw new MailException("Malformed reply from the mail server: "
                            + quote(l));
                }
            }
        } finally {
            synchronized (idleLock) {
                idleTag = null;
            }
            if (waiting && readTimeout > 0) {
                tcp.setReadTimeout(readTimeout);
            }
        }
    }

    /// Ends an [#idle()] under way on another thread, which then returns false
    /// unless the mailbox changed first. Does nothing when no IDLE is running.
    ///
    /// #### Throws
    ///
    /// - `IOException`: if the connection fails
    public void stopIdle() throws IOException {
        sendDone();
    }

    /// DONE may follow only the server's `+` (RFC 2177); asked for sooner, it
    /// is sent when that arrives.
    private void sendDone() throws IOException {
        synchronized (idleLock) {
            if (idleTag != null && !idleContinued) {
                idleDoneRequested = true;
            } else if (idleTag != null && !idleDoneSent) {
                idleDoneSent = true;
                command("DONE");
            }
        }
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
