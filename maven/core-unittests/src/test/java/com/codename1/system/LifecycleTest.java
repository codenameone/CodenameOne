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
package com.codename1.system;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.CN;
import com.codename1.ui.Form;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class LifecycleTest extends UITestBase {

    static class Recording extends Lifecycle {
        final List<String> log = new ArrayList<String>();
        Form resumedWith;

        @Override
        public void runApp() {
            log.add("runApp");
            new Form("Main").show();
        }

        @Override
        protected void onResume(Form current) {
            log.add("onResume");
            resumedWith = current;
            super.onResume(current);
        }

        @Override
        protected void onReady(boolean firstLaunch) {
            log.add("onReady(" + firstLaunch + ")");
        }
    }

    @FormTest
    void onReadyRunsAfterStartReturnsOnFirstLaunchAndResume() {
        Recording app = new Recording();
        app.start();
        app.log.add("start returned");
        flushSerialCalls();
        assertEquals("[runApp, start returned, onReady(true)]", app.log.toString());

        Form main = CN.getCurrentForm();
        app.stop();
        app.log.clear();
        app.start();
        app.log.add("start returned");
        flushSerialCalls();
        assertEquals("[onResume, start returned, onReady(false)]", app.log.toString());
        assertSame(main, app.resumedWith);
    }
}
