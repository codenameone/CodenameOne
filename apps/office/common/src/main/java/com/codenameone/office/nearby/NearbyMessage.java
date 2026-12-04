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
package com.codenameone.office.nearby;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/// One frame of the nearby protocol. Every frame has the same layout, so a reader never
/// guesses: the magic `C1NB`, a version byte, a type byte, then the sender's name, a
/// title and a classroom code (each a length-prefixed UTF-8 string), a time in
/// milliseconds and a length-prefixed body.
///
/// Decoding is defensive. A frame that is truncated or padded, has the wrong magic or
/// version, an unknown type, or a body past `MAX_BODY` decodes to `null`. Names are cut
/// to `MAX_NAME` characters with control characters removed, since they are shown to
/// the person as the sender.
public final class NearbyMessage {
    /// An unsolicited document offer: body is the file.
    public static final int OFFER = 1;
    /// A student asking to join a classroom: code is the classroom's.
    public static final int JOIN = 2;
    /// The teacher's answer to a join: title is the classroom's name.
    public static final int WELCOME = 3;
    /// An assignment the teacher hands out: body is the file.
    public static final int ASSIGNMENT = 4;
    /// A student's work handed in: body is the file.
    public static final int HANDIN = 5;
    /// CRDT operations: body is `OpCodec.encodeAll` text in UTF-8.
    public static final int OPS = 6;
    /// A replica's version vector: body is `OpCodec.encodeVersion` text in UTF-8.
    public static final int VERSION = 7;

    /// The largest body accepted, in bytes.
    public static final int MAX_BODY = 16 * 1024 * 1024;
    /// The longest sender name, title or code kept, in characters.
    public static final int MAX_NAME = 80;

    private static final byte[] MAGIC = {'C', '1', 'N', 'B'};
    private static final int FORMAT = 1;

    private final int type;
    private final String sender;
    private final String title;
    private final String code;
    private final long time;
    private final byte[] body;

    /// A frame.
    ///
    /// #### Parameters
    ///
    /// - `type`: one of the type constants
    /// - `sender`: the sender's display name
    /// - `title`: a document or classroom title, or `null`
    /// - `code`: a classroom code, or `null`
    /// - `time`: a time in milliseconds, or 0
    /// - `body`: the payload, or `null`
    public NearbyMessage(int type, String sender, String title, String code, long time, byte[] body) {
        this.type = type;
        this.sender = clean(sender);
        this.title = clean(title);
        this.code = clean(code);
        this.time = time;
        this.body = body == null ? new byte[0] : body;
    }

    /// The frame's type.
    ///
    /// #### Returns
    ///
    /// a type constant
    public int getType() {
        return type;
    }

    /// The sender's name, cleaned.
    ///
    /// #### Returns
    ///
    /// the name, never `null`
    public String getSender() {
        return sender;
    }

    /// The title.
    ///
    /// #### Returns
    ///
    /// the title, never `null`
    public String getTitle() {
        return title;
    }

    /// The classroom code.
    ///
    /// #### Returns
    ///
    /// the code, never `null`
    public String getCode() {
        return code;
    }

    /// The time.
    ///
    /// #### Returns
    ///
    /// milliseconds since the epoch, or 0
    public long getTime() {
        return time;
    }

    /// The body. The array is the frame's own; callers must not change it.
    ///
    /// #### Returns
    ///
    /// the payload, never `null`
    public byte[] getBody() {
        return body; // NOPMD MethodReturnsInternalArray - a document's bytes, too large to copy per read
    }

    /// The body read as UTF-8 text.
    ///
    /// #### Returns
    ///
    /// the text
    public String getText() {
        return utf8(body);
    }

    /// Writes the frame.
    ///
    /// #### Returns
    ///
    /// the bytes to send
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: when the body is past `MAX_BODY`
    public byte[] encode() {
        if (body.length > MAX_BODY) {
            throw new IllegalArgumentException("Too large to send nearby: " + body.length + " bytes");
        }
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream(body.length + 64);
            DataOutputStream out = new DataOutputStream(bo);
            out.write(MAGIC);
            out.writeByte(FORMAT);
            out.writeByte(type);
            string(out, sender);
            string(out, title);
            string(out, code);
            out.writeLong(time);
            out.writeInt(body.length);
            out.write(body);
            out.flush();
            return bo.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    /// Reads a frame.
    ///
    /// #### Parameters
    ///
    /// - `data`: the bytes received
    ///
    /// #### Returns
    ///
    /// the frame, or `null` when the bytes are not a valid frame
    public static NearbyMessage decode(byte[] data) {
        if (data == null || data.length < MAGIC.length + 2) {
            return null;
        }
        for (int i = 0; i < MAGIC.length; i++) {
            if (data[i] != MAGIC[i]) {
                return null;
            }
        }
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(data, MAGIC.length,
                    data.length - MAGIC.length));
            if (in.readUnsignedByte() != FORMAT) {
                return null;
            }
            int type = in.readUnsignedByte();
            if (type < OFFER || type > VERSION) {
                return null;
            }
            String sender = readString(in);
            String title = readString(in);
            String code = readString(in);
            long time = in.readLong();
            int n = in.readInt();
            if (sender == null || title == null || code == null || n < 0 || n > MAX_BODY
                    || n != in.available()) {
                return null;
            }
            byte[] body = new byte[n];
            in.readFully(body);
            return new NearbyMessage(type, sender, title, code, time, body);
        } catch (IOException e) {
            return null;
        }
    }

    static byte[] utf8(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (IOException e) {
            return new byte[0];
        }
    }

    static String utf8(byte[] b) {
        try {
            return new String(b, "UTF-8");
        } catch (IOException e) {
            return "";
        }
    }

    private static void string(DataOutputStream out, String s) throws IOException {
        byte[] b = utf8(s);
        out.writeShort(b.length);
        out.write(b);
    }

    private static String readString(DataInputStream in) throws IOException {
        int n = in.readUnsignedShort();
        if (n > MAX_NAME * 4 || n > in.available()) {
            return null;
        }
        byte[] b = new byte[n];
        in.readFully(b);
        return utf8(b);
    }

    // drops control characters and cuts to MAX_NAME, so a name shown as the sender cannot
    // carry line breaks or escapes and cannot flood a dialog
    static String clean(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder b = new StringBuilder(Math.min(s.length(), MAX_NAME));
        for (int i = 0; i < s.length() && b.length() < MAX_NAME; i++) {
            char c = s.charAt(i);
            if (c >= ' ' && c != 127) {
                b.append(c);
            }
        }
        return b.toString().trim();
    }
}
