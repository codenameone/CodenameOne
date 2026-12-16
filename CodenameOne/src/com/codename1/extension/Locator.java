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

import java.util.LinkedHashMap;
import java.util.Map;

/// Finds an element on a page a `Guide` runs on. Locators describe what the user sees -- visible
/// text, an accessible role and name, the label next to a value -- rather than the page's markup,
/// so a guide keeps working when the site restyles or regenerates its class names.
///
/// ```java
/// // the element whose text is "Team Keys"
/// Locator keys = Locator.text("Team Keys");
/// // a button with that accessible name
/// Locator generate = Locator.role("button", "Generate API Key");
/// // the value shown next to "Issuer ID"
/// Locator issuer = Locator.label("Issuer ID");
/// // the same, only inside an open dialog
/// Locator keyId = Locator.label("Key ID").within(Locator.role("dialog", null));
/// ```
///
/// When several elements match, the first visible one in document order wins; `nth(int)` picks
/// another. Text and names are compared trimmed, with runs of white space collapsed and case
/// ignored. `css(String)` exists for a page with nothing better to go on, and is the first thing
/// to break when the site changes.
public final class Locator {
    /// Matches by visible text.
    public static final String BY_TEXT = "text";

    /// Matches by ARIA role and accessible name.
    public static final String BY_ROLE = "role";

    /// Matches the value presented next to a label.
    public static final String BY_LABEL = "label";

    /// Matches a `data-testid` attribute.
    public static final String BY_TEST_ID = "testid";

    /// Matches a CSS selector.
    public static final String BY_CSS = "css";

    private final String by;
    private final String value;
    private final String name;
    private final boolean partial;
    private final int index;
    private final Locator scope;

    private Locator(String by, String value, String name, boolean partial, int index, Locator scope) {
        if (value == null || value.length() == 0) {
            throw new IllegalArgumentException("A locator needs a value");
        }
        this.by = by;
        this.value = value;
        this.name = name;
        this.partial = partial;
        this.index = index;
        this.scope = scope;
    }

    /// Matches the innermost visible element whose own text equals `text`.
    ///
    /// #### Parameters
    ///
    /// - `text`: the visible text
    ///
    /// #### Returns
    ///
    /// the locator
    public static Locator text(String text) {
        return new Locator(BY_TEXT, text, null, false, 0, null);
    }

    /// Matches an element by ARIA role, explicit or implied by its tag (`button`, `link`,
    /// `textbox`, `checkbox`, `heading`, `dialog`, `row`, `cell` and the rest of the ARIA roles),
    /// and optionally by accessible name: `aria-label`, the element referenced by
    /// `aria-labelledby`, an associated `label`, or the element's text.
    ///
    /// #### Parameters
    ///
    /// - `role`: the role
    /// - `accessibleName`: the accessible name, or null to match any element with the role
    ///
    /// #### Returns
    ///
    /// the locator
    public static Locator role(String role, String accessibleName) {
        return new Locator(BY_ROLE, role, accessibleName, false, 0, null);
    }

    /// Matches the value a page presents for a label. A form field labelled `label` yields the
    /// field; otherwise the element after the label -- the `dd` after a `dt`, the cell after a
    /// header cell, the next sibling -- holds the value. This is the locator to read a value with.
    ///
    /// #### Parameters
    ///
    /// - `label`: the label text
    ///
    /// #### Returns
    ///
    /// the locator
    public static Locator label(String label) {
        return new Locator(BY_LABEL, label, null, false, 0, null);
    }

    /// Matches an element by its `data-testid` attribute.
    ///
    /// #### Parameters
    ///
    /// - `testId`: the attribute value
    ///
    /// #### Returns
    ///
    /// the locator
    public static Locator testId(String testId) {
        return new Locator(BY_TEST_ID, testId, null, false, 0, null);
    }

    /// Matches a CSS selector. A last resort: markup changes far more often than what the user
    /// sees.
    ///
    /// #### Parameters
    ///
    /// - `selector`: the selector
    ///
    /// #### Returns
    ///
    /// the locator
    public static Locator css(String selector) {
        return new Locator(BY_CSS, selector, null, false, 0, null);
    }

    /// Returns a copy that matches text or a name containing the value instead of equal to it.
    ///
    /// #### Returns
    ///
    /// the new locator
    public Locator partial() {
        return new Locator(by, value, name, true, index, scope);
    }

    /// Returns a copy that picks the match at `index`, counting from 0, instead of the first.
    ///
    /// #### Parameters
    ///
    /// - `index`: the index of the match
    ///
    /// #### Returns
    ///
    /// the new locator
    public Locator nth(int index) {
        if (index < 0) {
            throw new IllegalArgumentException("Negative locator index " + index);
        }
        return new Locator(by, value, name, partial, index, scope);
    }

    /// Returns a copy that only searches inside the element `container` matches.
    ///
    /// #### Parameters
    ///
    /// - `container`: the locator of the element to search in
    ///
    /// #### Returns
    ///
    /// the new locator
    public Locator within(Locator container) {
        return new Locator(by, value, name, partial, index, container);
    }

    /// Returns how this locator matches: one of the `BY_` constants.
    ///
    /// #### Returns
    ///
    /// the kind of match
    public String getBy() {
        return by;
    }

    /// Returns the text, role, label, test id or selector this locator matches.
    ///
    /// #### Returns
    ///
    /// the value
    public String getValue() {
        return value;
    }

    /// Returns the accessible name of a role locator.
    ///
    /// #### Returns
    ///
    /// the accessible name, or null
    public String getAccessibleName() {
        return name;
    }

    /// Returns true when text and names match by containment.
    ///
    /// #### Returns
    ///
    /// true for a partial match
    public boolean isPartial() {
        return partial;
    }

    /// Returns the index of the match this locator picks.
    ///
    /// #### Returns
    ///
    /// the index, counting from 0
    public int getIndex() {
        return index;
    }

    /// Returns the locator of the element this one searches in.
    ///
    /// #### Returns
    ///
    /// the container locator, or null for the whole page
    public Locator getScope() {
        return scope;
    }

    Map<String, Object> toMap() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("by", by);
        out.put("value", value);
        if (name != null) {
            out.put("name", name);
        }
        if (partial) {
            out.put("partial", Boolean.TRUE);
        }
        if (index != 0) {
            out.put("index", Integer.valueOf(index));
        }
        if (scope != null) {
            out.put("within", scope.toMap());
        }
        return out;
    }

    static Locator fromMap(Object o) {
        return fromMap(o, 0);
    }

    // Nesting is bounded: a hostile guide would otherwise overflow the stack, which on iOS is a
    // native crash rather than an exception.
    private static Locator fromMap(Object o, int depth) {
        if (depth > 8) {
            throw new IllegalArgumentException("Locators nest at most 8 deep");
        }
        if (!(o instanceof Map)) {
            return null;
        }
        Map<?, ?> m = (Map<?, ?>) o;
        String by = GuideStep.string(m.get("by"));
        if (!BY_TEXT.equals(by) && !BY_ROLE.equals(by) && !BY_LABEL.equals(by)
                && !BY_TEST_ID.equals(by) && !BY_CSS.equals(by)) {
            throw new IllegalArgumentException("Unknown locator kind " + by);
        }
        return new Locator(by, GuideStep.string(m.get("value")), GuideStep.string(m.get("name")),
                Boolean.TRUE.equals(m.get("partial")) || "true".equals(GuideStep.string(m.get("partial"))),
                GuideStep.integer(m.get("index")), fromMap(m.get("within"), depth + 1));
    }
}
