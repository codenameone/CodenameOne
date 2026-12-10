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
        assertEquals(".mov", IOSImplementation.mediaFileSuffix("video/quicktime"));
        assertEquals(".mov", IOSImplementation.mediaFileSuffix("audio/quicktime"));
        assertEquals(".mp4", IOSImplementation.mediaFileSuffix("video/mp4"));
        assertEquals(".mp3", IOSImplementation.mediaFileSuffix("audio/mpeg"));
        assertEquals(".m4a", IOSImplementation.mediaFileSuffix("audio/mp4"));
        assertEquals(".wav", IOSImplementation.mediaFileSuffix("audio/wav"));
        assertEquals(".aiff", IOSImplementation.mediaFileSuffix("audio/aiff"));
        assertEquals(".mov", IOSImplementation.mediaFileSuffix("VIDEO/QuickTime"));
    }

    @Test
    public void unknownTypesKeepTheBytePath() {
        assertNull(IOSImplementation.mediaFileSuffix(null));
        assertNull(IOSImplementation.mediaFileSuffix("video/webm"));
    }
}
