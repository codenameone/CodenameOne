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
package com.codenameone.office.api;

import com.codename1.annotations.Mapped;

/// The organization's privacy policy, enforced by the server.
///
/// `preset` is `school`, `business` or `custom`; a preset other than custom
/// fixes every other field. `studentGroup` names the group whose members are
/// students (an account with the `STUDENT` role is one too). AI levels are
/// `off`, `local` (on the device only), `server` (the organization's model) and
/// `cloud` (a third-party service). `dlp` is `off`, `warn` or `block`.
/// `student` is filled in for the caller and ignored on an update.
@Mapped
public record PrivacyDto(String preset, String studentGroup, boolean studentPublicLinks,
        String studentAi, String staffAi, boolean studentExport, boolean studentPrint,
        boolean watermark, String dlp, boolean minimalProfile, boolean classOnlyNearby,
        boolean staffViewSubmissions, boolean student) {
}
