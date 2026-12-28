/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.fieldline.field;

import com.codename1.backend.ConcurrencyFailureException;
import com.codename1.backend.TransactionException;
import com.codename1.backend.annotations.ExceptionHandler;
import com.codename1.backend.annotations.ResponseStatus;
import com.codename1.backend.annotations.RestControllerAdvice;
import com.codename1.orm.session.OptimisticLockException;
import com.codename1.orm.session.PersistenceException;

/// Answers a call that lost to another change of the same rows.
@RestControllerAdvice
public class Conflicts {
    static final String CHANGED = "Somebody changed this at the same moment. Look again and repeat it.";

    /// Whether what was thrown says that another change came first: the row has
    /// a newer version, or the database ended one of two that waited for each
    /// other. A row is written as late as the commit, which then wraps what it
    /// failed with.
    public static boolean isOne(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof OptimisticLockException) {
                return true;
            }
        }
        return ConcurrencyFailureException.isCauseOf(error);
    }

    /// The text goes to the person as it is, like any refusal.
    @ExceptionHandler({PersistenceException.class, TransactionException.class})
    @ResponseStatus(409)
    public String changed(RuntimeException error) {
        if (!isOne(error)) {
            throw error;
        }
        return CHANGED;
    }

    @ExceptionHandler(ConcurrencyFailureException.class)
    @ResponseStatus(409)
    public String changed(ConcurrencyFailureException error) {
        return CHANGED;
    }
}
