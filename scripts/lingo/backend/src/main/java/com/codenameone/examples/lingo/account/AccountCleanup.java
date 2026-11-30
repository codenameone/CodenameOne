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
package com.codenameone.examples.lingo.account;

import com.codename1.backend.annotations.Component;
import com.codenameone.examples.lingo.repository.EnrollmentRepository;
import com.codenameone.examples.lingo.repository.LessonResultRepository;
import com.codenameone.examples.lingo.repository.XpEventRepository;
import com.codenameone.examples.lingo.repository.LearnerStatsRepository;
import com.codenameone.examples.lingo.repository.EarnedBadgeRepository;
import com.codenameone.examples.lingo.repository.SeatRepository;
import com.codenameone.examples.lingo.repository.CertificateRepository;
import com.codenameone.examples.lingo.repository.CommentRepository;
import com.codenameone.examples.lingo.repository.LiveTicketRepository;
import com.codenameone.examples.lingo.repository.PreferenceRepository;
import com.codenameone.examples.lingo.repository.PushDeviceRepository;

/// What closing an account does to the rows other parts of the server keep
/// under its name. It has no transaction of its own: [Accounts] calls it
/// inside one.
@Component
public class AccountCleanup {
    private final PreferenceRepository preferences;
    private final LiveTicketRepository tickets;
    private final PushDeviceRepository pushDevices;
    private final EnrollmentRepository enrollments;
    private final LessonResultRepository results;
    private final XpEventRepository events;
    private final LearnerStatsRepository stats;
    private final EarnedBadgeRepository badges;
    private final SeatRepository seats;
    private final CertificateRepository certificates;
    private final CommentRepository comments;

    public AccountCleanup(PreferenceRepository preferences, LiveTicketRepository tickets,
            PushDeviceRepository pushDevices, EnrollmentRepository enrollments, LessonResultRepository results, XpEventRepository events, LearnerStatsRepository stats, EarnedBadgeRepository badges, SeatRepository seats, CertificateRepository certificates, CommentRepository comments) {
        this.preferences = preferences;
        this.tickets = tickets;
        this.pushDevices = pushDevices;
        this.enrollments = enrollments;
        this.results = results;
        this.events = events;
        this.stats = stats;
        this.badges = badges;
        this.seats = seats;
        this.certificates = certificates;
        this.comments = comments;
    }

    /// Deletes what an account leaves in the tables keyed by it.
    public void removeEverythingOf(String username) {
        preferences.deleteByUsername(username);
        tickets.deleteByUsername(username);
        pushDevices.deleteByUsername(username);
        enrollments.deleteByUsername(username);
        results.deleteByUsername(username);
        events.deleteByUsername(username);
        stats.deleteByUsername(username);
        badges.deleteByUsername(username);
        seats.deleteByUsername(username);
        // A certificate names its holder, so it goes with the account: its
        // verification page then answers "not found", which is the truth.
        certificates.deleteByUsername(username);
        comments.deleteByAuthor(username);
        // Receipts stay: they are the record of money paid to a creator,
        // which a business must keep for its accounts.
    }
}
