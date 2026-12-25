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
package com.codenameone.office.edit;

import com.codename1.ui.TextInputClient;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;

/// A document view whose Cmd+Z and Shift+Cmd+Z go to the host's history. The view's own undo
/// puts back the whole document as it was before the last edit, which in a shared document
/// took back what a collaborator typed since; the host reverts this person's own steps.
final class HistoryDocumentView extends DocumentView {
    private Runnable undo;
    private Runnable redo;

    HistoryDocumentView(DocumentModel model) {
        super(model);
    }

    /// Another view of the same document that sends its keys where this one does, as a split
    /// pane or a second window does.
    ///
    /// #### Parameters
    ///
    /// - `like`: the view the new one copies
    ///
    /// #### Returns
    ///
    /// the new view
    static DocumentView of(DocumentView like) {
        HistoryDocumentView v = new HistoryDocumentView(like.getModel());
        if (like instanceof HistoryDocumentView) {
            HistoryDocumentView h = (HistoryDocumentView) like;
            v.setHistoryActions(h.undo, h.redo);
        }
        return v;
    }

    void setHistoryActions(Runnable undo, Runnable redo) {
        this.undo = undo;
        this.redo = redo;
    }

    @Override
    public void onKeyCommand(int command, int modifiers) {
        if (command == TextInputClient.KEY_UNDO && undo != null) {
            undo.run();
            return;
        }
        if (command == TextInputClient.KEY_REDO && redo != null) {
            redo.run();
            return;
        }
        super.onKeyCommand(command, modifiers);
    }
}
