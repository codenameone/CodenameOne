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
package java.io;

import java.util.ArrayList;
import java.util.List;

/// Reads what [ObjectOutputStream] writes, here or on a JVM: primitive data,
/// strings, null, and [Externalizable] objects of a class the application has,
/// with the same `serialVersionUID` and a public constructor without
/// parameters. Anything else in the stream is an exception that names it.
public class ObjectInputStream extends InputStream implements ObjectInput {
    private static final int MORE = -1;

    private final DataInputStream in;
    /// How much is left of the block being read.
    private int blockLeft;
    /// A type code read ahead, or [#MORE].
    private int code = MORE;
    private int depth;
    /// What a back reference may name: objects, strings and [Description]s.
    private final List<Object> handles = new ArrayList<Object>();

    public ObjectInputStream(InputStream in) throws IOException {
        this.in = new DataInputStream(in);
        int magic = this.in.readUnsignedShort();
        int version = this.in.readUnsignedShort();
        if (magic != 0xACED || version != 5) {
            throw new StreamCorruptedException("invalid stream header");
        }
    }

    /// For the private `readObject` a class may declare. Nothing calls that here,
    /// so neither is this ever in its place: it throws.
    public void defaultReadObject() throws IOException, ClassNotFoundException {
        throw new NotActiveException("not in call to readObject");
    }

    /// The next type code, not consumed; -1 at the end of the stream.
    private int peek() throws IOException {
        if (code == MORE) {
            code = in.read();
        }
        return code;
    }

    private int take() throws IOException {
        int c = peek();
        if (c < 0) {
            throw new EOFException();
        }
        code = MORE;
        return c;
    }

    /// Makes `blockLeft` positive, or answers false: what is next is an object,
    /// the end of the current one, or the end of the stream.
    private boolean block() throws IOException {
        while (blockLeft == 0) {
            int c = peek();
            if (c == ObjectOutputStream.TC_BLOCKDATA) {
                take();
                blockLeft = in.readUnsignedByte();
            } else if (c == ObjectOutputStream.TC_BLOCKDATALONG) {
                take();
                blockLeft = in.readInt();
                if (blockLeft < 0) {
                    throw new StreamCorruptedException("illegal block data header length: " + blockLeft);
                }
            } else if (c == ObjectOutputStream.TC_RESET && depth == 0) {
                take();
                handles.clear();
            } else {
                return false;
            }
        }
        return true;
    }

    public final Object readObject() throws IOException, ClassNotFoundException {
        if (block()) {
            throw new OptionalDataException(blockLeft, false);
        }
        if (peek() == ObjectOutputStream.TC_ENDBLOCKDATA) {
            throw new OptionalDataException(0, true);
        }
        int c = take();
        switch (c) {
            case ObjectOutputStream.TC_NULL:
                return null;
            case ObjectOutputStream.TC_REFERENCE: {
                Object known = reference();
                if (known instanceof Description) {
                    throw new StreamCorruptedException("a class descriptor where an object was expected");
                }
                return known;
            }
            case ObjectOutputStream.TC_STRING:
                return string(in.readUnsignedShort());
            case ObjectOutputStream.TC_LONGSTRING:
                return string(in.readLong());
            case ObjectOutputStream.TC_OBJECT:
                return object();
            default:
                throw new StreamCorruptedException("type code " + Integer.toHexString(c)
                        + " is not one this runtime reads");
        }
    }

    private Object reference() throws IOException {
        int at = in.readInt() - ObjectOutputStream.BASE_HANDLE;
        if (at < 0 || at >= handles.size()) {
            throw new StreamCorruptedException("invalid handle value");
        }
        return handles.get(at);
    }

    private String string(long length) throws IOException {
        if (length < 0 || length > Integer.MAX_VALUE) {
            throw new StreamCorruptedException("a string of " + length + " bytes");
        }
        // Read as it arrives, not allocated on the word of the stream.
        ByteArrayOutputStream bytes = new ByteArrayOutputStream((int) Math.min(length, 8192));
        byte[] buffer = new byte[(int) Math.min(length, 8192)];
        int left = (int) length;
        while (left > 0) {
            int n = Math.min(left, buffer.length);
            in.readFully(buffer, 0, n);
            bytes.write(buffer, 0, n);
            left -= n;
        }
        String text = decode(bytes.toByteArray());
        handles.add(text);
        return text;
    }

    /// A class as the stream describes it.
    private static final class Description {
        private Class type;
    }

    private Description description() throws IOException, ClassNotFoundException {
        int c = take();
        if (c == ObjectOutputStream.TC_NULL) {
            return null;
        }
        if (c == ObjectOutputStream.TC_REFERENCE) {
            Object known = reference();
            if (known instanceof Description) {
                return (Description) known;
            }
            throw new StreamCorruptedException("an object where a class descriptor was expected");
        }
        if (c != ObjectOutputStream.TC_CLASSDESC) {
            throw new StreamCorruptedException("type code " + Integer.toHexString(c)
                    + " where a class descriptor was expected");
        }
        String name = in.readUTF();
        long uid = in.readLong();
        Description out = new Description();
        handles.add(out);
        int flags = in.readUnsignedByte();
        int fields = in.readUnsignedShort();
        if (flags != ObjectOutputStream.EXTERNALIZABLE_FLAGS || fields != 0) {
            throw new InvalidClassException(name, "is not Externalizable in the stream");
        }
        out.type = ObjectStreamRegistry.find(name);
        if (out.type == null) {
            throw new ClassNotFoundException(name);
        }
        long[] own = ObjectStreamRegistry.uid(out.type);
        if (own == null || own[0] != uid) {
            throw new InvalidClassException(name, "local class incompatible: stream classdesc serialVersionUID = "
                    + uid + ", local class serialVersionUID = " + (own == null ? "none" : String.valueOf(own[0])));
        }
        if (take() != ObjectOutputStream.TC_ENDBLOCKDATA) {
            throw new StreamCorruptedException("unexpected data in the descriptor of " + name);
        }
        description();
        return out;
    }

    private Object object() throws IOException, ClassNotFoundException {
        Description description = description();
        if (description == null) {
            throw new StreamCorruptedException("an object without a class");
        }
        Object made = ObjectStreamRegistry.create(description.type);
        if (!(made instanceof Externalizable)) {
            throw new InvalidClassException(description.type.getName(), "no valid constructor");
        }
        handles.add(made);
        depth++;
        try {
            ((Externalizable) made).readExternal(this);
            skipRest();
        } finally {
            depth--;
        }
        return made;
    }

    /// Passes over what the object wrote and did not read.
    private void skipRest() throws IOException, ClassNotFoundException {
        while (true) {
            while (block()) {
                in.readFully(new byte[Math.min(blockLeft, 8192)], 0, Math.min(blockLeft, 8192));
                blockLeft -= Math.min(blockLeft, 8192);
            }
            if (peek() == ObjectOutputStream.TC_ENDBLOCKDATA) {
                take();
                return;
            }
            readObject();
        }
    }

    @Override
    public int read() throws IOException {
        if (!block()) {
            return -1;
        }
        int b = in.readUnsignedByte();
        blockLeft--;
        return b;
    }

    @Override
    public int read(byte[] b) throws IOException {
        return read(b, 0, b.length);
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        if (off < 0 || len < 0 || len > b.length - off) {
            throw new IndexOutOfBoundsException();
        }
        if (len == 0) {
            return 0;
        }
        if (!block()) {
            return -1;
        }
        int n = in.read(b, off, Math.min(len, blockLeft));
        if (n < 0) {
            throw new EOFException();
        }
        blockLeft -= n;
        return n;
    }

    @Override
    public long skip(long n) throws IOException {
        long done = 0;
        byte[] buffer = new byte[(int) Math.max(0, Math.min(n, 8192))];
        while (done < n) {
            int read = read(buffer, 0, (int) Math.min(buffer.length, n - done));
            if (read < 0) {
                break;
            }
            done += read;
        }
        return done;
    }

    @Override
    public int available() throws IOException {
        return Math.min(blockLeft, in.available());
    }

    @Override
    public void close() throws IOException {
        in.close();
    }

    public void readFully(byte[] b) throws IOException {
        readFully(b, 0, b.length);
    }

    public void readFully(byte[] b, int off, int len) throws IOException {
        int done = 0;
        while (done < len) {
            int n = read(b, off + done, len - done);
            if (n < 0) {
                throw new EOFException();
            }
            done += n;
        }
    }

    public int skipBytes(int n) throws IOException {
        return (int) skip(n);
    }

    public boolean readBoolean() throws IOException {
        return readUnsignedByte() != 0;
    }

    public byte readByte() throws IOException {
        return (byte) readUnsignedByte();
    }

    public int readUnsignedByte() throws IOException {
        int b = read();
        if (b < 0) {
            throw new EOFException();
        }
        return b;
    }

    public short readShort() throws IOException {
        return (short) readUnsignedShort();
    }

    public int readUnsignedShort() throws IOException {
        int high = readUnsignedByte();
        return high << 8 | readUnsignedByte();
    }

    public char readChar() throws IOException {
        return (char) readUnsignedShort();
    }

    public int readInt() throws IOException {
        int high = readUnsignedShort();
        return high << 16 | readUnsignedShort();
    }

    public long readLong() throws IOException {
        long high = readInt();
        return high << 32 | readInt() & 0xFFFFFFFFL;
    }

    public float readFloat() throws IOException {
        return Float.intBitsToFloat(readInt());
    }

    public double readDouble() throws IOException {
        return Double.longBitsToDouble(readLong());
    }

    public String readUTF() throws IOException {
        byte[] bytes = new byte[readUnsignedShort()];
        readFully(bytes, 0, bytes.length);
        return decode(bytes);
    }

    private static String decode(byte[] bytes) throws IOException {
        StringBuilder out = new StringBuilder(bytes.length);
        int i = 0;
        while (i < bytes.length) {
            int a = bytes[i] & 0xFF;
            int extra = a < 0x80 ? 0 : a >> 5 == 6 ? 1 : a >> 4 == 14 ? 2 : -1;
            if (extra < 0 || i + extra >= bytes.length) {
                throw new UTFDataFormatException();
            }
            int c = extra == 0 ? a : extra == 1 ? a & 0x1F : a & 0x0F;
            for (int k = 1; k <= extra; k++) {
                int b = bytes[i + k];
                if ((b & 0xC0) != 0x80) {
                    throw new UTFDataFormatException();
                }
                c = c << 6 | b & 0x3F;
            }
            out.append((char) c);
            i += extra + 1;
        }
        return out.toString();
    }
}
