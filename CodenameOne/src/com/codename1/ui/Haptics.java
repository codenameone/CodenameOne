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

/// Typed haptic feedback: impacts, selection ticks and notification
/// feedback, mapped to the platform's own effects.
///
/// On iOS these are the `UIImpactFeedbackGenerator`,
/// `UISelectionFeedbackGenerator` and `UINotificationFeedbackGenerator`
/// effects. On Android they are the view's haptic feedback constants. Where
/// a port has no typed haptics the call falls back to
/// `Display#vibrate(int)` with a duration that matches the type, and where
/// the device has no vibrator nothing happens.
///
/// Referencing this class makes the Android build declare the `VIBRATE`
/// permission.
///
/// ```java
/// Button save = new Button("Save");
/// save.addActionListener(e -> Haptics.notification(Haptics.SUCCESS));
/// ```
public final class Haptics {
    /// A light impact, for small elements snapping into place.
    public static final int LIGHT = 1;
    /// A medium impact.
    public static final int MEDIUM = 2;
    /// A heavy impact, for large elements colliding.
    public static final int HEAVY = 3;
    /// A soft, damped impact.
    public static final int SOFT = 4;
    /// A rigid, sharp impact.
    public static final int RIGID = 5;
    /// A selection change tick, such as a picker moving one row.
    public static final int SELECTION = 10;
    /// A task completed successfully.
    public static final int SUCCESS = 20;
    /// A task produced a warning.
    public static final int WARNING = 21;
    /// A task failed.
    public static final int ERROR = 22;

    private Haptics() {
    }

    /// True when the platform plays typed haptics. When false, every method
    /// here still works and falls back to a short vibration.
    ///
    /// #### Returns
    ///
    /// true when typed haptics are available
    public static boolean isSupported() {
        return Display.impl != null && Display.impl.getFeaturePlatforms().getDeviceServices().isHapticsSupported();
    }

    /// Plays an impact.
    ///
    /// #### Parameters
    ///
    /// - `style`: `LIGHT`, `MEDIUM`, `HEAVY`, `SOFT` or `RIGID`
    public static void impact(int style) {
        if (style < LIGHT || style > RIGID) {
            throw new IllegalArgumentException("Not an impact style: " + style);
        }
        play(style);
    }

    /// Plays a selection change tick.
    public static void selection() {
        play(SELECTION);
    }

    /// Plays notification feedback.
    ///
    /// #### Parameters
    ///
    /// - `type`: `SUCCESS`, `WARNING` or `ERROR`
    public static void notification(int type) {
        if (type < SUCCESS || type > ERROR) {
            throw new IllegalArgumentException("Not a notification type: " + type);
        }
        play(type);
    }

    /// Plays a vibration pattern. Android plays it as a waveform; iOS plays
    /// an impact at the start of every "on" segment; elsewhere the first
    /// "on" segment becomes a plain vibration.
    ///
    /// #### Parameters
    ///
    /// - `timings`: alternating off and on durations in milliseconds,
    ///   starting with an off duration, such as `{0, 40, 60, 40}`
    public static void pattern(long[] timings) {
        if (timings == null || timings.length == 0) {
            throw new IllegalArgumentException("timings are required");
        }
        for (int i = 0; i < timings.length; i++) {
            if (timings[i] < 0) {
                throw new IllegalArgumentException("Negative timing at " + i);
            }
        }
        if (Display.impl != null) {
            Display.impl.getFeaturePlatforms().getDeviceServices().hapticPattern(timings);
        }
    }

    /// The vibration length, in milliseconds, used for a type when the
    /// platform has no typed haptics.
    ///
    /// #### Parameters
    ///
    /// - `type`: a type constant of this class
    ///
    /// #### Returns
    ///
    /// the fallback duration in milliseconds
    public static int fallbackDuration(int type) {
        switch (type) {
            case LIGHT:
            case SOFT:
            case SELECTION:
                return 10;
            case HEAVY:
                return 35;
            case SUCCESS:
                return 30;
            case WARNING:
                return 50;
            case ERROR:
                return 70;
            default:
                return 20;
        }
    }

    private static void play(int type) {
        if (Display.impl == null) {
            return;
        }
        if (Display.impl.getFeaturePlatforms().getDeviceServices().isHapticsSupported()) {
            Display.impl.getFeaturePlatforms().getDeviceServices().hapticFeedback(type);
        } else {
            Display.impl.vibrate(fallbackDuration(type));
        }
    }
}
