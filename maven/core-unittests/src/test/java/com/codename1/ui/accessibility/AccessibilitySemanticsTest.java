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
import com.codename1.components.Switch;
import com.codename1.io.Util;
import com.codename1.junit.UITestBase;
import com.codename1.junit.FormTest;
import com.codename1.ui.Button;
import com.codename1.ui.AccessibilityColorVisionDeficiency;
import com.codename1.ui.CheckBox;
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
                AccessibilityNodeSnapshot item = tree.getNode(find(tree, list).getChildIds().get(1));
                assertTrue(item.getAction(AccessibilityAction.ACTIVATE).perform(list, null));
                assertEquals(1, list.getSelectedIndex());
                assertEquals(1, changes[0]);
                if (list instanceof com.codename1.ui.ComboBox) {
                    AccessibilityAction adjust = find(AccessibilityInspector.snapshot(form), list)
                            .getAction(AccessibilityAction.SCROLL_FORWARD);
                    assertTrue(adjust.perform(list, null));
                    assertEquals(2, list.getSelectedIndex());
                    assertEquals(2, changes[0]);
                }
                int previousChanges = changes[0];
                list.setEnabled(false);
                assertFalse(item.getAction(AccessibilityAction.ACTIVATE).perform(list, null));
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
                AccessibilityNodeSnapshot item = tree.getNode(find(tree, list).getChildIds().get(1));
                assertTrue(item.getAction(AccessibilityAction.ACTIVATE).perform(list, null));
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
}
