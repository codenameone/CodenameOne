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
package com.codename1.ui;

import com.codename1.components.InfiniteProgress;
import com.codename1.io.rest.Response;
import com.codename1.io.rest.Rest;
import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.properties.Property;
import com.codename1.properties.PropertyBusinessObject;
import com.codename1.properties.PropertyIndex;
import com.codename1.testing.TestUtils;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.Layout;
import com.codename1.ui.validation.LengthConstraint;
import com.codename1.ui.validation.Validator;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What the `modernDefaults` build hint changes, and that nothing changes without it.
class ModernDefaultsTest extends UITestBase {
    private static final String URL = "https://example.com/entry";

    @AfterEach
    void turnOff() {
        Display.getInstance().setProperty("modernDefaults", null);
    }

    private static void modern() {
        Display.getInstance().setProperty("modernDefaults", "true");
    }

    private static Form shown(String title) {
        Form f = new Form(title, BoxLayout.y());
        f.setTransitionInAnimator(null);
        f.setTransitionOutAnimator(null);
        f.show();
        TestUtils.waitFor(20);
        return f;
    }

    private static Form current() {
        TestUtils.waitFor(20);
        return Display.getInstance().getCurrent();
    }

    /// The height of an empty label after it is given a text and nothing else is called.
    private static int heightOfLateText() {
        Form f = new Form("Late", BoxLayout.y());
        Label message = new Label("");
        f.add(message).add(new Label("below"));
        f.show();
        TestUtils.waitFor(20);
        assertEquals(0, message.getHeight(), "an empty label takes no room");
        message.setText("Enter a name");
        TestUtils.waitFor(20);
        return message.getHeight();
    }

    @FormTest
    void aTextThatIsSetLaterIsLaidOut() {
        modern();
        assertTrue(heightOfLateText() > 0);
    }

    @FormTest
    void withoutTheHintALaterTextWaitsForRevalidate() {
        assertEquals(0, heightOfLateText());
    }

    @FormTest
    void whatIsAddedOrHiddenIsLaidOut() {
        modern();
        Form f = shown("Rows");
        Label a = new Label("a");
        Label b = new Label("b");
        f.add(a).add(b);
        TestUtils.waitFor(20);
        assertTrue(b.getHeight() > 0 && b.getY() >= a.getY() + a.getHeight());
        int before = b.getY();
        a.setHidden(true);
        TestUtils.waitFor(20);
        assertTrue(b.getY() < before);
    }

    /// The screen of an application that loads a list: what is in its center is never asked for its
    /// preferred size, so it counts as changed from the start and a later change was told to nobody.
    @FormTest
    void aListThatIsFilledLaterIsLaidOut() {
        modern();
        Form f = new Form("Ideas", new BorderLayout());
        Container list = new Container(BoxLayout.y());
        list.setScrollableY(true);
        Label message = new Label("");
        TextComponent name = new TextComponent().label("Your name");
        f.add(BorderLayout.NORTH, BoxLayout.encloseY(name, message));
        f.add(BorderLayout.CENTER, list);
        f.add(BorderLayout.SOUTH, new Button("New idea"));
        f.addShowListener(e -> {
            list.removeAll();
            list.add(FlowLayout.encloseCenter(new InfiniteProgress()));
        });
        f.setTransitionInAnimator(null);
        f.show();
        TestUtils.waitFor(50);
        for (int i = 0; i < 3; i++) {
            list.removeAll();
            Label votes = new Label("");
            Label idea = new Label("Bike rack");
            list.add(BorderLayout.center(BoxLayout.encloseY(idea, votes)).add(BorderLayout.EAST, new Button("Vote")));
            TestUtils.waitFor(50);
            assertTrue(idea.getHeight() > 0 && idea.getWidth() > 0, "the row of load " + i + " has no size");
            votes.setText("1 vote");
            message.setText("Thank you " + i);
            TestUtils.waitFor(50);
            assertTrue(votes.getHeight() > 0, "the votes of load " + i + " have no size");
            assertTrue(message.getHeight() > 0, "the message of load " + i + " has no size");
            message.setText("");
            TestUtils.waitFor(50);
            assertEquals(0, message.getHeight());
        }
    }

    @FormTest
    void aLayoutThatAsksForAnotherDoesNotRepeatForever() {
        modern();
        final int[] count = new int[1];
        Form f = new Form("Restless", new Layout() {
            @Override
            public void layoutContainer(Container parent) {
                count[0]++;
                parent.setShouldCalcPreferredSize(true);
            }

            @Override
            public Dimension getPreferredSize(Container parent) {
                return new Dimension(10, 10);
            }
        });
        f.show();
        TestUtils.waitFor(50);
        count[0] = 0;
        for (int i = 0; i < 20; i++) {
            Display.getInstance().callSerially(() -> { });
            TestUtils.waitFor(5);
        }
        assertTrue(count[0] <= 2, "laid out " + count[0] + " times with nothing changed");
    }

    @FormTest
    void showBackOnTheShowingFormGoesBack() {
        modern();
        Form first = shown("First");
        Form second = shown("Second");
        Form third = shown("Third");
        third.showBack();
        assertSame(second, current());
        second.showBack();
        assertSame(first, current());
    }

    @FormTest
    void showBackOnAFormThatWasNotOpenedFromAnotherStays() {
        Form first = shown("First");
        modern();
        first.showBack();
        assertSame(first, current());
    }

    @FormTest
    void showBackOnAnotherFormShowsThatOne() {
        modern();
        Form first = shown("First");
        shown("Second");
        shown("Third");
        first.showBack();
        assertSame(first, current());
    }

    @FormTest
    void returningWithShowKeepsTheWayBack() {
        modern();
        Form first = shown("First");
        Form second = shown("Second");
        shown("Third");
        second.show();
        assertSame(second, current());
        second.showBack();
        assertSame(first, current());
    }

    @FormTest
    void withoutTheHintShowBackShowsTheSameForm() {
        shown("First");
        Form second = shown("Second");
        second.showBack();
        assertSame(second, current());
    }

    @FormTest
    void anErrorStatusReachesTheCallback() {
        modern();
        Form f = shown("Search");
        implementation.addNetworkMockResponse(URL, 404, "Not Found", "nothing".getBytes());
        List<Response<String>> answers = new ArrayList<Response<String>>();
        Rest.get(URL).fetchAsString(answers::add);
        for (int i = 0; i < 100 && answers.isEmpty(); i++) {
            TestUtils.waitFor(20);
        }
        assertEquals(1, answers.size());
        assertEquals(404, answers.get(0).getResponseCode());
        assertEquals("nothing", answers.get(0).getResponseData());
        assertSame(f, Display.getInstance().getCurrent());
    }

    /// Every way to fetch, with a body that is JSON, one that is not, and none.
    @FormTest
    void anErrorStatusReachesEveryCallback() {
        modern();
        Form f = shown("Search");
        String[] bodies = {"{\"error\":\"no such entry\"}", "<html>Not Found</html>", ""};
        for (String body : bodies) {
            final List<Integer> codes = new ArrayList<Integer>();
            Rest.get(mocked("map", body)).fetchAsJsonMap(r -> codes.add(r.getResponseCode()));
            Rest.get(mocked("list", body)).fetchAsJsonList(r -> codes.add(r.getResponseCode()));
            Rest.get(mocked("bytes", body)).fetchAsBytes(r -> codes.add(r.getResponseCode()));
            Rest.get(mocked("string", body)).fetchAsString(r -> codes.add(r.getResponseCode()));
            Rest.get(mocked("object", body)).fetchAsProperties(r -> {
                assertNull(r.getResponseData());
                codes.add(r.getResponseCode());
            }, Entry.class);
            Rest.get(mocked("objects", body)).fetchAsPropertyList(r -> {
                assertTrue(r.getResponseData().isEmpty());
                codes.add(r.getResponseCode());
            }, Entry.class);
            for (int i = 0; i < 100 && codes.size() < 6; i++) {
                TestUtils.waitFor(20);
            }
            assertEquals(java.util.Arrays.asList(404, 404, 404, 404, 404, 404), codes, "with the body " + body);
            assertSame(f, Display.getInstance().getCurrent());
        }
    }

    /// What the server says about the error is in the map, when it is JSON.
    @FormTest
    void theJsonOfAnErrorIsInItsResponse() {
        modern();
        shown("Search");
        List<Response<java.util.Map>> answers = new ArrayList<Response<java.util.Map>>();
        Rest.get(mocked("text", "{\"error\":\"no such entry\"}")).fetchAsJsonMap(answers::add);
        Rest.get(mocked("page", "<html>Bad Gateway</html>")).fetchAsJsonMap(answers::add);
        for (int i = 0; i < 100 && answers.size() < 2; i++) {
            TestUtils.waitFor(20);
        }
        assertEquals(2, answers.size());
        boolean first = answers.get(0).getResponseData() != null;
        assertEquals("no such entry", answers.get(first ? 0 : 1).getResponseData().get("error"));
        assertNull(answers.get(first ? 1 : 0).getResponseData());
    }

    /// An entry of the search.
    public static class Entry implements PropertyBusinessObject {
        private final Property<String, Entry> name = new Property<String, Entry>("name");
        private final PropertyIndex index = new PropertyIndex(this, "Entry", name);

        @Override
        public PropertyIndex getPropertyIndex() {
            return index;
        }
    }

    /// Every generated application has the error handler of `Lifecycle`, which hears a status first.
    @FormTest
    void theErrorHandlerOfAnApplicationLeavesTheStatusToTheCallback() {
        final Heard app = new Heard();
        com.codename1.ui.events.ActionListener<com.codename1.io.NetworkEvent> l = app::handleNetworkError;
        CN.addNetworkErrorListener(l);
        try {
            modern();
            Form f = shown("Search");
            List<Integer> codes = new ArrayList<Integer>();
            Rest.get(mocked("handled", "{}")).fetchAsJsonMap(r -> codes.add(r.getResponseCode()));
            for (int i = 0; i < 100 && codes.isEmpty(); i++) {
                TestUtils.waitFor(20);
            }
            assertEquals(java.util.Arrays.asList(404), codes);
            assertEquals(1, app.heard, "the handler is still told");
            assertSame(f, Display.getInstance().getCurrent());
        } finally {
            CN.removeNetworkErrorListener(l);
        }
    }

    private static class Heard extends com.codename1.system.Lifecycle {
        private int heard;

        @Override
        protected void handleNetworkError(com.codename1.io.NetworkEvent err) {
            heard++;
            super.handleNetworkError(err);
        }
    }

    /// A text can only tell its height when it knows its width, so it asks again during the layout.
    @FormTest
    void aLayoutThatAsksForOneMoreGetsIt() {
        modern();
        final int[] asked = new int[1];
        final int[] count = new int[1];
        Form f = new Form("Once", new Layout() {
            @Override
            public void layoutContainer(Container parent) {
                count[0]++;
                if (asked[0] > 0) {
                    asked[0]--;
                    parent.setShouldCalcPreferredSize(true);
                }
            }

            @Override
            public Dimension getPreferredSize(Container parent) {
                return new Dimension(10, 10);
            }
        });
        Label changing = new Label("before");
        f.add(changing);
        f.show();
        TestUtils.waitFor(50);
        count[0] = 0;
        asked[0] = 1;
        changing.setText("after");
        TestUtils.waitFor(50);
        assertEquals(2, count[0]);
        count[0] = 0;
        changing.setText("once more");
        TestUtils.waitFor(50);
        assertEquals(1, count[0], "a layout that asks for nothing is done once");
    }

    private String mocked(String name, String body) {
        String url = URL + "/" + name + "/" + body.length();
        implementation.addNetworkMockResponse(url, 404, "Not Found", body.getBytes());
        return url;
    }

    @FormTest
    void withoutTheHintAnErrorStatusShowsTheDialog() {
        shown("Search");
        implementation.addNetworkMockResponse(URL, 404, "Not Found", "nothing".getBytes());
        Rest.get(URL).fetchAsString(r -> { });
        for (int i = 0; i < 100 && !(Display.getInstance().getCurrent() instanceof Dialog); i++) {
            TestUtils.waitFor(20);
        }
        assertTrue(Display.getInstance().getCurrent() instanceof Dialog);
        ((Dialog) Display.getInstance().getCurrent()).dispose();
        TestUtils.waitFor(50);
    }

    private static TextComponent invalid() {
        TextComponent guide = new TextComponent().label("Guide");
        guide.onTopMode(false);
        new Validator().addConstraint(guide, new LengthConstraint(3, "Give the whole name of who leads the group"));
        Form f = shown("Group");
        f.add(guide);
        f.revalidate();
        guide.text("Al");
        guide.getField().fireActionEvent();
        return guide;
    }

    @FormTest
    void aMessageStaysUnderTheFieldUntilItIsRight() {
        modern();
        TextComponent guide = invalid();
        assertEquals("Give the whole name of who leads the group", ((Label) guide.getErrorMessage()).getText());
        assertEquals("Guide", guide.getField().getLabelForComponent().getText());
        guide.text("Alma");
        guide.getField().fireActionEvent();
        assertEquals("", ((Label) guide.getErrorMessage()).getText());
    }

    @FormTest
    void theMessageFollowsTheConstraintThatFails() {
        modern();
        TextComponent mail = new TextComponent().label("Mail").onTopMode(false);
        new Validator().addConstraint(mail, new LengthConstraint(3, "Too short"),
                com.codename1.ui.validation.RegexConstraint.validEmail("Not an address"));
        shown("Group").add(mail);
        mail.text("Al");
        mail.getField().fireActionEvent();
        assertEquals("Too short", ((Label) mail.getErrorMessage()).getText());
        mail.text("Alma");
        mail.getField().fireActionEvent();
        assertEquals("Not an address", ((Label) mail.getErrorMessage()).getText());
    }

    @FormTest
    void theThemeCanTurnTheMessageOff() {
        modern();
        java.util.Hashtable<String, Object> off = new java.util.Hashtable<String, Object>();
        off.put("@showValidationErrorsIfNotOnTopMode", "false");
        com.codename1.ui.plaf.UIManager.getInstance().addThemeProps(off);
        assertEquals("", ((Label) invalid().getErrorMessage()).getText());
    }

    @FormTest
    void withoutTheHintAMessageDoesNotStayUnderTheField() {
        assertEquals("", ((Label) invalid().getErrorMessage()).getText());
    }
}
