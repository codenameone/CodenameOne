/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.impl;

import com.codename1.media.audio.AudioRenderCallback;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(30)
class PushAudioOutputTest {

    /// A device that has room when the test says so.
    private static class Device extends PushAudioOutput {
        final AtomicBoolean room = new AtomicBoolean();
        final AtomicInteger taken = new AtomicInteger();
        final CountDownLatch refused = new CountDownLatch(1);
        final CountDownLatch stopped = new CountDownLatch(1);
        final CountDownLatch closed = new CountDownLatch(1);

        Device(AudioRenderCallback callback) {
            super(44100, 1, callback);
        }

        void open() {
            startThread();
            start();
        }

        @Override
        protected int offer(float[] pcm, int offset, int frames) {
            if (!room.get()) {
                refused.countDown();
                return 0;
            }
            int n = Math.min(100, frames);
            taken.addAndGet(n);
            return n;
        }

        @Override
        public double getOutputLatency() {
            return 0;
        }

        @Override
        protected void nativeStart() {
        }

        @Override
        protected void nativeStop() {
            stopped.countDown();
        }

        @Override
        protected void nativeClose() {
            closed.countDown();
        }
    }

    private static void await(CountDownLatch latch) throws InterruptedException {
        assertTrue(latch.await(20, TimeUnit.SECONDS));
    }

    /// The end of a sound is told while its last block still waits for room, and an application closes then.
    @Test
    void theBlockThatWaitsIsHandedOverWhenTheOutputIsClosed() throws Exception {
        final AtomicInteger rendered = new AtomicInteger();
        final Device[] is = new Device[1];
        is[0] = new Device((pcm, frames, channels) -> {
            rendered.addAndGet(frames);
            // Closed from inside, so that this block is always the one that waits.
            is[0].close();
            is[0].room.set(true);
        });
        is[0].open();
        await(is[0].closed);
        assertEquals(PushAudioOutput.FRAMES, rendered.get());
        assertEquals(rendered.get(), is[0].taken.get());
    }

    @Test
    void aDeviceThatNeverHasRoomIsClosedAllTheSame() throws Exception {
        Device d = new Device((pcm, frames, channels) -> { });
        d.open();
        await(d.refused);
        d.close();
        await(d.closed);
        assertEquals(0, d.taken.get());
    }

    @Test
    void aPauseKeepsTheRestOfTheBlock() throws Exception {
        final AtomicInteger rendered = new AtomicInteger();
        Device d = new Device((pcm, frames, channels) -> rendered.addAndGet(frames));
        d.open();
        await(d.refused);
        d.stop();
        await(d.stopped);
        assertEquals(PushAudioOutput.FRAMES, rendered.get());
        d.room.set(true);
        d.start();
        while (d.taken.get() < 3 * PushAudioOutput.FRAMES) {
            Thread.sleep(1);
        }
        d.close();
        await(d.closed);
        assertEquals(rendered.get(), d.taken.get());
    }
}
