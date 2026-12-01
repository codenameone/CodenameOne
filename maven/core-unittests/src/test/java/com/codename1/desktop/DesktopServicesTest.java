package com.codename1.desktop;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.notifications.LocalNotification;
import com.codename1.ui.Image;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;

import static org.junit.jupiter.api.Assertions.*;

class DesktopServicesTest extends UITestBase {

    @FormTest
    void unsupportedByDefault() {
        assertFalse(SystemTray.isSupported());
        assertFalse(GlobalHotkeys.isSupported());
        assertFalse(GlobalHotkeys.isGlobal());
        assertFalse(DesktopNotifications.isSupported());
        assertNull(DesktopNotifications.show("a", "t", "b"));
        assertEquals(-1, GlobalHotkeys.register('k', GlobalHotkeys.MOD_CTRL, new Counter()));
    }

    @FormTest
    void trayKeepsStateAndDispatches() {
        SystemTray.clearMenu();
        Image icon = Image.createImage(16, 16, 0xff0000ff);
        SystemTray.show(icon, "tip");
        assertTrue(SystemTray.isShowing());
        assertEquals("tip", SystemTray.getTooltip());
        Counter open = new Counter();
        Counter quit = new Counter();
        SystemTray.addMenuItem("Open", open);
        SystemTray.addMenuItem("Quit", quit);
        assertEquals(2, SystemTray.getMenuItemCount());
        SystemTray.fireMenuItem(1);
        SystemTray.fireMenuItem(5);
        assertEquals(0, open.count);
        assertEquals(1, quit.count);
        Counter click = new Counter();
        SystemTray.addClickListener(click);
        SystemTray.fireClicked();
        assertEquals(1, click.count);
        SystemTray.removeClickListener(click);
        SystemTray.fireClicked();
        assertEquals(1, click.count);
        SystemTray.hide();
        assertFalse(SystemTray.isShowing());
        SystemTray.clearMenu();
        assertEquals(0, SystemTray.getMenuItemCount());
        assertThrows(IllegalArgumentException.class, () -> SystemTray.show(null, "x"));
    }

    @FormTest
    void hotkeyValidation() {
        assertEquals('K', GlobalHotkeys.normalizeKey('k'));
        assertEquals('7', GlobalHotkeys.normalizeKey('7'));
        assertEquals(-1, GlobalHotkeys.normalizeKey('#'));
        assertThrows(IllegalArgumentException.class, () -> GlobalHotkeys.register('k', 0, new Counter()));
        assertThrows(IllegalArgumentException.class,
                () -> GlobalHotkeys.register('#', GlobalHotkeys.MOD_ALT, new Counter()));
        GlobalHotkeys.fireHotkey(12345);
    }

    @FormTest
    void notificationIsBuiltFromArguments() {
        LocalNotification n = DesktopNotifications.create("id1", "Title", null);
        assertEquals("id1", n.getId());
        assertEquals("Title", n.getAlertTitle());
        assertEquals("", n.getAlertBody());
        assertThrows(IllegalArgumentException.class, () -> DesktopNotifications.create("", "t", "b"));
    }

    private static final class Counter implements ActionListener {
        int count;

        @Override
        public void actionPerformed(ActionEvent evt) {
            count++;
        }
    }
}
