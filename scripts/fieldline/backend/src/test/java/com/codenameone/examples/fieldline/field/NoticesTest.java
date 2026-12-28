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
package com.codenameone.examples.fieldline.field;

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codenameone.examples.fieldline.account.Accounts;
import com.codenameone.examples.fieldline.api.PushDeviceDto;
import com.codenameone.examples.fieldline.api.RegisterDto;
import com.codenameone.examples.fieldline.domain.ScheduleChange;
import com.codenameone.examples.fieldline.push.PushDevices;
import com.codenameone.examples.fieldline.repository.ScheduleChangeRepository;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Who is told on their phone that a run changed their day, and of how much.
@BackendTest
class NoticesTest {
    @Autowired
    private Notices notices;
    @Autowired
    private Accounts accounts;
    @Autowired
    private Crew crew;
    @Autowired
    private PushDevices devices;
    @Autowired
    private ScheduleChangeRepository changes;

    @Test
    void whoseJobsMovedIsTold() throws Exception {
        String username = accounts.register(
                new RegisterDto("notified@test.example", "a-long-password", "Noa Tified", "+15550131")).username();
        String mine = crew.of(username).getId();
        devices.register(username, new PushDeviceDto("fcm", "token-of-notified", "android"));
        change(1, mine, mine);
        change(2, "t103", mine);
        change(3, "t103", "");
        Map<String, Integer> touched = notices.touched("run-notices");
        assertEquals(2, touched.get(mine).intValue());
        assertEquals(2, touched.get("t103").intValue());
        assertEquals(2, touched.size());
        assertEquals(Collections.singleton(mine), notices.targets(touched).keySet());
    }

    private void change(int number, String from, String to) {
        ScheduleChange row = new ScheduleChange();
        row.setId("run-notices:" + number);
        row.setRunId("run-notices");
        row.setJobId("j" + number);
        row.setJobTitle("Job");
        row.setFromTech(from);
        row.setToTech(to);
        row.setReason("");
        changes.insert(row);
    }
}
