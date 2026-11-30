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
package com.codename1.impl.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.backend.Config;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/// Issue 6353: cn1.scheduler.enabled=false keeps every job from running.
class SchedulerSwitchTest {
    @Test
    void disabledSchedulerRunsNothing() throws Exception {
        Properties settings = new Properties();
        settings.setProperty("cn1.scheduler.enabled", "false");
        Scheduler scheduler = new Scheduler(null);
        scheduler.configure(Config.of(settings, "test"));
        final AtomicInteger runs = new AtomicInteger();
        scheduler.fixedRate("tick", 0, 10, null, 0, null, 0, new Runnable() {
            @Override
            public void run() {
                runs.incrementAndGet();
            }
        });
        scheduler.start();
        Thread.sleep(300);
        assertEquals(0, runs.get());
        // A deliberate manual trigger still runs a held-back job.
        assertTrue(scheduler.trigger("tick"));
        for (int i = 0; i < 100 && runs.get() == 0; i++) {
            Thread.sleep(20);
        }
        scheduler.stop(1000);
        assertEquals(1, runs.get());
        assertEquals(1, scheduler.getJobs().size());
    }
}
