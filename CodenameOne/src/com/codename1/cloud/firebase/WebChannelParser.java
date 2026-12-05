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
package com.codename1.cloud.firebase;

import com.codename1.cloud.CloudHttp;
import com.codename1.util.StringUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// Splits a WebChannel response body into its framed arrays.
///
/// The Firestore `Listen` channel answers with frames of the form
/// `<length>\n<json array>`. The array holds `[arrayId, payload]` pairs. The
/// parser is incremental: text can arrive in any split and is buffered until
/// a frame is complete. The length counts characters of the decoded text, as
/// the JavaScript client reads it.
public final class WebChannelParser {
    /// The most digits a frame length may have; more cannot be a real frame.
    static final int MAX_LENGTH_DIGITS = 9;
    /// The largest frame accepted, in characters. A longer one is treated as
    /// a broken channel rather than buffered without bound.
    static final int MAX_FRAME = 8 * 1024 * 1024;
    private final StringBuilder buffer = new StringBuilder(); //NOPMD AvoidStringBufferField - bounded by MAX_FRAME, and emptied as each frame is parsed
    private long lastArrayId = -1;

    /// One `[arrayId, payload]` entry of a frame.
    public static final class Entry {
        private final long arrayId;
        private final List payload;

        Entry(long arrayId, List payload) {
            this.arrayId = arrayId;
            this.payload = payload;
        }

        /// #### Returns
        ///
        /// the array ID, which the next request acknowledges as `AID`
        public long getArrayId() {
            return arrayId;
        }

        /// #### Returns
        ///
        /// the payload list, such as `["noop"]` or `[{"targetChange": ...}]`
        public List getPayload() {
            return payload;
        }

        /// #### Returns
        ///
        /// the first payload element when it is a string, such as `c`, `noop` or `stop`
        public String getControl() {
            if (payload != null && !payload.isEmpty() && payload.get(0) instanceof String) {
                return (String) payload.get(0);
            }
            return null;
        }

        /// #### Returns
        ///
        /// the first payload element when it is a JSON object, the `ListenResponse`
        public Map getMessage() {
            if (payload != null && !payload.isEmpty() && payload.get(0) instanceof Map) {
                return (Map) payload.get(0);
            }
            return null;
        }
    }

    /// Adds text and returns every entry of the frames it completed.
    ///
    /// #### Parameters
    ///
    /// - `text`: the next part of the response body
    ///
    /// #### Returns
    ///
    /// the completed entries in order, possibly empty
    ///
    /// #### Throws
    ///
    /// - `IllegalStateException`: when the body is not WebChannel framing
    public List<Entry> feed(String text) {
        buffer.append(text);
        List<Entry> out = new ArrayList<Entry>();
        while (true) {
            int start = 0;
            while (start < buffer.length() && isSpace(buffer.charAt(start))) {
                start++;
            }
            int nl = indexOf('\n', start);
            if (nl < 0) {
                checkDigits(start, buffer.length());
                break;
            }
            checkDigits(start, nl);
            if (nl == start) {
                throw new IllegalStateException("Missing WebChannel frame length");
            }
            int len = Integer.parseInt(buffer.substring(start, nl));
            if (len > MAX_FRAME) {
                throw new IllegalStateException("WebChannel frame too large");
            }
            if (buffer.length() < nl + 1 + len) {
                break;
            }
            String json = buffer.substring(nl + 1, nl + 1 + len);
            buffer.delete(0, nl + 1 + len);
            Object root = CloudHttp.parseJson(StringUtil.getBytes("{\"root\":" + json + "}")).get("root");
            if (!(root instanceof List)) {
                throw new IllegalStateException("WebChannel frame is not an array");
            }
            List frame = (List) root;
            for (Object e : frame) {
                if (e instanceof List && ((List) e).size() >= 2 && ((List) e).get(0) instanceof Number) {
                    long aid = ((Number) ((List) e).get(0)).longValue();
                    Object p = ((List) e).get(1);
                    lastArrayId = Math.max(lastArrayId, aid);
                    out.add(new Entry(aid, p instanceof List ? (List) p : new ArrayList()));
                }
            }
        }
        return out;
    }

    /// #### Returns
    ///
    /// the highest array ID seen, or -1
    public long getLastArrayId() {
        return lastArrayId;
    }

    /// Discards buffered text, for a new response.
    public void resetBuffer() {
        buffer.setLength(0);
    }

    private int indexOf(char c, int from) {
        for (int i = from; i < buffer.length(); i++) {
            if (buffer.charAt(i) == c) {
                return i;
            }
        }
        return -1;
    }

    private void checkDigits(int from, int to) {
        if (to - from > MAX_LENGTH_DIGITS) {
            throw new IllegalStateException("Bad WebChannel frame length");
        }
        for (int i = from; i < to; i++) {
            char c = buffer.charAt(i);
            if (c < '0' || c > '9') {
                throw new IllegalStateException("Bad WebChannel frame length");
            }
        }
    }

    private static boolean isSpace(char c) {
        return c == '\n' || c == '\r' || c == ' ';
    }
}
