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

import com.codename1.mapping.JsonValues;
import com.codename1.util.Base64;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Converts between plain Java values and the Firestore REST value encoding.
///
/// Firestore wraps every value in a single-key map naming its type, such as
/// `{"integerValue": "42"}`. This class maps those to Java types and back:
///
/// | Firestore        | Java                                   |
/// |------------------|----------------------------------------|
/// | `nullValue`      | `null`                                 |
/// | `booleanValue`   | `Boolean`                              |
/// | `integerValue`   | `Long` (encoded from any integral type)|
/// | `doubleValue`    | `Double` (encoded from Float or Double)|
/// | `stringValue`    | `String`                               |
/// | `timestampValue` | `Date`                                 |
/// | `bytesValue`     | `byte[]`                               |
/// | `geoPointValue`  | [GeoPoint]                             |
/// | `referenceValue` | [DocumentReference]                    |
/// | `arrayValue`     | `List`                                 |
/// | `mapValue`       | `Map<String, Object>`                  |
///
/// Timestamps keep millisecond precision. Firestore stores microseconds, and
/// the extra digits are dropped when decoding.
public final class FirestoreValues {

    private FirestoreValues() {
    }

    /// Encodes a Java value.
    ///
    /// #### Parameters
    ///
    /// - `v`: a value of one of the supported types
    ///
    /// #### Returns
    ///
    /// the Firestore value map
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for an unsupported type
    public static Map<String, Object> encode(Object v) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        if (v == null) {
            m.put("nullValue", null);
        } else if (v instanceof Boolean) {
            m.put("booleanValue", v);
        } else if (v instanceof Long || v instanceof Integer || v instanceof Short || v instanceof Byte) {
            m.put("integerValue", String.valueOf(((Number) v).longValue()));
        } else if (v instanceof Double || v instanceof Float) {
            double d = ((Number) v).doubleValue();
            if (Double.isNaN(d)) {
                m.put("doubleValue", "NaN");
            } else if (Double.isInfinite(d)) {
                m.put("doubleValue", d > 0 ? "Infinity" : "-Infinity");
            } else {
                m.put("doubleValue", Double.valueOf(d));
            }
        } else if (v instanceof String) {
            m.put("stringValue", v);
        } else if (v instanceof Date) {
            m.put("timestampValue", JsonValues.formatIso((Date) v));
        } else if (v instanceof byte[]) {
            m.put("bytesValue", Base64.encodeNoNewline((byte[]) v));
        } else if (v instanceof GeoPoint) {
            GeoPoint g = (GeoPoint) v;
            Map<String, Object> p = new LinkedHashMap<String, Object>();
            p.put("latitude", Double.valueOf(g.getLatitude()));
            p.put("longitude", Double.valueOf(g.getLongitude()));
            m.put("geoPointValue", p);
        } else if (v instanceof DocumentReference) {
            m.put("referenceValue", ((DocumentReference) v).getName());
        } else if (v instanceof Map) {
            Map<String, Object> mv = new LinkedHashMap<String, Object>();
            mv.put("fields", encodeFields((Map) v));
            m.put("mapValue", mv);
        } else if (v instanceof Collection || v instanceof Object[]) {
            List<Object> values = new ArrayList<Object>();
            if (v instanceof Object[]) {
                Object[] arr = (Object[]) v;
                for (int i = 0; i < arr.length; i++) {
                    values.add(encode(arr[i]));
                }
            } else {
                Iterator it = ((Collection) v).iterator();
                while (it.hasNext()) {
                    values.add(encode(it.next()));
                }
            }
            Map<String, Object> av = new LinkedHashMap<String, Object>();
            av.put("values", values);
            m.put("arrayValue", av);
        } else {
            throw new IllegalArgumentException("Unsupported Firestore value type: " + v.getClass().getName());
        }
        return m;
    }

    /// Encodes every entry of a map, producing a document's `fields` object.
    ///
    /// #### Parameters
    ///
    /// - `data`: field names to Java values
    ///
    /// #### Returns
    ///
    /// field names to Firestore value maps
    public static Map<String, Object> encodeFields(Map data) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        Iterator it = data.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry e = (Map.Entry) it.next();
            out.put(String.valueOf(e.getKey()), encode(e.getValue()));
        }
        return out;
    }

    /// Decodes a document's `fields` object.
    ///
    /// #### Parameters
    ///
    /// - `fields`: field names to Firestore value maps, may be null
    ///
    /// #### Returns
    ///
    /// field names to Java values, never null
    public static Map<String, Object> decodeFields(Object fields) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (fields instanceof Map) {
            Iterator it = ((Map) fields).entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry e = (Map.Entry) it.next();
                out.put(String.valueOf(e.getKey()), decode(e.getValue()));
            }
        }
        return out;
    }

    /// Decodes a Firestore value map.
    ///
    /// #### Parameters
    ///
    /// - `value`: the value map as parsed from JSON
    ///
    /// #### Returns
    ///
    /// the Java value, see the class description for the mapping
    public static Object decode(Object value) {
        if (!(value instanceof Map)) {
            return null;
        }
        Map m = (Map) value;
        if (m.containsKey("stringValue")) {
            return asString(m.get("stringValue"));
        }
        if (m.containsKey("integerValue")) {
            return Long.valueOf(JsonValues.toLong(m.get("integerValue")));
        }
        if (m.containsKey("doubleValue")) {
            return Double.valueOf(JsonValues.toDouble(m.get("doubleValue")));
        }
        if (m.containsKey("booleanValue")) {
            Object b = m.get("booleanValue");
            return b instanceof Boolean ? (Boolean) b : Boolean.valueOf("true".equals(String.valueOf(b)));
        }
        if (m.containsKey("timestampValue")) {
            return new Date(JsonValues.parseIso(asString(m.get("timestampValue"))));
        }
        if (m.containsKey("bytesValue")) {
            String s = asString(m.get("bytesValue"));
            if (s == null) {
                return new byte[0];
            }
            byte[] ascii = new byte[s.length()];
            for (int i = 0; i < ascii.length; i++) {
                ascii[i] = (byte) s.charAt(i);
            }
            return Base64.decode(ascii);
        }
        if (m.containsKey("referenceValue")) {
            return new DocumentReference(asString(m.get("referenceValue")));
        }
        if (m.containsKey("geoPointValue")) {
            Object g = m.get("geoPointValue");
            Map gm = g instanceof Map ? (Map) g : new LinkedHashMap();
            return new GeoPoint(coordinate(gm.get("latitude")), coordinate(gm.get("longitude")));
        }
        if (m.containsKey("mapValue")) {
            Object mv = m.get("mapValue");
            return decodeFields(mv instanceof Map ? ((Map) mv).get("fields") : null);
        }
        if (m.containsKey("arrayValue")) {
            List<Object> out = new ArrayList<Object>();
            Object av = m.get("arrayValue");
            Object vals = av instanceof Map ? ((Map) av).get("values") : null;
            if (vals instanceof List) {
                Iterator it = ((List) vals).iterator();
                while (it.hasNext()) {
                    out.add(decode(it.next()));
                }
            }
            return out;
        }
        return null;
    }

    private static String asString(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    // Proto3 JSON omits a zero coordinate, so an absent member is 0.
    private static double coordinate(Object o) {
        return o == null ? 0 : JsonValues.toDouble(o);
    }
}
