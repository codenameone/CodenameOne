/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.impl.office;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// LibreOffice's `__Annotation__` comment-range bookmarks are not reported as a lost bookmark;
/// a bookmark a person named still is.
class PackagePassthroughAnnotationBookmarkTest {
    private static Map<String, String> named(String n) {
        Map<String, String> m = new HashMap<String, String>();
        m.put("text:name", n);
        return m;
    }

    @Test
    void onlyCommentRangeBookmarksAreExcused() {
        assertTrue(PackagePassthrough.annotationBookmark("text:bookmark-start",
                named("__Annotation__53_2798858032____1")));
        assertTrue(PackagePassthrough.annotationBookmark("text:bookmark",
                named("__Annotation__27_2798858032____1")));
        assertFalse(PackagePassthrough.annotationBookmark("text:bookmark-start", named("_GoBack")));
        assertFalse(PackagePassthrough.annotationBookmark("text:reference-mark",
                named("__Annotation__1")));
    }
}
