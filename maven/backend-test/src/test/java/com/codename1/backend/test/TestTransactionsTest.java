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
package com.codename1.backend.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.codename1.backend.Transactions;
import com.codename1.impl.backend.test.TestTransactions;
import org.junit.jupiter.api.Test;

/// A `@DataJpaTest` method's transaction always rolls back, so a call inside it
/// that marked it rollback-only -- a refused write the test expected and caught --
/// does not fail the test, as it does not under Spring's test transactions. What the
/// test itself threw is still what it reports.
class TestTransactionsTest {

    @Test
    void aJoinedCallThatMarkedRollbackOnlyDoesNotFailThePassingTest() throws Throwable {
        final int[] reached = {0};
        TestTransactions.rollingBack(() -> {
            assertThrows(IllegalStateException.class, () -> Transactions.execute(() -> {
                throw new IllegalStateException("refused, as the test expects");
            }));
            reached[0]++;
        });
        assertEquals(1, reached[0]);
    }

    @Test
    void theTestsOwnFailureIsStillReported() {
        final AssertionError failure = new AssertionError("the test's own");
        AssertionError reported = assertThrows(AssertionError.class, () -> TestTransactions.rollingBack(() -> {
            try {
                Transactions.execute(() -> {
                    throw new IllegalStateException("joined");
                });
            } catch (Exception expected) {
                // marked the transaction rollback-only
            }
            throw failure;
        }));
        assertSame(failure, reported);
    }
}
