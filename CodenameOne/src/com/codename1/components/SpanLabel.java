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
package com.codename1.components;

import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Font;
import com.codename1.ui.IconHolder;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextHolder;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.plaf.UIManager;

import static com.codename1.ui.CN.EAST;
import static com.codename1.ui.CN.WEST;
import static com.codename1.ui.ComponentSelector.$;

/// A multi line label component that can be easily localized, this is simply based
/// on a text area combined with a label.
///
/// ```java
/// Form hi = new Form("Test SpanLabel", BoxLayout.y());
///
/// Image icon = FontImage.createMaterial(FontImage.MATERIAL_INFO, "Label", 3.0f);
///
/// SpanLabel d = new SpanLabel("Default SpanLabel that can seamlessly line break when the text is really long.");
/// d.setIcon(icon);
/// SpanLabel l = new SpanLabel("NORTH Positioned Icon SpanLabel that can seamlessly line break when the text is really long.");
/// l.setIcon(icon);
/// l.setIconPosition(BorderLayout.NORTH);
/// SpanLabel r = new SpanLabel("SOUTH Positioned Icon SpanLabel that can seamlessly line break when the text is really long.");
/// r.setIcon(icon);
/// r.setIconPosition(BorderLayout.SOUTH);
/// SpanLabel c = new SpanLabel("EAST Positioned Icon SpanLabel that can seamlessly line break when the text is really long.");
/// c.setIcon(icon);
/// c.setIconPosition(BorderLayout.EAST);
/// hi.add(d).add(l).add(r).add(c);
/// hi.show();
/// ```
public class SpanLabel extends Container implements IconHolder, TextHolder {
    private final Label icon;
    private final Container iconWrapper;
    private final TextArea text;
    private ActionListener linkHandler;
    private ActionListener linkListener;
    private int gap;
    private boolean shouldLocalize = true;
    private int preferredW = -1;

    /// Default constructor will be useful when adding this to the GUI builder
    public SpanLabel() {
        this("");
    }

    /// Constructor accepting default text and uiid for the text
    ///
    /// #### Parameters
    ///
    /// - `txt`: the text
    ///
    /// - `textUiid`: the new text UIID
    public SpanLabel(String txt, String textUiid) {
        this(txt);
        text.setUIID(textUiid);

        updateGap();
    }

    /// Constructor accepting default text
    public SpanLabel(String txt) {
        setUIIDFinal("Container");
        super.setLayout(new BorderLayout());
        text = new TextArea(super.getUIManager().localize(txt, txt));
        text.setActAsLabel(true);
        text.setColumns(text.getText().length() + 1);
        text.setGrowByContent(true);
        text.setUIID("Label");
        text.setEditable(false);
        text.setFocusable(false);
        icon = new Label();
        icon.setUIID("icon");
        iconWrapper = new Container(new FlowLayout(CENTER, CENTER));
        iconWrapper.getAllStyles().stripMarginAndPadding();
        iconWrapper.add(icon);
        super.addComponent(BorderLayout.WEST, iconWrapper);
        super.addComponent(BorderLayout.CENTER, BoxLayout.encloseYCenter(text));
        updateGap();
    }

    @Override
    public void styleChanged(String propertyName, Style source) {
        super.styleChanged(propertyName, source);
        if (Style.ICON_GAP.equals(propertyName)) {
            int gap = source.getIconGap();
            if (gap >= 0 && gap != getGap()) {
                setGap(gap);
                updateGap();
            }
        }
    }

    @Override
    protected void initUnselectedStyle(Style unselectedStyle) {
        super.initUnselectedStyle(unselectedStyle);
        if (unselectedStyle.getIconGap() > 0) {
            int gap = unselectedStyle.getIconGap();
            if (gap != getGap()) {
                setGap(unselectedStyle.getIconGap());
                updateGap();
            }
        }
    }

    /// A refresh without merging replaces every style with the theme's, which
    /// also drops the margin and padding this label strips from its own
    /// wrappers and the gap it sets on the icon. An empty icon then took the
    /// theme's default margin, so the text moved right by it -- the whole
    /// screen shifted the moment an app switched to dark mode. Re-apply them
    /// after the children are refreshed.
    @Override
    public void refreshTheme(boolean merge) {
        super.refreshTheme(merge);
        iconWrapper.getAllStyles().stripMarginAndPadding();
        Container textParent = text.getParent();
        if (textParent != null && textParent != this) { //NOPMD CompareObjectsWithEquals
            textParent.getAllStyles().stripMarginAndPadding();
        }
        updateGap();
    }

    @Override
    protected void initLaf(UIManager uim) {
        if (uim == getUIManager() && isInitialized()) { //NOPMD CompareObjectsWithEquals
            return;
        }
        super.initLaf(uim);
        String uiid = getUIID();
        if (uiid != null && uiid.length() > 0) {
            String iconUiid = uim.getIconUIIDFor(uiid);
            if (iconUiid != null) {
                setIconUIID(iconUiid);

            }
        }
    }

    /// {@inheritDoc }
    @Override
    public int getPreferredW() {
        if (preferredW != -1) {
            return preferredW;
        }
        return super.getPreferredW();
    }

    /// {@inheritDoc }
    @Override
    public void setPreferredW(int preferredW) {
        //We need to override preferredW for this component because the default
        // implementation will prevent calcPreferredSize() from ever being called,
        // and we still want to calculate the preferred height based on this preferred width.
        this.preferredW = preferredW;
        setShouldCalcPreferredSize(true);
    }

    /// {@inheritDoc }
    @Override
    protected com.codename1.ui.geom.Dimension calcPreferredSize() {
        // Honor the setPreferredW contract: the preferred HEIGHT must account
        // for the text wrapping at the capped width. A TextArea wraps its rows
        // to its CURRENT width and derives its preferred height from those
        // rows, so run the REAL layout at the capped width and let it decide
        // the text's wrap width. Reconstructing that width arithmetically
        // misses width consumers (the WEST icon cell exists even with no
        // icon, the text has margins) and measures a wider wrap than layout
        // delivers -- the granted height then comes up one row short and the
        // last row clips on any port whose font metrics cross a row boundary
        // (the JavaScript port's dialog body dropped its final word this way).
        if (preferredW > getStyle().getHorizontalPadding()) {
            int ow = getWidth();
            int oh = getHeight();
            setWidth(preferredW);
            if (oh <= 0) {
                setHeight(1);
            }
            layoutContainer();
            text.setShouldCalcPreferredSize(true);
            com.codename1.ui.geom.Dimension d = super.calcPreferredSize();
            setWidth(ow);
            setHeight(oh);
            return d;
        }
        return super.calcPreferredSize();
    }

    /// Gets the component used for styling font icons on this SpanLabel.
    ///
    /// #### Returns
    ///
    /// The component used for styling font icons on this SpanLabel.
    ///
    @Override
    public Component getIconStyleComponent() {
        return icon.getIconStyleComponent();
    }

    /// Makes the web addresses, email addresses and phone numbers in the
    /// text tappable, as `Linkify` finds them. Tapping the label opens its
    /// link, or offers its links in an action `Sheet` when it has several. A
    /// link listener, when set, is called instead of opening the link; the
    /// event's source is the `Linkify.Link`.
    ///
    /// ```java
    /// SpanLabel about = new SpanLabel("Questions? Write to help@example.com");
    /// about.setAutoLink(true);
    /// ```
    ///
    /// #### Parameters
    ///
    /// - `autoLink`: true to make links tappable
    public void setAutoLink(boolean autoLink) {
        if (autoLink && linkHandler == null) {
            linkHandler = new AutoLink(this);
            text.addPointerReleasedListener(linkHandler);
            addPointerReleasedListener(linkHandler);
        } else if (!autoLink && linkHandler != null) {
            text.removePointerReleasedListener(linkHandler);
            removePointerReleasedListener(linkHandler);
            linkHandler = null;
        }
    }

    /// True when links in the text are tappable.
    public boolean isAutoLink() {
        return linkHandler != null;
    }

    /// Sets the listener called with a tapped link instead of opening it; its
    /// event's source is the `com.codename1.util.Linkify.Link`. Null opens
    /// links with `Display.execute`.
    ///
    /// #### Parameters
    ///
    /// - `l`: the listener, or null
    public void setLinkListener(ActionListener l) {
        linkListener = l;
    }

    // Opens a link: through the listener when there is one.
    void openLink(com.codename1.util.Linkify.Link link) {
        if (linkListener != null) {
            linkListener.actionPerformed(new ActionEvent(link));
        } else {
            link.open();
        }
    }

    // The links in the text, for a tap on the label.
    void linkTapped() {
        java.util.List<com.codename1.util.Linkify.Link> links = com.codename1.util.Linkify.find(getText());
        if (links.isEmpty()) {
            return;
        }
        if (links.size() == 1) {
            openLink(links.get(0));
            return;
        }
        com.codename1.ui.Sheet sheet = new com.codename1.ui.Sheet(null, "");
        for (int i = 0; i < links.size(); i++) {
            sheet.addAction(links.get(i).getText(), new OpenLink(this, links.get(i)));
        }
        sheet.show();
    }

    private static final class AutoLink implements ActionListener {
        private final SpanLabel owner;

        AutoLink(SpanLabel owner) {
            this.owner = owner;
        }

        @Override
        public void actionPerformed(ActionEvent evt) {
            if (!evt.isConsumed()) {
                evt.consume();
                owner.linkTapped();
            }
        }
    }

    private static final class OpenLink implements ActionListener {
        private final SpanLabel owner;
        private final com.codename1.util.Linkify.Link link;

        OpenLink(SpanLabel owner, com.codename1.util.Linkify.Link link) {
            this.owner = owner;
            this.link = link;
        }

        @Override
        public void actionPerformed(ActionEvent evt) {
            owner.openLink(link);
        }
    }

    /// Returns the TextArea holding the actual text
    ///
    /// #### Returns
    ///
    /// the component
    public TextArea getTextComponent() {
        return text;
    }

    @Override
    public void setUIID(String id) {
        super.setUIID(id);
        if (id != null && id.length() > 0) {
            String iconUIID = getUIManager().getIconUIIDFor(id);
            if (iconUIID != null) {
                setIconUIID(iconUIID);
            }
        }
    }

    /// Returns the uiid of the actual text
    ///
    /// #### Returns
    ///
    /// the uiid
    public String getTextUIID() {
        return text.getUIID();
    }

    /// Sets the UIID for the actual text
    ///
    /// #### Parameters
    ///
    /// - `uiid`: the uiid
    public void setTextUIID(String uiid) {
        text.setUIID(uiid);
    }

    /// Returns the Style proxy object for the text of this span button.
    ///
    /// #### Returns
    ///
    /// The Style object for the text of this span button.
    public Style getTextAllStyles() {
        return text.getAllStyles();
    }

    /// Returns the text elements style object
    ///
    /// #### Returns
    ///
    /// the style object
    public Style getTextUnselectedStyle() {
        return text.getUnselectedStyle();
    }

    /// The text elements style object
    ///
    /// #### Parameters
    ///
    /// - `t`: the style object
    public void setTextUnselectedStyle(Style t) {
        text.setUnselectedStyle(t);
    }

    /// Returns the text elements style object
    ///
    /// #### Returns
    ///
    /// the style object
    public Style getTextSelectedStyle() {
        return text.getSelectedStyle();
    }

    /// The text elements style object
    ///
    /// #### Parameters
    ///
    /// - `t`: the style object
    public void setTextSelectedStyle(Style t) {
        text.setSelectedStyle(t);
    }

    /// Returns the UIID for the icon
    ///
    /// #### Returns
    ///
    /// the uiid
    @Override
    public String getIconUIID() {
        return icon.getUIID();
    }

    /// Sets the uiid for the icon if present
    ///
    /// #### Parameters
    ///
    /// - `uiid`: the uiid for the icon
    @Override
    public void setIconUIID(String uiid) {
        icon.setUIID(uiid);
        updateGap();
    }

    /// Gets the vertical alignment of the icon with respect to the text of the span label.
    ///
    /// #### Returns
    ///
    /// The alignment.  One of `#TOP`, `#BOTTOM`, or `#CENTER`.
    ///
    public int getIconValign() {
        return ((FlowLayout) iconWrapper.getLayout()).getValign();
    }

    /// Sets the vertical alignment of the icon with respect to the text of the span label.  Default value is `#CENTER`
    ///
    /// #### Parameters
    ///
    /// - `align`: One of `#TOP`, `#BOTTOM`, or `#CENTER`.
    ///
    public void setIconValign(int align) {
        ((FlowLayout) iconWrapper.getLayout()).setValign(align);
    }

    /// Returns the text of the label
    ///
    /// #### Returns
    ///
    /// the text
    @Override
    public String getText() {
        return text.getText();
    }

    /// Set the text of the label
    ///
    /// #### Parameters
    ///
    /// - `t`: text of the label
    @Override
    public void setText(String t) {
        t = shouldLocalize ? getUIManager().localize(t, t) : t;
        text.setText(t);

        // We need to update the columns for rendering, otherwise it will still wrap at the old number of columns.
        text.setColumns(text.getText().length() + 1);
    }

    /// Returns the alignment of the whole text block and not the text within it!
    ///
    /// #### Returns
    ///
    /// -1 for unaligned otherwise one of Component.LEFT/RIGHT/CENTER
    public int getTextBlockAlign() {
        if (text.getParent() == this) { //NOPMD CompareObjectsWithEquals
            return -1;
        }
        return ((FlowLayout) text.getParent().getLayout()).getAlign();
    }

    /// Indicates the alignment of the whole text block, this is different from setting the alignment of the text within
    /// the block since the UIID might have a border or other design element that won't be affected by such alignment.
    /// The default is none (-1) which means no alignment takes place and the text block takes the whole width.
    ///
    /// #### Parameters
    ///
    /// - `align`: @param align valid values are Component.LEFT, Component.RIGHT, Component.CENTER. Anything else will
    /// stretch the text block
    public void setTextBlockAlign(int align) {
        switch (align) {
            case LEFT:
            case RIGHT:
            case CENTER:
                wrapText(align);
                return;
            default:
                if (text.getParent() != this) { //NOPMD CompareObjectsWithEquals
                    removeComponent(text.getParent());
                    text.getParent().removeAll();
                    addComponent(BorderLayout.CENTER, BoxLayout.encloseYCenter(text));
                }
        }
    }

    private void wrapText(int alignment) {
        Container parent = text.getParent();
        if (parent == this) { //NOPMD CompareObjectsWithEquals
            parent.removeComponent(text);
            parent = new Container(new FlowLayout(alignment, CENTER));
            parent.getAllStyles().stripMarginAndPadding();
            parent.addComponent(text);
            addComponent(BorderLayout.CENTER, parent);
        } else if (parent.getLayout() instanceof BoxLayout) {
            removeComponent(parent);
            parent.removeComponent(text);
            parent = new Container(new FlowLayout(alignment, CENTER));
            parent.getAllStyles().stripMarginAndPadding();
            parent.addComponent(text);
            addComponent(BorderLayout.CENTER, parent);
        } else {
            ((FlowLayout) parent.getLayout()).setAlign(alignment);
        }
    }

    /// Returns the image of the icon
    ///
    /// #### Returns
    ///
    /// the icon
    @Override
    public Image getIcon() {
        return icon.getIcon();
    }

    /// Sets the icon for the label
    ///
    /// #### Parameters
    ///
    /// - `i`: the icon
    @Override
    public void setIcon(Image i) {
        icon.setIcon(i);
        updateGap();
    }

    /// Returns the icon position based on border layout constraints
    ///
    /// #### Returns
    ///
    /// position either North/South/East/West
    public String getIconPosition() {
        return (String) getLayout().getComponentConstraint(iconWrapper);
    }

    /// Sets the icon position based on border layout constraints
    ///
    /// #### Parameters
    ///
    /// - `t`: position either North/South/East/West
    public void setIconPosition(String t) {
        // cn1-rule: RemovesThenRefuses - an unknown position is a mistake in the program, and the exception says
        // so
        removeComponent(iconWrapper);
        addComponent(t, iconWrapper);
        updateGap();
        revalidateLater();

    }

    /// {@inheritDoc}
    @Override
    public String[] getPropertyNames() {
        return new String[]{
                "text", "icon", "iconPosition", "textUiid", "iconUiid"
        };
    }

    /// {@inheritDoc}
    @Override
    public Class[] getPropertyTypes() {
        return new Class[]{
                String.class, // text
                Image.class, // icon
                String.class, // iconPosition
                String.class,
                String.class
        };
    }

    /// {@inheritDoc}
    @Override
    public String[] getPropertyTypeNames() {
        return new String[]{"String", "Image", "String", "String", "String"};
    }

    /// {@inheritDoc}
    @Override
    public Object getPropertyValue(String name) {
        if ("text".equals(name)) {
            return getText();
        }
        if ("icon".equals(name)) {
            return getIcon();
        }
        if ("iconPosition".equals(name)) {
            return getIconPosition();
        }
        if ("textUiid".equals(name)) {
            return getTextUIID();
        }
        if ("iconUiid".equals(name)) {
            return getIconUIID();
        }
        return null;
    }

    /// {@inheritDoc}
    @Override
    public String setPropertyValue(String name, Object value) {
        if ("text".equals(name)) {
            setText((String) value);
            return null;
        }
        if ("icon".equals(name)) {
            setIcon((Image) value);
            return null;
        }
        if ("iconPosition".equals(name)) {
            setIconPosition((String) value);
            return null;
        }
        if ("textUiid".equals(name)) {
            setTextUIID((String) value);
            return null;
        }
        if ("iconUiid".equals(name)) {
            setIconUIID((String) value);
            return null;
        }
        return super.setPropertyValue(name, value);
    }

    /// Indicates if text should be localized when set to the component, by default
    /// all text is localized so this allows disabling automatic localization for
    /// a specific component.
    ///
    /// #### Returns
    ///
    /// the shouldLocalize value
    public boolean isShouldLocalize() {
        return shouldLocalize;
    }

    /// Indicates if text should be localized when set to the component, by default
    /// all text is localized so this allows disabling automatic localization for
    /// a specific component.
    ///
    /// #### Parameters
    ///
    /// - `shouldLocalize`: the shouldLocalize to set
    public void setShouldLocalize(boolean shouldLocalize) {
        this.shouldLocalize = shouldLocalize;
    }

    /// Checks if text selection is enabled on this SpanLabel.  Note that the Form must also have text selection enabled
    /// for text selection to work.
    ///
    /// #### Returns
    ///
    /// True if text selection is enabled on this element.
    ///
    /// #### See also
    ///
    /// - Form#getTextSelection()
    ///
    /// - TextSelection#setEnabled(boolean)
    public boolean isTextSelectionEnabled() {
        return text.isTextSelectionEnabled();
    }

    /// Enables or disables text selection on this span label.  Default is off.
    ///
    /// #### Parameters
    ///
    /// - `enabled`: True to enable text selection on this label.
    ///
    public void setTextSelectionEnabled(boolean enabled) {
        text.setTextSelectionEnabled(enabled);
    }

    /// {@inheritDoc }
    @Override
    public void setWidth(int width) {
        int w = getWidth();
        if (w != width) {

            // We need to update the textarea width whenever we set the width
            // so that preferred height will be calculated correctly.
            int newTextW = width;
            String iconPos = getIconPosition();
            if (getIcon() != null && EAST.equals(iconPos) || WEST.equals(iconPos)) {
                newTextW -= iconWrapper.getOuterWidth();
            }
            newTextW -= getStyle().getHorizontalPadding();
            newTextW -= text.getStyle().getHorizontalMargins();
            text.setWidth(newTextW);

            super.setWidth(width);
            setShouldCalcPreferredSize(true);
        }

    }

    /// {@inheritDoc }
    ///
    @Override
    public int getGap() {
        return gap;
    }

    /// {@inheritDoc }
    ///
    @Override
    public void setGap(int gap) {
        if (gap != this.gap) {
            this.gap = gap;
            updateGap();
        }
    }

    /// {@inheritDoc }
    ///
    @Override
    public int getTextPosition() {
        String iconPosition = getIconPosition();
        if (BorderLayout.NORTH.equals(iconPosition)) {
            return Component.BOTTOM;
        }
        if (BorderLayout.SOUTH.equals(iconPosition)) {
            return Component.TOP;
        }
        if (BorderLayout.EAST.equals(iconPosition)) {
            return Component.LEFT;
        }
        if (BorderLayout.WEST.equals(iconPosition)) {
            return Component.RIGHT;
        }
        return Component.LEFT;

    }

    /// {@inheritDoc }
    ///
    @Override
    public void setTextPosition(int textPosition) {
        switch (textPosition) {
            case Component.TOP:
                setIconPosition(BorderLayout.SOUTH);
                break;
            case Component.BOTTOM:
                setIconPosition(BorderLayout.NORTH);
                break;
            case Component.LEFT:
                setIconPosition(BorderLayout.EAST);
                break;
            case Component.RIGHT:
                setIconPosition(BorderLayout.WEST);
                break;
            default:
                setIconPosition(BorderLayout.EAST);
        }

    }

    private void updateGap() {
        if (getIcon() == null) {
            $(icon).setMargin(0);
        } else if (BorderLayout.NORTH.equals(getIconPosition())) {
            $(icon).selectAllStyles().setMargin(0, 0, gap, 0);
        } else if (BorderLayout.SOUTH.equals(getIconPosition())) {
            $(icon).selectAllStyles().setMargin(gap, 0, 0, 0);
        } else if (BorderLayout.EAST.equals(getIconPosition())) {
            $(icon).selectAllStyles().setMargin(0, 0, 0, gap);
        } else if (BorderLayout.WEST.equals(getIconPosition())) {
            $(icon).selectAllStyles().setMargin(0, gap, 0, 0);
        }
    }

    /// This method is shorthand for `com.codename1.ui.Font, char)`
    ///
    /// #### Parameters
    ///
    /// - `c`: one of the constants from the font
    public void setFontIcon(Font font, char c) {
        icon.setFontIcon(font, c);
    }

    /// This method is shorthand for `char, float)`
    ///
    /// #### Parameters
    ///
    /// - `c`: one of the constants from `com.codename1.ui.FontImage`
    ///
    /// - `size`: the size of the icon in millimeters
    @Override
    public void setMaterialIcon(char c, float size) {
        icon.setMaterialIcon(c, size);
    }

    /// This method is shorthand for `com.codename1.ui.Font, char, float)`
    ///
    /// #### Parameters
    ///
    /// - `c`: one of the constants from the font
    ///
    /// - `size`: the size of the icon in millimeters
    @Override
    public void setFontIcon(Font font, char c, float size) {
        icon.setFontIcon(font, c, size);
    }

    /// Returns the material icon assigned to this component or 0 if not applicable
    ///
    /// #### Returns
    ///
    /// the material icon
    public char getMaterialIcon() {
        return icon.getMaterialIcon();
    }

    /// This method is shorthand for `char)`
    ///
    /// #### Parameters
    ///
    /// - `c`: one of the constants from `com.codename1.ui.FontImage`
    public void setMaterialIcon(char c) {
        icon.setMaterialIcon(c);
    }

    /// Returns the font icon assigned to this component or 0 if not applicable
    ///
    /// #### Returns
    ///
    /// the material icon
    public char getFontIcon() {
        return icon.getFontIcon();
    }

    /// Returns the material icon size assigned to this component or 0/-1 if
    /// not applicable
    ///
    /// #### Returns
    ///
    /// the material icon size
    public float getMaterialIconSize() {
        return icon.getMaterialIconSize();
    }

    /// Returns the icon size assigned to this component or 0/-1 if
    /// not applicable
    ///
    /// #### Returns
    ///
    /// the icon size
    public float getFontIconSize() {
        return icon.getFontIconSize();
    }

    /// Returns the font for the icon font or null if not font set
    ///
    /// #### Returns
    ///
    /// the material icon size
    public Font getIconFont() {
        return icon.getIconFont();
    }

}
