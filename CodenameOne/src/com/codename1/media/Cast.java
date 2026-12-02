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
package com.codename1.media;

import com.codename1.impl.CodenameOneImplementation;
import com.codename1.ui.Display;
import com.codename1.util.SuccessCallback;

import java.util.ArrayList;
import java.util.List;

/// Sends media to a TV or speaker: discovers routes, shows the route picker
/// and controls the remote session.
///
/// `#getPlatform()` is the route the platform has without extra libraries:
/// AirPlay on iOS, through the system route picker. With AirPlay the device
/// keeps playing the media itself and streams it to the route, so
/// `#load(String, String, String, String, String, long)` answers false there
/// and the app plays through `MediaManager` as usual. `GoogleCast` is the
/// Chromecast session, where the receiver fetches and plays the URL itself.
///
/// Unlike the static device services (`PictureInPicture`, `Battery`), this is
/// an instance API: a device can have more than one kind of route at once --
/// AirPlay and Google Cast on the same iPhone -- each with its own session and
/// state, so each kind is an object of its own with its own listeners.
///
/// ```java
/// Cast cast = Cast.getPlatform();
/// if (cast.isSupported()) {
///     cast.showRoutePicker();
/// }
/// ```
public class Cast {
    private static CodenameOneImplementation implInstance;

    /// Invoked internally from Display, this method is for internal use only
    ///
    /// #### Parameters
    ///
    /// - `impl`: implementation instance
    public static void setImplementation(CodenameOneImplementation impl) {
        implInstance = impl;
    }

    /// The platform route: AirPlay on iOS.
    public static final int KIND_PLATFORM = 0;

    /// A Google Cast (Chromecast) session.
    public static final int KIND_GOOGLE_CAST = 1;

    /// No session.
    public static final int STATE_NO_SESSION = 0;

    /// A session is starting.
    public static final int STATE_CONNECTING = 1;

    /// A session is up and nothing is playing.
    public static final int STATE_CONNECTED = 2;

    /// The receiver is playing.
    public static final int STATE_PLAYING = 3;

    /// The receiver is paused.
    public static final int STATE_PAUSED = 4;

    static final int OP_PLAY = 1;
    static final int OP_PAUSE = 2;
    static final int OP_SEEK = 3;
    static final int OP_STOP = 4;

    private static final Cast PLATFORM = new Cast(KIND_PLATFORM);

    private final int kind;
    private final List<SuccessCallback<Integer>> listeners = new ArrayList<SuccessCallback<Integer>>();
    private int state;

    Cast(int kind) {
        this.kind = kind;
    }

    /// The platform route, AirPlay on iOS.
    ///
    /// #### Returns
    ///
    /// the shared instance
    public static Cast getPlatform() {
        return PLATFORM;
    }

    /// The kind of route this instance controls.
    ///
    /// #### Returns
    ///
    /// `KIND_PLATFORM` or `KIND_GOOGLE_CAST`
    public int getKind() {
        return kind;
    }

    /// Answers whether this kind of route works on this device.
    ///
    /// #### Returns
    ///
    /// true when the route picker can be shown
    public boolean isSupported() {
        CodenameOneImplementation impl = implInstance;
        return impl != null && impl.getFeaturePlatforms().getCast().isCastSupported(kind);
    }

    /// Shows the system route picker, where the user discovers and picks a
    /// device. On iOS this is best effort: there is no public call that opens
    /// the AirPlay picker, so the port taps the button inside the system's
    /// route picker view, and answers false when it finds none.
    ///
    /// #### Returns
    ///
    /// false when the picker cannot be shown here
    public boolean showRoutePicker() {
        CodenameOneImplementation impl = implInstance;
        if (impl == null || !impl.getFeaturePlatforms().getCast().isCastSupported(kind)) {
            return false;
        }
        impl.getFeaturePlatforms().getCast().setCastStateListener(kind, new StateRelay(this));
        return impl.getFeaturePlatforms().getCast().showCastRoutePicker(kind);
    }

    /// Answers whether a session to a device is up.
    ///
    /// #### Returns
    ///
    /// true while connected
    public boolean isSessionActive() {
        CodenameOneImplementation impl = implInstance;
        return impl != null && impl.getFeaturePlatforms().getCast().isCastSessionActive(kind);
    }

    /// Asks the receiver to load and play a URL.
    ///
    /// #### Parameters
    ///
    /// - `url`: the media URL, reachable from the receiver
    ///
    /// - `contentType`: the MIME type, such as `video/mp4`
    ///
    /// - `title`: the title the receiver shows, or null
    ///
    /// - `subtitle`: the second line the receiver shows, or null
    ///
    /// - `imageUrl`: artwork, or null
    ///
    /// - `startMillis`: the position to start at
    ///
    /// #### Returns
    ///
    /// false when there is no session or the route plays locally (AirPlay)
    public boolean load(String url, String contentType, String title, String subtitle,
            String imageUrl, long startMillis) {
        if (url == null) {
            throw new IllegalArgumentException("url is required");
        }
        CodenameOneImplementation impl = implInstance;
        return impl != null && impl.getFeaturePlatforms().getCast().castLoad(kind, url, contentType, title, subtitle, imageUrl, startMillis);
    }

    /// Resumes playback on the receiver.
    ///
    /// #### Returns
    ///
    /// false when there is no remote session
    public boolean play() {
        return control(OP_PLAY, 0);
    }

    /// Pauses playback on the receiver.
    ///
    /// #### Returns
    ///
    /// false when there is no remote session
    public boolean pause() {
        return control(OP_PAUSE, 0);
    }

    /// Seeks on the receiver.
    ///
    /// #### Parameters
    ///
    /// - `millis`: the position
    ///
    /// #### Returns
    ///
    /// false when there is no remote session
    public boolean seek(long millis) {
        return control(OP_SEEK, millis);
    }

    /// Stops playback and ends the session.
    ///
    /// #### Returns
    ///
    /// false when there is no remote session
    public boolean stop() {
        return control(OP_STOP, 0);
    }

    private boolean control(int op, long arg) {
        CodenameOneImplementation impl = implInstance;
        return impl != null && impl.getFeaturePlatforms().getCast().castControl(kind, op, arg);
    }

    /// The last session state a port reported.
    ///
    /// #### Returns
    ///
    /// one of the `STATE_` constants
    public int getState() {
        return state;
    }

    /// Adds a listener for session state changes; it receives a `STATE_`
    /// constant on the EDT.
    ///
    /// #### Parameters
    ///
    /// - `listener`: the listener
    public void addStateListener(SuccessCallback<Integer> listener) {
        listeners.add(listener);
        CodenameOneImplementation impl = implInstance;
        if (impl != null) {
            impl.getFeaturePlatforms().getCast().setCastStateListener(kind, new StateRelay(this));
        }
    }

    /// Removes a listener added with `#addStateListener(SuccessCallback)`.
    ///
    /// #### Parameters
    ///
    /// - `listener`: the listener
    public void removeStateListener(SuccessCallback<Integer> listener) {
        listeners.remove(listener);
    }

    void fireState(int newState) {
        state = newState;
        Integer v = Integer.valueOf(newState);
        Object[] copy = listeners.toArray();
        for (int i = 0; i < copy.length; i++) {
            if (copy[i] instanceof SuccessCallback) {
                ((SuccessCallback) copy[i]).onSucess(v);
            }
        }
    }

    private static final class StateRelay implements SuccessCallback<Integer> {
        private final Cast cast;

        StateRelay(Cast cast) {
            this.cast = cast;
        }

        @Override
        public void onSucess(Integer value) {
            cast.fireState(value == null ? STATE_NO_SESSION : value.intValue());
        }
    }
}
