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
package com.codenameone.examples.lingo;

import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Form;

/// The app at work, a scene at a time: a conversation with the tutor, a
/// teacher's video lesson, a finished course's signed certificate, and a live
/// class the teacher hosts. Each scene ends in a capture, and with
/// -Dlingo.e2e.pace the run is slow enough to record.
public class ShowcaseTest extends E2e {
    @Override
    protected boolean run() throws Exception {
        // A finished course, so there is a certificate to open. The lessons
        // are done through the API, in order, as the app would send them.
        Actor learner = Actor.signIn(LEARNER);
        learner.post("/api/courses/french-essentials/enroll", "{}");
        for (int iter = 1; iter <= 4; iter++) {
            learner.post("/api/lessons/french-essentials-" + iter + "/attempt",
                    "{\"score\":92,\"seconds\":240,\"spoken\":6}");
        }

        signIn(LEARNER, "LearnHome");
        pace();

        // A conversation: the learner orders, the tutor answers in role. The
        // drills before it are done first, so it is open.
        for (int iter = 1; iter <= 3; iter++) {
            learner.post("/api/lessons/spanish-travel-" + iter + "/attempt",
                    "{\"score\":88,\"seconds\":180,\"spoken\":5}");
        }
        click("tab-courses");
        settle();
        click("course-spanish-travel");
        waitForForm("Course");
        settle();
        pace();
        // The simulator has no model of its own: the learner opts in to the
        // cloud tutor, as Settings would.
        Prefs.setCloudTutor(true);
        click("open-spanish-travel-4");
        waitForForm("ConversationLesson");
        settle();
        pace();
        say("Hola, buenas tardes. Quiero unas patatas bravas, por favor.");
        say("Y para beber, un agua con gas.");
        shot("conversation");
        click("close-lesson");
        waitForForm("Course");
        back();
        waitForForm("LearnHome");

        // A video lesson from a teacher's course.
        click("tab-courses");
        settle();
        click("course-madrid-cafe");
        waitForForm("Course");
        settle();
        pace();
        if (findByName("enroll") instanceof Button) {
            click("enroll");
        }
        click("open-madrid-cafe-1");
        waitForForm("VideoLesson");
        settle();
        pace();
        pace();
        shot("video-lesson");
        back();
        waitForForm("Course");
        back();
        waitForForm("LearnHome");

        // The certificate: signed, verified, shown as the PDF itself.
        click("tab-me");
        reveal("me-certificates");
        click("me-certificates");
        waitForForm("Certificates");
        settle();
        shot("certificates-list");
        final String[] first = new String[1];
        until(() -> (first[0] = firstNamed("certificate-")) != null, 20000, "a certificate");
        click(first[0]);
        waitForForm("Certificate");
        settle();
        pace();
        pace();
        shot("certificate");
        back();
        waitForForm("Certificates");
        back();
        waitForForm("LearnHome");
        signOut();

        // A live class: the teacher goes live and is on the stage.
        signIn(CREATOR, "StudioHome");
        pace();
        final String[] start = new String[1];
        until(() -> (start[0] = firstNamed("start-")) != null, 20000, "a class to start");
        reveal(start[0]);
        click(start[0]);
        waitForForm("LiveRoom");
        settle();
        pace();
        pace();
        shot("live-room");
        click("leave-room");
        waitForForm("StudioHome");
        final String[] end = new String[1];
        until(() -> (end[0] = firstNamed("end-")) != null, 20000, "the class to end");
        click(end[0]);
        signOut();
        return true;
    }

    /// Says a line in the conversation: typed, then sent, then the tutor's
    /// answer waited for.
    private void say(String line) {
        final int before = count();
        type("reply", line);
        click("send");
        until(() -> count() >= before + 2, 30000, "the tutor to answer");
        settle();
        pace();
    }

    private static int count() {
        Form f = CN.getCurrentForm();
        Component thread = f == null ? null : find(f, "thread", true);
        return thread instanceof Container ? ((Container) thread).getComponentCount() : 0;
    }

    private static String firstNamed(String prefix) {
        Form f = CN.getCurrentForm();
        Component c = f == null ? null : find(f, prefix, false);
        return c == null ? null : c.getName();
    }

    private static Component find(Container root, String name, boolean exact) {
        for (int iter = 0; iter < root.getComponentCount(); iter++) {
            Component c = root.getComponentAt(iter);
            String n = c.getName();
            if (n != null && (exact ? n.equals(name) : n.startsWith(name)) && c instanceof Button == !exact) {
                return c;
            }
            if (c instanceof Container) {
                Component inner = find((Container) c, name, exact);
                if (inner != null) {
                    return inner;
                }
            }
        }
        return null;
    }
}
