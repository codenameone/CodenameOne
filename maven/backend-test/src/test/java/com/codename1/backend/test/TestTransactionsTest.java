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
