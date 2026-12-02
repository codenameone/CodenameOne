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
package com.codenameone.examples.lingo.learn;

import com.codename1.appkit.Net;
import com.codename1.appkit.Skeleton;
import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codenameone.examples.lingo.api.CommentDraftDto;
import com.codenameone.examples.lingo.api.CommentDto;
import com.codenameone.examples.lingo.api.CourseDto;
import com.codenameone.examples.lingo.net.Api;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;
import java.util.List;

/// A course's questions and answers: learners ask, the creator and other
/// learners answer. One level of replies -- an answer to an answer joins the
/// question's thread.
final class QaForm {
    private QaForm() {
    }

    static void show(final CourseDto course, final Form previous) {
        final Form form = Ui.form(Lang.tr("Questions"), "Qa");
        form.setUIID("LnCanvas");
        form.getContentPane().setUIID("LnCanvas");
        Ui.back(form, previous);
        final Container list = new Container(BoxLayout.y());
        list.setScrollableY(true);
        list.setScrollVisible(false);
        list.setUIID("LnCanvas");
        list.setName("comments");
        form.add(BorderLayout.CENTER, list);
        final String[] replyTo = new String[1];
        final Label replying = new Label("", "LnCourseMeta");
        Container compose = new Container(new BorderLayout());
        compose.setUIID("LnLessonFoot");
        compose.setSafeArea(true);
        final TextField field = new TextField("", Lang.tr("Ask a question"));
        field.setUIID("LnTypeField");
        field.setName("comment");
        Button send = new Button("", "LnMic");
        send.setName("post");
        send.getAllStyles().setPaddingUnit(com.codename1.ui.plaf.Style.UNIT_TYPE_DIPS);
        send.getAllStyles().setPadding(3, 3, 3, 3);
        send.getAllStyles().setMargin(0, 0, 4, 0);
        FontImage.setMaterialIcon(send, FontImage.MATERIAL_SEND, 4);
        compose.add(BorderLayout.NORTH, replying);
        compose.add(BorderLayout.CENTER, field);
        compose.add(BorderLayout.EAST, BorderLayout.centerAbsolute(send));
        form.add(BorderLayout.SOUTH, compose);
        final Runnable[] load = new Runnable[1];
        load[0] = () -> Api.community().comments(course.id(), Net.to(comments -> {
            list.removeAll();
            if (comments.isEmpty()) {
                list.add(Ui.empty(FontImage.MATERIAL_FORUM, Lang.tr("No questions yet"),
                        Lang.tr("Be the first to ask {0}.", course.creatorName())));
            }
            for (CommentDto c : comments) {
                if (c.parentId() == null || c.parentId().length() == 0) {
                    list.add(comment(c, false, () -> {
                        replyTo[0] = c.id();
                        replying.setText(Lang.tr("Replying to {0}", c.authorName()));
                        field.setHint(Lang.tr("Write an answer"));
                        field.startEditingAsync();
                        form.revalidate();
                    }));
                    for (CommentDto r : replies(comments, c.id())) {
                        list.add(comment(r, true, null));
                    }
                }
            }
            form.revalidate();
        }, Ui.failed(list, load[0])));
        Runnable post = () -> {
            String text = field.getText().trim();
            if (text.length() == 0) {
                return;
            }
            Api.community().comment(course.id(), new CommentDraftDto(text, replyTo[0]),
                    Net.to(saved -> {
                        field.setText("");
                        replyTo[0] = null;
                        replying.setText("");
                        field.setHint(Lang.tr("Ask a question"));
                        load[0].run();
                    }, Ui::fail));
        };
        send.addActionListener(e -> post.run());
        field.setDoneListener(e -> post.run());
        list.add(new Skeleton(4, "LnSkeleton"));
        form.show();
        load[0].run();
    }

    private static Container comment(CommentDto c, boolean reply, Runnable onReply) {
        Container box = new Container(BoxLayout.y());
        box.setUIID(reply ? "LnReply" : "LnComment");
        box.setName("comment-" + c.id());
        Container who = new Container(BoxLayout.x());
        who.add(new Label(c.authorName(), "LnCommentWho"));
        if (c.creator()) {
            who.add(new Label(Lang.tr("Creator"), "LnCreatorTag"));
        }
        who.add(new Label(Ui.DOT + Ui.when(c.createdAt()), "LnStepMeta"));
        box.add(who);
        box.add(Ui.text(c.text(), "LnCommentText"));
        if (onReply != null) {
            box.add(BorderLayout.west(Ui.link(Lang.tr("Reply"), "reply-" + c.id(),
                    e -> onReply.run())));
        }
        return box;
    }

    private static List<CommentDto> replies(List<CommentDto> all, String parent) {
        List<CommentDto> out = new java.util.ArrayList<CommentDto>();
        for (CommentDto c : all) {
            if (parent.equals(c.parentId())) {
                out.add(c);
            }
        }
        return out;
    }
}
