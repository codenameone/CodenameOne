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
package com.codenameone.examples.fieldline.notify;

import com.codename1.push.PushClient;
import com.codename1.push.PushError;
import com.codename1.push.PushListener;
import com.codename1.push.PushMessage;
import com.codename1.push.PushSubscription;
import com.codename1.ui.CN;
import com.codenameone.examples.fieldline.AppConfig;
import com.codenameone.examples.fieldline.api.PushDeviceDto;
import com.codenameone.examples.fieldline.net.Api;
import com.codename1.appkit.Net;
import com.codenameone.examples.fieldline.net.Session;
import com.codenameone.examples.fieldline.ui.Nav;

/// Push notifications: the change to a technician's day that reaches a phone in a pocket.
///
/// The phone registers with the platform's push service once, and the token
/// it gets is handed to the Fieldline server for whoever is signed in. Signing
/// out takes it back, so the next person to use the phone is not told about
/// the last one's jobs. The server decides what to send and when; see the
/// server's `Notices`.
///
/// Only on a phone (Android and iOS) and only with [AppConfig#PUSH_APP_KEY]
/// set. The simulator has no push service to register with, and a browser
/// build is told everything over the live channel while its page is open.
public final class Notifications {
    /// How long signing out waits for the server to forget this phone.
    private static final int PATIENCE = 5000;
    private static final Net.Failed QUIET = (status, message) -> { };
    private static PushClient client;
    private static PushSubscription subscription;

    private Notifications() {
    }

    // tag::fieldline-push-register[]
    /// Asks the platform for a push token. Called every time the app comes to
    /// the foreground; registering is idempotent, and the platform answers
    /// with the token it already gave when nothing has changed.
    public static void start() {
        if (!available()) {
            return;
        }
        if (client == null) {
            client = PushClient.builder(AppConfig.PUSH_APP_KEY)
                    .listener(new Listener())
                    .build();
        }
        client.register();
    }

    /// Someone has signed in: the server learns where to reach them.
    public static void signedIn() {
        PushDeviceDto device = device();
        if (device != null && Session.user() != null) {
            Api.account().registerPush(device, Net.to(saved -> { }, QUIET));
        }
    }

    /// Someone is signing out: the server forgets this phone for them, and
    /// then `then` runs. It runs whether or not the server could be reached, and
    /// after [#PATIENCE] when it has not said: signing out never waits long on a
    /// notification.
    public static void signingOut(final Runnable then) {
        PushDeviceDto device = device();
        if (device == null || Session.user() == null) {
            then.run();
            return;
        }
        final boolean[] over = new boolean[1];
        final Runnable once = () -> {
            if (!over[0]) {
                over[0] = true;
                then.run();
            }
        };
        CN.setTimeout(PATIENCE, once);
        // A failure is not kept for retrying. The row it would remove names
        // this phone's token, and the next sign-in on the phone takes that row
        // over for whoever signs in, as the server keeps a phone on the
        // account that signed in on it last. What is lost to an outage is
        // the window until then, on the phone of the account that signed out
        // -- noted in the implementor's guide among the hardening a
        // production deployment adds, not worth a durable queue in a sample.
        // One that was not waited for can reach the server after the same account
        // signed in again, and takes its new row away: it is put back.
        final Runnable answered = () -> {
            if (over[0]) {
                signedIn();
            }
            once.run();
        };
        Api.account().unregisterPush(device, Net.to(gone -> answered.run(),
                (status, message) -> answered.run()));
    }
    // end::fieldline-push-register[]

    /// Whether this build can be sent notifications at all.
    public static boolean available() {
        if (AppConfig.PUSH_APP_KEY.length() == 0 || CN.isSimulator()) {
            return false;
        }
        String platform = CN.getPlatformName();
        return "and".equals(platform) || "ios".equals(platform);
    }

    private static PushDeviceDto device() {
        if (subscription == null) {
            return null;
        }
        return new PushDeviceDto(subscription.getTransportId(), subscription.getToken(),
                CN.getPlatformName());
    }

    // tag::fieldline-push-listener[]
    /// Called on the event thread. A message is about the plan: the app opens
    /// the day it changed, which reads the jobs from the server. The
    /// message's own words are for the notification shade, not for the app.
    private static final class Listener implements PushListener {
        @Override
        public void onRegistration(PushSubscription registered) {
            subscription = registered;
            signedIn();
        }

        @Override
        public void onMessage(PushMessage message) {
            // A change to the plan: the day that changed, which the home
            // screen reloads. It hears the same over the live channel when
            // it is open.
            Object run = message.getData().get("run");
            if (run != null && Session.user() != null) {
                Nav.showToday();
            }
        }

        @Override
        public void onError(PushError error) {
            // Nothing to tell the user: the app works without notifications,
            // and asks again the next time it comes to the foreground.
            System.out.println("Push registration failed: " + error.getCode() + " "
                    + error.getMessage());
        }
    }
    // end::fieldline-push-listener[]
}
