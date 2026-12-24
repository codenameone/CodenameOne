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
package com.codenameone.office.server;

import com.codename1.components.SpanLabel;
import com.codename1.io.rest.Response;
import com.codename1.io.rest.TestResponses;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.util.OnComplete;
import com.codenameone.office.UserInput;
import com.codenameone.office.api.AdminApi;
import com.codenameone.office.api.AdminUserDto;
import com.codenameone.office.api.ServerHealthDto;
import com.codenameone.office.api.StorageAccountDto;
import com.codenameone.office.api.StorageDefaultsDto;
import com.codenameone.office.api.StorageUsageDto;
import com.codenameone.office.api.UserUsageDto;
import com.codenameone.office.ui.CloudOnboarding;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The Administration dashboard: figures read the way a person says them, every card
/// has a guided empty state, account actions go through `AdminApi` and redraw the row,
/// and the dashboard and the cloud onboarding render in light and dark.
@CodenameOneTest
public class AdminDashboardTest {
    private static final ServerHealthDto HEALTH = new ServerHealthDto("1.4.2", 3 * 86400L + 4 * 3600L,
            "PostgreSQL", true, 3, 10, 0, 5, 42, 2, 1, 318);

    @org.junit.jupiter.api.BeforeAll
    public static void theme() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
    }

    @org.junit.jupiter.api.AfterAll
    public static void restore() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.restoreMode();
    }

    @Test
    public void figuresReadAsAPersonSaysThem() {
        assertEquals("0 bytes", AdminDashboard.bytes(0));
        assertEquals("1 byte", AdminDashboard.bytes(1));
        assertEquals("1.5 KB", AdminDashboard.bytes(1536));
        assertEquals("2.0 GB", AdminDashboard.bytes(2L * 1024 * 1024 * 1024));
        assertEquals("3 days 4 hours", AdminDashboard.uptime(3 * 86400L + 4 * 3600L + 59));
        assertEquals("1 hour 1 minute", AdminDashboard.uptime(3660));
        assertEquals("under a minute", AdminDashboard.uptime(5));
        assertTrue(AdminDashboard.summary(HEALTH).startsWith("Everything is running normally. Version 1.4.2"));
        assertTrue(AdminDashboard.summary(new ServerHealthDto("1", 1, "SQLite", false, 0, 1, 0, 0, 0, 0, 0, 0))
                .contains("cannot read its database"));
        assertTrue(AdminDashboard.summary(new ServerHealthDto("1", 1, "SQLite", true, 4, 4, 7, 0, 1, 1, 0, 0))
                .contains("7 requests are waiting"));
        assertEquals("Disabled - 1 document, 10 bytes",
                AdminDashboard.describe(new AdminUserDto("a@x.test", false, true, 1, 10)));
    }

    @Test
    public void healthShowsFourFigures() {
        Container c = AdminDashboard.health(HEALTH);
        assertEquals("3 days 4 hours", text(c, "Figure-Uptime"));
        assertEquals("42", text(c, "Figure-People"));
        assertEquals("318", text(c, "Figure-Documents"));
        assertEquals("5", text(c, "Figure-Connections"));
    }

    @Test
    public void storageSumsTheLongTailAndExplainsAnEmptyServer() {
        List<UserUsageDto> owners = new ArrayList<UserUsageDto>();
        for (int i = 0; i < 9; i++) {
            owners.add(new UserUsageDto("u" + i + "@x.test", 1, 1000 - i));
        }
        Container c = AdminDashboard.storage(new StorageUsageDto(8964, 9, owners));
        assertNotNull(find(c, "Share-u0@x.test"));
        assertNull(find(c, "Share-u6@x.test"));
        assertNotNull(find(c, "Share-3 more people"));
        AdminDashboard.Bar first = bar(find(c, "Share-u0@x.test"));
        assertTrue(first.fraction() > 0.1f && first.fraction() < 0.12f, String.valueOf(first.fraction()));
        Container empty = AdminDashboard.storage(new StorageUsageDto(0, 0, Collections.<UserUsageDto>emptyList()));
        assertTrue(((SpanLabel) find(empty, "StorageEmpty")).getText().contains("Invite people"));
    }

    @Test
    public void accountActionsGoThroughTheApiAndRedrawTheRow() throws Exception {
        final FakeAdmin api = new FakeAdmin();
        final Container[] c = new Container[1];
        UserInput.onEdt(() -> {
            c[0] = AdminDashboard.users(api.people, "", api);
            Form f = new Form("Admin", BoxLayout.y());
            f.add(c[0]);
            f.show();
        });
        UserInput.onEdt(() -> press((Button) find(c[0], "Disable-bob@x.test")));
        assertEquals("bob@x.test", api.updated.name());
        assertTrue(!api.updated.enabled());
        assertNotNull(find(c[0], "Enable-bob@x.test"), "the row redraws with the new state");
        UserInput.onEdt(() -> press((Button) find(c[0], "Role-carol@x.test")));
        assertTrue(api.updated.admin());
        AdminDashboard.fill((Container) find(c[0], "UserRows"), Collections.<AdminUserDto>emptyList(), "zed",
                api);
        assertTrue(((SpanLabel) find(c[0], "UsersEmpty")).getText().contains("No account matches \"zed\""));
    }

    @Test
    public void storagePlansGoThroughTheRightEndpoints() throws Exception {
        final FakeAdmin api = new FakeAdmin();
        final Container[] c = new Container[1];
        final long mb = 1024L * 1024L;
        UserInput.onEdt(() -> {
            c[0] = AdminDashboard.plans(Arrays.asList(new StorageAccountDto("a1", "group", "design", "Design team",
                    "Team 50 GB", 50L * 1024 * mb, 0, "hosted", 3 * mb)), 100 * mb, api);
            Form f = new Form("Admin", BoxLayout.y());
            f.add(c[0]);
            f.show();
        });
        assertEquals("100", ((com.codename1.ui.TextField) find(c[0], "FreeDefault")).getText());
        assertNotNull(find(c[0], "Plan-design"), "the account is listed");
        UserInput.onEdt(() -> press((Button) find(c[0], "Revoke-design")));
        assertTrue(api.calls.contains("revoke:design"), String.valueOf(api.calls));
        assertTrue(api.calls.contains("accounts"), "the list is read again after a change");
        UserInput.onEdt(() -> {
            ((com.codename1.ui.TextField) find(c[0], "FreeDefault")).setText("200");
            press((Button) find(c[0], "SaveFreeDefault"));
        });
        assertTrue(api.calls.contains("defaults:" + 200 * mb), String.valueOf(api.calls));
        UserInput.onEdt(() -> {
            press((Button) find(c[0], "GrantGroup"));
            ((com.codename1.ui.TextField) find(c[0], "GrantOwner")).setText("sales");
            ((com.codename1.ui.TextField) find(c[0], "GrantQuota")).setText("10");
            ((com.codename1.ui.TextField) find(c[0], "GrantLabel")).setText("Sales 10 GB");
            ((com.codename1.ui.TextField) find(c[0], "GrantUntil")).setText("2027-03-01");
            press((Button) find(c[0], "GrantSave"));
        });
        assertNotNull(api.granted);
        assertEquals("group", api.granted.ownerKind());
        assertEquals("sales", api.granted.ownerId());
        assertEquals(10L * 1024 * mb, api.granted.quotaBytes());
        assertEquals("Sales 10 GB", api.granted.plan());
        assertTrue(api.granted.paidUntil() > 0);
        UserInput.onEdt(() -> press((Button) find(c[0], "Recount")));
        assertTrue(api.calls.contains("recount"));
        assertTrue(((Label) find(c[0], "RecountNote")).getText().startsWith("Usage recounted"));
    }

    @Test
    public void lightAndDarkScreenshots() throws Exception {
        for (final boolean dark : new boolean[] {false, true}) {
            final FakeAdmin api = new FakeAdmin();
            UserInput.onEdt(() -> {
                com.codenameone.office.ui.Appearance.setMode(dark ? com.codenameone.office.ui.Appearance.DARK
                        : com.codenameone.office.ui.Appearance.LIGHT);
                Form f = new Form("Administration", BoxLayout.y());
                f.getContentPane().setScrollableY(true);
                Container dash = new Container(BoxLayout.y());
                f.add(dash);
                AdminDashboard.load(dash, api);
                f.show();
            });
            settle();
            shot("admin-dashboard-" + (dark ? "dark" : "light"));
            UserInput.onEdt(() -> {
                Form f = new Form("Where your documents live", BoxLayout.y());
                f.getContentPane().setScrollableY(true);
                f.add(CloudOnboarding.panel(null));
                f.show();
            });
            settle();
            settle();
            shot("cloud-onboarding-" + (dark ? "dark" : "light"));
        }
    }

    private static void settle() throws Exception {
        for (int pass = 0; pass < 5; pass++) {
            Thread.sleep(100);
            UserInput.onEdt(() -> Display.getInstance().getCurrent().revalidate());
        }
    }

    private static void press(Button b) {
        b.pressed();
        b.released();
    }

    private static AdminDashboard.Bar bar(Component c) {
        if (c instanceof AdminDashboard.Bar) {
            return (AdminDashboard.Bar) c;
        }
        if (c instanceof Container) {
            for (Component k : (Container) c) {
                AdminDashboard.Bar b = bar(k);
                if (b != null) {
                    return b;
                }
            }
        }
        return null;
    }

    private static String text(Container c, String name) {
        return ((Label) find(c, name)).getText();
    }

    private static Component find(Container c, String name) {
        for (Component k : c) {
            if (name.equals(k.getName())) {
                return k;
            }
            if (k instanceof Container) {
                Component f = find((Container) k, name);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    private static void shot(String name) throws Exception {
        String dir = System.getProperty("journey.out");
        if (dir == null) {
            return;
        }
        final int w = Display.getInstance().getDisplayWidth();
        final int h = Display.getInstance().getDisplayHeight();
        final int[][] px = new int[1][];
        UserInput.onEdt(() -> {
            Form f = Display.getInstance().getCurrent();
            Image img = Image.createImage(w, h, 0xff000000);
            f.paintComponent(img.getGraphics(), true);
            px[0] = img.getRGB();
        });
        java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(w, h,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, w, h, px[0], 0, w);
        javax.imageio.ImageIO.write(b, "png", new java.io.File(dir, name + ".png"));
    }

    /// Answers at once, as a server would, and records the last update.
    static final class FakeAdmin implements AdminApi {
        final List<AdminUserDto> people = new ArrayList<AdminUserDto>(Arrays.asList(
                new AdminUserDto("alice@x.test", true, true, 12, 4200000L),
                new AdminUserDto("bob@x.test", true, false, 30, 18500000L),
                new AdminUserDto("carol@x.test", true, false, 4, 920000L),
                new AdminUserDto("dan@x.test", false, false, 0, 0L)));
        AdminUserDto updated;
        final List<String> calls = new ArrayList<String>();
        StorageAccountDto granted;

        @Override
        public void health(OnComplete<Response<ServerHealthDto>> callback) {
            callback.completed(TestResponses.of(200, HEALTH));
        }

        @Override
        public void storage(OnComplete<Response<StorageUsageDto>> callback) {
            List<UserUsageDto> u = new ArrayList<UserUsageDto>();
            u.add(new UserUsageDto("bob@x.test", 30, 18500000L));
            u.add(new UserUsageDto("alice@x.test", 12, 4200000L));
            u.add(new UserUsageDto("carol@x.test", 4, 920000L));
            callback.completed(TestResponses.of(200, new StorageUsageDto(23620000L, 46, u)));
        }

        @Override
        public void storageAccounts(OnComplete<Response<List<StorageAccountDto>>> callback) {
            calls.add("accounts");
            callback.completed(TestResponses.of(200, (List<StorageAccountDto>) new ArrayList<StorageAccountDto>()));
        }

        @Override
        public void grantStorage(StorageAccountDto account, OnComplete<Response<StorageAccountDto>> callback) {
            calls.add("grant");
            granted = account;
            callback.completed(TestResponses.of(200, account));
        }

        @Override
        public void revokeStorage(StorageAccountDto account,
                OnComplete<Response<List<StorageAccountDto>>> callback) {
            calls.add("revoke:" + account.ownerId());
            callback.completed(TestResponses.of(200, (List<StorageAccountDto>) new ArrayList<StorageAccountDto>()));
        }

        @Override
        public void storageDefaults(StorageDefaultsDto defaults, OnComplete<Response<StorageDefaultsDto>> callback) {
            calls.add("defaults:" + defaults.freeQuotaBytes());
            callback.completed(TestResponses.of(200, defaults));
        }

        @Override
        public void recountStorage(OnComplete<Response<StorageUsageDto>> callback) {
            calls.add("recount");
            storage(callback);
        }

        @Override
        public void users(String q, OnComplete<Response<List<AdminUserDto>>> callback) {
            callback.completed(TestResponses.of(200, (List<AdminUserDto>) people));
        }

        @Override
        public void update(AdminUserDto user, OnComplete<Response<AdminUserDto>> callback) {
            updated = user;
            callback.completed(TestResponses.of(200, user));
        }
    }
}
