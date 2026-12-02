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
package com.codenameone.examples.lingo.studio;

import com.codename1.appkit.server.Caller;
import com.codename1.backend.annotations.Component;
import com.codenameone.examples.lingo.api.CourseDraftDto;
import com.codenameone.examples.lingo.api.CourseDto;
import com.codenameone.examples.lingo.api.LessonDraftDto;
import com.codenameone.examples.lingo.api.LessonDto;
import com.codenameone.examples.lingo.api.LiveDraftDto;
import com.codenameone.examples.lingo.api.LiveSessionDto;
import com.codenameone.examples.lingo.api.StudioApiServer;
import com.codenameone.examples.lingo.api.StudioDto;
import com.codenameone.examples.lingo.api.UploadDto;
import com.codenameone.examples.lingo.api.UploadedDto;

/// [com.codenameone.examples.lingo.api.StudioApi], served. The security
/// configuration lets only creators reach it.
@Component
public class StudioEndpoint implements StudioApiServer {
    private final Studio studio;

    public StudioEndpoint(Studio studio) {
        this.studio = studio;
    }

    @Override
    public StudioDto studio() throws Exception {
        return studio.studio(Caller.name());
    }

    @Override
    public CourseDto createCourse(CourseDraftDto draft) throws Exception {
        return studio.createCourse(Caller.name(), draft);
    }

    @Override
    public LessonDto addLesson(String id, LessonDraftDto draft) throws Exception {
        return studio.addLesson(Caller.name(), id, draft);
    }

    @Override
    public CourseDto publish(String id) throws Exception {
        return studio.publish(Caller.name(), id);
    }

    @Override
    public UploadedDto upload(UploadDto upload) throws Exception {
        return studio.upload(Caller.name(), upload);
    }

    @Override
    public LiveSessionDto schedule(LiveDraftDto draft) throws Exception {
        return studio.schedule(Caller.name(), draft);
    }

    @Override
    public LiveSessionDto start(String id) throws Exception {
        return studio.start(Caller.name(), id);
    }

    @Override
    public LiveSessionDto end(String id) throws Exception {
        return studio.end(Caller.name(), id);
    }
}
