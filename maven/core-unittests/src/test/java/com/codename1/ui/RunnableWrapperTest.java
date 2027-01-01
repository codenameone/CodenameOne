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
package com.codename1.ui;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/// What callSeriallyAndWait waits on: the wrapper's done flag.
class RunnableWrapperTest {

    // A runnable that threw never set the flag, so the thread that called
    // callSeriallyAndWait waited for it forever: a test whose assertion failed on the EDT
    // hung its run for hours instead of failing.
    @Test
    void aWaitedRunnableThatThrowsStillReleasesItsCaller() {
        final IllegalStateException thrown = new IllegalStateException("thrown on the EDT");
        RunnableWrapper wrapper = new RunnableWrapper(new Runnable() {
            public void run() {
                throw thrown;
            }
        }, 0);

        IllegalStateException escaped = assertThrows(IllegalStateException.class, wrapper::run,
                "the exception goes on to the dispatch loop, which reports it");
        assertSame(thrown, escaped);
        assertTrue(wrapper.isDone(), "the caller waiting for it is released");
    }

    @Test
    void aWaitedRunnableIsDoneOnceItRan() {
        final boolean[] ran = new boolean[1];
        RunnableWrapper wrapper = new RunnableWrapper(new Runnable() {
            public void run() {
                ran[0] = true;
            }
        }, 0);
        wrapper.run();
        assertTrue(ran[0]);
        assertTrue(wrapper.isDone());
    }
}
