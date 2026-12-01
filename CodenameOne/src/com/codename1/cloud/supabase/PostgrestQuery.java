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
package com.codename1.cloud.supabase;

import com.codename1.cloud.CloudHttp;
import com.codename1.cloud.CloudHttpTransport;
import com.codename1.util.AsyncResource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// A PostgREST query or write on one table, built with chained calls and
/// sent by `execute()`.
///
/// Filters apply to selects, updates and deletes. Values are sent as text;
/// PostgREST converts them to the column type.
///
/// ```java
/// Supabase supabase = new Supabase("https://xyzcompany.supabase.co", "public-anon-key");
/// Map<String, Object> row = new HashMap<String, Object>();
/// row.put("name", "Denmark");
/// supabase.from("countries").insert(row).returning(true).execute();
/// supabase.from("countries").delete().eq("name", "Atlantis").execute();
/// ```
public class PostgrestQuery {
    private final Supabase supabase;
    private final String table;
    private final List<String[]> params = new ArrayList<String[]>();
    private final List<String> orders = new ArrayList<String>();
    private String method = "GET";
    private String select;
    private Object body;
    private boolean returning;
    private String onConflict;
    private boolean upsert;
    private int limit = -1;
    private int offset = -1;

    PostgrestQuery(Supabase supabase, String table) {
        this.supabase = supabase;
        this.table = table;
    }

    /// Chooses the columns to return, `*` by default. Embedded resources
    /// work too: `id,name,cities(name)`.
    ///
    /// #### Parameters
    ///
    /// - `columns`: the column list
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery select(String columns) {
        this.select = columns;
        return this;
    }

    private PostgrestQuery filter(String column, String op, Object value) {
        params.add(new String[]{column, op + "." + value});
        return this;
    }

    /// Column equals value.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column
    ///
    /// - `value`: the value
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery eq(String column, Object value) {
        return filter(column, "eq", value);
    }

    /// Column does not equal value.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column
    ///
    /// - `value`: the value
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery neq(String column, Object value) {
        return filter(column, "neq", value);
    }

    /// Column is greater than value.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column
    ///
    /// - `value`: the value
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery gt(String column, Object value) {
        return filter(column, "gt", value);
    }

    /// Column is greater than or equal to value.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column
    ///
    /// - `value`: the value
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery gte(String column, Object value) {
        return filter(column, "gte", value);
    }

    /// Column is less than value.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column
    ///
    /// - `value`: the value
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery lt(String column, Object value) {
        return filter(column, "lt", value);
    }

    /// Column is less than or equal to value.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column
    ///
    /// - `value`: the value
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery lte(String column, Object value) {
        return filter(column, "lte", value);
    }

    /// Case sensitive pattern match. Use `*` or `%` as the wildcard.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column
    ///
    /// - `pattern`: the pattern
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery like(String column, String pattern) {
        return filter(column, "like", pattern);
    }

    /// Case insensitive pattern match.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column
    ///
    /// - `pattern`: the pattern
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery ilike(String column, String pattern) {
        return filter(column, "ilike", pattern);
    }

    /// Column `IS` a value: `null`, `true` or `false`.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column
    ///
    /// - `value`: `null`, `true` or `false`
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery is(String column, String value) {
        return filter(column, "is", value);
    }

    /// Column is one of the values. Values with commas, quotes or
    /// parentheses are quoted.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column
    ///
    /// - `values`: the values
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery in(String column, Object... values) {
        StringBuilder sb = new StringBuilder("(");
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            String v = String.valueOf(values[i]);
            if (v.indexOf(',') >= 0 || v.indexOf('(') >= 0 || v.indexOf(')') >= 0 || v.indexOf('"') >= 0
                    || v.indexOf(' ') >= 0) {
                sb.append('"');
                for (int j = 0; j < v.length(); j++) {
                    char c = v.charAt(j);
                    if (c == '"' || c == '\\') {
                        sb.append('\\');
                    }
                    sb.append(c);
                }
                sb.append('"');
            } else {
                sb.append(v);
            }
        }
        sb.append(')');
        return filter(column, "in", sb.toString());
    }

    /// Sorts by a column. Call again for secondary sorts.
    ///
    /// #### Parameters
    ///
    /// - `column`: the column
    ///
    /// - `ascending`: the direction
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery order(String column, boolean ascending) {
        orders.add(column + (ascending ? ".asc" : ".desc"));
        return this;
    }

    /// Returns at most `count` rows.
    ///
    /// #### Parameters
    ///
    /// - `count`: the row limit
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery limit(int count) {
        this.limit = count;
        return this;
    }

    /// Returns rows `from` to `to`, both inclusive and zero based.
    ///
    /// #### Parameters
    ///
    /// - `from`: the first row
    ///
    /// - `to`: the last row
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery range(int from, int to) {
        this.offset = from;
        this.limit = to - from + 1;
        return this;
    }

    /// Inserts a row (`Map`) or rows (`List` of maps).
    ///
    /// #### Parameters
    ///
    /// - `rows`: a map or a list of maps
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery insert(Object rows) {
        method = "POST";
        body = rows;
        return this;
    }

    /// Inserts rows or merges them into existing rows with the same key.
    ///
    /// #### Parameters
    ///
    /// - `rows`: a map or a list of maps
    ///
    /// - `onConflictColumns`: the unique columns to match on, or null for the primary key
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery upsert(Object rows, String onConflictColumns) {
        insert(rows);
        upsert = true;
        onConflict = onConflictColumns;
        return this;
    }

    /// Updates the rows that match the filters.
    ///
    /// #### Parameters
    ///
    /// - `values`: the columns to change
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery update(Map<String, Object> values) {
        method = "PATCH";
        body = values;
        return this;
    }

    /// Deletes the rows that match the filters.
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery delete() {
        method = "DELETE";
        return this;
    }

    /// Asks a write to return the affected rows. Off by default.
    ///
    /// #### Parameters
    ///
    /// - `returning`: true to return the rows
    ///
    /// #### Returns
    ///
    /// this query
    public PostgrestQuery returning(boolean returning) {
        this.returning = returning;
        return this;
    }

    /// The HTTP method `execute()` sends.
    ///
    /// #### Returns
    ///
    /// the method
    public String getMethod() {
        return method;
    }

    /// The request URL `execute()` sends, query string included.
    ///
    /// #### Returns
    ///
    /// the URL
    public String buildUrl() {
        StringBuilder sb = new StringBuilder(supabase.getUrl());
        sb.append("/rest/v1/").append(CloudHttp.encodeComponent(table));
        char sep = '?';
        boolean read = "GET".equals(method);
        if (read || returning) {
            sb.append(sep).append("select=").append(CloudHttp.encodeComponent(select == null ? "*" : select));
            sep = '&';
        }
        if (upsert && onConflict != null) {
            sb.append(sep).append("on_conflict=").append(CloudHttp.encodeComponent(onConflict));
            sep = '&';
        }
        for (int i = 0; i < params.size(); i++) {
            String[] p = params.get(i);
            sb.append(sep).append(CloudHttp.encodeComponent(p[0])).append('=')
                    .append(CloudHttp.encodeComponent(p[1]));
            sep = '&';
        }
        if (!orders.isEmpty()) {
            sb.append(sep).append("order=");
            for (int i = 0; i < orders.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(CloudHttp.encodeComponent(orders.get(i)));
            }
            sep = '&';
        }
        if (limit >= 0) {
            sb.append(sep).append("limit=").append(limit);
            sep = '&';
        }
        if (offset >= 0) {
            sb.append(sep).append("offset=").append(offset);
        }
        return sb.toString();
    }

    /// The request headers `execute()` adds to the auth headers.
    ///
    /// #### Returns
    ///
    /// the headers
    public Map<String, String> buildHeaders() {
        Map<String, String> h = new HashMap<String, String>();
        if (body != null) {
            h.put("Content-Type", "application/json; charset=utf-8");
        }
        if (!"GET".equals(method)) {
            String prefer = returning ? "return=representation" : "return=minimal";
            if (upsert) {
                prefer += ",resolution=merge-duplicates";
            }
            h.put("Prefer", prefer);
        }
        return h;
    }

    /// Sends the request.
    ///
    /// #### Returns
    ///
    /// the rows; empty for a write without `returning(true)`
    public AsyncResource<List<Map<String, Object>>> execute() {
        final AsyncResource<List<Map<String, Object>>> out = new AsyncResource<List<Map<String, Object>>>();
        supabase.send(method, buildUrl(), buildHeaders(), body == null ? null : CloudHttp.toJson(body),
                new CloudHttpTransport.Handler() {
                    @Override
                    public void onResponse(int status, byte[] resp, Map<String, String> headers) {
                        if (!CloudHttp.failed(out, status, resp)) {
                            out.complete(CloudHttp.parseJsonArray(resp));
                        }
                    }
                });
        return out;
    }
}
