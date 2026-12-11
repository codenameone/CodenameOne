/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.backend.ai;

/// One turn sent to or received from a [ChatModel].
///
/// The role is `system`, `user` or `assistant`. Text a person or a document
/// supplied is never placed in a `system` turn; see
/// [com.codename1.backend.ai.guard.PromptGuard] for how untrusted text is framed.
public final class ModelMessage {
    /// The instructions the operator wrote.
    public static final String SYSTEM = "system";
    /// Text from the person being helped.
    public static final String USER = "user";
    /// A reply of the model.
    public static final String ASSISTANT = "assistant";

    private final String role;
    private final String content;

    /// A turn.
    ///
    /// #### Parameters
    ///
    /// - `role`: `system`, `user` or `assistant`
    ///
    /// - `content`: the text, never null
    public ModelMessage(String role, String content) {
        if (!SYSTEM.equals(role) && !USER.equals(role) && !ASSISTANT.equals(role)) {
            throw new IllegalArgumentException("unknown role " + role);
        }
        this.role = role;
        this.content = content == null ? "" : content;
    }

    /// A `system` turn.
    public static ModelMessage system(String text) {
        return new ModelMessage(SYSTEM, text);
    }

    /// A `user` turn.
    public static ModelMessage user(String text) {
        return new ModelMessage(USER, text);
    }

    /// An `assistant` turn.
    public static ModelMessage assistant(String text) {
        return new ModelMessage(ASSISTANT, text);
    }

    /// The role.
    public String getRole() {
        return role;
    }

    /// The text.
    public String getContent() {
        return content;
    }
}
