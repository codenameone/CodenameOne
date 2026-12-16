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
package com.codename1.io.webauthn;

import com.codename1.junit.UITestBase;
import com.codename1.util.AsyncResource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// `WebAuthnClient.getConditional` against a fake provider: completion, cancellation reaching the
/// provider, a new request replacing the pending one, and the fallback where no provider has it.
public class WebAuthnConditionalTest extends UITestBase {

    private static final String OPTIONS = "{\"challenge\":\"Y2g\",\"rpId\":\"example.com\"}";
    private static final String RESPONSE = "{\"id\":\"abc\",\"rawId\":\"abc\",\"type\":\"public-key\","
            + "\"response\":{\"clientDataJSON\":\"e30\",\"authenticatorData\":\"AA\",\"signature\":\"AA\"}}";

    /// Blocks in getPasskeyConditional until answered or cancelled, as a platform does.
    static final class FakeProvider implements WebAuthnConditionalNative {
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger cancels = new AtomicInteger();
        final CountDownLatch started = new CountDownLatch(1);
        final java.util.List<Integer> startedIds = new java.util.concurrent.CopyOnWriteArrayList<Integer>();
        final java.util.List<Integer> cancelledIds = new java.util.concurrent.CopyOnWriteArrayList<Integer>();
        volatile String answer;
        boolean conditional = true;

        @Override public boolean isSupported() { return true; }
        @Override public String createPasskey(String json) { return null; }
        @Override public String getPasskey(String json) { return null; }
        @Override public boolean isConditionalSupported() { return conditional; }

        @Override
        public String getPasskeyConditional(int id, String json) throws WebAuthnException {
            startedIds.add(id);
            started.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return answer;
        }

        @Override
        public void cancelConditional(int id) {
            cancelledIds.add(id);
            cancels.incrementAndGet();
            release.countDown();
        }
    }

    @AfterEach
    public void clearProvider() {
        WebAuthnClient.setProvider(null);
    }

    private static PublicKeyCredentialRequestOptions options() {
        return PublicKeyCredentialRequestOptions.fromJson(OPTIONS);
    }

    @Test
    public void completesWithTheChosenPasskey() throws Exception {
        FakeProvider p = new FakeProvider();
        WebAuthnClient.setProvider(p);
        assertTrue(WebAuthnClient.isConditionalSupported());
        AsyncResource<PublicKeyCredential> r = WebAuthnClient.getInstance().getConditional(options());
        assertTrue(p.started.await(5, TimeUnit.SECONDS));
        p.answer = RESPONSE;
        p.release.countDown();
        PublicKeyCredential c = r.get(5000);
        assertEquals("abc", c.getId());
    }

    @Test
    public void aCancelThatWinsDropsALateCredential() throws Exception {
        FakeProvider p = new FakeProvider();
        p.answer = RESPONSE;
        WebAuthnClient.setProvider(p);
        final AtomicInteger successes = new AtomicInteger();
        AsyncResource<PublicKeyCredential> r = WebAuthnClient.getInstance().getConditional(options());
        r.ready(new com.codename1.util.SuccessCallback<PublicKeyCredential>() {
            @Override
            public void onSucess(PublicKeyCredential value) {
                successes.incrementAndGet();
            }
        });
        assertTrue(p.started.await(5, TimeUnit.SECONDS));
        // the provider answers a credential as the form closes and cancels the request
        assertTrue(r.cancel(false));
        Thread.sleep(200);
        assertTrue(r.isCancelled());
        assertEquals(0, successes.get());
    }

    @Test
    public void cancelReachesTheProvider() throws Exception {
        FakeProvider p = new FakeProvider();
        WebAuthnClient.setProvider(p);
        AsyncResource<PublicKeyCredential> r = WebAuthnClient.getInstance().getConditional(options());
        assertTrue(p.started.await(5, TimeUnit.SECONDS));
        assertTrue(r.cancel(false));
        assertEquals(1, p.cancels.get());
        assertTrue(r.isCancelled());
    }

    @Test
    public void aNewRequestCancelsThePendingOne() throws Exception {
        FakeProvider first = new FakeProvider();
        WebAuthnClient.setProvider(first);
        AsyncResource<PublicKeyCredential> a = WebAuthnClient.getInstance().getConditional(options());
        assertTrue(first.started.await(5, TimeUnit.SECONDS));
        FakeProvider second = new FakeProvider();
        WebAuthnClient.setProvider(second);
        AsyncResource<PublicKeyCredential> b = WebAuthnClient.getInstance().getConditional(options());
        assertTrue(a.isCancelled());
        assertEquals(1, first.cancels.get());
        assertFalse(b.isDone());
        b.cancel(false);
    }

    @Test
    public void aCancellationNamesOnlyItsOwnRequest() throws Exception {
        FakeProvider first = new FakeProvider();
        WebAuthnClient.setProvider(first);
        AsyncResource<PublicKeyCredential> a = WebAuthnClient.getInstance().getConditional(options());
        assertTrue(first.started.await(5, TimeUnit.SECONDS));
        FakeProvider second = new FakeProvider();
        WebAuthnClient.setProvider(second);
        AsyncResource<PublicKeyCredential> b = WebAuthnClient.getInstance().getConditional(options());
        assertTrue(second.started.await(5, TimeUnit.SECONDS));
        assertTrue(a.isCancelled());
        // a's cancellation names a's id, so a provider holding b never ends b because of it
        assertEquals(first.startedIds, first.cancelledIds);
        assertTrue(second.cancelledIds.isEmpty());
        assertTrue(second.startedIds.get(0) > first.startedIds.get(0));
        assertFalse(b.isDone());
        b.cancel(false);
        assertEquals(second.startedIds, second.cancelledIds);
    }

    @Test
    public void aModalGetEndsThePendingConditionalRequest() throws Exception {
        FakeProvider p = new FakeProvider();
        WebAuthnClient.setProvider(p);
        AsyncResource<PublicKeyCredential> r = WebAuthnClient.getInstance().getConditional(options());
        assertTrue(p.started.await(5, TimeUnit.SECONDS));
        WebAuthnClient.getInstance().get(options());
        assertTrue(r.isCancelled());
        assertEquals(1, p.cancels.get());
    }

    @Test
    public void unsupportedProviderFailsWithNotImplemented() {
        FakeProvider p = new FakeProvider();
        p.conditional = false;
        WebAuthnClient.setProvider(p);
        assertFalse(WebAuthnClient.isConditionalSupported());
        AsyncResource<PublicKeyCredential> r = WebAuthnClient.getInstance().getConditional(options());
        assertTrue(r.isDone());
        final Throwable[] err = new Throwable[1];
        r.except(t -> err[0] = t);
        assertTrue(err[0] instanceof WebAuthnException, String.valueOf(err[0]));
        assertEquals(WebAuthnException.NOT_IMPLEMENTED, ((WebAuthnException) err[0]).getError());
    }
}
