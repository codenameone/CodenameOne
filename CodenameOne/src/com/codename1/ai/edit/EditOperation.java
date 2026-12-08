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
package com.codename1.ai.edit;

import com.codename1.util.AsyncResource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// One thing an agent, a script or the application can do to an `EditSession`: crop, adjust,
/// add text and so on. The same operation is offered to a model as a tool and as a command
/// of an edit script, so a model that cannot call tools edits just as well.
///
/// ```java
/// Image photo = Image.createImage(480, 320, 0xff3366cc);
/// EditSession session = EditSession.forImage(photo);
/// EditOperation blur = new EditOperation("blur", "Blurs a layer", (session, args) ->
///         session.done("blurred"))
///         .param("id", EditOperation.STRING, "layer id", true)
///         .param("radius", EditOperation.NUMBER, "radius in pixels", false);
/// session.addOperation(blur);
/// ```
public final class EditOperation {
    /// A text parameter.
    public static final String STRING = "string";
    /// A numeric parameter.
    public static final String NUMBER = "number";
    /// A true or false parameter.
    public static final String BOOLEAN = "boolean";
    /// An object parameter, given as JSON.
    public static final String OBJECT = "object";

    /// Performs an operation.
    public interface Handler {
        /// Applies the operation. Called on the EDT, inside an undo group of the session.
        ///
        /// #### Parameters
        ///
        /// - `session`: what is being edited
        /// - `args`: the arguments
        ///
        /// #### Returns
        ///
        /// a short result for the model, such as the id of a new layer
        AsyncResource<String> apply(EditSession session, EditArguments args) throws Exception;
    }

    /// A declared parameter.
    public static final class Param {
        private final String name;
        private final String type;
        private final String description;
        private final boolean required;

        Param(String name, String type, String description, boolean required) {
            this.name = name;
            this.type = type;
            this.description = description;
            this.required = required;
        }

        /// The parameter's name.
        public String getName() {
            return name;
        }

        /// `STRING`, `NUMBER`, `BOOLEAN` or `OBJECT`.
        public String getType() {
            return type;
        }

        /// What the parameter means, for the model.
        public String getDescription() {
            return description;
        }

        /// True when the operation cannot run without it.
        public boolean isRequired() {
            return required;
        }
    }

    private final String name;
    private final String description;
    private final Handler handler;
    private final List<Param> params = new ArrayList<Param>();

    /// Creates an operation.
    ///
    /// #### Parameters
    ///
    /// - `name`: a short identifier, letters, digits and underscores
    /// - `description`: what it does, for the model
    /// - `handler`: performs it
    public EditOperation(String name, String description, Handler handler) {
        if (name == null || name.length() == 0 || handler == null) {
            throw new IllegalArgumentException("name and handler are required");
        }
        this.name = name;
        this.description = description == null ? "" : description;
        this.handler = handler;
    }

    /// Declares a parameter.
    ///
    /// #### Parameters
    ///
    /// - `name`: the parameter
    /// - `type`: `STRING`, `NUMBER`, `BOOLEAN` or `OBJECT`
    /// - `description`: what it means
    /// - `required`: true when the operation needs it
    ///
    /// #### Returns
    ///
    /// this operation
    public EditOperation param(String name, String type, String description, boolean required) {
        params.add(new Param(name, type, description, required));
        return this;
    }

    /// The operation's name.
    public String getName() {
        return name;
    }

    /// What it does.
    public String getDescription() {
        return description;
    }

    /// Its parameters, in declaration order.
    public List<Param> getParams() {
        return Collections.unmodifiableList(params);
    }

    Handler getHandler() {
        return handler;
    }

    /// The JSON Schema of the parameters, as a tool declares them.
    public String toJsonSchema() {
        StringBuilder b = new StringBuilder("{\"type\":\"object\",\"properties\":{");
        StringBuilder req = new StringBuilder();
        for (int i = 0; i < params.size(); i++) {
            Param p = params.get(i);
            if (i > 0) {
                b.append(',');
            }
            b.append(EditJson.quote(p.name)).append(":{\"type\":").append(EditJson.quote(p.type))
                    .append(",\"description\":").append(EditJson.quote(p.description)).append('}');
            if (p.required) {
                if (req.length() > 0) {
                    req.append(',');
                }
                req.append(EditJson.quote(p.name));
            }
        }
        b.append('}');
        if (req.length() > 0) {
            b.append(",\"required\":[").append(req).append(']');
        }
        return b.append('}').toString();
    }

    /// One line describing the operation as a script command, such as
    /// `crop x=<number> y=<number> ... -- Crops the canvas`.
    public String toScriptHelp() {
        StringBuilder b = new StringBuilder(name);
        for (Param p : params) {
            b.append(' ');
            if (!p.required) {
                b.append('[');
            }
            b.append(p.name).append("=<").append(p.type).append('>');
            if (!p.required) {
                b.append(']');
            }
        }
        b.append(" -- ").append(description);
        for (Param p : params) {
            if (p.description.length() > 0) {
                b.append("; ").append(p.name).append(": ").append(p.description);
            }
        }
        return b.toString();
    }
}
