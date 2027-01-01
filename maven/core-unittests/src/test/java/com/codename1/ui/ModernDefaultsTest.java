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

import com.codename1.io.ConnectionRequest;
import com.codename1.io.rest.Rest;
import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.testing.TestUtils;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.validation.LengthConstraint;
import com.codename1.ui.validation.Validator;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    /// The defaults never lay anything out: what an animation or the application places by hand has to
    /// stay there, and a change costs nothing until somebody asks for a layout.
    @FormTest
    void aChangeIsNotLaidOutByItself() {
        modern();
        final int[] count = new int[1];
        Form f = new Form("Still", new BoxLayout(BoxLayout.Y_AXIS) {
            @Override
            public void layoutContainer(Container parent) {
                count[0]++;
                super.layoutContainer(parent);
            }
        });
        Label moving = new Label("before");
        f.add(moving);
        f.show();
        TestUtils.waitFor(50);
        count[0] = 0;
        moving.setX(moving.getX() + 7);
        int x = moving.getX();
        moving.setText("after");
        f.add(new Label("added"));
        TestUtils.waitFor(50);
        assertEquals(0, count[0]);
        assertEquals(x, moving.getX());
    }

    private static class Heard extends com.codename1.system.Lifecycle {
        private final List<String> order;

        Heard(List<String> order) {
            this.order = order;
        }

        @Override
        protected void handleNetworkError(com.codename1.io.NetworkEvent err) {
            err.consume();
            order.add("application " + (err.getError() == null ? "" + err.getResponseCode() : "exception"));
        }
    }

    /// What is told of a request, in that order, where the application has the handler of `Lifecycle`.
    private List<String> told(java.util.function.Consumer<List<String>> send) {
        final List<String> order = java.util.Collections.synchronizedList(new ArrayList<String>());
        com.codename1.ui.events.ActionListener<com.codename1.io.NetworkEvent> l = new Heard(order)::handleNetworkError;
        CN.addNetworkErrorListener(l);
        try {
            shown("Search");
            send.accept(order);
            for (int i = 0; i < 100 && order.isEmpty(); i++) {
                TestUtils.waitFor(20);
            }
            TestUtils.waitFor(100);
            return order;
        } finally {
            CN.removeNetworkErrorListener(l);
        }
    }

    private void noConnection() {
        implementation.setConnectionResponseProvider(url -> {
            throw new IllegalStateException("Connection refused");
        });
    }

    @AfterEach
    void connectAgain() {
        implementation.setConnectionResponseProvider(null);
    }

    @FormTest
    void aRequestThatHandlesItsFailureKeepsItFromTheApplication() {
        modern();
        noConnection();
        assertEquals(java.util.Arrays.asList("request"),
                told(order -> Rest.get(URL).onError(e -> order.add("request")).fetchAsString(r -> order.add("answer"))));
        assertEquals(java.util.Arrays.asList("request"), told(order -> {
            ConnectionRequest r = new ConnectionRequest(URL, false) {
                @Override
                protected void handleException(Exception err) {
                    order.add("request");
                }
            };
            com.codename1.io.NetworkManager.getInstance().addToQueue(r);
        }));
    }

    @FormTest
    void whatTheRequestLeavesGoesToTheApplication() {
        modern();
        noConnection();
        assertEquals(java.util.Arrays.asList("application exception"),
                told(order -> Rest.get(URL).fetchAsString(r -> order.add("answer"))));
        // this one handles statuses, and nothing came back
        assertEquals(java.util.Arrays.asList("application exception"),
                told(order -> Rest.get(URL).onErrorCodeString(r -> order.add("status")).fetchAsString(r -> order.add("answer"))));
        assertEquals(java.util.Arrays.asList("request", "application exception"), told(order -> {
            ConnectionRequest r = new ConnectionRequest(URL, false) {
                @Override
                protected void handleException(Exception err) {
                    order.add("request");
                    super.handleException(err);
                }
            };
            com.codename1.io.NetworkManager.getInstance().addToQueue(r);
        }));
    }

    @FormTest
    void anErrorStatusGoesToTheRequestFirstWithAndWithoutTheHint() {
        for (int i = 0; i < 2; i++) {
            implementation.addNetworkMockResponse(URL, 404, "Not Found", "nothing".getBytes());
            assertEquals(java.util.Arrays.asList("request 404"), told(order -> Rest.get(URL)
                    .onErrorCodeString(r -> order.add("request " + r.getResponseCode())).fetchAsString(r -> order.add("answer"))));
            assertEquals("application 404", told(order -> Rest.get(URL).fetchAsString(r -> { })).get(0));
            modern();
        }
    }

    @FormTest
    void withoutTheHintTheApplicationHearsOfAFailureFirst() {
        noConnection();
        assertEquals(java.util.Arrays.asList("application exception"),
                told(order -> Rest.get(URL).onError(e -> order.add("request")).fetchAsString(r -> order.add("answer"))));
    }

    private static ConnectionRequest handlesItsFailure(final List<String> order) {
        ConnectionRequest r = new ConnectionRequest(URL, false);
        r.addExceptionListener(e -> order.add("request"));
        return r;
    }

    @FormTest
    void whoWaitsForARequestHearsOfAFailureThatItHandledItself() {
        modern();
        noConnection();
        List<String> order = told(o -> com.codename1.io.NetworkManager.getInstance().addToQueueAsync(handlesItsFailure(o))
                .ready(r -> o.add("completed")).except(e -> o.add("failed")));
        assertEquals(java.util.Arrays.asList("request", "failed"), order);
    }

    @FormTest
    void whoWaitsForARequestThatIsSentAgainHearsOfTheLastAttempt() {
        modern();
        final int[] tries = new int[1];
        implementation.setConnectionResponseProvider(url -> {
            if (tries[0]++ == 0) {
                throw new IllegalStateException("Connection refused");
            }
            return "answer".getBytes();
        });
        List<String> order = told(o -> {
            final ConnectionRequest r = new ConnectionRequest(URL, false);
            r.addExceptionListener(e -> {
                o.add("again");
                r.retry();
            });
            com.codename1.io.NetworkManager.getInstance().addToQueueAsync(r)
                    .ready(x -> o.add("completed")).except(e -> o.add("failed"));
        });
        assertEquals(java.util.Arrays.asList("again", "completed"), order);
    }

    @FormTest
    void aConnectionProgressEndsWithAFailureThatTheRequestHandledItself() {
        modern();
        noConnection();
        assertEquals(java.util.Arrays.asList("request", "toast"), told(o -> {
            ConnectionRequest r = handlesItsFailure(o);
            com.codename1.components.ToastBar.showConnectionProgress("Loading", r, null, (sender, err, code, message) -> o.add("toast"));
            com.codename1.io.NetworkManager.getInstance().addToQueue(r);
        }));
    }

    /// The toast only looks on: that it is there does not make the failure one that the request handles.
    @FormTest
    void aConnectionProgressLeavesAFailureToTheApplication() {
        modern();
        noConnection();
        List<String> order = told(o -> {
            ConnectionRequest r = new ConnectionRequest(URL, false);
            com.codename1.components.ToastBar.showConnectionProgress("Loading", r, null, (sender, err, code, message) -> o.add("toast"));
            com.codename1.io.NetworkManager.getInstance().addToQueue(r);
        });
        java.util.Collections.sort(order);
        assertEquals(java.util.Arrays.asList("application exception", "toast"), order);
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
        TestUtils.waitFor(50);
        assertTrue(guide.getErrorMessage().getHeight() > 0, "nobody can read a message without a height");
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
