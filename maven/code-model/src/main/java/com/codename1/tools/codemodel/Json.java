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
package com.codename1.tools.codemodel;

/// A minimal streaming JSON writer: the module has no dependencies, and the model
/// it writes can be tens of megabytes for a large tree, so it is never built as a
/// tree of maps first.
final class Json {
    private Json() {
    }

    /// Appends JSON to a `StringBuilder`, inserting commas itself.
    static final class Writer {
        private final StringBuilder out;
        /// Whether the innermost open container already holds a value.
        private boolean[] filled = new boolean[32];
        private int depth;
        private boolean afterName;

        Writer(StringBuilder out) {
            this.out = out;
        }

        private void separate() {
            if (afterName) {
                afterName = false;
                return;
            }
            if (depth > 0) {
                if (filled[depth]) {
                    out.append(',');
                }
                filled[depth] = true;
            }
        }

        private void open(char c) {
            separate();
            out.append(c);
            depth++;
            if (depth >= filled.length) {
                boolean[] grown = new boolean[filled.length * 2];
                System.arraycopy(filled, 0, grown, 0, filled.length);
                filled = grown;
            }
            filled[depth] = false;
        }

        Writer beginObject() {
            open('{');
            return this;
        }

        Writer endObject() {
            depth--;
            out.append('}');
            return this;
        }

        Writer beginArray() {
            open('[');
            return this;
        }

        Writer endArray() {
            depth--;
            out.append(']');
            return this;
        }

        Writer name(String n) {
            separate();
            string(n);
            out.append(':');
            afterName = true;
            return this;
        }

        Writer value(String v) {
            separate();
            if (v == null) {
                out.append("null");
            } else {
                string(v);
            }
            return this;
        }

        Writer value(long v) {
            separate();
            out.append(v);
            return this;
        }

        Writer value(boolean v) {
            separate();
            out.append(v);
            return this;
        }

        private void string(String s) {
            out.append('"');
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"':
                        out.append("\\\"");
                        break;
                    case '\\':
                        out.append("\\\\");
                        break;
                    case '\n':
                        out.append("\\n");
                        break;
                    case '\r':
                        out.append("\\r");
                        break;
                    case '\t':
                        out.append("\\t");
                        break;
                    default:
                        if (c < 0x20 || c > 0x7e) {
                            // Escaped so the output is ASCII whatever the reader's charset.
                            String hex = Integer.toHexString(c);
                            out.append("\\u");
                            for (int p = hex.length(); p < 4; p++) {
                                out.append('0');
                            }
                            out.append(hex);
                        } else {
                            out.append(c);
                        }
                }
            }
            out.append('"');
        }
    }
}
