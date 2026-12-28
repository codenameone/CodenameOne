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
package com.codename1.tools.advisor;

import java.util.Collections;
import java.util.List;

/// Something an application asks the platform or the user for.
public final class Permission {
    /// How much it exposes, and what it takes to get it.
    public enum Level {
        /// The store wants a declaration, or an account feature, and may refuse it.
        RESTRICTED("the store reviews it"),
        /// The user is asked.
        PROMPT("asks the user"),
        /// Granted without a question.
        NORMAL("granted without asking"),
        /// Not one the advisor knows.
        UNKNOWN("unknown to the advisor");

        private final String label;

        Level(String label) {
            this.label = label;
        }

        /// What it means, in a few words.
        public String label() {
            return label;
        }
    }

    /// One reason it is asked for.
    public static final class Reason {
        private final String text;
        private final String where;

        Reason(String text, String where) {
            this.text = text;
            this.where = where;
        }

        /// The API that was called, or the hint that was set.
        public String text() {
            return text;
        }

        /// `path:line` of the call, or the library or file it comes from.
        public String where() {
            return where;
        }
    }

    private final Target target;
    private final String kind;
    private final String name;
    private final Level level;
    private final String detail;
    private final String danger;
    private final String advice;
    private final List<Reason> reasons;

    Permission(Target target, String kind, String name, Level level, String detail, String danger, String advice,
               List<Reason> reasons) {
        this.target = target;
        this.kind = kind;
        this.name = name;
        this.level = level;
        this.detail = detail;
        this.danger = danger;
        this.advice = advice;
        this.reasons = Collections.unmodifiableList(reasons);
    }

    /// The platform.
    public Target target() {
        return target;
    }

    /// `Permission`, `Feature`, `Prompt`, `Entitlement`, `Background mode` or `Capability`.
    public String kind() {
        return kind;
    }

    /// The platform's name for it.
    public String name() {
        return name;
    }

    /// How much it exposes.
    public Level level() {
        return level;
    }

    /// The sentence the user reads, the value, or the limits on it; may be empty.
    public String detail() {
        return detail;
    }

    /// What it lets the application do, and what the store says about it.
    public String danger() {
        return danger;
    }

    /// How to do without it; empty when every application has it.
    public String advice() {
        return advice;
    }

    /// Why it is there. Empty for what every build declares.
    public List<Reason> reasons() {
        return reasons;
    }
}
