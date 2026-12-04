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
package com.codename1.impl;

/// Holds the platform objects of the device service, desktop integration,
/// platform pay and casting APIs. A port passes its own subclass of any of
/// them, and `null` for those it does not support.
public final class FeaturePlatforms {
    private final DeviceServicesPlatform deviceServices;
    private final DesktopIntegrationPlatform desktopIntegration;
    private final PayPlatform pay;
    private final CastPlatform cast;

    /// Creates the holder; a `null` argument selects that feature's
    /// unsupported default.
    public FeaturePlatforms(DeviceServicesPlatform deviceServices, DesktopIntegrationPlatform desktopIntegration,
            PayPlatform pay, CastPlatform cast) {
        this.deviceServices = deviceServices != null ? deviceServices : new DeviceServicesPlatform();
        this.desktopIntegration = desktopIntegration != null ? desktopIntegration : new DesktopIntegrationPlatform();
        this.pay = pay != null ? pay : new PayPlatform();
        this.cast = cast != null ? cast : new CastPlatform();
    }

    /// Haptics, system bars, brightness, battery, media library,
    /// picture-in-picture, dynamic colors and permissions.
    public DeviceServicesPlatform getDeviceServices() {
        return deviceServices;
    }

    /// System tray, global hotkeys and desktop notifications.
    public DesktopIntegrationPlatform getDesktopIntegration() {
        return desktopIntegration;
    }

    /// Apple Pay.
    public PayPlatform getPay() {
        return pay;
    }

    /// Media casting.
    public CastPlatform getCast() {
        return cast;
    }
}
