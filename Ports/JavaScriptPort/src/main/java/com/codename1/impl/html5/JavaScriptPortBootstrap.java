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
package com.codename1.impl.html5;

import com.codename1.io.Log;
import com.codename1.system.Lifecycle;
import com.codename1.ui.Display;
import com.codename1.html5.js.JSBody;
import com.codename1.html5.js.browser.Window;
import com.codename1.html5.js.dom.Event;

public final class JavaScriptPortBootstrap implements Runnable {
    public static final String APP_CLASS_PROPERTY = JavaScriptBootstrapCoordinator.APP_CLASS_PROPERTY;
    private final Lifecycle lifecycle;

    public JavaScriptPortBootstrap(Lifecycle lifecycle) {
        this.lifecycle = lifecycle;
    }

    public static void bootstrap(Lifecycle lifecycle) {
        com.codename1.impl.ImplementationFactory.setInstance(new com.codename1.impl.ImplementationFactory());
        JavaScriptPortBootstrap bootstrap = new JavaScriptPortBootstrap(lifecycle);
        Display.init(bootstrap);
        bootstrap.run();
    }

    public static Lifecycle createLifecycle(String className) {
        return JavaScriptBootstrapCoordinator.createLifecycle(className);
    }

    @JSBody(params = {}, script = "window.cn1Initialized = true;")
    private static native void setInitialized();

    @JSBody(params = {}, script = "window.cn1Started = true;")
    private static native void setStarted();

    // The @JSBody body runs against the raw worker-side argument. In the
    // ParparVM JS port a Java ``String`` arrives as a wrapped object
    // ({__class:"java_lang_String", cn1_..._value: char[]}), not a native
    // JS string — calling ``url.indexOf`` directly throws
    // ``TypeError: url.indexOf is not a function`` and bubbles up through
    // ``proxifyUrl`` → ``ImplementationFactory.proxifyURL`` whenever the
    // app loads any image off the theme. Coerce to a native string up
    // front (mirrors the pattern already in place for the
    // ``measureAscent`` / ``measureDescent`` @JSBody helpers).
    @JSBody(params = {"url"}, script = "var s = String(url == null ? '' : url); var l = window.location; var base=l.protocol+'//'+l.hostname+(l.port?':':'')+l.port; return s.indexOf(base)===0;")
    private static native boolean urlIsSameDomain(String url);

    public static String proxifyUrl(Display display, String url) {
        String doNotProxyList = display.getProperty("javascript.noProxyForDomains", "");
        boolean useProxyForSameDomain = "true".equals(display.getProperty("javascript.useProxyForSameDomain", "false"));
        String proxyURL = ((JSOImplementations.WindowExt)Window.current()).getCn1CORSProxyURL();
        proxyURL = display.getProperty("javascript.proxy.url", proxyURL);
        return JavaScriptRuntimeFacade.proxifyUrl(url, doNotProxyList, useProxyForSameDomain, urlIsSameDomain(url), proxyURL, new JavaScriptRuntimeFacade.UrlEncoder() {
            @Override
            public String encode(String value) {
                return Window.encodeURIComponent(value);
            }
        });
    }

    @Override
    public void run() {
        try {
            HTML5Implementation.setMainClass(lifecycle);
            dispatchEvent("beforecn1init", 201);
            lifecycle.init(this);
            setInitialized();
            dispatchEvent("aftercn1init", 202);
            dispatchEvent("beforecn1start", 203);
            lifecycle.start();
            setStarted();
            dispatchEvent("aftercn1start", 204);
        } catch (Throwable t) {
            Log.e(t);
        }
    }

    private static void dispatchEvent(String type, int code) {
        Event evt = HTML5Implementation.createCustomEvent(type, "", code);
        Window.current().dispatchEvent(evt);
    }
}
