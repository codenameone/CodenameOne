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

/// Learning: the catalogue, lessons, progress, badges and certificates.
@RestClient
public interface LearnApi {
    @GET("/api/courses")
    void courses(OnComplete<Response<List<CourseDto>>> callback);

    @GET("/api/courses/{id}")
    void course(@Path("id") String id, OnComplete<Response<CourseDetailDto>> callback);

    /// Joins a free course, or one already bought.
    @POST("/api/courses/{id}/enroll")
    void enroll(@Path("id") String id, OnComplete<Response<CourseDto>> callback);

    /// Records a finished lesson. The server works out the experience,
    /// the streak and the badges, so a modified app cannot award itself any.
    @POST("/api/lessons/{id}/attempt")
    void attempt(@Path("id") String id, @Body AttemptDto attempt,
            OnComplete<Response<ProgressDto>> callback);

    @GET("/api/me/stats")
    void stats(OnComplete<Response<StatsDto>> callback);

    @GET("/api/achievements")
    void achievements(OnComplete<Response<List<AchievementDto>>> callback);

    @GET("/api/leaderboard")
    void leaderboard(OnComplete<Response<List<LeaderEntryDto>>> callback);

    @GET("/api/certificates")
    void certificates(OnComplete<Response<List<CertificateDto>>> callback);

    @GET("/api/certificates/{id}/pdf")
    void certificatePdf(@Path("id") String id, OnComplete<Response<CertificatePdfDto>> callback);

    /// Anyone may ask, signed in or not: this is what the QR code on a
    /// certificate opens.
    @GET("/api/verify/{id}")
    void verify(@Path("id") String id, OnComplete<Response<VerificationDto>> callback);

    /// The cloud tutor, for a phone that cannot run a model and whose owner
    /// opted in. Answers `available == false` when the server has no key.
    @POST("/api/tutor/reply")
    void tutor(@Body TutorRequestDto request, OnComplete<Response<TutorReplyDto>> callback);
}
