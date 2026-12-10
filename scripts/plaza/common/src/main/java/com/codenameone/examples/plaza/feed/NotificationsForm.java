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

import com.codename1.appkit.Net;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.examples.plaza.api.NotificationDto;
import com.codenameone.examples.plaza.net.Api;
import com.codenameone.examples.plaza.ui.Lang;
import com.codenameone.examples.plaza.ui.Ui;
import java.util.List;

/// What happened to the reader: answers, reactions, new followers, requests,
/// mentions and moderation. A tap leads to the post or the person. Opening the
/// list marks everything read.
public final class NotificationsForm {
    private final Form form;
    private final Container list = Ui.list("notifications");

    private NotificationsForm(Form previous) {
        form = Ui.form("Notifications", "Notifications");
        Ui.back(form, previous);
        form.add(BorderLayout.CENTER, list);
        Ui.pull(list, this::load);
    }

    public static void show(Form previous) {
        NotificationsForm screen = new NotificationsForm(previous);
        screen.form.show();
        screen.load();
    }

    private void load() {
        Api.social().notifications(Net.to(found -> {
            fill(found);
            Api.social().markRead(Net.to(count -> Unread.set(0), (status, message) -> { }));
        }, Ui.failed(list, this::load)));
    }

    private void fill(List<NotificationDto> found) {
        list.removeAll();
        for (final NotificationDto notice : found) {
            String who = notice.actorName() == null ? "" : notice.actorName();
            String text = notice.text() != null && notice.text().length() > 0 ? notice.text() : sentence(notice.kind(), who);
            Label when = new Label(PostView.ago(notice.createdAt()), "PzMuted");
            when.setShouldLocalize(false);
            Container row = Ui.row(icon(notice.kind()), who.length() == 0 ? text : who, who.length() == 0 ? "" : text, when);
            list.add(Ui.tap(row, "notice-" + notice.id(), e -> {
                if (notice.postId() != null && notice.postId().length() > 0) {
                    Links.post(notice.postId());
                } else if (notice.actor() != null && notice.actor().length() > 0) {
                    Links.person(notice.actor());
                }
            }));
        }
        if (found.isEmpty()) {
            list.add(Ui.empty(FontImage.MATERIAL_NOTIFICATIONS_NONE, "Nothing new", null));
        }
        list.revalidate();
    }

    private static String sentence(String kind, String who) {
        if ("reply".equals(kind)) {
            return Lang.tr("answered you");
        } else if ("repost".equals(kind)) {
            return Lang.tr("reposted your post");
        } else if ("reaction".equals(kind)) {
            return Lang.tr("reacted to your post");
        } else if ("follow".equals(kind)) {
            return Lang.tr("started following you");
        } else if ("request".equals(kind)) {
            return Lang.tr("wants to connect with you");
        } else if ("mention".equals(kind)) {
            return Lang.tr("mentioned you");
        }
        return Lang.tr("A moderator looked at your post");
    }

    private static char icon(String kind) {
        if ("reply".equals(kind)) {
            return FontImage.MATERIAL_CHAT_BUBBLE_OUTLINE;
        } else if ("repost".equals(kind)) {
            return FontImage.MATERIAL_REPEAT;
        } else if ("reaction".equals(kind)) {
            return FontImage.MATERIAL_FAVORITE;
        } else if ("follow".equals(kind) || "request".equals(kind)) {
            return FontImage.MATERIAL_PERSON_ADD;
        } else if ("mention".equals(kind)) {
            return FontImage.MATERIAL_ALTERNATE_EMAIL;
        }
        return FontImage.MATERIAL_SHIELD;
    }
}
