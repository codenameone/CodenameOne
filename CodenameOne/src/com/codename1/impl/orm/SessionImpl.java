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

import com.codename1.orm.session.Identifier;
import com.codename1.orm.session.LazyInitializationException;
import com.codename1.orm.session.LockMode;
import com.codename1.orm.session.OptimisticLockException;
import com.codename1.orm.session.PersistenceException;
import com.codename1.orm.session.SchemaReport;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// A bounded, non-thread-safe persistence context. Writes require an explicit
/// transaction; closing never commits. Instances returned by find are unique by
/// entity type and identifier until clear, detach, rollback, or close.
///
/// Internal ORM runtime; not an application API.
/// @hidden
@com.codename1.impl.SharedWithBackend
public final class SessionImpl implements com.codename1.orm.session.Session {
    /// How many rows are read again at once after a statement changed them.
    private static final int NOTED = 100;
    /// Rows changed with one statement when they are named by their keys; SQLite
    /// takes no condition much more than a thousand terms deep.
    private static final int KEYED = 500;
    private static final int MAX_PARAMETERS = 999;

    private final SqlAccess sql;
    private final Map<String, EntityModel<?>> models;
    private final Map<Key, Object> identities = new LinkedHashMap<Key, Object>();
    // In the order entities joined the session, which is the order their rows are
    // inserted. An IdentityHashMap flushed in hash order, so a row whose foreign key is a
    // plain column (no relationship for the ORM to order by) could be inserted before the
    // row it names: push_delivery ahead of the push_payload saved first, a 1452 on every
    // send. Hibernate inserts in persist order; so does this.
    private final EntryMap entries = new EntryMap();
    // A record cannot carry woven state, so the session keeps it here: the lazy
    // state of each managed record, keyed by the instance that currently stands
    // for its row, and the copy each replaced record became. A related record
    // that was persisted through a cascade is replaced by the copy carrying its
    // key, while the record pointing at it still holds the old instance. The
    // copies are followed until the transaction ends.
    private final IdentityHashMap<Object, EntityState> valueStates = new IdentityHashMap<Object, EntityState>();
    private final IdentityHashMap<Object, Object> forwards = new IdentityHashMap<Object, Object>();
    private int loading;
    // Told about each write once its transaction commits; see setCommitObserver.
    private CommitObserver commitObserver;
    private final List<Written> written = new ArrayList<Written>();
    // What was written to @Synced entities, recorded before the commit.
    private RowObserver rowObserver;
    private final List<RowChange> rowChanges = new ArrayList<RowChange>();
    private int mergeDepth;
    /// How many persist calls are on the stack: a callback of one may call
    /// persist itself.
    private int persistDepth;
    /// New entities that wait for their INSERT, in the order they were persisted.
    private final List<Entry> waiting = new ArrayList<Entry>();
    /// Whether one whose key the database assigns joined them since the last
    /// [#insertGenerated].
    private boolean keyWanted;
    private int deferredFetch;
    private int aliasSequence;
    /// The tenant this session's identity map holds rows of, [#UNSCOPED_BINDING]
    /// after an unscoped read, null before the first tenant-partitioned
    /// statement or after [#clear].
    private String boundTenant;
    private static final String UNSCOPED_BINDING = "*";
    /// SQL Server, whose foreign keys cannot be deferred, which pads trailing
    /// spaces in every comparison and spells several types its own way. Its
    /// answers are kept beside the other engines' in each method below, as
    /// theirs are, rather than behind a hook per decision.
    boolean sqlServer() {
        return "sqlserver".equals(sql.dialect());
    }
    /// Oracle, which spells every integer NUMBER(p), stores '' as NULL and
    /// takes no AS before a table alias.
    boolean oracle() {
        return "oracle".equals(sql.dialect());
    }
    /// A required text attribute whose column is nullable: on Oracle, which
    /// stores "" as NULL, a NOT NULL column could never hold an empty string.
    /// The session enforces "required" itself and reads NULL back as "".
    private boolean looseText(Attribute a) {
        return oracle() && a.kind == Attribute.TEXT && a.temporal == 0 && !a.nullable && !a.id && !a.generated;
    }
    /// Whether foreign keys are checked per statement and cannot be deferred to
    /// commit, so a row must be written after the rows it references and a
    /// required cycle cannot be written at all: MySQL and SQL Server.
    private boolean immediateForeignKeys() {
        return "mysql".equals(sql.dialect()) || sqlServer();
    }
    String deleteFrom(String table, String alias) {
        // Older platform SQLite versions do not accept a DELETE target alias.
        if ("sqlite".equals(sql.dialect())) {
            return "DELETE FROM " + q(table);
        }
        // MariaDB before 11.6 needs the target alias before FROM.
        if (oracle()) {
            // Oracle takes no AS before a table alias.
            return "DELETE FROM " + q(table) + " " + alias;
        }
        String prefix = "mysql".equals(sql.dialect()) || sqlServer() ? "DELETE " + alias + " FROM " : "DELETE FROM ";
        return prefix + q(table) + " AS " + alias;
    }
    String updateTable(String table, String alias) {
        if (sqlServer()) {
            // T-SQL takes no alias after UPDATE's table; the alias is updated
            // and the table named in the FROM that [#updateFrom] adds.
            return "UPDATE " + alias;
        }
        return "UPDATE " + q(table) + ("sqlite".equals(sql.dialect()) ? "" : oracle() ? " " + alias : " AS " + alias);
    }
    /// What follows an UPDATE's SET list, before its WHERE: SQL Server's FROM
    /// naming the aliased table, nothing elsewhere.
    String updateFrom(String table, String alias) {
        return sqlServer() ? " FROM " + q(table) + " AS " + alias : "";
    }
    QueryImpl queryForMutation(EntityModel model) {
        return new QueryImpl(this, model, "sqlite".equals(sql.dialect()) ? q(model.table()) : nextAlias());
    }
    String orderValue(String expression, int kind) {
        return sql.orderValue(expression, kind);
    }
    String orderBy(String expression, boolean ascending, int kind, boolean nonNull) {
        return sql.orderBy(expression, ascending, kind, nonNull);
    }
    /// Whether every row of a query of this model has a value in the attribute's
    /// column, by the column's own declaration.
    static boolean stored(EntityModel model, int index) {
        Attribute attribute = model.attributes()[index];
        return attribute.id || !attribute.nullable && model.nonNullQueryValue(index);
    }
    String likeOperator(boolean escaped) {
        return sql.likeOperator(escaped);
    }
    String likePattern(String pattern, String escape) {
        return sql.likePattern(pattern, escape);
    }
    String likeExpression(String expression) {
        return sql.likeExpression(expression);
    }
    static void checkParameterCount(int count) {
        if (count > MAX_PARAMETERS) {
            throw new IllegalArgumentException("Query exceeds the portable limit of " + MAX_PARAMETERS
                    + " bound parameters");
        }
    }
    /// Whether ORDER BY may name a selected expression by its position. Only
    /// PostgreSQL needs it -- it sees two equal-valued parameters as different
    /// expressions, so a grouped expression with a literal cannot be repeated
    /// in ORDER BY -- and only there is it safe inside [#orderBy], which on
    /// MySQL wraps the term in `(term IS NULL)`, where a position is a constant.
    boolean ordersBySelectedPosition() {
        return "postgresql".equals(sql.dialect());
    }
    String integralSum(String expression) {
        return "CAST(" + expression + " AS " + integralType() + ")";
    }
    /// The 64-bit integer type of a CAST: MySQL's SIGNED, Oracle's NUMBER(19).
    private String integralType() {
        return "mysql".equals(sql.dialect()) ? "SIGNED" : oracle() ? "NUMBER(19)" : "BIGINT";
    }
    String functionName(String function) {
        if (!"LENGTH".equals(function)) {
            return function;
        }
        if (sqlServer()) {
            // LEN ignores trailing spaces. DATALENGTH counts the bytes of an
            // NVARCHAR value, two per UTF-16 unit, which is String.length() --
            // so the argument is converted first, or a VARCHAR column of a
            // hand-written schema would count bytes. Both callers write
            // `name(argument)`; lengthResult closes the two calls opened here
            // and halves the result.
            return "DATALENGTH(CONVERT(NVARCHAR(MAX), ";
        }
        return "mysql".equals(sql.dialect()) ? "CHAR_LENGTH" : function;
    }
    /// JPQL CONCAT. `||` where it is concatenation; MySQL parses `||` as OR,
    /// so it gets CONCAT(), which answers NULL for a NULL operand exactly as
    /// `||` does. (PostgreSQL's own concat() skips NULLs, so it is not used.)
    ///
    /// SQL Server concatenates with `+`, NULL for a NULL operand like `||`.
    /// Oracle's `||` skips a NULL operand, so it is spelled out: NULL when any
    /// operand is NULL. (Oracle stores '' as NULL, so an empty operand is a
    /// NULL one there; that is Oracle's, as everywhere else.)
    String concat(String[] values) {
        if (oracle()) {
            StringBuilder test = new StringBuilder("(CASE WHEN ");
            StringBuilder joined = new StringBuilder();
            for (int i = 0; i < values.length; i++) {
                test.append(i > 0 ? " OR " : "").append(values[i]).append(" IS NULL");
                joined.append(i > 0 ? " || " : "").append(values[i]);
            }
            return test.append(" THEN NULL ELSE ").append(joined).append(" END)").toString();
        }
        if (sqlServer()) {
            StringBuilder out = new StringBuilder("(");
            for (int i = 0; i < values.length; i++) {
                out.append(i > 0 ? " + " : "").append("CONVERT(NVARCHAR(MAX), ").append(values[i]).append(')');
            }
            return out.append(')').toString();
        }
        boolean mysql = "mysql".equals(sql.dialect());
        StringBuilder out = new StringBuilder(mysql ? "CONCAT(" : "(");
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                out.append(mysql ? ", " : " || ");
            }
            out.append(values[i]);
        }
        return out.append(')').toString();
    }
    /// JPQL SUBSTRING(value, start[, length]), 1-based. PostgreSQL's substr
    /// takes INTEGER positions, and a bound number is typed BIGINT.
    ///
    /// The dialects disagree outside the range JPQL defines: below 1 SQLite and
    /// MySQL count from the end while PostgreSQL counts from before the first
    /// character, and a negative length is an error on PostgreSQL alone. Both
    /// are pinned here so every dialect gives one answer: a start below 1 is
    /// the empty string, a negative length is 0. NULL stays NULL.
    String substring(String value, String start, String length) {
        boolean postgres = "postgresql".equals(sql.dialect());
        // T-SQL spells it SUBSTRING and requires the length; the longest
        // NVARCHAR(MAX) is 2^30 characters, so 2^31-1 means "to the end".
        String name = sqlServer() ? "SUBSTRING(" : "SUBSTR(";
        if (sqlServer() && length == null) {
            length = "2147483647";
        }
        String from = position(start, postgres);
        StringBuilder out = new StringBuilder("(CASE WHEN ").append(from).append(" < 1 THEN ").append(name)
                .append(value).append(", 1, 0) ELSE ").append(name).append(value).append(", ").append(from);
        if (length != null) {
            String count = position(length, postgres);
            out.append(", (CASE WHEN ").append(count).append(" < 0 THEN 0 ELSE ").append(count).append(" END)");
        }
        return out.append(") END)").toString();
    }
    /// JPQL LOCATE(search, value[, start]): the 1-based position of `search`
    /// in `value` at or after `start`, 0 when it is not there. MySQL has it;
    /// SQLite and PostgreSQL search with instr/strpos, which take no start.
    String locate(String search, String value, String start) {
        String dialect = sql.dialect();
        if ("mysql".equals(dialect)) {
            return "LOCATE(" + search + ", " + value + (start == null ? "" : ", " + start) + ")";
        }
        if (sqlServer() || oracle()) {
            // CHARINDEX and INSTR both take a start: CHARINDEX reads one below
            // 1 as 1, and INSTR searches backwards from a negative one, so a
            // start below 1 is answered 0 here as MySQL's LOCATE does. Oracle's
            // NUMBER and CHARINDEX's INT are cast to the 64-bit type.
            String found = sqlServer()
                    ? "CHARINDEX(" + search + ", " + value + (start == null ? "" : ", " + start) + ")"
                    : "INSTR(" + value + ", " + search + (start == null ? "" : ", " + start) + ")";
            if (start != null) {
                found = "(CASE WHEN " + start + " < 1 THEN 0 ELSE " + found + " END)";
            }
            return "CAST(" + found + " AS " + integralType() + ")";
        }
        boolean postgres = "postgresql".equals(dialect);
        if (start == null) {
            return postgres ? "CAST(STRPOS(" + value + ", " + search + ") AS BIGINT)"
                    : "instr(" + value + ", " + search + ")";
        }
        String from = position(start, postgres);
        String tail = "SUBSTR(" + value + ", " + from + ")";
        String found = postgres ? "STRPOS(" + tail + ", " + search + ")" : "instr(" + tail + ", " + search + ")";
        // A start below 1 finds nothing, as MySQL's LOCATE answers; substr
        // there would count from the end (SQLite) or from before the string
        // (PostgreSQL) and report a position that is not one.
        String located = "(CASE WHEN " + from + " < 1 THEN 0 WHEN " + found + " = 0 THEN 0 ELSE "
                + found + " + " + from + " - 1 END)";
        return postgres ? "CAST(" + located + " AS BIGINT)" : located;
    }
    private static String position(String value, boolean postgres) {
        return postgres ? "CAST(" + value + " AS INTEGER)" : value;
    }
    /// FLOOR, CEILING and ROUND of a REAL operand, as a REAL. ROUND rounds half
    /// away from zero on every dialect -- SQLite's round() does, and PostgreSQL
    /// and MySQL do it for exact numerics, so the double goes through NUMERIC /
    /// DECIMAL there rather than their round-half-even double paths. SQLite's
    /// platform builds have no FLOOR or CEILING, so both are spelled with a
    /// truncating cast.
    ///
    /// A double of magnitude 2^52 or more is already integral, and the paths
    /// above cannot take it: SQLite's integer cast saturates at 2^63, MySQL's
    /// DECIMAL(65,15) holds 50 integer digits, and PostgreSQL before 14 cannot
    /// cast an infinity to NUMERIC. Such a value is answered as it is.
    String roundingFunction(String function, String value, int digits) {
        return "(CASE WHEN ABS(" + value + ") >= 4503599627370496.0 THEN " + value + " ELSE "
                + rounding(function, value, digits) + " END)";
    }
    private String rounding(String function, String value, int digits) {
        String dialect = sql.dialect();
        if ("sqlite".equals(dialect)) {
            if ("ROUND".equals(function)) {
                return "round(" + value + ", " + digits + ")";
            }
            String truncated = "CAST(" + value + " AS INTEGER)";
            boolean floor = "FLOOR".equals(function);
            return "CAST((CASE WHEN " + value + (floor ? " < " : " > ") + truncated + " THEN " + truncated
                    + (floor ? " - 1" : " + 1") + " ELSE " + truncated + " END) AS REAL)";
        }
        if (sqlServer() || oracle()) {
            // Exact decimal rounding, half away from zero, as on the others:
            // T-SQL's float ROUND and Oracle's BINARY_DOUBLE ROUND do not
            // promise it. The guard above keeps every value under 2^52, which
            // DECIMAL(38,15) and NUMBER hold exactly. Oracle spells CEILING
            // as CEIL.
            String back = sqlServer() ? "FLOAT(53)" : "BINARY_DOUBLE";
            if ("ROUND".equals(function)) {
                return "CAST(ROUND(CAST(" + value + " AS " + (sqlServer() ? "DECIMAL(38,15)" : "NUMBER")
                        + "), " + digits + ") AS " + back + ")";
            }
            return "CAST(" + (oracle() && "CEILING".equals(function) ? "CEIL" : function)
                    + "(" + value + ") AS " + back + ")";
        }
        if ("ROUND".equals(function)) {
            if ("mysql".equals(dialect)) {
                return "(1e0 * ROUND(CAST(" + value + " AS DECIMAL(65,15)), " + digits + "))";
            }
            return "CAST(ROUND(CAST(" + value + " AS NUMERIC), " + digits + ") AS DOUBLE PRECISION)";
        }
        String rounded = function + "(" + value + ")";
        return "mysql".equals(dialect) ? "(1e0 * " + rounded + ")" : rounded;
    }
    /// JPQL SQRT; NULL for a negative argument on every dialect, where
    /// PostgreSQL would otherwise fail the statement and the others answer
    /// NULL. SQLite's sqrt() needs its math functions, which the backend's
    /// SQLite has and a device's system SQLite may not.
    String squareRoot(String value) {
        return "(CASE WHEN " + value + " < 0 THEN NULL ELSE SQRT(" + value + ") END)";
    }
    String numericOperand(String value, int kind) {
        if ("postgresql".equals(sql.dialect())) {
            return "CAST(" + value + " AS " + (kind == Attribute.REAL ? "DOUBLE PRECISION" : "BIGINT") + ")";
        }
        if (kind == Attribute.REAL) {
            if (sqlServer()) {
                // REAL is single precision here.
                return "CAST(" + value + " AS FLOAT(53))";
            }
            if (oracle()) {
                return "CAST(" + value + " AS BINARY_DOUBLE)";
            }
            return "mysql".equals(sql.dialect()) ? "(1e0 * " + value + ")" : "CAST(" + value + " AS REAL)";
        }
        if ("mysql".equals(sql.dialect()) && value.startsWith("/*cn1-bind-") && value.endsWith("*/?")
                && value.indexOf("*/?") == value.length() - 3) {
            // MySQL types a parameter it cannot infer, as in ABS(?), as DOUBLE,
            // so an integral one is cast to keep the result integral.
            return "CAST(" + value + " AS SIGNED)";
        }
        return value;
    }
    String arithmetic(String left, String op, String right, int kind) {
        left = numericOperand(left, kind);
        right = numericOperand(right, kind);
        if ("/".equals(op) || "%".equals(op)) {
            right = "NULLIF(" + right + ", 0)";
            if ("/".equals(op) && kind != Attribute.REAL && "mysql".equals(sql.dialect())) {
                op = "DIV";
            }
            // Oracle's NUMBER division is exact and it has no % operator; TRUNC
            // and MOD truncate toward zero, as Java does.
            if (oracle() && kind != Attribute.REAL) {
                return checkedArithmetic(("/".equals(op) ? "TRUNC(" + left + " / " + right + ")"
                        : "MOD(" + left + ", " + right + ")"), kind);
            }
            if (oracle() && "%".equals(op)) {
                return checkedArithmetic("MOD(" + left + ", " + right + ")", kind);
            }
        }
        return checkedArithmetic("(" + left + " " + op + " " + right + ")", kind);
    }
    String checkedArithmetic(String expression, int kind) {
        if (kind != Attribute.REAL && "sqlite".equals(sql.dialect())) {
            // SQLite promotes overflowing integer operations to REAL. Force an
            // execution error before a promoted value can escape or be stored.
            // CASE is lazy; ABS(MIN_VALUE) is evaluated only on overflow.
            return "(CASE WHEN typeof(" + expression + ") = 'real' THEN abs(-9223372036854775808) ELSE "
                    + expression + " END)";
        }
        return expression;
    }
    String checkedIntegralAssignment(String expression, long min, long max) {
        String value = numericOperand(expression, Attribute.BIGINT);
        return "(CASE WHEN " + value + " < " + min + " OR " + value + " > " + max
                + " THEN " + integralOverflow(value) + " ELSE " + value + " END)";
    }
    String checkedTextKeyAssignment(EntityModel model, int index, String expression) {
        Attribute attribute = model.attributes()[index];
        // A @Temporal value is a date to the database, not text to measure.
        if (attribute.kind != Attribute.TEXT || attribute.temporal != 0 || attribute.declaredType != null
                || !keyColumn(model, index)) {
            return expression;
        }
        String length = lengthOf(expression);
        String textType = "mysql".equals(sql.dialect()) ? "CHAR" : sqlServer() ? "NVARCHAR(20)"
                : oracle() ? "VARCHAR2(20)" : "TEXT";
        return "(CASE WHEN " + length + " > 255 THEN CAST(" + integralOverflow(length)
                + " AS " + textType + ") ELSE " + expression + " END)";
    }
    /// The length of a text expression in UTF-16 units, trailing spaces counted.
    String lengthOf(String expression) {
        return lengthResult(functionName("LENGTH") + "(" + expression + ")");
    }
    /// A rendered LENGTH call as a count of UTF-16 units: SQL Server's
    /// DATALENGTH counts two bytes per unit of an NVARCHAR value.
    String lengthResult(String call) {
        return sqlServer() ? "(" + call + ")) / 2)" : call;
    }
    /// The argument of AVG: SQL Server averages integers as integers and
    /// truncates, so an integral argument is widened before the average.
    String averageOperand(String expression, int kind) {
        return sqlServer() && kind != Attribute.REAL ? "CAST(" + expression + " AS FLOAT(53))" : expression;
    }
    private String integralOverflow(String value) {
        if ("sqlite".equals(sql.dialect())) {
            return "abs(-9223372036854775808)";
        }
        // Depend on the row to avoid rejecting an unused branch during planning.
        String type = integralType();
        String signed = "CAST(" + value + " AS " + type + ")";
        String sum = "(" + signed + " + CASE WHEN " + signed + " < 0 THEN CAST('-9223372036854775808' AS "
                + type + ") ELSE CAST('9223372036854775807' AS " + type + ") END)";
        // NUMBER arithmetic has 38 digits and does not overflow, and NUMBER(19)
        // holds every 19-digit value, so the sum above (about 9.2E18) would
        // FIT. Twenty digits narrowed to 19 is what raises ORA-01438.
        return oracle() ? "CAST(ABS(" + signed + ") + 10000000000000000000 AS NUMBER(19))" : sum;
    }
    String checkedFloatAssignment(String expression) {
        String value = numericOperand(expression, Attribute.REAL);
        String magnitude = "ABS(" + value + ")";
        // Match Values.asFloat: reject finite overflow and rounding a nonzero
        // double to zero. Half the smallest float rounds to zero (ties to even).
        // Oracle reads an unsuffixed literal as NUMBER, whose range ends near
        // 1E126 (ORA-01426); the d suffix makes it a BINARY_DOUBLE.
        String d = oracle() ? "d" : "";
        String invalid = "(" + magnitude + " > 3.4028234663852886e38" + d + " AND " + magnitude
                + " <= 1.7976931348623157e308" + d + ") OR (" + magnitude + " > 0 AND " + magnitude
                + " <= 7.006492321624085e-46" + d + ")";
        String sign = "(CASE WHEN " + value + " < 0 THEN -1 ELSE 1 END)";
        return "(CASE WHEN " + invalid + " THEN " + integralOverflow(sign) + " ELSE " + value + " END)";
    }
    String sqlDialect() {
        return sql.dialect();
    }
    String nextAlias() {
        return "q" + (aliasSequence++);
    }
    /// True when name is a registered entity's binary or simple name; tells
    /// an entity join ("JOIN Person p ON ...") from a relationship path join.
    boolean hasModel(String name) {
        for (EntityModel candidate : models.values()) {
            String binary = candidate.type().getName();
            if (binary.equals(name) || binary.substring(binary.lastIndexOf('.') + 1).equals(name)) {
                return true;
            }
        }
        return false;
    }
    EntityModel model(String name) {
        EntityModel result = null;
        for (EntityModel candidate : models.values()) {
            String binary = candidate.type().getName();
            if (binary.equals(name) ||
                    binary.substring(binary.lastIndexOf('.') + 1).equals(name)) {
                if (result != null) {
                    throw new IllegalArgumentException("Ambiguous entity name: " + name);
                }
                result = candidate;
            }
        }
        if (result == null) {
            throw new IllegalArgumentException("Unknown entity: " + name);
        }
        return result;
    }
    @Override
    public <T> com.codename1.orm.session.JpqlQuery<T> createNativeQuery(String statement, Class<T> resultType) {
        check();
        checkNativeSql();
        return new NativeQueryImpl<T>(this, statement, resultType);
    }

    @Override
    public <T> JpqlQueryImpl<T> createQuery(String statement, Class<T> resultType) {
        check();
        return new JpqlQueryImpl<T>(this, statement, resultType);
    }
    @Override
    public JpqlQueryImpl<Object> createQuery(String statement) {
        return createQuery(statement, Object.class);
    }

    private boolean closed;
    private boolean transaction;
    private boolean rollbackOnly;
    private boolean flushing;
    // A read-only unit of work: queries do not flush first. Every auto-flush
    // dirty-checks every entity the session holds, so a read that loads N
    // entities and runs M queries did N x M comparisons -- the larger part of
    // a storefront page's CPU. Commit still flushes, once: a write made in a
    // read-only transaction (a REQUIRED read-write call that joined it, a
    // side-effect save) persisted before and must not be lost silently.
    private boolean manualFlush;

    public SessionImpl(SqlAccess sql) {
        this(sql, Models.snapshot());
    }

    /// The connection this session writes through. The outbox
    /// (`com.codename1.io.outbox`) keeps its table here so that a message
    /// enqueued inside a transaction commits or rolls back with it.
    ///
    /// Not tenant checked, on purpose: the outbox's own table is not tenant
    /// data, and this lives in the internal `impl` package, which applications
    /// do not call. Application SQL goes through `createNativeQuery`, which is.
    public SqlAccess sqlAccess() {
        check();
        return sql;
    }
    public SessionImpl(SqlAccess sql, Map<String, EntityModel<?>> models) {
        if (sql == null || models == null) {
            throw new IllegalArgumentException("sql/models is null");
        }
        this.sql = sql;
        this.models = new LinkedHashMap<String, EntityModel<?>>(models);
        if (immediateForeignKeys()) {
            for (EntityModel model : this.models.values()) {
                if (hasRequiredPath(model, model, new ArrayList<EntityModel>())) {
                    throw new PersistenceException(sql.dialect() + " does not support required relationship cycles: "
                            + model.type().getName());
                }
            }
        }
    }
    private boolean hasRequiredPath(EntityModel current, EntityModel goal, List<EntityModel> visited) {
        if (visited.contains(current)) {
            return false;
        }
        visited.add(current);
        for (Relationship relation : current.relationships()) {
            if (relation.column < 0 || current.attributes()[relation.column].nullable) {
                continue;
            }
            for (EntityModel candidate : models.values()) {
                if (relation.target.isAssignableFrom(candidate.type())
                        && (sameInstance(candidate, goal) || hasRequiredPath(candidate, goal, visited))) {
                    return true;
                }
            }
        }
        return false;
    }
    @Override
    public void beginTransaction() {
        check();
        if (transaction) {
            throw new PersistenceException("Transaction already active");
        }
        try {
            sql.begin();
            transaction = true;
            rollbackOnly = false;
        } catch (IOException e) {
            throw failure(e);
        }
    }
    @Override
    public void commitTransaction() {
        Object[] recorded = commit();
        // This session is done with the transaction, so nothing an observer does
        // may be treated as a failed commit and clear the session. It is durable
        // as well, unless it is somebody else's that this session joined.
        try {
            tellCommitted();
        } finally {
            if (recorded != null) {
                rowObserver.committed(recorded[0]);
            }
        }
    }

    /// Does what [#commitTransaction] does before the COMMIT, for a transaction
    /// that somebody else commits. They call [#tellCommitted] once it is.
    public void prepareCommit() {
        Object[] recorded = commit();
        if (recorded != null) {
            rowObserver.committed(recorded[0]);
        }
    }

    private Object[] commit() {
        requireTransaction();
        if (rollbackOnly) {
            throw new PersistenceException("Transaction requires rollback");
        }
        try {
            flush();
            Object[] recorded = recordRows();
            sql.commit();
            transaction = false;
            pruneForwards();
            return recorded;
        } catch (IOException e) {
            recoverTransactionFailure();
            throw failure(e);
        } catch (RuntimeException e) {
            recoverTransactionFailure();
            throw e;
        }
    }
    @Override
    public void rollbackTransaction() {
        checkOpen();
        if (!transaction) {
            throw new PersistenceException("No active transaction");
        }
        try {
            written.clear();
            rowChanges.clear();
            sql.rollback();
            transaction = false;
            rollbackOnly = false;
        } catch (IOException e) {
            recoverTransactionFailure();
            throw failure(e);
        } finally {
            clear();
        }
    }
    private void recoverTransactionFailure() {
        transaction = sql.isTransactionActive();
        rollbackOnly = transaction;
        if (!transaction) {
            written.clear();
            rowChanges.clear();
            clear();
        }
    }
    /// Registers the observer told about each entity this session inserts,
    /// updates or deletes, after this session commits. A rollback reports
    /// nothing. In a transaction that this session only joined, see
    /// [CommitObserver#noted]. `null` removes it.
    public void setCommitObserver(CommitObserver observer) {
        commitObserver = observer;
        written.clear();
    }
    /// Registers what records the writes to `@Synced` entities inside the
    /// transaction that makes them. `null` removes it.
    public void setRowObserver(RowObserver observer) {
        rowObserver = observer;
        rowChanges.clear();
    }

    /// Whether writes to `model` have to be recorded.
    boolean observesRows(EntityModel model) {
        return rowObserver != null && model.syncName() != null;
    }

    private void noteRow(EntityModel model, Object[] before, Object[] after) {
        noteRow(model, before, after, before);
    }

    private void noteRow(EntityModel model, Object[] before, Object[] after, Object[] seen) {
        if (observesRows(model)) {
            rowChanges.add(new RowChange(model, before, after == null ? null : after.clone(), seen));
        }
    }

    /// Has the observer record the changes; null when there were none.
    private Object[] recordRows() throws IOException {
        if (rowChanges.isEmpty()) {
            return null;
        }
        List<RowChange> changes = new ArrayList<RowChange>(rowChanges);
        rowChanges.clear();
        return new Object[] {rowObserver.beforeCommit(this, changes)};
    }

    /// The rows a bulk statement is about to change, locked so that nobody
    /// changes them in between.
    private List<Object[]> affected(EntityModel model, String select, Object[] args) {
        String locking = "sqlite".equals(sql.dialect()) ? select
                : locked(select, lockClause(LockMode.PESSIMISTIC_WRITE));
        return normalize(model, read(locking, args, kinds(model)));
    }

    /// Runs a bulk statement and records what it does to the rows `affected`
    /// selects.
    int writeNoted(EntityModel model, String affected, Object[] affectedArgs, String statement, Object[] args) {
        return noted(model, affected(model, affected, affectedArgs), statement, args);
    }

    private int noted(EntityModel model, List<Object[]> before, String statement, Object[] args) {
        int changed = write(statement, args);
        if (changed > before.size()) {
            // Another transaction committed a row that matches after they were
            // read. Which one cannot be told, and no device would hear of it.
            rollbackOnly = true;
            throw new OptimisticLockException("Rows of " + model.type().getName()
                    + " began to match a bulk statement while it ran; run the transaction again");
        }
        if (changed > 0) {
            noteStatement(model, before);
        }
        return changed;
    }

    /// As [#writeNoted] for a statement whose WHERE asks other tables. Those may
    /// have changed when it is asked again, and as many other rows match, so it is
    /// asked once and exactly the rows it found are changed. `statement` has no
    /// WHERE. That takes several statements for many rows, and a constraint that an
    /// engine checks after each can fail between two of them.
    int writeNotedByKey(EntityModel model, String affected, Object[] affectedArgs, String statement, Object[] args,
            String alias, boolean readsTarget) {
        List<Object[]> before = affected(model, affected, affectedArgs);
        // One key more than fits is no matter: SQLite, which may take no more, does
        // not come here.
        int batch = Math.max(1, Math.min(KEYED, (MAX_PARAMETERS - args.length) / model.idIndexes().length));
        if (readsTarget && before.size() > batch) {
            throw new PersistenceException("This bulk update reads the table of " + model.type().getName()
                    + " that it changes, and selects its rows with a subquery: it can change " + batch
                    + " rows at a time, not " + before.size());
        }
        int changed = 0;
        boolean done = false;
        try {
            for (int start = 0; start < before.size(); start += batch) {
                List<Object> bound = new ArrayList<Object>(Arrays.asList(args));
                String where = whereKeys(model, alias, before.subList(start, Math.min(before.size(), start + batch)),
                        bound);
                changed += write(statement + where, bound.toArray());
            }
            noteRows(model, before);
            done = true;
        } finally {
            rollbackOnly |= !done;
        }
        return changed;
    }

    /// The condition that finds `rows` by their keys, which are added to `bound`.
    private String whereKeys(EntityModel model, String alias, List<Object[]> rows, List<Object> bound) {
        String key = keyCondition(model, alias);
        StringBuilder where = new StringBuilder(" WHERE ");
        for (int i = 0; i < rows.size(); i++) {
            where.append(i == 0 ? "((" : " OR (").append(key).append(')');
            for (Object value : model.keyValues(model.identifierFromRow(rows.get(i)))) {
                bound.add(value);
            }
        }
        return where.append(')').toString();
    }

    /// Records a statement that wrote rows without going through their
    /// entities. `before` is what [#affected] answered ahead of it. When that fails
    /// the transaction cannot be committed, since the rows are written.
    private void noteStatement(EntityModel model, List<Object[]> before) {
        boolean noted = false;
        try {
            noteRows(model, before);
            noted = true;
        } finally {
            rollbackOnly |= !noted;
        }
    }

    private void noteRows(EntityModel model, List<Object[]> before) {
        int batch = Math.max(1, Math.min(NOTED, MAX_PARAMETERS / model.idIndexes().length));
        for (int start = 0; start < before.size(); start += batch) {
            List<Object[]> some = before.subList(start, Math.min(before.size(), start + batch));
            List<Object> ids = new ArrayList<Object>();
            String where = whereKeys(model, null, some, ids);
            Map<Key, Object[]> now = new HashMap<Key, Object[]>();
            String type = model.hierarchyRoot().getName();
            for (Object[] row : normalize(model, read(select(model) + where, ids.toArray(), kinds(model)))) {
                now.put(new Key(type, model.identifierFromRow(row)), row);
            }
            for (Object[] row : some) {
                Key key = new Key(type, model.identifierFromRow(row));
                Object[] after = now.get(key);
                noteRow(model, row, after);
                Object managed = identities.get(key);
                Entry entry = managed == null ? null : entries.get(managed);
                if (entry != null && after != null) {
                    // The object keeps its values, and what it writes later
                    // goes on top of these.
                    entry.stored = after;
                }
            }
        }
    }

    /// The stored row with identifier `id`, or an empty list.
    List<Object[]> rowsOf(EntityModel model, Object id) {
        return normalize(model,
                read(select(model) + " WHERE " + keyCondition(model, null), model.keyValues(id), kinds(model)));
    }

    /// Rows as an entity would hold them. A date column comes back in the
    /// spelling of its engine, and an empty text of Oracle as null; a recorded
    /// value has to be the one the entity's own writes record.
    List<Object[]> normalize(EntityModel model, List<Object[]> rows) {
        Attribute[] attrs = model.attributes();
        for (Object[] row : rows) {
            Object entity = null;
            for (int i = 0; i < attrs.length; i++) {
                if (row[i] == null && looseText(attrs[i])) {
                    row[i] = "";
                }
            }
            for (int i = 0; i < attrs.length; i++) {
                if (attrs[i].temporal != 0 && row[i] != null) {
                    if (entity == null) {
                        entity = model.hydrate(row.clone());
                    }
                    row[i] = model.get(entity, i);
                }
            }
        }
        return rows;
    }

    /// The row a managed entity was last read or written as, or null when this
    /// session does not manage it.
    public Object[] storedRow(Object entity) {
        Entry entry = entries.get(entity);
        return entry == null || entry.snapshot == null ? null : entry.row().clone();
    }

    /// The mappings this session knows, by class name.
    public Map<String, EntityModel<?>> models() {
        return models;
    }

    /// Native SQL is run as it is written, so what it changes cannot be
    /// recorded: refuses a write that names the table of a `@Synced` entity where a
    /// table stands. Which of the tables it names a statement writes takes a parser
    /// of each dialect to tell, so a write may name a synced one only in a subquery
    /// of a condition or of a value, which nothing writes through.
    void refuseSyncedTarget(String statement) {
        if (rowObserver != null) {
            Map<String, String> synced = new LinkedHashMap<String, String>();
            for (EntityModel model : models.values()) {
                if (model.syncName() != null) {
                    synced.put(model.table(), model.type().getName());
                }
            }
            checkNativeTarget(statement, synced);
        }
    }

    /// The refusal itself. `synced` has the class of each `@Synced` entity by its
    /// table. The build calls it as well, for a `@Query` in a repository.
    public static void checkNativeTarget(String statement, Map<String, String> synced) {
        checkNativeTarget(statement, synced, false);
        if (statement.indexOf('#') >= 0) {
            // MySQL's comment, and part of a name or an operator elsewhere.
            checkNativeTarget(statement, synced, true);
        }
    }

    /// What a write begins with. A SELECT can have one behind it, which SQL Server
    /// takes without a semicolon, and one with INTO is a write itself.
    private static final String[] WRITES = {"UPDATE", "DELETE", "INSERT", "MERGE", "INTO", "TRUNCATE"};
    /// Before one of `WRITES` that begins no statement: MERGE ... THEN UPDATE, ON
    /// DUPLICATE KEY UPDATE, ON CONFLICT DO UPDATE, FOR UPDATE, and a column of that
    /// name.
    private static final String[] CLAUSE = {"THEN", "KEY", "DO", "FOR", "AS", "."};
    /// Behind these stand tables.
    private static final String[] TABLES = {"UPDATE", "DELETE", "INSERT", "MERGE", "INTO", "TRUNCATE", "FROM",
        "JOIN", "STRAIGHT_JOIN", "USING", "APPLY", "WITH"};
    /// Behind these stand columns and values.
    private static final String[] VALUES = {"SET", "WHERE", "SELECT", "VALUES", "HAVING", "GROUP", "ORDER",
        "RETURNING", "LIMIT"};
    /// Behind these stands a table, so none of `VALUES` does: in some databases it
    /// is a name as well.
    private static final String[] NAMED = {"UPDATE", "FROM", "JOIN", "STRAIGHT_JOIN", "INTO", "USING", ","};
    /// A parenthesis behind one of these, or behind a comma or another parenthesis,
    /// has tables in it where tables stand. Others there have columns or hints.
    private static final String[] NESTS = {"UPDATE", "DELETE", "INTO", "MERGE", "FROM", "JOIN", "STRAIGHT_JOIN",
        "USING", "APPLY", "AS", "MATERIALIZED", "ONLY", "LATERAL", "TABLE", ",", "("};

    private static void checkNativeTarget(String statement, Map<String, String> synced, boolean comments) {
        // Whether tables stand here, or the condition of a join, behind which a
        // comma leads to the next.
        boolean tables = false;
        boolean condition = false;
        // How deep in a parenthesis that nothing is written through, and in others.
        int skipped = 0;
        int nested = 0;
        List<String> names = new ArrayList<String>();
        // How many of `names` stand before the first write.
        int read = -1;
        String first = null;
        String last = "";
        int length = statement.length();
        for (int i = 0; i < length; i++) {
            char c = statement.charAt(i);
            if (c <= ' ') {
                continue;
            }
            if (comments && c == '#') {
                int close = statement.indexOf('\n', i);
                i = close < 0 ? length : close;
            } else if (c == '\'' || c == '"' || c == '`' || c == '[') {
                // SQLite takes a string for a name.
                char quote = c == '[' ? ']' : c;
                StringBuilder name = new StringBuilder();
                int end = i + 1;
                // Twice is one that is part of the name.
                while (end < length && (statement.charAt(end) != quote
                        || end + 1 < length && statement.charAt(end + 1) == quote)) {
                    end += statement.charAt(end) == quote ? 1 : 0;
                    name.append(statement.charAt(end));
                    end++;
                }
                if (skipped == 0 && tables && next(statement, end) != '.') {
                    names.add(name.toString());
                }
                i = end;
                last = "";
            } else if (isWord(c)) {
                int start = i;
                while (i + 1 < length && isWord(statement.charAt(i + 1))) {
                    i++;
                }
                String word = statement.substring(start, i + 1);
                boolean column = "MERGE".equalsIgnoreCase(word) && !isMerge(statement, i)
                        || "TRUNCATE".equalsIgnoreCase(word) && first != null && !";".equals(last)
                        && !isWordAt(statement, skipBlanks(statement, i + 1), "TABLE");
                if (first == null) {
                    first = word;
                }
                if (skipped == 0 && !column) {
                    boolean clause = contains(CLAUSE, last);
                    boolean call = next(statement, i) == '(';
                    if (contains(WRITES, word) && !clause && (!call || contains(NESTS, word)) && read < 0) {
                        read = names.size();
                    }
                    if (contains(TABLES, word) && !".".equals(last)) {
                        if (clause && contains(WRITES, word)) {
                            tables = false;
                            condition = false;
                        } else if (!"DISTINCT".equalsIgnoreCase(last) && (!call || contains(NESTS, word))) {
                            // Not IS DISTINCT FROM, nor MySQL's function INSERT.
                            tables = true;
                            condition = false;
                        }
                    } else if ((contains(VALUES, word) || isOutput(statement, i, word)) && !".".equals(last)
                            && next(statement, i) != ',' && !(tables && contains(NAMED, last))) {
                        tables = false;
                        condition = false;
                    } else if ("ON".equalsIgnoreCase(word) && tables) {
                        tables = false;
                        condition = true;
                    } else if (tables && next(statement, i) != '.'
                            && (start == 0 || statement.charAt(start - 1) != '#' && statement.charAt(start - 1) != '@')) {
                        // Before a dot it is a schema, and behind these a temporary
                        // table or a variable of SQL Server.
                        names.add(word);
                    }
                }
                last = word;
            } else {
                if (c == '(') {
                    if (skipped > 0 || !tables || !contains(NESTS, last)) {
                        skipped++;
                    } else {
                        nested++;
                    }
                } else if (c == ')') {
                    if (skipped > 0) {
                        skipped--;
                    } else if (nested > 0) {
                        // Only where tables stand is one gone into.
                        nested--;
                        tables = true;
                        condition = false;
                    }
                } else if (c == ',' && skipped == 0 && condition) {
                    tables = true;
                    condition = false;
                }
                last = String.valueOf(c);
            }
        }
        if ("WITH".equalsIgnoreCase(first) && read >= 0) {
            // What it reads there can be what it writes to by another name.
            read = 0;
        }
        for (int i = read < 0 ? names.size() : read; i < names.size(); i++) {
            refuseSynced(names.get(i), synced);
        }
    }

    /// Whether `word`, which ends at `position`, begins SQL Server's OUTPUT clause:
    /// elsewhere it is a name.
    private static boolean isOutput(String statement, int position, String word) {
        int at = position + 1;
        while (at < statement.length() && statement.charAt(at) <= ' ') {
            at++;
        }
        return "OUTPUT".equalsIgnoreCase(word) && (statement.regionMatches(true, at, "INSERTED.", 0, 9)
                || statement.regionMatches(true, at, "DELETED.", 0, 8) || statement.startsWith("$", at));
    }

    /// Whether the word MERGE that ends at `position` begins a statement: it is a
    /// column's name in some databases.
    private static boolean isMerge(String statement, int position) {
        int at = skipBlanks(statement, position + 1);
        if (at == statement.length() || !isWord(statement.charAt(at)) && "\"`[#@".indexOf(statement.charAt(at)) < 0
                || isWordAt(statement, at, "FROM") || isWordAt(statement, at, "AS")) {
            return false;
        }
        for (int i = at; i < statement.length(); i++) {
            if (!isWord(statement.charAt(i - 1)) && isWordAt(statement, i, "USING")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isWordAt(String statement, int position, String word) {
        int end = position + word.length();
        return statement.regionMatches(true, position, word, 0, word.length())
                && (end >= statement.length() || !isWord(statement.charAt(end)));
    }

    /// The next character behind `position` that is not blank, or 0.
    private static char next(String statement, int position) {
        for (int i = position + 1; i < statement.length(); i++) {
            if (statement.charAt(i) > ' ') {
                return statement.charAt(i);
            }
        }
        return 0;
    }

    private static boolean contains(String[] words, String word) {
        for (String each : words) {
            if (each.equalsIgnoreCase(word)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isWord(char c) {
        return c == '_' || c == '$' || c >= '0' && c <= '9' || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c > 127;
    }

    private static void refuseSynced(String table, Map<String, String> synced) {
        for (Map.Entry<String, String> entity : synced.entrySet()) {
            if (entity.getKey().equalsIgnoreCase(table)) {
                throw new PersistenceException("Native SQL cannot change the @Synced entity "
                        + entity.getValue() + ", and this names its table outside of a subquery in a condition"
                        + " or a value: a change would not be sent. Use JPQL or the entity itself.");
            }
        }
    }

    /// Marks the writes made so far, for [#forgetWritesSince].
    public long markWrites() {
        return ((long) written.size() << 32) | rowChanges.size();
    }

    /// Forgets the writes made after `mark`: the caller rolled the connection
    /// back to a savepoint, so those rows are gone and nobody may be told of them.
    /// So is what kept the transaction from being committed, which came after: a
    /// savepoint is not set in one that cannot be.
    public void forgetWritesSince(long mark) {
        rollbackOnly = false;
        truncate(written, (int) (mark >>> 32));
        truncate(rowChanges, (int) mark);
    }

    private static void truncate(List<?> list, int size) {
        while (list.size() > size) {
            list.remove(list.size() - 1);
        }
    }

    private void noteWritten(EntityModel<?> model, Object entity, int event) {
        if (commitObserver != null) {
            written.add(new Written(model, entity, event, commitObserver.noted(this, model)));
        }
    }
    /// Tells the commit observer what the last transaction wrote.
    public void tellCommitted() {
        if (written.isEmpty()) {
            return;
        }
        Written[] all = written.toArray(new Written[written.size()]);
        written.clear();
        CommitObserver observer = commitObserver;
        if (observer == null) {
            return;
        }
        // Every write is delivered even if one observer call throws; the first
        // failure then reaches the caller, after the commit it cannot undo.
        RuntimeException first = null;
        for (Written w : all) {
            try {
                observer.committed(w.model, w.entity, w.event, w.note);
            } catch (RuntimeException e) {
                if (first == null) {
                    first = e;
                }
            }
        }
        if (first != null) {
            throw first;
        }
    }
    private static final class Written {
        final EntityModel<?> model;
        final Object entity;
        final int event;
        final Object note;
        Written(EntityModel<?> model, Object entity, int event, Object note) {
            this.model = model;
            this.entity = entity;
            this.event = event;
            this.note = note;
        }
    }
    @Override
    public boolean isTransactionActive() {
        return transaction;
    }
    @Override
    public boolean isRollbackOnly() {
        return rollbackOnly;
    }
    /// Makes this a read-only unit of work: queries stop flushing first. Commit
    /// and an explicit [#flush()] still write, and so does persisting an entity
    /// whose key the database assigns. The backend sets it for
    /// `@Transactional(readOnly = true)`.
    public void setManualFlush(boolean manualFlush) {
        this.manualFlush = manualFlush;
    }
    /// True when queries do not flush first; see [#setManualFlush(boolean)].
    public boolean isManualFlush() {
        return manualFlush;
    }
    @Override
    public boolean contains(Object entity) {
        check();
        Entry entry = entries.get(entity);
        return entry != null && !entry.removed;
    }
    @Override
    public void detach(Object entity) {
        check();
        detach(entity, new IdentityHashMap<Object, Boolean>());
    }
    private void detach(Object entity, IdentityHashMap<Object, Boolean> visited) {
        if (visited.put(entity, Boolean.TRUE) != null) {
            return;
        }
        Entry entry = entries.get(entity);
        if (entry == null) {
            return;
        }
        EntityState state = state(entity);
        Relationship[] relations = entry.model.relationships();
        for (int i = 0; i < relations.length; i++) {
            if ((relations[i].cascade & Relationship.DETACH) == 0 || (state != null && !state.loaded[i])) {
                continue;
            }
            Object value = entry.model.relation(entity, i);
            if (value == null) {
                continue;
            }
            if (relations[i].many) {
                for (Object child : relatedValues(value)) {
                    detach(child, visited);
                }
            } else {
                detach(value, visited);
            }
        }
        detachOne(entity);
    }
    private void detachOne(Object entity) {
        Entry entry = entries.remove(entity);
        if (entry != null) {
            waiting.remove(entry);
            identities.remove(new Key(entry.model.hierarchyRoot().getName(),
                    entry.snapshot == null ? entry.initialId : entry.model.identifierFromRow(entry.snapshot)));
        }
        EntityState state = state(entity);
        if (state != null) {
            state.attached = false;
            state.session = null;
        }
        valueStates.remove(entity);
    }
    @Override
    public void clear() {
        checkOpen();
        boundTenant = null;
        for (Object entity : entries.keySet()) {
            EntityState state = state(entity);
            if (state != null) {
                state.attached = false;
                state.session = null;
            }
        }
        entries.clear();
        waiting.clear();
        keyWanted = false;
        identities.clear();
        valueStates.clear();
        forwards.clear();
    }
    @Override
    public void close() {
        if (closed) {
            return;
        }
        try {
            if (transaction) {
                rollbackTransaction();
            }
        } finally {
            clear();
            closed = true;
            try {
                sql.close();
            } catch (IOException e) {
                throw failure(e);
            }
        }
    }
    @Override
    public <T> T find(Class<T> type, Object id) {
        check();
        EntityModel<T> model = model(type);
        if (id == null) {
            throw new IllegalArgumentException("id is null");
        }
        Object[] keyValues = model.keyValues(id);
        Key key = new Key(
                model.hierarchyRoot().getName(), keyValues.length == 1 ? keyValues[0] : Identifier.of(keyValues));
        Object cached = identities.get(key);
        if (cached != null) {
            checkManagedIdentity(entries.get(cached));
            return entries.get(cached).removed || !type.isInstance(cached) ? null : (T) cached;
        }
        autoFlush();
        List<Object[]> rows = read(select(model) + " WHERE " + keyCondition(model, null), keyValues, kinds(model));
        return rows.isEmpty() ? null : hydrate(model, rows.get(0));
    }
    /// Finds a row by its key in the table itself. [#tableSource] makes a subquery
    /// of it for a tenant or a subtype, whose rows MySQL does not lock and SQL
    /// Server has no place for a lock in, so those conditions stand here.
    private String selectToLock(EntityModel model) {
        String filter = discriminatorCondition(model, null);
        return select(model, q(model.table())) + " WHERE " + keyCondition(model, null)
                + (filter.length() == 0 ? "" : " AND " + filter);
    }
    /// Reads or locks a row inside this session's transaction.
    @Override
    public <T> T find(Class<T> type, Object id, LockMode mode) {
        if (mode == null) {
            throw new IllegalArgumentException("lock mode is null");
        }
        if (mode == LockMode.NONE) {
            return find(type, id);
        }
        requireTransaction();
        String clause = sql.lockClause(mode);
        EntityModel<T> model = model(type);
        Object[] keyValues = model.keyValues(id);
        autoFlush();
        List<Object[]> rows =
                read(locked(selectToLock(model), clause), keyValues, kinds(model));
        if (rows.isEmpty()) {
            return null;
        }
        T cached = (T) identities.get(new Key(
                model.hierarchyRoot().getName(), keyValues.length == 1 ? keyValues[0] : Identifier.of(keyValues)));
        int version = model.versionIndex();
        if (cached != null && version >= 0 && !same(model.get(cached, version), rows.get(0)[version])) {
            rollbackOnly = true;
            throw new OptimisticLockException("Stale entity while acquiring lock: " + model.table());
        }
        return hydrate(model, rows.get(0));
    }
    @Override
    public void lock(Object entity, LockMode mode) {
        if (!contains(entity)) {
            throw new PersistenceException("lock requires a managed entity");
        }
        if (mode == null) {
            throw new IllegalArgumentException("lock mode is null");
        }
        if (mode != LockMode.NONE) {
            requireTransaction();
            sql.lockClause(mode);
        }
        checkManagedIdentity(entries.get(entity));
        EntityModel model = model(entity.getClass());
        if (find(model.type(), model.identifier(entity), mode) == null) {
            rollbackOnly = true;
            throw new OptimisticLockException("Row no longer exists");
        }
    }
    @Override
    public <T> void persist(T entity) {
        persistDepth++;
        try {
            persistInternal(entity, new IdentityHashMap<Object, Boolean>());
        } catch (RuntimeException error) {
            if (transaction) {
                rollbackOnly = true;
            }
            throw error;
        } finally {
            persistDepth--;
        }
        insertGenerated(entity);
    }
    /// Inserts what a finished [#persist] or [#merge] registered and only an
    /// INSERT can give a key: JPA providers do it inside the call, so the
    /// caller of `save()` reads the id from the entity it passed.
    ///
    /// An entity that cannot be written yet -- a required attribute is null, or a
    /// reference leads to a new entity nobody persisted -- waits for the flush,
    /// which reports it if it is still so by then. The caller may fill it in, or
    /// save the other entity, meanwhile.
    ///
    /// @param entity what the caller passed: it may have waited since an earlier call
    private void insertGenerated(Object entity) {
        if (persistDepth > 0 || mergeDepth > 0 || flushing) {
            return;
        }
        Entry own = entries.get(entity);
        boolean ownWaits = own != null && own.fresh && generatedKey(own.model);
        // Entities with keys of their own do not get here one by one: a batch of
        // them is not looked through again for each.
        if (rollbackOnly || !keyWanted && !ownWaits) {
            return;
        }
        List<Entry> candidates = new ArrayList<Entry>(waiting);
        if (ownWaits && !candidates.contains(own)) {
            candidates.add(own);
        }
        waiting.clear();
        keyWanted = false;
        List<Entry> inserted = new ArrayList<Entry>();
        boolean completed = false;
        // A callback's query must not flush a half-written graph, and what a
        // callback persists is the next flush's, as in flush() itself.
        flushing = true;
        try {
            int last = candidates.size() - 1;
            while (last >= 0 && !(generatedKey(candidates.get(last).model) && ready(candidates.get(last)))) {
                last--;
            }
            // What was persisted earlier goes first, whoever assigns its key: the
            // table may refer to it in a way no relationship of the model shows.
            for (int i = 0; i <= last; i++) {
                if (ready(candidates.get(i))) {
                    insert(candidates.get(i), inserted);
                }
            }
            for (Entry entry : inserted) {
                completeInsert(entry);
                entry.collectionsPending = true;
            }
            for (Entry entry : candidates) {
                if (entry.fresh && managed(entry) && !generatedKey(entry.model)) {
                    waiting.add(entry);
                }
            }
            completed = true;
        } finally {
            if (!completed) {
                rollbackOnly = true;
            }
            flushing = false;
        }
    }
    /// A callback may have detached it since it was persisted, and attached the
    /// entity again under another entry.
    private boolean managed(Entry entry) {
        return entries.get(entry.entity) == entry; //NOPMD CompareObjectsWithEquals - the same entry is meant
    }
    private boolean ready(Entry entry) {
        return entry.fresh && !entry.removed && managed(entry)
                && insertable(entry, new IdentityHashMap<Object, Boolean>());
    }
    /// Whether the database assigns the key and the session can hand it out: an
    /// immutable entity is written by merge(), which returns the keyed copy.
    private static boolean generatedKey(EntityModel model) {
        return model.attributes()[model.idIndex()].generated && !model.immutable();
    }
    /// Whether [#insert] could write the entity now, and every new entity it
    /// refers to with it.
    private boolean insertable(Entry entry, IdentityHashMap<Object, Boolean> visited) {
        if (!entry.fresh || entry.removed || visited.put(entry, Boolean.TRUE) != null) {
            return true;
        }
        stampTenant(entry);
        resolveTargets(entry);
        if (associationProblem(entry) != null) {
            return false;
        }
        Relationship[] relations = entry.model.relationships();
        for (int i = 0; i < relations.length; i++) {
            if (relations[i].column >= 0) {
                Entry dependency = entries.get(entry.model.relation(entry.entity, i));
                if (dependency != null && !insertable(dependency, visited)) {
                    return false;
                }
            }
        }
        return true;
    }
    private <T> void persistInternal(T entity, IdentityHashMap<Object, Boolean> visited) {
        persistInternal(entity, visited, true);
    }
    /// Registers `entity` and answers the instance the session now holds for
    /// it: `entity` itself, or for an immutable entity whose key came from a
    /// sequence, the copy that carries the key.
    private <T> T persistInternal(T entity, IdentityHashMap<Object, Boolean> visited, boolean cascade) {
        requireTransaction();
        if (entity == null) {
            throw new IllegalArgumentException("entity is null");
        }
        // A record reached through a relationship that still holds the instance
        // the session replaced by a copy is the copy's row, not a new one.
        Object forwarded = current(entity);
        if (!sameInstance(forwarded, entity) && entries.containsKey(forwarded)) {
            entity = (T) forwarded;
        }
        if (visited.put(entity, Boolean.TRUE) != null) {
            Entry visitedEntry = entries.get(entity);
            return visitedEntry == null ? entity : (T) visitedEntry.entity;
        }
        if (entries.containsKey(entity)) {
            Entry entry = entries.get(entity);
            entry.removed = false;
            if (cascade) {
                cascadePersist(entry, visited);
            }
            return entity;
        }
        EntityState previous = state(entity);
        if (previous != null && previous.attached && !sameInstance(previous.session, this)) {
            throw new PersistenceException("Entity already belongs to another session");
        }
        EntityModel<T> model = model((Class<T>) entity.getClass());
        // @PrePersist runs here, as JPA providers run it: inside persist(), before the
        // key is read or generated, so a callback may assign the key, and a callback
        // that refuses the row throws to the caller of save() -- not later, from
        // whichever flush or commit happens to write it, past the caller's catch.
        model.lifecycle(entity, 0);
        int id = model.idIndex();
        Object value = model.identifier(entity);
        if (model.generation() != 0) {
            if (value != null && (!(value instanceof Number) || ((Number) value).longValue() != 0)) {
                throw new PersistenceException("persist requires a new entity; use merge for detached entities");
            }
            try {
                entity = model.with(entity, id,
                        sql.nextIdentifier(model.generation(), model.generator(), model.attributes()[id].kind));
            } catch (IOException error) {
                rollbackOnly = true;
                throw failure(error);
            }
            value = model.identifier(entity);
        }
        if (model.attributes()[id].generated && value != null &&
                (!(value instanceof Number) || ((Number) value).longValue() != 0)) {
            throw new PersistenceException("persist requires a new entity; use merge for detached entities");
        }
        if (!model.attributes()[id].generated) {
            model.keyValues(value);
        }
        Entry e = new Entry(model, entity, null);
        e.fresh = true;
        e.initialId = value instanceof byte[] ? ((byte[]) value).clone() : value;
        e.prePersisted = true;
        if (!model.attributes()[id].generated) {
            claim(model, entity);
        }
        entries.put(entity, e);
        attachState(e, true, null);
        if (!flushing) {
            waiting.add(e);
            keyWanted |= generatedKey(model);
        }
        if (cascade) {
            cascadePersist(e, visited);
        }
        return entity;
    }
    @Override
    public <T> T save(T entity) {
        if (entity == null) {
            throw new IllegalArgumentException("entity is null");
        }
        if (entries.containsKey(entity)) {
            return merge(entity);
        }
        EntityModel<T> model = model((Class<T>) entity.getClass());
        if (!model.immutable() && isNewEntity(model, entity)) {
            // Spring Data persists a new entity rather than merging it: merging
            // would copy it into a fresh managed instance and leave the caller's
            // object detached and without its generated key, so a second save
            // of the same object inserted a second row (issue 6240).
            persist(entity);
            return entity;
        }
        return merge(entity);
    }
    private static <T> boolean isNewEntity(EntityModel<T> model, T entity) {
        Object id = model.identifier(entity);
        if (id == null) {
            return true;
        }
        boolean generated = model.attributes()[model.idIndex()].generated || model.generation() != 0;
        return generated && id instanceof Number && ((Number) id).longValue() == 0;
    }
    @Override
    public <T> T merge(T entity) {
        // Relationship lookups must not flush a partially copied merge graph.
        T merged;
        mergeDepth++;
        try {
            merged = merge(entity, new IdentityHashMap<Object, Object>());
        } catch (RuntimeException error) {
            if (transaction) {
                rollbackOnly = true;
            }
            throw error;
        } finally {
            mergeDepth--;
        }
        Entry entry = merged == null ? null : entries.get(merged);
        if (entry == null || !entry.model.immutable() || mergeDepth > 0) {
            insertGenerated(merged);
            return merged;
        }
        // AN IMMUTABLE ENTITY IS WRITTEN THROUGH. A record cannot be handed back
        // and then completed at the next flush, the way a mutable entity has
        // its generated key and version written into it: the caller holds a
        // value, and a later flush could only replace the session's copy, never
        // theirs. So the row is written now, and the answer is the copy that
        // carries everything the database decided -- the key, the version --
        // which is the instance to keep and to pass to the next merge. Merging
        // the stale one again fails on its version, as a stale detached entity
        // does.
        flush();
        return (T) entry.entity;
    }
    private <T> T merge(T entity, IdentityHashMap<Object, Object> merging) {
        requireTransaction();
        if (merging.containsKey(entity)) {
            return (T) merging.get(entity);
        }
        if (entity == null) {
            throw new IllegalArgumentException("entity is null");
        }
        if (entries.containsKey(entity)) {
            Entry entry = entries.get(entity);
            if (entry.removed) {
                throw new PersistenceException("Cannot merge a removed entity");
            }
            merging.put(entity, entity);
            T current = (T) mergeRelations(entry.model, entity, entity, merging);
            merging.put(entity, current);
            return current;
        }
        EntityModel<T> model = model((Class<T>) entity.getClass());
        Object id = model.identifier(entity);
        boolean generated = model.attributes()[model.idIndex()].generated || model.generation() != 0;
        T managed = id == null || (generated && id instanceof Number && ((Number) id).longValue() == 0)
                            ? null
                            : find(model.type(), id);
        if (managed == null) {
            int version = model.versionIndex();
            Object incomingVersion = version < 0 ? null : model.get(entity, version);
            if (incomingVersion instanceof Number && ((Number) incomingVersion).longValue() != 0) {
                throw new OptimisticLockException("Detached row no longer exists: " + model.table());
            }
            if (generated && id != null && (!(id instanceof Number) || ((Number) id).longValue() != 0)) {
                throw new OptimisticLockException("Detached row no longer exists: " + model.table());
            }
            if (model.immutable()) {
                // A value needs no copy of its own: the caller's instance
                // is registered as it is.
                managed = entity;
            } else {
                managed = model.create();
                copy(model, entity, managed);
            }
            // Register the copy without traversing constructor-created relations.
            // Flush cascades only after the entire source graph has been copied.
            managed = persistInternal(managed, new IdentityHashMap<Object, Boolean>(), false);
        } else {
            int version = model.versionIndex();
            if (version >= 0 && !same(model.get(entity, version), model.get(managed, version))) {
                throw new OptimisticLockException("Stale entity: " + model.table());
            }
            if (model.immutable()) {
                // The incoming value takes the managed one's place; the flush
                // diffs it against the snapshot like any other change.
                Entry entry = entries.get(managed);
                readReplacedRelations(entry, entity);
                replace(entry, entity);
                managed = entity;
            } else {
                copy(model, entity, managed);
            }
        }
        merging.put(entity, managed);
        managed = (T) mergeRelations(model, entity, managed, merging);
        merging.put(entity, managed);
        return managed;
    }
    /// Before `incoming` takes a managed record's place: reads every relationship
    /// it carries a holder of its own for that the flush diffs against what was
    /// stored -- a to-many, or the inverse side of a to-one that removes orphans.
    /// Left unread, the stored targets were never recorded, and the flush saw
    /// nothing to unlink or delete.
    private void readReplacedRelations(Entry entry, Object incoming) {
        Relationship[] relations = entry.model.relationships();
        for (int i = 0; i < relations.length; i++) {
            Relationship relation = relations[i];
            if (relation.element || !(relation.many || relation.orphanRemoval && relation.column < 0)) {
                continue;
            }
            Object replacing = entry.model.holder(incoming, i);
            if (replacing != entry.model.holder(entry.entity, i)) { //NOPMD CompareObjectsWithEquals - identity is the point
                initialize(entry.entity, i);
            }
        }
    }
    /// Answers the managed instance, which is a copy when a record could not
    /// take a merged value in place.
    private Object mergeRelations(EntityModel model, Object entity, Object managed,
            IdentityHashMap<Object, Object> merging) {
        Relationship[] relations = model.relationships();
        EntityState sourceState = state(entity);
        boolean self = sameInstance(entity, managed);
        for (int i = 0; i < relations.length; i++) {
            if (sourceState != null && !sourceState.loaded[i]) {
                continue;
            }
            Relationship relation = relations[i];
            // A managed source already owns its values; only MERGE cascades
            // need traversal. In particular, leave unloaded associations alone.
            if (self && (relation.element || (relation.cascade & Relationship.MERGE) == 0)) {
                continue;
            }
            Object value = model.relation(entity, i);
            if (relation.element) {
                List rows = elementRows(relation, value);
                List copy = new ArrayList();
                Map mapping = new LinkedHashMap();
                for (Object item : rows) {
                    ElementRow row = (ElementRow) item;
                    Object element = Elements.read(relation.target, row.value);
                    if (relation.mapKey.length() > 0) {
                        mapping.put(row.key, element);
                    } else {
                        copy.add(element);
                    }
                }
                initialize(managed, i);
                managed = install(model, managed, i, relation.mapKey.length() > 0 ? mapping : copy);
                continue;
            }
            if (relation.many && value != null) {
                List children = new ArrayList();
                for (Object child : relatedValues(value)) {
                    children.add(mergeTarget(relation, child, merging));
                }
                value = children;
            } else if (value != null) {
                value = mergeTarget(relation, value, merging);
            }
            initialize(managed, i);
            managed = install(model, managed, i, value);
            EntityState targetState = state(managed);
            if (targetState != null) {
                targetState.loaded[i] = true;
            }
        }
        return managed;
    }
    private Object mergeTarget(Relationship relation, Object child, IdentityHashMap<Object, Object> merging) {
        if ((relation.cascade & Relationship.MERGE) != 0) {
            return merge(child, merging);
        }
        EntityModel target = model(relation.target);
        Object id = target.identifier(child);
        Object managed = id == null ? null : find(relation.target, id);
        if (managed == null) {
            throw new PersistenceException("Transient association without cascade MERGE: " + relation.field);
        }
        return managed;
    }
    @Override
    public void remove(Object entity) {
        try {
            removeInternal(entity);
        } catch (RuntimeException error) {
            if (transaction) {
                rollbackOnly = true;
            }
            throw error;
        }
    }
    private List<Object> removalTargets(Entry owner, int index) {
        initialize(owner.entity, index);
        Relationship relation = owner.model.relationships()[index];
        EntityModel target = model(relation.target);
        if (relation.mappedBy.length() > 0) {
            int inverse = target.relationIndex(relation.mappedBy);
            Relationship owning = target.relationships()[inverse];
            if (owning.column >= 0 || owning.many) {
                // The database snapshot may predate pending owning-side moves.
                // Hydration registers its rows; include incoming managed children
                // and exclude outgoing ones without flushing a removed/fresh owner.
                List<Object> result = new ArrayList<Object>();
                for (Entry child : new ArrayList<Entry>(entries.values())) {
                    if (!relation.target.isInstance(child.entity) || child.removed) {
                        continue;
                    }
                    EntityState state = state(child.entity);
                    boolean belongs;
                    if (state != null && !state.loaded[inverse]) {
                        belongs = !owner.fresh && (owning.many
                                ? owner.collections[index] != null && containsKey(owner.collections[index],
                                        target.identifier(child.entity))
                                : same(state.keys[inverse], owner.model.identifier(owner.entity)));
                    } else {
                        Object current = target.relation(child.entity, inverse);
                        if (owning.many) {
                            belongs = false;
                            if (current != null) {
                                for (Object currentOwner : relatedValues(current)) {
                                    if (sameOwner(owner, currentOwner)) {
                                        belongs = true;
                                        break;
                                    }
                                }
                            }
                        } else {
                            belongs = sameOwner(owner, current);
                        }
                    }
                    if (belongs) {
                        result.add(child.entity);
                    }
                }
                return result;
            }
        }
        Object value = owner.model.relation(owner.entity, index);
        List<Object> result = new ArrayList<Object>();
        if (value != null) {
            if (relation.many) {
                for (Object child : relatedValues(value)) {
                    result.add(child);
                }
            } else {
                result.add(value);
            }
        }
        return result;
    }
    private boolean sameOwner(Entry owner, Object currentOwner) {
        Entry managedOwner = entries.get(currentOwner);
        return sameInstance(currentOwner, owner.entity)
                || currentOwner != null && !owner.fresh && (managedOwner == null || !managedOwner.fresh)
                        && same(owner.model.identifier(currentOwner), owner.model.identifier(owner.entity));
    }
    private void removeInternal(Object entity) {
        requireTransaction();
        List<Entry> removal = new ArrayList<Entry>();
        collectRemoval(entity, new IdentityHashMap<Object, Boolean>(), removal);
        // Initialize the complete cascade graph while every owner can still be
        // found by eager back-references. Then mark it atomically for removal.
        for (Entry entry : removal) {
            entry.removed = true;
        }
        for (Entry entry : removal) {
            if (entry.fresh) {
                detachOne(entry.entity);
            }
        }
    }
    private void collectRemoval(Object entity, IdentityHashMap<Object, Boolean> visited, List<Entry> removal) {
        Entry entry = entries.get(entity);
        if (entry == null) {
            throw new PersistenceException("remove requires a managed entity");
        }
        if (entry.removed || visited.put(entity, Boolean.TRUE) != null) {
            return;
        }
        checkManagedIdentity(entry);
        removal.add(entry);
        Relationship[] relations = entry.model.relationships();
        for (int i = 0; i < relations.length; i++) {
            if ((relations[i].cascade & Relationship.REMOVE) == 0 && !relations[i].orphanRemoval) {
                continue;
            }
            for (Object child : removalTargets(entry, i)) {
                collectRemoval(child, visited, removal);
            }
        }
    }

    @Override
    public void refresh(Object entity) {
        check();
        refreshEntry(entity);
        try {
            refresh(entity, new IdentityHashMap<Object, Boolean>());
        } catch (RuntimeException error) {
            if (transaction) {
                rollbackOnly = true;
            }
            clear();
            throw error;
        }
    }
    private Entry refreshEntry(Object entity) {
        Entry entry = entries.get(entity);
        if (entry == null || entry.fresh || entry.removed) {
            throw new PersistenceException("refresh requires a persisted managed entity");
        }
        return entry;
    }
    private void refresh(Object entity, IdentityHashMap<Object, Boolean> visited) {
        if (visited.put(entity, Boolean.TRUE) != null) {
            return;
        }
        Entry entry = refreshEntry(entity);
        EntityModel model = entry.model;
        checkManagedIdentity(entry);
        List<Object[]> rows = read(select(model) + " WHERE " + keyCondition(model, null),
                model.keyValues(model.identifier(entity)), kinds(model));
        if (rows.isEmpty()) {
            if (transaction) {
                rollbackOnly = true;
            }
            throw new OptimisticLockException("Row no longer exists: " + model.table());
        }
        if (model.immutable()) {
            // The copy first, so the fresh state is bound to the holders it carries.
            replace(entry, model.hydrate(rows.get(0)));
            entity = entry.entity;
            attachState(entry, false, rows.get(0));
        } else {
            attachState(entry, false, rows.get(0));
            assign(model, entity, rows.get(0));
        }
        entry.snapshot = snapshot(model, entity);
        entry.stored = null;
        Relationship[] relations = model.relationships();
        loading++;
        try {
            for (int i = 0; i < relations.length; i++) {
                boolean cascade = (relations[i].cascade & Relationship.REFRESH) != 0;
                if (!relations[i].lazy || cascade) {
                    initialize(entity, i);
                    entity = entry.entity;
                }
                if (!cascade || !state(entity).loaded[i]) {
                    continue;
                }
                Object value = model.relation(entity, i);
                if (value == null) {
                    continue;
                }
                if (relations[i].many) {
                    for (Object child : relatedValues(value)) {
                        refresh(child, visited);
                    }
                } else {
                    refresh(value, visited);
                }
            }
            model.lifecycle(entity, 6);
        } finally {
            loading--;
        }
    }
    @Override
    public void flush() {
        requireTransaction();
        if (rollbackOnly) {
            throw new PersistenceException("Transaction requires rollback");
        }
        if (flushing) {
            return;
        }
        flushing = true;
        waiting.clear();
        keyWanted = false;
        boolean completed = false;
        try {
            List<Entry> inserted = new ArrayList<Entry>();
            int collectionsReady = 0;
            for (int pass = 0; ; pass++) {
                if (pass == 1000) {
                    throw new PersistenceException("Lifecycle callbacks did not reach a stable state");
                }
                int previous;
                do {
                    previous = entries.size();
                    for (Entry entry : new ArrayList<Entry>(entries.values())) {
                        if (!entry.removed) {
                            cascadePersist(entry);
                        }
                    }
                } while (previous != entries.size());
                int insertedBefore = inserted.size();
                insertPending(inserted);
                List<Entry> updated = new ArrayList<Entry>();
                for (Entry entry : new ArrayList<Entry>(entries.values())) {
                    int insertedIndex = inserted.indexOf(entry);
                    // Initial collection writes belong to INSERT. Scalars can
                    // already be dirty because a later callback changed them.
                    boolean checkCollections = !entry.collectionsPending
                            && (insertedIndex < 0 || insertedIndex < collectionsReady);
                    if (!entry.removed && update(entry, inserted, checkCollections)) {
                        updated.add(entry);
                    }
                }
                List<Entry> pending = new ArrayList<Entry>(entries.values());
                // Release old links before inserting moved children.
                for (Entry entry : pending) {
                    if (!entry.removed) {
                        syncCollections(entry, true);
                    }
                }
                for (Entry entry : pending) {
                    if (!entry.removed) {
                        syncCollections(entry, false);
                        entry.collectionsPending = false;
                    }
                }
                collectionsReady = inserted.size();
                for (Entry entry : updated) {
                    entry.model.lifecycle(entry.entity, 3);
                    noteWritten(entry.model, entry.entity, CommitObserver.UPDATED);
                }
                prepareDeletes();
                boolean deleted = false;
                for (Entry entry : new ArrayList<Entry>(entries.values())) {
                    if (entry.removed && entries.containsKey(entry.entity)) {
                        delete(entry);
                        deleted = true;
                    }
                }
                if (updated.isEmpty() && inserted.size() == insertedBefore && !deleted) {
                    break;
                }
            }
            completed = true;
        } finally {
            // Preserve rollback-only behavior without catching implicit generic
            // casts: ParparVM does not throw ClassCastException for those casts.
            if (!completed) {
                rollbackOnly = true;
            }
            flushing = false;
        }
    }
    /// Increments in SQL and refreshes an already managed instance.
    @Override
    public <T> boolean increment(Class<T> type, Object id, String field, long amount) {
        requireTransaction();
        EntityModel<T> model = model(type);
        int index = model.queryIndex(field);
        int version = model.versionIndex();
        Attribute a = model.attributes()[index];
        // updatable = false is not checked: as in JPA, it only keeps the column out of
        // the UPDATE dirty checking writes, and an increment is an explicit statement,
        // the way a JPQL bulk UPDATE of such a column is.
        if (a.id || a.version || !model.counter(index)) {
            throw new IllegalArgumentException("Counter must be a non-key integral field: " + field);
        }
        Object[] keyValues = model.keyValues(id);
        flush();
        // PostgreSQL otherwise infers INTEGER parameters, narrowing valid long deltas.
        String counter = numericOperand(q(a.column), Attribute.BIGINT);
        String operand = numericOperand("?", Attribute.BIGINT);
        String statement = "UPDATE " + q(model.table()) + " SET " + q(a.column) + " = " + counter + " + " + operand;
        if (version >= 0) {
            String v = q(model.attributes()[version].column);
            statement += ", " + v + " = " + v + " + 1";
        }
        long min = a.kind == Attribute.INTEGER ? Integer.MIN_VALUE : Long.MIN_VALUE;
        long max = a.kind == Attribute.INTEGER ? Integer.MAX_VALUE : Long.MAX_VALUE;
        long lower = amount < 0 ? min - amount : min;
        long upper = amount > 0 ? max - amount : max;
        if (lower > upper) {
            return false;
        }
        statement += " WHERE " + keyCondition(model, null) + " AND " + counter + " >= " + operand +
                     " AND " + counter + " <= " + operand;
        if (version >= 0) {
            statement += " AND " + q(model.attributes()[version].column) + " < " +
                         (model.attributes()[version].kind == Attribute.INTEGER ? Integer.MAX_VALUE : Long.MAX_VALUE);
        }
        String discriminator = discriminatorCondition(model, null);
        if (discriminator.length() > 0) {
            statement += " AND " + discriminator;
        }
        List<Object> arguments = new ArrayList<Object>();
        arguments.add(Long.valueOf(amount));
        arguments.addAll(Arrays.asList(keyValues));
        arguments.add(Long.valueOf(lower));
        arguments.add(Long.valueOf(upper));
        int changed;
        if (observesRows(model)) {
            String row = select(model, q(model.table())) + " WHERE " + keyCondition(model, null);
            changed = noted(model, affected(model, row, keyValues), statement, arguments.toArray());
        } else {
            changed = write(statement, arguments.toArray());
        }
        Object managed = identities.get(new Key(
                model.hierarchyRoot().getName(), keyValues.length == 1 ? keyValues[0] : Identifier.of(keyValues)));
        if (changed > 0 && managed != null) {
            refresh(managed);
        }
        return changed > 0;
    }
    @Override
    public <T> QueryImpl<T> query(Class<T> type) {
        check();
        return new QueryImpl<T>(this, model(type));
    }
    /// Creates missing tables and their constraints. Existing schemas require migrations.
    @Override
    public void createTables() {
        check();
        if (transaction) {
            throw new PersistenceException("Create schemas outside application transactions");
        }
        validateKeyWidths();
        List<String> created = new ArrayList<String>();
        List<ForeignKey> foreignKeys = new ArrayList<ForeignKey>();
        for (EntityModel<?> model : models.values()) {
            if (model.generation() != 0) {
                try {
                    sql.prepareGenerator(model.generation(), model.generator());
                } catch (IOException error) {
                    throw failure(error);
                }
            }
            if (!describe(model.table()).isEmpty()) {
                continue;
            }
            StringBuilder statement = new StringBuilder("CREATE TABLE ").append(q(model.table())).append(" (");
            Attribute[] attrs = model.attributes();
            for (int i = 0; i < attrs.length; i++) {
                if (i > 0) {
                    statement.append(", ");
                }
                Attribute a = attrs[i];
                statement.append(q(a.column)).append(' ');
                if (a.generated) {
                    statement.append(sql.generatedKeyColumn(a.kind, q(a.column)));
                } else {
                    if (a.temporal == Attribute.TEMPORAL_TIMESTAMP && a.declaredType != null
                            && "mysql".equals(sql.dialect()) && "timestamp".equals(firstTypeToken(a.declaredType))) {
                        // The schema report refuses it right after: MySQL's
                        // TIMESTAMP ends in 2038.
                        throw new PersistenceException("A @Temporal(TIMESTAMP) field needs DATETIME(3) on MySQL, "
                                + "not " + a.declaredType + ": " + model.table() + "." + a.column);
                    }
                    statement.append(columnType(model, i)).append(collateClause(a))
                            .append(a.nullable && !a.id || looseText(a) ? "" : " NOT NULL");
                }
            }
            if (!attrs[model.idIndex()].generated) {
                statement.append(", PRIMARY KEY (").append(quoted(keyColumns(model))).append(')');
            }
            List<ForeignKey> keys = new ArrayList<ForeignKey>();
            for (Relationship relation : model.relationships()) {
                // A device has some of the rows of a synced entity, so one of
                // them can refer to a row that is not there.
                if (relation.column >= 0 && !(model.syncName() != null && sql.partialCopy())) {
                    keys.add(new ForeignKey(model.table(), foreignColumns(model, relation),
                            model(relation.target).table(), keyColumns(model(relation.target))));
                }
            }
            if ("sqlite".equals(sql.dialect())) {
                for (ForeignKey key : keys) {
                    statement.append(", ").append(foreignDeclaration(key));
                }
            } else {
                foreignKeys.addAll(keys);
            }
            write(statement.append(')').toString(), new Object[0]);
            created.add(model.table());
        }
        for (EntityModel<?> model : models.values()) {
            for (Relationship relation : model.relationships()) {
                if (!relation.many || relation.mappedBy.length() > 0 || !describe(relation.joinTable).isEmpty()) {
                    continue;
                }
                if (relation.element) {
                    createElementTable(model, relation, foreignKeys);
                    created.add(relation.joinTable);
                    continue;
                }
                EntityModel target = model(relation.target);
                String[] owner = joinColumns(relation.joinColumn, model);
                String[] child = joinColumns(relation.inverseJoinColumn, target);
                StringBuilder definition =
                        new StringBuilder("CREATE TABLE ").append(q(relation.joinTable)).append(" (");
                appendJoinDefinition(definition, owner, model);
                definition.append(", ");
                appendJoinDefinition(definition, child, target);
                if (relation.orderColumn.length() > 0) {
                    definition.append(", ").append(q(relation.orderColumn)).append(" INTEGER NOT NULL");
                }
                definition.append(", PRIMARY KEY (")
                        .append(quoted(owner))
                        .append(", ")
                        .append(relation.orderColumn.length() == 0 ? quoted(child) : q(relation.orderColumn))
                        .append(')');
                ForeignKey ownerKey = new ForeignKey(relation.joinTable, owner, model.table(), keyColumns(model));
                ForeignKey childKey = new ForeignKey(relation.joinTable, child, target.table(), keyColumns(target));
                if ("sqlite".equals(sql.dialect())) {
                    definition.append(", ")
                            .append(foreignDeclaration(ownerKey))
                            .append(", ")
                            .append(foreignDeclaration(childKey));
                } else {
                    foreignKeys.add(ownerKey);
                    foreignKeys.add(childKey);
                }
                write(definition.append(')').toString(), new Object[0]);
                created.add(relation.joinTable);
                createIndex(relation.joinTable, "", relation.unique, child);
            }
        }
        for (ForeignKey key : foreignKeys) {
            write("ALTER TABLE " + q(key.table) + " ADD " + foreignDeclaration(key), new Object[0]);
        }
        List<String> indexed = new ArrayList<String>();
        for (EntityModel<?> model : models.values()) {
            if (created.contains(model.table()) && !indexed.contains(model.table())) {
                indexed.add(model.table());
                for (Relationship relation : model.relationships()) {
                    if (relation.column >= 0) {
                        createIndex(model.table(), "", relation.unique, foreignColumns(model, relation));
                    }
                }
                for (Index index : model.indexes()) {
                    String[] fields = index.fields();
                    String[] columns = new String[fields.length];
                    StringBuilder terms = new StringBuilder();
                    if (fields.length == 0) {
                        throw new PersistenceException("An index needs at least one field");
                    }
                    for (int i = 0; i < fields.length; i++) {
                        int at = model.index(fields[i]);
                        Attribute attribute = model.attributes()[at];
                        columns[i] = attribute.column;
                        terms.append(i == 0 ? "" : ", ")
                                .append(sql.indexTerm(q(columns[i]), attribute.sqlKind(), stored(model, at)));
                    }
                    createIndex(model.table(), index.name, index.unique, columns, terms.toString());
                }
            }
        }
    }
    private List<Object[]> describe(String table) {
        try {
            return sql.describe(table);
        } catch (IOException error) {
            throw failure(error);
        }
    }
    private void validateKeyWidths() {
        for (EntityModel model : models.values()) {
            int primary = keyWidth(model, model.idIndexes());
            checkKeyWidth(model.table(), primary);
            for (Index index : model.indexes()) {
                int width = 0;
                for (String field : index.fields()) {
                    width += keyWidth(model, new int[] {model.index(field)});
                }
                checkKeyWidth(model.table(), width);
            }
            for (Relationship relation : model.relationships()) {
                if (relation.many && relation.mappedBy.length() == 0) {
                    // A map key is text; a keyed-by-value set's key ends in the
                    // value itself, sized by its kind like any other key column.
                    int suffix = relation.element ? (relation.mapKey.length() > 0 ? 1020
                            : keyedByValue(relation) ? (Elements.kind(relation.target) == Attribute.TEXT ? 1020 : 8) : 4)
                            : relation.orderColumn.length() > 0 ? 4
                            : keyWidth(model(relation.target), model(relation.target).idIndexes());
                    checkKeyWidth(relation.joinTable, primary + suffix);
                }
            }
        }
    }
    private int keyWidth(EntityModel model, int[] indexes) {
        int width = 0;
        for (int index : indexes) {
            Attribute attribute = model.attributes()[index];
            // Explicit declarations remain the application's schema contract.
            if (attribute.declaredType == null) {
                if (attribute.kind == Attribute.BLOB && "mysql".equals(sql.dialect())) {
                    throw new PersistenceException("MySQL/MariaDB binary keys and indexes require an explicit " +
                            "bounded column declaration: " + model.table() + "." + attribute.column);
                }
                // A @Temporal field is a native DATE/DATETIME column, not its TEXT storage.
                width += attribute.temporal != 0 ? 8 : attribute.kind == Attribute.TEXT ? 255 * 4
                        : attribute.kind == Attribute.INTEGER ? 4 : attribute.kind == Attribute.BOOLEAN ? 2 : 8;
            }
        }
        return width;
    }
    private void checkKeyWidth(String table, int width) {
        if (width > 3072) {
            throw new PersistenceException("Generated key exceeds the portable limit of 3072 bytes: " + table);
        }
    }
    private String columnType(EntityModel model, int index) {
        Attribute attr = model.attributes()[index];
        if (attr.declaredType != null) {
            return attr.declaredType;
        }
        if (attr.temporal != 0) {
            return temporalType(attr.temporal);
        }
        if (!keyColumn(model, index)) {
            return sql.columnType(attr.kind);
        }
        String declaration = sql.assignedKeyColumn(attr.kind);
        int end = declaration.indexOf(" PRIMARY KEY");
        return end < 0 ? sql.columnType(attr.kind) : declaration.substring(0, end).replace(" NOT NULL", "");
    }
    /// ` COLLATE <name>` for a `@Column(collation)` field, else empty.
    /// PostgreSQL names a collation as an identifier, which folds unquoted.
    private String collateClause(Attribute attr) {
        if (attr.collation == null) {
            return "";
        }
        // A hyphenated name (PostgreSQL's ICU collations, "und-x-icu") is
        // only valid quoted; every engine takes a quoted collation name.
        return " COLLATE " + ("postgresql".equals(sql.dialect()) || attr.collation.indexOf('-') >= 0
                ? q(attr.collation) : attr.collation);
    }
    /// Whether a found collation is the declared one. The PostgreSQL describe
    /// prefixes a nondeterministic one, which is part of what was declared.
    /// PostgreSQL reports no collation for a column that uses its type's
    /// default, which is the collation named "default" and matches only that;
    /// its names are quoted identifiers, so case matters. SQLite reports a
    /// collation for key columns only, so there an unknown one passes.
    static boolean declaredCollation(String declared, String found, boolean postgresql) {
        if (found == null) {
            return !postgresql || "default".equals(declared);
        }
        String name = found.startsWith("nondeterministic ") ? found.substring(17) : found;
        if (postgresql) {
            return declared.equals(name);
        }
        return declared.equalsIgnoreCase(name);
    }
    /// The native column of a @Temporal field. DATETIME rather than TIMESTAMP on
    /// MySQL: its TIMESTAMP ends in 2038 and, unless explicit_defaults_for_timestamp
    /// is on, gives the first such column an ON UPDATE CURRENT_TIMESTAMP that
    /// would overwrite the value on every update. Millisecond precision, which
    /// is what a Date holds; SQLite stores the text whatever the type says.
    private String temporalType(int temporal) {
        if (temporal == Attribute.TEMPORAL_DATE) {
            return "DATE";
        }
        String dialect = sql.dialect();
        if ("sqlserver".equals(dialect)) {
            // TIMESTAMP is a row version here, not a date.
            return "DATETIME2(3)";
        }
        return "postgresql".equals(dialect) ? "TIMESTAMP(3)" : "mysql".equals(dialect) ? "DATETIME(3)" : "TIMESTAMP";
    }

    /// Whether an existing column can hold what the mapping stores. A @Temporal
    /// field on SQLite also accepts a TEXT column: SQLite has no date type, and
    /// schemas written for it commonly declare their dates as TEXT. Elsewhere
    /// the column has to be the same temporal kind: a DATE column drops the
    /// time of a timestamp, and a DATE mapping drops the time it reads from a
    /// timestamp column.
    private boolean storageCompatible(EntityModel model, int index, String found, String expected) {
        Attribute attr = model.attributes()[index];
        int family = typeFamily(found);
        if ("sqlite".equals(sql.dialect())) {
            // TEXT holds either kind; a declared DATE or TIMESTAMP says which
            // one the stored values are, and a DATE mapping would floor a
            // timestamp to midnight.
            if (attr.temporal != 0 && family == 5) {
                return temporalKind(found) == attr.temporal;
            }
            return family == typeFamily(expected) || attr.temporal != 0 && family == 2;
        }
        if (attr.temporal == Attribute.TEMPORAL_TIMESTAMP && "mysql".equals(sql.dialect())
                && "timestamp".equals(firstTypeToken(found))) {
            // MySQL's TIMESTAMP ends in 2038; a Date the converter accepts
            // would be rejected or coerced. DATETIME is what the mapping needs.
            return false;
        }
        if (family == 1 && !integralCompatible(found, attr, model.minimumIntegralValue(index),
                model.maximumIntegralValue(index))) {
            return false;
        }
        if (family == 3 && attr.kind == Attribute.REAL && exactDecimal(found)) {
            // DECIMAL and NUMERIC round to their scale, overflow their
            // precision and hold no NaN or infinity, whatever the field is.
            return false;
        }
        if (family == 3 && attr.kind == Attribute.REAL && !model.singlePrecision(index) && singleFloat(found)) {
            // A double rounds to float precision, or overflows, in a REAL or
            // FLOAT column.
            return false;
        }
        if (attr.temporal == Attribute.TEMPORAL_TIMESTAMP && family == 5
                && temporalKind(found) == Attribute.TEMPORAL_TIMESTAMP && fractionDigits(found) < 3
                && (attr.declaredType == null || fractionDigits(attr.declaredType) > fractionDigits(found))) {
            // The converter writes milliseconds; DATETIME or TIMESTAMP(0)
            // rounds them away, so a value does not read back as written.
            // Declaring the coarser type, as `@Column(type = "DATETIME")`,
            // accepts that: the converter truncates to it (see Values).
            return false;
        }
        if (family == 4 && binaryCapacity(found) < binaryCapacity(expected)) {
            // The same for bytes: the mapping's LONGBLOB or BYTEA takes more
            // than a BLOB, TINYBLOB or bounded VARBINARY can hold.
            return false;
        }
        if (family == 2 && textCapacity(found) < (attr.declaredType == null && keyColumn(model, index)
                ? Math.min(255, textCapacity(expected)) : textCapacity(expected))) {
            // A bounded column under a mapping that writes longer text is
            // rejected by PostgreSQL and strict MySQL, and truncated by
            // permissive MySQL. Undeclared text keys are held to 255
            // characters (validateTextKey), so that is all they need.
            return false;
        }
        return family == typeFamily(expected) && (attr.temporal == 0 || family != 5 || temporalKind(found) == attr.temporal);
    }

    /// The @Temporal kind a date/time column holds: TEMPORAL_DATE for a date,
    /// TEMPORAL_TIMESTAMP for one with a time of day, and 0 for a time-only
    /// column, which holds neither.
    private int temporalKind(String type) {
        String token = firstTypeToken(type);
        if ("date".equals(token)) {
            return Attribute.TEMPORAL_DATE;
        }
        return token.startsWith("time") && !token.startsWith("timestamp") ? 0 : Attribute.TEMPORAL_TIMESTAMP;
    }

    private boolean keyColumn(EntityModel model, int index) {
        Attribute attr = model.attributes()[index];
        if (attr.id) {
            return true;
        }
        for (Index definition : model.indexes()) {
            for (String field : definition.fields()) {
                if (field.equals(attr.field)) {
                    return true;
                }
            }
        }
        for (Relationship relation : model.relationships()) {
            if (relation.column >= 0 && index >= relation.column &&
                    index < relation.column + model(relation.target).idIndexes().length) {
                return true;
            }
        }
        return false;
    }
    private static int characterCount(String value) {
        int count = 0;
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            if (current >= '\ud800' && current <= '\udbff' && i + 1 < value.length()) {
                char next = value.charAt(i + 1);
                if (next >= '\udc00' && next <= '\udfff') {
                    i++;
                }
            }
            count++;
        }
        return count;
    }
    private void validateTextKey(EntityModel model, int index, Object value) {
        Attribute attr = model.attributes()[index];
        if (value == null && looseText(attr)) {
            throw new PersistenceException("Required attribute is null: " + model.table() + "." + attr.column);
        }
        if (attr.kind == Attribute.TEXT && attr.declaredType == null && value instanceof String
                && ((String) value).length() > 255 && keyColumn(model, index)
                && characterCount((String) value) > 255) {
            throw new PersistenceException("Text key exceeds the portable limit of 255 characters: "
                    + model.table() + "." + attr.column);
        }
    }
    private boolean columnNameMatches(String mapped, String actual) {
        return "postgresql".equals(sql.dialect()) ? mapped.equals(actual) : mapped.equalsIgnoreCase(actual);
    }
    private String constraintName(String prefix, String table, String[] columns) {
        StringBuilder text = new StringBuilder(table);
        for (String column : columns) {
            text.append('/').append(column);
        }
        return "cn1_" + prefix + "_" + Integer.toHexString(text.toString().hashCode());
    }
    private String foreignDeclaration(ForeignKey key) {
        String statement = "CONSTRAINT " + q(constraintName("fk", key.table, key.columns)) + " FOREIGN KEY (" +
                           quoted(key.columns) + ") REFERENCES " + q(key.target) + " (" + quoted(key.targetColumns) +
                           ")";
        if (!immediateForeignKeys()) {
            statement += " DEFERRABLE INITIALLY DEFERRED";
        }
        return statement;
    }
    private void createIndex(String table, String name, boolean unique, String[] columns) {
        createIndex(table, name, unique, columns, quoted(columns));
    }
    private void createIndex(String table, String name, boolean unique, String[] columns, String terms) {
        if (name.length() == 0) {
            name = constraintName(unique ? "unique" : "index", table, columns);
        }
        write("CREATE " + (unique ? "UNIQUE " : "") + "INDEX " + q(name) + " ON " + q(table) + " (" + terms +
                        ")",
                new Object[0]);
    }
    private static final class ForeignKey {
        final String table;
        final String target;
        final String[] columns;
        final String[] targetColumns;
        ForeignKey(String table, String[] columns, String target, String[] targetColumns) {
            this.table = table;
            this.columns = columns;
            this.target = target;
            this.targetColumns = targetColumns;
        }
    }
    /// Read-only validation of mapped columns, nullability, storage types, and primary keys.
    @Override
    public void validateSchema() {
        SchemaReport report = schemaReport();
        if (!report.isCompatible()) {
            throw new PersistenceException("Schema validation failed:\n" + report);
        }
    }

    /// A missing table or column is a migration: the mapping is right and the
    /// schema is behind it. Nullability is reported apart, since a schema may be
    /// stricter than its mapping on purpose. A storage-type or key mismatch is not -- the
    /// existing column holds something this mapping would misread or refuse to
    /// write, so the MAPPING has to change. An existing native TIMESTAMP column
    /// against a plain Date field is the case that matters: converting it to
    /// epoch milliseconds would be a silent rewrite of the data, so it is
    /// reported for the developer to map with @Temporal instead.
    @Override
    public SchemaReport schemaReport() {
        check();
        List<SchemaReport.Issue> errors = new ArrayList<SchemaReport.Issue>();
        for (EntityModel model : models.values()) {
            List<Object[]> columns = describe(model.table());
            if (columns.isEmpty()) {
                errors.add(new SchemaReport.Issue(SchemaReport.Kind.MIGRATION_REQUIRED, model.table(), null,
                        "Missing table " + model.table()));
                continue;
            }
            Attribute[] attrs = model.attributes();
            for (int i = 0; i < attrs.length; i++) {
                Attribute attr = attrs[i];
                Object[] found = null;
                for (Object[] column : columns) {
                    if (columnNameMatches(attr.column, (String) column[0])) {
                        found = column;
                        break;
                    }
                }
                String name = model.table() + "." + attr.column;
                if (found == null) {
                    errors.add(new SchemaReport.Issue(SchemaReport.Kind.MIGRATION_REQUIRED, model.table(),
                            attr.column, "Missing column " + name));
                    continue;
                }
                boolean primary = ((Number) found[3]).intValue() != 0;
                boolean required = ((Number) found[2]).intValue() != 0 || primary && !"sqlite".equals(sql.dialect());
                if (primary != attr.id) {
                    errors.add(new SchemaReport.Issue(SchemaReport.Kind.UNSUPPORTED, model.table(), attr.column,
                            "Primary key mismatch on " + name));
                }
                if (attr.nullable == required && !(looseText(attr) && !required)) {
                    errors.add(new SchemaReport.Issue(SchemaReport.Kind.CONSTRAINT_MISMATCH, model.table(),
                            attr.column, (required ? "Unexpected NOT NULL on " : "Missing NOT NULL on ") + name));
                }
                // A unique index refuses the second of two values it finds
                // equal, so its text columns need the same collation as a key.
                // Other text columns keep theirs: a case-insensitive default
                // collation is what most existing MySQL schemas use, and it
                // changes how a query matches and sorts, not what is stored or
                // read back, so adopting such a schema keeps its semantics.
                boolean distinct = attr.id || uniqueIndexed(model, attr);
                String role = attr.id ? "Identifier " : "Unique column ";
                if (attr.collation != null && found.length > 5 && !declaredCollation(attr.collation, (String) found[5], "postgresql".equals(sql.dialect()))) {
                    errors.add(new SchemaReport.Issue(SchemaReport.Kind.UNSUPPORTED, model.table(), attr.column,
                            name + " uses collation " + found[5] + ", not the declared " + attr.collation));
                }
                // A declared collation is the application's choice of key
                // equality, as in Hibernate.
                if (distinct && attr.kind == Attribute.TEXT && found.length > 5 && attr.collation == null
                        && !distinctKeyCollation((String) found[5])) {
                    errors.add(new SchemaReport.Issue(SchemaReport.Kind.UNSUPPORTED, model.table(), attr.column,
                            role + name + " uses collation " + found[5]
                            + ", which folds case or pads; keys need a case-sensitive NO PAD collation"));
                }
                if (distinct && attr.kind == Attribute.TEXT && blankPadded((String) found[1])) {
                    errors.add(new SchemaReport.Issue(SchemaReport.Kind.UNSUPPORTED, model.table(), attr.column,
                            role + name + " is a blank-padded " + found[1]
                            + " column, under which \"a\" and \"a \" are one key; keys need VARCHAR or TEXT"));
                }
                if (attr.kind == Attribute.TEXT && attr.temporal == 0 && found.length > 5
                        && !unicodeCharset((String) found[1], (String) found[5])) {
                    errors.add(new SchemaReport.Issue(SchemaReport.Kind.UNSUPPORTED, model.table(), attr.column,
                            name + " uses collation " + found[5] + ", whose character set cannot hold every String"));
                }
                if (found.length > 7) {
                    // An insert omits a generated id and names every other column.
                    if (attr.generated && ((Number) found[6]).intValue() == 0) {
                        errors.add(new SchemaReport.Issue(SchemaReport.Kind.UNSUPPORTED, model.table(), attr.column,
                                "The database does not generate " + name + ", which the mapping leaves to it"));
                    } else if (!attr.generated && ((Number) found[7]).intValue() != 0) {
                        errors.add(new SchemaReport.Issue(SchemaReport.Kind.UNSUPPORTED, model.table(), attr.column,
                                "The database generates " + name + " itself and refuses or overwrites what the mapping writes"));
                    }
                }
                String expected = columnType(model, i);
                if (!storageCompatible(model, i, (String) found[1], expected)) {
                    errors.add(new SchemaReport.Issue(SchemaReport.Kind.UNSUPPORTED, model.table(), attr.column,
                            "Storage type mismatch on " + name + ": the column is " + found[1]
                            + ", the mapping stores " + expected));
                }
            }
            for (Object[] column : columns) {
                unmappedRequired(errors, model.table(), column, attrs);
                if (((Number) column[3]).intValue() != 0) {
                    boolean mapped = false;
                    for (Attribute attr : attrs) {
                        if (attr.id && columnNameMatches(attr.column, (String) column[0])) {
                            mapped = true;
                        }
                    }
                    if (!mapped) {
                        errors.add(new SchemaReport.Issue(SchemaReport.Kind.UNSUPPORTED, model.table(),
                                (String) column[0], "Unmapped primary key column " + model.table() + "." + column[0]));
                    }
                }
            }
        }
        for (EntityModel owner : models.values()) {
            for (Relationship relation : owner.relationships()) {
                if (relation.many && relation.mappedBy.length() == 0) {
                    List<Object[]> columns = describe(relation.joinTable);
                    if (columns.isEmpty()) {
                        errors.add(new SchemaReport.Issue(SchemaReport.Kind.MIGRATION_REQUIRED, relation.joinTable,
                                null, "Missing collection table " + relation.joinTable));
                        continue;
                    }
                    List<Attribute> expected = new ArrayList<Attribute>();
                    collectionKeys(expected, joinColumns(relation.joinColumn, owner), owner, true);
                    Attribute element = null;
                    if (relation.element) {
                        boolean keyed = keyedByValue(relation);
                        element = new Attribute("", relation.inverseJoinColumn, Elements.kind(relation.target),
                                keyed, false, !keyed, false,
                                relation.elementType.length() == 0 ? null : relation.elementType);
                        expected.add(element);
                        if (relation.mapKey.length() > 0) {
                            expected.add(new Attribute("", relation.mapKey, Attribute.TEXT, true, false, false, false));
                        }
                    } else {
                        EntityModel target = model(relation.target);
                        collectionKeys(expected, joinColumns(relation.inverseJoinColumn, target), target,
                                relation.orderColumn.length() == 0);
                    }
                    if (relation.orderColumn.length() > 0) {
                        expected.add(new Attribute("", relation.orderColumn, Attribute.INTEGER,
                                !relation.element || relation.mapKey.length() == 0, false, false, false));
                    }
                    validateCollectionColumns(relation.joinTable, expected, columns, errors, element,
                            relation.target);
                }
            }
        }
        return new SchemaReport(errors);
    }
    private void collectionKeys(List<Attribute> expected, String[] names, EntityModel model, boolean primary) {
        int[] ids = model.idIndexes();
        for (int i = 0; i < names.length; i++) {
            Attribute id = model.attributes()[ids[i]];
            expected.add(new Attribute("", names[i], id.kind, primary, false, false, false, id.declaredType, 0,
                    true, true, id.collation));
        }
    }
    /// `element` is the value column of an element collection, null
    /// otherwise; it is checked against the range of `elementType`, which is
    /// narrower than the BIGINT every integral element is stored as.
    private void validateCollectionColumns(String table, List<Attribute> expected, List<Object[]> columns,
            List<SchemaReport.Issue> errors, Attribute element, Class elementType) {
        for (Attribute attr : expected) {
            Object[] found = null;
            for (Object[] column : columns) {
                if (columnNameMatches(attr.column, (String) column[0])) {
                    found = column;
                    break;
                }
            }
            String name = table + "." + attr.column;
            if (found == null) {
                errors.add(new SchemaReport.Issue(SchemaReport.Kind.MIGRATION_REQUIRED, table, attr.column,
                        "Missing collection column " + name));
                continue;
            }
            boolean primary = ((Number) found[3]).intValue() != 0;
            // SQLite lets a composite primary key column hold NULL, so only its
            // NOT NULL flag says the column is required there.
            boolean required = ((Number) found[2]).intValue() != 0 || primary && !"sqlite".equals(sql.dialect());
            if (attr.collation != null && found.length > 5 && !declaredCollation(attr.collation, (String) found[5], "postgresql".equals(sql.dialect()))) {
                errors.add(new SchemaReport.Issue(SchemaReport.Kind.UNSUPPORTED, table, attr.column,
                        "Collection column " + name + " uses collation " + found[5] + ", not the declared "
                        + attr.collation));
            }
            if (attr.id && attr.kind == Attribute.TEXT && found.length > 5 && attr.collation == null
                    && !distinctKeyCollation((String) found[5])) {
                errors.add(new SchemaReport.Issue(SchemaReport.Kind.UNSUPPORTED, table, attr.column,
                        "Collection key " + name + " uses collation " + found[5]
                        + ", which folds case or pads; keys need a case-sensitive NO PAD collation"));
            }
            if (attr.kind == Attribute.TEXT && attr.temporal == 0 && found.length > 5
                    && !unicodeCharset((String) found[1], (String) found[5])) {
                errors.add(new SchemaReport.Issue(SchemaReport.Kind.UNSUPPORTED, table, attr.column,
                        "Collection column " + name + " uses collation " + found[5]
                        + ", whose character set cannot hold every String"));
            }
            if (attr.id && attr.kind == Attribute.TEXT && blankPadded((String) found[1])) {
                errors.add(new SchemaReport.Issue(SchemaReport.Kind.UNSUPPORTED, table, attr.column,
                        "Collection key " + name + " is a blank-padded " + found[1]
                        + " column, under which \"a\" and \"a \" are one key; keys need VARCHAR or TEXT"));
            }
            if (found.length > 7 && ((Number) found[7]).intValue() != 0) {
                // Collection writes insert every mapped column.
                errors.add(new SchemaReport.Issue(SchemaReport.Kind.UNSUPPORTED, table, attr.column,
                        "The database generates " + name + " itself and refuses or overwrites what the mapping writes"));
            }
            if (attr.id != primary) {
                errors.add(new SchemaReport.Issue(SchemaReport.Kind.UNSUPPORTED, table, attr.column,
                        "Primary key mismatch on collection " + name));
            }
            if (attr.nullable == required) {
                errors.add(new SchemaReport.Issue(SchemaReport.Kind.CONSTRAINT_MISMATCH, table, attr.column,
                        "Nullability mismatch on collection " + name
                        + (required ? ": unexpected NOT NULL" : ": missing NOT NULL")));
            }
            String type = attr.declaredType == null ? sql.columnType(attr.kind) : attr.declaredType;
            int family = typeFamily((String) found[1]);
            boolean fits = (family != 1 || integralCompatible((String) found[1], attr,
                    minimum(attr, element, elementType), maximum(attr, element, elementType)))
                    && (family != 3 || attr.kind != Attribute.REAL || elementType == Float.class
                    && element != null && attr.column.equals(element.column) || !singleFloat((String) found[1]))
                    && (family != 3 || attr.kind != Attribute.REAL || !exactDecimal((String) found[1]));
            if (family != typeFamily(type) || !fits || family == 2 && textCapacity((String) found[1])
                    < (attr.id && attr.declaredType == null ? Math.min(255, textCapacity(type)) : textCapacity(type))) {
                errors.add(new SchemaReport.Issue(SchemaReport.Kind.UNSUPPORTED, table, attr.column,
                        "Storage type mismatch on collection " + name + ": the column is " + found[1]
                        + ", the mapping stores " + type));
            }
        }
        Attribute[] attrs = expected.toArray(new Attribute[expected.size()]);
        for (Object[] column : columns) {
            unmappedRequired(errors, table, column, attrs);
            if (((Number) column[3]).intValue() != 0) {
                boolean mapped = false;
                for (Attribute attr : expected) {
                    if (attr.id && columnNameMatches(attr.column, (String) column[0])) {
                        mapped = true;
                    }
                }
                if (!mapped) {
                    errors.add(new SchemaReport.Issue(SchemaReport.Kind.UNSUPPORTED, table, (String) column[0],
                            "Unmapped primary key column " + table + "." + column[0]));
                }
            }
        }
    }
    /// A NOT NULL column the mapping does not write and the database does not
    /// fill fails every insert, so it is reported rather than found at the
    /// first save. Primary key columns are reported on their own.
    private void unmappedRequired(List<SchemaReport.Issue> errors, String table, Object[] column,
            Attribute[] attrs) {
        if (((Number) column[2]).intValue() == 0 || ((Number) column[3]).intValue() != 0
                || column.length > 4 && ((Number) column[4]).intValue() != 0) {
            return;
        }
        for (Attribute attr : attrs) {
            if (columnNameMatches(attr.column, (String) column[0])) {
                return;
            }
        }
        errors.add(new SchemaReport.Issue(SchemaReport.Kind.CONSTRAINT_MISMATCH, table, (String) column[0],
                "Unmapped NOT NULL column without a default " + table + "." + column[0]));
    }
    /// The values an element of `elementType` stores, for the value column
    /// of an element collection (every integral element is stored as BIGINT).
    /// Boolean stores 0 and 1, Character its code unit.
    private static long minimum(Attribute attr, Attribute element, Class elementType) {
        if (element != null && attr.column.equals(element.column)) {
            if (elementType == Byte.class) {
                return Byte.MIN_VALUE;
            }
            if (elementType == Short.class) {
                return Short.MIN_VALUE;
            }
            if (elementType == Integer.class) {
                return Integer.MIN_VALUE;
            }
            if (elementType == Boolean.class || elementType == Character.class) {
                return 0;
            }
        }
        return attr.kind == Attribute.INTEGER ? Integer.MIN_VALUE : Long.MIN_VALUE;
    }
    private static long maximum(Attribute attr, Attribute element, Class elementType) {
        if (element != null && attr.column.equals(element.column)) {
            if (elementType == Boolean.class) {
                return 1;
            }
            if (elementType == Character.class) {
                return 65535;
            }
        }
        return -(minimum(attr, element, elementType) + 1);
    }
    /// Whether a text column pads to a fixed width -- CHAR, NCHAR, PostgreSQL's
    /// bpchar -- and so compares values that differ only in trailing spaces as
    /// equal whatever its collation. SQLite does not pad.
    private boolean blankPadded(String type) {
        if ("sqlite".equals(sql.dialect())) {
            return false;
        }
        String[] tokens = split(asciiLower(type).replace('(', ' '), ' ');
        if (tokens.length == 0) {
            return false;
        }
        String token = tokens[0];
        if ("national".equals(token) && tokens.length > 1) {
            token = tokens[1];
        }
        for (String t : tokens) {
            if ("varying".equals(t)) {
                return false;
            }
        }
        return " char character nchar bpchar ".contains(" " + token + " ");
    }
    /// Whether a MySQL text column stores every String the mapping writes. The
    /// backend talks utf8mb4, and latin1 or the three-byte utf8mb3 refuse (or,
    /// in permissive mode, replace with `?`) characters outside their range.
    /// The collation names its character set as its prefix.
    private boolean unicodeCharset(String type, String collation) {
        if (collation == null || !"mysql".equals(sql.dialect()) || typeFamily(type) != 2) {
            return true;
        }
        return collation.regionMatches(true, 0, "utf8mb4", 0, 7);
    }
    /// The inverse side of a to-one, which the owner's row holds no key for.
    private static boolean keyless(Relationship relation) {
        return !relation.many && relation.mappedBy.length() > 0;
    }

    private static boolean uniqueIndexed(EntityModel model, Attribute attr) {
        for (Index definition : model.indexes()) {
            if (definition.unique) {
                for (String field : definition.fields()) {
                    if (field.equals(attr.field)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
    /// Whether a text key column keeps every value a Java set or map keeps
    /// apart. MySQL: binary, and NO PAD so trailing spaces still differ -- the
    /// collations the backend itself declares. SQLite: BINARY, since NOCASE
    /// folds case and RTRIM ignores trailing spaces. PostgreSQL reports no
    /// such collation here and is accepted.
    private boolean distinctKeyCollation(String collation) {
        if (collation == null) {
            return true;
        }
        if ("sqlite".equals(sql.dialect())) {
            return "binary".equalsIgnoreCase(collation);
        }
        if ("postgresql".equals(sql.dialect())) {
            // The backend marks a nondeterministic collation, under which
            // distinct strings can compare equal.
            return !collation.startsWith("nondeterministic ");
        }
        if (sqlServer()) {
            // Every collation pads trailing spaces in a comparison, a binary one
            // included, so the collation cannot keep "a" and "a " apart; the
            // ORM's own key columns are bounded and given a binary one, and the
            // padding is the documented difference of this engine.
            return collation.endsWith("_BIN2") || collation.endsWith("_BIN");
        }
        if (!"mysql".equals(sql.dialect())) {
            return true;
        }
        return "utf8mb4_0900_bin".equalsIgnoreCase(collation) || "binary".equalsIgnoreCase(collation)
                || collation.regionMatches(true, collation.length() - 10, "_nopad_bin", 0, 10);
    }
    /// Shapes `PRAGMA table_info` rows as [SqlAccess#describe] answers them. A
    /// literal NULL default fills nothing, and the one INTEGER primary key
    /// column is the rowid, which SQLite assigns. `keyCollations` maps each
    /// column of the primary key or a unique index to its collation there (see
    /// [#sqliteUniqueIndexes]).
    static List<Object[]> sqliteColumns(List<Object[]> raw, String createSql, Map<String, String> keyCollations) {
        int keys = 0;
        for (Object[] row : raw) {
            if (row[5] instanceof Number && ((Number) row[5]).intValue() != 0) {
                keys++;
            }
        }
        // A WITHOUT ROWID table has no rowid, and a column declared
        // INTEGER PRIMARY KEY DESC is an ordinary column, not its alias. Read
        // from the statement's tokens, so a name, string or comment that
        // happens to spell either does not count.
        List<String> tokens = sqlTokens(createSql == null ? "" : createSql);
        int close = tokens.lastIndexOf(")");
        boolean withoutRowid = false;
        boolean descendingKey = false;
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if (i > close && "without".equals(tokens.get(i)) && "rowid".equals(tokens.get(i + 1))) {
                withoutRowid = true;
            }
            if (i + 2 < tokens.size() && "primary".equals(tokens.get(i)) && "key".equals(tokens.get(i + 1))
                    && "desc".equals(tokens.get(i + 2))) {
                descendingKey = true;
            }
        }
        boolean rowidTable = !withoutRowid && !descendingKey;
        List<Object[]> result = new ArrayList<Object[]>();
        for (Object[] row : raw) {
            boolean filled = row[4] != null && !"null".equals(unparenthesized(asciiLower(String.valueOf(row[4]))));
            boolean rowid = rowidTable && keys == 1 && row[5] instanceof Number && ((Number) row[5]).intValue() != 0
                    && "INTEGER".equalsIgnoreCase(String.valueOf(row[2]).trim());
            // A key column holds NULL in SQLite unless it is the rowid, the
            // table has none, or the column says NOT NULL.
            boolean key = row[5] instanceof Number && ((Number) row[5]).intValue() != 0;
            Object notNull = key && (rowid || withoutRowid) ? Integer.valueOf(1) : row[3];
            result.add(new Object[] {row[1], row[2], notNull, row[5], Integer.valueOf(filled || rowid ? 1 : 0),
                    keyCollations.get(String.valueOf(row[1])),
                    Integer.valueOf(rowid ? 1 : 0), Integer.valueOf(0)});
        }
        return result;
    }
    /// The indexes whose columns must keep distinct values apart: the one
    /// SQLite keeps for a primary key (none for a rowid key) and every unique
    /// index, from `PRAGMA index_list` rows (seq, name, unique, origin,
    /// partial).
    static List<String> sqliteUniqueIndexes(List<Object[]> indexes) {
        List<String> result = new ArrayList<String>();
        for (Object[] index : indexes) {
            if ("pk".equals(index[3]) || index[2] instanceof Number && ((Number) index[2]).intValue() != 0) {
                result.add(String.valueOf(index[1]));
            }
        }
        return result;
    }
    /// Adds each key column's collation from `PRAGMA index_xinfo` rows
    /// (seqno, cid, name, desc, coll, key). A column in several indexes keeps
    /// a collation other than BINARY, which is the one that would merge values.
    static void sqliteKeyCollations(Map<String, String> result, List<Object[]> columns) {
        for (Object[] column : columns) {
            if (column[2] != null && column[5] instanceof Number && ((Number) column[5]).intValue() != 0) {
                String name = String.valueOf(column[2]);
                String collation = column[4] == null ? null : String.valueOf(column[4]);
                String known = result.get(name);
                if (known == null || "binary".equalsIgnoreCase(known)) {
                    result.put(name, collation);
                }
            }
        }
    }
    private static boolean wordChar(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_' || c == '$' || c > 127;
    }
    /// The keywords and punctuation of a statement, lower case, with string
    /// literals, quoted identifiers and comments left out.
    private static List<String> sqlTokens(String text) {
        List<String> tokens = new ArrayList<String>();
        int i = 0;
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (c == '\'' || c == '"' || c == '`' || c == '[') {
                char end = c == '[' ? ']' : c;
                i++;
                while (i < n) {
                    if (text.charAt(i) == end) {
                        if (end != ']' && i + 1 < n && text.charAt(i + 1) == end) {
                            i += 2;
                            continue;
                        }
                        break;
                    }
                    i++;
                }
                i++;
                tokens.add("?");
            } else if (c == '-' && i + 1 < n && text.charAt(i + 1) == '-') {
                while (i < n && text.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < n && text.charAt(i + 1) == '*') {
                int stop = text.indexOf("*/", i + 2);
                i = stop < 0 ? n : stop + 2;
            } else if (wordChar(c)) {
                int start = i;
                while (i < n && wordChar(text.charAt(i))) {
                    i++;
                }
                tokens.add(asciiLower(text.substring(start, i)));
            } else {
                if (c > ' ') {
                    tokens.add(String.valueOf(c));
                }
                i++;
            }
        }
        return tokens;
    }
    /// `((NULL))` is NULL: SQLite keeps a default's redundant parentheses.
    private static String unparenthesized(String value) {
        String text = value.trim();
        while (text.length() >= 2 && text.charAt(0) == '(' && text.charAt(text.length() - 1) == ')') {
            text = text.substring(1, text.length() - 1).trim();
        }
        return text;
    }
    private static String[] split(String text, char separator) {
        List<String> parts = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= text.length(); i++) {
            if (i == text.length() ||
                    (separator == ' ' ? Character.isWhitespace(text.charAt(i)) : text.charAt(i) == separator)) {
                String value = text.substring(start, i).trim();
                if (value.length() > 0) {
                    parts.add(value);
                }
                start = i + 1;
            }
        }
        return parts.toArray(new String[parts.size()]);
    }
    private static String asciiLower(String type) {
        StringBuilder lower = new StringBuilder();
        for (int i = 0; i < type.length(); i++) {
            char ch = type.charAt(i);
            lower.append(ch >= 'A' && ch <= 'Z' ? (char) (ch + 32) : ch);
        }
        return lower.toString();
    }
    /// Whether an integer column holds every value of the mapped Java range
    /// (a byte or short field reports its own) and nothing wider than the
    /// attribute's kind can load: a long over a 32-bit column fails writes,
    /// and an int over a 64-bit column cannot load what is already there. An
    /// unsigned column fits only a range without negatives (Boolean,
    /// Character), and a 64-bit one holds more than a long.
    /// Whether an integer column holds the attribute: an explicit @Column type
    /// is the limit the developer chose, so the column has to be that type
    /// rather than cover the whole Java range. SQLite stores every integer in
    /// up to 8 bytes whatever the declaration says.
    private boolean integralCompatible(String found, Attribute attr, long minimum, long maximum) {
        if ("sqlite".equals(sql.dialect())) {
            return true;
        }
        if (attr.declaredType != null && typeFamily(attr.declaredType) == 1) {
            return integerWidth(found) == integerWidth(attr.declaredType)
                    && (asciiLower(found).indexOf("unsigned") >= 0)
                    == (asciiLower(attr.declaredType).indexOf("unsigned") >= 0);
        }
        return attr.kind != Attribute.INTEGER && attr.kind != Attribute.BIGINT
                || integerFits(found, attr.kind, minimum, maximum);
    }
    /// Whether a numeric column is an exact decimal. SQLite's NUMERIC is only
    /// an affinity and stores a REAL as one, so it is not.
    private boolean exactDecimal(String type) {
        if ("sqlite".equals(sql.dialect())) {
            return false;
        }
        String token = firstTypeToken(type);
        return "decimal".equals(token) || "numeric".equals(token) || "dec".equals(token) || "fixed".equals(token)
                || "number".equals(token);
    }
    /// Whether a floating column keeps only single precision: PostgreSQL's
    /// REAL, FLOAT4 and FLOAT(1..24), and MySQL's FLOAT unless its precision
    /// is above 24. SQLite's REAL is always 8 bytes.
    private boolean singleFloat(String type) {
        String token = firstTypeToken(type);
        int open = type.indexOf('(');
        int precision = -1;
        if (open >= 0) {
            int close = type.indexOf(')', open);
            String digits = (close < 0 ? type.substring(open + 1) : type.substring(open + 1, close)).trim();
            int comma = digits.indexOf(',');
            try {
                precision = Integer.parseInt(comma < 0 ? digits : digits.substring(0, comma).trim());
            } catch (NumberFormatException e) {
                precision = -1;
            }
        }
        if ("postgresql".equals(sql.dialect())) {
            return "real".equals(token) || "float4".equals(token)
                    || "float".equals(token) && precision >= 1 && precision <= 24;
        }
        if ("mysql".equals(sql.dialect())) {
            // FLOAT(M,D) is single precision whatever M is.
            return "float".equals(token) && (precision < 0 || precision <= 24 || type.indexOf(',') >= 0);
        }
        if (sqlServer()) {
            return "real".equals(token) || "float".equals(token) && precision >= 1 && precision <= 24;
        }
        return oracle() && "binary_float".equals(token);
    }
    private boolean integerFits(String found, int kind, long minimum, long maximum) {
        if ("sqlite".equals(sql.dialect())) {
            return true;
        }
        boolean unsigned = asciiLower(found).indexOf("unsigned") >= 0;
        int width = integerWidth(found);
        if (unsigned && (minimum < 0 || width == 8)) {
            return false;
        }
        if (width == 0) {
            return true;
        }
        if (width > (kind == Attribute.BIGINT ? 8 : 4)) {
            return false;
        }
        if (unsigned) {
            return maximum <= (1L << (8 * width)) - 1;
        }
        long bound = width == 8 ? Long.MAX_VALUE : (1L << (8 * width - 1)) - 1;
        return minimum >= -bound - 1 && maximum <= bound;
    }
    /// The fractional-second digits a date/time column keeps: the number in
    /// its parentheses, else MySQL's default of 0 (PostgreSQL's type always
    /// carries one; see BackendSqlAccess).
    private static int fractionDigits(String type) {
        int open = type.indexOf('(');
        int close = type.indexOf(')', open + 1);
        if (open < 0 || close < 0) {
            return 0;
        }
        try {
            return Integer.parseInt(type.substring(open + 1, close).trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
    /// The number of bytes a binary column holds, Integer.MAX_VALUE when the
    /// type sets no practical bound.
    private int binaryCapacity(String type) {
        if ("sqlite".equals(sql.dialect())) {
            return Integer.MAX_VALUE;
        }
        String token = firstTypeToken(type);
        if ("tinyblob".equals(token)) {
            return 255;
        }
        if ("blob".equals(token)) {
            return 65535;
        }
        if ("mediumblob".equals(token)) {
            return 16777215;
        }
        int open = type.indexOf('(');
        int close = type.indexOf(')', open + 1);
        if (open < 0 || close < 0 || token.indexOf("binary") < 0) {
            return Integer.MAX_VALUE;
        }
        try {
            return Integer.parseInt(type.substring(open + 1, close).trim());
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }
    /// The number of characters a text column holds, Integer.MAX_VALUE when
    /// the type sets no practical bound. SQLite enforces no length, and
    /// MySQL's TEXT is counted in bytes, so it is sized for four-byte UTF-8.
    private int textCapacity(String type) {
        if ("sqlite".equals(sql.dialect())) {
            return Integer.MAX_VALUE;
        }
        String token = firstTypeToken(type);
        if ("tinytext".equals(token)) {
            return 63;
        }
        if ("text".equals(token)) {
            return "mysql".equals(sql.dialect()) ? 16383 : Integer.MAX_VALUE;
        }
        if ("mediumtext".equals(token)) {
            return 4194303;
        }
        int open = type.indexOf('(');
        int close = type.indexOf(')', open + 1);
        if (open < 0 || close < 0 || token.indexOf("char") < 0) {
            return Integer.MAX_VALUE;
        }
        if (oracle()) {
            // VARCHAR2(255 CHAR): the unit follows the length.
            int length = leadingNumber(type);
            return length < 0 ? Integer.MAX_VALUE : length;
        }
        try {
            return Integer.parseInt(type.substring(open + 1, close).trim());
        } catch (NumberFormatException e) {
            return Integer.MAX_VALUE;
        }
    }
    /// The byte width of an integer column type off SQLite, whose integers are
    /// all 64-bit, or 0 when the type does not say.
    private static int integerWidth(String type) {
        String token = firstTypeToken(type);
        if (" tinyint ".contains(" " + token + " ")) {
            return 1;
        }
        if (" smallint int2 smallserial serial2 ".contains(" " + token + " ")) {
            return 2;
        }
        if (" mediumint ".contains(" " + token + " ")) {
            return 3;
        }
        if (" int integer int4 serial serial4 ".contains(" " + token + " ")) {
            return 4;
        }
        if (" bigint int8 bigserial serial8 ".contains(" " + token + " ")) {
            return 8;
        }
        if ("number".equals(token)) {
            // Oracle's NUMBER(p) holds p decimal digits, so each width is the
            // fewest digits that hold its range: NUMBER(3) a TINYINT, (5) a
            // SMALLINT, (10) an int, (19) a long -- what a schema written for
            // the other engines becomes on Oracle.
            // NUMBER(*,0) is the default precision, 38 digits.
            int precision = type.replace(" ", "").indexOf("(*") >= 0 ? 38 : leadingNumber(type);
            return precision <= 0 ? 0 : precision <= 3 ? 1 : precision <= 5 ? 2 : precision <= 8 ? 3
                    : precision <= 10 ? 4 : precision <= 19 ? 8 : 9;
        }
        return 0;
    }
    /// The first run of digits after the opening parenthesis, -1 when none:
    /// 255 of `VARCHAR2(255 CHAR)`, 19 of `NUMBER(19,0)`.
    private static int leadingNumber(String type) {
        int open = type.indexOf('(');
        if (open < 0) {
            return -1;
        }
        int value = 0;
        int digits = 0;
        for (int i = open + 1; i < type.length(); i++) {
            char c = type.charAt(i);
            if (c == ' ' && digits == 0) {
                continue;
            }
            if (c < '0' || c > '9' || digits >= 9) {
                break;
            }
            value = value * 10 + (c - '0');
            digits++;
        }
        return digits == 0 ? -1 : value;
    }
    private static String firstTypeToken(String type) {
        String[] tokens = split(asciiLower(type).replace('(', ' '), ' ');
        return tokens.length == 0 ? "" : tokens[0];
    }
    private static boolean sqliteIntegerWord(String name) {
        String[] tokens = split(name.replace('(', ' ').replace(')', ' '), ' ');
        for (String token : tokens) {
            if (token.startsWith("int")) {
                boolean digits = true;
                for (int i = 3; i < token.length(); i++) {
                    char c = token.charAt(i);
                    if (c < '0' || c > '9') {
                        digits = false;
                    }
                }
                if (digits) {
                    return true;
                }
            }
        }
        return false;
    }
    private int typeFamily(String type) {
        String name = asciiLower(type);
        String token = firstTypeToken(type);
        if ("postgresql".equals(sql.dialect()) && ("bool".equals(token) || "boolean".equals(token))) {
            return 6;
        }
        if ("enum".equals(token) || "set".equals(token)) {
            // MySQL's ENUM and SET take only their listed values, and the
            // labels can spell any type name, so nothing below may look inside.
            return 0;
        }
        if (" int integer tinyint smallint mediumint bigint int2 int4 int8 serial smallserial bigserial serial2 serial4 serial8 bool boolean ".contains(" " + token + " ")) {
            return 1;
        }
        if ("number".equals(token)) {
            // Oracle: NUMBER(p) and NUMBER(p,0) are integers, a scale makes
            // a decimal, and a bare NUMBER is a decimal of any precision.
            int comma = name.indexOf(',');
            boolean integral = name.indexOf('(') >= 0 && (comma < 0
                    || name.substring(comma + 1).trim().startsWith("0"));
            return integral ? 1 : 3;
        }
        if ("raw".equals(token)) {
            return 4;
        }
        if ("sqlite".equals(sql.dialect()) && sqliteIntegerWord(name)) {
            // SQLite gives INTEGER affinity to a declaration containing INT, so
            // INT64 or UNSIGNED BIG INT store the full long range. INTERVAL and
            // POINT contain it too but name other types, so only a word that
            // is INT or INT plus digits counts; the named widths are above.
            return 1;
        }
        if (name.indexOf("char") >= 0 || name.indexOf("text") >= 0 || name.indexOf("clob") >= 0) {
            return 2;
        }
        if (name.indexOf("real") >= 0 || name.indexOf("double") >= 0 || name.indexOf("float") >= 0 ||
                name.indexOf("decimal") >= 0 || name.indexOf("numeric") >= 0) {
            return 3;
        }
        if (name.indexOf("blob") >= 0 || name.indexOf("binary") >= 0 || name.indexOf("bytea") >= 0) {
            return 4;
        }
        if (name.indexOf("date") >= 0 || name.indexOf("time") >= 0) {
            return 5;
        }
        return 0;
    }
    /// Counts a relationship without materializing its entities.
    @Override
    public long count(Object entity, String field) {
        check();
        EntityModel owner = model(entity.getClass());
        Relationship relation = owner.relationships()[owner.relationIndex(field)];
        autoFlush();
        Object id = owner.identifier(entity);
        if (owner.tenantIndex() >= 0 && ((Number) read("SELECT COUNT(*) FROM " + tableSource(owner) +
                " cn1_owner WHERE " + matches(keyColumns(owner), null), owner.keyValues(id),
                new int[] {Attribute.BIGINT}).get(0)[0]).longValue() == 0) {
            // Another tenant's owner: its join rows are not this tenant's to count.
            return 0;
        }
        if (relation.element) {
            return countJoin(relation.joinTable, joinColumns(relation.joinColumn, owner), owner.keyValues(id));
        }
        EntityModel target = model(relation.target);
        if (relation.column >= 0) {
            StringBuilder where = new StringBuilder(matches(keyColumns(owner), null));
            for (String column : foreignColumns(owner, relation)) {
                where.append(" AND ").append(q(column)).append(" IS NOT NULL");
            }
            return ((Number) read("SELECT COUNT(*) FROM " + tableSource(owner) + " cn1_owner WHERE " + where,
                    owner.keyValues(id), new int[] {Attribute.BIGINT}).get(0)[0]).longValue();
        }
        if (relation.mappedBy.length() > 0) {
            Relationship inverse = target.relationships()[target.relationIndex(relation.mappedBy)];
            if (inverse.column >= 0) {
                return inverseQuery(target, inverse, owner, id).count();
            }
            return countJoin(inverse.joinTable, joinColumns(inverse.inverseJoinColumn, owner), owner.keyValues(id),
                             target, joinColumns(inverse.joinColumn, target));
        }
        return countJoin(relation.joinTable, joinColumns(relation.joinColumn, owner), owner.keyValues(id),
                         target, joinColumns(relation.inverseJoinColumn, target));
    }
    private long countJoin(String table, String[] columns, Object[] key) {
        return ((Number) read("SELECT COUNT(*) FROM " + q(table) + " WHERE " + matches(columns, null), key,
                        new int[] {Attribute.BIGINT})
                        .get(0)[0])
                .longValue();
    }
    /// A join-table count that, for a tenant-partitioned target, only counts
    /// links to the current tenant's rows -- the same rows loading the
    /// collection answers. A plain count would disclose how many of another
    /// tenant's rows a shared owner links to.
    private long countJoin(String table, String[] columns, Object[] key, EntityModel target, String[] targetColumns) {
        if (target.tenantIndex() < 0 || tenant(target) == null) {
            return countJoin(table, columns, key);
        }
        String[] keys = keyColumns(target);
        StringBuilder on = new StringBuilder();
        for (int i = 0; i < keys.length; i++) {
            if (i > 0) {
                on.append(" AND ");
            }
            on.append("cn1_target.").append(q(keys[i])).append(" = cn1_join.").append(q(targetColumns[i]));
        }
        return ((Number) read("SELECT COUNT(*) FROM " + q(table) + " cn1_join INNER JOIN " + tableSource(target) +
                        " cn1_target ON " + on + " WHERE " + matches(columns, "cn1_join"), key,
                        new int[] {Attribute.BIGINT}).get(0)[0]).longValue();
    }
    private QueryImpl inverseQuery(EntityModel target, Relationship inverse, EntityModel owner, Object id) {
        QueryImpl query = query(target.type());
        Object[] values = owner.keyValues(id);
        for (int i = 0; i < values.length; i++) {
            query.eq(target.attributes()[inverse.column + i].field, values[i]);
        }
        return query;
    }
    <T> List<T> hydrateAll(EntityModel<T> model, List<Object[]> rows, List<String> fetches) {
        List<T> result = new ArrayList<T>();
        deferredFetch++;
        try {
            for (Object[] row : rows) {
                result.add(hydrate(model, row));
            }
        } finally {
            deferredFetch--;
        }
        try {
            fetchAll(model, result, fetches);
        } catch (RuntimeException error) {
            if (transaction) {
                rollbackOnly = true;
            }
            clear();
            throw error;
        }
        return result;
    }
    private <T> void fetchAll(EntityModel<T> owner, List<T> roots, List<String> fetches) {
        Relationship[] relations = owner.relationships();
        loading++;
        try {
            for (int i = 0; i < relations.length; i++) {
                Relationship relation = relations[i];
                if (relation.lazy && !fetches.contains(relation.field)) {
                    continue;
                }
                // A record that took the previous relationship as a copy is
                // carried on by the copy.
                follow(roots);
                List<Object> keys = new ArrayList<Object>();
                List<T> unloaded = new ArrayList<T>();
                for (T entity : roots) {
                    EntityState state = state(entity);
                    if (state == null || state.loaded[i] || state.fetching[i]) {
                        continue;
                    }
                    unloaded.add(entity);
                    Object key = relation.column >= 0 ? state.keys[i] : owner.identifier(entity);
                    if (key != null && !containsKey(keys, key)) {
                        keys.add(key);
                    }
                }
                if (unloaded.isEmpty()) {
                    continue;
                }
                if (relation.element) {
                    if (unloaded.size() > 1 && owner.idIndexes().length == 1) {
                        loadElementBatches(owner, relation, i, unloaded);
                    } else {
                        for (T entity : unloaded) {
                            initialize(entity, i);
                        }
                    }
                    continue;
                }
                EntityModel target = model(relation.target);
                for (T entity : unloaded) {
                    state(entity).fetching[i] = true;
                }
                try {
                    if (owner.idIndexes().length > 1 || target.idIndexes().length > 1 ||
                            relation.orderBy.length() > 0 || relation.mapKey.length() > 0) {
                        for (T entity : unloaded) {
                            initialize(entity, i);
                        }
                    } else if (relation.column >= 0) {
                        if (!keys.isEmpty()) {
                            readBatches(relation.target, target.attributes()[target.idIndex()].field, keys);
                        }
                        for (T entity : unloaded) {
                            initialize(entity, i);
                        }
                    } else if (relation.mappedBy.length() > 0) {
                        Relationship inverse = target.relationships()[target.relationIndex(relation.mappedBy)];
                        if (inverse.column < 0) {
                            for (T entity : unloaded) {
                                initialize(entity, i);
                            }
                            continue;
                        }
                        List children = readBatches(relation.target, target.attributes()[inverse.column].field, keys);
                        for (T entity : unloaded) {
                            List matches = new ArrayList();
                            Object id = owner.identifier(entity);
                            for (Object child : children) {
                                if (same(target.get(child, inverse.column), id)) {
                                    matches.add(child);
                                }
                            }
                            if (!relation.many && matches.size() > 1) {
                                throw new PersistenceException("One-to-one relationship returned multiple rows");
                            }
                            Object value = relation.many ? matches : matches.isEmpty() ? null : matches.get(0);
                            Object installed = install(owner, entity, i, value);
                            state(installed).loaded[i] = true;
                            Entry entry = entries.get(installed);
                            if (entry != null) {
                                entry.collections[i] = relationshipKeys(relation, value);
                            }
                        }
                    } else {
                        for (T entity : unloaded) {
                            initialize(entity, i);
                        }
                    }
                } finally {
                    for (T entity : unloaded) {
                        EntityState fetching = state(current(entity));
                        if (fetching != null) {
                            fetching.fetching[i] = false;
                        }
                    }
                }
            }
            follow(roots);
        } finally {
            loading--;
        }
    }
    /// At commit, points every forward straight at the copy its chain ends in,
    /// and drops each one whose record already named that copy's row by its key:
    /// a version, a refreshed value. Keeping those would hold every copy a
    /// long-lived session ever made. A forward from a record whose key the
    /// session generated stays, since the instance the caller kept has no key
    /// and the forward is the only way back to its row; a copy made before the
    /// insert has no key either, so collapsing first keeps that way open.
    private void pruneForwards() {
        IdentityHashMap<Object, Object> collapsed = new IdentityHashMap<Object, Object>();
        for (Object previous : forwards.keySet()) {
            Object last = current(previous);
            Object key = Models.identifierOf(previous);
            if (key == null || !key.equals(Models.identifierOf(last))) {
                collapsed.put(previous, last);
            }
        }
        forwards.clear();
        forwards.putAll(collapsed);
    }
    /// Replaces each record in `values` by the copy that now stands for it.
    private <T> void follow(List<T> values) {
        if (forwards.isEmpty()) {
            return;
        }
        for (int i = 0; i < values.size(); i++) {
            values.set(i, (T) current(values.get(i)));
        }
    }
    /// The instance that now stands for `value`: itself, or the last copy a
    /// replaced record became.
    private Object current(Object value) {
        Object next = value == null ? null : forwards.get(value);
        while (next != null) {
            value = next;
            next = forwards.get(value);
        }
        return value;
    }
    /// Puts a relationship value into `entity`, and answers the instance that
    /// now carries it: `entity`, or the copy a record had to be replaced by.
    private Object install(EntityModel model, Object entity, int index, Object value) {
        Object next = model.withRelation(entity, index, value);
        if (!sameInstance(next, entity)) {
            Entry entry = entries.get(entity);
            if (entry != null) {
                replace(entry, next);
            } else {
                EntityState state = valueStates.remove(entity);
                if (state != null) {
                    state.entity = next;
                    valueStates.put(next, state);
                }
                forwards.put(entity, next);
            }
        }
        return next;
    }
    /// Points a record's relationships at the copies the targets became, so its
    /// foreign keys carry the keys those copies were given.
    private void resolveTargets(Entry entry) {
        if (forwards.isEmpty()) {
            return;
        }
        EntityModel model = entry.model;
        Relationship[] relations = model.relationships();
        for (int i = 0; i < relations.length; i++) {
            EntityState state = state(entry.entity);
            if (relations[i].element || state != null && !state.loaded[i]) {
                continue;
            }
            Object value = model.relation(entry.entity, i);
            if (value == null) {
                continue;
            }
            if (relations[i].many) {
                if (relations[i].mapKey.length() > 0) {
                    continue;
                }
                boolean moved = false;
                List next = new ArrayList();
                for (Object child : relatedValues(value)) {
                    Object target = current(child);
                    moved |= !sameInstance(target, child);
                    next.add(target);
                }
                if (moved) {
                    install(model, entry.entity, i, next);
                }
            } else {
                Object target = current(value);
                if (!sameInstance(target, value)) {
                    install(model, entry.entity, i, target);
                }
            }
        }
    }

    private List readBatches(Class type, String field, List<Object> keys) {
        List result = new ArrayList();
        for (int start = 0; start < keys.size(); start += 400) {
            result.addAll(
                    query(type).in(field, keys.subList(start, Math.min(start + 400, keys.size())).toArray()).list());
        }
        return result;
    }

    @Override
    public boolean isLoaded(Object entity, String field) {
        check();
        EntityModel model = model(entity.getClass());
        EntityState state = state(entity);
        return state == null || state.loaded[model.relationIndex(field)];
    }
    @Override
    public void initialize(Object entity, String field) {
        initializeForAccess(entity, model(entity.getClass()).relationIndex(field));
    }
    void initializeForAccess(Object entity, int index) {
        check();
        EntityState state = state(entity);
        if (state == null || state.loaded[index]) {
            return;
        }
        if (!state.attached || !sameInstance(state.session, this)) {
            throw new LazyInitializationException("Entity is detached");
        }
        autoFlush();
        initialize(entity, index);
    }
    void beforeAssignment(Object entity, int index) {
        Relationship relation = model(entity.getClass()).relationships()[index];
        if (relation.many || relation.orphanRemoval && relation.column < 0) {
            initializeForAccess(entity, index);
        }
    }
    void initialize(Object entity, int index) {
        check();
        EntityState state = state(entity);
        if (state == null || state.loaded[index]) {
            return;
        }
        if (!state.attached || !sameInstance(state.session, this)) {
            throw new LazyInitializationException("Entity is detached");
        }
        EntityModel model = model(entity.getClass());
        Relationship relation = model.relationships()[index];
        if (relation.element) {
            installElements(model, entity, index, relation, loadElements(model, entity, relation));
            return;
        }
        EntityModel target = model(relation.target);
        Object value;
        loading++;
        try {
            if (relation.column >= 0) {
                value = state.keys[index] == null ? null : find(relation.target, state.keys[index]);
                if (value == null && state.keys[index] != null) {
                    throw new PersistenceException(
                            "Missing relationship target: " + model.type().getName() + "." + relation.field);
                }
            } else {
                List found;
                if (relation.mappedBy.length() > 0) {
                    Relationship inverse = target.relationships()[target.relationIndex(relation.mappedBy)];
                    if (inverse.column >= 0) {
                        QueryImpl query = inverseQuery(target, inverse, model, model.identifier(entity));
                        for (String clause : split(relation.orderBy, ',')) {
                            if (clause.trim().length() > 0) {
                                String[] parts = split(clause.trim(), ' ');
                                query.orderBy(parts[0], parts.length == 1 || !"DESC".equalsIgnoreCase(parts[1]));
                            }
                        }
                        found = query.list();
                    } else {
                        found = readJoin(model, target, inverse.joinTable, inverse.inverseJoinColumn,
                                inverse.joinColumn, model.identifier(entity), relation);
                    }
                } else {
                    found = readJoin(model, target, relation.joinTable, relation.joinColumn, relation.inverseJoinColumn,
                            model.identifier(entity), relation);
                }
                if (relation.many) {
                    value = found;
                } else {
                    if (found.size() > 1) {
                        throw new PersistenceException(
                                "One-to-one relationship returned multiple rows: " + relation.field);
                    }
                    value = found.isEmpty() ? null : found.get(0);
                }
            }
            entity = install(model, entity, index, value);
            state.loaded[index] = true;
            Entry entry = entries.get(entity);
            if (entry != null) {
                entry.collections[index] = relationshipKeys(relation, value);
            }
        } finally {
            loading--;
        }
    }
    private List readJoin(EntityModel owner, EntityModel target, String table, String ownerColumn, String targetColumn,
            Object id, Relationship relation) {
        if (table.length() == 0) {
            throw new PersistenceException("Missing join table");
        }
        String[] targetColumns = joinColumns(targetColumn, target);
        String[] ownerColumns = joinColumns(ownerColumn, owner);
        StringBuilder statement = new StringBuilder("SELECT ");
        for (Attribute attribute : target.attributes()) {
            if (statement.length() > 7) {
                statement.append(", ");
            }
            statement.append("t.").append(q(attribute.column));
        }
        statement.append(" FROM ")
                .append(tableSource(target))
                .append(" t INNER JOIN ")
                .append(q(table))
                .append(" l ON ");
        statement.append(joinEquality(keyColumns(target), "t", targetColumns, "l"));
        statement.append(" WHERE ").append(matches(ownerColumns, "l"));
        if (relation.orderBy.length() > 0) {
            statement.append(" ORDER BY ");
            boolean first = true;
            for (String clause : split(relation.orderBy, ',')) {
                String[] parts = split(clause.trim(), ' ');
                if (!first) {
                    statement.append(',');
                }
                first = false;
                int index = target.index(parts[0]);
                Attribute attribute = target.attributes()[index];
                statement.append(orderBy("t." + q(attribute.column),
                        !(parts.length > 1 && "DESC".equalsIgnoreCase(parts[1])), attribute.sqlKind(),
                        stored(target, index)));
            }
        } else if (relation.orderColumn.length() > 0) {
            statement.append(" ORDER BY l.").append(q(relation.orderColumn));
        }
        return hydrateAll(
                target, read(statement.toString(), owner.keyValues(id), kinds(target)), new ArrayList<String>());
    }
    private EntityState state(Object entity) {
        return entity instanceof ManagedEntity ? ((ManagedEntity) entity).__cn1OrmState() : valueStates.get(entity);
    }
    private void attachState(Entry entry, boolean loaded, Object[] values) {
        Relationship[] relations = entry.model.relationships();
        entry.collections = new List[relations.length];
        boolean record = entry.model.immutable();
        if (relations.length == 0 && !(entry.entity instanceof ManagedEntity)) {
            return;
        }
        if (!record && !(entry.entity instanceof ManagedEntity)) {
            throw new PersistenceException("Entity has not been enhanced: " + entry.model.type().getName());
        }
        EntityState state = new EntityState(this, entry.entity, relations.length);
        if (record) {
            valueStates.put(entry.entity, state);
        } else {
            ((ManagedEntity) entry.entity).__cn1OrmState(state);
        }
        for (int i = 0; i < relations.length; i++) {
            state.loaded[i] = loaded || !entry.model.hasRelationship(entry.entity, i);
            if (values != null && relations[i].column >= 0) {
                EntityModel target = model(relations[i].target);
                int count = target.idIndexes().length;
                Object[] key = new Object[count];
                boolean any = false;
                for (int part = 0; part < count; part++) {
                    key[part] = values[relations[i].column + part];
                    any |= key[part] != null;
                }
                if (any) {
                    target.keyValues(key);
                    state.keys[i] = count == 1 ? key[0] : Identifier.of(key);
                }
            }
            if (record) {
                // The holder in the component carries the lazy state from here.
                Object holder = entry.model.holder(entry.entity, i);
                Object key = state.keys[i];
                if (values == null) {
                    // A new record: what it carries is what it holds. An unread
                    // holder shared with another record keeps that record's key.
                    Refs.share(holder, state);
                    key = Refs.storedKey(holder);
                }
                Refs.bind(holder, state, i, relations[i].target, key, keyless(relations[i]));
                if (!state.loaded[i] && holder instanceof Holder && Refs.loaded(holder)) {
                    // A to-one with no key is read already: there is nothing.
                    state.loaded[i] = true;
                }
            }
            if (state.loaded[i]) {
                entry.collections[i] = new ArrayList();
            } else if (relations[i].column >= 0) {
                entry.collections[i] = new ArrayList();
                if (state.keys[i] != null) {
                    entry.collections[i].add(state.keys[i]);
                }
            }
        }
    }
    private void cascadePersist(Entry entry) {
        IdentityHashMap<Object, Boolean> visited = new IdentityHashMap<Object, Boolean>();
        visited.put(entry.entity, Boolean.TRUE);
        cascadePersist(entry, visited);
    }
    private void cascadePersist(Entry entry, IdentityHashMap<Object, Boolean> visited) {
        Relationship[] relations = entry.model.relationships();
        for (int i = 0; i < relations.length; i++) {
            if ((relations[i].cascade & Relationship.PERSIST) == 0) {
                continue;
            }
            EntityState state = state(entry.entity);
            if (state != null && !state.loaded[i]) {
                continue;
            }
            Object value = entry.model.relation(entry.entity, i);
            if (value == null) {
                continue;
            }
            if (relations[i].many) {
                for (Object child : relatedValues(value)) {
                    persistInternal(child, visited);
                }
            } else {
                persistInternal(value, visited);
            }
        }
    }
    private static final class ElementRow {
        final Object key;
        final Object value;
        ElementRow(Object key, Object value) {
            this.key = key;
            this.value = Values.storage(value);
        }
        @Override
        public boolean equals(Object other) {
            return other instanceof ElementRow && same(key, ((ElementRow) other).key) &&
                    same(value, ((ElementRow) other).value);
        }
        @Override
        public int hashCode() {
            return (key == null ? 0 : key.hashCode()) * 31 + (value == null ? 0 : value.hashCode());
        }
    }
    private List elementRows(Relationship relation, Object collection) {
        List result = new ArrayList();
        if (collection == null) {
            return result;
        }
        if (relation.mapKey.length() > 0) {
            for (Object item : ((Map) collection).entrySet()) {
                Map.Entry entry = (Map.Entry) item;
                if (!(entry.getKey() instanceof String)) {
                    throw new PersistenceException("Element maps require non-null String keys");
                }
                if (characterCount((String) entry.getKey()) > 255) {
                    throw new PersistenceException("Element map key exceeds the portable limit of 255 characters: "
                            + relation.field);
                }
                checkElement(relation, entry.getValue());
                result.add(new ElementRow(entry.getKey(), entry.getValue()));
            }
        } else {
            for (Object value : relatedValues(collection)) {
                checkElement(relation, value);
                result.add(new ElementRow(null, value));
            }
        }
        return result;
    }
    private void checkElement(Relationship relation, Object value) {
        if (value != null && !relation.target.isInstance(value)) {
            throw new PersistenceException("Wrong element type: " + relation.field);
        }
    }
    /// An element Set declared with no position column: its table is keyed by
    /// the owner and the value, as JPA providers lay one out.
    private static boolean keyedByValue(Relationship relation) {
        return relation.element && relation.orderColumn.length() == 0 && relation.mapKey.length() == 0;
    }
    private void createElementTable(EntityModel owner, Relationship relation, List<ForeignKey> foreignKeys) {
        String[] columns = joinColumns(relation.joinColumn, owner);
        StringBuilder definition = new StringBuilder("CREATE TABLE ").append(q(relation.joinTable)).append(" (");
        appendJoinDefinition(definition, columns, owner);
        if (keyedByValue(relation)) {
            // The key type, not the plain one: a value that is part of the key
            // needs a bounded type on MySQL, which cannot index TEXT.
            String type = relation.elementType.length() > 0 ? relation.elementType
                    : sql.assignedKeyColumn(Elements.kind(relation.target))
                    .replace(" PRIMARY KEY", "").replace(" NOT NULL", "");
            definition.append(", ").append(q(relation.inverseJoinColumn)).append(' ').append(type)
                    .append(" NOT NULL, PRIMARY KEY (").append(quoted(columns)).append(", ")
                    .append(q(relation.inverseJoinColumn)).append(')');
        } else {
            definition.append(", ")
                    .append(q(relation.orderColumn))
                    .append(" INTEGER NOT NULL, ")
                    .append(q(relation.inverseJoinColumn))
                    .append(' ')
                    .append(relation.elementType.length() > 0 ? relation.elementType
                            : sql.columnType(Elements.kind(relation.target)));
            if (relation.mapKey.length() > 0) {
                String type = sql.assignedKeyColumn(Attribute.TEXT).replace(" PRIMARY KEY", "").replace(" NOT NULL", "");
                definition.append(", ").append(q(relation.mapKey)).append(' ').append(type).append(" NOT NULL");
            }
            definition.append(", PRIMARY KEY (")
                    .append(quoted(columns))
                    .append(", ")
                    .append(q(relation.mapKey.length() > 0 ? relation.mapKey : relation.orderColumn))
                    .append(')');
        }
        ForeignKey key = new ForeignKey(relation.joinTable, columns, owner.table(), keyColumns(owner));
        if ("sqlite".equals(sql.dialect())) {
            definition.append(", ").append(foreignDeclaration(key));
        } else {
            foreignKeys.add(key);
        }
        write(definition.append(')').toString(), new Object[0]);
    }
    private void installElements(EntityModel model, Object entity, int index, Relationship relation, Object value) {
        EntityState state = state(entity);
        entity = install(model, entity, index, value);
        state.loaded[index] = true;
        Entry entry = entries.get(entity);
        if (entry != null) {
            entry.collections[index] = elementRows(relation, value);
        }
    }
    /// Loads one element collection for many owners at once: one
    /// `SELECT ... WHERE owner IN (...)` per 400 owners instead of one query
    /// per owner. Rows come back ordered by owner and then by the same column
    /// [#loadElements] orders by, so each owner's elements keep their order.
    /// Owners with no rows get an empty collection, as [#loadElements] gives.
    ///
    /// Why: a query returning N entities with an eager element collection used
    /// to issue N more queries, each a prepare and an execute; against a remote
    /// database that is the whole cost of the request (a 2 s list of a few
    /// builds, two collections each, in production).
    private <T> void loadElementBatches(EntityModel<T> owner, Relationship relation, int index, List<T> entities) {
        boolean map = relation.mapKey.length() > 0;
        String ownerColumn = q(joinColumns(relation.joinColumn, owner)[0]);
        String selection = ownerColumn + ", " + q(relation.inverseJoinColumn) + (map ? ", " + q(relation.mapKey) : "");
        String order = q(keyedByValue(relation) ? relation.inverseJoinColumn : relation.orderColumn);
        int idKind = owner.attributes()[owner.idIndex()].kind;
        int[] kinds = map ? new int[] {idKind, Elements.kind(relation.target), Attribute.TEXT}
                          : new int[] {idKind, Elements.kind(relation.target)};
        for (int start = 0; start < entities.size(); start += 400) {
            List<T> chunk = entities.subList(start, Math.min(start + 400, entities.size()));
            Object[] keys = new Object[chunk.size()];
            Map<String, Object> values = new HashMap<String, Object>();
            StringBuilder in = new StringBuilder();
            boolean distinct = true;
            for (int k = 0; k < keys.length; k++) {
                keys[k] = owner.keyValues(owner.identifier(chunk.get(k)))[0];
                distinct &= values.put(canonicalKey(keys[k]), map ? (Object) new LinkedHashMap() : new ArrayList()) == null;
                in.append(k == 0 ? "?" : ", ?");
            }
            boolean placed = distinct;
            if (placed) {
                List<Object[]> rows = read("SELECT " + selection + " FROM " + q(relation.joinTable) + " WHERE " +
                        ownerColumn + " IN (" + in + ") ORDER BY " + ownerColumn + ", " + order, keys, kinds);
                for (Object[] row : rows) {
                    Object target = values.get(canonicalKey(row[0]));
                    if (target == null) {
                        // The database matched this row to an owner whose key
                        // reads back differently (a case- or accent-insensitive
                        // collation, a padded or scaled value). Equality the
                        // database applied cannot be reproduced here, and a row
                        // dropped now would be a collection that later saves
                        // delete, so this chunk loads owner by owner instead.
                        placed = false;
                        break;
                    }
                    Object value = Elements.read(relation.target, row[1]);
                    if (map) {
                        ((Map) target).put(row[2], value);
                    } else {
                        ((List) target).add(value);
                    }
                }
            }
            for (int k = 0; k < keys.length; k++) {
                if (placed) {
                    installElements(owner, chunk.get(k), index, relation, values.get(canonicalKey(keys[k])));
                } else {
                    initialize(chunk.get(k), index);
                }
            }
        }
    }
    /// The form an owner key is grouped by: binary keys by content, numbers by
    /// value (1, 1L and 1.00 are one owner), anything else by its text. Keys
    /// the database considers equal but that differ here are caught by
    /// [#loadElementBatches], which then falls back to per-owner loading.
    private static String canonicalKey(Object key) {
        if (key instanceof byte[]) {
            StringBuilder hex = new StringBuilder("b:");
            for (byte b : (byte[]) key) {
                hex.append(Integer.toHexString((b & 0xff) | 0x100).substring(1));
            }
            return hex.toString();
        }
        if (key instanceof Number) {
            Number n = (Number) key;
            if (n instanceof Double || n instanceof Float) {
                double d = n.doubleValue();
                if (d == Math.rint(d) && !Double.isInfinite(d) && Math.abs(d) < 9.0E15) {
                    return "n:" + (long) d;
                }
                return "n:" + d;
            }
            String text = n.toString();
            int dot = text.indexOf('.');
            if (dot >= 0) {
                int end = text.length();
                while (end > dot + 1 && text.charAt(end - 1) == '0') {
                    end--;
                }
                text = end == dot + 1 ? text.substring(0, dot) : text.substring(0, end);
            }
            return "n:" + text;
        }
        return "s:" + key;
    }
    private Object loadElements(EntityModel owner, Object entity, Relationship relation) {
        boolean map = relation.mapKey.length() > 0;
        String selection = q(relation.inverseJoinColumn) + (map ? ", " + q(relation.mapKey) : "");
        int[] kinds = map ? new int[] {Elements.kind(relation.target), Attribute.TEXT}
                          : new int[] {Elements.kind(relation.target)};
        List<Object[]> rows = read("SELECT " + selection + " FROM " + q(relation.joinTable) + " WHERE " +
                                           matches(joinColumns(relation.joinColumn, owner), null) + " ORDER BY " +
                                           q(keyedByValue(relation) ? relation.inverseJoinColumn : relation.orderColumn),
                owner.keyValues(owner.identifier(entity)), kinds);
        List values = new ArrayList();
        Map mapping = new LinkedHashMap();
        for (Object[] row : rows) {
            Object value = Elements.read(relation.target, row[0]);
            if (map) {
                mapping.put(row[1], value);
            } else {
                values.add(value);
            }
        }
        return map ? mapping : values;
    }
    private void syncElements(Entry entry, int index, Relationship relation, Object collection) {
        List rows = elementRows(relation, collection);
        if (rows.equals(entry.collections[index])) {
            return;
        }
        String[] ownerColumns = joinColumns(relation.joinColumn, entry.model);
        Object[] owner = entry.model.keyValues(entry.model.identifier(entry.entity));
        write("DELETE FROM " + q(relation.joinTable) + " WHERE " + matches(ownerColumns, null), owner);
        if (keyedByValue(relation)) {
            for (Object row : rows) {
                Object value = ((ElementRow) row).value;
                if (value == null) {
                    throw new PersistenceException("A Set without a position column cannot hold null: "
                            + relation.field);
                }
                if (value instanceof String && characterCount((String) value) > 255) {
                    throw new PersistenceException("Element value exceeds the portable key limit of 255 characters: "
                            + relation.field);
                }
                Object[] args = concat(owner, new Object[] {value});
                write("INSERT INTO " + q(relation.joinTable) + " (" + quoted(ownerColumns) + ", "
                        + q(relation.inverseJoinColumn) + ") VALUES (" + placeholders(args.length) + ")", args);
            }
            entry.collections[index] = rows;
            return;
        }
        for (int i = 0; i < rows.size(); i++) {
            ElementRow row = (ElementRow) rows.get(i);
            boolean map = relation.mapKey.length() > 0;
            Object[] values = map ? new Object[] {Integer.valueOf(i), row.value, row.key}
                                  : new Object[] {Integer.valueOf(i), row.value};
            Object[] args = concat(owner, values);
            write("INSERT INTO " + q(relation.joinTable) + " (" + quoted(ownerColumns) + ", " +
                            q(relation.orderColumn) + ", " + q(relation.inverseJoinColumn) +
                            (map ? ", " + q(relation.mapKey) : "") + ") VALUES (" + placeholders(args.length) + ")",
                    args);
        }
        entry.collections[index] = rows;
    }

    private static Iterable relatedValues(Object value) {
        return value instanceof Map ? ((Map) value).values() : (Iterable) value;
    }
    private List relationshipKeys(Relationship relation, Object value) {
        if (relation.many) {
            return relationKeys(relation, value);
        }
        List result = new ArrayList();
        if (value != null) {
            EntityModel target = model(relation.target);
            result.add(target.identifier(value));
        }
        return result;
    }
    private List relationKeys(Relationship relation, Object value) {
        if (relation.element) {
            return elementRows(relation, value);
        }
        List result = new ArrayList();
        if (value != null) {
            EntityModel target = model(relation.target);
            if (value instanceof Map) {
                for (Object item : ((Map) value).entrySet()) {
                    Map.Entry mapping = (Map.Entry) item;
                    if (mapping.getKey() == null || mapping.getValue() == null ||
                            !mapping.getKey().equals(
                                    target.domainValue(mapping.getValue(), target.index(relation.mapKey)))) {
                        throw new PersistenceException(
                                "Map key does not match its entity attribute: " + relation.field);
                    }
                }
            }
            for (Object child : relatedValues(value)) {
                if (child == null) {
                    throw new PersistenceException("Null relationship element: " + relation.field);
                }
                Object id = target.identifier(child);
                if (id == null || (target.attributes()[target.idIndex()].generated && id instanceof Number &&
                                          ((Number) id).longValue() == 0)) {
                    throw new PersistenceException("Transient association without cascade PERSIST: " + relation.field);
                }
                result.add(id);
            }
        }
        return result;
    }
    private void syncCollections(Entry entry, boolean removals) {
        Relationship[] relations = entry.model.relationships();
        EntityState state = state(entry.entity);
        for (int i = 0; i < relations.length; i++) {
            Relationship relation = relations[i];
            if (state == null || !state.loaded[i]) {
                continue;
            }
            if (removals && (relation.element || !relation.many || relation.mappedBy.length() > 0)) {
                continue;
            }
            Object value = entry.model.relation(entry.entity, i);
            if (relation.element) {
                syncElements(entry, i, relation, value);
                continue;
            }
            List keys = relationshipKeys(relation, value);
            List old = entry.collections[i];
            if (old == null) {
                old = new ArrayList();
            }
            Object owner = entry.model.identifier(entry.entity);
            if (relation.many && relation.mappedBy.length() == 0) {
                EntityModel target = model(relation.target);
                String[] ownerColumns = joinColumns(relation.joinColumn, entry.model);
                String[] targetColumns = joinColumns(relation.inverseJoinColumn, target);
                Object[] ownerKey = entry.model.keyValues(owner);
                if (relation.orderColumn.length() > 0) {
                    if (!sameKeys(keys, old, true)) {
                        if (removals) {
                            write("DELETE FROM " + q(relation.joinTable) + " WHERE " + matches(ownerColumns, null),
                                    ownerKey);
                            continue;
                        }
                        for (int position = 0; position < keys.size(); position++) {
                            Object[] args = concat(concat(ownerKey, target.keyValues(keys.get(position))),
                                    new Object[] {Integer.valueOf(position)});
                            write("INSERT INTO " + q(relation.joinTable) + " (" + quoted(ownerColumns) + ", " +
                                            quoted(targetColumns) + ", " + q(relation.orderColumn) + ") VALUES (" +
                                            placeholders(args.length) + ")",
                                    args);
                        }
                    }
                } else {
                    for (Object id : old) {
                        if (removals && !containsKey(keys, id)) {
                            write("DELETE FROM " + q(relation.joinTable) + " WHERE " + matches(ownerColumns, null) +
                                            " AND " + matches(targetColumns, null),
                                    concat(ownerKey, target.keyValues(id)));
                        }
                    }
                    for (Object id : keys) {
                        if (!removals && !containsKey(old, id)) {
                            Object[] args = concat(ownerKey, target.keyValues(id));
                            write("INSERT INTO " + q(relation.joinTable) + " (" + quoted(ownerColumns) + ", " +
                                            quoted(targetColumns) + ") VALUES (" + placeholders(args.length) + ")",
                                    args);
                        }
                    }
                }
            }
            if (removals) {
                continue;
            }
            if (relation.orphanRemoval) {
                for (Object id : old) {
                    if (!containsKey(keys, id)) {
                        Object orphan = find(relation.target, id);
                        if (orphan != null) {
                            remove(orphan);
                        }
                    }
                }
            }
            entry.collections[i] = keys;
        }
    }

    /// The key of `value` when it is a mapped entity, otherwise `value` itself:
    /// what a bound entity parameter compares as.
    Object entityKey(Object value) {
        if (value == null) {
            return null;
        }
        EntityModel model = models.get(value.getClass().getName());
        return model == null ? value : model.identifier(current(value));
    }
    <T> EntityModel<T> model(Class<T> type) {
        EntityModel<T> model = (EntityModel<T>) models.get(type.getName());
        if (model == null) {
            throw new PersistenceException("No generated model registered for " + type.getName());
        }
        return model;
    }
    void check() {
        checkOpen();
        // Every operation, not only the ones that build SQL: a find answered
        // from the identity map never reaches tenant(model).
        if (boundTenant != null && sql instanceof TenantSource) {
            TenantSource source = (TenantSource) sql;
            bind(source.isUnscoped() ? UNSCOPED_BINDING : String.valueOf(source.currentTenant()));
        }
    }
    /// The closed check alone, for the calls that must work after a tenant
    /// switch: clearing the session and rolling its transaction back.
    void checkOpen() {
        if (closed) {
            throw new PersistenceException("Session is closed");
        }
    }
    void requireTransaction() {
        check();
        if (!transaction) {
            throw new PersistenceException("An active transaction is required");
        }
    }
    void autoFlush() {
        check();
        if (transaction && !manualFlush && !flushing && loading == 0 && mergeDepth == 0) {
            flush();
        }
    }
    String q(String value) {
        return sql.quote(value);
    }
    /// The clause a locking select ends with, after its LIMIT; empty for NONE.
    String lockClause(LockMode mode) {
        if (mode == LockMode.NONE) {
            return "";
        }
        requireTransaction();
        return sql.lockClause(mode);
    }
    /// `statement` with the lock `clause` from [SqlAccess#lockClause] applied.
    /// Everywhere but SQL Server that is a trailing FOR UPDATE / FOR SHARE.
    /// SQL Server locks with a table hint, which is written after the table
    /// it applies to, so it goes after the alias of the statement's first
    /// table -- the root entity's, in every statement the ORM renders.
    /// `statement` with its paging and its lock, in the order each engine
    /// takes them: the clause after the paging everywhere (MySQL refuses
    /// `FOR UPDATE LIMIT`), and on SQL Server the hint after the table. Oracle
    /// refuses a lock on a row-limited query outright (ORA-02014); a caller that
    /// can lock the rows one by one asks [#followOnLock] first.
    String lockedPage(String statement, String clause, int count, int offset) {
        String paging = limit(statement, count, offset);
        if (sqlServer()) {
            return locked(statement, clause) + paging;
        }
        if (clause.length() > 0 && paging.length() > 0 && oracle()) {
            throw new PersistenceException("Oracle cannot lock the rows of a paged query (ORA-02014): "
                    + "select the entities, or lock without setMaxResults/setFirstResult");
        }
        return statement + paging + clause;
    }
    /// Whether a paged, locked read must lock its rows after reading them, by
    /// key, one statement each: Oracle's answer to ORA-02014, as Hibernate's
    /// follow-on locking is.
    boolean followOnLock(String clause, int count, int offset) {
        return oracle() && clause.length() > 0 && sql.limit(count, offset).length() > 0;
    }
    String locked(String statement, String clause) {
        if (clause.length() == 0 || !sqlServer()) {
            return statement + clause;
        }
        int at = rootTableEnd(statement);
        if (at < 0) {
            throw new PersistenceException("SQL Server locks with a table hint after the table it applies to; "
                    + "write WITH (UPDLOCK, ROWLOCK) in the native statement instead of passing a lock mode");
        }
        return statement.substring(0, at) + clause + statement.substring(at);
    }
    /// Where the first table reference of `statement`'s top-level FROM ends --
    /// past its name and alias -- or -1 when it is not a plain table.
    static int rootTableEnd(String statement) {
        int depth = 0;
        int length = statement.length();
        for (int i = 0; i < length; i++) {
            char c = statement.charAt(i);
            if (c == '\'' || c == '"' || c == '[' || c == '`') {
                i = quotedEnd(statement, i) - 1;
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            } else if (depth == 0 && statement.regionMatches(true, i, "FROM", 0, 4)
                    && (i == 0 || statement.charAt(i - 1) <= ' ')
                    && i + 4 < length && statement.charAt(i + 4) <= ' ') {
                int at = skipBlanks(statement, i + 4);
                if (at >= length || statement.charAt(at) == '(') {
                    return -1;
                }
                at = wordEnd(statement, at);
                int alias = skipBlanks(statement, at);
                if (statement.regionMatches(true, alias, "AS", 0, 2) && alias + 2 < length
                        && statement.charAt(alias + 2) <= ' ') {
                    alias = skipBlanks(statement, alias + 2);
                }
                int aliasEnd = wordEnd(statement, alias);
                if (aliasEnd > alias && !keyword(statement.substring(alias, aliasEnd))) {
                    return aliasEnd;
                }
                return at;
            }
        }
        return -1;
    }
    private static final String CLAUSE_WORDS = " WHERE JOIN INNER LEFT RIGHT FULL CROSS ORDER GROUP HAVING UNION OFFSET ON ";
    private static boolean keyword(String word) {
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (!(c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z')) {
                return false;
            }
        }
        return CLAUSE_WORDS.indexOf(" " + asciiUpper(word) + " ") >= 0;
    }
    private static String asciiUpper(String word) {
        StringBuilder out = new StringBuilder(word.length());
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            out.append(c >= 'a' && c <= 'z' ? (char) (c - 32) : c);
        }
        return out.toString();
    }
    private static int skipBlanks(String text, int from) {
        int at = from;
        while (at < text.length() && text.charAt(at) <= ' ') {
            at++;
        }
        return at;
    }
    /// The end of the possibly quoted, possibly dotted name at `from`.
    private static int wordEnd(String text, int from) {
        int at = from;
        while (at < text.length()) {
            char c = text.charAt(at);
            if (c == '[' || c == '"' || c == '`') {
                at = quotedEnd(text, at);
            } else if (c <= ' ' || c == ',' || c == '(' || c == ')') {
                break;
            } else {
                at++;
            }
        }
        return at;
    }
    /// The index just past the quoted run opening at `from`; a doubled
    /// closing character is part of the run.
    private static int quotedEnd(String text, int from) {
        char open = text.charAt(from);
        char close = open == '[' ? ']' : open;
        int at = from + 1;
        while (at < text.length()) {
            if (text.charAt(at) == close) {
                if (at + 1 < text.length() && text.charAt(at + 1) == close) {
                    at += 2;
                    continue;
                }
                return at + 1;
            }
            at++;
        }
        return at;
    }
    /// The paging clause for `statement`. SQL Server pages only an ordered
    /// result, so a statement with no ORDER BY of its own is given one that
    /// orders nothing.
    String limit(String statement, int count, int offset) {
        String paging = sql.limit(count, offset);
        if (paging.length() == 0 || !sqlServer() || hasTopLevelOrderBy(statement)) {
            return paging;
        }
        return " ORDER BY (SELECT NULL)" + paging;
    }
    /// Whether `statement` ends in an ORDER BY of its own, outside any
    /// parentheses, string literal or quoted identifier.
    static boolean hasTopLevelOrderBy(String statement) {
        int depth = 0;
        boolean found = false;
        int length = statement.length();
        for (int i = 0; i < length; i++) {
            char c = statement.charAt(i);
            if (c == '\'' || c == '"' || c == '[' || c == '`') {
                char close = c == '[' ? ']' : c;
                i++;
                while (i < length && !(statement.charAt(i) == close
                        && !(i + 1 < length && statement.charAt(i + 1) == close))) {
                    if (statement.charAt(i) == close) {
                        i++;
                    }
                    i++;
                }
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            } else if (depth == 0 && (c == 'O' || c == 'o') && statement.regionMatches(true, i, "ORDER", 0, 5)
                    && (i == 0 || !Character.isLetterOrDigit(statement.charAt(i - 1)))) {
                int j = i + 5;
                while (j < length && statement.charAt(j) <= ' ') {
                    j++;
                }
                if (j > i + 5 && statement.regionMatches(true, j, "BY", 0, 2)) {
                    found = true;
                }
            }
        }
        return found;
    }
    /// The discriminator condition and the tenant condition of `model`, joined
    /// by `AND`; empty when the entity has neither. Every read goes through
    /// [#tableSource] and every bulk write adds this, so the tenant predicate
    /// rides along wherever the discriminator already had to.
    String discriminatorCondition(EntityModel model, String alias) {
        String discriminator = typeCondition(model, alias);
        String tenant = tenantCondition(model, alias);
        if (tenant.length() == 0) {
            return discriminator;
        }
        return discriminator.length() == 0 ? tenant : discriminator + " AND " + tenant;
    }

    /// The backend's exception for a tenancy failure. Only reached when the
    /// connection is a [TenantSource].
    private RuntimeException tenantFailure(int kind, String message) {
        return ((TenantSource) sql).failure(kind, message);
    }

    /// The current tenant for an entity with a tenant field
    /// field, or null when the entity has none, the connection has no notion
    /// of a tenant (the client) or the caller asked to run unscoped.
    ///
    /// @throws RuntimeException (the backend's MissingTenantException) when the connection is tenant aware and
    /// no tenant is current. Failing closed is the point: answering every
    /// tenant's rows is the leak this feature exists to prevent.
    String tenant(EntityModel model) {
        if (model.tenantIndex() < 0 || !(sql instanceof TenantSource)) {
            return null;
        }
        TenantSource source = (TenantSource) sql;
        if (source.isUnscoped()) {
            bind(UNSCOPED_BINDING);
            return null;
        }
        String tenant = source.currentTenant();
        if (tenant == null) {
            throw tenantFailure(TenantSource.MISSING, "No current tenant for " + model.table());
        }
        TenantSource.Ids.check(tenant);
        bind(tenant);
        return tenant;
    }

    /// Ties the session to one tenant. The identity map answers a find from
    /// memory, so a session that loaded tenant A's row and then served tenant
    /// B would hand B that row without asking the database; a transaction that
    /// wrote for A would commit B's changes in it. Switching therefore fails
    /// until [#clear], which empties the map.
    private void bind(String tenant) {
        if (boundTenant == null) {
            boundTenant = tenant;
        } else if (!boundTenant.equals(tenant)) {
            throw tenantFailure(TenantSource.MISMATCH, "This session holds rows of " +
                    (UNSCOPED_BINDING.equals(boundTenant) ? "an unscoped context" : "tenant " + boundTenant) +
                    " and cannot be used for " + (UNSCOPED_BINDING.equals(tenant) ? "unscoped work" : "tenant " + tenant) +
                    "; call clear() or open a new session");
        }
    }

    /// Native SQL is never rewritten, so on a tenant-aware connection whose
    /// session maps a tenant-partitioned entity it is refused unless the caller
    /// opted in ([TenantSource#isNativeSqlAllowed]) or runs unscoped. Failing
    /// at creation names the call site; a native SELECT that silently read
    /// every tenant's rows would name nothing.
    void checkNativeSql() {
        if (!(sql instanceof TenantSource)) {
            return;
        }
        TenantSource source = (TenantSource) sql;
        if (source.isUnscoped() || source.isNativeSqlAllowed()) {
            return;
        }
        for (EntityModel<?> model : models.values()) {
            if (model.tenantIndex() >= 0) {
                throw tenantFailure(TenantSource.NATIVE_SQL, "Native SQL is not filtered by tenant and " +
                        "this session maps tenant-partitioned entities (" + model.table() + "). Run it inside " +
                        "TenantContext.allowNativeSql(...) after adding the tenant condition yourself, or inside " +
                        "TenantContext.runUnscoped(...)");
            }
        }
    }

    /// The tenant identifier is restricted to `[A-Za-z0-9_.-]` by
    /// [TenantSource.Ids#check], so it is written into the statement as a
    /// literal, exactly as the discriminator values are. A parameter would have
    /// to be threaded through every caller that builds a FROM clause, and a
    /// missed one would shift every later parameter by one.
    String tenantCondition(EntityModel model, String alias) {
        String tenant = tenant(model);
        if (tenant == null) {
            return "";
        }
        return (alias == null ? "" : alias + ".") + q(model.attributes()[model.tenantIndex()].column) +
               " = '" + tenant + "'";
    }

    /// Writes the current tenant into a new entity before its INSERT. An entity
    /// that already names a different tenant is refused rather than silently
    /// moved, since that is a caller trying to write into another tenant.
    private void stampTenant(Entry entry) {
        EntityModel model = entry.model;
        String tenant = tenant(model);
        if (tenant == null) {
            return;
        }
        int index = model.tenantIndex();
        Object existing = model.get(entry.entity, index);
        if (existing != null && !tenant.equals(existing)) {
            throw tenantFailure(TenantSource.MISMATCH, "Entity of " + model.table() + " belongs to tenant " + existing +
                                              ", not the current tenant " + tenant);
        }
        if (existing == null) {
            replace(entry, model.with(entry.entity, index, tenant));
        }
    }

    /// Refuses an UPDATE that would move a row to another tenant. The WHERE
    /// clause limits which row is written, not what it is set to, so without
    /// this a tenant could plant rows in a tenant it does not own -- through a
    /// managed entity or a merged detached one, which both end here. Checked
    /// after @PreUpdate, which could also set the field.
    private void checkTenantUnchanged(Entry entry) {
        EntityModel model = entry.model;
        int index = model.tenantIndex();
        if (index < 0 || !(sql instanceof TenantSource) || entry.snapshot == null) {
            return;
        }
        Object now = model.get(entry.entity, index);
        if (!same(now, entry.snapshot[index])) {
            throw tenantFailure(TenantSource.MISMATCH, "The tenant of a " + model.table() + " row cannot change (from " +
                                              entry.snapshot[index] + " to " + now + ")");
        }
    }

    private String typeCondition(EntityModel model, String alias) {
        if (model.discriminatorIndex() < 0) {
            return "";
        }
        String[] values = model.discriminatorValues();
        if (values.length == 0) {
            return "1=0";
        }
        StringBuilder condition = new StringBuilder(alias == null ? "" : alias + ".")
                                          .append(q(model.attributes()[model.discriminatorIndex()].column))
                                          .append(" IN (");
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                condition.append(',');
            }
            condition.append("'").append(values[i].replace("'", "''")).append("'");
        }
        return condition.append(')').toString();
    }
    String tableSource(EntityModel model) {
        String filter = discriminatorCondition(model, null);
        return filter.length() == 0 ? q(model.table())
                                    : "(SELECT * FROM " + q(model.table()) + " WHERE " + filter + ")";
    }
    String select(EntityModel model) {
        return select(model, tableSource(model));
    }
    private String select(EntityModel model, String source) {
        StringBuilder out = new StringBuilder("SELECT ");
        Attribute[] attrs = model.attributes();
        for (int i = 0; i < attrs.length; i++) {
            if (i > 0) {
                out.append(", ");
            }
            out.append(q(attrs[i].column));
        }
        return out.append(" FROM ").append(source).append(" cn1_entity").toString();
    }
    int[] kinds(EntityModel model) {
        Attribute[] attrs = model.attributes();
        int[] kinds = new int[attrs.length];
        for (int i = 0; i < attrs.length; i++) {
            kinds[i] = attrs[i].kind;
        }
        return kinds;
    }
    List<Object[]> read(String statement, Object[] params, int[] kinds) {
        check();
        checkParameterCount(params.length);
        try {
            return sql.query(statement, params, kinds);
        } catch (IOException e) {
            if (transaction) {
                rollbackOnly = true;
            }
            throw failure(e);
        }
    }
    int write(String statement, Object[] params) {
        check();
        checkParameterCount(params.length);
        try {
            return sql.execute(statement, params);
        } catch (IOException e) {
            if (transaction) {
                rollbackOnly = true;
            }
            throw failure(e);
        }
    }
    <T> T hydrate(EntityModel<T> model, Object[] values) {
        try {
            return hydrateInternal(model, values);
        } catch (RuntimeException error) {
            if (transaction) {
                rollbackOnly = true;
            }
            clear();
            throw error;
        }
    }
    private <T> T hydrateInternal(EntityModel<T> model, Object[] values) {
        if (oracle()) {
            Attribute[] attrs = model.attributes();
            for (int i = 0; i < attrs.length && i < values.length; i++) {
                if (values[i] == null && looseText(attrs[i])) {
                    values[i] = "";
                }
            }
        }
        if (model.discriminatorIndex() >= 0) {
            Object tag = values[model.discriminatorIndex()];
            EntityModel selected = null;
            for (EntityModel candidate : models.values()) {
                if (candidate.hierarchyRoot() == model.hierarchyRoot() && candidate.discriminatorValue().equals(tag)) {
                    selected = candidate;
                    break;
                }
            }
            if (selected == null || !model.type().isAssignableFrom(selected.type())) {
                throw new PersistenceException("Unknown or incompatible discriminator: " + tag);
            }
            model = selected;
        }
        Key key = new Key(model.hierarchyRoot().getName(), model.identifierFromRow(values));
        T entity = (T) identities.get(key);
        if (entity != null) {
            checkManagedIdentity(entries.get(entity));
            return entity;
        }
        Entry entry;
        if (model.immutable()) {
            entity = model.hydrate(values);
            entry = new Entry(model, entity, null);
            attachState(entry, false, values);
        } else {
            entity = model.create();
            entry = new Entry(model, entity, null);
            attachState(entry, false, values);
            assign(model, entity, values);
        }
        claim(model, entity);
        entries.put(entity, entry);
        entry.snapshot = snapshot(model, entity);
        entry.stored = null;
        Relationship[] relations = model.relationships();
        loading++;
        try {
            if (deferredFetch == 0) {
                for (int i = 0; i < relations.length; i++) {
                    if (!relations[i].lazy) {
                        initialize(entry.entity, i);
                    }
                }
            }
        } finally {
            loading--;
        }
        entity = (T) entry.entity;
        model.lifecycle(entity, 6);
        return entity;
    }
    private void insert(Entry entry, List<Entry> inserted) {
        if (!entry.fresh || entry.inserting || entry.removed) {
            return;
        }
        entry.inserting = true;
        inserted.add(entry);
        EntityModel model = entry.model;
        Attribute[] attrs = model.attributes();
        if (!entry.prePersisted) {
            model.lifecycle(entry.entity, 0);
        }
        cascadePersist(entry);
        resolveTargets(entry);
        // After @PrePersist, before the required-column check the tenant column is part of.
        stampTenant(entry);
        checkTransientAssociations(entry);
        if (!attrs[model.idIndex()].generated && !same(entry.initialId, model.identifier(entry.entity))) {
            throw new PersistenceException("Managed primary key cannot change");
        }
        for (int i = 0; i < model.relationships().length; i++) {
            Relationship relation = model.relationships()[i];
            if (relation.column < 0) {
                continue;
            }
            Object target = model.relation(entry.entity, i);
            Entry dependency = entries.get(target);
            if (dependency != null && dependency.fresh) {
                insert(dependency, inserted);
            }
        }
        resolveTargets(entry);
        StringBuilder cols = new StringBuilder();
        StringBuilder marks = new StringBuilder();
        List<Object> args = new ArrayList<Object>();
        int version = model.versionIndex();
        if (version >= 0) {
            replace(entry, model.with(entry.entity, version, Long.valueOf(0)));
        }
        for (int i = 0; i < attrs.length; i++) {
            if (!inserted(attrs[i])) {
                continue;
            }
            if (!args.isEmpty()) {
                cols.append(", ");
                marks.append(", ");
            }
            cols.append(q(attrs[i].column));
            marks.append('?');
            Object bound = model.get(entry.entity, i);
            validateTextKey(model, i, bound);
            for (int ri = 0; ri < model.relationships().length; ri++) {
                if (model.relationships()[ri].column >= 0 && i >= model.relationships()[ri].column &&
                        i < model.relationships()[ri].column +
                                        model(model.relationships()[ri].target).idIndexes().length) {
                    Entry dependency = entries.get(model.relation(entry.entity, ri));
                    if (dependency != null && dependency.fresh &&
                            (dependency.model.attributes()[dependency.model.idIndex()].generated || immediateForeignKeys())) {
                        // MySQL also defers known keys until their rows exist.
                        // Required cycles are rejected when the session opens.
                        bound = null;
                        if (entry.deferredForeignKeys == null) {
                            entry.deferredForeignKeys = new boolean[attrs.length];
                        }
                        entry.deferredForeignKeys[i] = true;
                    }
                }
            }
            args.add(bound);
        }
        String statement = args.isEmpty()
                                   ? sql.insertDefaults(q(model.table()), q(attrs[model.idIndex()].column))
                                   : "INSERT INTO " + q(model.table()) + " (" + cols + ") VALUES (" + marks + ")";
        int id = model.idIndex();
        if (attrs[id].generated) {
            try {
                replace(entry, model.with(entry.entity, id, Long.valueOf(sql.insert(statement, args.toArray(), attrs[id].column))));
            } catch (IOException e) {
                throw failure(e);
            }
        } else {
            write(statement, args.toArray());
        }
        claim(model, entry.entity);
        entry.fresh = false;
        entry.inserting = false;
        entry.snapshot = snapshot(model, entry.entity);
        entry.stored = null;
        int arg = 0;
        for (int i = 0; i < attrs.length; i++) {
            if (inserted(attrs[i])) {
                Object value = args.get(arg++);
                entry.snapshot[i] = value instanceof byte[] ? ((byte[]) value).clone() : value;
            }
        }
        // Before a callback can write to the row, which is a change after this one.
        noteInserted(entry);
        model.lifecycle(entry.entity, 1);
        noteWritten(model, entry.entity, CommitObserver.PERSISTED);
        cascadePersist(entry);
    }
    /// Whether an INSERT names the column: not a generated key, and not a
    /// `@Column(insertable = false)` one, whose row starts at the database default.
    private static boolean inserted(Attribute a) {
        return !a.generated && a.insertable;
    }
    private void completeInsert(Entry entry) {
        resolveTargets(entry);
        checkManagedIdentity(entry);
        checkTransientAssociations(entry);
        EntityModel model = entry.model;
        int version = model.versionIndex();
        if (version >= 0 && !same(model.get(entry.entity, version), entry.snapshot[version])) {
            throw new PersistenceException("Version is managed by the ORM");
        }
        if (entry.deferredForeignKeys == null) {
            return;
        }
        // Finish identity-key cycles after all generated IDs exist. These are
        // insert writes, with no update callbacks or version increment.
        List<Object> args = new ArrayList<Object>();
        StringBuilder columns = new StringBuilder();
        for (int i = 0; i < entry.deferredForeignKeys.length; i++) {
            if (!entry.deferredForeignKeys[i]) {
                continue;
            }
            if (columns.length() > 0) {
                columns.append(", ");
            }
            columns.append(q(model.attributes()[i].column)).append(" = ?");
            Object value = model.get(entry.entity, i);
            args.add(value);
        }
        args.addAll(Arrays.asList(model.keyValues(model.identifier(entry.entity))));
        if (write("UPDATE " + q(model.table()) + " SET " + columns + " WHERE " + keyCondition(model, null),
                    args.toArray()) != 1) {
            throw new OptimisticLockException("Inserted row no longer exists: " + model.table());
        }
        int arg = 0;
        for (int i = 0; i < entry.deferredForeignKeys.length; i++) {
            if (entry.deferredForeignKeys[i]) {
                Object value = args.get(arg++);
                entry.snapshot[i] = value instanceof byte[] ? ((byte[]) value).clone() : value;
                if (entry.stored != null) {
                    entry.stored[i] = entry.snapshot[i];
                }
            }
        }
        noteCompleted(entry);
        entry.deferredForeignKeys = null;
    }
    /// The references an insert left out for later are part of it, and of what the
    /// row was for the writes since.
    private void noteCompleted(Entry entry) {
        if (!observesRows(entry.model)) {
            return;
        }
        Object key = entry.model.identifierFromRow(entry.snapshot);
        boolean found = false;
        for (int i = rowChanges.size() - 1; i >= 0 && !found; i--) {
            RowChange change = rowChanges.get(i);
            if (change.model.table().equals(entry.model.table()) && same(key, change.key())) {
                found = change.before == null;
                for (int field = 0; field < entry.deferredForeignKeys.length; field++) {
                    if (entry.deferredForeignKeys[field]) {
                        if (change.before != null) {
                            change.before[field] = entry.snapshot[field];
                            change.seen[field] = entry.snapshot[field];
                        }
                        if (change.after != null) {
                            change.after[field] = entry.snapshot[field];
                        }
                    }
                }
            }
        }
    }
    private void checkTransientAssociations(Entry entry) {
        PersistenceException problem = associationProblem(entry);
        if (problem != null) {
            throw problem;
        }
    }
    /// Why the row cannot be written as the entity stands, or null.
    private PersistenceException associationProblem(Entry entry) {
        EntityModel owner = entry.model;
        Attribute[] attributes = owner.attributes();
        for (int i = 0; i < attributes.length; i++) {
            validateTextKey(owner, i, owner.get(entry.entity, i));
            boolean association = false;
            for (Relationship relation : owner.relationships()) {
                if (relation.column >= 0 && i >= relation.column
                        && i < relation.column + model(relation.target).idIndexes().length) {
                    association = true;
                }
            }
            if (!association && !attributes[i].generated && !attributes[i].version && owner.required(entry.entity, i)
                    && owner.get(entry.entity, i) == null) {
                return new PersistenceException("Required attribute is null: " + owner.type().getName() + "."
                        + attributes[i].field);
            }
        }
        Relationship[] relations = owner.relationships();
        for (int i = 0; i < relations.length; i++) {
            Relationship relation = relations[i];
            if (relation.column < 0) {
                continue;
            }
            Object target = owner.relation(entry.entity, i);
            if (target == null && owner.required(entry.entity, relation.column)
                    && owner.get(entry.entity, relation.column) == null) {
                return new PersistenceException("Required relationship is null: " + relation.field);
            }
            if (target != null && entries.get(target) == null) {
                EntityModel targetModel = model(relation.target);
                Object targetId = targetModel.identifier(target);
                if (targetId == null || (targetModel.attributes()[targetModel.idIndex()].generated &&
                        targetId instanceof Number && ((Number) targetId).longValue() == 0)) {
                    return new PersistenceException("Transient association without cascade PERSIST: " + relation.field);
                }
                try {
                    targetModel.keyValues(targetId);
                } catch (IllegalArgumentException error) {
                    return new PersistenceException("Incomplete relationship identifier: " + relation.field, error);
                }
            }
        }
        return null;
    }
    private void insertPending(List<Entry> inserted) {
        int first = inserted.size();
        int previous;
        do {
            previous = inserted.size();
            for (Entry entry : new ArrayList<Entry>(entries.values())) {
                insert(entry, inserted);
            }
        } while (previous != inserted.size());
        for (int i = first; i < inserted.size(); i++) {
            completeInsert(inserted.get(i));
        }
    }
    /// A column the insert leaves out has what the database gives it.
    private void noteInserted(Entry entry) {
        if (!observesRows(entry.model)) {
            return;
        }
        Object[] after = entry.snapshot;
        for (Attribute attribute : entry.model.attributes()) {
            if (!attribute.insertable) {
                after = rowsOf(entry.model, entry.model.identifierFromRow(entry.snapshot)).get(0);
                entry.stored = after;
                break;
            }
        }
        noteRow(entry.model, null, after);
    }
    private boolean update(Entry entry, List<Entry> inserted, boolean checkCollections) {
        resolveTargets(entry);
        checkTransientAssociations(entry);
        EntityModel model = entry.model;
        Attribute[] attrs = model.attributes();
        Object[] now = snapshot(model, entry.entity);
        int version = model.versionIndex();
        if (!same(model.identifierFromRow(now), model.identifierFromRow(entry.snapshot))) {
            throw new PersistenceException("Managed primary key cannot change");
        }
        if (version >= 0 && !same(now[version], entry.snapshot[version])) {
            throw new PersistenceException("Version is managed by the ORM");
        }
        boolean dirty = false;
        for (int i = 0; i < attrs.length; i++) {
            if (!attrs[i].id && !attrs[i].version && attrs[i].updatable && !same(now[i], entry.snapshot[i])) {
                dirty = true;
            }
        }
        EntityState state = state(entry.entity);
        Relationship[] relations = model.relationships();
        for (int i = 0; i < relations.length; i++) {
            if (checkCollections && state != null && state.loaded[i] && relations[i].many) {
                List current = relationKeys(relations[i], model.relation(entry.entity, i));
                List previous = entry.collections[i];
                if (previous == null || !sameKeys(current, previous,
                        relations[i].element || relations[i].orderColumn.length() > 0)) {
                    dirty = true;
                }
            }
        }
        if (!dirty) {
            return false;
        }
        model.lifecycle(entry.entity, 2);
        checkTenantUnchanged(entry);
        cascadePersist(entry);
        insertPending(inserted);
        checkTransientAssociations(entry);
        now = snapshot(model, entry.entity);
        if (!same(model.identifierFromRow(now), model.identifierFromRow(entry.snapshot)) ||
                version >= 0 && !same(now[version], entry.snapshot[version])) {
            throw new PersistenceException("Lifecycle callback changed an identifier or version");
        }
        List<Object> args = new ArrayList<Object>();
        StringBuilder set = new StringBuilder();
        for (int i = 0; i < attrs.length; i++) {
            if (attrs[i].id || attrs[i].version || !attrs[i].updatable || same(now[i], entry.snapshot[i])) {
                continue;
            }
            if (!args.isEmpty()) {
                set.append(", ");
            }
            set.append(q(attrs[i].column)).append(" = ?");
            args.add(now[i]);
        }
        if (args.isEmpty() && version < 0) {
            return true;
        }
        Long next = null;
        if (version >= 0) {
            long previous = ((Number) entry.snapshot[version]).longValue();
            if (previous == (attrs[version].kind == Attribute.INTEGER ? Integer.MAX_VALUE : Long.MAX_VALUE)) {
                throw new PersistenceException("Version overflow");
            }
            next = Long.valueOf(previous + 1);
            if (set.length() > 0) {
                set.append(", ");
            }
            set.append(q(attrs[version].column)).append(" = ?");
            args.add(next);
        }
        String where = condition(entry, args);
        Object[] before = storedRow(entry);
        int changed = write("UPDATE " + q(model.table()) + " SET " + set + " WHERE " + where, args.toArray());
        if (changed != 1) {
            throw new OptimisticLockException("Stale or missing row: " + model.table());
        }
        if (version >= 0) {
            replace(entry, model.with(entry.entity, version, next));
        }
        Object[] previous = entry.snapshot;
        Object[] known = observesRows(model) ? known(entry) : null;
        entry.snapshot = snapshot(model, entry.entity);
        if (observesRows(model)) {
            Object[] after = before.clone();
            Object[] seen = before.clone();
            for (int i = 0; i < attrs.length; i++) {
                // The object may have other values that were not written.
                if (attrs[i].version || attrs[i].updatable && !same(now[i], previous[i])) {
                    after[i] = entry.snapshot[i];
                    seen[i] = known[i];
                }
            }
            entry.stored = after;
            noteRow(model, before, after, seen);
        }
        return true;
    }
    /// The row as the object of `entry` shows it. A column its insert left out is
    /// not in the object, but was read when the row was written.
    private static Object[] known(Entry entry) {
        Object[] result = entry.snapshot.clone();
        Attribute[] attributes = entry.model.attributes();
        for (int i = 0; i < result.length; i++) {
            if (!attributes[i].insertable) {
                result[i] = entry.row()[i];
            }
        }
        return result;
    }
    /// The row of a `@Synced` entity as it is now, which this session is about to
    /// write: others may have written its other columns since it was read here,
    /// and what is recorded as its old values has to be what was there. Null for
    /// other entities.
    private Object[] storedRow(Entry entry) {
        if (!observesRows(entry.model)) {
            return null;
        }
        EntityModel model = entry.model;
        List<Object[]> rows = affected(model, selectToLock(model),
                model.keyValues(model.identifier(entry.entity)));
        // Without a row the statement changes none, which its caller reports.
        return rows.isEmpty() ? entry.row() : rows.get(0);
    }
    private void prepareDeletes() {
        for (Entry entry : new ArrayList<Entry>(entries.values())) {
            entry.prepared = false;
            if (entry.removed) {
                prepareDelete(entry);
            }
        }
    }
    private void prepareDelete(Entry entry) {
        checkManagedIdentity(entry);
        entry.prepared = true;
        // Before its references are cleared, which is no change of its own.
        entry.deleted = storedRow(entry);
        entry.known = entry.deleted == null ? null : known(entry);
        entry.noted = rowChanges.size();
        StringBuilder changes = new StringBuilder();
        for (Relationship relation : entry.model.relationships()) {
            if (relation.column >= 0 && entry.model.attributes()[relation.column].nullable) {
                for (String column : foreignColumns(entry.model, relation)) {
                    if (changes.length() > 0) {
                        changes.append(", ");
                    }
                    changes.append(q(column)).append(" = NULL");
                }
            }
        }
        if (changes.length() > 0) {
            List<Object> args = new ArrayList<Object>();
            String where = condition(entry, args);
            if (write("UPDATE " + q(entry.model.table()) + " SET " + changes + " WHERE " + where,
                        args.toArray()) != 1) {
                throw new OptimisticLockException("Stale row during deletion: " + entry.model.table());
            }
        }
    }
    private void delete(Entry entry) {
        if (!entries.containsKey(entry.entity)) {
            return;
        }
        if (entry.deleting) {
            if (!immediateForeignKeys()) {
                return;
            }
            throw new PersistenceException("Cyclic non-nullable delete dependencies");
        }
        entry.deleting = true;
        if (!entry.prepared) {
            // Removed since, by a callback of another entity.
            prepareDelete(entry);
        }
        for (Entry dependent : new ArrayList<Entry>(entries.values())) {
            if (!sameInstance(dependent, entry) && dependent.removed) {
                for (Relationship relation : dependent.model.relationships()) {
                    if (relation.column < 0 || dependent.model.attributes()[relation.column].nullable ||
                            !relation.target.isInstance(entry.entity)) {
                        continue;
                    }
                    Object[] fk = new Object[entry.model.idIndexes().length];
                    for (int i = 0; i < fk.length; i++) {
                        fk[i] = dependent.snapshot[relation.column + i];
                    }
                    Object key = fk.length == 1 ? fk[0] : Identifier.of(fk);
                    if (same(key, entry.model.identifier(entry.entity))) {
                        // cn1-rule: VisitsAgain - a ring of rows that all require each other cannot be stored, so
                        // there is none to go round
                        delete(dependent);
                    }
                }
            }
        }
        entry.model.lifecycle(entry.entity, 4);
        checkManagedIdentity(entry);
        for (EntityModel owner : models.values()) {
            for (Relationship relation : owner.relationships()) {
                if (relation.many && relation.mappedBy.length() == 0) {
                    if (owner.type().isInstance(entry.entity)) {
                        write("DELETE FROM " + q(relation.joinTable) + " WHERE " +
                                        matches(joinColumns(relation.joinColumn, owner), null),
                                owner.keyValues(owner.identifier(entry.entity)));
                    }
                    if (!relation.element && relation.target.isInstance(entry.entity)) {
                        write("DELETE FROM " + q(relation.joinTable) + " WHERE " +
                                        matches(joinColumns(relation.inverseJoinColumn, entry.model), null),
                                entry.model.keyValues(entry.model.identifier(entry.entity)));
                    }
                }
            }
        }
        List<Object> args = new ArrayList<Object>();
        String where = condition(entry, args);
        int changed = write("DELETE FROM " + q(entry.model.table()) + " WHERE " + where, args.toArray());
        if (changed != 1) {
            throw new OptimisticLockException("Stale or missing row: " + entry.model.table());
        }
        detachOne(entry.entity);
        entry.model.lifecycle(entry.entity, 5);
        noteWritten(entry.model, entry.entity, CommitObserver.REMOVED);
        noteDeleted(entry);
    }
    /// The row may have been written once more since [#prepareDelete], by a
    /// callback: it went as that left it.
    private void noteDeleted(Entry entry) {
        if (!observesRows(entry.model)) {
            return;
        }
        Object[] before = entry.deleted.clone();
        Object[] seen = entry.known.clone();
        Object key = entry.model.identifierFromRow(before);
        for (int i = Math.min(entry.noted, rowChanges.size()); i < rowChanges.size(); i++) {
            RowChange change = rowChanges.get(i);
            if (change.after != null && change.before != null && change.after.length == before.length
                    && change.model.table().equals(entry.model.table()) && same(key, change.key())) {
                for (int field = 0; field < before.length; field++) {
                    if (!same(change.before[field], change.after[field])) {
                        before[field] = change.after[field];
                        seen[field] = change.after[field];
                    }
                }
            }
        }
        noteRow(entry.model, before, null, seen);
    }
    private void checkManagedIdentity(Entry entry) {
        if (entry.snapshot == null) {
            return;
        }
        if (!same(entry.model.identifierFromRow(entry.snapshot), entry.model.identifier(entry.entity))) {
            throw new PersistenceException("Managed primary key cannot change");
        }
        int version = entry.model.versionIndex();
        if (version >= 0 && !same(entry.snapshot[version], entry.model.get(entry.entity, version))) {
            throw new PersistenceException("Version is managed by the ORM");
        }
    }
    private String condition(Entry entry, List<Object> args) {
        EntityModel model = entry.model;
        int version = model.versionIndex();
        for (int index : model.idIndexes()) {
            args.add(entry.snapshot[index]);
        }
        String where = keyCondition(model, null);
        if (version >= 0) {
            where += " AND " + q(model.attributes()[version].column) + " = ?";
            args.add(entry.snapshot[version]);
        }
        return where;
    }
    static Object[] concat(Object[] left, Object[] right) {
        Object[] out = new Object[left.length + right.length];
        System.arraycopy(left, 0, out, 0, left.length);
        System.arraycopy(right, 0, out, left.length, right.length);
        return out;
    }
    static String placeholders(int count) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                result.append(", ");
            }
            result.append('?');
        }
        return result.toString();
    }
    String[] keyColumns(EntityModel model) {
        int[] keys = model.idIndexes();
        String[] columns = new String[keys.length];
        for (int i = 0; i < keys.length; i++) {
            columns[i] = model.attributes()[keys[i]].column;
        }
        return columns;
    }
    String[] joinColumns(String prefix, EntityModel model) {
        String[] keys = keyColumns(model);
        String[] columns = new String[keys.length];
        for (int i = 0; i < keys.length; i++) {
            columns[i] = prefix + (keys.length == 1 ? "" : "_" + keys[i]);
        }
        return columns;
    }
    String[] foreignColumns(EntityModel owner, Relationship relation) {
        String[] columns = new String[model(relation.target).idIndexes().length];
        for (int i = 0; i < columns.length; i++) {
            columns[i] = owner.attributes()[relation.column + i].column;
        }
        return columns;
    }
    String matches(String[] columns, String alias) {
        StringBuilder result = new StringBuilder();
        for (String column : columns) {
            if (result.length() > 0) {
                result.append(" AND ");
            }
            if (alias != null) {
                result.append(alias).append('.');
            }
            result.append(q(column)).append(" = ?");
        }
        return result.toString();
    }
    String quoted(String[] columns) {
        StringBuilder result = new StringBuilder();
        for (String column : columns) {
            if (result.length() > 0) {
                result.append(", ");
            }
            result.append(q(column));
        }
        return result.toString();
    }
    String joinEquality(String[] left, String leftAlias, String[] right, String rightAlias) {
        if (left.length != right.length) {
            throw new PersistenceException("Relationship key widths differ");
        }
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < left.length; i++) {
            if (i > 0) {
                result.append(" AND ");
            }
            result.append(leftAlias)
                    .append('.')
                    .append(q(left[i]))
                    .append(" = ")
                    .append(rightAlias)
                    .append('.')
                    .append(q(right[i]));
        }
        return result.toString();
    }
    private void appendJoinDefinition(StringBuilder statement, String[] names, EntityModel model) {
        int[] ids = model.idIndexes();
        for (int i = 0; i < ids.length; i++) {
            if (i > 0) {
                statement.append(", ");
            }
            Attribute attr = model.attributes()[ids[i]];
            String type = attr.declaredType;
            if (type == null) {
                String keyType = sql.assignedKeyColumn(attr.kind);
                int end = keyType.indexOf(" PRIMARY KEY");
                type = end < 0 ? sql.columnType(attr.kind) : keyType.substring(0, end).replace(" NOT NULL", "");
            }
            // A foreign key compares as the key it names, so it takes its collation.
            statement.append(q(names[i])).append(' ').append(type).append(collateClause(attr)).append(" NOT NULL");
        }
    }
    String keyCondition(EntityModel model, String alias) {
        StringBuilder result = new StringBuilder();
        for (int id : model.idIndexes()) {
            if (result.length() > 0) {
                result.append(" AND ");
            }
            if (alias != null) {
                result.append(alias).append('.');
            }
            result.append(q(model.attributes()[id].column)).append(" = ?");
        }
        // Finds, single-row updates and deletes and the counter all address a
        // row by its key; the tenant condition makes another tenant's row with
        // that key read as missing.
        String tenant = tenantCondition(model, alias);
        if (tenant.length() > 0) {
            result.append(" AND ").append(tenant);
        }
        return result.toString();
    }
    /// Puts `next` in the place `entry`'s entity held: in the entry, in the
    /// identity map and as the key of the entry itself. A no-op for a mutable
    /// entity, which [EntityModel#with] answers unchanged.
    private void replace(Entry entry, Object next) {
        Object previous = entry.entity;
        if (sameInstance(previous, next)) {
            return;
        }
        entries.remove(previous);
        entry.entity = next;
        entries.put(next, entry);
        forwards.put(previous, next);
        EntityState state = valueStates.remove(previous);
        if (state != null) {
            state.entity = next;
            valueStates.put(next, state);
            rebind(entry.model, state, previous, next);
        }
        // Keyed by the previous instance's identifier: a generated key is not
        // claimed until its row exists, so an unclaimed one finds nothing here.
        Key key = key(entry.model, previous);
        if (sameInstance(identities.get(key), previous)) {
            identities.put(key, next);
        }
    }
    /// Binds the holders a replacing record brought with it. A holder the copy
    /// shares with the record it replaces is bound already; a new one says
    /// itself whether its value has been read.
    private void rebind(EntityModel model, EntityState state, Object previous, Object next) {
        Relationship[] relations = model.relationships();
        for (int i = 0; i < relations.length; i++) {
            Object holder = model.holder(next, i);
            if (sameInstance(holder, model.holder(previous, i))) {
                continue;
            }
            Refs.bind(holder, state, i, relations[i].target, Refs.storedKey(holder), keyless(relations[i]));
            state.loaded[i] = Refs.loaded(holder);
            if (!state.loaded[i] && relations[i].column >= 0) {
                state.keys[i] = Refs.storedKey(holder);
            }
        }
    }
    private void claim(EntityModel model, Object entity) {
        Key key = key(model, entity);
        Object existing = identities.get(key);
        if (existing != null && !sameInstance(existing, entity)) {
            throw new PersistenceException("Two instances have the same identity: " + model.table());
        }
        identities.put(key, entity);
    }
    private static Key key(EntityModel model, Object entity) {
        return new Key(model.hierarchyRoot().getName(), model.identifier(entity));
    }
    private static void assign(EntityModel model, Object entity, Object[] values) {
        model.read(entity, values);
    }
    private static void copy(EntityModel model, Object from, Object to) {
        assign(model, to, values(model, from));
    }
    private Object[] snapshot(EntityModel model, Object entity) {
        Object[] result = values(model, entity);
        EntityState state = model.immutable() ? valueStates.get(entity) : null;
        if (state != null) {
            // An eager to-one of a record is an Optional, empty until it is
            // read; its foreign key is the one the row was read with.
            Relationship[] relations = model.relationships();
            for (int i = 0; i < relations.length; i++) {
                if (relations[i].column < 0 || state.loaded[i]) {
                    continue;
                }
                Object key = state.keys[i];
                int width = model(relations[i].target).idIndexes().length;
                for (int part = 0; part < width; part++) {
                    result[relations[i].column + part] = key instanceof Identifier
                            ? ((Identifier) key).values()[part] : key;
                }
            }
        }
        return result;
    }
    private static Object[] values(EntityModel model, Object entity) {
        Object[] result = new Object[model.attributes().length];
        for (int i = 0; i < result.length; i++) {
            Object value = model.get(entity, i);
            result[i] = value instanceof byte[] ? ((byte[]) value).clone() : value;
        }
        return result;
    }
    // Sessions, managed instances, and generated model descriptors have identity
    // semantics. Domain equals() must never determine their context ownership.
    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    static boolean sameInstance(Object left, Object right) {
        return left == right;
    }
    private static boolean containsKey(List keys, Object key) {
        for (Object candidate : keys) {
            if (same(candidate, key)) {
                return true;
            }
        }
        return false;
    }
    private static boolean sameKeys(List left, List right, boolean ordered) {
        if (left.size() != right.size()) {
            return false;
        }
        for (int i = 0; i < left.size(); i++) {
            if (ordered ? !same(left.get(i), right.get(i)) : !containsKey(right, left.get(i))) {
                return false;
            }
        }
        return true;
    }
    private static boolean same(Object a, Object b) {
        if (a instanceof byte[] && b instanceof byte[]) {
            return Arrays.equals((byte[]) a, (byte[]) b);
        }
        return sameInstance(a, b) || (a != null && a.equals(b));
    }
    private static PersistenceException failure(IOException e) {
        return new PersistenceException(e.getMessage(), e);
    }
    private static final class Entry {
        final EntityModel model;
        // Not final: an immutable entity is replaced by a copy each time the
        // session changes it. See replace.
        Object entity;
        Object[] snapshot;
        /// The row of a `@Synced` entity where it can differ from `snapshot`: a
        /// column the object has a value for that is not written, or that a bulk
        /// statement wrote. Null while they are the same.
        Object[] stored;
        /// The row of a `@Synced` entity that is being deleted, as it was before.
        Object[] deleted;
        /// The same row as its object showed it.
        Object[] known;
        /// How many changes were noted by then.
        int noted;
        /// Whether [#prepareDelete] saw it in this pass.
        boolean prepared;
        Object initialId;
        boolean fresh;
        boolean removed;
        boolean inserting;
        /// Its @PrePersist already ran, in persist(); the INSERT does not run it again.
        boolean prePersisted;
        /// Inserted before any flush, which has yet to write its collections:
        /// they are part of the INSERT, not a change that makes the row dirty.
        boolean collectionsPending;
        boolean[] deferredForeignKeys;
        boolean deleting;
        List[] collections;
        Entry(EntityModel model, Object entity, Object[] snapshot) {
            this.model = model;
            this.entity = entity;
            this.snapshot = snapshot;
        }
        Object[] row() {
            return stored == null ? snapshot : stored;
        }
    }
    private static final class Key {
        final String type;
        final Object id;
        Key(String type, Object id) {
            this.type = type;
            this.id = id instanceof byte[] ? ((byte[]) id).clone()
                      : id instanceof Integer || id instanceof Short || id instanceof Byte
                              ? Long.valueOf(((Number) id).longValue())
                              : id;
        }
        @Override
        public int hashCode() {
            return 31 * type.hashCode() + (id == null                    ? 0
                                                  : id instanceof byte[] ? Arrays.hashCode((byte[]) id)
                                                                         : id.hashCode());
        }
        @Override
        public boolean equals(Object o) {
            return o instanceof Key && type.equals(((Key) o).type) && same(id, ((Key) o).id);
        }
    }

    /// The managed entities by identity, iterated in the order they were added.
    private static final class EntryMap {
        private final LinkedHashMap<Same, Entry> map = new LinkedHashMap<Same, Entry>();

        Entry get(Object entity) {
            return map.get(new Same(entity));
        }

        boolean containsKey(Object entity) {
            return map.containsKey(new Same(entity));
        }

        Entry put(Object entity, Entry entry) {
            return map.put(new Same(entity), entry);
        }

        Entry remove(Object entity) {
            return map.remove(new Same(entity));
        }

        int size() {
            return map.size();
        }

        void clear() {
            map.clear();
        }

        java.util.Collection<Entry> values() {
            return map.values();
        }

        List<Object> keySet() {
            List<Object> out = new ArrayList<Object>(map.size());
            for (Same key : map.keySet()) {
                out.add(key.value);
            }
            return out;
        }
    }

    /// An object compared by identity, as IdentityHashMap compares its keys.
    private static final class Same {
        final Object value;

        Same(Object value) {
            this.value = value;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(value);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Same && ((Same) other).value == value; // NOPMD CompareObjectsWithEquals - identity is the point of Same
        }
    }
}
