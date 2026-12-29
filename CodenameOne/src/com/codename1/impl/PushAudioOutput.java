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

import com.codename1.media.audio.AudioOutputPeer;
import com.codename1.media.audio.AudioRenderCallback;

import java.util.concurrent.atomic.AtomicBoolean;

/// Base for a port's real-time audio output that is fed by pushing PCM into a
/// native queue, for `CodenameOneImplementation.openAudioOutput`.
///
/// A Java thread renders blocks of [#FRAMES] frames with the
/// [AudioRenderCallback] and hands them to [#offer(float[], int, int)], which
/// copies what fits into the port's queue and never blocks; when nothing fits
/// the thread sleeps for a millisecond and tries again. The device's own audio
/// thread drains the queue. Keeping every wait on the Java side means no
/// native method ever blocks a translated thread, and the device's callback
/// never calls into Java.
public abstract class PushAudioOutput implements AudioOutputPeer {
    /// Frames rendered per block.
    protected static final int FRAMES = 256;

    /// How long the last block may wait for room when the output is closed.
    private static final int CLOSE_MILLIS = 200;

    private final AudioRenderCallback callback;
    private final int sampleRate;
    private final int channels;
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicBoolean alive = new AtomicBoolean(true);

    /// Creates the output. Call [#startThread()] once the native side is open.
    ///
    /// #### Parameters
    ///
    /// - `sampleRate`: the device rate in Hz
    ///
    /// - `channels`: interleaved channels per frame
    ///
    /// - `callback`: what renders the audio
    protected PushAudioOutput(int sampleRate, int channels, AudioRenderCallback callback) {
        this.sampleRate = sampleRate;
        this.channels = channels;
        this.callback = callback;
    }

    /// Starts the render thread.
    protected final void startThread() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                loop();
            }
        }, "CN1AudioContext-render");
        t.setPriority(Thread.MAX_PRIORITY);
        t.start();
    }

    /// Copies up to `frames` interleaved frames from `pcm`, starting at frame
    /// `offset`, into the device queue without blocking.
    ///
    /// #### Parameters
    ///
    /// - `pcm`: interleaved samples
    ///
    /// - `offset`: first frame to copy
    ///
    /// - `frames`: frames available
    ///
    /// #### Returns
    ///
    /// the frames accepted, 0 when the queue is full
    protected abstract int offer(float[] pcm, int offset, int frames);

    /// Milliseconds the render thread sleeps when [#offer(float[], int, int)]
    /// took nothing. One by default; a port where an offer is expensive (a call
    /// to another thread) answers more.
    ///
    /// #### Returns
    ///
    /// milliseconds
    protected int idleSleepMillis() {
        return 1;
    }

    /// Starts or resumes the device; called on the render thread.
    protected abstract void nativeStart();

    /// Pauses the device, keeping what is queued; called on the render thread.
    protected abstract void nativeStop();

    /// Releases the device; called once, on the render thread, after it stops.
    protected abstract void nativeClose();

    private void loop() {
        float[] pcm = new float[FRAMES * channels];
        // The device is started and paused here, between offers, never from
        // the caller's thread: an offer that blocks on a paused device (an
        // AudioTrack write) would otherwise wait for a play() that never
        // comes, and close() could not reach nativeClose().
        boolean deviceOn = false;
        // What is rendered is offered to its end: a pause keeps the rest of the block for later.
        int done = FRAMES;
        while (alive.get()) {
            if (!running.get()) {
                if (!alive.get()) {
                    // A close and not a pause: it is told apart by what close() changes first.
                    break;
                }
                if (deviceOn) {
                    nativeStop();
                    deviceOn = false;
                }
                sleep(10);
                continue;
            }
            if (!deviceOn) {
                nativeStart();
                deviceOn = true;
            }
            if (done == FRAMES) {
                callback.render(pcm, FRAMES, channels);
                done = 0;
            }
            done = offerRest(pcm, done);
        }
        // The end of a sound is told when its last block is rendered, and that is when an application
        // closes the output: the block may still wait for room then. Not for long, since a device that
        // is held back never has any.
        long until = System.currentTimeMillis() + CLOSE_MILLIS;
        while (deviceOn && done < FRAMES && System.currentTimeMillis() < until) {
            done = offerRest(pcm, done);
        }
        nativeClose();
    }

    /// Offers what is left of a block, or sleeps when nothing fits. Answers how much of the block is taken.
    private int offerRest(float[] pcm, int done) {
        int n = offer(pcm, done, FRAMES - done);
        if (n <= 0) {
            sleep(idleSleepMillis());
            return done;
        }
        return done + n;
    }

    private static void sleep(int millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void start() {
        running.set(true);
    }

    @Override
    public void stop() {
        running.set(false);
    }

    @Override
    public void close() {
        // In this order, so that the loop never takes a close for a pause.
        alive.set(false);
        running.set(false);
    }

    @Override
    public int getSampleRate() {
        return sampleRate;
    }

    @Override
    public int getChannels() {
        return channels;
    }
}
