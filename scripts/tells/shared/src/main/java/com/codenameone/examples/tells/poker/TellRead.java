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
package com.codenameone.examples.tells.poker;

/// What a bot believes about one opponent from watching them. The poker
/// face trainer fills this in from the camera; online, the bots get no
/// reads at all. `strength` is 0 (looks weak) to 1 (looks strong) and
/// `confidence` 0 (a perfect poker face, no information) to 1 (an open
/// book).
public final class TellRead {
    /// No read: a perfect poker face, or no camera.
    public static final TellRead NONE = new TellRead(0.5, 0);

    private final double strength;
    private final double confidence;

    /// A read with this apparent strength and confidence, each 0 to 1.
    public TellRead(double strength, double confidence) {
        this.strength = clamp(strength);
        this.confidence = clamp(confidence);
    }

    /// 0 looks weak, 1 looks strong.
    public double strength() {
        return strength;
    }

    /// How much the read is worth, 0 to 1.
    public double confidence() {
        return confidence;
    }

    private static double clamp(double v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }
}
