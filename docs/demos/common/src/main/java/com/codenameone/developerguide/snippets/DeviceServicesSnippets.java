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
package com.codenameone.developerguide.snippets;

import com.codename1.components.ToastBar;
import com.codename1.io.BackgroundTransfer;
import com.codename1.io.FileSystemStorage;
import com.codename1.media.Cast;
import com.codename1.media.GoogleCast;
import com.codename1.media.MediaLibrary;
import com.codename1.media.PictureInPicture;
import com.codename1.payment.PlatformPay;
import com.codename1.system.AppUpdates;
import com.codename1.util.SuccessCallback;
import com.codename1.io.Log;
import com.codename1.system.Battery;
import com.codename1.system.Permissions;
import com.codename1.system.ScreenBrightness;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.FontImage;
import com.codename1.ui.Haptics;
import com.codename1.ui.Label;
import com.codename1.ui.SystemBars;
import com.codename1.ui.plaf.DynamicColors;

public class DeviceServicesSnippets {

    public void haptics() {
        // tag::haptics[]
        Button save = new Button("Save");
        save.addActionListener(e -> {
            Haptics.impact(Haptics.MEDIUM);
            // ... save the document ...
            Haptics.notification(Haptics.SUCCESS);
        });
        // end::haptics[]
    }

    public void systemBars() {
        // tag::system-bars[]
        SystemBars.setStatusBarStyle(SystemBars.STYLE_LIGHT_CONTENT);
        SystemBars.setStatusBarColor(0xff1a237e);
        SystemBars.setNavigationBarColor(0xff1a237e, true);
        // end::system-bars[]
    }

    public void brightness() {
        // tag::brightness[]
        // A boarding pass screen: full brightness, and the screen stays on
        ScreenBrightness.set(1f);
        ScreenBrightness.setKeepScreenOn(true);

        // Later, when the user leaves the screen
        ScreenBrightness.reset();
        ScreenBrightness.setKeepScreenOn(false);
        // end::brightness[]
    }

    public void battery() {
        // tag::battery[]
        if (Battery.isLowPowerMode() || Battery.getLevel() < 15) {
            Log.p("Skipping the background sync to save power");
        }
        Battery.addListener((level, state, lowPower) ->
                Log.p("Battery " + level + "%, charging "
                        + (state == Battery.STATE_CHARGING)));
        // end::battery[]
    }

    public void dynamicColors() {
        // tag::dynamic-colors[]
        int accent = DynamicColors.getColor(DynamicColors.ACCENT, 0x3f51b5);
        Label title = new Label("Welcome");
        title.getAllStyles().setFgColor(accent);
        // end::dynamic-colors[]
    }

    public void permissions() {
        // tag::permissions[]
        int status = Permissions.check(Permissions.CAMERA);
        if (status != Permissions.GRANTED) {
            status = Permissions.request(Permissions.CAMERA,
                    "The camera scans the receipt");
        }
        if (status == Permissions.DENIED_PERMANENTLY) {
            Log.p("Ask the user to enable the camera in Settings");
        }
        // end::permissions[]
    }

    public void mediaLibrary() {
        // tag::media-library[]
        String photo = FileSystemStorage.getInstance().getAppHomePath() + "receipt.jpg";
        MediaLibrary.saveImage(photo, "Receipts", new SuccessCallback<Boolean>() {
            public void onSucess(Boolean saved) {
                Log.p(saved ? "Saved to Photos" : "Could not save");
            }
        });
        // end::media-library[]
    }

    public void appUpdates() {
        // tag::app-updates[]
        AppUpdates.check(new SuccessCallback<AppUpdates.UpdateInfo>() {
            public void onSucess(AppUpdates.UpdateInfo info) {
                if (info.isUpdateAvailable()) {
                    // false: a flexible update that downloads in the background
                    AppUpdates.startUpdate(false);
                }
            }
        });
        // end::app-updates[]
    }

    public void appUpdatesEnforce() {
        // tag::app-updates-enforce[]
        // In start(), after showing the first form: prompts for a recommended
        // update and blocks the app on a required one.
        AppUpdates.enforce();
        // end::app-updates-enforce[]
    }

    public void appUpdatesWeb() {
        // tag::app-updates-web[]
        // In start(): a new version that was ready before is announced after start() returns.
        CN.addMessageListener(evt -> {
            if ("cn1-update-ready".equals(evt.getMessage())) {
                ToastBar.showMessage("A new version is ready. Tap here to load it.",
                        FontImage.MATERIAL_SYSTEM_UPDATE, 20000,
                        tap -> AppUpdates.startUpdate(true));
            }
        });
        // end::app-updates-web[]
    }

    public void appUpdatesLevel() {
        // tag::app-updates-level[]
        AppUpdates.check(new SuccessCallback<AppUpdates.UpdateInfo>() {
            public void onSucess(AppUpdates.UpdateInfo info) {
                if (info.getLevel() == AppUpdates.LEVEL_AVAILABLE) {
                    // show a quiet "update" badge that calls AppUpdates.openStore()
                }
            }
        });
        // end::app-updates-level[]
    }

    public void backgroundTransfer() {
        // tag::background-transfer[]
        String dest = FileSystemStorage.getInstance().getAppHomePath() + "episode.mp3";
        BackgroundTransfer.download("https://example.com/episode.mp3", dest,
                new BackgroundTransfer.Listener() {
            public void onProgress(BackgroundTransfer.Transfer t, long done, long total) {
                Log.p("Downloaded " + done + " of " + total);
            }

            public void onComplete(BackgroundTransfer.Transfer t, boolean success, int status) {
                Log.p("Finished: " + success + ", HTTP " + status);
            }
        });
        // end::background-transfer[]
    }

    public void pictureInPicture() {
        // tag::picture-in-picture[]
        if (PictureInPicture.isSupported()) {
            PictureInPicture.addListener(new SuccessCallback<Boolean>() {
                public void onSucess(Boolean active) {
                    Log.p("Hide the player controls: " + active);
                }
            });
            PictureInPicture.enter(16, 9);
        }
        // end::picture-in-picture[]
    }

    public void hapticPattern() {
        // tag::haptic-pattern[]
        // Wait 0 ms, buzz 40 ms, pause 80 ms, buzz 120 ms.
        Haptics.pattern(new long[] {0, 40, 80, 120});
        // end::haptic-pattern[]
    }

    public void platformPay() {
        // tag::platform-pay[]
        PlatformPay.Request req = new PlatformPay.Request("Coffee", "4.50", "USD", "US");
        req.setMerchantId("merchant.com.example.shop");
        req.setGateway("stripe", "pk_test_123");
        if (PlatformPay.isSupported()) {
            PlatformPay.requestPayment(req, new SuccessCallback<PlatformPay.Result>() {
                public void onSucess(PlatformPay.Result r) {
                    if (r.getStatus() == PlatformPay.Result.SUCCESS) {
                        Log.p("Send to the server: " + r.getToken());
                        // When the server has charged the token, close the
                        // sheet with the outcome. Here it is assumed to work.
                        r.complete(true);
                    } else if (r.getStatus() == PlatformPay.Result.FAILED) {
                        Log.p("Payment failed: " + r.getError());
                    }
                }
            });
        }
        // end::platform-pay[]
    }

    public void cast() {
        // tag::cast[]
        Cast cast = GoogleCast.getInstance();
        if (!cast.isSupported()) {
            cast = Cast.getPlatform();
        }
        final Cast session = cast;
        session.addStateListener(new SuccessCallback<Integer>() {
            public void onSucess(Integer state) {
                if (state.intValue() == Cast.STATE_CONNECTED) {
                    session.load("https://example.com/movie.mp4", "video/mp4",
                            "Movie", "Trailer", null, 0);
                }
            }
        });
        session.showRoutePicker();
        // end::cast[]
    }
}
