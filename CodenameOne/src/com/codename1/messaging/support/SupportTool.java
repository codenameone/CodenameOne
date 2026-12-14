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
package com.codename1.messaging.support;

import com.codename1.ai.Tool;
import com.codename1.ai.ToolHandler;

/// An action of the app the support assistant may take: look up an order,
/// read the app version, attach the log, restore a purchase.
///
/// A tool that changes something is declared `mutating`, and the assistant
/// then asks the user before every call, showing what it is about to do. A
/// message, a help article or anything else the model reads can ask it to
/// call a tool, so the confirmation is the defence that does not depend on the
/// model refusing.
///
/// ```java
/// SupportTool version = SupportTool.readOnly("app_version", "The installed app version",
///         "{\"type\":\"object\",\"properties\":{}}", args -> "{\"version\":\"" + Display.getInstance().getProperty("AppVersion", "?") + "\"}");
/// ```
public final class SupportTool {
    private final Tool tool;
    private final boolean mutating;
    private final String confirmText;

    private SupportTool(Tool tool, boolean mutating, String confirmText) {
        this.tool = tool;
        this.mutating = mutating;
        this.confirmText = confirmText;
    }

    /// A tool that only reads.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name the model calls it by
    ///
    /// - `description`: what it does, for the model
    ///
    /// - `parametersJsonSchema`: a JSON schema of its arguments
    ///
    /// - `handler`: runs it and answers JSON
    public static SupportTool readOnly(String name, String description, String parametersJsonSchema,
            ToolHandler handler) {
        return new SupportTool(new Tool(name, description, parametersJsonSchema, handler), false, null);
    }

    /// A tool that changes something; the user confirms every call.
    ///
    /// #### Parameters
    ///
    /// - `confirmText`: the question shown to the user, for example "Restore your purchases?"
    public static SupportTool mutating(String name, String description, String parametersJsonSchema,
            String confirmText, ToolHandler handler) {
        return new SupportTool(new Tool(name, description, parametersJsonSchema, handler), true,
                confirmText == null ? "Allow the assistant to run " + name + "?" : confirmText);
    }

    /// The tool as the AI API sees it.
    public Tool getTool() {
        return tool;
    }

    /// The name.
    public String getName() {
        return tool.getName();
    }

    /// True when every call needs the user's confirmation.
    public boolean isMutating() {
        return mutating;
    }

    /// The confirmation question; null for a read-only tool.
    public String getConfirmText() {
        return confirmText;
    }
}
