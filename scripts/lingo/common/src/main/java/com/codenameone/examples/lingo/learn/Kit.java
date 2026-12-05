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
package com.codenameone.examples.lingo.learn;

import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Graphics;
import com.codename1.ui.Label;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;
import com.codenameone.examples.lingo.api.CourseDto;
import com.codenameone.examples.lingo.api.Languages;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;

/// The pieces the learning screens are built from: progress drawn as a bar
/// or a ring, a course's coloured cover, prices.
public final class Kit {
    private Kit() {
    }

    /// A rounded progress bar. Its colours are its style's: the text colour
    /// fills, the background colour is the track.
    public static final class Bar extends Component {
        private float value;

        public Bar(String uiid, float value) {
            setUIID(uiid);
            this.value = value;
            getAllStyles().setBgTransparency(0);
            setFocusable(false);
        }

        public void setValue(float value) {
            this.value = value;
            repaint();
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension(CN.convertToPixels(20), CN.convertToPixels(1.6f));
        }

        @Override
        public void paint(Graphics g) {
            Style theme = UIManager.getInstance().getComponentStyle(getUIID());
            int x = getX();
            int y = getY();
            int w = getWidth();
            int h = getHeight();
            boolean aa = g.isAntiAliased();
            g.setAntiAliased(true);
            g.setColor(theme.getBgColor());
            g.fillRoundRect(x, y, w, h, h, h);
            int filled = (int) (w * Math.max(0f, Math.min(1f, value)));
            if (filled > 0) {
                g.setColor(theme.getFgColor());
                g.fillRoundRect(x, y, Math.max(filled, h), h, h, h);
            }
            g.setAntiAliased(aa);
        }
    }

    /// A ring that fills clockwise from the top, with a number in its middle.
    /// The fill is the text colour of `uiid`, the track the text colour of
    /// `trackUiid`.
    public static final class Ring extends Component {
        private float value;
        private String text;
        private final String trackUiid;
        private final float size;

        public Ring(String uiid, String trackUiid, float sizeMm, float value, String text) {
            setUIID(uiid);
            this.trackUiid = trackUiid;
            this.size = sizeMm;
            this.value = value;
            this.text = text;
            setFocusable(false);
        }

        public void set(float value, String text) {
            this.value = value;
            this.text = text;
            repaint();
        }

        @Override
        protected Dimension calcPreferredSize() {
            int s = CN.convertToPixels(size);
            return new Dimension(s, s);
        }

        @Override
        public void paint(Graphics g) {
            int s = Math.min(getWidth(), getHeight());
            int x = getX() + (getWidth() - s) / 2;
            int y = getY() + (getHeight() - s) / 2;
            int stroke = Math.max(2, s / 9);
            boolean aa = g.isAntiAliased();
            g.setAntiAliased(true);
            g.setColor(UIManager.getInstance().getComponentStyle(trackUiid).getFgColor());
            g.fillArc(x, y, s, s, 0, 360);
            int fill = getStyle().getFgColor();
            int sweep = (int) (360 * Math.max(0f, Math.min(1f, value)));
            if (sweep > 0) {
                g.setColor(fill);
                g.fillArc(x, y, s, s, 90, -sweep);
            }
            // The hole: whatever the ring sits on.
            Component under = getParent();
            int ground = 0xffffff;
            while (under != null) {
                Style st = under.getStyle();
                if ((st.getBgTransparency() & 0xff) != 0) {
                    ground = st.getBgColor();
                    break;
                }
                under = under.getParent();
            }
            g.setColor(ground);
            g.fillArc(x + stroke, y + stroke, s - 2 * stroke, s - 2 * stroke, 0, 360);
            g.setAntiAliased(aa);
            if (text != null) {
                g.setColor(fill);
                g.setFont(getStyle().getFont());
                int tw = g.getFont().stringWidth(text);
                g.drawString(text, x + (s - tw) / 2, y + (s - g.getFont().getHeight()) / 2);
            }
        }
    }

    /// The style of a course's colour.
    public static String cover(String accent) {
        if ("coral".equals(accent)) {
            return "LnCoverCoral";
        }
        if ("teal".equals(accent)) {
            return "LnCoverTeal";
        }
        if ("amber".equals(accent)) {
            return "LnCoverAmber";
        }
        if ("rose".equals(accent)) {
            return "LnCoverRose";
        }
        if ("sky".equals(accent)) {
            return "LnCoverSky";
        }
        return "LnCoverIndigo";
    }

    /// The coloured top of a course card: the language's code, large, and
    /// the level on a tag.
    public static Container coverOf(CourseDto course) {
        Container cover = new Container(new BorderLayout());
        cover.setUIID(cover(course.accent()));
        Label code = new Label(Languages.code(course.language()), "LnCoverTag");
        code.getAllStyles().setFgColor(0xffffff);
        Label level = new Label(course.level(), "LnCoverTag");
        Label big = new Label("", "LnCoverTag");
        big.getAllStyles().setBgTransparency(0);
        FontImage.setMaterialIcon(big, "ai".equals(course.kind()) ? FontImage.MATERIAL_AUTO_AWESOME
                : FontImage.MATERIAL_GROUPS, 7);
        cover.add(BorderLayout.NORTH, BorderLayout.west(code).add(BorderLayout.EAST, level));
        cover.add(BorderLayout.SOUTH, BorderLayout.east(big));
        return cover;
    }

    /// A price in dollars, or "Free".
    public static String money(int cents) {
        if (cents <= 0) {
            return Lang.tr("Free");
        }
        return amount(cents);
    }

    /// An amount as money even when it is nothing: `$0.00` of earnings is
    /// not "Free".
    public static String amount(int cents) {
        int c = cents % 100;
        return "$" + (cents / 100) + "." + (c < 10 ? "0" : "") + c;
    }

    public static Label price(CourseDto course) {
        if (course.owned() || course.enrolled()) {
            return new Label(Lang.tr("Yours"), "LnPriceFree");
        }
        return new Label(money(course.priceCents()), course.priceCents() <= 0 ? "LnPriceFree"
                : "LnPrice");
    }

    /// A card for a course in a row or a list: cover, title, what it holds,
    /// progress when it was started.
    public static Container courseCard(CourseDto course, float widthMm, Runnable open) {
        Container body = new Container(BoxLayout.y());
        body.setUIID("LnCourseBody");
        body.add(Ui.text(course.title(), "LnCourseTitle"));
        // A half-width card: the count alone, the course page has the time.
        body.add(new Label(Lang.tr("{0} lessons", "" + course.lessons()), "LnCourseMeta"));
        if (course.enrolled() && course.lessons() > 0) {
            body.add(new Bar("LnBar", course.completedLessons() / (float) course.lessons()));
        } else {
            Container foot = new Container(new BorderLayout());
            String by = "ai".equals(course.kind()) ? Lang.tr("AI tutor")
                    : Lang.tr("by {0}", course.creatorName());
            foot.add(BorderLayout.CENTER, Ui.text(by, "LnCourseBy"));
            foot.add(BorderLayout.EAST, price(course));
            body.add(foot);
        }
        Container card = BorderLayout.north(coverOf(course)).add(BorderLayout.CENTER, body);
        card.setUIID("LnCourseCard");
        card.setName("card-" + course.id());
        if (widthMm > 0) {
            card.setPreferredW(CN.convertToPixels(widthMm));
        }
        Ui.tap(card, "course-" + course.id(), e -> open.run());
        return card;
    }

    /// A section heading, with a link to the rest on its right.
    public static Container section(String title, String link, Runnable onLink) {
        Container top = new Container(new BorderLayout());
        top.setUIID("LnSectionTop");
        top.add(BorderLayout.CENTER, new Label(Lang.tr(title), "LnSectionTitle"));
        if (link != null) {
            Button more = new Button(Lang.tr(link), "LnSectionLink");
            more.setName("more-" + title);
            more.addActionListener(e -> onLink.run());
            top.add(BorderLayout.EAST, more);
        }
        return top;
    }

    /// A label with only an icon.
    public static Label glyph(char icon, String uiid, float mm) {
        Label l = new Label("", uiid);
        // On a transparent ground, for the reason [#pill] gives.
        com.codename1.ui.plaf.Style glyph = new com.codename1.ui.plaf.Style(l.getUnselectedStyle());
        glyph.setBgTransparency(0);
        l.setIcon(FontImage.createMaterial(icon, glyph, mm));
        return l;
    }

    /// A pill with an icon and words.
    public static Label pill(char icon, String text, String uiid) {
        Label l = new Label(text, uiid);
        // Drawn on a transparent ground: a pill's colour is its border image,
        // and an icon taking the style's background paints a square over it.
        com.codename1.ui.plaf.Style glyph = new com.codename1.ui.plaf.Style(l.getUnselectedStyle());
        glyph.setBgTransparency(0);
        l.setIcon(FontImage.createMaterial(icon, glyph, 3));
        l.setGap(CN.convertToPixels(0.8f));
        return l;
    }
}
