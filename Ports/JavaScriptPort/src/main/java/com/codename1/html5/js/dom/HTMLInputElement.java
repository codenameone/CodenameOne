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
package com.codename1.html5.js.dom;

import com.codename1.html5.js.JSObject;

/**
 * HTML input element interface.
 * https://developer.mozilla.org/en-US/docs/Web/API/HTMLInputElement
 */
public interface HTMLInputElement extends HTMLElement {
    String getValue();
    void setValue(String value);
    /**
     * Replaces {@code known}, the value this side last knew the control to hold, with
     * {@code value}. The browser runs ahead of the worker, so the user may have typed since;
     * the page resolves that (see {@code replaceEditorValue} in browser_bridge.js) instead
     * of letting an old value erase the new letters. That is for a {@code rewrite} of what was
     * typed; any other value replaces what the control holds. A null {@code known} always writes.
     */
    void cn1ReplaceValue(String known, String value, boolean rewrite);
    String getType();
    void setType(String type);
    boolean isChecked();
    void setChecked(boolean checked);
    String getPlaceholder();
    void setPlaceholder(String placeholder);
    boolean isDisabled();
    void setDisabled(boolean disabled);
    void focus();
    void blur();
    void select();
    void click();
}