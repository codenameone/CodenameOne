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

import com.codename1.ui.Button;
import com.codename1.components.SpanLabel;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codenameone.examples.plaza.feed.Network;
import com.codenameone.examples.plaza.feed.PostCache;

/// The feed, drawn from the network's settings: a member reads the latest
/// posts, opens one, reacts, answers, and writes a post of their own.
public class FeedTest extends E2e {
    /// The name of the first component on the screen that starts with `prefix`.
    private static String firstNamed(Component from, String prefix) {
        if (from.getName() != null && from.getName().startsWith(prefix)) {
            return from.getName();
        }
        if (from instanceof Container) {
            Container holder = (Container) from;
            for (int iter = 0; iter < holder.getComponentCount(); iter++) {
                String found = firstNamed(holder.getComponentAt(iter), prefix);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static boolean shows(Component from, String words) {
        String own = from instanceof SpanLabel ? ((SpanLabel) from).getText()
                : from instanceof Label ? ((Label) from).getText()
                : from instanceof TextArea ? "" : null;
        if (own != null && own.indexOf(words) >= 0) {
            return true;
        }
        if (from instanceof Container) {
            Container holder = (Container) from;
            for (int iter = 0; iter < holder.getComponentCount(); iter++) {
                if (shows(holder.getComponentAt(iter), words)) {
                    return true;
                }
            }
        }
        return false;
    }

    private String named(final String prefix) {
        final String[] found = new String[1];
        until(() -> {
            found[0] = firstNamed(Display.getInstance().getCurrent(), prefix);
            return found[0] != null;
        }, 30000, "something called " + prefix);
        return found[0];
    }

    private boolean showing(final String words) {
        final boolean[] answer = new boolean[1];
        onEdt(() -> answer[0] = shows(Display.getInstance().getCurrent(), words));
        return answer[0];
    }

    @Override
    protected boolean run() throws Exception {
        signIn(MEMBER, "Feed");
        assertTrue(Network.get() != null, "the network's settings were read");
        // Whatever the first feed is, the latest posts are always there.
        clickIfThere("feeds-latest");
        String first = named("post-");
        final String id = first.substring("post-".length());
        shot("feed-latest");

        // Open it, and react: the reader's state is what the server then says.
        click("comments-" + id);
        // A phone opens a Post screen; a tablet or desktop window shows the
        // post in the pane beside the feed and the form stays the Feed.
        until(() -> "Post".equals(Display.getInstance().getCurrent().getName()) || has("answer")
                || has("react-" + id) || has("up-" + id), 30000, "the post");
        final String kind = has("react-" + id) ? "react-" : "up-";
        until(() -> has(kind + id), 20000, "the reaction button");
        // The state is read and the button pressed in one EDT pass: the post's
        // viewer state may still be arriving, and read apart from the press it
        // could change in between and make the press look like no change.
        // Compared as the reaction itself, not as on or off: a like left from
        // before the network switched to votes is replaced by the vote, which
        // is a change although a reaction is there before and after.
        final String[] before = new String[1];
        onEdt(() -> {
            before[0] = String.valueOf(PostCache.reaction(id));
            Button button = (Button) findByName(kind + id);
            button.pressed();
            button.released();
        });
        try {
            until(() -> !before[0].equals(String.valueOf(PostCache.reaction(id))),
                    20000, "the reaction to change");
        } catch (RuntimeException timedOut) {
            throw new RuntimeException(timedOut.getMessage() + ": before=" + before[0] + " reaction="
                    + PostCache.reaction(id) + " button=" + kind + id, timedOut);
        }

        // Answer it, when the network has answers.
        if (Network.comments()) {
            String words = "Hello from the feed test " + System.currentTimeMillis();
            type("answer", words);
            click("send");
            until(() -> showing(words), 30000, "the answer to be listed");
        }
        if ("Post".equals(Display.getInstance().getCurrent().getName())) {
            back();
        }
        waitForForm("Feed");

        // Write a post of the first type the member may write.
        click("compose");
        waitForForm("Compose");
        String words = "A post from the feed test " + System.currentTimeMillis();
        if (has("publish") && findByName("text") != null) {
            type("text", words);
        } else {
            type("title", words);
        }
        click("publish");
        waitForForm("Feed");
        until(() -> showing(words), 30000, "the new post in the feed");
        return true;
    }
}
