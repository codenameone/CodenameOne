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

package com.codename1.designimport;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Stage 7: writes the form.
///
/// The output is a pair: `<Name>Base`, regenerated on every import, and `<Name>`, written
/// once and never overwritten, where the developer's code lives. The base class keeps one
/// field per meaningful component, built once, and an arrangement method per variant that
/// lays those fields out; a size change re-runs the arrangement, so a phone turning into a
/// tablet (or a desktop window being resized) re-lays the same components, keeping what the
/// user typed. The responsive levers are constants at the top of the class.
final class JavaEmitter {
    private final ImportSession session;
    private final StringBuilder fields = new StringBuilder();
    private final StringBuilder create = new StringBuilder();
    private final List<String> declared = new ArrayList<String>();
    private final Map<String, String> fieldTypes = new LinkedHashMap<String, String>();
    private int locals;
    private int unnamed;
    private boolean usesSpan;
    private boolean usesSwitch;
    private boolean usesRadio;
    private boolean radioSelected;
    private boolean usesImages;

    JavaEmitter(ImportSession session) {
        this.session = session;
    }

    String mm(double px) {
        double v = px / session.getEffectiveScale() * StyleStage.MM_PER_DP;
        return Text.num(v) + "f";
    }

    /// The sink writing one arrangement method.
    final class JavaSink implements Sink {
        final StringBuilder body = new StringBuilder();
        String contentVar;
        final DNode root;
        final double designWidth;

        JavaSink(DNode root, double designWidth) {
            this.root = root;
            this.designWidth = designWidth;
        }

        @Override
        public Object leaf(DNode n, DNode parent) {
            String f = n.fieldName;
            if (f == null) {
                f = "part" + (++unnamed);
                n.fieldName = f;
            }
            if (!declared.contains(f)) {
                declared.add(f);
                declareLeaf(n, parent, f);
            }
            return "take(" + f + ")";
        }

        @Override
        public Object container(DNode n, int columns) {
            String v = n == root ? "root" : "c" + (++locals); // NOPMD CompareObjectsWithEquals - identity
            String layout;
            switch (n.layout) {
                case BOX_X:
                    layout = n.centerMain ? "BoxLayout.xCenter()" : "new BoxLayout(BoxLayout.X_AXIS)";
                    break;
                case BORDER:
                    layout = n.centerAbsolute ? "BorderLayout.absolute()" : "new BorderLayout()";
                    break;
                case GRID: {
                    double cell = (n.w - n.padding[1] - n.padding[3]) / Math.max(1, n.columns);
                    boolean adaptive = !n.fixedColumns && (n.align == DNode.Align.FILL || n.w >= designWidth * 0.8);
                    String cols = adaptive ? "columns(widthMm * " + Text.num(n.w / designWidth) + "f, " + mm(cell)
                            + ", " + mm(n.gap) + ", " + n.columns + ", " + n.children.size() + ")" : String.valueOf(n.columns);
                    body.append("        int ").append(v).append("Cols = ").append(cols).append(";\n");
                    layout = "new GridLayout((" + n.children.size() + " + " + v + "Cols - 1) / " + v + "Cols, " + v + "Cols)";
                    break;
                }
                case LAYERED:
                    layout = "new LayeredLayout()";
                    break;
                case FLOW:
                    layout = "new FlowLayout()";
                    break;
                default:
                    layout = n.centerMain ? "BoxLayout.yCenter()" : "new BoxLayout(BoxLayout.Y_AXIS)";
            }
            body.append("        Container ").append(v).append(" = new Container(").append(layout).append(", ")
                    .append(Text.javaString(n.uiid == null ? "Container" : n.uiid)).append(");\n");
            if (n.fieldName != null && n.role != DNode.Role.SCREEN) {
                body.append("        ").append(v).append(".setName(").append(Text.javaString(n.fieldName)).append(");\n");
            }
            if (n.imageBackground && n.imageName != null) {
                usesImages = true;
                body.append("        background(").append(v).append(", ").append(Text.javaString(n.imageName)).append(");\n");
            }
            boolean content = n.role == DNode.Role.SCREEN || n.scrolls && "CENTER".equals(n.slot);
            if (n.scrolls) {
                body.append("        ").append(v).append(".setScrollableY(SCROLLABLE);\n");
            }
            if (n.scrollX) {
                body.append("        ").append(v).append(".setScrollableX(true);\n");
            }
            if (content && (contentVar == null || n != root)) { // NOPMD CompareObjectsWithEquals - identity
                contentVar = v;
            }
            return v;
        }

        @Override
        public void add(Object parent, DNode parentNode, Object child, DNode childNode, String constraint,
                        double[] margins, int wrap) {
            String c = (String) child;
            if (wrap != 0) {
                c = (wrap == 2 ? "FlowLayout.encloseCenter(" : wrap == 3 ? "FlowLayout.encloseRight(" : wrap == 4
                        ? "BoxLayout.encloseYCenter(" : wrap == 5 ? "BoxLayout.encloseY(" : "FlowLayout.encloseIn(")
                        + c + ")";
            }
            // Always set, zeros included: the arrangements share their components, so a
            // margin one of them sets must not stay behind in another (LiveSink does the same).
            {
                c = "margin(" + c + ", " + mm(margins[0]) + ", " + mm(margins[1]) + ", " + mm(margins[2]) + ", "
                        + mm(margins[3]) + ")";
            }
            body.append("        ").append(parent).append(".add(");
            if (constraint != null) {
                body.append("BorderLayout.").append(constraint).append(", ");
            }
            body.append(c).append(");\n");
        }

        @Override
        public void layered(Object parent, Object child, double[] insets) {
            String c = (String) child;
            if (c.startsWith("take(")) {
                c = c.substring(5, c.length() - 1);
            }
            body.append("        ((LayeredLayout) ").append(parent).append(".getLayout()).setInsets(").append(c)
                    .append(", ").append(Text.javaString(inset(insets[0]) + " " + inset(insets[1]) + " "
                    + inset(insets[2]) + " " + inset(insets[3]))).append(");\n");
        }

        @Override
        public void overlay(Object scrim, DNode n) {
            String c = (String) scrim;
            body.append("        // \"").append(plain(n.name == null ? n.id : n.name))
                    .append("\" dims the form under a popup; a tap outside the popup closes it.\n");
            body.append("        ").append(c).append(".addPointerReleasedListener(e -> {\n");
            body.append("            if (").append(c).append(".getComponentAt(e.getX(), e.getY()) == ").append(c).append(") {\n");
            body.append("                ").append(c).append(".setVisible(false);\n");
            body.append("                ").append(c).append(".getParent().repaint();\n");
            body.append("            }\n");
            body.append("        });\n");
        }

        /// Letters, digits and spaces only, for a comment.
        private String plain(String s) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < s.length(); i++) {
                char ch = s.charAt(i);
                b.append(ch < 128 && (Character.isLetterOrDigit(ch) || ch == ' ') ? ch : ' ');
            }
            return b.toString().trim();
        }

        private String inset(double px) {
            if (px < 0) {
                return "auto";
            }
            String m = mm(px);
            return m.substring(0, m.length() - 1) + "mm";
        }
    }

    private void declareLeaf(DNode n, DNode parent, String f) {
        DNode t = StyleStage.textChild(n);
        String text = t == null ? "" : t.text;
        String type;
        String init;
        boolean tab = parent != null && parent.role == DNode.Role.TABS;
        DNode icon = firstPicture(n);
        DNode icon0 = icon;
        if (n.role == DNode.Role.CHECKBOX && icon != null && LiveSink.boxLike(icon, t)) {
            // The drawn square is the check box's own box, which the theme draws.
            icon = null;
        }
        if (tab || n.role == DNode.Role.BUTTON) {
            type = "Button";
            init = "new Button(" + Text.javaString(text) + ")";
        } else if (n.role == DNode.Role.TEXT_FIELD) {
            type = "TextField";
            init = "new TextField(\"\", " + Text.javaString(text) + ", 20, TextField.ANY)";

        } else if (n.role == DNode.Role.SWITCH) {
            type = "Switch";
            init = "new Switch()";
            usesSwitch = true;
        } else if (n.role == DNode.Role.CHECKBOX && n.radio) {
            type = "RadioButton";
            init = "RadioButton.createToggle(" + Text.javaString(text) + ", radios)";
            radioSelected = icon != null && !LiveSink.boxLike(icon, t);
            icon = null;
            if (!usesRadio) {
                // One set per form: a design with two sets of choices on one screen is rare,
                // and splitting this group is a one-line edit in the subclass.
                fields.append("    protected final ButtonGroup radios = new ButtonGroup();\n");
            }
            usesRadio = true;
        } else if (n.role == DNode.Role.CHECKBOX) {
            type = "CheckBox";
            // A control the design draws itself keeps its drawing: a toggle shows the picture
            // and no check box graphic of the theme's.
            init = icon != null ? "CheckBox.createToggle(" + Text.javaString(text) + ")"
                    : "new CheckBox(" + Text.javaString(text) + ")";
        } else if (n.role == DNode.Role.LABEL && n.multiline) {
            type = "SpanLabel";
            init = "new SpanLabel(" + Text.javaString(n.text) + ")";
            usesSpan = true;
        } else if (n.role == DNode.Role.LABEL) {
            type = "Label";
            init = "new Label(" + Text.javaString(n.text) + ")";
        } else if (n.role == DNode.Role.DIVIDER || LiveSink.bare(n)) {
            type = "Container";
            init = "new Container()";
        } else {
            type = "Label";
            init = "new Label()";
        }
        fieldTypes.put(f, type);
        fields.append("    protected ").append(type).append(' ').append(f).append(";\n");
        create.append("        ").append(f).append(" = ").append(init).append(";\n");
        if ("SpanLabel".equals(type)) {
            create.append("        ").append(f).append(".setTextUIID(").append(Text.javaString(n.uiid)).append(");\n");
        } else if (n.uiid != null) {
            create.append("        ").append(f).append(".setUIID(").append(Text.javaString(n.uiid)).append(");\n");
        }
        create.append("        ").append(f).append(".setName(").append(Text.javaString(f)).append(");\n");
        if ("TextField".equals(type) && n.uiid != null && t != null) {
            create.append("        ").append(f).append(".getHintLabel().setUIID(").append(Text.javaString(n.uiid + "Hint"))
                    .append(");\n");
        }
        DNode picture = n.imageName != null ? n : icon;
        if ("Switch".equals(type)) {
            int[] ink = LiveSink.switchInk(n);
            create.append("        switchInk(").append(f).append(", 0x").append(Integer.toHexString(ink[0])).append(", 0x")
                    .append(Integer.toHexString(ink[1])).append(");\n");
        }
        if ("TextField".equals(type) && n.multiline) {
            create.append("        ").append(f).append(".setSingleLineTextArea(false);\n");
            create.append("        ").append(f).append(".setRows(").append(LiveSink.rows(n)).append(");\n");
            create.append("        ").append(f).append(".setGrowByContent(false);\n");
            // The text, and with it the hint, starts at the top as the design draws it.
            create.append("        ").append(f).append(".setVerticalAlignment(Component.TOP);\n");
        }
        if ("RadioButton".equals(type)) {
            picture = null;
            int[] ink = LiveSink.radioInk(n);
            create.append("        radioIcons(").append(f).append(", ").append(mm(icon0 == null ? n.h : icon0.h))
                    .append(", 0x").append(Integer.toHexString(ink[0])).append(", 0x").append(Integer.toHexString(ink[1]))
                    .append(");\n");
            if (radioSelected) {
                create.append("        ").append(f).append(".setSelected(true);\n");
            }
        }
        if (picture != null && picture.imageName != null && !"Container".equals(type) && !"Switch".equals(type)
                && !"TextField".equals(type) && !"SpanLabel".equals(type)) {
            usesImages = true;
            create.append("        ").append(f).append(".setIcon(image(").append(Text.javaString(picture.imageName))
                    .append(", ").append(mm(picture.w)).append(", ").append(mm(picture.h)).append("));\n");
        }
        if (tab) {
            create.append("        ").append(f).append(".setTextPosition(Component.BOTTOM);\n");
        }
    }

    private static DNode firstPicture(DNode n) {
        for (int i = 0; i < n.children.size(); i++) {
            DNode c = n.children.get(i);
            if (c.imageName != null) {
                return c;
            }
            DNode d = firstPicture(c);
            if (d != null) {
                return d;
            }
        }
        return null;
    }

    /// The base class source.
    String base(String className) {
        List<ImportSession.Variant> vs = session.byWidth();
        List<String> methods = new ArrayList<String>();
        List<ImportSession.Variant> built = new ArrayList<ImportSession.Variant>();
        StringBuilder build = new StringBuilder();
        for (int i = 0; i < vs.size(); i++) {
            ImportSession.Variant v = vs.get(i);
            if (v.root == null) {
                continue;
            }
            JavaSink sink = new JavaSink(v.root, v.width);
            locals = 0;
            new FormWalker(session, sink, v.width, v.width).walk(v.root);
            String m = vs.size() == 1 ? "build" : "build" + Text.pascal(Text.lower(v.kind.name()));
            methods.add(m);
            built.add(v);
            build.append("    /// The ").append(Text.lower(v.kind.name())).append(" arrangement, from \"")
                    .append(comment(v.root.name)).append("\" (").append(Text.num(v.width)).append(" x ")
                    .append(Text.num(v.height)).append(" design px).\n");
            build.append("    protected Container ").append(m).append("(float widthMm) {\n");
            build.append(sink.body);
            build.append("        content = ").append(sink.contentVar == null ? "root" : sink.contentVar).append(";\n");
            build.append("        return root;\n    }\n\n");
        }
        StringBuilder sb = new StringBuilder();
        sb.append("package ").append(session.packageName).append(";\n\n");
        sb.append("import com.codename1.ui.*;\n");
        sb.append("import com.codename1.ui.events.ActionEvent;\n");
        sb.append("import com.codename1.ui.events.ActionListener;\n");
        sb.append("import com.codename1.ui.layouts.*;\n");
        sb.append("import com.codename1.ui.plaf.Border;\n");
        sb.append("import com.codename1.ui.plaf.Style;\n");
        if (usesSpan) {
            sb.append("import com.codename1.components.SpanLabel;\n");
        }
        if (usesSwitch) {
            sb.append("import com.codename1.components.Switch;\n");
        }
        if (usesImages) {
            sb.append("import java.io.IOException;\nimport java.io.InputStream;\n");
        }
        sb.append("\n/// Generated by Codename One Design Import from ").append(comment(session.getSourceName()))
                .append(".\n///\n/// Regenerating the import overwrites this class. Put your own code in [")
                .append(className).append("], which extends it.\n");
        sb.append("public class ").append(className).append("Base extends Form {\n");
        sb.append("    // Responsive levers. The importer writes them from its options; change them here or there.\n");
        sb.append("    /// Content is never wider than this, and is centred when the screen is; 0 turns it off.\n");
        sb.append("    protected static final float MAX_CONTENT_WIDTH_MM = ")
                .append(Text.num(session.contentCapDp() * StyleStage.MM_PER_DP)).append("f;\n");
        sb.append("    /// The content scrolls when it is taller than the screen.\n");
        sb.append("    protected static final boolean SCROLLABLE = ").append(session.scrollable).append(";\n");
        sb.append("    /// Grids keep their design cell width and gain or lose columns with the screen.\n");
        sb.append("    protected static final boolean ADAPTIVE_GRID = ").append(session.adaptiveGrid).append(";\n");
        for (int i = 1; i < built.size(); i++) {
            String kind = built.get(i).kind.name();
            sb.append("    /// At or above this width the ").append(Text.lower(kind)).append(" arrangement is used.\n");
            sb.append("    protected static final float ").append(kind).append("_BREAKPOINT_MM = ")
                    .append(Text.num(session.minWidthDp(built.get(i).kind) * StyleStage.MM_PER_DP)).append("f;\n");
        }
        sb.append('\n');
        sb.append(fields);
        sb.append("    /// The container that is held to MAX_CONTENT_WIDTH_MM.\n");
        sb.append("    protected Container content;\n");
        sb.append("    private float arrangedWidthMm = -1;\n\n");
        sb.append("    public ").append(className).append("Base() {\n");
        sb.append("        super(new BorderLayout());\n");
        sb.append("        setScrollable(false);\n");
        sb.append("        getTitleArea().setUIID(\"Container\");\n");
        sb.append("        getContentPane().setUIID(\"Container\");\n");
        sb.append("        createComponents();\n");
        sb.append("        arrange();\n");
        sb.append("        addSizeChangedListener(new ActionListener() {\n");
        sb.append("            public void actionPerformed(ActionEvent evt) {\n");
        sb.append("                arrange();\n");
        sb.append("            }\n");
        sb.append("        });\n");
        sb.append("    }\n\n");
        sb.append("    /// Creates every component once; the arrangements only lay them out.\n");
        sb.append("    protected void createComponents() {\n").append(create).append("    }\n\n");
        sb.append("    /// Lays the components out for the current width. Runs again whenever the size changes.\n");
        sb.append("    protected void arrange() {\n");
        // The form's own width once it has one: a form in a window or beside another pane is
        // narrower than the display. The display's before the first layout.
        sb.append("        int widthPx = getWidth() > 0 ? getWidth() : CN.getDisplayWidth();\n");
        sb.append("        float widthMm = widthPx / (float) CN.convertToPixels(1f);\n");
        sb.append("        if (Math.abs(widthMm - arrangedWidthMm) < 1) {\n            return;\n        }\n");
        sb.append("        arrangedWidthMm = widthMm;\n");
        sb.append("        removeAll();\n");
        if (methods.size() > 1) {
            // The widest arrangement whose breakpoint the screen reaches.
            sb.append("        Container root;\n");
            for (int i = methods.size() - 1; i > 0; i--) {
                sb.append(i == methods.size() - 1 ? "        if" : " else if").append(" (widthMm >= ")
                        .append(built.get(i).kind.name()).append("_BREAKPOINT_MM) {\n            root = ")
                        .append(methods.get(i)).append("(widthMm);\n        }");
            }
            sb.append(" else {\n            root = ").append(methods.get(0)).append("(widthMm);\n        }\n");
        } else if (methods.size() == 1) {
            sb.append("        Container root = ").append(methods.get(0)).append("(widthMm);\n");
        } else {
            sb.append("        Container root = new Container();\n");
        }
        sb.append("        if (MAX_CONTENT_WIDTH_MM > 0 && content != null && widthMm > MAX_CONTENT_WIDTH_MM) {\n");
        sb.append("            float side = (widthMm - MAX_CONTENT_WIDTH_MM) / 2;\n");
        sb.append("            Style s = content.getAllStyles();\n");
        sb.append("            s.setPaddingUnit(Style.UNIT_TYPE_DIPS);\n");
        sb.append("            s.setPadding(Component.LEFT, s.getPaddingLeftNoRTL() / (float) CN.convertToPixels(1f) + side);\n");
        sb.append("            s.setPadding(Component.RIGHT, s.getPaddingRightNoRTL() / (float) CN.convertToPixels(1f) + side);\n");
        sb.append("        }\n");
        sb.append("        add(BorderLayout.CENTER, root);\n");
        sb.append("        revalidate();\n");
        sb.append("    }\n\n");
        sb.append(build);
        // Helpers.
        sb.append("    /// Detaches a component from the previous arrangement so the next one can add it.\n");
        sb.append("    protected static <T extends Component> T take(T c) {\n");
        sb.append("        if (c.getParent() != null) {\n            c.remove();\n        }\n        return c;\n    }\n\n");
        sb.append("    /// Sets margins in millimetres: top, right, bottom, left.\n");
        sb.append("    protected static Component margin(Component c, float top, float right, float bottom, float left) {\n");
        sb.append("        Style s = c.getAllStyles();\n");
        sb.append("        s.setMarginUnit(Style.UNIT_TYPE_DIPS);\n");
        sb.append("        s.setMargin(top, bottom, left, right);\n");
        sb.append("        return c;\n    }\n\n");
        sb.append("    /// How many grid columns of the design's cell width fit, between 1 and max.\n");
        sb.append("    protected static int columns(float availMm, float cellMm, float gapMm, int designColumns, int max) {\n");
        sb.append("        if (!ADAPTIVE_GRID) {\n            return designColumns;\n        }\n");
        sb.append("        int c = (int) Math.floor((availMm + gapMm) / (cellMm + gapMm) + 0.15f);\n");
        sb.append("        return Math.max(1, Math.min(max, c));\n    }\n");
        if (usesSwitch) {
            sb.append("\n    /// The track and thumb in the design's colours; on swaps them so the change shows.\n");
            sb.append("    protected static void switchInk(Switch sw, int track, int thumb) {\n");
            sb.append("        Style off = sw.getUnselectedStyle();\n        off.setBgColor(track);\n        off.setFgColor(thumb);\n");
            sb.append("        Style on = sw.getSelectedStyle();\n        on.setBgColor(thumb);\n        on.setFgColor(0xffffff);\n    }\n");
        }
        if (usesRadio) {
            sb.append("\n    /// A ring, and a ring with a dot when chosen, in the design's colours.\n");
            sb.append("    protected static void radioIcons(RadioButton rb, float sizeMm, int ring, int dot) {\n");
            sb.append("        Style s = new Style();\n        s.setBgTransparency(0);\n        s.setFgColor(ring);\n");
            sb.append("        rb.setIcon(FontImage.createMaterial(FontImage.MATERIAL_RADIO_BUTTON_UNCHECKED, s, sizeMm));\n");
            sb.append("        Style on = new Style(s);\n        on.setFgColor(dot);\n");
            sb.append("        rb.setPressedIcon(FontImage.createMaterial(FontImage.MATERIAL_RADIO_BUTTON_CHECKED, on, sizeMm));\n    }\n");
        }
        if (usesImages) {
            sb.append("\n    /// Opens a generated image. Override it to load the pictures from somewhere else.\n");
            sb.append("    protected InputStream resource(String name) {\n");
            sb.append("        return CN.getResourceAsStream(\"/\" + name);\n    }\n");
            sb.append("\n    /// Loads a generated image from the resources, sized in millimetres.\n");
            sb.append("    protected Image image(String name, float widthMm, float heightMm) {\n");
            sb.append("        try {\n");
            sb.append("            InputStream in = resource(name);\n");
            sb.append("            if (in == null) {\n                return null;\n            }\n");
            sb.append("            Image img = Image.createImage(in);\n");
            sb.append("            in.close();\n");
            sb.append("            return img.scaled(Math.max(1, CN.convertToPixels(widthMm)), Math.max(1, CN.convertToPixels(heightMm)));\n");
            sb.append("        } catch (IOException e) {\n            return null;\n        }\n    }\n\n");
            sb.append("    /// Fills a container's background with a generated image.\n");
            sb.append("    protected void background(Container c, String name) {\n");
            sb.append("        try {\n");
            sb.append("            InputStream in = resource(name);\n");
            sb.append("            if (in == null) {\n                return;\n            }\n");
            sb.append("            // The picture has the design's corners and outline; a border would paint over it.\n");
            sb.append("            c.getAllStyles().setBorder(Border.createEmpty());\n");
            sb.append("            c.getAllStyles().setBgImage(Image.createImage(in));\n");
            sb.append("            c.getAllStyles().setBackgroundType(Style.BACKGROUND_IMAGE_SCALED_FILL);\n");
            sb.append("            in.close();\n");
            sb.append("        } catch (IOException e) {\n            // The image is missing from the resources: leave the background plain.\n        }\n    }\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    /// A design or file name made safe for a `///` comment: printable ASCII without the
    /// backslash, since javac reads a backslash-u escape even inside a comment, and the
    /// generated sources must stay ASCII.
    static String comment(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; s != null && i < s.length(); i++) {
            char ch = s.charAt(i);
            b.append(ch >= 32 && ch < 127 && ch != '\\' ? ch : ' ');
        }
        return b.toString().trim();
    }

    /// The class the developer owns, written only when it does not exist yet.
    String user(String className) {
        return "package " + session.packageName + ";\n\n"
                + "/// The form imported from " + comment(session.getSourceName()) + ".\n///\n"
                + "/// Design Import writes this class once and never touches it again: add behaviour here.\n"
                + "/// The components are the protected fields of [" + className + "Base].\n"
                + "public class " + className + " extends " + className + "Base {\n"
                + "    public " + className + "() {\n"
                + "        // Wire listeners here, for example:\n"
                + "        // someButton.addActionListener(e -> ...);\n"
                + "    }\n"
                + "}\n";
    }

    Map<String, String> fieldTypes() {
        return fieldTypes;
    }
}
