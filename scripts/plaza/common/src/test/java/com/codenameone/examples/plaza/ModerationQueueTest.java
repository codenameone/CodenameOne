/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.plaza;

import java.util.List;
import java.util.Map;

/// A moderator, who stays in the feed app, works through the report queue:
/// someone reports a post, the moderator finds it under Reports and hides it,
/// then puts it back.
public class ModerationQueueTest extends E2e {
    @Override
    protected boolean run() throws Exception {
        final Actor author = Actor.signIn(MEMBER);
        final Actor reporter = Actor.signIn(SECOND_MEMBER);
        Map<String, Object> network = author.get("/api/network");
        String type = postable(network);
        assertTrue(type.length() > 0, "a post type a member may write");
        String reason = firstReason(network);
        Map<String, Object> made = author.post("/api/posts", "{\"type\":\"" + type
                + "\",\"title\":\"\",\"text\":\"Please look at this one\",\"link\":\"\","
                + "\"tags\":[],\"media\":[],\"group\":\"\",\"visibility\":\"PUBLIC\","
                + "\"repostOf\":\"\"}");
        final String id = Actor.text(made, "id");
        assertTrue(id.length() > 0, "the post was made");
        reporter.post("/api/reports", "{\"targetKind\":\"post\",\"targetId\":\"" + id
                + "\",\"reason\":\"" + reason + "\"}");
        assertEqual(200, reporter.status, "the report was taken");

        signIn(MODERATOR, "Feed");
        click("menu-open");
        click("menu-reports");
        waitForForm("Reports");
        until(() -> has("report-" + id), 20000, "the reported post in the queue");
        click("report-" + id);
        waitForForm("Report");
        click("hide");
        waitForForm("Reason");
        type("reason", "Against the rules of this network");
        click("confirm");
        waitForForm("Reports");

        // It stays in the queue, hidden, with the way to put it back.
        until(() -> has("report-" + id), 20000, "the hidden post still in the queue");
        click("report-" + id);
        waitForForm("Report");
        until(() -> has("restore"), 20000, "the way to restore it");
        click("restore");
        waitForForm("Reason");
        type("reason", "It was fine after all");
        click("confirm");
        waitForForm("Reports");
        return true;
    }

    /// The id of the first post type a member may write, or empty.
    private static String postable(Map<String, Object> network) {
        Object types = network.get("postTypes");
        if (!(types instanceof List)) {
            return "";
        }
        for (Object each : (List<?>) types) {
            if (each instanceof Map) {
                Map<?, ?> type = (Map<?, ?>) each;
                if (yes(type.get("text")) && !yes(type.get("requireMedia"))
                        && !yes(type.get("staffOnly")) && type.get("id") instanceof String) {
                    return (String) type.get("id");
                }
            }
        }
        return "";
    }

    /// The JSON parser hands a boolean back as the string `true` unless asked
    /// otherwise.
    private static boolean yes(Object value) {
        return Boolean.TRUE.equals(value) || "true".equals(value);
    }

    private static String firstReason(Map<String, Object> network) {
        Object reasons = network.get("reportReasons");
        if (reasons instanceof List && !((List<?>) reasons).isEmpty()
                && ((List<?>) reasons).get(0) instanceof String) {
            return (String) ((List<?>) reasons).get(0);
        }
        return "other";
    }
}
