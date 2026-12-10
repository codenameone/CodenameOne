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
    /// Where the post and the field are built: the form's content pane, or the
    /// side pane of the home screen on a wide or unfolded screen.
    private final Container host;
    private final PostDto post;
    private final Container answers = new Container(BoxLayout.y());
    private final TextField field;
    private final Label replying = Ui.label("", "PzMuted");
    private String parent = "";
    private Button sendButton;
    private Container replyBar;

    private PostForm(Form previous, PostDto post) {
        this(Ui.form("Post", "Post"), null, post, previous::showBack, PostView.width());
        Ui.back(form, previous);
    }

    private PostForm(Form form, Container into, PostDto post, final Runnable gone, int width) {
        this.post = post;
        this.form = form;
        host = into == null ? form.getContentPane() : into;
        page = Ui.page();
        page.add(new PostView(post, PostView.Mode.DETAIL, width, id -> gone.run()));
        if (Network.comments()) {
            Ui.section(page, "Answers");
            page.add(answers);
        }
        host.add(BorderLayout.CENTER, page);
        field = new TextField("", Lang.tr("Write an answer"), 40, TextField.ANY);
        field.setUIID("PzField");
        field.getHintLabel().setUIID("PzFieldHint");
        field.setName("answer");
        if (Network.comments()) {
            Container write = new Container(new BorderLayout());
            write.setUIID("PzHomeBar");
            replying.setHidden(true);
            replying.setName("replying");
            replying.setShouldLocalize(false);
            write.add(BorderLayout.CENTER, field);
            sendButton = Ui.flat(FontImage.MATERIAL_SEND, "send", e -> send());
            write.add(BorderLayout.EAST, FlowLayout.encloseCenterMiddle(sendButton));
            UserDto me = Session.user();
            if (me != null) {
                com.codename1.components.Avatar face = Ui.avatar(me.displayName() == null ? me.username()
                        : me.displayName());
                face.setSize(7f);
                write.add(BorderLayout.WEST, FlowLayout.encloseCenterMiddle(face));
            }
            Button cancel = new Button("", "PzBubbleLink");
            Ui.icon(cancel, FontImage.MATERIAL_CLOSE, 3f);
            cancel.setName("cancel-reply");
            cancel.addActionListener(e -> {
                parent = "";
                replying.setHidden(true);
                replyBar.setHidden(true);
                host.revalidate();
            });
            replyBar = com.codename1.ui.layouts.BorderLayout.centerEastWest(replying, cancel, null);
            replyBar.setHidden(true);
            write.add(BorderLayout.NORTH, replyBar);
            host.add(BorderLayout.SOUTH, write);
        }
    }

    public static void show(Form previous, PostDto post) {
        show(previous, post, false);
    }

    /// @param write whether the field to answer takes the keyboard at once
    public static void show(Form previous, PostDto post, boolean write) {
        PostForm screen = new PostForm(previous, post);
        screen.form.show();
        screen.load();
        if (write && Network.comments()) {
            screen.field.startEditingAsync();
        }
    }

    /// Builds the post and its conversation inside `into`, a container with a
    /// border layout on the current form: the side pane of a two-pane home.
    ///
    /// @param gone what to do when the post is deleted from here
    public static void embed(Container into, PostDto post, Runnable gone, int width) {
        into.removeAll();
        PostForm screen = new PostForm(into.getComponentForm(), into, post, gone, width);
        into.revalidate();
        screen.load();
    }

    private void load() {
        List<String> ids = new ArrayList<String>();
        ids.add(post.id());
        PostCache.fetch(ids, Ui::fail, () -> {
            refreshBars(host);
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
            Container row = bubble(comment, network, me, staff);
            int indent = Network.threaded() ? comment.depth() : 0;
            if (indent == 0) {
                answers.add(row);
            } else {
                Container wrap = new Container(new BorderLayout());
                wrap.setUIID("PzThread");
                wrap.getAllStyles().setMarginLeft(com.codename1.ui.CN.convertToPixels(3.4f * (indent - 1)));
                wrap.add(BorderLayout.CENTER, row);
                answers.add(wrap);
            }
        }
        if (shown == 0) {
            answers.add(Ui.empty(FontImage.MATERIAL_FORUM, "No answers yet", "Start the conversation."));
        }
        host.revalidate();
        if (fresh != null) {
            final com.codename1.ui.Component mine = find(answers, "comment-" + fresh);
            fresh = null;
            if (mine != null) {
                page.scrollComponentToVisible(mine);
                mine.getAllStyles().setBgColor(0xfff3c4);
                mine.getAllStyles().setBgTransparency(255);
                com.codename1.ui.util.UITimer.timer(900, false, form, () -> {
                    mine.getAllStyles().setBgTransparency(0);
                    mine.repaint();
                });
            }
        }
    }

    private String fresh;
    private Container page;

    private static com.codename1.ui.Component find(Container in, String name) {
        for (int iter = 0; iter < in.getComponentCount(); iter++) {
            com.codename1.ui.Component c = in.getComponentAt(iter);
            if (name.equals(c.getName())) {
                return c;
            }
            if (c instanceof Container) {
                com.codename1.ui.Component inner = find((Container) c, name);
                if (inner != null) {
                    return inner;
                }
            }
        }
        return null;
    }

    /// An answer as a bubble beside its author's face: the name and words in
    /// the bubble, the age and what may be done with it under it.
    private Container bubble(final CommentDto comment, NetworkDto network, UserDto me, boolean staff) {
        Container row = new Container(new BorderLayout());
        row.setUIID("PzComment");
        row.setName("comment-" + comment.id());
        com.codename1.components.Avatar face = Ui.avatar(comment.authorName());
        face.setSize(7.4f);
        Container faceBox = new Container(new BorderLayout());
        faceBox.add(BorderLayout.NORTH, face);
        Ui.tap(faceBox, "commenter-" + comment.id(), e -> Links.person(comment.author()));
        row.add(BorderLayout.WEST, faceBox);
        Container bubble = new Container(BoxLayout.y());
        bubble.setUIID("PzBubble");
        Label who = new Label(comment.authorName() == null ? "" : comment.authorName(), "PzBubbleName");
        who.setShouldLocalize(false);
        bubble.add(who);
        com.codename1.components.SpanLabel words = Ui.text(comment.text(), "PzBubbleText");
        words.setShouldLocalize(false);
        bubble.add(words);
        Container body = new Container(BoxLayout.y());
        body.add(bubble);
        Container actions = new Container(new FlowLayout());
        actions.setUIID("PzBubbleActions");
        Label when = new Label(PostView.ago(comment.createdAt()), "PzBubbleMeta");
        when.setShouldLocalize(false);
        actions.add(when);
        if (Network.threaded() && comment.depth() < network.commentDepth()) {
            Button reply = new Button(Lang.tr("Reply"), "PzBubbleLink");
            reply.setName("reply-" + comment.id());
            reply.addActionListener(e -> reply(comment));
            actions.add(reply);
        }
        if (me != null && (me.username().equals(comment.author()) || staff)) {
            Button delete = new Button(Lang.tr("Delete"), "PzBubbleLink");
            delete.setName("delete-" + comment.id());
            delete.addActionListener(e -> Api.post().removeComment(comment.id(),
                    Net.to(gone -> load(), Ui::fail)));
            actions.add(delete);
        }
        body.add(actions);
        row.add(BorderLayout.CENTER, body);
        return row;
    }

    private void reply(CommentDto to) {
        parent = to.id();
        replying.setText(Lang.tr("Replying to {0}", to.authorName()));
        replying.setHidden(false);
        replyBar.setHidden(false);
        field.startEditingAsync();
        host.revalidate();
    }

    private void send() {
        final String text = field.getText().trim();
        if (text.length() == 0) {
            return;
        }
        com.codenameone.examples.plaza.ui.Burst.from(sendButton, FontImage.MATERIAL_SEND,
                Network.color(Network.get().primaryColor(), Network.primary()));
        com.codename1.ui.CN.vibrate(12);
        com.codenameone.examples.plaza.ui.Xp.earn(com.codenameone.examples.plaza.ui.Xp.ANSWER_GIVEN);
        Api.post().comment(post.id(), new NewCommentDto(parent, text), Net.to(made -> {
            fresh = made.id();
            PostCache.commented(post.id());
            refreshBars(page);
            field.setText("");
            parent = "";
            replying.setHidden(true);
            replyBar.setHidden(true);
            load();
        }, Ui::fail));
    }
}
