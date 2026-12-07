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
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codenameone.examples.plaza.api.CommentDto;
import com.codenameone.examples.plaza.api.NetworkDto;
import com.codenameone.examples.plaza.api.NewCommentDto;
import com.codenameone.examples.plaza.api.PostDto;
import com.codenameone.examples.plaza.api.UserDto;
import com.codenameone.examples.plaza.net.Api;
import com.codenameone.examples.plaza.net.Session;
import com.codenameone.examples.plaza.ui.Lang;
import com.codenameone.examples.plaza.ui.Ui;
import java.util.ArrayList;
import java.util.List;

/// One post in full, with its answers and a field to write one.
///
/// Answers are flat, or threaded and indented by depth; a threaded answer has a
/// Reply button while the network's depth allows another level under it.
public final class PostForm {
    private final Form form;
    private final PostDto post;
    private final Container answers = new Container(BoxLayout.y());
    private final TextField field;
    private final Label replying = Ui.label("", "WlMuted");
    private String parent = "";

    private PostForm(Form previous, PostDto post) {
        this.post = post;
        form = Ui.form("Post", "Post");
        Ui.back(form, previous);
        Container page = Ui.page();
        page.add(new PostView(post, PostView.Mode.DETAIL, PostView.width(), id -> previous.showBack()));
        if (Network.comments()) {
            Ui.section(page, "Answers");
            page.add(answers);
        }
        form.add(BorderLayout.CENTER, page);
        field = new TextField("", Lang.tr("Write an answer"), 40, TextField.ANY);
        field.setUIID("WlField");
        field.getHintLabel().setUIID("WlFieldHint");
        field.setName("answer");
        if (Network.comments()) {
            Container write = new Container(new BorderLayout());
            write.setUIID("WlHomeBar");
            replying.setHidden(true);
            replying.setName("replying");
            replying.setShouldLocalize(false);
            write.add(BorderLayout.NORTH, replying);
            write.add(BorderLayout.CENTER, field);
            write.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(
                    Ui.flat(FontImage.MATERIAL_SEND, "send", e -> send())));
            form.add(BorderLayout.SOUTH, write);
        }
    }

    public static void show(Form previous, PostDto post) {
        PostForm screen = new PostForm(previous, post);
        screen.form.show();
        screen.load();
    }

    private void load() {
        List<String> ids = new ArrayList<String>();
        ids.add(post.id());
        PostCache.fetch(ids, Ui::fail, () -> {
            for (int iter = 0; iter < form.getContentPane().getComponentCount(); iter++) {
                refreshBars(form.getContentPane().getComponentAt(iter));
            }
        });
        if (!Network.comments()) {
            return;
        }
        Api.feed().comments(post.id(), Net.to(found -> fill(found), Ui::fail));
    }

    private static void refreshBars(com.codename1.ui.Component component) {
        if (component instanceof PostView) {
            ((PostView) component).bar();
        } else if (component instanceof Container) {
            Container holder = (Container) component;
            for (int iter = 0; iter < holder.getComponentCount(); iter++) {
                refreshBars(holder.getComponentAt(iter));
            }
        }
    }

    private void fill(List<CommentDto> found) {
        answers.removeAll();
        NetworkDto network = Network.get();
        UserDto me = Session.user();
        boolean staff = me != null && (me.moderator() || me.admin());
        int shown = 0;
        for (final CommentDto comment : found) {
            if (!"live".equals(comment.state())) {
                continue;
            }
            shown++;
            Container row = new Container(BoxLayout.y());
            row.setUIID("WlComment");
            Container head = new Container(new BorderLayout());
            head.add(BorderLayout.WEST, Ui.avatar(comment.authorName()));
            Container lines = new Container(BoxLayout.y());
            Label who = new Label(comment.authorName() == null ? "" : comment.authorName(), "WlRowTitle");
            who.setShouldLocalize(false);
            lines.add(who);
            Label when = new Label(PostView.ago(comment.createdAt()), "WlMuted");
            when.setShouldLocalize(false);
            lines.add(when);
            head.add(BorderLayout.CENTER, lines);
            row.add(head);
            row.add(Ui.text(comment.text(), "WlPostText"));
            Container actions = new Container(new FlowLayout());
            if (Network.threaded() && comment.depth() < network.commentDepth()) {
                actions.add(Ui.link("Reply", "reply-" + comment.id(), e -> reply(comment)));
            }
            if (me != null && (me.username().equals(comment.author()) || staff)) {
                actions.add(Ui.link("Delete", "delete-" + comment.id(), e -> Api.post().removeComment(
                        comment.id(), Net.to(gone -> load(), Ui::fail))));
            }
            row.add(actions);
            int indent = Network.threaded() ? comment.depth() : 0;
            if (indent == 0) {
                answers.add(row);
            } else {
                Container wrap = new Container(new BorderLayout());
                Label gap = new Label("");
                gap.setPreferredSize(new Dimension(com.codename1.ui.CN.convertToPixels(4f * indent), 1));
                wrap.add(BorderLayout.WEST, gap);
                wrap.add(BorderLayout.CENTER, row);
                answers.add(wrap);
            }
        }
        if (shown == 0) {
            answers.add(Ui.label("No answers yet", "WlMuted"));
        }
        form.revalidate();
    }

    private void reply(CommentDto to) {
        parent = to.id();
        replying.setText(Lang.tr("Replying to {0}", to.authorName()));
        replying.setHidden(false);
        field.requestFocus();
        form.revalidate();
    }

    private void send() {
        final String text = field.getText().trim();
        if (text.length() == 0) {
            return;
        }
        Api.post().comment(post.id(), new NewCommentDto(parent, text), Net.to(made -> {
            field.setText("");
            parent = "";
            replying.setHidden(true);
            load();
        }, Ui::fail));
    }
}
