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
package com.codenameone.examples.plaza.repository;

import com.codename1.orm.repository.CrudRepository;
import com.codename1.orm.repository.Repository;
import com.codenameone.examples.plaza.domain.ContentReport;
import java.util.List;

/// Reports waiting for a moderator, and the closed ones.
@Repository(entity = ContentReport.class, key = String.class)
public interface ContentReportRepository extends CrudRepository<ContentReport, String> {
    /// The moderation queue.
    List<ContentReport> findTop50ByStateAndIdLessThanOrderByIdDesc(String state, String before);
    long countByState(String state);
    List<ContentReport> findByPostId(String postId);
    List<ContentReport> findByTargetKindAndTargetId(String targetKind, String targetId);
    long countByTargetKindAndTargetIdAndState(String targetKind, String targetId, String state);
    int deleteByReporter(String reporter);
    int deleteByPostId(String postId);
}
