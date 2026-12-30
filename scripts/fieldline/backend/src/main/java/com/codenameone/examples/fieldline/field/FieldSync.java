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

import com.codename1.backend.annotations.Component;
import com.codename1.backend.sync.SyncRules;
import com.codename1.backend.sync.SyncWrite;
import com.codename1.orm.session.Session;
import com.codenameone.examples.fieldline.domain.Catalog;
import com.codenameone.examples.fieldline.domain.ClockRules;
import com.codenameone.examples.fieldline.domain.Job;
import com.codenameone.examples.fieldline.domain.JobCheck;
import com.codenameone.examples.fieldline.domain.JobPhoto;
import com.codenameone.examples.fieldline.domain.Signature;
import com.codenameone.examples.fieldline.domain.Site;
import com.codenameone.examples.fieldline.domain.Technician;
import com.codenameone.examples.fieldline.domain.TimeClock;
import com.codenameone.examples.fieldline.domain.TimeEntry;
import com.codenameone.examples.fieldline.domain.Work;

import java.io.IOException;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/// What a technician's phone keeps a copy of, and what it may change there.
///
/// A phone holds its technician's jobs of last month, this one and the next,
/// with their checklists, photos, signatures and sites, and the time clocked.
/// Each month of a technician is a scope of its own, so a month that is over
/// leaves the phone without anybody deleting anything, and a job handed to a
/// colleague moves from one phone to the other.
///
/// The changes are held to the same rules as the REST calls: both ask [Work].
@Component
public class FieldSync extends SyncRules {
    private static final String COMPANY = "company";
    private static final String TECH = "tech/";
    /// How far ahead of ours a time from a phone may be: its clock by ten minutes,
    /// and rounded up to the company's increment, which is half an hour at most.
    private static final long AHEAD = (10 + 30) * 60000L;
    private static final String WRONG_CLOCK = "The clock on this phone is wrong";
    private static final long LONGEST_SPAN = 24 * 3600000L;

    private final Planner planner;
    private final Jobs jobs;
    private final Nudges nudges;

    public FieldSync(Planner planner, Jobs jobs, Nudges nudges) {
        this.planner = planner;
        this.jobs = jobs;
        this.nudges = nudges;
    }

    // ------------------------------------------------------------ who reads

    @Override
    public Collection<String> scopesFor(String user, Session session) {
        Technician me = technician(user, session);
        if (me == null) {
            return Collections.emptyList();
        }
        YearMonth now = month(System.currentTimeMillis());
        List<String> out = new ArrayList<String>();
        out.add(COMPANY);
        for (int iter = -1; iter <= 1; iter++) {
            out.add(TECH + me.getId() + "/" + now.plusMonths(iter));
        }
        return out;
    }

    private static Technician technician(String user, Session session) {
        for (Technician t : session.createQuery("select t from Technician t where t.username = :user",
                Technician.class).setParameter("user", user).list()) {
            return t.isActive() ? t : null;
        }
        return null;
    }

    private YearMonth month(long millis) {
        return YearMonth.from(Instant.ofEpochMilli(millis).atZone(planner.zone()).toLocalDate());
    }

    private Collection<String> of(String techId, long when) {
        return techId.length() == 0 || when == 0 ? Collections.<String>emptyList()
                : Collections.singletonList(TECH + techId + "/" + month(when));
    }

    @Override
    public Collection<String> scopesOf(Object row, Session session) {
        if (row instanceof ClockRules) {
            return Collections.singletonList(COMPANY);
        }
        if (row instanceof TimeEntry) {
            return of(((TimeEntry) row).getTechId(), ((TimeEntry) row).getStartAt());
        }
        if (row instanceof Site) {
            // Whoever has work there needs to find it.
            Set<String> out = new LinkedHashSet<String>();
            for (Job job : session.createQuery("select j from Job j where j.siteId = :site and j.plannedStart >= :from",
                    Job.class).setParameter("site", ((Site) row).getId())
                    .setParameter("from", Long.valueOf(System.currentTimeMillis() - 62 * 86400000L)).list()) {
                out.addAll(scopesOf(job, session));
            }
            return out;
        }
        Job job = row instanceof Job ? (Job) row : session.find(Job.class, jobOf(row));
        return job == null ? Collections.<String>emptyList() : of(job.getTechId(), job.getPlannedStart());
    }

    private static String jobOf(Object row) {
        return row instanceof JobCheck ? ((JobCheck) row).getJobId()
                : row instanceof JobPhoto ? ((JobPhoto) row).getJobId() : ((Signature) row).getJobId();
    }

    @Override
    public Collection<?> dependentsOf(Object row, Session session) {
        if (!(row instanceof Job)) {
            return Collections.emptyList();
        }
        Job job = (Job) row;
        List<Object> out = new ArrayList<Object>();
        out.addAll(checks(job, session));
        out.addAll(photos(job, session));
        add(out, session.find(Signature.class, job.getId()));
        add(out, session.find(Site.class, job.getSiteId()));
        return out;
    }

    private static void add(List<Object> to, Object row) {
        if (row != null) {
            to.add(row);
        }
    }

    private static List<JobCheck> checks(Job job, Session session) {
        return session.createQuery("select c from JobCheck c where c.jobId = :job order by c.ordinal asc",
                JobCheck.class).setParameter("job", job.getId()).list();
    }

    private static List<JobPhoto> photos(Job job, Session session) {
        return session.createQuery("select p from JobPhoto p where p.jobId = :job", JobPhoto.class)
                .setParameter("job", job.getId()).list();
    }

    // ----------------------------------------------------------- who writes

    @Override
    public String refuse(SyncWrite write, Session session) {
        Technician me = technician(write.getUser(), session);
        Object row = write.getAfter();
        if (me == null || row == null || row instanceof Site || row instanceof ClockRules) {
            return "Only the office can change that";
        }
        if (row instanceof TimeEntry) {
            return refuseTime(me, write, (TimeEntry) row, session);
        }
        Job job = row instanceof Job ? (Job) write.getBefore() : session.find(Job.class, jobOf(row));
        if (job == null || !me.getId().equals(job.getTechId())) {
            // It has left the phone, so the phone cannot say which one it was.
            // Its name is only for the technician who had it.
            return "That job is not assigned to you any more"
                    + (job != null && me.getId().equals(job.getPreviousTechId()) ? ": " + job.getTitle() : "");
        }
        if (write.getBefore() != null && write.getChangedFields().isEmpty()) {
            // What the phone did is done already, a job that the office finished
            // as well for one.
            return null;
        }
        boolean signed = !(row instanceof Signature) && session.find(Signature.class, job.getId()) != null;
        if (row instanceof Job) {
            Job after = (Job) row;
            if (!write.changesOnly("status", "notes", "actualStart", "actualEnd")) {
                return "Only the office can change that";
            }
            return refuseJob(job, after, signed, session);
        }
        if (row instanceof JobCheck) {
            if (write.isInsert() || !write.changesOnly("result", "note")) {
                return "Only the office can change that";
            }
            String closed = Work.refuseChange(job, signed);
            if (closed == null) {
                closed = Work.refuseAnswer(((JobCheck) row).getResult());
            }
            return closed != null ? closed : Work.refuseNote(((JobCheck) row).getNote());
        }
        if (!write.isInsert()) {
            return "What was recorded on site stays as it is";
        }
        if (row instanceof JobPhoto) {
            JobPhoto photo = (JobPhoto) row;
            if (photo.getDiagnosis() == null || photo.getDiagnosis().length() > 0) {
                return "Only the office can change that";
            }
            if (!"image/jpeg".equals(photo.getMime()) && !"image/png".equals(photo.getMime())) {
                return "That is not a picture";
            }
            if (isWrong(photo.getTakenAt())) {
                return WRONG_CLOCK;
            }
            String wrong = Work.refuseNote(photo.getNote());
            return wrong != null ? wrong : Work.refusePhoto(job, signed, photos(job, session).size(), Work.sizeOf(photo.getData()));
        }
        // A record that differs from what the customer signed is not refused:
        // they have gone home. It reads as altered instead. Nor is one refused for
        // an answer that is missing here: the phone had them all.
        Signature signature = (Signature) row;
        if (isWrong(signature.getSignedAt())) {
            return WRONG_CLOCK;
        }
        if (!Work.isPosition(signature.getLat(), signature.getLng())) {
            return Work.INCOMPLETE;
        }
        return Work.refuseSignature(job, new ArrayList<JobCheck>(), false, signature.getSignerName(), Work.sizeOf(signature.getPng()));
    }

    private String refuseJob(Job before, Job after, boolean signed, Session session) {
        if (after.getStatus() == null || after.getNotes() == null) {
            return Work.INCOMPLETE;
        }
        if (isWrong(before.getActualStart(), after.getActualStart())
                || isWrong(before.getActualEnd(), after.getActualEnd())
                || after.getActualEnd() != 0 && after.getActualEnd() < after.getActualStart()) {
            return WRONG_CLOCK;
        }
        if (after.getActualStart() != before.getActualStart() && !Catalog.ON_SITE.equals(after.getStatus())
                && !Catalog.COMPLETED.equals(after.getStatus())
                || after.getActualEnd() != before.getActualEnd() && !Catalog.COMPLETED.equals(after.getStatus())) {
            // The step the time belongs to.
            return Work.INCOMPLETE;
        }
        String notes = Work.refuseNotes(after.getNotes());
        if (notes != null) {
            return notes;
        }
        if (after.getStatus().equals(before.getStatus())) {
            return Work.refuseChange(before, signed);
        }
        // As Work.move() leaves a job. The planner counts one that has a start and
        // no end as worked on until now.
        boolean done = Catalog.COMPLETED.equals(after.getStatus());
        if ((done || Catalog.ON_SITE.equals(after.getStatus())) && after.getActualStart() == 0
                || done && after.getActualEnd() == 0) {
            return Work.INCOMPLETE;
        }
        String step = Work.refuseStatus(before, after.getStatus(), checks(before, session), signed);
        if (step == null && signed && (after.getActualStart() != before.getActualStart()
                || !after.getNotes().equals(before.getNotes())) && !isAsSigned(after, session)) {
            return Work.refuseChange(before, true);
        }
        return step;
    }

    /// Whether the record reads as it did when the customer signed. A phone that
    /// had to correct a job can send the signature ahead of what was signed.
    private static boolean isAsSigned(Job job, Session session) {
        Signature signature = session.find(Signature.class, job.getId());
        List<JobPhoto> photos = session.createQuery("select p from JobPhoto p where p.jobId = :job "
                + "order by p.takenAt asc, p.id asc", JobPhoto.class).setParameter("job", job.getId()).list();
        try {
            return Work.isSealed(job, checks(job, session), photos, signature);
        } catch (IOException error) {
            return false;
        }
    }

    /// Whether a time a phone changed is one of a clock that is wrong: ahead of
    /// ours, or in a month the phone no longer has, where nobody would find it.
    private boolean isWrong(long before, long after) {
        return after != before && isWrong(after);
    }

    private boolean isWrong(long time) {
        long now = System.currentTimeMillis();
        return time <= 0 || time > now + AHEAD || month(time).isBefore(month(now).minusMonths(1));
    }

    /// The server ends a shift at the longest the company allows when nobody seems
    /// to have clocked out, and a phone that comes back with the real end of it
    /// knows better.
    @Override
    public boolean deviceWins(SyncWrite write, String field, boolean entityDefault, Session session) {
        if (write.getBefore() instanceof TimeEntry && write.getAfter() instanceof TimeEntry
                && "endAt".equals(field)) {
            return isShorter((TimeEntry) write.getBefore(), (TimeEntry) write.getAfter(), session);
        }
        return entityDefault;
    }

    /// Whether a time ends before the end the server assumed for it. That is told
    /// by the shift, which may have its real end by now. When the office changed how
    /// long a shift may take in between, the assumed end stays and the phone is told:
    /// correcting it is up to the office then, as with any other closed time.
    private static boolean isShorter(TimeEntry before, TimeEntry after, Session session) {
        if (after.getEndAt() == 0 || after.getEndAt() >= before.getEndAt()) {
            return false;
        }
        ClockRules clock = session.find(ClockRules.class, ClockRules.ID);
        long began = before.getEndAt()
                - (clock == null ? new ClockRules() : clock).getAutoClockOutHours() * 3600000L;
        return !session.createQuery("select t from TimeEntry t where t.techId = :tech and t.kind = :kind "
                + "and t.startAt = :began", TimeEntry.class).setParameter("tech", before.getTechId())
                .setParameter("kind", TimeClock.SHIFT).setParameter("began", Long.valueOf(began)).list().isEmpty();
    }

    private String refuseTime(Technician me, SyncWrite write, TimeEntry entry, Session session) {
        TimeEntry before = (TimeEntry) write.getBefore();
        if (!me.getId().equals(entry.getTechId()) || before != null
                && (!write.changesOnly("endAt") || !me.getId().equals(before.getTechId()))) {
            return "Only the office can change that";
        }
        if (before != null && before.getEndAt() != 0 && before.getEndAt() != entry.getEndAt()
                && !isShorter(before, entry, session)) {
            return "That time is closed; ask the office to correct it";
        }
        boolean known = TimeClock.SHIFT.equals(entry.getKind()) || TimeClock.TRAVEL.equals(entry.getKind())
                || TimeClock.JOB.equals(entry.getKind());
        // The job is not looked up: hours worked offline count although the office
        // gave the job to somebody else, or removed it, in the meantime.
        if (!known || entry.getJobId() == null) {
            return Work.INCOMPLETE;
        }
        return before == null && isWrong(entry.getStartAt()) || isWrong(0, entry.getEndAt())
                || entry.getEndAt() != 0 && (entry.getEndAt() < entry.getStartAt()
                    || entry.getEndAt() - entry.getStartAt() > LONGEST_SPAN) ? WRONG_CLOCK : null;
    }

    // ---------------------------------------------------------- who is told

    @Override
    public void changed(Collection<String> scopes) {
        Set<String> crew = new LinkedHashSet<String>();
        for (String scope : scopes) {
            if (scope.startsWith(TECH)) {
                crew.add(scope.substring(TECH.length(), scope.lastIndexOf('/')));
            }
        }
        if (scopes.contains(COMPANY)) {
            nudges.everybody();
        } else if (!crew.isEmpty()) {
            nudges.send(new ArrayList<String>(crew));
        }
    }

    @Override
    public void fileArrived(String user, String reference, Collection<?> rows) {
        jobs.examine(user, new ArrayList<Object>(rows));
    }
}
