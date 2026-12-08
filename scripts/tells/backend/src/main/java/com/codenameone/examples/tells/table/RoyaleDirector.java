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
package com.codenameone.examples.tells.table;

import com.codename1.backend.Crypto;
import com.codename1.backend.annotations.Component;
import com.codename1.backend.annotations.Scheduled;
import com.codenameone.examples.tells.Clock;
import com.codenameone.examples.tells.api.ScoreBounds;
import com.codenameone.examples.tells.poker.Bot;
import com.codenameone.examples.tells.poker.Personality;
import com.codenameone.examples.tells.poker.SeededRandom;
import com.codenameone.examples.tells.run.Runs;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Runs every online game: the royale lobby, private tables, and the clock
/// that drives them.
///
/// All game state is in memory and guarded by one lock. A server restart
/// ends the games in progress; the royale is a ten-minute game, and that is
/// the trade this sample makes against persisting every hand. Anything that
/// leaves the process -- a socket frame, a result in the database -- happens
/// after the lock is released, so a slow phone or a slow database never
/// holds up a table.
@Component
public class RoyaleDirector {
    /// The names bots are given, with the style each plays. They are table
    /// characters: the humor is in who you are losing to.
    private static final String[] BOT_NAMES = {
        "Cigar Sal", "Grandma Bluff", "Lucky Lou", "The Accountant", "Disco Dave",
        "Slow-Roll Rhonda", "Captain Fold", "Professor Tilt", "Moneybags Mo", "Nervous Ned",
        "Duchess Deuce", "Big Stack Stan"
    };

    private final TableHub hub;
    private final Runs runs;
    private final Object lock = new Object();
    private final Map<String, String> lobby = new LinkedHashMap<String, String>();
    private final Map<String, PrivateRoom> rooms = new HashMap<String, PrivateRoom>();
    private final Map<String, RoyaleGame> games = new HashMap<String, RoyaleGame>();
    private final Map<String, RoyaleGame> gameOf = new HashMap<String, RoyaleGame>();
    private Timing timing = new Timing();
    private long lobbyOpenedAt = -1;
    private int counter;

    /// A private table waiting for its host to start it.
    static final class PrivateRoom {
        final String code;
        final String host;
        final Map<String, String> members = new LinkedHashMap<String, String>();

        PrivateRoom(String code, String host) {
            this.code = code;
            this.host = host;
        }
    }

    public RoyaleDirector(TableHub hub, Runs runs) {
        this.hub = hub;
        this.runs = runs;
    }

    /// Replaces the timing; tests make it instant.
    public void setTiming(Timing timing) {
        synchronized (lock) {
            this.timing = timing;
        }
    }

    // ---- lobby -----------------------------------------------------------

    /// Puts a person in the royale queue.
    public void queue(String username, String name) {
        RoyaleGame.Out out = new RoyaleGame.Out();
        synchronized (lock) {
            if (gameOf.containsKey(username)) {
                resend(username, out);
            } else {
                // One place to wait at a time: the queue takes them out of a room.
                leaveWaiting(username);
                if (lobby.isEmpty()) {
                    lobbyOpenedAt = Clock.now();
                }
                lobby.put(username, name);
                lobbyFrames(Clock.now(), out);
                if (lobby.size() >= timing.field) {
                    startRoyale(Clock.now(), out);
                }
            }
        }
        deliver(out);
    }

    /// Opens a private table and answers its code, or null when the person
    /// is already seated in a game.
    public String openPrivate(String username, String name) throws IOException {
        RoyaleGame.Out out = new RoyaleGame.Out();
        String code = code();
        synchronized (lock) {
            if (gameOf.containsKey(username)) {
                // Seated in a game already: a second one would take over their
                // seat in the first, which then folds them hand after hand.
                resend(username, out);
                code = null;
            } else {
                leaveWaiting(username);
                PrivateRoom room = new PrivateRoom(code, username);
                room.members.put(username, name);
                rooms.put(code, room);
                roomFrames(room, out);
            }
        }
        deliver(out);
        return code;
    }

    /// Sits a person at a private table by its code. Answers an error, or null.
    public String joinPrivate(String username, String name, String code) {
        RoyaleGame.Out out = new RoyaleGame.Out();
        String error = null;
        synchronized (lock) {
            PrivateRoom room = code == null ? null : rooms.get(code);
            if (gameOf.containsKey(username)) {
                error = "Finish the game you are in first";
            } else if (room == null) {
                error = "No table with that code";
            } else if (room.members.size() >= com.codenameone.examples.tells.poker.RoyaleRules.TABLE_SIZE) {
                error = "That table is full";
            } else {
                leaveWaiting(username);
                room.members.put(username, name);
                roomFrames(room, out);
            }
        }
        deliver(out);
        return error;
    }

    /// The host deals a private table, filling empty seats up to four with
    /// bots so two friends still get a game.
    public String startPrivate(String username) throws IOException {
        RoyaleGame.Out out = new RoyaleGame.Out();
        String error = null;
        synchronized (lock) {
            PrivateRoom room = null;
            for (PrivateRoom r : rooms.values()) {
                if (r.host.equals(username)) {
                    room = r;
                }
            }
            if (room == null) {
                error = "You are not hosting a table";
            } else {
                rooms.remove(room.code);
                List<Seated> seated = new ArrayList<Seated>();
                for (Map.Entry<String, String> e : room.members.entrySet()) {
                    seated.add(new Seated(e.getKey(), e.getValue(), null, ScoreBounds.STARTING_STACK));
                }
                SeededRandom r = new SeededRandom(seed());
                addBots(seated, 4, r);
                begin("PRIVATE", seated, r, Clock.now(), out);
            }
        }
        deliver(out);
        return error;
    }

    // ---- at the table ------------------------------------------------------

    /// A person's action at their table. Answers an error, or null.
    public String act(String username, String action, int amount) {
        RoyaleGame.Out out = new RoyaleGame.Out();
        String error;
        synchronized (lock) {
            RoyaleGame g = gameOf.get(username);
            error = g == null ? "You are not in a game" : g.act(username, action, amount, Clock.now(), out);
            if (g != null) {
                settle(g, Clock.now(), out);
            }
        }
        deliver(out);
        return error;
    }

    /// The person at `seat` of a player's table, or null.
    public String mateAt(String username, int seat) {
        synchronized (lock) {
            RoyaleGame g = gameOf.get(username);
            return g == null ? null : g.mateAt(username, seat);
        }
    }

    /// The seat a player sits at, or -1.
    public int seatOf(String username) {
        synchronized (lock) {
            RoyaleGame g = gameOf.get(username);
            return g == null ? -1 : g.seatOf(username);
        }
    }

    /// The people at a player's table, for chat, emotes and voice.
    public List<String> tablemates(String username) {
        synchronized (lock) {
            RoyaleGame g = gameOf.get(username);
            return g == null ? new ArrayList<String>() : g.tablemates(username);
        }
    }

    /// A person closed the app or lost their connection: they leave a lobby,
    /// and at a table they are folded until they come back.
    public void away(String username) {
        RoyaleGame.Out out = new RoyaleGame.Out();
        synchronized (lock) {
            leaveWaiting(username);
            lobbyFrames(Clock.now(), out);
            RoyaleGame g = gameOf.get(username);
            if (g != null) {
                g.setPresent(username, false);
            }
        }
        deliver(out);
    }

    /// A person came back to a game they are still in.
    public void back(String username) {
        RoyaleGame.Out out = new RoyaleGame.Out();
        synchronized (lock) {
            RoyaleGame g = gameOf.get(username);
            if (g != null) {
                g.setPresent(username, true);
                resend(username, out);
            }
        }
        deliver(out);
    }

    /// True while the person is in a game.
    public boolean playing(String username) {
        synchronized (lock) {
            return gameOf.containsKey(username);
        }
    }

    // ---- the clock ---------------------------------------------------------

    @Scheduled(fixedDelay = 200, initialDelay = 1000)
    public void scheduledTick() {
        tick(Clock.now());
    }

    /// Advances every game and the lobby to `now`.
    public void tick(long now) {
        RoyaleGame.Out out = new RoyaleGame.Out();
        synchronized (lock) {
            if (!lobby.isEmpty() && now - lobbyOpenedAt >= timing.lobbyMillis) {
                startRoyale(now, out);
            }
            for (RoyaleGame g : new ArrayList<RoyaleGame>(games.values())) {
                g.tick(now, out);
                settle(g, now, out);
            }
        }
        deliver(out);
    }

    /// Number of games running, for the console and tests.
    public int gamesRunning() {
        synchronized (lock) {
            return games.size();
        }
    }

    // ---- inside the lock -------------------------------------------------

    private void startRoyale(long now, RoyaleGame.Out out) {
        List<Seated> seated = new ArrayList<Seated>();
        for (Map.Entry<String, String> e : lobby.entrySet()) {
            seated.add(new Seated(e.getKey(), e.getValue(), null, ScoreBounds.STARTING_STACK));
        }
        lobby.clear();
        SeededRandom r = new SeededRandom(seedOrZero());
        addBots(seated, timing.field, r);
        begin("ROYALE", seated, r, now, out);
    }

    private void begin(String kind, List<Seated> seated, SeededRandom r, long now, RoyaleGame.Out out) {
        String id = "g" + (++counter);
        RoyaleGame g = new RoyaleGame(id, kind, seated, timing, r.nextLong(), now);
        games.put(id, g);
        for (Seated s : g.people()) {
            gameOf.put(s.id, g);
            Map<String, Object> f = new LinkedHashMap<String, Object>();
            f.put("type", "start");
            f.put("game", id);
            f.put("kind", kind);
            f.put("field", Integer.valueOf(g.field));
            f.put("table", Integer.valueOf(s.table));
            out.send(s.id, f);
        }
    }

    private void addBots(List<Seated> seated, int upTo, SeededRandom r) {
        Personality[] styles = Personality.values();
        int n = 0;
        while (seated.size() < upTo) {
            String name = BOT_NAMES[(n + r.nextInt(BOT_NAMES.length)) % BOT_NAMES.length];
            for (Seated s : seated) {
                if (s.name.equals(name)) {
                    name = name + " " + (n + 2);
                    break;
                }
            }
            Personality style = styles[r.nextInt(styles.length)];
            seated.add(new Seated("bot:" + n, name, new Bot(style, new SeededRandom(r.nextLong())),
                    ScoreBounds.STARTING_STACK));
            n++;
        }
    }

    /// Hands out what a tick finished: busted players and the end of a game.
    private void settle(RoyaleGame g, long now, RoyaleGame.Out out) {
        for (RoyaleGame.Finish f : out.finished) {
            if (!f.who.isBot() && gameOf.get(f.who.id) == g) {
                gameOf.remove(f.who.id);
            }
        }
        if (out.over || g.over()) {
            games.remove(g.id);
            for (Seated s : g.people()) {
                // Only if this is still the game they are in.
                if (gameOf.get(s.id) == g) {
                    gameOf.remove(s.id);
                }
            }
        }
    }

    private void resend(String username, RoyaleGame.Out out) {
        Map<String, Object> f = new LinkedHashMap<String, Object>();
        RoyaleGame g = gameOf.get(username);
        f.put("type", "start");
        f.put("game", g.id);
        f.put("kind", g.kind);
        f.put("field", Integer.valueOf(g.field));
        out.send(username, f);
    }

    private void leaveWaiting(String username) {
        if (lobby.remove(username) != null && lobby.isEmpty()) {
            lobbyOpenedAt = -1;
        }
        for (PrivateRoom room : new ArrayList<PrivateRoom>(rooms.values())) {
            if (room.members.remove(username) != null && room.host.equals(username)) {
                rooms.remove(room.code);
            }
        }
    }

    private void lobbyFrames(long now, RoyaleGame.Out out) {
        long left = Math.max(0, timing.lobbyMillis - (now - lobbyOpenedAt));
        List<Object> names = new ArrayList<Object>(lobby.values());
        for (String u : lobby.keySet()) {
            Map<String, Object> f = new LinkedHashMap<String, Object>();
            f.put("type", "lobby");
            f.put("players", names);
            f.put("field", Integer.valueOf(timing.field));
            f.put("startsIn", Long.valueOf(left));
            out.send(u, f);
        }
    }

    private static void roomFrames(PrivateRoom room, RoyaleGame.Out out) {
        List<Object> names = new ArrayList<Object>(room.members.values());
        for (String u : room.members.keySet()) {
            Map<String, Object> f = new LinkedHashMap<String, Object>();
            f.put("type", "room");
            f.put("code", room.code);
            f.put("players", names);
            f.put("host", Boolean.valueOf(room.host.equals(u)));
            out.send(u, f);
        }
    }

    private String code() throws IOException {
        // Six letters with no look-alikes, easy to read out over voice.
        String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ";
        while (true) {
            byte[] b = Crypto.randomBytes(6);
            StringBuilder sb = new StringBuilder();
            for (byte x : b) {
                sb.append(alphabet.charAt((x & 0xff) % alphabet.length()));
            }
            synchronized (lock) {
                if (!rooms.containsKey(sb.toString())) {
                    return sb.toString();
                }
            }
        }
    }

    private static long seed() throws IOException {
        byte[] b = Crypto.randomBytes(8);
        long seed = 0;
        for (int i = 0; i < 8; i++) {
            seed = (seed << 8) | (b[i] & 0xff);
        }
        return seed;
    }

    private static long seedOrZero() {
        try {
            return seed();
        } catch (IOException e) {
            return System.nanoTime();
        }
    }

    // ---- outside the lock --------------------------------------------------

    private void deliver(RoyaleGame.Out out) {
        for (String[] frame : out.frames) {
            hub.send(frame[0], frame[1]);
        }
        for (RoyaleGame.Finish f : out.finished) {
            if (f.who.isBot()) {
                continue;
            }
            int coins = 0;
            // Private tables are among friends: no coins, no board.
            if ("ROYALE".equals(f.kind)) {
                try {
                    coins = runs.recordRoyale(f.who.id, f.place, f.field, f.who.handsPlayed, f.seconds);
                } catch (IOException | RuntimeException e) {
                    coins = 0;
                }
            }
            Map<String, Object> frame = new LinkedHashMap<String, Object>();
            frame.put("type", "finished");
            frame.put("place", Integer.valueOf(f.place));
            frame.put("field", Integer.valueOf(f.field));
            frame.put("coins", Integer.valueOf(coins));
            hub.send(f.who.id, com.codename1.backend.Json.write(frame));
        }
    }
}
