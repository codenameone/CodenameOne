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
package com.codenameone.examples.plaza.account;

import com.codename1.backend.annotations.Component;
import com.codenameone.examples.plaza.repository.LiveTicketRepository;
import com.codenameone.examples.plaza.repository.PhoneCodeRepository;
import com.codenameone.examples.plaza.repository.PreferenceRepository;
import com.codenameone.examples.plaza.repository.PushDeviceRepository;

/// Removes what a closed account leaves behind besides its sign-in and profile:
/// its settings, its pending phone code, its live-channel tickets and its push
/// devices.
@Component
public class AccountCleanup {
    private final PreferenceRepository preferences;
    private final PhoneCodeRepository codes;
    private final LiveTicketRepository tickets;
    private final PushDeviceRepository pushDevices;

    public AccountCleanup(PreferenceRepository preferences, PhoneCodeRepository codes,
            LiveTicketRepository tickets, PushDeviceRepository pushDevices) {
        this.preferences = preferences;
        this.codes = codes;
        this.tickets = tickets;
        this.pushDevices = pushDevices;
    }

    public void removeEverythingOf(String username) {
        preferences.deleteByUsername(username);
        codes.deleteByUsername(username);
        tickets.deleteByUsername(username);
        pushDevices.deleteByUsername(username);
    }
}
