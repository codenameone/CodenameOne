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
package com.codenameone.examples.plaza.admin;

import com.codename1.appkit.Net;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codenameone.examples.plaza.api.ModerationActionDto;
import com.codenameone.examples.plaza.api.NameCountDto;
import com.codenameone.examples.plaza.api.ReportItemDto;
import com.codenameone.examples.plaza.live.LiveChannel;
import com.codenameone.examples.plaza.net.Api;
import com.codenameone.examples.plaza.ui.Lang;
import com.codenameone.examples.plaza.ui.Ui;
import java.util.List;
import java.util.Map;

/// The report queue, for moderators and admins: what people reported, most
/// reported first, and what a moderator does about each -- hide it, put it
/// back, or dismiss the reports and keep it up. Every answer is kept with a
/// reason.
///
/// The server sends staff a live `report` frame when one arrives, so the queue
/// fills in while it is open.
public final class ReportsForm {
    private final Panes panes;
    private final Container list = Ui.list("reports");
    private LiveChannel.Listener previous;
    private final LiveChannel.Listener live = new LiveChannel.Listener() {
        @Override
        public void changed(String type, Map<String, Object> frame) {
            if ("report".equals(type)) {
                load();
            } else if (previous != null) {
                previous.changed(type, frame);
            }
        }
    };

    private ReportsForm(Panes panes) {
        this.panes = panes;
        panes.list("Reports", "Reports", list, () -> {
            LiveChannel.Listener now = LiveChannel.current();
            if (now != live) {
                previous = now;
            }
            LiveChannel.listen(live);
            load();
        });
    }

    /// Opens the queue as a screen of its own, which the back arrow leaves for
    /// `previous`.
    public static void show(Form previous) {
        new ReportsForm(Panes.phone(previous));
    }

    static void show(Panes panes) {
        new ReportsForm(panes);
    }

    private void load() {
        Api.moderation().reports(Net.to(found -> fill(found), Ui.failed(list, this::load)));
    }

    private void fill(List<ReportItemDto> found) {
        list.removeAll();
        for (int iter = 0; iter < found.size(); iter++) {
            final ReportItemDto item = found.get(iter);
            Container marks = new Container(new FlowLayout(Label.RIGHT, Label.CENTER));
            if (item.hidden()) {
                marks.add(Ui.badge("Hidden", "WlBadgeWarn"));
            }
            marks.add(Ui.badge(String.valueOf(item.reports()), "WlBadgeBad"));
            Container row = Ui.row(FontImage.MATERIAL_FLAG, preview(item),
                    Lang.tr("by {0}", item.author() == null ? "" : item.author()), marks);
            final Container picked = row;
            list.add(Ui.tap(row, "report-" + item.targetId(), e -> {
                panes.picked(picked);
                open(item);
            }));
        }
        if (found.isEmpty()) {
            list.add(Ui.empty(FontImage.MATERIAL_CHECK_CIRCLE, "Nothing to review",
                    "Reports appear here as people send them."));
        }
        panes.refresh();
    }

    private static String preview(ReportItemDto item) {
        String text = item.preview() == null ? "" : item.preview();
        return text.length() > 80 ? text.substring(0, 80) + "..." : text;
    }

    private void open(final ReportItemDto item) {
        Container page = Ui.page();
        page.add(Ui.person(item.author() == null ? "" : item.author(), item.targetKind(),
                item.hidden() ? Ui.badge("Hidden", "WlBadgeWarn") : null));
        page.add(Ui.text(item.preview() == null ? "" : item.preview(), "WlText"));
        Ui.section(page, "Reasons");
        Container chips = new Container(new FlowLayout());
        List<NameCountDto> reasons = item.reasons();
        for (int iter = 0; reasons != null && iter < reasons.size(); iter++) {
            chips.add(Ui.chip(reasons.get(iter).name() + " x " + reasons.get(iter).count(), (char) 0));
        }
        page.add(chips);
        Ui.section(page, "Decide");
        Container actions = new Container(new GridLayout(1, 2));
        if (item.hidden()) {
            actions.add(pair("WlPairLeft", Ui.secondary("Restore", "restore", e -> panes.reason(
                    "Restore", Lang.tr("Put {0}'s post back for everyone to see.", item.author()),
                    "Restore", why -> act(item, "restore", why)))));
        } else {
            actions.add(pair("WlPairLeft", Ui.danger("Hide", "hide", e -> panes.reason("Hide",
                    Lang.tr("{0}'s post is hidden from everyone until it is restored.",
                            item.author()), "Hide", why -> act(item, "hide", why)))));
        }
        actions.add(pair("WlPairRight", Ui.secondary("Dismiss", "dismiss", e -> panes.reason(
                "Dismiss", "Keep it up and close the reports.", "Dismiss",
                why -> act(item, "dismiss", why)))));
        page.add(actions);
        panes.detail("Report", "Report", page);
    }

    private void act(ReportItemDto item, String action, String why) {
        Api.moderation().act(item.targetKind(), item.targetId(), new ModerationActionDto(action, why),
                Net.to(done -> panes.home(), Ui::fail));
    }

    private static Container pair(String uiid, Button button) {
        Container side = new Container(new BorderLayout());
        side.setUIID(uiid);
        side.add(BorderLayout.CENTER, button);
        return side;
    }
}
