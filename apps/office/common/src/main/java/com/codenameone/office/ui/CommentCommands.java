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
package com.codenameone.office.ui;

import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import java.util.function.Supplier;

/// The comment commands, registered with the same ids, labels and shortcut in every editor:
/// `insert.comment` (Alt-Cmd-A, as in Pages), `comment.reply`, `comment.resolve`,
/// `comment.delete` and `view.comments`, which docks the shared [CommentsPane].
public final class CommentCommands {
    /// The id of Insert > Comment.
    public static final String INSERT = "insert.comment";
    /// The id of replying in the thread at the selection.
    public static final String REPLY = "comment.reply";
    /// The id of resolving or reopening the thread at the selection.
    public static final String RESOLVE = "comment.resolve";
    /// The id of deleting the thread at the selection.
    public static final String DELETE = "comment.delete";
    /// The id of showing or hiding the comments pane.
    public static final String VIEW = "view.comments";
    /// Every id above, in menu order.
    ///
    /// #### Returns
    ///
    /// a new array of the ids
    public static String[] ids() {
        return new String[] {INSERT, REPLY, RESOLVE, DELETE, VIEW};
    }
    /// The shortcut's key; with [#SHORTCUT_MODIFIERS] it is Alt-Cmd-A.
    public static final char SHORTCUT_KEY = 'a';
    /// The shortcut's modifiers, [AppMenus#CMD] and [AppMenus#ALT].
    public static final int SHORTCUT_MODIFIERS = AppMenus.CMD | AppMenus.ALT;

    private static final String TAB = "Review";
    private static final String GROUP = "Comments";
    private static final String NO_THREAD = "Select a commented place first";

    private CommentCommands() {
    }

    /// Adds the commands to an editor's set.
    ///
    /// #### Parameters
    ///
    /// - `set`: the editor's commands
    /// - `store`: the editor's comments
    /// - `form`: the form the pane docks in
    public static void register(CommandSet set, final CommentStore store, final Supplier<Form> form) {
        // the markers on the canvas, once the editor's form exists
        com.codename1.ui.Display.getInstance().callSerially(() -> CommentMarkers.attach(form.get(), store));
        store.addChangeListener(() -> CommentMarkers.attach(form.get(), store));
        set.add(new OfficeCommand(INSERT, TAB, GROUP, "Comment", FontImage.MATERIAL_ADD_COMMENT, a -> {
            String where = store.target();
            if (where == null) {
                Ask.tell("Comment", "Select something to comment on first.");
                return;
            }
            Form f = form.get();
            if (f != null) {
                // as in Pages: the pane opens with the new comment ready to type
                CommentsPane p = CommentsPane.current(f);
                if (p == null) {
                    CommentsPane.show(f, store);
                }
            }
            String text = Ask.value("Comment on " + where, "Comment", "");
            if (text != null && text.trim().length() > 0) {
                store.add(text.trim());
            }
        }).arg("the comment", v -> store.add(v) != null ? null : "Select something to comment on")
                .enabledWhen(() -> store.target() != null, "Select something to comment on")
                .keywords("comment note annotate review add"));
        set.add(new OfficeCommand(REPLY, TAB, GROUP, "Reply", FontImage.MATERIAL_REPLY, a -> {
            String id = store.current();
            Form f = form.get();
            CommentsPane p = f == null ? null : CommentsPane.current(f);
            if (p == null && f != null) {
                p = CommentsPane.show(f, store);
            }
            if (p != null) {
                p.startReply(id);
            } else {
                String text = Ask.value("Reply", "Reply", "");
                if (text != null && text.trim().length() > 0) {
                    store.reply(id, text.trim());
                }
            }
        }).arg("the reply", v -> store.reply(store.current(), v) ? null : NO_THREAD)
                .enabledWhen(() -> store.current() != null, NO_THREAD).keywords("comment reply answer"));
        set.add(new OfficeCommand(RESOLVE, TAB, GROUP, "Resolve", FontImage.MATERIAL_CHECK_CIRCLE, a -> {
            CommentStore.Thread t = CommentStore.find(store, store.current());
            if (t != null) {
                store.setResolved(t.id, !t.resolved);
            }
        }).on(() -> {
            CommentStore.Thread t = CommentStore.find(store, store.current());
            return t != null && t.resolved;
        }).enabledWhen(() -> store.current() != null, NO_THREAD).keywords("comment resolve reopen done"));
        set.add(new OfficeCommand(DELETE, TAB, GROUP, "Delete comment", FontImage.MATERIAL_DELETE_OUTLINE,
                a -> store.delete(store.current()))
                .enabledWhen(() -> store.current() != null, NO_THREAD).hide().keywords("comment delete remove"));
        set.add(new OfficeCommand(VIEW, "View", "Show", "Comments", FontImage.MATERIAL_FORUM, a -> {
            Form f = form.get();
            if (f == null) {
                return;
            }
            if (CommentsPane.current(f) != null) {
                CommentsPane.hide(f);
            } else {
                CommentsPane.show(f, store);
            }
        }).on(() -> {
            Form f = form.get();
            return f != null && CommentsPane.current(f) != null;
        }).keywords("comments review sidebar pane threads"));
    }
}
