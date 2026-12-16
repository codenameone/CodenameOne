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
package com.codename1.components;

import com.codename1.ai.ChatMessage;
import java.util.Arrays;
import com.codename1.ai.ToolCall;
import com.codename1.ai.TextPart;
import com.codename1.ai.MessagePart;
import com.codename1.ai.Role;
import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * UI coverage for {@link ChatView}: the message/history bookkeeping, the
 * streaming helpers, typing indicator, and the input-event delegation to the
 * embedded {@link ChatInput}.
 */
class ChatViewTest extends UITestBase {

    @FormTest
    void aRowThatWasNeverLaidOutReportsItsWrappedHeight() {
        // A TextArea wraps to its current width and a new row has none, so a
        // plain container reports one line however long the text is. This is
        // what a list's BoxLayout asks before it gives the row any width.
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            text.append("word ");
        }
        com.codename1.ui.Container parent = new com.codename1.ui.Container(
                new com.codename1.ui.layouts.BoxLayout(com.codename1.ui.layouts.BoxLayout.Y_AXIS));
        parent.setWidth(300);
        parent.setHeight(600);
        ChatView.RowBox row = new ChatView.RowBox(new com.codename1.ui.layouts.FlowLayout());
        ChatBubble bubble = new ChatBubble(ChatMessage.user(text.toString()));
        row.add(bubble);
        parent.add(row);
        ChatView.RowBox shortRow = new ChatView.RowBox(new com.codename1.ui.layouts.FlowLayout());
        shortRow.add(new ChatBubble(ChatMessage.user("hi")));
        parent.add(shortRow);
        assertTrue(row.getPreferredH() > 3 * shortRow.getPreferredH(),
                "wrapped at the parent's width: " + row.getPreferredH() + " vs " + shortRow.getPreferredH());
    }

    @FormTest
    void aRowInAListWithNoWidthYetDoesNotRecurse() {
        // the JavaScript port asks for preferred sizes before the first
        // layout; a row asking an unsized list for its layout width made the
        // list measure the row again, without end
        ChatView.MessageList list = new ChatView.MessageList();
        list.setScrollableY(true);
        ChatView.RowBox row = new ChatView.RowBox(new com.codename1.ui.layouts.FlowLayout());
        row.add(new ChatBubble(ChatMessage.user("a message long enough to wrap somewhere")));
        list.add(row);
        assertTrue(list.getPreferredH() > 0);
    }

    @FormTest
    void historyAddedBeforeTheChatIsShownOpensAtTheNewestMessage() {
        // an app fills the chat with history and then shows it; no form to
        // scroll in yet, so the first layout scrolls to the newest message
        ChatView v = new ChatView();
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            text.append("word ");
        }
        ChatBubble last = null;
        for (int i = 0; i < 60; i++) {
            last = v.addMessage(ChatMessage.user(i % 3 == 0 ? text.toString() : "hi " + i));
        }
        last = v.addMessage(ChatMessage.assistant(text.toString()));
        com.codename1.ui.Form f = new com.codename1.ui.Form(new com.codename1.ui.layouts.BorderLayout());
        f.add(com.codename1.ui.layouts.BorderLayout.CENTER, v);
        f.show();
        f.revalidate();
        com.codename1.ui.Container list = last.getParent();
        while (list != null && !(list instanceof ChatView.MessageList)) {
            list = list.getParent();
        }
        assertNotNull(list);
        assertTrue(list.getScrollY() > 0, "scrolled at all");
        // a scrolled container's getAbsoluteY() already subtracts its own
        // scroll; its visible area starts where it is drawn
        int top = list.getAbsoluteY() + list.getScrollY();
        int bottom = last.getAbsoluteY() + last.getHeight();
        assertTrue(bottom <= top + list.getHeight() + 1,
                "the newest bubble is fully in view: " + bottom + " > " + (top + list.getHeight()));
        assertTrue(last.getAbsoluteY() >= top, "and starts in view");
    }

    @FormTest
    void aLongMessageWrapsAndIsScrolledIntoViewInOneLayout() {
        // A row measures itself at the list's width (ChatView.RowBox), so the
        // first layout wraps the text and the scroll runs after it.
        com.codename1.ui.Form f = new com.codename1.ui.Form(new com.codename1.ui.layouts.BorderLayout());
        ChatView v = new ChatView();
        f.add(com.codename1.ui.layouts.BorderLayout.CENTER, v);
        f.show();
        ChatBubble shortOne = null;
        for (int i = 0; i < 30; i++) {
            shortOne = v.addMessage(ChatMessage.user("hi " + i));
        }
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            text.append("word ");
        }
        ChatBubble longOne = v.addMessage(ChatMessage.user(text.toString()));
        assertTrue(longOne.getHeight() > 2 * shortOne.getHeight(),
                "wrapped on the first layout: " + longOne.getHeight() + " vs " + shortOne.getHeight());
        com.codename1.ui.Component body = longOne.getComponentAt(0);
        body.setShouldCalcPreferredSize(true);
        assertTrue(body.getPreferredH() <= body.getHeight(),
                "the text fits the height it was laid out in: " + body.getPreferredH() + " > " + body.getHeight());
        int first = longOne.getHeight();
        int firstBody = longOne.getComponentAt(0).getHeight();
        f.revalidate();
        assertEquals(first, longOne.getHeight(), "a second layout changes nothing");
        assertEquals(firstBody, longOne.getComponentAt(0).getHeight(), "the text keeps its height");
        com.codename1.ui.Container list = longOne.getParent();
        while (list != null && !(list instanceof ChatView.MessageList)) {
            list = list.getParent();
        }
        assertNotNull(list);
        int bottom = longOne.getAbsoluteY() + longOne.getHeight();
        assertTrue(bottom <= list.getAbsoluteY() + list.getHeight() + 1,
                "the newest bubble is fully in view: " + bottom + " > "
                        + (list.getAbsoluteY() + list.getHeight()));
    }

    @FormTest
    void streamedTextReachesTheStoredMessage() {
        // A streamed reply only ever reached the bubble: the ChatMessage stored
        // when beginAssistantStream() created it stayed empty, so anything
        // building a request from getHistory() -- LlmChatBinding included --
        // sent a blank assistant turn for every completed reply.
        ChatView v = new ChatView();
        ChatBubble bubble = v.beginAssistantStream();
        bubble.appendText("Hello");
        bubble.appendText(", world");
        List<ChatMessage> history = v.getHistory();
        assertEquals("Hello, world", history.get(history.size() - 1).getText());
        assertEquals(Role.ASSISTANT, history.get(history.size() - 1).getRole());
    }

    @FormTest
    void annotationsAreShownButStayOutOfHistory() {
        // LlmChatBinding appends "[error: ...]" to the bubble when a stream
        // fails. That is for the reader, not for the model: replaying it would
        // send a network failure back as if the assistant had written it.
        ChatView v = new ChatView();
        ChatBubble bubble = v.beginAssistantStream();
        bubble.appendText("partial answer");
        bubble.appendAnnotation("\n\n[error: connection reset]");
        List<ChatMessage> history = v.getHistory();
        assertEquals("partial answer", history.get(history.size() - 1).getText());
    }

    @FormTest
    void appendingToANonEmptyBubbleKeepsWhatItStartedWith() {
        // A bubble created from a message already shows that text, so the first
        // append must extend it rather than replace the stored message with just
        // the delta.
        ChatView v = new ChatView();
        ChatBubble bubble = v.addMessage(ChatMessage.assistant("Hello"));
        bubble.appendText(" world");
        List<ChatMessage> history = v.getHistory();
        assertEquals("Hello world", history.get(history.size() - 1).getText());
    }

    @FormTest
    void theBubblesOwnMessageTracksItsText() {
        // getMessage() and getHistory() are two ways of asking the same
        // question, so a streamed reply has to reach both.
        ChatView v = new ChatView();
        ChatBubble bubble = v.beginAssistantStream();
        bubble.appendText("Hello");
        assertEquals("Hello", bubble.getMessage().getText());
        assertEquals("Hello", v.getHistory().get(v.getHistory().size() - 1).getText());

        bubble.appendAnnotation(" [note]");
        assertEquals("Hello", bubble.getMessage().getText(),
                "an annotation is not part of the message either");
    }

    @FormTest
    void textAppendedAfterAnAnnotationDoesNotDragItIntoHistory() {
        // The annotation stays in the bubble, so deriving the conversation from
        // the rendered body folds it in on the very next delta -- excluding it
        // for exactly one append and no longer.
        ChatView v = new ChatView();
        ChatBubble bubble = v.beginAssistantStream();
        bubble.appendText("the answer so far");
        bubble.appendAnnotation(" [reconnecting]");
        bubble.appendText(" and the rest");

        List<ChatMessage> history = v.getHistory();
        assertEquals("the answer so far and the rest",
                history.get(history.size() - 1).getText());
    }

    @FormTest
    void setTextReplacesTheConversationOutright() {
        ChatView v = new ChatView();
        ChatBubble bubble = v.beginAssistantStream();
        bubble.appendText("draft");
        bubble.appendAnnotation(" [stale]");
        bubble.setText("final answer");
        bubble.appendText(" plus more");

        List<ChatMessage> history = v.getHistory();
        assertEquals("final answer plus more",
                history.get(history.size() - 1).getText());
    }

    @FormTest
    void annotationsStayOutOfHistoryWhenAppendedOffTheEdt() throws Exception {
        // The exclusion has to survive the hop to the EDT. appendText only
        // queues the update when it is called from another thread, so an
        // exclusion held in a field is already cleared by the time the queued
        // work runs -- and the error annotation lands in history after all.
        // LlmChatBinding's error callback is exactly this case.
        ChatView v = new ChatView();
        final ChatBubble bubble = v.beginAssistantStream();
        bubble.appendText("partial answer");

        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                bubble.appendAnnotation("\n\n[error: connection reset]");
            }
        });
        t.start();
        t.join();
        flushSerialCalls();

        List<ChatMessage> history = v.getHistory();
        assertEquals("partial answer", history.get(history.size() - 1).getText());
    }

    @FormTest
    void streamedTextOffTheEdtStillReachesHistory() {
        // The other half of the same dispatch: a queued conversational append
        // must still be recorded.
        ChatView v = new ChatView();
        final ChatBubble bubble = v.beginAssistantStream();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                bubble.appendText("from a worker");
            }
        });
        t.start();
        try {
            t.join();
        } catch (InterruptedException err) {
            Thread.currentThread().interrupt();
        }
        flushSerialCalls();

        List<ChatMessage> history = v.getHistory();
        assertEquals("from a worker", history.get(history.size() - 1).getText());
    }

    @FormTest
    void replacingTheTextKeepsToolCallMetadata() {
        // A message can be a single text part and still carry tool calls. The
        // following tool result refers to their ids, so losing them makes the
        // replay an incomplete sequence that a provider rejects.
        ToolCall call = new ToolCall("call-1", "get_weather", "{}");
        ChatMessage withCall = new ChatMessage(Role.ASSISTANT,
                Arrays.<MessagePart>asList(new TextPart("")),
                Arrays.asList(call), "assistant-1", null);
        ChatView v = new ChatView();
        ChatBubble bubble = v.addMessage(withCall);
        bubble.appendText("checking the weather");
        ChatMessage stored = v.getHistory().get(v.getHistory().size() - 1);
        assertEquals("checking the weather", stored.getText());
        assertEquals(1, stored.getToolCalls().size());
        assertEquals("call-1", stored.getToolCalls().get(0).getId());
        assertEquals("assistant-1", stored.getName());
    }

    @FormTest
    void appendToLastMessageAlsoUpdatesHistory() {
        ChatView v = new ChatView();
        v.beginAssistantStream();
        v.appendToLastMessage("streamed");
        List<ChatMessage> history = v.getHistory();
        assertEquals("streamed", history.get(history.size() - 1).getText());
    }

    @FormTest
    void freshViewHasEmptyHistoryAndAnInput() {
        ChatView v = new ChatView();
        assertEquals("ChatView", v.getUIID());
        assertNotNull(v.getInput());
        assertTrue(v.getHistory().isEmpty());
    }

    @FormTest
    void addMessageReturnsBubbleAndRecordsHistory() {
        ChatView v = new ChatView();
        ChatMessage m = ChatMessage.user("hi");
        ChatBubble b = v.addMessage(m);
        assertNotNull(b);
        assertEquals("hi", b.getBubbleText());
        List<ChatMessage> history = v.getHistory();
        assertEquals(1, history.size());
        assertSame(m, history.get(0));
    }

    @FormTest
    void historyViewIsUnmodifiable() {
        final ChatView v = new ChatView();
        v.addMessage(ChatMessage.user("hi"));
        assertThrows(UnsupportedOperationException.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() {
                v.getHistory().add(ChatMessage.user("nope"));
            }
        });
    }

    @FormTest
    void messagesAccumulateInOrder() {
        ChatView v = new ChatView();
        v.addMessage(ChatMessage.user("one"));
        v.addMessage(ChatMessage.assistant("two"));
        v.addMessage(ChatMessage.system("three"));
        assertEquals(3, v.getHistory().size());
        assertEquals(Role.USER, v.getHistory().get(0).getRole());
        assertEquals(Role.ASSISTANT, v.getHistory().get(1).getRole());
        assertEquals(Role.SYSTEM, v.getHistory().get(2).getRole());
    }

    @FormTest
    void beginAssistantStreamAddsEmptyAssistantBubble() {
        ChatView v = new ChatView();
        ChatBubble b = v.beginAssistantStream();
        assertNotNull(b);
        assertEquals("", b.getBubbleText());
        assertEquals(1, v.getHistory().size());
        assertEquals(Role.ASSISTANT, v.getHistory().get(0).getRole());
    }

    @FormTest
    void appendToLastMessageStreamsIntoNewestBubble() {
        ChatView v = new ChatView();
        ChatBubble b = v.beginAssistantStream();
        v.appendToLastMessage("Hel");
        v.appendToLastMessage("lo");
        flushSerialCalls();
        assertEquals("Hello", b.getBubbleText());
    }

    @FormTest
    void appendToLastMessageIsNoOpWithoutBubbles() {
        ChatView v = new ChatView();
        // No bubble has been added; this must not throw.
        v.appendToLastMessage("ignored");
        assertTrue(v.getHistory().isEmpty());
    }

    @FormTest
    void typingIndicatorVisibilityToggles() {
        ChatView v = new ChatView();
        v.setTypingIndicatorVisible(true);
        flushSerialCalls();
        // Just exercising the EDT-marshalled path; no exception means success.
        v.setTypingIndicatorVisible(false);
        flushSerialCalls();
    }

    @FormTest
    void setOnSendDelegatesToInputAndFires() {
        ChatView v = new ChatView();
        final AtomicInteger fired = new AtomicInteger();
        v.setOnSend(new ActionListener() {
            public void actionPerformed(ActionEvent evt) {
                fired.incrementAndGet();
            }
        });
        assertTrue(v.getInput().getSendButton().isVisible());
        v.getInput().setText("hello");
        v.getInput().getSendButton().pressed();
        v.getInput().getSendButton().released();
        flushSerialCalls();
        assertEquals(1, fired.get());
    }

    @FormTest
    void setOnAttachAndVoiceDelegateToInput() {
        ChatView v = new ChatView();
        v.setOnAttach(new ActionListener() {
            public void actionPerformed(ActionEvent evt) {
            }
        });
        v.setOnVoice(new ActionListener() {
            public void actionPerformed(ActionEvent evt) {
            }
        });
        assertTrue(v.getInput().getAttachButton().isVisible());
        assertTrue(v.getInput().getVoiceButton().isVisible());
    }

    @FormTest
    void customBubbleRendererIsUsed() {
        final AtomicInteger created = new AtomicInteger();
        ChatView v = new ChatView() {
            @Override
            protected ChatBubble createBubble(ChatMessage message) {
                created.incrementAndGet();
                return new ChatBubble(message);
            }
        };
        v.addMessage(ChatMessage.user("hi"));
        assertEquals(1, created.get());
    }
}
