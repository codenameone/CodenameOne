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

import com.codename1.db.Database;
import com.codename1.io.Preferences;
import com.codename1.ui.util.ImageIO;
import com.codename1.util.Base64;
import com.codenameone.examples.fieldline.Actor;
import com.codenameone.examples.fieldline.E2e;
import com.codenameone.examples.fieldline.api.ChecklistDto;
import com.codenameone.examples.fieldline.api.JobDto;
import com.codenameone.examples.fieldline.api.PhotoDto;
import com.codenameone.examples.fieldline.api.PhotoUploadDto;
import com.codenameone.examples.fieldline.api.TodayDto;
import com.codenameone.examples.fieldline.api.UserDto;
import com.codenameone.examples.fieldline.net.Session;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashSet;

/// Signing out with work the server does not have: the app asks first, keeps the
/// work when told to go on, and sends it at the next sign-in. And a picture the
/// server will not take, which the technician leaves as it is.
public class UnsentWorkTest extends E2e {
    private static final String LEFT = "fieldline-left";
    private TodayDto day;
    private JobDto job;
    private String failure;

    @Override
    public int getTimeoutMillis() {
        return 300000;
    }

    @Override
    protected boolean run() throws Exception {
        if (!controlsServer()) {
            log("Nothing to stop the server with; skipped");
            return true;
        }
        signIn(TECH2, "Today");
        until(FieldWork::isLocal, 60000, "the first copy");
        until(this::isQuiet, 60000, "everything to be there");
        final UserDto who = Session.user();
        onEdt(() -> FieldWork.today(got -> day = got, this::failed));
        check();
        JobDto open = null;
        for (JobDto each : day.jobs()) {
            open = open == null && !each.signed() && !"COMPLETED".equals(each.status()) ? each : open;
        }
        assertTrue(open != null, "a job to write about");
        final JobDto mine = open;

        boolean done = false;
        try {
            server(false);
            onEdt(() -> FieldWork.saveChecklist(mine.id(), new ChecklistDto(mine.checklist(), "Written before leaving"),
                    saved -> { }, this::failed));
            final String picture = picture();
            onEdt(() -> FieldWork.addPhoto(mine.id(), new PhotoUploadDto(picture, "image/png", ""), saved -> { },
                    this::failed));
            check();
            damageThePicture(who);
            assertTrue(FieldWork.pending() > 1, "the notes and the picture wait");
            assertFalse(FieldWork.isAllSent());

            click("menu-open");
            click("menu-signOut");
            waitForForm("Unsent");
            shot("sign-out-unsent");
            click("stay");
            waitForForm("Today");
            assertTrue(Session.user() != null, "still signed in");
            click("menu-open");
            click("menu-signOut");
            waitForForm("Unsent");
            click("leaveUnsent");
            waitForForm("Welcome");
            assertTrue(FieldWork.hasCopy(who), "the work is still on the phone");
            done = true;
        } finally {
            if (!done) {
                bringBack();
            }
        }
        server(true);

        signIn(TECH2, "Today");
        until(FieldWork::isLocal, 60000, "the copy");
        until(this::isQuiet, 60000, "the work to be sent");
        assertEqual("Written before leaving",
                Actor.text(Actor.signIn(TECH2).get("/api/jobs/" + mine.id()), "notes"));

        // The picture did not arrive as it was taken, so the server refused it,
        // and signing out asks about that as well.
        assertEqual(1, FieldWork.refused());
        click("menu-open");
        click("menu-signOut");
        waitForForm("Unsent");
        click("stay");
        waitForForm("Today");
        click("openSync");
        waitForForm("Sync");
        until(() -> has("keepPicture-0"), 20000, "the refused picture");
        shot("sync-refused-picture");
        click("keepPicture-0");
        until(() -> !has("keepPicture-0"), 20000, "the picture to go from the list");
        assertTrue(FieldWork.isAllSent(), "nothing is left to say");
        onEdt(() -> FieldWork.job(mine.id(), got -> job = got, this::failed));
        check();
        assertEqual(mine.photos() + 1, job.photos(), "it is still with the job here");
        losePart(who);
        final int[] shown = {-1, 0};
        onEdt(() -> FieldWork.photos(mine.id(), new HashSet<String>(), photos -> {
            shown[0] = photos.size();
            for (PhotoDto photo : photos) {
                shown[1] += photo.data() == null ? 1 : 0;
            }
        }, this::failed));
        until(() -> shown[0] >= 0 || failure != null, 20000, "the photos");
        check();
        assertEqual(mine.photos() + 1, shown[0], "a damaged picture does not hide the others");
        assertTrue(shown[1] > 0, "and is not there itself");
        back();
        waitForForm("Today");
        signOut();
        until(() -> !FieldWork.hasCopy(who), 20000, "the copy to go with the session");
        // The app was closed before it could delete one.
        Database.openOrCreate(LEFT).close();
        onEdt(() -> {
            Preferences.set("fieldline.work.left", LEFT + "\tsomebody@fieldline.example\n");
            FieldWork.resume();
        });
        until(() -> !Database.exists(LEFT), 20000, "the copy that was left");
        assertEqual("", Preferences.get("fieldline.work.left", null), "nothing is left to do");
        return true;
    }

    private boolean isQuiet() {
        final boolean[] out = new boolean[1];
        onEdt(() -> out[0] = FieldWork.pending() == 0 && !FieldWork.sync().isSyncing()
                && FieldWork.sync().getLastSync() != null);
        return out[0];
    }

    /// The file that was given up cannot be read then.
    private void losePart(final UserDto who) {
        onEdt(() -> {
            try {
                Database database = Database.openOrCreate(FieldWork.databaseOf(who));
                try {
                    database.execute("DELETE FROM cn1_sync_part WHERE content = zeroblob(length(content))");
                } finally {
                    database.close();
                }
            } catch (IOException error) {
                failure = String.valueOf(error);
            }
        });
        check();
    }

    /// What is sent is then not what its reference says.
    private void damageThePicture(final UserDto who) {
        onEdt(() -> {
            try {
                Database database = Database.openOrCreate(FieldWork.databaseOf(who));
                try {
                    database.execute("UPDATE cn1_sync_part SET content = zeroblob(length(content)) WHERE ref IN"
                            + " (SELECT ref FROM cn1_sync_file WHERE state = 0)");
                } finally {
                    database.close();
                }
            } catch (IOException error) {
                failure = String.valueOf(error);
            }
        });
        check();
    }

    private static String picture() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.getImageIO().save(photograph(), out, ImageIO.FORMAT_PNG, 1f);
        return Base64.encodeNoNewline(out.toByteArray());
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

    private void failed(int status, String message) {
        failure = status + " " + message;
    }

    private void check() {
        assertTrue(failure == null, "unexpected: " + failure);
    }
}
