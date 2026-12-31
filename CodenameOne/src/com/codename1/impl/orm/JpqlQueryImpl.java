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
package com.codename1.impl.orm;

import com.codename1.orm.session.PersistenceException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// A parameterized query over generated entity metadata. Supports selects,
/// relationship joins, scalar projections, aggregates, predicate subqueries,
/// grouping, ordering and transactional bulk update/delete. Unsupported syntax
/// is rejected before any SQL is executed.
///
/// Internal ORM runtime; not an application API.
/// @hidden
@com.codename1.impl.SharedWithBackend
public final class JpqlQueryImpl<T> implements com.codename1.orm.session.JpqlQuery<T> {
    private final SessionImpl session;
    private com.codename1.orm.session.LockMode lock = com.codename1.orm.session.LockMode.NONE;
    private final Class<T> resultType;
    private final Plan plan;
    private final Map<String, Object> parameters = new LinkedHashMap<String, Object>();
    private int limit = -1;
    private int offset;
    JpqlQueryImpl(SessionImpl session, String statement, Class<T> resultType) {
        if (statement == null || resultType == null) {
            throw new IllegalArgumentException("statement/resultType is null");
        }
        this.session = session;
        this.resultType = resultType;
        Parser parser =
                new Parser(session, lex(statement), new ArrayList<Object>(), null);
        plan = parser.parse();
        parser.end();
    }
    @Override
    public JpqlQueryImpl<T> setParameter(String name, Object value) {
        boolean found = false;
        for (Object binding : plan.bindings) {
            if (binding instanceof Parameter && ((Parameter) binding).name.equals(name)
                    || binding instanceof NullTest && ((NullTest) binding).name.equals(name)
                    || binding instanceof LikeBinding && ((LikeBinding) binding).uses(name)) {
                found = true;
            }
        }
        if (!found) {
            throw new IllegalArgumentException("Unknown named parameter: " + name);
        }
        parameters.put(name, value);
        return this;
    }
    @Override
    public JpqlQueryImpl<T> limit(int value) {
        if (value < 0) {
            throw new IllegalArgumentException("Negative limit");
        }
        limit = value;
        return this;
    }
    @Override
    public JpqlQueryImpl<T> lockMode(com.codename1.orm.session.LockMode mode) {
        if (mode == null) {
            throw new IllegalArgumentException("lock mode is null");
        }
        lock = mode;
        return this;
    }
    @Override
    public JpqlQueryImpl<T> offset(int value) {
        if (value < 0) {
            throw new IllegalArgumentException("Negative offset");
        }
        offset = value;
        return this;
    }
    @Override
    public List<T> list() {
        return list(limit);
    }
    @Override
    public T first() {
        List<T> values = list(limit == 0 ? 0 : 1);
        return values.isEmpty() ? null : values.get(0);
    }
    private List<T> list(int max) {
        if (plan.mutation) {
            throw new IllegalStateException("Use executeUpdate for bulk mutations");
        }
        Bound bound = arguments();
        session.autoFlush();
        List<T> result = new ArrayList<T>();
        if (max == 0) {
            return result;
        }
        String clause = session.lockClause(lock);
        boolean followOn = plan.entity != null && session.followOnLock(clause, max, offset);
        List<Object[]> rows = session.read(session.lockedPage(bound.sql, followOn ? "" : clause, max, offset),
                bound.args, plan.kinds);
        if (plan.entity != null) {
            List entities = session.hydrateAll(plan.entity, rows, plan.fetches);
            if (followOn) {
                for (Object entity : entities) {
                    session.lock(entity, lock);
                }
            }
            for (Object entity : entities) {
                result.add(checked(entity));
            }
        } else {
            for (Object[] row : rows) {
                for (int i = 0; i < row.length; i++) {
                    Expr projection = plan.projections.get(i);
                    if (projection.projectionQuery != null) {
                        row[i] = projection.projectionQuery.project(projection.projectionField, row[i]);
                    } else if (plan.kinds[i] == Attribute.BOOLEAN) {
                        try {
                            row[i] = Values.asBooleanObject(row[i]);
                        } catch (java.io.IOException error) {
                            throw new PersistenceException("Invalid boolean projection", error);
                        }
                    }
                }
                result.add(checked(row.length == 1 ? row[0] : row));
            }
        }
        return result;
    }
    /// Refuses a result type no row of this statement can have, so a
    /// repository method declared with the wrong one fails the build that
    /// parses its query rather than the first call. Run by the build only.
    public void checkResultType() {
        if (plan.mutation || resultType == Object.class) {
            return;
        }
        boolean rows = resultType == Object[].class;
        String found;
        if (plan.entity != null) {
            if (!rows && resultType.isAssignableFrom(plan.entity.type())) {
                return;
            }
            found = "an entity of " + plan.entity.type().getName();
        } else if (plan.projections.size() > 1) {
            if (rows) {
                return;
            }
            found = "Object[] rows of " + plan.projections.size() + " values";
        } else {
            if (!rows && !session.hasModel(resultType.getName())) {
                return;
            }
            found = "a single scalar value";
        }
        throw new IllegalArgumentException("The statement selects " + found + ", not " + resultType.getName());
    }
    private T checked(Object value) {
        if (value != null && resultType != Object.class && !resultType.isInstance(value)) {
            throw new PersistenceException(
                    "Query result is " + value.getClass().getName() + ", expected " + resultType.getName());
        }
        return (T) value;
    }
    /// Bulk DML bypasses cascades/callbacks. Managed entities stay managed with the
    /// values they had, as JPA's executeUpdate leaves the persistence context; a
    /// repository method asks for a clear with `@Modifying(clearAutomatically = true)`.
    ///
    /// The rows a statement changes in a `@Synced` entity are read first, whole, and
    /// held until the commit: change very many of them in several transactions.
    @Override
    public int executeUpdate() {
        if (!plan.mutation) {
            throw new IllegalStateException("Not a bulk mutation");
        }
        if (limit >= 0 || offset > 0) {
            throw new IllegalArgumentException("Bulk mutation pagination is not supported");
        }
        if (!session.observesRows(plan.target)) {
            Bound bound = arguments();
            session.requireTransaction();
            session.flush();
            return session.write(bound.sql, bound.args);
        }
        // Both statements have to find the same rows: one reading of the clock,
        // and of a collection that may only be read once.
        Map<String, Object> given = new LinkedHashMap<String, Object>(parameters);
        Bound bound;
        Bound affected;
        try {
            for (Map.Entry<String, Object> parameter : parameters.entrySet()) {
                if (parameter.getValue() instanceof Iterable
                        && !(parameter.getValue() instanceof java.util.Collection)) {
                    List<Object> items = new ArrayList<Object>();
                    for (Object item : (Iterable) parameter.getValue()) {
                        items.add(item);
                    }
                    parameter.setValue(items);
                }
            }
            long now = System.currentTimeMillis();
            bound = arguments(plan.keyed == null ? plan.sql : plan.keyed, now);
            affected = arguments(plan.affected, now);
        } finally {
            // The next execution asks the caller's own object again.
            parameters.putAll(given);
        }
        session.requireTransaction();
        session.flush();
        if (plan.keyed != null) {
            return session.writeNotedByKey(plan.target, affected.sql, affected.args, bound.sql, bound.args,
                    plan.targetAlias, plan.readsTarget);
        }
        return session.writeNoted(plan.target, affected.sql, affected.args, bound.sql, bound.args);
    }
    private static final class Bound {
        final String sql;
        final Object[] args;
        Bound(String sql, Object[] args) {
            this.sql = sql;
            this.args = args;
        }
    }
    private Bound arguments() {
        return arguments(plan.sql, System.currentTimeMillis());
    }

    private Bound arguments(String template, long now) {
        if (template == null) {
            throw new IllegalStateException("Query has no SQL plan");
        }
        List<Object> values = new ArrayList<Object>();
        clockMillis = now;
        // SQL Server matches a GROUP BY term against the SELECT list by its
        // text, and @p1 and @p2 are different text even when equal; a named
        // parameter repeated there reuses the first occurrence's @p name.
        Map<String, Integer> reused = session.sqlServer() ? new LinkedHashMap<String, Integer>() : null;
        // Oracle matches the same way, but positional binds cannot share a
        // name, so a value repeated in a GROUP BY statement is written into
        // the text as a literal at every occurrence (numbers and strings only).
        Map<String, Integer> repeated = session.oracle() && template.indexOf(" GROUP BY ") >= 0
                ? repeatedValues(template) : null;
        // Render each occurrence separately: dialect ordering and checked
        // arithmetic can repeat expressions containing the same bound value.
        StringBuilder statement = new StringBuilder();
        int position = 0;
        int start;
        while ((start = template.indexOf("/*cn1-bind-", position)) >= 0) {
            statement.append(template.substring(position, start));
            int end = template.indexOf("*/?", start);
            int index = Integer.parseInt(template.substring(start + 11, end));
            Object binding = plan.bindings.get(index);
            position = end + 3;
            statement.append("?");
            if (binding instanceof LiteralBinding && ((LiteralBinding) binding).value == null
                    && ((LiteralBinding) binding).clock == 0 && ((LiteralBinding) binding).query == null) {
                // Keep untyped, unmapped NULL valid in COUNT(NULL) and similar SQL.
                statement.setLength(statement.length() - 1);
                statement.append("NULL");
            } else if (binding instanceof NullTest) {
                NullTest test = (NullTest) binding;
                if (!parameters.containsKey(test.name)) {
                    throw new IllegalArgumentException("Unbound named parameter: " + test.name);
                }
                boolean isNull = parameters.get(test.name) == null;
                values.add(Long.valueOf(isNull != test.not ? 1 : 0));
            } else if (binding instanceof LikeBinding) {
                LikeBinding like = (LikeBinding) binding;
                Object pattern = boundValue(like.pattern);
                Object escape = like.escaped ? boundValue(like.escape) : null;
                if (pattern != null && !(pattern instanceof String)
                        || like.escaped && (!(escape instanceof String) || ((String) escape).length() != 1)) {
                    throw new IllegalArgumentException("LIKE requires a string pattern and a one-character ESCAPE");
                }
                values.add(session.likePattern((String) pattern, (String) escape));
            } else if (binding instanceof Parameter) {
                Parameter parameter = (Parameter) binding;
                if (!parameters.containsKey(parameter.name)) {
                    throw new IllegalArgumentException("Unbound named parameter: " + parameter.name);
                }
                Object value = parameters.get(parameter.name);
                if (parameter.marker != null) {
                    Iterable collection;
                    if (value instanceof Object[]) {
                        collection = java.util.Arrays.asList((Object[]) value);
                    } else if (value instanceof Iterable) {
                        collection = (Iterable) value;
                    } else {
                        throw new IllegalArgumentException(
                                "IN parameter requires an iterable or Object[]: " + parameter.name);
                    }
                    int count = 0;
                    for (Object item : collection) {
                        values.add(parameter.convert(item));
                        SessionImpl.checkParameterCount(values.size());
                        count++;
                    }
                    statement.setLength(statement.length() - 1);
                    // Oracle before 23ai has no SELECT without FROM.
                    statement.append(count == 0 ? (session.oracle() ? "SELECT NULL FROM DUAL WHERE 1=0" : "SELECT NULL WHERE 1=0")
                            : SessionImpl.placeholders(count));
                } else {
                    if (value instanceof Iterable || value instanceof Object[]) {
                        throw new IllegalArgumentException("Collection parameter requires IN: " + parameter.name);
                    }
                    Object converted = parameter.convert(value);
                    String literal = repeated == null || converted == null ? null
                            : oracleLiteral(repeated, ":" + parameter.name + ":" + converted.getClass().getName() + ":" + converted, converted);
                    if (literal != null) {
                        statement.setLength(statement.length() - 1);
                        statement.append(literal);
                        continue;
                    }
                    // Each occurrence converts for its own context, so only an
                    // occurrence that converts to the same value shares a name.
                    String key = reused == null || converted == null ? null
                            : ":" + parameter.name + ":" + converted.getClass().getName() + ":" + converted;
                    Integer slot = key == null ? null : reused.get(key);
                    if (slot != null) {
                        statement.setLength(statement.length() - 1);
                        statement.append("@p").append(slot.intValue());
                        continue;
                    }
                    values.add(converted);
                    if (key != null) {
                        reused.put(key, Integer.valueOf(values.size()));
                    }
                }
            } else {
                Object value = boundValue(binding);
                // An equal literal repeated is reused the same way, by value.
                String key = reused != null && binding instanceof LiteralBinding && value != null
                        ? "'" + value.getClass().getName() + ":" + value : null;
                Integer slot = key == null ? null : reused.get(key);
                if (slot != null) {
                    statement.setLength(statement.length() - 1);
                    statement.append("@p").append(slot.intValue());
                    continue;
                }
                String literal = repeated != null && binding instanceof LiteralBinding && value != null
                        ? oracleLiteral(repeated, "'" + value.getClass().getName() + ":" + value, value) : null;
                if (literal != null) {
                    statement.setLength(statement.length() - 1);
                    statement.append(literal);
                    continue;
                }
                values.add(value);
                if (key != null) {
                    reused.put(key, Integer.valueOf(values.size()));
                }
            }
        }
        SessionImpl.checkParameterCount(values.size());
        statement.append(template.substring(position));
        return new Bound(statement.toString(), values.toArray());
    }
    /// The clock CURRENT_* reads, taken once per rendering of the statement.
    private long clockMillis;
    /// How often each plain parameter or literal value occurs in `template`,
    /// keyed as [#arguments()] keys them -- for values that occur inside the
    /// GROUP BY clause only. A value repeated elsewhere (the null-aware text
    /// comparison writes each parameter twice) keeps its bind.
    private Map<String, Integer> repeatedValues(String template) {
        Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        java.util.Set<String> grouped = new java.util.HashSet<String>();
        int groupStart = template.lastIndexOf(" GROUP BY ");
        int groupEnd = template.length();
        for (String next : new String[]{" HAVING ", " ORDER BY ", " OFFSET ", " FETCH FIRST "}) {
            int at = template.indexOf(next, groupStart);
            if (at >= 0 && at < groupEnd) {
                groupEnd = at;
            }
        }
        int position = 0;
        int start;
        while ((start = template.indexOf("/*cn1-bind-", position)) >= 0) {
            int end = template.indexOf("*/?", start);
            position = end + 3;
            Object binding = plan.bindings.get(Integer.parseInt(template.substring(start + 11, end)));
            String key = null;
            if (binding instanceof Parameter && ((Parameter) binding).marker == null
                    && parameters.containsKey(((Parameter) binding).name)) {
                Parameter parameter = (Parameter) binding;
                Object converted = parameter.convert(parameters.get(parameter.name));
                key = converted == null ? null
                        : ":" + parameter.name + ":" + converted.getClass().getName() + ":" + converted;
            } else if (binding instanceof LiteralBinding) {
                Object value = boundValue(binding);
                key = value == null ? null : "'" + value.getClass().getName() + ":" + value;
            }
            if (key != null && start > groupStart && start < groupEnd) {
                grouped.add(key);
            }
            if (key != null) {
                Integer count = counts.get(key);
                counts.put(key, Integer.valueOf(count == null ? 1 : count.intValue() + 1));
            }
        }
        counts.keySet().retainAll(grouped);
        return counts;
    }
    /// `value` as Oracle literal text when it occurs more than once, else null.
    /// Integral numbers and strings only; a string doubles its quotes, which is
    /// the whole of Oracle's literal escaping.
    private static String oracleLiteral(Map<String, Integer> repeated, String key, Object value) {
        Integer count = repeated.get(key);
        if (count == null || count.intValue() < 2) {
            return null;
        }
        if (value instanceof Long || value instanceof Integer || value instanceof Short || value instanceof Byte) {
            return "(" + value + ")";
        }
        // A literal is capped at 4000 bytes (ORA-01704); a longer value keeps
        // its bind, and Oracle then refuses the grouping by name.
        if (value instanceof String && ((String) value).length() <= 1000 && ((String) value).indexOf('\0') < 0) {
            String text = (String) value;
            StringBuilder quoted = new StringBuilder(text.length() + 3).append("N'");
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                quoted.append(c);
                if (c == '\'') {
                    quoted.append('\'');
                }
            }
            return quoted.append('\'').toString();
        }
        return null;
    }
    private Object boundValue(Object binding) {
        if (binding instanceof LiteralBinding) {
            return ((LiteralBinding) binding).convert(clockMillis);
        }
        if (!(binding instanceof Parameter)) {
            return binding;
        }
        Parameter parameter = (Parameter) binding;
        if (!parameters.containsKey(parameter.name)) {
            throw new IllegalArgumentException("Unbound named parameter: " + parameter.name);
        }
        return parameter.convert(parameters.get(parameter.name));
    }
    private static final class LiteralBinding {
        static final int DATE = 1;
        static final int TIMESTAMP = 3;
        final Object value;
        QueryImpl query;
        String field;
        /// Nonzero for CURRENT_DATE/TIME/TIMESTAMP, read at each execution.
        int clock;
        LiteralBinding(Object value) {
            this.value = value;
        }
        Object convert(long clockMillis) {
            Object bound = clock == 0 ? value : now(clockMillis);
            return query == null ? Values.storage(bound) : query.parameter(field, bound);
        }
        /// The clock in the Java type of the field it is compared with, which
        /// is what that field's converter accepts: a java.time type by its
        /// mapping, otherwise a Date (a `@Temporal` field, or a long of epoch
        /// milliseconds once Values.storage has unwrapped it). Every form is
        /// derived from ONE reading per execution, so two occurrences in a
        /// statement never see different instants, and in UTC, the zone every
        /// temporal converter here stores in.
        private Object now(long millis) {
            String mapping = query == null ? "" : query.mapping(field);
            String type = mapping.substring(mapping.lastIndexOf(':') + 1);
            long day = 86400000L;
            long days = millis >= 0 ? millis / day : (millis - day + 1) / day;
            long ofDay = millis - days * day;
            if ("java.time.LocalDate".equals(type)) {
                return java.time.LocalDate.ofEpochDay(days);
            }
            if ("java.time.LocalDateTime".equals(type)) {
                return java.time.LocalDateTime.of(java.time.LocalDate.ofEpochDay(days),
                        java.time.LocalTime.ofNanoOfDay(clock == DATE ? 0 : ofDay * 1000000L));
            }
            long at = clock == DATE ? days * day : millis;
            if ("java.time.Instant".equals(type)) {
                return java.time.Instant.ofEpochMilli(at);
            }
            return new java.util.Date(at);
        }
    }
    /// `:name IS [NOT] NULL`, answered from the bound value; see compare().
    private static final class NullTest {
        final String name;
        final boolean not;
        NullTest(String name, boolean not) {
            this.name = name;
            this.not = not;
        }
    }
    private static final class LikeBinding {
        final Object pattern;
        final Object escape;
        final boolean escaped;
        LikeBinding(Object pattern, Object escape, boolean escaped) {
            this.pattern = pattern;
            this.escape = escape;
            this.escaped = escaped;
        }
        boolean uses(String name) {
            return pattern instanceof Parameter && ((Parameter) pattern).name.equals(name)
                    || escape instanceof Parameter && ((Parameter) escape).name.equals(name);
        }
    }
    private static final class Parameter {
        final String name;
        String marker;
        QueryImpl query;
        String field;
        boolean nonNull;
        boolean numeric;
        boolean integral;
        boolean integralAssignment;
        boolean logical;
        int expectedKind = -1;
        Parameter(String name) {
            this.name = name;
        }
        Object convert(Object value) {
            Object converted = query == null ? Values.storage(value) : query.parameter(field, value);
            boolean mappedBoolean = query != null && query.mapping(field).startsWith("converter:")
                    && (Long.valueOf(0).equals(converted) || Long.valueOf(1).equals(converted));
            if (converted != null && (logical || expectedKind == Attribute.BOOLEAN)
                    && !(value instanceof Boolean) && !mappedBoolean) {
                throw new IllegalArgumentException("Logical parameter requires a Boolean: " + name);
            }
            Values.requireStorageKind(converted, expectedKind);
            if (query != null && !numeric && !integralAssignment) {
                query.requireIntegralRange(field, converted);
            }
            if (converted != null && integralAssignment && !(converted instanceof Byte
                    || converted instanceof Short || converted instanceof Integer || converted instanceof Long)) {
                throw new IllegalArgumentException("Integral assignment requires an integral stored value: " + name);
            }
            if (converted != null && numeric) {
                if (!(value instanceof Number) || !(converted instanceof Number) || integral && !(converted instanceof Byte
                        || converted instanceof Short || converted instanceof Integer || converted instanceof Long)) {
                    throw new IllegalArgumentException("Arithmetic parameter requires "
                            + (integral ? "an integral" : "a numeric") + " value: " + name);
                }
            }
            if (nonNull && converted == null) {
                throw new IllegalArgumentException("Null parameter for a required subtype or primitive attribute: " + name);
            }
            return converted;
        }
    }
    private static final class Alias {
        final QueryImpl query;
        final String path;
        Alias(QueryImpl query, String path) {
            this.query = query;
            this.path = path;
        }
        String field(String field) {
            return path.length() == 0 ? field : path + "." + field;
        }
    }
    private static final class Expr {
        String sql;
        int kind;
        final EntityModel entity;
        QueryImpl query;
        String field;
        Parameter parameter;
        final List<Expr> children = new ArrayList<Expr>();
        List<Expr> resultBranches;
        boolean literal;
        boolean aggregate;
        boolean numericOperands;
        boolean association;
        boolean predicate;
        boolean nonNull;
        boolean nullPreserving;
        boolean coalesce;
        Expr scalarProjection;
        QueryImpl projectionQuery;
        /// A scalar subquery whose projection carries a field mapping.
        boolean subqueryMapping;
        String projectionField;
        Object literalValue;
        LiteralBinding literalBinding;
        /// A `@Temporal` column: text to bind and read, a date to the database.
        /// See Attribute#sqlKind.
        boolean temporal;
        Expr(String sql, int kind) {
            this(sql, kind, null);
        }
        Expr(String sql, int kind, EntityModel entity) {
            this.sql = sql;
            this.kind = kind;
            this.entity = entity;
        }
    }
    private static final class Plan {
        List<Expr> projections = new ArrayList<Expr>();
        final List<Expr> correlations;
        String sql;
        int[] kinds = new int[0];
        EntityModel entity;
        boolean mutation;
        /// What a bulk mutation writes to, and the SELECT of the rows it hits,
        /// for an entity whose writes are recorded.
        EntityModel target;
        String affected;
        /// The mutation without its WHERE, when that one asks other tables: their
        /// rows are not locked, so it may answer differently the second time. Null
        /// for any other statement.
        String keyed;
        String targetAlias;
        /// Whether the values of an UPDATE are read from the table it changes.
        boolean readsTarget;
        boolean singleRow;
        boolean guaranteedRow;
        final List<Object> bindings;
        final List<String> fetches = new ArrayList<String>();
        Plan(List<Object> bindings, List<Expr> correlations) {
            this.bindings = bindings;
            this.correlations = correlations;
        }
    }
    private static final class Parser {
        final SessionImpl session;
        final List<String> tokens;
        final List<Object> bindings;
        final Map<String, Alias> aliases;
        int position;
        /// The query this one is nested in, or null.
        final Parser outer;
        /// Whether what is read may name a column of this query's that the query
        /// does not: WHERE, ON and what is aggregated always, the rest unless the
        /// query groups its rows.
        boolean rows;
        QueryImpl root;
        final List<Expr> correlations = new ArrayList<Expr>();
        String rootName;
        String mutationTable;
        Parser(SessionImpl session, List<String> tokens, List<Object> bindings, Parser outer) {
            this.outer = outer;
            this.session = session;
            this.tokens = tokens;
            this.bindings = bindings;
            this.aliases = outer == null ? new LinkedHashMap<String, Alias>()
                    : new LinkedHashMap<String, Alias>(outer.aliases);
            this.rows = !grouping();
        }
        private boolean grouping() {
            int depth = 0;
            for (String token : tokens) {
                if ("(".equals(token)) {
                    depth++;
                } else if (")".equals(token)) {
                    depth--;
                } else if (depth == 0 && ("GROUP".equalsIgnoreCase(token) || "HAVING".equalsIgnoreCase(token))) {
                    return true;
                }
            }
            return false;
        }
        /// `rows` of the query `query` belongs to, which can be one around this.
        private boolean rowsOf(QueryImpl query) {
            Parser owner = this;
            while (owner.outer != null && owner.outer.knows(query)) {
                owner = owner.outer;
            }
            return owner.rows;
        }
        private boolean knows(QueryImpl query) {
            for (Alias alias : aliases.values()) {
                if (SessionImpl.sameInstance(alias.query, query)) {
                    return true;
                }
            }
            return false;
        }
        Plan parse() {
            Plan plan = new Plan(bindings, correlations);
            if (take("UPDATE")) {
                plan.mutation = true;
                root(true);
                mutationTable = root.model.table();
                expect("SET");
                StringBuilder assignments = new StringBuilder();
                boolean[] assigned = new boolean[root.model.attributes().length];
                do {
                    if (assignments.length() > 0) {
                        assignments.append(", ");
                    }
                    String path = path();
                    String field = local(path);
                    if (field.indexOf('.') >= 0) {
                        throw error("Bulk assignment must target a root field");
                    }
                    int index = root.model.queryIndex(field);
                    if (assigned[index]) {
                        throw error("Duplicate bulk assignment target: " + field);
                    }
                    assigned[index] = true;
                    Attribute attribute = root.model.attributes()[index];
                    if (attribute.id || root.model.discriminatorIndex() == index) {
                        throw error("Bulk updates cannot change entity identifiers");
                    }
                    if (index == root.model.tenantIndex()) {
                        // The tenant filter limits which rows a bulk update hits,
                        // not what they are set to; assigning the column would move
                        // the current tenant's rows into another one.
                        throw error("Bulk updates cannot change the tenant column");
                    }
                    expect("=");
                    Expr value = rowExpression();
                    Expr target = new Expr(session.q(attribute.column), attribute.kind);
                    target.temporal = attribute.temporal != 0;
                    target.query = root;
                    target.field = field;
                    target.projectionQuery = root;
                    target.projectionField = field;
                    compatible(target, value);
                    if (attribute.kind == Attribute.INTEGER || attribute.kind == Attribute.BIGINT) {
                        requireIntegralAssignment(value);
                    }
                    validateAssignment(root.mapping(field), value);
                    bindType(target, value);
                    if (root.model.primitive(index) && !nonNullExpression(value, true, true)) {
                        throw error("Nullable bulk assignment to a primitive attribute requires a non-null fallback");
                    }
                    if (attribute.nullable && root.model.required(index)) {
                        requireNonNull(value);
                    }
                    // Oracle's NUMBER arithmetic never overflows 64 bits, and
                    // NUMBER(19) stores 9223372036854775808, so a BIGINT is
                    // range checked there too; elsewhere the arithmetic throws.
                    if (attribute.kind == Attribute.INTEGER
                            || attribute.kind == Attribute.BIGINT && attribute.temporal == 0 && session.oracle()) {
                        value.sql = session.checkedIntegralAssignment(value.sql,
                                root.model.minimumIntegralValue(index), root.model.maximumIntegralValue(index));
                    }
                    if (root.model.singlePrecision(index)) {
                        value.sql = session.checkedFloatAssignment(value.sql);
                    }
                    value.sql = session.checkedTextKeyAssignment(root.model, index, value.sql);
                    assignments.append(target.sql).append(" = ").append(value.sql);
                } while (take(","));
                String where = take("WHERE") ? " WHERE " + condition(rowExpression()) : "";
                String filter = session.discriminatorCondition(root.model, root.rootAlias);
                if (filter.length() > 0) {
                    where = where.length() == 0 ? " WHERE " + filter : where + " AND " + filter;
                }
                String update = session.updateTable(root.model.table(), root.rootAlias) + " SET " + assignments +
                                session.updateFrom(root.model.table(), root.rootAlias);
                plan.sql = update + where;
                String table = session.q(root.model.table());
                plan.readsTarget = assignments.indexOf("FROM " + table) >= 0
                        || assignments.indexOf("JOIN " + table) >= 0;
                affected(plan, update, where);
                refuseImplicitBulkJoins();
                return plan;
            }
            if (take("DELETE")) {
                plan.mutation = true;
                expect("FROM");
                root(true);
                mutationTable = root.model.table();
                String where = take("WHERE") ? " WHERE " + condition(rowExpression()) : "";
                String filter = session.discriminatorCondition(root.model, root.rootAlias);
                if (filter.length() > 0) {
                    where = where.length() == 0 ? " WHERE " + filter : where + " AND " + filter;
                }
                String delete = session.deleteFrom(root.model.table(), root.rootAlias);
                plan.sql = delete + where;
                affected(plan, delete, where);
                refuseImplicitBulkJoins();
                return plan;
            }
            int start = position;
            int from = -1;
            int depth = 0;
            for (int i = position; i < tokens.size(); i++) {
                String token = tokens.get(i);
                if ("(".equals(token)) {
                    depth++;
                } else if (")".equals(token)) {
                    depth--;
                }
                if (depth == 0 && "FROM".equalsIgnoreCase(token)) {
                    from = i;
                    break;
                }
            }
            if (from < 0) {
                throw error("SELECT requires FROM");
            }
            position = from + 1;
            root();
            // Entity joins: "FROM A a, B b" (a cross join filtered by WHERE) and
            // "JOIN B b ON <predicate>". Each extra entity is a QueryImpl of its
            // own with a distinct SQL alias, resolved exactly as a correlated
            // outer alias is. The ON predicates are parsed after the SELECT list
            // so their bindings follow the projection's, in SQL order.
            List<Object[]> entityJoins = new ArrayList<Object[]>();
            while (peek("JOIN") || peek("LEFT") || peek("INNER") || peek(",")) {
                if (take(",")) {
                    entityJoins.add(new Object[] {extraRoot(false), null, Boolean.FALSE});
                    continue;
                }
                boolean left = take("LEFT");
                if (left) {
                    take("OUTER");
                } else {
                    take("INNER");
                }
                expect("JOIN");
                if (!peek("FETCH") && session.hasModel(peekPath()) && aliases.get(peek()) == null) {
                    QueryImpl extra = extraRoot(left);
                    expect("ON");
                    int onStart = position;
                    int onDepth = 0;
                    while (position < tokens.size()) {
                        String t = peek();
                        if (onDepth == 0 && (clause(t) || "JOIN".equalsIgnoreCase(t) || "LEFT".equalsIgnoreCase(t)
                                || "INNER".equalsIgnoreCase(t) || ",".equals(t))) {
                            break;
                        }
                        if ("(".equals(t)) {
                            onDepth++;
                        } else if (")".equals(t)) {
                            onDepth--;
                        }
                        position++;
                    }
                    entityJoins.add(new Object[] {extra, Integer.valueOf(onStart), Boolean.valueOf(left)});
                    continue;
                }
                boolean fetch = take("FETCH");
                String joinPath = local(path());
                if (fetch) {
                    if (joinPath.indexOf('.') >= 0) {
                        throw error("Nested fetch paths are not supported");
                    }
                    root.model.queryRelationIndex(joinPath);
                    plan.fetches.add(joinPath);
                }
                if (fetch) {
                    root.fetchJoin(joinPath, left);
                } else if (left) {
                    root.leftJoin(joinPath);
                } else {
                    root.join(joinPath);
                }
                take("AS");
                if (identifier(peek()) && !clause(peek())) {
                    aliases.put(next(), new Alias(root, joinPath));
                }
            }
            int afterFrom = position;
            position = start; // NOPMD RestoreOutsideFinally - a query that does not parse is thrown away
            boolean distinct = false;
            List<Expr> selections = new ArrayList<Expr>();
            if (take("SELECT")) {
                distinct = take("DISTINCT");
                do {
                    selections.add(expression());
                } while (take(","));
                if (position != from) {
                    throw error("Unexpected SELECT expression");
                }
            } else if (position == from) {
                selections.add(new Expr(root.rootColumns(), Attribute.BIGINT, root.model));
            } else {
                throw error("Expected SELECT or FROM");
            }
            // ON conditions are parsed here, so their bindings follow the
            // projection's as the SQL text does; the sources themselves are
            // rendered only once WHERE, GROUP BY, HAVING and ORDER BY have
            // been parsed, because navigating a joined alias in any of them
            // adds a relationship join to that alias. Each such join follows
            // its root's ON condition: "JOIN B b ON c JOIN C b_j ON ..." is
            // valid on every engine, a join nested before the ON is not.
            String[] onConditions = new String[entityJoins.size()];
            for (int i = 0; i < onConditions.length; i++) {
                Object[] join = entityJoins.get(i);
                if (join[1] != null) {
                    position = ((Integer) join[1]).intValue();
                    String joinsBefore = joinsSoFar(entityJoins);
                    Expr on = rowCondition();
                    // A path in ON that needs a join would put that join after
                    // the ON naming it; only the key of a to-one (b.owner.id)
                    // and the joined roots' own columns can be read there.
                    if (!joinsBefore.equals(joinsSoFar(entityJoins))) {
                        throw error("ON may not navigate a relationship; compare its id or JOIN it");
                    }
                    if (hasAggregate(on)) {
                        throw error("Aggregate functions are not allowed in ON");
                    }
                    onConditions[i] = condition(on);
                }
            }
            position = afterFrom; // NOPMD RestoreOutsideFinally - a query that does not parse is thrown away
            Expr predicate = take("WHERE") ? rowCondition() : null;
            if (predicate != null && hasAggregate(predicate)) {
                throw error("Aggregate functions are not allowed in WHERE");
            }
            String where = predicate == null ? "" : " WHERE " + condition(predicate);
            List<Expr> groups = new ArrayList<Expr>();
            List<Expr> groupedExpressions = new ArrayList<Expr>(selections);
            String group = "";
            String having = "";
            String order = "";
            if (take("GROUP")) {
                expect("BY");
                StringBuilder terms = new StringBuilder();
                do {
                    Expr term = expression();
                    if (hasAggregate(term) || term.entity != null) {
                        throw error("GROUP BY requires scalar non-aggregate expressions");
                    }
                    groups.add(term);
                    if (terms.length() > 0) {
                        terms.append(", ");
                    }
                    // A SELECT position reuses that expression's binding positions
                    // on PostgreSQL, where separate equal-valued parameters differ.
                    StringBuilder selectedPositions = new StringBuilder();
                    for (int i = 0; i < selections.size(); i++) {
                        if (term.sql.indexOf("/*cn1-bind-") >= 0 && sameExpression(term, selections.get(i))) {
                            if (selectedPositions.length() > 0) {
                                selectedPositions.append(", ");
                            }
                            selectedPositions.append(i + 1);
                        }
                    }
                    // SQL Server and Oracle have no positions in GROUP BY; each is given the
                    // expression, whose parameters arguments() names alike.
                    terms.append(selectedPositions.length() == 0 || session.sqlServer() || session.oracle() ? term.sql
                            : selectedPositions.toString());
                } while (take(","));
                group = " GROUP BY " + terms;
            }
            if (take("HAVING")) {
                Expr term = expression();
                groupedExpressions.add(term);
                having = " HAVING " + condition(term);
            }
            if (take("ORDER")) {
                expect("BY");
                StringBuilder out = new StringBuilder();
                do {
                    if (out.length() > 0) {
                        out.append(", ");
                    }
                    int firstBinding = bindings.size();
                    Expr term = expression();
                    groupedExpressions.add(term);
                    List<Object> termBindings = new ArrayList<Object>(bindings.subList(firstBinding, bindings.size()));
                    if (distinct && (!termBindings.isEmpty() || !selected(term, selections))) {
                        throw error("DISTINCT ordering must use a selected expression");
                    }
                    boolean ascending = !take("DESC");
                    if (ascending) {
                        take("ASC");
                    }
                    String sorted = term.sql;
                    if (!termBindings.isEmpty() && term.kind != Attribute.TEXT
                            && session.ordersBySelectedPosition()) {
                        // As for GROUP BY: a selected expression carrying a
                        // parameter is named by its position, or PostgreSQL
                        // reads `group by floor(x / 3) order by floor(x / 3)`
                        // as ordering by an ungrouped column.
                        for (int i = 0; i < selections.size(); i++) {
                            if (sameExpression(term, selections.get(i))) {
                                sorted = String.valueOf(i + 1);
                                break;
                            }
                        }
                    }
                    // The column itself: NULLIF(x.id, 1) knows its column too, and
                    // is null where that never is.
                    boolean nonNull = term.query != null && term.field != null
                            && term.sql.equals(term.query.column(term.field)) && term.query.stored(term.field);
                    String rendered = session.orderBy(sorted, ascending, sqlKind(term), nonNull);
                    out.append(rendered);
                } while (take(","));
                order = " ORDER BY " + out;
            }
            boolean grouped = !groups.isEmpty() || having.length() > 0;
            for (Expr expr : groupedExpressions) {
                grouped |= hasAggregate(expr);
            }
            if (grouped) {
                for (Expr expr : groupedExpressions) {
                    validateGrouped(expr, groups);
                }
            }
            StringBuilder projection = new StringBuilder();
            List<Integer> kinds = new ArrayList<Integer>();
            for (Expr expr : selections) {
                if (projection.length() > 0) {
                    projection.append(", ");
                }
                // PostgreSQL requires the collated ORDER BY expression in a
                // DISTINCT projection, even when the underlying column is selected.
                projection.append(!distinct ? expr.sql : expr.entity != null ? root.rootColumns(true)
                        : session.orderValue(expr.sql, sqlKind(expr)));
                if (expr.entity != null) {
                    if (selections.size() != 1) {
                        throw error("Entity/scalar mixed projections are not supported");
                    }
                    plan.entity = expr.entity;
                    for (Attribute a : expr.entity.attributes()) {
                        kinds.add(Integer.valueOf(a.kind));
                    }
                } else {
                    if (expr.literalBinding != null && expr.literalBinding.clock != 0) {
                        // A clock takes its Java type from the field it is
                        // compared with; selected alone it has none, and would
                        // come back as raw epoch milliseconds.
                        throw error("CURRENT_DATE and CURRENT_TIMESTAMP cannot be selected; compare them with a field");
                    }
                    projection.append(" AS cn1_scalar_").append(kinds.size());
                    validateProjection(expr);
                    kinds.add(Integer.valueOf(expr.kind));
                }
            }
            if (!plan.fetches.isEmpty() && !SessionImpl.sameInstance(plan.entity, root.model)) {
                throw error("Fetch joins require the root entity projection");
            }
            if (groups.isEmpty()) {
                for (Expr expression : groupedExpressions) {
                    plan.singleRow |= hasRowAggregate(expression);
                }
            }
            plan.guaranteedRow = plan.singleRow && having.length() == 0;
            if (mutationTable != null && "mysql".equals(session.sqlDialect()) && root.readsTable(mutationTable)) {
                throw error("MySQL bulk subqueries cannot read the mutation target table");
            }
            plan.projections = selections;
            SessionImpl.checkParameterCount(bindings.size());
            plan.kinds = new int[kinds.size()];
            for (int i = 0; i < plan.kinds.length; i++) {
                plan.kinds[i] = kinds.get(i).intValue();
            }
            StringBuilder entitySources = new StringBuilder();
            for (int i = 0; i < onConditions.length; i++) {
                Object[] join = entityJoins.get(i);
                QueryImpl extra = (QueryImpl) join[0];
                if (onConditions[i] == null) {
                    entitySources.append(" CROSS JOIN ").append(extra.rootSource());
                } else {
                    entitySources.append(((Boolean) join[2]).booleanValue() ? " LEFT JOIN " : " JOIN ")
                            .append(extra.rootSource()).append(" ON ").append(onConditions[i]);
                }
                entitySources.append(extra.joinSources());
            }
            plan.sql = "SELECT " + (distinct ? "DISTINCT " : "") + projection + root.from() + entitySources +
                       where + group + having + order;
            return plan;
        }
        private String joinsSoFar(List<Object[]> entityJoins) {
            // The root's own joins precede every entity join, so ON may use them.
            StringBuilder result = new StringBuilder();
            for (Object[] join : entityJoins) {
                result.append('|').append(((QueryImpl) join[0]).joinSources());
            }
            return result.toString();
        }
        private void affected(Plan plan, String statement, String where) {
            plan.target = root.model;
            if (root.model.syncName() != null) {
                // The table itself, which can be locked: `where` has the tenant.
                plan.affected = "SELECT " + root.rootColumns() + " FROM " + session.q(root.model.table())
                        + ' ' + root.rootAlias + where;
                // On SQLite nobody else writes between the two.
                if (where.indexOf("SELECT ") >= 0 && !"sqlite".equals(session.sqlDialect())) {
                    plan.keyed = statement;
                    plan.targetAlias = root.rootAlias;
                }
            }
        }

        private void refuseImplicitBulkJoins() {
            if (root.from().indexOf(" JOIN ") >= 0) {
                throw error("Use a subquery for relationship predicates in bulk mutations");
            }
        }
        private void root() {
            root(false);
        }
        private String peekPath() {
            StringBuilder value = new StringBuilder();
            for (int i = position; i < tokens.size(); i += 2) {
                value.append(tokens.get(i));
                if (i + 1 >= tokens.size() || !".".equals(tokens.get(i + 1))) {
                    break;
                }
                value.append('.');
            }
            return value.toString();
        }
        private QueryImpl extraRoot(boolean left) {
            String entity = path();
            EntityModel model = session.model(entity);
            QueryImpl extra = new QueryImpl(session, model);
            extra.optional = left;
            take("AS");
            if (!identifier(peek()) || clause(peek())) {
                throw error("An entity join requires an alias");
            }
            String name = next();
            if (aliases.containsKey(name)) {
                throw error("Duplicate alias: " + name);
            }
            aliases.put(name, new Alias(extra, ""));
            return extra;
        }
        private void root(boolean mutation) {
            String entity = path();
            EntityModel model = session.model(entity);
            root = mutation ? session.queryForMutation(model) : session.query(model.type());
            take("AS");
            rootName = identifier(peek()) && !clause(peek()) ? next() : entity.substring(entity.lastIndexOf('.') + 1);
            aliases.put(rootName, new Alias(root, ""));
        }
        private Expr expression() { // NOPMD UnboundedRecursion - the query is written by the application
            return or();
        }
        private Expr or() {
            Expr left = and();
            while (take("OR")) {
                left = logical(left, "OR", and());
            }
            return left;
        }
        private Expr and() {
            Expr left = compare();
            while (take("AND")) {
                left = logical(left, "AND", compare());
            }
            return left;
        }
        private Expr compare() {
            if (take("NOT")) {
                Expr value = compare();
                return node("NOT (" + condition(value) + ")", Attribute.BOOLEAN, value);
            }
            if (take("EXISTS")) {
                expect("(");
                Plan nested = subquery();
                expect(")");
                return node("EXISTS (" + nested.sql + ")", Attribute.BOOLEAN,
                        nested.correlations.toArray(new Expr[nested.correlations.size()]));
            }
            Expr left = add();
            if (take("IS")) {
                if (left.kind < 0 && left.parameter != null && left.parameter.marker == null) {
                    // A bare parameter has no storage kind to type "? IS NULL"
                    // with -- PostgreSQL refuses an untyped parameter there -- but
                    // its value is known before the statement runs. So the test is
                    // answered then and bound as a 1 or a 0: the optional filter
                    // and null-safe compare-and-set idiom (issue 6310).
                    boolean not = take("NOT");
                    expect("NULL");
                    Expr flag = new Expr(session.numericOperand(bind(new NullTest(left.parameter.name, not)),
                            Attribute.BIGINT), Attribute.BIGINT);
                    return node("(" + flag.sql + " = 1)", Attribute.BOOLEAN, flag);
                }
                if (left.kind < 0) {
                    throw error("IS NULL requires a known operand storage kind");
                }
                boolean not = take("NOT");
                expect("NULL");
                if (left.projectionQuery != null
                        && left.projectionQuery.parameter(left.projectionField, null) != null) {
                    Expr mappedNull = literal(left.kind, null);
                    mappedNull.literalBinding.query = left.projectionQuery;
                    mappedNull.literalBinding.field = left.projectionField;
                    return node(left.sql + (not ? " <> " : " = ") + mappedNull.sql,
                            Attribute.BOOLEAN, left, mappedNull);
                }
                return node(left.sql + (not ? " IS NOT NULL" : " IS NULL"), Attribute.BOOLEAN, left);
            }
            boolean not = take("NOT");
            if (take("IN")) {
                boolean parens = take("(");
                String values;
                String each = null;
                List<Expr> operands = new ArrayList<Expr>();
                operands.add(left);
                if (peek() != null && peek().startsWith(":") &&
                        (!parens || position + 1 < tokens.size() && ")".equals(tokens.get(position + 1)))) {
                    if (left.kind < 0) {
                        throw error("IN parameter requires a known left operand storage kind");
                    }
                    Parameter parameter = new Parameter(next().substring(1));
                    // A scalar subquery binds through the projected field.
                    boolean projected = left.query == null && left.subqueryMapping;
                    parameter.query = projected ? left.projectionQuery : left.query;
                    parameter.field = projected ? left.projectionField : left.field;
                    parameter.expectedKind = left.kind;
                    parameter.marker = bind(parameter);
                    values = parameter.marker;
                } else {
                    if (!parens) {
                        throw error("Expected IN parameter or parenthesized values");
                    }
                    if (peek("SELECT") || peek("FROM")) {
                        Plan nested = subquery();
                        Expr projection = nested.projections.get(0);
                        compatible(left, projection);
                        // `:at IN (SELECT e.at ...)` binds through the projected
                        // field's converter, as a scalar subquery does.
                        if (projection.query == null && projection.projectionQuery != null) {
                            Expr mapping = new Expr(projection.sql, projection.kind);
                            mapping.query = projection.projectionQuery;
                            mapping.field = projection.projectionField;
                            projection = mapping;
                        }
                        bindType(projection, left);
                        values = nested.sql;
                        operands.addAll(nested.correlations);
                    } else {
                        StringBuilder list = new StringBuilder();
                        StringBuilder compared = new StringBuilder();
                        boolean texts = false;
                        do {
                            if (list.length() > 0) {
                                list.append(", ");
                                compared.append(" OR ");
                            }
                            Expr value = expression();
                            compatible(left, value);
                            bindType(left, value);
                            operands.add(value);
                            list.append(value.sql);
                            Expr text = session.oracle() ? oracleText(left, "=", value) : null;
                            texts |= text != null;
                            compared.append(text == null ? "(" + left.sql + " = " + value.sql + ")" : text.sql);
                        } while (take(","));
                        values = list.toString();
                        each = texts ? compared.toString() : null;
                    }
                }
                if (parens) {
                    expect(")");
                }
                return node(each != null ? (not ? "NOT (" : "(") + each + ")"
                                : left.sql + (not ? " NOT IN (" : " IN (") + values + ")", Attribute.BOOLEAN,
                        operands.toArray(new Expr[operands.size()]));
            }
            if (take("BETWEEN")) {
                Expr low = add();
                expect("AND");
                Expr high = add();
                compatible(left, low);
                compatible(left, high);
                bindType(left, low);
                bindType(left, high);
                // `:t BETWEEN e.from AND e.to` -- the bounds carry the mapping.
                bindType(low, left);
                bindType(high, left);
                return node(session.orderValue(left.sql, sqlKind(left, low.temporal || high.temporal))
                        + (not ? " NOT BETWEEN " : " BETWEEN ")
                        + "(" + session.orderValue(low.sql, sqlKind(low, left.temporal)) + ") AND ("
                        + session.orderValue(high.sql, sqlKind(high, left.temporal)) + ")",
                        Attribute.BOOLEAN, left, low, high);
            }
            if (take("LIKE")) {
                int firstBinding = bindings.size();
                Expr pattern = add();
                if (left.temporal || pattern.temporal) {
                    throw error("LIKE does not apply to a @Temporal field, which is a date column");
                }
                requireKind(left, Attribute.TEXT);
                requireKind(pattern, Attribute.TEXT);
                compatibleMappings(left, pattern);
                bindType(left, pattern);
                boolean escaped = take("ESCAPE");
                Expr escape = escaped ? add() : null;
                String sql;
                if ((pattern.parameter != null || pattern.literal)
                        && (!escaped || escape.parameter != null || escape.literal)) {
                    while (bindings.size() > firstBinding) {
                        bindings.remove(bindings.size() - 1);
                    }
                    String marker = bind(new LikeBinding(pattern.parameter == null ? pattern.literalBinding : pattern.parameter,
                            !escaped ? null : escape.parameter == null ? escape.literalBinding : escape.parameter, escaped));
                    sql = left.sql + session.likeOperator(escaped).replace("?", marker);
                } else {
                    if (escaped) {
                        throw error("LIKE with ESCAPE requires literal or parameter patterns and escapes");
                    }
                    sql = left.sql + session.likeOperator(false).replace("?", session.likeExpression(pattern.sql));
                }
                return escaped ? node(not ? "NOT (" + sql + ")" : sql, Attribute.BOOLEAN, left, pattern, escape)
                        : node(not ? "NOT (" + sql + ")" : sql, Attribute.BOOLEAN, left, pattern);
            }
            if (not) {
                throw error("Expected IN, LIKE or BETWEEN after NOT");
            }
            String op = peek();
            if ("=".equals(op) || "<>".equals(op) || "!=".equals(op) || ">".equals(op) || "<".equals(op) ||
                    ">=".equals(op) || "<=".equals(op)) {
                next();
                Expr right = add();
                compatible(left, right);
                bindType(left, right);
                bindType(right, left);
                if (left.kind == Attribute.BOOLEAN || right.kind == Attribute.BOOLEAN) {
                    return node("(" + comparable(left) + " " + op + " " + comparable(right) + ")", Attribute.BOOLEAN, left, right);
                }
                if (numericKind(left.kind) && numericKind(right.kind)
                        && (left.kind == Attribute.REAL || right.kind == Attribute.REAL)) {
                    return node("(" + session.numericOperand(left.sql, Attribute.REAL) + " " + op + " "
                            + session.numericOperand(right.sql, Attribute.REAL) + ")", Attribute.BOOLEAN, left, right);
                }
                if (">".equals(op) || "<".equals(op) || ">=".equals(op) || "<=".equals(op)) {
                    return node("(" + session.orderValue(left.sql, sqlKind(left, right.temporal)) + " " + op + " "
                            + session.orderValue(right.sql, sqlKind(right, left.temporal)) + ")", Attribute.BOOLEAN, left, right);
                }
                if (session.oracle()) {
                    Expr compared = oracleText(left, op, right);
                    if (compared != null) {
                        return compared;
                    }
                }
                return binary(left, op, right, Attribute.BOOLEAN);
            }
            return left;
        }
        /// `=` or `<>` on a text of Oracle's, which stores '' as NULL; null where a
        /// plain comparison answers as every engine does.
        private Expr oracleText(Expr left, String op, Expr right) {
            if (nullText(left) || nullText(right)) {
                return null;
            }
            boolean equal = "=".equals(op);
            boolean emptyRight = emptyText(right);
            if (emptyRight || emptyText(left)) {
                // `x <> ''` is never true and `x = ''` never matches there; the
                // empty string IS the null.
                Expr column = emptyRight ? left : right;
                String key = absentKey(column);
                // `k = k` is unknown, neither true nor false, where a LEFT JOIN
                // found no entity: so is a comparison with a text that is not there.
                return node("(" + column.sql + (equal ? " IS NULL" + (key == null ? "" : " AND " + key + " = " + key)
                        : " IS NOT NULL" + (key == null ? "" : " OR " + key + " <> " + key)) + ")",
                        Attribute.BOOLEAN, column);
            }
            if (left.entity != null || right.entity != null || left.temporal || right.temporal) {
                return null;
            }
            // The column first, whichever side it was written on. A parameter's
            // own kind is only known from the side it is compared with, so the
            // text side decides.
            boolean columnLeft = left.kind == Attribute.TEXT && !given(left)
                    && (!left.literal || given(right));
            Expr text = columnLeft ? left : right;
            Expr value = columnLeft ? right : left;
            boolean literal = value.literal && value.literalValue instanceof String;
            if (text.kind != Attribute.TEXT || text.literal && literal || !given(value) && !literal) {
                return null;
            }
            String l = text.sql;
            String r = value.sql;
            boolean empty = keepsEmpty(text);
            if (literal && !empty) {
                return null;
            }
            // A bound "" reaches Oracle as NULL too, so a text parameter compares
            // null-aware: "" matches the '' Oracle keeps as NULL. On Oracle a null
            // and an empty parameter are therefore the same value, as they are in
            // VARCHAR2 itself. Each repeated marker binds the same value again
            // (bind rendering handles every occurrence separately).
            String key = absentKey(text);
            String same = l + " = " + r + (empty ? found(text) : "");
            if (!literal) {
                same = "(" + same + " AND " + r + " IS NOT NULL) OR (" + l + " IS NULL AND " + r + " IS NULL"
                        + (key == null ? "" : " AND " + key + " = " + key) + ")";
            }
            // `<>` is the opposite of that, and unknown where it is.
            return node((equal ? "(" : "NOT (") + same + ")", Attribute.BOOLEAN, left, right);
        }
        /// Whether a NULL in the text can only be the '' Oracle stores so: that of a REQUIRED
        /// attribute. A nullable column's NULL may be a real null, which every engine leaves out
        /// of `<>`; there the row is left out.
        private boolean keepsEmpty(Expr text) {
            if (text.kind != Attribute.TEXT || text.temporal) {
                return false;
            }
            Expr column = rowColumn(text);
            return bare(text).nonNull || column != null && column.query.required(column.field);
        }
        /// Makes a comparison with a text that keeps '' false where the text is '', and leaves it
        /// unknown where a LEFT JOIN found no entity.
        private String found(Expr text) {
            String key = absentKey(text);
            return " AND (" + text.sql + " IS NOT NULL" + (key == null ? "" : " OR " + key + " <> " + key) + ")";
        }
        /// What a text is made from, without parentheses and functions that answer NULL for a NULL.
        private Expr bare(Expr e) {
            Expr from = e;
            while (from.kind == Attribute.TEXT && from.nullPreserving && from.children.size() == 1) {
                from = from.children.get(0);
            }
            return from;
        }
        /// Whether this is NULL as written, or a function of it: nothing is equal to that or differs from it.
        private boolean nullText(Expr e) {
            Expr from = bare(e);
            return from.literal && from.literalValue == null;
        }
        /// Whether the text comes with the query: a parameter, or a function of one or of a literal.
        private boolean given(Expr e) {
            Expr from = bare(e);
            return from.parameter != null || from.literal && !e.literal;
        }
        /// The column a text is made from, if its entity's key may be named here.
        private Expr rowColumn(Expr e) {
            Expr column = bare(e);
            return column.query != null && column.field != null && column.sql.equals(column.query.column(column.field))
                    && rowsOf(column.query) ? column : null;
        }
        private String absentKey(Expr e) {
            Expr column = rowColumn(e);
            return column == null ? null : column.query.absentKey(column.field);
        }
        /// Whether the literal is stored as '', which a converter of the attribute may change.
        private boolean emptyText(Expr e) {
            return e.literal && e.literalValue instanceof String && "".equals(e.literalBinding.convert(0));
        }
        private Expr add() {
            Expr left = multiply();
            while (peek("+") || peek("-")) {
                String op = next();
                Expr right = multiply();
                left = arithmetic(left, op, right);
            }
            return left;
        }
        private Expr multiply() {
            Expr left = primary();
            while (peek("*") || peek("/") || peek("%")) {
                String op = next();
                Expr right = primary();
                left = arithmetic(left, op, right);
            }
            return left;
        }
        private Expr caseExpression() {
            Expr operand = peek("WHEN") ? null : expression();
            List<Expr> conditions = new ArrayList<Expr>();
            List<Expr> branches = new ArrayList<Expr>();
            List<String> predicates = new ArrayList<String>();
            List<Expr> tests = new ArrayList<Expr>();
            do {
                expect("WHEN");
                tests.add(expression());
                expect("THEN");
                branches.add(expression());
            } while (peek("WHEN"));
            branches.add(take("ELSE") ? expression() : literal(-1, null));
            expect("END");
            if (operand != null) {
                List<Expr> comparisons = new ArrayList<Expr>(tests);
                comparisons.add(operand);
                Expr comparisonMapping = matchingMapping(comparisons, "CASE");
                if (comparisonMapping != null && comparisonMapping.projectionQuery != null) {
                    for (Expr comparison : comparisons) {
                        bindType(comparisonMapping, comparison);
                    }
                }
            }
            for (Expr test : tests) {
                if (operand != null) {
                    compatible(operand, test);
                    bindType(operand, test);
                    bindType(test, operand);
                    String left = operand.sql;
                    String right = test.sql;
                    if (operand.kind == Attribute.BOOLEAN || test.kind == Attribute.BOOLEAN) {
                        left = comparable(operand); right = comparable(test);
                    } else if (numericKind(operand.kind) && numericKind(test.kind)
                            && (operand.kind == Attribute.REAL || test.kind == Attribute.REAL)) {
                        left = session.numericOperand(left, Attribute.REAL);
                        right = session.numericOperand(right, Attribute.REAL);
                    }
                    Expr text = session.oracle() ? oracleText(operand, "=", test) : null;
                    test = text != null ? text : node("(" + left + " = " + right + ")", Attribute.BOOLEAN, operand, test);
                }
                predicates.add(condition(test));
                conditions.add(test);
            }
            int kind = commonKind(branches);
            if (kind < 0) {
                throw error("CASE needs at least one typed result branch");
            }
            Expr mapping = coalesceMapping(branches);
            StringBuilder sql = new StringBuilder("CASE");
            for (int i = 0; i < branches.size(); i++) {
                Expr branch = branches.get(i);
                requireKind(branch, kind);
                if (branch.entity != null || branch.association || branch.predicate) {
                    throw error("CASE result branches must be scalar values, not entities or predicates");
                }
                if (mapping != null && mapping.projectionQuery != null) {
                    bindType(mapping, branch);
                }
                sql.append(i < predicates.size() ? " WHEN " + predicates.get(i) + " THEN " : " ELSE ");
                // Explicit numeric casts give PostgreSQL the same branch promotion as SQLite.
                sql.append(numericKind(kind) ? session.numericOperand(branch.sql, kind) : branch.sql);
            }
            Expr result = new Expr(sql.append(" END").toString(), kind);
            result.resultBranches = branches;
            for (Expr branch : branches) {
                result.temporal |= branch.temporal;
            }
            result.children.addAll(conditions);
            result.children.addAll(branches);
            if (mapping != null && mapping.projectionQuery != null && kind == mapping.kind) {
                result.query = result.projectionQuery = mapping.projectionQuery;
                result.field = result.projectionField = mapping.projectionField;
            }
            return result;
        }
        private Expr primary() {
            if (take("CASE")) {
                return caseExpression();
            }
            if (take("-")) {
                String magnitude = peek();
                if (magnitude.length() > 0 && Character.isDigit(magnitude.charAt(0))
                        && magnitude.indexOf('.') < 0 && magnitude.indexOf('e') < 0 && magnitude.indexOf('E') < 0) {
                    // Parse the sign with the magnitude so Long.MIN_VALUE remains representable.
                    return literal(Attribute.BIGINT, Long.valueOf(Long.parseLong("-" + next())));
                }
                Expr value = primary();
                requireNumeric(value, value.kind != Attribute.REAL);
                Expr result = wrap(session.checkedArithmetic("-" + session.numericOperand(value.sql,
                        value.kind < 0 ? Attribute.BIGINT : value.kind), value.kind < 0 ? Attribute.BIGINT : value.kind), value);
                result.kind = value.kind < 0 ? Attribute.BIGINT : value.kind;
                result.projectionQuery = null;
                return result;
            }
            if (take("+")) {
                Expr value = primary();
                requireNumeric(value, value.kind != Attribute.REAL);
                Expr result = wrap(session.numericOperand(value.sql, value.kind < 0 ? Attribute.BIGINT : value.kind), value);
                result.kind = value.kind < 0 ? Attribute.BIGINT : value.kind;
                result.projectionQuery = null;
                return result;
            }
            if (take("(")) {
                if (peek("SELECT") || peek("FROM")) {
                    Plan nested = subquery();
                    expect(")");
                    if (!nested.singleRow) {
                        throw error("Scalar subqueries require an aggregate without GROUP BY");
                    }
                    Expr result = new Expr("(" + nested.sql + ")", nested.kinds[0]);
                    result.temporal = nested.projections.get(0).temporal;
                    result.children.addAll(nested.correlations);
                    if (nested.guaranteedRow) {
                        result.scalarProjection = nested.projections.get(0);
                    }
                    result.projectionQuery = nested.projections.get(0).projectionQuery;
                    result.projectionField = nested.projections.get(0).projectionField;
                    // A parameter compared with the subquery binds through the
                    // projected field's converter; see bindType.
                    result.subqueryMapping = result.projectionQuery != null;
                    return result;
                }
                Expr value = expression();
                expect(")");
                return wrap("(" + value.sql + ")", value);
            }
            String token = next();
            if (token.startsWith(":")) {
                Parameter parameter = new Parameter(token.substring(1));
                Expr result = new Expr(bind(parameter), -1);
                result.parameter = parameter;
                return result;
            }
            if (token.startsWith("'")) {
                String value = token.substring(1, token.length() - 1).replace("''", "'");
                return literal(Attribute.TEXT, value);
            }
            if ("NULL".equalsIgnoreCase(token)) {
                return literal(-1, null);
            }
            if ("CURRENT_DATE".equalsIgnoreCase(token)) {
                return clock(LiteralBinding.DATE);
            }
            if ("CURRENT_TIME".equalsIgnoreCase(token)) {
                // No mapped type stores a bare time of day (no LocalTime
                // converter, and a Date is an instant), so nothing could compare
                // with it meaningfully: refused rather than read as a timestamp.
                throw error("CURRENT_TIME is not supported: no entity field type holds a time of day");
            }
            if ("CURRENT_TIMESTAMP".equalsIgnoreCase(token)) {
                return clock(LiteralBinding.TIMESTAMP);
            }
            if ("TRUE".equalsIgnoreCase(token) || "FALSE".equalsIgnoreCase(token)) {
                return literal(Attribute.BOOLEAN, Boolean.valueOf("TRUE".equalsIgnoreCase(token)));
            }
            if (Character.isDigit(token.charAt(0))) {
                Object value = token.indexOf('.') >= 0 || token.indexOf('e') >= 0 || token.indexOf('E') >= 0
                                       ? (Object) Double.valueOf(token)
                                       : Long.valueOf(Long.parseLong(token));
                if (value instanceof Double) {
                    double number = ((Double) value).doubleValue();
                    if (Double.isInfinite(number)) {
                        throw error("Floating-point literal overflow");
                    }
                    if (number == 0.0) {
                        for (int i = 0; i < token.length() && token.charAt(i) != 'e' && token.charAt(i) != 'E'; i++) {
                            if (token.charAt(i) >= '1' && token.charAt(i) <= '9') {
                                throw error("Floating-point literal underflow");
                            }
                        }
                    }
                }
                int kind = value instanceof Double ? Attribute.REAL : Attribute.BIGINT;
                return literal(kind, value);
            }
            if (!identifier(token)) {
                throw error("Expected expression");
            }
            if (take("(")) {
                String function = upper(token);
                if ("CEIL".equals(function)) {
                    function = "CEILING";
                } else if ("SUBSTR".equals(function)) {
                    function = "SUBSTRING";
                }
                if ("SIZE".equals(function)) {
                    return size();
                }
                if (" CONCAT SUBSTRING LOCATE MOD FLOOR CEILING ROUND SQRT ".contains(" " + function + " ")) {
                    List<Expr> args = new ArrayList<Expr>();
                    do {
                        args.add(expression());
                    } while (take(","));
                    expect(")");
                    return scalarFunction(function, args);
                }
                if (!(" COUNT SUM AVG MIN MAX LOWER UPPER LENGTH ABS COALESCE NULLIF TRIM ".contains(
                            " " + function + " "))) {
                    throw error("Unsupported function: " + token);
                }
                boolean distinct = take("DISTINCT");
                List<Expr> args = new ArrayList<Expr>();
                boolean before = rows;
                rows |= " COUNT SUM AVG MIN MAX ".contains(" " + function + " ");
                if (take("*")) {
                    args.add(new Expr("*", Attribute.BIGINT));
                } else {
                    do {
                        args.add(expression());
                    } while (take(","));
                }
                rows = before; // NOPMD RestoreOutsideFinally - a query that does not parse is thrown away
                expect(")");
                validateFunction(function, args, distinct);
                StringBuilder sql = new StringBuilder(session.functionName(function)).append('(').append(distinct ? "DISTINCT " : "");
                for (Expr arg : args) {
                    if (sql.charAt(sql.length() - 1) != '(' && !(distinct && sql.toString().endsWith("DISTINCT "))) {
                        sql.append(", ");
                    }
                    if (arg.entity != null) {
                        if (!"COUNT".equals(function)) {
                            throw error("Entity argument requires COUNT");
                        }
                        if (distinct && arg.entity.idIndexes().length > 1) {
                            throw error("Use the query builder count() for distinct composite identities");
                        }
                        sql.append(arg.query.rootAlias)
                                .append('.')
                                .append(session.q(arg.entity.attributes()[arg.entity.idIndex()].column));
                    } else if (session.sqlServer() && arg.literal && arg.literalValue == null) {
                        // SQL Server refuses an untyped NULL as an aggregate's operand.
                        sql.append("CAST(").append(arg.sql).append(" AS INT)");
                    } else {
                        sql.append("AVG".equals(function) ? session.averageOperand(arg.sql, arg.kind) : arg.sql);
                    }
                }
                if ("NULLIF".equals(function)) {
                    compatibleMappings(args.get(0), args.get(1));
                }
                int kind = "COUNT".equals(function) || "LENGTH".equals(function) ? Attribute.BIGINT
                           : "LOWER".equals(function) || "UPPER".equals(function) || "TRIM".equals(function) ? Attribute.TEXT
                           : "SUM".equals(function) && args.get(0).kind != Attribute.REAL ? Attribute.BIGINT
                           : "AVG".equals(function) ? Attribute.REAL
                           : "COALESCE".equals(function) || "NULLIF".equals(function) && args.get(0).kind < 0
                                   ? commonKind(args) : args.get(0).kind;
                Expr result = new Expr(sql.append(')').toString(), kind);
                if ("SUM".equals(function) && kind == Attribute.BIGINT) {
                    result.sql = session.integralSum(result.sql);
                } else if ("AVG".equals(function)) {
                    result.sql = session.numericOperand(result.sql, Attribute.REAL);
                } else if ("LENGTH".equals(function)) {
                    result.sql = session.lengthResult(result.sql);
                }
                result.nonNull = "COUNT".equals(function);
                result.coalesce = "COALESCE".equals(function);
                result.nullPreserving = " LOWER UPPER LENGTH ABS TRIM ".contains(" " + function + " ");
                result.aggregate = " COUNT SUM AVG MIN MAX ".contains(" " + function + " ");
                result.numericOperands = " SUM AVG MIN MAX ABS COALESCE NULLIF ".contains(" " + function + " ");
                result.children.addAll(args);
                if (" MIN MAX COALESCE NULLIF ".contains(" " + function + " ")) {
                    for (Expr arg : args) {
                        result.association |= arg.association;
                        // The value is one of the operands, so a date stays a date.
                        result.temporal |= arg.temporal;
                    }
                }
                // These functions preserve their operands' domain representation.
                if ("COALESCE".equals(function)) {
                    Expr mapping = coalesceMapping(args);
                    if (mapping != null && mapping.projectionQuery != null) {
                        result.query = mapping.projectionQuery;
                        result.field = mapping.projectionField;
                        for (Expr arg : args) {
                            bindType(result, arg);
                        }
                    }
                } else if (" MIN MAX NULLIF ".contains(" " + function + " ")) {
                    for (Expr arg : args) {
                        if (arg.query != null) {
                            for (Expr other : args) {
                                bindType(arg, other);
                            }
                            result.query = arg.query;
                            result.field = arg.field;
                            break;
                        }
                    }
                }
                if (result.query != null && kind == result.query.kind(result.field)
                        && " MIN MAX COALESCE NULLIF ".contains(" " + function + " ")) {
                    result.projectionQuery = result.query;
                    result.projectionField = result.field;
                }
                return result;
            }
            StringBuilder path = new StringBuilder(token);
            while (take(".")) {
                path.append('.').append(word());
            }
            String full = path.toString();
            int dot = full.indexOf('.');
            Alias alias = aliases.get(dot < 0 ? full : full.substring(0, dot));
            if (alias == null) {
                throw error("Unknown alias: " + full);
            }
            if (dot < 0) {
                if (alias.path.length() > 0) {
                    throw error("Select a root entity or scalar fields");
                }
                Expr result = new Expr(alias.query.rootColumns(), Attribute.BIGINT, alias.query.model);
                result.query = alias.query;
                if (!SessionImpl.sameInstance(alias.query, root)) {
                    correlations.add(result);
                }
                return result;
            }
            String field = alias.field(full.substring(dot + 1));
            Expr result = new Expr(alias.query.column(field), alias.query.kind(field));
            result.temporal = alias.query.sqlKind(field) != alias.query.kind(field);
            result.query = alias.query;
            result.field = field;
            result.association = alias.query.association(field);
            result.nonNull = alias.query.nonNull(field);
            result.projectionQuery = result.query;
            result.projectionField = field;
            if (!SessionImpl.sameInstance(alias.query, root)) {
                correlations.add(result);
            }
            return result;
        }
        private String bind(Object value) {
            String marker = "/*cn1-bind-" + bindings.size() + "*/?";
            bindings.add(value);
            return marker;
        }
        private void validateProjection(Expr value) {
            if (value.kind < 0) {
                throw error("Scalar projection requires a known storage kind");
            }
            if (value.association) {
                throw error("Association-valued scalar projections are not supported; select an explicit target field");
            }
        }
        /// CONCAT, SUBSTRING, LOCATE, MOD, FLOOR, CEILING and ROUND (issue 6310):
        /// the JPQL string and numeric functions beyond the original set, plus
        /// the Hibernate FLOOR/CEILING/ROUND. Each is rendered per dialect by the
        /// session, because the three databases spell several of them
        /// differently -- MySQL's `||` is OR, SQLite has no LOCATE and, on the
        /// platform builds, no FLOOR or CEILING -- and must answer the same.
        private Expr scalarFunction(String function, List<Expr> args) {
            int size = args.size();
            for (Expr arg : args) {
                if (arg.entity != null) {
                    throw error("Entity argument requires COUNT");
                }
            }
            String[] sql = new String[size];
            for (int i = 0; i < size; i++) {
                sql[i] = args.get(i).sql;
            }
            Expr result;
            if ("CONCAT".equals(function)) {
                if (size < 2) {
                    throw error("Invalid argument count for CONCAT");
                }
                for (Expr arg : args) {
                    requireText(arg, function);
                }
                result = new Expr(session.concat(sql), Attribute.TEXT);
            } else if ("SUBSTRING".equals(function)) {
                if (size != 2 && size != 3) {
                    throw error("Invalid argument count for SUBSTRING");
                }
                requireText(args.get(0), function);
                for (int i = 1; i < size; i++) {
                    requireIntegral(args.get(i), function);
                }
                result = new Expr(session.substring(sql[0], sql[1], size == 3 ? sql[2] : null), Attribute.TEXT);
            } else if ("LOCATE".equals(function)) {
                if (size != 2 && size != 3) {
                    throw error("Invalid argument count for LOCATE");
                }
                requireText(args.get(0), function);
                requireText(args.get(1), function);
                if (size == 3) {
                    requireIntegral(args.get(2), function);
                }
                result = new Expr(session.locate(sql[0], sql[1], size == 3 ? sql[2] : null), Attribute.BIGINT);
            } else if ("MOD".equals(function)) {
                if (size != 2) {
                    throw error("Invalid argument count for MOD");
                }
                // The remainder operator under its JPQL name: integral operands,
                // and a zero divisor answers NULL on every dialect.
                return arithmetic(args.get(0), "%", args.get(1));
            } else if ("SQRT".equals(function)) {
                if (size != 1) {
                    throw error("Invalid argument count for SQRT");
                }
                Expr value = args.get(0);
                requireNumeric(value, false);
                if (value.kind < 0) {
                    requireKind(value, Attribute.REAL);
                }
                result = new Expr(session.squareRoot(session.numericOperand(value.sql, Attribute.REAL)),
                        Attribute.REAL);
                result.numericOperands = true;
            } else {
                boolean round = "ROUND".equals(function);
                if (round ? size != 1 && size != 2 : size != 1) {
                    throw error("Invalid argument count for " + function);
                }
                Expr value = args.get(0);
                requireNumeric(value, false);
                int digits = 0;
                if (size == 2) {
                    Expr places = args.get(1);
                    if (!places.literal || !(places.literalValue instanceof Long)) {
                        throw error("ROUND takes an integer literal number of decimal places");
                    }
                    long requested = ((Long) places.literalValue).longValue();
                    if (requested < 0 || requested > 15) {
                        throw error("ROUND takes between 0 and 15 decimal places");
                    }
                    digits = (int) requested;
                }
                if (value.kind == Attribute.INTEGER || value.kind == Attribute.BIGINT) {
                    // Already integral: integer division in JPQL truncates, so
                    // FLOOR(a / b) over integers is the quotient on every dialect,
                    // and MySQL's DIV keeps it integral rather than DECIMAL.
                    result = new Expr(value.sql, Attribute.BIGINT);
                } else {
                    // A parameter without a declared kind binds as a double here.
                    requireKind(value, Attribute.REAL);
                    result = new Expr(session.roundingFunction(function, session.numericOperand(value.sql,
                            Attribute.REAL), digits), Attribute.REAL);
                }
                result.numericOperands = true;
            }
            result.nullPreserving = true;
            result.children.addAll(args);
            return result;
        }
        private void requireText(Expr arg, String function) {
            requireKind(arg, Attribute.TEXT);
            if (arg.kind >= 0 && arg.temporal) {
                throw error("Invalid operand type for " + function);
            }
        }
        private void requireIntegral(Expr arg, String function) {
            if (arg.kind == Attribute.REAL) {
                throw error(function + " requires integral positions");
            }
            requireNumeric(arg, true);
            if (arg.kind < 0) {
                requireKind(arg, Attribute.BIGINT);
            }
        }
        private void validateFunction(String function, List<Expr> args, boolean distinct) {
            boolean aggregate = " COUNT SUM AVG MIN MAX ".contains(" " + function + " ");
            int size = args.size();
            if ("COALESCE".equals(function) ? size < 2 : size != ("NULLIF".equals(function) ? 2 : 1)) {
                throw error("Invalid argument count for " + function);
            }
            if (distinct && !aggregate) {
                throw error("DISTINCT requires an aggregate function");
            }
            boolean text = " LOWER UPPER LENGTH TRIM ".contains(" " + function + " ");
            boolean numeric = " SUM AVG ABS ".contains(" " + function + " ");
            for (Expr arg : args) {
                if (aggregate && hasAggregate(arg)) {
                    throw error("Nested aggregate functions are not supported");
                }
                if (text) {
                    requireKind(arg, Attribute.TEXT);
                }
                if (numeric) {
                    requireNumeric(arg, false);
                }
                if ("*".equals(arg.sql)) {
                    if (!"COUNT".equals(function) || distinct) {
                        throw error("Only COUNT(*) accepts a wildcard");
                    }
                } else if (arg.entity != null) {
                    if (!"COUNT".equals(function)) {
                        throw error("Entity argument requires COUNT");
                    }
                } else if (arg.kind >= 0) {
                    boolean number = arg.kind == Attribute.INTEGER || arg.kind == Attribute.BIGINT
                            || arg.kind == Attribute.REAL;
                    if (text && (arg.kind != Attribute.TEXT || arg.temporal) || numeric && !number) {
                        throw error("Invalid operand type for " + function);
                    }
                    if (("MIN".equals(function) || "MAX".equals(function))
                            && !number && arg.kind != Attribute.TEXT && arg.kind != Attribute.TIMESTAMP) {
                        throw error("Invalid ordered operand for " + function);
                    }
                }
            }
            if ("COALESCE".equals(function) || "NULLIF".equals(function)) {
                int kind = commonKind(args);
                if (kind >= 0) {
                    for (Expr arg : args) {
                        if (arg.kind < 0) {
                            requireKind(arg, kind);
                        }
                    }
                }
            }
        }
        /// `SIZE(alias.path)`, the opening parenthesis already taken.
        private Expr size() {
            StringBuilder path = new StringBuilder(word());
            while (take(".")) {
                path.append('.').append(word());
            }
            expect(")");
            String full = path.toString();
            int dot = full.indexOf('.');
            Alias alias = dot < 0 ? null : aliases.get(full.substring(0, dot));
            if (alias == null) {
                throw error("SIZE requires a collection path: " + full);
            }
            String sql;
            try {
                sql = alias.query.size(alias.field(full.substring(dot + 1)));
            } catch (IllegalArgumentException invalid) {
                IllegalArgumentException located = error(invalid.getMessage());
                located.initCause(invalid);
                throw located;
            }
            Expr result = new Expr(sql, Attribute.BIGINT);
            result.nonNull = true;
            return result;
        }
        /// CURRENT_DATE, CURRENT_TIME or CURRENT_TIMESTAMP: the clock read when
        /// the query runs, bound in the storage of whatever it is compared with
        /// (issue 6310). Bound rather than rendered as the database's own
        /// function because the three databases store a temporal field in
        /// three different forms here -- ISO text, epoch milliseconds, epoch
        /// days -- and only the field's converter knows which.
        private Expr clock(int which) {
            LiteralBinding binding = new LiteralBinding(null);
            binding.clock = which;
            Expr result = new Expr(bind(binding), -1);
            result.literalBinding = binding;
            result.nonNull = true;
            return result;
        }
        private Expr literal(int kind, Object value) {
            LiteralBinding binding = new LiteralBinding(value);
            String sql = bind(binding);
            if (numericKind(kind) || kind == Attribute.BOOLEAN) {
                sql = session.numericOperand(sql, kind == Attribute.BOOLEAN ? Attribute.BIGINT : kind);
            }
            Expr result = new Expr(sql, kind);
            result.literal = true;
            result.literalValue = value;
            result.literalBinding = binding;
            return result;
        }
        private Expr wrap(String sql, Expr value) {
            Expr result = new Expr(sql, value.kind, value.entity);
            result.temporal = value.temporal;
            result.children.add(value);
            result.nullPreserving = true;
            result.numericOperands = true;
            result.predicate = value.predicate;
            result.resultBranches = value.resultBranches;
            result.association = value.association;
            result.projectionQuery = value.projectionQuery;
            result.projectionField = value.projectionField;
            result.query = value.query;
            result.field = value.field;
            result.parameter = value.parameter;
            result.literal = value.literal;
            result.literalValue = value.literalValue;
            result.literalBinding = value.literalBinding;
            return result;
        }
        private int commonKind(List<Expr> args) {
            int kind = -1;
            for (Expr arg : args) {
                if (arg.kind < 0) {
                    continue;
                }
                if (kind < 0) {
                    kind = arg.kind;
                } else if (kind != arg.kind) {
                    boolean numeric = (kind == Attribute.INTEGER || kind == Attribute.BIGINT || kind == Attribute.REAL)
                            && (arg.kind == Attribute.INTEGER || arg.kind == Attribute.BIGINT || arg.kind == Attribute.REAL);
                    if (!numeric) {
                        throw error("Function operands need compatible storage types");
                    }
                    kind = kind == Attribute.REAL || arg.kind == Attribute.REAL ? Attribute.REAL : Attribute.BIGINT;
                }
            }
            return kind;
        }
        private boolean nonNullExpression(Expr value, boolean allowParameters, boolean enforce) {
            if (value.scalarProjection != null) {
                return nonNullExpression(value.scalarProjection, allowParameters, enforce);
            }
            if (value.parameter != null) {
                if (allowParameters && enforce) {
                    value.parameter.nonNull = true;
                }
                return allowParameters || value.parameter.nonNull;
            }
            if (value.literal) {
                return value.literalBinding.convert(0L) != null;
            }
            if (value.nonNull) {
                return true;
            }
            if (value.resultBranches != null) {
                for (Expr branch : value.resultBranches) {
                    if (!nonNullExpression(branch, allowParameters, enforce)) {
                        return false;
                    }
                }
                return true;
            }
            if (value.coalesce) {
                // Prefer an unconditional fallback so earlier nullable parameters
                // remain usable when a later operand already guarantees a value.
                for (Expr child : value.children) {
                    if (nonNullExpression(child, false, false)) {
                        return true;
                    }
                }
                for (Expr child : value.children) {
                    if (nonNullExpression(child, allowParameters, false)) {
                        return nonNullExpression(child, allowParameters, enforce);
                    }
                }
            } else if (value.nullPreserving) {
                for (Expr child : value.children) {
                    if (!nonNullExpression(child, allowParameters, enforce)) {
                        return false;
                    }
                }
                return !value.children.isEmpty();
            }
            return false;
        }
        private void requireNonNull(Expr value) {
            if (value.parameter != null) {
                value.parameter.nonNull = true;
            } else if (value.literalBinding != null && value.literalBinding.clock != 0) {
                // CURRENT_DATE / CURRENT_TIMESTAMP: never null.
                return;
            } else if (!value.literal || value.literalBinding.convert(0L) == null) {
                throw error("Bulk assignment to a required subtype attribute needs a non-null literal or parameter");
            }
        }
        private boolean selected(Expr term, List<Expr> selections) {
            for (Expr selection : selections) {
                if (selection.entity == null && selection.sql.equals(term.sql)) {
                    return true;
                }
                if (selection.entity != null && SessionImpl.sameInstance(term.query, root) && term.field != null
                        && term.sql.equals(root.column(term.field))) {
                    for (Attribute attribute : root.model.attributes()) {
                        if (attribute.field.equals(term.field)) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }
        private Expr coalesceMapping(List<Expr> args) {
            return matchingMapping(args, "COALESCE");
        }
        private Expr matchingMapping(List<Expr> args, String operator) {
            Expr selected = null;
            String mapping = null;
            for (Expr arg : args) {
                if (arg.literal || arg.parameter != null || arg.literalBinding != null) {
                    continue;
                }
                String current = arg.projectionQuery == null ? ""
                        : arg.projectionQuery.mapping(arg.projectionField);
                if (mapping != null && !mapping.equals(current)) {
                    throw error(operator + " operands require matching domain and converter mappings");
                }
                if (selected == null) {
                    selected = arg;
                    mapping = current;
                }
            }
            return selected;
        }
        private void requireIntegralAssignment(Expr value) {
            if (value.kind == Attribute.REAL) {
                throw error("REAL expressions cannot be assigned to integral attributes");
            }
            if (value.parameter != null) {
                value.parameter.integralAssignment = true;
            }
            if (value.kind < 0 || value.numericOperands || value.resultBranches != null) {
                for (Expr child : value.resultBranches == null ? value.children : value.resultBranches) {
                    requireIntegralAssignment(child);
                }
            }
        }
        private void validateAssignment(String mapping, Expr value) {
            if (value.query != null && value.field != null && !mapping.equals(value.query.mapping(value.field))) {
                throw error("Bulk assignment requires matching domain and converter mappings");
            }
            if (value.projectionQuery != null
                    && !mapping.equals(value.projectionQuery.mapping(value.projectionField))) {
                throw error("Bulk assignment requires matching domain and converter mappings");
            }
            for (Expr child : value.resultBranches == null ? value.children : value.resultBranches) {
                validateAssignment(mapping, child);
            }
        }
        private void bindType(Expr attribute, Expr value) {
            if (attribute.query == null) {
                if (attribute.subqueryMapping) {
                    Expr mapping = new Expr(attribute.sql, attribute.kind);
                    mapping.query = attribute.projectionQuery;
                    mapping.field = attribute.projectionField;
                    bindType(mapping, value);
                }
                return;
            }
            if (value.literalBinding != null && value.literalBinding.query == null) {
                value.literalBinding.query = attribute.query;
                value.literalBinding.field = attribute.field;
            }
            if (value.parameter != null && value.parameter.query == null) {
                value.parameter.query = attribute.query;
                value.parameter.field = attribute.field;
            }
            for (Expr child : value.resultBranches == null ? value.children : value.resultBranches) {
                bindType(attribute, child);
            }
        }
        private Plan subquery() {
            int start = position;
            int depth = 0;
            while (position < tokens.size()) {
                if (peek(")") && depth == 0) {
                    break;
                }
                if (peek("(")) {
                    depth++;
                } else if (peek(")")) {
                    depth--;
                }
                position++;
            }
            Parser nested =
                    new Parser(session, new ArrayList<String>(tokens.subList(start, position)), bindings, this);
            nested.mutationTable = mutationTable;
            Plan plan = nested.parse();
            for (Expr dependency : plan.correlations) {
                if (!SessionImpl.sameInstance(dependency.query, root)) {
                    correlations.add(dependency);
                }
            }
            nested.end();
            if (plan.mutation || plan.entity != null || plan.kinds.length != 1) {
                throw error("Subquery requires a single scalar projection");
            }
            return plan;
        }
        private String local(String path) {
            int dot = path.indexOf('.');
            Alias alias = aliases.get(dot < 0 ? path : path.substring(0, dot));
            if (alias == null || !SessionImpl.sameInstance(alias.query, root) || dot < 0) {
                throw error("Expected a root relationship or attribute path");
            }
            return alias.field(path.substring(dot + 1));
        }
        private String path() {
            StringBuilder value = new StringBuilder(word());
            while (take(".")) {
                value.append('.').append(word());
            }
            return value.toString();
        }
        private String word() {
            String word = next();
            if (!identifier(word)) {
                throw error("Expected identifier");
            }
            return word;
        }
        private Expr node(String sql, int kind, Expr... children) {
            Expr result = new Expr(sql, kind);
            result.predicate = kind == Attribute.BOOLEAN;
            for (Expr child : children) {
                result.children.add(child);
            }
            return result;
        }
        private Expr binary(Expr left, String op, Expr right, int kind) {
            if (left.entity != null || right.entity != null) {
                throw error("Compare entity identifiers explicitly");
            }
            Expr result = new Expr("(" + left.sql + " " + op + " " + right.sql + ")", kind);
            result.predicate = kind == Attribute.BOOLEAN;
            result.children.add(left);
            result.children.add(right);
            return result;
        }
        private int sqlKind(Expr value) {
            return sqlKind(value, false);
        }
        /// A parameter or literal compared with a @Temporal column takes the
        /// column's semantics too: PostgreSQL types `? COLLATE "C"` as text, and
        /// a timestamp does not compare with text.
        private int sqlKind(Expr value, boolean otherTemporal) {
            return value.temporal || otherTemporal ? Attribute.TIMESTAMP : value.kind;
        }
        private boolean numericKind(int kind) {
            return kind == Attribute.INTEGER || kind == Attribute.BIGINT || kind == Attribute.REAL;
        }
        private void requireKind(Expr value, int kind) {
            if (value.entity != null || value.kind >= 0 && value.kind != kind
                    && !(numericKind(value.kind) && numericKind(kind))) {
                throw error("Incompatible expression storage types");
            }
            if (value.parameter != null) {
                value.parameter.expectedKind = kind;
            } else if (value.kind < 0) {
                for (Expr child : value.children) {
                    requireKind(child, kind);
                }
            }
        }
        private Expr rowExpression() {
            Expr value = expression();
            if (hasAggregate(value)) {
                throw error("Aggregate expressions are not allowed directly in bulk clauses");
            }
            return value;
        }
        private boolean flexibleMapping(Expr value) {
            // A clock binding (CURRENT_*) is bound in the mapping of what it
            // meets, as a literal or parameter is.
            if (value.literal || value.parameter != null || value.literalBinding != null) {
                return true;
            }
            if (value.projectionQuery != null || value.query != null || !value.numericOperands
                    || value.children.isEmpty()) {
                return false;
            }
            for (Expr child : value.children) {
                if (!flexibleMapping(child)) {
                    return false;
                }
            }
            return true;
        }
        private void compatibleMappings(Expr left, Expr right) {
            if (flexibleMapping(left) || flexibleMapping(right)) {
                return;
            }
            String first = left.projectionQuery == null ? "" : left.projectionQuery.mapping(left.projectionField);
            String second = right.projectionQuery == null ? "" : right.projectionQuery.mapping(right.projectionField);
            if (!first.equals(second)) {
                throw error("Comparison requires matching domain and converter mappings");
            }
        }
        private void compatible(Expr left, Expr right) {
            compatibleMappings(left, right);
            if (left.kind < 0 && right.kind < 0) {
                throw error("Comparison requires at least one known storage kind");
            }
            if (left.kind >= 0) {
                requireKind(right, left.kind);
            }
            if (right.kind >= 0) {
                requireKind(left, right.kind);
            }
        }
        private Expr rowCondition() {
            boolean before = rows;
            rows = true;
            Expr result = expression();
            rows = before; // NOPMD RestoreOutsideFinally - a query that does not parse is thrown away
            return result;
        }
        private String condition(Expr value) {
            requireKind(value, Attribute.BOOLEAN);
            if (value.parameter != null) {
                value.parameter.logical = true;
            }
            return value.predicate ? value.sql : "(" + value.sql + " <> 0)";
        }
        /// A boolean as an operand of a comparison. T-SQL has no boolean values,
        /// and neither has Oracle before 23ai, so a predicate cannot be compared
        /// with another there; it is turned into 1 or 0 first.
        private String comparable(Expr value) {
            String predicate = condition(value);
            return session.sqlServer() || session.oracle()
                    ? "(CASE WHEN " + predicate + " THEN 1 ELSE 0 END)" : predicate;
        }
        private Expr logical(Expr left, String op, Expr right) {
            return node("(" + condition(left) + " " + op + " " + condition(right) + ")", Attribute.BOOLEAN, left, right);
        }
        private Expr arithmetic(Expr left, String op, Expr right) {
            int kind = left.kind == Attribute.REAL || right.kind == Attribute.REAL ? Attribute.REAL : Attribute.BIGINT;
            if ("%".equals(op) && kind == Attribute.REAL) {
                throw error("Remainder requires integral operands");
            }
            requireNumeric(left, kind != Attribute.REAL);
            requireNumeric(right, kind != Attribute.REAL);
            Expr result = binary(left, op, right, kind);
            result.numericOperands = true;
            result.nullPreserving = !("/".equals(op) || "%".equals(op))
                    || right.literal && right.literalValue instanceof Number
                            && ((Number) right.literalValue).doubleValue() != 0;
            result.sql = session.arithmetic(left.sql, op, right.sql, kind);
            return result;
        }
        private void requireNumeric(Expr value, boolean integral) {
            if (value.entity != null || value.kind >= 0 && value.kind != Attribute.INTEGER
                    && value.kind != Attribute.BIGINT && value.kind != Attribute.REAL) {
                throw error("Arithmetic requires numeric operands");
            }
            if (value.parameter != null) {
                value.parameter.numeric = true;
                value.parameter.integral |= integral;
            }
            if (value.kind < 0 || value.numericOperands) {
                for (Expr child : value.children) {
                    requireNumeric(child, integral);
                }
            }
        }
        private boolean hasAggregate(Expr value) {
            if (value.aggregate) {
                return true;
            }
            for (Expr child : value.children) {
                if (hasAggregate(child)) {
                    return true;
                }
            }
            return false;
        }
        private String bindingShape(String sql) {
            StringBuilder result = new StringBuilder();
            int position = 0;
            int start;
            while ((start = sql.indexOf("/*cn1-bind-", position)) >= 0) {
                result.append(sql.substring(position, start)).append('?');
                position = sql.indexOf("*/?", start) + 3;
            }
            return result.append(sql.substring(position)).toString();
        }
        private boolean sameExpression(Expr left, Expr right) {
            if (!bindingShape(left.sql).equals(bindingShape(right.sql)) || left.literal != right.literal
                    || left.children.size() != right.children.size()) {
                return false;
            }
            if (left.literal && !(left.literalValue == null ? right.literalValue == null : left.literalValue.equals(right.literalValue))) {
                return false;
            }
            if (left.parameter != null) {
                if (right.parameter == null || !left.parameter.name.equals(right.parameter.name)) {
                    return false;
                }
            } else if (right.parameter != null) {
                return false;
            }
            for (int i = 0; i < left.children.size(); i++) {
                if (!sameExpression(left.children.get(i), right.children.get(i))) {
                    return false;
                }
            }
            return true;
        }
        private boolean hasRowAggregate(Expr value) {
            // An aggregate referencing only an outer query belongs to that outer
            // scope; it does not reduce the rows produced by this nested query.
            if (value.aggregate) {
                return aggregateScope(value) != 2;
            }
            for (Expr child : value.children) {
                if (hasRowAggregate(child)) {
                    return true;
                }
            }
            return false;
        }
        private int aggregateScope(Expr value) {
            int scope = value.query == null ? 0 : SessionImpl.sameInstance(value.query, root) ? 1 : 2;
            for (Expr child : value.children) {
                scope |= aggregateScope(child);
            }
            return scope;
        }
        private void validateGrouped(Expr value, List<Expr> groups) {
            if (value.aggregate || value.query != null && !SessionImpl.sameInstance(value.query, root)) {
                return;
            }
            for (Expr group : groups) {
                if (sameExpression(value, group)) {
                    return;
                }
            }
            if (!value.children.isEmpty()) {
                for (Expr child : value.children) {
                    validateGrouped(child, groups);
                }
            } else if (value.entity != null || value.field != null) {
                throw error("Non-aggregate fields must be covered by GROUP BY");
            }
        }
        private boolean peek(String value) {
            return value.equalsIgnoreCase(peek());
        }
        private String peek() {
            return position < tokens.size() ? tokens.get(position) : "";
        }
        private String next() {
            if (position >= tokens.size()) {
                throw error("Unexpected end of query");
            }
            return tokens.get(position++);
        }
        private boolean take(String value) {
            if (peek(value)) {
                position++;
                return true;
            }
            return false;
        }
        private void expect(String value) {
            if (!take(value)) {
                throw error("Expected " + value);
            }
        }
        void end() {
            if (position != tokens.size()) {
                throw error("Unsupported syntax: " + peek());
            }
        }
        private IllegalArgumentException error(String message) {
            return new IllegalArgumentException(message + " at token " + position);
        }
    }
    private static String upper(String token) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            result.append(c >= 'a' && c <= 'z' ? (char) (c - 32) : c);
        }
        return result.toString();
    }
    private static boolean clause(String token) {
        return "WHERE".equalsIgnoreCase(token) || "JOIN".equalsIgnoreCase(token) || "LEFT".equalsIgnoreCase(token) ||
                "INNER".equalsIgnoreCase(token) || "GROUP".equalsIgnoreCase(token) ||
                "HAVING".equalsIgnoreCase(token) || "ORDER".equalsIgnoreCase(token) || "SET".equalsIgnoreCase(token);
    }
    private static boolean identifier(String token) {
        if (token.length() == 0) {
            return false;
        }
        for (int i = 0; i < token.length();) {
            int codePoint = Character.codePointAt(token, i);
            if (i == 0 ? !Character.isJavaIdentifierStart(codePoint) : !Character.isJavaIdentifierPart(codePoint)) {
                return false;
            }
            i += Character.charCount(codePoint);
        }
        return true;
    }
    private static List<String> lex(String text) {
        List<String> tokens = new ArrayList<String>();
        for (int i = 0; i < text.length();) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            int codePoint = Character.codePointAt(text, i);
            int start = i;
            i += Character.charCount(codePoint);
            if (c == '\'') {
                boolean closed = false;
                while (i < text.length()) {
                    char current = text.charAt(i);
                    i++;
                    if (current == '\'') {
                        if (i < text.length() && text.charAt(i) == '\'') {
                            i++;
                        } else {
                            closed = true;
                            break;
                        }
                    }
                }
                if (!closed) {
                    throw new IllegalArgumentException("Unterminated string literal");
                }
            } else if (c == ':') {
                if (i >= text.length() || !Character.isJavaIdentifierStart(Character.codePointAt(text, i))) {
                    throw new IllegalArgumentException("Invalid named parameter");
                }
                while (i < text.length() && Character.isJavaIdentifierPart(Character.codePointAt(text, i))) {
                    i += Character.charCount(Character.codePointAt(text, i));
                }
            } else if (Character.isJavaIdentifierStart(codePoint)) {
                while (i < text.length() && Character.isJavaIdentifierPart(Character.codePointAt(text, i))) {
                    i += Character.charCount(Character.codePointAt(text, i));
                }
            } else if (Character.isDigit(c)) {
                while (i < text.length() && Character.isDigit(text.charAt(i))) {
                    i++;
                }
                if (i < text.length() && text.charAt(i) == '.') {
                    i++;
                    while (i < text.length() && Character.isDigit(text.charAt(i))) {
                        i++;
                    }
                }
                if (i < text.length() && (text.charAt(i) == 'e' || text.charAt(i) == 'E')) {
                    i++;
                    if (i < text.length() && (text.charAt(i) == '+' || text.charAt(i) == '-')) {
                        i++;
                    }
                    int exponent = i;
                    while (i < text.length() && Character.isDigit(text.charAt(i))) {
                        i++;
                    }
                    if (i == exponent) {
                        throw new IllegalArgumentException("Missing numeric exponent");
                    }
                }
            } else if ("=<>!".indexOf(c) >= 0) {
                if (i < text.length() && (text.charAt(i) == '=' || c == '<' && text.charAt(i) == '>')) {
                    i++;
                }
            } else if ("(),.+-*/%".indexOf(c) < 0) {
                throw new IllegalArgumentException("Unsupported query character: " + c);
            }
            tokens.add(text.substring(start, i));
        }
        return tokens;
    }
}
