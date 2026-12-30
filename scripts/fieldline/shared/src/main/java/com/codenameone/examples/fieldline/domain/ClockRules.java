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
package com.codenameone.examples.fieldline.domain;

import com.codename1.annotations.Column;
import com.codename1.annotations.Entity;
import com.codename1.annotations.Id;
import com.codename1.annotations.db.Synced;

/// How the company clocks time, one row. A phone needs it to run [TimeClock]
/// without a network. The other rules the admins set are not a technician's to
/// read, so they stay on the server: a synced row is sent whole.
@Entity
@Synced
public class ClockRules {
    public static final String ID = "default";

    @Id(autoIncrement = false)
    @Column(nullable = false, type = "VARCHAR(40)")
    private String id = ID;

    @Column(nullable = false)
    private int timeRoundingMinutes = 15;

    @Column(nullable = false)
    private int autoClockOutHours = 12;

    public ClockRules() {
    }

    public ClockRules(int timeRoundingMinutes, int autoClockOutHours) {
        this.timeRoundingMinutes = timeRoundingMinutes;
        this.autoClockOutHours = autoClockOutHours;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public int getTimeRoundingMinutes() {
        return timeRoundingMinutes;
    }

    public void setTimeRoundingMinutes(int timeRoundingMinutes) {
        this.timeRoundingMinutes = timeRoundingMinutes;
    }

    public int getAutoClockOutHours() {
        return autoClockOutHours;
    }

    public void setAutoClockOutHours(int autoClockOutHours) {
        this.autoClockOutHours = autoClockOutHours;
    }
}
