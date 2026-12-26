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

import com.codename1.collab.CollabDocument;
import com.codename1.ui.Component;
import com.codenameone.office.sync.PartSync;
import com.codenameone.office.model.PartKind;

import java.io.IOException;

/// One open part: the component that edits it, its undo history, and how to save it.
public interface PartEditor {
    /// What is being edited.
    ///
    /// #### Returns
    ///
    /// the kind
    PartKind getKind();

    /// The component the shell places in its editing area.
    ///
    /// #### Returns
    ///
    /// the editor
    Component getComponent();

    /// Reverts the last change.
    ///
    /// #### Returns
    ///
    /// false when there was nothing to undo
    boolean undo();

    /// The part's place in its undo history: every edit gives a new value and undo or redo
    /// gives back the value the content had then. The host remembers it when it saves, so
    /// undoing back to that point shows the file as saved again.
    ///
    /// #### Returns
    ///
    /// the edit state
    int getEditState();

    /// Routes the editor's own keyboard undo and redo (Cmd+Z, Shift+Cmd+Z) through the host,
    /// which reverts a shared file's changes per person. Editors whose keys already reach the
    /// host's Edit menu ignore it.
    ///
    /// #### Parameters
    ///
    /// - `undo`: the host's undo
    /// - `redo`: the host's redo
    default void setHistoryActions(Runnable undo, Runnable redo) {
    }

    /// Redoes the last undone change.
    ///
    /// #### Returns
    ///
    /// false when there was nothing to redo
    boolean redo();

    /// The part's current content in its native format.
    ///
    /// #### Returns
    ///
    /// the bytes
    ///
    /// #### Throws
    ///
    /// - `IOException`: when serialising fails
    byte[] save() throws IOException;

    /// Embeds a new part of `kind` at the caret or on the current slide.
    ///
    /// #### Parameters
    ///
    /// - `kind`: what to embed
    ///
    /// #### Returns
    ///
    /// false when this editor cannot hold embedded parts
    boolean embed(PartKind kind);

    /// Starts mirroring this editor's model into a collaborative document.
    ///
    /// #### Parameters
    ///
    /// - `doc`: the collaborative document
    ///
    /// - `prefix`: the part's namespace in it
    ///
    /// #### Returns
    ///
    /// the sync, or null when this kind does not collaborate
    PartSync collaborate(CollabDocument doc, String prefix);

    /// Calls `r` after every change to the part's content -- the person's own edit, an
    /// undo, a collaborator's edit, a script's -- and never for a selection or a scroll.
    /// The host shows the file as edited and saves it.
    ///
    /// #### Parameters
    ///
    /// - `r`: what to call
    void addEditListener(Runnable r);

    /// Lets the person only look at, select and copy what is shown, or edit it again: for
    /// someone the document is shared with to view. The commands that change it are refused
    /// by the host; this stops the editing done straight on the page.
    ///
    /// #### Parameters
    ///
    /// - `value`: true to allow viewing only
    default void setViewOnly(boolean value) {
    }

    /// Moves to the passage a search hit names, as [com.codenameone.office.search.DocumentText]
    /// recorded it: the caret to the paragraph, the selection to the cell, the view to the slide.
    ///
    /// #### Parameters
    ///
    /// - `field`: the hit's field
    /// - `location`: the hit's location
    /// - `text`: the passage text
    ///
    /// #### Returns
    ///
    /// false when this editor cannot find it
    default boolean reveal(String field, String location, String text) {
        return false;
    }

    /// Who is where in this part while it is shared: null when the editor does not
    /// show other people's positions. (See [#reveal] for opening a search hit.)
    ///
    /// #### Parameters
    ///
    /// - `doc`: the shared document
    /// - `prefix`: the prefix `collaborate` was given
    ///
    /// #### Returns
    ///
    /// the presence, or null
    default Presence presence(CollabDocument doc, String prefix) {
        return null;
    }
}
