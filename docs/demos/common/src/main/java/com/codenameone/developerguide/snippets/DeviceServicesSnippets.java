package com.codenameone.developerguide.snippets;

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
}
