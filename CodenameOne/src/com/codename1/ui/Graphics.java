/*
 * Copyright (c) 2008, 2010, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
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
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores
 * CA 94065 USA or visit www.oracle.com if you need additional information or
 * have any questions.
 */
package com.codename1.ui;

import com.codename1.impl.CodenameOneImplementation;
import com.codename1.io.Log;
import com.codename1.ui.geom.GeneralPath;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.geom.Shape;

/// Abstracts the underlying platform graphics context thus allowing us to achieve
/// portability across platforms. This abstaction simplifies
/// and unifies the Graphics implementations of various platforms.
///
/// A graphics instance should never be created by the developer and is always accessed
/// using either a paint callback or a mutable image. There is no supported  way to create this
/// object directly.
public final class Graphics {
    /// Rendering hint to indicate that the context should prefer to render
    /// primitives in a quick way, at the cost of quality, if there is an
    /// expensive operation.
    ///
    /// #### See also
    ///
    /// - #setRenderingHints(int)
    ///
    /// - #getRenderingHints()
    public static final int RENDERING_HINT_FAST = 1;
    private final CodenameOneImplementation impl;
    /// Flag that specifies that native peers are rendered "behind" the this
    /// graphics context.  The main difference is that drawPeerComponent() will
    /// call clearRect() for its bounds to "poke a hole" in the graphics context
    /// to see through to the native layer.
    boolean paintPeersBehind;
    private int xTranslate;
    private int yTranslate;
    private Transform translation;
    /// Last non-identity argument to setTransform(). When the impl has
    /// `isTranslationSupported() == false` (every active port today: iOS,
    /// Android, JavaSE, JavaScript), the matrix actually pushed to
    /// impl.setTransform is `T(xTranslate) * userTransform * T(-xTranslate)`,
    /// so the user-visible transform applies to local coordinates regardless
    /// of any prior g.translate(). getTransform() returns this original
    /// (un-conjugated) matrix.
    private Transform userTransform;
    private GeneralPath tmpClipShape;
    /// A buffer shape to use when we need to transform a shape
    private int color;
    private Paint paint;
    private Font current = Font.getDefaultFont();
    private Object nativeGraphics;
    /// Where a recording Graphics sends its drawing, or null for a native one.
    private VectorGraphicsTarget vector;
    /// The recording clip, `{x, y, w, h}` without translation.
    private int[] vClip;
    private int[] vClipStack;
    private int vClipDepth;
    private int vAlpha = 255;
    private boolean vAntiAliased;
    /// True for the graphics of a mutable image (`Image#getGraphics()`): nothing a port overlays
    /// on the screen, a native text editor above all, is in what it draws.
    boolean offscreenImage;
    private Object[] nativeGraphicsState;
    private float scaleX = 1;
    private float scaleY = 1;

    /// Constructing new graphics with a given javax.microedition.lcdui.Graphics
    ///
    /// #### Parameters
    ///
    /// - `g`: an implementation dependent native graphics instance
    Graphics(Object nativeGraphics) {
        setGraphics(nativeGraphics);
        impl = Display.impl;
    }

    /// Graphics that record into `target` instead of a native surface; see
    /// `VectorGraphicsTarget`. Only drawing that has a vector form is supported: images
    /// and transforms are not drawn.
    Graphics(VectorGraphicsTarget target, int width, int height) {
        impl = Display.impl;
        vector = target;
        vClip = new int[] {0, 0, width, height};
    }

    // ------------------------------------------------------------- vector recording

    private void vClipChanged() {
        vector.setClip(vClip[0], vClip[1], vClip[2], vClip[3]);
    }

    private int vColor() {
        return (vAlpha << 24) | color;
    }

    private void vFill(Shape s) {
        vector.fillShape(s, vColor());
    }

    private void vStroke(Shape s, Stroke stroke) {
        vector.strokeShape(s, stroke, vColor());
    }

    private static GeneralPath vRect(float x, float y, float w, float h) {
        GeneralPath p = new GeneralPath();
        p.moveTo(x, y);
        p.lineTo(x + w, y);
        p.lineTo(x + w, y + h);
        p.lineTo(x, y + h);
        p.closePath();
        return p;
    }

    private static GeneralPath vArc(int x, int y, int w, int h, int start, int sweep, boolean pie) {
        GeneralPath p = new GeneralPath();
        double a0 = Math.toRadians(start);
        double a1 = Math.toRadians(sweep);
        boolean full = sweep >= 360 || sweep <= -360;
        if (pie && !full) {
            p.moveTo(x + w / 2f, y + h / 2f);
            p.arc((double) x, y, w, h, a0, a1, true);
            p.closePath();
        } else {
            p.arc((double) x, y, w, h, a0, a1, false);
            if (full) {
                p.closePath();
            }
        }
        return p;
    }

    private Shape vTranslated(Shape shape) {
        if (xTranslate != 0 || yTranslate != 0) {
            GeneralPath p = new GeneralPath();
            p.setShape(shape, translation());
            return p;
        }
        return shape;
    }

    private void vPolygon(int[] xs, int[] ys, int n, boolean fill) {
        if (n < 2) {
            return;
        }
        GeneralPath p = new GeneralPath();
        p.moveTo(xs[0] + xTranslate, ys[0] + yTranslate);
        for (int i = 1; i < n; i++) {
            p.lineTo(xs[i] + xTranslate, ys[i] + yTranslate);
        }
        p.closePath();
        if (fill) {
            vFill(p);
        } else {
            vStroke(p, new Stroke(1, Stroke.CAP_BUTT, Stroke.JOIN_MITER, 4));
        }
    }

    // PMD thinks we need to override finalize. Ugh.
    @SuppressWarnings("PMD.MissingOverride")
    protected void finalize() {
        if (nativeGraphics != null) {
            impl.disposeGraphics(nativeGraphics);
        }
    }

    // a two color gradient as bands one device pixel wide or 64 bands, whichever is fewer
    private void vGradient(int c0, int c1, int x, int y, int w, int h, boolean horizontal) {
        int len = horizontal ? w : h;
        if (len <= 0) {
            return;
        }
        int bands = Math.min(64, len);
        int keep = color;
        for (int i = 0; i < bands; i++) {
            int a = i * len / bands;
            int b = (i + 1) * len / bands;
            float f = bands == 1 ? 0 : i / (float) (bands - 1);
            color = mix(c0, c1, f);
            if (horizontal) {
                vFill(vRect(xTranslate + x + a, yTranslate + y, b - a, h));
            } else {
                vFill(vRect(xTranslate + x, yTranslate + y + a, w, b - a));
            }
        }
        color = keep;
    }

    private static int mix(int c0, int c1, float f) {
        int r = (int) (((c0 >> 16) & 0xff) * (1 - f) + ((c1 >> 16) & 0xff) * f);
        int g = (int) (((c0 >> 8) & 0xff) * (1 - f) + ((c1 >> 8) & 0xff) * f);
        int b = (int) ((c0 & 0xff) * (1 - f) + (c1 & 0xff) * f);
        return (r << 16) | (g << 8) | b;
    }

    private Transform translation() {
        if (translation == null) {
            translation = Transform.makeTranslation(xTranslate, yTranslate);
        } else {
            translation.setTranslation(xTranslate, yTranslate);
        }
        return translation;
    }

    private GeneralPath tmpClipShape() {
        if (tmpClipShape == null) {
            tmpClipShape = new GeneralPath();
        }
        return tmpClipShape;
    }

    /// Returns the underlying native graphics object
    ///
    /// #### Returns
    ///
    /// the underlying native graphics object
    Object getGraphics() {
        return nativeGraphics;
    }

    /// Setting graphics with a given javax.microedition.lcdui.Graphics
    ///
    /// #### Parameters
    ///
    /// - `g`: a given javax.microedition.lcdui.Graphics
    void setGraphics(Object g) {
        this.nativeGraphics = g;
    }

    /// Translates the X/Y location for drawing on the underlying surface. Translation
    /// is incremental so the new value will be added to the current translation and
    /// in order to reset translation we have to invoke
    /// `translate(-getTranslateX(), -getTranslateY())`
    ///
    /// #### Parameters
    ///
    /// - `x`: the x coordinate
    ///
    /// - `y`: the y coordinate
    public void translate(int x, int y) {
        if (vector == null && impl.isTranslationSupported()) {
            impl.translate(nativeGraphics, x, y);
        } else {
            xTranslate += x;
            yTranslate += y;
            // The conjugation in setTransform() depends on the current
            // xTranslate/yTranslate. If the user accumulated more
            // translation after setting a non-identity transform,
            // re-conjugate so the impl-side matrix stays in sync.
            if (userTransform != null) {
                Transform composed = Transform.makeTranslation(xTranslate, yTranslate);
                composed.concatenate(userTransform);
                composed.translate(-xTranslate, -yTranslate);
                impl.setTransform(nativeGraphics, composed);
            }
        }
    }

    /// Returns the current x translate value
    ///
    /// #### Returns
    ///
    /// the current x translate value
    public int getTranslateX() {
        if (vector == null && impl.isTranslationSupported()) {
            return impl.getTranslateX(nativeGraphics);
        } else {
            return xTranslate;
        }
    }

    /// Returns the current y translate value
    ///
    /// #### Returns
    ///
    /// the current y translate value
    public int getTranslateY() {
        if (vector == null && impl.isTranslationSupported()) {
            return impl.getTranslateY(nativeGraphics);
        } else {
            return yTranslate;
        }
    }

    /// Returns the current color
    ///
    /// #### Returns
    ///
    /// the RGB graphics color
    public int getColor() {
        return color;
    }

    /// Sets the current rgb color while ignoring any potential alpha component within
    /// said color value.
    ///
    /// #### Parameters
    ///
    /// - `rgb`: the RGB value for the color.
    public void setColor(int rgb) {
        paint = null;
        color = 0xffffff & rgb;
        if (vector != null) {
            return;
        }
        impl.setColor(nativeGraphics, color);
    }

    /// Sets paint to be used for filling shapes.  This is only used for the `#fillShape(com.codename1.ui.geom.Shape)` method.
    ///
    /// #### Parameters
    ///
    /// - `paint`
    ///
    /// #### See also
    ///
    /// - LinearGradientPaint
    public void setColor(Paint paint) {
        this.paint = paint;
    }

    /// Gets the current `Paint` that is set to be used for filling shapes.
    ///
    /// #### Returns
    ///
    /// The paint that is to be used for filling shapes.
    ///
    /// #### See also
    ///
    /// - LinearGradientPaint
    public Paint getPaint() {
        return paint;
    }

    /// Sets the current rgb color while ignoring any potential alpha component within
    /// said color value.
    ///
    /// #### Parameters
    ///
    /// - `rgb`: the RGB value for the color.
    ///
    /// #### Returns
    ///
    /// The previous color value.
    ///
    public int setAndGetColor(int rgb) {
        int old = getColor();
        setColor(rgb);
        return old;
    }

    /// Returns the font used with the drawString method calls
    ///
    /// #### Returns
    ///
    /// the font used with the drawString method calls
    public Font getFont() {
        return current;
    }

    /// Sets the font to use with the drawString method calls
    ///
    /// #### Parameters
    ///
    /// - `font`: the font used with the drawString method calls
    public void setFont(Font font) {

        this.current = font;
        if (vector == null && !(font instanceof CustomFont)) {
            impl.setNativeFont(nativeGraphics, font.getNativeFont());
        }
    }

    /// Returns the x clipping position
    ///
    /// #### Returns
    ///
    /// the x clipping position
    public int getClipX() {
        if (vector != null) {
            return vClip[0] - xTranslate;
        }
        return impl.getClipX(nativeGraphics) - xTranslate;
    }

    /// Returns the clip as an x,y,w,h array
    ///
    /// #### Returns
    ///
    /// clip array copy
    public int[] getClip() {
        return new int[]{getClipX(), getClipY(), getClipWidth(), getClipHeight()};
    }

    /// Sets the clip from an array containing x, y, width, height value
    ///
    /// #### Parameters
    ///
    /// - `clip`: 4 element array
    public void setClip(int[] clip) {
        setClip(clip[0], clip[1], clip[2], clip[3]);
    }

    /// Clips the Graphics context to the Shape.
    ///
    /// This is not supported on all platforms and contexts currently.
    /// Use `#isShapeClipSupported` to check if the current
    /// context supports clipping shapes.
    ///
    /// ```java
    /// Image duke = null;
    /// try {
    ///     // duke.png is just the default Codename One icon copied into place
    ///     duke = Image.createImage("/duke.png");
    /// } catch(IOException err) {
    ///     Log.e(err);
    /// }
    /// final Image finalDuke = duke;
    ///
    /// Form hi = new Form("Shape Clip");
    ///
    /// // We create a 50 x 100 shape, this is arbitrary since we can scale it easily
    /// GeneralPath path = new GeneralPath();
    /// path.moveTo(20,0);
    /// path.lineTo(30, 0);
    /// path.lineTo(30, 100);
    /// path.lineTo(20, 100);
    /// path.lineTo(20, 15);
    /// path.lineTo(5, 40);
    /// path.lineTo(5, 25);
    /// path.lineTo(20,0);
    ///
    /// Stroke stroke = new Stroke(0.5f, Stroke.CAP_ROUND, Stroke.JOIN_ROUND, 4);
    /// hi.getContentPane().getUnselectedStyle().setBgPainter(new Painter() {
    ///     public void paint(Graphics g, Rectangle rect) {
    ///     g.setColor(0xff);
    ///     float widthRatio = ((float)rect.getWidth()) / 50f;
    ///     float heightRatio = ((float)rect.getHeight()) / 100f;
    ///     g.scale(widthRatio, heightRatio);
    ///     g.translate((int)(((float)rect.getX()) / widthRatio), (int)(((float)rect.getY()) / heightRatio));
    ///     g.setClip(path);
    ///     g.setAntiAliased(true);
    ///     g.drawImage(finalDuke, 0, 0, 50, 100);
    ///     g.setClip(path.getBounds());
    ///     g.drawShape(path, stroke);
    ///     g.translate(-(int)(((float)rect.getX()) / widthRatio), -(int)(((float)rect.getY()) / heightRatio));
    ///     g.resetAffine();
    ///     }
    /// });
    ///
    /// hi.show();
    /// ```
    ///
    /// #### Parameters
    ///
    /// - `shape`: The shape to clip.
    ///
    /// #### See also
    ///
    /// - #isShapeClipSupported
    public void setClip(Shape shape) {
        if (xTranslate != 0 || yTranslate != 0) {
            GeneralPath p = tmpClipShape();
            p.setShape(shape, translation());
            shape = p;
        }
        if (vector != null) {
            // a recording clips to rectangles: the shape's bounds
            Rectangle b = shape.getBounds();
            vClip[0] = b.getX();
            vClip[1] = b.getY();
            vClip[2] = b.getWidth();
            vClip[3] = b.getHeight();
            vClipChanged();
            return;
        }
        impl.setClip(nativeGraphics, shape);
    }

    /// Returns the y clipping position
    ///
    /// #### Returns
    ///
    /// the y clipping position
    public int getClipY() {
        if (vector != null) {
            return vClip[1] - yTranslate;
        }
        return impl.getClipY(nativeGraphics) - yTranslate;
    }

    /// Returns the clip width
    ///
    /// #### Returns
    ///
    /// the clip width
    public int getClipWidth() {
        if (vector != null) {
            return vClip[2];
        }
        return impl.getClipWidth(nativeGraphics);
    }

    /// Returns the clip height
    ///
    /// #### Returns
    ///
    /// the clip height
    public int getClipHeight() {
        if (vector != null) {
            return vClip[3];
        }
        return impl.getClipHeight(nativeGraphics);
    }

    /// Returns true if the given rectangle (in the current Graphics coordinate
    /// space, with the active translation applied) intersects the current clip
    /// rectangle, i.e. anything drawn into it would be at least partially
    /// visible.
    ///
    /// Use this to skip work for off-screen draws - typical case is a zoomed
    /// canvas where most images fall outside the visible window and should
    /// not be decoded or scaled.
    ///
    /// ```java
    /// if (g.isVisible(x, y, w, h)) {
    ///     g.drawImage(image, x, y, w, h);
    /// }
    /// ```
    ///
    /// When a non-identity affine transform is in effect (see [#setTransform]),
    /// the four corners of the rectangle are mapped through the current
    /// transform and the axis-aligned bounding box of the result is tested
    /// against the clip. This means a rotated/scaled rectangle is judged by
    /// where it actually lands on screen rather than by its untransformed
    /// coordinates. The integer translate ([#translate]) is intentionally not
    /// added here: [#getClipX]/[#getClipY] are already reported in the same
    /// untranslated coordinate space you pass to draw calls, so the translation
    /// cancels out.
    ///
    /// Note: shape-clipped graphics ([#setClip(Shape)]) fall back to the
    /// bounding rectangle of the clip, and perspective (3D) transforms are
    /// approximated by their 2D corner projection; this matches the precision
    /// actually used by the platform draw calls.
    ///
    /// #### Parameters
    ///
    /// - `x`: left edge of the rectangle
    ///
    /// - `y`: top edge of the rectangle
    ///
    /// - `w`: width of the rectangle
    ///
    /// - `h`: height of the rectangle
    ///
    /// #### Returns
    ///
    /// true if the rectangle intersects the current clip
    public boolean isVisible(int x, int y, int w, int h) {
        if (w <= 0 || h <= 0) {
            return false;
        }
        int cx = getClipX();
        int cy = getClipY();
        int cw = getClipWidth();
        int ch = getClipHeight();
        if (cw <= 0 || ch <= 0) {
            return false;
        }
        // If a non-trivial transform is in effect, map the rectangle's corners
        // through it and test the resulting bounding box. Only the matrix is
        // applied -- the integer translate cancels against getClipX/getClipY,
        // which already subtract it back out.
        if (isTransformSupported()) {
            Transform t = getTransform();
            if (t != null && !t.isIdentity()) {
                try {
                    float[] pts = new float[]{
                            x, y,
                            x + w, y,
                            x + w, y + h,
                            x, y + h
                    };
                    t.transformPoints(2, pts, 0, pts, 0, 4);
                    float minX = pts[0];
                    float maxX = pts[0];
                    float minY = pts[1];
                    float maxY = pts[1];
                    for (int i = 2; i < pts.length; i += 2) {
                        float px = pts[i];
                        float py = pts[i + 1];
                        if (px < minX) {
                            minX = px;
                        }
                        if (px > maxX) {
                            maxX = px;
                        }
                        if (py < minY) {
                            minY = py;
                        }
                        if (py > maxY) {
                            maxY = py;
                        }
                    }
                    return minX < cx + cw && minY < cy + ch && maxX > cx && maxY > cy;
                } catch (RuntimeException err) {
                    // Some ports throw when the transform isn't backed natively;
                    // fall back to the untransformed rectangle test below.
                    Log.e(err);
                }
            }
        }
        return x < cx + cw && y < cy + ch && x + w > cx && y + h > cy;
    }

    /// Clips the given rectangle by intersecting with the current clipping region, this
    /// method can thus only shrink the clipping region and never increase it.
    ///
    /// #### Parameters
    ///
    /// - `x`: the x coordinate of the rectangle to intersect the clip with
    ///
    /// - `y`: the y coordinate of the rectangle to intersect the clip with
    ///
    /// - `width`: the width of the rectangle to intersect the clip with
    ///
    /// - `height`: the height of the rectangle to intersect the clip with
    public void clipRect(int x, int y, int width, int height) {
        if (vector != null) {
            int x1 = Math.max(vClip[0], xTranslate + x);
            int y1 = Math.max(vClip[1], yTranslate + y);
            int x2 = Math.min(vClip[0] + vClip[2], xTranslate + x + width);
            int y2 = Math.min(vClip[1] + vClip[3], yTranslate + y + height);
            vClip[0] = x1;
            vClip[1] = y1;
            vClip[2] = Math.max(0, x2 - x1);
            vClip[3] = Math.max(0, y2 - y1);
            vClipChanged();
            return;
        }
        impl.clipRect(nativeGraphics, xTranslate + x, yTranslate + y, width, height);
    }

    /// Updates the clipping region to match the given region exactly
    ///
    /// #### Parameters
    ///
    /// - `x`: the x coordinate of the new clip rectangle.
    ///
    /// - `y`: the y coordinate of the new clip rectangle.
    ///
    /// - `width`: the width of the new clip rectangle.
    ///
    /// - `height`: the height of the new clip rectangle.
    public void setClip(int x, int y, int width, int height) {
        if (vector != null) {
            vClip[0] = xTranslate + x;
            vClip[1] = yTranslate + y;
            vClip[2] = width;
            vClip[3] = height;
            vClipChanged();
            return;
        }
        impl.setClip(nativeGraphics, xTranslate + x, yTranslate + y, width, height);
    }

    /// Pushes the current clip onto the clip stack.  It can later be restored
    /// using `#popClip`.
    public void pushClip() {
        if (vector != null) {
            if (vClipStack == null) {
                vClipStack = new int[16];
            } else if (vClipDepth + 4 > vClipStack.length) {
                int[] grown = new int[vClipStack.length * 2];
                System.arraycopy(vClipStack, 0, grown, 0, vClipStack.length);
                vClipStack = grown;
            }
            System.arraycopy(vClip, 0, vClipStack, vClipDepth, 4);
            vClipDepth += 4;
            return;
        }
        impl.pushClip(nativeGraphics);
    }

    /// Pops the top clip from the clip stack and sets it as the current clip.
    public void popClip() {
        if (vector != null) {
            if (vClipDepth > 0) {
                vClipDepth -= 4;
                System.arraycopy(vClipStack, vClipDepth, vClip, 0, 4);
                vClipChanged();
            }
            return;
        }
        impl.popClip(nativeGraphics);
    }

    /// Draws a line between the 2 X/Y coordinates
    ///
    /// #### Parameters
    ///
    /// - `x1`: first x position
    ///
    /// - `y1`: first y position
    ///
    /// - `x2`: second x position
    ///
    /// - `y2`: second y position
    public void drawLine(int x1, int y1, int x2, int y2) {
        if (vector != null) {
            // a one pixel line covers the pixels from the start to the end point; its
            // centre runs half a pixel in
            GeneralPath p = new GeneralPath();
            p.moveTo(xTranslate + x1 + 0.5f, yTranslate + y1 + 0.5f);
            p.lineTo(xTranslate + x2 + 0.5f, yTranslate + y2 + 0.5f);
            vStroke(p, new Stroke(1, Stroke.CAP_SQUARE, Stroke.JOIN_MITER, 4));
            return;
        }
        impl.drawLine(nativeGraphics, xTranslate + x1, yTranslate + y1, xTranslate + x2, yTranslate + y2);

    }

    /// Fills the rectangle from the given position according to the width/height
    /// minus 1 pixel according to the convention in Java.
    ///
    /// #### Parameters
    ///
    /// - `x`: the x coordinate of the rectangle to be filled.
    ///
    /// - `y`: the y coordinate of the rectangle to be filled.
    ///
    /// - `width`: the width of the rectangle to be filled.
    ///
    /// - `height`: the height of the rectangle to be filled.
    public void fillRect(int x, int y, int width, int height) {
        if (vector != null) {
            vFill(vRect(xTranslate + x, yTranslate + y, width, height));
            return;
        }
        impl.fillRect(nativeGraphics, xTranslate + x, yTranslate + y, width, height);
    }

    /// #### Deprecated
    ///
    /// this method should have been internals
    public void drawShadow(Image img, int x, int y, int offsetX, int offsetY, int blurRadius, int spreadRadius, int color, float opacity) {
        impl.drawShadow(nativeGraphics, img.getImage(), xTranslate + x, yTranslate + y, offsetX, offsetY, blurRadius, spreadRadius, color, opacity);
    }

    /// Clears rectangular area of the graphics context.  This will remove any color
    /// information that has already been drawn to the graphics context making it transparent.
    ///
    /// The difference between this method and say `int, int, int)` with alpha=0 is
    /// that fillRect() will just blend with the colors underneath (and thus `int, int, int)`
    /// with an alpha of 0 actually does nothing.
    ///
    /// NOTE: In contrast to other drawing methods, coordinates input here
    /// are absolute and will not be adjusted by the xTranslate and yTranslate values
    ///
    /// This method is designed to be used by `#drawPeerComponent(com.codename1.ui.PeerComponent)` only.
    ///
    /// #### Parameters
    ///
    /// - `x`: The x-coordinate of the box to clear.  In screen coordinates.
    ///
    /// - `y`: The y-coordinate of the box to clear.  In screen coordinates.
    ///
    /// - `width`: The width of the box to clear.
    ///
    /// - `height`: The height of the box to clear.
    public void clearRect(int x, int y, int width, int height) {
        clearRectImpl(xTranslate + x, yTranslate + y, width, height);
    }

    /// Clears rectangular area of the graphics context.  This will remove any color
    /// information that has already been drawn to the graphics context making it transparent.
    ///
    /// The difference between this method and say `int, int, int)` with alpha=0 is
    /// that fillRect() will just blend with the colors underneath (and thus `int, int, int)`
    /// with an alpha of 0 actually does nothing.
    ///
    /// NOTE: In contrast to other drawing methods, coordinates input here
    /// are absolute and will not be adjusted by the xTranslate and yTranslate values
    ///
    /// This method is designed to be used by `#drawPeerComponent(com.codename1.ui.PeerComponent)` only.
    ///
    /// #### Parameters
    ///
    /// - `x`: The x-coordinate of the box to clear.  In screen coordinates.
    ///
    /// - `y`: The y-coordinate of the box to clear.  In screen coordinates.
    ///
    /// - `width`: The width of the box to clear.
    ///
    /// - `height`: The height of the box to clear.
    private void clearRectImpl(int x, int y, int width, int height) {
        impl.clearRect(nativeGraphics, x, y, width, height);
    }

    /// Draws a rectangle in the given coordinates
    ///
    /// #### Parameters
    ///
    /// - `x`: the x coordinate of the rectangle to be drawn.
    ///
    /// - `y`: the y coordinate of the rectangle to be drawn.
    ///
    /// - `width`: the width of the rectangle to be drawn.
    ///
    /// - `height`: the height of the rectangle to be drawn.
    public void drawRect(int x, int y, int width, int height) {
        if (vector != null) {
            drawRect(x, y, width, height, 1);
            return;
        }
        impl.drawRect(nativeGraphics, xTranslate + x, yTranslate + y, width, height);
    }

    /// Draws a rectangle in the given coordinates with the given thickness
    ///
    /// #### Parameters
    ///
    /// - `x`: the x coordinate of the rectangle to be drawn.
    ///
    /// - `y`: the y coordinate of the rectangle to be drawn.
    ///
    /// - `width`: the width of the rectangle to be drawn.
    ///
    /// - `height`: the height of the rectangle to be drawn.
    ///
    /// - `thickness`: the thickness in pixels
    public void drawRect(int x, int y, int width, int height, int thickness) {
        if (vector != null) {
            float t = thickness / 2f;
            vStroke(vRect(xTranslate + x + t, yTranslate + y + t, width + 1 - 2 * t, height + 1 - 2 * t),
                    new Stroke(thickness, Stroke.CAP_BUTT, Stroke.JOIN_MITER, 4));
            return;
        }
        impl.drawRect(nativeGraphics, xTranslate + x, yTranslate + y, width, height, thickness);
    }

    /// Draws a rounded corner rectangle in the given coordinates with the arcWidth/height
    /// matching the last two arguments respectively.
    ///
    /// #### Parameters
    ///
    /// - `x`: the x coordinate of the rectangle to be drawn.
    ///
    /// - `y`: the y coordinate of the rectangle to be drawn.
    ///
    /// - `width`: the width of the rectangle to be drawn.
    ///
    /// - `height`: the height of the rectangle to be drawn.
    ///
    /// - `arcWidth`: the horizontal diameter of the arc at the four corners.
    ///
    /// - `arcHeight`: the vertical diameter of the arc at the four corners.
    public void drawRoundRect(int x, int y, int width, int height, int arcWidth, int arcHeight) {
        impl.drawRoundRect(nativeGraphics, xTranslate + x, yTranslate + y, width, height, arcWidth, arcHeight);
    }

    /// Makes the current color slightly lighter, this is useful for many visual effects
    ///
    /// #### Parameters
    ///
    /// - `factor`: the degree of lightening a color per channel a number from 1 to 255
    public void lighterColor(int factor) {
        int color = getColor();
        int r = color >> 16 & 0xff;
        int g = color >> 8 & 0xff;
        int b = color & 0xff;
        r = Math.min(0xff, r + factor);
        g = Math.min(0xff, g + factor);
        b = Math.min(0xff, b + factor);
        setColor(((r << 16) & 0xff0000) | ((g << 8) & 0xff00) | (b & 0xff));
    }

    /// Makes the current color slightly darker, this is useful for many visual effects
    ///
    /// #### Parameters
    ///
    /// - `factor`: the degree of lightening a color per channel a number from 1 to 255
    public void darkerColor(int factor) {
        int color = getColor();
        int r = color >> 16 & 0xff;
        int g = color >> 8 & 0xff;
        int b = color & 0xff;
        r = Math.max(0, r - factor);
        g = Math.max(0, g - factor);
        b = Math.max(0, b - factor);
        setColor(((r << 16) & 0xff0000) | ((g << 8) & 0xff00) | (b & 0xff));
    }

    /// Fills a rounded rectangle in the same way as drawRoundRect
    ///
    /// #### Parameters
    ///
    /// - `x`: the x coordinate of the rectangle to be filled.
    ///
    /// - `y`: the y coordinate of the rectangle to be filled.
    ///
    /// - `width`: the width of the rectangle to be filled.
    ///
    /// - `height`: the height of the rectangle to be filled.
    ///
    /// - `arcWidth`: the horizontal diameter of the arc at the four corners.
    ///
    /// - `arcHeight`: the vertical diameter of the arc at the four corners.
    ///
    /// #### See also
    ///
    /// - #drawRoundRect
    public void fillRoundRect(int x, int y, int width, int height, int arcWidth, int arcHeight) {
        if (vector != null) {
            float ax = Math.min(arcWidth, width) / 2f;
            float ay = Math.min(arcHeight, height) / 2f;
            float l = xTranslate + x;
            float t = yTranslate + y;
            float r = l + width;
            float b = t + height;
            float k = 0.5522848f;
            GeneralPath p = new GeneralPath();
            p.moveTo(l + ax, t);
            p.lineTo(r - ax, t);
            p.curveTo(r - ax + ax * k, t, r, t + ay - ay * k, r, t + ay);
            p.lineTo(r, b - ay);
            p.curveTo(r, b - ay + ay * k, r - ax + ax * k, b, r - ax, b);
            p.lineTo(l + ax, b);
            p.curveTo(l + ax - ax * k, b, l, b - ay + ay * k, l, b - ay);
            p.lineTo(l, t + ay);
            p.curveTo(l, t + ay - ay * k, l + ax - ax * k, t, l + ax, t);
            p.closePath();
            vFill(p);
            return;
        }
        impl.fillRoundRect(nativeGraphics, xTranslate + x, yTranslate + y, width, height, arcWidth, arcHeight);
    }

    /// Fills a circular or elliptical arc based on the given angles and bounding
    /// box. The resulting arc begins at startAngle and extends for arcAngle
    /// degrees. Usage:
    ///
    /// ```java
    /// Form hi = new Form("fillArc / drawArc", new BorderLayout());
    /// Container cmp = new Container();
    /// cmp.setPreferredSize(new Dimension(300, 300));
    /// Painter p = new Painter() {
    ///     public void paint(Graphics g, Rectangle rect) {
    ///         boolean antiAliased = g.isAntiAliased();
    ///         g.setAntiAliased(true);
    ///         int r = Math.min(rect.getWidth(), rect.getHeight()) / 2;
    ///         int x = rect.getX() + rect.getWidth() / 2 - r;
    ///         int y = rect.getY() + rect.getHeight() / 2 - r;
    ///         g.setColor(0x4488ff);
    ///         g.fillArc(x, y, 2 * r, 2 * r, 0, 360);
    ///         g.setColor(0xffffff);
    ///         g.drawArc(x, y, 2 * r - 1, 2 * r - 1, 0, 360);
    ///         g.setAntiAliased(antiAliased);
    ///     }
    /// };
    /// cmp.getAllStyles().setBgPainter(p);
    /// hi.add(BorderLayout.CENTER, cmp);
    /// hi.show();
    /// ```
    ///
    /// #### Parameters
    ///
    /// - `x`: the x coordinate of the upper-left corner of the arc to be filled.
    ///
    /// - `y`: the y coordinate of the upper-left corner of the arc to be filled.
    ///
    /// - `width`: the width of the arc to be filled, must be 1 or more.
    ///
    /// - `height`: the height of the arc to be filled, must be 1 or more.
    ///
    /// - `startAngle`: the beginning angle.
    ///
    /// - `arcAngle`: the angular extent of the arc, relative to the start angle.
    public void fillArc(int x, int y, int width, int height, int startAngle, int arcAngle) {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("Width & Height of fillAsrc must be greater than 0");
        }
        if (vector != null) {
            vFill(vArc(xTranslate + x, yTranslate + y, width, height, startAngle, arcAngle, true));
            return;
        }
        impl.fillArc(nativeGraphics, xTranslate + x, yTranslate + y, width, height, startAngle, arcAngle);
    }

    /// Draws a circular or elliptical arc based on the given angles and bounding
    /// box
    ///
    /// #### Parameters
    ///
    /// - `x`: the x coordinate of the upper-left corner of the arc to be drawn.
    ///
    /// - `y`: the y coordinate of the upper-left corner of the arc to be drawn.
    ///
    /// - `width`: the width of the arc to be drawn.
    ///
    /// - `height`: the height of the arc to be drawn.
    ///
    /// - `startAngle`: the beginning angle.
    ///
    /// - `arcAngle`: the angular extent of the arc, relative to the start angle.
    public void drawArc(int x, int y, int width, int height, int startAngle, int arcAngle) {
        if (vector != null) {
            vStroke(vArc(xTranslate + x, yTranslate + y, width, height, startAngle, arcAngle, false),
                    new Stroke(1, Stroke.CAP_BUTT, Stroke.JOIN_MITER, 4));
            return;
        }
        impl.drawArc(nativeGraphics, xTranslate + x, yTranslate + y, width, height, startAngle, arcAngle);
    }

    /// Draw a string using the current font and color in the x,y coordinates. The font is drawn
    /// from the top position and not the baseline.
    ///
    /// #### Parameters
    ///
    /// - `str`: the string to be drawn.
    ///
    /// - `x`: the x coordinate.
    ///
    /// - `y`: the y coordinate.
    ///
    /// - `textDecoration`: Text decoration bitmask (See Style's TEXT_DECORATION_* constants)
    public void drawString(String str, int x, int y, int textDecoration) {
        // remove a commonly used trick to create a spacer label from the paint queue
        if (str.length() == 0 || (str.length() == 1 && str.charAt(0) == ' ')) {
            return;
        }

        Object nativeFont = null;
        if (current != null) {
            nativeFont = current.getNativeFont();
        }
        if (vector != null) {
            vector.drawString(str, current, x + xTranslate, y + yTranslate, vColor());
        } else if (current instanceof CustomFont) {
            current.drawString(this, str, x, y);
        } else {
            impl.drawString(nativeGraphics, nativeFont, str, x + xTranslate, y + yTranslate, textDecoration);
        }
    }

    /// Draws a string using baseline coordinates.
    ///
    /// #### Parameters
    ///
    /// - `str`: The string to be drawn.
    ///
    /// - `x`: The x-coordinate of the start of left edge of the text block.
    ///
    /// - `y`: The y-coordinate of the baseline of the text.
    ///
    /// #### See also
    ///
    /// - #drawString(java.lang.String, int, int)
    public void drawStringBaseline(String str, int x, int y) {
        drawString(str, x, y - current.getAscent());
    }

    /// Draws a string using baseline coordinates.
    ///
    /// #### Parameters
    ///
    /// - `str`: The string to be drawn.
    ///
    /// - `x`: The x-coordinate of the start of left edge of the text block.
    ///
    /// - `y`: The y-coordinate of the baseline of the text.
    ///
    /// - `textDecoration`: Text decoration bitmask (See Style's TEXT_DECORATION_* constants)
    ///
    /// #### See also
    ///
    /// - #drawString(java.lang.String, int, int, int)
    public void drawStringBaseline(String str, int x, int y, int textDecoration) {
        drawString(str, x, y - current.getAscent(), textDecoration);
    }

    /// Draw a string using the current font and color in the x,y coordinates. The font is drawn
    /// from the top position and not the baseline.
    ///
    /// #### Parameters
    ///
    /// - `str`: the string to be drawn.
    ///
    /// - `x`: the x coordinate.
    ///
    /// - `y`: the y coordinate.
    public void drawString(String str, int x, int y) {
        drawString(str, x, y, 0);
    }

    /// Draw the given char using the current font and color in the x,y
    /// coordinates. The font is drawn from the top position and not the
    /// baseline.
    ///
    /// #### Parameters
    ///
    /// - `character`: - the character to be drawn
    ///
    /// - `x`: the x coordinate of the baseline of the text
    ///
    /// - `y`: the y coordinate of the baseline of the text
    ///
    /// #### Deprecated
    ///
    /// use drawString instead, this method is inefficient
    public void drawChar(char character, int x, int y) {
        drawString("" + character, x, y);
    }

    /// Draw the given char array using the current font and color in the x,y coordinates. The font is drawn
    /// from the top position and not the baseline.
    ///
    /// #### Parameters
    ///
    /// - `data`: the array of characters to be drawn
    ///
    /// - `offset`: the start offset in the data
    ///
    /// - `length`: the number of characters to be drawn
    ///
    /// - `x`: the x coordinate of the baseline of the text
    ///
    /// - `y`: the y coordinate of the baseline of the text
    ///
    /// #### Deprecated
    ///
    /// use drawString instead, this method is inefficient
    public void drawChars(char[] data, int offset, int length, int x, int y) {
        if (!(current instanceof CustomFont)) {
            drawString(new String(data, offset, length), x, y);
        } else {
            CustomFont f = (CustomFont) current;
            f.drawChars(this, data, offset, length, x, y);
        }
    }

    /// Draws the image so its top left coordinate corresponds to x/y
    ///
    /// #### Parameters
    ///
    /// - `img`: @param img the specified image to be drawn. This method does
    /// nothing if img is null.
    ///
    /// - `x`: the x coordinate.
    ///
    /// - `y`: the y coordinate.
    public void drawImage(Image img, int x, int y) {
        img.drawImage(this, nativeGraphics, x, y);
    }

    /// Draws the image so its top left coordinate corresponds to x/y and scales it to width/height
    ///
    /// #### Parameters
    ///
    /// - `img`: @param img the specified image to be drawn. This method does
    /// nothing if img is null.
    ///
    /// - `x`: the x coordinate.
    ///
    /// - `y`: the y coordinate.
    ///
    /// - `w`: the width to occupy
    ///
    /// - `h`: the height to occupy
    /// Whether this platform can round a picture's corners as it draws it.
    ///
    /// When it cannot, the only way to get rounded corners is to build a rounded
    /// COPY of the bitmap -- read the pixels back, clear the alpha outside the
    /// corner arcs and upload the result -- which is a full pixel round trip and
    /// a second texture per picture. Code that wants rounded artwork should ask
    /// here and keep that copy as its fallback.
    ///
    /// #### Returns
    ///
    /// true if [#drawImageRounded(Image, int, int, int, int, float)] rounds
    public boolean isRoundedImageSupported() {
        return impl.isRoundedImageDrawSupported();
    }

    /// Whether [#drawImageRounded(Image, int, int, int, int, float)] will round
    /// THIS image, which is the question a caller actually needs answered.
    ///
    /// The platform may round and still not be able to round a given picture.
    /// Drawing an Image is a virtual call, and ComponentImage, DynamicImage,
    /// FontImage, RGBImage and SVGScaledView paint procedurally rather than
    /// handing over a bitmap; a rotated image keeps its angle beside a shared
    /// peer. None of those can be handed to a rounded draw without losing the
    /// drawing or the rotation, so they come out square.
    ///
    /// A caller that consults the no-argument method alone therefore skips its
    /// own rounded-copy fallback on a platform that advertises support and gets
    /// square artwork for exactly those images. Ask this one per picture.
    ///
    /// #### Parameters
    ///
    /// - `img`: the image about to be drawn
    ///
    /// #### Returns
    ///
    /// true if this image will be rounded; false to use the copy fallback
    public boolean isRoundedImageSupported(Image img) {
        return img != null && impl.isRoundedImageDrawSupported()
                && img.roundedDrawPeer() != null;
    }

    /// Draws an image with rounded corners, without building a rounded copy of
    /// it, on platforms that support it; elsewhere the image is drawn square.
    ///
    /// The corners are anti-aliased where the platform draws them analytically,
    /// which a shaped clip of the same outline is not.
    ///
    /// #### Parameters
    ///
    /// - `img`: the image to draw
    /// - `x`: destination x
    /// - `y`: destination y
    /// - `w`: destination width
    /// - `h`: destination height
    /// - `cornerRadius`: radius in pixels, clamped to half the smaller side
    public void drawImageRounded(Image img, int x, int y, int w, int h, float cornerRadius) {
        if (cornerRadius <= 0) {
            drawImage(img, x, y, w, h);
            return;
        }
        if (!isRoundedImageSupported(img)) {
            // Either the platform cannot round at all, or this picture cannot be
            // handed over as a peer -- a procedural subclass or a rotated image,
            // where rounding here would drop the subclass's own drawing or the
            // rotation. Both go through the normal path and come out square.
            //
            // The platform half of that test is not optional. Without it this
            // called impl.drawImageRounded for any image with a peer, and the
            // inherited implementation forwards to the six-argument drawImage,
            // whose body in CodenameOneImplementation is EMPTY -- so on a port
            // that does not override it (Windows, Linux) the
            // image was not drawn square, it was not drawn at all. drawImage
            // below is what knows to pre-scale when the port cannot draw a
            // scaled image itself.
            //
            // Asking isRoundedImageSupported(Image) rather than repeating its
            // two conditions keeps the public query and this behaviour in step:
            // whatever it answers is exactly what happens here.
            drawImage(img, x, y, w, h);
            return;
        }
        impl.drawImageRounded(nativeGraphics, img.roundedDrawPeer(),
                x + xTranslate, y + yTranslate, w, h, cornerRadius);
    }

    /// Draws part of an image, scaled into a destination rectangle, with the
    /// destination's corners rounded -- without building a cropped or rounded copy
    /// of the image, on platforms that support it.
    ///
    /// This is `drawImageRounded` for a picture scaled to overflow the box it
    /// sits in, a "cover" fit: drawing the whole picture rounded would put the
    /// corners outside the box, where a clip cuts them off and the box shows
    /// square. Where rounding is not supported, the region is drawn square,
    /// clipped to the destination.
    ///
    /// #### Parameters
    ///
    /// - `img`: the image to draw
    /// - `srcX`: left of the region, in the image's pixels
    /// - `srcY`: top of the region, in the image's pixels
    /// - `srcW`: width of the region, in the image's pixels
    /// - `srcH`: height of the region, in the image's pixels
    /// - `x`: destination x
    /// - `y`: destination y
    /// - `w`: destination width
    /// - `h`: destination height
    /// - `cornerRadius`: radius in pixels, clamped to half the smaller side of
    ///   the destination
    public void drawImageRegionRounded(Image img, int srcX, int srcY, int srcW, int srcH,
                                       int x, int y, int w, int h, float cornerRadius) {
        int iw = img.getWidth();
        int ih = img.getHeight();
        if (iw <= 0 || ih <= 0 || srcW <= 0 || srcH <= 0 || w <= 0 || h <= 0) {
            return;
        }
        float u0 = srcX / (float) iw;
        float v0 = srcY / (float) ih;
        float du = srcW / (float) iw;
        float dv = srcH / (float) ih;
        if (isRoundedImageSupported(img)) {
            impl.drawImageRegionRounded(nativeGraphics, img.roundedDrawPeer(),
                    x + xTranslate, y + yTranslate, w, h, cornerRadius, u0, v0, du, dv);
            return;
        }
        // Square: the whole image placed so the region lands on the destination,
        // clipped to the destination.
        int fw = (int) Math.round(w / (double) du);
        int fh = (int) Math.round(h / (double) dv);
        int fx = x - (int) Math.round(u0 * (double) fw);
        int fy = y - (int) Math.round(v0 * (double) fh);
        // pushClip()/popClip() restore the exact clip that was in force,
        // shape and all. getClip()/setClip(int,int,int,int) only round-trip
        // the current clip's bounding rectangle, so a caller painting
        // through a nonrectangular clip (a shape clip set via
        // #setClip(Shape)) would have it permanently replaced by its
        // bounding box once this fallback ran.
        pushClip();
        try {
            clipRect(x, y, w, h);
            drawImage(img, fx, fy, fw, fh);
        } finally {
            popClip();
        }
    }

    public void drawImage(Image img, int x, int y, int w, int h) {
        if (impl.isScaledImageDrawingSupported()) {
            img.drawImage(this, nativeGraphics, x, y, w, h);
        } else {
            drawImage(img.scaled(w, h), x, y);
        }
    }


    void drawImageWH(Object nativeImage, int x, int y, int w, int h) {
        impl.drawImage(nativeGraphics, nativeImage, x + xTranslate, y + yTranslate, w, h);
    }

    void drawImage(Object img, int x, int y) {
        impl.drawImage(nativeGraphics, img, x + xTranslate, y + yTranslate);
    }

    /// Draws an image with a native transform for fast rotation
    void drawImage(Object img, int x, int y, int transform) {
        if (transform != 0) {
            impl.drawImageRotated(nativeGraphics, img, x + xTranslate, y + yTranslate, transform);
        } else {
            drawImage(img, x, y);
        }
    }


    //--------------------------------------------------------------------------
    // START SHAPE DRAWING STUFF
    //--------------------------------------------------------------------------


    /// Draws a outline shape inside the specified bounding box.  The bounding box will resize the shape to fit in its dimensions.
    ///
    /// This is not supported on
    /// all platforms and contexts currently.  Use `#isShapeSupported` to check if the current
    /// context supports drawing shapes.
    ///
    /// ```java
    /// Form hi = new Form("Shape");
    ///
    /// // We create a 50 x 100 shape, this is arbitrary since we can scale it easily
    /// GeneralPath path = new GeneralPath();
    /// path.moveTo(20,0);
    /// path.lineTo(30, 0);
    /// path.lineTo(30, 100);
    /// path.lineTo(20, 100);
    /// path.lineTo(20, 15);
    /// path.lineTo(5, 40);
    /// path.lineTo(5, 25);
    /// path.lineTo(20,0);
    ///
    /// hi.getContentPane().getUnselectedStyle().setBgPainter(new Painter() {
    ///     public void paint(Graphics g, Rectangle rect) {
    ///     g.setColor(0xff);
    ///     float widthRatio = ((float)rect.getWidth()) / 50f;
    ///     float heightRatio = ((float)rect.getHeight()) / 100f;
    ///     g.scale(widthRatio, heightRatio);
    ///     g.translate((int)(((float)rect.getX()) / widthRatio), (int)(((float)rect.getY()) / heightRatio));
    ///     g.fillShape(path);
    ///     g.resetAffine();
    ///     }
    /// });
    ///
    /// hi.show();
    /// ```
    ///
    /// #### Parameters
    ///
    /// - `shape`: The shape to be drawn.
    ///
    /// - `stroke`: the stroke to use
    ///
    /// #### See also
    ///
    /// - #setStroke
    ///
    /// - #isShapeSupported
    public void drawShape(Shape shape, Stroke stroke) {
        if (vector != null) {
            vStroke(vTranslated(shape), stroke);
            return;
        }
        if (isShapeSupported()) {
            if (xTranslate != 0 || yTranslate != 0) {
                GeneralPath p = tmpClipShape();
                p.setShape(shape, translation());
                shape = p;
            }
            impl.drawShape(nativeGraphics, shape, stroke);
        }

    }

    /// Fills the given shape using the current alpha and color settings.
    ///
    /// This is not supported on
    /// all platforms and contexts currently.  Use `#isShapeSupported` to check if the current
    /// context supports drawing shapes.
    ///
    /// ```java
    /// Form hi = new Form("Shape");
    ///
    /// // We create a 50 x 100 shape, this is arbitrary since we can scale it easily
    /// GeneralPath path = new GeneralPath();
    /// path.moveTo(20,0);
    /// path.lineTo(30, 0);
    /// path.lineTo(30, 100);
    /// path.lineTo(20, 100);
    /// path.lineTo(20, 15);
    /// path.lineTo(5, 40);
    /// path.lineTo(5, 25);
    /// path.lineTo(20,0);
    ///
    /// hi.getContentPane().getUnselectedStyle().setBgPainter(new Painter() {
    ///     public void paint(Graphics g, Rectangle rect) {
    ///     g.setColor(0xff);
    ///     float widthRatio = ((float)rect.getWidth()) / 50f;
    ///     float heightRatio = ((float)rect.getHeight()) / 100f;
    ///     g.scale(widthRatio, heightRatio);
    ///     g.translate((int)(((float)rect.getX()) / widthRatio), (int)(((float)rect.getY()) / heightRatio));
    ///     g.fillShape(path);
    ///     g.resetAffine();
    ///     }
    /// });
    ///
    /// hi.show();
    /// ```
    ///
    /// Note: You can specify a custom `Paint` to use for filling the shape using the `#setColor(com.codename1.ui.Paint)`
    /// method.  This is useful for filling the shape with a `LinearGradientPaint`, for example.
    ///
    /// #### Parameters
    ///
    /// - `shape`: The shape to be filled.
    ///
    /// #### See also
    ///
    /// - #isShapeSupported
    public void fillShape(Shape shape) {
        if (vector != null) {
            // a custom Paint has no vector form here: the shape takes the current color
            vFill(vTranslated(shape));
            return;
        }
        if (isShapeSupported()) {
            if (paint != null) {
                int clipX = getClipX();
                int clipY = getClipY();
                int clipW = getClipWidth();
                int clipH = getClipHeight();
                setClip(shape);
                clipRect(clipX, clipY, clipW, clipH);
                if (xTranslate != 0 || yTranslate != 0) {
                    GeneralPath p = tmpClipShape();
                    p.setShape(shape, translation());
                    shape = p;
                }
                Rectangle bounds = shape.getBounds();
                paint.paint(this, bounds.getX(), bounds.getY(), bounds.getWidth(), bounds.getHeight());
                setClip(clipX, clipY, clipW, clipH);
                return;

            }
            if (xTranslate != 0 || yTranslate != 0) {
                GeneralPath p = tmpClipShape();
                p.setShape(shape, translation());
                shape = p;
            }

            impl.fillShape(nativeGraphics, shape);
        }
    }

    /// Fills the given shape and casts a blurred drop shadow behind it in a single GPU-accelerated
    /// draw where the platform supports it (e.g. Android `Paint.setShadowLayer`, iOS
    /// `CGContextSetShadow`), with no retained bitmap. This lets borders/decorations render soft
    /// shadows every frame without caching a per-component image. Guard with
    /// `#isShapeShadowSupported()` and fall back to your own path otherwise.
    ///
    /// #### Parameters
    ///
    /// - `shape`: the shape to fill (and whose fill casts the shadow)
    ///
    /// - `fillColor`: the fill color as 0xRRGGBB
    ///
    /// - `fillAlpha`: the fill alpha 0..255
    ///
    /// - `shadowColor`: the shadow color as 0xRRGGBB
    ///
    /// - `shadowOpacity`: the shadow opacity in the range 0..1
    ///
    /// - `blurRadius`: the gaussian blur radius in pixels
    ///
    /// - `offsetX`: the shadow x offset in pixels
    ///
    /// - `offsetY`: the shadow y offset in pixels
    public void fillShapeShadow(Shape shape, int fillColor, int fillAlpha, int shadowColor,
            float shadowOpacity, int blurRadius, int offsetX, int offsetY) {
        if (!isShapeSupported()) {
            return;
        }
        if (xTranslate != 0 || yTranslate != 0) {
            GeneralPath p = tmpClipShape();
            p.setShape(shape, translation());
            shape = p;
        }
        impl.fillShapeShadow(nativeGraphics, shape, fillColor, fillAlpha, shadowColor, shadowOpacity,
                blurRadius, offsetX, offsetY);
    }

    /// Checks whether `#fillShapeShadow` renders a GPU shadow on this platform. When false the caller
    /// should draw its shadow another way (e.g. the cached-image fallback in `RoundRectBorder`).
    ///
    /// #### Returns
    ///
    /// true if a GPU shape shadow is supported by the current graphics context
    public boolean isShapeShadowSupported() {
        return impl.isShapeShadowSupported(nativeGraphics);
    }

    /// Checks to see if `com.codename1.ui.geom.Matrix` transforms are supported by this graphics context.
    ///
    /// #### Returns
    ///
    /// @return true if this graphics context supports `com.codename1.ui.geom.Matrix` transforms.
    ///
    /// Note that this method only confirms that 2D transforms are supported.  If you need to perform 3D
    /// transformations, you should use the `#isPerspectiveTransformSupported` method.
    ///
    /// #### See also
    ///
    /// - #setTransform
    ///
    /// - #getTransform
    ///
    /// - #isPerspectiveTransformSupported
    public boolean isTransformSupported() {
        return impl.isTransformSupported(nativeGraphics);
    }

    /// Checks to see if perspective (3D) `com.codename1.ui.geom.Matrix` transforms are supported by this graphics
    /// context.  If 3D transforms are supported, you can use a 4x4 transformation `com.codename1.ui.geom.Matrix`
    /// via `#setTransform` to perform 3D transforms.
    ///
    /// Note: It is possible for 3D transforms to not be supported but Affine (2D)
    /// transforms to be supported.  In this case you would be limited to a 3x3 transformation
    /// matrix in `#setTransform`.  You can check for 2D transformation support using the `#isTransformSupported` method.
    ///
    /// #### Returns
    ///
    /// true if Perspective (3D) transforms are supported.  false otherwise.
    ///
    /// #### See also
    ///
    /// - #isTransformSupported
    ///
    /// - #setTransform
    ///
    /// - #getTransform
    public boolean isPerspectiveTransformSupported() {
        return impl.isPerspectiveTransformSupported(nativeGraphics);
    }

    /// Checks to see if this graphics context supports drawing shapes (i.e. `#drawShape`
    /// and `#fillShape` methods. If this returns false, and you call `#drawShape` or `#fillShape`, then
    /// nothing will be drawn.
    ///
    /// #### Returns
    ///
    /// true If `#drawShape` and `#fillShape` are supported.
    ///
    /// #### See also
    ///
    /// - #drawShape
    ///
    /// - #fillShape
    public boolean isShapeSupported() {
        if (vector != null) {
            return true;
        }
        return impl.isShapeSupported(nativeGraphics);
    }

    /// Checks to see if this graphics context supports clip Shape.
    /// If this returns false, calling setClip(Shape) will have no effect on the Graphics clipping area
    ///
    /// #### Returns
    ///
    /// true If setClip(Shape) is supported.
    public boolean isShapeClipSupported() {
        return impl.isShapeClipSupported(nativeGraphics);
    }

    /// Concatenates the given transform to the context's transform.
    ///
    /// #### Parameters
    ///
    /// - `transform`: The transform to concatenate.
    ///
    public void transform(Transform transform) {
        Transform existing = getTransform();
        existing.concatenate(transform);
        setTransform(existing);
    }

    /// Gets the transformation matrix that is currently applied to this graphics context.
    ///
    /// Unlike `java.awt.Graphics2D.getTransform()`, the matrix returned here does
    /// **not** include the integer translation set via `#translate(int, int)`.
    /// Codename One keeps that translation as a separate accumulator
    /// (`#getTranslateX()` / `#getTranslateY()`) that is applied independently of
    /// the affine matrix, so a freshly-translated context still reports the
    /// identity transform. This split is deliberate: `#setTransform` /
    /// `getTransform` / `#transform(com.codename1.ui.Transform)` round-trip
    /// correctly only because the translate is excluded here -- folding it in
    /// would cause it to be counted twice (once in the matrix, once in the
    /// drawing pipeline).
    ///
    /// Consequently, to map a point from the current drawing coordinate space to
    /// the context's device coordinates you must add the translation yourself:
    ///
    /// ```java
    /// float[] pt = { x + g.getTranslateX(), y + g.getTranslateY() };
    /// g.getTransform().transformPoint(pt, pt);
    /// // pt now holds the transformed device coordinates
    /// ```
    ///
    /// If you only need to know whether a rectangle would be drawn on screen,
    /// prefer `#isVisible(int, int, int, int)`, which performs this mapping
    /// (translate + transform) internally and tests it against the clip.
    ///
    /// #### Returns
    ///
    /// The current transformation matrix, excluding the integer translate.
    ///
    /// #### Deprecated
    ///
    /// Use `#getTransform(com.codename1.ui.Transform)` instead.
    ///
    /// #### See also
    ///
    /// - #setTransform
    ///
    /// - #getTranslateX
    ///
    /// - #isVisible(int, int, int, int)
    public Transform getTransform() {
        if (userTransform != null) {
            return userTransform.copy();
        }
        return impl.getTransform(nativeGraphics);

    }

    /// Sets the transformation `com.codename1.ui.geom.Matrix` to apply to drawing in this graphics context.
    /// In order to use this for 2D/Affine transformations you should first check to
    /// make sure that transforms are supported by calling the `#isTransformSupported`
    /// method.  For 3D/Perspective transformations, you should first check to
    /// make sure that 3D/Perspective transformations are supported by calling the
    /// `#isPerspectiveTransformSupported`.
    ///
    /// Transformations are applied with (0,0) as the origin.  So rotations and
    /// scales are anchored at this point on the screen.  You can use a different
    /// anchor point by either embedding it in the transformation matrix (i.e. pre-transform the `com.codename1.ui.geom.Matrix` to anchor at a different point)
    /// or use the `int, int)` variation that allows you to explicitly set the
    /// anchor point.
    ///
    /// #### Parameters
    ///
    /// - `transform`: @param transform The transformation `com.codename1.ui.geom.Matrix` to use for drawing.  2D/Affine transformations
    /// can be achieved using a 3x3 transformation `com.codename1.ui.geom.Matrix`.  3D/Perspective transformations
    /// can be achieved using a 4x3 transformation `com.codename1.ui.geom.Matrix`.
    ///
    /// #### See also
    ///
    /// - #isTransformSupported
    ///
    /// - #isPerspectiveTransformSupported
    ///
    /// - #setTransform(com.codename1.ui.geom.Matrix, int, int)
    public void setTransform(Transform transform) {
        // On platforms where impl.isTranslationSupported() is false, this
        // Graphics object accumulates xTranslate/yTranslate locally and bakes
        // them into vertex coordinates passed to impl fill primitives. The
        // user's setTransform matrix is then applied by the underlying
        // platform on top of those already-translated vertices, which
        // double-counts the cell origin for any non-translation matrix
        // (rotate, scale, shear) -- the gradient ends up off-cell or
        // off-screen. Conjugate the user's matrix with T(xTranslate,
        // yTranslate) so its effect is independent of any prior g.translate
        // call, matching Android Skia / JavaSE Graphics2D semantics.
        if (transform != null && !transform.isIdentity()
                && (xTranslate != 0 || yTranslate != 0)) {
            userTransform = transform.copy();
            Transform composed = Transform.makeTranslation(xTranslate, yTranslate);
            composed.concatenate(transform);
            composed.translate(-xTranslate, -yTranslate);
            impl.setTransform(nativeGraphics, composed);
        } else {
            userTransform = null;
            impl.setTransform(nativeGraphics, transform);
        }
    }

    /// Loads the provided transform with the current transform applied to this graphics context.
    ///
    /// As with `#getTransform()`, the loaded matrix does not include the integer
    /// translation set via `#translate(int, int)`; add `#getTranslateX()` /
    /// `#getTranslateY()` to a point before transforming it if you need device
    /// coordinates.
    ///
    /// #### Parameters
    ///
    /// - `t`: An "out" parameter to be filled with the current transform.
    public void getTransform(Transform t) {
        if (userTransform != null) {
            t.setTransform(userTransform);
            return;
        }
        impl.getTransform(nativeGraphics, t);
    }

    //--------------------------------------------------------------------------
    // END SHAPE DRAWING METHODS
    //--------------------------------------------------------------------------

    /// Draws a filled triangle with the given coordinates
    ///
    /// #### Parameters
    ///
    /// - `x1`: the x coordinate of the first vertex of the triangle
    ///
    /// - `y1`: the y coordinate of the first vertex of the triangle
    ///
    /// - `x2`: the x coordinate of the second vertex of the triangle
    ///
    /// - `y2`: the y coordinate of the second vertex of the triangle
    ///
    /// - `x3`: the x coordinate of the third vertex of the triangle
    ///
    /// - `y3`: the y coordinate of the third vertex of the triangle
    public void fillTriangle(int x1, int y1, int x2, int y2, int x3, int y3) {
        impl.fillTriangle(nativeGraphics, xTranslate + x1, yTranslate + y1, xTranslate + x2, yTranslate + y2, xTranslate + x3, yTranslate + y3);
    }

    /// Draws the RGB values from a packed ARGB array. Renders a
    /// series of device-independent RGB+transparency values in a specified
    /// region. The values are stored in rgbData in a format with 24 bits of
    /// RGB and an eight-bit alpha value (0xAARRGGBB), with the first value
    /// stored at the specified offset. The scanlength  specifies the relative
    /// offset within the array between the corresponding pixels of consecutive
    /// rows. Any value for scanlength is acceptable (even negative values)
    /// provided that all resulting references are within the bounds of the
    /// rgbData array. The ARGB data is rasterized horizontally from left to
    /// right within each row. The ARGB values are rendered in the region
    /// specified by x, y, width and height, and the operation is subject
    /// to the current clip region and translation for this Graphics object.
    ///
    /// #### Parameters
    ///
    /// - `rgbData`: an array of ARGB values in the format 0xAARRGGBB
    ///
    /// - `offset`: the array index of the first ARGB value
    ///
    /// - `x`: the horizontal location of the region to be rendered
    ///
    /// - `y`: the vertical location of the region to be rendered
    ///
    /// - `w`: the width of the region to be rendered
    ///
    /// - `h`: the height of the region to be rendered
    ///
    /// - `processAlpha`: @param processAlpha true if rgbData has an alpha channel, false if
    /// all pixels are fully opaque
    void drawRGB(int[] rgbData, int offset, int x, int y, int w, int h, boolean processAlpha) {
        impl.drawRGB(nativeGraphics, rgbData, offset, x + xTranslate, y + yTranslate, w, h, processAlpha);
    }

    /// Draws a radial gradient in the given coordinates with the given colors,
    /// doesn't take alpha into consideration when drawing the gradient.
    /// Notice that a radial gradient will result in a circular shape, to create
    /// a square use fillRect or draw a larger shape and clip to the appropriate size.
    ///
    /// #### Parameters
    ///
    /// - `startColor`: the starting RGB color
    ///
    /// - `endColor`: the ending RGB color
    ///
    /// - `x`: the x coordinate
    ///
    /// - `y`: the y coordinate
    ///
    /// - `width`: the width of the region to be filled
    ///
    /// - `height`: the height of the region to be filled
    public void fillRadialGradient(int startColor, int endColor, int x, int y, int width, int height) {
        impl.fillRadialGradient(nativeGraphics, startColor, endColor, x + xTranslate, y + yTranslate, width, height);
    }

    /// Draws a radial gradient in the given coordinates with the given colors,
    /// doesn't take alpha into consideration when drawing the gradient.
    /// Notice that a radial gradient will result in a circular shape, to create
    /// a square use fillRect or draw a larger shape and clip to the appropriate size.
    ///
    /// #### Parameters
    ///
    /// - `startColor`: the starting RGB color
    ///
    /// - `endColor`: the ending RGB color
    ///
    /// - `x`: the x coordinate
    ///
    /// - `y`: the y coordinate
    ///
    /// - `width`: the width of the region to be filled
    ///
    /// - `height`: the height of the region to be filled
    ///
    /// - `startAngle`: the beginning angle.  Zero is at 3 o'clock.  Positive angles are counter-clockwise.
    ///
    /// - `arcAngle`: the angular extent of the arc, relative to the start angle. Positive angles are counter-clockwise.
    public void fillRadialGradient(int startColor, int endColor, int x, int y, int width, int height, int startAngle, int arcAngle) {
        impl.fillRadialGradient(nativeGraphics, startColor, endColor, x + xTranslate, y + yTranslate, width, height, startAngle, arcAngle);
    }

    /// Draws a radial gradient in the given coordinates with the given colors,
    /// doesn't take alpha into consideration when drawing the gradient. Notice that this method
    /// differs from fillRadialGradient since it draws a square gradient at all times
    /// and can thus be cached
    /// Notice that a radial gradient will result in a circular shape, to create
    /// a square use fillRect or draw a larger shape and clip to the appropriate size.
    ///
    /// #### Parameters
    ///
    /// - `startColor`: the starting RGB color
    ///
    /// - `endColor`: the ending RGB color
    ///
    /// - `x`: the x coordinate
    ///
    /// - `y`: the y coordinate
    ///
    /// - `width`: the width of the region to be filled
    ///
    /// - `height`: the height of the region to be filled
    ///
    /// - `relativeX`: indicates the relative position of the gradient within the drawing region
    ///
    /// - `relativeY`: indicates the relative position of the gradient within the drawing region
    ///
    /// - `relativeSize`: indicates the relative size of the gradient within the drawing region
    public void fillRectRadialGradient(int startColor, int endColor, int x, int y, int width, int height, float relativeX, float relativeY, float relativeSize) {
        // people do that a lot sadly...
        if (startColor == endColor) {
            setColor(startColor);
            fillRect(x, y, width, height, (byte) 0xff);
            return;
        }
        impl.fillRectRadialGradient(nativeGraphics, startColor, endColor, x + xTranslate, y + yTranslate, width, height, relativeX, relativeY, relativeSize);
    }

    /// Draws a linear gradient in the given coordinates with the given colors,
    /// doesn't take alpha into consideration when drawing the gradient
    ///
    /// #### Parameters
    ///
    /// - `startColor`: the starting RGB color
    ///
    /// - `endColor`: the ending RGB color
    ///
    /// - `x`: the x coordinate
    ///
    /// - `y`: the y coordinate
    ///
    /// - `width`: the width of the region to be filled
    ///
    /// - `height`: the height of the region to be filled
    ///
    /// - `horizontal`: indicating wheter it is a horizontal fill or vertical
    public void fillLinearGradient(int startColor, int endColor, int x, int y, int width, int height, boolean horizontal) {
        // people do that a lot sadly...
        if (startColor == endColor) {
            setColor(startColor);
            fillRect(x, y, width, height, (byte) 0xff);
            return;
        }
        if (vector != null) {
            vGradient(startColor, endColor, x, y, width, height, horizontal);
            return;
        }
        impl.fillLinearGradient(nativeGraphics, startColor, endColor, x + xTranslate, y + yTranslate, width, height, horizontal);
    }

    /// Fills the rectangle (x, y, width, height) with the given multi-stop
    /// gradient. The Gradient may be a `LinearGradient`, `RadialGradient`, or
    /// `ConicGradient` - the port picks the right native shader path
    /// (Java2D `LinearGradientPaint`/`RadialGradientPaint` on JavaSE; Android
    /// `LinearGradient`/`RadialGradient`/`SweepGradient` shaders; software
    /// rasterizer fallback elsewhere). Pass null or width/height <= 0 for a no-op.
    public void fillGradient(Gradient gradient, int x, int y, int width, int height) {
        if (gradient == null || width <= 0 || height <= 0) {
            return;
        }
        impl.fillGradient(nativeGraphics, gradient, x + xTranslate, y + yTranslate, width, height);
    }

    /// Returns a copy of the given image with a Gaussian blur of the given radius
    /// applied. Equivalent to the CSS filter:blur() effect on an image.
    public Image gaussianBlur(Image source, float radius) {
        if (source == null || radius <= 0f) {
            return source;
        }
        return impl.gaussianBlurImage(source, radius);
    }

    /// Applies a Gaussian blur to the contents already painted into the
    /// rectangular region. Used to realize CSS backdrop-filter:blur().
    /// Returns true if the port supports an in-place blur; otherwise the
    /// caller should fall back to snapshot + gaussianBlur().
    public boolean blurRegion(int x, int y, int width, int height, float radius) {
        if (width <= 0 || height <= 0 || radius <= 0f) {
            return true;
        }
        return impl.blurRegion(nativeGraphics, x + xTranslate, y + yTranslate, width, height, radius);
    }

    /// Applies the iOS "Liquid Glass" material to the contents already painted
    /// into the rectangular region. This is a blur followed by an affine colour
    /// transform (saturation boost + scale + offset). The material is masked to a
    /// rounded rectangle of the given corner radius (in pixels; a negative value
    /// means a full capsule/pill) so it matches the host component's shape rather
    /// than spilling into a square. Used to realize the frosted glass
    /// backdrop-filter material.
    public boolean glassRegion(int x, int y, int width, int height, float radius, float cornerRadius, float sat, float scale, float offset, float refract, float specular) {
        return glassRegion(x, y, width, height, radius, cornerRadius, sat, scale, offset, refract, specular, 0f, 0f, 0f);
    }

    /// As `glassRegion(int, int, int, int, float, float, float, float, float, float, float)`,
    /// plus a luminance CURVE on top of the affine colour transform and an edge
    /// OUTLINE in the optics. The curve is:
    /// `c' = (lum + (c - lum) * sat) * scale + offset + curve * 255 * (lum / 255 - curveMid)^2`.
    ///
    /// The affine form is exact for every platform material measured so far
    /// except iOS 27's dark glass, whose response bends: after the best affine fit
    /// its error still runs positive at both ends of the luma range and negative
    /// through the middle, which no choice of the affine constants can remove.
    /// The outline is the thin dark line iOS 27 draws around the sides of its
    /// glass (see `GlassRecipe.getOutline()`). Zero `curve` and zero `outline`
    /// are identical to the shorter overload.
    ///
    /// #### Parameters
    ///
    /// - `curve`: curve strength; 0 for an affine material
    ///
    /// - `curveMid`: normalised luma (0..1) at which the curve term is zero
    ///
    /// - `outline`: edge outline strength, 0..1; 0 for none
    public boolean glassRegion(int x, int y, int width, int height, float radius, float cornerRadius, float sat, float scale, float offset, float refract, float specular, float curve, float curveMid, float outline) {
        if (width <= 0 || height <= 0) {
            return true;
        }
        return impl.glassRegion(nativeGraphics, x + xTranslate, y + yTranslate, width, height, radius, cornerRadius, sat, scale, offset, refract, specular, curve, curveMid, outline);
    }

    /// Applies the iOS 26 selection "drop" LENS to the contents already painted into
    /// the region (the bar + glyphs UNDER it): radial magnification, edge chromatic
    /// aberration, and a luminance-keyed dark-&gt;accent tint so dark glyphs read in
    /// the accent colour only where the lens covers them. Unlike glassRegion this is
    /// drawn OVER the content. cornerRadius&lt;0 = capsule. tintColor is 0xRRGGBB.
    public boolean lensRegion(int x, int y, int width, int height, float cornerRadius, float magnify, float aberration, int tintColor, float tintStrength) {
        if (width <= 0 || height <= 0) {
            return true;
        }
        return impl.lensRegion(nativeGraphics, x + xTranslate, y + yTranslate, width, height, cornerRadius, magnify, aberration, tintColor, tintStrength);
    }

    /// True when this graphics context can run `#glassLensRegion`.
    ///
    /// #### Returns
    ///
    /// true if glassLensRegion is supported on this context
    public boolean isGlassLensRegionSupported() {
        return impl.isGlassLensRegionSupported(nativeGraphics);
    }

    /// Lays the optics of a raised Liquid Glass lens over what is already painted:
    /// the rim refracts the surface around it inwards (so the edge of whatever the
    /// lens floats over bends into its rim), with slight colour dispersion, a thin
    /// outline, a rim highlight, shading along its ends, interior brightening and a
    /// soft shadow below. The math and the meaning of each parameter are in
    /// `com.codename1.ui.plaf.GlassLensBlend`; the lens may sample up to
    /// `optics[GlassLensBlend.MAX_SHIFT]` pixels outside its own rectangle and
    /// paints up to `GlassLensBlend.margin(optics)` pixels outside it.
    ///
    /// #### Parameters
    ///
    /// - `x`: lens left edge
    ///
    /// - `y`: lens top edge
    ///
    /// - `width`: lens width
    ///
    /// - `height`: lens height
    ///
    /// - `cornerRadius`: corner radius, negative for a capsule
    ///
    /// - `optics`: `GlassLensBlend.COUNT` parameters, lengths in pixels
    ///
    /// - `amount`: overall strength 0..1 (0 leaves the surface untouched)
    ///
    /// #### Returns
    ///
    /// false when the port cannot do this (nothing is painted then)
    public boolean glassLensRegion(int x, int y, int width, int height, float cornerRadius, float[] optics,
            float amount) {
        if (width <= 0 || height <= 0 || amount <= 0) {
            return true;
        }
        return impl.glassLensRegion(nativeGraphics, x + xTranslate, y + yTranslate, width, height, cornerRadius,
                optics, amount);
    }

    /// True when this graphics context can run `#colorMatrixRegion`.
    ///
    /// #### Returns
    ///
    /// true if colorMatrixRegion is supported on this context
    public boolean isColorMatrixRegionSupported() {
        return impl.isColorMatrixRegionSupported(nativeGraphics);
    }

    /// Recolours what is ALREADY painted in a region through a colour matrix: every
    /// pixel `p` becomes `mix(p, clamp(M * p + offset), k)`. This is how iOS draws
    /// vibrant content over glass -- a vibrant glyph's colour is a function of what
    /// lies behind it, see com.codename1.ui.plaf.VibrancyMatrix -- and how a glass
    /// selection platter derives its material from the glass it sits on.
    ///
    /// The coverage `k` is `amount`, times the anti-aliased coverage of a rounded
    /// rectangle filling the region when `cornerRadius` is not zero (negative makes
    /// a capsule), times the alpha of `mask` when one is given. The mask covers the
    /// region pixel for pixel, so painting glyphs into a transparent mutable image
    /// and passing it here draws them the way a template image is drawn natively.
    ///
    /// The region is in this context's coordinates; the current transform is not
    /// applied. com.codename1.ui.plaf.ColorMatrixBlend is the reference
    /// implementation of the per-pixel operation.
    ///
    /// #### Parameters
    ///
    /// - `x`: region x
    ///
    /// - `y`: region y
    ///
    /// - `width`: region width
    ///
    /// - `height`: region height
    ///
    /// - `matrix`: 12 floats: rows r, g, b of `[r, g, b, offset]`, in 0..1 units
    ///
    /// - `mask`: optional mask the size of the region, or null
    ///
    /// - `cornerRadius`: 0 for the whole rectangle, a radius, or negative for a capsule
    ///
    /// - `amount`: overall strength 0..1
    ///
    /// #### Returns
    ///
    /// false when the port cannot do this (nothing is painted then)
    public boolean colorMatrixRegion(int x, int y, int width, int height, float[] matrix, Image mask,
            float cornerRadius, float amount) {
        if (width <= 0 || height <= 0 || amount <= 0) {
            return true;
        }
        return impl.colorMatrixRegion(nativeGraphics, x + xTranslate, y + yTranslate, width, height, matrix, mask,
                cornerRadius, amount);
    }

    /// Fills a rectangle with an optionally translucent fill color
    ///
    /// #### Parameters
    ///
    /// - `x`: the x coordinate of the rectangle to be filled
    ///
    /// - `y`: the y coordinate of the rectangle to be filled
    ///
    /// - `w`: the width of the rectangle to be filled
    ///
    /// - `h`: the height of the rectangle to be filled
    ///
    /// - `alpha`: the alpha values specify semitransparency
    public void fillRect(int x, int y, int w, int h, byte alpha) {
        if (vector != null) {
            int keep = vAlpha;
            vAlpha = vAlpha * (alpha & 0xff) / 255;
            fillRect(x, y, w, h);
            vAlpha = keep;
            return;
        }
        impl.fillRect(nativeGraphics, x + xTranslate, y + yTranslate, w, h, alpha);
    }

    /// Fills a closed polygon defined by arrays of x and y coordinates.
    /// Each pair of (x, y) coordinates defines a point.
    ///
    /// #### Parameters
    ///
    /// - `xPoints`: - a an array of x coordinates.
    ///
    /// - `yPoints`: - a an array of y coordinates.
    ///
    /// - `nPoints`: - a the total number of points.
    public void fillPolygon(int[] xPoints,
                            int[] yPoints,
                            int nPoints) {
        if (vector != null) {
            vPolygon(xPoints, yPoints, nPoints, true);
            return;
        }
        int[] cX = xPoints;
        int[] cY = yPoints;
        if ((!impl.isTranslationSupported()) && (xTranslate != 0 || yTranslate != 0)) {
            cX = new int[nPoints];
            cY = new int[nPoints];
            System.arraycopy(xPoints, 0, cX, 0, nPoints);
            System.arraycopy(yPoints, 0, cY, 0, nPoints);
            for (int iter = 0; iter < nPoints; iter++) {
                cX[iter] += xTranslate;
                cY[iter] += yTranslate;
            }
        }
        impl.fillPolygon(nativeGraphics, cX, cY, nPoints);
    }

    /// Draws a region of an image in the given x/y coordinate
    ///
    /// #### Parameters
    ///
    /// - `img`: the image to draw
    ///
    /// - `x`: x location for the image
    ///
    /// - `y`: y location for the image
    ///
    /// - `imageX`: location within the image to draw
    ///
    /// - `imageY`: location within the image to draw
    ///
    /// - `imageWidth`: size of the location within the image to draw
    ///
    /// - `imageHeight`: size of the location within the image to draw
    void drawImageArea(Image img, int x, int y, int imageX, int imageY, int imageWidth, int imageHeight) {
        img.drawImageArea(this, nativeGraphics, x, y, imageX, imageY, imageWidth, imageHeight);
    }

    /// Draws a closed polygon defined by arrays of x and y coordinates.
    /// Each pair of (x, y) coordinates defines a point.
    ///
    /// #### Parameters
    ///
    /// - `xPoints`: - an array of x coordinates.
    ///
    /// - `yPoints`: - an array of y coordinates.
    ///
    /// - `nPoints`: - the total number of points.
    public void drawPolygon(int[] xPoints, int[] yPoints, int nPoints) {
        if (vector != null) {
            vPolygon(xPoints, yPoints, nPoints, false);
            return;
        }
        int[] cX = xPoints;
        int[] cY = yPoints;
        if ((!impl.isTranslationSupported()) && (xTranslate != 0 || yTranslate != 0)) {
            cX = new int[nPoints];
            cY = new int[nPoints];
            System.arraycopy(xPoints, 0, cX, 0, nPoints);
            System.arraycopy(yPoints, 0, cY, 0, nPoints);
            for (int iter = 0; iter < nPoints; iter++) {
                cX[iter] += xTranslate;
                cY[iter] += yTranslate;
            }
        }
        impl.drawPolygon(nativeGraphics, cX, cY, nPoints);
    }

    /// Indicates whether invoking set/getAlpha would have an effect on all further
    /// rendering from this graphics object.
    ///
    /// #### Returns
    ///
    /// false if setAlpha has no effect true if it applies to everything some effect
    public boolean isAlphaSupported() {
        return impl.isAlphaGlobal();
    }

    /// Sets alpha as a value between 0-255 (0 - 0xff) where 255 is completely opaque
    /// and 0 is completely transparent
    ///
    /// #### Parameters
    ///
    /// - `a`: the alpha value
    ///
    /// #### Returns
    ///
    /// The previous alpha value.
    public int setAndGetAlpha(int a) {
        int old = getAlpha();
        setAlpha(a);
        return old;
    }

    /// Concatenates the given alpha value to the current alpha setting, and returns the previous alpha
    /// setting.
    ///
    /// #### Parameters
    ///
    /// - `a`: Alpha value to concatenate (0-255).
    ///
    /// #### Returns
    ///
    /// The previous alpha setting (0-255).
    ///
    public int concatenateAlpha(int a) {
        if (a == 255) {
            return getAlpha();
        }

        int oldAlpha = getAlpha();
        setAlpha((int) (oldAlpha * (a / 255f)));
        return oldAlpha;
    }

    /// Returns the alpha as a value between 0-255 (0 - 0xff) where 255 is completely opaque
    /// and 0 is completely transparent
    ///
    /// #### Returns
    ///
    /// the alpha value
    public int getAlpha() {
        if (vector != null) {
            return vAlpha;
        }
        return impl.getAlpha(nativeGraphics);
    }

    /// Sets alpha as a value between 0-255 (0 - 0xff) where 255 is completely opaque
    /// and 0 is completely transparent
    ///
    /// #### Parameters
    ///
    /// - `a`: the alpha value
    public void setAlpha(int a) {
        if (vector != null) {
            vAlpha = Math.max(0, Math.min(255, a));
            return;
        }
        impl.setAlpha(nativeGraphics, a);
    }

    /// Returns true if antialiasing for standard rendering operations is supported,
    /// notice that text antialiasing is a separate attribute.
    ///
    /// #### Returns
    ///
    /// true if antialiasing is supported
    public boolean isAntiAliasingSupported() {
        return impl.isAntiAliasingSupported(nativeGraphics);
    }

    /// Returns true if antialiasing for text is supported,
    /// notice that text antialiasing is a separate attribute from standard anti-alisaing.
    ///
    /// #### Returns
    ///
    /// true if text antialiasing is supported
    public boolean isAntiAliasedTextSupported() {
        return impl.isAntiAliasedTextSupported(nativeGraphics);
    }


    /// Returns true if antialiasing for standard rendering operations is turned on.
    ///
    /// #### Returns
    ///
    /// true if antialiasing is active
    public boolean isAntiAliased() {
        if (vector != null) {
            return vAntiAliased;
        }
        return impl.isAntiAliased(nativeGraphics);
    }

    /// Set whether antialiasing for standard rendering operations is turned on.
    ///
    /// #### Parameters
    ///
    /// - `a`: true if antialiasing is active
    public void setAntiAliased(boolean a) {
        if (vector != null) {
            vAntiAliased = a;
            return;
        }
        impl.setAntiAliased(nativeGraphics, a);
    }

    /// Indicates whether antialiasing for text is active,
    /// notice that text antialiasing is a separate attribute from standard anti-alisaing.
    ///
    /// #### Returns
    ///
    /// true if text antialiasing is supported
    public boolean isAntiAliasedText() {
        return impl.isAntiAliasedText(nativeGraphics);
    }

    /// Set whether antialiasing for text is active,
    /// notice that text antialiasing is a separate attribute from standard anti-alisaing.
    ///
    /// #### Parameters
    ///
    /// - `a`: true if text antialiasing is supported
    public void setAntiAliasedText(boolean a) {
        impl.setAntiAliasedText(nativeGraphics, a);
    }

    /// Indicates whether the underlying implementation can draw using an affine
    /// transform hence methods such as rotate, scale and shear would work
    ///
    /// #### Returns
    ///
    /// true if an affine transformation matrix is present
    public boolean isAffineSupported() {
        return impl.isAffineSupported();
    }

    /// Resets the affine transform to the default value
    public void resetAffine() {
        impl.resetAffine(nativeGraphics);
        scaleX = 1;
        scaleY = 1;
        userTransform = null;
    }

    /// Scales the coordinate system using the affine transform
    ///
    /// #### Parameters
    ///
    /// - `x`: scale factor for x
    ///
    /// - `y`: scale factor for y
    public void scale(float x, float y) {
        impl.scale(nativeGraphics, x, y);
        scaleX = x;
        scaleY = y;
    }

    /// Translates the coordinate system using the affine transform matrix
    /// (as opposed to `#translate(int, int)` which uses a per-Graphics
    /// integer accumulator). On every port today
    /// `isTranslationSupported() == false`, which means `g.translate(int, int)`
    /// is added to draw coordinates **before** the impl matrix is applied;
    /// a subsequent `g.scale()` or `g.rotate()` therefore multiplies the
    /// integer translate too. That's surprising when porting code that came
    /// from Java2D / AWT where translate composes into the matrix the same
    /// way as scale and rotate.
    ///
    /// `translateMatrix` composes the translation directly onto the impl
    /// matrix, exactly like `#scale(float, float)` and `#rotate(float)` do.
    /// The result is uniform "post-multiply translate onto the current
    /// transform" semantics across iOS / JavaSE / Android / JavaScript --
    /// the same code produces the same on-screen position regardless of
    /// which port you target or whether you're drawing into a Form's
    /// Graphics or a mutable Image's Graphics.
    ///
    /// On ports where `#isTranslateMatrixSupported()` returns false (e.g.
    /// the legacy JavaScript port) the call falls back to the integer
    /// `#translate(int, int)` so apps don't silently render at the wrong
    /// position -- the visual result on those ports matches whatever
    /// `translate(int, int)` does there.
    ///
    /// #### Parameters
    ///
    /// - `x`: x-axis translation
    ///
    /// - `y`: y-axis translation
    ///
    /// #### See also
    ///
    /// - `#isTranslateMatrixSupported()`
    /// - `#translate(int, int)`
    /// - `#scale(float, float)`
    /// - `#rotateRadians(float, int, int)`
    public void translateMatrix(float x, float y) {
        if (impl.isTranslateMatrixSupported()) {
            impl.translateMatrix(nativeGraphics, x, y);
        } else {
            translate((int) x, (int) y);
        }
    }

    /// Checks whether `#translateMatrix(float, float)` composes through the
    /// impl matrix on this port (the matrix-correct mode) versus falling
    /// back to the integer `#translate(int, int)` accumulator. Use this to
    /// gate code that needs matrix-correct translation semantics.
    ///
    /// #### Returns
    ///
    /// true if `translateMatrix` reaches the impl matrix; false on ports
    /// where it falls back to the integer accumulator.
    ///
    /// #### See also
    ///
    /// - `#translateMatrix(float, float)`
    public boolean isTranslateMatrixSupported() {
        return impl.isTranslateMatrixSupported();
    }

    /// Rotates the coordinate system around a radian angle using the affine transform
    ///
    /// #### Parameters
    ///
    /// - `angle`: the rotation angle in radians about the screen origin.
    ///
    /// #### Deprecated
    ///
    /// @deprecated The behaviour of this method is inconsistent with the rest of the API, in that it doesn't
    /// take into account the current Graphics context's translation.  Rotation is performed around the Screen's origin
    /// rather than the current Graphics context's translated origin.  Prefer to use `#rotateRadians(float)`
    /// which pivots around the context's translated origin.
    ///
    /// #### See also
    ///
    /// - #rotateRadians(float)
    public void rotate(float angle) {
        impl.rotate(nativeGraphics, angle);
    }

    /// RRotates the coordinate system around a radian angle using the affine transform
    ///
    /// #### Parameters
    ///
    /// - `angle`: the rotation angle in radians about graphics context's translated origin.
    ///
    public void rotateRadians(float angle) {
        rotateRadians(angle, 0, 0);
    }

    /// Rotates the coordinate system around a radian angle using the affine transform
    ///
    /// #### Parameters
    ///
    /// - `angle`: the rotation angle in radians
    ///
    /// - `pivotX`: the pivot point In absolute coordinates.
    ///
    /// - `pivotY`: the pivot point In absolute coordinates.
    ///
    /// #### Deprecated
    ///
    /// @deprecated The behaviour of this method is inconsistent with the rest of the API, in that the pivotX and pivotY parameters
    /// are expressed in absolute screen coordinates and don't take into account the current Graphics context's translation.  Prefer
    /// to use `int, int)` whose pivot coordinates are relative to the current translation.
    ///
    /// #### See also
    ///
    /// - #rotateRadians(float, int, int)
    public void rotate(float angle, int pivotX, int pivotY) {
        impl.rotate(nativeGraphics, angle, pivotX, pivotY);
    }

    /// Rotates the coordinate system around a radian angle using the affine transform
    ///
    /// #### Parameters
    ///
    /// - `angle`: the rotation angle in radians
    ///
    /// - `pivotX`: the pivot point relative to the current graphics context's translation.
    ///
    /// - `pivotY`: the pivot point relative to the current graphics context's translation.
    ///
    public void rotateRadians(float angle, int pivotX, int pivotY) {
        impl.rotate(nativeGraphics, angle, pivotX + xTranslate, pivotY + yTranslate);
    }

    /// Shear the graphics coordinate system using the affine transform
    ///
    /// #### Parameters
    ///
    /// - `x`: shear factor for x
    ///
    /// - `y`: shear factor for y
    public void shear(float x, float y) {
        impl.shear(nativeGraphics, x, y);
    }

    /// Starts accessing the native graphics in the underlying OS, when accessing
    /// the native graphics Codename One shouldn't be used! The native graphics is unclipped
    /// and untranslated by default and its the responsibility of the caller to clip/translate
    /// appropriately.
    ///
    /// When finished with the native graphics it is essential to **invoke endNativeGraphicsAccess**
    ///
    /// #### Returns
    ///
    /// an instance of the underlying native graphics object
    public Object beginNativeGraphicsAccess() {
        if (nativeGraphicsState != null) {
            throw new IllegalStateException("beginNativeGraphicsAccess invoked twice in a row");
        }
        Boolean a = Boolean.FALSE;
        Boolean b = Boolean.FALSE;
        if (isAntiAliasedText()) {
            b = Boolean.TRUE;
        }
        if (isAntiAliased()) {
            a = Boolean.TRUE;
        }

        nativeGraphicsState = new Object[]{
                Integer.valueOf(getTranslateX()),
                Integer.valueOf(getTranslateY()),
                Integer.valueOf(getColor()),
                Integer.valueOf(getAlpha()),
                Integer.valueOf(getClipX()),
                Integer.valueOf(getClipY()),
                Integer.valueOf(getClipWidth()),
                Integer.valueOf(getClipHeight()),
                a, b
        };
        translate(-getTranslateX(), -getTranslateY());
        setAlpha(255);
        setClip(0, 0, Display.getInstance().getDisplayWidth(), Display.getInstance().getDisplayHeight());
        return nativeGraphics;
    }

    /// Invoke this to restore Codename One's graphics settings into the native graphics
    public void endNativeGraphicsAccess() {
        translate(((Integer) nativeGraphicsState[0]).intValue(), ((Integer) nativeGraphicsState[1]).intValue());
        setColor(((Integer) nativeGraphicsState[2]).intValue());
        setAlpha(((Integer) nativeGraphicsState[3]).intValue());
        setClip(((Integer) nativeGraphicsState[4]).intValue(),
                ((Integer) nativeGraphicsState[5]).intValue(),
                ((Integer) nativeGraphicsState[6]).intValue(),
                ((Integer) nativeGraphicsState[7]).intValue());
        setAntiAliased(((Boolean) nativeGraphicsState[8]).booleanValue());
        setAntiAliasedText(((Boolean) nativeGraphicsState[9]).booleanValue());
        nativeGraphicsState = null;
    }

    /// Allows an implementation to optimize image tiling rendering logic
    ///
    /// #### Parameters
    ///
    /// - `img`: the image
    ///
    /// - `x`: coordinate to tile the image along
    ///
    /// - `y`: coordinate to tile the image along
    ///
    /// - `w`: coordinate to tile the image along
    ///
    /// - `h`: coordinate to tile the image along
    public void tileImage(Image img, int x, int y, int w, int h) {
        if (img.requiresDrawImage()) {
            int iW = img.getWidth();
            int iH = img.getHeight();
            int clipX = getClipX();
            int clipW = getClipWidth();
            int clipY = getClipY();
            int clipH = getClipHeight();
            clipRect(x, y, w, h);
            for (int xPos = 0; xPos <= w; xPos += iW) {
                for (int yPos = 0; yPos < h; yPos += iH) {
                    int actualX = xPos + x;
                    int actualY = yPos + y;
                    if (actualX > clipX + clipW) {
                        continue;
                    }
                    if (actualX + iW < clipX) {
                        continue;
                    }
                    if (actualY > clipY + clipH) {
                        continue;
                    }
                    if (actualY + iH < clipY) {
                        continue;
                    }
                    drawImage(img, actualX, actualY);
                }
            }
            setClip(clipX, clipY, clipW, clipH);
        } else {
            impl.tileImage(nativeGraphics, img.getImage(), x + xTranslate, y + yTranslate, w, h);
        }
    }

    /// Returns the affine X scale
    ///
    /// #### Returns
    ///
    /// the current scale
    public float getScaleX() {
        return scaleX;
    }

    /// Returns the affine Y scale
    ///
    /// #### Returns
    ///
    /// the current scale
    public float getScaleY() {
        return scaleY;
    }

    /// Draws a peer component.  This doesn't actually draw anything, it just activates
    /// the front graphics buffer and begins redirecting drawing operations to that buffer.
    ///
    /// This is only used on platforms where `CodenameOneImplementation#isFrontGraphicsSupported()` is enabled.
    ///
    /// #### Parameters
    ///
    /// - `peer`: The peer component to be drawn.
    void drawPeerComponent(PeerComponent peer) {
        if (paintPeersBehind) {
            clearRectImpl(peer.getAbsoluteX(), peer.getAbsoluteY(), peer.getWidth(), peer.getHeight());
        }

    }

    /// Gets the current rendering hints for this context.
    ///
    /// #### Returns
    ///
    /// The rendering hints.
    ///
    /// #### See also
    ///
    /// - #RENDERING_HINT_FAST
    public int getRenderingHints() {
        return impl.getRenderingHints(nativeGraphics);
    }

    /// Sets rendering hints for this context.
    ///
    /// #### Parameters
    ///
    /// - `hints`: int of rendering hints produced by logical AND on all applicable hints.
    ///
    /// #### See also
    ///
    /// - #RENDERING_HINT_FAST
    ///
    /// - #getRenderingHints()
    public void setRenderingHints(int hints) {
        impl.setRenderingHints(nativeGraphics, hints);
    }
}
