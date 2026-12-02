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
package com.codename1.impl.migration;

import com.codename1.migration.MigrateResult;
import com.codename1.migration.MigrationCallback;
import com.codename1.migration.MigrationContext;
import com.codename1.migration.MigrationException;
import com.codename1.migration.MigrationInfo;
import com.codename1.migration.MigrationSet;
import com.codename1.migration.MigrationState;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// The migration algorithm, identical in an application and on a server: resolve the scripts
/// for this engine, read the history, check one against the other, apply what is missing.
///
/// Everything engine specific sits behind [MigrationTarget].
///
/// Internal migration runtime; not an application API.
/// @hidden
@com.codename1.impl.SharedWithBackend
public final class MigrationEngine {
    /// The settings of one run. A plain record the public `Migrator` fills in.
    public static final class Options {
        /// Overrides the set's history table when not null.
        public String table;
        /// Adopt a database that has tables and no history, instead of refusing it.
        public boolean baselineOnMigrate;
        /// The version an adopted database is taken to be at.
        public String baselineVersion = "1";
        /// The description of the baseline row.
        public String baselineDescription = "<< Flyway Baseline >>";
        /// Check the history against the scripts before applying anything.
        public boolean validateOnMigrate = true;
        /// Apply a migration older than the newest applied one instead of refusing it.
        public boolean outOfOrder;
        /// Refuse [MigrationEngine#clean()].
        public boolean cleanDisabled = true;
        /// The highest version to apply, or null for all.
        public String target;
        /// Tolerate a history newer than this build.
        public boolean ignoreFutureMigrations = true;
        /// The name recorded in the history, or null for the database user.
        public String installedBy;
        /// How long to wait for another process's migration, in roughly one-second slices.
        public int lockRetryCount = 50;
        /// Replace `${name}` in SQL scripts. Off here, so a client application's
        /// existing scripts keep running as written; the backend turns it on, as
        /// Spring Boot's Flyway does, unless `cn1.flyway.placeholderReplacement`
        /// says otherwise.
        public boolean placeholderReplacement;
        /// What opens a placeholder.
        public String placeholderPrefix = "${";
        /// What closes a placeholder.
        public String placeholderSuffix = "}";
        /// The placeholder values, by name.
        public java.util.Map<String, String> placeholders = new java.util.HashMap<String, String>();
    }

    private final MigrationTarget target;
    private final MigrationSet set;
    private final Options options;
    private final HistoryTable history;

    /// Binds a set to a target.
    public MigrationEngine(MigrationTarget target, MigrationSet set, Options options) {
        this.target = target;
        this.set = set;
        this.options = options;
        this.history = new HistoryTable(target, options.table != null ? options.table : set.getTable());
    }

    // ------------------------------------------------------------------ resolution

    private List<MigrationEntry> resolve(boolean repeatable) throws MigrationException {
        MigrationEntry[] all = set.entries();
        String dialect = target.dialect();
        List<MigrationEntry> chosen = new ArrayList<MigrationEntry>();
        boolean[] seen = new boolean[all.length];
        for (int i = 0; i < all.length; i++) {
            boolean entryRepeatable = all[i].version() == null;
            if (seen[i] || entryRepeatable != repeatable || !all[i].isMigration()) {
                continue;
            }
            MigrationEntry common = null;
            MigrationEntry specific = null;
            for (int j = i; j < all.length; j++) {
                boolean candidateRepeatable = all[j].version() == null;
                if (seen[j] || candidateRepeatable != repeatable || !all[j].isMigration()
                        || !same(all[i], all[j])) {
                    continue;
                }
                seen[j] = true;
                MigrationEntry entry = all[j];
                if (entry.dialect() == null) {
                    if (common != null) {
                        throw new MigrationException(MigrationException.INVALID_SET,
                                "Two migrations share " + label(entry) + " in set " + set.getName());
                    }
                    common = entry;
                } else if (entry.dialect().equals(dialect)) {
                    if (specific != null) {
                        throw new MigrationException(MigrationException.INVALID_SET, "Two " + dialect
                                + " migrations share " + label(entry) + " in set " + set.getName());
                    }
                    specific = entry;
                }
            }
            // An engine's own script takes the place of the common one: Oracle,
            // say, needs other column types than the script every other engine
            // shares, and copying that script once per engine to say so would be
            // worse.
            MigrationEntry pick = specific != null ? specific : common;
            if (pick == null) {
                throw new MigrationException(MigrationException.INVALID_SET, label(all[i]) + " in set "
                        + set.getName() + " has no script for " + dialect);
            }
            chosen.add(pick);
        }
        // Insertion sort: the list is short and usually already in order.
        for (int i = 1; i < chosen.size(); i++) {
            MigrationEntry moving = chosen.get(i);
            int at = i;
            while (at > 0 && order(chosen.get(at - 1), moving) > 0) {
                chosen.set(at, chosen.get(at - 1));
                at--;
            }
            chosen.set(at, moving);
        }
        return chosen;
    }

    private static boolean same(MigrationEntry a, MigrationEntry b) {
        if (a.version() == null) {
            return a.description().equals(b.description());
        }
        return MigrationVersion.compare(a.version(), b.version()) == 0;
    }

    private static int order(MigrationEntry a, MigrationEntry b) {
        if (a.version() == null) {
            return a.description().compareTo(b.description());
        }
        return MigrationVersion.compare(a.version(), b.version());
    }

    private static String label(MigrationEntry entry) {
        return entry.version() == null ? "repeatable migration '" + entry.description() + "'"
                : "version " + entry.version();
    }

    private static MigrationEntry find(List<MigrationEntry> resolved, String version) {
        for (MigrationEntry entry : resolved) {
            if (MigrationVersion.compare(entry.version(), version) == 0) {
                return entry;
            }
        }
        return null;
    }

    private static String highest(List<MigrationEntry> resolved) {
        return resolved.isEmpty() ? null : resolved.get(resolved.size() - 1).version();
    }

    // ------------------------------------------------------------------ history reading

    /// The history as every decision reads it: a version that an undo script took
    /// back loses its rows up to and including that undo, so it is pending again,
    /// and a later run of it counts as the one that applied it. `info` alone reads
    /// the whole history.
    static List<HistoryTable.Row> effective(List<HistoryTable.Row> rows) {
        List<HistoryTable.Row> out = null;
        for (int i = rows.size() - 1; i >= 0; i--) {
            HistoryTable.Row row = rows.get(i);
            if (!row.success || !MigrationEntry.UNDO_SQL.equals(row.type) || row.version == null) {
                continue;
            }
            if (out == null) {
                out = new ArrayList<HistoryTable.Row>(rows);
            }
            // Drop this undo and every earlier row of its version.
            for (int j = out.size() - 1; j >= 0; j--) {
                HistoryTable.Row other = out.get(j);
                if (other.rank <= row.rank && other.version != null
                        && MigrationVersion.isValid(other.version) && MigrationVersion.isValid(row.version)
                        && MigrationVersion.compare(other.version, row.version) == 0) {
                    out.remove(j);
                }
            }
        }
        return out == null ? rows : out;
    }

    private static String baselineOf(List<HistoryTable.Row> rows) {
        for (HistoryTable.Row row : rows) {
            if (MigrationEntry.BASELINE.equals(row.type)) {
                return row.version;
            }
        }
        return null;
    }

    /// The newest version the history records as applied, baseline included.
    private static String current(List<HistoryTable.Row> rows) {
        String max = null;
        for (HistoryTable.Row row : rows) {
            if (row.version != null && row.success && MigrationVersion.isValid(row.version)
                    && (max == null || MigrationVersion.compare(row.version, max) > 0)) {
                max = row.version;
            }
        }
        return max;
    }

    private static boolean applied(List<HistoryTable.Row> rows, String version) {
        for (HistoryTable.Row row : rows) {
            if (row.version != null && row.success && !MigrationEntry.BASELINE.equals(row.type)
                    && MigrationVersion.isValid(row.version)
                    && MigrationVersion.compare(row.version, version) == 0) {
                return true;
            }
        }
        return false;
    }

    private static HistoryTable.Row latestRepeatable(List<HistoryTable.Row> rows, String description) {
        HistoryTable.Row latest = null;
        for (HistoryTable.Row row : rows) {
            if (row.version == null && row.success && description.equals(row.description)) {
                latest = row;
            }
        }
        return latest;
    }

    /// Whether the history's newest successful run of a repeatable migration is the script
    /// this build carries: the one test of "has nothing to do" that `migrate`, the check
    /// repeated inside the migration's transaction and `validate` all share.
    private boolean upToDate(List<HistoryTable.Row> rows, MigrationEntry entry) throws MigrationException {
        HistoryTable.Row latest = latestRepeatable(rows, entry.description());
        if (latest == null) {
            return false;
        }
        Integer checksum = checksumOf(entry);
        return checksum == null ? latest.checksum == null
                : latest.checksum != null && latest.checksum.intValue() == checksum.intValue();
    }

    private void refuseFailed(List<HistoryTable.Row> rows) throws MigrationException {
        for (HistoryTable.Row row : rows) {
            if (!row.success) {
                throw new MigrationException(MigrationException.FAILED_MIGRATION_PRESENT,
                        "Migration " + row.script + " failed on an earlier run and may be half applied. "
                                + "Remove what it left behind, then call repair() before migrating again.");
            }
        }
    }

    /// Checks the history against the resolved scripts. A history newer than this build is
    /// reported under its own code, because an application handles it differently from drift.
    ///
    /// `repeatable` is this build's repeatable migrations when the caller is `validate`,
    /// and null when it is `migrate`, which is about to run whichever of them is due.
    /// `validate` answers whether the database is at this build's migrations, and a view
    /// or a procedure whose script changed, or never ran, is a database that is not: it
    /// used to pass, and a deploy check built on it accepted stale ones.
    ///
    /// A repeatable row whose script is gone is deliberately not a problem here. Retiring
    /// such a script is ordinary, `migrate` does not refuse it, and nothing removes the
    /// row -- so reporting it would fail every later check with no command that could
    /// clear it. `info` shows the row as missing.
    private void check(List<HistoryTable.Row> rows, List<MigrationEntry> resolved,
            List<MigrationEntry> repeatable, boolean pendingAllowed, boolean drift, List<String> warnings)
            throws MigrationException {
        String baseline = baselineOf(rows);
        String newest = highest(resolved);
        String current = current(rows);
        StringBuilder problems = new StringBuilder();
        for (HistoryTable.Row row : rows) {
            if (!row.success || row.version == null || MigrationEntry.BASELINE.equals(row.type)
                    || !MigrationVersion.isValid(row.version)) {
                continue;
            }
            MigrationEntry entry = find(resolved, row.version);
            if (entry == null) {
                if (newest == null || MigrationVersion.compare(row.version, newest) > 0) {
                    if (!options.ignoreFutureMigrations) {
                        throw new MigrationException(MigrationException.FUTURE_SCHEMA, "The database is at version "
                                + row.version + ", newer than the newest migration this build carries ("
                                + (newest == null ? "none" : newest) + ")");
                    }
                    warnings.add("Applied version " + row.version + " is newer than this build");
                } else if (drift && (baseline == null || MigrationVersion.compare(row.version, baseline) > 0)) {
                    problem(problems, "applied version " + row.version + " (" + row.script
                            + ") is not among this build's migrations");
                }
                continue;
            }
            if (!drift) {
                continue;
            }
            Integer checksum = checksumOf(entry);
            if (checksum != null && row.checksum != null && checksum.intValue() != row.checksum.intValue()) {
                problem(problems, "checksum of version " + row.version + " (" + entry.scriptName()
                        + ") is " + checksum + " and the database recorded " + row.checksum
                        + "; an applied migration was edited");
            }
            if (!entry.type().equals(row.type)
                    && !(entry.java() != null && "JAVA".equals(row.type))) {
                problem(problems, "version " + row.version + " was applied as " + row.type + " and is now "
                        + entry.type());
            }
            if (!entry.description().equals(row.description)) {
                problem(problems, "description of version " + row.version + " was " + row.description
                        + " and is now " + entry.description() + "; repair the history after confirming the rename");
            }
        }
        if (drift) {
            for (MigrationEntry entry : resolved) {
                if (applied(rows, entry.version())
                        || baseline != null && MigrationVersion.compare(entry.version(), baseline) <= 0) {
                    continue;
                }
                if (current != null && MigrationVersion.compare(entry.version(), current) < 0) {
                    if (!options.outOfOrder) {
                        problem(problems, "version " + entry.version() + " (" + entry.scriptName()
                                + ") was never applied and is older than the applied version " + current
                                + "; renumber it or allow out-of-order migrations");
                    }
                } else if (!pendingAllowed && !aboveTarget(entry)) {
                    problem(problems, "version " + entry.version() + " (" + entry.scriptName()
                            + ") has not been applied");
                }
            }
        }
        if (drift && !pendingAllowed && repeatable != null) {
            for (MigrationEntry entry : repeatable) {
                if (latestRepeatable(rows, entry.description()) == null) {
                    problem(problems, label(entry) + " (" + entry.scriptName() + ") has not been applied");
                } else if (!upToDate(rows, entry)) {
                    problem(problems, label(entry) + " (" + entry.scriptName()
                            + ") changed since it was applied and has not been applied again");
                }
            }
        }
        if (problems.length() > 0) {
            throw new MigrationException(MigrationException.VALIDATE_FAILED, "Schema history "
                    + history.name() + " does not match the migrations of set " + set.getName() + ": " + problems);
        }
    }

    private static void problem(StringBuilder problems, String text) {
        if (problems.length() > 0) {
            problems.append("; ");
        }
        problems.append(text);
    }

    private boolean aboveTarget(MigrationEntry entry) {
        return options.target != null && MigrationVersion.compare(entry.version(), options.target) > 0;
    }

    // ------------------------------------------------------------------ locking

    private void lock() throws IOException {
        if (!target.lock(lockName(), options.lockRetryCount)) {
            throw new MigrationException(MigrationException.LOCK_TIMEOUT, "Another process has been migrating "
                    + history.name() + " for more than " + options.lockRetryCount + " seconds");
        }
    }

    private void unlock() {
        try {
            target.unlock(lockName());
        } catch (IOException ignored) {
            // The lock belongs to the connection; closing it releases what this could not.
        }
    }

    private String lockName() {
        return "cn1_flyway_" + history.name();
    }

    // ------------------------------------------------------------------ commands

    /// Checks and initializes this set's history without applying migrations.
    /// Used before library sets create objects in the application's database.
    public void prepareHistory() throws IOException {
        resolve(false);
        resolve(true);
        try {
            lock();
            try {
                ensureHistory();
            } finally {
                unlock();
            }
        } finally {
            target.done();
        }
    }

    /// Applies every pending migration.
    public MigrateResult migrate() throws IOException {
        List<MigrationEntry> versioned = resolve(false);
        List<MigrationEntry> repeatable = resolve(true);
        if (options.target != null && !MigrationVersion.isValid(options.target)) {
            throw new MigrationException(MigrationException.INVALID_SET, "Not a version: " + options.target);
        }
        try {
            lock();
            try {
                // The history table, and the check for an unadopted schema, come before
                // beforeMigrate, as in Flyway: a callback that creates a table must not
                // make a fresh database look like one that needs a baseline.
                ensureHistory();
                callback(MigrationCallback.BEFORE_MIGRATE);
                MigrateResult result;
                try {
                    result = migrateLocked(versioned, repeatable);
                } catch (IOException failure) {
                    quietCallback(MigrationCallback.AFTER_MIGRATE_ERROR);
                    throw failure;
                } catch (RuntimeException failure) {
                    quietCallback(MigrationCallback.AFTER_MIGRATE_ERROR);
                    throw failure;
                }
                callback(MigrationCallback.AFTER_MIGRATE);
                return result;
            } finally {
                unlock();
            }
        } finally {
            target.done();
        }
    }

    /// Undoes the newest applied versioned migration, or, with a target, every
    /// applied version from the newest down to the target, the target included
    /// -- as Flyway Teams' `undo` does. Each runs its `U<version>__` script and
    /// writes an `UNDO_SQL` row, after which the version is pending again.
    public MigrateResult undo() throws IOException {
        List<MigrationEntry> versioned = resolve(false);
        if (options.target != null && !MigrationVersion.isValid(options.target)) {
            throw new MigrationException(MigrationException.INVALID_SET, "Not a version: " + options.target);
        }
        try {
            lock();
            try {
                callback(MigrationCallback.BEFORE_UNDO);
                MigrateResult result;
                try {
                    result = undoLocked(versioned);
                } catch (IOException failure) {
                    quietCallback(MigrationCallback.AFTER_UNDO_ERROR);
                    throw failure;
                } catch (RuntimeException failure) {
                    quietCallback(MigrationCallback.AFTER_UNDO_ERROR);
                    throw failure;
                }
                callback(MigrationCallback.AFTER_UNDO);
                return result;
            } finally {
                unlock();
            }
        } finally {
            target.done();
        }
    }

    private MigrateResult undoLocked(List<MigrationEntry> versioned) throws IOException {
        List<String> ran = new ArrayList<String>();
        List<String> warnings = new ArrayList<String>();
        if (!history.exists()) {
            return new MigrateResult(null, null, ran, warnings);
        }
        List<HistoryTable.Row> rows = effective(history.read());
        refuseFailed(rows);
        String baseline = baselineOf(rows);
        String initial = current(rows);
        List<HistoryTable.Row> applied = new ArrayList<HistoryTable.Row>();
        for (HistoryTable.Row row : rows) {
            if (row.success && row.version != null && MigrationVersion.isValid(row.version)
                    && !MigrationEntry.BASELINE.equals(row.type) && !MigrationEntry.UNDO_SQL.equals(row.type)) {
                int at = applied.size();
                while (at > 0 && MigrationVersion.compare(applied.get(at - 1).version, row.version) < 0) {
                    at--;
                }
                applied.add(at, row);
            }
        }
        String user = options.installedBy != null ? options.installedBy : target.currentUser();
        for (HistoryTable.Row row : applied) {
            if (options.target != null && MigrationVersion.compare(row.version, options.target) < 0) {
                break;
            }
            if (baseline != null && MigrationVersion.compare(row.version, baseline) <= 0) {
                throw new MigrationException(MigrationException.INVALID_SET, "Version " + row.version
                        + " is at or below the baseline " + baseline + " and cannot be undone");
            }
            MigrationEntry undo = undoFor(row.version);
            if (undo == null) {
                throw new MigrationException(MigrationException.INVALID_SET, "Version " + row.version + " ("
                        + row.script + ") has no undo script; add U" + row.version + "__<description>.sql");
            }
            if (applyUndo(undo, user)) {
                ran.add(undo.scriptName());
            }
            if (options.target == null) {
                break;
            }
        }
        return new MigrateResult(initial, ran.isEmpty() ? initial : current(effective(history.read())), ran,
                warnings);
    }

    /// The undo script of a version: the engine's own, else the common one.
    private MigrationEntry undoFor(String version) {
        MigrationEntry common = null;
        String dialect = target.dialect();
        MigrationEntry[] all = set.entries();
        for (int i = 0; i < all.length; i++) {
            MigrationEntry entry = all[i];
            if (!entry.isUndo() || MigrationVersion.compare(entry.version(), version) != 0) {
                continue;
            }
            if (entry.dialect() == null) {
                common = entry;
            } else if (entry.dialect().equals(dialect)) {
                return entry;
            }
        }
        return common;
    }

    /// Runs one undo script and records it. Answers false when another process
    /// undid the version first.
    private boolean applyUndo(MigrationEntry entry, String user) throws IOException {
        boolean transaction = entry.transactional();
        String script = entry.script();
        if (script == null) {
            throw new MigrationException(MigrationException.INVALID_SET, entry.scriptName() + " has no text");
        }
        String[] statements = target.split(replace(script, entry.scriptName()));
        if (transaction) {
            for (String statement : statements) {
                if (controlsTransaction(statement)) {
                    throw new MigrationException(MigrationException.SCRIPT_FAILED, entry.scriptName()
                            + " opens or ends a transaction itself. The engine already runs it in one; "
                            + "remove the statement, or mark the script as running outside a transaction.");
                }
            }
        }
        long start = System.currentTimeMillis();
        try {
            if (transaction) {
                target.begin();
            }
            if (!appliedNow(entry.version())) {
                rollbackQuietly();
                return false;
            }
            callback(MigrationCallback.BEFORE_EACH_UNDO);
            for (String statement : statements) {
                target.execute(statement, null);
            }
            callback(MigrationCallback.AFTER_EACH_UNDO);
            if (!transaction && target.isTransactionActive()) {
                throw new IOException("the script left a transaction open");
            }
            history.insert(entry.version(), entry.description(), MigrationEntry.UNDO_SQL, entry.scriptName(),
                    checksumOf(entry), user, (int) (System.currentTimeMillis() - start), true);
            if (transaction) {
                target.commit();
            }
            return true;
        } catch (IOException failure) {
            throw failed(entry, user, start, failure);
        } catch (RuntimeException failure) {
            throw failed(entry, user, start, failure);
        }
    }

    /// Whether the history, read now under the run's transaction, has the version
    /// applied and not undone.
    private boolean appliedNow(String version) throws IOException {
        return applied(effective(history.read()), version);
    }

    // ------------------------------------------------------------------ placeholders

    /// The checksum recorded for an entry. A repeatable script is checksummed
    /// after its placeholders are replaced, as Flyway does, so changing a value
    /// runs it again; a versioned one keeps the checksum of its text. That
    /// includes the built-ins: a repeatable naming `${flyway:timestamp}` runs on
    /// every migrate, which Flyway documents as the way to make one always run,
    /// so it is not filtered out of the checksum here.
    private Integer checksumOf(MigrationEntry entry) throws MigrationException {
        if (entry.version() == null && entry.java() == null && entry.isMigration()
                && options.placeholderReplacement) {
            String script = entry.script();
            if (script != null && options.placeholderPrefix != null
                    && script.indexOf(options.placeholderPrefix) >= 0) {
                return Integer.valueOf(MigrationChecksum.of(replace(script, entry.scriptName())));
            }
        }
        return entry.checksum();
    }

    /// The script with its placeholders replaced. A placeholder with no value is
    /// an error, as in Flyway, rather than text left in the SQL.
    String replace(String text, String scriptName) throws MigrationException {
        String prefix = options.placeholderPrefix;
        String suffix = options.placeholderSuffix;
        if (!options.placeholderReplacement || text == null || prefix == null || prefix.length() == 0
                || suffix == null || suffix.length() == 0) {
            return text;
        }
        int at = text.indexOf(prefix);
        if (at < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length() + 32);
        int from = 0;
        while (at >= 0) {
            int end = text.indexOf(suffix, at + prefix.length());
            if (end < 0) {
                break;
            }
            String name = text.substring(at + prefix.length(), end);
            String value = placeholder(name, scriptName);
            if (value == null) {
                throw new MigrationException(MigrationException.INVALID_SET, "No value provided for placeholder "
                        + prefix + name + suffix + " in " + scriptName
                        + ". Set cn1.flyway.placeholders." + name + ", or turn placeholder replacement off.");
            }
            out.append(text.substring(from, at)).append(value);
            from = end + suffix.length();
            at = text.indexOf(prefix, from);
        }
        out.append(text.substring(from));
        return out.toString();
    }

    private String placeholder(String name, String scriptName) throws MigrationException {
        String value = options.placeholders == null ? null : options.placeholders.get(name);
        if (value != null) {
            return value;
        }
        if ("flyway:user".equals(name)) {
            if (options.installedBy != null) {
                return options.installedBy;
            }
            try {
                return target.currentUser();
            } catch (IOException failure) {
                throw new MigrationException(MigrationException.SCRIPT_FAILED, "Could not read the database "
                        + "user for ${flyway:user}: " + failure.getMessage(), failure);
            }
        }
        if ("flyway:table".equals(name)) {
            return history.name();
        }
        if ("flyway:filename".equals(name)) {
            return scriptName;
        }
        if ("flyway:timestamp".equals(name)) {
            return timestamp();
        }
        return null;
    }

    /// Now, in UTC, as `yyyy-MM-dd HH:mm:ss`.
    private static String timestamp() {
        java.util.Calendar now = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        now.setTime(new java.util.Date());
        StringBuilder out = new StringBuilder(19);
        out.append(now.get(java.util.Calendar.YEAR)).append('-');
        two(out, now.get(java.util.Calendar.MONTH) + 1);
        out.append('-');
        two(out, now.get(java.util.Calendar.DAY_OF_MONTH));
        out.append(' ');
        two(out, now.get(java.util.Calendar.HOUR_OF_DAY));
        out.append(':');
        two(out, now.get(java.util.Calendar.MINUTE));
        out.append(':');
        two(out, now.get(java.util.Calendar.SECOND));
        return out.toString();
    }

    private static void two(StringBuilder out, int value) {
        if (value < 10) {
            out.append('0');
        }
        out.append(value);
    }

    // ------------------------------------------------------------------ callbacks

    /// Runs the callbacks of `event`: its SQL scripts in the order of their names
    /// (an engine's own script in place of a common one of the same name), then
    /// the Java callbacks that support it.
    private void callback(String event) throws IOException {
        MigrationEntry[] all = set.entries();
        String dialect = target.dialect();
        List<MigrationEntry> chosen = new ArrayList<MigrationEntry>();
        for (int i = 0; i < all.length; i++) {
            MigrationEntry entry = all[i];
            if (!entry.isCallback() || !event.equals(entry.event())) {
                continue;
            }
            if (entry.dialect() != null && !entry.dialect().equals(dialect)) {
                continue;
            }
            int same = -1;
            for (int j = 0; j < chosen.size(); j++) {
                if (chosen.get(j).scriptName().equals(entry.scriptName())) {
                    same = j;
                }
            }
            if (same < 0) {
                int at = chosen.size();
                while (at > 0 && chosen.get(at - 1).scriptName().compareTo(entry.scriptName()) > 0) {
                    at--;
                }
                chosen.add(at, entry);
            } else if (entry.dialect() != null) {
                chosen.set(same, entry);
            }
        }
        for (MigrationEntry entry : chosen) {
            String script = entry.script();
            if (script == null) {
                continue;
            }
            try {
                for (String statement : target.split(replace(script, entry.scriptName()))) {
                    target.execute(statement, null);
                }
            } catch (MigrationException failure) {
                throw failure;
            } catch (IOException failure) {
                throw new MigrationException(MigrationException.SCRIPT_FAILED, "Callback " + entry.scriptName()
                        + " failed: " + failure.getMessage(), failure);
            }
        }
        MigrationCallback[] java = set.callbacks();
        for (int i = 0; i < java.length; i++) {
            if (!java[i].supports(event)) {
                continue;
            }
            try {
                java[i].handle(event, new Context(target));
            } catch (MigrationException failure) {
                throw failure;
            } catch (RuntimeException failure) {
                throw failure;
            } catch (Exception failure) {
                throw new MigrationException(MigrationException.SCRIPT_FAILED, "Callback "
                        + java[i].getClass().getName() + " failed on " + event + ": " + failure.getMessage(),
                        failure);
            }
        }
    }

    /// [#callback] for an error event: its own failure must not hide the one
    /// being reported, so it is printed and dropped.
    private void quietCallback(String event) {
        try {
            callback(event);
        } catch (IOException failure) {
            System.out.println("cn1: migrations: the " + event + " callback failed: " + failure.getMessage());
        } catch (RuntimeException failure) {
            System.out.println("cn1: migrations: the " + event + " callback failed: " + failure);
        }
    }

    private MigrateResult migrateLocked(List<MigrationEntry> versioned, List<MigrationEntry> repeatable)
            throws IOException {
        List<String> warnings = new ArrayList<String>();
        List<String> ran = new ArrayList<String>();
        ensureHistory();
        List<HistoryTable.Row> rows = effective(history.read());
        refuseFailed(rows);
        check(rows, versioned, null, true, options.validateOnMigrate, warnings);
        String baseline = baselineOf(rows);
        String initial = current(rows);
        String user = options.installedBy != null ? options.installedBy : target.currentUser();
        for (MigrationEntry entry : versioned) {
            if (applied(rows, entry.version())
                    || baseline != null && MigrationVersion.compare(entry.version(), baseline) <= 0
                    || aboveTarget(entry)) {
                continue;
            }
            if (initial != null && MigrationVersion.compare(entry.version(), initial) < 0 && !options.outOfOrder) {
                warnings.add("Skipped " + entry.scriptName() + ": older than the applied version " + initial);
                continue;
            }
            if (apply(entry, user)) {
                ran.add(entry.scriptName());
            }
        }
        for (MigrationEntry entry : repeatable) {
            if (upToDate(rows, entry)) {
                continue;
            }
            if (apply(entry, user)) {
                ran.add(entry.scriptName());
            }
        }
        return new MigrateResult(initial, ran.isEmpty() ? initial : current(effective(history.read())), ran,
                warnings);
    }

    /// Creates the history table when it is missing, adopting an existing schema if asked to.
    private void ensureHistory() throws IOException {
        if (history.exists()) {
            return;
        }
        boolean baseline = false;
        if (set.isDefault() && target.hasUserObjects()) {
            // Looked for again before the tables are called somebody else's schema. Two
            // processes starting together both find no history; one creates it and
            // applies its first script, and the other, arriving here a moment later,
            // finds that script's table and no memory of the history it did not see.
            // It refused to start over tables its own twin had just made.
            if (history.exists()) {
                return;
            }
            if (!options.baselineOnMigrate) {
                throw new MigrationException(MigrationException.NON_EMPTY_SCHEMA, "The database already has "
                        + "tables and no " + history.name() + " table. Call baseline() or enable "
                        + "baselineOnMigrate to adopt it at version " + options.baselineVersion + ".");
            }
            baseline = true;
        }
        createHistory(baseline);
    }

    private void createHistory(boolean baseline) throws IOException {
        boolean transaction = target.supportsDdlTransactions();
        try {
            if (transaction) {
                target.begin();
            }
            // Asked again under the transaction: on an engine whose write transaction is the
            // only lock, another process may have created the table while this one waited.
            if (!history.exists()) {
                history.create();
                if (baseline) {
                    insertBaseline();
                }
            }
            if (transaction) {
                target.commit();
            }
        } catch (IOException failure) {
            rollbackQuietly();
            throw failure;
        } catch (RuntimeException failure) {
            rollbackQuietly();
            throw failure;
        }
    }

    private void insertBaseline() throws IOException {
        if (!MigrationVersion.isValid(options.baselineVersion)) {
            throw new MigrationException(MigrationException.INVALID_SET, "Not a version: "
                    + options.baselineVersion);
        }
        String user = options.installedBy != null ? options.installedBy : target.currentUser();
        history.insert(MigrationVersion.normalize(options.baselineVersion), options.baselineDescription,
                MigrationEntry.BASELINE, options.baselineDescription, null, user, 0, true);
    }

    private void rollbackQuietly() {
        if (target.isTransactionActive()) {
            try {
                target.rollback();
            } catch (IOException ignored) {
                // The failure being reported is the one that matters.
            }
        }
    }

    /// Runs one migration and records it. Answers false when another process recorded it first.
    private boolean apply(MigrationEntry entry, String user) throws IOException {
        boolean transaction = entry.transactional();
        String[] statements = null;
        if (entry.java() == null) {
            String script = entry.script();
            if (script == null) {
                throw new MigrationException(MigrationException.INVALID_SET, entry.scriptName() + " has no text");
            }
            statements = target.split(replace(script, entry.scriptName()));
            if (transaction) {
                for (String statement : statements) {
                    if (controlsTransaction(statement)) {
                        throw new MigrationException(MigrationException.SCRIPT_FAILED, entry.scriptName()
                                + " opens or ends a transaction itself. The engine already runs it in one; "
                                + "remove the statement, or mark the migration as running outside a transaction.");
                    }
                }
            }
        }
        long start = System.currentTimeMillis();
        try {
            if (transaction) {
                target.begin();
            }
            // Asked again under the transaction, for both kinds. The history this run
            // decided from was read before any lock an engine such as SQLite has -- its
            // write transaction -- so a second process starting beside this one read the
            // same history and decided the same. A version is found by its number; a
            // repeatable migration has none, and is found by the checksum of its newest
            // run. Without that half a repeatable ran once per process: a duplicate row,
            // and its inserts twice.
            //
            // A migration marked as running outside a transaction gets this look and no
            // more, and on SQLite that is not serialization: the script opens its own
            // transactions, so the engine holds no write lock across it, and SQLite has
            // no lock that outlasts a transaction to take in its place. Two processes
            // starting together on one SQLite file can both run such a script. That is
            // left as it is, deliberately: holding other processes off would take a lock
            // file beside the database or a lock row that a crashed process leaves
            // behind, for a combination -- several processes, one SQLite file, a script
            // that manages its own transaction -- that Flyway, whose behaviour this
            // follows, does not serialize for any SQLite migration at all. PostgreSQL
            // and MySQL hold the engine's session lock around the whole run, so there
            // the mark changes nothing. The guide says to apply such a script from one
            // process.
            if (entry.version() != null ? appliedNow(entry.version())
                    : upToDate(history.read(), entry)) {
                rollbackQuietly();
                return false;
            }
            callback(MigrationCallback.BEFORE_EACH_MIGRATE);
            if (statements == null) {
                entry.java().migrate(new Context(target));
            } else {
                for (String statement : statements) {
                    target.execute(statement, null);
                }
            }
            callback(MigrationCallback.AFTER_EACH_MIGRATE);
            if (!transaction && target.isTransactionActive()) {
                throw new IOException("the script left a transaction open");
            }
            history.insert(entry.version(), entry.description(), entry.type(), entry.scriptName(), checksumOf(entry),
                    user, (int) (System.currentTimeMillis() - start), true);
            if (transaction) {
                target.commit();
            }
            return true;
        } catch (IOException failure) {
            MigrationException reported = failed(entry, user, start, failure);
            quietCallback(MigrationCallback.AFTER_EACH_MIGRATE_ERROR);
            throw reported;
        } catch (RuntimeException failure) {
            MigrationException reported = failed(entry, user, start, failure);
            quietCallback(MigrationCallback.AFTER_EACH_MIGRATE_ERROR);
            throw reported;
        }
    }

    private MigrationException failed(MigrationEntry entry, String user, long start, Exception failure) {
        rollbackQuietly();
        boolean recorded = false;
        if (!entry.transactional() || !target.supportsDdlTransactions()) {
            // Nothing guarantees the statements that did run were undone, so the history has to
            // say so: every later run refuses to continue until someone has looked.
            try {
                history.insert(entry.version(), entry.description(), entry.type(), entry.scriptName(),
                        checksumOf(entry), user, (int) (System.currentTimeMillis() - start), false);
                recorded = true;
            } catch (IOException ignored) {
                // Reported below as not recorded.
            } catch (RuntimeException ignored) {
                // Reported below as not recorded.
            }
        }
        return new MigrationException(MigrationException.SCRIPT_FAILED, "Migration " + entry.scriptName()
                + " failed: " + failure.getMessage() + (recorded ? " (recorded as failed; the database may hold "
                + "part of it)" : " (rolled back)"), failure);
    }

    /// Whether a statement begins with a word that opens or ends a transaction.
    static boolean controlsTransaction(String statement) {
        return transactionControl(statement) != 0;
    }

    /// What a statement does to the transaction state, judged by its first word: 1 when it
    /// opens one, -1 when it ends one, 0 otherwise. A target whose connection does not track
    /// transactions a script opens for itself uses this to track them.
    public static int transactionControl(String statement) {
        int i = 0;
        int length = statement.length();
        while (i < length) {
            char c = statement.charAt(i);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                i++;
            } else if (c == '-' && i + 1 < length && statement.charAt(i + 1) == '-') {
                while (i < length && statement.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < length && statement.charAt(i + 1) == '*') {
                int end = statement.indexOf("*/", i + 2);
                if (end < 0) {
                    return 0;
                }
                i = end + 2;
            } else {
                break;
            }
        }
        if (word(statement, i, "BEGIN") || word(statement, i, "START")) {
            return 1;
        }
        if (word(statement, i, "COMMIT") || word(statement, i, "ROLLBACK") || word(statement, i, "END")) {
            return -1;
        }
        return 0;
    }

    private static boolean word(String statement, int at, String word) {
        int end = at + word.length();
        if (end > statement.length() || !statement.regionMatches(true, at, word, 0, word.length())) {
            return false;
        }
        if (end == statement.length()) {
            return true;
        }
        char next = statement.charAt(end);
        return !(next == '_' || next >= '0' && next <= '9' || next >= 'a' && next <= 'z'
                || next >= 'A' && next <= 'Z');
    }

    /// Checks the history against this build's migrations and throws on any difference,
    /// pending migrations included.
    public void validate() throws IOException {
        List<MigrationEntry> versioned = resolve(false);
        List<MigrationEntry> repeatable = resolve(true);
        try {
            callback(MigrationCallback.BEFORE_VALIDATE);
            try {
                List<HistoryTable.Row> rows = history.exists() ? effective(history.read())
                        : new ArrayList<HistoryTable.Row>();
                refuseFailed(rows);
                check(rows, versioned, repeatable, false, true, new ArrayList<String>());
            } catch (MigrationException failure) {
                quietCallback(MigrationCallback.AFTER_VALIDATE_ERROR);
                throw failure;
            }
            callback(MigrationCallback.AFTER_VALIDATE);
        } finally {
            target.done();
        }
    }

    /// Reports every migration, applied or not, without changing anything.
    public MigrationInfo[] info() throws IOException {
        List<MigrationEntry> versioned = resolve(false);
        List<MigrationEntry> repeatable = resolve(true);
        List<HistoryTable.Row> rows;
        try {
            callback(MigrationCallback.BEFORE_INFO);
            rows = history.exists() ? history.read() : new ArrayList<HistoryTable.Row>();
            callback(MigrationCallback.AFTER_INFO);
        } finally {
            target.done();
        }
        List<HistoryTable.Row> all = rows;
        rows = effective(all);
        String baseline = baselineOf(rows);
        String newest = highest(versioned);
        String current = current(rows);
        List<MigrationInfo> out = new ArrayList<MigrationInfo>();
        for (int i = 0; i < all.size(); i++) {
            HistoryTable.Row row = all.get(i);
            MigrationState state;
            if (!row.success) {
                state = MigrationState.FAILED;
            } else if (MigrationEntry.UNDO_SQL.equals(row.type)) {
                state = MigrationState.SUCCESS;
            } else if (row.version != null && !rows.contains(row)) {
                state = MigrationState.UNDONE;
            } else if (MigrationEntry.BASELINE.equals(row.type)) {
                state = MigrationState.BASELINE;
            } else if (row.version == null) {
                state = repeatableState(all, i, repeatable);
            } else if (!MigrationVersion.isValid(row.version)) {
                state = MigrationState.MISSING;
            } else if (find(versioned, row.version) != null) {
                state = MigrationState.SUCCESS;
            } else if (newest == null || MigrationVersion.compare(row.version, newest) > 0) {
                state = MigrationState.FUTURE;
            } else {
                state = MigrationState.MISSING;
            }
            out.add(new MigrationInfo(row.version, row.description, row.type, row.script, row.checksum, state,
                    row.rank, row.installedOn, row.executionTime));
        }
        for (MigrationEntry entry : versioned) {
            if (applied(rows, entry.version())) {
                continue;
            }
            MigrationState state;
            if (baseline != null && MigrationVersion.compare(entry.version(), baseline) <= 0) {
                state = MigrationState.BELOW_BASELINE;
            } else if (aboveTarget(entry)) {
                state = MigrationState.ABOVE_TARGET;
            } else if (current != null && MigrationVersion.compare(entry.version(), current) < 0
                    && !options.outOfOrder) {
                state = MigrationState.IGNORED;
            } else {
                state = MigrationState.PENDING;
            }
            out.add(pending(entry, state));
        }
        for (MigrationEntry entry : repeatable) {
            if (latestRepeatable(rows, entry.description()) == null) {
                out.add(pending(entry, MigrationState.PENDING));
            }
        }
        return out.toArray(new MigrationInfo[out.size()]);
    }

    private MigrationState repeatableState(List<HistoryTable.Row> rows, int index,
            List<MigrationEntry> repeatable) throws MigrationException {
        HistoryTable.Row row = rows.get(index);
        for (int later = index + 1; later < rows.size(); later++) {
            HistoryTable.Row other = rows.get(later);
            if (other.version == null && other.success && row.description.equals(other.description)) {
                return MigrationState.SUPERSEDED;
            }
        }
        for (MigrationEntry entry : repeatable) {
            if (entry.description().equals(row.description)) {
                Integer checksum = checksumOf(entry);
                boolean same = checksum == null ? row.checksum == null
                        : row.checksum != null && row.checksum.intValue() == checksum.intValue();
                return same ? MigrationState.SUCCESS : MigrationState.OUTDATED;
            }
        }
        return MigrationState.MISSING;
    }

    private MigrationInfo pending(MigrationEntry entry, MigrationState state) throws MigrationException {
        return new MigrationInfo(entry.version(), entry.description(), entry.type(), entry.scriptName(),
                checksumOf(entry), state, -1, null, -1);
    }

    /// Marks an existing database as being at the baseline version.
    public void baseline() throws IOException {
        try {
            lock();
        } catch (IOException failure) {
            target.done();
            throw failure;
        }
        try {
            callback(MigrationCallback.BEFORE_BASELINE);
            baselineLocked();
            callback(MigrationCallback.AFTER_BASELINE);
        } finally {
            unlock();
            target.done();
        }
    }

    private void baselineLocked() throws IOException {
        if (history.exists()) {
            List<HistoryTable.Row> rows = history.read();
            if (rows.isEmpty()) {
                insertBaseline();
                return;
            }
            String existing = baselineOf(rows);
            if (existing != null && MigrationVersion.isValid(options.baselineVersion)
                    && MigrationVersion.compare(existing, options.baselineVersion) == 0) {
                return;
            }
            throw new MigrationException(MigrationException.VALIDATE_FAILED, history.name()
                    + " already records migrations; a baseline can only be set on an empty history");
        }
        createHistory(true);
    }

    /// Removes failed rows and brings recorded checksums and descriptions in line with the
    /// scripts this build carries.
    public void repair() throws IOException {
        List<MigrationEntry> versioned = resolve(false);
        try {
            lock();
        } catch (IOException failure) {
            target.done();
            throw failure;
        }
        try {
            callback(MigrationCallback.BEFORE_REPAIR);
            repairLocked(versioned);
            callback(MigrationCallback.AFTER_REPAIR);
        } finally {
            unlock();
            target.done();
        }
    }

    private void repairLocked(List<MigrationEntry> versioned) throws IOException {
        if (!history.exists()) {
            return;
        }
        history.deleteFailed();
        for (HistoryTable.Row row : effective(history.read())) {
            if (row.version == null || MigrationEntry.BASELINE.equals(row.type)
                    || !MigrationVersion.isValid(row.version)) {
                continue;
            }
            MigrationEntry entry = find(versioned, row.version);
            if (entry == null) {
                continue;
            }
            Integer checksum = checksumOf(entry);
            boolean sameChecksum = checksum == null ? row.checksum == null
                    : row.checksum != null && row.checksum.intValue() == checksum.intValue();
            if (!sameChecksum || !entry.description().equals(row.description)) {
                history.realign(row.rank, checksum, entry.description());
            }
        }
    }

    /// Drops everything in the database, the history included.
    public void clean() throws IOException {
        if (options.cleanDisabled) {
            throw new MigrationException(MigrationException.CLEAN_DISABLED, "clean() drops every table in the "
                    + "database and is disabled; enable it explicitly to use it");
        }
        try {
            lock();
        } catch (IOException failure) {
            target.done();
            throw failure;
        }
        try {
            callback(MigrationCallback.BEFORE_CLEAN);
            target.dropAllObjects();
            callback(MigrationCallback.AFTER_CLEAN);
        } finally {
            unlock();
            target.done();
        }
    }

    /// The view of the target a Java migration gets.
    private static final class Context implements MigrationContext {
        private final MigrationTarget target;

        Context(MigrationTarget target) {
            this.target = target;
        }

        @Override
        public String dialect() {
            return target.dialect();
        }

        @Override
        public void execute(String sql, Object[] params) throws IOException {
            target.execute(sql, params);
        }

        @Override
        public List<String[]> query(String sql, Object[] params) throws IOException {
            return target.query(sql, params);
        }

        @Override
        public Object connection() {
            return target.connection();
        }
    }
}
