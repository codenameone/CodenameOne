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
package com.codename1.wordprocessing;

/// One top-level unit of a `Document`'s body: a `Paragraph`, a `Table` or a `Picture`.
///
/// Blocks are immutable. Every block carries an id that is unique within its document and stays
/// the same when the block is edited, so an editor, an undo history or a comment anchor can
/// follow a block across versions of the document.
public interface Block {
    /// The block's document-local id.
    ///
    /// #### Returns
    ///
    /// the id, never null
    String id();

    /// An otherwise identical copy carrying a different id. A table keeps the ids of the blocks
    /// in its cells.
    ///
    /// #### Parameters
    ///
    /// - `id`: the new id
    ///
    /// #### Returns
    ///
    /// the copy
    Block withId(String id);
}
