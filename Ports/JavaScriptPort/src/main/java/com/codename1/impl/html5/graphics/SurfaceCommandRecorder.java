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

import com.codename1.html5.js.canvas.CanvasGradient;
import com.codename1.html5.js.canvas.CanvasImageSource;
import com.codename1.html5.js.canvas.CanvasPattern;
import com.codename1.html5.js.canvas.CanvasRenderingContext2D;
import com.codename1.html5.js.canvas.ImageData;
import com.codename1.html5.js.canvas.TextMetrics;
import com.codename1.html5.js.dom.HTMLCanvasElement;
import com.codename1.html5.js.dom.HTMLImageElement;
import java.util.ArrayList;
import java.util.List;

/**
 * Records every canvas drawing call as a flat, self-contained COMMAND STREAM
 * targeting an opaque worker-assigned <em>surface id</em> -- instead of
 * round-tripping each call to a {@code CanvasRenderingContext2D} host-ref on the
 * main thread.
 *
 * <p>This is the keystone of the surface-id render bridge. The worker (Java)
 * side never holds a canvas or rendering-context proxy: it allocates surface
 * ids itself, records draw ops into the three parallel buffers below, and flushes
 * them <em>fire-and-forget</em> to the host, which keeps the id&rarr;{canvas,ctx}
 * lookup table and replays the stream against the real context. Only
 * {@code getRGB} (readPixels) ever crosses back. This removes the per-mutable-image
 * {@code getContext()} round-trip storm (the "Number 667" host-ref staleness) and
 * the lost-response parks it caused, because nothing the renderer issues waits on
 * a response.</p>
 *
 * <p>Because every {@link ExecutableOp} already decomposes into primitive canvas
 * calls ({@code save}/{@code setFillStyle}/{@code rect}/{@code fill}/{@code restore}),
 * this recorder simply implements {@link CanvasRenderingContext2D} and the op
 * classes record into it unchanged. The host-side replayer
 * (browser_bridge.js {@code __cn1_surface_flush__}) mirrors the opcode switch
 * below; <b>the two MUST stay in sync</b>.</p>
 *
 * <p>Buffer layout: a command is one entry in {@link #ops} (the opcode) plus a
 * fixed, opcode-known number of doubles consumed from {@link #nums} and objects
 * (strings / host-ref markers) consumed from {@link #objs}, in order.</p>
 */
public final class SurfaceCommandRecorder implements CanvasRenderingContext2D {
    // --- Opcodes. MUST mirror browser_bridge.js SURF_OP_* exactly. ---
    public static final int OP_SAVE = 1;
    public static final int OP_RESTORE = 2;
    public static final int OP_SCALE = 3;            // 2 nums
    public static final int OP_ROTATE = 4;           // 1 num
    public static final int OP_TRANSLATE = 5;        // 2 nums
    public static final int OP_TRANSFORM = 6;        // 6 nums
    public static final int OP_SET_TRANSFORM = 7;    // 6 nums
    public static final int OP_SET_GLOBAL_ALPHA = 8; // 1 num
    public static final int OP_SET_GCO = 9;          // 1 str
    public static final int OP_SET_FILL_COLOR = 10;  // 1 str
    public static final int OP_SET_STROKE_COLOR = 11;// 1 str
    public static final int OP_SET_LINE_WIDTH = 12;  // 1 num
    public static final int OP_SET_LINE_CAP = 13;    // 1 str
    public static final int OP_SET_LINE_JOIN = 14;   // 1 str
    public static final int OP_SET_MITER_LIMIT = 15; // 1 num
    public static final int OP_SET_FONT = 16;        // 1 str
    public static final int OP_SET_TEXT_ALIGN = 17;  // 1 str
    public static final int OP_SET_TEXT_BASELINE = 18;// 1 str
    public static final int OP_SET_DIRECTION = 44;   // 1 str
    public static final int OP_SET_SHADOW_COLOR = 19;// 1 str
    public static final int OP_SET_SHADOW_BLUR = 20; // 1 num
    public static final int OP_SET_SHADOW_OFFX = 21; // 1 num
    public static final int OP_SET_SHADOW_OFFY = 22; // 1 num
    public static final int OP_SET_FILTER = 23;      // 1 str
    public static final int OP_CLEAR_RECT = 24;      // 4 nums
    public static final int OP_FILL_RECT = 25;       // 4 nums
    public static final int OP_STROKE_RECT = 26;     // 4 nums
    public static final int OP_BEGIN_PATH = 27;
    public static final int OP_CLOSE_PATH = 28;
    public static final int OP_MOVE_TO = 29;         // 2 nums
    public static final int OP_LINE_TO = 30;         // 2 nums
    public static final int OP_QUAD_TO = 31;         // 4 nums
    public static final int OP_BEZIER_TO = 32;       // 6 nums
    public static final int OP_ARC = 33;             // 6 nums (last = counterclockwise 0/1)
    public static final int OP_ARC_TO = 34;          // 5 nums
    public static final int OP_ELLIPSE = 35;         // 7 nums
    public static final int OP_RECT = 36;            // 4 nums
    public static final int OP_FILL = 37;
    public static final int OP_STROKE = 38;
    public static final int OP_CLIP = 39;
    public static final int OP_FILL_TEXT = 40;       // 3 nums (x,y,maxWidth; maxWidth<0 = none) + 1 str
    public static final int OP_STROKE_TEXT = 41;     // 3 nums + 1 str
    public static final int OP_SET_LINE_DASH_OFFSET = 42; // 1 num
    public static final int OP_SET_LINE_DASH = 43;   // 1 num (count) + count nums
    // Gradients: created host-side into a "current gradient" register.
    public static final int OP_CREATE_LINEAR_GRADIENT = 50; // 4 nums
    public static final int OP_CREATE_RADIAL_GRADIENT = 51; // 6 nums
    public static final int OP_ADD_COLOR_STOP = 52;  // 1 num (offset) + 1 str (color)
    public static final int OP_SET_FILL_GRADIENT = 53;
    public static final int OP_SET_STROKE_GRADIENT = 54;
    // Patterns: created host-side from an image host-ref into a register.
    public static final int OP_CREATE_PATTERN = 55;  // 1 obj (image ref) + 1 str (repetition)
    public static final int OP_SET_FILL_PATTERN = 56;
    public static final int OP_CREATE_PATTERN_SURFACE = 57; // 1 num (srcSurfaceId) + 1 str (repetition)
    // Images. The image is referenced by HOST-REF MARKER (loaded images stay
    // host-side resources; never transported back to the worker) carried as an
    // obj arg. drawImage variants by destination/source arity:
    public static final int OP_DRAW_IMAGE_XY = 60;     // 1 obj + 2 nums
    public static final int OP_DRAW_IMAGE_XYWH = 61;   // 1 obj + 4 nums
    public static final int OP_DRAW_IMAGE_SRCDST = 62; // 1 obj + 8 nums
    // Blit another SURFACE (mutable image) onto this surface, referenced by its
    // worker-assigned surface id. This is how drawing a mutable image onto the
    // display (or another mutable image) crosses -- no host-ref, just ids.
    public static final int OP_BLIT_SURFACE_XY = 70;   // 1 num (srcSurfaceId) + 2 nums
    public static final int OP_BLIT_SURFACE_XYWH = 71; // 1 num (srcSurfaceId) + 4 nums
    public static final int OP_BLIT_SURFACE_SRCDST = 72; // 1 num (srcSurfaceId) + 8 nums

    // In-place backdrop blur of the surface's OWN pixels (backdrop-filter):
    // the host clips to the region (rect / rounded / capsule via the
    // cornerRadius num: 0 / >0 / -1) and redraws its canvas through
    // ctx.filter = blur(sigma). Rides the command stream so it stays ordered
    // between the draws it must blur and the tint painted above it - a
    // side-channel host call would race the flush.
    public static final int OP_BLUR_SELF_REGION = 80;  // 6 nums (x, y, w, h, sigmaPx, cornerRadius)

    // In-place iOS 26 selection-DROP lens. The host mirrors JavaSE's per-pixel
    // lens, including aberration and luminance-keyed tint.
    // 9 nums: x, y, w, h, cornerRadius, magnify, aberration, tintColor,
    // tintStrength.
    public static final int OP_LENS_SELF_REGION = 81;

    // Complete named Liquid Glass material: affine colour transform + blur +
    // rounded shape optics. 11 nums: x, y, w, h, blurRadius, cornerRadius,
    // saturation, scale, offset, refraction, specular.
    public static final int OP_GLASS_SELF_REGION = 82;

    // Graphics.colorMatrixRegion: recolours the surface's own pixels through a
    // 3x4 colour matrix, see com.codename1.ui.plaf.ColorMatrixBlend. 20 nums:
    // x, y, w, h, cornerRadius, amount, the 12 matrix floats, maskKind (one of
    // the COLOR_MATRIX_MASK_* values) and maskSurfaceId; plus ALWAYS 1 obj,
    // the mask image's host-ref marker or null. The mask travels the way a
    // drawImage source does: a loaded image as its host-ref, a mutable image
    // by its surface id (flushed first, like a blit).
    public static final int OP_COLOR_MATRIX_SELF_REGION = 83;

    /** No mask: the whole region (times the shape) is recoloured. */
    public static final int COLOR_MATRIX_MASK_NONE = 0;
    /** The mask is a loaded image, carried in the op's obj slot. */
    public static final int COLOR_MATRIX_MASK_IMAGE = 1;
    /** The mask is another surface, named by the maskSurfaceId num. */
    public static final int COLOR_MATRIX_MASK_SURFACE = 2;

    // Text-layer DOM mutations. The layer renders text as real DOM above the canvas, so a frame
    // is only coherent if its elements and its pixels are applied together. Riding the command
    // stream is what guarantees that: the host applies these inside the same task that replays
    // the draws, in the order the paint recorded them. Issued as side-channel writes instead
    // they land an animation frame before the pixels they belong to, which shows as text that
    // blanks out or is drawn twice. OP_BLUR_SELF_REGION rides the stream for the same reason.
    // See TextLayerOp.
    public static final int OP_TEXT_ATTACH = 90;   // 2 objs: container, child
    public static final int OP_TEXT_DETACH = 91;   // 2 objs: container, child
    public static final int OP_TEXT_CLIP_CSS = 92; // 1 obj (element) + 1 str (cssText)
    public static final int OP_TEXT_RUN_CSS = 93;  // 1 obj (element) + 1 str (cssText)
    public static final int OP_TEXT_CONTENT = 94;  // 1 obj (element) + 1 str (text)
    public static final int OP_TEXT_CLEAR = 95;    // 1 obj (container)
    public static final int OP_TEXT_ORDER = 98; // 1 obj (clip) + 1 str (component/run order)
    public static final int OP_TEXT_SCROLL = 97; // 1 obj (editor) + 1 str (scrollTop)
    public static final int OP_TEXT_DISPLAY = 96;  // 1 obj (container) + 1 str (display)

    private int[] ops = new int[64];
    private int opCount;
    private double[] nums = new double[256];
    private int numCount;
    private Object[] objs = new Object[32];
    private int objCount;

    /**
     * The images whose pixels the recorded commands use.
     *
     * <p>A command has a surface id or the marker of an image element, never the image. An image
     * that nobody else holds can be collected before the batch is sent, and its finalizer has the
     * host release the pixels: the command then draws nothing. Each surface holds its own, because
     * one that is only drawn into is sent when it is first shown, any number of frames later.</p>
     */
    private final List<Object> sources = new ArrayList<Object>();

    private final RecGradient gradientToken = new RecGradient();
    private final RecPattern patternToken = new RecPattern();

    public SurfaceCommandRecorder() {
    }

    // --- buffer plumbing ---
    private void op(int code) {
        if (opCount == ops.length) {
            int[] n = new int[ops.length * 2];
            System.arraycopy(ops, 0, n, 0, ops.length);
            ops = n;
        }
        ops[opCount++] = code;
    }

    private void num(double v) {
        if (numCount == nums.length) {
            double[] n = new double[nums.length * 2];
            System.arraycopy(nums, 0, n, 0, nums.length);
            nums = n;
        }
        nums[numCount++] = v;
    }

    private void obj(Object v) {
        if (objCount == objs.length) {
            Object[] n = new Object[objs.length * 2];
            System.arraycopy(objs, 0, n, 0, objs.length);
            objs = n;
        }
        objs[objCount++] = v;
    }

    /**
     * Record a text-layer DOM mutation into this stream.
     *
     * <p>Arguments travel as object slots, which the flush native already marshals correctly
     * for both kinds involved here: a Java String becomes a native string, and an element
     * becomes the host reference it already is. Nothing is read back.</p>
     *
     * @param kind one of the {@code OP_TEXT_*} opcodes
     * @param target the element the mutation applies to
     * @param child the element being attached or detached, null for the other kinds
     * @param value the CSS declaration or text content, null for the other kinds
     */
    public void textLayerMutation(int kind, Object target, Object child, String value) {
        op(kind);
        switch (kind) {
            case OP_TEXT_ATTACH:
            case OP_TEXT_DETACH:
                obj(target);
                obj(child);
                break;
            case OP_TEXT_CLEAR:
                obj(target);
                break;
            default:
                obj(target);
                obj(value);
                break;
        }
    }

    /** Keeps an image that the next command uses alive until the batch was sent. */
    public void retain(Object source) {
        // Tiles draw one image many times in a row.
        if (sources.isEmpty() || sources.get(sources.size() - 1) != source) {
            sources.add(source);
        }
    }

    /** True if anything was recorded since the last {@link #reset()}. */
    public boolean isEmpty() {
        return opCount == 0;
    }

    /** Drop all recorded commands (after a flush, or when a surface is cleared). */
    public void reset() {
        opCount = 0;
        numCount = 0;
        // Null out object slots so flushed host-ref markers / strings don't pin
        // memory for the life of the recorder.
        for (int i = 0; i < objCount; i++) {
            objs[i] = null;
        }
        objCount = 0;
        sources.clear();
    }

    // --- flush accessors (read by HTML5Implementation native flush) ---
    public int[] opcodeBuffer() { return ops; }
    public int opcodeCount() { return opCount; }
    public double[] numBuffer() { return nums; }
    public int numCountValue() { return numCount; }
    public Object[] objBuffer() { return objs; }
    public int objCountValue() { return objCount; }

    /**
     * Record a blit of another surface (a mutable image) onto this surface.
     * {@code w}/{@code h} of {@code -1} means natural-size draw.
     */
    public void blitSurface(int srcSurfaceId, int x, int y, int w, int h) {
        if (w == -1 || h == -1) {
            op(OP_BLIT_SURFACE_XY);
            num(srcSurfaceId); num(x); num(y);
        } else {
            // Cull a zero/negative-area blit -- it copies nothing to the dest.
            if (w <= 0 || h <= 0) { return; }
            op(OP_BLIT_SURFACE_XYWH);
            num(srcSurfaceId); num(x); num(y); num(w); num(h);
        }
    }

    public void blitSurface(int srcSurfaceId, int sx, int sy, int sw, int sh,
            int dx, int dy, int dw, int dh) {
        // Cull when the source or dest area collapses -- nothing is copied.
        if (sw <= 0 || sh <= 0 || dw <= 0 || dh <= 0) { return; }
        op(OP_BLIT_SURFACE_SRCDST);
        num(srcSurfaceId);
        num(sx); num(sy); num(sw); num(sh);
        num(dx); num(dy); num(dw); num(dh);
    }

    /** Create a fill pattern from another surface (a mutable image). */
    public CanvasPattern createPatternFromSurface(int srcSurfaceId, String repetition) {
        op(OP_CREATE_PATTERN_SURFACE); num(srcSurfaceId); obj(repetition);
        return patternToken;
    }

    // ============ CanvasRenderingContext2D ============

    @Override public HTMLCanvasElement getCanvas() { return null; }

    @Override public void save() { op(OP_SAVE); }
    @Override public void restore() { op(OP_RESTORE); }
    @Override public void scale(double x, double y) { op(OP_SCALE); num(x); num(y); }
    @Override public void rotate(double angle) { op(OP_ROTATE); num(angle); }
    @Override public void translate(double x, double y) { op(OP_TRANSLATE); num(x); num(y); }
    @Override public void transform(double a, double b, double c, double d, double e, double f) {
        op(OP_TRANSFORM); num(a); num(b); num(c); num(d); num(e); num(f);
    }
    @Override public void setTransform(double a, double b, double c, double d, double e, double f) {
        op(OP_SET_TRANSFORM); num(a); num(b); num(c); num(d); num(e); num(f);
    }
    @Override public void setGlobalAlpha(double alpha) { op(OP_SET_GLOBAL_ALPHA); num(alpha); }
    @Override public double getGlobalAlpha() { return 1.0; }
    @Override public void setGlobalCompositeOperation(String operation) { op(OP_SET_GCO); obj(operation); }
    @Override public String getGlobalCompositeOperation() { return "source-over"; }
    @Override public void setFillStyle(String style) { op(OP_SET_FILL_COLOR); obj(style); }
    @Override public void setFillStyle(CanvasPattern pattern) { op(OP_SET_FILL_PATTERN); }
    @Override public void setFillStyle(CanvasGradient gradient) { op(OP_SET_FILL_GRADIENT); }
    @Override public String getFillStyle() { return "#000000"; }
    @Override public void setStrokeStyle(String style) { op(OP_SET_STROKE_COLOR); obj(style); }
    @Override public void setStrokeStyle(CanvasPattern pattern) { op(OP_SET_FILL_PATTERN); }
    @Override public String getStrokeStyle() { return "#000000"; }
    @Override public void setLineWidth(double width) { op(OP_SET_LINE_WIDTH); num(width); }
    @Override public double getLineWidth() { return 1.0; }
    @Override public void setLineCap(String cap) { op(OP_SET_LINE_CAP); obj(cap); }
    @Override public String getLineCap() { return "butt"; }
    @Override public void setLineJoin(String join) { op(OP_SET_LINE_JOIN); obj(join); }
    @Override public String getLineJoin() { return "miter"; }
    @Override public void setMiterLimit(double limit) { op(OP_SET_MITER_LIMIT); num(limit); }
    @Override public double getMiterLimit() { return 10.0; }
    @Override public void setFont(String font) { op(OP_SET_FONT); obj(font); }
    @Override public String getFont() { return "10px sans-serif"; }
    @Override public void setTextAlign(String align) { op(OP_SET_TEXT_ALIGN); obj(align); }
    @Override public String getTextAlign() { return "start"; }
    @Override public void setDirection(String direction) { op(OP_SET_DIRECTION); obj(direction); }
    @Override public String getDirection() { return "ltr"; }
    @Override public void setTextBaseline(String baseline) { op(OP_SET_TEXT_BASELINE); obj(baseline); }
    @Override public String getTextBaseline() { return "alphabetic"; }
    @Override public void setShadowColor(String color) { op(OP_SET_SHADOW_COLOR); obj(color); }
    @Override public String getShadowColor() { return "rgba(0,0,0,0)"; }
    @Override public void setShadowBlur(double blur) { op(OP_SET_SHADOW_BLUR); num(blur); }
    @Override public double getShadowBlur() { return 0.0; }
    @Override public void setShadowOffsetX(double offset) { op(OP_SET_SHADOW_OFFX); num(offset); }
    @Override public double getShadowOffsetX() { return 0.0; }
    @Override public void setShadowOffsetY(double offset) { op(OP_SET_SHADOW_OFFY); num(offset); }
    @Override public double getShadowOffsetY() { return 0.0; }
    @Override public void setFilter(String filter) { op(OP_SET_FILTER); obj(filter); }

    /** Records an in-place backdrop blur of this surface's own pixels; see OP_BLUR_SELF_REGION. */
    public void blurSelfRegion(double x, double y, double w, double h, double sigmaPx, double cornerRadius) {
        op(OP_BLUR_SELF_REGION); num(x); num(y); num(w); num(h); num(sigmaPx); num(cornerRadius);
    }

    /** Records an in-place selection-drop lens; see OP_LENS_SELF_REGION. */
    public void lensSelfRegion(double x, double y, double w, double h, double cornerRadius,
            double magnify, double aberration, int tintColor, double tintStrength) {
        op(OP_LENS_SELF_REGION);
        num(x); num(y); num(w); num(h); num(cornerRadius); num(magnify);
        num(aberration); num(tintColor); num(tintStrength);
    }

    /**
     * Records an in-place colour matrix; see OP_COLOR_MATRIX_SELF_REGION. A
     * matrix shorter than 12 floats is padded with zeros so the fixed arity the
     * host reads never desyncs the ops behind this one.
     */
    public void colorMatrixSelfRegion(double x, double y, double w, double h, float[] matrix,
            double cornerRadius, double amount, int maskKind, int maskSurfaceId, Object maskImage) {
        op(OP_COLOR_MATRIX_SELF_REGION);
        num(x); num(y); num(w); num(h); num(cornerRadius); num(amount);
        for (int i = 0; i < 12; i++) {
            num(matrix != null && i < matrix.length ? matrix[i] : 0);
        }
        num(maskKind); num(maskSurfaceId);
        obj(maskKind == COLOR_MATRIX_MASK_IMAGE ? maskImage : null);
    }

    /** Records a complete in-place Liquid Glass material; see OP_GLASS_SELF_REGION. */
    public void glassSelfRegion(double x, double y, double w, double h, double blurRadius,
            double cornerRadius, double saturation, double scale, double offset,
            double refraction, double specular, double curve, double curveMid,
            double outline) {
        op(OP_GLASS_SELF_REGION);
        num(x); num(y); num(w); num(h); num(blurRadius); num(cornerRadius);
        num(saturation); num(scale); num(offset); num(refraction); num(specular);
        num(curve); num(curveMid); num(outline);
    }
    @Override public String getFilter() { return "none"; }
    @Override public void clearRect(double x, double y, double width, double height) {
        // Cull provable no-ops: a zero/negative-area rect paints nothing, so do
        // not record (and later ship across the bridge) an op that cannot change
        // a pixel. NaN is left alone (NaN <= 0 is false) so any genuinely
        // unexpected value still reaches the host unchanged.
        if (width <= 0 || height <= 0) { return; }
        op(OP_CLEAR_RECT); num(x); num(y); num(width); num(height);
    }
    @Override public void fillRect(double x, double y, double width, double height) {
        if (width <= 0 || height <= 0) { return; }
        op(OP_FILL_RECT); num(x); num(y); num(width); num(height);
    }
    @Override public void strokeRect(double x, double y, double width, double height) {
        // A zero-area stroke rect still draws its outline at width=0 OR height=0
        // (a line), so only cull when BOTH collapse to a point.
        if (width <= 0 && height <= 0) { return; }
        op(OP_STROKE_RECT); num(x); num(y); num(width); num(height);
    }
    @Override public void beginPath() { op(OP_BEGIN_PATH); }
    @Override public void closePath() { op(OP_CLOSE_PATH); }
    @Override public void moveTo(double x, double y) { op(OP_MOVE_TO); num(x); num(y); }
    @Override public void lineTo(double x, double y) { op(OP_LINE_TO); num(x); num(y); }
    @Override public void quadraticCurveTo(double cpx, double cpy, double x, double y) {
        op(OP_QUAD_TO); num(cpx); num(cpy); num(x); num(y);
    }
    @Override public void bezierCurveTo(double cp1x, double cp1y, double cp2x, double cp2y, double x, double y) {
        op(OP_BEZIER_TO); num(cp1x); num(cp1y); num(cp2x); num(cp2y); num(x); num(y);
    }
    @Override public void arc(double x, double y, double radius, double startAngle, double endAngle) {
        op(OP_ARC); num(x); num(y); num(radius); num(startAngle); num(endAngle); num(0);
    }
    @Override public void arc(double x, double y, double radius, double startAngle, double endAngle, boolean counterclockwise) {
        op(OP_ARC); num(x); num(y); num(radius); num(startAngle); num(endAngle); num(counterclockwise ? 1 : 0);
    }
    @Override public void arcTo(double x1, double y1, double x2, double y2, double radius) {
        op(OP_ARC_TO); num(x1); num(y1); num(x2); num(y2); num(radius);
    }
    @Override public void ellipse(double x, double y, double radiusX, double radiusY, double rotation, double startAngle, double endAngle) {
        op(OP_ELLIPSE); num(x); num(y); num(radiusX); num(radiusY); num(rotation); num(startAngle); num(endAngle);
    }
    @Override public void rect(double x, double y, double width, double height) {
        op(OP_RECT); num(x); num(y); num(width); num(height);
    }
    @Override public void fill() { op(OP_FILL); }
    @Override public void stroke() { op(OP_STROKE); }
    @Override public void clip() { op(OP_CLIP); }
    @Override public boolean isPointInPath(double x, double y) { return false; }
    @Override public void fillText(String text, double x, double y) {
        op(OP_FILL_TEXT); num(x); num(y); num(-1); obj(text);
    }
    @Override public void fillText(String text, double x, double y, double maxWidth) {
        op(OP_FILL_TEXT); num(x); num(y); num(maxWidth); obj(text);
    }
    @Override public void strokeText(String text, double x, double y) {
        op(OP_STROKE_TEXT); num(x); num(y); num(-1); obj(text);
    }
    @Override public void strokeText(String text, double x, double y, double maxWidth) {
        op(OP_STROKE_TEXT); num(x); num(y); num(maxWidth); obj(text);
    }
    // Measurement / pixel-readback never happen on the replay path. stringWidth
    // uses the worker-side OffscreenCanvas fast path; getRGB uses readPixels.
    @Override public TextMetrics measureText(String text) {
        throw new UnsupportedOperationException("measureText not available on a recording surface");
    }
    @Override public ImageData createImageData(double width, double height) {
        throw new UnsupportedOperationException("createImageData not available on a recording surface");
    }
    @Override public ImageData getImageData(double x, double y, double width, double height) {
        throw new UnsupportedOperationException("getImageData not available on a recording surface");
    }
    @Override public void putImageData(ImageData imageData, double x, double y) {
        throw new UnsupportedOperationException("putImageData not available on a recording surface");
    }
    @Override public void putImageData(ImageData imageData, double dx, double dy, double dirtyX, double dirtyY, double dirtyWidth, double dirtyHeight) {
        throw new UnsupportedOperationException("putImageData not available on a recording surface");
    }
    @Override public void drawImage(HTMLImageElement image, double dx, double dy) {
        op(OP_DRAW_IMAGE_XY); obj(image); num(dx); num(dy);
    }
    @Override public void drawImage(HTMLImageElement image, double dx, double dy, double dWidth, double dHeight) {
        if (dWidth <= 0 || dHeight <= 0) { return; }
        op(OP_DRAW_IMAGE_XYWH); obj(image); num(dx); num(dy); num(dWidth); num(dHeight);
    }
    @Override public void drawImage(HTMLImageElement image, double sx, double sy, double sWidth, double sHeight, double dx, double dy, double dWidth, double dHeight) {
        if (sWidth <= 0 || sHeight <= 0 || dWidth <= 0 || dHeight <= 0) { return; }
        op(OP_DRAW_IMAGE_SRCDST); obj(image); num(sx); num(sy); num(sWidth); num(sHeight); num(dx); num(dy); num(dWidth); num(dHeight);
    }
    @Override public void drawImage(HTMLCanvasElement canvas, double dx, double dy) {
        op(OP_DRAW_IMAGE_XY); obj(canvas); num(dx); num(dy);
    }
    @Override public void drawImage(HTMLCanvasElement canvas, double dx, double dy, double dWidth, double dHeight) {
        if (dWidth <= 0 || dHeight <= 0) { return; }
        op(OP_DRAW_IMAGE_XYWH); obj(canvas); num(dx); num(dy); num(dWidth); num(dHeight);
    }
    @Override public void drawImage(HTMLCanvasElement canvas, double sx, double sy, double sWidth, double sHeight, double dx, double dy, double dWidth, double dHeight) {
        if (sWidth <= 0 || sHeight <= 0 || dWidth <= 0 || dHeight <= 0) { return; }
        op(OP_DRAW_IMAGE_SRCDST); obj(canvas); num(sx); num(sy); num(sWidth); num(sHeight); num(dx); num(dy); num(dWidth); num(dHeight);
    }
    @Override public void drawImage(CanvasImageSource image, double dx, double dy, double dWidth, double dHeight) {
        if (dWidth <= 0 || dHeight <= 0) { return; }
        op(OP_DRAW_IMAGE_XYWH); obj(image); num(dx); num(dy); num(dWidth); num(dHeight);
    }
    @Override public void setImageData(ImageData imageData) {
        throw new UnsupportedOperationException("setImageData not available on a recording surface");
    }
    @Override public CanvasPattern createPattern(Object image, String repetition) {
        op(OP_CREATE_PATTERN); obj(image); obj(repetition);
        return patternToken;
    }
    @Override public CanvasGradient createLinearGradient(double x0, double y0, double x1, double y1) {
        op(OP_CREATE_LINEAR_GRADIENT); num(x0); num(y0); num(x1); num(y1);
        return gradientToken;
    }
    @Override public CanvasGradient createRadialGradient(double x0, double y0, double r0, double x1, double y1, double r1) {
        op(OP_CREATE_RADIAL_GRADIENT); num(x0); num(y0); num(r0); num(x1); num(y1); num(r1);
        return gradientToken;
    }
    @Override public void setLineDash(double[] segments) {
        op(OP_SET_LINE_DASH);
        int n = segments == null ? 0 : segments.length;
        num(n);
        for (int i = 0; i < n; i++) {
            num(segments[i]);
        }
    }
    @Override public double[] getLineDash() { return new double[0]; }
    @Override public void setLineDashOffset(double offset) { op(OP_SET_LINE_DASH_OFFSET); num(offset); }
    @Override public double getLineDashOffset() { return 0.0; }

    // The gradient/pattern tokens carry no state -- they're positional markers in
    // the command stream. The host's "current gradient/pattern register" model
    // works because each op builds, fills, and uses its gradient in order.
    private final class RecGradient implements CanvasGradient {
        @Override public void addColorStop(double offset, String color) {
            op(OP_ADD_COLOR_STOP); num(offset); obj(color);
        }
    }

    private final class RecPattern implements CanvasPattern {
        @Override public void setTransform(double a, double b, double c, double d, double e, double f) {
            // Pattern transforms are unused by the CN1 renderer; ignore.
        }
    }
}
