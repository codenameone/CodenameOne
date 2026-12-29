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

package java.io;
/**
 * An InputStreamReader is a bridge from byte streams to character streams: It reads bytes and translates them into characters. The encoding that it uses may be specified by name, or the platform's default encoding may be accepted.
 * Each invocation of one of an InputStreamReader's read() methods may cause one or more bytes to be read from the underlying byte input stream. To enable the efficient conversion of bytes to characters, more bytes may be read ahead from the underlying stream than are necessary to satisfy the current read operation.
 * Since: CLDC 1.0 See Also:Reader, UnsupportedEncodingException
 */
public class InputStreamReader extends java.io.Reader{
    private InputStream internal; 
    private java.lang.String enc;
    private char[] cbuffer;
    private int cbufferOff;
    
    /**
     * Create an InputStreamReader that uses the default character encoding.
     * is - An InputStream
     */
    public InputStreamReader(java.io.InputStream is) {
         internal = is;
         this.enc = "UTF-8";
    }

    private void complete() throws IOException{
        byte[] b = readInputStream(internal);
        cbuffer = com.codename1.impl.JavaCharsets.handles(enc)
                ? com.codename1.impl.JavaCharsets.decode(b, 0, b.length, enc)
                : bytesToChars(b, 0, b.length, enc);
    }

    private static byte[] readInputStream(InputStream i) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        copy(i, b, 8192);
        return b.toByteArray();
    }
    
    
    private static void copy(InputStream i, OutputStream o, int bufferSize) throws IOException {
        byte[] buffer = new byte[bufferSize];
        int size = i.read(buffer);
        while(size > -1) {
            o.write(buffer, 0, size);
            size = i.read(buffer);
        }
        o.close();
    }
    
    /**
     * Create an InputStreamReader that uses the named character encoding.
     * is - An InputStreamenc - The name of a supported character encoding
     * - If the named encoding is not supported
     */
    public InputStreamReader(java.io.InputStream is, java.lang.String enc) throws java.io.UnsupportedEncodingException{
         if (enc == null) {
             throw new NullPointerException("charsetName");
         }
         internal = is;
         this.enc = OutputStreamWriter.knownEncoding(enc);
    }

    /// An InputStreamReader that decodes with `cs`.
    public InputStreamReader(java.io.InputStream is, java.nio.charset.Charset cs) {
        if (cs == null) {
            throw new NullPointerException("charset");
        }
        if (is == null) {
            throw new NullPointerException();
        }
        internal = is;
        this.enc = cs.name();
    }

    /// Set by close: a closed reader has no encoding to report.
    private boolean closed;

    /// The historical name of the encoding: `UTF8`, `ASCII`, `ISO8859_1`,
    /// or null once the reader is closed.
    public String getEncoding() {
        return closed ? null : historicalName(enc);
    }

    /// The historical name the JDK's `getEncoding` answers for the standard
    /// charsets: `UTF8`, `ASCII`, `ISO8859_1`. Any other name is answered
    /// as it was given.
    private static String historicalName(String name) {
        StringBuilder folded = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '-' || c == '_') {
                continue;
            }
            folded.append(c >= 'a' && c <= 'z' ? (char) (c - ('a' - 'A')) : c);
        }
        String key = folded.toString();
        if ("UTF8".equals(key)) {
            return "UTF8";
        }
        if ("USASCII".equals(key) || "ASCII".equals(key)) {
            return "ASCII";
        }
        if ("ISO88591".equals(key) || "LATIN1".equals(key)) {
            return "ISO8859_1";
        }
        if ("UTF16BE".equals(key)) {
            return "UnicodeBigUnmarked";
        }
        if ("WINDOWS1252".equals(key)) {
            return "Cp1252";
        }
        return name;
    }

    private static native char[] bytesToChars(byte[] b, int off, int len, String encoding); 

    /**
     * Close the stream. Closing a previously closed stream has no effect.
     */
    public void close() throws java.io.IOException{
        internal.close();
        cbufferOff = -1;
        closed = true;
    }

    /**
     * Mark the present position in the stream.
     */
    public void mark(int readAheadLimit) throws java.io.IOException{
    }

    /**
     * Tell whether this stream supports the mark() operation.
     */
    public boolean markSupported(){
        return false; 
    }

    /**
     * Read a single character.
     */
    char[] c;
    public int read() throws java.io.IOException{
        if(c == null) {
            c = new char[1];
        }
        int count = read(c, 0, 1);
        if(count < 0) {
            return -1;
        }
        return c[0]; 
    }

    /**
     * Read characters into a portion of an array.
     */
    public int read(char[] cbuf, int off, int len) throws java.io.IOException{
        if(cbuffer == null) {
            complete();
            cbufferOff = 0;
        }
        if(cbufferOff == cbuffer.length) {
            return -1;
        }
        int count = 0;
        while(cbufferOff < cbuffer.length && len > count) {
            cbuf[off] = cbuffer[cbufferOff];
            count++;
            off++;
            cbufferOff++;
        }
        if(count == len) {
            return count;
        }
        return count; 
    }

    /**
     * Tell whether this stream is ready to be read.
     */
    public boolean ready() throws java.io.IOException{
        return true;
    }

    /**
     * Reset the stream.
     */
    public void reset() throws java.io.IOException{
    }

    /**
     * Skip characters.
     */
    public long skip(long n) throws java.io.IOException{
        return internal.skip(n);
    }

}
