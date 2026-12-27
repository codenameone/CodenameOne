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
package com.codename1.push;

import com.codename1.ui.Display;

/// Encapsulates the content of a Push message.  Use this class inside the `PushCallback#push(java.lang.String)`
/// method to retrieve details of the push, including title, body, image URL, category, type, and metadata if available.
public final class PushContent {
    private static final String PROP_PREFIX = "com.codename1.push.prop.";

    private final String title;
    private final String body;
    private final String imageUrl;
    private final String category;
    private final String metaData;
    private final String actionId;
    private final String actionTitle;
    private final String textResponse;
    private final boolean opened;
    private int type;

    private PushContent() {
        title = p("title", null);
        body = p("body", null);
        imageUrl = p("imageUrl", null);
        category = p("category", null);
        metaData = p("metaData", null);
        actionId = p("actionId", null);
        actionTitle = p("actionTitle", null);
        textResponse = p("textResponse", null);
        opened = "true".equals(p("opened", null));
        String typeVal = p("type", null);
        if (typeVal != null) {
            try {
                type = Integer.parseInt(typeVal);
            } catch (NumberFormatException err) {
                type = 0;
            }
        }
    }

    private static String[] keys() {
        return new String[]{"title", "body", "imageUrl", "category", "metaData", "actionId", "actionTitle", "textResponse", "opened"};
    }

    /// Checks if there is pending push content to retrieve.
    ///
    /// #### Returns
    ///
    /// True if there is pending push content to retrieve.
    public static boolean exists() {
        return anyProperties(keys());
    }

    /// Gets the most recent push notification content if it exists.  This functions like Stack.pop()
    /// for a single-element stack.  I.e. In addition to returning the PushContent, that push content
    /// is removed from the queue.
    ///
    /// `if (PushContent.exists()) {
    /// PushContent content = PushContent.get();
    /// // content should be non-null
    /// PushContent content2 = PushContent.get();
    /// // content2 should be null
    /// PushContent.exists(); // false`
    /// }
    ///
    /// #### Returns
    ///
    /// Pending push content if it exists.
    public static PushContent get() {
        if (exists()) {
            PushContent next = new PushContent();
            clearAll(keys());
            return next;
        }
        return null;
    }


    private static String p(String propName, String defaultVal) {
        return Display.getInstance().getProperty(PROP_PREFIX + propName, defaultVal);
    }

    private static void setProperty(String propName, String value) {
        Display.getInstance().setProperty(PROP_PREFIX + propName, value);
    }

    private static void clearAll(String... propNames) {
        for (String propName : propNames) {
            setProperty(propName, null);
        }
    }

    /// Resets the push content.  After calling this, `PushContent#exists()` will return false.
    public static void reset() {
        clearAll(keys());
    }

    private static boolean anyProperties(String... propNames) {
        for (String propName : propNames) {
            if (p(propName, null) != null) {
                return true;
            }
        }
        return false;
    }

    /// Gets the title of the Push content.
    ///
    /// #### Returns
    ///
    /// the title
    public String getTitle() {
        return title;
    }

    /// Sets the title of the pending push content.
    ///
    /// #### Parameters
    ///
    /// - `title`: the title to set
    ///
    /// #### Deprecated
    ///
    /// For internal use only.
    public static void setTitle(String title) {
        setProperty("title", title);
    }

    /// Gets the body of the push content.
    ///
    /// #### Returns
    ///
    /// the body
    public String getBody() {
        return body;
    }

    /// Sets the body of pending push content.
    ///
    /// #### Parameters
    ///
    /// - `body`: the body to set
    ///
    /// #### Deprecated
    ///
    /// For internal use only
    public static void setBody(String body) {
        setProperty("body", body);
    }

    /// Gets the image URL of the push content.
    ///
    /// #### Returns
    ///
    /// the imageUrl
    public String getImageUrl() {
        return imageUrl;
    }

    /// Sets the image URL of pending push content.
    ///
    /// #### Parameters
    ///
    /// - `imageUrl`: the imageUrl to set
    ///
    /// #### Deprecated
    ///
    /// For internal use only.
    public static void setImageUrl(String imageUrl) {

        setProperty("imageUrl", imageUrl);
    }

    /// Gets category of the push content.
    ///
    /// #### Returns
    ///
    /// the category
    public String getCategory() {
        return category;
    }

    /// Sets the category of the pending push content.
    ///
    /// #### Parameters
    ///
    /// - `category`: the category to set
    ///
    /// #### Deprecated
    ///
    /// For internal use only.
    public static void setCategory(String category) {
        setProperty("category", category);
    }

    /// Gets the metadata associated with push.  This is hidden content not shown to the user.
    ///
    /// #### Returns
    ///
    /// the metaData
    public String getMetaData() {
        return metaData;
    }

    /// Sets the metadata of pending push content.
    ///
    /// #### Parameters
    ///
    /// - `metaData`: the metaData to set
    ///
    /// #### Deprecated
    ///
    /// For internal use only.
    public static void setMetaData(String metaData) {
        setProperty("metaData", metaData);
    }

    /// Gets the type of the push content.
    ///
    /// #### Returns
    ///
    /// the type of the push content.
    public int getType() {
        return type;
    }

    /// Sets the type of the push content.
    ///
    /// #### Parameters
    ///
    /// - `type`: the type to set
    ///
    /// #### Deprecated
    ///
    /// For internal use only.
    public static void setType(int type) {
        setProperty("type", "" + type);
    }

    /// Whether the user opened the application by tapping this notification, as opposed to the
    /// message having simply arrived. Use it to decide whether to move to the page the message is
    /// about:
    ///
    /// ```java
    /// public void onMessage(PushMessage message) {
    ///     PushContent content = PushContent.get();
    ///     if (content != null && content.isOpened()) {
    ///         new Form(message.getTitle()).show();
    ///     }
    /// }
    /// ```
    ///
    /// A message that was opened is delivered after `start()` has returned, so a form shown in
    /// response is not replaced by the one `start()` shows. A message that already arrived is
    /// delivered again when its notification is tapped, this time as opened.
    ///
    /// Two things deliver it while `start()` is still running: a `start()` that waits inside a
    /// blocking call, such as a modal dialog, for more than 15 seconds, and
    /// `Push#setDeliveryDeferred(boolean)` with false. See `Lifecycle#onReady(boolean)`.
    ///
    /// Reported on iOS and on the Mac, and on Android for messages received through
    /// `PushClient`. Elsewhere this is false. Choosing an action button of the notification is
    /// not a tap on it: see `#getActionId()`.
    ///
    /// #### Returns
    ///
    /// true if the user tapped the notification
    public boolean isOpened() {
        return opened;
    }

    /// Marks the pending push content as opened by the user.
    ///
    /// #### Parameters
    ///
    /// - `opened`: true if the user tapped the notification
    ///
    /// #### Deprecated
    ///
    /// For internal use only.
    public static void setOpened(boolean opened) {
        setProperty("opened", opened ? "true" : null);
    }

    /// If the user selected an action on the push notification, then the ID of the selected action will be stored in the PushContent's
    /// actionId.  If the user did not tap an action, then this will be null.
    ///
    /// A push sent without `PushClient` is an exception on iOS: tapping the notification itself
    /// reports the system's own `com.apple.UNNotificationDefaultActionIdentifier` here. Use
    /// `#isOpened()` to learn of a tap.
    ///
    /// #### Returns
    ///
    /// The action ID that was selected by the user.
    ///
    /// #### See also
    ///
    /// - PushActionsProvider
    ///
    /// - PushActionCategory
    ///
    /// - PushAction
    public String getActionId() {
        return actionId;
    }

    /// Sets the action ID of the push content.  The action ID is only set if the user tapped on one of the actions
    /// in the push notification; and, if set, it will be set to the ID of the action that was selected.
    ///
    /// #### Parameters
    ///
    /// - `actionId`: The ID of the action that was selected by the user.
    ///
    /// #### Deprecated
    ///
    /// For internal use only.
    ///
    /// #### See also
    ///
    /// - PushActionsProvider
    ///
    /// - PushActionCategory
    ///
    /// - PushAction
    public static void setActionId(String actionId) {
        setProperty("actionId", actionId);
    }

    /// If the user selected an action on the notification, then the title (button label)
    /// of the selected action is available here. This applies both to push notification
    /// actions and to local notification actions. If the user did not tap an action, this
    /// is null.
    ///
    /// #### Returns
    ///
    /// The title of the action that was selected by the user, or null.
    public String getActionTitle() {
        return actionTitle;
    }

    /// Sets the action title of the notification content.
    ///
    /// #### Parameters
    ///
    /// - `actionTitle`: the title of the action that was selected
    ///
    /// #### Deprecated
    ///
    /// For internal use only.
    public static void setActionTitle(String actionTitle) {
        setProperty("actionTitle", actionTitle);
    }

    /// If the push notification action included a text field for the user to enter a response, then that response
    /// will be returned here.  For notifications that don't include a response, this will return null.
    ///
    /// #### Returns
    ///
    /// The action ID that was selected by the user.
    ///
    /// #### See also
    ///
    /// - PushActionsProvider
    ///
    /// - PushActionCategory
    ///
    /// - PushAction
    ///
    /// - PushAction#getTextInputButtonText()
    ///
    /// - PushAction#getTextInputPlaceholder()
    public String getTextResponse() {
        return textResponse;
    }

    /// Sets the text response for the notification.  Only applies to notifications where the user has entered
    /// a text response.
    ///
    /// #### Deprecated
    ///
    /// For internal use only.
    ///
    /// #### See also
    ///
    /// - PushActionsProvider
    ///
    /// - PushActionCategory
    ///
    /// - PushAction
    ///
    /// - PushAction#getTextInputButtonText()
    ///
    /// - PushAction#getTextInputPlaceholder()
    public static void setTextResponse(String textResponse) {
        setProperty("textResponse", textResponse);
    }
}
