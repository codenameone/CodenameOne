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
package com.codename1.ai.edit;

import com.codename1.ai.GenerateImageRequest;
import com.codename1.ai.ImageGenerator;
import com.codename1.ai.vision.SegmentationMask;
import com.codename1.ai.vision.SelfieSegmenter;
import com.codename1.ai.vision.VisionImage;
import com.codename1.art.AdjustmentNode;
import com.codename1.art.ArtDocument;
import com.codename1.art.ArtModel;
import com.codename1.art.ArtNode;
import com.codename1.art.GroupNode;
import com.codename1.art.Matrix;
import com.codename1.art.Raster;
import com.codename1.art.RasterNode;
import com.codename1.art.ShapeNode;
import com.codename1.art.SolidPaint;
import com.codename1.art.TextNode;
import com.codename1.art.TextRun;
import com.codename1.art.effects.Effect;
import com.codename1.art.effects.Effects;
import com.codename1.camera.FrameFormat;
import com.codename1.ui.Image;
import com.codename1.util.AsyncResource;
import com.codename1.util.SuccessCallback;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The standard operations of an `EditSession`: the canvas (crop, rotate, resize), layers
/// (move, scale, rotate, flip, opacity, order, delete, duplicate), color (adjust, filter,
/// any `art.effects` effect), text and shapes, AI (background removal, image generation)
/// and the video timeline (trim, split, move, volume).
///
/// Coordinates are document units, angles are degrees clockwise, times are milliseconds.
/// An operation without a layer `id` applies to the whole canvas where that makes sense:
/// `adjust` and `filter` then add adjustment layers on top, so everything below changes
/// and the edit stays reversible.
public final class EditOperations {
    /// The filter names `filter` accepts.
    static final String[] FILTERS = {"none", "mono", "sepia", "noir", "warm", "cool", "vivid",
        "fade", "vintage", "dramatic", "invert"};

    /// The settings `adjust` accepts. Each is kept separately, so setting one leaves the
    /// others as they were.
    static final String[] ADJUSTMENTS = {"brightness", "contrast", "saturation", "vibrance", "lightness",
        "hue", "exposure", "gamma", "temperature"};

    private static final String ADJUST_PREFIX = "adjust:";
    private static final String KEY = "cn1.key";
    private static final String FILTER_PREFIX = "filter:";
    private static final String SOURCE = "cn1.source";

    private EditOperations() {
    }

    /// A new list holding every standard operation.
    public static List<EditOperation> standard() {
        List<EditOperation> l = new ArrayList<EditOperation>();
        l.add(listLayers());
        l.add(crop());
        l.add(rotateCanvas());
        l.add(resizeCanvas());
        l.add(transform());
        l.add(flip());
        l.add(setOpacity());
        l.add(setVisible());
        l.add(reorder());
        l.add(delete());
        l.add(duplicate());
        l.add(adjust());
        l.add(filter());
        l.add(addEffect());
        l.add(clearEffects());
        l.add(addText());
        l.add(setText());
        l.add(addShape());
        l.add(removeBackground());
        l.add(generateImage());
        l.add(trimClip());
        l.add(splitClip());
        l.add(moveClip());
        l.add(clipVolume());
        l.add(undo());
        return l;
    }

    // ---- inspection ----

    private static EditOperation listLayers() {
        return new EditOperation("list_layers", "Lists the canvas and every layer with its id, kind and bounds",
                new EditOperation.Handler() {
                    @Override
                    public AsyncResource<String> apply(EditSession s, EditArguments a) {
                        return EditSession.done(s.describe());
                    }
                });
    }

    /// Applies a canvas-wide change to every top-level layer rather than to the root, so the
    /// root keeps the identity transform and every coordinate an operation reports or accepts
    /// stays in document units with the origin at the canvas's top left.
    static void transformLayers(ArtDocument doc, Matrix m) {
        for (ArtNode n : doc.getRoot().getChildren()) {
            n.setTransform(m.multiply(n.getTransform()));
        }
    }

    private static EditOperation undo() {
        return new EditOperation("undo", "Undoes the last change", new EditOperation.Handler() {
            @Override
            public AsyncResource<String> apply(EditSession s, EditArguments a) {
                if (s.getModel().isGroupOpen()) {
                    // A request is one undo step; undoing inside it would pop the whole group
                    // (and the changes made before this call) and leave the rest ungrouped.
                    throw new IllegalStateException("undo is not available while a request runs; "
                            + "delete or change the layer instead");
                }
                return EditSession.done(s.getModel().undo() ? "undone" : "nothing to undo");
            }
        });
    }

    // ---- canvas ----

    private static EditOperation crop() {
        return new EditOperation("crop", "Crops the canvas to a rectangle", new EditOperation.Handler() {
            @Override
            public AsyncResource<String> apply(final EditSession s, EditArguments a) {
                final double x = a.getNumber("x", 0);
                final double y = a.getNumber("y", 0);
                final double w = a.requireNumber("width");
                final double h = a.requireNumber("height");
                if (w <= 0 || h <= 0) {
                    throw new IllegalArgumentException("width and height must be positive");
                }
                edit(s, new Runnable() {
                    @Override
                    public void run() {
                        ArtDocument doc = s.getDocument();
                        transformLayers(doc, Matrix.translate(-x, -y));
                        doc.setSize(w, h);
                    }
                });
                return EditSession.done("canvas " + EditSession.num(w) + "x" + EditSession.num(h));
            }
        }).param("x", EditOperation.NUMBER, "left edge", false)
                .param("y", EditOperation.NUMBER, "top edge", false)
                .param("width", EditOperation.NUMBER, "new width", true)
                .param("height", EditOperation.NUMBER, "new height", true);
    }

    private static EditOperation rotateCanvas() {
        return new EditOperation("rotate_canvas", "Rotates the whole canvas by 90, 180 or 270 degrees",
                new EditOperation.Handler() {
                    @Override
                    public AsyncResource<String> apply(final EditSession s, EditArguments a) {
                        int deg = (int) Math.round(a.requireNumber("degrees"));
                        final int turns = ((deg / 90) % 4 + 4) % 4;
                        if (deg % 90 != 0) {
                            throw new IllegalArgumentException("degrees must be a multiple of 90");
                        }
                        edit(s, new Runnable() {
                            @Override
                            public void run() {
                                ArtDocument doc = s.getDocument();
                                double w = doc.getWidth();
                                double h = doc.getHeight();
                                Matrix m;
                                if (turns == 1) {
                                    m = new Matrix(0, 1, -1, 0, h, 0);
                                } else if (turns == 2) {
                                    m = new Matrix(-1, 0, 0, -1, w, h);
                                } else if (turns == 3) {
                                    m = new Matrix(0, -1, 1, 0, 0, w);
                                } else {
                                    return;
                                }
                                transformLayers(doc, m);
                                if (turns != 2) {
                                    doc.setSize(h, w);
                                }
                            }
                        });
                        return EditSession.done("rotated");
                    }
                }).param("degrees", EditOperation.NUMBER, "90, 180 or 270", true);
    }

    private static EditOperation resizeCanvas() {
        return new EditOperation("resize_canvas", "Scales the whole canvas and its content to a new size",
                new EditOperation.Handler() {
                    @Override
                    public AsyncResource<String> apply(final EditSession s, EditArguments a) {
                        final ArtDocument doc = s.getDocument();
                        double w = a.getNumber("width", 0);
                        double h = a.getNumber("height", 0);
                        if (w <= 0 && h <= 0) {
                            throw new IllegalArgumentException("give width, height or both");
                        }
                        if (w <= 0) {
                            w = doc.getWidth() * h / doc.getHeight();
                        } else if (h <= 0) {
                            h = doc.getHeight() * w / doc.getWidth();
                        }
                        final double nw = w;
                        final double nh = h;
                        edit(s, new Runnable() {
                            @Override
                            public void run() {
                                transformLayers(doc, Matrix.scale(nw / doc.getWidth(), nh / doc.getHeight()));
                                doc.setSize(nw, nh);
                            }
                        });
                        return EditSession.done("canvas " + EditSession.num(nw) + "x" + EditSession.num(nh));
                    }
                }).param("width", EditOperation.NUMBER, "new width; omit to keep the aspect ratio", false)
                .param("height", EditOperation.NUMBER, "new height; omit to keep the aspect ratio", false);
    }

    // ---- layers ----

    private static EditOperation transform() {
        return new EditOperation("transform",
                "Moves, scales or rotates a layer around its center. x and y place its top left corner",
                new EditOperation.Handler() {
                    @Override
                    public AsyncResource<String> apply(final EditSession s, final EditArguments a) {
                        final ArtNode n = s.requireNode(a.requireString("id"));
                        edit(s, new Runnable() {
                            @Override
                            public void run() {
                                double scale = a.getNumber("scale", 1);
                                double rot = a.getNumber("rotate", 0);
                                if (scale != 1 || rot != 0) {
                                    double[] c = center(n);
                                    Matrix m = Matrix.translate(c[0], c[1])
                                            .multiply(Matrix.rotate(Math.toRadians(rot)))
                                            .multiply(Matrix.scale(scale, scale))
                                            .multiply(Matrix.translate(-c[0], -c[1]));
                                    n.setTransform(m.multiply(n.getTransform()));
                                }
                                double dx = a.getNumber("dx", 0);
                                double dy = a.getNumber("dy", 0);
                                double[] b = n.getBounds();
                                if (b != null) {
                                    if (a.has("x")) {
                                        dx += a.getNumber("x", 0) - b[0];
                                    }
                                    if (a.has("y")) {
                                        dy += a.getNumber("y", 0) - b[1];
                                    }
                                }
                                if (dx != 0 || dy != 0) {
                                    n.setTransform(Matrix.translate(dx, dy).multiply(n.getTransform()));
                                }
                            }
                        });
                        return EditSession.done("ok");
                    }
                }).param("id", EditOperation.STRING, "layer id", true)
                .param("x", EditOperation.NUMBER, "new left edge", false)
                .param("y", EditOperation.NUMBER, "new top edge", false)
                .param("dx", EditOperation.NUMBER, "move right by", false)
                .param("dy", EditOperation.NUMBER, "move down by", false)
                .param("scale", EditOperation.NUMBER, "scale factor, 1 for none", false)
                .param("rotate", EditOperation.NUMBER, "degrees clockwise", false);
    }

    private static EditOperation flip() {
        return new EditOperation("flip", "Mirrors a layer, or the whole canvas when id is omitted",
                new EditOperation.Handler() {
                    @Override
                    public AsyncResource<String> apply(final EditSession s, EditArguments a) {
                        final boolean vertical = "vertical".equals(a.getString("direction", "horizontal"));
                        String id = a.getString("id", null);
                        final ArtNode n = id == null ? s.getDocument().getRoot() : s.requireNode(id);
                        edit(s, new Runnable() {
                            @Override
                            public void run() {
                                double cx;
                                double cy;
                                if (n == s.getDocument().getRoot()) { // NOPMD CompareObjectsWithEquals - node identity
                                    cx = s.getDocument().getWidth() / 2;
                                    cy = s.getDocument().getHeight() / 2;
                                } else {
                                    double[] c = center(n);
                                    cx = c[0];
                                    cy = c[1];
                                }
                                Matrix m = Matrix.translate(cx, cy)
                                        .multiply(Matrix.scale(vertical ? 1 : -1, vertical ? -1 : 1))
                                        .multiply(Matrix.translate(-cx, -cy));
                                if (n == s.getDocument().getRoot()) { // NOPMD CompareObjectsWithEquals - node identity
                                    transformLayers(s.getDocument(), m);
                                } else {
                                    n.setTransform(m.multiply(n.getTransform()));
                                }
                            }
                        });
                        return EditSession.done("flipped");
                    }
                }).param("id", EditOperation.STRING, "layer id; omit for the canvas", false)
                .param("direction", EditOperation.STRING, "horizontal or vertical", false);
    }

    private static EditOperation setOpacity() {
        return new EditOperation("set_opacity", "Sets a layer's opacity", new EditOperation.Handler() {
            @Override
            public AsyncResource<String> apply(final EditSession s, EditArguments a) {
                final ArtNode n = s.requireNode(a.requireString("id"));
                final float o = (float) Math.max(0, Math.min(1, a.requireNumber("opacity")));
                edit(s, new Runnable() {
                    @Override
                    public void run() {
                        n.setOpacity(o);
                    }
                });
                return EditSession.done("ok");
            }
        }).param("id", EditOperation.STRING, "layer id", true)
                .param("opacity", EditOperation.NUMBER, "0 (invisible) to 1", true);
    }

    private static EditOperation setVisible() {
        return new EditOperation("set_visible", "Shows or hides a layer", new EditOperation.Handler() {
            @Override
            public AsyncResource<String> apply(final EditSession s, EditArguments a) {
                final ArtNode n = s.requireNode(a.requireString("id"));
                final boolean v = a.getBoolean("visible", true);
                edit(s, new Runnable() {
                    @Override
                    public void run() {
                        n.setVisible(v);
                        if (VideoClips.isClip(n)) {
                            VideoClips.setHidden(n, !v);
                        }
                    }
                });
                return EditSession.done("ok");
            }
        }).param("id", EditOperation.STRING, "layer id", true)
                .param("visible", EditOperation.BOOLEAN, "true to show", true);
    }

    private static EditOperation reorder() {
        return new EditOperation("reorder", "Moves a layer up, down, to the top or to the bottom of the stack",
                new EditOperation.Handler() {
                    @Override
                    public AsyncResource<String> apply(EditSession s, EditArguments a) {
                        ArtNode n = s.requireNode(a.requireString("id"));
                        String to = a.getString("to", "up");
                        ArtModel m = s.getModel();
                        GroupNode parent = m.parentOf(n);
                        if (parent == null) {
                            throw new IllegalArgumentException("The canvas cannot be reordered");
                        }
                        if ("top".equals(to)) {
                            m.move(n, parent, parent.getChildren().size() - 1);
                        } else if ("bottom".equals(to)) {
                            m.move(n, parent, 0);
                        } else {
                            m.reorder(n, !"down".equals(to));
                        }
                        return EditSession.done("ok");
                    }
                }).param("id", EditOperation.STRING, "layer id", true)
                .param("to", EditOperation.STRING, "up, down, top or bottom", false);
    }

    private static EditOperation delete() {
        return new EditOperation("delete", "Deletes a layer", new EditOperation.Handler() {
            @Override
            public AsyncResource<String> apply(EditSession s, EditArguments a) {
                s.getModel().remove(s.requireNode(a.requireString("id")));
                return EditSession.done("deleted");
            }
        }).param("id", EditOperation.STRING, "layer id", true);
    }

    private static EditOperation duplicate() {
        return new EditOperation("duplicate", "Copies a layer above itself and answers the copy's id",
                new EditOperation.Handler() {
                    @Override
                    public AsyncResource<String> apply(EditSession s, EditArguments a) {
                        ArtNode n = s.requireNode(a.requireString("id"));
                        ArtModel m = s.getModel();
                        GroupNode parent = m.parentOf(n);
                        if (parent == null) {
                            throw new IllegalArgumentException("The canvas cannot be duplicated");
                        }
                        ArtNode copy = n.copy();
                        copy.setId(null);
                        m.insert(parent, parent.getChildren().indexOf(n) + 1, copy);
                        return EditSession.done("id=" + copy.getId());
                    }
                }).param("id", EditOperation.STRING, "layer id", true);
    }

    // ---- color ----

    private static EditOperation adjust() {
        return new EditOperation("adjust",
                "Sets color adjustments, replacing earlier values. Every amount is -1 to 1 with 0 for no change, except exposure (stops) "
                        + "and hue (degrees). Omit id to adjust the whole canvas",
                new EditOperation.Handler() {
                    @Override
                    public AsyncResource<String> apply(final EditSession s, final EditArguments a) {
                        final List<Effect> fx = new ArrayList<Effect>();
                        for (String key : ADJUSTMENTS) {
                            if (a.has(key)) {
                                fx.add(adjustment(key, a.getNumber(key, 0)));
                            }
                        }
                        if (fx.isEmpty()) {
                            throw new IllegalArgumentException("Give at least one of brightness, contrast, saturation, "
                                    + "hue, lightness, exposure, gamma, vibrance, temperature");
                        }
                        applyColor(s, a.getString("id", null), ADJUST_PREFIX, fx, false);
                        return EditSession.done("adjusted");
                    }
                }).param("id", EditOperation.STRING, "layer id; omit for the whole canvas", false)
                .param("brightness", EditOperation.NUMBER, "-1 to 1", false)
                .param("contrast", EditOperation.NUMBER, "-1 to 1", false)
                .param("saturation", EditOperation.NUMBER, "-1 (gray) to 1", false)
                .param("vibrance", EditOperation.NUMBER, "-1 to 1", false)
                .param("lightness", EditOperation.NUMBER, "-1 to 1", false)
                .param("hue", EditOperation.NUMBER, "hue rotation in degrees", false)
                .param("exposure", EditOperation.NUMBER, "stops, 0 for none", false)
                .param("gamma", EditOperation.NUMBER, "1 for none", false)
                .param("temperature", EditOperation.NUMBER, "-1 (cool) to 1 (warm)", false);
    }

    private static EditOperation filter() {
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < FILTERS.length; i++) {
            if (i > 0) {
                names.append(", ");
            }
            names.append(FILTERS[i]);
        }
        return new EditOperation("filter", "Applies a look, replacing an earlier filter. Omit id for the whole canvas",
                new EditOperation.Handler() {
                    @Override
                    public AsyncResource<String> apply(EditSession s, EditArguments a) {
                        String name = a.requireString("name");
                        List<Effect> fx = filterEffects(name);
                        for (Effect e : fx) {
                            e.set(KEY, "filter");
                        }
                        applyColor(s, a.getString("id", null), FILTER_PREFIX, fx, true);
                        return EditSession.done("filter " + name);
                    }
                }).param("name", EditOperation.STRING, names.toString(), true)
                .param("id", EditOperation.STRING, "layer id; omit for the whole canvas", false);
    }

    /// The filter names `filter` accepts.
    public static String[] getFilterNames() {
        String[] out = new String[FILTERS.length];
        System.arraycopy(FILTERS, 0, out, 0, out.length);
        return out;
    }

    /// The settings `adjust` accepts.
    public static String[] getAdjustmentNames() {
        String[] out = new String[ADJUSTMENTS.length];
        System.arraycopy(ADJUSTMENTS, 0, out, 0, out.length);
        return out;
    }

    /// The effect for one `adjust` setting.
    ///
    /// #### Parameters
    ///
    /// - `key`: one of `getAdjustmentNames()`
    /// - `v`: the amount
    public static Effect adjustment(String key, double v) {
        float f = (float) v;
        Effect e;
        if ("brightness".equals(key)) {
            e = Effects.brightnessContrast(f, 0);
        } else if ("contrast".equals(key)) {
            e = Effects.brightnessContrast(0, f);
        } else if ("saturation".equals(key)) {
            e = Effects.hueSaturation(0, f, 0);
        } else if ("lightness".equals(key)) {
            e = Effects.hueSaturation(0, 0, f);
        } else if ("hue".equals(key)) {
            e = Effects.hueSaturation(f, 0, 0);
        } else if ("vibrance".equals(key)) {
            e = Effects.vibrance(f);
        } else if ("exposure".equals(key)) {
            e = Effects.exposure(f, 0, 1);
        } else if ("gamma".equals(key)) {
            e = Effects.exposure(0, 0, f <= 0 ? 1 : f);
        } else if ("temperature".equals(key)) {
            e = Effects.photoFilter(f >= 0 ? 0xffec8a00 : 0xff006dff, Math.abs(f) * 0.5f);
        } else {
            throw new IllegalArgumentException("Unknown adjustment " + key);
        }
        return e.set(KEY, key);
    }

    /// The effects a named filter stands for.
    ///
    /// #### Parameters
    ///
    /// - `name`: one of `FILTERS`
    public static List<Effect> filterEffects(String name) {
        List<Effect> fx = new ArrayList<Effect>();
        if ("none".equals(name)) {
            return fx;
        } else if ("mono".equals(name)) {
            fx.add(Effects.blackAndWhite());
        } else if ("sepia".equals(name)) {
            fx.add(Effects.blackAndWhite());
            fx.add(Effects.photoFilter(0xff704214, 0.6f));
        } else if ("noir".equals(name)) {
            fx.add(Effects.blackAndWhite());
            fx.add(Effects.brightnessContrast(-0.05f, 0.4f));
        } else if ("warm".equals(name)) {
            fx.add(Effects.photoFilter(0xffec8a00, 0.25f));
        } else if ("cool".equals(name)) {
            fx.add(Effects.photoFilter(0xff006dff, 0.25f));
        } else if ("vivid".equals(name)) {
            fx.add(Effects.vibrance(0.5f));
            fx.add(Effects.brightnessContrast(0, 0.15f));
        } else if ("fade".equals(name)) {
            fx.add(Effects.levels(0, 1, 1, 0.1f, 0.92f));
            fx.add(Effects.hueSaturation(0, -0.2f, 0));
        } else if ("vintage".equals(name)) {
            fx.add(Effects.hueSaturation(0, -0.25f, 0));
            fx.add(Effects.photoFilter(0xffe0a050, 0.3f));
            fx.add(Effects.levels(0, 1, 1, 0.06f, 0.95f));
        } else if ("dramatic".equals(name)) {
            fx.add(Effects.brightnessContrast(0, 0.35f));
            fx.add(Effects.vibrance(-0.2f));
        } else if ("invert".equals(name)) {
            fx.add(Effects.invert());
        } else {
            throw new IllegalArgumentException("Unknown filter " + name);
        }
        return fx;
    }

    /// Adds color effects to a layer, or as adjustment layers over the whole canvas. Earlier
    /// effects of the same kinds that the same operation added are replaced, so `adjust
    /// brightness=0.2` sets the brightness rather than adding to it; with `replace` every
    /// effect the operation added goes, so a filter replaces the previous filter.
    static void applyColor(final EditSession s, String id, final String prefix, final List<Effect> fx,
                           final boolean replace) {
        final ArtNode target = id == null ? null : s.requireNode(id);
        final List<String> keys = new ArrayList<String>();
        for (Effect e : fx) {
            keys.add(e.getString(KEY, e.getKind()));
        }
        edit(s, new Runnable() {
            @Override
            public void run() {
                if (target != null) {
                    List<Effect> list = target.getEffects();
                    for (int i = list.size() - 1; i >= 0; i--) {
                        Effect old = list.get(i);
                        if (prefix.equals(old.getString(SOURCE, null))
                                && (replace || keys.contains(old.getString(KEY, old.getKind())))) {
                            list.remove(i);
                        }
                    }
                    for (Effect e : fx) {
                        e.set(SOURCE, prefix);
                        list.add(e);
                    }
                    return;
                }
                GroupNode root = s.getDocument().getRoot();
                List<ArtNode> kids = root.getChildren();
                for (int i = kids.size() - 1; i >= 0; i--) {
                    String name = kids.get(i).getName();
                    if (kids.get(i) instanceof AdjustmentNode && name != null && name.startsWith(prefix)
                            && (replace || keys.contains(name.substring(prefix.length())))) {
                        kids.remove(i);
                    }
                }
                for (Effect e : fx) {
                    AdjustmentNode adj = new AdjustmentNode(e);
                    adj.setName(prefix + e.getString(KEY, e.getKind()));
                    kids.add(adj);
                }
            }
        });
    }

    private static EditOperation addEffect() {
        return new EditOperation("add_effect",
                "Adds any effect to a layer: dropShadow, innerShadow, outerGlow, innerGlow, gaussianBlur, "
                        + "backgroundBlur, motionBlur, zoomBlur, stroke, colorOverlay, gradientOverlay, bevel, "
                        + "satin, levels, curves, colorBalance, channelMixer, posterize, threshold, gradientMap, "
                        + "selectiveColor. params is a JSON object; colors are \"#RRGGBB\" or \"#AARRGGBB\"",
                new EditOperation.Handler() {
                    @Override
                    public AsyncResource<String> apply(final EditSession s, EditArguments a) {
                        final ArtNode n = s.requireNode(a.requireString("id"));
                        final Effect e = new Effect(a.requireString("kind"));
                        Map<String, Object> params = a.getMap("params");
                        if (params == null && a.has("params")) {
                            params = EditJson.parseObject(a.getString("params", "{}"));
                        }
                        if (params != null) {
                            for (Map.Entry<String, Object> p : params.entrySet()) {
                                setParam(e, p.getKey(), p.getValue());
                            }
                        }
                        edit(s, new Runnable() {
                            @Override
                            public void run() {
                                n.getEffects().add(e);
                            }
                        });
                        return EditSession.done("ok");
                    }
                }).param("id", EditOperation.STRING, "layer id", true)
                .param("kind", EditOperation.STRING, "effect kind", true)
                .param("params", EditOperation.OBJECT, "effect parameters, e.g. {\"radius\":8,\"color\":\"#80000000\"}",
                        false);
    }

    static void setParam(Effect e, String name, Object v) {
        if (v instanceof Number) {
            e.set(name, ((Number) v).floatValue());
        } else if (v instanceof Boolean) {
            e.set(name, ((Boolean) v).booleanValue() ? 1f : 0f);
        } else if (v instanceof List) {
            List<?> l = (List<?>) v;
            boolean colors = !l.isEmpty() && l.get(0) instanceof String;
            if (colors) {
                int[] c = new int[l.size()];
                for (int i = 0; i < c.length; i++) {
                    c[i] = EditArguments.parseColor(String.valueOf(l.get(i)));
                }
                e.set(name, c);
            } else {
                float[] f = new float[l.size()];
                for (int i = 0; i < f.length; i++) {
                    Object o = l.get(i);
                    f[i] = o instanceof Number ? ((Number) o).floatValue() : Float.parseFloat(String.valueOf(o));
                }
                e.set(name, f);
            }
        } else if (v instanceof String) {
            String str = (String) v;
            if (str.startsWith("#")) {
                e.setColor(name, EditArguments.parseColor(str));
            } else {
                e.set(name, str);
            }
        }
    }

    private static EditOperation clearEffects() {
        return new EditOperation("clear_effects", "Removes every effect of a layer, or every canvas adjustment and "
                + "filter when id is omitted", new EditOperation.Handler() {
                    @Override
                    public AsyncResource<String> apply(final EditSession s, EditArguments a) {
                        String id = a.getString("id", null);
                        final ArtNode n = id == null ? null : s.requireNode(id);
                        edit(s, new Runnable() {
                            @Override
                            public void run() {
                                if (n != null) {
                                    n.getEffects().clear();
                                    return;
                                }
                                List<ArtNode> kids = s.getDocument().getRoot().getChildren();
                                for (int i = kids.size() - 1; i >= 0; i--) {
                                    String name = kids.get(i).getName();
                                    if (kids.get(i) instanceof AdjustmentNode && name != null
                                            && (name.startsWith(ADJUST_PREFIX) || name.startsWith(FILTER_PREFIX))) {
                                        kids.remove(i);
                                    }
                                }
                            }
                        });
                        return EditSession.done("cleared");
                    }
                }).param("id", EditOperation.STRING, "layer id; omit for the canvas", false);
    }

    // ---- text and shapes ----

    private static EditOperation addText() {
        return new EditOperation("add_text", "Adds a text layer and answers its id", new EditOperation.Handler() {
            @Override
            public AsyncResource<String> apply(EditSession s, EditArguments a) {
                TextNode t = new TextNode(a.requireString("text"), (float) a.getNumber("size", 48),
                        a.getColor("color", 0xffffffff));
                t.setPosition(a.getNumber("x", 0), a.getNumber("y", 0));
                TextRun run = t.getRuns().get(0);
                run.setBold(a.getBoolean("bold", false));
                run.setItalic(a.getBoolean("italic", false));
                if (a.has("font")) {
                    run.setFontFamily(a.getString("font", null));
                }
                if (a.has("width")) {
                    t.setBoxWidth(a.getNumber("width", 0));
                }
                String align = a.getString("align", "left");
                t.setAlign("center".equals(align) ? TextNode.ALIGN_CENTER
                        : "right".equals(align) ? TextNode.ALIGN_RIGHT : TextNode.ALIGN_LEFT);
                t.setName("text");
                s.addLayer(t);
                if (a.has("shadow") && a.getBoolean("shadow", false)) {
                    t.getEffects().add(Effects.dropShadow(0x99000000, 0, 2, 6, 0));
                }
                return EditSession.done("id=" + t.getId());
            }
        }).param("text", EditOperation.STRING, "the text", true)
                .param("x", EditOperation.NUMBER, "left edge", false)
                .param("y", EditOperation.NUMBER, "top edge", false)
                .param("size", EditOperation.NUMBER, "font size", false)
                .param("color", EditOperation.STRING, "#RRGGBB", false)
                .param("font", EditOperation.STRING, "font family", false)
                .param("bold", EditOperation.BOOLEAN, "bold", false)
                .param("italic", EditOperation.BOOLEAN, "italic", false)
                .param("width", EditOperation.NUMBER, "wrap width", false)
                .param("align", EditOperation.STRING, "left, center or right", false)
                .param("shadow", EditOperation.BOOLEAN, "adds a soft shadow", false);
    }

    private static EditOperation setText() {
        return new EditOperation("set_text", "Changes a text layer's text, size or color", new EditOperation.Handler() {
            @Override
            public AsyncResource<String> apply(final EditSession s, final EditArguments a) {
                ArtNode n = s.requireNode(a.requireString("id"));
                if (!(n instanceof TextNode)) {
                    throw new IllegalArgumentException("Layer " + n.getId() + " is not text");
                }
                final TextNode t = (TextNode) n;
                edit(s, new Runnable() {
                    @Override
                    public void run() {
                        List<TextRun> runs = t.getRuns();
                        if (a.has("text") && !runs.isEmpty()) {
                            runs.get(0).setText(a.getString("text", ""));
                            while (runs.size() > 1) {
                                runs.remove(runs.size() - 1);
                            }
                        }
                        for (TextRun r : runs) {
                            if (a.has("size")) {
                                r.setSize((float) a.getNumber("size", r.getSize()));
                            }
                            if (a.has("color")) {
                                r.setFill(new SolidPaint(a.getColor("color", 0xff000000)));
                            }
                        }
                    }
                });
                return EditSession.done("ok");
            }
        }).param("id", EditOperation.STRING, "text layer id", true)
                .param("text", EditOperation.STRING, "new text", false)
                .param("size", EditOperation.NUMBER, "font size", false)
                .param("color", EditOperation.STRING, "#RRGGBB", false);
    }

    private static EditOperation addShape() {
        return new EditOperation("add_shape", "Adds a rectangle or ellipse and answers its id",
                new EditOperation.Handler() {
                    @Override
                    public AsyncResource<String> apply(EditSession s, EditArguments a) {
                        double x = a.getNumber("x", 0);
                        double y = a.getNumber("y", 0);
                        double w = a.requireNumber("width");
                        double h = a.requireNumber("height");
                        ShapeNode n = "ellipse".equals(a.getString("shape", "rectangle"))
                                ? ShapeNode.ellipse(x + w / 2, y + h / 2, w / 2, h / 2)
                                : ShapeNode.rect(x, y, w, h, a.getNumber("radius", 0));
                        n.fill(new SolidPaint(a.getColor("color", 0xff000000)));
                        n.setName(a.getString("shape", "rectangle"));
                        s.addLayer(n);
                        return EditSession.done("id=" + n.getId());
                    }
                }).param("shape", EditOperation.STRING, "rectangle or ellipse", false)
                .param("x", EditOperation.NUMBER, "left edge", false)
                .param("y", EditOperation.NUMBER, "top edge", false)
                .param("width", EditOperation.NUMBER, "width", true)
                .param("height", EditOperation.NUMBER, "height", true)
                .param("radius", EditOperation.NUMBER, "corner radius", false)
                .param("color", EditOperation.STRING, "#RRGGBB or #AARRGGBB", false);
    }

    // ---- AI ----

    private static EditOperation removeBackground() {
        return new EditOperation("remove_background",
                "Removes the background of an image layer, keeping the people in it",
                new EditOperation.Handler() {
                    @Override
                    public AsyncResource<String> apply(final EditSession s, EditArguments a) {
                        ArtNode n = s.requireNode(a.requireString("id"));
                        if (!(n instanceof RasterNode)) {
                            throw new IllegalArgumentException("Layer " + n.getId() + " is not an image");
                        }
                        final RasterNode layer = (RasterNode) n;
                        final float threshold = (float) a.getNumber("threshold", 0.5);
                        final Raster src = layer.getImage();
                        final SelfieSegmenter seg = new SelfieSegmenter(); //NOPMD CloseResource - closed in the async callbacks below
                        if (!seg.isSupported()) {
                            seg.close();
                            throw new IllegalStateException("Background removal is not supported on this platform");
                        }
                        final AsyncResource<String> out = new AsyncResource<String>();
                        AsyncResource<SegmentationMask> pending;
                        try {
                            pending = seg.process(VisionImage.pixels(toRgba(src.getPixels()), src.getWidth(),
                                    src.getHeight(), FrameFormat.RGBA8888, 0));
                        } catch (RuntimeException err) {
                            seg.close();
                            throw err;
                        }
                        pending.ready(new SuccessCallback<SegmentationMask>() {
                                    @Override
                                    public void onSucess(SegmentationMask mask) {
                                        try {
                                            Image img = Image.createImage(src.getPixels(), src.getWidth(),
                                                    src.getHeight());
                                            Image cut = mask.cutOut(img, threshold);
                                            final Raster r = new Raster(src.getX(), src.getY(), cut.getWidth(),
                                                    cut.getHeight(), cut.getRGB());
                                            edit(s, new Runnable() {
                                                @Override
                                                public void run() {
                                                    layer.setImage(r);
                                                }
                                            });
                                        } catch (RuntimeException err) {
                                            out.error(err);
                                            return;
                                        } finally {
                                            // after cutOut: a mask may be backed by the segmenter
                                            seg.close();
                                        }
                                        out.complete("background removed");
                                    }
                                }).except(new SuccessCallback<Throwable>() {
                                    @Override
                                    public void onSucess(Throwable t) {
                                        seg.close();
                                        out.error(t);
                                    }
                                });
                        return out;
                    }
                }).param("id", EditOperation.STRING, "image layer id", true)
                .param("threshold", EditOperation.NUMBER, "0 to 1, how sure a pixel must be to stay", false);
    }

    static byte[] toRgba(int[] argb) {
        byte[] b = new byte[argb.length * 4];
        for (int i = 0; i < argb.length; i++) {
            int p = argb[i];
            int o = i * 4;
            b[o] = (byte) (p >> 16);
            b[o + 1] = (byte) (p >> 8);
            b[o + 2] = (byte) p;
            b[o + 3] = (byte) (p >>> 24);
        }
        return b;
    }

    private static EditOperation generateImage() {
        return new EditOperation("generate_image", "Generates an image from a description and adds it as a layer",
                new EditOperation.Handler() {
                    @Override
                    public AsyncResource<String> apply(final EditSession s, final EditArguments a) {
                        ImageGenerator gen = s.getImageGenerator();
                        if (gen == null) {
                            throw new IllegalStateException("No image generator is configured");
                        }
                        final AsyncResource<String> out = new AsyncResource<String>();
                        gen.generate(new GenerateImageRequest(a.requireString("prompt")))
                                .ready(new SuccessCallback<Image>() {
                                    @Override
                                    public void onSucess(Image img) {
                                        String id;
                                        try {
                                            id = addGenerated(s, a, img);
                                        } catch (RuntimeException err) {
                                            out.error(err);
                                            return;
                                        }
                                        // Outside the try: complete() runs the caller's chain
                                        // synchronously, and its failures must not re-settle out.
                                        out.complete("id=" + id);
                                    }
                                }).except(new SuccessCallback<Throwable>() {
                                    @Override
                                    public void onSucess(Throwable t) {
                                        out.error(t);
                                    }
                                });
                        return out;
                    }
                }).param("prompt", EditOperation.STRING, "what to draw", true)
                .param("x", EditOperation.NUMBER, "left edge", false)
                .param("y", EditOperation.NUMBER, "top edge", false)
                .param("width", EditOperation.NUMBER, "width, the canvas width by default", false)
                .param("height", EditOperation.NUMBER, "height, keeps the aspect ratio by default", false);
    }

    private static String addGenerated(EditSession s, EditArguments a, Image img) {
        if (img == null || img.getWidth() <= 0 || img.getHeight() <= 0) {
            throw new IllegalStateException("The image generator returned an empty image");
        }
        RasterNode n = new RasterNode(new Raster(0, 0, img.getWidth(),
                img.getHeight(), img.getRGB()));
        n.setName("generated");
        ArtDocument doc = s.getDocument();
        double w = a.getNumber("width", doc.getWidth());
        double h = a.getNumber("height", w * img.getHeight() / img.getWidth());
        n.setTransform(Matrix.translate(a.getNumber("x", 0), a.getNumber("y", 0))
                .multiply(Matrix.scale(w / img.getWidth(), h / img.getHeight())));
        s.addLayer(n);
        return n.getId();
    }

    // ---- video ----

    private static ArtNode requireClip(EditSession s, EditArguments a) {
        ArtNode n = s.requireNode(a.requireString("id"));
        if (!VideoClips.isClip(n)) {
            throw new IllegalArgumentException("Layer " + n.getId() + " is not a video clip");
        }
        return n;
    }

    private static EditOperation trimClip() {
        return new EditOperation("trim_clip", "Sets which part of a video clip plays, as positions in its file",
                new EditOperation.Handler() {
                    @Override
                    public AsyncResource<String> apply(final EditSession s, final EditArguments a) {
                        final ArtNode n = requireClip(s, a);
                        final long in = (long) a.getNumber("in_ms", VideoClips.getIn(n));
                        final long out = (long) a.getNumber("out_ms", VideoClips.getOut(n));
                        edit(s, new Runnable() {
                            @Override
                            public void run() {
                                VideoClips.setRange(n, in, out);
                            }
                        });
                        return EditSession.done("ok");
                    }
                }).param("id", EditOperation.STRING, "clip id", true)
                .param("in_ms", EditOperation.NUMBER, "first played position", false)
                .param("out_ms", EditOperation.NUMBER, "where playing stops", false);
    }

    private static EditOperation splitClip() {
        return new EditOperation("split_clip", "Splits a clip in two at a timeline position and answers the new id",
                new EditOperation.Handler() {
                    @Override
                    public AsyncResource<String> apply(EditSession s, EditArguments a) {
                        final ArtNode n = requireClip(s, a);
                        final long at = (long) a.requireNumber("at_ms");
                        if (at <= VideoClips.getStart(n) || at >= VideoClips.getEnd(n)) {
                            throw new IllegalArgumentException("at_ms must fall inside the clip");
                        }
                        ArtModel m = s.getModel();
                        GroupNode parent = m.parentOf(n);
                        final long cut = VideoClips.getIn(n) + at - VideoClips.getStart(n);
                        final ArtNode second = n.copy();
                        second.setId(null);
                        m.beginGroup();
                        try {
                            edit(s, new Runnable() {
                                @Override
                                public void run() {
                                    VideoClips.setRange(second, cut, VideoClips.getOut(n));
                                    VideoClips.setStart(second, at);
                                    VideoClips.setRange(n, VideoClips.getIn(n), cut);
                                }
                            });
                            m.insert(parent, parent.getChildren().indexOf(n) + 1, second);
                        } finally {
                            m.endGroup();
                        }
                        return EditSession.done("id=" + second.getId());
                    }
                }).param("id", EditOperation.STRING, "clip id", true)
                .param("at_ms", EditOperation.NUMBER, "timeline position", true);
    }

    private static EditOperation moveClip() {
        return new EditOperation("move_clip", "Moves a clip to start at another timeline position",
                new EditOperation.Handler() {
                    @Override
                    public AsyncResource<String> apply(EditSession s, EditArguments a) {
                        final ArtNode n = requireClip(s, a);
                        final long start = (long) a.requireNumber("start_ms");
                        edit(s, new Runnable() {
                            @Override
                            public void run() {
                                VideoClips.setStart(n, start);
                            }
                        });
                        return EditSession.done("ok");
                    }
                }).param("id", EditOperation.STRING, "clip id", true)
                .param("start_ms", EditOperation.NUMBER, "new start", true);
    }

    private static EditOperation clipVolume() {
        return new EditOperation("clip_volume", "Sets a clip's audio volume", new EditOperation.Handler() {
            @Override
            public AsyncResource<String> apply(EditSession s, EditArguments a) {
                final ArtNode n = requireClip(s, a);
                final float v = (float) a.requireNumber("volume");
                edit(s, new Runnable() {
                    @Override
                    public void run() {
                        VideoClips.setVolume(n, v);
                    }
                });
                return EditSession.done("ok");
            }
        }).param("id", EditOperation.STRING, "clip id", true)
                .param("volume", EditOperation.NUMBER, "0 (mute) to 1", true);
    }

    // ---- helpers ----

    static void edit(EditSession s, Runnable change) {
        s.getModel().edit(change);
    }

    static double[] center(ArtNode n) {
        double[] b = n.getBounds();
        if (b == null) {
            return new double[] {0, 0};
        }
        return new double[] {b[0] + b[2] / 2, b[1] + b[3] / 2};
    }
}
