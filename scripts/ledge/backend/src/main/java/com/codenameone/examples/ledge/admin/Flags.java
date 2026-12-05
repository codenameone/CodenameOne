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
package com.codenameone.examples.ledge.admin;

import com.codename1.appkit.server.Text;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Transactional;
import com.codename1.orm.repository.PageRequest;
import com.codenameone.examples.ledge.Ids;
import com.codenameone.examples.ledge.api.FlagDto;
import com.codenameone.examples.ledge.domain.Flag;
import com.codenameone.examples.ledge.domain.Profile;
import com.codenameone.examples.ledge.domain.ScoreRun;
import com.codenameone.examples.ledge.repository.FlagRepository;
import com.codenameone.examples.ledge.repository.ProfileRepository;
import com.codenameone.examples.ledge.repository.ScoreRunRepository;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/// Runs held for a person's look. A flagged run stays on the boards until an
/// admin decides: a remarkable run is usually a good player, and taking it
/// down on arithmetic alone would punish exactly them.
@Component
public class Flags {
    public static final String KEEP = "KEEP";
    public static final String REMOVE = "REMOVE";

    private final FlagRepository flags;
    private final ProfileRepository profiles;
    private final ScoreRunRepository runs;

    public Flags(FlagRepository flags, ProfileRepository profiles, ScoreRunRepository runs) {
        this.flags = flags;
        this.profiles = profiles;
        this.runs = runs;
    }

    /// Files a flag for `run`, inside the caller's transaction.
    public Flag file(Profile p, ScoreRun run, String reason) throws IOException {
        Flag f = new Flag();
        f.setId(Ids.next());
        f.setUsername(p.getUsername());
        f.setRunId(run.getId());
        f.setLevel(run.getLevel());
        f.setScore(run.getScore());
        f.setTicks(run.getTicks());
        f.setReason(reason);
        f.setCreatedAt(run.getCreatedAt());
        f.setPending(true);
        flags.insert(f);
        return f;
    }

    /// Holds a player's latest standing run for review by hand, as a report
    /// from other players would.
    @Transactional(rollbackFor = IOException.class)
    public void report(String username, String reason) throws IOException {
        Profile p = profiles.findById(username);
        // One row, not every run they ever stored.
        List<ScoreRun> theirs = runs.newestOf(username, new PageRequest(0, 1));
        if (p == null || theirs.isEmpty()) {
            throw new ResponseStatusException(404, "Nothing to report");
        }
        p.setFlagged(true);
        profiles.save(p);
        file(p, theirs.get(0), reason);
    }

    @Transactional(readOnly = true)
    public List<FlagDto> list(boolean open) {
        List<FlagDto> out = new ArrayList<FlagDto>();
        for (Flag f : flags.inState(open, new PageRequest(0, 200))) {
            out.add(toDto(f));
        }
        return out;
    }

    /// Closes a flag. REMOVE strikes the run; the caller recomputes the
    /// player's bests, which needs [com.codenameone.examples.ledge.run.Runs].
    @Transactional(rollbackFor = IOException.class)
    public Flag resolve(String admin, String id, String verdict) throws IOException {
        String v = Text.oneOf(verdict, new String[] {KEEP, REMOVE}, "", "the verdict");
        Flag f = flags.findById(id);
        if (f == null) {
            throw new ResponseStatusException(404, "No such flag");
        }
        if (!f.isPending()) {
            throw new ResponseStatusException(409, "That flag is already closed");
        }
        f.setPending(false);
        f.setResolvedBy(admin);
        flags.save(f);
        if (REMOVE.equalsIgnoreCase(v)) {
            ScoreRun r = runs.findById(f.getRunId());
            if (r != null && !r.isStruck()) {
                r.setStruck(true);
                runs.save(r);
            }
        }
        // The player stays marked while anything about them is still open.
        Profile p = profiles.findById(f.getUsername());
        if (p != null && flags.countByUsernameAndPendingTrue(p.getUsername()) == 0) {
            p.setFlagged(false);
            profiles.save(p);
        }
        return f;
    }

    public long open() {
        return flags.countByPendingTrue();
    }

    public FlagDto toDto(Flag f) {
        Profile p = profiles.findById(f.getUsername());
        return new FlagDto(f.getId(), f.getUsername(), p == null ? f.getUsername() : p.getDisplayName(),
                f.getLevel(), f.getScore(), f.getTicks(), f.getReason(),
                f.getCreatedAt().toEpochMilli(), f.isPending());
    }
}
