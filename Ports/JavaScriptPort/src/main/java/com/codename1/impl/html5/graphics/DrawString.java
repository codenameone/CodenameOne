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

package com.codename1.impl.html5.graphics;

import com.codename1.impl.html5.HTML5Graphics;
import com.codename1.impl.html5.HTML5Implementation;
import com.codename1.impl.html5.HTML5Implementation.NativeFont;
import com.codename1.html5.js.canvas.CanvasRenderingContext2D;

public class DrawString implements ExecutableOp {
    final String str;
    final int color, x, y, alpha;
    final NativeFont font;
    final boolean rtl;
    
    public DrawString(String str, int x, int y, int color, int alpha, NativeFont font){
        this.str=str;
        this.x=x;
        this.y=y;
        this.color=color;
        this.alpha=alpha;
        if (font == null) {
            font = (NativeFont)HTML5Implementation.getInstance().getDefaultFont();
        }
        this.font=font;
        this.rtl=HTML5Implementation.readsRightToLeft(str);
    }
    @Override
    public void execute(CanvasRenderingContext2D context) {
        context.save();
        // Material icon fonts are drawn from the top: they are often rotated, and the measured
        // baseline does not suit their glyphs (https://github.com/codenameone/CodenameOne/issues/2631).
        // Everything else is drawn on its baseline at y + fontAscent(), the ascent getAscent()
        // reports, so drawStringBaseline and baseline alignment land where the glyphs are, and
        // at the height a DOM-promoted run of the same string sits (see NativeFont.fontAscent).
        boolean material = font.getCSS().contains("Material");
        context.setTextBaseline(material ? "top" : "alphabetic");
        context.setFillStyle(HTML5Graphics.color(color));
        context.setFont(font.getCSS());
        context.setGlobalAlpha(((double)alpha)/255.0);
        if (rtl) {
            context.setDirection("rtl");
            // The default, "start", would put the right edge of the text at x.
            context.setTextAlign("left");
        }
        if (material) {
            context.fillText(str, x, y);
        } else {
            context.fillText(str, x, y + font.fontAscent());
        }
        context.restore();
    }

    @Override
    public String getDescription() {
        return "DrawString";
    }
    
    
}
