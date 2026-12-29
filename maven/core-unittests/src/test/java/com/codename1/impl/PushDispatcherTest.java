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
package com.codename1.impl;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.push.Push;
import com.codename1.push.PushContent;
import com.codename1.ui.BlockingDisallowedException;
import com.codename1.ui.Display;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PushDispatcherTest extends UITestBase {

    private Runnable record(final List<String> log, final String name) {
        return new Runnable() {
            @Override
            public void run() {
                log.add(name);
            }
        };
    }

    @FormTest
    void deliversImmediatelyWhenNothingBlocks() {
        List<String> log = new ArrayList<String>();
        PushDispatcher.dispatch(record(log, "a"));
        assertEquals(1, log.size(), "with no blocking call in progress the push runs at once");
    }

    @FormTest
    void holdsWhileBlockingAndDeliversInOrderAfterwards() {
        List<String> log = new ArrayList<String>();
        PushDispatcher.blockingStarted();
        try {
            PushDispatcher.dispatch(record(log, "a"));
            PushDispatcher.dispatch(record(log, "b"));
            flushSerialCalls();
            assertTrue(log.isEmpty(), "held while a blocking call is in progress");
        } finally {
            PushDispatcher.blockingEnded();
        }
        assertTrue(log.isEmpty(), "delivered as a fresh EDT task, not from inside blockingEnded");
        flushSerialCalls();
        assertEquals("[a, b]", log.toString());
    }

    @FormTest
    void nestedBlockingReleasesOnlyAtTheOutermost() {
        List<String> log = new ArrayList<String>();
        PushDispatcher.blockingStarted();
        PushDispatcher.blockingStarted();
        PushDispatcher.dispatch(record(log, "a"));
        PushDispatcher.blockingEnded();
        flushSerialCalls();
        assertTrue(log.isEmpty(), "still inside the outer blocking call");
        PushDispatcher.blockingEnded();
        flushSerialCalls();
        assertEquals("[a]", log.toString());
    }

    @FormTest
    void laterPushWaitsBehindHeldOnes() {
        List<String> log = new ArrayList<String>();
        PushDispatcher.blockingStarted();
        PushDispatcher.dispatch(record(log, "a"));
        PushDispatcher.blockingEnded();
        // The drain is queued but has not run; a push arriving now must not overtake "a".
        PushDispatcher.dispatch(record(log, "b"));
        flushSerialCalls();
        assertEquals("[a, b]", log.toString());
    }

    @FormTest
    void deferralCanBeSwitchedOff() {
        List<String> log = new ArrayList<String>();
        Push.setDeliveryDeferred(false);
        try {
            assertFalse(Push.isDeliveryDeferred());
            PushDispatcher.blockingStarted();
            try {
                PushDispatcher.dispatch(record(log, "a"));
                assertEquals("[a]", log.toString(), "off, a push runs even inside a blocking call");
            } finally {
                PushDispatcher.blockingEnded();
            }
        } finally {
            Push.setDeliveryDeferred(true);
        }
        assertTrue(Push.isDeliveryDeferred());
    }

    @FormTest
    void switchingOffReleasesWhatIsHeld() {
        List<String> log = new ArrayList<String>();
        PushDispatcher.blockingStarted();
        try {
            PushDispatcher.dispatch(record(log, "a"));
            Push.setDeliveryDeferred(false);
            flushSerialCalls();
            assertEquals("[a]", log.toString());
        } finally {
            Push.setDeliveryDeferred(true);
            PushDispatcher.blockingEnded();
        }
    }

    @FormTest
    void aRealInvokeAndBlockHoldsAPushThatArrivesDuringIt() {
        final List<String> log = new ArrayList<String>();
        Display.getInstance().invokeAndBlock(new Runnable() {
            @Override
            public void run() {
                // The worker thread: dispatch marshals to the EDT, which is busy in the nested
                // loop of this very invokeAndBlock. Wait until that loop has handled it.
                PushDispatcher.dispatch(record(log, "a"));
                try {
                    Thread.sleep(200);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        assertTrue(log.isEmpty(), "not delivered inside the blocking call");
        flushSerialCalls();
        assertEquals("[a]", log.toString());
    }

    @FormTest
    void aFailingDeliveryDoesNotStrandThoseBehindIt() {
        List<String> log = new ArrayList<String>();
        PushDispatcher.blockingStarted();
        PushDispatcher.dispatch(new Runnable() {
            @Override
            public void run() {
                throw new IllegalStateException("boom");
            }
        });
        PushDispatcher.dispatch(record(log, "b"));
        PushDispatcher.blockingEnded();
        try {
            flushSerialCalls();
        } catch (RuntimeException expected) {
            // the failure reaches the EDT's handler as before
        }
        flushSerialCalls();
        assertEquals("[b]", log.toString());
    }

    @FormTest
    void theHoldLimitDeliversInsideAStuckBlockingCall() throws Exception {
        List<String> log = new ArrayList<String>();
        int saved = PushDispatcher.holdLimitMs;
        PushDispatcher.holdLimitMs = 50;
        PushDispatcher.blockingStarted();
        try {
            PushDispatcher.dispatch(record(log, "a"));
            long deadline = System.currentTimeMillis() + 3000;
            while (log.isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
                flushSerialCalls();
            }
            assertEquals("[a]", log.toString(), "a push is never held past the limit");
        } finally {
            PushDispatcher.blockingEnded();
            PushDispatcher.holdLimitMs = saved;
        }
    }

    @FormTest
    void blockingDisallowedCarriesTheReason() {
        final String reason = "no blocking in start()";
        BlockingDisallowedException ex = assertThrows(BlockingDisallowedException.class, () ->
                Display.getInstance().invokeWithoutBlocking(new Runnable() {
                    @Override
                    public void run() {
                        Display.getInstance().invokeAndBlock(new Runnable() {
                            @Override
                            public void run() {
                            }
                        });
                    }
                }, reason));
        assertEquals(reason, ex.getMessage());
        // and blocking works again afterwards, with no stale reason
        final boolean[] ran = new boolean[1];
        Display.getInstance().invokeAndBlock(new Runnable() {
            @Override
            public void run() {
                ran[0] = true;
            }
        });
        assertTrue(ran[0]);
    }

    @FormTest
    void aHeldPushKeepsItsOwnContent() {
        final List<String> log = new ArrayList<String>();
        Runnable reader = new Runnable() {
            @Override
            public void run() {
                PushContent c = PushContent.get();
                log.add((c == null ? "none" : c.getBody() + (c.isOpened() ? "*" : "")) + "/" + Display.getInstance().getProperty("pushType", null));
            }
        };
        PushDispatcher.blockingStarted();
        try {
            PushContent.setBody("first");
            PushContent.setOpened(true);
            Display.getInstance().setProperty("pushType", "1");
            PushDispatcher.dispatch(reader);
            // the port writes the globals for the next push before the first is delivered
            PushContent.reset();
            PushContent.setBody("second");
            Display.getInstance().setProperty("pushType", "2");
            PushDispatcher.dispatch(reader);
        } finally {
            PushDispatcher.blockingEnded();
        }
        flushSerialCalls();
        assertEquals("[first*/1, second/2]", log.toString());
        Display.getInstance().setProperty("pushType", null);
        PushContent.reset();
    }

    @FormTest
    void aPushArrivingDuringADeliveryWaitsForIt() {
        // flushEdt() inside a modal Dialog's show pumps serial calls before invokeAndBlock raises
        // the blocking depth, so a new push can reach dispatch at depth 0 inside a handler.
        final List<String> log = new ArrayList<String>();
        PushDispatcher.blockingStarted();
        PushDispatcher.dispatch(new Runnable() {
            @Override
            public void run() {
                PushDispatcher.dispatch(record(log, "b"));
                log.add("a");
            }
        });
        PushDispatcher.dispatch(record(log, "c"));
        PushDispatcher.blockingEnded();
        flushSerialCalls();
        assertEquals("[a, c, b]", log.toString(), "held pushes keep their order, the newcomer goes last");
    }

    @FormTest
    void aPushArrivingDuringAnImmediateDeliveryRunsAfterIt() {
        final List<String> log = new ArrayList<String>();
        PushDispatcher.dispatch(new Runnable() {
            @Override
            public void run() {
                PushDispatcher.dispatch(record(log, "b"));
                assertTrue(PushDispatcher.isDelivering());
                log.add("a");
            }
        });
        flushSerialCalls();
        assertEquals("[a, b]", log.toString());
        assertFalse(PushDispatcher.isDelivering());
    }

    @FormTest
    void aNewPushIsHeldWhileAPushHandlerBlocks() {
        final List<String> log = new ArrayList<String>();
        PushDispatcher.dispatch(new Runnable() {
            @Override
            public void run() {
                // the handler blocks (a modal Dialog) and a new push reaches the EDT meanwhile
                PushDispatcher.blockingStarted();
                try {
                    PushDispatcher.dispatch(record(log, "c"));
                    log.add("a-blocked");
                } finally {
                    PushDispatcher.blockingEnded();
                }
                log.add("a-done");
            }
        });
        flushSerialCalls();
        assertEquals("[a-blocked, a-done, c]", log.toString());
    }
}
