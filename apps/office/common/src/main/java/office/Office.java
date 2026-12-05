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
package office;

/// What a Java macro can do with the open file: the same calls the JavaScript and
/// Python macros make on their `office` global. A `.java` macro's statements see it
/// as the variable `office`:
///
/// ```java
/// office.setCell("A1", 21);
/// office.append("Total: " + office.cell("A1"));
/// ```
///
/// This class, `java.lang`'s basics and `java.util` are everything a Java macro can
/// name; any other class is a compile error, and the interpreter refuses it at run
/// time as well.
public abstract class Office {
    private static Office current;

    /// For the macro host only.
    protected Office() {
    }

    /// The facade of the macro that is running.
    ///
    /// #### Returns
    ///
    /// the facade, or null outside a run
    public static Office current() {
        return current;
    }

    /// Installs the facade for a run. Only the macro host can make one.
    ///
    /// #### Parameters
    ///
    /// - `office`: the facade, or null when the run is over
    public static void install(Office office) {
        current = office;
    }

    /// A cell's value.
    ///
    /// #### Parameters
    ///
    /// - `ref`: the cell, such as `A1`
    ///
    /// #### Returns
    ///
    /// a `Double` for a number, else the text
    public abstract Object cell(String ref);

    /// Writes a cell; a value starting with `=` is a formula.
    ///
    /// #### Parameters
    ///
    /// - `ref`: the cell
    /// - `value`: the value
    public abstract void setCell(String ref, Object value);

    /// The open document as Markdown.
    ///
    /// #### Returns
    ///
    /// the text
    public abstract String read();

    /// Adds a paragraph at the end of the document.
    ///
    /// #### Parameters
    ///
    /// - `text`: the paragraph
    public abstract void append(String text);

    /// Adds a slide at the end of the presentation.
    ///
    /// #### Returns
    ///
    /// the new slide's number
    public abstract Object addSlide();

    /// Runs a command by its id, as the menus do.
    ///
    /// #### Parameters
    ///
    /// - `id`: the command id
    /// - `value`: its value, or null
    ///
    /// #### Returns
    ///
    /// the command's answer
    public abstract String run(String id, Object value);

    /// Lists the open file's commands and their ids.
    ///
    /// #### Returns
    ///
    /// the list, as JSON
    public abstract String commands();

    /// Prints a line to the macro's output.
    ///
    /// #### Parameters
    ///
    /// - `value`: what to print
    public abstract void print(Object value);

    /// Defines a sheet function, `=NAME(...)` in any cell, for as long as the file is open.
    ///
    /// #### Parameters
    ///
    /// - `name`: the function's name
    /// - `fn`: given the call's arguments, answers the cell's value
    public abstract void defineFunction(String name, java.util.function.Function<Object[], Object> fn);
}
