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

import com.codenameone.examples.fieldline.api.ChecklistDto;
import com.codenameone.examples.fieldline.api.JobDto;
import com.codenameone.examples.fieldline.api.StatusDto;
import com.codenameone.examples.fieldline.api.TodayDto;
import com.codenameone.examples.fieldline.field.FieldWork;
import com.codenameone.examples.fieldline.live.LiveChannel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// Two things a phone without a signal runs into: a job the dispatcher gave to
/// somebody else in the meantime, and notes that were written elsewhere too.
/// Neither is lost without a word, and both are settled on the Sync screen.
public class SyncTroubleTest extends E2e {
    private TodayDto day;
    private String failure;
    private int recorded;
    private int refused;

    @Override
    public int getTimeoutMillis() {
        return 240000;
    }

    @Override
    protected boolean run() throws Exception {
        signIn(TECH2, "Today");
        until(FieldWork::isLocal, 60000, "the first copy");
        settled();
        assertEqual(0L, today().clockedInAt(), "not clocked in yet");
        List<JobDto> open = open(today().me().id());
        assertTrue(open.size() > 1, "two jobs to work with");

        // Out of reach: nothing is sent, and nothing heard.
        onEdt(() -> {
            LiveChannel.stop();
            FieldWork.sync().stop();
        });
        // What the live channel had announced just before is still fetched.
        waitFor(1500);
        settled();
        JobDto moved = reassign(open);
        // The plan was made again around it, so ask who has the others now.
        Actor tablet = Actor.signIn(TECH2);
        JobDto shared = null;
        for (JobDto each : open) {
            if (shared == null && each != moved && moved.techId().equals(tablet.get("/api/jobs/" + each.id()).get("techId"))) {
                shared = each;
            }
        }
        final JobDto both = shared;
        assertTrue(both != null, "no job was left");
        tablet.put("/api/jobs/" + both.id() + "/checklist",
                "{\"checklist\":[],\"notes\":\"From the tablet\"}");
        onEdt(() -> {
            FieldWork.setStatus(moved.id(), new StatusDto("EN_ROUTE", 45.5, -122.6), done -> recorded++, this::failed);
            FieldWork.saveChecklist(both.id(), new ChecklistDto(both.checklist(), "From the phone"),
                    done -> recorded++, this::failed);
        });
        until(() -> recorded == 2 || failure != null, 5000, "both edits to be recorded");
        check();
        assertTrue(FieldWork.pending() > 1, "both wait to be sent");
        long since = today().clockedInAt();
        assertTrue(since > 0, "driving off clocks in");

        onEdt(() -> {
            FieldWork.sync().start();
            LiveChannel.start();
        });
        until(() -> has("openSync"), 30000, "the line on the day");
        click("openSync");
        waitForForm("Sync");
        until(() -> has("discard-0") && has("keepMine-0"), 30000, "both to be shown");
        assertEqual("That job is not assigned to you any more: " + moved.title(), FieldWork.sync().getRefused().get(0).getReason());
        assertEqual("From the tablet", FieldWork.sync().getConflicts().get(0).getServerValue());
        shot("sync-trouble");

        click("discard-0");
        until(() -> !has("discard-0"), 20000, "the refused edit to go");
        click("keepMine-0");
        until(() -> !has("keepMine-0"), 20000, "the conflict to go");
        settled();
        assertEqual(since, today().clockedInAt(), "the hours stay when the job is taken back");
        assertEqual("From the phone", Actor.text(Actor.signIn(TECH2).get("/api/jobs/" + both.id()), "notes"));
        back();
        waitForForm("Today");
        // The phone has no copy to answer from, and the server does not answer.
        onEdt(() -> FieldWork.job(moved.id(), got -> failure = "the reassigned job is still on the phone",
                (status, message) -> refused = status));
        until(() -> refused != 0 || failure != null, 20000, "the job to be gone");
        check();
        assertEqual(403, refused);
        signOut();
        return true;
    }

    /// The technician's jobs nobody has set off for, of any day: today may have
    /// only one left.
    private List<JobDto> open(String techId) {
        final List<JobDto> out = new ArrayList<JobDto>();
        for (Object each : (List<?>) Actor.signIn(DISPATCH).get("/api/dispatch/board?day=0&days=7").get("jobs")) {
            Map<?, ?> found = (Map<?, ?>) each;
            if (techId.equals(found.get("techId")) && "SCHEDULED".equals(found.get("status"))) {
                onEdt(() -> FieldWork.job(String.valueOf(found.get("id")), out::add, this::failed));
            }
        }
        check();
        return out;
    }

    /// Gives one of the jobs to whoever can take it.
    private JobDto reassign(List<JobDto> open) {
        Actor dispatcher = Actor.signIn(DISPATCH);
        for (JobDto each : open) {
            for (int tech = 101; tech <= 112; tech++) {
                if (each.techId().equals("t" + tech)) {
                    continue;
                }
                Map<String, Object> answer = dispatcher.post("/api/dispatch/move", "{\"jobId\":\"" + each.id()
                        + "\",\"techId\":\"t" + tech + "\",\"start\":" + each.plannedStart() + ",\"apply\":true}");
                if ("true".equals(String.valueOf(answer.get("ok")))) {
                    return each;
                }
            }
        }
        throw new RuntimeException("Nobody can take one of the jobs");
    }

    private void settled() {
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

    private void failed(int status, String message) {
        failure = status + " " + message;
    }

    private void check() {
        assertTrue(failure == null, "unexpected: " + failure);
    }
}
