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
package com.codename1.designer.css;

import com.codename1.designer.css.raster.BackgroundImage;
import com.codename1.designer.css.raster.BackgroundImagePainter;
import com.codename1.designer.css.raster.BorderImage;
import com.codename1.designer.css.raster.BorderSide;
import com.codename1.designer.css.raster.BorderStyle;
import com.codename1.designer.css.raster.BoxStyle;
import com.codename1.designer.css.raster.CssBoxRasterizer;
import com.codename1.designer.css.raster.GradientPainter;
import com.codename1.designer.css.raster.GradientSpec;
import com.codename1.designer.css.raster.Shadow;
import com.codename1.designer.css.raster.VectorImage;
import com.codename1.io.JSONParser;
import com.codename1.io.Util;
import com.codename1.processing.Result;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.EditorTTFFont;
import com.codename1.ui.EncodedImage;
import com.codename1.ui.Font;
import com.codename1.ui.Image;
import com.codename1.ui.animations.AnimationAccessor;
import com.codename1.ui.ConicGradient;
import com.codename1.ui.Gradient;
import com.codename1.ui.LinearGradient;
import com.codename1.ui.RadialGradient;
import com.codename1.ui.plaf.Accessor;
import com.codename1.ui.plaf.CSSBorder;
import com.codename1.ui.plaf.RoundBorder;
import com.codename1.ui.plaf.RoundRectBorder;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.util.EditableResourcesForCSS;
import com.codename1.ui.util.EditableResources;
import com.codename1.ui.util.Resources;
import java.io.ByteArrayInputStream;
import java.io.CharArrayReader;
import java.io.DataOutputStream;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.io.UnsupportedEncodingException;
import java.net.URISyntaxException;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Hashtable;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.Vector;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageInputStream;
import org.w3c.css.sac.AttributeCondition;
import org.w3c.css.sac.CSSException;
import org.w3c.css.sac.CSSParseException;
import org.w3c.css.sac.Condition;
import org.w3c.css.sac.ConditionalSelector;
import org.w3c.css.sac.DocumentHandler;
import org.w3c.css.sac.ElementSelector;
import org.w3c.css.sac.ErrorHandler;
import org.w3c.css.sac.InputSource;
import org.w3c.css.sac.LexicalUnit;
import org.w3c.css.sac.Parser;
import org.w3c.css.sac.SACMediaList;
import org.w3c.css.sac.Selector;
import org.w3c.css.sac.SelectorList;
import org.w3c.css.sac.SimpleSelector;
import org.w3c.css.sac.helpers.ParserFactory;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.w3c.flute.parser.ParseException;

public class CSSTheme {
    private boolean refreshImages;
    URL baseURL;
    File cssFile = new File("test.css");
    File resourceFile = new File("test.css.res");
    Element anyNodeStyle = new Element();
    Map<String,Element> elements = new LinkedHashMap<String,Element>();
    Map<String,LexicalUnit> constants = new LinkedHashMap<String,LexicalUnit>();
    EditableResources res;
    private String themeName = "Theme";
    private ImagesMetadata imagesMetadata = new ImagesMetadata();

    /// When false, [#createImageBorders()] refuses to generate an image for any
    /// rule and throws an [IllegalStateException] listing the rules that would
    /// have needed one. The native-themes build sets this so a shipped platform
    /// theme never carries a generated image where a native primitive was meant.
    private boolean rasterizationAllowed = true;

    /// See [#rasterizationAllowed]. The default is true.
    public void setRasterizationAllowed(boolean rasterizationAllowed) {
        this.rasterizationAllowed = rasterizationAllowed;
    }

    private List<FontFace> fontFaces = new ArrayList<FontFace>();
    public static final int DEFAULT_TARGET_DENSITY = com.codename1.ui.Display.DENSITY_HD;
    public static final String[] supportedNativeBorderTypes = new String[]{
        "none",
        "line",
        "bevel",
        "etched",
        "solid"
    };
    
    public static boolean isBorderTypeNativelySupported(String type) {
        for (String str : supportedNativeBorderTypes) {
            if (str.equals(type)) {
                return true;
            }
        }
        return false;
    }
    
    private int targetDensity = DEFAULT_TARGET_DENSITY;
    private double minDpi = 120;
    private double maxDpi = 480;
    private double currentDpi = 480;
    
    
    private static class XYVal {
        double x;
        double y;
        String axis;
        boolean valid;
    }
    
    static boolean isGradient(LexicalUnit background) {
        if (background != null) {
            if (background.getLexicalUnitType() == LexicalUnit.SAC_FUNCTION) {
                String fn = background.getFunctionName();
                if ("linear-gradient".equals(fn)
                        || "radial-gradient".equals(fn)
                        || "conic-gradient".equals(fn)
                        || "repeating-conic-gradient".equals(fn)
                        || "repeating-linear-gradient".equals(fn)
                        || "repeating-radial-gradient".equals(fn)) {
                    return true;
                }
            }
        }
        return false;
    }
    
    class ImageMetadata {
        private String imageName;
        int sourceDpi;

        public ImageMetadata(String imageName, int sourceDpi) {
            this.imageName = imageName;
            this.sourceDpi = sourceDpi;
        }
        
        
        
    }
    
    
    class ImagesMetadata {
        private Map<String,ImageMetadata> images = new LinkedHashMap<>();
        
        public void addImageMetadata(ImageMetadata data) {
            images.put(data.imageName, data);
        }
        
        public ImageMetadata get(String name) {
            return images.get(name);
        }
        
         void load(Resources res) throws IOException {
            images.clear();
            String metadataStr = (String)res.getTheme(themeName).getOrDefault("@imageMetadata", "{}");
            JSONParser parser = new JSONParser();
            Map metadataMap = parser.parseJSON(new StringReader(metadataStr));
            for (String key : (Set<String>)metadataMap.keySet()) {
                Map data = (Map)metadataMap.get(key);
                int sourceDpi = (int)Math.round((data.containsKey("sourceDpi") ? ((Number)data.get("sourceDpi")).intValue() : 
                        currentDpi));
                String name = (String)data.get("imageName");
                ImageMetadata md = new ImageMetadata(name, sourceDpi);
                addImageMetadata(md);
            }
        }
         
        void store(EditableResources res) {
            Map map = new LinkedHashMap();
            for (String key : images.keySet()) {
                ImageMetadata md = images.get(key);
                Map data = new LinkedHashMap();
                data.put("imageName", md.imageName);
                data.put("sourceDpi", md.sourceDpi);
                map.put(md.imageName, data);
            }
            res.setThemeProperty(themeName, "@imageMetadata", Result.fromContent(map).toString());
        }
    }
    
    static class CN1Gradient {
        /**
         * One of {@link Style#BACKGROUND_GRADIENT_LINEAR_HORIZONTAL}, {@link Style#BACKGROUND_GRADIENT_LINEAR_VERTICAL}, or
         * {@link Style#BACKGROUND_GRADIENT_RADIAL} for the legacy two-color simple
         * cases; or one of {@link Style#BACKGROUND_GRADIENT_LINEAR}, {@link Style#BACKGROUND_GRADIENT_RADIAL_FULL},
         * {@link Style#BACKGROUND_GRADIENT_CONIC}, {@link Style#BACKGROUND_GRADIENT_REPEATING_LINEAR} or
         * {@link Style#BACKGROUND_GRADIENT_REPEATING_RADIAL} when {@link #extendedDescriptor} is set.
         */
        int type;

        int startColor;
        int endColor;
        float gradientX;
        float gradientY;
        float size;
        byte bgTransparency;

        String reason;

        /**
         * Set when the gradient is a richer form than the legacy two-color
         * cases (multi-stop, angled linear, conic, repeating, full-radial).
         * When non-null the resource emits a bgGradientEx theme entry and
         * background-type is one of the extended BACKGROUND_GRADIENT_* values.
         */
        Gradient extendedDescriptor;

        /**
         * Flag to indicate whether this gradient is valid.  Both the legacy
         * two-color cases and the extended descriptor cases set this true once
         * parsing succeeds; image-border fallback is only used for gradients
         * that fail both parsers.
         */
        boolean valid;

        void parse(ScaledUnit background) {
            if (background != null && background.getLexicalUnitType() == LexicalUnit.SAC_FUNCTION) {
                String fn = background.getFunctionName();
                if ("linear-gradient".equals(fn)) {
                    // The legacy parser may throw on inputs that are valid CSS
                    // but outside its narrow grammar (e.g. "to bottom right",
                    // an IDENT it tries to read as a color). Swallow that so
                    // the extended parser still has a chance.
                    try {
                        parseLinearGradient(background);
                    } catch (RuntimeException ignored) {
                        valid = false;
                    }
                    if (!valid) {
                        parseLinearGradientExtended(background, false);
                    }
                } else if ("radial-gradient".equals(fn)) {
                    try {
                        parseRadialGradient(background);
                    } catch (RuntimeException ignored) {
                        valid = false;
                    }
                    if (!valid) {
                        parseRadialGradientExtended(background, false);
                    }
                } else if ("conic-gradient".equals(fn)) {
                    parseConicGradient(background, false);
                } else if ("repeating-conic-gradient".equals(fn)) {
                    parseConicGradient(background, true);
                } else if ("repeating-linear-gradient".equals(fn)) {
                    parseLinearGradientExtended(background, true);
                } else if ("repeating-radial-gradient".equals(fn)) {
                    parseRadialGradientExtended(background, true);
                }
            }
        }

        /**
         * Parses an arbitrary-angle, multi-stop linear gradient. When
         * {@code repeating} is true the resulting descriptor uses CYCLE_REPEAT.
         */
        /// Flute's SAC parser only special-cases `linear-gradient` and
        /// `radial-gradient` function names; for `conic-gradient` and
        /// `repeating-*-gradient` it falls through to a generic function
        /// parse that wraps bare identifiers in `attr(...)` (SAC_ATTR) instead
        /// of emitting SAC_IDENT. The keyword token itself sits in the
        /// ATTR's stringValue. Treat the two interchangeably so the position
        /// / shape / extent keywords parse the same in both layouts.
        /// The angle `u` in degrees, or null when `u` is not an angle. CSS
        /// has four angle units: `deg`, `rad`, `grad` (400 to a turn) and
        /// `turn`, which the parser reports as a dimension it has no type for.
        private static Double angleDegrees(ScaledUnit u) {
            switch (u.getLexicalUnitType()) {
                case LexicalUnit.SAC_DEGREE:
                    return u.getNumericValue();
                case LexicalUnit.SAC_RADIAN:
                    return u.getNumericValue() * 180.0 / Math.PI;
                case LexicalUnit.SAC_GRADIAN:
                    return u.getNumericValue() * 0.9;
                case LexicalUnit.SAC_DIMENSION:
                    return "turn".equalsIgnoreCase(u.getDimensionUnitText()) ? u.getNumericValue() * 360.0 : null;
                default:
                    return null;
            }
        }

        private static boolean isIdentLike(ScaledUnit u) {
            int t = u.getLexicalUnitType();
            return t == LexicalUnit.SAC_IDENT || t == LexicalUnit.SAC_ATTR;
        }

        private static String identValue(ScaledUnit u) {
            String s = u.getStringValue();
            if (u.getLexicalUnitType() == LexicalUnit.SAC_ATTR && s != null) {
                int paren = s.indexOf('(');
                if (paren >= 0) {
                    int end = s.lastIndexOf(')');
                    if (end > paren) {
                        return s.substring(paren + 1, end).trim();
                    }
                }
            }
            return s;
        }

        /// Describes a gradient for [CssBoxRasterizer], which paints it into a
        /// generated image.
        ///
        /// Always goes through the multi-stop parsers. The two-colour legacy
        /// parsers answer a narrower question (can the oldest theme format hold
        /// this?) and record less than is needed to paint it.
        static GradientSpec describeForRaster(ScaledUnit background, int width, int height, int currentColor) {
            RASTER_CURRENT_COLOR.set(Integer.valueOf(currentColor));
            try {
                return describeForRaster(background, width, height);
            } finally {
                RASTER_CURRENT_COLOR.remove();
            }
        }

        /// The `color` of the rule a gradient is being described for, which
        /// is what a `currentColor` stop means. Unset while a gradient is
        /// parsed for a theme entry, which has no such colour to hold.
        private static final ThreadLocal<Integer> RASTER_CURRENT_COLOR = new ThreadLocal<Integer>();

        private static GradientSpec describeForRaster(ScaledUnit background, int width, int height) {
            CN1Gradient g = new CN1Gradient();
            g.rasterWidth = width;
            g.rasterHeight = height;
            String fn = background.getFunctionName();
            if ("linear-gradient".equals(fn)) {
                g.parseLinearGradientExtended(background, false);
            } else if ("repeating-linear-gradient".equals(fn)) {
                g.parseLinearGradientExtended(background, true);
            } else if ("radial-gradient".equals(fn)) {
                g.parseRadialGradientExtended(background, false);
            } else if ("repeating-radial-gradient".equals(fn)) {
                g.parseRadialGradientExtended(background, true);
            } else if ("conic-gradient".equals(fn)) {
                g.parseConicGradient(background, false);
            } else if ("repeating-conic-gradient".equals(fn)) {
                g.parseConicGradient(background, true);
            }
            Gradient d = g.extendedDescriptor;
            if (!g.valid || d == null) {
                throw new IllegalArgumentException("cannot paint " + fn + "(): "
                        + (g.reason == null ? "unsupported syntax" : g.reason));
            }
            GradientSpec spec = new GradientSpec();
            spec.repeating(d.getCycleMethod() != Gradient.CYCLE_NONE);
            int[] colors = d.getColors();
            float[] positions = d.getPositions();
            List<GradientSpec.Stop> stops = new ArrayList<GradientSpec.Stop>();
            for (int i = 0; i < colors.length; i++) {
                stops.add(new GradientSpec.Stop(colors[i], positions[i] * 100.0, GradientSpec.Unit.PERCENT));
            }
            spec.stops(stops);
            if (d instanceof LinearGradient) {
                spec.type(GradientSpec.Type.LINEAR);
                spec.angleDeg(((LinearGradient) d).getAngleDegrees());
                // `to top right` is not 45 degrees: it is the angle that puts
                // the 50% line through the other two corners, which depends
                // on the shape of the box. The descriptor holds a fixed
                // angle, so the corner is read from the declaration again.
                ScaledUnit to = (ScaledUnit) background.getParameters();
                if (to != null && isIdentLike(to) && "to".equals(identValue(to))) {
                    int cornerX = 0;
                    int cornerY = 0;
                    int words = 0;
                    for (ScaledUnit side = (ScaledUnit) to.getNextLexicalUnit();
                            side != null && isIdentLike(side) && words < 2;
                            side = (ScaledUnit) side.getNextLexicalUnit(), words++) {
                        String name = identValue(side);
                        if ("left".equals(name)) {
                            cornerX = -1;
                        } else if ("right".equals(name)) {
                            cornerX = 1;
                        } else if ("top".equals(name)) {
                            cornerY = -1;
                        } else if ("bottom".equals(name)) {
                            cornerY = 1;
                        }
                    }
                    if (cornerX != 0 && cornerY != 0) {
                        spec.toCorner(true).cornerX(cornerX).cornerY(cornerY);
                    }
                }
            } else if (d instanceof RadialGradient) {
                RadialGradient rg = (RadialGradient) d;
                spec.type(GradientSpec.Type.RADIAL);
                spec.shape(rg.getShape() == RadialGradient.SHAPE_CIRCLE
                        ? GradientSpec.Shape.CIRCLE : GradientSpec.Shape.ELLIPSE);
                switch (rg.getExtent()) {
                    // An extent keyword is handed on as the keyword. The
                    // descriptor's own arithmetic gives an ellipse sized to a
                    // corner equal radii, a circle, where CSS keeps the
                    // proportions of the box: on the wide, short page these
                    // images are painted on that is a very different shape.
                    case RadialGradient.EXTENT_CLOSEST_SIDE:
                        spec.extent(GradientSpec.Extent.CLOSEST_SIDE);
                        break;
                    case RadialGradient.EXTENT_FARTHEST_SIDE:
                        spec.extent(GradientSpec.Extent.FARTHEST_SIDE);
                        break;
                    case RadialGradient.EXTENT_CLOSEST_CORNER:
                        spec.extent(GradientSpec.Extent.CLOSEST_CORNER);
                        break;
                    case RadialGradient.EXTENT_FARTHEST_CORNER:
                        spec.extent(GradientSpec.Extent.FARTHEST_CORNER);
                        break;
                    default: {
                        float[] geometry = new float[4];
                        rg.computeRadii(width, height, geometry);
                        spec.extent(GradientSpec.Extent.EXPLICIT);
                        spec.radiusX(geometry[2]);
                        spec.radiusY(geometry[3]);
                    }
                }
                spec.center(rg.getRelativeCenterX() * 100.0, true, rg.getRelativeCenterY() * 100.0, true);
            } else if (d instanceof ConicGradient) {
                ConicGradient cg = (ConicGradient) d;
                spec.type(GradientSpec.Type.CONIC);
                spec.fromAngleDeg(cg.getFromAngleDegrees());
                spec.center(cg.getRelativeCenterX() * 100.0, true, cg.getRelativeCenterY() * 100.0, true);
            } else {
                throw new IllegalArgumentException("cannot paint " + fn + "()");
            }
            return spec;
        }

        private void parseLinearGradientExtended(ScaledUnit background, boolean repeating) {
            ScaledUnit fn = background;
            // Already passed by isGradient check.
            ScaledUnit p = (ScaledUnit) fn.getParameters();
            if (p == null) {
                reason = "Empty linear-gradient parameters";
                return;
            }
            float angle = 180f; // CSS default for linear-gradient is "to bottom" (180deg)
            boolean toCorner = false;
            // Optionally consume an angle or "to <side>" prefix terminated by comma.
            if (angleDegrees(p) != null) {
                angle = angleDegrees(p).floatValue();
                p = (ScaledUnit) p.getNextLexicalUnit();
                if (p != null && p.getLexicalUnitType() == LexicalUnit.SAC_OPERATOR_COMMA) {
                    p = (ScaledUnit) p.getNextLexicalUnit();
                }
            } else if (isIdentLike(p) && "to".equals(identValue(p))) {
                ScaledUnit nx = (ScaledUnit) p.getNextLexicalUnit();
                if (nx == null) { reason = "Bad 'to' clause"; return; }
                String side1 = identValue(nx);
                ScaledUnit nx2 = (ScaledUnit) nx.getNextLexicalUnit();
                String side2 = (nx2 != null && isIdentLike(nx2)) ? identValue(nx2) : null;
                angle = cssSideToAngle(side1, side2);
                toCorner = side2 != null && ("left".equals(side1) || "right".equals(side1)) != ("left".equals(side2)
                        || "right".equals(side2));
                p = (side2 != null ? (ScaledUnit) nx2.getNextLexicalUnit() : (ScaledUnit) nx.getNextLexicalUnit());
                if (p != null && p.getLexicalUnitType() == LexicalUnit.SAC_OPERATOR_COMMA) {
                    p = (ScaledUnit) p.getNextLexicalUnit();
                }
            }
            // A length on a linear gradient is measured along the gradient line,
            // whose length for a box is |w sin a| + |h cos a|.
            double radians = Math.toRadians(angle);
            double lineLength = Math.abs(rasterWidth * Math.sin(radians)) + Math.abs(rasterHeight * Math.cos(radians));
            if (toCorner && rasterWidth > 0 && rasterHeight > 0) {
                // To a corner the line is not at the 45 degrees the angle
                // above stands for, unless the box is square: it is turned
                // so that its half way line runs through the other two
                // corners, and is then this long. The painter turns it the
                // same way, so lengths along it have to be measured on it.
                lineLength = 2.0 * rasterWidth * rasterHeight / Math.hypot(rasterWidth, rasterHeight);
            }
            ParsedStops st = parseStops(p, lineLength);
            if (st == null || st.colors.length < 2) {
                reason = "Could not parse stops for linear-gradient";
                return;
            }
            LinearGradient lg = new LinearGradient(angle, st.colors, st.positions);
            lg.setCycleMethod(repeating ? Gradient.CYCLE_REPEAT : Gradient.CYCLE_NONE);
            extendedDescriptor = lg;
            this.type = repeating ? Style.BACKGROUND_GRADIENT_REPEATING_LINEAR : Style.BACKGROUND_GRADIENT_LINEAR;
            this.bgTransparency = (byte) 0xff;
            this.valid = true;
        }

        private void parseRadialGradientExtended(ScaledUnit background, boolean repeating) {
            ScaledUnit p = (ScaledUnit) background.getParameters();
            if (p == null) { reason = "Empty radial-gradient parameters"; return; }
            byte shape = RadialGradient.SHAPE_ELLIPSE;
            byte extent = RadialGradient.EXTENT_FARTHEST_CORNER;
            float cx = 0.5f, cy = 0.5f;
            float rx = 1f, ry = 1f;
            boolean sawShapeOrExtent = false;
            boolean sawAt = false;
            float[] centre = {cx, cy};
            // Consume optional shape / extent / at-position clauses until a comma.
            while (p != null && p.getLexicalUnitType() != LexicalUnit.SAC_OPERATOR_COMMA) {
                int t = p.getLexicalUnitType();
                boolean inPrelude = sawShapeOrExtent || sawAt;
                if (isIdentLike(p)) {
                    String s = identValue(p);
                    if ("circle".equals(s)) {
                        shape = RadialGradient.SHAPE_CIRCLE;
                        sawShapeOrExtent = true;
                    } else if ("ellipse".equals(s)) {
                        shape = RadialGradient.SHAPE_ELLIPSE;
                        sawShapeOrExtent = true;
                    } else if ("closest-side".equals(s)) {
                        extent = RadialGradient.EXTENT_CLOSEST_SIDE; sawShapeOrExtent = true;
                    } else if ("closest-corner".equals(s)) {
                        extent = RadialGradient.EXTENT_CLOSEST_CORNER; sawShapeOrExtent = true;
                    } else if ("farthest-side".equals(s)) {
                        extent = RadialGradient.EXTENT_FARTHEST_SIDE; sawShapeOrExtent = true;
                    } else if ("farthest-corner".equals(s)) {
                        extent = RadialGradient.EXTENT_FARTHEST_CORNER; sawShapeOrExtent = true;
                    } else if ("at".equals(s)) {
                        sawAt = true;
                        if (!parsePosition((ScaledUnit) p.getNextLexicalUnit(), centre)) {
                            return;
                        }
                        if (positionEnd != null) {
                            p = positionEnd;
                            sawShapeOrExtent = true;
                        }
                    } else if (sawAt) {
                        applyPositionKeyword(s, centre);
                    } else if (!inPrelude) {
                        // Not a shape or an extent, so the gradient has no
                        // prelude and this is its first stop, a named colour.
                        break;
                    } else {
                        reason = "Unrecognized radial-gradient ident: " + s; return;
                    }
                } else if (t == LexicalUnit.SAC_PERCENTAGE) {
                    if (sawAt) {
                        // first percentage is X, second is Y
                        float v = (float) (p.getNumericValue() / 100f);
                        ScaledUnit n = (ScaledUnit) p.getNextLexicalUnit();
                        if (n != null && n.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
                            centre[0] = v;
                            centre[1] = (float) (n.getNumericValue() / 100f);
                            p = n;
                        } else {
                            centre[0] = v;
                        }
                        sawShapeOrExtent = true;
                    } else {
                        // explicit radius
                        rx = (float) (p.getNumericValue() / 100f);
                        ScaledUnit n = (ScaledUnit) p.getNextLexicalUnit();
                        if (n != null && n.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
                            ry = (float) (n.getNumericValue() / 100f);
                            p = n;
                            if (rasterWidth > 0 && rasterHeight > 0) {
                                // In CSS the first percentage is of the
                                // box's width and the second of its height.
                                // RadialGradient measures both against the
                                // longer side, so with a box to hand they are
                                // restated in that unit.
                                float ref = Math.max(rasterWidth, rasterHeight);
                                rx = rx * rasterWidth / ref;
                                ry = ry * rasterHeight / ref;
                            }
                        } else {
                            ry = rx;
                        }
                        extent = RadialGradient.EXTENT_EXPLICIT;
                        sawShapeOrExtent = true;
                    }
                } else if (isLength(p)) {
                    if (rasterWidth <= 0 || rasterHeight <= 0) {
                        // Used to be skipped without a word, leaving a gradient
                        // centred or sized somewhere other than where the rule
                        // put it. Declining sends the rule to a generated
                        // image, where the length has a box to be measured in.
                        reason = "A length in the shape or position of a radial-gradient "
                                + "cannot be expressed as a native gradient";
                        return;
                    }
                    ScaledUnit n = (ScaledUnit) p.getNextLexicalUnit();
                    boolean pair = n != null && isLength(n);
                    if (sawAt) {
                        centre[0] = (float) (rasterLength(p, rasterWidth) / rasterWidth);
                        if (pair) {
                            centre[1] = (float) (rasterLength(n, rasterHeight) / rasterHeight);
                            p = n;
                        }
                    } else {
                        // RadialGradient measures an explicit radius against the
                        // longer side of the box.
                        float ref = Math.max(rasterWidth, rasterHeight);
                        rx = (float) (rasterLength(p, ref) / ref);
                        if (pair) {
                            ry = (float) (rasterLength(n, ref) / ref);
                            p = n;
                        } else {
                            ry = rx;
                        }
                        extent = RadialGradient.EXTENT_EXPLICIT;
                    }
                    sawShapeOrExtent = true;
                } else if (!inPrelude) {
                    // The first stop, written as a colour value: the plain
                    // radial-gradient(#fff, #000). Stepping past it here cost
                    // the gradient its first colour and, with only two, the
                    // whole parse.
                    break;
                }
                p = (ScaledUnit) p.getNextLexicalUnit();
            }
            cx = centre[0];
            cy = centre[1];
            if (sawShapeOrExtent && p != null && p.getLexicalUnitType() == LexicalUnit.SAC_OPERATOR_COMMA) {
                p = (ScaledUnit) p.getNextLexicalUnit();
            }
            // A length on a radial gradient is measured along its horizontal
            // radius, which the descriptor works out from the shape and extent.
            double stopBasis = 0;
            if (rasterWidth > 0 && rasterHeight > 0) {
                float[] geometry = new float[4];
                new RadialGradient(new int[] {0, 0}, new float[] {0f, 1f})
                        .setShape(shape).setExtent(extent)
                        .setRelativeCenterX(cx).setRelativeCenterY(cy)
                        .setRelativeRadiusX(rx).setRelativeRadiusY(ry)
                        .computeRadii(rasterWidth, rasterHeight, geometry);
                stopBasis = geometry[2];
            }
            ParsedStops st = parseStops(p, stopBasis);
            if (st == null || st.colors.length < 2) {
                reason = "Could not parse stops for radial-gradient";
                return;
            }
            RadialGradient rg = new RadialGradient(st.colors, st.positions);
            rg.setShape(shape).setExtent(extent)
                    .setRelativeCenterX(cx).setRelativeCenterY(cy)
                    .setRelativeRadiusX(rx).setRelativeRadiusY(ry)
                    .setCycleMethod(repeating ? Gradient.CYCLE_REPEAT : Gradient.CYCLE_NONE);
            extendedDescriptor = rg;
            this.type = repeating ? Style.BACKGROUND_GRADIENT_REPEATING_RADIAL : Style.BACKGROUND_GRADIENT_RADIAL_FULL;
            this.bgTransparency = (byte) 0xff;
            this.valid = true;
        }

        /// `repeating` is `repeating-conic-gradient`: the stops are gone
        /// round again past the last of them, up to the full turn.
        private void parseConicGradient(ScaledUnit background, boolean repeating) {
            ScaledUnit p = (ScaledUnit) background.getParameters();
            if (p == null) { reason = "Empty conic-gradient parameters"; return; }
            float fromAngle = 0f;
            float cx = 0.5f, cy = 0.5f;
            boolean consumedHeader = false;
            // Optional "from <angle>" and "at <pos>" prefix.
            while (p != null && p.getLexicalUnitType() != LexicalUnit.SAC_OPERATOR_COMMA) {
                if (isIdentLike(p)) {
                    String s = identValue(p);
                    if ("from".equals(s)) {
                        ScaledUnit nx = (ScaledUnit) p.getNextLexicalUnit();
                        if (nx != null && angleDegrees(nx) != null) {
                            fromAngle = angleDegrees(nx).floatValue();
                            p = nx;
                        }
                        consumedHeader = true;
                    } else if ("at".equals(s)) {
                        float[] centre = {cx, cy};
                        if (!parsePosition((ScaledUnit) p.getNextLexicalUnit(), centre)) {
                            return;
                        }
                        cx = centre[0];
                        cy = centre[1];
                        if (positionEnd != null) {
                            p = positionEnd;
                        }
                        consumedHeader = true;
                    } else {
                        break;
                    }
                } else {
                    break;
                }
                p = (ScaledUnit) p.getNextLexicalUnit();
            }
            if (consumedHeader && p != null && p.getLexicalUnitType() == LexicalUnit.SAC_OPERATOR_COMMA) {
                p = (ScaledUnit) p.getNextLexicalUnit();
            }
            ParsedStops st = parseStops(p, 0);
            if (st == null || st.colors.length < 2) {
                reason = "Could not parse stops for conic-gradient";
                return;
            }
            ConicGradient cg = new ConicGradient(st.colors, st.positions);
            cg.setRelativeCenterX(cx).setRelativeCenterY(cy).setFromAngleDegrees(fromAngle);
            cg.setCycleMethod(repeating ? Gradient.CYCLE_REPEAT : Gradient.CYCLE_NONE);
            extendedDescriptor = cg;
            this.type = Style.BACKGROUND_GRADIENT_CONIC;
            this.bgTransparency = (byte) 0xff;
            this.valid = true;
        }

        private static float cssSideToAngle(String s1, String s2) {
            // Canonical CSS "to <side>" -> angle in CSS degrees (0=up, 90=right).
            if (s2 == null) {
                if ("top".equals(s1)) return 0f;
                if ("right".equals(s1)) return 90f;
                if ("bottom".equals(s1)) return 180f;
                if ("left".equals(s1)) return 270f;
            } else {
                // diagonals
                if (("top".equals(s1) && "right".equals(s2)) || ("right".equals(s1) && "top".equals(s2))) return 45f;
                if (("bottom".equals(s1) && "right".equals(s2)) || ("right".equals(s1) && "bottom".equals(s2))) return 135f;
                if (("bottom".equals(s1) && "left".equals(s2)) || ("left".equals(s1) && "bottom".equals(s2))) return 225f;
                if (("top".equals(s1) && "left".equals(s2)) || ("left".equals(s1) && "top".equals(s2))) return 315f;
            }
            return 180f;
        }

        /// Applies one position keyword to a centre, touching only the axis it
        /// names, so `at top left` lands in the corner rather than on whichever
        /// edge was written last.
        /// The last token [#parsePosition] read, or null when it read none.
        private ScaledUnit positionEnd;

        /// Reads the position that follows `at` in a radial or conic
        /// gradient into `centre`, as fractions of the box.
        ///
        /// One or two values are an x and a y (`left`, `20px 30px`,
        /// `center top`), a missing one staying where `centre` had it. Three
        /// or four are offsets from named edges: `right 20px bottom 10px` is
        /// 20px in from the right and 10px up from the bottom.
        ///
        /// #### Returns
        ///
        /// false, with [#reason] set, when the position holds a length and
        /// there is no box to measure it in.
        private boolean parsePosition(ScaledUnit first, float[] centre) {
            positionEnd = null;
            List<ScaledUnit> tokens = new ArrayList<ScaledUnit>();
            for (ScaledUnit u = first; u != null; u = (ScaledUnit) u.getNextLexicalUnit()) {
                int t = u.getLexicalUnitType();
                boolean keyword = isIdentLike(u) && isPositionKeyword(identValue(u));
                if (!keyword && t != LexicalUnit.SAC_PERCENTAGE && !isLength(u)) {
                    break;
                }
                tokens.add(u);
            }
            if (tokens.isEmpty()) {
                return true;
            }
            boolean edgeOffsets = tokens.size() > 2;
            boolean xSet = false;
            for (int i = 0; i < tokens.size(); i++) {
                ScaledUnit u = tokens.get(i);
                if (!isIdentLike(u)) {
                    Float f = positionFraction(u, !xSet);
                    if (f == null) {
                        return false;
                    }
                    centre[xSet ? 1 : 0] = f.floatValue();
                    xSet = true;
                    continue;
                }
                String s = identValue(u);
                if ("center".equals(s)) {
                    centre[xSet ? 1 : 0] = 0.5f;
                    xSet = true;
                    continue;
                }
                boolean horizontal = "left".equals(s) || "right".equals(s);
                boolean fromStart = "left".equals(s) || "top".equals(s);
                float v = fromStart ? 0f : 1f;
                if (edgeOffsets && i + 1 < tokens.size() && !isIdentLike(tokens.get(i + 1))) {
                    Float f = positionFraction(tokens.get(i + 1), horizontal);
                    if (f == null) {
                        return false;
                    }
                    v = fromStart ? f.floatValue() : 1f - f.floatValue();
                    i++;
                }
                centre[horizontal ? 0 : 1] = v;
                if (horizontal) {
                    xSet = true;
                }
            }
            positionEnd = tokens.get(tokens.size() - 1);
            return true;
        }

        private static boolean isPositionKeyword(String s) {
            return "left".equals(s) || "right".equals(s) || "top".equals(s) || "bottom".equals(s)
                    || "center".equals(s);
        }

        /// One value of a position as a fraction of the box's width or
        /// height, or null, with [#reason] set, for a length when there is
        /// no box.
        private Float positionFraction(ScaledUnit u, boolean horizontal) {
            if (u.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
                return (float) (u.getNumericValue() / 100f);
            }
            int basis = horizontal ? rasterWidth : rasterHeight;
            if (basis <= 0) {
                // Declining sends the rule to a generated image, where the
                // length has a box to be measured in.
                reason = "A length in the position of a gradient cannot be expressed as a native gradient";
                return null;
            }
            return (float) (rasterLength(u, basis) / basis);
        }

        private static void applyPositionKeyword(String s, float[] centre) {
            if ("left".equals(s)) {
                centre[0] = 0f;
            } else if ("right".equals(s)) {
                centre[0] = 1f;
            } else if ("top".equals(s)) {
                centre[1] = 0f;
            } else if ("bottom".equals(s)) {
                centre[1] = 1f;
            }
        }

        private static boolean isLength(ScaledUnit u) {
            switch (u.getLexicalUnitType()) {
                case LexicalUnit.SAC_PIXEL:
                case LexicalUnit.SAC_POINT:
                case LexicalUnit.SAC_MILLIMETER:
                case LexicalUnit.SAC_CENTIMETER:
                case LexicalUnit.SAC_INCH:
                case LexicalUnit.SAC_EM:
                    return true;
                case LexicalUnit.SAC_DIMENSION: {
                    // The units the parser has no type of its own for, and
                    // rasterLength() measures against the page.
                    String unit = u.getDimensionUnitText();
                    return "rem".equals(unit) || "vw".equals(unit) || "vh".equals(unit)
                            || "vmin".equals(unit) || "vmax".equals(unit);
                }
                default:
                    return false;
            }
        }

        /// Size of the box a gradient is being parsed for, or 0 when it is
        /// parsed as a resolution-independent theme entry.
        ///
        /// A native gradient is described in fractions of whatever box it is
        /// later painted into, so a length in it (a stop at `20px`, a centre at
        /// `10px 10px`) cannot be recorded and the parse is declined. A gradient
        /// being painted into a generated image has a known box, and the length
        /// is converted against it.
        int rasterWidth;
        int rasterHeight;

        private static final class ParsedStops {
            int[] colors;
            float[] positions;
        }

        /// Parses a comma-separated stops list (color, color stop?, ...) into
        /// arrays of ARGB ints and [0,1] positions. Missing positions are
        /// auto-distributed linearly between the surrounding fixed positions.
        ///
        /// A position may be a percentage, an angle (the stops of a conic
        /// gradient, as a fraction of the full turn), or a length when
        /// `lengthBasis` is positive: the length the gradient runs over, in the
        /// pixels of the image it is being painted into.
        /// The colour half way between two, blended with alpha taken into
        /// account so a transparent neighbour does not darken it.
        private static int midColor(int a, int b) {
            int aa = a >>> 24;
            int ba = b >>> 24;
            int alpha = (aa + ba) / 2;
            if (aa + ba == 0) {
                return 0;
            }
            int out = alpha << 24;
            for (int shift = 16; shift >= 0; shift -= 8) {
                int ca = (a >> shift) & 0xff;
                int cb = (b >> shift) & 0xff;
                out |= ((ca * aa + cb * ba) / (aa + ba)) << shift;
            }
            return out;
        }

        private static ParsedStops parseStops(ScaledUnit start, double lengthBasis) {
            if (start == null) return null;
            java.util.ArrayList<Integer> colors = new java.util.ArrayList<>();
            java.util.ArrayList<Float> positions = new java.util.ArrayList<>();
            ScaledUnit p = start;
            Float hint = null;
            while (p != null) {
                int t = p.getLexicalUnitType();
                if (t == LexicalUnit.SAC_OPERATOR_COMMA) {
                    p = (ScaledUnit) p.getNextLexicalUnit();
                    continue;
                }
                if (!colors.isEmpty() && (t == LexicalUnit.SAC_PERCENTAGE || isLength(p) || angleDegrees(p) != null)) {
                    // A position with no colour, between two stops, is a
                    // colour hint: where the blend of its neighbours is half
                    // way. It is remembered until the colour after it is read.
                    if (t == LexicalUnit.SAC_PERCENTAGE) {
                        hint = (float) (p.getNumericValue() / 100f);
                    } else if (angleDegrees(p) != null) {
                        hint = (float) (angleDegrees(p).doubleValue() / 360.0);
                    } else if (lengthBasis <= 0) {
                        return null;
                    } else {
                        hint = (float) (rasterLength(p, lengthBasis) / lengthBasis);
                    }
                    p = (ScaledUnit) p.getNextLexicalUnit();
                    continue;
                }
                int rgb;
                int alpha;
                Integer current = RASTER_CURRENT_COLOR.get();
                if (current != null && isIdentLike(p) && "currentColor".equalsIgnoreCase(identValue(p))) {
                    rgb = current.intValue() & 0xffffff;
                    alpha = current.intValue() >>> 24;
                } else {
                    try {
                        rgb = getColorInt(p);
                        Integer a = getColorAlphaInt(p);
                        alpha = a == null ? 0xff : a.intValue();
                    } catch (RuntimeException ex) {
                        return null;
                    }
                }
                int argb = (alpha << 24) | (rgb & 0xffffff);
                if (hint != null) {
                    // The hint becomes a stop of the half-way colour. CSS
                    // bends the blend through that point along a curve; two
                    // straight runs meeting there are what the stop list of a
                    // theme can hold.
                    colors.add(midColor(colors.get(colors.size() - 1).intValue(), argb));
                    positions.add(hint);
                    hint = null;
                }
                ScaledUnit nx = (ScaledUnit) p.getNextLexicalUnit();
                // A stop is a colour and up to two positions. `red 20% 40%`
                // is the colour held from 20% to 40%, which is the same as
                // the two stops `red 20%, red 40%`.
                int placed = 0;
                while (nx != null && placed < 2) {
                    int nt = nx.getLexicalUnitType();
                    Float pos;
                    if (nt == LexicalUnit.SAC_PERCENTAGE) {
                        pos = (float) (nx.getNumericValue() / 100f);
                    } else if (angleDegrees(nx) != null) {
                        // A conic stop is placed by an angle, in any of the
                        // four units the gradient's own angle accepts.
                        pos = (float) (angleDegrees(nx).doubleValue() / 360.0);
                    } else if (isLength(nx)) {
                        if (lengthBasis <= 0) {
                            // No box to measure the length in; see rasterWidth.
                            return null;
                        }
                        pos = (float) (rasterLength(nx, lengthBasis) / lengthBasis);
                    } else {
                        break;
                    }
                    colors.add(argb);
                    positions.add(pos);
                    placed++;
                    nx = (ScaledUnit) nx.getNextLexicalUnit();
                }
                if (placed == 0) {
                    colors.add(argb);
                    positions.add(null);
                }
                p = nx;
            }
            if (colors.isEmpty()) return null;
            int n = colors.size();
            if (positions.get(0) == null) positions.set(0, 0f);
            if (positions.get(n - 1) == null) positions.set(n - 1, 1f);
            // distribute null positions evenly between fixed anchors
            for (int i = 1; i < n - 1; i++) {
                if (positions.get(i) == null) {
                    int j = i;
                    while (j < n && positions.get(j) == null) j++;
                    float p0 = positions.get(i - 1);
                    float p1 = (j < n && positions.get(j) != null) ? positions.get(j) : 1f;
                    int span = (j - (i - 1));
                    for (int k = i; k < j; k++) {
                        positions.set(k, p0 + (p1 - p0) * ((k - (i - 1)) / (float) span));
                    }
                    i = j - 1;
                }
            }
            // enforce monotonic positions
            float prev = positions.get(0);
            for (int i = 1; i < n; i++) {
                if (positions.get(i) < prev) positions.set(i, prev);
                prev = positions.get(i);
            }
            ParsedStops st = new ParsedStops();
            st.colors = new int[n];
            st.positions = new float[n];
            for (int i = 0; i < n; i++) {
                st.colors[i] = colors.get(i);
                st.positions[i] = positions.get(i);
            }
            return st;
        }
        
        private XYVal parseTransformCoordVal(String val) {
            XYVal out = new XYVal();
            switch (val) {
                case "center" : out.x = 0.5; out.y = 0.5; break;
                case "left" : out.x = 0; out.y = -1; out.axis = "x"; break;
                case "right" : out.x = 1; out.y = -1; out.axis = "x"; break;
                case "bottom" : out.x = -1;; out.y = 1; out.axis = "y"; break;
                case "top" : out.x = -1; out.y = 0; out.axis = "y"; break;
                default: return out;
            }
            out.valid = true;
            return out;
        }
        
        private XYVal parseTransformCoordVal(double val, boolean x) {
            XYVal out = new XYVal();
            if (x) {
                out.y = 0.5;
                out.x = val / 100;
                out.axis = "x";
            } else {
                out.y = val / 100;
                out.x = 0.5;
                out.axis = "y";
            }
            out.valid = true;
            return out;
        }
        
        
        
        private void parseRadialGradient(ScaledUnit background) {
            if (background == null || background.getLexicalUnitType() != LexicalUnit.SAC_FUNCTION || !"radial-gradient".equals(background.getFunctionName())) {
                return;
            }
            
            ScaledUnit params = (ScaledUnit)background.getParameters();
            if (params == null) {
                reason = "No parameters found in radial-gradient() function [1]";
                return;
            }
            
            ScaledUnit param1 = params;
            ScaledUnit param2 = null;
            double relX = 0.5;
            double relY = 0.5;
            double relSize = 1.0;
            int step = 0;
            while (param1 != null) {
                // Parse the first parameter of radial-gradient
                switch (param1.getLexicalUnitType()) {
                    case LexicalUnit.SAC_IDENT: {
                        switch (param1.getStringValue()) {
                            case "circle": {
                                if (step != 0) {
                                    reason = "Unrecognized syntax for radial gradient [2]";
                                    return;
                                }
                                step++;
                                ScaledUnit nex = (ScaledUnit)param1.getNextLexicalUnit();
                                if (nex == null) {
                                    reason = "Unrecognized syntax for radial gradient [3]";
                                    return;
                                }
                                if (nex.getLexicalUnitType() == LexicalUnit.SAC_OPERATOR_COMMA) {
                                    // It's a circle at center
                                    param1 = null;
                                    param2 = (ScaledUnit)nex.getNextLexicalUnit();
                                    break; 
                                }
                                param1 = nex;
                                //reason = "Unsupported parameter following 'circle' in radial gradient.";
                                //return;
                                break;
                            }
                            case "closest-side" : {
                                // This is the only extent value that is supported.
                                step++;
                                param1 = (ScaledUnit)param1.getNextLexicalUnit();
                                if (param1 != null && param1.getLexicalUnitType() == LexicalUnit.SAC_OPERATOR_COMMA) {
                                    param1 = null;
                                }
                                break;
                                
                            }
                            case "at" : {
                                ScaledUnit nex = (ScaledUnit)param1.getNextLexicalUnit();
                                if (nex == null) {
                                    reason = "Invalid syntax for radial-gradient position.  'at' followed by nothing. [4]";
                                    return;
                                }
                                if (nex.getLexicalUnitType() == LexicalUnit.SAC_IDENT || nex.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
                                    XYVal val, val2;
                                    if (nex.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
                                        val = parseTransformCoordVal(nex.getNumericValue(), true);
                                    } else {
                                        val = parseTransformCoordVal(nex.getStringValue());
                                    }
                                    if (!val.valid) {
                                        reason = "Invalid position coordinate for radial-gradient. [5]";
                                        return;
                                    }
                                    
                                    
                                    
                                    if ("x".equals(val.axis)) {
                                        relX = val.x;
                                    } else if ("y".equals(val.axis)) {
                                        relY = val.y;
                                    } else {
                                        relX = val.x;
                                        relY = val.y;
                                    }
                                    
                                    nex = (ScaledUnit)nex.getNextLexicalUnit();
                                    if (nex == null) {
                                        reason = "Invalid radial-gradient syntax.  No color information provided. [6]";
                                        return;
                                    }
                                    
                                    if (nex.getLexicalUnitType() == LexicalUnit.SAC_OPERATOR_COMMA) {
                                        // we have our position.
                                        param2 = (ScaledUnit)nex.getNextLexicalUnit();
                                        param1 = null;
                                        break;
                                    }
                                    
                                    if (nex.getLexicalUnitType() == LexicalUnit.SAC_IDENT || nex.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
                                        if (nex.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
                                            val2 = parseTransformCoordVal(nex.getNumericValue(), "y".equals(val.axis));
                                        } else {
                                            val2 = parseTransformCoordVal(nex.getStringValue());
                                        }
                                        
                                        if ("x".equals(val2.axis)) {
                                            relX = val2.x;
                                        } else if ("y".equals(val2.axis)) {
                                            relY = val2.y;
                                        } else if ("x".equals(val.axis)) {
                                            relY = val2.y;
                                        } else if ("y".equals(val.axis)) {
                                            relX = val2.x;
                                        } else {
                                            relY = val2.y;
                                        }
                                    }
                                    
                                    nex = (ScaledUnit)nex.getNextLexicalUnit();
                                    
                                    if (nex == null || nex.getLexicalUnitType() != LexicalUnit.SAC_OPERATOR_COMMA) {
                                        reason = "Invalid radial-gradient syntax.  No color information provided. [7]";
                                        return;
                                    }
                                    
                                    param1 = null;
                                    param2 = (ScaledUnit) nex.getNextLexicalUnit();
                                    break;
                                    
                                    
                                }
                                // A length after 'at' is outside this parser's
                                // grammar. Leaving the switch without advancing
                                // param1 would spin the enclosing loop forever,
                                // so decline and let the extended parser take it.
                                reason = "Unsupported position after 'at' in radial-gradient. [4b]";
                                return;
                            }
                            
                                
                            
                            default:
                                reason = "Unsupported syntax for radial-gradient. ("+param1.getStringValue()+") [8]";
                                return;

                        }
                        break;
                    }
                    default:
                        // Anything that is not a keyword -- most commonly the
                        // first colour of the ordinary radial-gradient(#fff, #000),
                        // or a length such as 'circle 40px' -- is not this
                        // parser's to read. It must return rather than fall out
                        // of the switch: nothing has advanced param1, and the
                        // loop condition would stay true forever.
                        reason = "Unsupported first argument for radial-gradient. [8b]";
                        return;
                }
            }
            if (param2 == null) {
                reason = "No color information provided (param2==null) [9]";
                return;
            }
            
            Integer color1 = null;
            Integer color2 = null;
            int alpha = 0;
            
            
            while (param2 != null) {
                // parse 2nd param of radial-gradient
                if (color1 == null) {
                    color1 = getColorInt(param2);
                    alpha = getColorAlphaInt(param2);
                    ScaledUnit nex = (ScaledUnit)param2.getNextLexicalUnit();
                    if (nex == null) {
                        reason = "Invalid radial gradient syntax.  Missing 2nd color [11]";
                        return;
                    }
                    
                    if (nex.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
                        if (Math.abs(nex.getNumericValue()) > 0.0001) {
                            reason = "CN1 native gradients must have start color at 0%.  Falling back to use image background. [12]";
                            return;
                        }
                        nex = (ScaledUnit)nex.getNextLexicalUnit();
                    }
                    if (nex == null || nex.getLexicalUnitType()!= LexicalUnit.SAC_OPERATOR_COMMA) {
                        reason = "Invalid radial gradient syntax.  Missing 2nd color";
                        return;
                    }
                    param2 = (ScaledUnit)nex.getNextLexicalUnit();
                } else if (color2 == null) {
                    color2 = getColorInt(param2);
                    int alpha2 = getColorAlphaInt(param2);
                    if (alpha2 != alpha) {
                        reason = "Codename One only native supports gradients with the same alpha for start and end colors [13]";
                        return;
                    }
                    ScaledUnit nex = (ScaledUnit)param2.getNextLexicalUnit();
                    if (nex == null) {
                        break;
                    } else if (nex.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
                        relSize = nex.getNumericValue() / 100;
                    }
                    
                    nex = (ScaledUnit)nex.getNextLexicalUnit();
                    
                    // This should be the last parameter
                    if (nex != null) {
                        reason = "Only radial gradients with two color stops are supported natively in CN1.  Falling back to image background. [14]";
                        return;
                    }
                    param2 = null;
                }
                
            }
            
            if (color1 == null || color2 == null) {
                reason = "Failed to set either start or end color when parsing radial-gradient [15]";
                return;
            }
            
            type = Style.BACKGROUND_GRADIENT_RADIAL;
            gradientX = (float)relX;
            gradientY = (float)relY;
            this.bgTransparency = (byte)alpha;
            this.startColor = color1;
            this.endColor = color2;
            this.size = (float)relSize;
            this.valid = true;
            
            
        }
        
        
        
        private void parseLinearGradient(ScaledUnit background) {
            
            ScaledUnit linearGradientFunc = null;
            int gradientType = 0;
            boolean reverse = false;
            Integer startColor = null;
            Integer endColor = null;
            int alpha = -1;
            
            loop: while (background != null) {
                switch (background.getLexicalUnitType()) {
                    case LexicalUnit.SAC_FUNCTION:
                        if ("linear-gradient".equals(background.getFunctionName())) {
                            linearGradientFunc = background;
                            break loop;
                        }
                }
                background = (ScaledUnit)background.getNextLexicalUnit();
            }
            
            if (linearGradientFunc == null) {
                return;
            }
            
            ScaledUnit params = (ScaledUnit)linearGradientFunc.getParameters();
            if (params == null) {
                return;
            }
            
            
            ScaledUnit param1 = params;
            switch (param1.getLexicalUnitType()) {
                case LexicalUnit.SAC_IDENT: {
                    String identVal = param1.getStringValue();
                    if ("to".equals(identVal)) {
                        param1 = (ScaledUnit)param1.getNextLexicalUnit();
                        if (param1 == null) {
                            reason = "Invalid linear-gradient syntax.  'to' must be followed by a side.";
                            return;
                        }
                        if (param1.getLexicalUnitType() == LexicalUnit.SAC_IDENT) {
                            String sideStr = param1.getStringValue();
                            switch (sideStr) {
                                case "top" : {
                                    gradientType = Style.BACKGROUND_GRADIENT_LINEAR_VERTICAL;
                                    reverse = true;
                                    break;
                                    
                                }
                                case "bottom" : {
                                    gradientType = Style.BACKGROUND_GRADIENT_LINEAR_VERTICAL;
                                    break;
                                }
                                case "left" : {
                                    gradientType = Style.BACKGROUND_GRADIENT_LINEAR_HORIZONTAL;
                                    reverse = true;
                                    break;
                                }
                                case "right": {
                                    gradientType = Style.BACKGROUND_GRADIENT_LINEAR_HORIZONTAL;
                                    break;
                                }
                                default :
                                    reason = "Unrecognized side identifier '"+sideStr+"'.  Expected top, left, bottom, or right";
                                    return;
      
                            }
                        } else {
                            reason = "Unsupported syntax following to ident in linear-gradient.";
                            return;
                        }
                    } else {
                        reason = "Unsupported syntax for first parameter of linear-gradient.  Only 'to' and 'degree' values are supported";
                        return;
                    }
                    
                    break;
                }
                
                
                case LexicalUnit.SAC_RADIAN:
                case LexicalUnit.SAC_DEGREE: {
                    double degreeVal = params.getNumericValue();
                    degreeVal = (params.getLexicalUnitType() ==  LexicalUnit.SAC_RADIAN) ?
                            (degreeVal * 180.0/Math.PI) : degreeVal;

                    if (Math.abs(degreeVal) < 0.0001) {
                        gradientType = Style.BACKGROUND_GRADIENT_LINEAR_VERTICAL;
                        reverse = true;  //bottom to top
                    } else if (Math.abs(degreeVal - 90) < 0.0001 ) {
                        gradientType = Style.BACKGROUND_GRADIENT_LINEAR_HORIZONTAL;
                    } else if (Math.abs(degreeVal - 180) < 0.0001) {
                        gradientType = Style.BACKGROUND_GRADIENT_LINEAR_VERTICAL;
                    } else if (Math.abs(degreeVal - 270) < 0.0001) {
                        gradientType = Style.BACKGROUND_GRADIENT_LINEAR_HORIZONTAL;
                        reverse = true;
                    } else {
                        reason = "Only 0, 90, 180, and 270 degrees supported.";
                        return;
                    }
                    break;

                }
                default:
                    System.err.println("Expected degree.  Found lexical type" +param1.getLexicalUnitType());
                    System.err.println("Currently only degree and radian parameters supported for first arg of linear-gradient");
                    // We only support degree and radian first param right now.
                    return; 

            }

            ScaledUnit param2 = (ScaledUnit)param1.getNextLexicalUnit();
            if (param2 == null) {
                return;
            }
            
            if (param2.getLexicalUnitType() == LexicalUnit.SAC_OPERATOR_COMMA) {
                param2 = (ScaledUnit)param2.getNextLexicalUnit();
            }
            if (param2 == null) {
                return;
            }

            switch (param2.getLexicalUnitType()) {
                case LexicalUnit.SAC_IDENT:
                case LexicalUnit.SAC_FUNCTION:
                case LexicalUnit.SAC_RGBCOLOR:
                case LexicalUnit.SAC_ATTR:
                    if (reverse) {
                        endColor = getColorInt(param2);
                    } else {
                        startColor = getColorInt(param2);
                    }
                    alpha = getColorAlphaInt(param2);
                break;
                default:
                    System.err.println("Expected color for 2nd parameter of linear-gradient");
                    return;
            }
            
            ScaledUnit param3 = (ScaledUnit)param2.getNextLexicalUnit();
            if (param3 == null) {
                return;
            }
            if (param3.getLexicalUnitType() == LexicalUnit.SAC_OPERATOR_COMMA) {
                param3 = (ScaledUnit)param3.getNextLexicalUnit();
            }
            if (param3 == null) {
                return;
            }
            
            switch (param3.getLexicalUnitType()) {
                case LexicalUnit.SAC_IDENT:
                case LexicalUnit.SAC_FUNCTION:
                case LexicalUnit.SAC_RGBCOLOR:
                case LexicalUnit.SAC_ATTR:
                    if (reverse) {
                        startColor = getColorInt(param3);
                    } else {
                        endColor = getColorInt(param3);
                    }
                    int alpha2 = getColorAlphaInt(param3);
                    if (alpha2 != alpha) {
                        // Alphas don't match so the gradient can't be expressed using CN1 gradients.
                        reason = "alphas of start and end colors don't match";
                        return;
                    }
                    
                break;
                    
                    
                default: 
                    System.err.println("Error processing background rule "+background+" for selector "+currentId);
                    System.err.println("Expecting color for param 3 of linear-gradient but found "+param3+" of type "+param3.getLexicalUnitType());
                    System.err.println("This gradient will need to be generated as an image border, which will slow down CSS compilation.");
                    //new RuntimeException("Error processing background rule "+background).printStackTrace(System.err);
                    return;
            }
           
            
            this.startColor = startColor;
            this.endColor = endColor;
            this.type = gradientType;
            this.bgTransparency = (byte)alpha;
            this.valid = true;
            /*
            Object[] out = new Object[] {
                startColor,
                endColor,
                0f,
                0f,
                0f
            };
            
            */
            
        }
        
        Object[] getThemeBgGradient() {
            if (!valid || extendedDescriptor != null) {
                // Extended descriptor cases are emitted via bgGradientEx instead.
                return null;
            }
            return new Object[]{
                startColor,
                endColor,
                gradientX,
                gradientY,
                size
            };
        }

        byte getBgTransparency() {
            if (valid) {
                return 0;
            }
            return bgTransparency;
        }
        
    }
    
    //private int currentScreenWidth=1080;
    //private int currentScreenHeight=1920;
    
    /*
    LexicalUnit px(LexicalUnit val) {
        switch (val.getLexicalUnitType()) {
            case LexicalUnit.SAC_CENTIMETER:
            case LexicalUnit.SAC_MILLIMETER:
            case LexicalUnit.SAC_PIXEL:
                
        }
        return val;
    }
    */
    /*
    double px(double val) {
        switch (targetDensity) {
            
            case com.codename1.ui.Display.DENSITY_MEDIUM:
                return val;

            // Generate High Resolution MultiImage
            case com.codename1.ui.Display.DENSITY_HIGH:
                return val*480.0/320.0;

            // Generate Very High Resolution MultiImage
            case com.codename1.ui.Display.DENSITY_VERY_HIGH:
                return val*2.0;

            // Generate HD Resolution MultiImage
            case com.codename1.ui.Display.DENSITY_HD:
                return val*1080.0/320.0;

            // Generate HD560 Resolution MultiImage
            case com.codename1.ui.Display.DENSITY_560:
                return val*1500.0/320.0;

            // Generate HD2 Resolution MultiImage
            case com.codename1.ui.Display.DENSITY_2HD:
                return val*2000.0/320.0;

            // Generate 4k Resolution MultiImage
            case com.codename1.ui.Display.DENSITY_4K:
                return val*2500.0/320.0;
                
        }
        throw new RuntimeException("Unsupported density");
    }
    */
    public class FontFace {
        File fontFile;
        LexicalUnit fontFamily;
        LexicalUnit src;
        LexicalUnit fontWeight;
        LexicalUnit fontStretch;
        LexicalUnit fontStyle;
        
        URL getURL() {
            try {
                if (src == null) {
                    return null;
                }

                switch (src.getLexicalUnitType()) {
                    case LexicalUnit.SAC_URI:
                        String url = src.getStringValue();
                        if (url.startsWith("github://")) {
                            //url(https://raw.githubusercontent.com/google/fonts/master/ofl/sourcesanspro/SourceSansPro-Light.ttf);
                            url = "https://raw.githubusercontent.com/" + url.substring(9).replace("/blob/master/", "/master/");
                            return new URL(url);
                        }
                        if (url.startsWith("http://") || url.startsWith("https://")) {
                            return new URL(url);
                        } else {
                            return new URL(baseURL, url);
                        }
                }
                return null;
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        }
        
        File getFontFile() {
            if (fontFile == null) {
                try {
                    URL url = getURL();
                    if (url == null) {
                        return null;
                    }
                    File parentDir = cssFile.getParentFile();
                    if (url.getProtocol().startsWith("http")) {
                        // If it is remote, check so see if we've already downloaded
                        // the font to the current directory.
                        // Same decoding the validator uses, so the file that
                        // lands here is the name it checked -- URLDecoder alone
                        // would turn a font named "A+B.ttf" into "A B.ttf".
                        String fontName = decodeUrlPath(url.getPath());

                        if (fontName.indexOf("/") != -1) {
                            fontName = fontName.substring(fontName.lastIndexOf("/")+1);
                        }
                        File tmpFontFile = new File(parentDir, fontName);
                        if (tmpFontFile.exists()) {
                            fontFile = tmpFontFile;
                        } else {
                            InputStream is = url.openStream();
                            FileOutputStream fos = new FileOutputStream(tmpFontFile);
                            Util.copy(is, fos);
                            Util.cleanup(is);
                            Util.cleanup(fos);
                            fontFile = tmpFontFile;
                        }
                    } else if ("file".equals(url.getProtocol())){
                        fontFile = new File(url.toURI());
                        
                    }
                } catch (Exception ex) {
                    Logger.getLogger(CSSTheme.class.getName()).log(Level.SEVERE, null, ex);
                    throw new RuntimeException(ex);
                }
            }
            
            if (fontFile != null && resourceFile != null) {
                File srcDir = resourceFile.getParentFile();
                File deployFontFile = new File(srcDir, fontFile.getName());
                if (!deployFontFile.exists()) {
                    try (FileInputStream in = new FileInputStream(fontFile); FileOutputStream out = new FileOutputStream(deployFontFile)) {
                        Util.copy(in, out);
                        Util.cleanup(out);

                    } catch (IOException ioe) {
                        ioe.printStackTrace();
                        throw new RuntimeException(ioe);
                    }
                }
            }
            
            return fontFile;
        }
    }
    
    public FontFace createFontFace() {
        FontFace f = new FontFace();
        fontFaces.add(f);
        return f;
    }
    
    private static class ScaledUnit implements LexicalUnit {
        LexicalUnit src;
        double dpi=144;
        int screenWidth=640;
        int screenHeight=960;
        CN1Gradient gradient;

        LexicalUnit next, prev, param;

        /// Set to the originating CSS variable name (no `--` prefix) when this
        /// unit is the result of expanding a `var(--name, fallback)` reference.
        /// `evaluate()` carries it down so `apply()` can stash a runtime binding
        /// on the owning Element, letting `updateResources()` emit a
        /// `@cn1-bind:&lt;themeKey&gt;=&lt;name&gt;` constant alongside the resolved
        /// default value. Null on units that did not originate from a var().
        String bindingVarName;

        ScaledUnit(LexicalUnit src, double dpi, int screenWidth, int screenHeight) {
            this.src = src;
            this.dpi = dpi;
            this.screenWidth = screenWidth;
            this.screenHeight = screenHeight;

        }





        public void setParameters(LexicalUnit params) {
            this.param = params;
        }

        private boolean nextLexicalUnitNull;
        public void setNextLexicalUnit(LexicalUnit next) {
            this.next = next;
            nextLexicalUnitNull = (next == null);
        }

        private boolean prevLexicalUnitNull;
        public void setPrevLexicalUnit(LexicalUnit prev) {

            this.prev = prev;
            prevLexicalUnitNull = (prev == null);

        }

        /**
         * If this lexical unit is a gradient function and can be expressed as a CN1 gradient
         * this will return that gradient.  Otherwise it will return null.
         * @return 
         */
        public CN1Gradient getCN1Gradient() {
            
            if (gradient == null && isGradient(src)) {
                            
                gradient = new CN1Gradient();
                gradient.parse(this);
                if (!gradient.valid && gradient.reason != null) {
                    System.err.println("Selector with id "+currentId+" Gradient not valid: "+gradient.reason);
                }
               
            }
            if (gradient != null && gradient.valid) {
                return gradient;
            }
            return null;
        }
        
        public boolean isCN1Gradient() {
            CN1Gradient g = getCN1Gradient();
            return (g != null && g.valid);
        }
        
        
        @Override
        public short getLexicalUnitType() {
            return src.getLexicalUnitType();
        }

        @Override
        public LexicalUnit getNextLexicalUnit() {
            if (next != null || nextLexicalUnitNull) return next;
            LexicalUnit nex = src.getNextLexicalUnit();

            LexicalUnit out = nex == null ? null : new ScaledUnit(nex, dpi, screenWidth, screenHeight);
            if (out != null) next = out;
            return out;
        }

        private static boolean hasCycle(LexicalUnit lu, ScaledUnit su) {
            if (lu == su) return true;
            if (su.src instanceof ScaledUnit) {
                return hasCycle(lu, (ScaledUnit)su.src);
            }
            return false;
        }
        
        public ScaledUnit getNextNumericUnit() {
            ScaledUnit nex = (ScaledUnit)getNextLexicalUnit();
            while (nex != null) {
                switch (nex.getLexicalUnitType()) {
                    case LexicalUnit.SAC_INTEGER:
                    case LexicalUnit.SAC_REAL:
                        return nex;
                }
                nex = (ScaledUnit)nex.getNextLexicalUnit();
            }
            return null;
        }

        @Override
        public LexicalUnit getPreviousLexicalUnit() {
            if (this.prev != null || prevLexicalUnitNull) return this.prev;
            LexicalUnit prev = src.getPreviousLexicalUnit();
            LexicalUnit out =  prev == null ? null : new ScaledUnit(prev, dpi, screenWidth, screenHeight);
            if (out != null) this.prev = out;
            return out;
        }

        @Override
        public int getIntegerValue() {
            return src.getIntegerValue();
        }

        @Override
        public float getFloatValue() {
            return src.getFloatValue();
        }
        
        public double getNumericValue() {
            switch (src.getLexicalUnitType()) {
                case LexicalUnit.SAC_INTEGER:
                    return src.getIntegerValue();
                default:
                    return src.getFloatValue();
            }
        }

        @Override
        public String getDimensionUnitText() {
            return src.getDimensionUnitText();
        }

        @Override
        public String getFunctionName() {
            return src.getFunctionName();
        }

        @Override
        public LexicalUnit getParameters() {
            if (this.param != null) return this.param;
            LexicalUnit param = src.getParameters();

            LexicalUnit out =  param == null ? null :  new ScaledUnit(param, dpi, screenWidth, screenHeight);
            if (out != null) this.param = out;
            return out;
        }

        String renderAsCSSValue(double targetDpi, int targetScreenWidth, int targetScreenHeight) {
            ScaledUnit lu = this;
                if (lu == null) {
                return "";
            }
            switch (lu.getLexicalUnitType()) {
                case LexicalUnit.SAC_MILLIMETER:
                case LexicalUnit.SAC_CENTIMETER:
                    return (lu.getFloatValue()*dpi/targetDpi)+lu.getDimensionUnitText();
                case LexicalUnit.SAC_POINT:
                    return (lu.getFloatValue()*dpi/targetDpi)+"px";
                case LexicalUnit.SAC_PIXEL:
                case LexicalUnit.SAC_PERCENTAGE:
                case LexicalUnit.SAC_DEGREE:
                    return lu.getFloatValue() + lu.getDimensionUnitText();
                case LexicalUnit.SAC_URI:
                    return "url("+lu.getStringValue()+")";

                case LexicalUnit.SAC_FUNCTION: {
                    StringBuilder sb = new StringBuilder();
                    String fname = lu.getFunctionName();
                    if ("cn1rgb".equals(fname)) {
                        fname = "rgb";
                    } else if ("cn1rgba".equals(fname)) {
                        fname = "rgba";
                    }
                    sb.append(fname).append("(");
                    ScaledUnit val = (ScaledUnit)lu.getParameters();
                    //sb.append(String.valueOf(val));
                    boolean empty = true;
                    while (val != null) {
                        empty = false;
                        sb.append(val.renderAsCSSValue(targetDpi, targetScreenWidth, targetScreenHeight)).append(" ");
                        val = (ScaledUnit)val.getNextLexicalUnit();
                    }
                    if (!empty) {
                        sb.setLength(sb.length()-1);
                    }
                    sb.append(")");
                    return sb.toString();
                }

                case LexicalUnit.SAC_OPERATOR_COMMA:
                    return ",";

                case LexicalUnit.SAC_OPERATOR_SLASH:
                    return "/";

                case LexicalUnit.SAC_IDENT:
                    return lu.getStringValue();

                case LexicalUnit.SAC_STRING_VALUE:
                    return lu.getStringValue();

                case LexicalUnit.SAC_RGBCOLOR:
                    StringBuilder sb = new StringBuilder();
                    sb.append("rgb(");
                    ScaledUnit val = (ScaledUnit)lu.getParameters();
                    while (val != null) {

                        sb.append(val.renderAsCSSValue(targetDpi, targetScreenWidth, targetScreenHeight));
                        val = (ScaledUnit)val.getNextLexicalUnit();
                    }
                    sb.append(")");
                    return sb.toString();
                case LexicalUnit.SAC_INTEGER:
                    return String.valueOf(lu.getIntegerValue());
                case LexicalUnit.SAC_REAL:
                    return String.valueOf(lu.getFloatValue());
                default:
                    String unitText = null;
                    try {
                        unitText = lu.getDimensionUnitText();

                    } catch (Exception ex) {
                        break;
                    }
                    if (unitText != null) {
                        if ("rem".equals(unitText)) {
                            return lu.getFloatValue()+"rem";
                        } else if ("vw".equals(unitText)) {
                            return lu.getFloatValue()+"vw";

                        } else if ("vh".equals(unitText)) {
                            return lu.getFloatValue()+"vh";

                        } else if ("vmin".equals(unitText)) {
                            return lu.getFloatValue()+"vmin";

                        } else if ("vmax".equals(unitText)) {
                            return lu.getFloatValue()+"vmax";

                        } else if ("turn".equalsIgnoreCase(unitText)) {
                            // An angle, as in linear-gradient(0.25turn, ...).
                            return lu.getFloatValue()+"turn";

                        }
                    }




            }
            throw new RuntimeException("Unsupported lex unit type "+lu.getLexicalUnitType());
        }
        
        @Override
        public String getStringValue() {
            
            return src.getStringValue();
        }

        @Override
        public LexicalUnit getSubValues() {
            LexicalUnit sv = src.getSubValues();
            return sv == null ? null : new ScaledUnit(sv, dpi, screenWidth, screenHeight);
        }
        
        public int getPixelValue() {
            return getPixelValue(dpi, screenWidth, screenHeight);
        }
        
        public int getPixelValue(int baseWidth, int baseHeight) {
            return getPixelValue(dpi, baseWidth, baseHeight);
        }
        
        public int getPixelValue(double targetDpi) {
            return getPixelValue(targetDpi, screenWidth, screenHeight);
        }
        
        public float getMMValue(double targetDpi) {
            return getMMValue(targetDpi, screenWidth, screenHeight);
        }
        
        public float getMMValue() {
            return getMMValue(dpi);
        }
        public float getMMValue(double targetDpi, int baseWidth, int baseHeight) {
            switch (src.getLexicalUnitType()) {
                case LexicalUnit.SAC_POINT:
                    return (float)this.getNumericValue() / 72f * 25.4f;
                case LexicalUnit.SAC_PIXEL:
                    return (float)(this.getNumericValue() * 25.4/targetDpi);
                case LexicalUnit.SAC_MILLIMETER:
                    return (float)this.getNumericValue();
                case LexicalUnit.SAC_CENTIMETER:
                    return (float)this.getNumericValue() * 10;
                case LexicalUnit.SAC_INTEGER:
                case LexicalUnit.SAC_REAL:
                    return (float)(this.getNumericValue() * 25.4/targetDpi);
                case LexicalUnit.SAC_PERCENTAGE:
                    return (float)((((double)baseWidth) * this.getNumericValue() / 100.0) * 25.4/targetDpi);
                    
            }
            throw new RuntimeException("Cannot get mm value for type "+src);
        }
        
        public int getPixelValue(double targetDpi, int baseWidth, int baseHeight) {
            switch (src.getLexicalUnitType()) {
                case LexicalUnit.SAC_POINT:
                    return (int)(this.getNumericValue() * targetDpi / 160.0);
                case LexicalUnit.SAC_PIXEL:
                    return (int)this.getNumericValue();
                case LexicalUnit.SAC_MILLIMETER:
                    return (int)(this.getNumericValue() * targetDpi / 25.4);
                case LexicalUnit.SAC_CENTIMETER:
                    return (int)(this.getNumericValue() * targetDpi / 2.54);
                case LexicalUnit.SAC_INTEGER:
                case LexicalUnit.SAC_REAL:
                    return (int)this.getNumericValue();
                case LexicalUnit.SAC_PERCENTAGE:
                    return (int)(((double)baseWidth) * this.getNumericValue() / 100.0);
                    
            }
            throw new RuntimeException("Cannot get pixel value for type "+src);
        }

        @Override
        public String toString() {

            return src.toString();
        }
        
        
        
        
    }
    
    private class PixelUnit implements LexicalUnit {

        float val;
        
        PixelUnit(float val) {
            this.val = val;
        }
        
        @Override
        public short getLexicalUnitType() {
            return LexicalUnit.SAC_PIXEL;
        }

        @Override
        public LexicalUnit getNextLexicalUnit() {
            return null;
        }

        @Override
        public LexicalUnit getPreviousLexicalUnit() {
            return null;
        }

        @Override
        public int getIntegerValue() {
            return (int)val;
        }

        @Override
        public float getFloatValue() {
            return val;
        }

        @Override
        public String getDimensionUnitText() {
            return "px";
        }

        @Override
        public String getFunctionName() {
            return null;
        }

        @Override
        public LexicalUnit getParameters() {
            return null;
        }

        @Override
        public String getStringValue() {
            return null;
        }

        @Override
        public LexicalUnit getSubValues() {
            return null;
        }
        
    }
    
    
    String renderAsCSSString(LexicalUnit lu) {
        if (lu == null) {
            return "none";
        }
        return ((ScaledUnit)lu).renderAsCSSValue(160, 640, 960);
    }
    
    
    
    String renderCSSProperty(String property, Map<String, LexicalUnit> styles) {
        if (property.contains("padding") || property.contains("margin")) {
            return "";
        }
        if ("opacity".equals(property)) {
            // We don't render opacity.  We let CN1 handle this using the opacity
            // style property.
            return "";
        }
        if (property.startsWith("cn1-")) {
            switch (property) {
                case "cn1-border-bottom-left-radius-x":
                    return "border-radius: "+renderAsCSSString(styles.get("cn1-border-top-left-radius-x")) + " " +
                            renderAsCSSString(styles.get("cn1-border-top-right-radius-x")) + " " +
                            renderAsCSSString(styles.get("cn1-border-bottom-right-radius-x")) + " " +
                            renderAsCSSString(styles.get("cn1-border-bottom-left-radius-x")) + " / " +
                            renderAsCSSString(styles.get("cn1-border-top-left-radius-y")) + " " +
                            renderAsCSSString(styles.get("cn1-border-top-right-radius-y")) + " " +
                            renderAsCSSString(styles.get("cn1-border-bottom-right-radius-y")) + " " +
                            renderAsCSSString(styles.get("cn1-border-bottom-left-radius-y"));
                           
                case "cn1-box-shadow-h" :
                    LexicalUnit h = styles.get("cn1-box-shadow-h");
                    if (h == null) {
                        return "";
                    }
                    if ("none".equals(h.getStringValue())) {
                        return "box-shadow: none";
                    } else {
                        return "box-shadow: " +
                                renderAsCSSString(styles.get("cn1-box-shadow-h")) + " " +
                                renderAsCSSString(styles.get("cn1-box-shadow-v")) + " " +
                                (((h = styles.get("cn1-box-shadow-blur")) != null) ? (renderAsCSSString(h) + " ") : "") +
                                (((h = styles.get("cn1-box-shadow-spread")) != null) ? (renderAsCSSString(h) + " ") : "") +
                                (((h = styles.get("cn1-box-shadow-color")) != null) ? (renderAsCSSString(h) + " ") : "") +
                                (((h = styles.get("cn1-box-shadow-inset")) != null && "inset".equals(h.getStringValue())) ? (renderAsCSSString(h) + " ") : "");
                                
                                
                    }
            }
            return "";
        } else {
            
            switch (property) {
                case "width": {
                    LexicalUnit value = styles.get(property);
                    
                    switch (value.getLexicalUnitType()) {
                        case LexicalUnit.SAC_PERCENTAGE:
                            return property + ":"+ (int)(value.getFloatValue() / 100f * 640f) + "px";
                    }
                    break;
                }
                case "height": {
                    LexicalUnit value = styles.get(property);
                    switch (value.getLexicalUnitType()) {
                        case LexicalUnit.SAC_PERCENTAGE:
                            return property + ":"+ (int)(value.getFloatValue() / 100f * 960f) + "px";
                    }
                    break;
                }
                
                case "border-image-slice": {
                    StringBuilder sb = new StringBuilder();
                    sb.append("border-image-slice: ");
                    LexicalUnit value = styles.get(property);
                    boolean first = true;
                    while (value != null) {
                        if (first) {
                            first = false;
                        } else {
                            sb.append(" ");
                        }
                        switch (value.getLexicalUnitType()) {
                            case LexicalUnit.SAC_PERCENTAGE:
                                sb.append(value.getFloatValue()+"%");
                                break;
                            case LexicalUnit.SAC_PIXEL:
                                sb.append(value.getFloatValue()+"px");
                        }
                        value = value.getNextLexicalUnit();
                    }
                    if (first) {
                        sb.append("none");
                    }
                    return sb.toString();
                }
            }
            
            return property + ":"+renderAsCSSString(styles.get(property));
        }
    }
    
    /// True when at least one modified rule needs a generated image, either a
    /// 9-piece border or a stretched background.
    public boolean requiresRasterization() {
        for (String name : elements.keySet()) {
            if (!isModified(name)) {
                continue;
            }
            
            
            Element el = (Element)elements.get(name);
            Map unselectedStyle = el.getUnselected().getFlattenedStyle();
            if (el.requiresBackgroundImageGeneration(unselectedStyle) || el.requiresImageBorder(unselectedStyle)) {
                return true;
            }
            Map selectedStyle = el.getSelected().getFlattenedStyle();
            if (el.requiresBackgroundImageGeneration(selectedStyle) || el.requiresImageBorder(selectedStyle)) {
                return true;
            }
            Map pressedStyle = el.getPressed().getFlattenedStyle();   
            if (el.requiresBackgroundImageGeneration(pressedStyle) || el.requiresImageBorder(pressedStyle)) {
                return true;
            }
            if (el.declaresHover()) {
                Map hoverStyle = el.getHover().getFlattenedStyle();
                if (el.requiresBackgroundImageGeneration(hoverStyle) || el.requiresImageBorder(hoverStyle)) {
                    return true;
                }
            }
            Map disabledStyle = el.getDisabled().getFlattenedStyle();
            if (el.requiresBackgroundImageGeneration(disabledStyle) || el.requiresImageBorder(disabledStyle)) {
                return true;
            }
                    
        }
        return false;
    }
    
    public Map<String,String> calculateSelectorChecksums() {
        Map<String,String> out = new LinkedHashMap<String,String>();
        for (String id : elements.keySet()) {
            Element el = elements.get(id);
            
            out.put(id, el.getChecksum());
        }
       
        return out;
    }
    
    public void saveSelectorChecksums(File output) throws FileNotFoundException, IOException {
        
        try (ObjectOutputStream fos = new ObjectOutputStream(new FileOutputStream(output))) {
            fos.writeObject(calculateSelectorChecksums());
        }
    }
    
    public Map<String, String> loadSelectorChecksums(File input) throws FileNotFoundException, IOException, ClassNotFoundException {
        Map<String,String> out;
        // the cache sits in the project's build directory, so read only the
        // types saveSelectorChecksums writes rather than any serializable class
        try (ObjectInputStream fis = new ObjectInputStream(new FileInputStream(input)) {
            @Override
            protected Class<?> resolveClass(java.io.ObjectStreamClass desc) throws IOException, ClassNotFoundException {
                String n = desc.getName();
                if (!"java.util.LinkedHashMap".equals(n) && !"java.util.HashMap".equals(n)
                        && !"java.lang.String".equals(n)) {
                    throw new java.io.InvalidClassException(n, "not allowed in the selector checksum cache");
                }
                return super.resolveClass(desc);
            }
        }) {
            out = (Map<String,String>)fis.readObject();
        }
        
        
        return out;
        
    }
    
    public static enum CacheStatus {
        UNCHANGED,
        MODIFIED,
        DELETED,
        ADDED
    }
    
    Map<String,CacheStatus> selectorCacheStatus;
    File selectorCacheFile;
    
    public void loadSelectorCacheStatus(File cachedFile) throws IOException {
        if (!cachedFile.equals(selectorCacheFile)) {
            selectorCacheStatus = calculateSelectorCacheStatus(cachedFile);
            selectorCacheFile = cachedFile;
        }
        
    }
    
    public Map<String,CacheStatus> getCacheStatus(File cachedFile) throws IOException {
        loadSelectorCacheStatus(cachedFile);
        return selectorCacheStatus;
    }
    
    /**
     * Checks if the given element ID has been modified since the last cache
     * @param id
     * @return 
     */
    public boolean isModified(String id) {
        return isModified(id, new java.util.HashSet<String>());
    }

    // A style can derive from itself through one of its states
    // (`X.pressed { cn1-derive: X; }`), or from a style that derives back
    // from it; following derives without remembering the path then never
    // ends. A selector already on the path adds nothing new.
    private boolean isModified(String id, java.util.Set<String> visiting) {
        if (!visiting.add(id)) {
            return false;
        }
        if (selectorCacheStatus != null) {
            CacheStatus status = selectorCacheStatus.get(id);
            if (status == null) {
                return true;
            }
            switch (status) {
                case MODIFIED:
                case ADDED:
                    return true;
            }
            Element el = elements.get(id);
            String derive = el.getThemeDerive(el.getFlattenedStyle(), "");
            String unselectedDerive = el.getThemeDerive(el.getFlattenedUnselectedStyle(), "");
            String selectedDerive = el.getThemeDerive(el.getFlattenedSelectedStyle(), "");
            String pressedDerive = el.getThemeDerive(el.getFlattenedPressedStyle(), "");
            String disabledDerive = el.getThemeDerive(el.getFlattenedDisabledStyle(), "");
            if (derive != null && selectorCacheStatus.containsKey(derive) &&  isModified(derive, visiting)) {
                
                return true;
            }
            if (unselectedDerive != null && selectorCacheStatus.containsKey(unselectedDerive) && isModified(unselectedDerive, visiting)) {
                
                return true;
            }
            if (selectedDerive != null && selectorCacheStatus.containsKey(selectedDerive) && isModified(selectedDerive, visiting)) {
                return true;
            }
            if (pressedDerive != null && selectorCacheStatus.containsKey(pressedDerive) && isModified(pressedDerive, visiting)) {
                return true;
            }
            if (disabledDerive != null && selectorCacheStatus.containsKey(disabledDerive) && isModified(disabledDerive, visiting)) {
                return true;
            }
            
            return false;
        }
        return true;
    }
    
    public Set<String> getDeletedElements() {
        HashSet<String> out = new HashSet<String>();
        
        if (selectorCacheStatus != null) {
            for (String id : selectorCacheStatus.keySet()) {
                if (CacheStatus.DELETED.equals(selectorCacheStatus.get(id))) {
                    out.add(id);
                }
            }
        }
        return out;
    }
    

    
    private static String str(LexicalUnit lu, String defaultVal) {
        if (lu == null) {
            return defaultVal;
        }
        ScaledUnit su = (ScaledUnit)lu;
        double numVal = su.getNumericValue();
        String num = numVal+"";
        if (Math.ceil(numVal) == Math.floor(numVal)) {
            num = ((int)numVal)+"";
        }
        String unitText = "";
        try {
            unitText = lu.getDimensionUnitText();
        } catch (Exception ex){} // This might throw an exception if there was no unit given, but we don't care.
        switch (lu.getLexicalUnitType()) {
            case LexicalUnit.SAC_MILLIMETER:
                return num+"mm";

            case LexicalUnit.SAC_INTEGER:
            case LexicalUnit.SAC_REAL:
                return num+"";
            case LexicalUnit.SAC_POINT:
                return num+"pt";

            case LexicalUnit.SAC_PIXEL:
                return ((int)Math.round(su.getNumericValue()))+"px";


            case LexicalUnit.SAC_INCH:
                return num+"in";
            case LexicalUnit.SAC_EM:
                return num+"em";


        }
        return num+unitText;
    }

    /// Puts the localization bundles in the theme, and takes out the ones
    /// that are in it and no longer among `bundles`.
    ///
    /// The second half is for an output that was loaded to be built on: a
    /// bundle whose files were deleted is still in it, and would otherwise
    /// be saved back for as long as nothing forces a build from nothing.
    /// The compiler puts every bundle of the theme there itself, so one it
    /// was not given is one that is gone.
    public void applyLocalizationBundles(Map<String, Map<String, Map<String, String>>> bundles) {
        if (bundles == null) {
            bundles = new java.util.HashMap<String, Map<String, Map<String, String>>>();
        }
        if (res == null) {
            if (bundles.isEmpty()) {
                return;
            }
            res = new EditableResourcesForCSS(resourceFile);
        }
        for (String existing : res.getL10NResourceNames()) {
            Map<String, Map<String, String>> kept = bundles.get(existing);
            if (kept == null || kept.isEmpty()) {
                res.remove(existing);
            }
        }
        for (Map.Entry<String, Map<String, Map<String, String>>> entry : bundles.entrySet()) {
            String bundleName = entry.getKey();
            Map<String, Map<String, String>> locales = entry.getValue();
            if (bundleName == null || bundleName.isEmpty() || locales == null || locales.isEmpty()) {
                continue;
            }
            res.setL10N(bundleName, new Hashtable());
            for (Map.Entry<String, Map<String, String>> localeEntry : locales.entrySet()) {
                String locale = localeEntry.getKey();
                if (locale == null) {
                    locale = "";
                }
                res.addLocale(bundleName, locale);
                Map<String, String> translations = localeEntry.getValue();
                if (translations == null) {
                    continue;
                }
                for (Map.Entry<String, String> translation : translations.entrySet()) {
                    res.setLocaleProperty(bundleName, locale, translation.getKey(), translation.getValue());
                }
            }
        }
    }

    public Map<String, CacheStatus> calculateSelectorCacheStatus(File cachedFile) throws IOException {
        try {
            Map<String,String> current = calculateSelectorChecksums();
            Map<String,String> previous = loadSelectorChecksums(cachedFile);
            HashMap<String, CacheStatus> out = new LinkedHashMap<String, CacheStatus>();
            if (previous == null) {
                for (String id : current.keySet()) {
                    out.put(id, CacheStatus.ADDED);
                }
                return out;
            } else {
                for (String id : current.keySet()) {
                    if (!previous.containsKey(id)) {
                        out.put(id, CacheStatus.ADDED);
                    } else if (previous.get(id).equals(current.get(id))) {
                        out.put(id, CacheStatus.UNCHANGED);
                    } else {
                        out.put(id, CacheStatus.MODIFIED);
                    }
                }
                for (String id : previous.keySet()) {
                    if (!current.containsKey(id)) {
                        out.put(id, CacheStatus.DELETED);
                    }
                }
                return out;
            }
        } catch (ClassNotFoundException ex) {
            
            throw new RuntimeException(ex);
        }
        
    }
    
    private boolean isOwnedBy(String key, String id) {
        if (key.length() <= id.length() + 1) {
            return false;
        }
        if (!key.startsWith(id)) {
            return false;
        }
        char sep = key.charAt(id.length());
        if (sep != '.' && sep != '#') {
            return false;
        }
        // Check for dots in the suffix
        return key.indexOf('.', id.length() + 1) == -1;
    }

    /// Emits a `@cn1-bind:&lt;themeKey&gt;=&lt;varName&gt;` constant when the source
    /// Element has a `var()` binding for the given CSS property. This lets
    /// the runtime UIManager retune every UIID that referenced the same
    /// `--name` constant via a single `addThemeProps({"@name": value})`
    /// call without forcing the theme to be recompiled.
    ///
    /// `stateEl` is the per-state Element (Unselected / Selected / Pressed
    /// / Disabled). Its `resolveBinding` walks up to the parent UIID
    /// Element so a base `Button { color: var(--accent) }` rule still
    /// emits a binding for the per-state `Button.press#fgColor` even when
    /// `Button.pressed` did not redeclare `color`.
    /// Writes a filter-blur theme entry when radius > 0; otherwise clears it.
    private void emitFilterBlur(EditableResources res, String themeKey, float radius) {
        if (radius > 0f) {
            res.setThemeProperty(themeName, themeKey, Float.valueOf(radius));
        } else {
            res.setThemeProperty(themeName, themeKey, null);
        }
    }

    /// Writes a filter color-matrix theme entry when the matrix is non-null
    /// and not identity; otherwise clears it.
    private void emitFilterColorMatrix(EditableResources res, String themeKey, float[] matrix) {
        if (matrix != null && !isIdentityColorMatrix(matrix)) {
            res.setThemeProperty(themeName, themeKey, matrix);
        } else {
            res.setThemeProperty(themeName, themeKey, null);
        }
    }

    private static boolean isIdentityColorMatrix(float[] m) {
        if (m == null || m.length != 20) return false;
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < 5; col++) {
                float expected = (col == row) ? 1f : 0f;
                if (Math.abs(m[row*5 + col] - expected) > 1e-5f) return false;
            }
        }
        return true;
    }

    private void emitColorBinding(EditableResources res, String themeName, String themeKey, Element stateEl, String cssProperty) {
        if (stateEl == null) {
            return;
        }
        String varName = stateEl.resolveBinding(cssProperty);
        if (varName == null || varName.length() == 0) {
            return;
        }
        res.setThemeProperty(themeName, "@cn1-bind:" + themeKey, varName);
    }

    /// Fails the compile for `@font-face` rules the runtime cannot honor.
    ///
    /// Without this the errors are invisible until the app runs, because the
    /// compiler and the device disagree about what a "true type font" is. The
    /// compiler loads fonts through `java.awt.Font.createFont(TRUETYPE_FONT, ...)`,
    /// which also parses OpenType/CFF, so an `.otf` compiles clean and then
    /// `Font.createTrueTypeFont` throws on device because the name doesn't end
    /// in `.ttf` -- and the iOS build never registered it with the OS anyway.
    /// A font outside the CSS directory fails the same way: merge mode syncs
    /// only that directory, so the reference resolves on the authoring machine
    /// and breaks in a real build.
    ///
    /// Checks every declared rule rather than only the referenced ones, so a
    /// typo surfaces on the build that introduced it instead of on the build
    /// that first uses the family. Remote URLs are checked by name only -- this
    /// never downloads a font just to validate it.
    void validateFontFaces() {
        List<String> errors = new ArrayList<String>();
        // file name -> the source it was first seen at, so two families sharing
        // one file stay legal and only genuinely different files collide.
        Map<String, String> sourceByFileName = new HashMap<String, String>();
        Map<String, String> familyByFileName = new HashMap<String, String>();
        for (FontFace face : fontFaces) {
            String family = face.fontFamily == null ? null : face.fontFamily.getStringValue();
            if (family == null || family.trim().length() == 0) {
                // findFontFace() matches on the family name, so a rule without
                // one can never be referenced: the custom font would be dropped
                // and the app would fall back to a native font, which is the
                // failure this validation exists to surface.
                errors.add("An @font-face rule has no usable font-family, so nothing can reference it"
                        + (face.src == null ? "" : " (src: " + face.src.getStringValue() + ")"));
                continue;
            }
            URL url;
            try {
                url = face.getURL();
            } catch (RuntimeException ex) {
                errors.add("@font-face \"" + family + "\" has an unreadable src URL: " + ex.getMessage());
                continue;
            }
            if (url == null) {
                errors.add("@font-face \"" + family + "\" has no usable src; "
                        + "Codename One only supports src: url(...) pointing at a .ttf or .otf file");
                continue;
            }

            String fileName = fontFileName(url);
            if (!isSupportedFontFileName(fileName)) {
                errors.add("@font-face \"" + family + "\" points at " + fileName + ", and Codename One "
                        + "loads fonts from a file named .ttf or .otf");
                continue;
            }

            // Key on the case-folded name. The fonts are flattened into one
            // directory, and on a case-insensitive target -- Windows, or an
            // Apple bundle -- "Body.TTF" and "body.ttf" are the same file there
            // even when the authoring host kept them apart, so one would
            // overwrite the other. Locale.ROOT because the default locale would
            // make the answer depend on the build machine: under Turkish rules
            // "I.ttf" folds to "ı.ttf" and stops matching "i.ttf".
            String deployKey = fileName.toLowerCase(java.util.Locale.ROOT);
            String source = canonicalSource(url);
            String previousSource = sourceByFileName.put(deployKey, source);
            String previousFamily = familyByFileName.put(deployKey, family);
            if (previousSource != null && !previousSource.equals(source)) {
                errors.add("@font-face \"" + family + "\" and \"" + previousFamily + "\" resolve to different "
                        + "files that deploy under the same name, " + fileName + ". Fonts are deployed next to "
                        + "the theme resource by file name alone, and that name is matched without regard to "
                        + "case, so one would overwrite the other; rename one of them");
            }

            if (!"file".equals(url.getProtocol())) {
                // Remote fonts are downloaded into the CSS directory, so only the name matters here.
                continue;
            }
            File fontFile;
            try {
                fontFile = new File(url.toURI());
            } catch (URISyntaxException ex) {
                errors.add("@font-face \"" + family + "\" has an unreadable src path: " + url);
                continue;
            }
            if (!fontFile.exists()) {
                errors.add("@font-face \"" + family + "\" refers to " + fontFile + ", which doesn't exist");
                continue;
            }
            if (!isInsideCssDirectory(fontFile)) {
                errors.add("@font-face \"" + family + "\" refers to " + fontFile + ", which is outside the "
                        + "directory holding the CSS file. Only that directory is copied into the build, so "
                        + "move the font beside the CSS file or into a subdirectory of it");
                continue;
            }
            String contentError = fontContentError(fontFile);
            if (contentError != null) {
                errors.add("@font-face \"" + family + "\" refers to " + fontFile.getName() + ", which "
                        + contentError);
            }
        }
        if (!errors.isEmpty()) {
            StringBuilder message = new StringBuilder("Invalid @font-face rules in ")
                    .append(baseURL == null ? "the stylesheet" : baseURL.toString())
                    .append(':');
            for (String error : errors) {
                message.append("\n  - ").append(error);
            }
            throw new IllegalArgumentException(message.toString());
        }
    }

    /// The file name the runtime will see, which is what `Font.createTrueTypeFont`
    /// validates and what the deploy copy is keyed on. Percent-escapes are decoded
    /// because the downloaded file lands under the decoded name.
    private static String fontFileName(URL url) {
        String path = decodeUrlPath(url.getPath());
        int slash = path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(slash + 1);
    }

    /// Decodes percent escapes in a URL path **without** treating `+` as a
    /// space. `URLDecoder` implements form decoding, where `+` means a space, so
    /// a font legitimately named `A+B.ttf` would come back as `A B.ttf` -- the
    /// validator would then compare a name that never exists on disk, and could
    /// report a collision against an unrelated `A B.ttf`.
    private static String decodeUrlPath(String path) {
        try {
            return java.net.URLDecoder.decode(path.replace("+", "%2B"), "UTF-8");
        } catch (UnsupportedEncodingException ex) {
            // UTF-8 is always present; fall through with the raw path.
            return path;
        } catch (IllegalArgumentException ex) {
            // Malformed escape: keep the path as written rather than guessing.
            return path;
        }
    }

    /// Reads the font the way the rest of the toolchain will, so a file that
    /// can't actually be used is caught here instead of on a device.
    ///
    /// Two failures hide until far too late otherwise. A file the font parser
    /// rejects leaves `EditorTTFFont.actualFont` null -- `refresh()` swallows
    /// the Throwable -- and then dies as a bare NPE inside `EditableResources`
    /// `save()` naming no rule. And a font with no PostScript name works in the
    /// simulator and on Android, which look the font up by file name, while iOS
    /// resolves purely by the PostScript name written into the resource and so
    /// falls back to the system font on the device.
    ///
    /// @return the problem phrased to follow "which ...", or null when the font
    /// is usable
    private static String fontContentError(File fontFile) {
        java.awt.Font parsed;
        try {
            parsed = java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, fontFile);
        } catch (Exception ex) {
            return "isn't a font file Codename One can read (" + ex.getMessage() + ")";
        }
        String psName = parsed.getPSName();
        if (psName == null || psName.trim().length() == 0) {
            return "has no PostScript name. iOS looks fonts up by that name, so this would render "
                    + "in the simulator and on Android but fall back to the system font on an iOS device";
        }
        return null;
    }

    /// Identity of the file a rule points at, used to tell a genuine name
    /// collision apart from two families deliberately sharing one font file.
    private static String canonicalSource(URL url) {
        if ("file".equals(url.getProtocol())) {
            try {
                return new File(url.toURI()).getCanonicalPath();
            } catch (URISyntaxException ex) {
                return url.toString();
            } catch (IOException ex) {
                return url.toString();
            }
        }
        return url.toString();
    }

    /// Both SFNT container extensions are accepted, case insensitively. Every
    /// port loads fonts through an API that reads the container regardless of
    /// whether the outlines are glyf or CFF, so there is no reason to make an
    /// author convert an OpenType file or rename it.
    private static boolean isSupportedFontFileName(String fileName) {
        return endsWithIgnoreCase(fileName, ".ttf") || endsWithIgnoreCase(fileName, ".otf");
    }

    /// Case-insensitive suffix test that doesn't route through toLowerCase, so
    /// the result can't depend on the build machine's locale.
    private static boolean endsWithIgnoreCase(String value, String suffix) {
        return value != null && value.length() >= suffix.length()
                && value.regionMatches(true, value.length() - suffix.length(), suffix, 0, suffix.length());
    }

    /// Containment is judged against `baseURL`, the stylesheet relative `src`
    /// URLs are resolved against, rather than `cssFile` -- the latter is a
    /// placeholder unless a caller sets it, so using it would reject every
    /// perfectly good font.
    private boolean isInsideCssDirectory(File fontFile) {
        if (baseURL == null || !"file".equals(baseURL.getProtocol())) {
            return true;
        }
        File cssDir;
        try {
            cssDir = new File(baseURL.toURI()).getAbsoluteFile().getParentFile();
        } catch (URISyntaxException ex) {
            return true;
        }
        if (cssDir == null) {
            return true;
        }
        try {
            String root = cssDir.getCanonicalPath() + File.separator;
            return fontFile.getCanonicalPath().startsWith(root);
        } catch (IOException ex) {
            // Can't prove it's outside, so don't fail the build on it.
            return true;
        }
    }

    public void updateResources() {
        validateFontFaces();
        if (res != null) {
            Map<String, Object> themeData = res.getTheme(themeName);
            if (themeData != null) {
                Set<String> keys = new HashSet<String>(themeData.keySet());
                Set<String> modifiedIds = new HashSet<String>();
                for (String id : elements.keySet()) {
                    if (isModified(id)) {
                        modifiedIds.add(id);
                    }
                }

                for (String id : modifiedIds) {
                    for (String key : keys) {
                        // createImageBorders has already run and stored the
                        // generated border or background under a key this UIID
                        // owns. Nothing below writes that key again for a rule
                        // that needs an image, so clearing it here would leave
                        // the images in the file and the theme not using them.
                        if (isOwnedBy(key, id) && !generatedImageKeys.contains(key)) {
                             res.setThemeProperty(themeName, key, null);
                        }
                    }
                }
            }
        }
        
        for (String id : elements.keySet()) {
            if (!isModified(id)) {
                continue;
            }
            String currToken = "";
            try {
                Element el = elements.get(id);
                Map<String,LexicalUnit> unselectedStyles = el.getUnselected().getFlattenedStyle();
                Map<String,LexicalUnit> selectedStyles = el.getSelected().getFlattenedStyle();
                Map<String,LexicalUnit> pressedStyles  = el.getPressed().getFlattenedStyle();
                Map<String,LexicalUnit> hoverStyles    = el.getHover().getFlattenedStyle();
                Map<String,LexicalUnit> disabledStyles = el.getDisabled().getFlattenedStyle();

                Element selected = el.getSelected();
                String selId = id+".sel";
                String unselId = id;
                String pressedId = id+".press";
                String hoverId = id+".hover";
                String disabledId = id+".dis";
                currToken = "padding";
                res.setThemeProperty(themeName, unselId+".padding", el.getThemePadding(unselectedStyles));
                currToken = "padUnit";
                res.setThemeProperty(themeName, unselId+".padUnit", el.getThemePaddingUnit(unselectedStyles));
                currToken = "selected padding";
                res.setThemeProperty(themeName, selId+"#padding", el.getThemePadding(selectedStyles));
                currToken = "selected padUnit";
                res.setThemeProperty(themeName, selId+"#padUnit", el.getThemePaddingUnit(selectedStyles));
                currToken = "pressed padding";
                res.setThemeProperty(themeName, pressedId+"#padding", el.getThemePadding(pressedStyles));
                currToken = "pressed padUnit";
                res.setThemeProperty(themeName, pressedId+"#padUnit", el.getThemePaddingUnit(pressedStyles));
                currToken = "disabled padding";
                res.setThemeProperty(themeName, disabledId+"#padding", el.getThemePadding(disabledStyles));
                currToken = "disabled padUnit";
                res.setThemeProperty(themeName, disabledId+"#padUnit", el.getThemePaddingUnit(disabledStyles));

                currToken = "margin";
                res.setThemeProperty(themeName, unselId+".margin", el.getThemeMargin(unselectedStyles));
                currToken = "marUnit";
                res.setThemeProperty(themeName, unselId+".marUnit", el.getThemeMarginUnit(unselectedStyles));
                currToken = "selected margin";
                res.setThemeProperty(themeName, selId+"#margin", el.getThemeMargin(selectedStyles));
                currToken = "selected marUnit";
                res.setThemeProperty(themeName, selId+"#marUnit", el.getThemeMarginUnit(selectedStyles));
                currToken = "pressed margin";
                res.setThemeProperty(themeName, pressedId+"#margin", el.getThemeMargin(pressedStyles));
                currToken = "pressed marUnit";
                res.setThemeProperty(themeName, pressedId+"#marUnit", el.getThemeMarginUnit(pressedStyles));
                currToken = "disabled margin";
                res.setThemeProperty(themeName, disabledId+"#margin", el.getThemeMargin(disabledStyles));
                currToken = "disabled marUnit";
                res.setThemeProperty(themeName, disabledId+"#marUnit", el.getThemeMarginUnit(disabledStyles));

                currToken = "elevation";
                if (unselectedStyles.containsKey("elevation")) {
                    res.setThemeProperty(themeName, unselId + ".elevation", el.getThemeElevation(unselectedStyles));
                }
                currToken = "selected elevation";
                if (selectedStyles.containsKey("elevation")) {
                    res.setThemeProperty(themeName, selId + "#elevation", el.getThemeElevation(selectedStyles));
                }
                currToken = "pressed elevation";
                if (pressedStyles.containsKey("elevation")) {
                    res.setThemeProperty(themeName, pressedId + "#elevation", el.getThemeElevation(pressedStyles));
                }
                currToken = "disabled elevation";
                if (disabledStyles.containsKey("elevation")) {
                    res.setThemeProperty(themeName, disabledId + "#elevation", el.getThemeElevation(disabledStyles));
                }

                currToken = "iconGap";
                float gap = el.getThemeIconGap(unselectedStyles);
                if (gap < 0) {
                    res.setThemeProperty(themeName, unselId+".iconGap", null);
                    currToken = "selected iconGap";
                    res.setThemeProperty(themeName, selId+"#iconGap", null);
                    currToken = "pressed iconGap";
                    res.setThemeProperty(themeName, pressedId+"#iconGap", null);
                    currToken = "disabled iconGap";
                    res.setThemeProperty(themeName, disabledId+"#iconGap", null);

                    currToken = "iconGapUnit";
                    res.setThemeProperty(themeName, unselId+".iconGapUnit", null);
                    currToken = "selected iconGapUnit";
                    res.setThemeProperty(themeName, selId+"#iconGapUnit", null);
                    currToken = "pressed iconGapUnit";
                    res.setThemeProperty(themeName, pressedId+"#iconGapUnit", null);
                    currToken = "disabled iconGapUnit";
                    res.setThemeProperty(themeName, disabledId+"#iconGapUnit", null);
                } else {
                    res.setThemeProperty(themeName, unselId+".iconGap", gap);
                    currToken = "selected iconGap";
                    res.setThemeProperty(themeName, selId+"#iconGap", gap);
                    currToken = "pressed iconGap";
                    res.setThemeProperty(themeName, pressedId+"#iconGap", gap);
                    currToken = "disabled iconGap";
                    res.setThemeProperty(themeName, disabledId+"#iconGap", gap);

                    currToken = "iconGapUnit";
                    byte gapUnit = el.getThemeIconGapUnit(unselectedStyles);
                    res.setThemeProperty(themeName, unselId+".iconGapUnit", gapUnit);
                    currToken = "selected iconGapUnit";
                    res.setThemeProperty(themeName, selId+"#iconGapUnit", gapUnit);
                    currToken = "pressed iconGapUnit";
                    res.setThemeProperty(themeName, pressedId+"#iconGapUnit", gapUnit);
                    currToken = "disabled iconGapUnit";
                    res.setThemeProperty(themeName, disabledId+"#iconGapUnit", gapUnit);
                }


                currToken = "letterSpacing";
                if (unselectedStyles.containsKey("letter-spacing")) {
                    res.setThemeProperty(themeName, unselId+".letterSpacing", el.getThemeLetterSpacing(unselectedStyles));
                }
                currToken = "selected letterSpacing";
                if (selectedStyles.containsKey("letter-spacing")) {
                    res.setThemeProperty(themeName, selId+"#letterSpacing", el.getThemeLetterSpacing(selectedStyles));
                }
                currToken = "pressed letterSpacing";
                if (pressedStyles.containsKey("letter-spacing")) {
                    res.setThemeProperty(themeName, pressedId+"#letterSpacing", el.getThemeLetterSpacing(pressedStyles));
                }
                currToken = "disabled letterSpacing";
                if (disabledStyles.containsKey("letter-spacing")) {
                    res.setThemeProperty(themeName, disabledId+"#letterSpacing", el.getThemeLetterSpacing(disabledStyles));
                }

                currToken = "surface";
                if (unselectedStyles.containsKey("surface")) {
                    res.setThemeProperty(themeName, unselId + ".surface", el.getThemeSurface(unselectedStyles));
                }
                currToken = "selected surface";
                if (selectedStyles.containsKey("surface")) {
                    res.setThemeProperty(themeName, selId + "#surface", el.getThemeSurface(selectedStyles));
                }
                currToken = "pressed surface";
                if (pressedStyles.containsKey("surface")) {
                    res.setThemeProperty(themeName, pressedId + "#surface", el.getThemeSurface(pressedStyles));
                }
                currToken = "disabled surface";
                if (disabledStyles.containsKey("surface")) {
                    res.setThemeProperty(themeName, disabledId + "#surface", el.getThemeSurface(disabledStyles));
                }


                currToken = "fgColor";
                res.setThemeProperty(themeName, unselId+".fgColor", el.getThemeFgColor(unselectedStyles));
                emitColorBinding(res, themeName, unselId+".fgColor", el.getUnselected(), "color");
                currToken = "selected fgColor";
                res.setThemeProperty(themeName, selId+"#fgColor", el.getThemeFgColor(selectedStyles));
                emitColorBinding(res, themeName, selId+"#fgColor", el.getSelected(), "color");
                currToken = "pressed fgColor";
                res.setThemeProperty(themeName, pressedId+"#fgColor", el.getThemeFgColor(pressedStyles));
                emitColorBinding(res, themeName, pressedId+"#fgColor", el.getPressed(), "color");
                currToken = "disabled fgColor";
                res.setThemeProperty(themeName, disabledId+"#fgColor", el.getThemeFgColor(disabledStyles));
                emitColorBinding(res, themeName, disabledId+"#fgColor", el.getDisabled(), "color");

                currToken = "fgAlpha";
                res.setThemeProperty(themeName, unselId+".fgAlpha", el.getThemeFgAlpha(unselectedStyles));
                currToken = "selected fgAlpha";
                res.setThemeProperty(themeName, selId+"#fgAlpha", el.getThemeFgAlpha(selectedStyles));
                currToken = "pressed fgAlpha";
                res.setThemeProperty(themeName, pressedId+"#fgAlpha", el.getThemeFgAlpha(pressedStyles));
                currToken = "disabled fgAlpha";
                res.setThemeProperty(themeName, disabledId+"#fgAlpha", el.getThemeFgAlpha(disabledStyles));

                currToken = "bgColor";
                res.setThemeProperty(themeName, unselId+".bgColor", el.getThemeBgColor(unselectedStyles));
                emitColorBinding(res, themeName, unselId+".bgColor", el.getUnselected(), "background-color");
                currToken = "selected bgColor";
                res.setThemeProperty(themeName, selId+"#bgColor", el.getThemeBgColor(selectedStyles));
                emitColorBinding(res, themeName, selId+"#bgColor", el.getSelected(), "background-color");
                currToken = "pressed bgColor";
                res.setThemeProperty(themeName, pressedId+"#bgColor", el.getThemeBgColor(pressedStyles));
                emitColorBinding(res, themeName, pressedId+"#bgColor", el.getPressed(), "background-color");
                currToken = "disabled bgColor";
                res.setThemeProperty(themeName, disabledId+"#bgColor", el.getThemeBgColor(disabledStyles));
                emitColorBinding(res, themeName, disabledId+"#bgColor", el.getDisabled(), "background-color");

                currToken = "transparency";
                res.setThemeProperty(themeName, unselId+".transparency", el.getThemeTransparency(unselectedStyles));
                currToken = "selected transparency";
                res.setThemeProperty(themeName, selId+"#transparency", el.getThemeTransparency(selectedStyles));
                currToken = "pressed transparency";
                res.setThemeProperty(themeName, pressedId+"#transparency", el.getThemeTransparency(pressedStyles));
                currToken = "disabled transparency";
                res.setThemeProperty(themeName, disabledId+"#transparency", el.getThemeTransparency(disabledStyles));

                currToken = "align";
                res.setThemeProperty(themeName, unselId+".align", el.getThemeAlignment(unselectedStyles));
                currToken = "selected align";
                res.setThemeProperty(themeName, selId+"#align", el.getThemeAlignment(selectedStyles));
                currToken = "pressed align";
                res.setThemeProperty(themeName, pressedId+"#align", el.getThemeAlignment(pressedStyles));
                currToken = "disabled align";
                res.setThemeProperty(themeName, disabledId+"#align", el.getThemeAlignment(disabledStyles));

                currToken = "font";
                res.setThemeProperty(themeName, unselId+".font", el.getThemeFont(unselectedStyles));
                currToken = "selected font";
                res.setThemeProperty(themeName, selId+"#font", el.getThemeFont(selectedStyles));
                currToken = "pressed font";
                res.setThemeProperty(themeName, pressedId+"#font", el.getThemeFont(pressedStyles));
                currToken = "disabled font";
                res.setThemeProperty(themeName, disabledId+"#font", el.getThemeFont(disabledStyles));
                currToken = "textDecoration";
                res.setThemeProperty(themeName, unselId+".textDecoration", el.getThemeTextDecoration(unselectedStyles));
                currToken = "selected textDecoration";
                res.setThemeProperty(themeName, selId+"#textDecoration", el.getThemeTextDecoration(selectedStyles));
                currToken = "pressed textDecoration";
                res.setThemeProperty(themeName, pressedId+"#textDecoration", el.getThemeTextDecoration(pressedStyles));
                currToken = "disabled textDecoration";
                res.setThemeProperty(themeName, disabledId+"#textDecoration", el.getThemeTextDecoration(disabledStyles));
                currToken = "bgGradient";
                res.setThemeProperty(themeName, unselId+".bgGradient", el.getThemeBgGradient(unselectedStyles));
                currToken = "selected bgGradient";
                res.setThemeProperty(themeName, selId+"#bgGradient", el.getThemeBgGradient(selectedStyles));
                currToken = "pressed bgGradient";
                res.setThemeProperty(themeName, pressedId+"#bgGradient", el.getThemeBgGradient(pressedStyles));
                currToken = "disabled bgGradient";
                res.setThemeProperty(themeName, disabledId+"#bgGradient", el.getThemeBgGradient(disabledStyles));

                currToken = "bgType";
                res.setThemeProperty(themeName, unselId+".bgType", el.getThemeBgType(unselectedStyles));
                currToken = "selected bgType";
                res.setThemeProperty(themeName, selId+"#bgType", el.getThemeBgType(selectedStyles));
                currToken = "pressed bgType";
                res.setThemeProperty(themeName, pressedId+"#bgType", el.getThemeBgType(pressedStyles));
                currToken = "disabled bgType";
                res.setThemeProperty(themeName, disabledId+"#bgType", el.getThemeBgType(disabledStyles));

                currToken = "bgGradientEx";
                res.setThemeProperty(themeName, unselId+".bgGradientEx", el.getThemeGradient(unselectedStyles));
                currToken = "selected bgGradientEx";
                res.setThemeProperty(themeName, selId+"#bgGradientEx", el.getThemeGradient(selectedStyles));
                currToken = "pressed bgGradientEx";
                res.setThemeProperty(themeName, pressedId+"#bgGradientEx", el.getThemeGradient(pressedStyles));
                currToken = "disabled bgGradientEx";
                res.setThemeProperty(themeName, disabledId+"#bgGradientEx", el.getThemeGradient(disabledStyles));

                currToken = "filterBlur";
                emitFilterBlur(res, unselId+".filterBlur", el.getFilterBlurRadius(unselectedStyles));
                emitFilterBlur(res, selId+"#filterBlur", el.getFilterBlurRadius(selectedStyles));
                emitFilterBlur(res, pressedId+"#filterBlur", el.getFilterBlurRadius(pressedStyles));
                emitFilterBlur(res, disabledId+"#filterBlur", el.getFilterBlurRadius(disabledStyles));
                currToken = "backdropFilterBlur";
                emitFilterBlur(res, unselId+".backdropFilterBlur", el.getBackdropFilterBlurRadius(unselectedStyles));
                emitFilterBlur(res, selId+"#backdropFilterBlur", el.getBackdropFilterBlurRadius(selectedStyles));
                emitFilterBlur(res, pressedId+"#backdropFilterBlur", el.getBackdropFilterBlurRadius(pressedStyles));
                emitFilterBlur(res, disabledId+"#backdropFilterBlur", el.getBackdropFilterBlurRadius(disabledStyles));
                currToken = "filterColorMatrix";
                emitFilterColorMatrix(res, unselId+".filterColorMatrix", el.getFilterColorMatrix(unselectedStyles));
                emitFilterColorMatrix(res, selId+"#filterColorMatrix", el.getFilterColorMatrix(selectedStyles));
                emitFilterColorMatrix(res, pressedId+"#filterColorMatrix", el.getFilterColorMatrix(pressedStyles));
                emitFilterColorMatrix(res, disabledId+"#filterColorMatrix", el.getFilterColorMatrix(disabledStyles));
                currToken = "backdropFilterColorMatrix";
                emitFilterColorMatrix(res, unselId+".backdropFilterColorMatrix", el.getBackdropFilterColorMatrix(unselectedStyles));
                emitFilterColorMatrix(res, selId+"#backdropFilterColorMatrix", el.getBackdropFilterColorMatrix(selectedStyles));
                emitFilterColorMatrix(res, pressedId+"#backdropFilterColorMatrix", el.getBackdropFilterColorMatrix(pressedStyles));
                emitFilterColorMatrix(res, disabledId+"#backdropFilterColorMatrix", el.getBackdropFilterColorMatrix(disabledStyles));
                currToken = "derive";
                res.setThemeProperty(themeName, unselId+".derive", el.getThemeDerive(unselectedStyles, ""));
                currToken = "selected derive";
                res.setThemeProperty(themeName, selId+"#derive", el.getThemeDerive(selectedStyles, ".sel"));
                currToken = "pressed derive";
                res.setThemeProperty(themeName, pressedId+"#derive", el.getThemeDerive(pressedStyles, ".press"));
                currToken = "disabled derive";
                res.setThemeProperty(themeName, disabledId+"#derive", el.getThemeDerive(disabledStyles, ".dis"));

                currToken = "opacity";
                res.setThemeProperty(themeName, unselId+".opacity", el.getThemeOpacity(unselectedStyles));
                currToken = "selected opacity";
                res.setThemeProperty(themeName, selId+"#opacity", el.getThemeOpacity(selectedStyles));
                currToken = "pressed opacity";
                res.setThemeProperty(themeName, pressedId+"#opacity", el.getThemeOpacity(pressedStyles));
                currToken = "disabled opacity";
                res.setThemeProperty(themeName, disabledId+"#opacity", el.getThemeOpacity(disabledStyles));

               
               currToken = "bgImage";
               if (el.hasBackgroundImage(unselectedStyles) && !el.requiresBackgroundImageGeneration(unselectedStyles) && !el.requiresImageBorder(unselectedStyles)) {
                   
                   Image[] imageId = getBackgroundImages(unselectedStyles);
                    if (imageId != null && imageId.length > 0) {

                        res.setThemeProperty(themeName, unselId+".bgImage", imageId[0]);
                    }
                }
               currToken = "selected bgImage";
                if (el.hasBackgroundImage(selectedStyles) && !el.requiresBackgroundImageGeneration(selectedStyles) && !el.requiresImageBorder(selectedStyles)) {
                    Image[] imageId = getBackgroundImages(selectedStyles);
                    if (imageId != null && imageId.length > 0) {

                        res.setThemeProperty(themeName, selId+"#bgImage", imageId[0]);
                    }
                }

                currToken = "pressed bgImage";
                if (el.hasBackgroundImage(pressedStyles) && !el.requiresBackgroundImageGeneration(pressedStyles) && !el.requiresImageBorder(pressedStyles)) {
                    Image[] imageId = getBackgroundImages(pressedStyles);
                    if (imageId != null && imageId.length > 0) {

                        res.setThemeProperty(themeName, pressedId+"#bgImage", imageId[0]);
                    }
                }
                currToken = "disabled bgImage";
                if (el.hasBackgroundImage(disabledStyles) && !el.requiresBackgroundImageGeneration(disabledStyles) && !el.requiresImageBorder(disabledStyles)) {
                    Image[] imageId = getBackgroundImages(disabledStyles);
                    if (imageId != null && imageId.length > 0) {

                        res.setThemeProperty(themeName, disabledId+"#bgImage", imageId[0]);
                    }
                }

                currToken = "border";
                if (!el.requiresImageBorder(unselectedStyles) && !el.requiresBackgroundImageGeneration(unselectedStyles)) {
                    res.setThemeProperty(themeName, unselId+".border", el.getThemeBorder(unselectedStyles));
                }
                currToken = "selected border";
                if (!el.requiresImageBorder(selectedStyles) && !el.requiresBackgroundImageGeneration(selectedStyles)) {
                    res.setThemeProperty(themeName, selId+"#border", el.getThemeBorder(selectedStyles));
                }
                currToken = "pressed border";
                if (!el.requiresImageBorder(pressedStyles) && !el.requiresBackgroundImageGeneration(pressedStyles)) {
                    res.setThemeProperty(themeName, pressedId+"#border", el.getThemeBorder(pressedStyles));
                }
                currToken = "disabled border";
                if (!el.requiresImageBorder(disabledStyles) && !el.requiresBackgroundImageGeneration(disabledStyles)) {
                    res.setThemeProperty(themeName, disabledId+"#border", el.getThemeBorder(disabledStyles));
                }

                // --- hover ---------------------------------------------------------
                // The desktop state. Emitted as its own `.hover#` prefix rather than
                // folded into `.sel#`, because a desktop control distinguishes "the
                // pointer is over me" from "I have keyboard focus" and draws them
                // differently -- Fluent and Adwaita both do. The runtime only builds a
                // hover style when a UIID actually declares one (Component.getHoverStyle),
                // so a theme that never mentions hover emits nothing here and costs
                // nothing there.
                currToken = "hover padding";
                // Emitted only for a UIID that actually declares a hover rule. Every other
                // state writes its padding, margin, font and the rest unconditionally, which is
                // fine for states the runtime only consults on components that opt into them.
                // Hover is different on both ends: it would add a full key set to every UIID of
                // every theme ever recompiled, and Component.getHoverStyle decides whether a
                // component has a hover style by asking the theme whether it declares one. An
                // unconditional emission would answer yes everywhere and hand back a style built
                // from blank defaults -- the exact regression that guard exists to prevent.
                if (el.declaresHover()) {
                    currToken = "hover iconGap";
                    // Recomputed rather than reusing the fan-out locals above: the icon gap is
                    // derived from the UNSELECTED style and shared by every state, and gapUnit is
                    // scoped to the else branch that produced it.
                    float hoverGap = el.getThemeIconGap(unselectedStyles);
                    if (hoverGap < 0) {
                        res.setThemeProperty(themeName, hoverId+"#iconGap", null);
                        res.setThemeProperty(themeName, hoverId+"#iconGapUnit", null);
                    } else {
                        res.setThemeProperty(themeName, hoverId+"#iconGap", hoverGap);
                        res.setThemeProperty(themeName, hoverId+"#iconGapUnit", el.getThemeIconGapUnit(unselectedStyles));
                    }
                    currToken = "hover padding";
                    res.setThemeProperty(themeName, hoverId+"#padding", el.getThemePadding(hoverStyles));
                    currToken = "hover padUnit";
                    res.setThemeProperty(themeName, hoverId+"#padUnit", el.getThemePaddingUnit(hoverStyles));
                    currToken = "hover margin";
                    res.setThemeProperty(themeName, hoverId+"#margin", el.getThemeMargin(hoverStyles));
                    currToken = "hover marUnit";
                    res.setThemeProperty(themeName, hoverId+"#marUnit", el.getThemeMarginUnit(hoverStyles));
                    currToken = "hover elevation";
                    if (hoverStyles.containsKey("elevation")) {
                        res.setThemeProperty(themeName, hoverId + "#elevation", el.getThemeElevation(hoverStyles));
                    }
                    currToken = "hover letterSpacing";
                    if (hoverStyles.containsKey("letter-spacing")) {
                        res.setThemeProperty(themeName, hoverId+"#letterSpacing", el.getThemeLetterSpacing(hoverStyles));
                    }
                    currToken = "hover surface";
                    if (hoverStyles.containsKey("surface")) {
                        res.setThemeProperty(themeName, hoverId + "#surface", el.getThemeSurface(hoverStyles));
                    }
                    currToken = "hover fgColor";
                    res.setThemeProperty(themeName, hoverId+"#fgColor", el.getThemeFgColor(hoverStyles));
                    emitColorBinding(res, themeName, hoverId+"#fgColor", el.getHover(), "color");
                    currToken = "hover fgAlpha";
                    res.setThemeProperty(themeName, hoverId+"#fgAlpha", el.getThemeFgAlpha(hoverStyles));
                    currToken = "hover bgColor";
                    res.setThemeProperty(themeName, hoverId+"#bgColor", el.getThemeBgColor(hoverStyles));
                    emitColorBinding(res, themeName, hoverId+"#bgColor", el.getHover(), "background-color");
                    currToken = "hover transparency";
                    res.setThemeProperty(themeName, hoverId+"#transparency", el.getThemeTransparency(hoverStyles));
                    currToken = "hover align";
                    res.setThemeProperty(themeName, hoverId+"#align", el.getThemeAlignment(hoverStyles));
                    currToken = "hover font";
                    res.setThemeProperty(themeName, hoverId+"#font", el.getThemeFont(hoverStyles));
                    currToken = "hover textDecoration";
                    res.setThemeProperty(themeName, hoverId+"#textDecoration", el.getThemeTextDecoration(hoverStyles));
                    currToken = "hover bgGradient";
                    res.setThemeProperty(themeName, hoverId+"#bgGradient", el.getThemeBgGradient(hoverStyles));
                    currToken = "hover bgType";
                    res.setThemeProperty(themeName, hoverId+"#bgType", el.getThemeBgType(hoverStyles));
                    currToken = "hover bgGradientEx";
                    res.setThemeProperty(themeName, hoverId+"#bgGradientEx", el.getThemeGradient(hoverStyles));
                    emitFilterBlur(res, hoverId+"#filterBlur", el.getFilterBlurRadius(hoverStyles));
                    emitFilterBlur(res, hoverId+"#backdropFilterBlur", el.getBackdropFilterBlurRadius(hoverStyles));
                    emitFilterColorMatrix(res, hoverId+"#filterColorMatrix", el.getFilterColorMatrix(hoverStyles));
                    emitFilterColorMatrix(res, hoverId+"#backdropFilterColorMatrix", el.getBackdropFilterColorMatrix(hoverStyles));
                    currToken = "hover derive";
                    res.setThemeProperty(themeName, hoverId+"#derive", el.getThemeDerive(hoverStyles, ".hover"));
                    currToken = "hover opacity";
                    res.setThemeProperty(themeName, hoverId+"#opacity", el.getThemeOpacity(hoverStyles));
                    currToken = "hover bgImage";
                    if (el.hasBackgroundImage(hoverStyles) && !el.requiresBackgroundImageGeneration(hoverStyles) && !el.requiresImageBorder(hoverStyles)) {
                        Image[] imageId = getBackgroundImages(hoverStyles);
                        if (imageId != null && imageId.length > 0) {

                            res.setThemeProperty(themeName, hoverId+"#bgImage", imageId[0]);
                        }
                    }
                    currToken = "hover border";
                    if (!el.requiresImageBorder(hoverStyles) && !el.requiresBackgroundImageGeneration(hoverStyles)) {
                        res.setThemeProperty(themeName, hoverId+"#border", el.getThemeBorder(hoverStyles));
                    }
                }
            } catch (RuntimeException t) {
                System.err.println("An error occurred while updating resources for UIID "+id+".  Processing property "+currToken);
                throw t;
            }
            
        }
        res.setThemeProperty(themeName, "@PopupDialogArrowBool", "false");
        for (String constantKey : constants.keySet()) {
            try {
                LexicalUnit lu = constants.get(constantKey);
                if (lu.getLexicalUnitType() == LexicalUnit.SAC_STRING_VALUE || lu.getLexicalUnitType() == LexicalUnit.SAC_IDENT) {
                    if (constantKey.endsWith("Image")) {
                        // We have an image
                        Image im = res.getImage(lu.getStringValue());
                        if (im == null) {
                            im = getResourceImage(lu.getStringValue());
                        }
                        if (im == null) {
                            System.err.println("Error processing file "+this.baseURL);
                            throw new RuntimeException("Failed to set constant value "+constantKey+" to value "+ lu.getStringValue()+" because no such image was found in the resource file");
                        }
                        res.setThemeProperty(themeName, "@"+constantKey, im);


                    } else {
                        res.setThemeProperty(themeName, "@"+constantKey, lu.getStringValue());
                    }
                } else if (lu.getLexicalUnitType() == LexicalUnit.SAC_INTEGER) {
                    res.setThemeProperty(themeName, "@"+constantKey, String.valueOf(((ScaledUnit)lu).getIntegerValue()));
                } else if (lu.getLexicalUnitType() == LexicalUnit.SAC_REAL) {
                    // A decimal such as `switchTrackScaleY: 1.5` was silently dropped, so the
                    // built theme fell back to the default the runtime compiler did not.
                    String real = String.valueOf(lu.getFloatValue());
                    res.setThemeProperty(themeName, "@"+constantKey,
                            real.endsWith(".0") ? real.substring(0, real.length() - 2) : real);
                } else if (lu.getLexicalUnitType() == LexicalUnit.SAC_RGBCOLOR
                        || (lu.getLexicalUnitType() == LexicalUnit.SAC_FUNCTION
                                && ("rgb".equals(lu.getFunctionName())
                                        || "rgba".equals(lu.getFunctionName())
                                        || "cn1rgb".equals(lu.getFunctionName())
                                        || "cn1rgba".equals(lu.getFunctionName())))) {
                    // Hex / rgb() / rgba() color literals declared in
                    // #Constants. Stored as a plain hex string (no `#`,
                    // lowercase, 6 chars) which is the format
                    // UIManager's themeConstants and the runtime
                    // applyThemeBindings pass expect for color values.
                    // Lets a user theme.css declare e.g.
                    // `#Constants { --accent-color: #ff2d95; }` and have
                    // it propagate to every UIID bound to --accent-color
                    // in the parent native theme.
                    res.setThemeProperty(themeName, "@"+constantKey, getColorString(lu));
                }
            } catch (RuntimeException t) {
                System.err.println("\nAn error occurred processing constant key "+constantKey);
                throw t;
            }
        }

        imagesMetadata.store(res);

        Map<String,Object> theme = res.getTheme(themeName);
        HashSet<String> keys = new HashSet<String>();
        keys.addAll(theme.keySet());
        Set<String> deletedIds = getDeletedElements();
        for (String key : keys) {
            if (key.startsWith("Default.")) {
                res.setThemeProperty(themeName, key.substring(key.indexOf(".")+1), theme.get(key));
            } else {
                for (String delId : deletedIds) {
                    if (key.startsWith(delId+".") || key.startsWith(delId+"#")) {
                        res.setThemeProperty(themeName, key, null);
                    }
                }
            }
        }
        
        
        // Get rid of unused images now
        deleteUnusedImages();
       
        
        
    }



    
    private Set<String> referencedImageNames;
    
    private boolean isImageReferencedInCSS(String imageName) {
        if (referencedImageNames == null) {
            referencedImageNames = new HashSet<String>();
            for (String id : elements.keySet()) {
                Element el = elements.get(id);
                for (Object o : el.style.values()) {
                    ScaledUnit su = (ScaledUnit)o;
                    while (su != null) {
                        switch (su.getLexicalUnitType()) {
                            case LexicalUnit.SAC_STRING_VALUE:
                                referencedImageNames.add(su.getStringValue());

                                break;
                            case LexicalUnit.SAC_URI: {
                                String sv = su.getStringValue();
                                if (sv.contains("/")) {
                                    sv = sv.substring(sv.lastIndexOf("/")+1);
                                }
                                referencedImageNames.add(sv);
                                break;
                            }

                        }
                        su = (ScaledUnit)su.getNextLexicalUnit();
                    }
                }
            }
        }
        return referencedImageNames.contains(imageName);
    }
    
    public void deleteUnusedImages() {
        Vector<String> images = new Vector<String>();
        for(String img : res.getImageResourceNames()) {
            if(!isInUse(img)) {
                images.add(img);
            }
        }
        
        for (String im : images) {
            res.remove(im);
        }
    }
    
    private boolean isInUse(String imageName) {
        if (isImageReferencedInCSS(imageName)) {
            return true;
        }
        Object multi = res.getResourceObject(imageName);
        if(multi instanceof EditableResources.MultiImage) {
            EditableResources.MultiImage m = (EditableResources.MultiImage)multi;
            for(com.codename1.ui.Image i : m.getInternalImages()) {
                if(isInUse(i)) {
                    return true;
                }
            }
            return false;
        }
        com.codename1.ui.Image resourceValue = res.getImage(imageName);
        return isInUse(resourceValue);
    }
    
    private boolean isInUse(com.codename1.ui.Image resourceValue) {
        for(String themeName : res.getThemeResourceNames()) {
            Hashtable theme = res.getTheme(themeName);
            if(theme.values().contains(resourceValue)) {
                return true;
            }
            // we need to check the existance of image borders to replace images there...
            for(Object v : theme.values()) {
                if(v instanceof com.codename1.ui.plaf.Border) {
                    com.codename1.ui.plaf.Border b = (com.codename1.ui.plaf.Border)v;
                    // BORDER_TYPE_IMAGE
                    if(Accessor.getType(b) == Accessor.TYPE_IMAGE || Accessor.getType(b) == Accessor.TYPE_IMAGE_HORIZONTAL ||
                            Accessor.getType(b) == Accessor.TYPE_IMAGE_VERTICAL || Accessor.getType(b) == Accessor.TYPE_IMAGE_SCALED) {
                        com.codename1.ui.Image[] images = Accessor.getImages(b);
                        for(int i = 0 ; i < images.length ; i++) {
                            if(images[i] == resourceValue) {
                                return true;
                            }
                        }
                    }
                }
            }
        }
        // check if a timeline is making use of said image and replace it
        for(String image : res.getImageResourceNames()) {
            com.codename1.ui.Image current = res.getImage(image);
            if(current instanceof com.codename1.ui.animations.Timeline) {
                com.codename1.ui.animations.Timeline time = (com.codename1.ui.animations.Timeline)current;
                for(int iter = 0 ; iter < time.getAnimationCount() ; iter++) {
                    com.codename1.ui.animations.AnimationObject o = time.getAnimation(iter);
                    if(AnimationAccessor.getImage(o) == resourceValue) {
                        return true;
                    }
                }
            }
        }

        

        return false;
    }
    
    private Map<String,Image> loadedImages = new LinkedHashMap<String,Image>();
    
    
    public int[] getDpi(EncodedImage im) throws IOException {
        ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(im.getImageData()));
        Iterator it = ImageIO.getImageReaders(iis);
        if (!it.hasNext()) {
            System.err.println("No reader for this format");
            return null;
        }
        ImageReader reader = (ImageReader) it.next();
        reader.setInput(iis);

        IIOMetadata meta = reader.getImageMetadata(0);
        IIOMetadataNode root = (IIOMetadataNode) meta.getAsTree("javax_imageio_1.0");
        NodeList nodes = root.getElementsByTagName("HorizontalPixelSize");
        int xDPI = -1;
        int yDPI = -1;
        if (nodes.getLength() > 0) {
            IIOMetadataNode dpcWidth = (IIOMetadataNode) nodes.item(0);
            NamedNodeMap nnm = dpcWidth.getAttributes();
            Node item = nnm.item(0);
            xDPI = Math.round(25.4f / Float.parseFloat(item.getNodeValue()) / 0.45f);
            
        } else {
        }
        if (nodes.getLength() > 0) {
            nodes = root.getElementsByTagName("VerticalPixelSize");
            IIOMetadataNode dpcHeight = (IIOMetadataNode) nodes.item(0);
            NamedNodeMap nnm = dpcHeight.getAttributes();
            Node item = nnm.item(0);
            yDPI = Math.round(25.4f / Float.parseFloat(item.getNodeValue()) / 0.45f);
        }

        return new int[]{xDPI, yDPI};
    }
    
    public int getDensityForDpi(double maxDpi) {
        if (maxDpi <= 120) {
            return com.codename1.ui.Display.DENSITY_LOW;
        }
        if (maxDpi <= 160) {
                return com.codename1.ui.Display.DENSITY_MEDIUM;
            } else if (maxDpi <= 320) {
                return com.codename1.ui.Display.DENSITY_VERY_HIGH;
            } else if (maxDpi <= 200) {
                return com.codename1.ui.Display.DENSITY_560;
            } else if (maxDpi <= 480) {
                return com.codename1.ui.Display.DENSITY_HD;
            } else {
                return com.codename1.ui.Display.DENSITY_2HD;
            }
    }
    
    public int getImageDensity(EncodedImage im) {
        try {
            int[] dpis = getDpi(im);
            int maxDpi = 160;
            if (dpis != null && dpis[0] > 0 && dpis[0] > maxDpi) {
                maxDpi = dpis[0];
            }
            if (dpis != null && dpis[1] > 0 && dpis[1] > maxDpi) {
                maxDpi = dpis[1];
            }
            
            return getDensityForDpi(maxDpi);
            
        } catch (Exception ex) {
            return com.codename1.ui.Display.DENSITY_MEDIUM;
        }
    }
    
    public Image[] getBackgroundImages(Map<String,LexicalUnit> styles) {
        ScaledUnit bgImage = (ScaledUnit)styles.get("background-image");
        List<Image> out = new ArrayList<Image>();
        while (bgImage != null) {
            Image im = getBackgroundImage(styles, bgImage);
            if (im != null) {
                out.add(im);
            }
            bgImage = (ScaledUnit)bgImage.getNextLexicalUnit();
            while (bgImage != null && bgImage.getLexicalUnitType() != LexicalUnit.SAC_URI) {
                bgImage = (ScaledUnit)bgImage.getNextLexicalUnit();
            }
        }
        return out.toArray(new Image[out.size()]);
    }
    
    public Image getBackgroundImage(Map<String,LexicalUnit> styles) {
        return getBackgroundImage(styles, (ScaledUnit)styles.get("background-image"));
    }
    
    public Image getResourceImage(String imageName) {
        if (new File(cssFile, "res").exists()) {
            File res = new File(cssFile, "res");
            
            File preferredThemeDir = new File(res, themeName);
            if (preferredThemeDir.exists()) {
                Image i = null;
                try {
                    i = getResourceImage(imageName, preferredThemeDir);
                    if (i != null) {
                        return i;
                    }
                } catch (Throwable t) {
                    t.printStackTrace();
                }
            }
            
            for (File d : res.listFiles()) {
                if (d.isDirectory()) {
                   
                    Image i = null;
                    try {
                        i = getResourceImage(imageName, d);
                        if (i!=null) {
                            return i;
                        }
                    } catch (Throwable t){
                        t.printStackTrace();
                    }
                    
                }
            }
        
        }
        if (new File(cssFile.getParentFile(), "res").exists()) {
            File res = new File(cssFile.getParentFile(), "res");
            File preferredThemeDir = new File(res, themeName);
            if (preferredThemeDir.exists()) {
                Image i = null;
                try {
                    i = getResourceImage(imageName, preferredThemeDir);
                    if (i != null) {
                        return i;
                    }
                } catch (Throwable t) {
                    t.printStackTrace();
                }
            }
            for (File d : res.listFiles()) {
                if (d.isDirectory()) {
                   
                    Image i = null;
                    try {
                        i = getResourceImage(imageName, d);
                        if (i!=null) {
                            return i;
                        }
                    } catch (Throwable t){
                        t.printStackTrace();
                    }
                    
                }
            }
        
        }
        
        if (new File(cssFile.getParentFile().getParentFile(), "res").exists()) {
            File res = new File(cssFile.getParentFile().getParentFile(), "res");
            File preferredThemeDir = new File(res, themeName);
            if (preferredThemeDir.exists()) {
                Image i = null;
                try {
                    i = getResourceImage(imageName, preferredThemeDir);
                    if (i != null) {
                        return i;
                    }
                } catch (Throwable t) {
                    t.printStackTrace();
                }
            }
            for (File d : res.listFiles()) {
                if (d.isDirectory()) {
                   
                    Image i = null;
                    try {
                        i = getResourceImage(imageName, d);
                        if (i!=null) {
                            return i;
                        }
                    } catch (Throwable t){
                        t.printStackTrace();
                    }
                    
                }
            }
        
        }
        return null;
    }
    
    public Image getResourceImage(String imageName, File baseDir)  {
        
        try {
            if (res.containsResource(imageName)) {
                return res.getImage(imageName);
            } else {
                File imageFolder = new File(baseDir, imageName );
                if (imageFolder.exists()) {
                    EditableResources.MultiImage multi = new EditableResources.MultiImage();
                    ArrayList<Integer> dpis = new ArrayList<Integer>();
                    ArrayList<EncodedImage> encodedImages = new ArrayList<EncodedImage>();
                    
                    //File largestVersion = null;
                    //long largestSize = 0;
                    for (File f : imageFolder.listFiles()) {
                        if (!f.isFile() || !endsWithIgnoreCase(f.getName(), ".png")) {
                            // A .DS_Store or a Thumbs.db is not a density.
                            continue;
                        }
                        int density  = Display.DENSITY_MEDIUM;
                        switch (f.getName()) {
                            case "2hd.png":
                                density = Display.DENSITY_2HD; break;
                            case "4k.png":
                                density = Display.DENSITY_4K; break;
                            case "560.png":
                                density = Display.DENSITY_560; break;
                            case "hd.png":
                                density = Display.DENSITY_HD;break;
                            case "high.png":
                                density = Display.DENSITY_HIGH; break;
                            case "low.png":
                                density = Display.DENSITY_LOW; break;
                            case "medium.png":
                                density = Display.DENSITY_MEDIUM; break;
                            case "veryhigh.png":
                                density = Display.DENSITY_VERY_HIGH; break;
                            case "verylow.png":
                                density = Display.DENSITY_VERY_LOW; break;


                        }
                        InputStream is = f.toURL().openStream();
                        EncodedImage encImg = EncodedImage.create(is);
                        is.close();
                        dpis.add(density);
                        encodedImages.add(encImg);
                        
                    }
                    int[] iDpis = new int[dpis.size()];
                    int ctr = 0;
                    for (Integer i : dpis) {
                        iDpis[ctr++] = i;
                    }
                    
                    multi.setDpi(iDpis);
                    multi.setInternalImages(encodedImages.toArray(new EncodedImage[encodedImages.size()]));
                    
                    res.setMultiImage(imageName, multi);
                    loadedImages.put(imageFolder.toURL().toString(), multi.getBest());
                    return multi.getBest();
                    
                }
            }
            
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
        return null;
    }
    
    private boolean isFileURL(URL url) {
        return "file".equals(url.getProtocol()) && (url.getHost() == null || "".equals(url.getHost()));
    }
    
    public Image getBorderImage(Map<String,LexicalUnit> styles) {
        return getBackgroundImage(styles, (ScaledUnit)styles.get("border-image"));
    }

    /// Valid 1x1 transparent RGBA PNG (68 bytes) -- used to satisfy the
    /// EditableResources image slot when a CSS rule references an SVG or Lottie
    /// (.json) asset by URL. The runtime
    /// {@code com.codename1.generated.svg.SVGRegistry} (emitted by the SVG
    /// transcoder mojo when the project contains any SVGs) replaces the
    /// placeholder with the transcoded image when its {@code installGlobal()}
    /// runs at startup.
    ///
    /// Must be a fully-decodable PNG: CSSTheme.save() calls EncodedImage.getWidth
    /// on it, which rasterizes the bytes -- an invalid stream there throws
    /// "create image failed", leaving an incomplete image entry in the .res that
    /// corrupts the heap when the resource is loaded (notably on the ParparVM
    /// clean target). The previous hand-written bytes had a malformed IDAT chunk.
    private static final byte[] SVG_PLACEHOLDER_PNG = new byte[] {
            (byte)0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, (byte)0xC4,
            (byte)0x89, 0x00, 0x00, 0x00, 0x0B, 0x49, 0x44, 0x41,
            0x54, 0x78, (byte)0xDA, 0x63, 0x60, 0x00, 0x02, 0x00,
            0x00, 0x05, 0x00, 0x01, (byte)0xE9, (byte)0xFA, (byte)0xDC, (byte)0xD8,
            0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44,
            (byte)0xAE, 0x42, 0x60, (byte)0x82
    };

    private Image registerSVGPlaceholder(String imageIdStr) {
        Image existing = res.getImage(imageIdStr);
        if (existing != null) {
            return existing;
        }
        // Create with explicit 1x1 dimensions: EncodedImage.getWidth/getHeight
        // return the cached values without rasterizing (getInternalImpl()), which
        // would otherwise fail headlessly ("create image failed", no graphics
        // implementation in the no-cef CLI) and write an incomplete image entry
        // that corrupts the resource on load.
        com.codename1.ui.EncodedImage placeholder =
                com.codename1.ui.EncodedImage.create(SVG_PLACEHOLDER_PNG, 1, 1, false);
        res.setImage(imageIdStr, placeholder);
        return placeholder;
    }
    
    
    
    public Image getBackgroundImage(Map<String,LexicalUnit> styles, ScaledUnit bgImage)  {
        try {
            //ScaledUnit bgImage = (ScaledUnit)styles.get("background-image");
            if (bgImage == null) {
                return null;
            }
            String url = bgImage.getStringValue();
            String fileName = url;
            if (fileName.indexOf("/") != -1) {
                fileName = fileName.substring(fileName.lastIndexOf("/")+1);
            }

            // SVG and Lottie (.json) references handled by the build-time
            // transcoders land here too. We don't rasterize them at CSS compile
            // time: neither the SVG XML nor the Lottie JSON can go through
            // ImageIO (EncodedImage.create would wrap the raw text and then
            // crash on getWidth() during save, writing a malformed image entry
            // that corrupts the resource on load). The actual image instance is
            // a Java class emitted by codenameone-svg-transcoder. Drop a 1x1
            // transparent EncodedImage placeholder into the resource under the
            // file name so the theme references it by name; the runtime
            // com.codename1.generated.svg.SVGRegistry (when present) then
            // overrides the entry with the transcoded image during init().
            // A Rive file (.riv) is the same: transcoded to a class, registered
            // under its file name.
            if (endsWithIgnoreCase(fileName, ".svg") || endsWithIgnoreCase(fileName, ".json")
                    || endsWithIgnoreCase(fileName, ".lottie") || endsWithIgnoreCase(fileName, ".riv")) {
                Image placeholder = registerSVGPlaceholder(fileName);
                if (placeholder != null) {
                    loadedImages.put(url, placeholder);
                    return placeholder;
                }
            }

            if (loadedImages.containsKey(url)) {
                return loadedImages.get(url);
            }

            LexicalUnit imageId = styles.get("cn1-image-id");
            String imageIdStr = fileName;
            
            if (imageId != null) {
                imageIdStr = imageId.getStringValue();
            } else {
                /*
                int i=1;
                while (res.getImage(imageIdStr) != null) {
                    
                    if (i == 1) {
                        imageIdStr += "_"+(++i);
                    } else {
                        imageIdStr = imageIdStr.substring(0, imageIdStr.lastIndexOf("_")) + "_"+(++i);
                    }
                }
                */
            }
            Image resimg = res.getImage(imageIdStr);
            Integer defaultSourceDpi = null;
            if (constants.containsKey("defaultSourceDPIInt")) {
                Object v = constants.get("defaultSourceDPIInt");
                if (v instanceof String) {
                    defaultSourceDpi = Integer.parseInt((String)v);

                } else if (v instanceof Number) {
                    defaultSourceDpi = ((Number) v).intValue();
                } else if (v instanceof ScaledUnit) {
                    ScaledUnit su = (ScaledUnit)v;
                    defaultSourceDpi = su.getIntegerValue();

                } else {
                    throw new IllegalArgumentException("defaultSourceDPIInt constant should be a String or a number but found "+v.getClass());
                }
            }
            if (resimg != null) {
                ImageMetadata md = imagesMetadata.get(imageIdStr);
                int srcDpi = (int)currentDpi;
                if (defaultSourceDpi != null) {
                    srcDpi = defaultSourceDpi;
                }

                if (styles.containsKey("cn1-source-dpi")) {
                
                    srcDpi  = (int)((ScaledUnit)styles.get("cn1-source-dpi")).getNumericValue();
                }
                if (refreshImages || (md != null && md.sourceDpi != srcDpi)) {
                    //
                    res.remove(imageIdStr);
                } else {
                    
                    loadedImages.put(imageIdStr, resimg);
                    return res.getImage(imageIdStr);
                }
            }
            
            
            URL imgURL = null;
            if (url.startsWith("http://") || url.startsWith("https://")) {
                imgURL = new URL(url);
            } else {
                imgURL = new URL(baseURL, url);
            }
            
            if (isFileURL(imgURL)) {
                // A url() naming a directory is a multi-image: one file per
                // density, named for it. Opening such a URL as a stream does
                // not fail -- it answers with the directory listing as text,
                // which was then stored in the theme as the bytes of a PNG.
                // A rule that needs a generated image never gets here; it
                // reads the directory through readRasterImage.
                File imgDir = new File(imgURL.toURI());
                if (imgDir.isDirectory()) {
                    try {
                        Image im = getResourceImage(imgDir.getName(), imgDir.getParentFile());
                        if (im != null) {
                            loadedImages.put(url, im);
                            return im;
                        }
                    } catch (Throwable t) {
                        System.err.println("Failed to load Multi-image from "+imgURL);
                        t.printStackTrace();
                        throw t;
                    }
                    
                }
            }
            
            InputStream is = imgURL.openStream();
            EncodedImage encImg = EncodedImage.create(is);
            
            is.close();
            
            
            ResourcesMutator resm = new ResourcesMutator(res, com.codename1.ui.Display.DENSITY_VERY_HIGH, minDpi, maxDpi);
            int[] dpis = getDpi(encImg);
            int sourceDpi = (int)Math.round(currentDpi);
            
            
            if (styles.containsKey("cn1-source-dpi")) {
                double densityVal = ((ScaledUnit) styles.get("cn1-source-dpi")).getNumericValue();
                sourceDpi = (int) Math.round(densityVal);
                if (Math.abs(densityVal) < 0.5) {
                    resm.targetDensity = 0;
                } else {
                    resm.targetDensity = getDensityForDpi(densityVal);
                }
            } else if (defaultSourceDpi != null) {
                sourceDpi = defaultSourceDpi;
                if (Math.abs(sourceDpi) < 0.5) {
                    resm.targetDensity = 0;
                } else {
                    resm.targetDensity = getDensityForDpi(sourceDpi);
                }
            } else if (dpis[0] > 0) {
                resm.targetDensity = getImageDensity(encImg);
            } else {
                
                resm.targetDensity = getDensityForDpi(bgImage.dpi);
            }
            
            if (styles.containsKey("cn1-densities")) {
                ScaledUnit densities = (ScaledUnit)styles.get("cn1-densities");
                if (densities.getLexicalUnitType() == LexicalUnit.SAC_IDENT && "none".equals(densities.getStringValue())) {
                    // Not a multi-image
                    resm.setMultiImage(false);
                    
                }
            } else if (sourceDpi == 0) {
                resm.setMultiImage(false);
            }
            
            
            

            Image im = resm.storeImage(encImg, imageIdStr, false);
            im.setImageName(imageIdStr);
            loadedImages.put(url, im);
            ImageMetadata md = new ImageMetadata(imageIdStr, sourceDpi);
            imagesMetadata.addImageMetadata(md);
            
            
            return im;
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }
    
    public int getSourceDensity(Map<String,LexicalUnit> style, int defaultValue) {
        if (style.containsKey("cn1-source-dpi")) {
            return getDensityForDpi(((ScaledUnit)style.get("cn1-source-dpi")).getNumericValue());
        } else {
            return defaultValue;
        }
    }
    
    public void loadResourceFile() throws IOException {
        if ( resourceFile != null && resourceFile.exists()) {
            if (res == null) {
                res = new EditableResourcesForCSS(resourceFile);
            }
            try {
                res.openFile(new FileInputStream(resourceFile));
            } catch (IOException ex) {
                System.err.println("Failed to load resource file from "+resourceFile);
                throw ex;
            }
            imagesMetadata.load(res);
        }
    }
    
    private final Set<File> importedFiles = new LinkedHashSet<File>();

    /// Every stylesheet pulled in through `@import`, directly or transitively,
    /// in inclusion order. A caller deciding whether the output is stale, or
    /// watching for edits, has to consider these as well as the root file.
    public Set<File> getImportedFiles() {
        return java.util.Collections.unmodifiableSet(importedFiles);
    }

    private static String currentId;

    /// Theme keys [#createImageBorders()] stored a generated image under, which
    /// [#updateResources()] must leave in place.
    private final Set<String> generatedImageKeys = new HashSet<String>();

    /// The state elements of one UIID in the order images are generated for
    /// them, each with the suffix its generated image is reported under and
    /// the prefix of its theme keys.
    private static final String[] RASTER_STATE_LABELS = {"unselected", "selected", "pressed", "hover", "disabled"};
    private static final String[] RASTER_KEY_PREFIXES = {"", "sel#", "press#", "hover#", "dis#"};

    private Element[] rasterStates(Element e) {
        // No hover rule, no work: above all, no image generated under a hover#
        // key nothing asked for.
        return new Element[] {
            e.getUnselected(), e.getSelected(), e.getPressed(), e.declaresHover() ? e.getHover() : null, e.getDisabled()
        };
    }

    private void enforceNoRasterization() {
        List<String> offenders = new ArrayList<String>();
        for (String id : elements.keySet()) {
            if (!isModified(id)) {
                continue;
            }
            Element e = (Element) elements.get(id);
            Element[] stateElements = rasterStates(e);
            for (int i = 0; i < stateElements.length; i++) {
                if (stateElements[i] == null) {
                    continue;
                }
                Map<String, LexicalUnit> styles =
                        (Map<String, LexicalUnit>) stateElements[i].getFlattenedStyle();
                if (e.requiresImageBorder(styles)) {
                    offenders.add(id + "." + RASTER_STATE_LABELS[i] + " (image border)");
                } else if (e.requiresBackgroundImageGeneration(styles)) {
                    offenders.add(id + "." + RASTER_STATE_LABELS[i] + " (background image)");
                }
            }
        }
        if (!offenders.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            sb.append("CSS rules need a generated image, which this build does not allow ");
            sb.append("(-no-raster). Offending rules:\n");
            for (String o : offenders) {
                sb.append("  - ").append(o).append("\n");
            }
            sb.append("An image is generated for cn1-9patch, cn1-background-type: cn1-image-border, ");
            sb.append("a background-image or gradient the theme format cannot express combined with a ");
            sb.append("border or radius, and a box-shadow that is blurred, inset, tinted or has no ");
            sb.append("spread. Use a native primitive instead (cn1-round-border, cn1-pill-border, a ");
            sb.append("plain border-radius, a supported gradient, an unblurred shadow), or extend the ");
            sb.append("theme format with one.");
            throw new IllegalStateException(sb.toString());
        }
    }

    /// Generates the image for every modified rule that has no native
    /// equivalent: a 9-piece border where the box can stretch, one scaled
    /// background image where it cannot (a percentage size, a bare gradient).
    ///
    /// Each box is painted in process by [CssBoxRasterizer], so this needs no
    /// display and no browser. States are visited in a fixed order because the
    /// generated images are numbered as they are stored.
    public void createImageBorders() {
        if (res == null) {
            res = new EditableResourcesForCSS(resourceFile);
        }
        if (!rasterizationAllowed) {
            enforceNoRasterization();
        }
        ArrayList<Border> borders = new ArrayList<Border>();

        ResourcesMutator resm = new ResourcesMutator(res, Display.DENSITY_VERY_HIGH, minDpi, maxDpi);
        resm.targetDensity = targetDensity;
        CssBoxRasterizer rasterizer = new CssBoxRasterizer();

        for (String id : elements.keySet()) {
            if (!isModified(id)) {
                continue;
            }
            Element e = (Element) elements.get(id);
            currentId = id;
            Element[] stateElements = rasterStates(e);
            for (int i = 0; i < stateElements.length; i++) {
                if (stateElements[i] == null) {
                    continue;
                }
                try {
                    createImageBorder(e, stateElements[i], id, RASTER_KEY_PREFIXES[i], borders, resm, rasterizer);
                } catch (RuntimeException ex) {
                    throw new RuntimeException("Could not generate the image for the " + RASTER_STATE_LABELS[i]
                            + " style of " + id + ": " + ex.getMessage(), ex);
                }
            }
        }
    }

    private void createImageBorder(Element owner, Element state, String id, String keyPrefix,
            List<Border> borders, ResourcesMutator resm, CssBoxRasterizer rasterizer) {
        Map<String, LexicalUnit> styles = (Map<String, LexicalUnit>) state.getFlattenedStyle();
        boolean imageBorder = owner.requiresImageBorder(styles);
        if (!imageBorder && !owner.requiresBackgroundImageGeneration(styles)) {
            return;
        }
        Border b = state.createBorder(styles);
        String key = id + "." + keyPrefix + (imageBorder ? "border" : "bgImage");

        // Two states (or two UIIDs) that describe the same box share one image.
        // The image has to be read from the Border that was rasterized, which
        // is the one already in the list: `b` is a fresh, equal instance that
        // has never been given an image.
        int known = borders.indexOf(b);
        if (known >= 0) {
            Border first = borders.get(known);
            Object shared = imageBorder ? (Object) first.border : (Object) first.image;
            if (shared != null) {
                resm.put(key, shared);
                generatedImageKeys.add(key);
                return;
            }
        } else {
            borders.add(b);
        }

        BufferedImage img = rasterizer.rasterize(state.toBoxStyle(styles));
        resm.targetDensity = getSourceDensity(styles, resm.targetDensity);
        try {
            if (imageBorder) {
                Insets insets = state.getImageBorderInsets(styles, img.getWidth(), img.getHeight());
                com.codename1.ui.plaf.Border border = resm.create9PieceBorder(img, id,
                        (int) insets.top, (int) insets.right, (int) insets.bottom, (int) insets.left);
                resm.put(key, border);
                generatedImageKeys.add(key);
                b.border = border;
                if (known >= 0) {
                    borders.get(known).border = border;
                }
            } else {
                int i = 1;
                while (res.containsResource(id + "_" + i + ".png")) {
                    i++;
                }
                String name = id + "_" + i + ".png";
                Image im = resm.storeImage(EncodedImage.create(ResourcesMutator.toPngOrJpeg(img)), name, false);
                resm.put(key, im);
                generatedImageKeys.add(key);
                b.image = im;
                if (known >= 0) {
                    borders.get(known).image = im;
                }
            }
        } finally {
            resm.targetDensity = targetDensity;
        }
    }

    /// See [Element#getChecksum()].
    private static final int RASTER_GENERATION = 1;

    /// Width of the box a rule is laid out in when it does not give one, and
    /// the reference for a percentage width.
    ///
    /// The generated images were always measured on a 640x960 page: an element
    /// with no `width` filled that page, and one with no `height` was given
    /// [#RASTER_DEFAULT_CONTENT_HEIGHT]. The 9-piece insets are computed from
    /// the image that results, so these are part of what a compiled theme
    /// looks like and must not drift.
    static final int RASTER_PAGE_WIDTH = 640;

    /// Height that goes with [#RASTER_PAGE_WIDTH].
    static final int RASTER_PAGE_HEIGHT = 960;

    /// Content height of a box whose rule sets no `height`.
    static final int RASTER_DEFAULT_CONTENT_HEIGHT = 100;

    /// CSS pixels per CSS millimetre (96 per inch).
    private static final double CSS_PX_PER_MM = 96.0 / 25.4;

    /// The length of `value` in the pixels of a generated image.
    ///
    /// This is deliberately not [ScaledUnit#getPixelValue()]. A physical unit
    /// is first rescaled from the unit's own density to the 160dpi the page is
    /// described in and only then converted at the CSS rate, which puts one
    /// millimetre at about 11.3 image pixels where `getPixelValue()` answers
    /// 18.9. The 9-piece insets are computed with `getPixelValue()`, so the two
    /// disagree, and always have: every theme compiled so far has its image
    /// borders drawn at this scale, and reconciling them would resize the
    /// radius and border of each one.
    static double rasterLength(LexicalUnit value, double percentBase) {
        if (value == null) {
            return 0;
        }
        double density = value instanceof ScaledUnit ? ((ScaledUnit) value).dpi : 160;
        switch (value.getLexicalUnitType()) {
            case LexicalUnit.SAC_PIXEL:
            case LexicalUnit.SAC_INTEGER:
            case LexicalUnit.SAC_REAL:
                return numericValue(value);
            case LexicalUnit.SAC_POINT:
                // No 96/72 here, on purpose. A `pt` in a Codename One
                // stylesheet is a density independent pixel, not a CSS
                // point: the page the browser used to draw was handed this
                // same number as `px`, so a border of 72pt has always come
                // out narrower than one of 1in.
                return numericValue(value) * density / 160.0;
            case LexicalUnit.SAC_MILLIMETER:
                return numericValue(value) * density / 160.0 * CSS_PX_PER_MM;
            case LexicalUnit.SAC_CENTIMETER:
                return numericValue(value) * density / 160.0 * CSS_PX_PER_MM * 10;
            case LexicalUnit.SAC_INCH:
                return numericValue(value) * density / 160.0 * 96.0;
            case LexicalUnit.SAC_PERCENTAGE:
                return numericValue(value) / 100.0 * percentBase;
            case LexicalUnit.SAC_EM:
                // The page default. An `em` never arrives here from a rule:
                // a rule that needs a generated image and holds one is
                // refused before it is painted ("Unsupported lex unit type",
                // from renderAsCSSValue), as it was when a browser painted
                // these, so there is no font size of the rule to measure in.
                return numericValue(value) * 16.0;
            case LexicalUnit.SAC_IDENT: {
                String keyword = value.getStringValue();
                if ("thin".equals(keyword)) {
                    return 1;
                }
                if ("medium".equals(keyword)) {
                    return 3;
                }
                if ("thick".equals(keyword)) {
                    return 5;
                }
                if ("none".equals(keyword) || "auto".equals(keyword)) {
                    return 0;
                }
                break;
            }
            default: {
                String unit;
                try {
                    unit = value.getDimensionUnitText();
                } catch (RuntimeException notADimension) {
                    unit = null;
                }
                if ("rem".equals(unit)) {
                    return numericValue(value) * 16.0;
                }
                if ("vw".equals(unit) || "vmin".equals(unit)) {
                    return numericValue(value) / 100.0 * RASTER_PAGE_WIDTH;
                }
                if ("vh".equals(unit) || "vmax".equals(unit)) {
                    return numericValue(value) / 100.0 * RASTER_PAGE_HEIGHT;
                }
            }
        }
        throw new IllegalArgumentException("Unsupported length " + value + " in a rule that needs a generated image");
    }

    private static double numericValue(LexicalUnit value) {
        return value.getLexicalUnitType() == LexicalUnit.SAC_INTEGER ? value.getIntegerValue() : value.getFloatValue();
    }

    /// The colour of `value` as non-premultiplied ARGB, or `fallback` when the
    /// property is not set.
    private static int rasterColor(LexicalUnit value, int fallback) {
        if (value == null) {
            return fallback;
        }
        if (value.getLexicalUnitType() == LexicalUnit.SAC_IDENT) {
            String keyword = value.getStringValue();
            if ("transparent".equals(keyword) || "none".equals(keyword)) {
                return 0;
            }
            if ("currentColor".equalsIgnoreCase(keyword) || "inherit".equals(keyword)) {
                return fallback;
            }
        }
        Integer alpha = getColorAlphaInt(value);
        int a = alpha == null ? 0xff : Math.max(0, Math.min(0xff, alpha.intValue()));
        return (a << 24) | (getColorInt(value) & 0xffffff);
    }

    /// Whether `url` names an SVG, Lottie or Rive asset, which the build-time
    /// transcoders turn into classes. The compiler stores a placeholder for
    /// one, and paints it itself only into a generated image.
    private static boolean isVectorAsset(String url) {
        int end = url.length();
        int query = url.indexOf('?');
        if (query >= 0) {
            end = query;
        }
        int fragment = url.indexOf('#');
        if (fragment >= 0 && fragment < end) {
            end = fragment;
        }
        String path = url.substring(0, end);
        return endsWithIgnoreCase(path, ".svg") || endsWithIgnoreCase(path, ".json")
                || endsWithIgnoreCase(path, ".lottie") || endsWithIgnoreCase(path, ".riv");
    }

    /// The directory `url` names when it is a multi-image -- one PNG per
    /// density -- and null for anything else.
    private File multiImageDirectory(String url) {
        if (url.startsWith("http://") || url.startsWith("https://")) {
            return null;
        }
        try {
            URL imgURL = new URL(baseURL, url);
            if (!isFileURL(imgURL)) {
                return null;
            }
            File dir = new File(imgURL.toURI());
            return dir.isDirectory() ? dir : null;
        } catch (java.net.MalformedURLException ex) {
            return null;
        } catch (java.net.URISyntaxException ex) {
            return null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /// Why the image `url` names cannot be painted into a generated image,
    /// or null when it can.
    private String unpaintableReason(String url) {
        File multi = multiImageDirectory(url);
        if (multi != null && !new File(multi, "medium.png").isFile()) {
            return "a multi-image with no medium.png";
        }
        return null;
    }

    /// The most pixels on a side an SVG or Lottie file is painted at. One
    /// drawn larger is painted at this and stretched.
    private static final int MAX_VECTOR_SIDE = 4096;

    /// The SVG or Lottie file `url` names, or null when it names neither.
    private VectorImage readVectorImage(String url) {
        if (com.codename1.designer.css.raster.DataUrl.is(url)) {
            // An SVG written into the stylesheet itself. It is beside
            // nothing, so it can name no file of its own.
            try {
                com.codename1.designer.css.raster.DataUrl held = com.codename1.designer.css.raster.DataUrl.parse(url);
                return held == null || !held.isSvg() ? null
                        : VectorImage.readSvg(new java.io.ByteArrayInputStream(held.getBytes()));
            } catch (IOException ex) {
                throw new IllegalArgumentException("Could not read the SVG in a data: url: " + ex.getMessage(), ex);
            } catch (RuntimeException ex) {
                throw new IllegalArgumentException("Could not read the SVG in a data: url: " + ex.getMessage(), ex);
            }
        }
        if (!isVectorAsset(url)) {
            return null;
        }
        try {
            URL imgURL = url.startsWith("http://") || url.startsWith("https://") ? new URL(url) : new URL(baseURL, url);
            InputStream in = imgURL.openStream();
            try {
                String path = imgURL.getPath();
                return endsWithIgnoreCase(path, ".svg") ? VectorImage.readSvg(in, imgURL) : VectorImage.readLottie(in);
            } finally {
                in.close();
            }
        } catch (IOException ex) {
            throw new IllegalArgumentException("Could not read " + url + ": " + ex.getMessage(), ex);
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("Could not read " + url + ": " + ex.getMessage(), ex);
        }
    }

    private BufferedImage readRasterImage(String url) {
        VectorImage vector = readVectorImage(url);
        if (vector != null) {
            // At the size the file asks for, as a browser sizes one, short
            // of a size no image can be allocated at.
            return vector.paint(vector.getWidth(), vector.getHeight(), MAX_VECTOR_SIDE);
        }
        // A picture written into the stylesheet itself, as a `data:` url,
        // is read from there: Java has no such protocol to open.
        if (com.codename1.designer.css.raster.DataUrl.is(url)) {
            try {
                com.codename1.designer.css.raster.DataUrl held = com.codename1.designer.css.raster.DataUrl.parse(url);
                BufferedImage img = held == null ? null
                        : javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(held.getBytes()));
                if (img == null) {
                    throw new IllegalArgumentException("The data: url of a background is not an image the compiler"
                            + " can decode (PNG, JPEG, GIF, BMP or SVG).");
                }
                return img;
            } catch (IOException ex) {
                throw new IllegalArgumentException("Could not read the image in a data: url: " + ex.getMessage(), ex);
            }
        }
        // Otherwise a url is a file or an http address.
        try {
            URL imgURL = url.startsWith("http://") || url.startsWith("https://") ? new URL(url) : new URL(baseURL, url);
            File multi = multiImageDirectory(url);
            if (multi != null) {
                // The page a generated image is painted on is at medium
                // density, one CSS pixel to one image pixel.
                imgURL = new File(multi, "medium.png").toURI().toURL();
            }
            InputStream in = imgURL.openStream();
            try {
                BufferedImage img = javax.imageio.ImageIO.read(in);
                if (img == null) {
                    throw new IllegalArgumentException(url + " is not an image the compiler can decode (PNG, JPEG, "
                            + "GIF, BMP, SVG or Lottie).");
                }
                return img;
            } finally {
                in.close();
            }
        } catch (IOException ex) {
            throw new IllegalArgumentException("Could not read " + url + ": " + ex.getMessage(), ex);
        }
    }

    public void save(File outputFile) throws IOException {
         DataOutputStream resFile = new DataOutputStream(new FileOutputStream(outputFile));
         res.save(resFile);
         resFile.close();
    }
    
    
    
    private class Border {
        com.codename1.ui.plaf.Border border;
        String imageId;
        Image image;
        
        String thicknessTop,
                thicknessRight,
                thicknessBottom,
                thicknessLeft,
                styleTop,
                styleRight,
                styleBottom,
                styleLeft;
                
        
        String backgroundImageUrl,
                backgroundRepeat,
                borderRadius,
                boxShadow,
                gradient;
        
        String backgroundColor,
                borderColorTop,
                borderColorRight,
                borderColorBottom,
                borderColorLeft;
        
        String borderImage,
                borderImageSlice;
               
        
        boolean isStyleNativelySupported() {
            return this.styleTop == null || isBorderTypeNativelySupported(this.styleTop);
        }
        
        boolean isBorderLineOrNone() {
            return styleTop == null || "none".equals(styleTop) || "line".equals(styleTop) || "solid".equals(styleTop);
        }
        
        public boolean canBeAchievedWithUnderlineBorder(Map<String,LexicalUnit> styles) {
            if (this.hasGradient() || !isBorderLineOrNone() || !isNone(backgroundImageUrl) || hasBoxShadow() || hasBorderImage()) {
                return false;
            }
            ScaledUnit topThickness = (ScaledUnit)styles.get("border-top-width");
            ScaledUnit leftThickness = (ScaledUnit)styles.get("border-left-width");
            ScaledUnit rightThickness = (ScaledUnit)styles.get("border-right-width");
            ScaledUnit bottomThickness = (ScaledUnit)styles.get("border-bottom-width");
            ScaledUnit[] sideUnits = new ScaledUnit[]{topThickness, leftThickness, rightThickness};
            String[] sideStyles = new String[]{styleTop, styleLeft, styleRight};
            
            for (int i=0; i<3; i++) {
                ScaledUnit u = sideUnits[i];
                String s = sideStyles[i];
                if (u != null && u.getPixelValue() != 0 && !(s == null || "none".equals(s))) {
                    return false;
                }
            }
            
            if (bottomThickness != null && bottomThickness.getPixelValue() != 0 && ("line".equals(styleBottom) || "solid".equals(styleBottom))) {
                LexicalUnit color = styles.get("border-bottom-color");
                if (color != null && getColorAlphaInt(color) != 255) {
                    return false;
                }
                return true;
            }
            return false;
        }
        
        
       
        /**
         * Eventually we hope to support all borders with the CSSBorder class, but for now,
         * we are introducing its usage gradually to just cover the common cases.  One common
         * case is where there is a bottom border.
         * @param styles
         * @return 
         */
        public boolean canBeAchievedWithCSSBorder(Map<String,LexicalUnit> styles) {
            if (this.hasGradient() || !isNone(backgroundImageUrl) || hasBoxShadow()) {
                return false;
            }
            return true;
        }
        
        public boolean canBeAchievedWithRoundRectBorder(Map<String,LexicalUnit> styles) {
            boolean supportedGradient = false;
            if (this.hasGradient()) {
                 LexicalUnit backgroundLU = styles.get("background");
                 if (backgroundLU instanceof ScaledUnit) {
                     ScaledUnit background = (ScaledUnit)backgroundLU;
                     if (background != null && background.isCN1Gradient()) {
                         supportedGradient = true;
                     }
                 }
            }
            if (hasUnequalBorders() || (this.hasGradient() && !supportedGradient) || !isBorderLineOrNone() || !isNone(backgroundImageUrl) || (hasBoxShadow() && !boxShadowIsNativeRoundRect(styles)) || hasBorderImage()) {
                return false;
            }
            
            String prefix = "cn1-border";
            String[] corners = new String[]{"top-left", "top-right", "bottom-left", "bottom-right"};
            String[] xy = new String[]{"x", "y"};
            
            String[] radiusAtts = new String[8];
            int i =0;
            for (String axis : xy) {
                for (String corner : corners) {
                    radiusAtts[i++] = prefix+"-"+corner+"-radius-"+axis;
                }
            }
            
            ScaledUnit val = null;
            for (String cornerStyle : radiusAtts) {
                ScaledUnit u = (ScaledUnit)styles.get(cornerStyle);
                if (u != null && u.getPixelValue() != 0) {
                    if (val != null && val.getPixelValue() != u.getPixelValue()) {
                        // We have more than one non-zero corner radius
                        
                        return false;
                        
                    }
                    val = u;
                }
            }
            
            // All corners are the same, so we can proceed to the next step.
            
            prefix = "border";
            String[] sides = new String[]{"top", "right", "bottom", "left"};
            
            String[] widthAtts = new String[4];
            String[] colorAtts = new String[4];
            i=0;
            for (String side : sides) {
                widthAtts[i] = "border-"+side+"-width";
                colorAtts[i++] = "border-"+side+"-color";
            }
            
            boolean borderColorSet=false;
            boolean borderWidthSet=false;
            int borderWidth=0;
            int colorInt=0;
            int alphaInt=0;
            
            for (String widthAtt : widthAtts) {
                ScaledUnit uWidth = (ScaledUnit)styles.get(widthAtt);
                if (uWidth != null) {
                    if (borderWidthSet && uWidth.getPixelValue() != borderWidth) {
                        
                        return false;
                    }
                    borderWidthSet = true;
                    borderWidth = uWidth.getPixelValue();
                }
            }
            
            for (String colorAtt : colorAtts) {
                LexicalUnit uColor = styles.get(colorAtt);
                if (uColor != null) {
                    if (borderColorSet && (getColorInt(uColor) != colorInt || getColorAlphaInt(uColor) != alphaInt)) {
                        
                        return false;
                    } 
                    borderColorSet = true;
                    colorInt = getColorInt(uColor);
                    alphaInt = getColorAlphaInt(uColor);
                }
            }
            
            
            // We should be able to achieve this with a roundrect border
            return true;
            
            
            
            
        }
        
        
        public boolean equals(Object o) {
            Border b = (Border)o;
            return eq(borderRadius, b.borderRadius)
                    && eq(thicknessTop, b.thicknessTop)
                    && eq(thicknessRight, b.thicknessRight)
                    && eq(thicknessBottom, b.thicknessBottom)
                    && eq(thicknessLeft, b.thicknessLeft)
                    && eq(styleTop, b.styleTop)
                    && eq(styleRight, b.styleRight)
                    && eq(styleBottom, b.styleBottom)
                    && eq(styleLeft, b.styleLeft)
                    && eq(gradient, b.gradient)
                    && eq(boxShadow, b.boxShadow)
                    && (backgroundImageUrl == null ? b.backgroundImageUrl == null : backgroundImageUrl.equals(b.backgroundImageUrl))
                    && (backgroundRepeat == null ? b.backgroundRepeat == null : backgroundRepeat.equals(b.backgroundRepeat))
                    && eq(backgroundColor, b.backgroundColor)
                    && eq(borderColorTop, b.borderColorTop)
                    && eq(borderColorRight, b.borderColorRight)
                    && eq(borderColorBottom, b.borderColorBottom)
                    && eq(borderColorLeft, b.borderColorLeft)
                    && eq(borderImage, b.borderImage)
                    && eq(borderImageSlice, b.borderImageSlice);
            
        }
        /*
        public boolean requiresImageBorder() {
            return !eq(borderColorTop, borderColorRight)
                    || !eq(borderColorTop, borderColorBottom)
                    || !eq(borderColorTop, borderColorLeft)
                    || !isNone(gradient)
                    || !isNone(boxShadow)
                    || !isZero(borderRadius)
                    || !eq(thicknessTop, thicknessRight)
                    || !eq(thicknessTop, thicknessBottom)
                    || !eq(thicknessTop, thicknessLeft)
                    || !eq(styleTop, styleRight)
                    || !eq(styleTop, styleBottom)
                    || !eq(styleTop, styleLeft);
        }
        */
        public String toString() {
            return borderColorTop + " " +borderColorRight + borderColorBottom + borderColorLeft +
                    gradient + boxShadow + borderRadius + thicknessTop + thicknessRight + thicknessBottom + thicknessLeft
                    + styleTop + styleRight + styleBottom + styleLeft + borderImage + borderImageSlice;
        }
        
        public boolean hasBorderRadius() {
            String br = borderRadius;
            if (br != null) {
                if (br.indexOf(":") > 0) {
                    br = br.substring(br.indexOf(":")+1).trim();
                }
                
            }
            if (br == null || br.isEmpty()) {
                return false;
            }
            
            return !isZero(br);
        }
        
        public boolean hasGradient() {
            return !isNone(gradient);
        }
        
        public boolean hasUnequalBorders() {
            return !eq(thicknessTop, thicknessRight)
                    || !eq(thicknessTop, thicknessBottom)
                    || !eq(thicknessTop, thicknessLeft)
                    || !eq(styleTop, styleRight)
                    || !eq(styleTop, styleBottom)
                    || !eq(styleTop, styleLeft)
                    || !eq(borderColorTop, borderColorRight)
                    || !eq(borderColorTop, borderColorBottom)
                    || !eq(borderColorTop, borderColorLeft);
        }
        
        public boolean hasBoxShadow() {
            String bs = boxShadow;
            if (bs != null) {
                if (bs.indexOf(":") > 0) {
                    bs = bs.substring(bs.indexOf(":")+1).trim();
                }
            }
            return !isNone(bs);
        }
        
        /// True when this rule's `box-shadow` is one {@link com.codename1.ui.plaf.RoundRectBorder}
        /// can draw natively, so it needs no CEF-rasterized image border.
        ///
        /// `createRoundRectBorder` already translates every shadow property the resource
        /// format carries -- shadowX, shadowY, shadowBlur, shadowSpread and shadowOpacity.
        /// That code was simply unreachable: the predicate above used to reject any
        /// box-shadow outright, so an elevated surface fell through to rasterization and,
        /// in a native theme, to a hard `strictNoCef` failure.
        ///
        /// Unsupported shadow geometry stays on the raster path:
        ///
        /// - Any blur other than explicit zero: software rendering has no CSS blur halo.
        /// - An omitted, zero, or negative spread: the software painter requires spread.
        /// - An `inset` shadow. RoundRectBorder only draws an outer drop shadow.
        /// - A shadow tinted anything other than black. The reader never reads a shadow
        ///   colour (`Resources` cases 0xff13 and 0xff15 stop at shadowY), so a coloured
        ///   shadow would round-trip to black and the hue would vanish silently -- which is
        ///   worse than refusing it, because nothing downstream could tell.
        ///
        /// An alpha on the colour is fine: it is carried as shadowOpacity, which is exactly
        /// what it means.
        public boolean boxShadowIsNativeRoundRect(Map<String,LexicalUnit> styles) {
            if (!hasBoxShadow()) {
                return false;
            }
            LexicalUnit inset = styles.get("cn1-box-shadow-inset");
            if (inset != null && "inset".equals(inset.getStringValue())) {
                return false;
            }
            LexicalUnit color = styles.get("cn1-box-shadow-color");
            if (color != null && !isNone(color) && (getColorInt(color) & 0xffffff) != 0) {
                return false;
            }
            // A small blur is not safe merely because it is smaller than spread:
            // the software target has no separate CSS blur halo allocation, and the
            // cached fast path skips Gaussian blur. Keep every nonzero CSS blur on
            // the raster path until the native painter can preserve those semantics.
            // Requiring explicit zero also avoids the constructor's default blur.
            ScaledUnit blur = (ScaledUnit) styles.get("cn1-box-shadow-blur");
            if (blur == null || blur.getNumericValue() != 0) {
                return false;
            }
            // CSS omitted spread is zero, not RoundRectBorder's density-dependent default.
            // The software painter needs at least one spread pixel; retaining its constructor
            // default would silently change CSS geometry instead of representing zero spread.
            ScaledUnit spread = (ScaledUnit) styles.get("cn1-box-shadow-spread");
            if (spread == null || spread.getNumericValue() <= 0
                    || (spread.getLexicalUnitType() == LexicalUnit.SAC_PIXEL
                        && spread.getNumericValue() < 1)) {
                return false;
            }
            switch (spread.getLexicalUnitType()) {
                case LexicalUnit.SAC_PIXEL:
                case LexicalUnit.SAC_MILLIMETER:
                case LexicalUnit.SAC_CENTIMETER:
                case LexicalUnit.SAC_INCH:
                case LexicalUnit.SAC_POINT:
                    break;
                default:
                    return false; // The native constructor cannot translate relative spread units.
            }
            // RoundRectBorder stores positions as ratios in [0,1]. Larger offsets
            // would be clipped; increasing spread to fit would change the requested shadow.
            for (String axis : new String[]{"cn1-box-shadow-h", "cn1-box-shadow-v"}) {
                ScaledUnit offset = (ScaledUnit) styles.get(axis);
                if (offset == null) {
                    continue;
                }
                switch (offset.getLexicalUnitType()) {
                    case LexicalUnit.SAC_INTEGER:
                    case LexicalUnit.SAC_REAL:
                        // Explicit CN1 unitless properties are ratios, not CSS lengths.
                        if (offset.getNumericValue() < 0 || offset.getNumericValue() > 1) {
                            return false;
                        }
                        break;
                    case LexicalUnit.SAC_PIXEL:
                    case LexicalUnit.SAC_MILLIMETER:
                    case LexicalUnit.SAC_CENTIMETER:
                    case LexicalUnit.SAC_INCH:
                    case LexicalUnit.SAC_POINT:
                        if (Math.abs(shadowLengthMM(offset)) > shadowLengthMM(spread)) {
                            return false;
                        }
                        break;
                    default:
                        return false;
                }
            }
            return true;
        }

        public boolean hasBorderImage() {
            String bs = borderImage;
            if (bs != null) {
                if (bs.indexOf(":") > 0) {
                    bs = bs.substring(bs.indexOf(":")+1).trim();
                }
            }
            return !isNone(bs);
        }

        
    }
    
    
    
    private static float shadowLengthMM(ScaledUnit value) {
        float amount = (float)value.getNumericValue();
        switch (value.getLexicalUnitType()) {
            case LexicalUnit.SAC_MILLIMETER: return amount;
            case LexicalUnit.SAC_CENTIMETER: return amount * 10f;
            case LexicalUnit.SAC_INCH: return amount * 25.4f;
            default: return amount / 72f * 25.4f; // px and pt use the compiler's 72dpi scale.
        }
    }

    private static boolean eq(Object o1, Object o2) {
        return o1 == null ? o1 == null : o1.equals(o2);
    }
    
    private static boolean isNone(Object o) {
        
        return o == null || "".equals(o) || "none".equals(o);
    }
    
    private static boolean isZero(String o) {
        if (o == null || "".equals(o)) {
            return true;
        }
        
        o = o.replaceAll("[^0-9]", "");
        return o.matches("^0*$");
    }
    
    private static boolean isZero(ScaledUnit o) {
        return o == null || "none".equals(o.getStringValue()) ||  o.getNumericValue() == 0 ;
    }
    
    private static String hashString(String message, String algorithm) {

        try {
            MessageDigest digest = MessageDigest.getInstance(algorithm);
            byte[] hashedBytes = digest.digest(message.getBytes("UTF-8"));

            return convertByteArrayToHexString(hashedBytes);
        } catch (NoSuchAlgorithmException | UnsupportedEncodingException ex) {
            throw new RuntimeException(
                    "Could not generate hash from String", ex);
        }
    }

    private static String convertByteArrayToHexString(byte[] arrayBytes) {
        StringBuffer stringBuffer = new StringBuffer();
        for (int i = 0; i < arrayBytes.length; i++) {
            stringBuffer.append(Integer.toString((arrayBytes[i] & 0xff) + 0x100, 16)
                    .substring(1));
        }
        return stringBuffer.toString();
    }
    
    public static String generateMD5(String message) {
        return hashString(message, "MD5");
    }

    public static String generateSHA1(String message) {
        return hashString(message, "SHA-1");
    }

    public static String generateSHA256(String message) {
        return hashString(message, "SHA-256");
    }
    
    public class Element {
        Element parent = anyNodeStyle;
        Map properties = new LinkedHashMap();

        /// Records `(cssProperty -&gt; varName)` for any property on this
        /// Element whose value was set via a `var(--name, fallback)`
        /// expansion. Populated by `apply(Element, String, LexicalUnit)`
        /// from `ScaledUnit.bindingVarName` and consumed by
        /// `updateResources()` to emit `@cn1-bind:&lt;themeKey&gt;=&lt;name&gt;`
        /// constants. Each state sub-Element (unselected / selected /
        /// pressed / disabled) keeps its own map so per-state var
        /// references map cleanly to the corresponding `Button.press#fgColor`
        /// shape.
        Map<String, String> bindings = new LinkedHashMap<String, String>();

        Element unselected;
        Element selected;
        Element pressed;
        Element hover;
        Element disabled;
        
        public String getChecksum() {
            StringBuilder sb = new StringBuilder();
            // The checksum decides whether the images already stored for this
            // selector can be reused. It therefore has to cover how they were
            // produced as well as what the rule says: bump the generation when
            // a change to the rasterizer or its geometry should invalidate
            // every cached image, including ones a browser rendered.
            sb.append("RASTER=").append(RASTER_GENERATION)
                    .append(";STYLE=").append(this.getFlattenedStyle())
                    .append(";UNSELECTED=").append(this.getFlattenedUnselectedStyle())
                    .append(";SELECTED=").append(this.getFlattenedSelectedStyle())
                    .append(";PRESSED=").append(this.getFlattenedPressedStyle())
                    .append(";HOVER=").append(this.getFlattenedHoverStyle())
                    .append(";DISABLED=").append(this.getFlattenedDisabledStyle());
            
            return generateMD5(sb.toString());
        }
        
        private float shadowCapturePixels(LexicalUnit value) {
            if (value == null || (value.getLexicalUnitType() == LexicalUnit.SAC_IDENT
                    && "none".equals(value.getStringValue()))) {
                return 0;
            }
            return ((ScaledUnit)value).getPixelValue();
        }

        Insets getBoxShadowPadding(Map<String, LexicalUnit> style) {
            Insets i = new Insets();
            LexicalUnit inset = style.get("cn1-box-shadow-inset");
            if (inset != null && "inset".equals(inset.getStringValue())) {
                return i;
            }
            // Read the parsed properties, not the original token chain: omitted spread
            // must not consume the trailing color as a length, and normalized zero offsets
            // need no linked tokens to recover inset or the other shadow dimensions.
            double hShadow = shadowCapturePixels(style.get("cn1-box-shadow-h"));
            double vShadow = shadowCapturePixels(style.get("cn1-box-shadow-v"));
            double blur = shadowCapturePixels(style.get("cn1-box-shadow-blur"));
            double spread = shadowCapturePixels(style.get("cn1-box-shadow-spread"));

            i.top = Math.max(0,(int)Math.ceil(spread - vShadow + blur/2));
            i.left = Math.max(0, (int)Math.ceil(spread - hShadow + blur/2));
            i.bottom = Math.max(0, (int)Math.ceil(spread + vShadow + blur/2));
            i.right = Math.max(0, (int)Math.ceil(spread + hShadow + blur/2));

            return i;
        }
        
        private BorderSide rasterBorderSide(Map<String, LexicalUnit> styles, String side, int currentColor) {
            LexicalUnit styleUnit = styles.get("border-" + side + "-style");
            BorderStyle style = BorderStyle.parse(styleUnit == null ? null : styleUnit.getStringValue());
            LexicalUnit widthUnit = styles.get("border-" + side + "-width");
            double width;
            if (style == BorderStyle.NONE || style == BorderStyle.HIDDEN) {
                // A width with no style draws nothing and takes no room.
                width = 0;
            } else if (widthUnit == null) {
                // CSS's initial border-width is `medium`.
                width = 3;
            } else {
                width = Math.max(0, rasterLength(widthUnit, 0));
            }
            return new BorderSide(width, style, rasterColor(styles.get("border-" + side + "-color"), currentColor));
        }

        private boolean isUnsetLength(LexicalUnit value) {
            return value == null || (value.getLexicalUnitType() == LexicalUnit.SAC_IDENT
                    && ("auto".equals(value.getStringValue()) || "none".equals(value.getStringValue())));
        }

        /// Describes the box of one state for [CssBoxRasterizer].
        ///
        /// Only what paints is carried over: backgrounds, borders, radii and the
        /// shadow. Padding and margin are layout the runtime applies, opacity is
        /// a native style property, and nothing else in a rule draws on an empty
        /// box. The geometry -- a 640-wide page, a 100px default height, the
        /// shadow margin of [#getBoxShadowPadding] -- is fixed, because the
        /// 9-piece insets are derived from the size of the image it produces.
        BoxStyle toBoxStyle(Map<String, LexicalUnit> flattened) {
            Map<String, LexicalUnit> styles = new LinkedHashMap<String, LexicalUnit>(flattened);
            if (this.requiresImageBorder(styles)) {
                // A 9-piece border is cut from the smallest box the rule allows.
                if (styles.get("min-height") != null) {
                    styles.put("height", styles.get("min-height"));
                }
                if (styles.get("min-width") != null) {
                    styles.put("width", styles.get("min-width"));
                }
            }

            int currentColor = rasterColor(styles.get("color"), 0xff000000);
            BorderSide top = rasterBorderSide(styles, "top", currentColor);
            BorderSide right = rasterBorderSide(styles, "right", currentColor);
            BorderSide bottom = rasterBorderSide(styles, "bottom", currentColor);
            BorderSide left = rasterBorderSide(styles, "left", currentColor);

            Insets shadowPad = getBoxShadowPadding(styles);
            int padTop = (int) shadowPad.top;
            int padRight = (int) shadowPad.right;
            int padBottom = (int) shadowPad.bottom;
            int padLeft = (int) shadowPad.left;

            // width and height size the content box (the page is content-box and
            // padding is never painted), so the borders are added on top. A box
            // with no width fills the page between its shadow margins.
            LexicalUnit widthUnit = styles.get("width");
            double boxWidth;
            if (isUnsetLength(widthUnit)) {
                boxWidth = RASTER_PAGE_WIDTH - padLeft - padRight;
            } else if (widthUnit.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
                boxWidth = (int) (widthUnit.getFloatValue() / 100f * RASTER_PAGE_WIDTH) + left.getWidth() + right.getWidth();
            } else {
                boxWidth = rasterLength(widthUnit, RASTER_PAGE_WIDTH) + left.getWidth() + right.getWidth();
            }
            LexicalUnit heightUnit = styles.get("height");
            double boxHeight;
            if (isUnsetLength(heightUnit)) {
                boxHeight = RASTER_DEFAULT_CONTENT_HEIGHT + top.getWidth() + bottom.getWidth();
            } else if (heightUnit.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
                boxHeight = (int) (heightUnit.getFloatValue() / 100f * RASTER_PAGE_HEIGHT) + top.getWidth() + bottom.getWidth();
            } else {
                boxHeight = rasterLength(heightUnit, RASTER_PAGE_HEIGHT) + top.getWidth() + bottom.getWidth();
            }
            if (boxWidth < 1 || boxHeight < 1) {
                throw new IllegalArgumentException("the box is " + boxWidth + "x" + boxHeight
                        + " pixels; a generated image needs a width and height of at least one pixel");
            }

            String[] corners = {"top-left", "top-right", "bottom-right", "bottom-left"};
            double[] radii = new double[8];
            for (int c = 0; c < corners.length; c++) {
                radii[c * 2] = Math.max(0, rasterLength(nullIfNone(styles.get("cn1-border-" + corners[c] + "-radius-x")), boxWidth));
                radii[c * 2 + 1] = Math.max(0, rasterLength(nullIfNone(styles.get("cn1-border-" + corners[c] + "-radius-y")), boxHeight));
            }

            BoxStyle.Builder box = BoxStyle.builder()
                    .borderBoxWidth(boxWidth).borderBoxHeight(boxHeight)
                    .padTop(padTop).padRight(padRight).padBottom(padBottom).padLeft(padLeft)
                    // No fallback to the rule's `color` for `currentColor`
                    // here: the theme's own bgColor is a number, and a rule
                    // whose background-color is `currentColor` is refused
                    // when it is stored ("Invalid color specification"),
                    // generated image or not, so none reaches a painted box.
                    .backgroundColor(rasterColor(styles.get("background-color"), 0))
                    .top(top).right(right).bottom(bottom).left(left)
                    .radii(radii);

            // Backgrounds are sized and positioned in the padding box, the
            // initial background-origin: that is what a percentage size or a
            // gradient's lengths are measured in. A box that is all border
            // has none and falls back to the border box.
            double[] borderWidths = com.codename1.designer.css.raster.BorderPainter.effectiveWidths(
                    new BorderSide[] {top, right, bottom, left}, boxWidth, boxHeight);
            double paintWidth = boxWidth - borderWidths[1] - borderWidths[3];
            double paintHeight = boxHeight - borderWidths[0] - borderWidths[2];
            if (paintWidth < 1 || paintHeight < 1) {
                paintWidth = boxWidth;
                paintHeight = boxHeight;
            }

            // One gradient, the first: a second one after a comma was never
            // painted under it. The page these images used to be captured
            // from was written `background:` and the head of the value, one
            // function, with nothing of what follows it, so the browser had
            // a single layer to draw. Stacking the rest now would change
            // images that already ship.
            LexicalUnit gradient = styles.get("background");
            while (gradient != null && !isGradient(gradient)) {
                gradient = gradient.getNextLexicalUnit();
            }

            // Only the first url() of background-image is a layer here. A
            // comma separated list was never painted as a stack: the page
            // these images used to be captured from was given the head of the
            // value alone (one url()), and the theme's own bgImage is likewise
            // the first image. Painting the rest would change images that
            // already ship.
            LexicalUnit bgImage = styles.get("background-image");
            // The style map keeps the order the properties were declared in,
            // by where each was first written: declaring one again changes
            // its value and not its place. `background: g1;
            // background-image: url(a); background: g2` is therefore
            // `background: g2` and then the image, and the image wins. That
            // is the order the properties were written to the page these
            // images used to be captured from, out of the same map, so it
            // is what the browser saw as well and what shipped images hold.
            boolean imageDeclaredLater = false;
            for (String key : styles.keySet()) {
                if ("background".equals(key)) {
                    imageDeclaredLater = true;
                    break;
                }
                if ("background-image".equals(key)) {
                    break;
                }
            }
            if (bgImage != null && isGradient(bgImage)) {
                // `background-image: linear-gradient(...)` is the same
                // gradient as one written in `background`, and replaces that
                // one when it is declared later.
                if (gradient == null || imageDeclaredLater) {
                    gradient = bgImage;
                }
                bgImage = null;
            }
            if (bgImage != null && bgImage.getLexicalUnitType() != LexicalUnit.SAC_URI) {
                bgImage = null;
            }
            if (gradient != null && bgImage != null && !sameShorthand(styles.get("background"), bgImage)) {
                // A gradient is a background image, so `background` and
                // `background-image` set the same thing and the one declared
                // later replaces the other.
                if (imageDeclaredLater) {
                    gradient = null;
                } else {
                    bgImage = null;
                }
            }
            if (gradient != null && bgImage != null) {
                // Both came from one shorthand, and CSS puts the layer
                // written first on top.
                box.gradientOverImage(urlFollows(gradient, bgImage));
            }
            if (gradient != null) {
                double[] tile = bgImage == null ? explicitBackgroundSize(styles, paintWidth, paintHeight) : null;
                if (tile == null) {
                    box.gradient(CN1Gradient.describeForRaster((ScaledUnit) gradient,
                            (int) paintWidth, (int) paintHeight, currentColor));
                } else {
                    // A gradient given a `background-size` is an image of
                    // that size, laid out by `background-repeat` like any
                    // other. An `auto` axis is the whole box, a gradient
                    // having no size of its own.
                    double fullW = Math.min(1e9, Math.max(1, Math.round(tile[0] < 0 ? paintWidth : tile[0])));
                    double fullH = Math.min(1e9, Math.max(1, Math.round(tile[1] < 0 ? paintHeight : tile[1])));
                    // A tile can be asked for at any size, and only the part
                    // of it inside the box is ever seen. Past the largest
                    // image the compiler paints, the gradient is still laid
                    // out over the whole tile and its top left corner alone
                    // is painted, which is all a tile that large shows; it
                    // does not come round again on that axis.
                    int tileW = (int) Math.min(MAX_VECTOR_SIDE, fullW);
                    int tileH = (int) Math.min(MAX_VECTOR_SIDE, fullH);
                    GradientSpec spec = CN1Gradient.describeForRaster((ScaledUnit) gradient, (int) fullW, (int) fullH,
                            currentColor);
                    BufferedImage image = new BufferedImage(tileW, tileH, BufferedImage.TYPE_INT_ARGB);
                    image.setRGB(0, 0, tileW, tileH,
                            new GradientPainter(spec, 0, 0, fullW, fullH).paint(tileW, tileH), 0, tileW);
                    BackgroundImage.Repeat repeat = rasterRepeat(styles);
                    boolean across = tileW == fullW && (repeat == BackgroundImage.Repeat.REPEAT
                            || repeat == BackgroundImage.Repeat.REPEAT_X);
                    boolean down = tileH == fullH && (repeat == BackgroundImage.Repeat.REPEAT
                            || repeat == BackgroundImage.Repeat.REPEAT_Y);
                    repeat = across && down ? BackgroundImage.Repeat.REPEAT
                            : across ? BackgroundImage.Repeat.REPEAT_X
                            : down ? BackgroundImage.Repeat.REPEAT_Y : BackgroundImage.Repeat.NO_REPEAT;
                    BackgroundImage.Fit[] fit = rasterFit(styles);
                    box.backgroundImage(new BackgroundImage(image).withRepeat(repeat).withFit(fit[0], fit[1])
                            .withPosition(0, true, 0, true).withSize(tileW, tileH));
                }
            }
            if (bgImage != null) {
                String url = bgImage.getStringValue();
                String unpaintable = unpaintableReason(url);
                if (unpaintable != null) {
                    // There are no pixels to paint, so the layer is left out
                    // and the rest of the box still gets its image.
                    System.out.println("CSS Warning: " + url + " is " + unpaintable + " and is left out of the image"
                            + " generated for this rule.");
                } else {
                    box.backgroundImage(rasterBackgroundImage(styles, bgImage, paintWidth, paintHeight));
                }
            }

            LexicalUnit shadowH = styles.get("cn1-box-shadow-h");
            if (shadowH != null && !"none".equals(shadowH.getStringValue())) {
                LexicalUnit inset = styles.get("cn1-box-shadow-inset");
                box.shadow(new Shadow(
                        rasterLength(shadowH, 0),
                        rasterLength(nullIfNone(styles.get("cn1-box-shadow-v")), 0),
                        Math.max(0, rasterLength(nullIfNone(styles.get("cn1-box-shadow-blur")), 0)),
                        rasterLength(nullIfNone(styles.get("cn1-box-shadow-spread")), 0),
                        rasterColor(styles.get("cn1-box-shadow-color"), currentColor),
                        inset != null && "inset".equals(inset.getStringValue())));
            }

            LexicalUnit borderImage = styles.get("border-image");
            if (borderImage != null && borderImage.getLexicalUnitType() == LexicalUnit.SAC_URI) {
                box.borderImage(rasterBorderImage(styles, borderImage));
            }
            return box.build();
        }

        private LexicalUnit nullIfNone(LexicalUnit value) {
            return isNone(value) ? null : value;
        }

        /// Whether the url() `image` was written inside the `background`
        /// shorthand `shorthand`, as opposed to in a declaration of its own.
        /// `shorthand` is the gradient the declaration was recorded under, so
        /// the url() may be on either side of it.
        private boolean sameShorthand(LexicalUnit shorthand, LexicalUnit image) {
            if (shorthand == null) {
                return false;
            }
            if (urlFollows(shorthand, image)) {
                return true;
            }
            String url = image.getStringValue();
            for (LexicalUnit u = shorthand.getPreviousLexicalUnit(); u != null; u = u.getPreviousLexicalUnit()) {
                if (u.getLexicalUnitType() == LexicalUnit.SAC_URI && url != null && url.equals(u.getStringValue())) {
                    return true;
                }
            }
            return false;
        }

        /// Whether the url() `image` is written after `from` in the value
        /// `from` belongs to.
        private boolean urlFollows(LexicalUnit from, LexicalUnit image) {
            String url = image.getStringValue();
            for (LexicalUnit u = from; u != null; u = u.getNextLexicalUnit()) {
                if (u.getLexicalUnitType() == LexicalUnit.SAC_URI && url != null && url.equals(u.getStringValue())) {
                    return true;
                }
            }
            return false;
        }

        /// `boxWidth` and `boxHeight` are those of the padding box, which a
        /// percentage `background-size` is a fraction of.
        private BackgroundImage rasterBackgroundImage(Map<String, LexicalUnit> styles, LexicalUnit bgImage,
                double boxWidth, double boxHeight) {
            VectorImage vector = readVectorImage(bgImage.getStringValue());
            // A vector image is not painted until the size of its tile is
            // known. The pixel that stands in for it is never drawn.
            BufferedImage image = vector == null ? readRasterImage(bgImage.getStringValue())
                    : new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            BackgroundImage.Repeat repeat = rasterRepeat(styles);
            BackgroundImage.Size size = BackgroundImage.Size.AUTO;
            double[] explicit = explicitBackgroundSize(styles, boxWidth, boxHeight);
            LexicalUnit sizeUnit = styles.get("background-size");
            if (explicit != null) {
                size = BackgroundImage.Size.EXPLICIT;
            } else if (sizeUnit != null && "cover".equals(sizeUnit.getStringValue())) {
                size = BackgroundImage.Size.COVER;
            } else if (sizeUnit != null && "contain".equals(sizeUnit.getStringValue())) {
                size = BackgroundImage.Size.CONTAIN;
            }
            // The image sits at the CSS initial position, the top left
            // corner, because no position ever reaches this point: the
            // background-position longhand is not a property the compiler
            // accepts (it is rejected as unsupported before it is stored),
            // and the shorthand's position keywords are skipped. The page
            // these images used to be captured from was built from the same
            // stored properties, so it painted at the top left as well.
            BackgroundImage.Fit[] fit = rasterFit(styles);
            BackgroundImage layer = new BackgroundImage(image).withRepeat(repeat).withFit(fit[0], fit[1])
                    .withPosition(0, true, 0, true);
            layer = explicit != null ? layer.withSize(explicit[0], explicit[1]) : layer.withSize(size);
            if (vector != null) {
                // A vector image has no pixels of its own to stretch. It is
                // painted at the size it is drawn at, so a small icon made
                // to cover a box is as sharp as the box, and one that asks
                // for an enormous size costs no more than its tile.
                double[] tile = BackgroundImagePainter.tileSize(vector.getWidth(), vector.getHeight(), layer,
                        boxWidth, boxHeight);
                if (vector.hasShape() && !vector.hasWidth() && !vector.hasHeight()) {
                    // A view box and no size: a shape to keep, and nothing
                    // to say how large. Left to itself it is as large as
                    // fits in the box, as a browser draws one; made to
                    // cover or fit, or given a side, the shape has already
                    // settled the tile above.
                    if (explicit == null && size == BackgroundImage.Size.AUTO) {
                        double s = Math.min(boxWidth / vector.getWidth(), boxHeight / vector.getHeight());
                        tile = new double[] {vector.getWidth() * s, vector.getHeight() * s};
                    }
                } else if (!vector.hasWidth() || !vector.hasHeight()) {
                    // A file that does not say how large it is has no shape
                    // either: a side it leaves open is the side of the box
                    // it is put in, and made to cover or to fit, it is the
                    // box. Only a side the rule gives stays as given.
                    tile = new double[] {vector.hasWidth() ? vector.getWidth() : boxWidth,
                        vector.hasHeight() ? vector.getHeight() : boxHeight};
                    if (explicit != null) {
                        if (explicit[0] >= 0) {
                            tile[0] = explicit[0];
                        }
                        if (explicit[1] >= 0) {
                            tile[1] = explicit[1];
                        }
                    } else if (size != BackgroundImage.Size.AUTO) {
                        tile = new double[] {boxWidth, boxHeight};
                    }
                }
                if (!(tile[0] > 0) || !(tile[1] > 0) || Double.isInfinite(tile[0]) || Double.isInfinite(tile[1])) {
                    tile = new double[] {vector.getWidth(), vector.getHeight()};
                }
                layer = new BackgroundImage(vector.paint(tile[0], tile[1], MAX_VECTOR_SIDE)).withRepeat(repeat)
                        .withFit(fit[0], fit[1]).withPosition(0, true, 0, true).withSize(tile[0], tile[1]);
            }
            return layer;
        }

        /// How the tiles of a rule's background are fitted across and down:
        /// the `space` and `round` of its `background-repeat`.
        private BackgroundImage.Fit[] rasterFit(Map<String, LexicalUnit> styles) {
            BackgroundImage.Fit[] fit = {BackgroundImage.Fit.NONE, BackgroundImage.Fit.NONE};
            LexicalUnit repeatUnit = styles.get("background-repeat");
            if (repeatUnit != null && repeatUnit.getStringValue() != null) {
                LexicalUnit vertical = repeatUnit.getNextLexicalUnit();
                fit[0] = fitOf(repeatUnit.getStringValue());
                fit[1] = vertical == null || vertical.getStringValue() == null ? fit[0]
                        : fitOf(vertical.getStringValue());
            }
            return fit;
        }

        private BackgroundImage.Fit fitOf(String keyword) {
            return "space".equals(keyword) ? BackgroundImage.Fit.SPACE
                    : "round".equals(keyword) ? BackgroundImage.Fit.ROUND : BackgroundImage.Fit.NONE;
        }

        /// The `background-repeat` of a rule, as the painter names it.
        private BackgroundImage.Repeat rasterRepeat(Map<String, LexicalUnit> styles) {
            BackgroundImage.Repeat repeat = BackgroundImage.Repeat.REPEAT;
            LexicalUnit repeatUnit = styles.get("background-repeat");
            if (repeatUnit != null && repeatUnit.getStringValue() != null) {
                String keyword = repeatUnit.getStringValue();
                LexicalUnit vertical = repeatUnit.getNextLexicalUnit();
                String second = vertical == null ? null : vertical.getStringValue();
                // `space` and `round` repeat; how their tiles are fitted
                // is rasterFit()'s to say.
                if (second != null) {
                    // Two keywords: horizontal, then vertical.
                    boolean x = !"no-repeat".equals(keyword);
                    boolean y = !"no-repeat".equals(second);
                    repeat = x && y ? BackgroundImage.Repeat.REPEAT
                            : x ? BackgroundImage.Repeat.REPEAT_X
                            : y ? BackgroundImage.Repeat.REPEAT_Y : BackgroundImage.Repeat.NO_REPEAT;
                } else if ("no-repeat".equals(keyword)) {
                    repeat = BackgroundImage.Repeat.NO_REPEAT;
                } else if ("repeat-x".equals(keyword)) {
                    repeat = BackgroundImage.Repeat.REPEAT_X;
                } else if ("repeat-y".equals(keyword)) {
                    repeat = BackgroundImage.Repeat.REPEAT_Y;
                }
            }
            return repeat;
        }

        /// The width and height a `background-size` written as lengths or
        /// percentages gives, a negative value standing for an `auto` axis.
        /// Null when the rule sets none, or sets `auto`, `cover` or `contain`.
        private double[] explicitBackgroundSize(Map<String, LexicalUnit> styles, double boxWidth, double boxHeight) {
            LexicalUnit sizeUnit = styles.get("background-size");
            if (sizeUnit == null) {
                return null;
            }
            String keyword = sizeUnit.getLexicalUnitType() == LexicalUnit.SAC_IDENT ? sizeUnit.getStringValue() : null;
            if ("cover".equals(keyword) || "contain".equals(keyword)
                    || ("auto".equals(keyword) && sizeUnit.getNextLexicalUnit() == null)) {
                return null;
            }
            double sizeW = "auto".equals(keyword) ? -1 : rasterLength(sizeUnit, boxWidth);
            double sizeH = -1;
            LexicalUnit second = sizeUnit.getNextLexicalUnit();
            if (second != null) {
                boolean auto = second.getLexicalUnitType() == LexicalUnit.SAC_IDENT
                        && "auto".equals(second.getStringValue());
                sizeH = auto ? -1 : rasterLength(second, boxHeight);
            }
            return new double[] {sizeW, sizeH};
        }

        private BorderImage rasterBorderImage(Map<String, LexicalUnit> styles, LexicalUnit borderImage) {
            BufferedImage image = readRasterImage(borderImage.getStringValue());
            // Only the url() of the border-image shorthand is read: the page
            // these images used to be measured on was given that alone, so a
            // slice or a repeat keyword written after it never had an effect.
            // The slices come from border-image-slice and the edges stretch.
            // CSS reads one to four slice values as top, right, bottom, left with
            // the usual shorthand fill-in. Only percentages ever reached the
            // page these images used to be measured on; any other value was
            // dropped there and the slice fell back to its initial 100%.
            double[] slices = {100, 100, 100, 100};
            int count = 0;
            LexicalUnit slice = styles.get("border-image-slice");
            while (slice != null && count < 4) {
                if (slice.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
                    slices[count++] = slice.getFloatValue();
                }
                slice = slice.getNextLexicalUnit();
            }
            if (count == 1) {
                slices[1] = slices[0];
            }
            if (count <= 2) {
                slices[2] = slices[0];
            }
            if (count <= 3) {
                slices[3] = slices[1];
            }
            int w = image.getWidth();
            int h = image.getHeight();
            return new BorderImage(image, slices[0] / 100.0 * h, slices[1] / 100.0 * w,
                    slices[2] / 100.0 * h, slices[3] / 100.0 * w, false, BorderImage.Mode.STRETCH);
        }

        void setParent(String name) {
            Element parentEl = getElementByName(name);
            Element self = this;
            // State elements must keep their owning UIID as parent so flattening
            // follows the derived UIID's matching state rather than its normal style.
            if (this.isSelectedStyle() || this.isDisabledStyle() || this.isUnselectedStyle() || this.isHoverStyle()) {
                self = this.parent;
            }
            // `X.selected { cn1-derive: X; }` made X its own parent, and everything that walks
            // up the parents never ended. So did two selected styles that derive from each
            // other. A style already below this one is not put above it as well. The style every
            // other ends at is its own parent.
            for (Element el = parentEl; el != null; el = el.parent) {
                if (el == self) {
                    return;
                }
                if (el == el.parent) {
                    break;
                }
            }
            self.parent = parentEl;
        }
        
        Map getFlattenedSelectedStyle() {
            Map out = new LinkedHashMap();
            
            LinkedList<Map> stack = new LinkedList<Map>();
            Element el = this;
            if (!el.isSelectedStyle()) {
                el = el.getSelected();
            }
            while (el != null) {
                stack.push(el.style);
                
                el = el.parent.parent;
                if (el != null) {
                    el = el.getSelected();
                }
            }
            
            while (!stack.isEmpty()) {
                out.putAll(stack.pop());
            }
            return out;
        }
        
        Map getFlattenedPressedStyle() {
            Map out = new LinkedHashMap();
            
            LinkedList<Map> stack = new LinkedList<Map>();
            Element el = this;
            if (!el.isPressedStyle()) {
                el = el.getPressed();
            }
            while (el != null) {
                stack.push(el.style);
                
                el = el.parent.parent;
                if (el != null) {
                    el = el.getPressed();
                }
            }
            
            while (!stack.isEmpty()) {
                out.putAll(stack.pop());
            }
            return out;
        }
        
        /// True when a `.hover` rule was actually written for this UIID or for something it
        /// inherits from.
        ///
        /// `getFlattenedHoverStyle()` cannot answer this: like every other state it inherits
        /// the base UIID's properties, so it is non-empty for every element in the sheet and
        /// would report that all of them declare hover. What distinguishes a real declaration
        /// is the state Element carrying style properties of its OWN. This walk visits base
        /// elements, not state wrappers, and deliberately reads `hover` directly rather than
        /// calling `getHover()`, which would create the very thing being tested for.
        boolean declaresHover() {
            Element el = this;
            while (el != null) {
                if (el.hover != null && !el.hover.style.isEmpty()) {
                    return true;
                }
                // Base elements link directly to their derived parent; only state wrappers
                // need the flattener's extra hop through their owning base element.
                el = el.parent;
            }
            return false;
        }

        Map getFlattenedHoverStyle() {
            Map out = new LinkedHashMap();

            LinkedList<Map> stack = new LinkedList<Map>();
            Element el = this;
            if (!el.isHoverStyle()) {
                el = el.getHover();
            }
            while (el != null) {
                stack.push(el.style);

                el = el.parent.parent;
                if (el != null) {
                    el = el.getHover();
                }
            }

            while (!stack.isEmpty()) {
                out.putAll(stack.pop());
            }
            return out;
        }

        Map getFlattenedUnselectedStyle() {
            Map out = new LinkedHashMap();
            
            LinkedList<Map> stack = new LinkedList<Map>();
            Element el = this;
            if (!el.isUnselectedStyle()) {
                el = el.getUnselected();
            }
            while (el != null) {
                stack.push(el.style);
                
                el = el.parent.parent;
                if (el != null) {
                    el = el.getUnselected();
                }
            }
            
            while (!stack.isEmpty()) {
                out.putAll(stack.pop());
            }
            return out;
        }
        
        Map getFlattenedDisabledStyle() {
            Map out = new LinkedHashMap();
            
            LinkedList<Map> stack = new LinkedList<Map>();
            Element el = this;
            if (!el.isDisabledStyle()) {
                el = el.getDisabled();
            }
            while (el != null) {
                stack.push(el.style);
                
                el = el.parent.parent;
                if (el != null) {
                    el = el.getDisabled();
                }
            }
            
            while (!stack.isEmpty()) {
                out.putAll(stack.pop());
            }
            return out;
        }
        
        Map getFlattenedStyle() {
            Map out = new LinkedHashMap();
            if (this.isSelectedStyle()) {
                if (parent != null) {
                    out.putAll(parent.getFlattenedStyle());
                }
                out.putAll(getFlattenedSelectedStyle());
                
            } else if (this.isUnselectedStyle()) {
                if (parent != null) {
                    out.putAll(parent.getFlattenedStyle());
                }
                out.putAll(getFlattenedUnselectedStyle());
            } else if (this.isDisabledStyle()) {
                if (parent != null) {
                    out.putAll(parent.getFlattenedStyle());
                }
                out.putAll(getFlattenedDisabledStyle());
            } else if (this.isPressedStyle()) {
                if (parent != null) {
                    out.putAll(parent.getFlattenedStyle());
                }
                out.putAll(getFlattenedPressedStyle());
            } else if (this.isHoverStyle()) {
                // Hover dispatches here like every other state. Without this branch a hover
                // element fell through to the default below, which merges the parent chain
                // with this element's RAW style map -- so a UIID that derives from one
                // declaring .hover, without redeclaring hover itself, emitted the parent's
                // normal properties and none of its hover ones, and the derived control
                // silently lost its rollover colours.
                if (parent != null) {
                    out.putAll(parent.getFlattenedStyle());
                }
                out.putAll(getFlattenedHoverStyle());
            } else {
                if (parent != null) {
                    out.putAll(parent.getFlattenedStyle());
                }
                out.putAll(style);
            }
            return Collections.unmodifiableMap(out);
        }
        
        
        
        Element getUnselected() {
            if (unselected == null) {
                unselected = new Element();
                unselected.parent = this;
            }
            return unselected;
        }
        
        Element getSelected() {
            if (selected == null) {
                selected = new Element();
                selected.parent = this;
                //selected.style.putAll(getUnmodifiableStyle());
                
            }
            return selected;
        }
        
        
        
        Element getPressed() {
            if (pressed == null) {
                pressed = new Element();
                pressed.parent = this;
                //pressed.style.putAll(getUnmodifiableStyle());
                
            }
            return pressed;
        }
        
        Element getDisabled() {
            if (disabled == null) {
                disabled = new Element();
                disabled.parent = this;
                //disabled.style.putAll(style);
            }
            return disabled;
        }

        Element getHover() {
            if (hover == null) {
                hover = new Element();
                hover.parent = this;
            }
            return hover;
        }

        /// Returns the var name a given CSS property is bound to, walking
        /// the current Element first and falling back to its `parent`
        /// chain. State sub-Elements have their parent set to the
        /// owning UIID Element (see `getUnselected/Selected/Pressed/Disabled`)
        /// so a `Button { color: var(--accent) }` binding visible on the
        /// Button base also reaches `Button.press#fgColor` whenever
        /// `Button.pressed` did not redeclare `color`. Likewise a
        /// `cn1-derive: Button` chain inherits Button's bindings so
        /// derived UIIDs retune in lockstep when the user overrides the
        /// referenced theme constant.
        String resolveBinding(String cssProperty) {
            String b = bindings.get(cssProperty);
            if (b != null) {
                return b;
            }
            // If this Element set its own (non-bound) value for the
            // CSS property, don't inherit a binding from the parent.
            // Example: `Button { color: var(--accent) }` plus
            // `Button.disabled { color: #a5a0ab }` - the disabled state
            // EXPLICITLY overrode the colour with a literal, so reading
            // the parent's accent binding for `Button.dis#fgColor` would
            // wire the disabled state to the runtime accent override
            // even though the disabled rule deliberately broke that
            // link. Only fall through to the parent when this Element
            // has no explicit value of its own (e.g. a derive-only
            // child, or the implicit unselected state).
            if (style.get(cssProperty) != null) {
                return null;
            }
            // anyNodeStyle.parent points back to itself (default field
            // initializer); stop the walk there to avoid infinite
            // recursion. Any binding declared on anyNodeStyle is still
            // returned by the bindings.get() check above.
            if (this == anyNodeStyle) {
                return null;
            }
            if (parent != null && parent != this) {
                return parent.resolveBinding(cssProperty);
            }
            return null;
        }

        void put(String key, Object value) {
            style.put(key, value);
        }
        
        Object get(String key) {
            Object res = style.get(key);
            if (res == null || parent != null) {
                return parent.get(key);
            }
            return null;
        }
        
        Object getUnselectedValue(String key) {
            return getUnselectedValue(key, false);
        }
        
        Object getUnselectedValue(String key, boolean includeDefault) {
            if (isUnselectedStyle()) {
                Object res = style.get(key);
                if (res != null) {
                    return res;
                }
            }
            if (unselected != null) {
                Object res = unselected.style.get(key);
                if (res != null) {
                    return res;
                }
            }
            if (parent != null) {
                return parent.getUnselectedValue(key);
            }
            if (includeDefault) {
                return get(key);
            }
            return null;
        }
        
        
        Object getSelectedValue(String key) {
            return getSelectedValue(key, false);
        }
        
        Object getSelectedValue(String key, boolean includeDefault) {
            if (isSelectedStyle()) {
                Object res = style.get(key);
                if (res != null) {
                    return res;
                }
            }
            if (selected != null) {
                Object res = selected.style.get(key);
                if (res != null) {
                    return res;
                }
            }
            if (parent != null) {
                return parent.getSelectedValue(key);
            }
            if (includeDefault) {
                return get(key);
            }
            return null;
        }
        
        Object getPressedValue(String key) {
            return getPressedValue(key, false);
        }
        
        /**
         * Gets the pressed value for a property.  Will check the parent's 
         * disabled value if this element has none for the specified prop.
         * 
         * @param key
         * @return 
         */
        Object getPressedValue(String key, boolean includeDefault) {
            if (isPressedStyle()) {
                Object res = style.get(key);
                if (res != null) {
                    return res;
                }
            }
            if (pressed != null) {
                Object res = pressed.style.get(key);
                if (res != null) {
                    return res;
                }
            }
            if (parent != null) {
                return parent.getPressedValue(key);
            }
            
            if (includeDefault) {
                return get(key);
            }
            return null;
        }
        
        Object getDisabledValue(String key) {
            return getDisabledValue(key, false);
        }
        
        Object getDisabledValue(String key, boolean includeDefault) {
            if (isDisabledStyle()) {
                Object res = style.get(key);
                if (res != null) {
                    return res;
                }
            }
            if (disabled != null) {
                Object res = disabled.style.get(key);
                if (res != null) {
                    return res;
                }
            }
            if (parent != null) {
                return parent.getDisabledValue(key);
            }
            if (includeDefault) {
                return get(key);
            }
            
            return null;
        }
        
        boolean isUnselectedStyle() {
            return parent != null && parent.unselected == this;
        }
        
        boolean isSelectedStyle() {
            return parent != null && parent.selected == this;
        }
        
        boolean isPressedStyle() {
            return parent != null && parent.pressed == this;
            
        }
        
        boolean isHoverStyle() {
            return parent != null && parent.hover == this;
        }

        boolean isDisabledStyle() {
            return parent != null && parent.disabled == this;
        }
        
        
        /**
         * Will either return a valid gradient type or -1 if the gradient
         * can't be achieved using codenameone gradient background types.
         * @param styles
         * @return 
         */
//        int tryGetCN1GradientType(Map<String, LexicalUnit> styles) {
//            LexicalUnit background = styles.get("background");
//            if (background == null) {
//                return -1;
//            }
//            int gradientType = -1;
//            if (background.getFunctionName() != null && background.getFunctionName().equals("linear-gradient")) {
//                ScaledUnit params = (ScaledUnit)background.getParameters();
//                if (params == null) {
//                    return -1;
//                }
//                switch (params.getLexicalUnitType()) {
//                    case LexicalUnit.SAC_DEGREE:
//                    case LexicalUnit.SAC_RADIAN:
//                        
//                        double dval = params.getNumericValue();
//                        if (params.getLexicalUnitType() == LexicalUnit.SAC_RADIAN) {
//                            dval = dval * 180.0 / Math.PI;
//                        }
//                        int ival = (int)dval;
//                        
//                        if (ival != 0 && ival != 90 && ival != 180 && ival != 270) {
//                            System.err.println("Background gradient wrong degrees");
//                            return -1;
//                        }
//                        if (ival == 0 || ival == 180) {
//                            gradientType = Style.BACKGROUND_GRADIENT_LINEAR_VERTICAL;
//                        } else {
//                            gradientType = Style.BACKGROUND_GRADIENT_LINEAR_HORIZONTAL;
//                        }
//                    break;
//                    default:
//                        System.err.println("Background gradient first parameter needs to be degree or radian or CN1 can't handle it.  Using image background");
//                        return -1;
//                }
//                
//                
//                params = (ScaledUnit)params.getNextLexicalUnit();
//                if (params == null) {
//                    
//                    return -1;
//                }
//                
//                if (params.getLexicalUnitType() == LexicalUnit.SAC_OPERATOR_COMMA) {
//                    params = (ScaledUnit)params.getNextLexicalUnit();
//                }
//                if (params == null) {
//                    return -1;
//                }
//                switch (params.getLexicalUnitType()) {
//                    case LexicalUnit.SAC_FUNCTION:
//                    case LexicalUnit.SAC_IDENT:
//                    case LexicalUnit.SAC_RGBCOLOR:
//                    case LexicalUnit.SAC_ATTR:
//                    
//                        break;
//                    default:
//                        System.err.println("2nd param for linear-gradient needs to be a color but found "+params+" type "+params.getLexicalUnitType());
//                        return -1;
//                }

//                params = (ScaledUnit)params.getNextLexicalUnit();
//                if (params == null) {
//                    
//                    return -1;
//                }
//                if (params.getLexicalUnitType() == LexicalUnit.SAC_OPERATOR_COMMA) {
//                    params = (ScaledUnit)params.getNextLexicalUnit();
//                }
//                if (params == null) {
//                    return -1;
//                }

//                switch (params.getLexicalUnitType()) {
//                    case LexicalUnit.SAC_FUNCTION:
//                    case LexicalUnit.SAC_IDENT:
//                    case LexicalUnit.SAC_RGBCOLOR:
//                    case LexicalUnit.SAC_ATTR:
//                        break;
//                    default:
//                        return -1;
//                }
//                
//            }

//            return gradientType;
//        
//        
//        }
        
        Map style = new LinkedHashMap();
        
        Border createBorder(Map<String,LexicalUnit> styles) {
            Border b = new Border();
            
            b.borderColorTop = renderAsCSSString("border-top-color", styles);
            b.borderColorRight = renderAsCSSString("border-right-color", styles);
            b.borderColorBottom = renderAsCSSString("border-bottom-color", styles);
            b.borderColorLeft = renderAsCSSString("border-left-color", styles);
            b.styleBottom = renderAsCSSString("border-bottom-style", styles);
            b.styleLeft = renderAsCSSString("border-left-style", styles);
            b.styleTop = renderAsCSSString("border-top-style", styles);
            b.styleRight = renderAsCSSString("border-right-style", styles);
            b.thicknessTop = renderAsCSSString("border-top-width", styles);
            b.thicknessRight = renderAsCSSString("border-right-width", styles);
            b.thicknessBottom = renderAsCSSString("border-bottom-width", styles);
            b.thicknessLeft = renderAsCSSString("border-left-width", styles);
            b.backgroundColor = renderAsCSSString("background-color", styles);
            b.backgroundImageUrl = renderAsCSSString("background-image", styles);
            b.backgroundRepeat = renderAsCSSString("background-repeat", styles);
            b.borderRadius = renderCSSProperty("cn1-border-bottom-left-radius-x", styles);
            b.boxShadow = renderCSSProperty("cn1-box-shadow-h", styles);
            b.borderImage = renderCSSProperty("border-image", styles);
            b.borderImageSlice = renderCSSProperty("border-image-slice", styles);
            
            LexicalUnit background = styles.get("background");
            while (background != null) {
                if (background.getFunctionName() != null && background.getFunctionName().contains("gradient")) {
                    b.gradient = renderAsCSSString(background);
                }
                background = background.getNextLexicalUnit();
            }
            return b;
        }
        
        
        Insets getOnlyBorderInsets(Map<String,LexicalUnit> styles) {
            ScaledUnit borderLeftWidth = (ScaledUnit)styles.get("border-left-width");
            ScaledUnit borderTopWidth = (ScaledUnit)styles.get("border-top-width");
            ScaledUnit borderRightWidth = (ScaledUnit)styles.get("border-right-width");
            ScaledUnit borderBottomWidth = (ScaledUnit)styles.get("border-bottom-width");
            
            Insets i = new Insets();
            if (!isNone(borderLeftWidth)) {
                i.left = borderLeftWidth.getPixelValue();
            }
            if (!isNone(borderRightWidth)) {
                i.right = borderRightWidth.getPixelValue();
            }
            if (!isNone(borderTopWidth)) {
                i.top = borderTopWidth.getPixelValue();
            }
            if (!isNone(borderBottomWidth)) {
                i.bottom = borderBottomWidth.getPixelValue();
            }
            
            return i;
        }
        
        Insets getImageBorderInsets(Map<String,LexicalUnit> styles, int width, int height) {
            // Case 1:  Solid background color
            ScaledUnit cn19Patch = (ScaledUnit)styles.get("cn1-9patch");
            
            
            LexicalUnit boxShadowH = styles.get("cn1-box-shadow-h");
            LexicalUnit borderRadiusBottomLeftX = styles.get("cn1-border-bottom-left-radius-x");
            LexicalUnit borderRadiusBottomLeftY = styles.get("cn1-border-bottom-left-radius-y");
            LexicalUnit borderRadiusBottomRightY = styles.get("cn1-border-bottom-right-radius-y");
            LexicalUnit borderRadiusBottomRightX = styles.get("cn1-border-bottom-right-radius-x");
            LexicalUnit borderRadiusTopRightX = styles.get("cn1-border-top-right-radius-x");
            LexicalUnit borderRadiusTopRightY = styles.get("cn1-border-top-right-radius-y");
            LexicalUnit borderRadiusTopLeftY = styles.get("cn1-border-top-left-radius-y");
            LexicalUnit borderRadiusTopLeftX = styles.get("cn1-border-top-left-radius-x");
            
            //LexicalUnit borderLeftWidth = styles.get("border-left-width");
            //LexicalUnit borderTopWidth = styles.get("border-top-width");
            //LexicalUnit borderRightWidth = styles.get("border-right-width");
            //LexicalUnit borderBottomWidth = styles.get("border-bottom-width");
            
            Insets i = new Insets();
            
            if (cn19Patch != null) {
                i.top = (int)cn19Patch.getNumericValue();
                cn19Patch = (ScaledUnit)cn19Patch.getNextLexicalUnit();
                i.right = (int)cn19Patch.getNumericValue();
                cn19Patch = (ScaledUnit)cn19Patch.getNextLexicalUnit();
                i.bottom = (int)cn19Patch.getNumericValue();
                cn19Patch = (ScaledUnit)cn19Patch.getNextLexicalUnit();
                i.left = (int)cn19Patch.getNumericValue();
                return i;
            }
            
            
            LexicalUnit background = styles.get("background");
            
           
            
            
            //if (isNone(background)) {
            //    i.bottom = Math.max(getPixelValue(borderRadiusBottomLeftY), getPixelValue(borderRadiusBottomRightY)) + 5;
            //    i.top = Math.max(getPixelValue(borderRadiusTopLeftY), getPixelValue(borderRadiusTopRightY)) + 5;
            //    
            //}
            
            boolean hasBackgroundGradient = false;
            boolean horizontalGradient = false;
            LexicalUnit tmpUnit = background;
            while (tmpUnit != null) {
                if (tmpUnit.getLexicalUnitType() == LexicalUnit.SAC_FUNCTION) {
                    if ("linear-gradient".equals(tmpUnit.getFunctionName())) {
                        hasBackgroundGradient = true;
                        LexicalUnit gradientParams = tmpUnit.getParameters();
                        while (gradientParams != null) {
                            if ("right".equals(gradientParams.getStringValue()) || "left".equals(gradientParams.getStringValue())) {
                                horizontalGradient = true;
                                break;
                            }
                            gradientParams = gradientParams.getNextLexicalUnit();
                        }
                        break;
                    }
                }
                // Advance on every token. This used to sit inside the function
                // test above, so a non-function token in the background (a
                // colour ahead of a gradient, say) was never stepped past and
                // the loop never ended.
                tmpUnit = tmpUnit.getNextLexicalUnit();
            }
            
            Insets boxShadowInsets = getBoxShadowPadding(styles);
            Insets borderInsets = getOnlyBorderInsets(styles);
            
            if (hasBackgroundGradient) {
                if (horizontalGradient) {
                    i.left = width/2-1;
                    i.right = i.left;
                    i.top = 1+borderInsets.top + boxShadowInsets.top + boxShadowInsets.bottom;
                    i.bottom =1 + borderInsets.bottom + boxShadowInsets.bottom + boxShadowInsets.top;
                } else {
                    i.top = height/2-1;
                    i.bottom = i.top;
                    i.left = 1 + borderInsets.left + boxShadowInsets.left + boxShadowInsets.right;
                    i.right = 1 + borderInsets.right + boxShadowInsets.right + boxShadowInsets.left;
                }
                
                
                //return i;
            }
            
            if (!isNone(borderRadiusTopLeftX) || !isNone(borderRadiusBottomLeftX)) {
                i.left = Math.max(i.left, Math.max(getPixelValue(borderRadiusTopLeftX), getPixelValue(borderRadiusBottomLeftX)) + 
                        borderInsets.left + boxShadowInsets.left + boxShadowInsets.right + 1);
            } else {
            
                i.left = Math.max(i.left, borderInsets.left + boxShadowInsets.left + boxShadowInsets.right + 1);
            }
            if (!isNone(borderRadiusTopRightX) || !isNone(borderRadiusBottomRightX)) {
                i.right = Math.max(i.right, Math.max(getPixelValue(borderRadiusTopRightX), getPixelValue(borderRadiusBottomRightX)) + 
                        borderInsets.right + boxShadowInsets.right + boxShadowInsets.left + 1);
            } else {
                i.right = Math.max(i.right, borderInsets.right + boxShadowInsets.left + boxShadowInsets.right + 1);
            }
            if (!isNone(borderRadiusTopLeftY) || !isNone(borderRadiusTopRightY)) {
                i.top = Math.max(i.top, Math.max(getPixelValue(borderRadiusTopLeftY), getPixelValue(borderRadiusTopRightY)) + 
                        borderInsets.top + boxShadowInsets.top + boxShadowInsets.bottom + 1);
            } else {
            
                i.top = Math.max(i.top, borderInsets.top + boxShadowInsets.top + boxShadowInsets.bottom + 1);
            }
            if (!isNone(borderRadiusBottomLeftY) || !isNone(borderRadiusBottomRightY)) {
                i.bottom = Math.max(i.bottom, Math.max(getPixelValue(borderRadiusBottomLeftY), getPixelValue(borderRadiusBottomRightY)) + 
                        borderInsets.bottom + boxShadowInsets.bottom + boxShadowInsets.top + 1);
            } else {
            
                i.bottom = Math.max(i.bottom, borderInsets.bottom + boxShadowInsets.bottom + boxShadowInsets.top + 1);
            }
            
            //i.top = Math.max(getPixelValue(borderTopWidth), i.top);
            //i.bottom = Math.max(getPixelValue(borderBottomWidth), i.bottom);
            
            if (i.left <= 0) {
                i.left = 1;
            }
            
            if (i.right <= 0) {
                i.right = 1;
            }
            
            if (i.top <= 0) {
                i.top = 1;
            }
            
            if (i.bottom <= 0) {
                i.bottom = 1;
            }
            
            if (i.top + i.bottom >= height) {
                i.top = height/2-1;
                i.bottom = height/2-1;
            }
            if (i.left + i.right >= width) {
                i.left = width/2-1;
                i.right = width/2-1;
            }
            
            
            //i.top = 10;
            //i.bottom = 10;
            //i.left = 10;
            //i.right = 10;
            return i;
        }
        
        public String getThemeFgColor(Map<String,LexicalUnit> style) {
            LexicalUnit color = style.get("color");
            return getColorString(color, false);
        }
        
        public String getThemeBgColor(Map<String,LexicalUnit> style) {
            ScaledUnit color = (ScaledUnit)style.get("background-color");
            return getColorString(color);
        }
        
        
        public Object[] getThemeBgGradient(Map<String, LexicalUnit> style) {
            if (requiresImageBorder(style) || requiresBackgroundImageGeneration(style)) {
                return null;
            }
            
            ScaledUnit background = (ScaledUnit)style.get("background");
            if (background != null && background.isCN1Gradient()) {
                return background.getCN1Gradient().getThemeBgGradient();
            }
            
            return null;
            
                    
        }
        public boolean hasFilter(Map<String,LexicalUnit> style) {
            return parseBlurRadius((LexicalUnit) style.get("filter")) > 0f
                    || parseBlurRadius((LexicalUnit) style.get("backdrop-filter")) > 0f
                    || parseFilterColorMatrix((LexicalUnit) style.get("filter")) != null
                    || parseFilterColorMatrix((LexicalUnit) style.get("backdrop-filter")) != null;
        }

        /// Returns the filter:blur() radius in pixels, or 0 if absent.
        public float getFilterBlurRadius(Map<String,LexicalUnit> style) {
            return parseBlurRadius((LexicalUnit) style.get("filter"));
        }

        /// Returns the backdrop-filter:blur() radius in pixels, or 0 if absent.
        public float getBackdropFilterBlurRadius(Map<String,LexicalUnit> style) {
            return parseBlurRadius((LexicalUnit) style.get("backdrop-filter"));
        }

        /// Returns the extended gradient descriptor for the given style, or
        /// null if the style does not declare an extended gradient.
        public Gradient getThemeGradient(Map<String,LexicalUnit> style) {
            ScaledUnit background = (ScaledUnit) style.get("background");
            if (background != null && background.isCN1Gradient()) {
                CN1Gradient g = background.getCN1Gradient();
                if (g.valid && g.extendedDescriptor != null) {
                    return g.extendedDescriptor;
                }
            }
            return null;
        }

        /// Parses a single `blur(<length>)` function from a filter / backdrop-filter
        /// declaration and returns the radius in pixels. Only blur() is supported.
        private float parseBlurRadius(LexicalUnit filter) {
            while (filter != null) {
                if (filter.getLexicalUnitType() == LexicalUnit.SAC_FUNCTION
                        && "blur".equals(filter.getFunctionName())) {
                    LexicalUnit p = filter.getParameters();
                    if (p instanceof ScaledUnit) {
                        return ((ScaledUnit) p).getPixelValue();
                    } else if (p != null) {
                        return p.getFloatValue();
                    }
                }
                filter = filter.getNextLexicalUnit();
            }
            return 0f;
        }

        /// Walks the filter / backdrop-filter chain and returns the combined
        /// 4x5 color-matrix (row-major: 4 rows of [R,G,B,A,offset]) for all
        /// color-style filters in the chain (`brightness`, `contrast`,
        /// `grayscale`, `hue-rotate`, `invert`, `opacity`, `saturate`,
        /// `sepia`). The `blur()` function is skipped here - it is consumed
        /// separately by `parseBlurRadius`. Returns null if the chain has no
        /// color filters (so identity is the default; we don't waste 20
        /// floats per style on the identity case).
        ///
        /// The 5th column is the constant offset added in 0-255 RGB space.
        /// Matrices compose in CSS order: `filter: a b c` means apply a, then
        /// b, then c. Composition uses standard 5x5 multiplication with an
        /// implicit [0 0 0 0 1] homogeneous row.
        private float[] parseFilterColorMatrix(LexicalUnit filter) {
            float[] combined = null;
            while (filter != null) {
                if (filter.getLexicalUnitType() == LexicalUnit.SAC_FUNCTION) {
                    String fn = filter.getFunctionName();
                    float[] m = colorMatrixForFunction(fn, filter.getParameters());
                    if (m != null) {
                        combined = (combined == null) ? m : composeColorMatrix(m, combined);
                    }
                }
                filter = filter.getNextLexicalUnit();
            }
            return combined;
        }

        public float[] getFilterColorMatrix(Map<String,LexicalUnit> style) {
            return parseFilterColorMatrix((LexicalUnit) style.get("filter"));
        }

        public float[] getBackdropFilterColorMatrix(Map<String,LexicalUnit> style) {
            return parseFilterColorMatrix((LexicalUnit) style.get("backdrop-filter"));
        }

        /// Returns the 4x5 color-matrix for one CSS filter function, or null
        /// for `blur` (handled separately) and unknown function names.
        private float[] colorMatrixForFunction(String fn, LexicalUnit param) {
            if (fn == null) return null;
            if ("brightness".equals(fn)) return brightnessMatrix(filterAmount(param, 1f));
            if ("contrast".equals(fn))   return contrastMatrix(filterAmount(param, 1f));
            if ("grayscale".equals(fn))  return grayscaleMatrix(clamp01(filterAmount(param, 1f)));
            if ("invert".equals(fn))     return invertMatrix(clamp01(filterAmount(param, 1f)));
            if ("opacity".equals(fn))    return opacityMatrix(clamp01(filterAmount(param, 1f)));
            if ("saturate".equals(fn))   return saturateMatrix(filterAmount(param, 1f));
            if ("sepia".equals(fn))      return sepiaMatrix(clamp01(filterAmount(param, 1f)));
            if ("hue-rotate".equals(fn)) return hueRotateMatrix(filterAngleDegrees(param));
            return null;
        }

        /// Reads the scalar argument of a filter function. Accepts a bare
        /// number, a percentage (divided by 100), or a missing argument
        /// (returns `defaultValue` per the CSS filter spec defaults).
        private float filterAmount(LexicalUnit p, float defaultValue) {
            if (p == null) return defaultValue;
            short type = p.getLexicalUnitType();
            if (type == LexicalUnit.SAC_PERCENTAGE) {
                return p.getFloatValue() / 100f;
            }
            if (type == LexicalUnit.SAC_INTEGER) {
                return p.getIntegerValue();
            }
            return p.getFloatValue();
        }

        private float filterAngleDegrees(LexicalUnit p) {
            if (p == null) return 0f;
            short type = p.getLexicalUnitType();
            float v = p.getFloatValue();
            if (type == LexicalUnit.SAC_DEGREE) return v;
            if (type == LexicalUnit.SAC_RADIAN) return (float)(v * 180.0 / Math.PI);
            if (type == LexicalUnit.SAC_GRADIAN) return v * 0.9f;
            // SAC has no constant for `turn`: it comes as a dimension that
            // carries its unit as text. Anything else is taken as degrees.
            if (type == LexicalUnit.SAC_DIMENSION && "turn".equalsIgnoreCase(p.getDimensionUnitText())) {
                return v * 360f;
            }
            return v;
        }

        private float clamp01(float v) {
            return v < 0 ? 0 : (v > 1 ? 1 : v);
        }

        private float[] identityMatrix() {
            return new float[] {
                1, 0, 0, 0, 0,
                0, 1, 0, 0, 0,
                0, 0, 1, 0, 0,
                0, 0, 0, 1, 0
            };
        }

        private float[] brightnessMatrix(float b) {
            return new float[] {
                b, 0, 0, 0, 0,
                0, b, 0, 0, 0,
                0, 0, b, 0, 0,
                0, 0, 0, 1, 0
            };
        }

        private float[] contrastMatrix(float c) {
            float off = (1f - c) * 127.5f;
            return new float[] {
                c, 0, 0, 0, off,
                0, c, 0, 0, off,
                0, 0, c, 0, off,
                0, 0, 0, 1, 0
            };
        }

        // Rec 709 luminance weights per CSS filter spec for grayscale.
        private float[] grayscaleMatrix(float a) {
            float lr = 0.2126f, lg = 0.7152f, lb = 0.0722f;
            return new float[] {
                1f - (1f - lr) * a, lg * a,             lb * a,             0, 0,
                lr * a,             1f - (1f - lg) * a, lb * a,             0, 0,
                lr * a,             lg * a,             1f - (1f - lb) * a, 0, 0,
                0,                  0,                  0,                  1, 0
            };
        }

        private float[] invertMatrix(float a) {
            float diag = 1f - 2f * a;
            float off  = 255f * a;
            return new float[] {
                diag, 0,    0,    0, off,
                0,    diag, 0,    0, off,
                0,    0,    diag, 0, off,
                0,    0,    0,    1, 0
            };
        }

        private float[] opacityMatrix(float a) {
            return new float[] {
                1, 0, 0, 0, 0,
                0, 1, 0, 0, 0,
                0, 0, 1, 0, 0,
                0, 0, 0, a, 0
            };
        }

        // Rec 601 weights per CSS filter spec for saturate.
        private float[] saturateMatrix(float s) {
            float lr = 0.213f, lg = 0.715f, lb = 0.072f;
            return new float[] {
                lr + (1f - lr) * s, lg - lg * s,         lb - lb * s,         0, 0,
                lr - lr * s,         lg + (1f - lg) * s, lb - lb * s,         0, 0,
                lr - lr * s,         lg - lg * s,         lb + (1f - lb) * s, 0, 0,
                0,                   0,                   0,                   1, 0
            };
        }

        private float[] sepiaMatrix(float a) {
            float f = 1f - a;
            return new float[] {
                0.393f + 0.607f*f, 0.769f - 0.769f*f, 0.189f - 0.189f*f, 0, 0,
                0.349f - 0.349f*f, 0.686f + 0.314f*f, 0.168f - 0.168f*f, 0, 0,
                0.272f - 0.272f*f, 0.534f - 0.534f*f, 0.131f + 0.869f*f, 0, 0,
                0,                  0,                  0,                  1, 0
            };
        }

        // Standard SVG/CSS hue-rotate matrix.
        private float[] hueRotateMatrix(float degrees) {
            double rad = degrees * Math.PI / 180.0;
            float c = (float) Math.cos(rad);
            float s = (float) Math.sin(rad);
            return new float[] {
                0.213f + 0.787f*c - 0.213f*s, 0.715f - 0.715f*c - 0.715f*s, 0.072f - 0.072f*c + 0.928f*s, 0, 0,
                0.213f - 0.213f*c + 0.143f*s, 0.715f + 0.285f*c + 0.140f*s, 0.072f - 0.072f*c - 0.283f*s, 0, 0,
                0.213f - 0.213f*c - 0.787f*s, 0.715f - 0.715f*c + 0.715f*s, 0.072f + 0.928f*c + 0.072f*s, 0, 0,
                0,                             0,                             0,                             1, 0
            };
        }

        /// Composes two 4x5 matrices: result = applyFirst(input) then applySecond.
        /// I.e. result_color = applySecond * applyFirst * input_color, where each
        /// matrix is extended to 5x5 with a [0,0,0,0,1] homogeneous row.
        private float[] composeColorMatrix(float[] applySecond, float[] applyFirst) {
            float[] out = new float[20];
            for (int row = 0; row < 4; row++) {
                for (int col = 0; col < 5; col++) {
                    float sum = 0f;
                    for (int k = 0; k < 4; k++) {
                        sum += applySecond[row*5 + k] * applyFirst[k*5 + col];
                    }
                    // 5th-row homogeneous coord contributes only to col == 4.
                    if (col == 4) sum += applySecond[row*5 + 4];
                    out[row*5 + col] = sum;
                }
            }
            return out;
        }
        
        private boolean usesRoundBorder(Map<String, LexicalUnit> style) {
            LexicalUnit backgroundType = style.get("cn1-background-type");
            return (backgroundType != null) && 
                    ("cn1-round-border".equals(backgroundType.getStringValue()) || 
                        "cn1-pill-border".equals(backgroundType.getStringValue())
                    );
        }
        
        private boolean isPillPorder(Map<String, LexicalUnit> style) {
            LexicalUnit backgroundType = style.get("cn1-background-type");
            return (backgroundType != null) && "cn1-pill-border".equals(backgroundType.getStringValue());
        }
        
        public boolean requiresBackgroundImageGeneration(Map<String,LexicalUnit> style) {
            /*
            LexicalUnit backgroundType = style.get("cn1-background-type");
            if (backgroundType != null) {
                if ( backgroundType.getStringValue().startsWith("cn1-image") && !backgroundType.getStringValue().endsWith("border")) {
                    
                    
                    return true;
                }
            }
            */
            ScaledUnit background  = (ScaledUnit) style.get("background");
            boolean isCN1Gradient = background != null && background.isCN1Gradient();
            Border b = createBorder(style);
            if (b.canBeAchievedWithRoundRectBorder(style) || b.canBeAchievedWithUnderlineBorder(style) || b.canBeAchievedWithCSSBorder(style)) {
                // If we can do this with a roundrect border
                // then we don't need background image
                return false;
            }
            LexicalUnit backgroundType = style.get("cn1-background-type");
            if (usesRoundBorder(style)) {
                return false;
            }
            
            if (b.hasBorderRadius() || (b.hasGradient() && !isCN1Gradient) || b.hasBoxShadow() || b.hasUnequalBorders() || !b.isStyleNativelySupported() || usesPointUnitsInBorder(style)) {
                // We might need to generate a background image
                // We first need to determine if this can be done with a 9-piece border
                // or if we'll need to stretch it.
                // Heuristics:
                // If the width or height is specified in percent
                // then this looks like a case for a generated image.
                LexicalUnit width = style.get("width");
                LexicalUnit height = style.get("height");
                if (width != null && width.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
                    return true;
                }
                if (height != null && height.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
                    return true;
                }
                
                if (backgroundType != null) {
                    
                    if ( backgroundType.getStringValue().startsWith("cn1-image") && !backgroundType.getStringValue().endsWith("border")) {


                        return true;
                    }
                }
                
                if (isGradient(background) && !requiresImageBorder(style)) {
                    return true;
                }
            }
            
            return false;
            
        }
        
        public boolean usesPointUnitsInBorder(Map<String,LexicalUnit> styles, String side) {
            ScaledUnit topWidth = (ScaledUnit)styles.get("border-"+side+"-width");
            if (topWidth == null) {
                return false;
            }
            return topWidth.getLexicalUnitType() == LexicalUnit.SAC_POINT;
        }
        
        
        public boolean usesPointUnitsInBorder(Map<String,LexicalUnit> styles) {
            for (String side : new String[]{"top", "right", "bottom", "left"}) {
                if (usesPointUnitsInBorder(styles, side)) {
                    return true;
                }
            }
            return false;
        }
        
        public boolean requiresImageBorder(Map<String,LexicalUnit> style) {
            ScaledUnit background = (ScaledUnit)style.get("background");
            boolean isCN1Gradient = background != null && background.isCN1Gradient();
            LexicalUnit backgroundType = style.get("cn1-background-type");
            if (backgroundType != null && "cn1-image-border".equals(backgroundType.getStringValue())) {
                return true;
            } else if (backgroundType != null && backgroundType.getStringValue().startsWith("cn1-image")) {
                return false;
            } else if (usesRoundBorder(style)) {
                
                return false;
            }
            
            if (!isNone(style.get("cn1-9patch"))) {
                return true;
            }
            
            Border b = this.createBorder(style);
            if (b.canBeAchievedWithRoundRectBorder(style) || b.canBeAchievedWithUnderlineBorder(style) || b.canBeAchievedWithCSSBorder(style)) {
                // If we can do it with a RoundRectBorder, then we don't need to generate an imageborder
                return false;
            }
            
            if (b.hasBorderRadius() || (b.hasGradient() && !isCN1Gradient) || b.hasBoxShadow() || b.hasUnequalBorders() || !b.isStyleNativelySupported() || usesPointUnitsInBorder(style)) {
                LexicalUnit width = style.get("width");
                LexicalUnit height = style.get("height");
                
                if (width != null && width.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
                    return false;
                }
                if (height != null && height.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
                    return false;
                }
                if (isGradient(background) && isNone(style.get("border")) && !b.hasBorderRadius() && !b.hasBoxShadow() && !b.hasUnequalBorders() && !usesPointUnitsInBorder(style)) {
                    // This is just a gradient... it should be rendered just as an image background
                    return false;
                }
                return true;
            }
            return false;
        }
        
        public boolean hasBackgroundImage(Map<String,LexicalUnit> style) {
            LexicalUnit bgImage = style.get("background-image");
            return bgImage != null && bgImage.getLexicalUnitType() == LexicalUnit.SAC_URI;
        }
        
        
        
        public Byte getThemeBgType(Map<String,LexicalUnit> style) {
            LexicalUnit value = style.get("cn1-background-type");
            ScaledUnit background = (ScaledUnit)style.get("background");
            boolean isCN1Gradient = background != null && background.isCN1Gradient();
            if (value == null) {
                // Not explicitly specified so we must use some heuristics here
                if (!requiresImageBorder(style) && !requiresBackgroundImageGeneration(style) && isCN1Gradient) {
                    return (byte)background.getCN1Gradient().type;
                }
                if (!requiresBackgroundImageGeneration(style) &&  hasBackgroundImage(style)) {    
                    LexicalUnit repeat = style.get("background-repeat");
                    if (repeat != null) {
                        switch (repeat.getStringValue()) {
                            case "repeat" :
                                return Style.BACKGROUND_IMAGE_TILE_BOTH;
                            case "repeat-x" :
                                return Style.BACKGROUND_IMAGE_TILE_HORIZONTAL;
                            case "repeat-y" :
                                return Style.BACKGROUND_IMAGE_TILE_VERTICAL;
                            case "no-repeat" : 
                            default : {
                                LexicalUnit bgSize = style.get("background-size");
                                if (bgSize != null) {
                                    switch (bgSize.getLexicalUnitType()) {
                                        case LexicalUnit.SAC_PERCENTAGE: {
                                            ScaledUnit width = (ScaledUnit)bgSize;
                                            ScaledUnit height = (ScaledUnit)bgSize.getNextLexicalUnit();
                                            if (width.getNumericValue() > 99 && (height == null || height.getNumericValue() > 99 || "auto".equals(height.getStringValue()))) {
                                                // This is clearly asking us to stretch the 
                                                // image
                                                return Style.BACKGROUND_IMAGE_SCALED;
                                            }
                                            break;
                                        }
                                        
                                        case LexicalUnit.SAC_IDENT :
                                            switch (bgSize.getStringValue()) {
                                                case "cover" :
                                                    return Style.BACKGROUND_IMAGE_SCALED_FILL;
                                                case "contains" :
                                                    return Style.BACKGROUND_IMAGE_SCALED_FIT;
                                            }
                                            
                                        break;
                                            
                                    }
                                }
                                
                                LexicalUnit bgPosition1 = style.get("background-position");
                                
                                if (bgPosition1 != null) {
                                    LexicalUnit bgPosition2 = bgPosition1.getNextLexicalUnit();
                                    
                                    String val1 = bgPosition1.getStringValue();
                                    String val2 = bgPosition2 == null ? "auto" : bgPosition2.getStringValue();
                                    
                                    switch (val1) {
                                        case "left" :
                                            switch (val2) {
                                                case "top" :
                                                    return Style.BACKGROUND_IMAGE_ALIGNED_TOP_LEFT;
                                                
                                                case "bottom" :
                                                    return Style.BACKGROUND_IMAGE_ALIGNED_BOTTOM_LEFT;
                                                default:
                                                    return Style.BACKGROUND_IMAGE_ALIGNED_LEFT;
                                            }
                                        
                                        
                                        case "right" : 
                                            switch (val2) {
                                                case "top" :
                                                    return Style.BACKGROUND_IMAGE_ALIGNED_TOP_RIGHT;
                                                case "bottom" :
                                                    return Style.BACKGROUND_IMAGE_ALIGNED_BOTTOM_RIGHT;
                                                default :
                                                    return Style.BACKGROUND_IMAGE_ALIGNED_RIGHT;
                                            }
                                        
                                        default :
                                            switch (val2) {
                                                case "top" :
                                                    return Style.BACKGROUND_IMAGE_ALIGNED_TOP;
                                                case "bottom" :
                                                    return Style.BACKGROUND_IMAGE_ALIGNED_BOTTOM;
                                                default:
                                                    return Style.BACKGROUND_IMAGE_ALIGNED_CENTER;
                                            }
                                    }
                                }
                                
                                
                            }
                                
                                    
                        }
                    }  else {
                        return Style.BACKGROUND_IMAGE_TILE_BOTH;
                    }
                } else if (requiresBackgroundImageGeneration(style)) {
                    LexicalUnit bgSize = style.get("background-size");
                    if (bgSize != null) {
                        switch (bgSize.getLexicalUnitType()) {
                            case LexicalUnit.SAC_PERCENTAGE: {
                                ScaledUnit width = (ScaledUnit)bgSize;
                                ScaledUnit height = (ScaledUnit)bgSize.getNextLexicalUnit();
                                if (width.getNumericValue() > 99 && (height == null || height.getNumericValue() > 99 || "auto".equals(height.getStringValue()))) {
                                    // This is clearly asking us to stretch the 
                                    // image
                                    return Style.BACKGROUND_IMAGE_SCALED;
                                }
                                break;
                            }

                            case LexicalUnit.SAC_IDENT :
                                switch (bgSize.getStringValue()) {
                                    case "cover" :
                                        return Style.BACKGROUND_IMAGE_SCALED_FILL;
                                    case "contains" :
                                        return Style.BACKGROUND_IMAGE_SCALED_FIT;
                                }

                            break;

                        }
                    } else {
                        return Style.BACKGROUND_IMAGE_SCALED;
                    }
                } 
                return null;
                
            }
            
            switch (value.getStringValue()) {
                case "cn1-background-gradient-linear-horizontal":
                    return Style.BACKGROUND_GRADIENT_LINEAR_HORIZONTAL;
                case "cn1-background-gradient-linear-vertical":
                    return Style.BACKGROUND_GRADIENT_LINEAR_VERTICAL;
                case "cn1-image-scaled":
                    return Style.BACKGROUND_IMAGE_SCALED;
                case "cn1-image-scaled-fill":
                    return Style.BACKGROUND_IMAGE_SCALED_FILL;
                case "cn1-image-scaled-fit":
                    return Style.BACKGROUND_IMAGE_SCALED_FIT;
                case "cn1-image-tile-both" :
                    return Style.BACKGROUND_IMAGE_TILE_BOTH;
                case "cn1-image-tile-valign-left" :
                    return Style.BACKGROUND_IMAGE_TILE_VERTICAL_ALIGN_LEFT;
                case "cn1-image-tile-valign-center" :
                    return Style.BACKGROUND_IMAGE_TILE_VERTICAL_ALIGN_CENTER;
                case "cn1-image-tile-valign-right" :
                    return Style.BACKGROUND_IMAGE_TILE_VERTICAL_ALIGN_RIGHT;
                case "cn1-image-tile-halign-top" :
                    return Style.BACKGROUND_IMAGE_TILE_HORIZONTAL_ALIGN_TOP;
                case "cn1-image-tile-halign-center" :
                    return Style.BACKGROUND_IMAGE_TILE_HORIZONTAL_ALIGN_CENTER;
                case "cn1-image-tile-halign-bottom" :
                    return Style.BACKGROUND_IMAGE_TILE_HORIZONTAL_ALIGN_BOTTOM;
                case "cn1-image-align-top":
                    return Style.BACKGROUND_IMAGE_ALIGNED_TOP;
                case "cn1-image-align-bottom" :
                    return Style.BACKGROUND_IMAGE_ALIGNED_BOTTOM;
                case "cn1-image-align-right" :
                    return Style.BACKGROUND_IMAGE_ALIGNED_RIGHT;
                case "cn1-image-align-left" :
                    return Style.BACKGROUND_IMAGE_ALIGNED_LEFT;
                case "cn1-image-align-center" :
                    return Style.BACKGROUND_IMAGE_ALIGNED_CENTER;
                case "cn1-image-align-top-left" :
                    return Style.BACKGROUND_IMAGE_ALIGNED_TOP_LEFT;
                case "cn1-image-align-top-right" :
                    return Style.BACKGROUND_IMAGE_ALIGNED_TOP_RIGHT;
                case "cn1-image-align-bottom-left" :
                    return Style.BACKGROUND_IMAGE_ALIGNED_BOTTOM_LEFT;
                case "cn1-image-align-bottom-right" :
                    return Style.BACKGROUND_IMAGE_ALIGNED_BOTTOM_RIGHT;
                case "cn1-image-border":
                case "cn1-round-border":
                case "cn1-pill-border":
                case "cn1-none" :
                case "none":
                    return Style.BACKGROUND_NONE;
                default:
                    throw new RuntimeException("Unsupported bg type "+value);
            }
        }
        public String getThemePadding(Map<String,LexicalUnit> style) {
            if (!style.containsKey("padding-left") && !style.containsKey("padding-top") && !style.containsKey("padding-bottom") && !style.containsKey("padding-right")) {
                return null;
            }
            Insets i = getInsets("padding", style);
            String out = i.top + ","+i.bottom+","+i.left+","+i.right;
            return out;
        }
        
        public byte[] getThemePaddingUnit(Map<String,LexicalUnit> style) {
            if (!style.containsKey("padding-left") && !style.containsKey("padding-top") && !style.containsKey("padding-bottom") && !style.containsKey("padding-right")) {
                return null;
            }
            Insets i = getInsets("padding", style);
            return new byte[]{i.topUnit, i.leftUnit, i.bottomUnit, i.rightUnit};
        }
        
        public String getThemeMargin(Map<String,LexicalUnit> style) {
            if (!style.containsKey("margin-left") && !style.containsKey("margin-top") && !style.containsKey("margin-bottom") && !style.containsKey("margin-right")) {
                return null;
            }
            Insets i = getInsets("margin", style);
            return i.top + ","+i.bottom+","+i.left+","+i.right;
        }

        public int getThemeElevation(Map<String, LexicalUnit> style) {
            if (style.containsKey("elevation")) {
                return ((ScaledUnit)style.get("elevation")).getIntegerValue();
            }
            return 0;
        }

        public float getThemeIconGap(Map<String, LexicalUnit> style) {
            if (style.containsKey("icon-gap")) {
                return ((ScaledUnit)style.get("icon-gap")).getFloatValue();
            }
            return -1;
        }

        public float getThemeLetterSpacing(Map<String, LexicalUnit> style) {
            if (style.containsKey("letter-spacing")) {
                return ((ScaledUnit)style.get("letter-spacing")).getFloatValue();
            }
            return 0;
        }

        public byte getThemeIconGapUnit(Map<String, LexicalUnit> style) {
            if (style.containsKey("icon-gap")) {
                FloatValue value = getFloatValue(style.get("icon-gap"));
                return value.unit;
            }
            return -1;
        }

        public boolean getThemeSurface(Map<String, LexicalUnit> style) {
            if (style.containsKey("surface")) {
                ScaledUnit su = (ScaledUnit)style.get("surface");
                if ("true".equalsIgnoreCase(su.getStringValue())) return true;
                if (su.getIntegerValue() != 0) return true;
            }
            return false;
        }
        
        public byte[] getThemeMarginUnit(Map<String,LexicalUnit> style) {
            if (!style.containsKey("margin-left") && !style.containsKey("margin-top") && !style.containsKey("margin-bottom") && !style.containsKey("margin-right")) {
                return null;
            }
            Insets i = getInsets("margin", style);
            return new byte[]{i.topUnit, i.leftUnit, i.bottomUnit, i.rightUnit};
        }
        
        public Integer getThemeAlignment(Map<String,LexicalUnit> style) {
            LexicalUnit value = style.get("text-align");
            if (value == null) {
                return null;
            }
            
            switch (value.getLexicalUnitType()) {
                case LexicalUnit.SAC_IDENT:
                    switch (value.getStringValue()) {
                        case "center" :
                            return Component.CENTER;
                        case "left" :
                            return Component.LEFT;
                        case "right":
                            return Component.RIGHT;
                        default :
                            throw new RuntimeException("Unsupported alignment "+value);
                            
                    }
                
                default:
                    throw new RuntimeException("Unsupported lexical unit type for text-align "+value.getLexicalUnitType());
            }
            
            
        }
        
        FontFace findFontFace(String family) {
            for (FontFace f : fontFaces) {
                if (f.fontFamily != null && family.equals(f.fontFamily.getStringValue())) {
                    return f;
                }
            }
            return null;
        }
        
        private static final int TTF_SIZE_TYPE_PIXELS=-1;
        private static final int TTF_SIZE_TYPE_SMALL=0;
        private static final int TTF_SIZE_TYPE_MEDIUM=1;
        private static final int TTF_SIZE_TYPE_LARGE=2;
        private static final int TTF_SIZE_TYPE_MM=3;
        private static final int TTF_SIZE_TYPE_REM=5;
        private static final int TTF_SIZE_TYPE_VW=6;
        private static final int TTF_SIZE_TYPE_VH=7;
        private static final int TTF_SIZE_TYPE_VMIN=8;
        private static final int TTF_SIZE_TYPE_VMAX=9;
        
        public com.codename1.ui.Font getThemeFont(Map<String,LexicalUnit> styles) {
            LexicalUnit fontFamily = styles.get("font-family");
            ScaledUnit fontSize = (ScaledUnit)styles.get("font-size");
            LexicalUnit fontStyle = styles.get("font-style");
            LexicalUnit fontWeight = styles.get("font-weight");
            
            File ttfFontFile = null;
            String ttfFontName = "native:MainRegular";
            int ttfSizeType = TTF_SIZE_TYPE_MEDIUM;
            float ttfSize = 0;
            int sysFace = Font.FACE_SYSTEM;
            int sysStyle = Font.STYLE_PLAIN;
            int sysSize = Font.SIZE_MEDIUM;
            
            
            if (fontFamily == null && fontSize == null && fontStyle == null && fontWeight == null) {
                return null;
            }
            
            int iFontFace = Font.FACE_SYSTEM;
            int iFontStyle = Font.STYLE_PLAIN;
            int iFontSizeType = Font.SIZE_MEDIUM;
            
            EditorTTFFont ttfFont = null;
            
            loop : while (fontSize != null) {
                outer: switch (fontSize.getLexicalUnitType()) {
                    case LexicalUnit.SAC_IDENT: {
                        switch (fontSize.getStringValue().toLowerCase()) {
                            case "small":
                            case "x-small":
                            case "xx-small":
                                iFontSizeType = Font.SIZE_SMALL;
                                ttfSizeType = TTF_SIZE_TYPE_SMALL;
                                sysSize = Font.SIZE_SMALL;
                                break outer;
                            case "large":
                            case "x-large":
                            case "xx-large":
                                iFontSizeType = Font.SIZE_LARGE;
                                ttfSizeType = TTF_SIZE_TYPE_LARGE;
                                sysSize = Font.SIZE_LARGE;
                                break outer;
                            case "medium":
                                // Without this case `medium` fell through to the pixel branch
                                // and stored a zero-size font.
                                iFontSizeType = Font.SIZE_MEDIUM;
                                ttfSizeType = TTF_SIZE_TYPE_MEDIUM;
                                sysSize = Font.SIZE_MEDIUM;
                                break outer;
                                
                        }
                    }
                    case LexicalUnit.SAC_PIXEL:
                        ttfSizeType = TTF_SIZE_TYPE_PIXELS;
                        ttfSize = fontSize.getIntegerValue();
                        if (ttfSize == 0) {
                            ttfSize = fontSize.getFloatValue();
                        }
                        break;
                        
                    case LexicalUnit.SAC_POINT:
                        ttfSizeType = TTF_SIZE_TYPE_MM;
                        ttfSize = (float)fontSize.getNumericValue() / 72f * 25.4f;
                        break;
                    case LexicalUnit.SAC_MILLIMETER:
                        ttfSizeType = TTF_SIZE_TYPE_MM;
                        ttfSize = (float)fontSize.getNumericValue();
                        break;
                        
                    case LexicalUnit.SAC_CENTIMETER:
                        ttfSizeType = TTF_SIZE_TYPE_MM;
                        ttfSize = (float)fontSize.getNumericValue() * 10;
                        break;
                    case LexicalUnit.SAC_INCH:
                        ttfSizeType = TTF_SIZE_TYPE_MM;
                        ttfSize = (float)fontSize.getNumericValue() * 25.4f;
                        break; 
                        
                    case LexicalUnit.SAC_PERCENTAGE:
                        
                        if (ttfSizeType == TTF_SIZE_TYPE_PIXELS) {
                            ttfSize = ttfSize * (float)fontSize.getNumericValue() / 100f;
                        } else if (ttfSizeType == TTF_SIZE_TYPE_MM) {
                            ttfSize = ttfSize * (float)fontSize.getNumericValue() / 100f;
                        } else if (ttfSizeType == TTF_SIZE_TYPE_MEDIUM) {
                            ttfSizeType = TTF_SIZE_TYPE_MM;
                            ttfSize = 3f * (float)fontSize.getNumericValue() / 100f;
                        } else if (ttfSizeType == TTF_SIZE_TYPE_SMALL) {
                            ttfSizeType = TTF_SIZE_TYPE_MM;
                            ttfSize = 2f * (float)fontSize.getNumericValue() / 100f;
                        } else if (ttfSizeType == TTF_SIZE_TYPE_LARGE) {
                            ttfSizeType = TTF_SIZE_TYPE_MM;
                            ttfSize = 4f * (float)fontSize.getNumericValue() / 100f;
                        }
                        break;
                    default:
                        String unitText = null;
                        try {
                            unitText = fontSize.getDimensionUnitText();

                        } catch (Exception ex) {
                            System.err.println("Warning: No dimension unit supplied for fontSize "+fontSize);
                            ex.printStackTrace();
                        }
                        if (unitText != null) {
                            if ("rem".equals(unitText)) {
                                ttfSizeType = TTF_SIZE_TYPE_REM;
                                ttfSize = (float) fontSize.getNumericValue();
                            } else if ("vw".equals(unitText)) {
                                ttfSizeType = TTF_SIZE_TYPE_VW;
                                ttfSize = (float) fontSize.getNumericValue();

                            } else if ("vh".equals(unitText)) {
                                ttfSizeType = TTF_SIZE_TYPE_VH;
                                ttfSize = (float) fontSize.getNumericValue();

                            } else if ("vmin".equals(unitText)) {
                                ttfSizeType = TTF_SIZE_TYPE_VMIN;
                                ttfSize = (float) fontSize.getNumericValue();

                            } else if ("vmax".equals(unitText)) {
                                ttfSizeType = TTF_SIZE_TYPE_VMAX;
                                ttfSize = (float) fontSize.getNumericValue();

                            }
                        }
                        
                        
                }
                fontSize = (ScaledUnit)fontSize.getNextLexicalUnit();
            }
            //fontSize = styles.get("font-size");
            loop : while (fontStyle != null) {
                switch (fontStyle.getStringValue()) {
                    case "normal" :
                        iFontStyle = Font.STYLE_PLAIN;
                        sysStyle = Font.STYLE_PLAIN;
                        break loop;
                    case "italic" :
                    case "oblique" :
                        iFontStyle = Font.STYLE_ITALIC;
                        sysStyle = Font.STYLE_ITALIC;
                        ttfFontName = "native:ItalicRegular";
                        break loop;
                        
                }
                fontStyle = fontStyle.getNextLexicalUnit();
            }
            
            loop : while (fontWeight != null) {
                switch (fontWeight.getStringValue()) {
                    case "bold" :
                        iFontStyle = Font.STYLE_BOLD;
                        sysStyle = sysStyle | Font.STYLE_BOLD;
                        if ((sysStyle & Font.STYLE_ITALIC) != 0) {
                            ttfFontName = "native:ItalicBold";
                        } else {
                            ttfFontName = "native:MainBold";
                        }
                        break loop;
                        
                }
                fontWeight = fontWeight.getNextLexicalUnit();
            }
            
            loop : while (fontFamily != null) {
                if (fontFamily.getStringValue() != null) {
                    
                    
                    switch (fontFamily.getStringValue().toLowerCase()) {
                        case "sans-serif" :
                        case "serif" :
                        case "times" :
                        case "courier" :
                        case "arial" :
                        case "cursive" :
                        case "fantasy" :
                        // The platform's own UI font: a generic family, as in the runtime compiler.
                        case "system-ui" :
                            iFontFace = Font.FACE_SYSTEM;
                            break loop;
                        case "monospace" :
                            iFontFace = Font.FACE_MONOSPACE;
                            break loop;
                        default : {
                            
                            FontFace face = findFontFace(fontFamily.getStringValue());
                            if (face != null) {
                                ttfFontFile = face.getFontFile();
                                
                            } else {
                                
                                if(fontFamily.getStringValue().startsWith("native:")) {
                                    ttfFontName = fontFamily.getStringValue();
                                    
                                }
                            }
                        }   
                            
                    }
                }
                fontFamily = fontFamily.getNextLexicalUnit();
            }
            if (iFontFace == Font.FACE_MONOSPACE) {
                return Font.createSystemFont(iFontFace, iFontStyle, sysSize);
            } else {
                if (ttfFontFile != null) {
                    return new EditorTTFFont(ttfFontFile, ttfSizeType, ttfSize, Font.createSystemFont(sysFace, sysStyle, sysSize));
                } else {
                    return new EditorTTFFont(ttfFontName, ttfSizeType, ttfSize, Font.createSystemFont(sysFace, sysStyle, sysSize));
                }
            }
            
            
        }
        
        
        
        public int mm2px(float mm) {
            int out = (int)Math.ceil(mm / 25.4f * 72f);
            if (out == 0 && mm > 0) {
                out = 1;
            } else if (out == 0 && mm < 0) {
                out = -1;
            }
            return out;
        }
        
        public float mm2in(float mm) {
            return mm / 25.4f;
        }
        
        public float in2mm(float inches) {
            return inches * 25.4f;
        }
        
        public float px2mm(int px) {
            return px / 72f * 25.4f;
        }
        
        public float pt2mm(float pt) {
            return pt / 72f * 25.4f;
        }
        
        public int in2px(float inches) {
            int out =  (int)Math.round(inches * 72);
            if (out == 0 && inches > 0) {
                out = 1;
            } else if (out == 0 && inches < 0) {
                out = -1;
            }
            return out;
        }
        
        
        /// The opacity a style is stored with. A rule that gets a generated
        /// image stores none, and none is painted into the image either:
        /// that is how such a rule has always come out, the page its image
        /// was captured from having been given every property but this one.
        public String getThemeOpacity(Map<String,LexicalUnit> styles) {
            if (styles.get("opacity") != null && !requiresImageBorder(styles) && !requiresBackgroundImageGeneration(styles)) {
                double opacity = ((ScaledUnit)styles.get("opacity")).getNumericValue();
                return ""+(int)(opacity * 255.0);
            }
            return null;
        }

        public Integer getThemeFgAlpha(Map<String,LexicalUnit> styles) {
            LexicalUnit fgColor = styles.get("color");
            if (fgColor == null) {
                return null;
            }
            while (fgColor != null) {
                if ("transparent".equals(fgColor.getStringValue())) {
                    return 0;
                }
                if ("rgb".equals(fgColor.getFunctionName()) || "cn1rgb".equals(fgColor.getFunctionName())) {
                    return null;
                } if ("rgba".equals(fgColor.getFunctionName()) || "cn1rgba".equals(fgColor.getFunctionName())) {
                    ScaledUnit r = (ScaledUnit)fgColor.getParameters();
                    ScaledUnit g = r.getNextNumericUnit();
                    ScaledUnit b = g.getNextNumericUnit();
                    ScaledUnit a = b.getNextNumericUnit();

                    return (int)(a.getNumericValue()*255.0);
                } else {
                    return null;
                }
                //bgColor = bgColor.getNextLexicalUnit();
            }
            return null;
        }

        public String getThemeTransparency(Map<String,LexicalUnit> styles) {
            
            ScaledUnit background = (ScaledUnit)styles.get("background");
            if (!requiresBackgroundImageGeneration(styles) && !requiresImageBorder(styles) && background != null && background.isCN1Gradient()) {
                return String.valueOf(background.getCN1Gradient().getBgTransparency());
            }
            
            LexicalUnit cn1BgType = styles.get("cn1-background-type");
            if (cn1BgType != null && "none".equals(cn1BgType.getStringValue()) && !styles.containsKey("background-color")) {
                return "0";
            }
            
            if (requiresImageBorder(styles)) {
                // If there is an image border, we don't want background color messing things up
                return "0";
            }
            
        LexicalUnit bgColor = styles.get("background-color");
        if (bgColor == null) {
            return null;
        }
        while (bgColor != null) {
            if ("transparent".equals(bgColor.getStringValue())) {
                return "0";
            }
            if ("rgb".equals(bgColor.getFunctionName()) || "cn1rgb".equals(bgColor.getFunctionName())) {
                return "255";
            } if ("rgba".equals(bgColor.getFunctionName()) || "cn1rgba".equals(bgColor.getFunctionName())) {
                ScaledUnit r = (ScaledUnit)bgColor.getParameters();
                ScaledUnit g = r.getNextNumericUnit();
                ScaledUnit b = g.getNextNumericUnit();
                ScaledUnit a = b.getNextNumericUnit();
                
                return String.valueOf((int)(a.getNumericValue()*255.0));
            } else {
                return "255";
            }
            //bgColor = bgColor.getNextLexicalUnit();
        }
        
        return null;
    }
     
        private int getShadowSpreadPx(com.codename1.ui.plaf.Border b) {
            if (b instanceof RoundBorder) {
                return ((RoundBorder)b).getShadowSpread();
            }
            if (b instanceof RoundRectBorder) {
                return Display.getInstance().convertToPixels(((RoundRectBorder)b).getShadowSpread());
            }
            return 0;
        }
        
        private float calculateShadowRatio(com.codename1.ui.plaf.Border out, boolean spreadMM, float spreadMMVal, ScaledUnit value) {
            float val = (float)value.getNumericValue();
            if (out instanceof RoundRectBorder && spreadMM && spreadMMVal > 0) {
                // Convert lengths using the compiler's physical-unit scale, not the
                // headless Display's pixel conversion (which can return zero).
                if (value.getLexicalUnitType() == LexicalUnit.SAC_INTEGER
                        || value.getLexicalUnitType() == LexicalUnit.SAC_REAL) {
                    return val; // Explicit CN1 unitless properties are position ratios.
                }
                return 0.5f - shadowLengthMM(value) / (2f * spreadMMVal);
            }
            if (val == 0 || getShadowSpreadPx(out) == 0) {
                // leave alone
                if (val == 0) {
                    switch (value.getLexicalUnitType()) {
                        case LexicalUnit.SAC_REAL:
                        case LexicalUnit.SAC_INTEGER:
                            break;
                        default:
                            val += 0.5;
                    }
                }
            } else {
                switch (value.getLexicalUnitType()) {
                    case LexicalUnit.SAC_REAL:
                    case LexicalUnit.SAC_INTEGER:
                        //out.shadowX((int)val);
                        break;
                    case LexicalUnit.SAC_PIXEL: {
                        if (spreadMM) {
                            val = -px2mm((int)val) / spreadMMVal / 2;
                        } else {
                            val = -val / getShadowSpreadPx(out) / 2;
                        }
                        val += 0.5;
                        break;
                    }
                    case LexicalUnit.SAC_POINT: {
                        if (spreadMM) {
                            val = -pt2mm(val) / spreadMMVal / 2;
                        } else {
                            val = -val / getShadowSpreadPx(out) / 2;
                        }
                        val += 0.5;
                        break;

                    }   
                    case LexicalUnit.SAC_MILLIMETER: {

                        if (spreadMM) {
                            val = -val/spreadMMVal / 2;
                        } else {
                            val = -mm2px(val)/getShadowSpreadPx(out) / 2;
                        }
                        val += 0.5;
                        break;
                    }  
                    case LexicalUnit.SAC_CENTIMETER: {
                        if (spreadMM) {
                            val = -val/spreadMMVal*10f / 2;
                        } else {
                            val = -mm2px(val*10f)/getShadowSpreadPx(out) /2 ;
                        }
                        val += 0.5;
                        break;
                    }
                    case LexicalUnit.SAC_INCH:{
                        if (spreadMM) {
                            val = -in2mm(val)/spreadMMVal / 2;
                        } else {
                            val = -in2px(val)/getShadowSpreadPx(out) / 2;
                        }
                        val += 0.5;
                        break;
                    }
                    default:
                        System.err.println("In file "+baseURL);
                        System.err.println("Unsupported unit for cn1-box-shadow-h: "+value.getLexicalUnitType()+". Setting shadowX to 0");
                        val = 0;
                }
            }
            return val;
        }
        
        
        private com.codename1.ui.plaf.Border createRoundBorder(Map<String,LexicalUnit> styles) {
            // We create a round border
            LexicalUnit backgroundColor = styles.get("background-color");

            LexicalUnit borderColor = styles.get("border-top-color");
            ScaledUnit borderWidth = (ScaledUnit)styles.get("border-top-width");


            com.codename1.ui.plaf.RoundBorder out = RoundBorder.create();
            if (isPillPorder(styles)) {
                out.rectangle(true);
            } else {
                out.rectangle(false);
            }
            if (borderWidth != null) {
                switch (borderWidth.getLexicalUnitType()) {
                    case LexicalUnit.SAC_MILLIMETER:
                        out.stroke((float)borderWidth.getNumericValue(), true);
                        break;
                    case LexicalUnit.SAC_INTEGER:
                    case LexicalUnit.SAC_REAL:
                    case LexicalUnit.SAC_POINT:
                        out.stroke((float)borderWidth.getNumericValue() * 25.4f / 72f, true);
                        break;
                    case LexicalUnit.SAC_PIXEL:
                        out.stroke((int)borderWidth.getNumericValue(), false);
                        break;
                    case LexicalUnit.SAC_CENTIMETER:
                        out.stroke((float)borderWidth.getNumericValue() * 10, true);
                        break;
                    case LexicalUnit.SAC_INCH:
                        out.stroke((float)borderWidth.getNumericValue() * 25.4f, true);
                        break;
                    default:
                        System.err.println("In file "+baseURL);
                        System.err.println("Invalid border width unit " + borderWidth.getLexicalUnitType()+". Setting border width to 1");
                        out.stroke(1, false);

                }
            } else {
                out.stroke(1, false);
            }

            if (backgroundColor != null) {
                out.color(getColorInt(backgroundColor));
                Integer alpha = getColorAlphaInt(backgroundColor);
                if (alpha != null) {
                    out.opacity(alpha);
                } else {
                    out.opacity(255);
                }
            } else {
                out.opacity(0);
            }

            if (borderColor != null) {
                out.strokeColor(getColorInt(borderColor));
                Integer alpha = getColorAlphaInt(borderColor);
                if (alpha != null) {
                    out.strokeOpacity(alpha);
                } else {
                    out.strokeOpacity(255);
                }
            } else {
                out.strokeOpacity(0);
            }

            // Liquid Glass gradient rim: when a cn1-stroke-gradient end colour is
            // supplied the stroke is painted as a two-colour gradient from the
            // border-color to this colour, along cn1-stroke-gradient-angle
            // (degrees, 0 = top-to-bottom).
            LexicalUnit strokeGradientColor = styles.get("cn1-stroke-gradient");
            if (strokeGradientColor != null) {
                out.strokeColor2(getColorInt(strokeGradientColor));
                ScaledUnit strokeGradientAngle = (ScaledUnit) styles.get("cn1-stroke-gradient-angle");
                if (strokeGradientAngle != null) {
                    out.strokeGradientAngle((float) strokeGradientAngle.getNumericValue());
                }
            }

            /*

            apply(style, "cn1-box-shadow-inset", value);
                apply(style, "cn1-box-shadow-color", value);
                apply(style, "cn1-box-shadow-spread", value);
                apply(style, "cn1-box-shadow-blur", value);
                apply(style, "cn1-box-shadow-h", value);
                apply(style, "cn1-box-shadow-v", value);
            */


            ScaledUnit shadowSpread = (ScaledUnit)styles.get("cn1-box-shadow-spread");
            boolean spreadMM = false;
            float spreadMMVal = 0f;
            if (shadowSpread != null) {
                switch (shadowSpread.getLexicalUnitType()) {

                    case LexicalUnit.SAC_PIXEL:
                        out.shadowSpread((int)shadowSpread.getNumericValue());
                        break;
                    case LexicalUnit.SAC_MILLIMETER:
                        spreadMMVal = (float)Math.max(1, Math.round(shadowSpread.getNumericValue()));
                        spreadMM = true;
                        out.shadowSpread((int)spreadMMVal, true);
                        break;
                    case LexicalUnit.SAC_INCH:
                        spreadMMVal = (float)Math.max(1, Math.round(in2mm((float)shadowSpread.getNumericValue())));
                        spreadMM = true;
                        out.shadowSpread((int)spreadMMVal, true);
                        break;
                    case LexicalUnit.SAC_CENTIMETER:
                        spreadMMVal = (float)Math.max(1, Math.round(10*shadowSpread.getNumericValue()));
                        spreadMM = true;
                        out.shadowSpread((int)spreadMMVal, true);
                        break;
                    case LexicalUnit.SAC_POINT:
                        spreadMMVal = (float)Math.max(1, Math.round(pt2mm((float)shadowSpread.getNumericValue())));
                        spreadMM = true;
                        out.shadowSpread((int)spreadMMVal, true);
                        break;
                    default:
                        System.err.println("In file "+baseURL);
                        System.err.println("Unsupported unit for cn1-box-shadow-spread: "+shadowSpread.getLexicalUnitType()+". Setting shadow spread to 0");
                        out.shadowSpread(0);


                }
            }

            ScaledUnit shadowH = (ScaledUnit)styles.get("cn1-box-shadow-h");
            if (shadowH != null) {
                out.shadowX(calculateShadowRatio(out, spreadMM, spreadMMVal, shadowH));
            }
            ScaledUnit shadowV = (ScaledUnit)styles.get("cn1-box-shadow-v");
            if (shadowV != null) {
                out.shadowY(calculateShadowRatio(out, spreadMM, spreadMMVal, shadowV));
            }

            ScaledUnit boxShadowBlur = (ScaledUnit)styles.get("cn1-box-shadow-blur");
            if (boxShadowBlur != null) {
                out.shadowBlur(-calculateShadowRatio(out, spreadMM, spreadMMVal, boxShadowBlur));
            }

            LexicalUnit shadowColor = styles.get("cn1-box-shadow-color");
            if (shadowColor != null) {
                System.err.println("In file "+baseURL);
                System.err.println("Shadow color not supported for background type cn1-round-border.  Ignoring RGB Portion  Only using Alpha");
                Integer alpha = getColorAlphaInt(shadowColor);
                if (alpha != null) {
                    out.shadowOpacity(alpha);
                }

            }



            
            return out;
        }
        
        private ScaledUnit getBorderRadius(Map<String,LexicalUnit> styles, String corner) {
            return (ScaledUnit)styles.get("cn1-border-"+corner+"-radius-x");
        }
        
        
        
        private ScaledUnit getBorderRadius(Map<String,LexicalUnit> styles) {
            String prefix = "cn1-border";
            String[] corners = new String[]{"top-left", "top-right", "bottom-left", "bottom-right"};
            String[] xy = new String[]{"x", "y"};
            
            String[] radiusAtts = new String[8];
            int i =0;
            for (String axis : xy) {
                for (String corner : corners) {
                    radiusAtts[i++] = prefix+"-"+corner+"-radius-"+axis;
                }
            }
            
            
            for (String cornerStyle : radiusAtts) {
                ScaledUnit u = (ScaledUnit)styles.get(cornerStyle);
                
                if (u != null && u.getPixelValue() != 0) {
                    return u;
                }
            }
            return null;
        }
        
        private com.codename1.ui.plaf.Border createUnderlineBorder(Map<String,LexicalUnit> styles) {
            LexicalUnit borderColor = styles.get("border-bottom-color");
            ScaledUnit borderWidth = (ScaledUnit)styles.get("border-bottom-width");
            float borderWidthF=-1;
            int borderWidthI=-1;
            if (borderWidth != null) {
                switch (borderWidth.getLexicalUnitType()) {
                    case LexicalUnit.SAC_MILLIMETER:
                        borderWidthF = (float)borderWidth.getNumericValue();
                        break;
                    case LexicalUnit.SAC_INTEGER:
                    case LexicalUnit.SAC_REAL:
                    case LexicalUnit.SAC_POINT:
                        borderWidthF = (float)borderWidth.getNumericValue() * 25.4f / 72f;
                        break;
                    case LexicalUnit.SAC_PIXEL:
                        borderWidthI = (int)borderWidth.getNumericValue();
                        break;
                    case LexicalUnit.SAC_CENTIMETER:
                        borderWidthF = (float)borderWidth.getNumericValue() * 10;
                        break;
                    case LexicalUnit.SAC_INCH:
                        borderWidthF = (float)borderWidth.getNumericValue() * 25.4f;
                        break;
                    default:
                        borderWidthI = 1;

                }
                
            } else {
                borderWidthI = 1;
            }
            if (borderColor != null) {
                int borderColorI = getColorInt(borderColor);
                if (borderWidthI > 0) {
                    return com.codename1.ui.plaf.Border.createUnderlineBorder(borderWidthI, borderColorI);
                } else {
                    return com.codename1.ui.plaf.Border.createUnderlineBorder(borderWidthF, borderColorI);
                }
            } else {
                if (borderWidthI > 0) {
                    return com.codename1.ui.plaf.Border.createUnderlineBorder(borderWidthI);
                } else {
                    return com.codename1.ui.plaf.Border.createUnderlineBorder(borderWidthF);
                }
            }
        }
        
        
        
        private com.codename1.ui.plaf.Border createCSSBorder(Map<String,LexicalUnit> styles) {
            CSSBorder out = new CSSBorder(res);
            ScaledUnit topLeftRadius = getBorderRadius(styles, "top-left");
            ScaledUnit topRightRadius = getBorderRadius(styles, "top-right");
            ScaledUnit bottomLeftRadius = getBorderRadius(styles, "bottom-left");
            ScaledUnit bottomRightRadius = getBorderRadius(styles, "bottom-right");
            StringBuilder radiusString = new StringBuilder();
            if (topLeftRadius != null) {
                radiusString.append(str(topLeftRadius, "0")).append(" ")
                        .append(str(topRightRadius, "0")).append(" ")
                        .append(str(bottomRightRadius, "0")).append(" ")
                        .append(str(bottomLeftRadius, "0"));
                out.borderRadius(radiusString.toString());
            }
            String[] borderColors = new String[]{
                "border-top-color",
                "border-right-color",
                "border-bottom-color",
                "border-left-color",
            };
            StringBuilder colorString = new StringBuilder();
            for (String colorKey : borderColors) {
                LexicalUnit borderColor = styles.get(colorKey);
                if (borderColor != null) {
                    colorString.append(getARGBHexString(borderColor)).append(" ");
                } else {
                    colorString.append("transparent ");
                }
                
            }
            
            if (colorString.length() > 0) {
                String str = colorString.toString().trim();
                if (str.length() > 0) {
                    out.borderColor(str);
                }
            }
            String[] borderWidths = new String[]{
                "border-top-width",
                "border-right-width",
                "border-bottom-width",
                "border-left-width",
            };
            StringBuilder widthString = new StringBuilder();
            for (String widthKey: borderWidths) {
                LexicalUnit borderWidth = styles.get(widthKey);
                widthString.append(str(borderWidth, "0")).append(" ");
                
            }
            
            if (widthString.length() > 0) {
                String str = widthString.toString().trim();
                if (str.length() > 0) {
                    out.borderWidth(str);
                }
            }
            String[] borderStyles = new String[]{
                "border-top-style",
                "border-right-style",
                "border-bottom-style",
                "border-left-style",
            };
            LexicalUnit borderStyle = styles.get("border-top-style");
            StringBuilder styleString = new StringBuilder();
            for (String styleKey : borderStyles) {
                borderStyle = styles.get(styleKey);
                if (borderStyle != null) {
                    styleString.append(borderStyle.getStringValue()).append(" ");
                } else {
                    styleString.append("none").append(" ");
                }
                
            }
            
            if (styleString.length() > 0) {
                String str = styleString.toString().trim();
                if (str.length() > 0) {
                    out.borderStyle(str);
                }
            }
            
            LexicalUnit bgColor = styles.get("background-color");
            if (bgColor != null) {
                out.backgroundColor(getARGBHexString(bgColor));
            }
            
            ScaledUnit borderImage = (ScaledUnit)styles.get("border-image");
            
            if (!isNone(borderImage)) {
                Image img = getBorderImage(styles);
                ScaledUnit sliceUnit = (ScaledUnit)styles.get("border-image-slice");
                List<Double> slices = new ArrayList<>();
                while (!isNone(sliceUnit)) {
                    
                    
                    if (sliceUnit.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
                        slices.add(sliceUnit.getNumericValue() / 100.0);
                    } else {
                        
                    }
                    sliceUnit = (ScaledUnit)sliceUnit.getNextLexicalUnit();
                    
                }
                
                if (slices.isEmpty()) {
                    slices.add(0.4);
                }
                double[] slicesArr = new double[slices.size()];
                for (int i=0; i<slices.size(); i++) {
                    slicesArr[i] = slices.get(i).doubleValue();
                }
                out.borderImageWithName(img.getImageName(), slicesArr);
                
            }
            
            return out;
                
        }
        
        private com.codename1.ui.plaf.Border createRoundRectBorder(Map<String,LexicalUnit> styles) {
            // We create a round border
            //LexicalUnit backgroundColor = styles.get("background-color");

            LexicalUnit borderColor = styles.get("border-top-color");
            ScaledUnit borderWidth = (ScaledUnit)styles.get("border-top-width");


            com.codename1.ui.plaf.RoundRectBorder out = RoundRectBorder.create();

            // A stylesheet expects border-radius to round the corners of the box it already
            // asked for, not to grow that box. Without this the default RoundRectBorder
            // sizing reserves twice the radius, so "border-radius: 3mm" on a button turns
            // into a 6mm tall button no matter what padding and font-size say.
            out.cssBoxModel(true);

            ScaledUnit radius = getBorderRadius(styles);
            if (radius != null) {
                out.cornerRadius(radius.getMMValue());
            } else {
                out.cornerRadius(0);
            }
            
            ScaledUnit topLeftRadius = getBorderRadius(styles, "top-left");
            ScaledUnit topRightRadius = getBorderRadius(styles, "top-right");
            ScaledUnit bottomLeftRadius = getBorderRadius(styles, "bottom-left");
            ScaledUnit bottomRightRadius = getBorderRadius(styles, "bottom-right");
            
            
            //if (!isZero(bottomLeftRadius) && !isZero(bottomRightRadius) && isZero(topLeftRadius) && isZero(topRightRadius)) {
            //    out.bottomOnlyMode(true);
            //} else if (isZero(bottomLeftRadius) && isZero(bottomRightRadius) && !isZero(topLeftRadius) && !isZero(topRightRadius)) {
            //    out.topOnlyMode(true);
            //}
            out.topLeftMode(!isZero(topLeftRadius));
            out.topRightMode(!isZero(topRightRadius));
            out.bottomRightMode(!isZero(bottomRightRadius));
            out.bottomLeftMode(!isZero(bottomLeftRadius));
            
            
            
            if (borderWidth != null) {
                switch (borderWidth.getLexicalUnitType()) {
                    case LexicalUnit.SAC_MILLIMETER:
                        out.stroke((float)borderWidth.getNumericValue(), true);
                        break;
                    case LexicalUnit.SAC_INTEGER:
                    case LexicalUnit.SAC_REAL:
                    case LexicalUnit.SAC_POINT:
                        out.stroke((float)borderWidth.getNumericValue() * 25.4f / 72f, true);
                        break;
                    case LexicalUnit.SAC_PIXEL:
                        out.stroke((int)borderWidth.getNumericValue(), false);
                        break;
                    case LexicalUnit.SAC_CENTIMETER:
                        out.stroke((float)borderWidth.getNumericValue() * 10, true);
                        break;
                    case LexicalUnit.SAC_INCH:
                        out.stroke((float)borderWidth.getNumericValue() * 25.4f, true);
                        break;
                    default:
                        System.err.println("In file "+baseURL);
                        System.err.println("Invalid border width unit " + borderWidth.getLexicalUnitType()+". Setting border width to 1");
                        out.stroke(1, false);

                }
            } else {
                out.stroke(1, false);
            }

            

            if (borderColor != null) {
                out.strokeColor(getColorInt(borderColor));
                Integer alpha = getColorAlphaInt(borderColor);
                if (alpha != null) {
                    out.strokeOpacity(alpha);
                } else {
                    out.strokeOpacity(255);
                }
            } else {
                out.strokeOpacity(0);
            }

            
            /*

            apply(style, "cn1-box-shadow-inset", value);
                apply(style, "cn1-box-shadow-color", value);
                apply(style, "cn1-box-shadow-spread", value);
                apply(style, "cn1-box-shadow-blur", value);
                apply(style, "cn1-box-shadow-h", value);
                apply(style, "cn1-box-shadow-v", value);
            */


            ScaledUnit shadowSpread = (ScaledUnit)styles.get("cn1-box-shadow-spread");
            boolean spreadMM = false;
            float spreadMMVal = 0f;
            if (shadowSpread != null) {
                switch (shadowSpread.getLexicalUnitType()) {

                    case LexicalUnit.SAC_PIXEL:
                        // The resource stores float millimeters. Preserve fractional pixels
                        // with the compiler's px-to-mm scale, independent of headless Display.
                        spreadMMVal = shadowLengthMM(shadowSpread);
                        spreadMM = true;
                        out.shadowSpread(spreadMMVal);
                        break;
                    case LexicalUnit.SAC_MILLIMETER:
                        spreadMMVal = (float)shadowSpread.getNumericValue();
                        spreadMM = true;
                        out.shadowSpread((float)spreadMMVal);
                        break;
                    case LexicalUnit.SAC_INCH:
                        spreadMMVal = in2mm((float)shadowSpread.getNumericValue());
                        spreadMM = true;
                        out.shadowSpread((float)spreadMMVal);
                        break;
                    case LexicalUnit.SAC_CENTIMETER:
                        spreadMMVal = (float)(10 * shadowSpread.getNumericValue());
                        spreadMM = true;
                        out.shadowSpread((float)spreadMMVal);
                        break;
                    case LexicalUnit.SAC_POINT:
                        spreadMMVal = pt2mm((float)shadowSpread.getNumericValue());
                        spreadMM = true;
                        out.shadowSpread((float)spreadMMVal);
                        break;
                    default:
                        System.err.println("In file "+baseURL);
                        System.err.println("Unsupported unit for cn1-box-shadow-spread: "+shadowSpread.getLexicalUnitType()+". Setting shadow spread to 0");
                        out.shadowSpread(0);


                }
            }

            ScaledUnit shadowH = (ScaledUnit)styles.get("cn1-box-shadow-h");
            if (shadowH != null) {
                out.shadowX(calculateShadowRatio(out, spreadMM, spreadMMVal, shadowH));
            }
            ScaledUnit shadowV = (ScaledUnit)styles.get("cn1-box-shadow-v");
            if (shadowV != null) {
                out.shadowY(calculateShadowRatio(out, spreadMM, spreadMMVal, shadowV));
            }

            ScaledUnit boxShadowBlur = (ScaledUnit)styles.get("cn1-box-shadow-blur");
            if (boxShadowBlur != null) {
                // Blur is a radius, not an offset ratio. Dividing by spread can make it
                // negative (including for zero blur) before it reaches gaussianBlurImage.
                short blurUnit = boxShadowBlur.getLexicalUnitType();
                float blurPixels = blurUnit == LexicalUnit.SAC_PIXEL || blurUnit == LexicalUnit.SAC_INTEGER
                        || blurUnit == LexicalUnit.SAC_REAL ? (float)boxShadowBlur.getNumericValue()
                        : shadowLengthMM(boxShadowBlur) * 72f / 25.4f;
                out.shadowBlur(Math.max(0, blurPixels));
            }

            LexicalUnit shadowColor = styles.get("cn1-box-shadow-color");
            if (shadowColor != null) {
                // Only the alpha survives: RoundRectBorder's shadow colour is not part of the
                // resource format (Resources cases 0xff13 / 0xff15 stop at shadowY). Warn only
                // when there is actually a hue to lose -- boxShadowIsNativeRoundRect refuses a
                // coloured shadow before it can reach this method, so a rule that arrived here
                // through the border predicate is black by construction, and warning anyway
                // would print four lines per elevated UIID on every native-theme build. That is
                // how compiler output stops being read.
                //
                // The identical unconditional warning in createRoundBorder above has the same
                // false-positive problem; it is left alone because that path is unchanged here.
                if ((getColorInt(shadowColor) & 0xffffff) != 0) {
                    System.err.println("In file "+baseURL);
                    System.err.println("Shadow color is not carried by the resource format. Ignoring RGB portion, only using alpha");
                }
                Integer alpha = getColorAlphaInt(shadowColor);
                if (alpha != null) {
                    out.shadowOpacity(alpha);
                }

            }



            
            return out;
        }
        public com.codename1.ui.plaf.Border getThemeBorder(Map<String,LexicalUnit> styles) {
            Border b = this.createBorder(styles);
            LexicalUnit cn1BackgroundType = styles.get("cn1-background-type");
            
            
            if (cn1BackgroundType != null && usesRoundBorder(styles)) {
                return createRoundBorder(styles);
            }
            // Prefer RoundRectBorder for the simple border-radius case
            // (no border-image, no compound per-side borders). The JS
            // port's CSSBorder.paintBorderBackground calls
            // g.fillShape(p) directly against the main canvas, which
            // doesn't actually render on the cooperative-scheduler
            // worker-side bridge (visible symptom: Dialog / TextField /
            // ChatBubble UIIDs show no rounded background, only their
            // children render). RoundRectBorder.paintBorderBackground
            // routes through createTargetImage + drawImage on the same
            // path that already works for cn1-pill-border (Button), so
            // switching dispatch fixes Dialog without changing iOS /
            // Android pixels (RoundRectBorder produces a visually-
            // equivalent rounded rect there).
            // A box-shadow reaches RoundRectBorder here whether or not the rule also asked
            // for a radius: an elevated surface with square corners is still a RoundRectBorder,
            // just one with cornerRadius 0. Without the second term it would fall past this
            // branch, past the CSSBorder branch (which rejects shadows outright) and into
            // rasterization.
            if (b.canBeAchievedWithRoundRectBorder(styles)
                    && (b.hasBorderRadius() || b.boxShadowIsNativeRoundRect(styles))
                    && !b.hasBorderImage() && !b.hasUnequalBorders()) {
                return createRoundRectBorder(styles);
            }
            if (b.canBeAchievedWithCSSBorder(styles) && (b.hasBorderImage() || b.hasUnequalBorders() || b.hasBorderRadius()) ) {
                return createCSSBorder(styles);
            }
            if (b.canBeAchievedWithRoundRectBorder(styles) && b.hasBorderRadius()) {
                return createRoundRectBorder(styles);
            }
            //if (b.canBeAchievedWithUnderlineBorder(styles)) {
            //    return createUnderlineBorder(styles);
            //}
            if (b.hasUnequalBorders()) {
                
                return com.codename1.ui.plaf.Border.createCompoundBorder(
                        getThemeBorder(styles, "top"),
                        getThemeBorder(styles, "bottom"),
                        getThemeBorder(styles, "left"),
                        getThemeBorder(styles, "right")
                );    
            } else {
                
                return getThemeBorder(styles, "top");
            }
        }
        
        
        
        
        public String getThemeDerive(Map<String,LexicalUnit> styles, String suffix) {
            
            LexicalUnit derive = styles.get("cn1-derive");
            
            if (derive != null) {
                return derive.getStringValue()+suffix;
            }
            return null;
        }
               
        
        public com.codename1.ui.plaf.Border getThemeBorder(Map<String,LexicalUnit> styles, String side) {
            
            ScaledUnit topColor = (ScaledUnit)styles.get("border-"+side+"-color");
            ScaledUnit topStyle = (ScaledUnit)styles.get("border-"+side+"-style");
            ScaledUnit topWidth = (ScaledUnit)styles.get("border-"+side+"-width");
            
            if (topStyle == null) {
                return null;
            }
            
            int color = 0;
            
            if (topColor != null) {
                color = getColorInt(topColor);
            }
            
            int thickness = 1;
            if (topWidth != null) {
                switch (topWidth.getLexicalUnitType()) {
                    case LexicalUnit.SAC_PIXEL:
                    case LexicalUnit.SAC_POINT:
                        thickness = (int)topWidth.getFloatValue();
                        break;
                    case LexicalUnit.SAC_INTEGER:
                        thickness = (int)topWidth.getIntegerValue();
                        break;
                    case LexicalUnit.SAC_MILLIMETER:
                        thickness = (int)(topWidth.getFloatValue()*10f);
                        break;
                    case LexicalUnit.SAC_PERCENTAGE:
                        thickness = (int)(topWidth.getFloatValue()*topWidth.screenWidth/100f);
                        break;
                }
            }
            
            
            
            //com.codename1.ui.plaf.Border out;
            switch (topStyle.getStringValue()) {
                case "none" :
                case "hidden" :
                case "inherit":
                case "initial":
                    return com.codename1.ui.plaf.Border.createEmpty();
                //case "dotted" :
                //    return com.codename1.ui.plaf.Border.createDottedBorder(thickness, color);
                //case "dashed" :
                
                //    com.codename1.ui.plaf.Border br =  com.codename1.ui.plaf.Border.createDashedBorder(thickness, color);
                
                //    return br;
                case "etched" :
                    return com.codename1.ui.plaf.Border.createEtchedLowered(0xffffff, color);
                case "solid" :
                    return com.codename1.ui.plaf.Border.createLineBorder(thickness, color);
                //case "double":
                //    return com.codename1.ui.plaf.Border.createDoubleBorder(thickness, color);
                //case "groove":
                //    return com.codename1.ui.plaf.Border.createGrooveBorder(thickness, color);
                //case "ridge":
                //    return com.codename1.ui.plaf.Border.createRidgeBorder(thickness, color);
                //case "inset":
                //    return com.codename1.ui.plaf.Border.createInsetBorder(thickness, color);
                //case "outset":
                //    return com.codename1.ui.plaf.Border.createOutsetBorder(thickness, color);
                default:
                    throw new RuntimeException("Unsupported border type "+topStyle+" for side "+side);
            }
        }
        
        public Byte getThemeTextDecoration(Map<String,LexicalUnit> style) {
            LexicalUnit value = style.get("text-decoration");
            if (value == null) {
                return null;
            }
            
            switch (value.getLexicalUnitType()) {
                case LexicalUnit.SAC_IDENT :
                    switch (value.getStringValue()) {
                        case "underline" :
                            return Style.TEXT_DECORATION_UNDERLINE;
                        case "overline" :
                            return Style.TEXT_DECORATION_OVERLINE;
                        case "line-through" :
                            return Style.TEXT_DECORATION_STRIKETHRU;
                        case "none" :
                            return Style.TEXT_DECORATION_NONE;
                        case "cn1-3d" :
                            return Style.TEXT_DECORATION_3D;
                        case "cn1-3d-lowered" :
                            return Style.TEXT_DECORATION_3D_LOWERED;
                        case "cn1-3d-shadow-north" :
                            return Style.TEXT_DECORATION_3D_SHADOW_NORTH;
                        default :
                            throw new RuntimeException("Unsupported text decoration value "+value);
                    }
                default :
                    throw new RuntimeException("Unsupported lexical unit type for text-decoration "+value.getLexicalUnitType());
            }
        }
    }
    
    
    int getPixelValue(LexicalUnit value) {
        if (isNone(value)){
            return 0;
        }
        return ((ScaledUnit)value).getPixelValue();
        
    }
    
    int getPixelValue(LexicalUnit value, double targetDpi) {
        if (isNone(value)){
            return 0;
        }
        return ((ScaledUnit)value).getPixelValue(targetDpi);
        
    }
    
    
    private static boolean isNone(LexicalUnit value) {
        if (value == null || "none".equals(value.getStringValue())) {
            return true;
        }
        return false;
    }
    
    String renderAsCSSString(String property, Map<String,LexicalUnit> styles) {
        return renderAsCSSString(styles.get(property));
    }
    
    
    public void apply(Element style, String property, LexicalUnit value) {
        // Capture any var() binding tagged onto the head ScaledUnit so the
        // owning Element knows this property is bound to a runtime
        // overridable theme constant. We record on every property so
        // `updateResources()` only has to look in one place; emission to
        // the .res is gated on whether the resulting theme key is one of
        // the accent-bearing color outputs (fg/bg color today).
        String varName = value instanceof ScaledUnit ? ((ScaledUnit) value).bindingVarName : null;
        if (varName != null && varName.length() > 0) {
            style.bindings.put(property, varName);
        } else if ("color".equals(property) || "background-color".equals(property)) {
            // A later literal for the same property wins the cascade, so it must
            // also drop an earlier var() binding: otherwise the runtime
            // applyThemeBindings pass re-applies the variable and the override
            // silently loses (a theme generation file overriding a
            // `color: var(--accent-color-dark)` rule from the shared sheet).
            style.bindings.remove(property);
        }

        switch (property) {
            case "refresh-images":
                refreshImages = true;
                break;
                
            case "opacity" : {
                style.put("opacity", value);
                break;
            }

            case "elevation" : {
                style.put("elevation", value);
                break;
            }

            case "icon-gap" : {
                style.put("icon-gap", value);
                break;
            }

            case "letter-spacing" : {
                style.put("letter-spacing", value);
                break;
            }

            case "surface" : {
                style.put("surface", value);
                break;
            }

            case "filter" : {
                style.put("filter", value);
                break;
            }

            case "backdrop-filter" : {
                style.put("backdrop-filter", value);
                break;
            }
                
            case "cn1-9patch" : {
                style.put("cn1-9patch", value);
                break;
            }
        
            case "cn1-source-dpi" : {
                style.put("cn1-source-dpi", value);
                break;
            }

            // cn1-svg-* attributes are consumed by the build-time SVG
            // transcoder mojo (see TranscodeSVGMojo), not the CSS compiler.
            // Acknowledge them here so the parser doesn't log
            // "Unsupported CSS property" warnings -- the values themselves
            // are irrelevant to the compiled theme.res.
            case "cn1-svg-width" :
            case "cn1-svg-height" : {
                break;
            }
            
            case "cn1-derive" : {
                
                String parentName = value.getStringValue();
                style.setParent(value.getStringValue());
                style.put("cn1-derive", value);
                break;
            }
                
            
            case "font" : {
                boolean doneFontStyle = false;
                boolean doneFontFamily = false;
                boolean doneFontSize = false;
                while (value != null) {
                    if (value.getStringValue() != null) {
                        switch (value.getStringValue().toLowerCase()) {
                            case "italic":
                            case "normal":
                            case "oblique" :
                                if (!doneFontStyle) {
                                    apply(style, "font-style", value);
                                    doneFontStyle = true;
                                }
                                break;
                            case "serif" :
                            case "sans-serif" :
                            case "monospace" :
                                if (!doneFontFamily) {
                                    apply(style, "font-family", value);
                                    doneFontFamily = true;
                                }
                                break;
                            case "medium" :
                            case "xx-small" :
                            case "x-small" :
                            case "small" :
                            case "large" :
                            case "x-large" :
                            case "xx-large" :
                            case "smaller" :
                            case "larger" :
                                if (!doneFontSize) {
                                    apply(style, "font-size", value);
                                    doneFontSize = true;
                                }
                                break;
                                
                        }
                        
                    } else {
                        switch (value.getLexicalUnitType()) {
                            case LexicalUnit.SAC_PIXEL:
                            case LexicalUnit.SAC_POINT:
                            case LexicalUnit.SAC_MILLIMETER:
                            case LexicalUnit.SAC_INTEGER :
                            case LexicalUnit.SAC_PERCENTAGE:
                            case LexicalUnit.SAC_EM:
                            case LexicalUnit.SAC_REAL:
                            case LexicalUnit.SAC_INCH:
                            case LexicalUnit.SAC_CENTIMETER:
                                if (!doneFontSize) {
                                    apply(style, "font-size", value);
                                    doneFontSize = true;
                                }
                                break;
                            case LexicalUnit.SAC_STRING_VALUE:
                                if (!doneFontFamily) {
                                    apply(style, "font-family", value);
                                    doneFontFamily = true;
                                }
                            break;
                        }
                    }
                    value = value.getNextLexicalUnit();
                }
                break;
            }
            case "font-family" :
                style.put("font-family", value);
                break;
            case "font-size" :
                style.put("font-size", value);
                break;
                
            case "font-style" :
                style.put("font-style", value);
                break;
                
            case "font-weight" :
                style.put("font-weight", value);
                break;
            
            case "margin-top" :
                style.put("margin-top", value);
                break;
                
            case "margin-left" :
                style.put("margin-left", value);
                break;
            case "margin-right" :
                style.put("margin-right", value);
                break;
            case "margin-bottom" :
                style.put("margin-bottom", value);
                break;
            
            case "margin" : {
                List<LexicalUnit> units = new ArrayList<LexicalUnit>();
                while (value != null) {
                    units.add(value);
                    value = value.getNextLexicalUnit();
                }
                switch (units.size()) {
                    case 1 :
                        apply(style, "margin-top", units.get(0));
                        apply(style, "margin-right", units.get(0));
                        apply(style, "margin-bottom", units.get(0));
                        apply(style, "margin-left", units.get(0));
                        break;
                    case 2 :
                        apply(style, "margin-top", units.get(0));
                        apply(style, "margin-bottom", units.get(0));
                        apply(style, "margin-right", units.get(1));
                        apply(style, "margin-left", units.get(1));
                        break;
                    case 3 :
                        apply(style, "margin-top", units.get(0));
                        apply(style, "margin-right", units.get(1));
                        apply(style, "margin-left", units.get(1));
                        apply(style, "margin-bottom", units.get(2));
                        break;
                    case 4 :
                        apply(style, "margin-top", units.get(0));
                        apply(style, "margin-right", units.get(1));
                        apply(style, "margin-bottom", units.get(2));
                        apply(style, "margin-left", units.get(3));
                        break;
                    default :
                        throw new RuntimeException("Unsupported number of units in margin property "+units.size());
                                
                }
                break;
                /*
                Insets i = getInsets(value);
                style.put("margin",i.top + "," + i.bottom + ","+i.left+","+i.right);
                style.put("marUnit", new byte[]{i.topUnit, i.bottomUnit, i.leftUnit, i.rightUnit});
                break;
                */
            }
            
            case "padding-top" :
                style.put("padding-top", value);
                break;
                
            case "padding-left" :
                style.put("padding-left", value);
                break;
            case "padding-right" :
                style.put("padding-right", value);
                break;
            case "padding-bottom" :
                style.put("padding-bottom", value);
                break;
            
            case "padding" : {
                List<LexicalUnit> units = new ArrayList<LexicalUnit>();
                while (value != null) {
                    units.add(value);
                    value = value.getNextLexicalUnit();
                }
                switch (units.size()) {
                    case 1 :
                        apply(style, "padding-top", units.get(0));
                        apply(style, "padding-right", units.get(0));
                        apply(style, "padding-bottom", units.get(0));
                        apply(style, "padding-left", units.get(0));
                        break;
                    case 2 :
                        apply(style, "padding-top", units.get(0));
                        apply(style, "padding-bottom", units.get(0));
                        apply(style, "padding-right", units.get(1));
                        apply(style, "padding-left", units.get(1));
                        break;
                    case 3 :
                        apply(style, "padding-top", units.get(0));
                        apply(style, "padding-right", units.get(1));
                        apply(style, "padding-left", units.get(1));
                        apply(style, "padding-bottom", units.get(2));
                        break;
                    case 4 :
                        apply(style, "padding-top", units.get(0));
                        apply(style, "padding-right", units.get(1));
                        apply(style, "padding-bottom", units.get(2));
                        apply(style, "padding-left", units.get(3));
                        break;
                    default :
                        throw new RuntimeException("Unsupported number of units in padding property "+units.size());
                                
                }
                break;
                /*
                Insets i = getInsets(value);
                style.put("margin",i.top + "," + i.bottom + ","+i.left+","+i.right);
                style.put("marUnit", new byte[]{i.topUnit, i.bottomUnit, i.leftUnit, i.rightUnit});
                break;
                */
            }
            /*
            case "padding" : {
                Insets i = getInsets(value);
                style.put("padding", i.top+","+i.bottom+","+i.left+","+i.right);
                style.put("padUnit", new byte[]{i.topUnit, i.bottomUnit, i.leftUnit, i.rightUnit});
                break;
            }
            */
            
            case "color" : {
                /*
                Color c= getColor(value);
                style.put("fgColor",String.format( "#%02X%02X%02X",
                    (int)( c.getRed() * 255 ),
                    (int)( c.getGreen() * 255 ),
                    (int)( c.getBlue() * 255 ) ));
                break;
                */
                style.put("color", value);
                break;
            }
            
            case "border-image" : {
                style.put("border-image", value);
                break;
            }
            
            case "border-image-slice" : {
                style.put("border-image-slice" , value);
                break;
            }
            
            case "background-image" : {
                style.put("background-image", value);
                break;
            }
            
            case "background-color" : {
                style.put("background-color", value);
                break;
            }
            
            case "background-repeat" : {
                style.put("background-repeat", value);
                break;
            }
            
            case "width" : {
                style.put("width", value);
                break;
            }
            
            case "height" : {
                style.put("height", value);
                break;
            }
            
            case "cn1-image-id" : {
                style.put("cn1-image-id", value);
                break;
            }
            
            case "min-width" : {
                style.put("min-width", value);
                break;
            }
            
            case "min-height" : {
                style.put("min-height", value);
                break;
            }
            
            case "background-size" : {
                style.put("background-size", value);
                break;
            }
            
            case "text-align" : {
                style.put("text-align", value);
                break;
            }
            
            case "text-decoration" : {
                style.put("text-decoration", value);
                break;
            }
            
            case "cn1-background-type" : {
                style.put("cn1-background-type", value);
                break;
            }

            // Liquid Glass gradient stroke: the border thickness + start colour
            // come from the standard `border` shorthand; these give the end
            // colour (turning the rim into a two-colour gradient) and an optional
            // direction. Consumed by createRoundBorder().
            case "cn1-stroke-gradient" : {
                style.put("cn1-stroke-gradient", value);
                break;
            }
            case "cn1-stroke-gradient-angle" : {
                style.put("cn1-stroke-gradient-angle", value);
                break;
            }

            case "background" : {
                
                
                while (value != null) {
                    
                    if (value.getLexicalUnitType() == LexicalUnit.SAC_IDENT) {
                        // The shorthand's repeat and position keywords. Every
                        // identifier used to fall through to "it may be a
                        // colour", so `background: url(x.png) no-repeat`
                        // recorded a background colour named no-repeat and
                        // failed the compile when that was read back.
                        String keyword = value.getStringValue();
                        if ("repeat".equals(keyword) || "no-repeat".equals(keyword)
                                || "repeat-x".equals(keyword) || "repeat-y".equals(keyword)) {
                            style.put("background-repeat", value);
                            value = value.getNextLexicalUnit();
                            // `no-repeat repeat` is one value, an axis each.
                            // What is stored is the first keyword, with the
                            // second still following it.
                            if (value != null && value.getLexicalUnitType() == LexicalUnit.SAC_IDENT
                                    && ("repeat".equals(value.getStringValue())
                                    || "no-repeat".equals(value.getStringValue()))) {
                                value = value.getNextLexicalUnit();
                            }
                            continue;
                        }
                        if ("left".equals(keyword) || "right".equals(keyword) || "top".equals(keyword)
                                || "bottom".equals(keyword) || "center".equals(keyword)) {
                            // A position is not something a theme records.
                            value = value.getNextLexicalUnit();
                            continue;
                        }
                    }
                    
                    switch (value.getLexicalUnitType()) {
                        case LexicalUnit.SAC_IDENT:
                            switch (value.getStringValue()) {
                                //{ "IMAGE_SCALED", "IMAGE_SCALED_FILL", "IMAGE_SCALED_FIT", "IMAGE_TILE_BOTH", "IMAGE_TILE_VERTICAL_ALIGN_LEFT", "IMAGE_TILE_VERTICAL_ALIGN_CENTER", "IMAGE_TILE_VERTICAL_ALIGN_RIGHT", "IMAGE_TILE_HORIZONTAL_ALIGN_TOP", "IMAGE_TILE_HORIZONTAL_ALIGN_CENTER", "IMAGE_TILE_HORIZONTAL_ALIGN_BOTTOM", "IMAGE_ALIGNED_TOP", "IMAGE_ALIGNED_BOTTOM", "IMAGE_ALIGNED_LEFT", "IMAGE_ALIGNED_RIGHT", "IMAGE_ALIGNED_TOP_LEFT", "IMAGE_ALIGNED_TOP_RIGHT", "IMAGE_ALIGNED_BOTTOM_LEFT", "IMAGE_ALIGNED_BOTTOM_RIGHT", "IMAGE_ALIGNED_CENTER", "GRADIENT_LINEAR_HORIZONTAL", "GRADIENT_LINEAR_VERTICAL", "GRADIENT_RADIAL", "NONE" }));
                                case "cn1-image-scaled":
                                case "cn1-image-scaled-fill":
                                case "cn1-image-scaled-fit":
                                case "cn1-image-tile-both" :
                                case "cn1-image-tile-valign-left" :
                                case "cn1-image-tile-valign-center" :
                                case "cn1-image-tile-valign-right" :
                                case "cn1-image-tile-halign-top" :
                                case "cn1-image-tile-halign-center" :
                                case "cn1-image-tile-halign-bottom" :
                                case "cn1-image-align-top" :
                                case "cn1-image-align-bottom" :
                                case "cn1-image-align-left" :
                                case "cn1-image-align-right" :
                                case "cn1-image-align-center" :
                                case "cn1-image-align-top-left" :
                                case "cn1-image-align-top-right" :
                                case "cn1-image-align-bottom-left" :
                                case "cn1-image-align-bottom-right" :
                                case "cn1-image-border":
                                case "cn1-none" :
                                case "cn1-round-border":
                                case "cn1-pill-border":
                                case "none" :
                                    apply(style, "cn1-background-type", value);
                                    break; 
                                
                            }
                        
                        // no break here because ident could be a color too 
                        // so we let proceed to next (RGB_COLOR).
                        case LexicalUnit.SAC_RGBCOLOR :
                            
                            apply(style, "background-color", value);
                            break;
                        case LexicalUnit.SAC_URI :
                            apply(style, "background-image", value);
                            break;
                        case LexicalUnit.SAC_FUNCTION :
                            switch (value.getFunctionName()) {
                                case "linear-gradient" :
                                case "radial-gradient" :
                                case "conic-gradient" :
                                case "repeating-conic-gradient" :
                                case "repeating-linear-gradient" :
                                case "repeating-radial-gradient" :
                                    style.put("background", value);
                                    break;
                                case "rgb" :
                                case "rgba" :
                                case "cn1rgb" :
                                case "cn1rgba" :
                                    // SAC reports `rgba()` (and `rgb()`) as
                                    // SAC_FUNCTION rather than SAC_RGBCOLOR,
                                    // so the previous default-throw silently
                                    // dropped the entire `background:`
                                    // shorthand on rules like
                                    // `background: rgba(11,32,85,0.75)` -
                                    // leaving the UIID with no bgColor /
                                    // transparency, which fell back to the
                                    // theme's Component default (often a
                                    // very visible white in dark mode).
                                    // Treat them the same as SAC_RGBCOLOR
                                    // and route to background-color.
                                    apply(style, "background-color", value);
                                    break;
                                default:
                                    throw new RuntimeException("Unsupported function in background property");

                            }
                        break;
                        
                        default :
                            throw new RuntimeException("Unsupported lexical type for background "+value.getLexicalUnitType());
                    }
                    value = value.getNextLexicalUnit();
                }
                break;
            }
            case "border-style-top":
            case "border-top-style" : {
                style.put("border-top-style", value);
                break;
            }
            case "border-style-right":
            case "border-right-style" : {
                style.put("border-right-style", value);
                break;
            }
            case "border-style-bottom":
            case "border-bottom-style" : {
                style.put("border-bottom-style", value);
                break;
            }
            case "border-style-left":
            case "border-left-style" : {
                style.put("border-left-style", value);
                break;
            }
            case "border-width-top":
            case "border-top-width" : {
                style.put("border-top-width", value);
                break;
            }
            case "border-width-right":
            case "border-right-width" : {
                style.put("border-right-width", value);
                break;
            }
            case "border-width-bottom":
            case "border-bottom-width" : {
                style.put("border-bottom-width", value);
                break;
            }
            case "border-width-left":
            case "border-left-width" : {
                style.put("border-left-width", value);
                break;
            }
            case "border-color-top":
            case "border-top-color" : {
                style.put("border-top-color", value);
                break;
            }
            case "border-color-right":
            case "border-right-color" : {
                style.put("border-right-color", value);
                break;
            }
            case "border-color-bottom":
            case "border-bottom-color" : {
                style.put("border-bottom-color", value);
                break;
            }
            case "border-color-left":
            case "border-left-color" : {
                style.put("border-left-color", value);
                break;
            }
            
            case "border-style" : {
                List<LexicalUnit> units = new ArrayList<LexicalUnit>();
                while (value != null) {
                    units.add(value);
                    value = value.getNextLexicalUnit();
                }
                switch (units.size()) {
                    case 1 :
                        if (units.get(0).getLexicalUnitType() == LexicalUnit.SAC_IDENT) {
                            if ("cn1-round-border".equals(units.get(0).getStringValue())
                                    || "cn1-pill-border".equals(units.get(0).getStringValue())) {
                                apply(style, "cn1-background-type", units.get(0));
                                break;
                            }
                        }
                        apply(style, "border-style-top", units.get(0));
                        apply(style, "border-style-left", units.get(0));
                        apply(style, "border-style-bottom", units.get(0));
                        apply(style, "border-style-right", units.get(0));
                        break;
                    case 2 :
                        apply(style, "border-style-top", units.get(0));
                        apply(style, "border-style-bottom", units.get(0));
                        apply(style, "border-style-right", units.get(1));
                        apply(style, "border-style-left", units.get(1));
                        break;
                    case 3 :
                        apply(style, "border-style-top", units.get(0));
                        apply(style, "border-style-right", units.get(1));
                        apply(style, "border-style-left", units.get(1));
                        apply(style, "border-style-bottom", units.get(2));
                        break;
                    case 4 :
                        apply(style, "border-style-top", units.get(0));
                        apply(style, "border-style-left", units.get(3));
                        apply(style, "border-style-bottom", units.get(2));
                        apply(style, "border-style-right", units.get(1));
                        break;
                    default:
                        throw new RuntimeException("Unsupported number of units for border-style "+units.size());
                }
                break;
            }
            
            case "border-width" : {
                List<LexicalUnit> units = new ArrayList<LexicalUnit>();
                while (value != null) {
                    units.add(value);
                    value = value.getNextLexicalUnit();
                }
                switch (units.size()) {
                    case 1 :
                        apply(style, "border-width-top", units.get(0));
                        apply(style, "border-width-left", units.get(0));
                        apply(style, "border-width-bottom", units.get(0));
                        apply(style, "border-width-right", units.get(0));
                        break;
                    case 2 :
                        apply(style, "border-width-top", units.get(0));
                        apply(style, "border-width-bottom", units.get(0));
                        apply(style, "border-width-right", units.get(1));
                        apply(style, "border-width-left", units.get(1));
                        break;
                    case 3 :
                        apply(style, "border-width-top", units.get(0));
                        apply(style, "border-width-right", units.get(1));
                        apply(style, "border-width-left", units.get(1));
                        apply(style, "border-width-bottom", units.get(2));
                        break;
                    case 4 :
                        apply(style, "border-width-top", units.get(0));
                        apply(style, "border-width-left", units.get(3));
                        apply(style, "border-width-bottom", units.get(2));
                        apply(style, "border-width-right", units.get(1));
                        break;
                    default:
                        throw new RuntimeException("Unsupported number of units for border-width "+units.size());
                }
                break;
            }
            
            case "border-color" : {
                List<LexicalUnit> units = new ArrayList<LexicalUnit>();
                while (value != null) {
                    units.add(value);
                    value = value.getNextLexicalUnit();
                }
                switch (units.size()) {
                    case 1 :
                        apply(style, "border-color-top", units.get(0));
                        apply(style, "border-color-left", units.get(0));
                        apply(style, "border-color-bottom", units.get(0));
                        apply(style, "border-color-right", units.get(0));
                        break;
                    case 2 :
                        apply(style, "border-color-top", units.get(0));
                        apply(style, "border-color-bottom", units.get(0));
                        apply(style, "border-color-right", units.get(1));
                        apply(style, "border-color-left", units.get(1));
                        break;
                    case 3 :
                        apply(style, "border-color-top", units.get(0));
                        apply(style, "border-color-right", units.get(1));
                        apply(style, "border-color-left", units.get(1));
                        apply(style, "border-color-bottom", units.get(2));
                        break;
                    case 4 :
                        apply(style, "border-color-top", units.get(0));
                        apply(style, "border-color-left", units.get(3));
                        apply(style, "border-color-bottom", units.get(2));
                        apply(style, "border-color-right", units.get(1));
                        break;
                    default:
                        throw new RuntimeException("Unsupported number of units for border-style "+units.size());
                }
                break;
            }
            
            case "border-top" : {
                while (value != null) {
                    switch (value.getLexicalUnitType()) {
                        case LexicalUnit.SAC_FUNCTION:
                        case LexicalUnit.SAC_RGBCOLOR :
                            apply(style, "border-color-top", value);
                            break;
                        case LexicalUnit.SAC_CENTIMETER :
                        case LexicalUnit.SAC_MILLIMETER :
                        case LexicalUnit.SAC_PIXEL :
                        case LexicalUnit.SAC_POINT :
                            apply(style, "border-width-top", value);
                            break;
                        case LexicalUnit.SAC_IDENT :
                            switch (value.getStringValue()) {
                                case "cn1-round-border":
                                case "cn1-pill-border":
                                    apply(style, "cn1-background-type", value);
                                    break;
                                default:
                                    try {
                                        Color.web(value.getStringValue());
                                        apply(style, "border-color-top", value);
                                    } catch (IllegalArgumentException ex) {
                                        apply(style, "border-style-top", value);
                                    }
                                    
                            }
                            
                            break;
                        default :
                            throw new RuntimeException("Unsupported lexical unit in border-top: "+value.getLexicalUnitType());
                    }
                    value = value.getNextLexicalUnit();
                }
                break;
            }
            
            case "border-right" : {
                while (value != null) {
                    switch (value.getLexicalUnitType()) {
                        case LexicalUnit.SAC_FUNCTION:
                        case LexicalUnit.SAC_RGBCOLOR :
                            apply(style, "border-color-right", value);
                            break;
                        case LexicalUnit.SAC_CENTIMETER :
                        case LexicalUnit.SAC_MILLIMETER :
                        case LexicalUnit.SAC_PIXEL :
                        case LexicalUnit.SAC_POINT :
                            apply(style, "border-width-right", value);
                            break;
                        case LexicalUnit.SAC_IDENT :
                            try {
                                Color.web(value.getStringValue());
                                apply(style, "border-color-right", value);
                            } catch (IllegalArgumentException ex) {
                                apply(style, "border-style-right", value);
                            }
                            break;
                        default :
                            throw new RuntimeException("Unsupported lexical unit in border-right: "+value.getLexicalUnitType());
                    }
                    value = value.getNextLexicalUnit();
                }
                break;
            }
            
            case "border-bottom" : {
                while (value != null) {
                    switch (value.getLexicalUnitType()) {
                        case LexicalUnit.SAC_FUNCTION:
                        case LexicalUnit.SAC_RGBCOLOR :
                            apply(style, "border-color-bottom", value);
                            break;
                        case LexicalUnit.SAC_CENTIMETER :
                        case LexicalUnit.SAC_MILLIMETER :
                        case LexicalUnit.SAC_PIXEL :
                        case LexicalUnit.SAC_POINT :
                            apply(style, "border-width-bottom", value);
                            break;
                        case LexicalUnit.SAC_IDENT :
                            try {
                                Color.web(value.getStringValue());
                                apply(style, "border-color-bottom", value);
                            } catch (IllegalArgumentException ex) {
                                apply(style, "border-style-bottom", value);
                            }
                        break;
                        default :
                            throw new RuntimeException("Unsupported lexical unit in border-bottom: "+value.getLexicalUnitType());
                    }
                    value = value.getNextLexicalUnit();
                }
                break;
            }
            
            case "border-left" : {
                while (value != null) {
                    switch (value.getLexicalUnitType()) {
                        case LexicalUnit.SAC_FUNCTION:
                        case LexicalUnit.SAC_RGBCOLOR :
                            apply(style, "border-color-left", value);
                            break;
                        case LexicalUnit.SAC_CENTIMETER :
                        case LexicalUnit.SAC_MILLIMETER :
                        case LexicalUnit.SAC_PIXEL :
                        case LexicalUnit.SAC_POINT :
                            apply(style, "border-width-left", value);
                            break;
                        case LexicalUnit.SAC_IDENT :
                            try {
                                Color.web(value.getStringValue());
                                apply(style, "border-color-left", value);
                            } catch (IllegalArgumentException ex) {
                                apply(style, "border-style-left", value);
                            }
                            break;
                        default :
                            throw new RuntimeException("Unsupported lexical unit in border-left: "+value.getLexicalUnitType());
                    }
                    value = value.getNextLexicalUnit();
                }
                break;
            }
                
            case "border" : {
                apply(style, "border-top", value);
                apply(style, "border-right", value);
                apply(style, "border-bottom", value);
                apply(style, "border-left", value);
                break;
            }
            
            case "cn1-border-top-left-radius-x" :
                style.put("cn1-border-top-left-radius-x", value);
                break;
            case "cn1-border-bottom-left-radius-x" :
                style.put("cn1-border-bottom-left-radius-x", value);
                break;
            case "cn1-border-top-right-radius-x" :
                style.put("cn1-border-top-right-radius-x", value);
                break;
            case "cn1-border-bottom-right-radius-x" : 
                style.put("cn1-border-bottom-right-radius-x", value);
                break;
            case "cn1-border-top-left-radius-y" :
                style.put("cn1-border-top-left-radius-y", value);
                break;
            case "cn1-border-bottom-left-radius-y" :
                style.put("cn1-border-bottom-left-radius-y", value);
                break;
            case "cn1-border-top-right-radius-y" :
                style.put("cn1-border-top-right-radius-y", value);
                break;
            case "cn1-border-bottom-right-radius-y" : 
                style.put("cn1-border-bottom-right-radius-y", value);
                break;
            case "border-top-left-radius" :
                apply(style, "cn1-border-top-left-radius-x", value);
                apply(style, "cn1-border-top-left-radius-y", value);
                break;
            case "border-bottom-left-radius" :
                apply(style, "cn1-border-bottom-left-radius-x", value);
                apply(style, "cn1-border-bottom-left-radius-y", value);
                break;
            case "border-top-right-radius" :
                apply(style, "cn1-border-top-right-radius-x", value);
                apply(style, "cn1-border-top-right-radius-y", value);
                break;
            case "border-bottom-right-radius" : 
                apply(style, "cn1-border-bottom-right-radius-x", value);
                apply(style, "cn1-border-bottom-right-radius-y", value);
                break;
                
            case "border-radius" : {
                List<LexicalUnit> xUnits = new ArrayList<LexicalUnit>();
                List<LexicalUnit> yUnits = new ArrayList<LexicalUnit>();
                List<LexicalUnit> tmpUnits = xUnits;
                while (value != null) {
                    if (value.getLexicalUnitType() == LexicalUnit.SAC_OPERATOR_SLASH) {
                        tmpUnits = yUnits;
                        value = value.getNextLexicalUnit();
                        continue;
                    }
                    tmpUnits.add(value);
                    value = value.getNextLexicalUnit();
                }
                switch (xUnits.size()) {
                    case 1 :
                        apply(style, "cn1-border-top-left-radius-x", xUnits.get(0));
                        apply(style, "cn1-border-top-right-radius-x", xUnits.get(0));
                        apply(style, "cn1-border-bottom-left-radius-x", xUnits.get(0));
                        apply(style, "cn1-border-bottom-right-radius-x", xUnits.get(0));
                        break;
                    case 2 :
                        apply(style, "cn1-border-top-left-radius-x", xUnits.get(0));
                        apply(style, "cn1-border-top-right-radius-x", xUnits.get(1));
                        apply(style, "cn1-border-bottom-left-radius-x", xUnits.get(1));
                        apply(style, "cn1-border-bottom-right-radius-x", xUnits.get(0));
                        break;
                    case 3 :
                        apply(style, "cn1-border-top-left-radius-x", xUnits.get(0));
                        apply(style, "cn1-border-top-right-radius-x", xUnits.get(1));
                        apply(style, "cn1-border-bottom-left-radius-x", xUnits.get(1));
                        apply(style, "cn1-border-bottom-right-radius-x", xUnits.get(2));
                        break;
                        
                    case 4 :
                        apply(style, "cn1-border-top-left-radius-x", xUnits.get(0));
                        apply(style, "cn1-border-top-right-radius-x", xUnits.get(1));
                        apply(style, "cn1-border-bottom-left-radius-x", xUnits.get(3));
                        apply(style, "cn1-border-bottom-right-radius-x", xUnits.get(2));
                        break;
                        
                    default:
                        throw new RuntimeException("Unsupported number of x units for border radius : "+xUnits.size());
                        
                }
                
                if (yUnits.isEmpty()) {
                    yUnits = xUnits;
                }
                
                switch (yUnits.size()) {
                    case 1 :
                        apply(style, "cn1-border-top-left-radius-y", yUnits.get(0));
                        apply(style, "cn1-border-top-right-radius-y", yUnits.get(0));
                        apply(style, "cn1-border-bottom-left-radius-y", yUnits.get(0));
                        apply(style, "cn1-border-bottom-right-radius-y", yUnits.get(0));
                        break;
                    case 2 :
                        apply(style, "cn1-border-top-left-radius-y", yUnits.get(0));
                        apply(style, "cn1-border-top-right-radius-y", yUnits.get(1));
                        apply(style, "cn1-border-bottom-left-radius-y", yUnits.get(1));
                        apply(style, "cn1-border-bottom-right-radius-y", yUnits.get(0));
                        break;
                    case 3 :
                        apply(style, "cn1-border-top-left-radius-y", yUnits.get(0));
                        apply(style, "cn1-border-top-right-radius-y", yUnits.get(1));
                        apply(style, "cn1-border-bottom-left-radius-y", yUnits.get(1));
                        apply(style, "cn1-border-bottom-right-radius-y", yUnits.get(2));
                        break;
                        
                    case 4 :
                        apply(style, "cn1-border-top-left-radius-y", yUnits.get(0));
                        apply(style, "cn1-border-top-right-radius-y", yUnits.get(1));
                        apply(style, "cn1-border-bottom-left-radius-y", yUnits.get(3));
                        apply(style, "cn1-border-bottom-right-radius-y", yUnits.get(2));
                        break;
                        
                    default:
                        throw new RuntimeException("Unsupported number of y units for border radius : "+yUnits.size());
                }
            }
            break;
            
                
            case "cn1-box-shadow-h" : {
                style.put("cn1-box-shadow-h", value);
                break;
            }
            
            case "cn1-box-shadow-v" : {
                style.put("cn1-box-shadow-v", value);
                break;
            }
            
            case "cn1-box-shadow-blur" : {
                style.put("cn1-box-shadow-blur", value);
                break;
            }
            
            case "cn1-box-shadow-spread" : {
                style.put("cn1-box-shadow-spread", value);
                break;
            }
            
            case "cn1-box-shadow-color" : {
                style.put("cn1-box-shadow-color", value);
                break;
            }
            
            case "cn1-box-shadow-inset" : {
                style.put("cn1-box-shadow-inset", value);
                break;
            }
            
            case "box-shadow" : {
                
                if ("none".equals(value.getStringValue())) {
                    apply(style, "cn1-box-shadow-inset", value);
                    apply(style, "cn1-box-shadow-color", value);
                    apply(style, "cn1-box-shadow-spread", value);
                    apply(style, "cn1-box-shadow-blur", value);
                    apply(style, "cn1-box-shadow-h", value);
                    apply(style, "cn1-box-shadow-v", value);
                    break;
                }
                
                int i = 0;
                String[] params = {"cn1-box-shadow-h", "cn1-box-shadow-v", "cn1-box-shadow-blur", "cn1-box-shadow-spread"};
                boolean colorSet = false;
                while (value != null) {
                    switch (value.getLexicalUnitType()) {
                        case LexicalUnit.SAC_IDENT :
                            if ("inset".equals(value.getStringValue())) {
                                apply(style, "cn1-box-shadow-inset", value);
                            } else {
                                apply(style, "cn1-box-shadow-color", value);
                                colorSet = true;
                            }
                        break;
                            
                        case LexicalUnit.SAC_PIXEL:
                        case LexicalUnit.SAC_MILLIMETER:
                        case LexicalUnit.SAC_PERCENTAGE:
                        case LexicalUnit.SAC_CENTIMETER:
                        case LexicalUnit.SAC_EM:
                        case LexicalUnit.SAC_POINT:
                        case LexicalUnit.SAC_INTEGER:
                        case LexicalUnit.SAC_REAL:
                            LexicalUnit shadowValue = value;
                            if (i < 2 && (value.getLexicalUnitType() == LexicalUnit.SAC_INTEGER
                                    || value.getLexicalUnitType() == LexicalUnit.SAC_REAL)
                                    && ((ScaledUnit) value).getNumericValue() == 0) {
                                // CSS shorthand 0 means zero pixels. Only the explicit CN1
                                // shadow-h/v properties use unitless values as position ratios.
                                ScaledUnit unit = (ScaledUnit) value;
                                shadowValue = new ScaledUnit(new PixelUnit(0), unit.dpi,
                                        unit.screenWidth, unit.screenHeight);
                            }
                            apply(style, params[i++], shadowValue);
                            break;
                            
                        case LexicalUnit.SAC_RGBCOLOR:
                            apply(style, "cn1-box-shadow-color", value);
                            colorSet = true;
                            break;
                        case LexicalUnit.SAC_FUNCTION:
                            if ("rgba".equals(value.getFunctionName()) || "cn1rgba".equals(value.getFunctionName()) || "cn1rgb".equals(value.getFunctionName())) {
                                apply(style, "cn1-box-shadow-color", value);
                            } else {
                                throw new RuntimeException("Unrecognized function when parsing box-shadow "+value.getFunctionName());
                            }
                        break;
                        default:
                            throw new RuntimeException("Unsupported lexical unit type in box shadow "+value.getLexicalUnitType());
                        
                    }
                    value = value.getNextLexicalUnit();
                }
                
                break;
            }
            
            default :
                throw new RuntimeException(CssDiagnostics.unsupportedProperty(property));
            
                
        }
    }
    
    Element getElementByName(String name) {
        if (!elements.containsKey(name)) {
            Element el = new Element();
            el.parent = anyNodeStyle;
            elements.put(name, el);
        }
        return (Element)elements.get(name);
    }
    
    Element getElementForSelector(String media, Selector sel) {
        switch (sel.getSelectorType()) {
            case Selector.SAC_ANY_NODE_SELECTOR :
                return anyNodeStyle;
            case Selector.SAC_ELEMENT_NODE_SELECTOR : {
                ElementSelector esel = (ElementSelector)sel;
                if (media != null && !media.isEmpty()) {
                    return getElementByName(media+"-"+esel.getLocalName());
                } else {
                    return getElementByName(esel.getLocalName());
                }
            }
            case Selector.SAC_CONDITIONAL_SELECTOR : {
                ConditionalSelector csel = (ConditionalSelector)sel;
                SimpleSelector simple = csel.getSimpleSelector();
                switch (simple.getSelectorType()) {
                    case Selector.SAC_ANY_NODE_SELECTOR : {
                        Element parent = anyNodeStyle;
                        switch (csel.getCondition().getConditionType()) {
                            case Condition.SAC_CLASS_CONDITION :
                                AttributeCondition clsCond = (AttributeCondition)csel.getCondition();
                                switch (clsCond.getLocalName()) {
                                    case "selected" :
                                        return parent.getSelected();
                                    case "unselected" :
                                        return parent.getUnselected();
                                    case "pressed" :
                                        return parent.getPressed();
                                    case "hover" :
                                        return parent.getHover();
                                    case "disabled" :
                                        return parent.getDisabled();
                                    default :
                                        throw new RuntimeException("Unsupported style class "+clsCond.getLocalName());
                                }
                            default :
                                throw new RuntimeException("Unsupported CSS condition type "+csel.getCondition().getConditionType());
                        }
                    }
                    case Selector.SAC_ELEMENT_NODE_SELECTOR : {
                        ElementSelector esel = (ElementSelector)simple;
                        Element parent = getElementForSelector(media, esel);
                        switch (csel.getCondition().getConditionType()) {
                            case Condition.SAC_CLASS_CONDITION :
                                AttributeCondition clsCond = (AttributeCondition)csel.getCondition();
                                
                                switch (clsCond.getValue()) {
                                    case "selected" :
                                        return parent.getSelected();
                                    case "unselected" :
                                        return parent.getUnselected();
                                    case "pressed" :
                                        return parent.getPressed();
                                    case "hover" :
                                        return parent.getHover();
                                    case "disabled" :
                                        return parent.getDisabled();
                                    default :
                                        throw new RuntimeException("Unsupported style class "+clsCond.getValue());
                                }
                            default :
                                throw new CSSException("Unsupported CSS condition type "+csel.getCondition().getConditionType()+" for "+csel.getSimpleSelector());
                                //throw new RuntimeException("Unsupported CSS condition type "+csel.getCondition().getConditionType());
                        }
                    }
                    default :
                        throw new RuntimeException("Unsupported selector type "+simple.getSelectorType());
                }
                
                
            }
            default :
                throw new RuntimeException("Unsupported selector type "+sel.getSelectorType());
        }
    }
    
    public void apply(String media, Selector sel, String property, LexicalUnit value) {
        if (sel.getSelectorType() == Selector.SAC_CONDITIONAL_SELECTOR) {
            ConditionalSelector csel = (ConditionalSelector)sel;
            if (csel.getCondition().getConditionType() == Condition.SAC_ID_CONDITION) {
                AttributeCondition acond = (AttributeCondition)csel.getCondition();
                if ("Device".equalsIgnoreCase(acond.getValue())) {
                    switch (property) {
                        case "min-resolution" :
                            minDpi = ((ScaledUnit)value).getNumericValue();
                            break;
                        case "max-resolution" :
                            maxDpi = ((ScaledUnit)value).getNumericValue();
                            break;
                        case "resolution" :
                            currentDpi = ((ScaledUnit)value).getNumericValue();
                            break;
                    }
                    return;
                }
                if ("Constants".equalsIgnoreCase(acond.getValue())) {
                    constants.put(property, value);
                    return;
                }
            }
        }
        if (isUniversalSelector(sel)) {
            warnUniversalSelectorIgnored();
            return;
        }
        Element el = getElementForSelector(media, sel);
        apply(el, property, value);
        
    }

    /// Set once a `*` rule has been reported, so a stylesheet that uses one says so
    /// a single time rather than once per declaration.
    private boolean universalSelectorWarned;

    /// Whether a selector is the universal selector `*`, alone or with a state
    /// class (`*.pressed`).
    ///
    /// The parser does not report `*` as `SAC_ANY_NODE_SELECTOR`. It reports an
    /// element selector whose local name is null, which is why the any-node arm of
    /// `getElementForSelector` never ran: the rule reached `getElementByName(null)`
    /// and was compiled into a UIID literally called "null" -- keys such as
    /// `null.transparency` that no component ever reads. Both spellings are
    /// recognized here so the answer does not depend on the parser.
    ///
    /// An id condition is deliberately not matched: `#Constants` and `#Device` are
    /// universal selectors with an id too, and they are handled before this is asked.
    private static boolean isUniversalSelector(Selector sel) {
        if (sel.getSelectorType() == Selector.SAC_CONDITIONAL_SELECTOR) {
            ConditionalSelector csel = (ConditionalSelector)sel;
            if (csel.getCondition().getConditionType() != Condition.SAC_CLASS_CONDITION) {
                return false;
            }
            return isUniversalSelector(csel.getSimpleSelector());
        }
        if (sel.getSelectorType() == Selector.SAC_ANY_NODE_SELECTOR) {
            return true;
        }
        return sel.getSelectorType() == Selector.SAC_ELEMENT_NODE_SELECTOR
                && ((ElementSelector)sel).getLocalName() == null;
    }

    /// Reports a `*` rule and drops it.
    ///
    /// Dropped rather than honoured, in either of the two ways it could be. Folding
    /// `*` into every UIID the stylesheet declares would change applications that
    /// compile today: the rule has never had an effect, so a stylesheet carrying the
    /// familiar `* { margin: 0; padding: 0; }` reset would lose the padding its UIIDs
    /// inherit from the native theme on the next build. Treating it as `Default` has
    /// the same problem one level up. `Default` is the selector that does this job,
    /// so the message names it.
    private void warnUniversalSelectorIgnored() {
        if (universalSelectorWarned) {
            return;
        }
        universalSelectorWarned = true;
        System.err.println("WARNING: the universal selector `*` is not supported and its"
                + " declarations were ignored. Use the `Default` selector to style every"
                + " UIID that does not set a property itself.");
    }
    
    private class Insets {
        static final int TOP=0;
        static final int RIGHT=1;
        static final int BOTTOM=2;
        static final int LEFT=3;
        
        float top, right, left, bottom;
        byte topUnit, rightUnit, leftUnit, bottomUnit;
        
        void set(int index, float value, byte unit) {
            switch (index) {
                case TOP:
                    top = value;
                    topUnit = unit;
                    break;
                case RIGHT:
                    right = value;
                    rightUnit = unit;
                    break;
                case BOTTOM:
                    bottom = value;
                    bottomUnit = unit;
                    break;
                case LEFT:
                    left = value;
                    leftUnit = unit;
                    break;
                default:
                    throw new RuntimeException("Invalid index "+index);
            }
        }
        
        public String toString() {
            return top+","+right+","+bottom+","+left;
                    
        }
    }
    
    
    
    private class IntValue {
        int value;
        byte unit;
    }
    
    private class FloatValue {
        float value;
        byte unit;
    }
    

    private FloatValue getFloatValue(LexicalUnit value) {
        
        FloatValue out = new FloatValue();
        
        if (value == null) {
            return out;
        }
        
        float fvalue = 0;
        byte unit = 0;
        switch (value.getLexicalUnitType()) {
            case LexicalUnit.SAC_PIXEL :
            case LexicalUnit.SAC_POINT :
            case LexicalUnit.SAC_INTEGER:
                unit = (byte)0;
                fvalue = Math.round(value.getFloatValue());
                break;
            case LexicalUnit.SAC_MILLIMETER :
                unit = (byte)2;
                fvalue = value.getFloatValue();
                break;
            case LexicalUnit.SAC_CENTIMETER :
                unit = (byte) 2;
                fvalue = value.getFloatValue() * 10;
                break;
            default :
                String unitText = null;
                try {
                    unitText = value.getDimensionUnitText();

                } catch (Exception ex) {

                    ex.printStackTrace();
                    throw new RuntimeException("No unit provided for "+value+" when parsing inset.", ex);
                }

                if ("rem".equals(unitText)) {
                    unit = (byte) Style.UNIT_TYPE_REM;
                    fvalue = value.getFloatValue();
                } else if ("vw".equals(unitText)) {
                    unit = Style.UNIT_TYPE_VW;
                    fvalue = value.getFloatValue();
                } else if ("vh".equals(unitText)) {
                    unit = Style.UNIT_TYPE_VH;
                    fvalue = value.getFloatValue();
                } else if ("vmin".equals(unitText)) {
                    unit = Style.UNIT_TYPE_VMIN;
                    fvalue = value.getFloatValue();
                } else if ("vmax".equals(unitText)) {
                    unit = Style.UNIT_TYPE_VMAX;
                    fvalue = value.getFloatValue();
                } else {
                    throw new RuntimeException("Unsupported unit for inset " + unitText);
                }

        }
        
        out.value = fvalue;
        out.unit = unit;
        return out;
            
    }
    
    private Insets getInsets(String key, Map<String,LexicalUnit> style) {
        Insets i = new Insets();
        
        LexicalUnit value = style.get(key+"-top");
        FloatValue top = getFloatValue(value);
        FloatValue right = getFloatValue(style.get(key+"-right"));
        FloatValue bottom = getFloatValue(style.get(key+"-bottom"));
        FloatValue left = getFloatValue(style.get(key+"-left"));
        
        i.top = top.value;
        i.topUnit = top.unit;
        i.right = right.value;
        i.rightUnit = right.unit;
        i.bottom = bottom.value;
        i.bottomUnit = bottom.unit;
        i.left = left.value;
        i.leftUnit = left.unit;
        return i;
            
    }
    


    static int getColorInt(LexicalUnit color) {
        String str = getColorString(color);
        return Integer.valueOf(str, 16);
    }
    
    static public Integer getColorAlphaInt(LexicalUnit bgColor) {
        if (bgColor == null) {
            return null;
        }
        while (bgColor != null) {
            if ("transparent".equals(bgColor.getStringValue())) {
                return 0;
            }
            if ("rgb".equals(bgColor.getFunctionName()) || "cn1rgb".equals(bgColor.getFunctionName())) {
                return 255;
            }
            if ("rgba".equals(bgColor.getFunctionName()) || "cn1rgba".equals(bgColor.getFunctionName())) {
                ScaledUnit r = (ScaledUnit)bgColor.getParameters();
                ScaledUnit g = r.getNextNumericUnit();
                ScaledUnit b = g.getNextNumericUnit();
                ScaledUnit a = b.getNextNumericUnit();

                return (int)(a.getNumericValue()*255.0);
            } else {
                return 255;
            }

        }

        return null;
    }
    
    static String leftPad(String str, int len) {
        while (str.length() < len) {
            str = "0" + str;
        }
        return str;
    }
    
    static String getARGBHexString(LexicalUnit color) {
        return "#" + leftPad(Integer.toHexString(getColorInt(color)), 6) + leftPad(Integer.toHexString(getColorAlphaInt(color)), 2);
    }

    /// One `rgb()` channel: `50%` is half of 255, which getIntegerValue() read as 0, so every
    /// percentage color came out black.
    private static int rgbChannel(ScaledUnit channel) {
        if (channel.getLexicalUnitType() == LexicalUnit.SAC_PERCENTAGE) {
            return clampChannel(Math.round(channel.getFloatValue() * 255f / 100f));
        }
        return clampChannel(channel.getIntegerValue());
    }

    /// Out of range is clamped, as CSS specifies: `200%` or `300` is 255, not a value `%02X`
    /// would write as three digits, breaking the six-digit color.
    private static int clampChannel(int value) {
        return Math.max(0, Math.min(255, value));
    }

    static String getColorString(LexicalUnit color) {
        return getColorString(color, false);
    }
    static String getColorString(LexicalUnit color, boolean premultiplied) {
        if (color == null) return null;
        switch (color.getLexicalUnitType()) {
            case LexicalUnit.SAC_IDENT:
            case LexicalUnit.SAC_STRING_VALUE:
            case LexicalUnit.SAC_ATTR:
                // Flute reports bare identifiers inside non-special-cased
                // gradient functions (conic-gradient, repeating-*-gradient)
                // as SAC_ATTR with stringValue = "attr(red)". Treat them the
                // same as SAC_IDENT - the existing attr(...) unwrap below
                // handles the wrapper either way.
                String colorStr = color.getStringValue();
                if ("none".equals(colorStr)) {
                    return null;
                }
                if (colorStr.startsWith("attr(")) {
                    colorStr = colorStr.substring(colorStr.indexOf("(")+1, colorStr.lastIndexOf(")"));
                }
                if (colorStr.startsWith("color")) {
                    colorStr = colorStr.replace("color", "rgb");
                }
                Color c = Color.web(colorStr);
                return String.format( "%02X%02X%02X",
                        (int)( c.getRed() * 255 ),
                        (int)( c.getGreen() * 255 ),
                        (int)( c.getBlue() * 255 ) );

            case LexicalUnit.SAC_RGBCOLOR: {
                ScaledUnit red = (ScaledUnit)color.getParameters();
                ScaledUnit green = (ScaledUnit)red.getNextLexicalUnit();
                if (green.getLexicalUnitType() == LexicalUnit.SAC_OPERATOR_COMMA)
                    green = (ScaledUnit)green.getNextLexicalUnit();
                ScaledUnit blue = (ScaledUnit)green.getNextLexicalUnit();
                if (blue.getLexicalUnitType() == LexicalUnit.SAC_OPERATOR_COMMA) {
                    blue = (ScaledUnit)blue.getNextLexicalUnit();
                }
                return String.format( "%02X%02X%02X",
                        rgbChannel(red),
                        rgbChannel(green),
                        rgbChannel(blue));

            }
            case LexicalUnit.SAC_FUNCTION: {
                if ("cn1rgb".equals(color.getFunctionName()) || "rgb".equals(color.getFunctionName()) || "cn1rgba".equals(color.getFunctionName()) || "rgba".equals(color.getFunctionName())) {
                    // If the value didn't have alpha, then we don't premultiply
                    if ("cn1rgb".equals(color.getFunctionName()) || "rgb".equals(color.getFunctionName())) premultiplied = false;
                    ScaledUnit red = (ScaledUnit)color.getParameters();
                    ScaledUnit green = (ScaledUnit)red.getNextLexicalUnit();
                    if (green == null) {
                        throw new RuntimeException("Failed to parse color "+color+".  Received null value for green parameter: "+color);
                    }
                    if (green.getLexicalUnitType() == LexicalUnit.SAC_OPERATOR_COMMA) {
                        green = (ScaledUnit) green.getNextLexicalUnit();
                    }
                    if (green == null) {
                        throw new RuntimeException("Failed to parse color "+color+".  Received null value for green parameter: "+color);
                    }
                    ScaledUnit blue = (ScaledUnit)green.getNextLexicalUnit();
                    if (blue == null) {
                        throw new RuntimeException("Failed to parse color "+color+".  Received null value for blue parameter: "+color);
                    }
                    if (blue.getLexicalUnitType() == LexicalUnit.SAC_OPERATOR_COMMA) {
                        blue = (ScaledUnit)blue.getNextLexicalUnit();
                    }
                    if (blue == null) {
                        throw new RuntimeException("Failed to parse color "+color+".  Received null value for blue parameter: "+color);
                    }


                    ScaledUnit alpha = null;
                    if (premultiplied) {


                        alpha = (ScaledUnit) blue.getNextLexicalUnit();
                        if (alpha == null) {
                            throw new RuntimeException("Failed to parse color " + color + ". Received null alpha parameter:" + color);
                        }
                        if (alpha.getLexicalUnitType() == LexicalUnit.SAC_OPERATOR_COMMA) {
                            alpha = (ScaledUnit) alpha.getNextLexicalUnit();
                        }
                        if (alpha == null) {
                            throw new RuntimeException("Failed to parse color " + color + ". Received null alpha parameter:" + color);
                        }
                    }
                    int r = (int)(rgbChannel(red) * (premultiplied?(1-alpha.getNumericValue()):1));
                    int g = (int)(rgbChannel(green) * (premultiplied?(1-alpha.getNumericValue()):1));
                    int b = (int)(rgbChannel(blue) * (premultiplied?(1-alpha.getNumericValue()):1));


                    return String.format( "%02X%02X%02X",
                            r,
                            g,
                            b);
                }
            }
            default:
                throw new RuntimeException("Unsupported color type "+color.getLexicalUnitType());
        }
    }

    static String getColorString_old(LexicalUnit color) {
        
        if (color == null) {
                return null;
            }
            switch (color.getLexicalUnitType()) {
                case LexicalUnit.SAC_IDENT:
                case LexicalUnit.SAC_RGBCOLOR: {
                    String colorStr = color.getStringValue();
                    if (colorStr == null) {
                        colorStr = ""+color;
                        colorStr = colorStr.replace("color", "rgb");
                    }
                    if (colorStr.startsWith("attr(")) {
                        colorStr = colorStr.substring(colorStr.indexOf("(")+1, colorStr.lastIndexOf(")"));
                    }
                    if (colorStr.startsWith("color")) {
                        colorStr = colorStr.replace("color", "rgb");
                    }
                    if ("none".equals(colorStr)) {
                        return null;
                    }
                    
                    Color c = Color.web(colorStr);
                    return String.format( "%02X%02X%02X",
                    (int)( c.getRed() * 255 ),
                    (int)( c.getGreen() * 255 ),
                    (int)( c.getBlue() * 255 ) );
                    
                }
                case LexicalUnit.SAC_FUNCTION: {
                    if ("rgba".equals(color.getFunctionName()) || "cn1rgba".equals(color.getFunctionName()) || "cn1rgb".equals(color.getFunctionName())) {
                       
                        Color c = Color.web(color+"");
                        return String.format( "%02X%02X%02X",
                            (int)( c.getRed() * 255 ),
                            (int)( c.getGreen() * 255 ),
                            (int)( c.getBlue() * 255 ) );
                    }
                }
                default: 
                    throw new RuntimeException("Unsupported color type "+color.getLexicalUnitType());
            }
        
    }
    
    private int getPreviewScreenWidth() {
        return (int)currentDpi * 2;
    }
    
    private int getPreviewScreenHeight() {
        return (int)currentDpi * 3;
    }
    
    private static List<String> getMediaPrefixes(SACMediaList l) {
        
        int len = l == null ? 0 : l.getLength();
        if (len == 0) {
            ArrayList<String> out = new ArrayList<String>();
            out.add("");
            return out;
        }
        ArrayList<String> out = new ArrayList<String>();
        ArrayList<String> platforms = new ArrayList<String>();
        ArrayList<String> densities = new ArrayList<String>();
        ArrayList<String> types = new ArrayList<String>();
        for (int i=0; i<len; i++) {
            String key = l.item(i);
            if (key.startsWith("platform-")) {
                platforms.add(key);
            } else if (key.startsWith("density-")) {
                densities.add(key);
            } else if (key.startsWith("device-")) {
                types.add(key);
            }
        }
        if (!platforms.isEmpty()) {
            for (String platform : platforms) {
                if (densities.isEmpty()) {
                    out.add(platform);
                } else {
                    for (String density : densities) {
                        out.add(platform+"-"+density);
                    }
                }
            }
        } else {
            if (densities.isEmpty()) {
                out.add("");
            } else {
                for (String density : densities) {
                    out.add(density);
                }
            }
        }
        if (!types.isEmpty()) {
            int outLen = out.size();
            for (String type: types) {
                for (int i=0; i<outLen; i++) {
                    String curr = out.get(i);
                    if (curr.isEmpty()) {
                        out.set(i, type);
                    } else {
                        out.set(i, type+"-"+curr);
                    }
                }
            }
        }
        return out;
    }

    private static String transformDarkModeMediaQueries(String css) {
        StringBuilder out = new StringBuilder();
        int len = css.length();
        int pos = 0;
        while (pos < len) {
            int mediaPos = indexOfOutsideComments(css, "@media", pos);
            if (mediaPos < 0) {
                out.append(css.substring(pos));
                break;
            }
            out.append(css.substring(pos, mediaPos));
            int open = css.indexOf('{', mediaPos);
            if (open < 0) {
                out.append(css.substring(mediaPos));
                break;
            }
            String query = css.substring(mediaPos + "@media".length(), open).trim().toLowerCase();
            int close = findMatchingBrace(css, open);
            if (close < 0) {
                out.append(css.substring(mediaPos));
                break;
            }
            String block = css.substring(open + 1, close);
            if (query.indexOf("prefers-color-scheme") > -1 && query.indexOf("dark") > -1) {
                out.append(prefixSelectorsWithDark(block));
            } else {
                out.append(css.substring(mediaPos, close + 1));
            }
            pos = close + 1;
        }
        return out.toString();
    }

    private static String prefixSelectorsWithDark(String block) {
        StringBuilder out = new StringBuilder();
        int len = block.length();
        int pos = 0;
        while (pos < len) {
            // Whitespace and `/* ... */` block comments are pass-through:
            // they're emitted verbatim and consumed BEFORE the next selector
            // string is captured. Without this, a comment immediately
            // preceding a rule like `/* note */ Form { ... }` would be
            // treated as part of the selector text and prefixed as
            // `CN1DARK_/* note */ Form`, which Flute then rejects as a
            // malformed selector and silently drops the entire rule.
            while (pos < len && Character.isWhitespace(block.charAt(pos))) {
                out.append(block.charAt(pos));
                pos++;
            }
            if (pos >= len) {
                break;
            }
            if (pos + 1 < len && block.charAt(pos) == '/' && block.charAt(pos + 1) == '*') {
                int commentEnd = block.indexOf("*/", pos + 2);
                if (commentEnd < 0) {
                    out.append(block.substring(pos));
                    break;
                }
                out.append(block, pos, commentEnd + 2);
                pos = commentEnd + 2;
                continue;
            }
            int open = block.indexOf('{', pos);
            if (open < 0) {
                out.append(block.substring(pos));
                break;
            }
            int close = findMatchingBrace(block, open);
            if (close < 0) {
                out.append(block.substring(pos));
                break;
            }
            String selectors = block.substring(pos, open);
            out.append(toDarkSelectors(selectors)).append('{').append(block.substring(open + 1, close)).append('}');
            pos = close + 1;
        }
        return out.toString();
    }

    /// SAC / Flute rejects `$` as a selector-name starter, so we can't
    /// emit `$DarkButton { ... }` directly or the parser silently drops
    /// the whole rule with a "Skipping" warning. Emit a Flute-valid
    /// identifier prefix (`CN1DARK_`) here and rename the elements back
    /// to `$Dark...` in `renameDarkElements` after parsing completes.
    static final String DARK_PLACEHOLDER = "CN1DARK_";

    private static String toDarkSelectors(String selectors) {
        StringBuilder out = new StringBuilder();
        String[] parts = selectors.split(",");
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                out.append(',');
            }
            String selector = parts[i].trim();
            if (selector.length() == 0 || selector.startsWith("$Dark") || selector.startsWith(DARK_PLACEHOLDER)) {
                out.append(parts[i]);
                continue;
            }
            int pseudoPos = selector.indexOf(':');
            int classPos = selector.indexOf('.');
            int statePos = -1;
            if (pseudoPos > -1 && classPos > -1) {
                statePos = Math.min(pseudoPos, classPos);
            } else if (pseudoPos > -1) {
                statePos = pseudoPos;
            } else if (classPos > -1) {
                statePos = classPos;
            }
            String base = statePos > -1 ? selector.substring(0, statePos) : selector;
            String suffix = statePos > -1 ? selector.substring(statePos) : "";
            if ("*".equals(base) || base.length() == 0) {
                base = "Component";
            }
            out.append(DARK_PLACEHOLDER).append(base).append(suffix);
        }
        return out.toString();
    }

    /// After the Flute parser populates `theme.elements` with keys like
    /// `CN1DARK_Button`, rename them to `$DarkButton` so `updateResources`
    /// emits the proper `$Dark<UIID>.fgColor` entries the runtime UIManager
    /// consults via `shouldUseDarkStyle`.
    private static void renameDarkElements(CSSTheme theme) {
        if (theme == null || theme.elements == null) {
            return;
        }
        LinkedHashMap<String, Element> renamed = new LinkedHashMap<String, Element>();
        boolean changed = false;
        for (Map.Entry<String, Element> e : theme.elements.entrySet()) {
            String k = e.getKey();
            if (k != null && k.startsWith(DARK_PLACEHOLDER)) {
                renamed.put("$Dark" + k.substring(DARK_PLACEHOLDER.length()), e.getValue());
                changed = true;
            } else {
                renamed.put(k, e.getValue());
            }
        }
        if (changed) {
            theme.elements = renamed;
            inheritLightStyles(theme);
        }
    }

    /// A rule inside `@media (prefers-color-scheme: dark)` restates only what
    /// changes in dark mode, as it would in a browser. The runtime layers
    /// `$DarkX` over `X` key by key, but a border is ONE key computed from
    /// several properties: `X { border: 1px solid #ccc; border-radius: 2mm }`
    /// with a dark `X { border: 1px solid #333 }` compiled to a square line
    /// border, because the dark element alone had no radius. So a dark rule
    /// (or state) that sets a border and no radius takes the light rule's
    /// radius. Only the radius: inheriting the whole light rule was tried and
    /// changed thousands of keys in the shipped native themes, e.g. a light
    /// `.pressed` colour overriding the dark base colour.
    private static void inheritLightStyles(CSSTheme theme) {
        for (Map.Entry<String, Element> e : theme.elements.entrySet()) {
            String k = e.getKey();
            if (k == null || !k.startsWith("$Dark")) {
                continue;
            }
            Element light = theme.elements.get(k.substring("$Dark".length()));
            Element dark = e.getValue();
            if (light == null || dark == null || light == dark) {
                continue;
            }
            inheritRadius(dark, light, light);
            inheritRadius(dark.unselected, light.unselected, light);
            inheritRadius(dark.selected, light.selected, light);
            inheritRadius(dark.pressed, light.pressed, light);
            inheritRadius(dark.hover, light.hover, light);
            inheritRadius(dark.disabled, light.disabled, light);
        }
    }

    private static final String[] RADIUS_KEYS = {
        "cn1-border-top-left-radius-x", "cn1-border-top-right-radius-x",
        "cn1-border-bottom-left-radius-x", "cn1-border-bottom-right-radius-x",
        "cn1-border-top-left-radius-y", "cn1-border-top-right-radius-y",
        "cn1-border-bottom-left-radius-y", "cn1-border-bottom-right-radius-y"
    };

    private static void inheritRadius(Element dark, Element lightState, Element lightBase) {
        if (dark == null) {
            return;
        }
        boolean setsBorder = false;
        for (Object key : dark.style.keySet()) {
            String n = String.valueOf(key);
            if (n.startsWith("cn1-border-") && n.contains("-radius-")) {
                return;
            }
            if (n.startsWith("border-") && n.endsWith("-style")) {
                setsBorder = true;
            }
        }
        if (!setsBorder) {
            return;
        }
        Element from = lightState != null && hasRadius(lightState) ? lightState : lightBase;
        for (String rk : RADIUS_KEYS) {
            Object v = from.style.get(rk);
            if (v != null) {
                dark.style.put(rk, v);
            }
        }
    }

    private static boolean hasRadius(Element el) {
        for (String rk : RADIUS_KEYS) {
            if (el.style.get(rk) != null) {
                return true;
            }
        }
        return false;
    }

    /// Finds the next occurrence of `needle` in `css` starting at `fromPos`,
    /// skipping over any `/* ... */` block-comment regions. Used by the
    /// dark-mode rewriter so a literal "@media" token documented inside a
    /// header comment isn't mistaken for a real media block.
    private static int indexOfOutsideComments(String css, String needle, int fromPos) {
        int len = css.length();
        int pos = fromPos;
        while (pos < len) {
            int commentStart = css.indexOf("/*", pos);
            int hit = css.indexOf(needle, pos);
            if (hit < 0) {
                return -1;
            }
            if (commentStart < 0 || hit < commentStart) {
                return hit;
            }
            int commentEnd = css.indexOf("*/", commentStart + 2);
            if (commentEnd < 0) {
                // Unterminated comment - everything from here on is comment.
                return -1;
            }
            pos = commentEnd + 2;
        }
        return -1;
    }

    /// Checks whether the supplied `currSelectors` currently parsing
    /// declarations is the special `#Constants` pseudo-element CN1
    /// themes use to declare theme constants (rather than UIID styling
    /// rules). Used by the `cn1--&lt;name&gt;` short-circuit in `property_`
    /// to decide whether to ALSO emit the declaration as a `@&lt;name&gt;`
    /// theme constant - so a user theme.css can override a native
    /// theme's bound palette purely from CSS.
    private static boolean isInsideConstantsBlock(SelectorList currSelectors) {
        if (currSelectors == null) {
            return false;
        }
        int len = currSelectors.getLength();
        for (int i = 0; i < len; i++) {
            Selector sel = currSelectors.item(i);
            if (sel.getSelectorType() != Selector.SAC_CONDITIONAL_SELECTOR) {
                continue;
            }
            ConditionalSelector csel = (ConditionalSelector) sel;
            if (csel.getCondition().getConditionType() != Condition.SAC_ID_CONDITION) {
                continue;
            }
            AttributeCondition acond = (AttributeCondition) csel.getCondition();
            if ("Constants".equalsIgnoreCase(acond.getValue())) {
                return true;
            }
        }
        return false;
    }

    private static int findMatchingBrace(String css, int openPos) {
        int depth = 0;
        int len = css.length();
        for (int i = openPos; i < len; i++) {
            char c = css.charAt(i);
            if (c == '/' && css.startsWith("/*", i)) {
                // a brace in a comment or a text closes nothing
                int end = css.indexOf("*/", i + 2);
                i = end < 0 ? len : end + 1;
            } else if (c == '"' || c == '\'') {
                for (i++; i < len && css.charAt(i) != c; i++) {
                    if (css.charAt(i) == '\\') {
                        i++;
                    }
                }
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }
    
    public static CSSTheme load(URL uri) throws IOException {
        try {
            System.setProperty("org.w3c.css.sac.parser", "org.w3c.flute.parser.Parser");
            InputSource source = new InputSource();
            InputStream stream = uri.openStream();
            String stringContents = Util.readToString(stream);

            // Inline @import before anything else looks at the text, so the
            // rewrites below and the parser see one complete stylesheet.
            Set<File> importedFiles = new LinkedHashSet<File>();
            if ("file".equals(uri.getProtocol())) {
                try {
                    stringContents = CssImports.inline(new File(uri.toURI()), stringContents, importedFiles);
                } catch (java.net.URISyntaxException ex) {
                    throw new IOException("Cannot resolve @import against " + uri, ex);
                }
            }

            stringContents = transformDarkModeMediaQueries(stringContents);

            // The flute parser chokes on properties beginning with -- so we need to replace these with cn1 prefix
            // for CSS variable support.
            stringContents = stringContents.replaceAll("([\\(\\W])(--[a-zA-Z0-9\\-]+)", "$1cn1$2");

            // Flute chokes on embedded var() functions inside an rgb or rgba function.  Hoping to support it by changing the
            // function name to cn1rgb() and cn1rgba() respectively.
            stringContents = stringContents.replaceAll("\\brgb\\(", "cn1rgb(");
            stringContents = stringContents.replaceAll("\\brgba\\(", "cn1rgba(");

            
            source.setCharacterStream(new CharArrayReader(stringContents.toCharArray()));
            source.setURI(uri.toString());
            source.setEncoding("UTF-8");
            ParserFactory parserFactory = new ParserFactory();
            
            Parser parser = parserFactory.makeParser();
            final CSSTheme theme = new CSSTheme();
            theme.baseURL = uri;
            theme.importedFiles.addAll(importedFiles);
            parser.setErrorHandler(new ErrorHandler() {

                @Override
                public void warning(CSSParseException csspe) throws CSSException {
                    
                    System.out.println("CSS Warning: "+csspe.getLocalizedMessage()+" on line "+csspe.getLineNumber()+" col: "+csspe.getColumnNumber()+" of file "+csspe.getURI());
                }

                @Override
                public void error(CSSParseException csspe) throws CSSException {
                    System.out.println("CSS Error: "+csspe.getLocalizedMessage()+" on line "+csspe.getLineNumber()+" col: "+csspe.getColumnNumber()+" of file "+csspe.getURI());
                }

                @Override
                public void fatalError(CSSParseException csspe) throws CSSException {
                    System.out.println("CSS Fatal Error: "+csspe.getLocalizedMessage()+" on line "+csspe.getLineNumber()+" col: "+csspe.getColumnNumber()+" of file "+csspe.getURI());
                }
                
            });
            //parser.setLocale(Locale.getDefault());
            parser.setDocumentHandler(new DocumentHandler() {
                Map<String,LexicalUnit> variables = new LinkedHashMap<>();
                SelectorList currSelectors;
                FontFace currFontFace;
                SACMediaList currMediaList;
                //double currentTargetDpi = 320;
                //double currentMinDpi = 120;
                //double currentMaxDpi = 640;
                //int currentScreenWidth = 1280;
                //int currentScreenHeight = 1920;
                
                @Override
                public void startDocument(InputSource is) throws CSSException {
                    //throw new UnsupportedOperationException("Not supported yet."); //To change body of generated methods, choose Tools | Templates.
                }
                
                @Override
                public void endDocument(InputSource is) throws CSSException {
                    //throw new UnsupportedOperationException("Not supported yet."); //To change body of generated methods, choose Tools | Templates.
                }
                
                @Override
                public void comment(String string) throws CSSException {
                    
                    
                }
                
                @Override
                public void ignorableAtRule(String string) throws CSSException {
                    //throw new UnsupportedOperationException("Not supported yet."); //To change body of generated methods, choose Tools | Templates.
                }
                
                @Override
                public void namespaceDeclaration(String string, String string1) throws CSSException {
                    //throw new UnsupportedOperationException("Not supported yet."); //To change body of generated methods, choose Tools | Templates.
                }
                
                @Override
                public void importStyle(String string, SACMediaList sacml, String string1) throws CSSException {
                    // Imports of a local stylesheet are inlined before the parse
                    // (CssImports), so the parser only reports one when the root
                    // is not a file. Dropping it would silently lose every rule
                    // of the imported sheet, so refuse instead.
                    throw new CSSException("@import of " + string + " is only supported from a stylesheet on the local filesystem");
                }
                
                @Override
                public void startMedia(SACMediaList sacml) throws CSSException {
                    currMediaList = sacml;
                }
                
                @Override
                public void endMedia(SACMediaList sacml) throws CSSException {
                    currMediaList = null;
                }
                
                @Override
                public void startPage(String string, String string1) throws CSSException {
                    //throw new UnsupportedOperationException("Not supported yet."); //To change body of generated methods, choose Tools | Templates.
                }
                
                @Override
                public void endPage(String string, String string1) throws CSSException {
                    //throw new UnsupportedOperationException("Not supported yet."); //To change body of generated methods, choose Tools | Templates.
                }
                
                @Override
                public void startFontFace() throws CSSException {
                    currFontFace = theme.createFontFace();
                }
                
                @Override
                public void endFontFace() throws CSSException {
                    currFontFace = null;
                }
                
                @Override
                public void startSelector(SelectorList sl) throws CSSException {
                    //throw new UnsupportedOperationException("Not supported yet."); //To change body of generated methods, choose Tools | Templates.
                    currSelectors = sl;
                    
                }
                
                @Override
                public void endSelector(SelectorList sl) throws CSSException {
                    currSelectors = null;
                }
                
                @Override
                public void property(String string, LexicalUnit lu, boolean bln) throws CSSException {
                    try {
                        property_(string, lu, bln);
                    } catch (Throwable t) {
                        if (t instanceof CSSException) {
                            throw (CSSException)t;
                        } else {
                            System.out.println("Exception occurred while parsing property "+string+" "+lu);
                            t.printStackTrace();
                            
                            throw new ParseException(t.getMessage());
                        }
                    }
                }

                private ScaledUnit last(LexicalUnit lu) {

                    while (lu.getNextLexicalUnit() != null) {
                        lu = lu.getNextLexicalUnit();
                    }
                    return (lu instanceof ScaledUnit) ? (ScaledUnit)lu : new ScaledUnit(lu, theme.currentDpi, theme.getPreviewScreenWidth(), theme.getPreviewScreenHeight());
                }

                /**
                 * Evaluates a LexicalUnit in the current parser position.  This will expand any variables.  It will
                 * continue to evaluate the next lexical unit, until it reaches the end of the current lexical unit chain.
                 * @param lu The lexical unit to evaluate.
                 * @return
                 * @throws CSSException
                 */
                private ScaledUnit evaluate(LexicalUnit lu) throws CSSException {
                    if (lu.getLexicalUnitType() == LexicalUnit.SAC_FUNCTION && "var".equals(lu.getFunctionName())) {
                        LexicalUnit parameters = lu.getParameters();
                        String varname = parameters.getStringValue();

                        LexicalUnit varVal = variables.get(varname);
                        ScaledUnit su;
                        if (varVal == null && parameters.getNextLexicalUnit() != null) {
                            varVal = parameters.getNextLexicalUnit();
                            su = evaluate(new ScaledUnit(varVal, theme.currentDpi, theme.getPreviewScreenWidth(), theme.getPreviewScreenHeight()));

                        } else if (varVal == null) {
                            su = new ScaledUnit(lu, theme.currentDpi, theme.getPreviewScreenWidth(), theme.getPreviewScreenHeight());
                        } else {
                            su = evaluate(new ScaledUnit(varVal, theme.currentDpi, theme.getPreviewScreenWidth(), theme.getPreviewScreenHeight()));
                        }
                        // Tag the resolved unit with the originating var name
                        // (sans the `cn1--` prefix the loader rewrites `--` to)
                        // so apply() can stash a runtime binding on the owning
                        // Element. We tag the head only - the chain after the
                        // var() expansion stays unbound.
                        if (su != null && varname != null) {
                            String bare = varname;
                            if (bare.startsWith("cn1--")) {
                                bare = bare.substring("cn1--".length());
                            } else if (bare.startsWith("--")) {
                                bare = bare.substring(2);
                            }
                            if (bare.length() > 0) {
                                su.bindingVarName = bare;
                            }
                        }
                        // Evaluate the variable value in case it also includes other variables that need to be evaluated.
                        //ScaledUnit su = evaluate(new ScaledUnit(varVal, theme.currentDpi, theme.getPreviewScreenWidth(), theme.getPreviewScreenHeight()));
                        LexicalUnit toAppend = lu.getNextLexicalUnit();
                        ScaledUnit last = last(su);
                        if (toAppend != null) {
                            toAppend = evaluate(toAppend);
                            last.setNextLexicalUnit(toAppend);
                            ((ScaledUnit) toAppend).setPrevLexicalUnit(last);
                        } else {
                            last.setNextLexicalUnit(null);
                        }
                        return su;
                    } else {

                        ScaledUnit su = new ScaledUnit(lu, theme.currentDpi, theme.getPreviewScreenWidth(), theme.getPreviewScreenHeight());
                        LexicalUnit nex = su.getNextLexicalUnit();
                        if (su.getParameters() != null) {
                            su.setParameters(evaluate(su.getParameters()));
                        }
                        if (nex != null) {


                            ScaledUnit snex = evaluate(nex);
                            su.setNextLexicalUnit(snex);
                            snex.setPrevLexicalUnit(su);

                        }
                        return su;

                    }


                }

                private void property_(String string, LexicalUnit _lu, boolean bln) throws CSSException {
                    if (string.startsWith("cn1--")) {

                        variables.put(string, _lu);
                        // When the `--name` declaration sits inside the
                        // `#Constants` pseudo-element, ALSO export it as a
                        // `@name` theme constant. This is the load-bearing
                        // hook that lets a user app's theme.css override a
                        // native-theme palette variable purely from CSS:
                        // the native theme declares `#Constants {
                        // --accent-color: #007aff; }` which becomes a
                        // theme constant, the user's theme.css redeclares
                        // the same `#Constants { --accent-color: #ff2d95; }`
                        // override which loads later (after the native
                        // theme is layered in via includeNativeBool=true)
                        // and overwrites the constant. UIManager's
                        // applyThemeBindings then retunes every UIID
                        // bound to that variable. Without this dual
                        // emission `--name` would only live in the
                        // parser-internal variables map and never reach
                        // the runtime.
                        if (currSelectors != null
                                && isInsideConstantsBlock(currSelectors)) {
                            String constantName = string.substring("cn1--".length());
                            if (constantName.length() > 0) {
                                // Evaluate via the same path the rest of
                                // updateResources expects: wraps raw
                                // LexicalUnitImpls into ScaledUnits so
                                // downstream getColorString() and friends
                                // see the chain shape they were written
                                // against (red/green/blue ScaledUnits
                                // for SAC_RGBCOLOR), not the raw Flute
                                // LexicalUnitImpl which would crash on
                                // the ScaledUnit cast.
                                theme.constants.put(constantName, evaluate(_lu));
                            }
                        }
                        return;
                    }

                    ScaledUnit su = evaluate(_lu);
                    if (currFontFace != null) {
                        switch (string) {
                            case "font-family" :
                                currFontFace.fontFamily = su;
                                break;
                            case "font-style" :
                                currFontFace.fontStyle = su;
                                break;
                            case "font-stretch" :
                                currFontFace.fontStretch = su;
                                break;
                            case "src" :
                                currFontFace.src = su;
                                break;
                            case "font-weight" :
                                currFontFace.fontWeight = su;
                                break;
                        }
                    } else {

                        int len = currSelectors.getLength();
                        for (int i=0; i<len; i++) {
                            Selector sel = currSelectors.item(i);
                            if (currMediaList != null) {
                                for (String mediaPrefix : getMediaPrefixes(currMediaList)) {
                                    theme.apply(mediaPrefix, sel, string, su);
                                }
                            } else {
                                theme.apply(null, sel, string, su);
                            }

                        }
                    }
                }
                
            });
            
            parser.parseStyleSheet(source);
            stream.close();
            renameDarkElements(theme);
            return theme;
        } catch (ClassNotFoundException ex) {
            Logger.getLogger(CSSTheme.class.getName()).log(Level.SEVERE, null, ex);
        } catch (IllegalAccessException ex) {
            Logger.getLogger(CSSTheme.class.getName()).log(Level.SEVERE, null, ex);
        } catch (InstantiationException ex) {
            Logger.getLogger(CSSTheme.class.getName()).log(Level.SEVERE, null, ex);
        } catch (NullPointerException ex) {
            String msg = ex.getMessage();
            if (msg != null && msg.contains("encoding properties")) {
                // This error always happens and there doesn't seem to be a way to fix it... so let's just hide
                // it .  Doesn't seem to hurt anything.
            } else {
                Logger.getLogger(CSSTheme.class.getName()).log(Level.SEVERE, "Failed to load CSS theme", ex);
            }
        } catch (ClassCastException ex) {
            Logger.getLogger(CSSTheme.class.getName()).log(Level.SEVERE, null, ex);
        }
        return null;
    }
    
    public static void main(String[] args) throws Exception {
        CSSTheme theme = CSSTheme.load(CSSTheme.class.getResource("test.css"));
        
    }
    
    
    
}
