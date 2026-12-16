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

import com.codenameone.examples.tells.poker.TellRead;
import java.util.ArrayList;
import java.util.List;

/// Grades a poker face. It learns what the player's face does when nothing
/// is happening -- the baseline -- and then watches the second and a half
/// after each moment that matters: looking at new cards, facing a bet. A
/// face that moves away from its baseline then is a tell, and a tell that
/// moves the same way every time the cards are good is one the bots can use.
///
/// Pure arithmetic, no camera and no UI, so a test drives it with made-up
/// faces. Every method is synchronized: samples arrive on the EDT, moments
/// and reads on the game thread.
public final class FaceTellAnalyzer {
    /// How long after a moment the face is watched, in milliseconds.
    public static final long WINDOW = 1500;
    /// Samples taken before the baseline is trusted.
    static final int WARMUP = 15;

    /// One watched moment and what the face did.
    public static final class Reaction {
        public final String label;
        /// How good the cards were, 0 to 1.
        public final double strength;
        /// How far the face moved from its baseline, in standard deviations.
        public final double size;
        /// Which way the smile went, in standard deviations, signed.
        public final double smile;

        Reaction(String label, double strength, double size, double smile) {
            this.label = label;
            this.strength = strength;
            this.size = size;
            this.smile = smile;
        }
    }

    private final Stat smile = new Stat(0.04);
    private final Stat eyes = new Stat(0.01);
    private final Stat yaw = new Stat(1.5);
    private final Stat pitch = new Stat(1.5);
    private final Stat roll = new Stat(1.5);
    private int samples;
    private int absentRun;

    private String label;
    private double strength;
    private long until = -1;
    private double sumSize;
    private double sumSmile;
    private int windowSamples;
    private int windowAbsent;

    private final List<Reaction> reactions = new ArrayList<Reaction>();

    /// A look at the face, `now` in milliseconds.
    public synchronized void sample(FaceSample s, long now) {
        closeIfDue(now);
        if (!s.present) {
            absentRun++;
            if (until >= 0) {
                windowAbsent++;
            }
            return;
        }
        absentRun = 0;
        if (until >= 0 && samples >= WARMUP) {
            double ds = smile.z(s.smile);
            double size = Math.abs(ds) + Math.abs(eyes.z(s.eyes)) * 0.8
                    + (Math.abs(yaw.z(s.yaw)) + Math.abs(pitch.z(s.pitch)) + Math.abs(roll.z(s.roll))) * 0.5;
            sumSize += size;
            sumSmile += ds;
            windowSamples++;
            return;
        }
        // Calm moments teach the baseline.
        smile.add(s.smile);
        eyes.add(s.eyes);
        yaw.add(s.yaw);
        pitch.add(s.pitch);
        roll.add(s.roll);
        samples++;
    }

    /// Something happened that a face might give away: `strength` is how
    /// good the player's cards really are, 0 to 1.
    public synchronized void moment(String what, double strength, long now) {
        closeIfDue(now);
        if (until >= 0) {
            close();
        }
        this.label = what;
        this.strength = strength;
        this.until = now + WINDOW;
        sumSize = 0;
        sumSmile = 0;
        windowSamples = 0;
        windowAbsent = 0;
    }

    /// True once the baseline is learned.
    public synchronized boolean isCalibrated() {
        return samples >= WARMUP;
    }

    private void closeIfDue(long now) {
        if (until >= 0 && now >= until) {
            close();
        }
    }

    private void close() {
        until = -1;
        if (samples < WARMUP || windowSamples + windowAbsent == 0) {
            return;
        }
        double size = windowSamples == 0 ? 0 : sumSize / windowSamples;
        // Looking away from the table when it matters is a tell of its own.
        size += 3.0 * windowAbsent / (windowSamples + windowAbsent);
        double sm = windowSamples == 0 ? 0 : sumSmile / windowSamples;
        reactions.add(new Reaction(label, strength, size, sm));
    }

    /// 0 to 100: how still the face stayed, over the whole session.
    public synchronized int composure() {
        if (reactions.isEmpty()) {
            return samples >= WARMUP ? 100 : 0;
        }
        double sum = 0;
        for (Reaction r : reactions) {
            sum += r.size;
        }
        double mean = sum / reactions.size();
        // A face inside its own noise (about one deviation summed over the
        // features) is a perfect one; four or more is an open book.
        double score = 100 - Math.max(0, mean - 1.2) * 30;
        return (int) Math.round(Math.max(0, Math.min(100, score)));
    }

    /// What the bots see: from the latest reaction, how strong the cards look
    /// and how sure that read is. The direction is learned -- some people
    /// smile at good cards, some freeze -- from how the smile and the real
    /// strength have moved together so far.
    public synchronized TellRead read() {
        if (reactions.size() < 2) {
            return TellRead.NONE;
        }
        Reaction last = reactions.get(reactions.size() - 1);
        double link = smileLink();
        double confidence = Math.max(0, Math.min(1, (last.size - 1.2) / 3)) * Math.min(1, Math.abs(link) * 2);
        double x = last.smile * (link >= 0 ? 1 : -1);
        double strength = 0.5 + 0.5 * x / (1 + Math.abs(x));
        return new TellRead(strength, confidence);
    }

    /// Correlation between the smile's movement and the cards' strength,
    /// -1 to 1, over the reactions so far.
    synchronized double smileLink() {
        int n = reactions.size();
        if (n < 2) {
            return 0;
        }
        double ms = 0;
        double mx = 0;
        for (Reaction r : reactions) {
            ms += r.smile;
            mx += r.strength;
        }
        ms /= n;
        mx /= n;
        double cov = 0;
        double vs = 0;
        double vx = 0;
        for (Reaction r : reactions) {
            cov += (r.smile - ms) * (r.strength - mx);
            vs += (r.smile - ms) * (r.smile - ms);
            vx += (r.strength - mx) * (r.strength - mx);
        }
        return vs <= 1e-9 || vx <= 1e-9 ? 0 : cov / Math.sqrt(vs * vx);
    }

    /// The moment the face gave away most, for the result card.
    public synchronized Reaction worst() {
        Reaction worst = null;
        for (Reaction r : reactions) {
            if (worst == null || r.size > worst.size) {
                worst = r;
            }
        }
        return worst;
    }

    public synchronized int reactionCount() {
        return reactions.size();
    }

    /// True while the player has been out of frame for a couple of seconds.
    public synchronized boolean isLookingAway() {
        return absentRun > 20;
    }

    /// The grade on the result card.
    public static String grade(int composure) {
        String[] grades = {"F", "D", "D+", "C-", "C", "C+", "B-", "B", "B+", "A-", "A", "A+"};
        int[] floors = {0, 40, 48, 54, 60, 66, 71, 76, 81, 86, 91, 96};
        String g = grades[0];
        for (int i = 0; i < floors.length; i++) {
            if (composure >= floors[i]) {
                g = grades[i];
            }
        }
        return g;
    }

    /// A running mean and variance (Welford), with a floor on the deviation
    /// so a face that never moved does not turn a twitch into a scream.
    static final class Stat {
        private final double floor;
        private int n;
        private double mean;
        private double m2;

        Stat(double floor) {
            this.floor = floor;
        }

        void add(double v) {
            n++;
            double d = v - mean;
            mean += d / n;
            m2 += d * (v - mean);
        }

        double z(double v) {
            double sd = n < 2 ? 1 : Math.sqrt(m2 / (n - 1));
            return (v - mean) / Math.max(sd, floor);
        }
    }
}
