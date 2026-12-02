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
package com.codename1.system;

import com.codename1.impl.CodenameOneImplementation;
import com.codename1.ui.CN;
import com.codename1.ui.Display;

import java.util.ArrayList;
import java.util.List;
import java.util.Timer;
import java.util.TimerTask;

/// Battery level, charging state and low power mode. None of it needs a
/// permission on any platform.
///
/// Listeners are checked on a timer while at least one is registered, and
/// are called on the EDT only when a value changed.
///
/// ```java
/// Log.p("Battery at " + Battery.getLevel() + "%");
/// Battery.addListener(new Battery.Listener() {
///     public void batteryChanged(int level, int state, boolean lowPower) {
///         Log.p("Battery now " + level + "%, low power " + lowPower);
///     }
/// });
/// ```
public final class Battery {
    private static CodenameOneImplementation implInstance;

    /// Invoked internally from Display, this method is for internal use only
    ///
    /// #### Parameters
    ///
    /// - `impl`: implementation instance
    public static void setImplementation(CodenameOneImplementation impl) {
        implInstance = impl;
    }

    /// The platform cannot tell the battery state.
    public static final int STATE_UNKNOWN = 0;
    /// Running on battery.
    public static final int STATE_UNPLUGGED = 1;
    /// Plugged in and charging.
    public static final int STATE_CHARGING = 2;
    /// Plugged in and full.
    public static final int STATE_FULL = 3;

    /// How often, in milliseconds, registered listeners are checked.
    public static final int POLL_INTERVAL = 30000;

    /// Notified when the battery level, state or low power mode changes.
    public interface Listener {
        /// Called on the EDT after a change.
        ///
        /// #### Parameters
        ///
        /// - `level`: the charge from 0 to 100, or -1 when unknown
        /// - `state`: one of the `STATE_` constants
        /// - `lowPower`: true in low power mode
        void batteryChanged(int level, int state, boolean lowPower);
    }

    private static final List<Listener> LISTENERS = new ArrayList<Listener>();
    // Instance field of a final holder: the timer is created and cancelled
    // on the EDT only, so a lazily set static (SpotBugs LI_LAZY_INIT) is avoided.
    private static final Poller POLLER = new Poller();
    private static int lastLevel = Integer.MIN_VALUE;
    private static int lastState = -1;
    private static boolean lastLowPower;

    private Battery() {
    }

    /// True when the platform reports a battery level.
    ///
    /// #### Returns
    ///
    /// true when `#getLevel()` answers a real value
    public static boolean isSupported() {
        return getLevel() >= 0;
    }

    /// The battery charge from 0 to 100, or -1 when unknown.
    ///
    /// #### Returns
    ///
    /// the charge percentage or -1
    public static int getLevel() {
        CodenameOneImplementation impl = implInstance;
        return impl == null ? -1 : impl.getFeaturePlatforms().getDeviceServices().getBatteryLevel();
    }

    /// The battery state.
    ///
    /// #### Returns
    ///
    /// one of the `STATE_` constants
    public static int getState() {
        CodenameOneImplementation impl = implInstance;
        return impl == null ? STATE_UNKNOWN : impl.getFeaturePlatforms().getDeviceServices().getBatteryState();
    }

    /// True when the device runs in low power mode (iOS) or battery saver
    /// (Android).
    ///
    /// #### Returns
    ///
    /// true in low power mode
    public static boolean isLowPowerMode() {
        CodenameOneImplementation impl = implInstance;
        return impl != null && impl.getFeaturePlatforms().getDeviceServices().isLowPowerMode();
    }

    /// Adds a listener and starts checking for changes.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public static void addListener(Listener l) {
        if (l == null || LISTENERS.contains(l)) {
            return;
        }
        LISTENERS.add(l);
        if (POLLER.timer == null) {
            lastLevel = getLevel();
            lastState = getState();
            lastLowPower = isLowPowerMode();
            Timer t = new Timer();
            t.schedule(new PollTask(), POLL_INTERVAL, POLL_INTERVAL);
            POLLER.timer = t;
        }
    }

    /// Removes a listener. Checking stops with the last one.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener
    public static void removeListener(Listener l) {
        LISTENERS.remove(l);
        if (LISTENERS.isEmpty() && POLLER.timer != null) {
            POLLER.timer.cancel();
            POLLER.timer = null;
        }
    }

    /// Compares the current values with the last ones and notifies the
    /// listeners when one changed. Runs on the EDT; ports that receive
    /// battery events may call it directly through `CN#callSerially`.
    public static void checkForChanges() {
        int level = getLevel();
        int state = getState();
        boolean lowPower = isLowPowerMode();
        if (level == lastLevel && state == lastState && lowPower == lastLowPower) {
            return;
        }
        lastLevel = level;
        lastState = state;
        lastLowPower = lowPower;
        Listener[] arr = LISTENERS.toArray(new Listener[LISTENERS.size()]);
        for (Listener l : arr) {
            l.batteryChanged(level, state, lowPower);
        }
    }

    private static final class Poller {
        private Timer timer;
    }

    private static final class PollTask extends TimerTask {
        @Override
        public void run() {
            CN.callSerially(new CheckRunnable());
        }
    }

    private static final class CheckRunnable implements Runnable {
        @Override
        public void run() {
            checkForChanges();
        }
    }
}
