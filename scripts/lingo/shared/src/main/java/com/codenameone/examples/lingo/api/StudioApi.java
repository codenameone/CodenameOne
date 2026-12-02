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
package com.codenameone.examples.lingo.api;

import com.codename1.annotations.rest.Body;
import com.codename1.annotations.rest.GET;
import com.codename1.annotations.rest.POST;
import com.codename1.annotations.rest.Path;
import com.codename1.annotations.rest.RestClient;
import com.codename1.io.rest.Response;
import com.codename1.util.OnComplete;
import java.util.List;

/// The creator's studio: writing courses, recording lessons, hosting live
/// tutorials. Every call needs the creator role.
@RestClient
public interface StudioApi {
    @GET("/api/studio")
    void studio(OnComplete<Response<StudioDto>> callback);

    @POST("/api/studio/courses")
    void createCourse(@Body CourseDraftDto draft, OnComplete<Response<CourseDto>> callback);

    @POST("/api/studio/courses/{id}/lessons")
    void addLesson(@Path("id") String courseId, @Body LessonDraftDto draft,
            OnComplete<Response<LessonDto>> callback);

    @POST("/api/studio/courses/{id}/publish")
    void publish(@Path("id") String courseId, OnComplete<Response<CourseDto>> callback);

    @POST("/api/studio/uploads")
    void upload(@Body UploadDto upload, OnComplete<Response<UploadedDto>> callback);

    @POST("/api/studio/live")
    void schedule(@Body LiveDraftDto draft, OnComplete<Response<LiveSessionDto>> callback);

    /// Opens a session to the learners who booked it; they are told over the
    /// live channel.
    @POST("/api/studio/live/{id}/start")
    void start(@Path("id") String id, OnComplete<Response<LiveSessionDto>> callback);

    @POST("/api/studio/live/{id}/end")
    void end(@Path("id") String id, OnComplete<Response<LiveSessionDto>> callback);
}
