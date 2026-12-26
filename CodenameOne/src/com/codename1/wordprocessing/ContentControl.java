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
package com.codename1.wordprocessing;

/// A content control: a region of a form-like document that holds one kind of value, such as
/// free text, a check box, a choice from a list or a date, labelled with a tag and a title.
/// It sits in a paragraph's text as one character, like a `Field`.
///
/// A control whose value is empty shows its placeholder text. A repeating section holds one
/// text per item; the control shows them one after the other.
///
/// Instances are immutable and compare by value.
public final class ContentControl implements Inline {
    /// Formatted text.
    public static final int RICH_TEXT = 0;
    /// Unformatted text.
    public static final int PLAIN_TEXT = 1;
    /// A picture.
    public static final int PICTURE = 2;
    /// A building block from a gallery.
    public static final int BUILDING_BLOCK = 3;
    /// A check box.
    public static final int CHECK_BOX = 4;
    /// A list of choices that also accepts typed text.
    public static final int COMBO_BOX = 5;
    /// A list of choices.
    public static final int DROP_DOWN = 6;
    /// A date.
    public static final int DATE = 7;
    /// A section repeated once per item.
    public static final int REPEATING_SECTION = 8;

    private static final String[] TYPE_NAMES = {"richText", "text", "picture", "docPartObj",
        "checkbox", "comboBox", "dropDownList", "date", "repeatingSection"};

    private static final String[] MONTHS = {"January", "February", "March", "April", "May",
        "June", "July", "August", "September", "October", "November", "December"};

    /// The kind of control, one of the constants above.
    public final int type;
    /// The tag, an identifier for programs; never null.
    public final String tag;
    /// The title shown to people; never null.
    public final String title;
    /// The value; empty while the placeholder shows. Unused by check boxes and repeating sections.
    public final String text;
    /// What shows while the value is empty; never null.
    public final String placeholder;
    /// The date format, such as `M/d/yyyy`; never null.
    public final String dateFormat;
    /// The building block gallery, such as `Quick Parts`; never null.
    public final String gallery;
    /// Whether a check box is checked.
    public final boolean checked;
    /// Whether the value may not be edited.
    public final boolean lockContent;
    /// Whether the control may not be deleted.
    public final boolean lockControl;
    /// Whether the control shows its boundary and tag, as in design mode. A view setting that no
    /// file format stores.
    public final boolean design;
    private final String[] items;
    // the w:sdtPr and w:sdtEndPr this control was read with, and the control as read: the
    // writer puts them back while the properties are unchanged, so what the model has no
    // field for (an id, a run style, a placeholder part) survives a save
    private String sourceProps;

    // the attributes of the OpenDocument loext:content-control this control was read from,
    // each with a leading space, or null
    private String odfStart;
    private String sourceEndProps;
    private ContentControl readAs;
    // the w:sdtContent this control was read with, written back while the control and its
    // text are as read, so the runs inside keep their formatting
    private String sourceContent;

    /// Creates a control with no list items, placeholder or locks.
    ///
    /// #### Parameters
    ///
    /// - `type`: the kind of control
    ///
    /// - `tag`: the tag, or null
    ///
    /// - `title`: the title, or null
    ///
    /// - `text`: the value, or null for none
    public ContentControl(int type, String tag, String title, String text) {
        this(type, tag, title, text, null, null, null, null, false, false, false, false);
    }

    /// Creates a control.
    ///
    /// #### Parameters
    ///
    /// - `type`: the kind of control
    ///
    /// - `tag`: the tag, or null
    ///
    /// - `title`: the title, or null
    ///
    /// - `text`: the value, or null for none
    ///
    /// - `placeholder`: the placeholder text, or null for the default
    ///
    /// - `items`: the list items, or the texts of a repeating section's items; null for none
    ///
    /// - `dateFormat`: the date format, or null for `M/d/yyyy`
    ///
    /// - `gallery`: the building block gallery, or null
    ///
    /// - `checked`: whether a check box is checked
    ///
    /// - `lockContent`: whether the value may not be edited
    ///
    /// - `lockControl`: whether the control may not be deleted
    ///
    /// - `design`: whether it shows its boundary and tag
    public ContentControl(int type, String tag, String title, String text, String placeholder,
            String[] items, String dateFormat, String gallery, boolean checked, boolean lockContent,
            boolean lockControl, boolean design) {
        this.type = type < RICH_TEXT || type > REPEATING_SECTION ? RICH_TEXT : type;
        this.tag = tag == null ? "" : tag;
        this.title = title == null ? "" : title;
        this.text = text == null ? "" : text;
        this.placeholder = placeholder == null || placeholder.length() == 0
                ? defaultPlaceholder(this.type) : placeholder;
        this.items = copy(items);
        this.dateFormat = dateFormat == null || dateFormat.length() == 0 ? "M/d/yyyy" : dateFormat;
        this.gallery = gallery == null ? "" : gallery;
        this.checked = checked;
        this.lockContent = lockContent;
        this.lockControl = lockControl;
        this.design = design;
    }

    /// `c` carrying the properties this control was read with, if it has them.
    private ContentControl keep(ContentControl c) {
        if (odfStart != null) {
            c.odfStart = odfStart;
            c.readAs = readAs;
        }
        if (sourceProps != null) {
            c.sourceProps = sourceProps;
            c.sourceEndProps = sourceEndProps;
            c.readAs = readAs;
            c.sourceContent = sourceContent;
        }
        return c;
    }

    /// A copy that remembers the attributes of the OpenDocument `loext:content-control` it was
    /// read from.
    ContentControl withOdfStart(String attributes) {
        ContentControl c = keep(new ContentControl(type, tag, title, text, placeholder, items,
                dateFormat, gallery, checked, lockContent, lockControl, design));
        c.odfStart = attributes;
        c.readAs = this;
        return c;
    }

    /// The attributes of the `loext:content-control` this control was read from while every
    /// property is as read (its text may change: a writer writes the current text), else null.
    String odfStartAttributes() {
        return odfStart != null && asRead() ? odfStart : null;
    }

    /// A copy that remembers the `w:sdtPr` (and `w:sdtEndPr`, or null) it was read from.
    ContentControl withSourceProps(String props, String endProps) {
        ContentControl c = keep(new ContentControl(type, tag, title, text, placeholder, items,
                dateFormat, gallery, checked, lockContent, lockControl, design));
        c.sourceProps = props;
        c.sourceEndProps = endProps;
        c.readAs = this;
        return c;
    }

    /// A copy that also remembers the `w:sdtContent` element it was read with; call after
    /// #withSourceProps, whose control-as-read the content is compared against.
    ContentControl withSourceContent(String content) {
        ContentControl c = keep(new ContentControl(type, tag, title, text, placeholder, items,
                dateFormat, gallery, checked, lockContent, lockControl, design));
        c.sourceContent = content;
        return c;
    }

    /// The `w:sdtContent` element this control was read with, while its properties and its
    /// text are as read; null once either was edited.
    String sourceContentMarkup() {
        if (sourceContent == null || sourceMarkup() == null || type == REPEATING_SECTION) {
            return null;
        }
        String was = readAs.text == null ? "" : readAs.text;
        return was.equals(text == null ? "" : text) ? sourceContent : null;
    }

    /// The `w:sdtPr` this control was read from, followed by its `w:sdtEndPr`, while every
    /// property is as read; null once one was edited, or for a control that was never read.
    String sourceMarkup() {
        if (sourceProps == null || !asRead()) {
            return null;
        }
        return sourceEndProps == null ? sourceProps : sourceProps + sourceEndProps;
    }

    // whether every property but the text is the one this control was read with
    private boolean asRead() {
        ContentControl r = readAs;
        if (r == null || r.type != type || !r.tag.equals(tag)
                || !r.title.equals(title) || !r.placeholder.equals(placeholder)
                || !r.dateFormat.equals(dateFormat) || !r.gallery.equals(gallery)
                || r.checked != checked || r.lockContent != lockContent
                || r.lockControl != lockControl || r.design != design
                || r.isShowingPlaceholder() != isShowingPlaceholder()
                || r.items.length != items.length) {
            return false;
        }
        for (int i = 0; i < items.length; i++) {
            if (!items[i].equals(r.items[i])) {
                return false;
            }
        }
        return true;
    }

    private static String[] copy(String[] a) {
        if (a == null) {
            return new String[0];
        }
        String[] c = new String[a.length];
        for (int i = 0; i < a.length; i++) {
            c[i] = a[i] == null ? "" : a[i];
        }
        return c;
    }

    private static String defaultPlaceholder(int type) {
        switch (type) {
            case PICTURE:
                return "Click to add a picture.";
            case COMBO_BOX:
            case DROP_DOWN:
                return "Choose an item.";
            case DATE:
                return "Click to enter a date.";
            default:
                return "Click here to enter text.";
        }
    }

    /// The number of list items, or of repeating section items.
    ///
    /// #### Returns
    ///
    /// the count
    public int itemCount() {
        return items.length;
    }

    /// One list item, or one repeating section item's text.
    ///
    /// #### Parameters
    ///
    /// - `index`: the item
    ///
    /// #### Returns
    ///
    /// its text
    public String item(int index) {
        return items[index];
    }

    /// A copy of the items.
    ///
    /// #### Returns
    ///
    /// the items
    public String[] items() {
        return copy(items);
    }

    /// Whether the placeholder shows in place of a value.
    ///
    /// #### Returns
    ///
    /// true while the value is empty
    public boolean isShowingPlaceholder() {
        return text.length() == 0 && type != CHECK_BOX && type != REPEATING_SECTION;
    }

    /// The file format name of the type: `text`, `checkbox`, `dropDownList` ...
    ///
    /// #### Returns
    ///
    /// the name
    public String typeName() {
        return TYPE_NAMES[type];
    }

    /// The type a file format name stands for.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name, as `typeName()` answers it
    ///
    /// #### Returns
    ///
    /// the type, or -1 when the name is not one
    public static int typeOf(String name) {
        for (int i = 0; i < TYPE_NAMES.length; i++) {
            if (TYPE_NAMES[i].equals(name)) {
                return i;
            }
        }
        return -1;
    }

    /// A copy with a new value.
    ///
    /// #### Parameters
    ///
    /// - `value`: the value, empty to show the placeholder
    ///
    /// #### Returns
    ///
    /// the control
    public ContentControl withText(String value) {
        return keep(new ContentControl(type, tag, title, value, placeholder, items, dateFormat, gallery,
                checked, lockContent, lockControl, design));
    }

    /// A copy checked or unchecked.
    ///
    /// #### Parameters
    ///
    /// - `value`: whether it is checked
    ///
    /// #### Returns
    ///
    /// the control
    public ContentControl withChecked(boolean value) {
        return keep(new ContentControl(type, tag, title, text, placeholder, items, dateFormat, gallery,
                value, lockContent, lockControl, design));
    }

    /// A copy with new items.
    ///
    /// #### Parameters
    ///
    /// - `value`: the list items, or repeating section item texts
    ///
    /// #### Returns
    ///
    /// the control
    public ContentControl withItems(String[] value) {
        return keep(new ContentControl(type, tag, title, text, placeholder, value, dateFormat, gallery,
                checked, lockContent, lockControl, design));
    }

    /// A copy with a new tag, title and placeholder.
    ///
    /// #### Parameters
    ///
    /// - `newTag`: the tag
    ///
    /// - `newTitle`: the title
    ///
    /// - `newPlaceholder`: the placeholder, or null for the default
    ///
    /// #### Returns
    ///
    /// the control
    public ContentControl withProperties(String newTag, String newTitle, String newPlaceholder) {
        return keep(new ContentControl(type, newTag, newTitle, text, newPlaceholder, items, dateFormat,
                gallery, checked, lockContent, lockControl, design));
    }

    /// A copy with new locks.
    ///
    /// #### Parameters
    ///
    /// - `content`: whether the value may not be edited
    ///
    /// - `control`: whether the control may not be deleted
    ///
    /// #### Returns
    ///
    /// the control
    public ContentControl withLocks(boolean content, boolean control) {
        return keep(new ContentControl(type, tag, title, text, placeholder, items, dateFormat, gallery,
                checked, content, control, design));
    }

    /// A copy with a new date format.
    ///
    /// #### Parameters
    ///
    /// - `value`: the format
    ///
    /// #### Returns
    ///
    /// the control
    public ContentControl withDateFormat(String value) {
        return keep(new ContentControl(type, tag, title, text, placeholder, items, value, gallery,
                checked, lockContent, lockControl, design));
    }

    /// A copy with a new building block gallery.
    ///
    /// #### Parameters
    ///
    /// - `value`: the gallery
    ///
    /// #### Returns
    ///
    /// the control
    public ContentControl withGallery(String value) {
        return keep(new ContentControl(type, tag, title, text, placeholder, items, dateFormat, value,
                checked, lockContent, lockControl, design));
    }

    /// A copy that shows, or hides, its boundary and tag.
    ///
    /// #### Parameters
    ///
    /// - `value`: whether design mode is on
    ///
    /// #### Returns
    ///
    /// the control
    public ContentControl withDesign(boolean value) {
        return keep(new ContentControl(type, tag, title, text, placeholder, items, dateFormat, gallery,
                checked, lockContent, lockControl, value));
    }

    /// A copy whose value is a date written in the control's date format.
    ///
    /// #### Parameters
    ///
    /// - `year`: the year
    ///
    /// - `month`: the month, 1 to 12
    ///
    /// - `day`: the day of the month
    ///
    /// #### Returns
    ///
    /// the control
    public ContentControl withDate(int year, int month, int day) {
        return withText(formatDate(dateFormat, year, month, day));
    }

    /// Writes a date in a format of `yyyy`, `yy`, `MMMM`, `MMM`, `MM`, `M`, `dd` and `d`, other
    /// characters copied as they are.
    ///
    /// #### Parameters
    ///
    /// - `format`: the format
    ///
    /// - `year`: the year
    ///
    /// - `month`: the month, 1 to 12
    ///
    /// - `day`: the day of the month
    ///
    /// #### Returns
    ///
    /// the date
    public static String formatDate(String format, int year, int month, int day) {
        StringBuilder b = new StringBuilder();
        int m = Math.max(1, Math.min(12, month));
        int i = 0;
        while (i < format.length()) {
            char c = format.charAt(i);
            int n = 1;
            while (i + n < format.length() && format.charAt(i + n) == c) {
                n++;
            }
            if (c == 'y') {
                String y = String.valueOf(year);
                b.append(n >= 4 || y.length() < 2 ? y : y.substring(y.length() - 2));
            } else if (c == 'M') {
                if (n >= 4) {
                    b.append(MONTHS[m - 1]);
                } else if (n == 3) {
                    b.append(MONTHS[m - 1].substring(0, 3));
                } else {
                    pad(b, m, n);
                }
            } else if (c == 'd') {
                pad(b, day, n);
            } else {
                for (int k = 0; k < n; k++) {
                    b.append(c);
                }
            }
            i += n;
        }
        return b.toString();
    }

    private static void pad(StringBuilder b, int v, int width) {
        if (width >= 2 && v < 10) {
            b.append('0');
        }
        b.append(v);
    }

    /// The items joined into one string, `|` between them and a backslash escaping either
    /// character.
    ///
    /// #### Parameters
    ///
    /// - `values`: the items
    ///
    /// #### Returns
    ///
    /// the joined string
    public static String joinItems(String[] values) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                b.append('|');
            }
            String s = values[i];
            for (int k = 0; k < s.length(); k++) {
                char c = s.charAt(k);
                if (c == '|' || c == '\\') {
                    b.append('\\');
                }
                b.append(c);
            }
        }
        return b.toString();
    }

    /// Splits what `joinItems` wrote.
    ///
    /// #### Parameters
    ///
    /// - `joined`: the joined string, or null
    ///
    /// #### Returns
    ///
    /// the items, none for an empty or null string
    public static String[] splitItems(String joined) {
        if (joined == null || joined.length() == 0) {
            return new String[0];
        }
        java.util.List<String> out = new java.util.ArrayList<String>();
        StringBuilder b = new StringBuilder();
        int k = 0;
        while (k < joined.length()) {
            char c = joined.charAt(k);
            if (c == '\\' && k + 1 < joined.length()) {
                b.append(joined.charAt(k + 1));
                k += 2;
                continue;
            }
            if (c == '|') {
                out.add(b.toString());
                b.setLength(0);
            } else {
                b.append(c);
            }
            k++;
        }
        out.add(b.toString());
        return out.toArray(new String[out.size()]);
    }

    /// The label design mode shows: the title, else the tag, else the type name.
    ///
    /// #### Returns
    ///
    /// the label
    public String label() {
        if (title.length() > 0) {
            return title;
        }
        return tag.length() > 0 ? tag : typeName();
    }

    /// The value as shown, without the design mode label: the check box mark, the repeating
    /// section's items, or the value or placeholder.
    ///
    /// #### Returns
    ///
    /// the text
    public String valueText() {
        if (type == CHECK_BOX) {
            return checked ? "[X]" : "[ ]";
        }
        if (type == REPEATING_SECTION) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < items.length; i++) {
                if (i > 0) {
                    b.append(" / ");
                }
                b.append(items[i]);
            }
            return b.toString();
        }
        return text.length() == 0 ? placeholder : text;
    }

    @Override
    public String displayText() {
        String shown = valueText();
        return design ? "[" + label() + ": " + shown + "]" : shown;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof ContentControl)) {
            return false;
        }
        ContentControl c = (ContentControl) o;
        if (c.items.length != items.length) {
            return false;
        }
        for (int i = 0; i < items.length; i++) {
            if (!items[i].equals(c.items[i])) {
                return false;
            }
        }
        return type == c.type && tag.equals(c.tag) && title.equals(c.title) && text.equals(c.text)
                && placeholder.equals(c.placeholder) && dateFormat.equals(c.dateFormat)
                && gallery.equals(c.gallery) && checked == c.checked && lockContent == c.lockContent
                && lockControl == c.lockControl && design == c.design;
    }

    @Override
    public int hashCode() {
        int h = type * 31 + tag.hashCode();
        h = h * 31 + text.hashCode();
        h = h * 31 + items.length;
        return h * 4 + (checked ? 1 : 0) + (design ? 2 : 0);
    }

    @Override
    public String toString() {
        return "[" + typeName() + " " + tag + "]";
    }
}
