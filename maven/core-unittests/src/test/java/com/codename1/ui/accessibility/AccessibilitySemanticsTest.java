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
package com.codename1.ui.accessibility;

import com.codename1.components.SpanLabel;
import com.codename1.ui.CN;
import com.codename1.ui.Dialog;
import com.codename1.components.Switch;
import com.codename1.io.Util;
import com.codename1.junit.UITestBase;
import com.codename1.junit.FormTest;
import com.codename1.ui.Button;
import com.codename1.ui.AccessibilityColorVisionDeficiency;
import com.codename1.ui.CheckBox;
import com.codename1.ui.ComboBox;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.Display;
import com.codename1.ui.Label;
import com.codename1.ui.Slider;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.list.DefaultListModel;
import com.codename1.ui.list.ListCellRenderer;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AccessibilitySemanticsTest extends UITestBase {

    @FormTest
    void touchOnlyPortsActivateButtonsAndToggleStateWithoutHardwareKeys() {
        implementation.setHardwareGameKeysSupported(false);
        try {
            Form form = form();
            Button button = place(form, new Button("Save"), 0, 0, 100, 40);
            CheckBox check = place(form, new CheckBox("Repeat header"), 0, 50, 150, 40);
            final int[] clicks = {0};
            button.addActionListener(e -> clicks[0]++);
            AccessibilityAction action = find(AccessibilityInspector.snapshot(form), button)
                    .getAction(AccessibilityAction.ACTIVATE);
            assertTrue(action.perform(button, null));
            assertEquals(1, clicks[0]);
            AccessibilityAction toggle = find(AccessibilityInspector.snapshot(form), check)
                    .getAction(AccessibilityAction.ACTIVATE);
            assertTrue(toggle.perform(check, null));
            assertTrue(check.isSelected());
            assertTrue(toggle.perform(check, null));
            assertFalse(check.isSelected());
            button.setEnabled(false);
            assertFalse(action.perform(button, null));
            assertEquals(1, clicks[0]);
        } finally {
            implementation.setHardwareGameKeysSupported(true);
        }
    }

    @FormTest
    void touchOnlyListAndComboItemsSelectAndDispatchExactlyOneAction() {
        implementation.setHardwareGameKeysSupported(false);
        try {
            Form form = form();
            for (com.codename1.ui.List<String> list : new com.codename1.ui.List[] {
                    new com.codename1.ui.List<String>("Home", "Insert", "Layout"),
                    new com.codename1.ui.ComboBox<String>("Home", "Insert", "Layout")}) {
                place(form, list, 0, 0, 200, 160);
                final int[] changes = {0};
                list.addActionListener(e -> changes[0]++);
                AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
                boolean picker = list instanceof com.codename1.ui.ComboBox;
                // a list's items are its children; a closed picker has none and is adjusted
                AccessibilityAction choose = picker
                        ? find(tree, list).getAction(AccessibilityAction.INCREMENT)
                        : tree.getNode(find(tree, list).getChildIds().get(1)).getAction(AccessibilityAction.ACTIVATE);
                if (picker) {
                    assertTrue(find(tree, list).getChildIds().isEmpty(), "a picker's choices are not its children");
                }
                assertTrue(choose.perform(list, null));
                assertEquals(1, list.getSelectedIndex());
                assertEquals(1, changes[0]);
                if (picker) {
                    AccessibilityAction adjust = find(AccessibilityInspector.snapshot(form), list)
                            .getAction(AccessibilityAction.SCROLL_FORWARD);
                    assertTrue(adjust.perform(list, null));
                    assertEquals(2, list.getSelectedIndex());
                    assertEquals(2, changes[0]);
                }
                // off its last choice, where adjusting changes nothing even when enabled
                list.setSelectedIndex(1);
                int previousChanges = changes[0];
                list.setEnabled(false);
                assertFalse(choose.perform(list, null));
                assertEquals(1, list.getSelectedIndex());
                assertEquals(previousChanges, changes[0]);
                list.remove();
            }
        } finally {
            implementation.setHardwareGameKeysSupported(true);
        }
    }

    @FormTest
    void semanticListActivationIsIndependentOfTheLastPointerDrag() throws Exception {
        java.lang.reflect.Field drag = Display.class.getDeclaredField("dragOccured");
        drag.setAccessible(true);
        Display display = Display.getInstance();
        boolean old = drag.getBoolean(display);
        try {
            Form form = form();
            for (com.codename1.ui.List<String> list : new com.codename1.ui.List[] {
                    new com.codename1.ui.List<String>("Home", "Insert"),
                    new com.codename1.ui.ComboBox<String>("Home", "Insert")}) {
                place(form, list, 0, 0, 200, 160);
                final int[] actions = {0};
                list.addActionListener(e -> actions[0]++);
                drag.setBoolean(display, true);
                assertTrue(display.hasDragOccured());
                AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
                AccessibilityAction choose = list instanceof com.codename1.ui.ComboBox
                        ? find(tree, list).getAction(AccessibilityAction.INCREMENT)
                        : tree.getNode(find(tree, list).getChildIds().get(1)).getAction(AccessibilityAction.ACTIVATE);
                assertTrue(choose.perform(list, null));
                assertEquals(1, list.getSelectedIndex());
                assertEquals(1, actions[0]);
                assertTrue(display.hasDragOccured(), "semantic actions must not reset pointer gesture state");
                list.remove();
            }
            class PointerList extends com.codename1.ui.List<String> {
                PointerList() { super("One", "Two"); }
                void pointerAction() { fireActionEvent(); }
            }
            PointerList pointer = new PointerList();
            final int[] actions = {0};
            pointer.addActionListener(e -> actions[0]++);
            pointer.pointerAction();
            assertEquals(0, actions[0], "ordinary pointer activation still respects the drag guard");
        } finally {
            drag.setBoolean(display, old);
        }
    }

    @FormTest
    void associatedLabelChangesInvalidateTheCachedSnapshot() {
        Form form = form();
        TextArea area = new TextArea("Field content");
        place(form, area, 0, 0, 200, 80);
        assertEquals("Field content", find(AccessibilityInspector.snapshot(form), area).getLabel());

        area.setLabelForComponent(new Label("Associated field label"));
        assertEquals("Associated field label", find(AccessibilityInspector.snapshot(form), area).getLabel());

        area.setLabelForComponent(null);
        assertEquals("Field content", find(AccessibilityInspector.snapshot(form), area).getLabel());
    }

    @FormTest
    void exposesPortableAccessibilityPreferencesWithSafeDefaults() {
        Display display = Display.getInstance();
        assertEquals(AccessibilityColorVisionDeficiency.UNKNOWN, display.getColorVisionDeficiency());
        assertFalse(display.isHighContrastEnabled());
        assertFalse(display.isDifferentiateWithoutColorEnabled());
        assertFalse(display.isReduceMotionEnabled());
        assertFalse(display.isReduceTransparencyEnabled());
        assertFalse(display.isBoldTextEnabled());
        assertFalse(display.isInvertColorsEnabled());
        assertFalse(display.isGrayscaleEnabled());
        assertFalse(display.isOnOffSwitchLabelsEnabled());
        assertFalse(display.isScreenReaderEnabled());
    }

    @FormTest
    void infersRolesStatesValuesAndActionsForBuiltInControls() {
        Form form = form();
        Button button = place(form, new Button("Save"), 10, 10, 100, 30);
        CheckBox checkbox = place(form, new CheckBox("Remember me"), 10, 50, 140, 30);
        checkbox.setSelected(true);
        Slider slider = place(form, new Slider(), 10, 90, 200, 30);
        slider.setEditable(true);
        slider.setMinValue(10);
        slider.setMaxValue(50);
        slider.setProgress(30);
        TextField field = place(form, new TextField("hello"), 10, 130, 200, 35);

        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        AccessibilityNodeSnapshot buttonNode = find(tree, button);
        AccessibilityNodeSnapshot checkNode = find(tree, checkbox);
        AccessibilityNodeSnapshot sliderNode = find(tree, slider);
        AccessibilityNodeSnapshot fieldNode = find(tree, field);

        assertEquals(AccessibilityRole.BUTTON, buttonNode.getRole());
        assertEquals("Save", buttonNode.getLabel());
        button.getSemantics().setIdentifier("save-button");
        tree = AccessibilityInspector.snapshot(form);
        assertEquals(button, tree.getNodeByIdentifier("save-button").getComponent());
        assertNotNull(buttonNode.getAction(AccessibilityAction.ACTIVATE));
        assertEquals(AccessibilityRole.CHECKBOX, checkNode.getRole());
        assertEquals(AccessibilityCheckedState.CHECKED, checkNode.getChecked());
        assertEquals(30d, sliderNode.getRange().getCurrent());
        assertNotNull(sliderNode.getAction(AccessibilityAction.INCREMENT));
        assertEquals(AccessibilityRole.TEXT_FIELD, fieldNode.getRole());
        assertEquals("hello", fieldNode.getLabel());
        assertNotNull(fieldNode.getAction(AccessibilityAction.SET_TEXT));
    }

    /// A password field must never publish its own contents as its label.
    ///
    /// The label fallback exists so an unlabelled field still announces
    /// something, and for an obscured field the only thing it has to offer is
    /// the secret: Component.focusGainedInternal() would have the platform
    /// speak it aloud on a port with no accessibility tree, and the node's
    /// label carries it into the snapshot every port with one publishes. The
    /// obscured state still has to be reported, because that is what tells a
    /// port to use its secure-field role -- which is what stops the screen
    /// reader echoing characters as they are typed.
    @FormTest
    void anEmptyFieldSaysItsNameIsAPlaceholder() {
        Form form = form();
        TextField search = place(form, new TextField("", "Search files", 30, TextField.ANY), 10, 10, 200, 35);
        TextField secret = place(form, new TextField("hunter2", "Password", 30, TextField.PASSWORD), 10, 50, 200, 35);

        AccessibilityNodeSnapshot empty = find(AccessibilityInspector.snapshot(form), search);
        assertEquals("Search files", empty.getLabel(), "an empty field is named by its hint");
        assertEquals("Search files", empty.getHint(),
                "and says the name is its placeholder, which a port presents as its own field does");

        search.setText("budget");
        AccessibilityNodeSnapshot typed = find(AccessibilityInspector.snapshot(form), search);
        assertEquals("Search files", typed.getLabel(), "a field keeps its name when something is typed");
        assertEquals("budget", typed.getValue(), "and what is typed is its value, as a native field reads both");
        assertNull(typed.getHint(), "typed text is not a placeholder");

        AccessibilityNodeSnapshot hidden = find(AccessibilityInspector.snapshot(form), secret);
        assertEquals("Password", hidden.getLabel(), "a secret field is named by its hint");
        assertNull(hidden.getValue(), "and never publishes what is in it");
        assertNull(hidden.getHint(), "but it is not empty, so the name is not shown as a placeholder");
        assertEquals(Boolean.TRUE, hidden.getObscured());

        search.setText("");
        search.setAccessibilityText("Find");
        AccessibilityNodeSnapshot renamed = find(AccessibilityInspector.snapshot(form), search);
        assertEquals("Find", renamed.getLabel(), "a name the application gave is the name");
        assertEquals("Search files", renamed.getHint(), "and the placeholder is still read, after it");
    }

    @FormTest
    void aLabelledTextOrPopUpIsReadByItsNameAndWhatItShows() {
        Form form = form();
        form.setLayout(com.codename1.ui.layouts.BoxLayout.y());
        Label where = new Label("Where");
        Label place = new Label("On this device");
        place.setLabelForComponent(where);
        Label named = new Label("Kept");
        named.setAccessibilityText("Status");
        Label folderLabel = new Label("Where");
        Button folder = new Button("Documents");
        folder.addActionListener(e -> { });
        Container popup = new Container(new com.codename1.ui.layouts.BorderLayout());
        popup.add(com.codename1.ui.layouts.BorderLayout.CENTER, folder);
        popup.add(com.codename1.ui.layouts.BorderLayout.EAST, new Label(""));
        popup.setLeadComponent(folder);
        popup.setLabelForComponent(folderLabel);
        form.add(where).add(place).add(named).add(folderLabel).add(popup);
        form.show();
        form.revalidate();

        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        AccessibilityNodeSnapshot placeNode = find(tree, place);
        assertEquals("Where", placeNode.getLabel());
        assertEquals("On this device", placeNode.getValue(), "the place it names was not read at all");
        assertNull(find(tree, named).getValue(), "a name the application chose replaces the text");
        AccessibilityNodeSnapshot popupNode = find(tree, popup);
        assertEquals(AccessibilityRole.BUTTON, popupNode.getRole());
        assertEquals("Where", popupNode.getLabel(), "a pop-up is called by the label beside it");
        assertEquals("Documents", popupNode.getValue(), "and its choice is read after the name");
        // the name is said with what it names, so the label beside it is not read again alone
        assertNull(findOrNull(tree, where), "Where was read, then Where, On this device");
        assertNull(findOrNull(tree, folderLabel));
    }

    @FormTest
    void aLabelledFieldIsReadByItsNameAndItsText() {
        Form form = form();
        Label caption = place(form, new Label("Name"), 10, 10, 200, 35);
        TextField name = place(form, new TextField("Logo"), 10, 50, 200, 35);
        name.setLabelForComponent(caption);
        TextField bare = place(form, new TextField("Logo"), 10, 90, 200, 35);

        Label free = place(form, new Label("Notes"), 10, 210, 200, 35);
        Label pressable = place(form, new Label("Size"), 10, 250, 200, 35);
        pressable.getSemantics().addAction(new AccessibilityAction(AccessibilityAction.ACTIVATE, null,
                new AccessibilityAction.Handler() {
                    @Override
                    public boolean perform(Component component, Object argument) {
                        return true;
                    }
                }));
        TextField size = place(form, new TextField("12"), 10, 290, 200, 35);
        size.setLabelForComponent(pressable);

        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        AccessibilityNodeSnapshot named = find(tree, name);
        assertEquals("Name", named.getLabel(), "the associated label names the field");
        assertNull(findOrNull(tree, caption), "the label is read with its field, not again on its own");
        assertNotNull(findOrNull(tree, free), "a label that names nothing is still read");
        assertNotNull(findOrNull(tree, pressable), "and one that can be pressed keeps its node");
        assertEquals("Logo", named.getValue(), "and what is in it is still read, as its value");
        AccessibilityNodeSnapshot unnamed = find(tree, bare);
        assertEquals("Logo", unnamed.getLabel(), "a field with no name is read by its text");
        assertNull(unnamed.getValue(), "once");

        name.setText("");
        AccessibilityNodeSnapshot emptied = find(AccessibilityInspector.snapshot(form), name);
        assertEquals("Name", emptied.getLabel());
        assertNull(emptied.getValue());
        assertEquals("Name", emptied.getHint(), "an empty field's name is shown as its placeholder, not as typed text");

        Label modeCaption = place(form, new Label("Blend mode"), 10, 130, 200, 35);
        final int[] opened = new int[1];
        ComboBox<Object> mode = place(form, new ComboBox<Object>("Normal", "Multiply") {
            @Override
            protected void fireClicked() {
                opened[0]++;
            }
        }, 10, 170, 200, 35);
        mode.setLabelForComponent(modeCaption);
        AccessibilityNodeSnapshot picker = find(AccessibilityInspector.snapshot(form), mode);
        assertEquals("Blend mode", picker.getLabel(), "a labelled picker is named by its label");
        assertEquals("Normal", picker.getValue(), "and its choice is read too, as its value");
        assertEquals(AccessibilityRole.COMBO_BOX, picker.getRole(), "it is a picker, not a list");
        assertTrue(picker.getAction(AccessibilityAction.INCREMENT).perform(mode, null),
                "adjusted to the next choice, as a native picker is");
        assertEquals("Multiply", find(AccessibilityInspector.snapshot(form), mode).getValue());
        AccessibilityAction open = find(AccessibilityInspector.snapshot(form), mode).getAction(AccessibilityAction.ACTIVATE);
        assertNotNull(open, "a double tap opens it, as a tap does");
        assertTrue(open.perform(mode, null));
        assertEquals(1, opened[0], "its choices were opened");
    }

    @FormTest
    void wrappedTextIsTextAndNotAnEditBox() {
        Form form = form();
        com.codename1.components.SpanLabel note = place(form,
                new com.codename1.components.SpanLabel("Start something new, or pick up where you left off."),
                10, 10, 300, 60);
        TextArea notes = place(form, new TextArea("Draft"), 10, 80, 300, 60);
        TextField shown = place(form, new TextField("42"), 10, 150, 300, 35);
        shown.setEditable(false);

        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        AccessibilityNodeSnapshot read = null;
        for (AccessibilityNodeSnapshot n : tree.getNodes().values()) {
            if ("Start something new, or pick up where you left off.".equals(n.getLabel())) {
                read = n;
            }
        }
        assertNotNull(read, "the wrapped text is read");
        assertEquals(AccessibilityRole.STATIC_TEXT, read.getRole(), "as text, not as a field to type in");
        assertEquals(AccessibilityRole.TEXT_FIELD, find(tree, notes).getRole(), "a text area to type in is a field");
        AccessibilityNodeSnapshot fixed = find(tree, shown);
        assertEquals(AccessibilityRole.TEXT_FIELD, fixed.getRole(), "and a read-only text field is still a field");
        assertEquals(Boolean.TRUE, fixed.getReadOnly());

        Label caption = place(form, new Label("Summary"), 10, 190, 300, 35);
        TextArea summary = place(form, new TextArea("Sales doubled"), 10, 230, 300, 60);
        summary.setEditable(false);
        summary.setLabelForComponent(caption);
        AccessibilityNodeSnapshot labelled = find(AccessibilityInspector.snapshot(form), summary);
        // read-only, but a text area all the same: its text can be selected and scrolled
        assertEquals(AccessibilityRole.TEXT_FIELD, labelled.getRole());
        assertEquals("Summary", labelled.getLabel(), "labelled text is named by its label");
        assertEquals("Sales doubled", labelled.getValue(), "and still says what it says");
    }

    @FormTest
    void aContainerWithALeadIsOneControl() {
        Form form = form();
        form.setLayout(com.codename1.ui.layouts.BoxLayout.y());
        final int[] fired = new int[3];
        Button lead = new Button("", "Container");
        lead.setUIID("Container");
        lead.setAccessibilityText("New Document");
        lead.addActionListener(e -> fired[0]++);
        Container card = new Container(com.codename1.ui.layouts.BoxLayout.y());
        card.add(new Label("Quantum Docs"));
        card.add(new com.codename1.components.SpanLabel("Reports and notes"));
        card.add(lead);
        card.setLeadComponent(lead);
        form.add(card);
        com.codename1.components.MultiButton multi = new com.codename1.components.MultiButton("First line");
        multi.setTextLine2("Second line");
        multi.addActionListener(e -> fired[1]++);
        form.add(multi);
        com.codename1.components.SpanButton span = new com.codename1.components.SpanButton("Span button text");
        form.add(span);
        Button open = new Button("Budget.xlsx");
        Button delete = new Button("Delete");
        delete.addActionListener(e -> fired[2]++);
        Container own = new Container(com.codename1.ui.layouts.BoxLayout.x());
        own.add(delete);
        own.setBlockLead(true);
        Container row = new Container(com.codename1.ui.layouts.BoxLayout.x());
        row.add(open).add(new Label("Yesterday")).add(own);
        row.setLeadComponent(open);
        form.add(row);
        final int[] removed = {0};
        com.codename1.components.Chip chip = new com.codename1.components.Chip("Draft").setRemovable(true);
        chip.addRemoveListener(e -> removed[0]++);
        form.add(chip);
        form.show();
        form.revalidate();

        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        AccessibilityNodeSnapshot cardNode = find(tree, card);
        assertEquals(AccessibilityRole.BUTTON, cardNode.getRole());
        assertEquals("New Document", cardNode.getLabel(), "named by its lead");
        assertEquals("Quantum Docs, Reports and notes", cardNode.getDescription(), "and the text on it is read too");
        assertEquals(card.getHeight(), cardNode.getBounds().getHeight(),
                "over the whole card, which is where a touch goes to the lead: the lead itself has no size");
        assertTrue(cardNode.getChildIds().isEmpty());
        for (AccessibilityNodeSnapshot n : tree.getNodes().values()) {
            assertNotEquals("Quantum Docs", n.getLabel(), "the card's text is not a second, dead node");
        }
        assertTrue(cardNode.getAction(AccessibilityAction.ACTIVATE).perform(card, null));
        assertEquals(1, fired[0], "activating the card is pressing it");

        AccessibilityNodeSnapshot multiNode = null;
        AccessibilityNodeSnapshot spanNode = null;
        AccessibilityNodeSnapshot rowNode = find(tree, row);
        for (AccessibilityNodeSnapshot n : tree.getNodes().values()) {
            if ("First line, Second line".equals(n.getLabel())) {
                multiNode = n;
            } else if ("Span button text".equals(n.getLabel())) {
                spanNode = n;
            }
        }
        assertNotNull(multiNode, "a MultiButton is one button read line by line, in reading order");
        assertEquals(AccessibilityRole.BUTTON, multiNode.getRole());
        assertTrue(multiNode.getBounds().getWidth() > 0 && multiNode.getBounds().getHeight() > 0,
                "with an area: it was an unnamed button of no width");
        assertTrue(multiNode.getAction(AccessibilityAction.ACTIVATE).perform(multiNode.getComponent(), null));
        assertEquals(1, fired[1]);
        assertNotNull(spanNode, "a SpanButton is one button named by its text");
        assertEquals(AccessibilityRole.BUTTON, spanNode.getRole());
        assertTrue(spanNode.getBounds().getWidth() > 0);

        assertEquals("Budget.xlsx", rowNode.getLabel());
        assertEquals("Yesterday", rowNode.getDescription());
        assertEquals(1, rowNode.getChildIds().size(), "a part that keeps its own events keeps its own node");
        AccessibilityNodeSnapshot deleteNode = tree.getNode(rowNode.getChildIds().get(0));
        assertEquals("Delete", deleteNode.getLabel());
        assertTrue(deleteNode.getAction(AccessibilityAction.ACTIVATE).perform(delete, null));
        assertEquals(1, fired[2]);

        AccessibilityNodeSnapshot chipNode = null;
        for (AccessibilityNodeSnapshot n : tree.getNodes().values()) {
            if ("Draft".equals(n.getLabel())) {
                chipNode = n;
            }
        }
        assertNotNull(chipNode, "a chip is one control named by its text");
        AccessibilityAction dismiss = chipNode.getAction(AccessibilityAction.DISMISS);
        assertNotNull(dismiss, "and a removable one can be removed: its close icon has no listener of its own");
        assertEquals("Remove", dismiss.getLabel(), "by name: Android lists it with the chip's actions");
        assertTrue(dismiss.perform(chipNode.getComponent(), null));
        assertEquals(1, removed[0]);
        chip.setRemovable(false);
        AccessibilityTreeSnapshot fixed = AccessibilityInspector.snapshot(form);
        AccessibilityNodeSnapshot fixedChip = null;
        for (AccessibilityNodeSnapshot n : fixed.getNodes().values()) {
            if ("Draft".equals(n.getLabel())) {
                fixedChip = n;
            }
        }
        assertNotNull(fixedChip, "it is still there to be read");
        assertNull(fixedChip.getAction(AccessibilityAction.DISMISS), "a chip that cannot be removed says so");
    }

    @FormTest
    void aSwitchReportsItsStateAndActivatesLikeATap() {
        Form form = form();
        Switch reminders = place(form, new Switch(), 0, 0, 100, 40);
        form.show();                    // only the form on display is animated
        reminders.setAccessibilityText("Reminders");
        final int[] events = {0};
        reminders.addActionListener(e -> events[0]++);

        AccessibilityNodeSnapshot off = find(AccessibilityInspector.snapshot(form), reminders);
        assertEquals(AccessibilityRole.SWITCH, off.getRole());
        assertEquals(AccessibilityCheckedState.UNCHECKED, off.getChecked());

        reminders.setValue(true);
        assertEquals(AccessibilityCheckedState.CHECKED,
                find(AccessibilityInspector.snapshot(form), reminders).getChecked());
        assertEquals(0, events[0], "setValue is not a user action");

        assertTrue(off.getAction(AccessibilityAction.ACTIVATE).perform(reminders, null));
        // The thumb slides first. This test runs on the EDT, which has to be let go
        // for the slide to be animated.
        long limit = System.currentTimeMillis() + 3000;
        while (reminders.isValue() && System.currentTimeMillis() < limit) {
            Display.getInstance().invokeAndBlock(() -> Util.sleep(10));
        }
        assertFalse(reminders.isValue());
        assertEquals(1, events[0]);
        assertEquals(AccessibilityCheckedState.UNCHECKED,
                find(AccessibilityInspector.snapshot(form), reminders).getChecked());

        reminders.setEnabled(false);
        assertFalse(off.getAction(AccessibilityAction.ACTIVATE).perform(reminders, null));
        reminders.getSemantics().setChecked(AccessibilityCheckedState.MIXED);
        assertEquals(AccessibilityCheckedState.MIXED,
                find(AccessibilityInspector.snapshot(form), reminders).getChecked());
    }

    @FormTest
    void wrappedLabelTextIsStaticTextAndNotAnEditableField() {
        Form form = form();
        SpanLabel paragraph = place(form, new SpanLabel("A paragraph that is only read."), 0, 0, 200, 80);
        TextArea readOnly = place(form, new TextArea("Terms"), 0, 90, 200, 40);
        readOnly.setEditable(false);
        TextArea editable = place(form, new TextArea("Notes"), 0, 140, 200, 40);

        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        AccessibilityNodeSnapshot text = find(tree, paragraph.getTextComponent());
        assertEquals(AccessibilityRole.STATIC_TEXT, text.getRole());
        assertEquals("A paragraph that is only read.", text.getLabel());
        assertNull(text.getReadOnly());
        assertNull(text.getMultiline());
        assertNull(text.getAction(AccessibilityAction.SET_TEXT));
        // A read-only text area is still a field: its text can be selected and scrolled.
        assertEquals(AccessibilityRole.TEXT_FIELD, find(tree, readOnly).getRole());
        assertEquals(AccessibilityRole.TEXT_FIELD, find(tree, editable).getRole());
    }

    // A dialog's message was announced as an empty, read-only field: the error a dialog
    // showed never reached a screen reader. It is text, read by its words.
    @FormTest
    void aDialogMessageIsReadAsText() throws Exception {
        implementation.setBuiltinSoundsEnabled(false);
        final AccessibilityNodeSnapshot[] message = new AccessibilityNodeSnapshot[1];
        final boolean[] shown = new boolean[1];
        Thread showThread = new Thread(() -> Dialog.show("Error", "That e-mail is taken.", "OK", null));
        showThread.start();
        CN.invokeAndBlock(() -> {
            // until the thread is done, which it is once the dialog was closed, however late it came
            long deadline = System.currentTimeMillis() + 3000L;
            while (System.currentTimeMillis() < deadline && showThread.isAlive()) {
                CN.callSeriallyAndWait(() -> {
                    if (CN.getCurrentForm() instanceof Dialog) {
                        shown[0] = true;
                        for (AccessibilityNodeSnapshot n
                                : AccessibilityInspector.snapshot(CN.getCurrentForm()).getNodes().values()) {
                            if ("That e-mail is taken.".equals(n.getLabel())
                                    || "That e-mail is taken.".equals(n.getValue())) {
                                message[0] = n;
                            }
                        }
                        ((Dialog) CN.getCurrentForm()).dispose();
                    }
                });
                try {
                    showThread.join(20L);
                } catch (InterruptedException ignored) {
                }
            }
        });
        assertFalse(showThread.isAlive(), "the dialog was shown and closed");
        assertNotNull(message[0], "the message is in the tree");
        assertEquals(AccessibilityRole.STATIC_TEXT, message[0].getRole(), "and read as text");
        assertEquals("That e-mail is taken.", message[0].getLabel(), "by its words");
        assertNull(message[0].getAction(AccessibilityAction.SET_TEXT));
    }

    @FormTest
    void aPasswordFieldNeverPublishesItsContentsAsItsLabel() {
        Form form = form();
        TextField secret = place(form, new TextField("hunter2"), 10, 10, 200, 35);
        secret.setConstraint(TextArea.PASSWORD);
        TextField plain = place(form, new TextField("hunter2"), 10, 50, 200, 35);

        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        AccessibilityNodeSnapshot secretNode = find(tree, secret);

        assertNull(secretNode.getLabel(), "a password must not leak through the label");
        assertNull(secret.getAccessibilityText(),
                "nor through the announce-on-focus path, which reads the same method");
        assertEquals(Boolean.TRUE, secretNode.getObscured());
        assertNull(secretNode.getValue(), "and it is not published as a value either");

        // The fallback is untouched for an ordinary field, which is the whole
        // reason it exists.
        assertEquals("hunter2", find(tree, plain).getLabel());

        // A label the developer chose still wins -- the exclusion is only of
        // the field's own contents, not of everything.
        secret.setAccessibilityText("Password");
        assertEquals("Password",
                find(AccessibilityInspector.snapshot(form), secret).getLabel());
    }

    @FormTest
    void explicitSemanticsOverrideInferredValuesAndLegacyTextMapsToLabel() {
        Form form = form();
        Button button = place(form, new Button("Visual"), 10, 10, 100, 30);
        button.setAccessibilityText("Legacy");
        assertEquals("Legacy", button.getSemantics().getLabel());
        button.getSemantics().setLabel("Semantic").setRole(AccessibilityRole.SWITCH)
                .setChecked(AccessibilityCheckedState.MIXED).setHint("Changes mode");

        AccessibilityNodeSnapshot node = find(AccessibilityInspector.snapshot(form), button);
        assertEquals("Semantic", node.getLabel());
        assertEquals("Semantic", button.getAccessibilityText());
        assertEquals(AccessibilityRole.SWITCH, node.getRole());
        assertEquals(AccessibilityCheckedState.MIXED, node.getChecked());
        assertEquals("Changes mode", node.getHint());
    }

    @FormTest
    void groupingCanMergeOrPromoteDescendants() {
        Form form = form();
        Container merged = place(form, new Container(), 0, 0, 200, 100);
        Label first = place(merged, new Label("First"), 0, 0, 100, 30);
        place(merged, new Label("Second"), 0, 35, 100, 30);
        merged.getSemantics().setRole(AccessibilityRole.GENERIC)
                .setGrouping(AccessibilityGrouping.MERGE_DESCENDANTS);

        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        AccessibilityNodeSnapshot mergedNode = find(tree, merged);
        assertTrue(mergedNode.getLabel().contains("First"));
        assertTrue(mergedNode.getLabel().contains("Second"));
        assertTrue(mergedNode.getChildIds().isEmpty());
        assertNull(findOrNull(tree, first));

        merged.getSemantics().setGrouping(AccessibilityGrouping.EXCLUDE);
        tree = AccessibilityInspector.snapshot(form);
        assertNull(findOrNull(tree, merged));
        assertNotNull(findOrNull(tree, first));
    }

    @FormTest
    void sortKeysProduceExplicitTraversalOrder() {
        Form form = form();
        Button second = place(form, new Button("Second"), 0, 0, 100, 30);
        Button first = place(form, new Button("First"), 0, 40, 100, 30);
        second.getSemantics().setSortKey(2);
        first.getSemantics().setSortKey(1);

        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        AccessibilityNodeSnapshot formNode = find(tree, form);
        int firstIndex = formNode.getChildIds().indexOf(Long.valueOf(find(tree, first).getId()));
        int secondIndex = formNode.getChildIds().indexOf(Long.valueOf(find(tree, second).getId()));
        assertTrue(firstIndex >= 0 && secondIndex >= 0 && firstIndex < secondIndex);
    }

    @FormTest
    void rendererBackedListsExposeStableVirtualCollectionItems() {
        Form form = form();
        com.codename1.ui.List<String> list = new com.codename1.ui.List<String>(
                new DefaultListModel<String>("Alpha", "Beta", "Gamma"));
        place(form, list, 0, 0, 200, 160);
        list.setSelectedIndex(1);

        AccessibilityTreeSnapshot first = AccessibilityInspector.snapshot(form);
        AccessibilityNodeSnapshot listNode = find(first, list);
        assertEquals(3, listNode.getChildIds().size());
        AccessibilityNodeSnapshot beta = first.getNode(listNode.getChildIds().get(1).longValue());
        assertTrue(beta.getLabel().contains("Beta"));
        assertEquals(Boolean.TRUE, beta.getSelected());
        assertEquals(2, beta.getCollectionItemInfo().getPositionInSet());
        long stableId = beta.getId();

        list.setSelectedIndex(2);
        AccessibilityTreeSnapshot second = AccessibilityInspector.snapshot(form);
        AccessibilityNodeSnapshot secondList = find(second, list);
        assertEquals(stableId, secondList.getChildIds().get(1).longValue());
        assertEquals(Boolean.FALSE, second.getNode(stableId).getSelected());
    }

    @FormTest
    void largeRendererBackedListsOnlyMaterializeTheViewport() {
        Form form = form();
        String[] values = new String[1000];
        for (int i = 0; i < values.length; i++) {
            values[i] = "Row " + i;
        }
        final int[] rendererCalls = new int[1];
        final Label rendererLabel = new Label();
        com.codename1.ui.List<String> list = new com.codename1.ui.List<String>(
                new DefaultListModel<String>(values));
        list.getSemantics().setLabel("Large result list");
        list.setRenderer(new ListCellRenderer<String>() {
            public Component getListCellRendererComponent(com.codename1.ui.List list,
                    String value, int index, boolean selected) {
                rendererCalls[0]++;
                rendererLabel.setText(value);
                return rendererLabel;
            }

            public Component getListFocusComponent(com.codename1.ui.List list) {
                return null;
            }
        });
        place(form, list, 0, 0, 200, 120);
        rendererCalls[0] = 0;

        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        AccessibilityNodeSnapshot listNode = find(tree, list);
        assertTrue(listNode.getChildIds().size() < 50,
                "A 1000-row list should expose only its viewport-sized virtual window");
        assertTrue(rendererCalls[0] < 100,
                "Building list semantics must not invoke the renderer for every model row");
        assertEquals(1000, listNode.getCollectionInfo().getRowCount());
        assertNotNull(listNode.getAction(AccessibilityAction.SCROLL_FORWARD));
        assertNotNull(listNode.getAction(AccessibilityAction.SCROLL_BACKWARD));
        AccessibilityAssertions.assertNoErrors(tree);
    }

    @FormTest
    void clearingAValidationErrorClearsTheImpliedInvalidState() {
        AccessibilityNode node = new AccessibilityNode("validation-test");
        node.setValidationError("Required");
        assertEquals(Boolean.TRUE, node.getInvalid());
        node.setValidationError(null);
        assertNull(node.getValidationError());
        assertNull(node.getInvalid());
    }

    @FormTest
    void auditsInvalidRangesAndUnlabeledCustomActions() {
        Form form = form();
        Component custom = place(form, new Label(), 0, 0, 100, 30);
        custom.getSemantics().setRole(AccessibilityRole.SLIDER)
                .setRange(new AccessibilityRange(10, 5, 20, -1))
                .addAction(new AccessibilityAction("custom", null,
                        new AccessibilityAction.Handler() {
                            public boolean perform(Component component, Object argument) { return true; }
                        }));

        List<AccessibilityIssue> issues = AccessibilityAssertions.audit(AccessibilityInspector.snapshot(form));
        assertTrue(hasIssue(issues, "invalid-range"));
        assertTrue(hasIssue(issues, "unlabeled-custom-action"));
        assertThrows(AssertionError.class,
                () -> AccessibilityAssertions.assertNoErrors(AccessibilityInspector.snapshot(form)));
    }

    @FormTest
    void leadContainerIsOneNodeWithTheLeadsRoleLabelAndActions() {
        implementation.setHardwareGameKeysSupported(false);
        try {
            Form form = form();
            Container row = place(form, new Container(), 0, 0, 300, 60);
            Label title = place(row, new Label("Invoice 42"), 0, 0, 150, 30);
            TextField amount = place(row, new TextField("120 EUR"), 0, 30, 150, 30);
            Button lead = new Button("hidden");
            lead.setHidden(true);
            place(row, lead, 0, 0, 1, 1);
            row.setLeadComponent(lead);
            final int[] clicks = {0};
            lead.addActionListener(e -> clicks[0]++);

            AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
            AccessibilityNodeSnapshot node = find(tree, row);
            assertEquals(AccessibilityRole.BUTTON, node.getRole());
            assertTrue(node.getLabel().contains("Invoice 42"), node.getLabel());
            assertTrue(node.getLabel().contains("120 EUR"), node.getLabel());
            assertNull(findOrNull(tree, title), "descendants of a lead container must not be separate nodes");
            assertNull(findOrNull(tree, amount), "descendants of a lead container must not be separate nodes");
            assertNull(findOrNull(tree, lead));
            AccessibilityAction activate = node.getAction(AccessibilityAction.ACTIVATE);
            assertNotNull(activate);
            assertTrue(activate.perform(row, null));
            assertEquals(1, clicks[0]);
        } finally {
            implementation.setHardwareGameKeysSupported(true);
        }
    }

    @FormTest
    void leadContainerTakesTheCheckedStateOfACheckBoxLead() {
        Form form = form();
        Container row = place(form, new Container(), 0, 0, 300, 60);
        place(row, new Label("Notifications"), 0, 0, 150, 30);
        CheckBox lead = new CheckBox();
        lead.setHidden(true);
        place(row, lead, 0, 0, 1, 1);
        row.setLeadComponent(lead);
        AccessibilityNodeSnapshot node = find(AccessibilityInspector.snapshot(form), row);
        assertEquals(AccessibilityRole.CHECKBOX, node.getRole());
        assertEquals(AccessibilityCheckedState.UNCHECKED, node.getChecked());
        assertTrue(node.getAction(AccessibilityAction.ACTIVATE).perform(row, null));
        assertTrue(lead.isSelected());
        node = find(AccessibilityInspector.snapshot(form), row);
        assertEquals(AccessibilityCheckedState.CHECKED, node.getChecked());
    }

    @FormTest
    void changingTheLeadRebuildsTheMergedNode() {
        Form form = form();
        Container row = place(form, new Container(), 0, 0, 300, 60);
        place(row, new Label("Wifi"), 0, 0, 150, 30);
        Button button = place(row, new Button("go"), 0, 0, 1, 1);
        button.setHidden(true);
        CheckBox box = place(row, new CheckBox(), 0, 0, 1, 1);
        box.setHidden(true);
        row.setLeadComponent(button);
        assertEquals(AccessibilityRole.BUTTON, find(AccessibilityInspector.snapshot(form), row).getRole());
        row.setLeadComponent(box);
        assertEquals(AccessibilityRole.CHECKBOX, find(AccessibilityInspector.snapshot(form), row).getRole(),
                "a lead change must invalidate the cached tree");
    }

    @FormTest
    void activateFromAStaleNodeDoesNothingOnceTheLeadChanged() {
        Form form = form();
        Container row = place(form, new Container(), 0, 0, 300, 60);
        place(row, new Label("Row"), 0, 0, 150, 30);
        Button first = place(row, new Button("a"), 0, 0, 1, 1);
        Button second = place(row, new Button("b"), 0, 0, 1, 1);
        final int[] clicks = {0, 0};
        first.addActionListener(e -> clicks[0]++);
        second.addActionListener(e -> clicks[1]++);
        row.setLeadComponent(first);
        AccessibilityAction activate = find(AccessibilityInspector.snapshot(form), row)
                .getAction(AccessibilityAction.ACTIVATE);
        row.setLeadComponent(second);
        // The action was built for the first lead; the new lead may be another kind of
        // control, so the stale action does nothing and a fresh snapshot carries the
        // new lead's own action.
        assertFalse(activate.perform(row, null));
        assertEquals(0, clicks[0], "a replaced lead must not be activated");
        assertEquals(0, clicks[1], "a stale action must not run on the new lead");
        AccessibilityAction fresh = find(AccessibilityInspector.snapshot(form), row)
                .getAction(AccessibilityAction.ACTIVATE);
        fresh.perform(row, null);
        assertEquals(1, clicks[1]);
        row.setLeadComponent(null);
        assertFalse(fresh.perform(row, null));
        assertEquals(1, clicks[1]);
    }

    @FormTest
    void aSliderLeadKeepsItsRangeOnTheMergedNode() {
        Form form = form();
        Container row = place(form, new Container(), 0, 0, 300, 60);
        place(row, new Label("Volume"), 0, 0, 100, 30);
        Slider slider = place(row, new Slider(), 100, 0, 200, 30);
        slider.setEditable(true);
        row.setLeadComponent(slider);
        AccessibilityNodeSnapshot node = find(AccessibilityInspector.snapshot(form), row);
        assertNotNull(node.getRange(), "a merged slider node must carry the slider's range");
    }

    @FormTest
    void blockLeadDescendantStaysAChildOfTheMergedNode() {
        Form form = form();
        Container row = place(form, new Container(), 0, 0, 300, 60);
        Label title = place(row, new Label("Section"), 0, 0, 150, 30);
        Button delete = place(row, new Button("Delete"), 200, 0, 80, 30);
        delete.setBlockLead(true);
        Button lead = place(row, new Button("hidden"), 0, 0, 1, 1);
        lead.setHidden(true);
        row.setLeadComponent(lead);
        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        AccessibilityNodeSnapshot node = find(tree, row);
        assertNull(findOrNull(tree, title));
        AccessibilityNodeSnapshot deleteNode = findOrNull(tree, delete);
        assertNotNull(deleteNode, "a blockLead descendant acts on its own and must stay in the tree");
        assertEquals(node.getId(), deleteNode.getParentId());
        assertFalse(node.getLabel().contains("Delete"), node.getLabel());
    }

    private Form form() {
        Form form = new Form("Accessible form");
        form.setWidth(400);
        form.setHeight(600);
        form.getContentPane().setWidth(400);
        form.getContentPane().setHeight(600);
        return form;
    }

    private <T extends Component> T place(Container parent, T component, int x, int y, int w, int h) {
        parent.add(component);
        component.setX(x);
        component.setY(y);
        component.setWidth(w);
        component.setHeight(h);
        return component;
    }

    private AccessibilityNodeSnapshot find(AccessibilityTreeSnapshot tree, Component component) {
        AccessibilityNodeSnapshot node = findOrNull(tree, component);
        assertNotNull(node, "No semantic node for " + component);
        return node;
    }

    private AccessibilityNodeSnapshot findOrNull(AccessibilityTreeSnapshot tree, Component component) {
        for (AccessibilityNodeSnapshot node : tree.getNodes().values()) {
            if (node.getComponent() == component && node.getVirtualKey() == null) return node;
        }
        return null;
    }

    private boolean hasIssue(List<AccessibilityIssue> issues, String code) {
        for (AccessibilityIssue issue : issues) if (code.equals(issue.getCode())) return true;
        return false;
    }

    @FormTest
    void aHeadingThatNamesAFieldIsStillAHeading() {
        Form form = form();
        Label heading = new Label("Address");
        heading.getSemantics().setRole(AccessibilityRole.HEADING).setHeadingLevel(2);
        com.codename1.ui.TextField street = new com.codename1.ui.TextField();
        street.setLabelForComponent(heading);
        Label plain = new Label("City");
        com.codename1.ui.TextField city = new com.codename1.ui.TextField();
        city.setLabelForComponent(plain);
        form.addAll(heading, street, plain, city);
        form.show();
        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        assertEquals(AccessibilityRole.HEADING, find(tree, heading).getRole());
        boolean said = false;
        for (AccessibilityNodeSnapshot n : tree.getNodes().values()) {
            said |= n.getComponent() == plain;
        }
        assertFalse(said, "a plain caption is said with its field alone");
    }

    @FormTest
    void theSideMenuCanBeDismissed() {
        Form form = form();
        boolean top = com.codename1.ui.Toolbar.isOnTopSideMenu();
        com.codename1.ui.Toolbar.setOnTopSideMenu(true);
        try {
            com.codename1.ui.Toolbar tb = new com.codename1.ui.Toolbar();
            form.setToolbar(tb);
            tb.addCommandToSideMenu("Home", null, e -> { });
            form.show();
            tb.openSideMenu();
            flushSerialCalls();
            AccessibilityAction close = null;
            for (AccessibilityNodeSnapshot n : AccessibilityInspector.snapshot(form).getNodes().values()) {
                if (n.isModal() && n.getAction(AccessibilityAction.DISMISS) != null) {
                    close = n.getAction(AccessibilityAction.DISMISS);
                }
            }
            assertNotNull(close);
            assertTrue(close.perform(form, null));
        } finally {
            com.codename1.ui.Toolbar.setOnTopSideMenu(top);
        }
    }

    @FormTest
    void anObscuredDrawnFieldKeepsItsTextToItself() {
        class Drawn extends Component implements com.codename1.ui.TextHolder {
            public String getText() {
                return "hunter2";
            }

            public void setText(String text) {
            }
        }
        Form form = form();
        Drawn open = new Drawn();
        open.getSemantics().setRole(AccessibilityRole.TEXT_FIELD).setLabel("Name");
        Drawn secret = new Drawn();
        secret.getSemantics().setRole(AccessibilityRole.TEXT_FIELD).setLabel("PIN").setObscured(Boolean.TRUE);
        form.addAll(open, secret);
        form.show();
        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        assertEquals("hunter2", find(tree, open).getValue());
        assertNull(find(tree, secret).getValue());
    }

    @FormTest
    void aModalInsideAModalStaysTheOneOnTop() {
        Form form = form();
        Container outer = place(form, new Container(), 0, 0, 300, 300);
        outer.getSemantics().setModal(true).setLabel("Outer");
        Button under = place(outer, new Button("Under"), 0, 0, 100, 40);
        Container inner = place(outer, new Container(), 0, 50, 200, 200);
        inner.getSemantics().setModal(true).setLabel("Inner");
        Button over = place(inner, new Button("Over"), 0, 0, 100, 40);
        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        assertNotNull(findOrNull(tree, over));
        assertNull(findOrNull(tree, under), "covered by the inner one");
        Container later = place(form, new Container(), 0, 310, 200, 100);
        later.getSemantics().setModal(true).setLabel("Later");
        Button last = place(later, new Button("Last"), 0, 0, 100, 40);
        tree = AccessibilityInspector.snapshot(form);
        assertNotNull(findOrNull(tree, last));
        assertNull(findOrNull(tree, over), "a later one is over both");
    }

    @FormTest
    void textIsNotSetInAFieldThatBecameReadOnly() {
        class Drawn extends Component implements com.codename1.ui.TextHolder {
            private String text = "before";

            public String getText() {
                return text;
            }

            public void setText(String text) {
                this.text = text;
            }
        }
        Form form = form();
        Drawn drawn = place(form, new Drawn(), 0, 0, 200, 40);
        drawn.getSemantics().setRole(AccessibilityRole.TEXT_FIELD).setLabel("Name");
        TextArea area = place(form, new TextArea("before"), 0, 50, 200, 40);
        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        AccessibilityAction setDrawn = find(tree, drawn).getAction(AccessibilityAction.SET_TEXT);
        AccessibilityAction setArea = find(tree, area).getAction(AccessibilityAction.SET_TEXT);
        drawn.getSemantics().setReadOnly(Boolean.TRUE);
        area.setEditable(false);
        assertFalse(setDrawn.perform(drawn, "after"));
        assertFalse(setArea.perform(area, "after"));
        assertEquals("before", drawn.getText());
        assertEquals("before", area.getText());
    }

    @FormTest
    void aModalThatMergesItsContentsIsTheNodeThatStays() {
        Form form = form();
        Container outer = place(form, new Container(), 0, 0, 300, 300);
        outer.getSemantics().setModal(true).setLabel("Outer").setGrouping(AccessibilityGrouping.MERGE_DESCENDANTS);
        Container inner = place(outer, new Container(), 0, 50, 200, 200);
        inner.getSemantics().setModal(true).setLabel("Inner");
        assertNotNull(findOrNull(AccessibilityInspector.snapshot(form), outer));
    }

    @FormTest
    void aCaptionWithWordsOfItsOwnIsStillRead() {
        Form form = form();
        Label caption = place(form, new Label("DOB"), 10, 10, 200, 35);
        caption.setAccessibilityText("Date of birth");
        TextField born = place(form, new TextField("1990"), 10, 50, 200, 35);
        born.setLabelForComponent(caption);
        assertEquals("Date of birth", find(AccessibilityInspector.snapshot(form), caption).getLabel());
    }

    @FormTest
    void anObscuredTextIsNotPublishedAsAValue() {
        Form form = form();
        Label caption = place(form, new Label("Card"), 10, 10, 200, 35);
        Button card = place(form, new Button("4242 4242"), 10, 50, 200, 35);
        card.setLabelForComponent(caption);
        card.getSemantics().setObscured(true);
        assertNull(find(AccessibilityInspector.snapshot(form), card).getValue());
    }

    @FormTest
    void aNameGivenStaysWhenTheTextSaysTheSame() {
        Form form = form();
        TextField find = place(form, new TextField("Find"), 10, 10, 200, 35);
        find.setHint("Search files");
        find.getSemantics().setLabel("Find");
        TextField bare = place(form, new TextField("Find"), 10, 50, 200, 35);
        bare.setHint("Search files");
        Label folderLabel = place(form, new Label("Where"), 10, 90, 200, 35);
        Button folder = new Button("Documents");
        folder.addActionListener(e -> { });
        Container popup = new Container(new com.codename1.ui.layouts.BorderLayout());
        popup.add(com.codename1.ui.layouts.BorderLayout.CENTER, folder);
        popup.setLeadComponent(folder);
        popup.setLabelForComponent(folderLabel);
        popup.getSemantics().setValue("Documents");
        place(form, popup, 10, 130, 200, 35);

        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        assertEquals("Find", find(tree, find).getLabel(), "typing its name renamed the field");
        assertEquals("Find", find(tree, find).getValue());
        assertEquals("Search files", find(tree, bare).getLabel(), "without one the hint names it");
        assertEquals("Where", find(tree, popup).getLabel(), "a value of its own took the name away");
        assertEquals("Documents", find(tree, popup).getValue());
    }

    @FormTest
    void aCaptionInAModalOfAFieldBehindItIsStillRead() {
        Form form = form();
        TextField behind = place(form, new TextField("Main"), 0, 0, 200, 40);
        Container modal = place(form, new Container(), 0, 100, 300, 300);
        modal.getSemantics().setModal(true).setLabel("Layer");
        Label account = place(modal, new Label("Account"), 0, 0, 200, 40);
        behind.setLabelForComponent(account);
        Label name = place(modal, new Label("Name"), 0, 50, 200, 40);
        TextField field = place(modal, new TextField("Ann"), 0, 100, 200, 40);
        field.setLabelForComponent(name);
        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        assertNull(findOrNull(tree, behind));
        assertNotNull(findOrNull(tree, account), "nothing else says it");
        assertNull(findOrNull(tree, name), "said as the name of its field");
        assertEquals("Name", find(tree, field).getLabel());
    }

    @FormTest
    void aPopupClosedByATapOutsideCanBeDismissed() {
        Form form = form();
        Button behind = place(form, new Button("Behind"), 0, 0, 100, 40);
        form.show();
        com.codename1.components.InteractionDialog d = new com.codename1.components.InteractionDialog("Note");
        d.setDisposeWhenPointerOutOfBounds(true);
        d.setAnimateShow(false);
        d.add(new Label("Only text"));
        d.show(100, 100, 50, 50);
        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        assertNull(findOrNull(tree, behind));
        AccessibilityAction close = find(tree, d).getAction(AccessibilityAction.DISMISS);
        assertNotNull(close);
        assertTrue(close.perform(d, null));
        flushSerialCalls();
        assertFalse(d.isShowing());
        assertNotNull(findOrNull(AccessibilityInspector.snapshot(form), behind), "what it covered is back");
        d.setDisposeWhenPointerOutOfBounds(false);
        assertTrue(d.getSemantics().getActions().isEmpty());
        AccessibilityAction own = new AccessibilityAction(AccessibilityAction.DISMISS, "Mine", (c, a) -> true);
        d.getSemantics().addAction(own);
        d.setDisposeWhenPointerOutOfBounds(true);
        d.setDisposeWhenPointerOutOfBounds(false);
        assertSame(own, d.getSemantics().getActions().get(0), "the application's own stays");
    }

    @FormTest
    void aDialogCoveredSinceIsNotDismissed() {
        Form form = form();
        final int[] closed = new int[1];
        Container under = place(form, new Container(), 0, 0, 300, 300);
        under.getSemantics().setModal(true).setLabel("Under")
                .addAction(new AccessibilityAction(AccessibilityAction.DISMISS, "Close", (c, a) -> {
                    closed[0]++;
                    return true;
                }));
        long id = find(AccessibilityInspector.snapshot(form), under).getId();
        Container over = place(under, new Container(), 0, 0, 200, 100);
        over.getSemantics().setModal(true).setLabel("Over");
        AccessibilityManager.getInstance().performAction(id, AccessibilityAction.DISMISS, null);
        flushSerialCalls();
        assertEquals(0, closed[0]);
        over.remove();
        AccessibilityInspector.snapshot(form);
        AccessibilityManager.getInstance().performAction(id, AccessibilityAction.DISMISS, null);
        flushSerialCalls();
        assertEquals(1, closed[0]);
    }

    @FormTest
    void aPasswordIsNeverPublished() {
        Form form = form();
        com.codename1.ui.EditField field = new com.codename1.ui.EditField("hunter2", "", TextArea.PASSWORD);
        field.getSemantics().setLabel("Password");
        place(form, field, 0, 0, 200, 40);
        AccessibilityNodeSnapshot node = find(AccessibilityInspector.snapshot(form), field);
        assertNull(node.getValue());
        assertEquals(Boolean.TRUE, node.getObscured());
        field.setConstraint(TextArea.ANY);
        assertEquals("hunter2", find(AccessibilityInspector.snapshot(form), field).getValue());
        field.setConstraint(TextArea.PASSWORD);
        assertNull(find(AccessibilityInspector.snapshot(form), field).getValue());
    }

    @FormTest
    void aNameTheControlWasGivenIsKeptWhenItIsItsFirstLine() {
        Form form = form();
        com.codename1.components.MultiButton b = new com.codename1.components.MultiButton("Open");
        b.setTextLine2("Details");
        b.setAccessibilityText("Open");
        form.add(b);
        form.revalidate();
        AccessibilityNodeSnapshot node = find(AccessibilityInspector.snapshot(form), b);
        assertEquals("Open", node.getLabel());
        assertEquals("Details", node.getDescription());
    }

    @FormTest
    void mergedTextIsReadFromTheRightInRightToLeft() {
        Form form = form();
        for (int i = 0; i < 2; i++) {
            Container row = place(form, new Container(), 0, 50 * i, 300, 40);
            row.setRTL(i == 1);
            Button lead = place(row, new Button(), 200, 0, 50, 40);
            place(row, new Label("right"), 100, 0, 100, 40);
            place(row, new Label("left"), 0, 0, 100, 40);
            row.setLeadComponent(lead);
            assertEquals(i == 0 ? "left, right" : "right, left",
                    find(AccessibilityInspector.snapshot(form), row).getLabel());
        }
    }

    @FormTest
    void aControlThatMergesAModalKeepsItsNameAndActions() {
        Form form = form();
        Container card = place(form, new Container(), 0, 0, 300, 300);
        card.getSemantics().setLabel("Card").setGrouping(AccessibilityGrouping.MERGE_DESCENDANTS)
                .addAction(new AccessibilityAction("archive", "Archive", new AccessibilityAction.Handler() {
                    @Override
                    public boolean perform(Component source, Object argument) {
                        return true;
                    }
                }));
        Container inner = place(card, new Container(), 0, 50, 200, 200);
        inner.getSemantics().setModal(true).setLabel("Inner");
        Label behind = place(form, new Label("Behind"), 0, 310, 200, 30);
        AccessibilityTreeSnapshot tree = AccessibilityInspector.snapshot(form);
        assertNull(findOrNull(tree, inner), "it is part of the card");
        AccessibilityNodeSnapshot node = findOrNull(tree, card);
        assertNotNull(node);
        assertEquals("Card", node.getLabel());
        assertNotNull(node.getAction("archive"));
        assertNull(findOrNull(tree, behind), "still behind the modal");
    }

    @FormTest
    void aFieldTheApplicationObscuredStaysObscured() {
        Form form = form();
        com.codename1.ui.EditField field = new com.codename1.ui.EditField("hunter2", "", TextArea.PASSWORD);
        field.getSemantics().setLabel("Token").setObscured(Boolean.TRUE);
        place(form, field, 0, 0, 200, 40);
        field.setConstraint(TextArea.ANY);
        AccessibilityNodeSnapshot node = find(AccessibilityInspector.snapshot(form), field);
        assertEquals(Boolean.TRUE, node.getObscured());
        assertNull(node.getValue());
    }
}
