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
package com.codenameone.office.edit;

import com.codename1.presentation.Presentation;
import com.codename1.presentation.SlideShow;

/// The show `Presenting` puts on screen: a `SlideShow` whose keys go first to the
/// presentation, for the keys Keynote gives a show beyond moving through it -- a slide
/// number and Return to jump, B and W for a black or white screen, `?` for the key help.
final class PresentShow extends SlideShow {
    /// What a key does before the show's own handling: true when it was used.
    interface Keys {
        boolean key(int keyCode);
    }

    private Keys keys;

    PresentShow(Presentation p) {
        super(p);
    }

    void setKeys(Keys k) {
        keys = k;
    }

    @Override
    public void keyReleased(int keyCode) {
        if (keys != null && keys.key(keyCode)) {
            return;
        }
        super.keyReleased(keyCode);
    }
}
