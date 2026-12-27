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
import com.codename1.backend.log.Logger;
import com.codename1.backend.sync.SyncRules;
import com.codename1.backend.sync.SyncWrite;
import com.codename1.orm.session.Session;
import com.codenameone.examples.fieldline.domain.Job;
import com.codenameone.examples.fieldline.domain.JobCheck;
import com.codenameone.examples.fieldline.domain.JobPhoto;
import com.codenameone.examples.fieldline.domain.PlannerPolicy;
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
    private static final Logger LOG = Logger.getLogger(FieldSync.class);
    private static final String COMPANY = "company";
    private static final String TECH = "tech/";
    /// How far ahead of ours a phone's clock may be.
    private static final long AHEAD = 10 * 60000L;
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
        if (row instanceof PlannerPolicy) {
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
        if (me == null || row == null || row instanceof Site || row instanceof PlannerPolicy) {
            return "Only the office can change that";
        }
        if (row instanceof TimeEntry) {
            return refuseTime(me, write, (TimeEntry) row);
        }
        Job job = row instanceof Job ? (Job) write.getBefore() : session.find(Job.class, jobOf(row));
        if (job == null || !me.getId().equals(job.getTechId())) {
            // It has left the phone, so the phone cannot say which one it was.
            // Its name is only for the technician who had it.
            return "That job is not assigned to you any more"
                    + (job != null && me.getId().equals(job.getPreviousTechId()) ? ": " + job.getTitle() : "");
        }
        boolean signed = !(row instanceof Signature) && session.find(Signature.class, job.getId()) != null;
        if (row instanceof Job) {
            Job after = (Job) row;
            if (!write.changesOnly("status", "notes", "actualStart", "actualEnd")) {
                return "Only the office can change that";
            }
            if (!after.getStatus().equals(job.getStatus())) {
                return Work.refuseStatus(job, after.getStatus(), checks(job, session), signed);
            }
            return Work.refuseChange(job, signed);
        }
        if (row instanceof JobCheck) {
            if (write.isInsert() || !write.changesOnly("result", "note")) {
                return "Only the office can change that";
            }
            String closed = Work.refuseChange(job, signed);
            return closed != null ? closed : Work.refuseAnswer(((JobCheck) row).getResult());
        }
        if (!write.isInsert()) {
            return "What was recorded on site stays as it is";
        }
        if (row instanceof JobPhoto) {
            JobPhoto photo = (JobPhoto) row;
            return photo.getDiagnosis().length() > 0 ? "Only the office can change that"
                    : Work.refusePhoto(job, signed, photos(job, session).size(), Work.sizeOf(photo.getData()));
        }
        // A record that differs from what the customer signed is not refused:
        // they have gone home. It reads as altered instead.
        Signature signature = (Signature) row;
        return Work.refuseSignature(job, false, signature.getSignerName(), Work.sizeOf(signature.getPng()));
    }

    private static String refuseTime(Technician me, SyncWrite write, TimeEntry entry) {
        TimeEntry before = (TimeEntry) write.getBefore();
        if (!me.getId().equals(entry.getTechId()) || before != null
                && (!write.changesOnly("endAt") || !me.getId().equals(before.getTechId()))) {
            return "Only the office can change that";
        }
        long latest = System.currentTimeMillis() + AHEAD + 3600000L;
        boolean known = TimeClock.SHIFT.equals(entry.getKind()) || TimeClock.TRAVEL.equals(entry.getKind())
                || TimeClock.JOB.equals(entry.getKind());
        if (!known || entry.getStartAt() <= 0 || entry.getStartAt() > latest || entry.getEndAt() > latest
                || entry.getEndAt() != 0 && (entry.getEndAt() < entry.getStartAt()
                    || entry.getEndAt() - entry.getStartAt() > LONGEST_SPAN)) {
            return "The clock on this phone is wrong";
        }
        return null;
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
        if (!crew.isEmpty() || scopes.contains(COMPANY)) {
            nudges.send(new ArrayList<String>(crew));
        }
    }

    @Override
    public void fileArrived(String user, String reference) {
        try {
            jobs.examine(user, reference);
        } catch (IOException error) {
            LOG.warn("Could not look at the photo " + reference, error);
        }
    }
}
