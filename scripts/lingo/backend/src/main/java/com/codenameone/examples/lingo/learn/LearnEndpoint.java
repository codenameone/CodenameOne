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
package com.codenameone.examples.lingo.learn;

import com.codename1.appkit.server.Caller;
import com.codename1.backend.annotations.Component;
import com.codenameone.examples.lingo.api.AchievementDto;
import com.codenameone.examples.lingo.api.AttemptDto;
import com.codenameone.examples.lingo.api.CertificateDto;
import com.codenameone.examples.lingo.api.CertificatePdfDto;
import com.codenameone.examples.lingo.api.CourseDetailDto;
import com.codenameone.examples.lingo.api.CourseDto;
import com.codenameone.examples.lingo.api.LeaderEntryDto;
import com.codenameone.examples.lingo.api.LearnApiServer;
import com.codenameone.examples.lingo.api.ProgressDto;
import com.codenameone.examples.lingo.api.StatsDto;
import com.codenameone.examples.lingo.api.TutorReplyDto;
import com.codenameone.examples.lingo.api.TutorRequestDto;
import com.codenameone.examples.lingo.api.VerificationDto;
import com.codenameone.examples.lingo.cert.Certificates;
import java.util.List;

/// [com.codenameone.examples.lingo.api.LearnApi], served.
@Component
public class LearnEndpoint implements LearnApiServer {
    private final Learning learning;
    private final Certificates certificates;
    private final Tutor tutor;

    public LearnEndpoint(Learning learning, Certificates certificates, Tutor tutor) {
        this.learning = learning;
        this.certificates = certificates;
        this.tutor = tutor;
    }

    @Override
    public List<CourseDto> courses() throws Exception {
        return learning.courses(Caller.name());
    }

    @Override
    public CourseDetailDto course(String id) throws Exception {
        return learning.course(Caller.name(), id);
    }

    @Override
    public CourseDto enroll(String id) throws Exception {
        return learning.enroll(Caller.name(), id);
    }

    @Override
    public ProgressDto attempt(String id, AttemptDto attempt) throws Exception {
        return learning.attempt(Caller.name(), id, attempt);
    }

    @Override
    public StatsDto stats() throws Exception {
        return learning.stats(Caller.name());
    }

    @Override
    public List<AchievementDto> achievements() throws Exception {
        return learning.achievements(Caller.name());
    }

    @Override
    public List<LeaderEntryDto> leaderboard() throws Exception {
        return learning.leaderboard(Caller.name());
    }

    @Override
    public List<CertificateDto> certificates() throws Exception {
        return certificates.list(Caller.name());
    }

    @Override
    public CertificatePdfDto certificatePdf(String id) throws Exception {
        return certificates.pdf(Caller.name(), id);
    }

    @Override
    public VerificationDto verify(String id) throws Exception {
        return certificates.verify(id);
    }

    @Override
    public TutorReplyDto tutor(TutorRequestDto request) throws Exception {
        return tutor.reply(request);
    }
}
