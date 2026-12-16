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
package com.codenameone.examples.tells.trainer;

/// One look at the player's face, reduced to the few numbers a tell shows
/// up in. Every value is relative to the face's own size, so leaning toward
/// the phone does not read as a reaction.
public final class FaceSample {
    /// Smile, 0 to 1: the detector's probability where it has one, else the
    /// mouth's width against the face's.
    public final float smile;
    /// Eyes against the face's height: raised brows and wide eyes lift them.
    public final float eyes;
    /// Head angles in degrees.
    public final float yaw;
    public final float pitch;
    public final float roll;
    /// False when no face was in the frame: looking away is a tell too.
    public final boolean present;

    public FaceSample(float smile, float eyes, float yaw, float pitch, float roll, boolean present) {
        this.smile = smile;
        this.eyes = eyes;
        this.yaw = yaw;
        this.pitch = pitch;
        this.roll = roll;
        this.present = present;
    }

    /// Nobody in the frame.
    public static final FaceSample ABSENT = new FaceSample(0, 0, 0, 0, 0, false);
}
