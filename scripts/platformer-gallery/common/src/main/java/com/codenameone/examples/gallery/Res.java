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
package com.codenameone.examples.gallery;

import com.codename1.io.Log;
import com.codename1.io.Util;
import com.codename1.ui.CN;
import com.codename1.ui.Image;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/// Reads the bundled files: images by name, text, and raw bytes.
///
/// Every read goes through `CN.getResourceAsStream`, never
/// `Class.getResourceAsStream`, which on ParparVM (iOS) does not see the
/// application's bundled files.
public final class Res {
    private static final Map<String, Image> IMAGES = new HashMap<String, Image>();

    private Res() {
    }

    /// An image from `/<name>.png`, cached; null when there is none.
    public static Image image(String name) {
        if (IMAGES.containsKey(name)) {
            return IMAGES.get(name);
        }
        Image img = null;
        byte[] b = bytes("/" + name + ".png");
        if (b != null) {
            img = Image.createImage(b, 0, b.length);
        }
        IMAGES.put(name, img);
        return img;
    }

    /// A bundled file's text, or null.
    public static String text(String path) {
        byte[] b = bytes(path);
        if (b == null) {
            return null;
        }
        try {
            return new String(b, "UTF-8");
        } catch (IOException e) {
            return null;
        }
    }

    /// A bundled file's bytes, or null.
    public static byte[] bytes(String path) {
        InputStream in = CN.getResourceAsStream(path);
        if (in == null) {
            Log.p("Gallery: no resource " + path);
            return null;
        }
        try {
            return Util.readInputStream(in);
        } catch (IOException e) {
            Log.e(e);
            return null;
        } finally {
            Util.cleanup(in);
        }
    }
}
