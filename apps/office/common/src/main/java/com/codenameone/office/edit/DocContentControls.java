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

import com.codename1.ui.FontImage;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.ContentControl;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Inline;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.ArrayList;
import java.util.List;

/// The Developer tab's content controls: inserting each kind, the pickers a tap on one opens,
/// design mode and the properties of the control at the caret.
final class DocContentControls {
    private static final String TAB = "Developer";
    private static final String GROUP = "Controls";
    private final DocumentView view;
    private boolean design;

    DocContentControls(DocumentView view) {
        this.view = view;
    }

    void register(CommandSet set) {
        view.setControlListener(this::pick);
        simple(set, "developer.richText", "Rich text content control", FontImage.MATERIAL_TEXT_FIELDS,
                ContentControl.RICH_TEXT);
        simple(set, "developer.plainText", "Plain text content control", FontImage.MATERIAL_SHORT_TEXT,
                ContentControl.PLAIN_TEXT);
        simple(set, "developer.picture", "Picture content control", FontImage.MATERIAL_IMAGE,
                ContentControl.PICTURE);
        simple(set, "developer.buildingBlock", "Building block gallery content control",
                FontImage.MATERIAL_VIEW_MODULE, ContentControl.BUILDING_BLOCK);
        simple(set, "developer.checkBox", "Check box content control", FontImage.MATERIAL_CHECK_BOX,
                ContentControl.CHECK_BOX);
        listed(set, "developer.comboBox", "Combo box content control", FontImage.MATERIAL_ARROW_DROP_DOWN_CIRCLE,
                ContentControl.COMBO_BOX);
        listed(set, "developer.dropDown", "Drop-down list content control", FontImage.MATERIAL_ARROW_DROP_DOWN,
                ContentControl.DROP_DOWN);
        simple(set, "developer.datePicker", "Date picker content control", FontImage.MATERIAL_EVENT,
                ContentControl.DATE);
        listed(set, "developer.repeatingSection", "Repeating section content control", FontImage.MATERIAL_REPEAT,
                ContentControl.REPEATING_SECTION);
        set.add(new OfficeCommand("developer.designMode", TAB, GROUP, "Design mode",
                FontImage.MATERIAL_DESIGN_SERVICES, a -> setDesign(!design)).on(() -> design));
        set.add(new OfficeCommand("developer.properties", TAB, GROUP, "Control properties",
                FontImage.MATERIAL_TUNE, a -> {
                    ContentControl c = atCaret();
                    if (c == null) {
                        Ask.tell("Control properties", "Put the caret on a content control first.");
                        return;
                    }
                    String v = Ask.value("Control properties", "Tag, title and placeholder, comma separated",
                            c.tag + ", " + c.title + ", " + c.placeholder);
                    if (v != null) {
                        properties(v);
                    }
                }).arg("tag, title and placeholder, comma separated", this::properties));
    }

    private void simple(CommandSet set, String id, String label, char icon, final int type) {
        set.add(new OfficeCommand(id, TAB, GROUP, label, icon, a -> insert(control(type, new String[0]))));
    }

    private void listed(CommandSet set, String id, final String label, char icon, final int type) {
        set.add(new OfficeCommand(id, TAB, GROUP, label, icon, a -> {
            String v = Ask.value(label, "Items, comma separated", "Item 1, Item 2");
            if (v != null) {
                insertListed(type, v);
            }
        }).arg("items, comma separated", v -> insertListed(type, v)));
    }

    private String insertListed(int type, String v) {
        String[] items = items(v);
        if (items.length == 0) {
            return "Give at least one item";
        }
        return insert(control(type, items)) ? null : "Put the caret in the text first";
    }

    private ContentControl control(int type, String[] items) {
        return new ContentControl(type, null, null, null, null, items, null,
                type == ContentControl.BUILDING_BLOCK ? "Quick Parts" : null, false, false, false, design);
    }

    /// The items of a comma separated list, trimmed, empty ones dropped.
    static String[] items(String v) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= v.length(); i++) {
            if (i == v.length() || v.charAt(i) == ',') {
                String s = v.substring(start, i).trim();
                if (s.length() > 0) {
                    out.add(s);
                }
                start = i + 1;
            }
        }
        return out.toArray(new String[out.size()]);
    }

    private DocumentModel model() {
        return view.getModel();
    }

    boolean insert(ContentControl c) {
        TextPosition at = view.getCaret();
        if (at == null) {
            return false;
        }
        view.setCaret(model().insertObject(at, c));
        return true;
    }

    private int offsetAtCaret(Paragraph p, int offset) {
        if (offset < p.text.length() && p.text.objectAt(offset) instanceof ContentControl) {
            return offset;
        }
        if (offset > 0 && p.text.objectAt(offset - 1) instanceof ContentControl) {
            return offset - 1;
        }
        return -1;
    }

    ContentControl atCaret() {
        TextPosition c = view.getCaret();
        Paragraph p = c == null ? null : model().findParagraph(c.paragraphId);
        int at = p == null ? -1 : offsetAtCaret(p, c.offset);
        Inline o = at < 0 ? null : p.text.objectAt(at);
        return o instanceof ContentControl ? (ContentControl) o : null;
    }

    private void replace(TextPosition at, ContentControl c) {
        Paragraph p = model().findParagraph(at.paragraphId);
        if (p != null && p.text.objectAt(at.offset) instanceof ContentControl) {
            model().replaceParagraph(p.withText(p.text.withObject(at.offset, c)));
        }
    }

    String properties(String v) {
        TextPosition c = view.getCaret();
        Paragraph p = c == null ? null : model().findParagraph(c.paragraphId);
        int at = p == null ? -1 : offsetAtCaret(p, c.offset);
        if (at < 0) {
            return "Put the caret on a content control first";
        }
        ContentControl old = (ContentControl) p.text.objectAt(at);
        List<String> parts = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= v.length(); i++) {
            if (i == v.length() || v.charAt(i) == ',') {
                parts.add(v.substring(start, i).trim());
                start = i + 1;
            }
        }
        String tag = parts.get(0);
        String title = parts.size() > 1 ? parts.get(1) : old.title;
        String placeholder = parts.size() > 2 ? parts.get(2) : old.placeholder;
        replace(new TextPosition(p.id, at), old.withProperties(tag, title, placeholder));
        return null;
    }

    /// Shows or hides every control's boundary and tag.
    void setDesign(boolean value) {
        design = value;
        Document d = model().getDocument();
        List<Block> out = new ArrayList<Block>();
        boolean changed = false;
        for (Block b : d.blocks) {
            if (b instanceof Paragraph) {
                Paragraph p = (Paragraph) b;
                RichText t = p.text;
                for (int i = 0; i < t.length(); i++) {
                    Inline o = t.objectAt(i);
                    if (o instanceof ContentControl && ((ContentControl) o).design != value) {
                        t = t.withObject(i, ((ContentControl) o).withDesign(value));
                    }
                }
                if (t != p.text) { // NOPMD CompareObjectsWithEquals - same instance when unchanged
                    out.add(p.withText(t));
                    changed = true;
                    continue;
                }
            }
            out.add(b);
        }
        if (changed) {
            model().setDocument(d.withBlocks(out));
        }
    }

    /// What a tap on a control whose value is picked opens: the list, a date, or a value.
    void pick(final TextPosition at, final ContentControl c) {
        if (c.lockContent) {
            Ask.tell(c.label(), "This control's content is locked.");
            return;
        }
        if (c.type == ContentControl.COMBO_BOX || c.type == ContentControl.DROP_DOWN) {
            boolean combo = c.type == ContentControl.COMBO_BOX;
            String[] labels = new String[c.itemCount() + (combo ? 1 : 0)];
            Runnable[] acts = new Runnable[labels.length];
            int checked = -1;
            for (int i = 0; i < c.itemCount(); i++) {
                final String item = c.item(i);
                labels[i] = item;
                acts[i] = () -> replace(at, c.withText(item));
                if (item.equals(c.text)) {
                    checked = i;
                }
            }
            if (combo) {
                labels[labels.length - 1] = "Other...";
                acts[labels.length - 1] = () -> {
                    String v = Ask.value(c.label(), "Your own value", c.text);
                    if (v != null) {
                        replace(at, c.withText(v.trim()));
                    }
                };
            }
            Ask.choose(null, c.label(), labels, checked, acts);
        } else if (c.type == ContentControl.DATE) {
            String v = Ask.value(c.label(), "A date: year-month-day", "");
            int[] ymd = v == null ? new int[0] : date(v);
            if (ymd.length == 3) {
                replace(at, c.withDate(ymd[0], ymd[1], ymd[2]));
            } else if (v != null) {
                Ask.tell(c.label(), "Not a date: " + v);
            }
        } else {
            String v = Ask.value(c.label(), "The control's content", c.text);
            if (v != null) {
                replace(at, c.withText(v.trim()));
            }
        }
    }

    /// Parses year-month-day, or an empty array when it is not a date.
    static int[] date(String v) {
        int[] out = new int[3];
        int part = 0;
        int n = -1;
        String s = v.trim();
        for (int i = 0; i <= s.length(); i++) {
            char ch = i < s.length() ? s.charAt(i) : '-';
            if (ch >= '0' && ch <= '9') {
                n = (n < 0 ? 0 : n * 10) + (ch - '0');
                if (n > 99999) {
                    return new int[0];
                }
            } else if (ch == '-' && n >= 0 && part < 3) {
                out[part++] = n;
                n = -1;
            } else {
                return new int[0];
            }
        }
        if (part != 3 || out[1] < 1 || out[1] > 12 || out[2] < 1 || out[2] > 31) {
            return new int[0];
        }
        return out;
    }
}
