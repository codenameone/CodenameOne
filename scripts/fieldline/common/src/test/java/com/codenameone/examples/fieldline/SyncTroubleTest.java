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

import com.codename1.io.Preferences;
import com.codename1.security.Hash;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codenameone.examples.fieldline.api.ChecklistDto;
import com.codenameone.examples.fieldline.api.JobDto;
import com.codenameone.examples.fieldline.api.StatusDto;
import com.codenameone.examples.fieldline.api.TodayDto;
import com.codenameone.examples.fieldline.field.FieldWork;
import com.codenameone.examples.fieldline.live.LiveChannel;
import com.codenameone.examples.fieldline.net.Session;

import java.util.ArrayList;
import java.util.List;

/// Two things a phone without a signal runs into: a job the dispatcher gave to
/// somebody else in the meantime, and notes that were written elsewhere too.
/// Neither is lost without a word, and both are settled on the Sync screen.
public class SyncTroubleTest extends E2e {
    private TodayDto day;
    private TodayDto today;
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
        assertTrue(ask(FieldWork::pending) > 1, "both wait to be sent");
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
        assertEqual("That job is not assigned to you any more: " + moved.title(),
                ask(() -> FieldWork.sync().getRefused().get(0).getReason()));
        assertEqual("From the tablet", ask(() -> FieldWork.sync().getConflicts().get(0).getServerValue()));
        shot("sync-trouble");

        staysWhereItIs();
        click("discard-0");
        until(() -> !has("discard-0"), 20000, "the refused edit to go");
        click("keepMine-0");
        until(() -> !has("keepMine-0"), 20000, "the conflict to go");
        until(() -> ask(() -> page().getScrollY()) <= ask(() -> Math.max(0, page().getScrollDimension().getHeight()
                - page().getHeight())), 5000, "the page not to be scrolled past its end");
        settled();
        assertEqual(since, today().clockedInAt(), "the hours stay when the job is taken back");
        assertEqual("From the phone", Actor.text(Actor.signIn(TECH2).get("/api/jobs/" + both.id()), "notes"));
        back();
        waitForForm("Today");
        // The phone has no copy to answer from, and the server says whose it is not.
        onEdt(() -> FieldWork.job(moved.id(), got -> failure = "the reassigned job is still on the phone",
                (status, message) -> refused = status));
        until(() -> refused != 0 || failure != null, 20000, "the job to be gone");
        check();
        assertEqual(403, refused);
        forgottenMeanwhile();
        leftOver();
        signOut();
        return true;
    }

    /// The copy goes while a request is on its way, and its owner is back before the
    /// answer is.
    private void forgottenMeanwhile() {
        onEdt(() -> {
            FieldWork.sync().syncNow();
            assertTrue(FieldWork.sync().isSyncing(), "a request is under way");
            FieldWork.forget(Session.owner());
            assertTrue(FieldWork.isForgetting(), "the database waits for the answer");
            assertFalse(FieldWork.hasCopy(Session.user()), "and is no copy to go on with");
            // As when the account is closed: its session ends right after.
            FieldWork.signedOut(Session.user());
            assertTrue(Preferences.get("fieldline.work.left", "").contains("\t\n"),
                    "it is deleted at the next start if the app is closed now");
            FieldWork.start();
            assertFalse(FieldWork.isLocal(), "nor is it opened again");
        });
        until(() -> !ask(FieldWork::isForgetting), 30000, "the copy to go");
        today = null;
        onEdt(() -> FieldWork.today(got -> today = got, this::failed));
        until(() -> today != null || failure != null, 30000, "a new copy");
        check();
        assertTrue(ask(FieldWork::isLocal), "it is on the phone");
        settled();
    }

    /// A copy that was to be deleted and is still here is not what an account of the
    /// same name goes on with.
    private void leftOver() {
        assertTrue(ask(() -> FieldWork.hasCopy(Session.user())), "there is a copy");
        until(() -> !ask(() -> FieldWork.sync().isSyncing()), 30000, "nothing to be on its way");
        onEdt(() -> {
            // So that it is closed at once.
            assertFalse(FieldWork.sync().isSyncing(), "nothing is on its way");
            FieldWork.stop();
            Preferences.set("fieldline.work.left", copyOf(Session.owner()) + "\t\n");
            FieldWork.start();
            assertFalse(FieldWork.isLocal(), "it starts with an empty one");
            assertEqual("", Preferences.get("fieldline.work.left", ""), "and nothing is left to delete");
        });
        today = null;
        onEdt(() -> FieldWork.today(got -> today = got, this::failed));
        until(() -> today != null || failure != null, 30000, "the day");
        check();
        settled();
    }

    /// The name of an account's copy, as FieldWork makes it.
    private static String copyOf(String owner) {
        return "fieldline-" + Hash.toHex(Hash.sha256(owner.getBytes())).substring(0, 16);
    }

    /// The page of the Sync screen.
    private Container page() {
        Container out = CN.getCurrentForm().getContentPane();
        for (Component each = findByName("syncNow"); each != null && each != out; each = each.getParent()) {
            if (each instanceof Container && each.isScrollableY()) {
                return (Container) each;
            }
        }
        return out;
    }

    /// Whoever reads what was refused is not taken back to the top by the next sync.
    private void staysWhereItIs() {
        reveal("keepMine-0");
        waitFor(500);
        final int at = ask(() -> page().getScrollY());
        assertTrue(at > 0, "the page is longer than the screen");
        final Component button = ask(() -> findByName("keepMine-0"));
        onEdt(() -> FieldWork.sync().syncNow());
        until(() -> ask(() -> findByName("keepMine-0")) != button, 20000, "the page to be filled in again");
        settled();
        waitFor(500);
        final int now = ask(() -> page().getScrollY());
        assertEqual(at, now, "it is where it was");
    }

    private List<JobDto> open(String techId) {
        final List<JobDto> out = new ArrayList<JobDto>();
        for (String id : Actor.scheduled(techId)) {
            onEdt(() -> FieldWork.job(id, out::add, this::failed));
        }
        check();
        return out;
    }

    /// Gives one of the jobs to whoever can take it.
    private static JobDto reassign(List<JobDto> open) {
        for (JobDto each : open) {
            if (Actor.giveAway(each)) {
                return each;
            }
        }
        throw new RuntimeException("Nobody can take one of the jobs");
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
