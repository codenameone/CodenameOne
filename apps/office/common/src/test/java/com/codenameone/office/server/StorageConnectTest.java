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
package com.codenameone.office.server;

import com.codename1.components.SpanLabel;
import com.codename1.io.rest.Response;
import com.codename1.io.rest.TestResponses;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Dialog;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.util.OnComplete;
import com.codenameone.office.UserInput;
import com.codenameone.office.api.DocumentApi;
import com.codenameone.office.api.DocumentDto;
import com.codenameone.office.api.StorageApi;
import com.codenameone.office.api.StorageBackendDto;
import com.codenameone.office.api.StorageConnectResultDto;
import com.codenameone.office.api.StorageFieldDto;
import com.codenameone.office.api.StorageMigrationDto;
import com.codenameone.office.api.StoragePlanDto;
import com.codenameone.office.api.StorageProviderDto;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Connecting storage of one's own: the picker, the provider page, guided failures, the
/// move's progress, moving back, the account page, and a kept save through the trash.
@CodenameOneTest
public class StorageConnectTest {
    private static final long MB = 1024L * 1024L;

    @org.junit.jupiter.api.BeforeAll
    public static void theme() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
    }

    @org.junit.jupiter.api.AfterAll
    public static void restoreMode() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.restoreMode();
    }

    @AfterEach
    public void reset() {
        StorageConnect.use(null);
        StorageConnect.useScheduler(null);
    }

    private static StorageProviderDto r2() {
        return new StorageProviderDto("r2", "Cloudflare R2", "https://<account>.r2.cloudflarestorage.com", "auto",
                Arrays.asList(new StorageFieldDto("token", "API token", "secret", true, "Paste the token", "From "
                        + "the Cloudflare token page"), new StorageFieldDto("accountId", "Account ID", "text", false,
                        "", ""), new StorageFieldDto("bucket", "Bucket", "text", false, "office", "")),
                Arrays.asList("Sign in to Cloudflare.", "Create a token.", "Paste it here."),
                "https://dash.cloudflare.com/sign-up", "https://dash.cloudflare.com/?to=/:account/api-tokens",
                "10 GB free, no download fees");
    }

    private static StorageProviderDto gcs() {
        return new StorageProviderDto("gcs", "Google Cloud Storage", "", "",
                Arrays.asList(new StorageFieldDto("json", "Service account key", "textarea", true, "{...}", "JSON"),
                        new StorageFieldDto("bucket", "Bucket", "text", true, "", "")),
                Collections.singletonList("Create a key."), "", "", "");
    }

    private static StorageProviderDto b2() {
        return new StorageProviderDto("b2", "Backblaze B2", "", "", Collections.<StorageFieldDto>emptyList(),
                Collections.<String>emptyList(), "", "", "");
    }

    // a fake server: each method answers what `answers` holds for it, and calls are counted
    static final class FakeStorage {
        final Map<String, Object[]> answers = new HashMap<String, Object[]>();
        final Map<String, Integer> calls = new HashMap<String, Integer>();
        final List<Object> bodies = new ArrayList<Object>();

        void answer(String method, int code, Object body) {
            answers.put(method, new Object[]{code, body});
        }

        int count(String method) {
            Integer n = calls.get(method);
            return n == null ? 0 : n;
        }

        StorageApi api() {
            return (StorageApi) Proxy.newProxyInstance(StorageApi.class.getClassLoader(),
                    new Class<?>[]{StorageApi.class}, (proxy, m, args) -> {
                        calls.put(m.getName(), count(m.getName()) + 1);
                        if (args != null && args.length > 1) {
                            bodies.add(args[0]);
                        }
                        Object[] a = answers.get(m.getName());
                        if (a != null && args != null && args[args.length - 1] instanceof OnComplete) {
                            @SuppressWarnings("unchecked")
                            OnComplete<Response<Object>> done = (OnComplete<Response<Object>>) args[args.length - 1];
                            done.completed(TestResponses.of((Integer) a[0], a[1]));
                        }
                        return null;
                    });
        }
    }

    static Component find(Container c, String name) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (name.equals(k.getName())) {
                return k;
            }
            if (k instanceof Container) {
                Component f = find((Container) k, name);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    private static void names(Container c, String prefix, List<String> out) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            Component k = c.getComponentAt(i);
            if (k.getName() != null && k.getName().startsWith(prefix)) {
                out.add(k.getName());
            }
            if (k instanceof Container) {
                names((Container) k, prefix, out);
            }
        }
    }

    private static void click(final String name) {
        UserInput.onEdt(() -> {
            Button b = (Button) find(CN.getCurrentForm(), name);
            assertNotNull(b, name);
            b.pressed();
            b.released();
        });
        flush();
    }

    private static void flush() {
        UserInput.onEdt(() -> { });
        UserInput.onEdt(() -> { });
    }

    @Test
    public void thePickerListsR2FirstAndRecommendsIt() {
        final FakeStorage s = new FakeStorage();
        s.answer("storage", 200, new StoragePlanDto("group", "g1", "Design team", "Team", MB, 100 * MB, 0, true));
        s.answer("providers", 200, Arrays.asList(b2(), gcs(), r2()));
        StorageConnect.use(s.api());
        UserInput.onEdt(() -> StoragePage.setConnectFlow(StorageConnect::start));
        UserInput.onEdt(() -> StoragePage.upgrade("user").show());
        click("upgrade.connect");
        Form f = CN.getCurrentForm();
        assertFalse(f instanceof Dialog);
        List<String> picks = new ArrayList<String>();
        names(f, "connect.pick.", picks);
        assertEquals(Arrays.asList("connect.pick.r2", "connect.pick.b2", "connect.pick.gcs"), picks);
        assertEquals("Recommended: 10 GB free", ((SpanLabel) find(f, "connect.recommended")).getText());
        assertEquals("10 GB free, no download fees", ((SpanLabel) find(f, "connect.free.r2")).getText());
        assertNull(find(f, "connect.free.b2"), "an empty free tier shows nothing");
        Button team = (Button) find(f, "connect.owner.group");
        assertNotNull(team, "a group the person leads is offered");
        assertEquals("Connect storage for Design team", team.getText());
        UserInput.onEdt(() -> StoragePage.setConnectFlow(null));
    }

    @Test
    public void theProviderPageRendersTheFieldsWithTheirKinds() {
        final Form[] f = new Form[2];
        UserInput.onEdt(() -> {
            f[0] = StorageConnect.provider(r2(), null, false);
            f[1] = StorageConnect.provider(gcs(), null, false);
        });
        TextField token = (TextField) find(f[0], "connect.field.token");
        assertTrue((token.getConstraint() & TextArea.PASSWORD) != 0, "a secret is masked");
        assertEquals("Paste the token", token.getHint());
        assertNotNull(token.getLabelForComponent(), "a screen reader names the field");
        assertEquals("From the Cloudflare token page", ((SpanLabel) find(f[0], "connect.help.token")).getText());
        assertNotNull(find(f[0], "connect.paste.token"));
        assertEquals("Account ID (optional)", ((Label) find(f[0], "connect.field.accountId")
                .getLabelForComponent()).getText());
        assertEquals("3. Paste it here.", ((SpanLabel) find(f[0], "connect.step.3")).getText());
        assertNotNull(find(f[0], "connect.signup"));
        assertNotNull(find(f[0], "connect.keys"));
        UserInput.onEdt(() -> {
            f[0].show();
            Button show = (Button) find(f[0], "connect.show.token");
            show.pressed();
            show.released();
        });
        assertEquals(0, token.getConstraint() & TextArea.PASSWORD, "Show unmasks it");
        Component json = find(f[1], "connect.field.json");
        assertFalse(json instanceof TextField, "a JSON key is a text area");
        assertTrue(((TextArea) json).getRows() > 1);
        assertNull(find(f[1], "connect.keys"), "no key page, no button");
    }

    private static Form showProvider(FakeStorage s) {
        StorageConnect.use(s.api());
        final Form[] f = new Form[1];
        UserInput.onEdt(() -> {
            f[0] = StorageConnect.provider(r2(), null, false);
            f[0].show();
            ((TextField) find(f[0], "connect.field.token")).setText("tok");
        });
        click("connect.submit");
        return f[0];
    }

    @Test
    public void aGuidedFailureShowsItsWordsAndFocusesTheField() {
        FakeStorage s = new FakeStorage();
        s.answer("connect", 200, new StorageConnectResultDto(false, "token", "account-id-needed",
                "This token works for more than one account.", "Paste your account ID.", null));
        Form f = showProvider(s);
        assertSame(f, CN.getCurrentForm(), "the page stays, never a dialog");
        SpanLabel problem = (SpanLabel) find(f, "connect.problem");
        assertFalse(problem.isHidden());
        assertEquals("This token works for more than one account.", problem.getText());
        assertEquals("Paste your account ID.", ((SpanLabel) find(f, "connect.hint")).getText());
        assertSame(find(f, "connect.field.accountId"), f.getFocused(), "focus is on the field to fix");
        assertTrue(find(f, "connect.dashboard").isHidden());
        assertEquals("tok", ((TextField) find(f, "connect.field.token")).getText(), "what was typed stays");
    }

    @Test
    public void r2NotEnabledOffersTheCloudflareDashboard() {
        FakeStorage s = new FakeStorage();
        s.answer("connect", 200, new StorageConnectResultDto(false, "bucket", "r2-not-enabled", "R2 is off",
                "Enable R2", null));
        Form f = showProvider(s);
        assertFalse(find(f, "connect.dashboard").isHidden(), "the Cloudflare action is offered");
        assertTrue(((SpanLabel) find(f, "connect.problem")).getText().contains("payment method"));
        FakeStorage k = new FakeStorage();
        k.answer("connect", 200, new StorageConnectResultDto(false, "config", "no-server-key", "x", null, null));
        Form g = showProvider(k);
        assertTrue(((SpanLabel) find(g, "connect.problem")).getText().contains("server administrator"));
        assertTrue(find(g, "connect.dashboard").isHidden());
    }

    @Test
    public void successShowsTheMoveAndStopsPollingOnceLeft() {
        FakeStorage s = new FakeStorage();
        s.answer("connect", 200, new StorageConnectResultDto(true, "move", null, null, null,
                new StorageBackendDto("own", "r2", "Cloudflare R2", "office-ann", "abc.r2.cloudflarestorage.com")));
        s.answer("migration", 200, new StorageMigrationDto("running", 1, 4, 0, null));
        final List<Runnable> queued = new ArrayList<Runnable>();
        StorageConnect.useScheduler((page, millis, task) -> queued.add(task));
        showProvider(s);
        Form done = CN.getCurrentForm();
        assertEquals("Your files now live in Cloudflare R2, bucket office-ann, at abc.r2.cloudflarestorage.com.",
                ((SpanLabel) find(done, "connect.where")).getText());
        assertEquals("1 of 4 files moved", ((Label) find(done, "connect.migration")).getText());
        assertEquals(1, s.count("migration"));
        assertEquals(1, queued.size(), "the next look is scheduled");
        s.answer("migration", 200, new StorageMigrationDto("running", 3, 4, 0, null));
        UserInput.onEdt(queued.remove(0));
        flush();
        assertEquals("3 of 4 files moved", ((Label) find(done, "connect.migration")).getText());
        UserInput.onEdt(() -> new Form("Elsewhere").show());
        UserInput.onEdt(queued.remove(0));
        flush();
        assertEquals(2, s.count("migration"), "no request once the page was left");
        assertTrue(queued.isEmpty(), "and nothing scheduled");
        assertEquals("All your files are now in Cloudflare R2.",
                StorageConnect.progress(new StorageMigrationDto("done", 4, 4, 0, null), "Cloudflare R2"));
        // a move the server has not counted yet is starting, not "0 of 0" (seen on the phone)
        assertEquals("Getting your files ready to move...",
                StorageConnect.progress(new StorageMigrationDto("running", 0, 0, 0, null), "Cloudflare R2"));
        assertEquals("Getting your files ready to move...",
                StorageConnect.progress(new StorageMigrationDto("pending", 0, 0, 0, null), "Cloudflare R2"));
        // and moving back is titled as what it is, not "Connected" over a "Moving back" card
        Form[] back = new Form[1];
        UserInput.onEdt(() -> back[0] = StorageConnect.success(StorageConnect.HOSTED_NAME,
                new StorageBackendDto("hosted", "", "", "", "")));
        assertEquals("Moving back", back[0].getTitle());
    }

    @Test
    public void theStoragePageNamesTheBucketAndMovingBackOverQuotaGuides() {
        final StoragePlanDto plan = new StoragePlanDto("user", "free:ann", "ann@x.test", "free", MB, 100 * MB, 0,
                true);
        final StorageBackendDto own = new StorageBackendDto("own", "r2", "Cloudflare R2", "office-ann", "h");
        final Form[] f = new Form[2];
        UserInput.onEdt(() -> {
            f[0] = StoragePage.build(plan, own);
            f[1] = StoragePage.build(plan, new StorageBackendDto("hosted", "", "", "", ""));
        });
        assertEquals("Stored in your Cloudflare R2 bucket office-ann", ((SpanLabel) find(f[0], "storage.backend"))
                .getText());
        assertNotNull(find(f[0], "storage.switch"));
        assertEquals("Stored by Quantum Office", ((SpanLabel) find(f[1], "storage.backend")).getText());
        assertNull(find(f[1], "storage.disconnect"));

        FakeStorage s = new FakeStorage();
        // the refusal's body, as the generated client hands an error body over
        s.answer("disconnect", 413, "{\"error\":\"quota\",\"message\":\"Your storage is full\","
                + "\"accountKind\":\"user\",\"accountId\":\"free:ann\",\"accountName\":\"ann@x.test\","
                + "\"plan\":\"free\",\"usedBytes\":2048,\"quotaBytes\":1024,\"requestedBytes\":0,"
                + "\"canUpgrade\":true}");
        StorageConnect.use(s.api());
        UserInput.onEdt(() -> f[0].show());
        click("storage.disconnect");
        Form confirm = CN.getCurrentForm();
        assertFalse(confirm instanceof Dialog, "confirmed on a page");
        assertNotNull(find(confirm, "disconnect.text"));
        click("disconnect.confirm");
        Form guide = CN.getCurrentForm();
        assertNotNull(find(guide, "disconnect.tooBig"), "the 413 leads to guidance");
        Component numbers = find(guide, "disconnect.tooBigNumbers");
        assertNotNull(numbers, "the guidance says what the documents hold and what the plan allows");
        assertEquals("They hold 2.0 KB; the plan they go back to holds 1.0 KB.", ((SpanLabel) numbers).getText());
        assertNotNull(find(guide, "disconnect.freeUp"));
        assertNotNull(find(guide, "disconnect.getMore"));
    }

    // Done on "Connected" shows the storage page afresh. Its Back used to lead to "Connected",
    // then the form the secret key was typed into, then the picker, and at last to the storage
    // page as it was before the connect, saying the files were still with Quantum Office.
    @Test
    public void theStoragePageAfterAConnectGoesBackToWhereStorageWasOpened() {
        final StoragePlanDto free = new StoragePlanDto("user", "free:ann", "ann@x.test", "free", MB, 100 * MB, 0,
                true);
        final StoragePlanDto own = new StoragePlanDto("user", "own:ann", "ann@x.test", "Own storage", MB, -1, 0,
                true);
        // the real account page, opened from the files: Storage goes back to it, not past it
        final Form[] account = new Form[1];
        final Form[] after = new Form[1];
        UserInput.onEdt(() -> {
            new Form("Places").show();
            account[0] = AccountPage.build("ann@x.test", null, null, () -> { }, () -> { });
            account[0].show();
            StoragePage.build(free, new StorageBackendDto("hosted", "", "", "", "")).show();
            StoragePage.page("Connected", new Container()).show();
            after[0] = StoragePage.build(own, new StorageBackendDto("own", "minio", "MinIO", "office-ann", "h"));
            after[0].show();
        });
        assertNull(find(after[0], "storage.getMore"), "an unlimited bucket has no more to get");
        assertNull(find(after[0], "storage.ask"), "nor anyone to ask");
        assertNotNull(find(after[0], "storage.freeUp"));
        UserInput.onEdt(() -> after[0].getBackCommand().actionPerformed(null));
        flush();
        assertTrue(CN.getCurrentForm() == account[0], "back where Storage was opened: " //NOPMD CompareObjectsWithEquals - the form shown
                + CN.getCurrentForm().getTitle());
    }

    @Test
    public void theAccountPageIsAFormWithItsActions() {
        final int[] ran = new int[3];
        UserInput.onEdt(() -> new Form("Places").show());
        UserInput.onEdt(() -> AccountPage.build("ann@x.test", "Acme", () -> ran[0]++, () -> ran[1]++,
                () -> ran[2]++).show());
        Form f = CN.getCurrentForm();
        assertFalse(f instanceof Dialog);
        assertEquals("ann@x.test", f.getTitle());
        assertNotNull(f.getBackCommand(), "Back replaces Close");
        click("account.files");
        click("account.storage");
        click("account.signOut");
        assertArrayEquals(new int[]{1, 1, 1}, ran);
        final Form[] g = new Form[1];
        UserInput.onEdt(() -> g[0] = AccountPage.build("ann@x.test", null, null, () -> { }, () -> { }));
        assertNull(find(g[0], "account.files"), "already on the server's files: no such action");
    }

    @Test
    public void aKeptSaveGoesToTheTrashWithItsDocumentAndIsSentOnRestore() throws Exception {
        final String id = "trash-kept-" + System.nanoTime();
        final byte[] data = "the edit kept for space".getBytes("UTF-8");
        final List<String> saves = new ArrayList<String>();
        final boolean[] full = {true};
        DocumentApi api = (DocumentApi) Proxy.newProxyInstance(DocumentApi.class.getClassLoader(),
                new Class<?>[]{DocumentApi.class}, (proxy, m, args) -> {
                    if (args != null && args.length > 0 && args[args.length - 1] instanceof OnComplete) {
                        @SuppressWarnings("unchecked")
                        OnComplete<Response<Object>> done = (OnComplete<Response<Object>>) args[args.length - 1];
                        if ("save".equals(m.getName())) {
                            saves.add(id);
                            done.completed(TestResponses.of(full[0] ? 413 : 200, (Object) new DocumentDto(id,
                                    "Plan", "ann", "owner", 1L, 1L, false)));
                        } else {
                            DocumentDto d = new DocumentDto(id, "Plan", "ann", "owner", 1L, 1L, false);
                            // the list answers a list, as the server does
                            done.completed(TestResponses.of(200, "list".equals(m.getName())
                                    ? (Object) java.util.Collections.singletonList(d) : (Object) d));
                        }
                    }
                    return null;
                });
        final ServerStorageProvider p = new ServerStorageProvider(api);
        FakeStorage s = new FakeStorage();
        s.answer("storage", 200, new StoragePlanDto("user", "u", "ann", "free", 100 * MB, 100 * MB, 0, true));
        p.storageApi(s.api());
        UserInput.onEdt(() -> {
            try {
                p.save(id, "Plan", data);
            } catch (Throwable expected) {
                // refused as full: kept on the device
            }
        });
        assertTrue(p.isPendingForSpace(id));
        UserInput.onEdt(() -> {
            try {
                p.delete(id);
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
        assertFalse(p.isPendingForSpace(id), "a trashed document is not retried");
        assertTrue(p.isKeptInTrash(id), "the kept edit went to the trash with it");
        full[0] = false;
        int before = saves.size();
        UserInput.onEdt(() -> {
            try {
                p.restore(id);
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
        assertEquals(before + 1, saves.size(), "the kept edit is sent after the restore");
        assertFalse(p.isPendingForSpace(id));
        assertFalse(p.isKeptInTrash(id));
    }
}
