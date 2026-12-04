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
package com.codename1.impl.ios;

/// The natives behind the device-services, permission, Apple Pay and AirPlay
/// platform classes. They live apart from IOSNative because that class is past
/// the size SpotBugs analyses; the C side is in IOSNative.m under this class's
/// name.
class IOSFeatureNative {
    native boolean isHapticsSupported();
    native void hapticFeedback(int type);
    native void setStatusBarStyleNative(int style);
    native void setStatusBarHiddenNative(boolean hidden);
    native int permissionStatus(int kind);
    native void requestPermissionNative(int kind);
    native boolean canPromptPermission(int kind);
    native boolean isAirPlaySupported();
    native boolean showAirPlayPicker();
    native boolean isApplePayAvailable(String networks);
    native void requestApplePay(String merchantId, String countryCode, String currencyCode, String label, String amount, String networks);
    native void completeApplePay(boolean success);
    native float getScreenBrightness();
    native void setScreenBrightness(float level);
    native int getBatteryLevel();
    native int getBatteryState();
    native boolean isLowPowerMode();
    native void saveToPhotoLibrary(String path, boolean video, int requestId);
}
