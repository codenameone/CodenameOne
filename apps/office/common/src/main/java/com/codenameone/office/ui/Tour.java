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
package com.codenameone.office.ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/// A guided tour: an ordered list of coach marks, each pointing at a real component of the
/// editor by its name. [TourPlayer] shows one; the tours of the four editors are in [Tours].
///
/// A step either explains what its target does and waits for Next, or asks the person to do
/// something ("Click Format to open the inspector") and moves on by itself once they have.
public final class Tour {
    /// Something a step waits for.
    public interface Done {
        /// Whether the person has done it.
        ///
        /// #### Returns
        ///
        /// true once done
        boolean met();
    }

    /// One coach mark.
    public static final class Step {
        private final String key;
        private final String anchor;
        private final String title;
        private final String body;
        private Runnable prepare;
        private Done done;

        Step(String key, String anchor, String title, String body) {
            this.key = key;
            this.anchor = anchor;
            this.title = title;
            this.body = body;
        }

        /// The step's key, which a help guide's "Show me" names.
        ///
        /// #### Returns
        ///
        /// the key
        public String getKey() {
            return key;
        }

        /// The name of the component the step points at.
        ///
        /// #### Returns
        ///
        /// the component name
        public String getAnchor() {
            return anchor;
        }

        /// The callout's title.
        ///
        /// #### Returns
        ///
        /// the title
        public String getTitle() {
            return title;
        }

        /// The callout's text.
        ///
        /// #### Returns
        ///
        /// the text
        public String getBody() {
            return body;
        }

        /// What runs before the step shows, such as opening the panel its target is in.
        ///
        /// #### Returns
        ///
        /// the action, or null
        public Runnable getPrepare() {
            return prepare;
        }

        /// What the step waits for the person to do, or null when Next moves on.
        ///
        /// #### Returns
        ///
        /// the condition, or null
        public Done getDone() {
            return done;
        }
    }

    private final String id;
    private final String title;
    private final List<Step> steps = new ArrayList<Step>();

    /// A tour with no steps yet.
    ///
    /// #### Parameters
    ///
    /// - `id`: the key its progress is remembered under
    /// - `title`: its name, such as "Quantum Docs Tour"
    public Tour(String id, String title) {
        this.id = id;
        this.title = title;
    }

    /// The tour's id.
    ///
    /// #### Returns
    ///
    /// the id
    public String getId() {
        return id;
    }

    /// The tour's name.
    ///
    /// #### Returns
    ///
    /// the name
    public String getTitle() {
        return title;
    }

    /// Adds a step that explains its target and waits for Next.
    ///
    /// #### Parameters
    ///
    /// - `key`: the step's key
    /// - `anchor`: the name of the component it points at
    /// - `title`: the callout's title
    /// - `body`: the callout's text
    ///
    /// #### Returns
    ///
    /// this tour
    public Tour step(String key, String anchor, String title, String body) {
        steps.add(new Step(key, anchor, title, body));
        return this;
    }

    /// Makes the last step wait for the person to do something; it moves on by itself then.
    ///
    /// #### Parameters
    ///
    /// - `done`: what it waits for
    ///
    /// #### Returns
    ///
    /// this tour
    public Tour waitFor(Done done) {
        steps.get(steps.size() - 1).done = done;
        return this;
    }

    /// Runs something before the last step shows, such as opening the panel its target is in.
    ///
    /// #### Parameters
    ///
    /// - `r`: what to run
    ///
    /// #### Returns
    ///
    /// this tour
    public Tour prepare(Runnable r) {
        steps.get(steps.size() - 1).prepare = r;
        return this;
    }

    /// The steps, in order.
    ///
    /// #### Returns
    ///
    /// the steps
    public List<Step> getSteps() {
        return Collections.unmodifiableList(steps);
    }

    /// The index of the step with a key.
    ///
    /// #### Parameters
    ///
    /// - `key`: the step's key
    ///
    /// #### Returns
    ///
    /// its index, or -1
    public int indexOf(String key) {
        for (int i = 0; i < steps.size(); i++) {
            if (steps.get(i).key.equals(key)) {
                return i;
            }
        }
        return -1;
    }
}
