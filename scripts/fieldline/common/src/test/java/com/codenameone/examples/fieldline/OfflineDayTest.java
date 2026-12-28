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
import com.codename1.ui.TextArea;
import com.codename1.ui.util.ImageIO;
import com.codename1.util.Base64;
import com.codenameone.examples.fieldline.api.CheckDto;
import com.codenameone.examples.fieldline.api.ChecklistDto;
import com.codenameone.examples.fieldline.api.JobDto;
import com.codenameone.examples.fieldline.api.PhotoDto;
import com.codenameone.examples.fieldline.api.SignatureDto;
import com.codenameone.examples.fieldline.api.TodayDto;
import com.codenameone.examples.fieldline.field.FieldWork;
import com.codenameone.examples.fieldline.live.LiveChannel;
import com.codenameone.examples.fieldline.net.Session;
import com.codenameone.examples.fieldline.ui.Nav;
import com.codenameone.examples.fieldline.ui.Photos;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// A technician's whole day without a server: the app is started again in the
/// middle of it, every job is driven to, worked and finished, and once the
/// server is back it has all of it, exactly as the phone does.
public class OfflineDayTest extends E2e {
    private TodayDto day;
    private JobDto job;
    private List<PhotoDto> pictures;
    private SignatureDto seal;
    private String failure;
    private final Set<String> signed = new HashSet<String>();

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
            onEdt(() -> assertLater(FieldWork.pending() > 0, "nothing is waiting to be sent"));
            check();
            shot("today-offline-done");
            // Before the server is back: the line is gone once it has everything.
            click("openSync");
            waitForForm("Sync");
            worked = true;
        } finally {
            if (!worked) {
                bringBack();
            }
        }
        server(true);

        click("syncNow");
        untilSent();
        onEdt(() -> {
            assertLater(FieldWork.refused() == 0, "an edit or a picture was refused");
            assertLater(FieldWork.conflicts() == 0, "something was in conflict");
        });
        check();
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
            boolean workedOn = !"COMPLETED".equals(each.status());
            if (workedOn) {
                assertEqual(notes(each), here.notes(), each.id() + " as typed");
            }
            assertEqual(here.actualStart(), number(there, "actualStart"), each.id() + " started");
            assertEqual(here.actualEnd(), number(there, "actualEnd"), each.id() + " ended");
            assertEqual(here.photos(), (int) number(there, "photos"), each.id() + " photos");
            assertEqual(here.checklist().size(), ((List<?>) there.get("checklist")).size());
            for (Object line : (List<?>) there.get("checklist")) {
                Map<?, ?> answer = (Map<?, ?>) line;
                int index = ((Number) answer.get("index")).intValue();
                assertEqual(here.checklist().get(index).result(), answer.get("result"));
                assertEqual(here.checklist().get(index).note(), answer.get("note"));
                if (workedOn) {
                    assertEqual(answer(index), answer.get("result"), each.id() + " as tapped");
                }
            }
            photos(tech, each.id(), here.photos());
            if (signed.contains(each.id())) {
                assertTrue(here.signed(), each.id() + " is signed on the phone");
                Map<String, Object> signature = tech.get("/api/jobs/" + each.id() + "/signature");
                assertEqual(String.valueOf(true), String.valueOf(signature.get("verified")),
                        each.id() + " still hashes to what was signed");
                assertTrue(Actor.text(signature, "png").length() > 100, "the signature arrived");
            }
        }
        // The clock ran without a server too.
        Map<String, Object> theirs = tech.get("/api/my/day");
        assertTrue(today().clockedInAt() > 0, "driving off clocks in");
        assertEqual(today().clockedInAt(), number(theirs, "clockedInAt"), "clocked in");
        hours(before);
        signOut();
        return true;
    }

    /// The pictures themselves, which go their own way to the server.
    private void photos(Actor tech, final String id, int count) {
        pictures = null;
        onEdt(() -> FieldWork.photos(id, new HashSet<String>(), got -> pictures = got, this::failed));
        until(() -> pictures != null || failure != null, 20000, "the photos of " + id);
        check();
        List<?> there = (List<?>) tech.get("/api/jobs/" + id + "/photos").get("root");
        assertEqual(count, pictures.size(), id + " photos on the phone");
        assertEqual(count, there == null ? 0 : there.size(), id + " photos on the server");
        for (PhotoDto picture : pictures) {
            boolean found = false;
            for (Object each : there) {
                Map<?, ?> other = (Map<?, ?>) each;
                if (picture.id().equals(other.get("id"))) {
                    found = true;
                    assertTrue(picture.data() != null && picture.data().length() > 100, id + " has its picture here");
                    assertEqual(picture.data(), other.get("data"), id + " has the same picture there");
                }
            }
            assertTrue(found, id + " has the photo on the server");
        }
    }

    /// The drive to each job and the work on it, in the office's timesheet.
    private void hours(TodayDto before) {
        Object rows = Actor.signIn(ADMIN).get("/api/admin/timesheets?week=0").get("rows");
        List<?> entries = null;
        for (Object row : (List<?>) rows) {
            if (before.me().id().equals(((Map<?, ?>) row).get("techId"))) {
                entries = (List<?>) ((Map<?, ?>) row).get("entries");
            }
        }
        assertTrue(entries != null, "the technician has a timesheet");
        for (JobDto each : before.jobs()) {
            boolean drove = "SCHEDULED".equals(each.status());
            if (drove) {
                span(entries, "TRAVEL", each.id());
            }
            if (drove || "EN_ROUTE".equals(each.status())) {
                span(entries, "JOB", each.id());
            }
        }
    }

    private void span(List<?> entries, String kind, String id) {
        int found = 0;
        for (Object each : entries) {
            Map<?, ?> entry = (Map<?, ?>) each;
            if (kind.equals(entry.get("kind")) && id.equals(entry.get("jobId"))) {
                found++;
                assertTrue(((Number) entry.get("end")).longValue() >= ((Number) entry.get("start")).longValue(),
                        id + " " + kind + " has ended");
            }
        }
        assertEqual(1, found, id + " " + kind + " is on the timesheet once");
    }

    /// What is typed into a job's notes.
    private static String notes(JobDto job) {
        return "Done without a signal: " + job.title();
    }

    /// What is tapped on a line of a checklist.
    private static String answer(int line) {
        return line == 1 ? "FAIL" : "PASS";
    }

    /// For the event thread, where an exception would leave the test waiting:
    /// [#check] throws it.
    private void assertLater(boolean holds, String message) {
        if (!holds && failure == null) {
            failure = message;
        }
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
        day = null;
        onEdt(() -> FieldWork.today(got -> day = got, this::failed));
        until(() -> day != null || failure != null, 20000, "the day");
        check();
        return day;
    }

    private JobDto job(final String id) {
        job = null;
        onEdt(() -> FieldWork.job(id, got -> job = got, this::failed));
        until(() -> job != null || failure != null, 20000, id);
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
            final String result = answer(iter);
            click("check-" + iter + "-" + result);
            until(() -> result.equals(job(id).checklist().get(line).result()), 20000, "the answer");
        }
        type("notes", notes(start));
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
            onEdt(() -> FieldWork.saveChecklist(id, new ChecklistDto(answers, notes(start)), saved -> { },
                    this::failed));
            until(() -> has("getSignature") && findByName("getSignature").isEnabled(), 20000, "the customer's turn");
            click("getSignature");
            waitForForm("SignOff");
            back();
            waitForForm("Job");
            seal = null;
            onEdt(() -> FieldWork.sign(id, new SignatureDto(id, "Chris Customer", png, 0, 45.5, -122.6, "",
                    false), sealed -> seal = sealed, this::failed));
            until(() -> seal != null || failure != null, 20000, "the signature");
            check();
            assertTrue(seal.verified(), "sealed");
            signed.add(id);
            back();
            waitForForm("Today");
            click("job-" + id);
            waitForForm("Job");
            until(() -> findByName("signed") != null, 20000, "the signature on the screen");
            assertFalse(((TextArea) findByName("notes")).isEditable(), "nothing is added to a signed record");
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
