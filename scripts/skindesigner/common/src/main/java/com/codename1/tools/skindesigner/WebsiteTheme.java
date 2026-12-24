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
package com.codename1.tools.skindesigner;

import com.codename1.system.NativeInterface;

/**
 * What the embedded Skin Designer shares with the website page around it: the
 * theme that page is in, and the moment the app is ready to be seen. The theme
 * falls back to the OS {@code prefers-color-scheme}.
 *
 * <p>On the JavaScript port the translated application runs inside a Web Worker
 * with no access to {@code window.location} or {@code window.matchMedia}, so the
 * theme can only be read by a native interface whose JavaScript implementation
 * runs on the main-thread front end. The worker calls this synchronously and
 * receives the resolved value back. On every other platform the implementation
 * reports unsupported, and the caller falls back to {@code Display.isDarkMode()}.
 */
public interface WebsiteTheme extends NativeInterface {
    /**
     * @return {@code "dark"}, {@code "light"}, or {@code ""} when unknown.
     */
    String currentTheme();

    /** Tells the page around the app that the first form is painted. */
    void notifyUiReady();
}
