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
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/// Writes the JDK's serialization format, for what needs no reflection:
/// primitive data, strings, null, and [Externalizable] objects whose class
/// declares a `serialVersionUID`. A JVM reads the result with its own
/// `ObjectInputStream`.
///
/// Any other object is a [NotSerializableException]: this runtime has no
/// reflection to read its fields with. A class without a `serialVersionUID` is
/// refused too, because the number the JDK computes for it is a hash of members
/// that are not known here, and so are an enum and a class with a
/// `writeReplace` or `readResolve` method, which nothing here would call.
public class ObjectOutputStream extends OutputStream implements ObjectOutput {
    static final int TC_NULL = 0x70;
    static final int TC_REFERENCE = 0x71;
    static final int TC_CLASSDESC = 0x72;
    static final int TC_OBJECT = 0x73;
    static final int TC_STRING = 0x74;
    static final int TC_BLOCKDATA = 0x77;
    static final int TC_ENDBLOCKDATA = 0x78;
    static final int TC_RESET = 0x79;
    static final int TC_BLOCKDATALONG = 0x7A;
    static final int TC_LONGSTRING = 0x7C;
    static final int BASE_HANDLE = 0x7E0000;
    /// SC_EXTERNALIZABLE | SC_BLOCK_DATA
    static final int EXTERNALIZABLE_FLAGS = 0x0C;
    private static final int BLOCK = 1024;

    private final DataOutputStream out;
    /// Primitive data not written yet. Its block boundaries are the JDK's.
    private final byte[] block = new byte[BLOCK];
    private int blockLength;
    private final Map<Object, Integer> handles = new IdentityHashMap<Object, Integer>();
    private int nextHandle;
    private int depth;

    public ObjectOutputStream(OutputStream out) throws IOException {
        this.out = new DataOutputStream(out);
        this.out.writeShort(0xACED);
        this.out.writeShort(5);
    }

    private void handle(Object o) {
        handles.put(o, Integer.valueOf(BASE_HANDLE + nextHandle++));
    }

    private void drain() throws IOException {
        if (blockLength == 0) {
            return;
        }
        if (blockLength <= 0xFF) {
            out.write(TC_BLOCKDATA);
            out.write(blockLength);
        } else {
            out.write(TC_BLOCKDATALONG);
            out.writeInt(blockLength);
        }
        out.write(block, 0, blockLength);
        blockLength = 0;
    }

    public final void writeObject(Object obj) throws IOException {
        drain();
        if (obj == null) {
            out.write(TC_NULL);
            return;
        }
        if (reference(obj)) {
            return;
        }
        if (obj instanceof String) {
            String text = (String) obj;
            handle(text);
            long length = utfLength(text);
            if (length <= 0xFFFF) {
                out.write(TC_STRING);
                out.writeShort((int) length);
            } else {
                out.write(TC_LONGSTRING);
                out.writeLong(length);
            }
            byte[] bytes = new byte[(int) length];
            encode(text, bytes);
            out.write(bytes, 0, bytes.length);
            return;
        }
        if (!(obj instanceof Externalizable)) {
            throw new NotSerializableException(obj.getClass().getName());
        }
        // Looked at first: nothing is written of an object that is refused.
        List<Class> chain = descriptors(obj.getClass());
        out.write(TC_OBJECT);
        describe(chain);
        handle(obj);
        depth++;
        try {
            ((Externalizable) obj).writeExternal(this);
        } finally {
            depth--;
        }
        drain();
        out.write(TC_ENDBLOCKDATA);
    }

    private boolean reference(Object obj) throws IOException {
        Integer known = handles.get(obj);
        if (known == null) {
            return false;
        }
        out.write(TC_REFERENCE);
        out.writeInt(known.intValue());
        return true;
    }

    /// The class and its serializable superclasses, each of which the format
    /// describes as well.
    private static List<Class> descriptors(Class type) throws IOException {
        List<Class> chain = new ArrayList<Class>();
        for (Class c = type; c != null && Serializable.class.isAssignableFrom(c);
                c = c.getSuperclass()) {
            if (!Externalizable.class.isAssignableFrom(c)) {
                throw new NotSerializableException(type.getName() + " extends the serializable "
                        + c.getName() + ", whose fields cannot be described here");
            }
            if (ObjectStreamRegistry.uid(c) == null) {
                throw new InvalidClassException(c.getName(), "declares no serialVersionUID, or is"
                        + " an enum or has a writeReplace or readResolve, which are not called here");
            }
            chain.add(c);
        }
        return chain;
    }

    private void describe(List<Class> chain) throws IOException {
        for (int i = 0; i < chain.size(); i++) {
            Class c = chain.get(i);
            if (reference(c)) {
                // It was written with all of its superclasses.
                return;
            }
            out.write(TC_CLASSDESC);
            out.writeUTF(ObjectStreamRegistry.name(c));
            out.writeLong(ObjectStreamRegistry.uid(c)[0]);
            handle(c);
            out.write(EXTERNALIZABLE_FLAGS);
            out.writeShort(0);
            out.write(TC_ENDBLOCKDATA);
        }
        out.write(TC_NULL);
    }

    /// For the private `writeObject` a class may declare. Nothing calls that
    /// here, so neither is this ever in its place: it throws.
    public void defaultWriteObject() throws IOException {
        throw new NotActiveException("not in call to writeObject");
    }

    /// Forgets what was written, so that an object written again is written
    /// whole.
    public void reset() throws IOException {
        if (depth != 0) {
            throw new IOException("stream active");
        }
        drain();
        out.write(TC_RESET);
        handles.clear();
        nextHandle = 0;
    }

    @Override
    public void write(int b) throws IOException {
        if (blockLength == BLOCK) {
            drain();
        }
        block[blockLength++] = (byte) b;
    }

    @Override
    public void write(byte[] b) throws IOException {
        write(b, 0, b.length);
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
        if (off < 0 || len < 0 || len > b.length - off) {
            throw new IndexOutOfBoundsException();
        }
        int from = off;
        int left = len;
        while (left > 0) {
            if (blockLength == BLOCK) {
                drain();
            }
            int n = Math.min(left, BLOCK - blockLength);
            System.arraycopy(b, from, block, blockLength, n);
            blockLength += n;
            from += n;
            left -= n;
        }
    }

    @Override
    public void flush() throws IOException {
        drain();
        out.flush();
    }

    @Override
    public void close() throws IOException {
        flush();
        out.close();
    }

    public void writeBoolean(boolean v) throws IOException {
        write(v ? 1 : 0);
    }

    public void writeByte(int v) throws IOException {
        write(v);
    }

    public void writeShort(int v) throws IOException {
        write(v >> 8);
        write(v);
    }

    public void writeChar(int v) throws IOException {
        writeShort(v);
    }

    public void writeInt(int v) throws IOException {
        writeShort(v >> 16);
        writeShort(v);
    }

    public void writeLong(long v) throws IOException {
        writeInt((int) (v >> 32));
        writeInt((int) v);
    }

    public void writeFloat(float v) throws IOException {
        writeInt(Float.floatToIntBits(v));
    }

    public void writeDouble(double v) throws IOException {
        writeLong(Double.doubleToLongBits(v));
    }

    public void writeBytes(String s) throws IOException {
        for (int i = 0; i < s.length(); i++) {
            write(s.charAt(i));
        }
    }

    public void writeChars(String s) throws IOException {
        for (int i = 0; i < s.length(); i++) {
            writeShort(s.charAt(i));
        }
    }

    public void writeUTF(String s) throws IOException {
        long length = utfLength(s);
        if (length > 0xFFFF) {
            throw new UTFDataFormatException();
        }
        byte[] bytes = new byte[(int) length];
        encode(s, bytes);
        writeShort(bytes.length);
        write(bytes, 0, bytes.length);
    }

    private static long utfLength(String s) {
        long n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            n += c != 0 && c < 0x80 ? 1 : c < 0x800 ? 2 : 3;
        }
        return n;
    }

    /// Modified UTF-8, as `DataOutput.writeUTF` defines it.
    private static void encode(String s, byte[] to) {
        int at = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != 0 && c < 0x80) {
                to[at++] = (byte) c;
            } else if (c < 0x800) {
                to[at++] = (byte) (0xC0 | c >> 6);
                to[at++] = (byte) (0x80 | c & 0x3F);
            } else {
                to[at++] = (byte) (0xE0 | c >> 12);
                to[at++] = (byte) (0x80 | c >> 6 & 0x3F);
                to[at++] = (byte) (0x80 | c & 0x3F);
            }
        }
    }
}
