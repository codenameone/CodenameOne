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
package com.codename1.impl.orm.sync;

import com.codename1.impl.backend.StrictBase64;
import com.codename1.impl.orm.Attribute;
import com.codename1.impl.orm.EntityModel;
import com.codename1.impl.orm.Relationship;
import com.codename1.security.Hash;
import com.codename1.impl.orm.Values;
import com.codename1.orm.session.Identifier;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// How a row travels: a map from Java field name to text, null for null. Every
/// value is text because the two sides read JSON with different parsers, and a
/// number would lose digits in one that reads it as a double. The attribute's
/// kind, which both sides know, says what the text means.
///
/// @hidden
@com.codename1.impl.SharedWithBackend
public final class SyncCodec {
    private SyncCodec() {
    }

    /// Whether the attribute travels. The version counts the writes of one
    /// database and the tenant is the server's to assign.
    public static boolean travels(EntityModel model, int index) {
        return !model.attributes()[index].version && index != model.tenantIndex();
    }

    /// The text of a storage value.
    public static String encode(Attribute attribute, Object value) throws IOException {
        if (value == null) {
            return null;
        }
        switch (attribute.kind) {
            case Attribute.INTEGER:
            case Attribute.BIGINT:
                return String.valueOf(Values.asLongObject(value));
            case Attribute.REAL:
                return String.valueOf(Values.asDoubleObject(value));
            case Attribute.BOOLEAN:
                return Values.asBoolean(value, false) ? "1" : "0";
            case Attribute.TIMESTAMP:
                return String.valueOf(Values.asDate(value).getTime());
            case Attribute.BLOB:
                return StrictBase64.encode(Values.asBytes(value));
            default:
                return Values.asString(value);
        }
    }

    /// The storage value of a text.
    public static Object decode(Attribute attribute, String text) throws IOException {
        if (text == null) {
            return null;
        }
        try {
            switch (attribute.kind) {
                case Attribute.INTEGER:
                    long number = Long.parseLong(text);
                    if (number < Integer.MIN_VALUE || number > Integer.MAX_VALUE) {
                        throw new IOException("Too large a number for " + attribute.field + ": " + text);
                    }
                    return Long.valueOf(number);
                case Attribute.BIGINT:
                case Attribute.TIMESTAMP:
                    return Long.valueOf(Long.parseLong(text));
                case Attribute.BOOLEAN:
                    if (!"1".equals(text) && !"0".equals(text)) {
                        throw new IOException("Not a truth value for " + attribute.field + ": " + text);
                    }
                    return Long.valueOf("1".equals(text) ? 1 : 0);
                case Attribute.REAL:
                    double real = Double.parseDouble(text);
                    if (Double.isNaN(real) || Double.isInfinite(real)) {
                        // A device's database takes neither.
                        throw new IOException("Not a number for " + attribute.field + ": " + text);
                    }
                    return Double.valueOf(real);
                case Attribute.BLOB:
                    byte[] bytes = StrictBase64.decode(text);
                    if (bytes == null) {
                        throw new IOException("Not base64: " + attribute.field);
                    }
                    return bytes;
                default:
                    if (text.indexOf('\0') >= 0) {
                        throw new IOException("A text with a NUL character: " + attribute.field);
                    }
                    return text;
            }
        } catch (NumberFormatException error) {
            throw new IOException("Not a value for " + attribute.field + ": " + text, error);
        }
    }

    /// Whether two texts of an attribute are the same value.
    public static boolean same(Attribute attribute, String a, String b) {
        // Oracle stores an empty text as NULL.
        if (attribute.kind == Attribute.TEXT) {
            return (a == null ? "" : a).equals(b == null ? "" : b);
        }
        if (a == null || b == null) {
            return a == null && b == null;
        }
        if (a.equals(b)) {
            return true;
        }
        if (attribute.kind == Attribute.REAL) {
            try {
                // Some engines store -0.0 as 0, which adding 0 makes of it here.
                return Double.compare(Double.parseDouble(a) + 0.0, Double.parseDouble(b) + 0.0) == 0;
            } catch (NumberFormatException error) {
                return false;
            }
        }
        return false;
    }

    /// The travelling fields of a row.
    public static Map<String, String> row(EntityModel model, Object[] values) throws IOException {
        Attribute[] attributes = model.attributes();
        Map<String, String> result = new LinkedHashMap<String, String>();
        for (int i = 0; i < attributes.length; i++) {
            if (travels(model, i)) {
                result.put(attributes[i].field, encode(attributes[i], values[i]));
            }
        }
        return result;
    }

    /// The fields `after` has other values for than `before`.
    public static List<String> changed(EntityModel model, Map<String, String> before, Map<String, String> after) {
        List<String> result = new ArrayList<String>();
        Attribute[] attributes = model.attributes();
        for (int i = 0; i < attributes.length; i++) {
            String field = attributes[i].field;
            if (travels(model, i) && after.containsKey(field)
                    && !same(attributes[i], before.get(field), after.get(field))) {
                result.add(field);
            }
        }
        return result;
    }

    /// A counter that went from `before` to `after` elsewhere, applied to
    /// `current`. A sum that `attribute` cannot hold is an error.
    public static String add(Attribute attribute, String current, String before, String after) throws IOException {
        try {
            long value = current == null ? 0 : Long.parseLong(current);
            long from = before == null ? 0 : Long.parseLong(before);
            long to = after == null ? 0 : Long.parseLong(after);
            // Two of the same sign are subtracted first, which cannot run over. With
            // none beside `from` all three go the same way, and any step that runs
            // over is the sum that does.
            boolean apart = (value ^ from) < 0;
            long first = apart ? to : value;
            long second = apart ? value : to;
            long step = first - from;
            long sum = second + step;
            if (((first ^ from) & (first ^ step)) < 0 || ((second ^ sum) & (step ^ sum)) < 0) {
                throw new IOException("The counter is full");
            }
            if (attribute.kind == Attribute.INTEGER && (sum < Integer.MIN_VALUE || sum > Integer.MAX_VALUE)) {
                throw new IOException("The counter is full");
            }
            return String.valueOf(sum);
        } catch (NumberFormatException error) {
            throw new IOException("Not a counter value", error);
        }
    }

    /// The text of an identifier: its columns joined by `|`, with `%` and `|`
    /// inside one escaped.
    public static String key(EntityModel model, Object id) throws IOException {
        Object[] values = model.keyValues(id);
        int[] indexes = model.idIndexes();
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < indexes.length; i++) {
            if (i > 0) {
                result.append('|');
            }
            String part = encode(model.attributes()[indexes[i]], values[i]);
            if (part == null) {
                throw new IOException("A synced row needs an identifier: " + model.syncName());
            }
            for (int j = 0; j < part.length(); j++) {
                char c = part.charAt(j);
                if (c == '%') {
                    result.append("%25");
                } else if (c == '|') {
                    result.append("%7C");
                } else {
                    result.append(c);
                }
            }
        }
        return result.toString();
    }

    /// The column values of an identifier written by [#key], in the order of
    /// the model's identifier columns. Any other text is an error, also one that
    /// means the same row: it would have two names.
    public static Object[] keyValues(EntityModel model, String key) throws IOException {
        int[] indexes = model.idIndexes();
        Object[] result = new Object[indexes.length];
        int start = 0;
        for (int i = 0; i < indexes.length; i++) {
            int end = i == indexes.length - 1 ? key.length() : key.indexOf('|', start);
            if (end < start) {
                throw new IOException("Not an identifier of " + model.syncName() + ": " + key);
            }
            result[i] = decode(model.attributes()[indexes[i]], unescape(key.substring(start, end)));
            start = end + 1;
        }
        String again;
        try {
            again = key(model, result.length == 1 ? result[0] : Identifier.of(result));
        } catch (IllegalArgumentException error) {
            // Too large for the type it has in this build.
            throw new IOException("Not an identifier of " + model.syncName() + ": " + key, error);
        }
        if (!key.equals(again)) {
            throw new IOException("Not an identifier of " + model.syncName() + ": " + key);
        }
        return result;
    }

    /// The name of the row `row` refers to through `relation`, which is its
    /// entity and key joined by `|`; null when it refers to no synced one.
    public static String target(Map<String, EntityModel<?>> models, EntityModel<?> model, Relationship relation,
                                Map<?, ?> row) throws IOException {
        EntityModel<?> target = relation.column < 0 ? null : models.get(relation.target.getName());
        if (target == null || target.syncName() == null) {
            return null;
        }
        Object[] id = new Object[target.idIndexes().length];
        for (int part = 0; part < id.length; part++) {
            Attribute column = model.attributes()[relation.column + part];
            Object value = row.get(column.field);
            id[part] = decode(column, value == null ? null : String.valueOf(value));
            if (id[part] == null) {
                return null;
            }
        }
        return target.syncName() + "|" + key(target, id.length == 1 ? id[0] : Identifier.of(id));
    }

    /// The identifier written by [#key], as `Session.find` takes it.
    public static Object id(EntityModel model, String key) throws IOException {
        Object[] values = keyValues(model, key);
        return values.length == 1 ? values[0] : Identifier.of(values);
    }

    private static String unescape(String part) {
        if (part.indexOf('%') < 0) {
            return part;
        }
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < part.length(); i++) {
            if (part.startsWith("%25", i)) {
                result.append('%');
                i += 2;
            } else if (part.startsWith("%7C", i)) {
                result.append('|');
                i += 2;
            } else {
                result.append(part.charAt(i));
            }
        }
        return result.toString();
    }

    /// The model with protocol name `name`, or null.
    public static EntityModel named(Map<String, EntityModel<?>> models, String name) {
        for (EntityModel<?> model : models.values()) {
            if (model.syncName() != null && model.syncName().equals(name)) {
                return model;
            }
        }
        return null;
    }

    /// What refers to a file: the SHA-256 of its content and its size.
    public static String fileReference(byte[] content) {
        if (content.length == 0) {
            throw new IllegalArgumentException("The file is empty");
        }
        return Hash.toHex(Hash.sha256(content)) + "." + content.length;
    }

    /// What a request for a file says of the user whose device made it, so that
    /// one sent after somebody else signed in is told apart. The name itself is not
    /// needed for that. It goes into a header, since addresses end up in logs and
    /// whoever guesses a name can check it against this.
    public static String mark(String user) throws IOException {
        return Hash.toHex(Hash.sha256(user.getBytes("UTF-8"))).substring(0, 16);
    }

    /// How the server begins to refuse an entity or a field it does not have.
    public static final String UNKNOWN = "This server does not know: ";

    /// Enough of a reference to find the file by in a log, and too little to read it
    /// with.
    public static String brief(String reference) {
        return reference.length() < 9 ? reference : reference.substring(0, 8) + "...";
    }

    /// The header of a request for a file that has its reference.
    public static final String FILE_HEADER = "X-Sync-File";

    /// The header of a request for a file that says whose it is, see [#mark(String)].
    public static final String USER_HEADER = "X-Sync-User";

    /// What the server says, with a 404, when it has nothing of a file.
    public static final String NO_FILE = "No such file";

    /// And when it does not know a row that refers to it, which it may later. A device
    /// goes by these words: something in between that does not know the address
    /// answers 404 as well, and that is a failure.
    public static final String NO_ROW = "No row of yours refers to this file";

    /// The size a reference tells, or -1 for a text that is none.
    public static long fileSize(String ref) {
        if (ref == null || ref.length() < 66 || ref.length() > 75 || ref.charAt(64) != '.' || ref.charAt(65) == '0') {
            return -1;
        }
        long size = 0;
        for (int i = 0; i < ref.length(); i++) {
            char c = ref.charAt(i);
            boolean digit = c >= '0' && c <= '9';
            if (i != 64 && !digit && (i > 64 || c < 'a' || c > 'f')) {
                return -1;
            }
            if (i > 64) {
                size = size * 10 + (c - '0');
            }
        }
        return size > Integer.MAX_VALUE ? -1 : size;
    }

    /// Names the fields of every synced entity. A device whose build has other
    /// fields than the one that filled its database reads everything again.
    public static String signature(Map<String, EntityModel<?>> models) {
        List<String> names = new ArrayList<String>();
        for (EntityModel<?> model : models.values()) {
            if (model.syncName() == null) {
                continue;
            }
            StringBuilder entry = new StringBuilder(model.syncName());
            for (int i = 0; i < model.attributes().length; i++) {
                if (travels(model, i)) {
                    entry.append(',').append(model.attributes()[i].field).append(':')
                            .append(model.attributes()[i].kind);
                }
            }
            names.add(entry.toString());
        }
        String[] sorted = names.toArray(new String[names.size()]);
        Arrays.sort(sorted);
        StringBuilder result = new StringBuilder();
        for (String name : sorted) {
            result.append(name).append(';');
        }
        return result.toString();
    }
}
