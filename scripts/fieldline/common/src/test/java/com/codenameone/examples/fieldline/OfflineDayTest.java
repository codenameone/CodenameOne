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
package com.codenameone.examples.fieldline;

import com.codename1.ui.Image;
import com.codename1.ui.util.ImageIO;
import com.codename1.util.Base64;
import com.codenameone.examples.fieldline.api.CheckDto;
import com.codenameone.examples.fieldline.api.ChecklistDto;
import com.codenameone.examples.fieldline.api.JobDto;
import com.codenameone.examples.fieldline.api.SignatureDto;
import com.codenameone.examples.fieldline.api.TodayDto;
import com.codenameone.examples.fieldline.field.FieldWork;
import com.codenameone.examples.fieldline.live.LiveChannel;
import com.codenameone.examples.fieldline.net.Session;
import com.codenameone.examples.fieldline.ui.Nav;
import com.codenameone.examples.fieldline.ui.Photos;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/// A technician's whole day without a server: the app is started again in the
/// middle of it, every job is driven to, worked and finished, and once the
/// server is back it has all of it, exactly as the phone does.
public class OfflineDayTest extends E2e {
    private TodayDto day;
    private JobDto job;
    private String failure;

    @Override
    public int getTimeoutMillis() {
        return 420000;
    }

    @Override
    protected boolean run() throws Exception {
        if (!controlsServer()) {
            log("Nothing to stop the server with; skipped");
            return true;
        }
        signIn(TECH, "Today");
        until(FieldWork::isLocal, 60000, "the first copy");
        untilSent();
        final TodayDto before = today();
        assertFalse(before.jobs().isEmpty(), "the technician has a day");

        boolean worked = false;
        try {
            server(false);
            // Gone from memory and started again, as by a phone that was off.
            onEdt(() -> {
                LiveChannel.stop();
                FieldWork.stop();
                Session.start(AppConfig.serverUrl());
                Nav.launch();
            });
            waitForForm("Today");
            assertEqual(TECH, Session.user().username());
            until(FieldWork::isOffline, 60000, "the app to notice");
            until(() -> findByName("openSync") != null, 20000, "the line that says so");
            shot("today-offline");

            boolean first = true;
            for (JobDto each : before.jobs()) {
                if (!"COMPLETED".equals(each.status())) {
                    work(each, first);
                    first = false;
                }
            }
            assertFalse(first, "there was work to do");
            assertTrue(FieldWork.pending() > 0, "nothing is waiting to be sent");
            shot("today-offline-done");
            worked = true;
        } finally {
            if (!worked) {
                bringBack();
            }
        }
        server(true);

        click("openSync");
        waitForForm("Sync");
        click("syncNow");
        untilSent();
        assertEqual(0, FieldWork.sync().getRefused().size(), "nothing was refused");
        assertEqual(0, FieldWork.sync().getConflicts().size(), "nothing was in conflict");
        shot("sync-done");
        back();
        waitForForm("Today");

        // Both databases, side by side.
        Actor tech = Actor.signIn(TECH);
        // The jobs of that morning, by name: with them done the app may show another day.
        for (JobDto each : before.jobs()) {
            JobDto here = job(each.id());
            Map<String, Object> there = tech.get("/api/jobs/" + each.id());
            assertEqual("COMPLETED", there.get("status"), each.id());
            assertEqual(here.notes(), there.get("notes"), each.id());
            assertEqual(here.actualStart(), number(there, "actualStart"), each.id() + " started");
            assertEqual(here.actualEnd(), number(there, "actualEnd"), each.id() + " ended");
            assertEqual(here.photos(), (int) number(there, "photos"), each.id() + " photos");
            assertEqual(here.checklist().size(), ((List<?>) there.get("checklist")).size());
            for (Object line : (List<?>) there.get("checklist")) {
                Map<?, ?> answer = (Map<?, ?>) line;
                int index = ((Number) answer.get("index")).intValue();
                assertEqual(here.checklist().get(index).result(), answer.get("result"));
                assertEqual(here.checklist().get(index).note(), answer.get("note"));
            }
            if (here.signed()) {
                Map<String, Object> signature = tech.get("/api/jobs/" + each.id() + "/signature");
                assertEqual(String.valueOf(true), String.valueOf(signature.get("verified")),
                        each.id() + " still hashes to what was signed");
                assertTrue(Actor.text(signature, "png").length() > 100, "the signature arrived");
            }
        }
        // The clock ran without a server too.
        Map<String, Object> theirs = tech.get("/api/my/day");
        assertEqual(today().clockedInAt(), number(theirs, "clockedInAt"), "clocked in");
        signOut();
        return true;
    }

    /// For the tests after this one. What went wrong here is what is reported.
    private void bringBack() {
        try {
            server(true);
        } catch (IOException error) {
            log(String.valueOf(error));
        } catch (RuntimeException error) {
            log(String.valueOf(error));
        }
    }

    private static long number(Map<String, Object> json, String key) {
        return ((Number) json.get(key)).longValue();
    }

    private void untilSent() {
        until(() -> {
            final boolean[] out = new boolean[1];
            onEdt(() -> out[0] = FieldWork.pending() == 0 && !FieldWork.sync().isSyncing()
                    && FieldWork.sync().getLastSync() != null);
            return out[0];
        }, 60000, "everything to be sent");
    }

    private TodayDto today() {
        onEdt(() -> FieldWork.today(got -> day = got, this::failed));
        check();
        return day;
    }

    private JobDto job(final String id) {
        onEdt(() -> FieldWork.job(id, got -> job = got, this::failed));
        check();
        return job;
    }

    private void failed(int status, String message) {
        failure = status + " " + message;
    }

    private void check() {
        assertTrue(failure == null, "unexpected: " + failure);
    }

    /// One job through its screen, from the drive to the last signature.
    private void work(JobDto start, boolean picture) throws IOException {
        final String id = start.id();
        click("job-" + id);
        waitForForm("Job");
        until(() -> has("jobAction"), 20000, "the job");
        if ("SCHEDULED".equals(job(id).status())) {
            click("jobAction");
            until(() -> "EN_ROUTE".equals(job(id).status()), 20000, "the drive");
        }
        if ("EN_ROUTE".equals(job(id).status())) {
            click("jobAction");
            until(() -> "ON_SITE".equals(job(id).status()), 20000, "the arrival");
        }
        for (int iter = 0; iter < start.checklist().size(); iter++) {
            final int line = iter;
            final String result = iter == 1 ? "FAIL" : "PASS";
            click("check-" + iter + "-" + result);
            until(() -> result.equals(job(id).checklist().get(line).result()), 20000, "the answer");
        }
        type("notes", "Done without a signal: " + start.title());
        if (picture) {
            onEdt(() -> Photos.useSource(camera -> photograph()));
            click("takePhoto");
            until(() -> job(id).photos() == start.photos() + 1, 20000, "the photo");
        }
        if ("INSPECTION".equals(start.kind()) || picture) {
            // The app's own pad opens a dialog to draw in; what it hands on
            // is this.
            final String png = Base64.encodeNoNewline(encode(photograph(), ImageIO.FORMAT_PNG));
            final List<CheckDto> answers = job(id).checklist();
            onEdt(() -> FieldWork.saveChecklist(id, new ChecklistDto(answers, "Done without a signal: " + start.title()), saved -> { }, this::failed));
            onEdt(() -> FieldWork.sign(id, new SignatureDto(id, "Chris Customer", png, 0, 45.5, -122.6, "",
                    false), sealed -> assertTrue(sealed.verified(), "sealed"), this::failed));
            check();
            back();
            waitForForm("Today");
            click("job-" + id);
            waitForForm("Job");
            until(() -> findByName("signed") != null, 20000, "the signature on the screen");
        }
        click("jobAction");
        waitForForm("Today");
        until(() -> "COMPLETED".equals(job(id).status()), 20000, "the end of " + id);
    }

    private static byte[] encode(Image picture, String format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.getImageIO().save(picture, out, format, 0.8f);
        return out.toByteArray();
    }
}
