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
package com.codenameone.examples.plaza.feed;

import com.codename1.components.Avatar;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.util.UITimer;
import com.codenameone.examples.plaza.ui.Lang;
import com.codenameone.examples.plaza.ui.Ui;
import com.codenameone.examples.plaza.ui.Xp;
import java.util.Map;

/// What is happening to the reader's posts, as it happens.
///
/// Every live notice becomes a row here -- a face, who did what, and the
/// points it was worth -- newest on top. On a wide screen or an unfolded
/// phone the pane sits beside the feed; when it is folded away the same
/// notice slides in over the feed as a chip and leaves again, so nothing is
/// missed on a small screen either.
public final class ActivityPane {
    private static final int KEPT = 30;

    private final Container pane = new Container(new BorderLayout());
    private final Container rows = new Container(BoxLayout.y());
    private final Label score;
    private int liked;
    private int answered;
    private int shared;

    public ActivityPane() {
        pane.setUIID("WlActivity");
        pane.setName("activity");
        Container head = new Container(BoxLayout.y());
        head.setUIID("WlActivityHead");
        Label title = new Label(Lang.tr("Live activity"), "WlActivityTitle");
        head.add(title);
        score = new Label("", "WlActivityScore");
        score.setShouldLocalize(false);
        score.setName("activity-score");
        head.add(score);
        pane.add(BorderLayout.NORTH, head);
        rows.setScrollableY(true);
        rows.setName("activity-rows");
        rows.add(Ui.empty(FontImage.MATERIAL_BOLT, "Waiting for the crowd",
                "Likes, answers and reposts of your posts appear here as they happen."));
        pane.add(BorderLayout.CENTER, rows);
        tally();
    }

    public Container view() {
        return pane;
    }

    /// The kind of a live notice, as the app tells it apart: a repost arrives
    /// as a `reply` saying so.
    static String kind(Map<String, Object> frame) {
        String kind = String.valueOf(frame.get("kind"));
        String body = frame.get("body") == null ? "" : String.valueOf(frame.get("body"));
        if ("reply".equals(kind) && body.startsWith("reposted")) {
            return "repost";
        }
        return kind;
    }

    /// Records a live notice and returns the points it earned.
    public int arrived(Map<String, Object> frame, boolean chip) {
        String kind = kind(frame);
        String who = frame.get("actorName") == null ? "" : String.valueOf(frame.get("actorName"));
        String body = frame.get("body") == null ? "" : String.valueOf(frame.get("body"));
        int points;
        char icon;
        int colour;
        String said;
        if ("reaction".equals(kind)) {
            points = Xp.LIKE_RECEIVED;
            icon = FontImage.MATERIAL_FAVORITE;
            colour = 0xe11d48;
            said = Lang.tr("{0} liked your post", who);
            liked++;
        } else if ("repost".equals(kind)) {
            points = Xp.REPOST_RECEIVED;
            icon = FontImage.MATERIAL_REPEAT;
            colour = 0x16a34a;
            said = Lang.tr("{0} reposted you", who);
            shared++;
        } else if ("reply".equals(kind) || "mention".equals(kind)) {
            points = Xp.ANSWER_RECEIVED;
            icon = FontImage.MATERIAL_CHAT_BUBBLE;
            colour = 0x2563eb;
            said = who + ": \"" + body + "\"";
            answered++;
        } else {
            points = 1;
            icon = FontImage.MATERIAL_PERSON_ADD;
            colour = Network.primary();
            said = who + " " + body;
        }
        if (rows.getComponentCount() == 1 && !(rows.getComponentAt(0).getName() != null
                && rows.getComponentAt(0).getName().startsWith("activity-"))) {
            rows.removeAll();
        }
        Container row = row(who, icon, colour, said, points);
        row.setName("activity-" + System.currentTimeMillis());
        rows.addComponent(0, row);
        while (rows.getComponentCount() > KEPT) {
            rows.removeComponent(rows.getComponentAt(rows.getComponentCount() - 1));
        }
        tally();
        if (pane.isVisible() && pane.getWidth() > 0 && pane.getComponentForm() != null) {
            // Grow in from nothing at the top of the list.
            row.setHeight(0);
            rows.animateLayout(320);
        } else if (chip) {
            chip(who, icon, colour, said, points);
        }
        return points;
    }

    private void tally() {
        score.setText(Lang.tr("{0} likes  {1} answers  {2} reposts", String.valueOf(liked),
                String.valueOf(answered), String.valueOf(shared)));
    }

    private static Container row(String who, char icon, int colour, String said, int points) {
        Container row = new Container(new BorderLayout());
        row.setUIID("WlActivityRow");
        Avatar face = Ui.avatar(who);
        face.setSize(6.4f);
        Container faceBox = new Container(new com.codename1.ui.layouts.LayeredLayout());
        faceBox.add(face);
        Label badge = new Label("", "WlActivityBadge");
        badge.getAllStyles().setBgColor(colour);
        FontImage.setMaterialIcon(badge, icon, 2.2f);
        faceBox.add(badge);
        ((com.codename1.ui.layouts.LayeredLayout) faceBox.getLayout()).setInsets(badge, "auto 0 0 auto");
        row.add(BorderLayout.WEST, faceBox);
        com.codename1.components.SpanLabel text = Ui.text(said, "WlActivityText");
        text.setShouldLocalize(false);
        row.add(BorderLayout.CENTER, text);
        Label plus = new Label("+" + points + " XP", "WlActivityXp");
        plus.setShouldLocalize(false);
        row.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(plus));
        return row;
    }

    /// The notice over the feed, dropping in from the top for a moment.
    private void chip(String who, char icon, int colour, String said, int points) {
        final Form form = CN.getCurrentForm();
        if (form == null) {
            return;
        }
        final Container layer = form.getLayeredPane(ActivityPane.class, true);
        if (!(layer.getLayout() instanceof BoxLayout)) {
            layer.setLayout(BoxLayout.y());
            layer.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
            layer.getAllStyles().setPaddingTop(26);
        }
        final Container chip = row(who, icon, colour, said, points);
        chip.setUIID("WlActivityChip");
        chip.setName("activity-chip");
        layer.add(chip);
        chip.setY(-chip.getPreferredH() * 2);
        layer.animateLayout(380);
        UITimer.timer(2600, false, form, () -> {
            // Hidden first and laid out again so the chips below slide up,
            // then taken out of the layer for good.
            chip.setHidden(true);
            layer.animateUnlayout(300, 0, () -> {
                layer.removeComponent(chip);
                layer.revalidate();
            });
        });
    }
}
