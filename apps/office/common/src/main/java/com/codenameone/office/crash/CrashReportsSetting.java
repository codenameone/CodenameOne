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
package com.codenameone.office.crash;

import com.codename1.crash.CrashProtection;
import com.codename1.settings.BooleanSetting;

/// Settings, Privacy: "Send crash reports"; its description says who receives them. The
/// title is short because a settings title is one line, and the longer one was cut off on a
/// phone. Off by default. It reads and
/// writes `CrashProtection`'s own switch, so there is one source of truth and turning it on
/// sends what was stored meanwhile. Choosing here counts as the person's answer: the
/// banner is not offered again.
public final class CrashReportsSetting extends BooleanSetting {
    /// The row.
    public CrashReportsSetting() {
        super(CrashReports.ENABLED_KEY, "Send crash reports", false);
        setDescription("Sent to Codename One when something goes wrong: the stack trace, app and "
                + "system versions and platform. Never document content.");
    }

    @Override
    public boolean get() {
        return CrashProtection.isEnabled();
    }

    @Override
    public void set(boolean value) {
        CrashReports.choose(value);
    }

    // Restore default settings: uploads off, applied now; the person's answer is kept
    @Override
    public void reset() {
        CrashProtection.setEnabled(false);
    }
}
