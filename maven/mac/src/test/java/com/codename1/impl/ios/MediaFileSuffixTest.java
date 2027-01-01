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

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/// A clip streamed to the Apple ports is played from a file named for its type.
public class MediaFileSuffixTest {
    @Test
    public void suffixMatchesTheClipsType() {
        assertEquals(".mov", IOSMediaFiles.suffix("video/quicktime"));
        assertEquals(".mov", IOSMediaFiles.suffix("audio/quicktime"));
        assertEquals(".mp4", IOSMediaFiles.suffix("video/mp4"));
        assertEquals(".mp3", IOSMediaFiles.suffix("audio/mpeg"));
        assertEquals(".m4a", IOSMediaFiles.suffix("audio/mp4"));
        assertEquals(".wav", IOSMediaFiles.suffix("audio/wav"));
        assertEquals(".aiff", IOSMediaFiles.suffix("audio/aiff"));
        assertEquals(".mov", IOSMediaFiles.suffix("VIDEO/QuickTime"));
    }

    @Test
    public void unknownTypesKeepTheBytePath() {
        assertNull(IOSMediaFiles.suffix(null));
        assertNull(IOSMediaFiles.suffix("video/webm"));
    }
}
