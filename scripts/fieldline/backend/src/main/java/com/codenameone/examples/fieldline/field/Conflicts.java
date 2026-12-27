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

import com.codename1.backend.annotations.ExceptionHandler;
import com.codename1.backend.annotations.ResponseStatus;
import com.codename1.backend.annotations.RestControllerAdvice;
import com.codename1.orm.session.OptimisticLockException;

import java.util.Collections;
import java.util.Map;

/// Answers a call that lost to another change of the same job.
@RestControllerAdvice
public class Conflicts {
    @ExceptionHandler(OptimisticLockException.class)
    @ResponseStatus(409)
    public Map<String, Object> changed(OptimisticLockException stale) {
        return Collections.<String, Object>singletonMap("error",
                "Somebody changed this at the same moment. Look again and repeat it.");
    }
}
