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
package com.codename1.orm.session;

import java.util.List;

/// A mutable query obtained from {@link Session#createQuery(String, Class)} or
/// {@link Session#createNativeQuery(String, Class)}. Native queries use the same
/// binding, pagination and bulk-execution contract but accept native SQL instead
/// of the JPQL features below.
/// Supports entity and scalar selections, relationship joins, aggregates, grouping,
/// ordering, predicate subqueries, and transactional bulk update/delete statements.
/// This is a JPQL subset, not a complete JPA implementation; unsupported syntax is
/// rejected during query creation. Bind named parameters before execution.
///
/// Selects flush pending changes in an active transaction and return managed
/// entities or scalar values. Multiple selected values produce `Object[]` tuples.
/// Fetch joins initialize relationships separately. Keep the owning session open;
/// queries are not thread-safe. Applications should not implement this interface.
/// @param <T> result type
@com.codename1.impl.SharedWithBackend
public interface JpqlQuery<T> {
    /// Binds a named parameter used by this statement.
    /// @param name parameter name without the colon
    /// @param value bound value; null is allowed
    /// @return this query
    /// @throws IllegalArgumentException if the statement does not use this parameter
    JpqlQuery<T> setParameter(String name, Object value);

    /// Sets the maximum number of selected results.
    /// @param value nonnegative maximum; zero returns no rows
    /// @return this query
    /// @throws IllegalArgumentException if value is negative
    JpqlQuery<T> limit(int value);

    /// Sets the number of selected results to skip.
    /// @param value nonnegative offset
    /// @return this query
    /// @throws IllegalArgumentException if value is negative
    JpqlQuery<T> offset(int value);

    /// Locks the selected rows for the rest of the transaction, as
    /// [Session#find(Class, Object, LockMode)] locks one: the select ends
    /// with the dialect's `FOR UPDATE` (or `FOR SHARE`). It needs an active
    /// transaction, and SQLite, which has no row locks, refuses it. A row
    /// already in the session is returned as the managed instance, as any
    /// select returns it; the lock is held either way.
    /// @param mode the lock to take; `NONE` selects without one
    /// @return this query
    /// @throws IllegalArgumentException if mode is null
    JpqlQuery<T> lockMode(LockMode mode);

    /// Executes a select with the configured pagination.
    /// @return selected entities, scalars, or tuples
    /// @throws IllegalStateException if this is a bulk mutation
    /// @throws IllegalArgumentException if a named parameter is unbound
    /// @throws PersistenceException if a result does not match the requested type or SQL fails
    List<T> list();

    /// Executes a select for at most one result, respecting the offset.
    /// @return the first result, or null if none exists or the limit is zero
    /// @throws IllegalStateException if this is a bulk mutation
    /// @throws IllegalArgumentException if a named parameter is unbound
    T first();

    /// Executes a bulk update or delete in an active transaction.
    /// Flushes pending changes first, then runs the statement directly in the
    /// database, bypassing entity cascades and lifecycle callbacks.
    ///
    /// The session is not cleared, as in JPA. Entities it already manages stay
    /// managed and keep the values they had before the statement, so a change
    /// made to one afterwards is still written at flush. To see what the statement
    /// wrote, call `Session.refresh(entity)` or `Session.clear()` and read again. A
    /// managed entity whose row a bulk DELETE removed fails with an
    /// `OptimisticLockException` if it is changed or removed afterwards.
    ///
    /// For a `@Synced` entity, once sync is set up, the affected rows are read first, locked, and held
    /// in memory until the commit: change very many in several transactions. On a
    /// database server, a statement whose WHERE has a subquery changes the rows it
    /// found in groups of up to 500, and a constraint that the database checks after
    /// each statement can fail between two groups.
    /// @return number of affected rows
    /// @throws IllegalStateException if this is a select
    /// @throws IllegalArgumentException if pagination is set or a parameter is unbound
    /// @throws PersistenceException if no usable transaction is active or SQL fails,
    ///     and for such a statement in groups that has more than one and sets values
    ///     from a subquery on the table it changes
    /// @throws OptimisticLockException if another transaction added a row of a
    ///     `@Synced` entity that matches while the statement ran; this transaction
    ///     can only be rolled back, and run again
    int executeUpdate();

}
