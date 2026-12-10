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
package com.codenameone.examples.plaza.api;

import com.codename1.annotations.Mapped;

/// One kind of post, and which parts it has. A field that is off is neither
/// offered by the composer nor accepted by the server.
///
/// `images` is how many may be attached, 0 for none. `requireMedia` refuses a post
/// of this type without an image or a video, as a pin board does. `staffOnly` lets
/// only moderators and admins post it -- an announcement.
@Mapped
public record PostTypeDto(
        String id,
        String name,
        String icon,
        boolean title,
        boolean text,
        int textMax,
        int images,
        boolean video,
        boolean link,
        boolean tags,
        boolean requireMedia,
        boolean staffOnly) {
}
