package com.codename1.ui;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;

import static org.junit.jupiter.api.Assertions.assertFalse;

/// A platform without a default-handler API answers "unsupported", "not the default" and
/// "request not made", and asking never throws.
class DefaultHandlerTest extends UITestBase {

    @FormTest
    void unsupportedPlatformAnswersNo() {
        Display d = Display.getInstance();
        assertFalse(d.isDefaultHandlerSupported());
        assertFalse(CN.isDefaultHandlerSupported());
        assertFalse(d.isDefaultHandler("public.plain-text"));
        assertFalse(CN.isDefaultHandler("org.openxmlformats.wordprocessingml.document"));
        assertFalse(d.setDefaultHandler(new String[] {"public.plain-text"}));
        assertFalse(CN.setDefaultHandler(new String[] {"public.html"}));
        assertFalse(d.isDefaultHandler(null));
        assertFalse(d.setDefaultHandler(null));
        assertFalse(d.setDefaultHandler(new String[0]));
    }
}
