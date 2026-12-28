package com.codenameone.examples.fieldline.field;

import com.codename1.backend.Json;
import com.codename1.backend.DataIntegrityViolationException;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.TransactionException;
import com.codename1.backend.annotations.Async;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codename1.backend.security.ratelimit.InMemoryRateLimiter;
import com.codename1.backend.security.ratelimit.RateLimiter;
import com.codename1.backend.log.Logger;
import com.codename1.orm.session.PersistenceException;
import com.codenameone.examples.fieldline.Ids;
import com.codenameone.examples.fieldline.ai.Diagnostician;
import com.codenameone.examples.fieldline.ai.JobContext;
import com.codenameone.examples.fieldline.api.BoardDto;
import com.codenameone.examples.fieldline.api.BreakDto;
import com.codenameone.examples.fieldline.api.CheckDto;
import com.codenameone.examples.fieldline.api.ChecklistDto;
import com.codenameone.examples.fieldline.api.DiagnosisDto;
import com.codenameone.examples.fieldline.api.JobDto;
import com.codenameone.examples.fieldline.api.NewJobDto;
import com.codenameone.examples.fieldline.api.PhotoDto;
import com.codenameone.examples.fieldline.api.PhotoUploadDto;
import com.codenameone.examples.fieldline.api.ReportDto;
import com.codenameone.examples.fieldline.api.ScheduleRunDto;
import com.codenameone.examples.fieldline.api.SignatureDto;
import com.codenameone.examples.fieldline.api.SiteDto;
import com.codenameone.examples.fieldline.api.TechnicianDto;
import com.codenameone.examples.fieldline.api.TimeOffDto;
import com.codenameone.examples.fieldline.api.TodayDto;
import com.codenameone.examples.fieldline.api.UserDto;
import com.codenameone.examples.fieldline.domain.Catalog;
import com.codenameone.examples.fieldline.domain.Job;
import com.codenameone.examples.fieldline.domain.PlannedBreak;
import com.codenameone.examples.fieldline.domain.PlannerPolicy;
import com.codenameone.examples.fieldline.domain.JobCheck;
import com.codenameone.examples.fieldline.domain.JobPhoto;
import com.codenameone.examples.fieldline.domain.Preference;
import com.codenameone.examples.fieldline.domain.Signature;
import com.codenameone.examples.fieldline.domain.Site;
import com.codenameone.examples.fieldline.domain.Technician;
import com.codenameone.examples.fieldline.domain.TimeOff;
import com.codenameone.examples.fieldline.domain.Work;
import com.codenameone.examples.fieldline.live.LiveHub;
import com.codenameone.examples.fieldline.repository.JobCheckRepository;
import com.codenameone.examples.fieldline.repository.JobPhotoRepository;
import com.codenameone.examples.fieldline.repository.JobRepository;
import com.codenameone.examples.fieldline.repository.PlannedBreakRepository;
import com.codenameone.examples.fieldline.repository.PreferenceRepository;
import com.codenameone.examples.fieldline.repository.ScheduleRunRepository;
import com.codenameone.examples.fieldline.repository.SignatureRepository;
import com.codenameone.examples.fieldline.repository.SiteRepository;
import com.codenameone.examples.fieldline.repository.TechnicianRepository;
import com.codenameone.examples.fieldline.repository.TimeOffRepository;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;

/// The work itself: a technician's day, each job's progress, and the evidence
/// a job is closed on -- the checklist, the photos and the customer's
/// signature.
///
/// A technician reaches the jobs assigned to them and no others; a dispatcher
/// reaches every job. A job moves SCHEDULED, EN_ROUTE, ON_SITE, COMPLETED and
/// never backwards, and once it is under way the scheduler leaves it where it
/// is.
///
/// The signature is verifiable. What the customer signs is the report as it
/// stood -- the job with its title, site, technician and arrival, every
/// checklist line and its answer, the notes, the photos with their notes, who
/// signed, when and where -- reduced to one SHA-256. When any of that changed
/// afterwards it no longer hashes to the stored value, and [#signature] says so.
/// What a photo shows by its diagnosis is no part of it: that may be asked later.
@Component
public class Jobs {
    private static final Logger LOG = Logger.getLogger(Jobs.class);
    /// The caller the dispatch endpoint reads jobs as: the path's own role
    /// check has already admitted a dispatcher.
    /// What the column of the technicians a customer does not want holds.
    private static final int MAX_EXCLUDED = 255;
    static final UserDto DISPATCHER = new UserDto("", "", "", false, true, false, false, "", "en");

    private final JobRepository jobs;
    private final SiteRepository sites;
    private final TechnicianRepository technicians;
    private final JobCheckRepository checks;
    private final JobPhotoRepository photos;
    private final SignatureRepository signatures;
    private final TimeOffRepository timeOff;
    private final PreferenceRepository preferences;
    private final ScheduleRunRepository runs;
    private final Planner planner;
    private final Diagnostician diagnostician;
    private final LiveHub live;
    private final PlannedBreakRepository breaks;
    private final Timekeeping clock;
    private final Evidence evidence;
    /// The photos being looked at right now.
    private final Set<String> examined = new HashSet<String>();
    /// Each look is paid for, however the photo came: from the camera at once, or
    /// with a phone's sync. An hour's allowance is generous for a field day, and
    /// a photo past it is kept without a diagnosis.
    private final RateLimiter looks = new InMemoryRateLimiter(120, 3600);

    public Jobs(JobRepository jobs, SiteRepository sites, TechnicianRepository technicians,
            JobCheckRepository checks, JobPhotoRepository photos, SignatureRepository signatures,
            TimeOffRepository timeOff, PreferenceRepository preferences, ScheduleRunRepository runs,
            Planner planner, Diagnostician diagnostician, LiveHub live,
            PlannedBreakRepository breaks, Timekeeping clock, Evidence evidence) {
        this.evidence = evidence;
        this.breaks = breaks;
        this.clock = clock;
        this.jobs = jobs;
        this.sites = sites;
        this.technicians = technicians;
        this.checks = checks;
        this.photos = photos;
        this.signatures = signatures;
        this.timeOff = timeOff;
        this.preferences = preferences;
        this.runs = runs;
        this.planner = planner;
        this.diagnostician = diagnostician;
        this.live = live;
    }

    // ------------------------------------------------------------ reading

    JobDto toDto(Job job, Site site, String techName, boolean detail) {
        return Work.describe(job, site, techName, detail ? checks.ofJob(job.getId()) : null,
                detail ? (int) photos.countByJobId(job.getId()) : 0,
                detail && signatures.existsById(job.getId()));
    }

    private Job reachable(UserDto user, String id) {
        Job job = jobs.findById(id);
        if (job == null) {
            throw new ResponseStatusException(404, "No such job");
        }
        if (!user.dispatcher()) {
            // A job nobody holds has techId "", as does an account with no
            // technician row, so an empty id never matches. A technician who
            // was demoted keeps the row but not the access.
            String mine = user.techId();
            Technician me = mine == null || mine.length() == 0 ? null : technicians.findById(mine);
            if (me == null || !me.isActive() || !mine.equals(job.getTechId())) {
                throw new ResponseStatusException(403, "That job is not assigned to you");
            }
        }
        return job;
    }

    private String nameOf(String techId) {
        if (techId == null || techId.length() == 0) {
            return "";
        }
        Technician t = technicians.findById(techId);
        return t == null ? "" : t.getName();
    }

    @Transactional(readOnly = true)
    public JobDto job(UserDto user, String id) {
        Job job = reachable(user, id);
        return toDto(job, sites.findById(job.getSiteId()), nameOf(job.getTechId()), true);
    }

    /// Today for the signed-in technician: the route in driving order, with
    /// the drive before each stop.
    // Not read-only: the clock closes a shift left open past the automatic
    // clock-out when the day is read.
    @Transactional(rollbackFor = IOException.class)
    public TodayDto today(String username) throws IOException {
        Technician tech = technicians.findByUsername(username);
        if (tech == null) {
            throw new ResponseStatusException(403, "This account is not a technician");
        }
        Horizon h = planner.horizon();
        // A route is never left blank while there is work ahead: on an evening,
        // a weekend or a day off the screen shows the next day that has jobs,
        // and says which day that is.
        int shown = 0;
        for (int d = 0; d < h.days(); d++) {
            if (Work.hasWork(jobs.plannedFor(tech.getId(), h.dayStart(d), h.dayStart(d + 1)), d == 0)) {
                shown = d;
                break;
            }
        }
        List<JobDto> out = new ArrayList<JobDto>();
        int drive = 0;
        int done = 0;
        int busy = 0;
        String status = "AVAILABLE";
        for (Job job : jobs.plannedFor(tech.getId(), h.dayStart(shown), h.dayStart(shown + 1))) {
            if (Catalog.CANCELLED.equals(job.getStatus())) {
                continue;
            }
            out.add(toDto(job, sites.findById(job.getSiteId()), tech.getName(), true));
            drive += job.getTravelBefore();
            busy += job.getDurationMinutes();
            if (Catalog.COMPLETED.equals(job.getStatus())) {
                done++;
            }
            if (Catalog.isUnderWay(job.getStatus())) {
                status = job.getStatus();
            }
        }
        TechnicianDto me = Crew.toDto(tech, status, out.size(), Math.min(100, busy * 100 / 540));
        return new TodayDto(me, out, drive, done, h.dayStart(shown), clock.clockedInAt(tech.getId()));
    }

    /// The dispatcher's board: everyone's routes over the horizon, the open
    /// jobs, today's figures, the last run and the time off in the span.
    @Transactional(readOnly = true)
    public BoardDto board() throws IOException {
        Horizon h = planner.horizon();
        Map<String, Site> siteMap = new HashMap<String, Site>();
        List<Job> inSpan = jobs.inSpan(h.origin(), h.end());
        // Only the sites the jobs in view name, not every site on file.
        Set<String> siteIds = new HashSet<String>();
        for (Job job : inSpan) {
            siteIds.add(job.getSiteId());
        }
        if (!siteIds.isEmpty()) {
            for (Site s : sites.findByIdIn(new ArrayList<String>(siteIds))) {
                siteMap.put(s.getId(), s);
            }
        }
        Map<String, Technician> techMap = new HashMap<String, Technician>();
        List<Technician> crew = technicians.active();
        for (Technician t : crew) {
            techMap.put(t.getId(), t);
        }
        Map<String, int[]> today = new HashMap<String, int[]>();
        Map<String, String> state = new HashMap<String, String>();
        List<JobDto> list = new ArrayList<JobDto>();
        long dayEnd = h.dayStart(1);
        for (Job job : inSpan) {
            if (Catalog.CANCELLED.equals(job.getStatus())) {
                continue;
            }
            Technician t = techMap.get(job.getTechId());
            list.add(toDto(job, siteMap.get(job.getSiteId()), t == null ? "" : t.getName(), false));
            if (t != null && job.getPlannedStart() < dayEnd && job.getPlannedStart() >= h.origin()) {
                int[] c = today.get(t.getId());
                if (c == null) {
                    c = new int[2];
                    today.put(t.getId(), c);
                }
                c[0]++;
                c[1] += job.getDurationMinutes();
                if (Catalog.isUnderWay(job.getStatus())) {
                    state.put(t.getId(), job.getStatus());
                }
            }
        }
        List<TimeOffDto> offs = new ArrayList<TimeOffDto>();
        long now = System.currentTimeMillis();
        for (TimeOff off : timeOff.overlapping(h.origin(), h.end())) {
            if (Catalog.DECLINED.equals(off.getStatus())) {
                continue;
            }
            Technician t = techMap.get(off.getTechId());
            offs.add(Crew.toDto(off, t == null ? off.getTechId() : t.getName()));
            if (t != null && Catalog.APPROVED.equals(off.getStatus()) && off.getStartAt() <= now
                    && off.getEndAt() > now) {
                state.put(t.getId(), "OFF");
            }
        }
        List<TechnicianDto> people = new ArrayList<TechnicianDto>();
        for (Technician t : crew) {
            int[] c = today.get(t.getId());
            String s = state.get(t.getId());
            people.add(Crew.toDto(t, s == null ? "AVAILABLE" : s, c == null ? 0 : c[0],
                    c == null ? 0 : Math.min(100, c[1] * 100 / 540)));
        }
        List<BreakDto> pauses = new ArrayList<BreakDto>();
        for (PlannedBreak b : breaks.overlapping(h.origin(), h.end())) {
            pauses.add(new BreakDto(b.getTechId(), b.getStartAt(), b.getEndAt()));
        }
        List<ScheduleRunDto> last = planner.history(1);
        return new BoardDto(h.origin(), h.dayStart(1), h.days(), people, list, planner.currentKpis(),
                last.isEmpty() ? null : last.get(0), offs, pauses);
    }

    /// The requests waiting for a dispatcher's answer, oldest first.
    @Transactional(readOnly = true)
    public List<TimeOffDto> pendingTimeOff() {
        List<TimeOffDto> out = new ArrayList<TimeOffDto>();
        for (TimeOff off : timeOff.withStatus(Catalog.PENDING)) {
            out.add(Crew.toDto(off, nameOf(off.getTechId())));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<SiteDto> sites() {
        List<SiteDto> out = new ArrayList<SiteDto>();
        for (Site s : sites.byName()) {
            out.add(new SiteDto(s.getId(), s.getName(), s.getAddress(), s.getLat(), s.getLng(),
                    s.getCustomer(), s.getAssetType(), s.getAssetModel()));
        }
        return out;
    }

    // ------------------------------------------------------------ writing

    /// A new job, with its checklist from the catalog. The plan is repaired
    /// around it after the commit, by the caller.
    @Transactional(rollbackFor = IOException.class)
    public JobDto create(NewJobDto wanted) throws IOException {
        if (wanted == null) {
            throw new ResponseStatusException(400, "Nothing to create");
        }
        Site site = wanted.siteId() == null ? null : sites.findById(wanted.siteId());
        if (site == null) {
            throw new ResponseStatusException(400, "Pick a site");
        }
        String title = wanted.title() == null ? "" : wanted.title().trim();
        if (title.length() == 0 || title.length() > 160) {
            throw new ResponseStatusException(400, "A title is 1 to 160 characters");
        }
        String kind = Catalog.isKind(wanted.kind()) ? wanted.kind() : Catalog.REPAIR;
        if (wanted.durationMinutes() < 15 || wanted.durationMinutes() > 600) {
            throw new ResponseStatusException(400, "A job takes 15 minutes to 10 hours");
        }
        if (wanted.windowEnd() - wanted.windowStart() < wanted.durationMinutes() * 60000L) {
            throw new ResponseStatusException(400, "The window is shorter than the job");
        }
        String skills = wanted.skills() == null || wanted.skills().isEmpty()
                ? Catalog.skillFor(site.getAssetType()) : Catalog.join(wanted.skills());
        if (wanted.dueAt() != 0 && wanted.dueAt() < wanted.windowStart() + wanted.durationMinutes() * 60000L) {
            throw new ResponseStatusException(400, "The SLA deadline is before the job could be done");
        }
        String after = wanted.afterJobId() == null ? "" : wanted.afterJobId().trim();
        if (after.length() > 0 && jobs.findById(after) == null) {
            throw new ResponseStatusException(400, "The job this waits on does not exist");
        }
        List<String> excluded = new ArrayList<String>();
        if (wanted.excludedTechs() != null) {
            for (String id : wanted.excludedTechs()) {
                if (technicians.findById(id) == null) {
                    throw new ResponseStatusException(400, "Unknown technician " + id);
                }
                if (!excluded.contains(id)) {
                    excluded.add(id);
                }
            }
        }
        String kept = String.join(",", excluded);
        if (kept.length() > MAX_EXCLUDED) {
            throw new ResponseStatusException(400, "Too many technicians to leave out");
        }
        Job job = newJob("j" + Ids.next().substring(0, 12), title, kind, wanted.priority(), site,
                wanted.description(), wanted.durationMinutes(), skills, wanted.windowStart(),
                wanted.windowEnd());
        if (wanted.dueAt() > 0) {
            job.setDueAt(wanted.dueAt());
        }
        if (wanted.certifications() != null) {
            job.setCertifications(String.join(",", Catalog.known(Catalog.CERTIFICATIONS, wanted.certifications())));
        }
        job.setAfterJobId(after);
        job.setExcludedTechs(kept);
        jobs.save(job);
        return toDto(job, site, "", true);
    }

    /// Writes a job and its checklist. Also how the demo data makes its jobs.
    Job newJob(String id, String title, String kind, int priority, Site site, String description,
            int duration, String skills, long windowStart, long windowEnd) throws IOException {
        Job job = new Job();
        job.setId(id);
        job.setTitle(title);
        job.setKind(kind);
        job.setStatus(Catalog.UNASSIGNED);
        job.setPriority(Math.max(1, Math.min(5, priority)));
        job.setSiteId(site.getId());
        String d = description == null ? "" : description.trim();
        job.setDescription(d.length() > 1000 ? d.substring(0, 1000) : d);
        job.setDurationMinutes(duration);
        job.setSkills(skills);
        job.setWindowStart(windowStart);
        job.setWindowEnd(windowEnd);
        job.setCertifications(Catalog.certificationFor(site.getAssetType()));
        long now = System.currentTimeMillis();
        // The SLA by policy: urgent work within hours of the call, the rest
        // within days -- but never later than the customer's own window.
        PlannerPolicy policy = planner.policy();
        int hours = job.getPriority() >= 4 ? policy.getUrgentSlaHours() : policy.getRoutineSlaHours();
        long sla = Math.max(now, windowStart) + hours * 3600000L;
        job.setDueAt(Math.max(windowStart + duration * 60000L, Math.min(windowEnd, sla)));
        job.setCreatedAt(now);
        job.setUpdatedAt(now);
        jobs.insert(job);
        List<String> lines = Catalog.checklist(kind, site.getAssetType());
        for (int iter = 0; iter < lines.size(); iter++) {
            JobCheck c = new JobCheck();
            c.setId(Work.checkId(id, iter));
            c.setJobId(id);
            c.setOrdinal(iter);
            c.setLabel(lines.get(iter));
            checks.insert(c);
        }
        return job;
    }

    /// Moves a job forward. ON_SITE records the arrival, and how far from the
    /// site it was reported, in the notes: a check-in a kilometer away is not
    /// refused -- GPS indoors is poor -- but it is on the record. COMPLETED
    /// needs every checklist line answered and, for an inspection, the
    /// customer's signature.
    public JobDto setStatus(UserDto user, String id, String status, double lat, double lng)
            throws IOException {
        checkPosition(lat, lng);
        JobDto out = advance(user, id, status, lat, lng);
        live.jobChanged(out.id(), out.status(), usernameOf(out.techId()));
        return out;
    }

    private static void checkPosition(double lat, double lng) {
        if (!Work.isPosition(lat, lng)) {
            throw new ResponseStatusException(400, "That is not a position");
        }
    }

    /// Moves a job between the intake states: UNASSIGNED, AWAITING_PARTS and
    /// BLOCKED. Nothing here schedules: a released job is UNASSIGNED and
    /// waits for the board or the next planner run. Holding a SCHEDULED job
    /// takes it off its technician's route, and their day is told. It runs as
    /// a change to the plan, under `Planner.publish`: a planner run writing
    /// back at the same moment would otherwise put the job back on a route.
    public JobDto intake(final String id, final String status) throws IOException {
        final String[] before = new String[1];
        final JobDto[] held = new JobDto[1];
        planner.publish(new Planner.Change() {
            @Override
            public ScheduleRunDto run() throws IOException {
                held[0] = hold(id, status, before);
                return null;
            }
        });
        JobDto out = held[0];
        if (before[0] != null) {
            live.jobChanged(out.id(), out.status(), usernameOf(before[0]));
        }
        return out;
    }

    @Transactional(rollbackFor = IOException.class)
    JobDto hold(String id, String status, String[] previousTech) throws IOException {
        previousTech[0] = null;
        if (!Catalog.UNASSIGNED.equals(status) && !Catalog.isHeld(status)) {
            throw new ResponseStatusException(409, "Jobs are scheduled on the board, not here");
        }
        Job job = id == null ? null : jobs.findById(id);
        if (job == null) {
            throw new ResponseStatusException(404, "No such job");
        }
        String from = job.getStatus();
        if (!Catalog.isOpen(from)) {
            throw new ResponseStatusException(409, "That job is closed");
        }
        if (Catalog.isUnderWay(from)) {
            throw new ResponseStatusException(409, "That job has started; it stays with its technician");
        }
        if (Catalog.SCHEDULED.equals(from) && Catalog.UNASSIGNED.equals(status)) {
            throw new ResponseStatusException(409, "Take a scheduled job off the plan on the board");
        }
        if (job.getTechId().length() > 0) {
            previousTech[0] = job.getTechId();
            job.setPreviousTechId(job.getTechId());
            job.setTechId("");
            job.setPlannedStart(0);
            job.setPlannedEnd(0);
            job.setTravelBefore(0);
            job.setSequence(0);
        }
        job.setStatus(status);
        job.setUpdatedAt(System.currentTimeMillis());
        jobs.save(job);
        return toDto(job, sites.findById(job.getSiteId()), "", false);
    }

    @Transactional(readOnly = true)
    String usernameOf(String techId) {
        Technician t = techId == null || techId.length() == 0 ? null : technicians.findById(techId);
        return t == null ? null : t.getUsername();
    }

    @Transactional(rollbackFor = IOException.class)
    JobDto advance(UserDto user, String id, String status, double lat, double lng)
            throws IOException {
        Job job = reachable(user, id);
        String refused = Work.refuseStatus(job, status, checks.ofJob(id), signatures.existsById(id));
        if (refused != null) {
            throw new ResponseStatusException(409, refused);
        }
        Site site = sites.findById(job.getSiteId());
        long now = System.currentTimeMillis();
        Work.move(job, site, status, lat, lng, now);
        job.setUpdatedAt(now);
        jobs.save(job);
        clock.jobStatus(job.getTechId(), id, job.getStatus());
        return toDto(job, site, nameOf(job.getTechId()), true);
    }

    /// Saves the answers by line. A signed job's record is closed: changing it
    /// would break the signature, so it is refused instead.
    @Transactional(rollbackFor = IOException.class)
    public JobDto saveChecklist(UserDto user, String id, ChecklistDto wanted) throws IOException {
        Job job = reachable(user, id);
        if (wanted == null) {
            throw new ResponseStatusException(400, "Nothing to save");
        }
        String refused = Work.refuseChange(job, signatures.existsById(id));
        if (refused != null) {
            throw new ResponseStatusException(409, refused);
        }
        Map<Integer, JobCheck> byIndex = new HashMap<Integer, JobCheck>();
        for (JobCheck c : checks.ofJob(id)) {
            byIndex.put(Integer.valueOf(c.getOrdinal()), c);
        }
        if (wanted.checklist() != null) {
            for (CheckDto c : wanted.checklist()) {
                JobCheck row = byIndex.get(Integer.valueOf(c.index()));
                if (row == null) {
                    continue;
                }
                String r = c.result() == null ? "" : c.result();
                String wrong = Work.refuseAnswer(r);
                if (wrong != null) {
                    throw new ResponseStatusException(400, wrong);
                }
                row.setResult(r);
                row.setNote(Work.note(c.note()));
                checks.save(row);
            }
        }
        if (wanted.notes() != null) {
            job.setNotes(Work.notes(wanted.notes()));
        }
        job.setUpdatedAt(System.currentTimeMillis());
        jobs.save(job);
        return toDto(job, sites.findById(job.getSiteId()), nameOf(job.getTechId()), true);
    }

    // ------------------------------------------------------------ evidence

    /// Stores a photo and, when the technician has the assistant on, asks it
    /// what the photo shows. The diagnosis is made outside the transaction --
    /// a model call takes seconds and must not hold the database -- and
    /// stored after it.
    public PhotoDto addPhoto(UserDto user, String id, PhotoUploadDto upload) throws IOException {
        if (upload == null || upload.data() == null || upload.data().length() == 0) {
            throw new ResponseStatusException(400, "No photo");
        }
        String mime = "image/png".equals(upload.mime()) ? "image/png" : "image/jpeg";
        byte[] picture = picture(upload.data());
        if (picture.length > Work.MAX_PHOTO) {
            throw new ResponseStatusException(413, "That photo is too large; send it at most 1.5 MB");
        }
        String note = Work.note(upload.note());
        // Before anything is stored, and again with the row.
        checkPhoto(user, id, picture.length);
        JobPhoto photo = storePhoto(user, id, evidence.store(picture), mime, note);
        DiagnosisDto diagnosis = null;
        if (wantsAssist(user.username()) && looks.tryAcquire(user.username())) {
            // The photo is stored, whoever the planner gave the job to since.
            diagnosis = diagnostician.diagnose(context(DISPATCHER, id), upload.data(), mime, note);
            keepDiagnosis(photo.getId(), diagnosis);
        }
        live.jobChanged(id, "PHOTO", null);
        return new PhotoDto(photo.getId(), id, photo.getTakenAt(), note, null, diagnosis);
    }

    private static byte[] picture(String base64) {
        try {
            return Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException bad) {
            throw new ResponseStatusException(400, "That is not a picture");
        }
    }

    /// Tells who shows a job that a picture of it has arrived, and looks at the
    /// photos among them. The rows came with the phone's other work while the
    /// picture was still on its way. On a thread of its own, since a model takes
    /// seconds to answer.
    ///
    /// The diagnosis is advice, and one that fails or is cut short by a restart
    /// is not made up for: the photo stands without it.
    @Async
    public void examine(String username, List<Object> rows) {
        for (Object row : rows) {
            try {
                if (row instanceof Signature) {
                    live.jobChanged(((Signature) row).getJobId(), "SIGNATURE", null);
                } else if (row instanceof JobPhoto) {
                    JobPhoto photo = (JobPhoto) row;
                    live.jobChanged(photo.getJobId(), "PHOTO", null);
                    examine(username, photo);
                }
            } catch (IOException error) {
                LOG.warn("Could not look at a picture", error);
            } catch (RuntimeException error) {
                LOG.warn("Could not look at a picture", error);
            }
        }
    }

    private void examine(String username, JobPhoto photo) throws IOException {
        // A phone that lost the answer sends the last part again, and each
        // look at a photo is paid for.
        synchronized (examined) {
            if (!examined.add(photo.getId())) {
                return;
            }
        }
        try {
            JobPhoto now = photos.findById(photo.getId());
            if (now != null && now.getDiagnosis().length() == 0 && wantsAssist(username)
                    && looks.tryAcquire(username)) {
                keepDiagnosis(now.getId(), diagnostician.diagnose(context(DISPATCHER, now.getJobId()),
                        evidence.base64(now.getData()), now.getMime(), now.getNote()));
            }
        } finally {
            synchronized (examined) {
                examined.remove(photo.getId());
            }
        }
    }

    @Transactional(readOnly = true)
    boolean wantsAssist(String username) {
        Preference p = preferences.findById(username);
        return p == null || p.isAiAssist();
    }

    @Transactional(readOnly = true)
    Job checkPhoto(UserDto user, String id, int size) {
        Job job = reachable(user, id);
        String refused = Work.refusePhoto(job, signatures.existsById(id), photos.countByJobId(id),
                size);
        if (refused != null) {
            throw new ResponseStatusException(409, refused);
        }
        return job;
    }

    @Transactional(rollbackFor = IOException.class)
    JobPhoto storePhoto(UserDto user, String id, String data, String mime, String note)
            throws IOException {
        Job job = checkPhoto(user, id, Work.sizeOf(data));
        // So that this fails when the customer signs, or another photo is stored,
        // at the same moment: both would have been counted without the other.
        job.setUpdatedAt(System.currentTimeMillis());
        jobs.save(job);
        JobPhoto photo = new JobPhoto();
        photo.setId("p" + Ids.next().substring(0, 12));
        photo.setJobId(id);
        photo.setTakenAt(System.currentTimeMillis());
        photo.setNote(note);
        photo.setMime(mime);
        photo.setData(data);
        photo.setDiagnosis("");
        photos.insert(photo);
        return photo;
    }

    @Transactional(rollbackFor = IOException.class)
    void keepDiagnosis(String photoId, DiagnosisDto d) throws IOException {
        JobPhoto photo = photos.findById(photoId);
        if (photo != null && d != null) {
            Map<String, Object> m = new java.util.LinkedHashMap<String, Object>();
            m.put("issue", d.issue());
            m.put("severity", d.severity());
            m.put("likelyCause", d.likelyCause());
            m.put("recommendedAction", d.recommendedAction());
            m.put("parts", d.parts());
            m.put("confidence", Integer.valueOf(d.confidence()));
            m.put("safetyNote", d.safetyNote());
            m.put("source", d.source());
            photo.setDiagnosis(Json.write(m));
            photos.save(photo);
        }
    }

    static DiagnosisDto readDiagnosis(String json) {
        if (json == null || json.length() == 0) {
            return null;
        }
        try {
            Map m = Json.parseObject(json);
            List<String> parts = new ArrayList<String>();
            Object p = m.get("parts");
            if (p instanceof List) {
                for (Object o : (List) p) {
                    parts.add(String.valueOf(o));
                }
            }
            Object c = m.get("confidence");
            return new DiagnosisDto(text(m, "issue"), text(m, "severity"), text(m, "likelyCause"),
                    text(m, "recommendedAction"), parts, c instanceof Number ? ((Number) c).intValue() : 0,
                    text(m, "safetyNote"), text(m, "source"));
        } catch (IOException bad) {
            return null;
        }
    }

    private static String text(Map m, String key) {
        Object v = m.get(key);
        return v == null ? "" : String.valueOf(v);
    }

    @Transactional(readOnly = true)
    public List<PhotoDto> photos(UserDto user, String id) throws IOException {
        reachable(user, id);
        List<PhotoDto> out = new ArrayList<PhotoDto>();
        for (JobPhoto p : photos.ofJob(id)) {
            out.add(new PhotoDto(p.getId(), id, p.getTakenAt(), p.getNote(), evidence.base64(p.getData()),
                    readDiagnosis(p.getDiagnosis())));
        }
        return out;
    }

    /// What the assistant is told about a job.
    @Transactional(readOnly = true)
    public JobContext context(UserDto user, String id) {
        Job job = reachable(user, id);
        Site site = sites.findById(job.getSiteId());
        JobContext c = new JobContext();
        c.jobId = job.getId();
        c.title = job.getTitle();
        c.kind = job.getKind();
        c.description = job.getDescription();
        c.notes = job.getNotes();
        c.technician = nameOf(job.getTechId());
        if (site != null) {
            c.site = site.getName();
            c.customer = site.getCustomer();
            c.assetType = site.getAssetType();
            c.assetModel = site.getAssetModel();
        }
        for (JobCheck k : checks.ofJob(id)) {
            c.checklist.add(new CheckDto(k.getOrdinal(), k.getLabel(), k.getResult(), k.getNote()));
        }
        for (JobPhoto p : photos.ofJob(id)) {
            DiagnosisDto d = readDiagnosis(p.getDiagnosis());
            if (d != null) {
                c.diagnoses.add(d);
            }
            if (p.getNote().length() > 0) {
                c.photoNotes.add(p.getNote());
            }
        }
        return c;
    }

    public ReportDto draftReport(UserDto user, String id) {
        return diagnostician.report(context(user, id));
    }

    /// The customer signs. The report as it stands is hashed with the
    /// signature's own facts, and both are kept.
    public SignatureDto sign(UserDto user, String id, SignatureDto wanted) throws IOException {
        if (wanted == null || wanted.png() == null) {
            throw new ResponseStatusException(400, "No signature");
        }
        byte[] png = picture(wanted.png());
        if (png.length < Work.MIN_SIGNATURE) {
            throw new ResponseStatusException(400, "No signature");
        }
        if (png.length > Work.MAX_SIGNATURE) {
            throw new ResponseStatusException(413, "That signature is too large");
        }
        if (wanted.signerName() == null || wanted.signerName().trim().length() == 0
                || wanted.signerName().trim().length() > 120) {
            throw new ResponseStatusException(400, "Who is signing?");
        }
        checkPosition(wanted.lat(), wanted.lng());
        Signature s = new Signature();
        s.setJobId(id);
        s.setSignerName(wanted.signerName().trim());
        s.setSignedAt(System.currentTimeMillis());
        s.setLat(wanted.lat());
        s.setLng(wanted.lng());
        // Before anything is stored, and again with the row.
        checkSignature(user, id, s.getSignerName(), png.length);
        s.setPng(evidence.store(png));
        try {
            storeSignature(user, id, s);
        } catch (PersistenceException error) {
            throw signedMeanwhile(error);
        } catch (TransactionException error) {
            // The row is written as the transaction ends, so this is the usual one.
            throw signedMeanwhile(error);
        }
        return new SignatureDto(id, s.getSignerName(), wanted.png(), s.getSignedAt(), s.getLat(), s.getLng(),
                s.getReportHash(), true);
    }

    /// What the caller is told when storing a signature failed: a job has one, so
    /// a second row means that somebody else signed since it was checked.
    static RuntimeException signedMeanwhile(RuntimeException error) {
        return DataIntegrityViolationException.isCauseOf(error)
                ? new ResponseStatusException(409, "This job is already signed") : error;
    }

    @Transactional(rollbackFor = IOException.class)
    void storeSignature(UserDto user, String id, Signature s) throws IOException {
        Job job = checkSignature(user, id, s.getSignerName(), Work.sizeOf(s.getPng()));
        s.setReportHash(seal(job, s));
        signatures.insert(s);
        // So that of two who sign and change the record at once, one is refused.
        // A signature from a phone does not touch its job: there a change made
        // here at the same moment shows, as the record then reads as altered.
        job.setUpdatedAt(System.currentTimeMillis());
        jobs.save(job);
    }

    @Transactional(readOnly = true)
    Job checkSignature(UserDto user, String id, String signer, int size) {
        Job job = reachable(user, id);
        String refused = Work.refuseSignature(job, checks.ofJob(id), signatures.existsById(id), signer, size);
        if (refused != null) {
            throw new ResponseStatusException(409, refused);
        }
        return job;
    }

    private String seal(Job job, Signature s) throws IOException {
        return Work.seal(job, checks.ofJob(job.getId()), photos.ofJob(job.getId()), s);
    }

    /// The stored signature, and whether the record still hashes to it.
    @Transactional(readOnly = true)
    public SignatureDto signature(UserDto user, String id) throws IOException {
        Job job = reachable(user, id);
        Signature s = signatures.findById(id);
        if (s == null) {
            throw new ResponseStatusException(404, "Not signed yet");
        }
        boolean verified = Work.isSealed(job, checks.ofJob(id), photos.ofJob(id), s);
        return new SignatureDto(id, s.getSignerName(), evidence.base64(s.getPng()), s.getSignedAt(), s.getLat(),
                s.getLng(), s.getReportHash(), verified);
    }
}
