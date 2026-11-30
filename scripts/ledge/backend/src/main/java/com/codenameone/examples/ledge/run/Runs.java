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
package com.codenameone.examples.ledge.run;

import com.codename1.backend.Crypto;
import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Scheduled;
import com.codename1.backend.annotations.Transactional;
import com.codename1.orm.repository.PageRequest;
import com.codename1.gaming.platformer.Replay;
import com.codenameone.examples.ledge.Clock;
import com.codenameone.examples.ledge.Ids;
import com.codenameone.examples.ledge.admin.Flags;
import com.codenameone.examples.ledge.api.RunDto;
import com.codenameone.examples.ledge.api.RunResultDto;
import com.codenameone.examples.ledge.api.RunTicketDto;
import com.codenameone.examples.ledge.domain.Profile;
import com.codenameone.examples.ledge.domain.RunTicket;
import com.codenameone.examples.ledge.domain.ScoreRun;
import com.codenameone.examples.ledge.levels.LevelPack;
import com.codenameone.examples.ledge.levels.Scoring;
import com.codenameone.examples.ledge.progress.Progress;
import com.codenameone.examples.ledge.domain.Attempt;
import com.codenameone.examples.ledge.repository.AttemptRepository;
import com.codenameone.examples.ledge.repository.ProfileRepository;
import com.codenameone.examples.ledge.repository.RunTicketRepository;
import com.codenameone.examples.ledge.repository.ScoreRunRepository;
import java.io.IOException;
import java.time.Instant;
import java.util.List;

/// Tickets and results.
///
/// The server plays every submitted run again. The game is deterministic, so
/// the level, the ticket's seed and the recorded input decide the outcome
/// completely: the score, time and stars a player is credited with are the
/// ones the replay produced, never numbers the client sent. What the client
/// claims (ticks and the final state hash) only has to agree with it.
@Component
public class Runs {
    /// How long a ticket stays good: longer than any run (`Scoring.MAX_TICKS`
    /// is ten minutes) plus a pause and a slow network.
    public static final long TICKET_MILLIS = 2L * 60 * 60 * 1000;
    /// Coins per run: the coins collected in it, at most this many.
    public static final int MAX_COINS = 100;

    /// How many failed runs a player may leave on one level an hour.
    static final int ATTEMPTS_PER_HOUR = 6;

    /// How long a failed run is kept for the death map.
    static final long ATTEMPT_DAYS = 30;
    /// Extra coins for playing the daily.
    public static final int DAILY_BONUS = 5;
    /// A run this much faster than the shipped solver's is held for review.
    public static final double FLOOR_RATIO = 0.6;
    /// The longest log the `TEXT` column takes on every database (MySQL's is
    /// 65,535 bytes; logs are ASCII).
    static final int MAX_STORED_LOG = Math.min(Scoring.MAX_LOG_CHARS, 65535);

    private static int[] floors;

    private final RunTicketRepository tickets;
    private final ScoreRunRepository runs;
    private final ProfileRepository profiles;
    private final DailySeeds seeds;
    private final Boards boards;
    private final Flags flags;
    private final AttemptRepository attempts;

    public Runs(RunTicketRepository tickets, ScoreRunRepository runs, ProfileRepository profiles,
            DailySeeds seeds, Boards boards, Flags flags, AttemptRepository attempts) {
        this.attempts = attempts;
        this.tickets = tickets;
        this.runs = runs;
        this.profiles = profiles;
        this.seeds = seeds;
        this.boards = boards;
        this.flags = flags;
    }

    /// Issues a ticket for a level id, or for `daily`: today's level on
    /// today's seed.
    @Transactional(rollbackFor = IOException.class)
    public RunTicketDto start(String username, String level) throws IOException {
        long now = Clock.now();
        boolean daily = Modes.DAILY.equalsIgnoreCase(level);
        int index = daily ? Scoring.dailyLevel(Clock.dayOf(now) / Clock.DAY) : Modes.level(level);
        RunTicket t = new RunTicket();
        t.setToken(Ids.next());
        t.setUsername(username);
        t.setLevel(LevelPack.IDS[index]);
        t.setDaily(daily);
        t.setSeed(daily ? seeds.seedOf(now) : randomSeed());
        t.setExpiresAt(Instant.ofEpochMilli(now + TICKET_MILLIS));
        tickets.insert(t);
        return new RunTicketDto(t.getToken(), t.getLevel(), daily, t.getSeed(), t.getExpiresAt().toEpochMilli());
    }

    private static long randomSeed() throws IOException {
        byte[] b = Crypto.randomBytes(8);
        long seed = 0;
        for (int i = 0; i < 8; i++) {
            seed = (seed << 8) | (b[i] & 0xff);
        }
        // 52 bits: a seed travels as a JSON number, and a client whose parser
        // reads numbers as doubles would round anything wider -- the run would
        // then be played on a different seed than the one it is checked on.
        return seed & DailySeeds.SEED_MASK;
    }

    /// Takes a finished run. A refusal for a reason the player can do nothing
    /// about (a stale or reused ticket) is a 4xx; a run the replay does not
    /// confirm is answered `accepted=false` with the reason, because the app
    /// shows it. Either way the ticket is spent.
    @Transactional(rollbackFor = IOException.class)
    public RunResultDto submit(String username, RunDto run) throws IOException {
        if (run == null || run.token() == null) {
            throw new ResponseStatusException(400, "No run");
        }
        RunTicket t = tickets.findById(run.token());
        if (t == null || !t.getUsername().equals(username)) {
            throw new ResponseStatusException(404, "Unknown ticket");
        }
        if (t.isUsed()) {
            throw new ResponseStatusException(409, "That ticket was already used");
        }
        if (t.getExpiresAt().toEpochMilli() < Clock.now()) {
            throw new ResponseStatusException(410, "That ticket has expired");
        }
        // Spent before anything else, and by a conditional update, so a second
        // submit racing this one finds it used even before this commits.
        if (tickets.use(t.getToken()) == 0) {
            throw new ResponseStatusException(409, "That ticket was already used");
        }
        int index = LevelPack.indexOf(t.getLevel());
        long issued = t.getExpiresAt().toEpochMilli() - TICKET_MILLIS;
        if (t.isDaily() && Clock.dayOf(issued) != Clock.dayOf(Clock.now())) {
            // A daily's level and seed are the day it was issued on; finished
            // after midnight it would count towards the next day's board.
            return refused(username, index, "That daily challenge has ended");
        }
        String log = run.log();
        Replay.Result r = log == null || log.length() > MAX_STORED_LOG ? null
                : Scoring.replay(index, t.getSeed(), log);
        if (r == null) {
            return refused(username, index, "That run could not be replayed");
        }
        if (!r.isComplete()) {
            attempt(username, index, t.getSeed(), log, r, Clock.now());
            return refused(username, index, "That run does not reach the exit");
        }
        if (r.getTicks() != run.ticks() || r.getHash() != run.hash()) {
            return refused(username, index, "That run does not replay to the result it claims");
        }
        // Ledge's levels draw nothing from the world's Rng, so a run replays
        // the same on any seed and a ghost's log could be submitted again on
        // a fresh ticket. Refusing an exact copy would not help -- one idle
        // tick more makes it a different log -- so the defence is the board
        // itself: a copy scores exactly what the original did, never more, a
        // tie ranks the earlier run first, and it pays no coins unless it is
        // the submitter's own new best. A level that wants copies to fail
        // draws on the seed (AIBrain.Chance, a hazard's phase).
        // Game time cannot run ahead of the wall clock: the run cannot have
        // lasted longer than the ticket has existed.
        long elapsed = (Clock.now() - issued) / 1000 + 5;
        long seconds = r.getTicks() / Scoring.TICKS_PER_SECOND;
        if (seconds > elapsed) {
            return refused(username, index,
                    "That run lasts " + seconds + " seconds, but it started " + elapsed + " seconds ago");
        }
        return record(username, index, t.isDaily(), t.getSeed(), log, r, Clock.now());
    }

    /// Keeps a run that died short of the exit, for the death map. One that
    /// never died tells the map nothing and is not kept, and a player leaves
    /// at most [#ATTEMPTS_PER_HOUR] an hour on a level, so neither the table
    /// nor the map can be filled by one account dying on purpose.
    public void attempt(String username, int index, long seed, String log, Replay.Result result, long when)
            throws IOException {
        if (result == null || result.getDeaths() == 0) {
            return;
        }
        if (attempts.countSince(username, LevelPack.IDS[index],
                Instant.ofEpochMilli(when - 3600000L)).longValue() >= ATTEMPTS_PER_HOUR) {
            return;
        }
        Attempt a = new Attempt();
        a.setId(Ids.next());
        a.setUsername(username);
        a.setLevel(LevelPack.IDS[index]);
        a.setSeed(seed);
        a.setLog(log);
        a.setCreatedAt(Instant.ofEpochMilli(when));
        attempts.insert(a);
    }

    private RunResultDto refused(String username, int index, String message) {
        return new RunResultDto(false, false, false, 0, 0, 0, best(username, index), 0, 0, message);
    }

    /// Stores a replayed, finished run and pays for it. Also how the demo data
    /// is written, with a `when` in the past.
    @Transactional(rollbackFor = IOException.class)
    public RunResultDto record(String username, int index, boolean daily, long seed, String log,
            Replay.Result result, long when) throws IOException {
        if (profiles.hold(username) == 0) {
            throw new ResponseStatusException(404, "No such account");
        }
        Profile p = profile(username);
        String level = LevelPack.IDS[index];
        long score = Scoring.points(index, result);
        int stars = Scoring.stars(index, result);
        long before = best(username, index);
        ScoreRun r = new ScoreRun();
        r.setId(Ids.next());
        r.setUsername(username);
        r.setLevel(level);
        r.setDaily(daily);
        r.setScore(score);
        r.setTicks(result.getTicks());
        r.setStars(stars);
        r.setSeed(seed);
        r.setLog(log);
        r.setDay(Clock.dayOf(when));
        r.setCreatedAt(Instant.ofEpochMilli(when));
        boolean firstDaily = daily && runs.dailiesOn(username, r.getDay()).longValue() == 0;
        runs.insert(r);
        boolean newBest = !daily && score > before;
        // Coins are paid for a new best of a level and for the first daily of
        // the day, never for replaying a level already beaten: the economy is
        // bounded, as the shop's ad rewards are.
        int coins = (newBest || firstDaily ? Math.min(MAX_COINS, Math.max(0, result.getCoins())) : 0)
                + (firstDaily ? DAILY_BONUS : 0);
        p.setCoins(p.getCoins() + coins);
        p.setProgress(Progress.raise(p.getProgress(), index, stars));
        if (daily && score > p.getBestDaily()) {
            p.setBestDaily(score);
        }
        p.setRuns(p.getRuns() + 1);
        p.setLastSeen(Instant.ofEpochMilli(Math.max(when, p.getLastSeen().toEpochMilli())));
        boolean flagged = result.getTicks() < floor(index);
        if (flagged) {
            p.setFlagged(true);
        }
        profiles.save(p);
        if (flagged) {
            flags.file(p, r, "Faster than the solver");
        }
        return new RunResultDto(true, flagged, newBest, score, result.getTicks(), stars,
                daily ? p.getBestDaily() : Math.max(before, score),
                daily ? 0 : boards.rank(username, level), coins, newBest ? "New best!" : "Run saved");
    }

    /// The fewest ticks a run of level `index` may take before it is held for
    /// review: [#FLOOR_RATIO] of the shipped demo's time. Worked out once.
    static int floor(int index) {
        int[] f = floors;
        if (f == null) {
            f = new int[LevelPack.IDS.length];
            for (int i = 0; i < f.length; i++) {
                String demo = LevelPack.demo(i);
                Replay.Result r = demo.length() == 0 ? null : Scoring.replay(i, 1, demo);
                f[i] = r == null || !r.isComplete() ? 0 : (int) (r.getTicks() * FLOOR_RATIO);
            }
            floors = f;
        }
        return f[index];
    }

    /// Works a player's progress and daily best out again from their standing
    /// runs, after an admin struck some.
    @Transactional(rollbackFor = IOException.class)
    public void recomputeBests(String username) {
        Profile p = profile(username);
        String progress = Progress.EMPTY;
        long daily = 0;
        for (ScoreRun r : runs.of(username)) {
            progress = Progress.raise(progress, LevelPack.indexOf(r.getLevel()), r.getStars());
            if (r.isDaily()) {
                daily = Math.max(daily, r.getScore());
            }
        }
        p.setProgress(progress);
        p.setBestDaily(daily);
        profiles.save(p);
    }

    /// Clears the tickets nobody came back for.
    @Scheduled(fixedDelay = 600000, initialDelay = 600000)
    @Transactional
    public void sweep() throws IOException {
        tickets.deleteByExpiresAtLessThan(Instant.ofEpochMilli(Clock.now() - Clock.DAY));
        attempts.prune(Instant.ofEpochMilli(Clock.now() - ATTEMPT_DAYS * Clock.DAY));
    }

    /// The player's best standing score on level `index`, 0 for none.
    long best(String username, int index) {
        if (index < 0) {
            return 0;
        }
        List<ScoreRun> mine = runs.bestOf(username, LevelPack.IDS[index], new PageRequest(0, 1));
        return mine.isEmpty() ? 0 : mine.get(0).getScore();
    }

    private Profile profile(String username) {
        Profile p = profiles.findById(username);
        if (p == null) {
            throw new ResponseStatusException(404, "No such account");
        }
        return p;
    }
}
