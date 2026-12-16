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
package com.codename1.extension;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// One step of a `Guide`: what to tell the user, what to point at, and which values the step
/// collects.
///
/// A step that collects nothing and waits for nothing is finished when the user presses Next.
/// Otherwise it finishes, and the guide moves on by itself, once every value it extracts has been
/// found, every required input and file has been given, and the element of `setWaitFor(Locator)`
/// is on the page. Values the guide reads stay editable in the extension's panel until the user
/// sends them on the final review.
///
/// ```java
/// new GuideStep("create", "Create the key")
///         .setText("Name the key, pick the Developer role and press Generate.")
///         .setHighlight(Locator.role("button", "Generate"))
///         .addExtract("keyId", Locator.label("Key ID"))
///         .addFile("privateKey", "Drop the downloaded .p8 file here", ".p8")
/// ```
public final class GuideStep {
    private final String id;
    private final String title;
    private String text;
    private String urlPattern;
    private Locator highlight;
    private Locator waitFor;
    private final List<Map<String, Object>> values = new ArrayList<Map<String, Object>>();

    /// Creates a step.
    ///
    /// #### Parameters
    ///
    /// - `id`: an id unique within the guide
    /// - `title`: the title shown in the extension's panel
    public GuideStep(String id, String title) {
        if (id == null || id.length() == 0) {
            throw new IllegalArgumentException("A guide step needs an id");
        }
        this.id = id;
        this.title = title == null ? id : title;
    }

    /// Sets the instructions shown under the title.
    ///
    /// #### Parameters
    ///
    /// - `text`: the instructions
    ///
    /// #### Returns
    ///
    /// this step
    public GuideStep setText(String text) {
        this.text = text;
        return this;
    }

    /// Restricts the step to pages whose address matches `pattern`, where `*` matches any run of
    /// characters. On any other page the panel tells the user to go back to the step's page.
    ///
    /// #### Parameters
    ///
    /// - `pattern`: the address pattern, or null for any page of the guide's sites
    ///
    /// #### Returns
    ///
    /// this step
    public GuideStep setUrlPattern(String pattern) {
        this.urlPattern = pattern;
        return this;
    }

    /// Sets the element to outline for the user.
    ///
    /// #### Parameters
    ///
    /// - `locator`: the element, or null for none
    ///
    /// #### Returns
    ///
    /// this step
    public GuideStep setHighlight(Locator locator) {
        this.highlight = locator;
        return this;
    }

    /// Makes the step wait until an element is on the page, typically what the user's action
    /// reveals: the dialog a button opens, or the row a form adds.
    ///
    /// #### Parameters
    ///
    /// - `locator`: the element, or null to wait for nothing
    ///
    /// #### Returns
    ///
    /// this step
    public GuideStep setWaitFor(Locator locator) {
        this.waitFor = locator;
        return this;
    }

    /// Reads a value off the page: the value of a form field, otherwise the element's text.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name the value is returned under
    /// - `locator`: the element holding the value
    ///
    /// #### Returns
    ///
    /// this step
    public GuideStep addExtract(String name, Locator locator) {
        return addExtract(name, locator, null, null);
    }

    /// Reads a value off the page.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name the value is returned under
    /// - `locator`: the element holding the value
    /// - `attribute`: the attribute to read instead of the text, or null
    /// - `pattern`: a JavaScript regular expression the value must match; when it has a group,
    ///   the first group is the value. Null accepts any non-empty value
    ///
    /// #### Returns
    ///
    /// this step
    public GuideStep addExtract(String name, Locator locator, String attribute, String pattern) {
        if (locator == null) {
            throw new IllegalArgumentException("An extracted value needs a locator");
        }
        Map<String, Object> m = field("extract", name, null);
        m.put("locator", locator.toMap());
        if (attribute != null) {
            m.put("attribute", attribute);
        }
        if (pattern != null) {
            m.put("pattern", pattern);
        }
        values.add(m);
        return this;
    }

    /// Asks the user to type a value into the extension's panel.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name the value is returned under
    /// - `label`: the prompt shown next to the field
    /// - `required`: true to keep the step open until the field has a value
    ///
    /// #### Returns
    ///
    /// this step
    public GuideStep addInput(String name, String label, boolean required) {
        Map<String, Object> m = field("input", name, label);
        m.put("required", Boolean.valueOf(required));
        values.add(m);
        return this;
    }

    /// Asks the user for a file, typically one the site just downloaded, which they drop on or
    /// pick in the extension's panel. The value is the file's content in Base64. Files are limited
    /// to 1 MB.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name the value is returned under
    /// - `label`: the prompt shown on the drop area
    /// - `accept`: the extensions or MIME types to accept, as in an HTML `accept` attribute, or
    ///   null for any file
    ///
    /// #### Returns
    ///
    /// this step
    public GuideStep addFile(String name, String label, String accept) {
        Map<String, Object> m = field("file", name, label);
        if (accept != null) {
            m.put("accept", accept);
        }
        m.put("required", Boolean.TRUE);
        values.add(m);
        return this;
    }

    private static Map<String, Object> field(String kind, String name, String label) {
        if (name == null || name.length() == 0) {
            throw new IllegalArgumentException("A guide value needs a name");
        }
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("kind", kind);
        m.put("name", name);
        if (label != null) {
            m.put("label", label);
        }
        return m;
    }

    /// Returns the step id.
    ///
    /// #### Returns
    ///
    /// the id
    public String getId() {
        return id;
    }

    /// Returns the title.
    ///
    /// #### Returns
    ///
    /// the title
    public String getTitle() {
        return title;
    }

    /// Returns the instructions.
    ///
    /// #### Returns
    ///
    /// the instructions, or null
    public String getText() {
        return text;
    }

    /// Returns the address pattern the step is restricted to.
    ///
    /// #### Returns
    ///
    /// the pattern, or null
    public String getUrlPattern() {
        return urlPattern;
    }

    /// Returns the element the step outlines.
    ///
    /// #### Returns
    ///
    /// the locator, or null
    public Locator getHighlight() {
        return highlight;
    }

    /// Returns the element the step waits for.
    ///
    /// #### Returns
    ///
    /// the locator, or null
    public Locator getWaitFor() {
        return waitFor;
    }

    /// Returns the names of the values the step collects, in the order they were added.
    ///
    /// #### Returns
    ///
    /// the value names
    public List<String> getValueNames() {
        List<String> out = new ArrayList<String>(values.size());
        for (Map<String, Object> m : values) {
            out.add((String) m.get("name"));
        }
        return out;
    }

    Map<String, Object> toMap() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("id", id);
        out.put("title", title);
        if (text != null) {
            out.put("text", text);
        }
        if (urlPattern != null) {
            out.put("url", urlPattern);
        }
        if (highlight != null) {
            out.put("highlight", highlight.toMap());
        }
        if (waitFor != null) {
            out.put("waitFor", waitFor.toMap());
        }
        List<Object> list = new ArrayList<Object>(values.size());
        for (Map<String, Object> m : values) {
            list.add(new LinkedHashMap<String, Object>(m));
        }
        out.put("values", list);
        return out;
    }

    static GuideStep fromMap(Object o) {
        if (!(o instanceof Map)) {
            throw new IllegalArgumentException("A guide step must be an object");
        }
        Map<?, ?> m = (Map<?, ?>) o;
        GuideStep s = new GuideStep(string(m.get("id")), string(m.get("title")));
        s.text = string(m.get("text"));
        s.urlPattern = string(m.get("url"));
        s.highlight = Locator.fromMap(m.get("highlight"));
        s.waitFor = Locator.fromMap(m.get("waitFor"));
        Object list = m.get("values");
        if (list instanceof List) {
            for (Object item : (List<?>) list) {
                if (!(item instanceof Map)) {
                    continue;
                }
                Map<?, ?> f = (Map<?, ?>) item;
                String kind = string(f.get("kind"));
                String name = string(f.get("name"));
                String label = string(f.get("label"));
                if ("extract".equals(kind)) {
                    Locator l = Locator.fromMap(f.get("locator"));
                    s.addExtract(name, l, string(f.get("attribute")), string(f.get("pattern")));
                } else if ("input".equals(kind)) {
                    s.addInput(name, label, Boolean.TRUE.equals(f.get("required"))
                            || "true".equals(string(f.get("required"))));
                } else if ("file".equals(kind)) {
                    s.addFile(name, label, string(f.get("accept")));
                } else {
                    throw new IllegalArgumentException("Unknown guide value kind " + kind);
                }
            }
        }
        return s;
    }

    static String string(Object o) {
        return o == null ? null : o.toString();
    }

    static int integer(Object o) {
        if (o instanceof Number) {
            return ((Number) o).intValue();
        }
        if (o instanceof String) {
            try {
                return Integer.parseInt((String) o);
            } catch (NumberFormatException e) {
                return 0;
            }
        }
        return 0;
    }
}
