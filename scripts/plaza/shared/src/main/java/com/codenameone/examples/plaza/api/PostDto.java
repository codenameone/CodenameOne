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
import java.util.List;

/// A post's body: what it says and who said it. The parts that change -- how many
/// reacted, how many answered -- are in [CountsDto], so this stays the same and a
/// CDN can keep it.
///
/// `state` is `live`, `hidden` (by moderation) or `deleted`; a post that is not live
/// comes back with its text, link and media emptied, and the app leaves it out.
/// `createdAt` is milliseconds since the epoch.
@Mapped
public record PostDto(
        String id,
        String type,
        String author,
        String authorName,
        String authorAvatar,
        long createdAt,
        String title,
        String text,
        String link,
        List<String> tags,
        List<MediaDto> media,
        String group,
        String repostOf,
        String visibility,
        String state) {
}
