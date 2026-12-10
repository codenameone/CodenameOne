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
package com.codename1.migration;

/// Code run at a point of a migration run, as Flyway's `Callback` is: before
/// and after `migrate`, each migration, `validate`, `undo` and the other
/// commands. A SQL script named after the event (`beforeMigrate.sql`,
/// `afterEachMigrate__grants.sql`) is the other kind; both run, scripts first.
///
/// The events are the constants of this interface, spelled as Flyway spells
/// them.
@com.codename1.impl.SharedWithBackend
public interface MigrationCallback {
    String BEFORE_MIGRATE = "beforeMigrate";
    String BEFORE_EACH_MIGRATE = "beforeEachMigrate";
    String AFTER_EACH_MIGRATE = "afterEachMigrate";
    String AFTER_EACH_MIGRATE_ERROR = "afterEachMigrateError";
    String AFTER_MIGRATE = "afterMigrate";
    String AFTER_MIGRATE_ERROR = "afterMigrateError";
    String BEFORE_UNDO = "beforeUndo";
    String BEFORE_EACH_UNDO = "beforeEachUndo";
    String AFTER_EACH_UNDO = "afterEachUndo";
    String AFTER_UNDO = "afterUndo";
    String AFTER_UNDO_ERROR = "afterUndoError";
    String BEFORE_VALIDATE = "beforeValidate";
    String AFTER_VALIDATE = "afterValidate";
    String AFTER_VALIDATE_ERROR = "afterValidateError";
    String BEFORE_CLEAN = "beforeClean";
    String AFTER_CLEAN = "afterClean";
    String BEFORE_INFO = "beforeInfo";
    String AFTER_INFO = "afterInfo";
    String BEFORE_REPAIR = "beforeRepair";
    String AFTER_REPAIR = "afterRepair";
    String BEFORE_BASELINE = "beforeBaseline";
    String AFTER_BASELINE = "afterBaseline";

    /// Whether to be called for `event`.
    boolean supports(String event);

    /// Runs for `event`. A failure of a `before` event stops the command; a
    /// failure of an `afterEach...Error` or `...Error` event is logged under
    /// the failure that caused it.
    void handle(String event, MigrationContext context) throws Exception;
}
