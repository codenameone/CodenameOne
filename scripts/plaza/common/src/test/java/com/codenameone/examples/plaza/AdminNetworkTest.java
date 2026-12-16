/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.plaza;

import java.util.Map;

/// An admin composing the network in the designer: start from the Forum
/// preset, publish it, and see the version the server answered with.
public class AdminNetworkTest extends E2e {
    @Override
    protected boolean run() throws Exception {
        onEdt(() -> AppConfig.setMode("admin"));
        signIn(ADMIN, "Admin");
        click("network");
        waitForForm("Network");
        click("preset-forum");
        waitForForm("Confirm");
        click("confirm");
        waitForForm("Network");
        reveal("publish");
        shot("admin-network");
        click("publish");
        until(() -> text("published").startsWith("Published version"), 20000,
                "the published version to be shown");

        // What the server holds is what the label says.
        Actor reader = Actor.signIn(MEMBER);
        Map<String, Object> network = reader.get("/api/network");
        assertEqual("forum", Actor.text(network, "preset"), "the preset that was published");
        Object version = network.get("version");
        assertTrue(version instanceof Number, "the network has a version");
        assertEqual("Published version " + ((Number) version).longValue(), text("published"),
                "the version label");
        return true;
    }
}
