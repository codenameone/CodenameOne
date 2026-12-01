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
package com.codename1.impl.android.cast;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.net.Uri;
import androidx.mediarouter.media.MediaRouteSelector;
import androidx.mediarouter.media.MediaRouter;
import com.codename1.impl.android.AndroidNativeUtil;
import com.codename1.io.Log;
import com.codename1.media.Cast;
import com.codename1.media.GoogleCast;
import com.codename1.util.SuccessCallback;
import com.google.android.gms.cast.CastMediaControlIntent;
import com.google.android.gms.cast.MediaInfo;
import com.google.android.gms.cast.MediaLoadRequestData;
import com.google.android.gms.cast.MediaMetadata;
import com.google.android.gms.cast.MediaSeekOptions;
import com.google.android.gms.cast.MediaStatus;
import com.google.android.gms.cast.framework.CastContext;
import com.google.android.gms.cast.framework.CastSession;
import com.google.android.gms.cast.framework.SessionManager;
import com.google.android.gms.cast.framework.SessionManagerListener;
import com.google.android.gms.cast.framework.media.RemoteMediaClient;
import com.google.android.gms.common.images.WebImage;
import java.util.ArrayList;
import java.util.List;

/// Google Cast behind `com.codename1.media.GoogleCast`.
///
/// Compiled inside the generated application rather than into the port jar,
/// because it names `play-services-cast-framework`, which
/// `PlatformFeatureCatalog` adds only for an application that referenced
/// `GoogleCast`. `AndroidGradleBuilder` deletes this package for every other
/// application, and splices the `setProvider` call for the ones that kept it.
///
/// The device chooser is a plain list dialog built from MediaRouter's routes
/// instead of `MediaRouteChooserDialog`, which requires an AppCompat theme the
/// Codename One activity does not use. Every Cast framework call runs on the
/// Android main thread; states go back through `GoogleCast`, which posts them
/// to the EDT.
public class GoogleCastProvider implements GoogleCast.Provider {
    private static final int OP_PLAY = 1;
    private static final int OP_PAUSE = 2;
    private static final int OP_SEEK = 3;
    private static final int OP_STOP = 4;

    private SuccessCallback<Integer> listener;
    private SessionManager sessionManager;
    private RemoteMediaClient.Callback mediaCallback;

    @Override
    public void setStateListener(SuccessCallback<Integer> l) {
        this.listener = l;
        runOnUi(new Runnable() {
            @Override
            public void run() {
                attach();
            }
        });
    }

    private void report(int state) {
        SuccessCallback<Integer> l = listener;
        if (l != null) {
            l.onSucess(Integer.valueOf(state));
        }
    }

    private static boolean runOnUi(Runnable r) {
        Activity a = AndroidNativeUtil.getActivity();
        if (a == null) {
            return false;
        }
        a.runOnUiThread(r);
        return true;
    }

    // Main thread only.
    private void attach() {
        if (sessionManager != null) {
            return;
        }
        try {
            sessionManager = CastContext.getSharedInstance(AndroidNativeUtil.getContext()).getSessionManager();
            sessionManager.addSessionManagerListener(new SessionListener(), CastSession.class);
            CastSession current = sessionManager.getCurrentCastSession();
            if (current != null && current.isConnected()) {
                watchMedia(current);
                report(Cast.STATE_CONNECTED);
            }
        } catch (Throwable t) {
            Log.e(t);
        }
    }

    private void watchMedia(CastSession session) {
        RemoteMediaClient client = session.getRemoteMediaClient();
        if (client == null) {
            return;
        }
        if (mediaCallback == null) {
            mediaCallback = new MediaCallback();
        }
        client.unregisterCallback(mediaCallback);
        client.registerCallback(mediaCallback);
    }

    private RemoteMediaClient client() {
        SessionManager sm = sessionManager;
        if (sm == null) {
            return null;
        }
        CastSession s = sm.getCurrentCastSession();
        return s == null || !s.isConnected() ? null : s.getRemoteMediaClient();
    }

    @Override
    public boolean showRoutePicker() {
        final Activity activity = AndroidNativeUtil.getActivity();
        if (activity == null) {
            return false;
        }
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                attach();
                showChooser(activity);
            }
        });
        return true;
    }

    // Main thread only.
    private void showChooser(Activity activity) {
        try {
            final MediaRouter router = MediaRouter.getInstance(activity);
            MediaRouteSelector selector = new MediaRouteSelector.Builder()
                    .addControlCategory(CastMediaControlIntent.categoryForCast(
                            CastOptionsProvider.RECEIVER_APP_ID))
                    .build();
            final List<MediaRouter.RouteInfo> routes = new ArrayList<MediaRouter.RouteInfo>();
            List<String> names = new ArrayList<String>();
            final MediaRouter.Callback scan = new RouteScan();
            router.addCallback(selector, scan, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN);
            for (MediaRouter.RouteInfo r : router.getRoutes()) {
                if (!r.isDefault() && r.isEnabled() && r.matchesSelector(selector)) {
                    routes.add(r);
                    names.add(r.getName());
                }
            }
            final boolean connected = client() != null;
            if (connected) {
                names.add("Disconnect");
            }
            if (names.isEmpty()) {
                names.add("No devices found");
            }
            AlertDialog dialog = new AlertDialog.Builder(activity)
                    .setTitle("Cast to")
                    .setItems(names.toArray(new String[names.size()]), new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int which) {
                            if (which < routes.size()) {
                                report(Cast.STATE_CONNECTING);
                                // CastContext follows MediaRouter's selection
                                // and starts the session itself.
                                router.selectRoute(routes.get(which));
                            } else if (connected && which == routes.size()) {
                                sessionManager.endCurrentSession(true);
                            }
                        }
                    })
                    .create();
            dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
                @Override
                public void onDismiss(DialogInterface d) {
                    router.removeCallback(scan);
                }
            });
            dialog.show();
        } catch (Throwable t) {
            Log.e(t);
        }
    }

    @Override
    public boolean isSessionActive() {
        try {
            return client() != null;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public boolean load(final String url, final String contentType, final String title,
            final String subtitle, final String imageUrl, final long startMillis) {
        if (!isSessionActive()) {
            return false;
        }
        return runOnUi(new Runnable() {
            @Override
            public void run() {
                RemoteMediaClient c = client();
                if (c == null) {
                    return;
                }
                boolean audio = contentType != null && contentType.regionMatches(true, 0, "audio", 0, 5);
                MediaMetadata md = new MediaMetadata(audio
                        ? MediaMetadata.MEDIA_TYPE_MUSIC_TRACK : MediaMetadata.MEDIA_TYPE_MOVIE);
                if (title != null) {
                    md.putString(MediaMetadata.KEY_TITLE, title);
                }
                if (subtitle != null) {
                    md.putString(MediaMetadata.KEY_SUBTITLE, subtitle);
                }
                if (imageUrl != null) {
                    md.addImage(new WebImage(Uri.parse(imageUrl)));
                }
                MediaInfo info = new MediaInfo.Builder(url)
                        .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
                        .setContentType(contentType == null ? "video/mp4" : contentType)
                        .setMetadata(md)
                        .build();
                c.load(new MediaLoadRequestData.Builder()
                        .setMediaInfo(info)
                        .setAutoplay(Boolean.TRUE)
                        .setCurrentTime(startMillis)
                        .build());
            }
        });
    }

    private boolean control(final int op, final long arg) {
        if (!isSessionActive()) {
            return false;
        }
        return runOnUi(new Runnable() {
            @Override
            public void run() {
                RemoteMediaClient c = client();
                if (c == null) {
                    return;
                }
                switch (op) {
                    case OP_PLAY:
                        c.play();
                        break;
                    case OP_PAUSE:
                        c.pause();
                        break;
                    case OP_SEEK:
                        c.seek(new MediaSeekOptions.Builder().setPosition(arg).build());
                        break;
                    default:
                        c.stop();
                        sessionManager.endCurrentSession(true);
                        break;
                }
            }
        });
    }

    @Override
    public boolean play() {
        return control(OP_PLAY, 0);
    }

    @Override
    public boolean pause() {
        return control(OP_PAUSE, 0);
    }

    @Override
    public boolean seek(long millis) {
        return control(OP_SEEK, millis);
    }

    @Override
    public boolean stop() {
        return control(OP_STOP, 0);
    }

    /// MediaRouter discovers only while a callback with an active scan flag
    /// is registered; this one exists for that and handles nothing.
    private static final class RouteScan extends MediaRouter.Callback {
    }

    private final class MediaCallback extends RemoteMediaClient.Callback {
        @Override
        public void onStatusUpdated() {
            RemoteMediaClient c = client();
            if (c == null) {
                return;
            }
            int ps = c.getPlayerState();
            if (ps == MediaStatus.PLAYER_STATE_PLAYING || ps == MediaStatus.PLAYER_STATE_BUFFERING) {
                report(Cast.STATE_PLAYING);
            } else if (ps == MediaStatus.PLAYER_STATE_PAUSED) {
                report(Cast.STATE_PAUSED);
            } else {
                report(Cast.STATE_CONNECTED);
            }
        }
    }

    private final class SessionListener implements SessionManagerListener<CastSession> {
        @Override
        public void onSessionStarting(CastSession s) {
            report(Cast.STATE_CONNECTING);
        }

        @Override
        public void onSessionStarted(CastSession s, String sessionId) {
            watchMedia(s);
            report(Cast.STATE_CONNECTED);
        }

        @Override
        public void onSessionStartFailed(CastSession s, int error) {
            report(Cast.STATE_NO_SESSION);
        }

        @Override
        public void onSessionEnding(CastSession s) {
            // Reported when it has ended.
        }

        @Override
        public void onSessionEnded(CastSession s, int error) {
            report(Cast.STATE_NO_SESSION);
        }

        @Override
        public void onSessionResuming(CastSession s, String sessionId) {
            report(Cast.STATE_CONNECTING);
        }

        @Override
        public void onSessionResumed(CastSession s, boolean wasSuspended) {
            watchMedia(s);
            report(Cast.STATE_CONNECTED);
        }

        @Override
        public void onSessionResumeFailed(CastSession s, int error) {
            report(Cast.STATE_NO_SESSION);
        }

        @Override
        public void onSessionSuspended(CastSession s, int reason) {
            report(Cast.STATE_CONNECTING);
        }
    }
}
