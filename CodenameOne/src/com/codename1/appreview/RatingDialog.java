/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Codename One in the LICENSE file that accompanied this code.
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
package com.codename1.appreview;

import com.codename1.components.RatingBar;
import com.codename1.components.SpanLabel;
import com.codename1.messaging.Message;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Sheet;
import com.codename1.ui.TextArea;
import com.codename1.ui.accessibility.AccessibilityAction;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BoxLayout;

/// The Codename One drawn rating widget shown by [AppReview] when no native
/// review prompt is available. It is presented as a bottom [Sheet] so the user
/// can dismiss it with a swipe rather than a blocking modal: a row of stars,
/// then a high rating routes to the store while a low rating opens a private
/// feedback step.
///
/// This class is intentionally package private -- apps interact with it
/// exclusively through [AppReview].
final class RatingDialog {
    private static final int MAX_STARS = 5;

    private RatingDialog() {
    }

    static void show(final AppReview config) {
        String appName = CN.getProperty("AppName", "this app");
        final Sheet sheet = new Sheet(null, "Enjoying " + appName + "?");
        Container content = sheet.getContentPane();
        content.setLayout(BoxLayout.y());

        SpanLabel prompt = new SpanLabel("Tap a star to rate your experience.");
        prompt.setUIID("DialogBody");
        content.add(prompt);

        // The one star control of the framework: RatingBar paints, hit-tests
        // and keys the stars. Whole stars only, and the rating is committed
        // when the finger lifts, so dragging across the
        // row previews a value before it is sent. From the keyboard the arrows
        // move the value and Fire sends it.
        final RatingBar stars = new RatingBar(MAX_STARS) {
            @Override
            public void keyReleased(int keyCode) {
                if (Display.getInstance().getGameAction(keyCode) == Display.GAME_FIRE) {
                    commit(sheet, config, this);
                    return;
                }
                super.keyReleased(keyCode);
            }
        };
        stars.setStep(1f);
        stars.setValue(0f);
        // A screen reader adjusts the stars with increment/decrement and sends
        // the rating with a double tap, as Fire does from the keyboard.
        stars.getSemantics().addAction(new AccessibilityAction(AccessibilityAction.ACTIVATE, null,
                new AccessibilityAction.Handler() {
                    @Override
                    public boolean perform(Component source, Object argument) {
                        commit(sheet, config, stars);
                        return true;
                    }
                }));
        stars.addPointerReleasedListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                commit(sheet, config, stars);
            }
        });
        content.add(stars);

        Button never = new Button("Don't ask again");
        never.setUIID("DialogCommandText");
        never.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                config.markCompleted();
                sheet.back();
            }
        });
        content.add(never);

        sheet.show();
    }

    private static void commit(Sheet sheet, AppReview config, RatingBar stars) {
        int value = Math.round(stars.getValue());
        if (value < 1 || !stars.isEditable()) {
            return;
        }
        stars.setEditable(false);
        sheet.back();
        onRating(config, value);
    }

    private static void onRating(AppReview config, int rating) {
        if (rating >= config.getHighRatingThreshold()) {
            config.markCompleted();
            openStore(config);
        } else {
            collectFeedback(config, rating);
        }
    }

    private static void openStore(AppReview config) {
        // Even within the fallback widget the native prompt may have become
        // available (e.g. a positive rating on an older flow); prefer it.
        if (CN.isNativeInAppReviewSupported()) {
            CN.requestNativeInAppReview(null);
            return;
        }
        String storeUrl = config.getStoreUrl();
        if (storeUrl != null && storeUrl.length() > 0) {
            CN.execute(storeUrl);
        }
    }

    private static void collectFeedback(final AppReview config, final int rating) {
        FeedbackListener listener = config.getFeedbackListener();
        if (listener != null && listener.lowRating(rating)) {
            // The listener is presenting its own feedback experience.
            config.markCompleted();
            return;
        }

        String supportEmail = config.getSupportEmail();
        if ((listener == null && (supportEmail == null || supportEmail.length() == 0))) {
            // Nowhere to route the feedback -- nothing more to do.
            config.markCompleted();
            return;
        }

        final Sheet sheet = new Sheet(null, "Help us improve");
        Container content = sheet.getContentPane();
        content.setLayout(BoxLayout.y());
        SpanLabel prompt = new SpanLabel("Sorry to hear it wasn't great. What can we do better?");
        prompt.setUIID("DialogBody");
        content.add(prompt);

        final TextArea feedback = new TextArea("", 4, 20);
        feedback.setHint("Your feedback");
        content.add(feedback);

        Button send = new Button("Send");
        send.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                String text = feedback.getText();
                if (text == null) {
                    text = "";
                }
                config.markCompleted();
                sheet.back();
                deliverFeedback(config, rating, text);
            }
        });
        content.add(send);

        sheet.show();
    }

    private static void deliverFeedback(AppReview config, int rating, String text) {
        FeedbackListener listener = config.getFeedbackListener();
        if (listener != null) {
            listener.feedback(rating, text);
            return;
        }
        String supportEmail = config.getSupportEmail();
        if (supportEmail != null && supportEmail.length() > 0) {
            String appName = CN.getProperty("AppName", "the app");
            Message msg = new Message(text);
            Message.sendMessage(new String[]{supportEmail}, "Feedback for " + appName, msg);
        }
    }
}
