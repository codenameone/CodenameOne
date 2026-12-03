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
package com.codenameone.examples.lingo.community;

import com.codename1.appkit.server.Text;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codename1.orm.repository.PageRequest;
import com.codenameone.examples.lingo.Ids;
import com.codenameone.examples.lingo.api.CommentDraftDto;
import com.codenameone.examples.lingo.api.CommentDto;
import com.codenameone.examples.lingo.api.LiveSessionDto;
import com.codenameone.examples.lingo.api.PurchaseDto;
import com.codenameone.examples.lingo.api.ReceiptDto;
import com.codenameone.examples.lingo.api.WalletDto;
import com.codenameone.examples.lingo.domain.Comment;
import com.codenameone.examples.lingo.domain.Course;
import com.codenameone.examples.lingo.domain.LearnerStats;
import com.codenameone.examples.lingo.domain.LiveSession;
import com.codenameone.examples.lingo.domain.Profile;
import com.codenameone.examples.lingo.domain.Receipt;
import com.codenameone.examples.lingo.domain.Seat;
import com.codenameone.examples.lingo.learn.Learning;
import com.codenameone.examples.lingo.repository.CommentRepository;
import com.codenameone.examples.lingo.repository.CourseRepository;
import com.codenameone.examples.lingo.repository.LearnerStatsRepository;
import com.codenameone.examples.lingo.repository.LiveSessionRepository;
import com.codenameone.examples.lingo.repository.ProfileRepository;
import com.codenameone.examples.lingo.repository.ReceiptRepository;
import com.codenameone.examples.lingo.repository.SeatRepository;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// The community side: questions under a course, live tutorials, and the
/// money -- courses, seats, Pro and tips -- with the creator's share of each.
///
/// Payments are simulated: every one succeeds unless its method is
/// `declined`, which is how the tests and the demo show a refusal. A real
/// deployment puts a payment provider behind [#purchase]; the rest of the
/// server only ever reads the receipts it writes.
@Component
public class Community {
    /// What a creator keeps of each sale, in percent.
    public static final int CREATOR_SHARE = 70;
    /// Lingo Pro, a month.
    public static final int PRO_CENTS = 999;
    static final long WEEK = 7L * 24 * 60 * 60 * 1000;

    private final CommentRepository comments;
    private final CourseRepository courses;
    private final LiveSessionRepository sessions;
    private final SeatRepository seats;
    private final ReceiptRepository receipts;
    private final ProfileRepository profiles;
    private final LearnerStatsRepository stats;
    private final Learning learning;

    public Community(CommentRepository comments, CourseRepository courses,
            LiveSessionRepository sessions, SeatRepository seats, ReceiptRepository receipts,
            ProfileRepository profiles, LearnerStatsRepository stats, Learning learning) {
        this.comments = comments;
        this.courses = courses;
        this.sessions = sessions;
        this.seats = seats;
        this.receipts = receipts;
        this.profiles = profiles;
        this.stats = stats;
        this.learning = learning;
    }

    // ------------------------------------------------------------------
    // Questions and answers

    /// The most comments one thread read returns.
    static final int MAX_THREAD = 500;

    @Transactional(readOnly = true)
    public List<CommentDto> comments(String courseId) {
        Course course = published(courseId);
        // The newest MAX_THREAD, still oldest first as the client shows them:
        // a busy course's whole history would grow every read without bound.
        List<Comment> newest = comments.findByCourseIdOrderByCreatedAtDesc(course.getId(),
                new PageRequest(0, MAX_THREAD));
        List<CommentDto> out = new ArrayList<CommentDto>();
        for (int i = newest.size() - 1; i >= 0; i--) {
            out.add(dto(newest.get(i), course));
        }
        return out;
    }

    @Transactional
    public CommentDto comment(String username, String courseId, CommentDraftDto draft)
            throws IOException {
        Course course = published(courseId);
        String text = Text.required(draft == null ? null : draft.text(), 2000, "A comment");
        String parent = draft.parentId() == null ? "" : draft.parentId();
        if (parent.length() > 0) {
            Comment above = comments.findById(parent);
            if (above == null || !above.getCourseId().equals(course.getId())) {
                throw new ResponseStatusException(404, "No such question");
            }
            // Answers hang off the question, one level deep.
            if (above.getParentId().length() > 0) {
                parent = above.getParentId();
            }
        }
        Comment comment = new Comment();
        comment.setId(Ids.next());
        comment.setCourseId(course.getId());
        comment.setParentId(parent);
        comment.setAuthor(username);
        comment.setText(text);
        comment.setCreatedAt(System.currentTimeMillis());
        comments.save(comment);
        return dto(comment, course);
    }

    private CommentDto dto(Comment comment, Course course) {
        return new CommentDto(comment.getId(), comment.getCourseId(), comment.getParentId(),
                comment.getAuthor(), name(comment.getAuthor()), comment.getText(),
                comment.getCreatedAt(), comment.getAuthor().equals(course.getCreator()));
    }

    private Course published(String id) {
        Course course = id == null ? null : courses.findById(id);
        if (course == null || !course.isPublished()) {
            throw new ResponseStatusException(404, "No such course");
        }
        return course;
    }

    // ------------------------------------------------------------------
    // Live tutorials

    @Transactional(readOnly = true)
    public List<LiveSessionDto> sessions(String username) {
        List<LiveSessionDto> out = new ArrayList<LiveSessionDto>();
        for (LiveSession session : sessions.findByStateNotOrderByStartsAtAsc("ended")) {
            out.add(dto(session, username));
        }
        return out;
    }

    @Transactional
    public LiveSessionDto join(String username, String id) throws IOException {
        LiveSession session = session(id);
        if ("ended".equals(session.getState())) {
            throw new ResponseStatusException(409, "That session has ended");
        }
        if (session.getHost().equals(username) || seated(id, username)) {
            return dto(session, username);
        }
        if (session.getPriceCents() > 0
                && !receipts.existsByUsernameAndKindAndTargetId(username, "live", id)) {
            throw new ResponseStatusException(402, "Buy a seat to join");
        }
        if (seats.countBySessionId(id) >= session.getSeats()) {
            throw new ResponseStatusException(409, "That session is full");
        }
        Seat seat = new Seat();
        seat.setId(Ids.sha256(id + "|" + username));
        seat.setSessionId(id);
        seat.setUsername(username);
        seat.setJoinedAt(System.currentTimeMillis());
        seats.save(seat);
        return dto(session, username);
    }

    public LiveSession session(String id) {
        LiveSession session = id == null ? null : sessions.findById(id);
        if (session == null) {
            throw new ResponseStatusException(404, "No such session");
        }
        return session;
    }

    /// Whether `username` holds a seat in the session `id`.
    public boolean seated(String id, String username) {
        for (Seat seat : seats.findBySessionId(id)) {
            if (seat.getUsername().equals(username)) {
                return true;
            }
        }
        return false;
    }

    /// Everybody in the session `id`: its host, then its seats.
    @Transactional(readOnly = true)
    public List<String> members(String id) {
        List<String> out = new ArrayList<String>();
        LiveSession session = sessions.findById(id);
        if (session == null) {
            return out;
        }
        out.add(session.getHost());
        for (Seat seat : seats.findBySessionId(id)) {
            out.add(seat.getUsername());
        }
        return out;
    }

    public LiveSessionDto dto(LiveSession session, String username) {
        return new LiveSessionDto(session.getId(), session.getTitle(), session.getLanguage(),
                session.getLevel(), session.getHost(), name(session.getHost()),
                session.getStartsAt(), session.getMinutes(), session.getPriceCents(),
                session.getSeats(), (int) seats.countBySessionId(session.getId()),
                session.getState(), seated(session.getId(), username),
                session.getHost().equals(username));
    }

    // ------------------------------------------------------------------
    // Money

    @Transactional
    public ReceiptDto purchase(String username, PurchaseDto purchase) throws IOException {
        if (purchase == null || purchase.kind() == null) {
            throw new ResponseStatusException(400, "Say what to buy");
        }
        if ("declined".equals(purchase.method())) {
            throw new ResponseStatusException(402, "The card was declined");
        }
        String kind = purchase.kind();
        String target = purchase.targetId() == null ? "" : purchase.targetId();
        int amount;
        String creator;
        String description;
        if ("course".equals(kind)) {
            Course course = published(target);
            if (learning.owns(username, course)) {
                throw new ResponseStatusException(409, "You already have this course");
            }
            amount = course.getPriceCents();
            creator = course.getCreator();
            description = course.getTitle();
        } else if ("live".equals(kind)) {
            LiveSession session = session(target);
            if (session.getHost().equals(username)
                    || receipts.existsByUsernameAndKindAndTargetId(username, kind, target)) {
                throw new ResponseStatusException(409, "You already have a seat");
            }
            amount = session.getPriceCents();
            creator = session.getHost();
            description = "Live: " + session.getTitle();
        } else if ("pro".equals(kind)) {
            LearnerStats mine = learning.stats(username, true);
            if (mine.isPro()) {
                throw new ResponseStatusException(409, "You already have Pro");
            }
            mine.setPro(true);
            stats.save(mine);
            amount = PRO_CENTS;
            creator = "";
            description = "Lingo Pro";
        } else if ("tip".equals(kind)) {
            Course course = published(target);
            if (course.getCreator().length() == 0 || course.getCreator().equals(username)) {
                throw new ResponseStatusException(400, "This course takes no tips");
            }
            amount = purchase.amountCents();
            if (amount < 100 || amount > 10000) {
                throw new ResponseStatusException(400, "A tip is between 1 and 100");
            }
            creator = course.getCreator();
            description = "Tip for " + name(creator);
        } else {
            throw new ResponseStatusException(400, "Nothing to buy called " + kind);
        }
        if (amount <= 0) {
            throw new ResponseStatusException(400, "That is free");
        }
        Receipt receipt = new Receipt();
        receipt.setId(Ids.next());
        receipt.setUsername(username);
        receipt.setKind(kind);
        receipt.setTargetId(target);
        receipt.setDescription(description);
        receipt.setAmountCents(amount);
        receipt.setCreator(creator);
        // A tip goes to the creator whole; a sale is shared.
        receipt.setCreatorShareCents(creator.length() == 0 ? 0
                : "tip".equals(kind) ? amount : amount * CREATOR_SHARE / 100);
        receipt.setCreatedAt(System.currentTimeMillis());
        receipts.save(receipt);
        learning.unlock(username, learning.stats(username, true));
        return dto(receipt);
    }

    @Transactional(readOnly = true)
    public WalletDto wallet(String username) {
        List<ReceiptDto> bought = new ArrayList<ReceiptDto>();
        for (Receipt receipt : receipts.findByUsernameOrderByCreatedAtDesc(username)) {
            bought.add(dto(receipt));
        }
        List<ReceiptDto> sold = new ArrayList<ReceiptDto>();
        int earned = 0;
        int pending = 0;
        long weekAgo = System.currentTimeMillis() - WEEK;
        for (Receipt receipt : receipts.findByCreatorOrderByCreatedAtDesc(username)) {
            sold.add(dto(receipt));
            earned += receipt.getCreatorShareCents();
            // A week to clear, as a card network would hold it.
            if (receipt.getCreatedAt() > weekAgo) {
                pending += receipt.getCreatorShareCents();
            }
        }
        return new WalletDto(learning.stats(username, false).isPro(), earned, pending, bought,
                sold);
    }

    static ReceiptDto dto(Receipt receipt) {
        return new ReceiptDto(receipt.getId(), receipt.getKind(), receipt.getDescription(),
                receipt.getAmountCents(), receipt.getCreatorShareCents(), receipt.getCreatedAt());
    }

    private String name(String username) {
        Profile profile = username == null ? null : profiles.findById(username);
        return profile == null ? "Lingo" : profile.getDisplayName();
    }
}
