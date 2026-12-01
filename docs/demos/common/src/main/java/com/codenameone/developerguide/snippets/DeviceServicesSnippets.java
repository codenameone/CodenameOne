package com.codenameone.developerguide.snippets;

import com.codename1.io.BackgroundTransfer;
import com.codename1.io.FileSystemStorage;
import com.codename1.media.MediaLibrary;
import com.codename1.media.PictureInPicture;
import com.codename1.system.AppUpdates;
import com.codename1.util.SuccessCallback;
import com.codename1.io.Log;
import com.codename1.system.Battery;
import com.codename1.system.Permissions;
import com.codename1.system.ScreenBrightness;
import com.codename1.ui.Button;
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
            PictureInPicture.setListener(new SuccessCallback<Boolean>() {
                public void onSucess(Boolean active) {
                    Log.p("Hide the player controls: " + active);
                }
            });
            PictureInPicture.enter(16, 9);
        }
        // end::picture-in-picture[]
    }
}
