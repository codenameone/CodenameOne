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
package com.codename1.settings;

/// Decides how a user reveals the settings marked `Setting#VISIBILITY_DEBUG`.
///
/// Debug settings are for the developers and testers of an application: a
/// server switch, verbose logging, a "crash now" button. They stay out of the
/// settings screen until they are unlocked, and the unlocked state is
/// remembered across launches until the user hides them again from the
/// settings screen. Pick the policy with `Settings#setDebugUnlock(DebugUnlock)`;
/// the default is `#tapSequence(int)` with seven taps, unlocked from the start
/// in the simulator.
///
/// ```java
/// import com.codename1.settings.DebugUnlock;
/// import com.codename1.settings.Settings;
///
/// // Testers tap the version row seven times and type the code.
/// Settings.setDebugUnlock(DebugUnlock.tapSequence(7).withPasscode("4711"));
/// ```
///
/// A passcode keeps a curious user from stumbling into the debug settings. It
/// is compiled into the application and is not a security boundary; never put
/// anything behind it that an end user must not reach. To ship a build with no
/// debug settings at all, set the `settings.debug` build hint to `strip`, which
/// leaves the `@Preference` fields marked debug out of the build.
public final class DebugUnlock {
    static final int NEVER = 0;
    static final int ALWAYS = 1;
    static final int TAPS = 2;

    private final int mode;
    private final int taps;
    private String passcode;
    private boolean unlockedInSimulator = true;

    private DebugUnlock(int mode, int taps) {
        this.mode = mode;
        this.taps = taps;
    }

    /// Debug settings are never shown, not even in the simulator.
    public static DebugUnlock never() {
        DebugUnlock d = new DebugUnlock(NEVER, 0);
        d.unlockedInSimulator = false;
        return d;
    }

    /// Debug settings are always shown -- for an internal or tester build.
    public static DebugUnlock always() {
        return new DebugUnlock(ALWAYS, 0);
    }

    /// Debug settings appear after the user taps the version row at the bottom
    /// of the settings screen `count` times in a row.
    ///
    /// #### Parameters
    ///
    /// - `count`: the number of taps, at least 1
    public static DebugUnlock tapSequence(int count) {
        if (count < 1) {
            throw new IllegalArgumentException("count must be at least 1");
        }
        return new DebugUnlock(TAPS, count);
    }

    /// Additionally asks for a passcode once the taps are done.
    ///
    /// #### Parameters
    ///
    /// - `code`: the passcode the user has to type
    ///
    /// #### Returns
    ///
    /// this policy, for chaining
    public DebugUnlock withPasscode(String code) {
        if (mode != TAPS) {
            throw new IllegalStateException("A passcode applies to a tap sequence only");
        }
        this.passcode = code;
        return this;
    }

    /// Whether the simulator starts with debug settings unlocked; true by
    /// default except for `#never()`.
    ///
    /// #### Returns
    ///
    /// this policy, for chaining
    public DebugUnlock unlockedInSimulator(boolean unlocked) {
        this.unlockedInSimulator = unlocked;
        return this;
    }

    int getMode() {
        return mode;
    }

    int getTaps() {
        return taps;
    }

    String getPasscode() {
        return passcode;
    }

    boolean isUnlockedInSimulator() {
        return unlockedInSimulator;
    }
}
