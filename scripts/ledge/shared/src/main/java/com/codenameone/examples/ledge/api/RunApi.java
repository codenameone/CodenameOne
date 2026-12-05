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
package com.codenameone.examples.ledge.api;

import com.codename1.annotations.rest.Body;
import com.codename1.annotations.rest.GET;
import com.codename1.annotations.rest.POST;
import com.codename1.annotations.rest.Query;
import com.codename1.annotations.rest.RestClient;
import com.codename1.io.rest.Response;
import com.codename1.util.OnComplete;
import java.util.List;

/// Runs and the boards: a ticket before a run, the result after it, the leaderboards and the
/// daily challenge. `period` is ALL, WEEK, TODAY or FRIENDS.
@RestClient
public interface RunApi {
    @POST("/api/runs/start")
    void start(@Body StartRunDto request, OnComplete<Response<RunTicketDto>> callback);

    @POST("/api/runs")
    void submit(@Body RunDto run, OnComplete<Response<RunResultDto>> callback);

    @GET("/api/leaderboard")
    void leaderboard(@Query("level") String level, @Query("period") String period, OnComplete<Response<List<LeaderDto>>> callback);

    /// The best run on a level, or a friend's best when `username` is given, to
    /// race as a ghost.
    ///
    /// #### Parameters
    ///
    /// - `level`: the level id
    /// - `username`: a friend, or null for the level's best
    /// - `callback`: the ghost, or 404 when nobody has finished the level
    @GET("/api/ghost")
    void ghost(@Query("level") String level, @Query("username") String username, OnComplete<Response<GhostDto>> callback);

    @GET("/api/daily")
    void daily(OnComplete<Response<DailyDto>> callback);
}
