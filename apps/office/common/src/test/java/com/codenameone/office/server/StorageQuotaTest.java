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
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.util.OnComplete;
import com.codenameone.office.UserInput;
import com.codenameone.office.api.DocumentApi;
import com.codenameone.office.api.StorageApi;
import com.codenameone.office.api.StoragePlanDto;
import com.codenameone.office.commands.Trouble;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A full storage account: the server's 413 body is read, a refused save is kept on the
/// device and the guide says so, and the storage page names the payer.
@CodenameOneTest
public class StorageQuotaTest {
    private static final long MB = 1024L * 1024L;

    @org.junit.jupiter.api.BeforeAll
    public static void theme() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
    }

    @org.junit.jupiter.api.AfterAll
    public static void restore() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.restoreMode();
    }

    @Test
    public void theQuotaBodyIsReadIntoAModel() {
        StorageFull f = StorageFull.parse("{\"error\":\"quota\",\"message\":\"Your storage is full\","
                + "\"accountKind\":\"group\",\"accountId\":\"g1\",\"accountName\":\"Design team\",\"plan\":\"Team\","
                + "\"usedBytes\":104000000,\"quotaBytes\":104857600,\"requestedBytes\":2000000,\"canUpgrade\":false}");
        assertNotNull(f);
        assertEquals("group", f.getAccountKind());
        assertEquals("Design team", f.getAccountName());
        assertEquals("Team", f.getPlan());
        assertEquals(104000000L, f.getUsedBytes());
        assertEquals(104857600L, f.getQuotaBytes());
        assertEquals(2000000L, f.getRequestedBytes());
        assertFalse(f.canUpgrade());
        assertNull(StorageFull.parse("The document is larger than the server accepts"), "plain text is not quota");
        assertNull(StorageFull.parse("{\"error\":\"blob\",\"message\":\"too big\"}"));
        assertNull(StorageFull.fromPlan(new StoragePlanDto("user", "u", "u", "free", 10 * MB, 100 * MB, 0, true),
                MB), "room left: the 413 was something else");
        assertNotNull(StorageFull.fromPlan(new StoragePlanDto("user", "u", "u", "free", 99 * MB, 100 * MB, 0, true),
                2 * MB));
        assertNull(StorageFull.fromPlan(new StoragePlanDto("org", "o", "Acme", "Org", 99 * MB, -1, 0, false),
                2 * MB), "unlimited is never full");
    }

    @Test
    public void aRefusedSaveIsKeptOnTheDeviceAndTheGuideSaysSo() throws Exception {
        final String id = "quota-doc-" + System.nanoTime();
        final byte[] data = "the edit that must not be lost".getBytes("UTF-8");
        DocumentApi api = (DocumentApi) Proxy.newProxyInstance(DocumentApi.class.getClassLoader(),
                new Class<?>[]{DocumentApi.class}, (proxy, m, args) -> {
                    if (args != null && args.length > 0 && args[args.length - 1] instanceof OnComplete) {
                        // a save finds the account full; anything else (the trash) succeeds
                        @SuppressWarnings("unchecked")
                        OnComplete<Response<Object>> done = (OnComplete<Response<Object>>) args[args.length - 1];
                        done.completed(TestResponses.of("save".equals(m.getName()) ? 413 : 200, (Object) null));
                    }
                    return null;
                });
        final ServerStorageProvider p = new ServerStorageProvider(api);
        // a proxy, so the fake keeps compiling as the contract grows
        p.storageApi((StorageApi) Proxy.newProxyInstance(StorageApi.class.getClassLoader(),
                new Class<?>[]{StorageApi.class}, (proxy, m, args) -> {
                    if ("storage".equals(m.getName())) {
                        @SuppressWarnings("unchecked")
                        OnComplete<Response<StoragePlanDto>> done = (OnComplete<Response<StoragePlanDto>>) args[0];
                        done.completed(TestResponses.of(200, new StoragePlanDto("user", "free:ann", "ann@x.test",
                                "free", 100 * MB, 100 * MB, 0, true)));
                    }
                    return null;
                }));
        final Throwable[] thrown = new Throwable[1];
        UserInput.onEdt(() -> {
            try {
                p.save(id, "Plan", data);
            } catch (Throwable t) {
                thrown[0] = t;
            }
        });
        assertTrue(thrown[0] instanceof StorageFullException, "refused as full, not as a plain error: " + thrown[0]);
        StorageFullException full = (StorageFullException) thrown[0];
        assertEquals(id, full.getKeptAs());
        assertTrue(p.isPendingForSpace(id), "the edit is kept on this device");
        final byte[][] loaded = new byte[1][];
        UserInput.onEdt(() -> {
            try {
                loaded[0] = p.load(id);
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
        assertArrayEquals(data, loaded[0], "opening it opens the kept edit");

        StoragePage.resetGuide();
        UserInput.onEdt(() -> Trouble.show("Cannot save", full));
        Form f = CN.getCurrentForm();
        assertEquals(StoragePage.FULL_TITLE, f.getTitle());
        assertEquals("Your storage is full", ((Label) find(f, "full.title")).getText());
        assertEquals(StorageText.usage(100 * MB, 100 * MB),
                ((SpanLabel) find(f, "full.used")).getText());
        assertEquals("Your free storage", ((SpanLabel) find(f, "full.payer")).getText());
        assertEquals(StorageText.KEPT, ((SpanLabel) find(f, "full.kept")).getText());
        assertNotNull(find(f, "full.getMore"));
        assertNotNull(find(f, "full.freeUp"));
        assertNull(find(f, "full.ask"), "this person can get more, so nobody needs asking");
        UserInput.onEdt(() -> {
            try {
                p.delete(id);
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
        assertFalse(p.isPendingForSpace(id));
    }

    // The refusal's body names the account that pays, which for a shared document is not
    // this person's: here a team, while this person's own plan has room. Read from the body
    // it is a full team; read from the person's plan it was "not full" and a bare error.
    @Test
    public void theRefusalsBodyNamesTheAccountThatPays() throws Exception {
        final String body = "{\"error\":\"quota\",\"message\":\"Your organization's storage is full\","
                + "\"accountKind\":\"group\",\"accountId\":\"g1\",\"accountName\":\"Design team\","
                + "\"plan\":\"Team\",\"usedBytes\":900,\"quotaBytes\":1000,\"requestedBytes\":400,"
                + "\"canUpgrade\":false}";
        DocumentApi api = (DocumentApi) Proxy.newProxyInstance(DocumentApi.class.getClassLoader(),
                new Class<?>[]{DocumentApi.class}, (proxy, m, args) -> {
                    if (args != null && args.length > 0 && args[args.length - 1] instanceof OnComplete) {
                        // the generated client hands an error's body over as the response data
                        @SuppressWarnings("unchecked")
                        OnComplete<Response<Object>> done = (OnComplete<Response<Object>>) args[args.length - 1];
                        done.completed("save".equals(m.getName()) ? TestResponses.of(413, (Object) body)
                                : TestResponses.of(200, (Object) null));
                    }
                    return null;
                });
        final ServerStorageProvider p = new ServerStorageProvider(api);
        p.storageApi((StorageApi) Proxy.newProxyInstance(StorageApi.class.getClassLoader(),
                new Class<?>[]{StorageApi.class}, (proxy, m, args) -> {
                    if ("storage".equals(m.getName())) {
                        @SuppressWarnings("unchecked")
                        OnComplete<Response<StoragePlanDto>> done = (OnComplete<Response<StoragePlanDto>>) args[0];
                        done.completed(TestResponses.of(200, new StoragePlanDto("user", "free:ann", "ann@x.test",
                                "free", 0, 100 * MB, 0, true)));
                    }
                    return null;
                }));
        final String id = "team-doc-" + System.nanoTime();
        final Throwable[] thrown = new Throwable[1];
        UserInput.onEdt(() -> {
            try {
                p.save(id, "Shared", "an edit".getBytes("UTF-8"));
            } catch (Throwable t) {
                thrown[0] = t;
            }
        });
        assertTrue(thrown[0] instanceof StorageFullException, "refused as full: " + thrown[0]);
        StorageFull full = ((StorageFullException) thrown[0]).getFull();
        assertEquals("Design team", full.getAccountName());
        assertEquals(StorageText.GROUP, full.getAccountKind());
        assertEquals(900, full.getUsedBytes());
        assertEquals(400, full.getRequestedBytes());
        assertFalse(full.canUpgrade());
        UserInput.onEdt(() -> {
            try {
                p.delete(id);
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
    }

    // found on the phone: "Your storage is full" and "0 bytes of 1000 bytes used" for one file
    // larger than the whole plan, and a "Free up space" that could not help
    @Test
    public void aFileLargerThanThePlanIsSaidToBeAndFreeingSpaceIsNotOffered() {
        UserInput.onEdt(() -> {
            Form f = StoragePage.full(new StorageFull("user", "ann@x.test", "free", 0, 1000, 1500, true), true);
            assertEquals("This file is too large for your storage", ((Label) find(f, "full.title")).getText());
            assertEquals("This file is " + AdminDashboard.bytes(1500) + ", more than the "
                    + AdminDashboard.bytes(1000) + " your plan holds in all.",
                    ((SpanLabel) find(f, "full.need")).getText());
            assertNotNull(find(f, "full.getMore"));
            assertNull(find(f, "full.freeUp"), "no amount of freed space fits it");

            Form g = StoragePage.full(new StorageFull("user", "ann@x.test", "free", 900, 1000, 300, true), true);
            assertEquals("Your storage is full", ((Label) find(g, "full.title")).getText());
            assertEquals("Saving this needs " + AdminDashboard.bytes(300) + " more; "
                    + AdminDashboard.bytes(100) + " is left.", ((SpanLabel) find(g, "full.need")).getText());
            assertNotNull(find(g, "full.freeUp"));
        });
    }

    // found on the phone: "0 bytes of 1000 bytes u" -- the usage, in large type, ran off the
    // screen mid-word
    @Test
    public void aLongUsageWrapsInsideItsCard() {
        final int[] w = new int[2];
        UserInput.onEdt(() -> {
            Form f = StoragePage.full(new StorageFull("user", "ann@x.test", "free", 999L * 1024 * MB,
                    1000L * 1024 * MB, 0, true), true);
            Component used = find(f, "full.used");
            // measured in a column narrower than any phone, whatever the test display is
            used.getParent().removeComponent(used);
            Container narrow = new Container(com.codename1.ui.layouts.BoxLayout.y());
            narrow.add(used);
            narrow.setWidth(170);
            narrow.setHeight(2000);
            narrow.layoutContainer();
            if (used instanceof Container) {
                ((Container) used).layoutContainer();
            }
            Component text = used instanceof Container && ((Container) used).getComponentCount() > 0
                    ? ((Container) used).getComponentAt(0) : used;
            w[0] = used.getWidth();
            w[1] = text.getPreferredW();
        });
        assertTrue(w[0] > 0 && w[1] <= w[0], "its text fits the width it was given: " + w[1] + " > " + w[0]);
    }

    @Test
    public void theStoragePageNamesUsageAndPayer() throws Exception {
        final Form[] f = new Form[3];
        UserInput.onEdt(() -> {
            f[0] = StoragePage.build(new StoragePlanDto("user", "free:ann", "ann@x.test", "free", 12 * MB, 100 * MB,
                    0, true));
            f[1] = StoragePage.build(new StoragePlanDto("group", "g1", "Design team", "Team 50 GB", 3 * MB,
                    50L * 1024 * MB, 0, false));
            f[2] = StoragePage.build(new StoragePlanDto("org", "acme", "Acme", "Enterprise", 7 * MB, -1, 0, false));
        });
        assertEquals(StorageText.usage(12 * MB, 100 * MB), ((SpanLabel) find(f[0], "storage.used")).getText());
        assertTrue(((SpanLabel) find(f[0], "storage.used")).getText().endsWith(" used"));
        assertTrue(((SpanLabel) find(f[0], "storage.used")).getText().contains(" of "));
        assertEquals("Your free storage", ((Label) find(f[0], "storage.payer")).getText());
        assertNotNull(find(f[0], "storage.getMore"));
        assertNull(find(f[0], "storage.ask"));

        assertEquals("Paid by Design team", ((Label) find(f[1], "storage.payer")).getText());
        assertEquals("Plan: Team 50 GB", ((SpanLabel) find(f[1], "storage.plan")).getText());
        assertNull(find(f[1], "storage.getMore"), "only someone who may upgrade is offered it");
        assertEquals("Ask your team lead or administrator for more space.",
                ((SpanLabel) find(f[1], "storage.ask")).getText());

        assertTrue(((SpanLabel) find(f[2], "storage.used")).getText().endsWith("unlimited"));
        assertEquals("Paid by Acme", ((Label) find(f[2], "storage.payer")).getText());
        // unlimited: nobody to ask for more, and nothing to get
        assertNull(find(f[2], "storage.ask"));
        assertNull(find(f[2], "storage.getMore"));
    }

    @Test
    public void theUpgradePageLeadsSomewhereFromEveryRow() throws Exception {
        final Form[] f = new Form[2];
        UserInput.onEdt(() -> {
            f[0] = StoragePage.upgrade("user");
            f[1] = StoragePage.connectPlaceholder();
        });
        assertNotNull(find(f[0], "upgrade.connect"));
        assertNotNull(find(f[0], "upgrade.contact"));
        assertNotNull(find(f[0], "upgrade.freeUp"));
        String providers = ((SpanLabel) find(f[1], "connect.providers")).getText();
        for (String s : new String[]{"Cloudflare R2", "Backblaze B2", "Wasabi", "Linode/Akamai", "AWS S3", "MinIO",
            "Azure", "Google Cloud"}) {
            assertTrue(providers.contains(s), s);
        }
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
}
