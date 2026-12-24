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
