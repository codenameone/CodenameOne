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
package com.codenameone.examples.fieldline.domain;

import com.codename1.security.Hash;
import com.codenameone.examples.fieldline.api.CheckDto;
import com.codenameone.examples.fieldline.api.JobDto;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// The rules of the work in the field, once for the phone and the server.
///
/// A technician's phone works on its own copy of their jobs, with or without a
/// network, so it applies these rules itself: it says at once that a checklist
/// is not finished. The server applies them again to whatever a phone sends,
/// because it cannot know what the phone's program is. Being the same code,
/// the two never disagree about anything but the facts.
///
/// The `refuse` methods answer what stands in the way, in words the user can
/// read, or null when nothing does.
public final class Work {
    public static final int MAX_PHOTOS = 24;
    /// The largest photo and the largest signature, in bytes.
    public static final int MAX_PHOTO = 1500000;
    public static final int MAX_SIGNATURE = 300000;
    /// No picture with a line in it is smaller, in bytes.
    public static final int MIN_SIGNATURE = 75;
    public static final int MAX_NOTE = 500;
    public static final int MAX_NOTES = 2000;
    public static final int MAX_SIGNER = 120;
    public static final String INCOMPLETE = "Something is missing from that change";
    /// The length of a SHA-256 in hexadecimal digits.
    private static final int HASH = 64;
    private static final String[] FLOW = {Catalog.UNASSIGNED, Catalog.SCHEDULED, Catalog.EN_ROUTE,
        Catalog.ON_SITE, Catalog.COMPLETED};

    private Work() {
    }

    // ----------------------------------------------------------- the status

    /// A job moves forward only, and is finished with every line answered and,
    /// for an inspection, the customer's signature.
    public static String refuseStatus(Job job, String to, List<JobCheck> checks, boolean signed) {
        String from = job.getStatus();
        if (Catalog.isHeld(from)) {
            return "That job is on hold";
        }
        int target = order(to);
        if (target < 0 || target <= order(from) || Catalog.CANCELLED.equals(from)) {
            return "This job cannot go to that step any more";
        }
        if (job.getTechId().length() == 0) {
            return "Assign the job first";
        }
        if (Catalog.COMPLETED.equals(to)) {
            String open = refuseOpen(checks);
            if (open != null) {
                return open;
            }
            if (Catalog.INSPECTION.equals(job.getKind()) && !signed) {
                return "An inspection needs the customer's signature";
            }
        }
        return null;
    }

    private static String refuseOpen(List<JobCheck> checks) {
        for (JobCheck check : checks) {
            if (check.getResult().length() == 0) {
                return "Answer every checklist line first: " + check.getLabel();
            }
        }
        return null;
    }

    private static int order(String status) {
        for (int iter = 0; iter < FLOW.length; iter++) {
            if (FLOW[iter].equals(status)) {
                return iter;
            }
        }
        return -1;
    }

    /// Whether these are a place on earth; 0, 0 is one that is not known.
    public static boolean isPosition(double lat, double lng) {
        return lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180;
    }

    /// Moves a job to a status [#refuseStatus] has allowed. Arriving records
    /// the time, and a check-in far from the site goes into the notes: it is
    /// not refused -- GPS indoors is poor -- but it is on the record. Notes with no
    /// room for the line stay as they are: what somebody wrote is not cut for it.
    public static void move(Job job, Site site, String to, double lat, double lng, long now) {
        if (Catalog.ON_SITE.equals(to) || Catalog.COMPLETED.equals(to) && job.getActualStart() == 0) {
            job.setActualStart(now);
            if (site != null && (lat != 0 || lng != 0)) {
                double km = distanceKm(lat, lng, site.getLat(), site.getLng());
                if (km > 0.5) {
                    String line = "Checked in " + Math.round(km * 10) / 10.0 + " km from the site.";
                    String notes = job.getNotes().length() == 0 ? line : job.getNotes() + "\n" + line;
                    if (notes.length() <= MAX_NOTES) {
                        job.setNotes(notes);
                    }
                }
            }
        }
        if (Catalog.COMPLETED.equals(to)) {
            job.setActualEnd(now);
        }
        job.setStatus(to);
    }

    public static double distanceKm(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double turn = lng2 - lng1;
        if (turn > 180) {
            turn -= 360;
        } else if (turn < -180) {
            // The short way round, over the date line.
            turn += 360;
        }
        double dLng = Math.toRadians(turn) * Math.cos(Math.toRadians((lat1 + lat2) / 2));
        return 6371.0 * Math.sqrt(dLat * dLat + dLng * dLng);
    }

    // ----------------------------------------------------------- the record

    /// A signed or completed job's record is closed: a change would break the
    /// signature.
    public static String refuseChange(Job job, boolean signed) {
        return signed || Catalog.COMPLETED.equals(job.getStatus())
                ? "This job is signed off; its record is closed" : null;
    }

    public static String refuseAnswer(String result) {
        return result == null ? INCOMPLETE : result.length() == 0 || Catalog.PASS.equals(result) || Catalog.FAIL.equals(result)
                || Catalog.NA.equals(result) ? null : "A result is PASS, FAIL or NA";
    }

    public static String notes(String text) {
        return cut(text, MAX_NOTES);
    }

    public static String note(String text) {
        return cut(text, MAX_NOTE);
    }

    /// What was not cut as [#notes] and [#note] do. Null has no meaning in any of
    /// the texts a technician writes.
    public static String refuseNotes(String text) {
        return refuseText(text, MAX_NOTES);
    }

    public static String refuseNote(String text) {
        return refuseText(text, MAX_NOTE);
    }

    private static String refuseText(String text, int length) {
        return text == null ? INCOMPLETE
                : text.length() > length ? "That note is too long; keep it to " + length + " characters" : null;
    }

    private static String cut(String text, int length) {
        String out = text == null ? "" : text.trim();
        if (out.length() <= length) {
            return out;
        }
        // Never half of a character made of two.
        return out.substring(0, isLow(out.charAt(length)) ? length - 1 : length);
    }

    /// Whether this is the second half of a character made of two.
    private static boolean isLow(char c) {
        return c >= 0xDC00 && c <= 0xDFFF;
    }

    /// @param count how many photos the job has already
    public static String refusePhoto(Job job, boolean signed, long count, int size) {
        String closed = refuseChange(job, signed);
        if (closed != null) {
            return closed;
        }
        if (count >= MAX_PHOTOS) {
            return "A job keeps at most " + MAX_PHOTOS + " photos";
        }
        if (size <= 0) {
            return "No photo";
        }
        return size > MAX_PHOTO ? "That photo is too large; send it at most 1.5 MB" : null;
    }

    /// Signing closes the record, so a line still open then could never be
    /// answered, nor the job finished.
    public static String refuseSignature(Job job, List<JobCheck> checks, boolean signed, String signer, int size) {
        if (size < MIN_SIGNATURE) {
            return "No signature";
        }
        if (size > MAX_SIGNATURE) {
            return "That signature is too large";
        }
        String nobody = refuseSigner(signer);
        if (nobody != null) {
            return nobody;
        }
        if (signed) {
            return "This job is already signed";
        }
        return Catalog.ON_SITE.equals(job.getStatus()) ? refuseOpen(checks) : "The customer signs while you are on site";
    }

    public static String refuseSigner(String signer) {
        if (signer == null || signer.trim().length() == 0) {
            return "Who is signing?";
        }
        return signer.length() > MAX_SIGNER ? "That name is too long; keep it to " + MAX_SIGNER + " characters" : null;
    }

    /// Whether `data` refers to a file, as opposed to being one in Base64: the
    /// SHA-256 of the content, a dot and its size. The size has no more than the
    /// digits of an int and no zero in front, or the file could not be fetched.
    public static boolean isReference(String data) {
        if (data == null || data.length() < HASH + 2 || data.length() > HASH + 11 || data.charAt(HASH) != '.'
                || data.charAt(HASH + 1) == '0') {
            return false;
        }
        for (int iter = 0; iter < data.length(); iter++) {
            char c = data.charAt(iter);
            if (iter != HASH && (c < '0' || c > '9') && (iter > HASH || c < 'a' || c > 'f')) {
                return false;
            }
        }
        return true;
    }

    /// The size a reference tells, 0 for what is none.
    public static int sizeOf(String reference) {
        if (!isReference(reference)) {
            return 0;
        }
        long size = 0;
        for (int iter = HASH + 1; iter < reference.length(); iter++) {
            size = size * 10 + reference.charAt(iter) - '0';
        }
        return size > Integer.MAX_VALUE ? 0 : (int) size;
    }

    /// The hash that seals a record as it reads now: of one fact a line, in a
    /// fixed order, so the same record always reads the same. What somebody wrote
    /// goes with its length, or a note could pass for the lines that follow it.
    /// The assistant's diagnosis is not in it, which can come after the customer
    /// has signed.
    public static String seal(Job job, List<JobCheck> checks, List<JobPhoto> photos, Signature s)
            throws IOException {
        StringBuilder out = new StringBuilder("fieldline-report-v2\n");
        text(out, "job", job.getId());
        text(out, "title", job.getTitle());
        text(out, "site", job.getSiteId());
        text(out, "tech", job.getTechId());
        out.append("arrived=").append(job.getActualStart()).append('\n');
        for (JobCheck c : checks) {
            out.append("check=").append(c.getOrdinal()).append('\n');
            text(out, "label", c.getLabel());
            text(out, "result", c.getResult());
            text(out, "note", c.getNote());
        }
        for (JobPhoto p : photos) {
            text(out, "photo", p.getId());
            text(out, "note", p.getNote());
            text(out, "picture", picture(p.getData()));
        }
        text(out, "notes", job.getNotes());
        text(out, "signer", s.getSignerName());
        out.append("at=").append(s.getSignedAt()).append('\n');
        out.append("where=").append(Math.round(s.getLat() * 100000)).append(',')
                .append(Math.round(s.getLng() * 100000)).append('\n');
        text(out, "signature", picture(s.getPng()));
        return hash(out.toString());
    }

    /// Whether the record reads as it did when it was signed.
    public static boolean isSealed(Job job, List<JobCheck> checks, List<JobPhoto> photos, Signature s)
            throws IOException {
        return seal(job, checks, photos, s).equals(s.getReportHash())
                || firstSeal(job, checks, photos, s).equals(s.getReportHash());
    }

    private static void text(StringBuilder out, String name, String value) {
        out.append(name).append('=').append(value.length()).append(':').append(value).append('\n');
    }

    /// A reference is a hash of the picture already.
    private static String picture(String data) throws IOException {
        return isReference(data) ? data : hash(data);
    }

    private static String hash(String text) throws IOException {
        return Hash.toHex(Hash.sha256(text.getBytes("UTF-8")));
    }

    /// The seal of the records signed before [#seal] covered the pictures, the
    /// notes under them and the wording of the checklist.
    private static String firstSeal(Job job, List<JobCheck> checks, List<JobPhoto> photos, Signature s)
            throws IOException {
        StringBuilder out = new StringBuilder("fieldline-report-v1\n");
        out.append("job=").append(job.getId()).append('\n');
        out.append("title=").append(job.getTitle()).append('\n');
        out.append("site=").append(job.getSiteId()).append('\n');
        out.append("tech=").append(job.getTechId()).append('\n');
        out.append("arrived=").append(job.getActualStart()).append('\n');
        for (JobCheck c : checks) {
            out.append("check.").append(c.getOrdinal()).append('=').append(c.getResult()).append('|')
                    .append(c.getNote()).append('\n');
        }
        for (JobPhoto p : photos) {
            out.append("photo=").append(p.getId()).append('\n');
        }
        out.append("notes=").append(job.getNotes().replace('\n', ' ')).append('\n');
        out.append("signer=").append(s.getSignerName()).append('\n');
        out.append("at=").append(s.getSignedAt()).append('\n');
        out.append("where=").append(Math.round(s.getLat() * 100000)).append(',')
                .append(Math.round(s.getLng() * 100000)).append('\n');
        out.append("png=");
        if (isReference(s.getPng())) {
            // It is a hash of the picture already.
            out.append(s.getPng());
        } else {
            out.append(s.getPng().length()).append(':').append(s.getPng().hashCode());
        }
        return hash(out.toString());
    }

    // ------------------------------------------------------------- a screen

    /// A job as the screens and the REST contract show it.
    ///
    /// @param checks null for a list of jobs, which has no room for them
    public static JobDto describe(Job job, Site site, String techName, List<JobCheck> checks, int photos,
            boolean signed) {
        List<CheckDto> list = new ArrayList<CheckDto>();
        if (checks != null) {
            for (JobCheck c : checks) {
                list.add(new CheckDto(c.getOrdinal(), c.getLabel(), c.getResult(), c.getNote()));
            }
        }
        Site at = site == null ? new Site() : site;
        return new JobDto(job.getId(), job.getTitle(), job.getKind(), job.getStatus(), job.getPriority(),
                job.getSiteId(), at.getName(), at.getAddress(), at.getLat(), at.getLng(), at.getCustomer(),
                at.getContactPhone(), at.getAssetType(), at.getAssetModel(), job.getDescription(),
                job.getDurationMinutes(), Catalog.split(job.getSkills()), job.getWindowStart(),
                job.getWindowEnd(), job.getTechId(), techName == null ? "" : techName,
                job.getPlannedStart(), job.getPlannedEnd(), job.getTravelBefore(), job.getSequence(),
                job.getActualStart(), job.getActualEnd(), list, photos, signed, job.getNotes(),
                job.getDueAt(), Catalog.split(job.getCertifications()), job.getAfterJobId(),
                Catalog.split(job.getExcludedTechs()),
                site == null ? "" : Catalog.territoryOf(site.getLat(), site.getLng()),
                job.getUnassignedReason());
    }

    /// The id of one line of a job's checklist.
    public static String checkId(String jobId, int ordinal) {
        return jobId + ":" + ordinal;
    }

    /// The job a line of a checklist belongs to, from the id of the line.
    public static String jobOfCheck(String checkId) {
        int end = checkId.lastIndexOf(':');
        return end < 0 ? checkId : checkId.substring(0, end);
    }

    /// Whether a day is worth showing: any live job makes it so, and today
    /// also finished work, so the technician sees what they did.
    public static boolean hasWork(List<Job> day, boolean today) {
        for (Job job : day) {
            if (!Catalog.CANCELLED.equals(job.getStatus())
                    && (today || !Catalog.COMPLETED.equals(job.getStatus()))) {
                return true;
            }
        }
        return false;
    }
}
