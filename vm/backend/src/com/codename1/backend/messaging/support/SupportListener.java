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
package com.codename1.backend.messaging.support;

/// Hears what happens to conversations, for whatever else your product keeps
/// in step with the desk: a CRM record, a Slack alert, an SLA clock, your own
/// analytics. Add one with `SupportService.addListener`.
///
/// Messages go to the [SupportNotifier]; this hears the conversation's life.
/// Listeners run on the thread that made the change, after the desk has
/// applied it: return quickly, and hand slow work to an executor. An
/// exception a listener throws is logged and does not undo the change.
///
/// ```java
/// support.addListener((event, c, detail) -> {
///     if (event == SupportListener.Event.RATED) {
///         crm.recordRating(c.getEmail(), c.getRating(), c.getRatingComment());
///     }
/// });
/// ```
public interface SupportListener {
    /// What happened.
    enum Event {
        /// A conversation started; `detail` is its channel.
        STARTED,
        /// The visitor is waiting for a person; `detail` is the reason.
        HANDED_OFF,
        /// The conversation was assigned; `detail` is the agent, or null when
        /// it was unassigned.
        ASSIGNED,
        /// The conversation was resolved.
        CLOSED,
        /// A resolved conversation was reopened.
        REOPENED,
        /// The visitor rated the conversation; `detail` is the stars, one to five.
        RATED,
        /// A signed-in visitor's account was tied to the conversation;
        /// `detail` is the account id.
        SIGNED_IN
    }

    /// Called after `event` happened to `conversation`.
    void onEvent(Event event, SupportConversation conversation, String detail);
}
