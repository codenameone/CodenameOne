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
package com.codename1.util;

import com.codename1.impl.CodenameOneImplementation;

import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.List;
import java.util.Vector;

/// Various utility methods for manipulating strings
public abstract class StringUtil {


    private static CodenameOneImplementation impl;

    /// #### Deprecated
    ///
    /// exposed as part of an internal optimization, this method isn't meant for general access
    public static void setImplementation(CodenameOneImplementation i) {
        impl = i;
    }

    /// This method replaces all occurrences of the pattern with the
    /// replacement String
    ///
    /// #### Parameters
    ///
    /// - `source`: the String source
    ///
    /// - `pattern`: String to replace in the source
    ///
    /// - `replace`: replacement String
    ///
    /// #### Returns
    ///
    /// string with replaced elements
    public static String replaceAll(String source, String pattern, String replace) {
        StringBuilder sb = new StringBuilder();
        int idx = 0;
        String workingSource = source;
        idx = workingSource.indexOf(pattern);
        if (idx == -1) {
            return source;
        }

        while (idx != -1) {
            sb.append(workingSource.substring(0, idx));
            sb.append(replace);
            workingSource = workingSource.substring(idx + pattern.length());
            idx = workingSource.indexOf(pattern);
        }
        sb.append(workingSource);

        return sb.toString();
    }

    /// This method replaces the first occurrence of the pattern with the
    /// replacement String
    ///
    /// #### Parameters
    ///
    /// - `source`: the String source
    ///
    /// - `pattern`: String to replace in the source
    ///
    /// - `replace`: replacement String
    ///
    /// #### Returns
    ///
    /// string with replaced elements
    public static String replaceFirst(String source, String pattern, String replace) {
        StringBuilder sb = new StringBuilder();
        int idx = 0;
        String workingSource = source;
        idx = workingSource.indexOf(pattern);
        if (idx == -1) {
            return source;
        }

        sb.append(workingSource.substring(0, idx));
        sb.append(replace);
        workingSource = workingSource.substring(idx + pattern.length());
        sb.append(workingSource);

        return sb.toString();
    }

    /// Breaks a String to multiple strings.
    ///
    /// #### Parameters
    ///
    /// - `source`: the String to break
    ///
    /// - `separator`: the pattern to search and break.
    ///
    /// #### Returns
    ///
    /// a Vector of Strings
    ///
    /// #### Deprecated
    ///
    /// use the tokenize() method instead
    public static Vector tokenizeString(String source, char separator) {
        Vector tokenized = new Vector();
        int len = source.length();
        boolean lastSeparator = false;
        StringBuilder buf = new StringBuilder();
        for (int iter = 0; iter < len; iter++) {
            char current = source.charAt(iter);
            if (current == separator) {
                if (lastSeparator) {
                    buf.append(separator);
                    lastSeparator = false;
                    continue;
                }
                lastSeparator = true;
                if (buf.length() > 0) {
                    tokenized.addElement(buf.toString());
                    buf = new StringBuilder();
                }
            } else {
                lastSeparator = false;
                buf.append(current);
            }
        }
        if (buf.length() > 0) {
            tokenized.addElement(buf.toString());
        }
        return tokenized;
    }


    /// Breaks a String to multiple strings (similar to string tokenizer)
    ///
    /// #### Parameters
    ///
    /// - `source`: the String to break
    ///
    /// - `separator`: the characters that can be used to search and break.
    ///
    /// #### Returns
    ///
    /// a Vector of Strings
    ///
    /// #### Deprecated
    ///
    /// use the `java.lang.String)` method instead
    public static Vector tokenizeString(String source, String separator) {
        if (separator.length() == 1) {
            // slightly faster
            return tokenizeString(source, separator.charAt(0));
        }
        Vector tokenized = new Vector();
        int len = source.length();
        StringBuilder buf = new StringBuilder();
        for (int iter = 0; iter < len; iter++) {
            char current = source.charAt(iter);
            if (separator.indexOf(current) > -1) {
                if (buf.length() > 0) {
                    tokenized.addElement(buf.toString());
                    buf = new StringBuilder();
                }
            } else {
                buf.append(current);
            }
        }
        if (buf.length() > 0) {
            tokenized.addElement(buf.toString());
        }
        return tokenized;
    }


    /// Breaks a String to multiple strings.
    ///
    /// #### Parameters
    ///
    /// - `source`: the String to break
    ///
    /// - `separator`: the pattern to search and break.
    ///
    /// #### Returns
    ///
    /// a Vector of Strings
    public static List<String> tokenize(String source, char separator) {
        ArrayList<String> tokenized = new ArrayList<String>();
        if (impl == null) {
            int len = source.length();
            boolean lastSeparator = false;
            StringBuilder buf = new StringBuilder();
            for (int iter = 0; iter < len; iter++) {
                char current = source.charAt(iter);
                if (current == separator) {
                    if (lastSeparator) {
                        //buf.append(separator);
                        lastSeparator = false;
                        continue;
                    }
                    lastSeparator = true;
                    if (buf.length() > 0) {
                        tokenized.add(buf.toString());
                        buf = new StringBuilder();
                    }
                } else {
                    lastSeparator = false;
                    buf.append(current);
                }
            }
            if (buf.length() > 0) {
                tokenized.add(buf.toString());
            }
        } else {
            impl.splitString(source, separator, tokenized);
        }
        return tokenized;
    }


    /// Breaks a String to multiple strings (similar to string tokenizer)
    ///
    /// #### Parameters
    ///
    /// - `source`: the String to break
    ///
    /// - `separator`: the characters that can be used to search and break.
    ///
    /// #### Returns
    ///
    /// a Vector of Strings
    public static List<String> tokenize(String source, String separator) {
        if (separator.length() == 1) {
            // slightly faster
            return tokenize(source, separator.charAt(0));
        }
        ArrayList<String> tokenized = new ArrayList<String>();
        int len = source.length();
        StringBuilder buf = new StringBuilder();
        for (int iter = 0; iter < len; iter++) {
            char current = source.charAt(iter);
            if (separator.indexOf(current) > -1) {
                if (buf.length() > 0) {
                    tokenized.add(buf.toString());
                    buf = new StringBuilder();
                }
            } else {
                buf.append(current);
            }
        }
        if (buf.length() > 0) {
            tokenized.add(buf.toString());
        }
        return tokenized;
    }

    /// Joins a list or array of objects together using the specified delimiter.
    ///
    /// #### Parameters
    ///
    /// - `strings`: Objects to be converted to strings.
    ///
    /// - `delimiter`: The delimiter.
    ///
    /// #### Returns
    ///
    /// The joined string.
    ///
    public static String join(Iterable strings, String delimiter) {
        StringBuilder sb = new StringBuilder();
        for (Object obj : strings) {
            if (sb.length() > 0) {
                sb.append(delimiter);
            }
            sb.append(obj);
        }
        return sb.toString();
    }

    /// Joins a list or array of objects together using the specified delimiter.
    ///
    /// #### Parameters
    ///
    /// - `strings`: Objects to be converted to strings.
    ///
    /// - `delimiter`: The delimiter.
    ///
    /// #### Returns
    ///
    /// The joined string.
    ///
    public static String join(Object[] strings, String delimiter) {
        StringBuilder sb = new StringBuilder();
        for (Object obj : strings) {
            if (sb.length() > 0) {
                sb.append(delimiter);
            }
            sb.append(obj);
        }
        return sb.toString();
    }

    /// Helper to get bytes from string with UTF-8 encoding
    ///
    /// #### Parameters
    ///
    /// - `s`: the string
    ///
    /// #### Returns
    ///
    /// the bytes
    public static byte[] getBytes(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            // never happens
            throw new RuntimeException(e.toString(), e);
        }
    }

    /// Helper to get string from bytes with UTF-8 encoding
    ///
    /// #### Parameters
    ///
    /// - `b`: the bytes
    ///
    /// #### Returns
    ///
    /// the string
    public static String newString(byte[] b) {
        try {
            return new String(b, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            // never happens
            throw new RuntimeException(e.toString(), e);
        }
    }

    /// Helper to get string from bytes with UTF-8 encoding
    ///
    /// #### Parameters
    ///
    /// - `b`: the bytes
    ///
    /// - `offset`: the offset
    ///
    /// - `length`: the length
    ///
    /// #### Returns
    ///
    /// the string
    public static String newString(byte[] b, int offset, int length) {
        try {
            return new String(b, offset, length, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            // never happens
            throw new RuntimeException(e.toString(), e);
        }
    }

    /// Lower-cases the ASCII letters `A`-`Z` of a string and leaves every
    /// other character as it is.
    ///
    /// Use it for tokens that are ASCII by specification -- header names, MIME
    /// types, URI schemes -- where `String.toLowerCase()` is wrong: that
    /// method follows the device locale, and on a Turkish device it folds `I`
    /// to a dotless i.
    ///
    /// #### Parameters
    ///
    /// - `s`: the string, may be null
    ///
    /// #### Returns
    ///
    /// the folded string, or null when `s` is null
    public static String asciiLowerCase(String s) {
        if (s == null) {
            return null;
        }
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                StringBuilder sb = new StringBuilder(len);
                // substring, not append(CharSequence, int, int): CLDC11 lacks that overload.
                sb.append(s.substring(0, i));
                for (int j = i; j < len; j++) {
                    char d = s.charAt(j);
                    sb.append(d >= 'A' && d <= 'Z' ? (char) (d + 32) : d);
                }
                return sb.toString();
            }
        }
        return s;
    }
}
