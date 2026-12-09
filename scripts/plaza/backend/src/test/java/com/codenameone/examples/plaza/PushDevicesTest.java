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

import com.codename1.backend.DataSource;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codenameone.examples.plaza.account.Accounts;
import com.codenameone.examples.plaza.api.PushDeviceDto;
import com.codenameone.examples.plaza.push.PushDevices;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcResultMatchers.jsonPath;
import static com.codename1.backend.test.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/// The devices push notifications go to: how one is registered, how many an
/// account keeps, and what signing out and closing the account forget.
@BackendTest
class PushDevicesTest {
    @Autowired
    private MockMvc mvc;

    @Autowired
    private Accounts accounts;

    @Autowired
    private DataSource db;

    @Autowired
    private PushDevices pushDevices;

    private static MockRequestBuilder body(MockRequestBuilder request, String json) {
        return request.contentType("application/json").content(json);
    }

    private static String device(String provider, String token) {
        return "{\"provider\":\"" + provider + "\",\"token\":\"" + token
                + "\",\"platform\":\"and\"}";
    }

    private void register(String username, String provider, String token) throws Exception {
        mvc.perform(People.asMember(body(post("/api/account/push"), device(provider, token)),
                username)).andExpect(status().isOk());
    }

    @Test
    void aDeviceIsRegisteredInTheProvidersOwnSpelling() throws Exception {
        String member = People.member(accounts, "push-reg-member");
        mvc.perform(People.asMember(body(post("/api/account/push"),
                device("gcm", "reg-token-1")), member))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("fcm"))
                .andExpect(jsonPath("$.token").value("reg-token-1"));
        // An alias is the same device, not a second one.
        mvc.perform(People.asMember(body(post("/api/account/push"),
                device("fcm", "reg-token-1")), member)).andExpect(status().isOk());
        mvc.perform(People.asMember(body(post("/api/account/push"),
                device("pigeon", "reg-token-2")), member)).andExpect(status().isBadRequest());
        mvc.perform(People.asMember(body(post("/api/account/push"),
                device("apns", " ")), member)).andExpect(status().isBadRequest());
    }

    @Test
    void aTokenTakenFromAnotherAccountStillRespectsTheCap() throws Exception {
        String full = People.member(accounts, "push-cap-full");
        String other = People.member(accounts, "push-cap-other");
        for (int i = 0; i < 8; i++) {
            register(full, "fcm", "cap-full-" + i);
        }
        assertEquals(8L, devices(full));
        // Make one device clearly the one heard from longest ago.
        db.execute("UPDATE push_device SET updated_at = 1 WHERE token = ?",
                new Object[] {"cap-full-3"});
        register(other, "fcm", "cap-moving-phone");
        register(full, "fcm", "cap-moving-phone");
        assertEquals(8L, devices(full));
        assertEquals(0L, devices(other));
        assertEquals(0L, tokens("cap-full-3"));
        assertEquals(1L, tokens("cap-moving-phone"));
    }

    /// A registration that reaches the database after the account was closed
    /// is refused, and leaves no device behind: the profile it holds first is
    /// gone. This is the order a registration authorized just before the
    /// closure and run just after it would see.
    @Test
    void aClosedAccountRegistersNoDevice() throws Exception {
        String member = People.member(accounts, "push-gone-member");
        accounts.close(member, People.PASSWORD);
        try {
            pushDevices.register(member, new PushDeviceDto("fcm", "gone-member-phone", "and"));
            fail("a device was registered for a closed account");
        } catch (ResponseStatusException refused) {
            assertEquals(404, refused.getStatus());
        }
        assertEquals(0L, tokens("gone-member-phone"));
        assertEquals(0L, devices(member));
    }

    /// Registrations one after another for a full account each make their
    /// own room, oldest first. Taken together, the registrations wait for one
    /// another behind the account's profile row, so this is also what two of
    /// them sent at once come to.
    @Test
    void eachNewDeviceOfAFullAccountReplacesTheOldest() throws Exception {
        String full = People.member(accounts, "push-cap2-full");
        for (int i = 0; i < 8; i++) {
            pushDevices.register(full, new PushDeviceDto("fcm", "cap2-full-" + i, "and"));
        }
        db.execute("UPDATE push_device SET updated_at = 1 WHERE token = ?",
                new Object[] {"cap2-full-5"});
        db.execute("UPDATE push_device SET updated_at = 2 WHERE token = ?",
                new Object[] {"cap2-full-2"});
        pushDevices.register(full, new PushDeviceDto("fcm", "cap2-new-a", "and"));
        pushDevices.register(full, new PushDeviceDto("apns", "cap2-new-b", "ios"));
        assertEquals(8L, devices(full));
        assertEquals(0L, tokens("cap2-full-5"));
        assertEquals(0L, tokens("cap2-full-2"));
        assertEquals(1L, tokens("cap2-new-a"));
        assertEquals(1L, tokens("cap2-new-b"));
    }

    @Test
    void signingOutForgetsOnlyOnesOwnDevice() throws Exception {
        String first = People.member(accounts, "push-ams-first");
        String second = People.member(accounts, "push-ams-second");
        register(first, "fcm", "ams-shared-phone");
        register(second, "fcm", "ams-shared-phone");
        register(first, "fcm", "ams-first-tablet");
        // The phone belongs to whoever signed in on it last.
        assertEquals(1L, devices(first));
        assertEquals(1L, devices(second));
        mvc.perform(People.asMember(body(post("/api/account/push/remove"),
                device("fcm", "ams-shared-phone")), first)).andExpect(status().isOk());
        assertEquals(1L, devices(second));

        // Closing the account forgets every device it had.
        String member = People.member(accounts, "push-ams-closing");
        register(member, "apns", "ams-closing-phone");
        accounts.close(member, People.PASSWORD);
        assertEquals(0L, devices(member));
        assertEquals(1L, devices(second));
    }

    private long tokens(String token) throws Exception {
        Map row = db.queryOne("SELECT COUNT(*) AS n FROM push_device WHERE token = ?",
                new Object[] {token});
        return ((Number) row.get("n")).longValue();
    }

    private long devices(String username) throws Exception {
        Map row = db.queryOne("SELECT COUNT(*) AS n FROM push_device WHERE username = ?",
                new Object[] {username});
        return ((Number) row.get("n")).longValue();
    }
}
