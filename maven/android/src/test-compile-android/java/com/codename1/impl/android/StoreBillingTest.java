/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.impl.android;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/// Which store's billing an install picks. Every case here is a purchase that
/// would otherwise go to a store that cannot take it: Play's billing offered
/// to an AppGallery install, or another store's offered to a Play install.
class StoreBillingTest {

    @Test
    void channelsMapToTheirStores() {
        assertEquals(StoreBilling.AMAZON, StoreBilling.storeOfChannel("amazon"));
        assertEquals(StoreBilling.HUAWEI, StoreBilling.storeOfChannel(" HUAWEI "));
        assertEquals(StoreBilling.SAMSUNG, StoreBilling.storeOfChannel("galaxy"));
        assertEquals(StoreBilling.ONESTORE, StoreBilling.storeOfChannel("onestore"));
        assertEquals(StoreBilling.RUSTORE, StoreBilling.storeOfChannel("rustore"));
        assertEquals(StoreBilling.PLAY, StoreBilling.storeOfChannel("google"));
    }

    @Test
    void channelsWithoutBillingAreNotAStore() {
        // A variant for a store Codename One cannot bill through says nothing about
        // billing; the installer decides, and then Play.
        assertNull(StoreBilling.storeOfChannel("xiaomi"));
        assertNull(StoreBilling.storeOfChannel("none"));
        assertNull(StoreBilling.storeOfChannel(null));
    }

    @Test
    void installersMapToTheirStores() {
        assertEquals(StoreBilling.PLAY, StoreBilling.storeOfInstaller("com.android.vending"));
        assertEquals(StoreBilling.AMAZON, StoreBilling.storeOfInstaller("com.amazon.venezia"));
        assertEquals(StoreBilling.HUAWEI, StoreBilling.storeOfInstaller("com.huawei.appmarket"));
        assertEquals(StoreBilling.SAMSUNG, StoreBilling.storeOfInstaller("com.sec.android.app.samsungapps"));
        assertEquals(StoreBilling.ONESTORE, StoreBilling.storeOfInstaller("com.skt.skaf.A000Z00040"));
        assertEquals(StoreBilling.RUSTORE, StoreBilling.storeOfInstaller("ru.vk.store"));
    }

    @Test
    void sideloadsAndUnknownInstallersAreNotAStore() {
        assertNull(StoreBilling.storeOfInstaller(null));
        assertNull(StoreBilling.storeOfInstaller("com.google.android.packageinstaller"));
        assertNull(StoreBilling.storeOfInstaller("com.xiaomi.market"));
    }
}
