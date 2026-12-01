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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Builds a Firestore structured query.
///
/// ```java
/// com.codename1.cloud.firebase.Query q = com.codename1.cloud.firebase.Query.collection("cities")
///         .where("state", "==", "CA")
///         .where("population", ">", 100000)
///         .orderBy("population", false)
///         .limit(10);
/// Log.p(q.toString());
/// ```
///
/// Operators: `<`, `<=`, `>`, `>=`, `==`, `!=`, `array-contains`,
/// `array-contains-any`, `in` and `not-in`. Several `where` calls combine
/// with AND.
public final class Query {
    private final String collectionId;
    private boolean allDescendants;
    private final List<Map<String, Object>> filters = new ArrayList<Map<String, Object>>();
    private final List<Map<String, Object>> orders = new ArrayList<Map<String, Object>>();
    private final List<String> select = new ArrayList<String>();
    private int limit = -1;
    private int offset;

    private Query(String collectionId) {
        this.collectionId = collectionId;
    }

    /// Starts a query over one collection.
    ///
    /// #### Parameters
    ///
    /// - `collectionId`: the collection ID, such as `cities`
    ///
    /// #### Returns
    ///
    /// a new query
    public static Query collection(String collectionId) {
        return new Query(collectionId);
    }

    /// Starts a query over every collection with this ID at any depth.
    ///
    /// #### Parameters
    ///
    /// - `collectionId`: the collection ID
    ///
    /// #### Returns
    ///
    /// a new collection group query
    public static Query collectionGroup(String collectionId) {
        Query q = new Query(collectionId);
        q.allDescendants = true;
        return q;
    }

    /// #### Returns
    ///
    /// the collection ID this query reads
    public String getCollectionId() {
        return collectionId;
    }

    /// Adds a field filter.
    ///
    /// #### Parameters
    ///
    /// - `field`: the field path
    ///
    /// - `op`: one of the operators listed in the class description
    ///
    /// - `value`: the operand, encoded with [FirestoreValues]
    ///
    /// #### Returns
    ///
    /// this query
    public Query where(String field, String op, Object value) {
        Map<String, Object> f = new LinkedHashMap<String, Object>();
        if (value == null && ("==".equals(op) || "!=".equals(op))) {
            f.put("field", fieldRef(field));
            f.put("op", "==".equals(op) ? "IS_NULL" : "IS_NOT_NULL");
            Map<String, Object> u = new LinkedHashMap<String, Object>();
            u.put("unaryFilter", f);
            filters.add(u);
            return this;
        }
        f.put("field", fieldRef(field));
        f.put("op", operator(op));
        f.put("value", FirestoreValues.encode(value));
        Map<String, Object> w = new LinkedHashMap<String, Object>();
        w.put("fieldFilter", f);
        filters.add(w);
        return this;
    }

    /// Adds a sort order.
    ///
    /// #### Parameters
    ///
    /// - `field`: the field path
    ///
    /// - `ascending`: true for ascending order
    ///
    /// #### Returns
    ///
    /// this query
    public Query orderBy(String field, boolean ascending) {
        Map<String, Object> o = new LinkedHashMap<String, Object>();
        o.put("field", fieldRef(field));
        o.put("direction", ascending ? "ASCENDING" : "DESCENDING");
        orders.add(o);
        return this;
    }

    /// Limits the number of results.
    ///
    /// #### Parameters
    ///
    /// - `limit`: the maximum number of documents
    ///
    /// #### Returns
    ///
    /// this query
    public Query limit(int limit) {
        this.limit = limit;
        return this;
    }

    /// Skips results.
    ///
    /// #### Parameters
    ///
    /// - `offset`: the number of documents to skip
    ///
    /// #### Returns
    ///
    /// this query
    public Query offset(int offset) {
        this.offset = offset;
        return this;
    }

    /// Returns only the listed fields.
    ///
    /// #### Parameters
    ///
    /// - `fields`: the field paths to return
    ///
    /// #### Returns
    ///
    /// this query
    public Query select(String... fields) {
        for (int i = 0; i < fields.length; i++) {
            select.add(fields[i]);
        }
        return this;
    }

    /// #### Returns
    ///
    /// the `structuredQuery` object for a `runQuery` or `Listen` request
    public Map<String, Object> toStructuredQuery() {
        Map<String, Object> q = new LinkedHashMap<String, Object>();
        if (!select.isEmpty()) {
            List<Object> fs = new ArrayList<Object>();
            for (int i = 0; i < select.size(); i++) {
                fs.add(fieldRef(select.get(i)));
            }
            Map<String, Object> s = new LinkedHashMap<String, Object>();
            s.put("fields", fs);
            q.put("select", s);
        }
        Map<String, Object> from = new LinkedHashMap<String, Object>();
        from.put("collectionId", collectionId);
        if (allDescendants) {
            from.put("allDescendants", Boolean.TRUE);
        }
        List<Object> fromList = new ArrayList<Object>();
        fromList.add(from);
        q.put("from", fromList);
        if (filters.size() == 1) {
            q.put("where", filters.get(0));
        } else if (filters.size() > 1) {
            Map<String, Object> c = new LinkedHashMap<String, Object>();
            c.put("op", "AND");
            c.put("filters", new ArrayList<Object>(filters));
            Map<String, Object> w = new LinkedHashMap<String, Object>();
            w.put("compositeFilter", c);
            q.put("where", w);
        }
        if (!orders.isEmpty()) {
            q.put("orderBy", new ArrayList<Object>(orders));
        }
        if (offset > 0) {
            q.put("offset", Integer.valueOf(offset));
        }
        if (limit >= 0) {
            q.put("limit", Integer.valueOf(limit));
        }
        return q;
    }

    @Override
    public String toString() {
        return com.codename1.io.JSONParser.toJson(toStructuredQuery());
    }

    static Map<String, Object> fieldRef(String path) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("fieldPath", path);
        return m;
    }

    static String operator(String op) {
        if ("<".equals(op)) {
            return "LESS_THAN";
        }
        if ("<=".equals(op)) {
            return "LESS_THAN_OR_EQUAL";
        }
        if (">".equals(op)) {
            return "GREATER_THAN";
        }
        if (">=".equals(op)) {
            return "GREATER_THAN_OR_EQUAL";
        }
        if ("==".equals(op)) {
            return "EQUAL";
        }
        if ("!=".equals(op)) {
            return "NOT_EQUAL";
        }
        if ("array-contains".equals(op)) {
            return "ARRAY_CONTAINS";
        }
        if ("array-contains-any".equals(op)) {
            return "ARRAY_CONTAINS_ANY";
        }
        if ("in".equals(op)) {
            return "IN";
        }
        if ("not-in".equals(op)) {
            return "NOT_IN";
        }
        throw new IllegalArgumentException("Unknown operator: " + op);
    }
}
