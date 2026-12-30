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
package com.codenameone.examples.fieldline.ui;

import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.examples.fieldline.AppConfig;
import com.codenameone.examples.fieldline.Prefs;
import com.codenameone.examples.fieldline.Telemetry;
import com.codenameone.examples.fieldline.api.UserDto;
import com.codenameone.examples.fieldline.dispatch.BoardForm;
import com.codenameone.examples.fieldline.dispatch.Console;
import com.codenameone.examples.fieldline.field.CalendarSync;
import com.codenameone.examples.fieldline.field.FieldWork;
import com.codenameone.examples.fieldline.field.SyncForm;
import com.codenameone.examples.fieldline.field.TodayForm;
import com.codenameone.examples.fieldline.field.TodaySplit;
import com.codenameone.examples.fieldline.field.Tracker;
import com.codenameone.examples.fieldline.live.LiveChannel;
import com.codenameone.examples.fieldline.net.Account;
import com.codenameone.examples.fieldline.net.Session;
import com.codenameone.examples.fieldline.notify.Notifications;

/// Decides which screen the app is on.
///
/// The app is two apps in one -- the technician's day in the field and the
/// dispatcher's board -- and which of them a user may enter is the server's
/// decision: it is the roles on their account, as `/api/me` reports them. Each
/// has a home screen of its own, with its own menu. Hiding a mode here is a
/// courtesy and not the protection; the server refuses a dispatcher's call
/// from anyone without the role, whatever the app shows.
public final class Nav {
    public static final String FIELD = "field";
    public static final String DISPATCH = "dispatch";

    /// The home screen of a mode.
    public interface Home {
        /// Fills the screen in and starts it talking to the server. Called
        /// once, before the screen is first shown.
        void start();

        Form form();
    }

    /// The home screen last built, and the mode it is the home of.
    private static Form homeForm;
    private static String homeMode = "";

    private Nav() {
    }

    /// Whether `form` is still the home screen, for an answer that arrives
    /// after the user has gone to another mode or signed out and should then
    /// change nothing.
    public static boolean isHome(Form form) {
        return form != null && form == homeForm;
    }

    /// Whether the screens are a technician's.
    public static boolean isField() {
        return FIELD.equals(homeMode);
    }

    /// How long a technician waits for the server at the start before going on with
    /// the copy of their work: some networks take every request and answer none.
    private static final int PATIENCE = 10000;
    /// Counts the starts, so that one that was overtaken changes nothing.
    private static int launches;
    /// Whether a sign-out is under way: the user is still known, and nothing may
    /// open their home and start the sync again.
    private static boolean away;

    /// The first screen: wherever the stored session leads.
    public static void launch() {
        away = false;
        Session.onSignedOut(() -> {
            launches++;
            away = false;
            Tracker.stop();
            LiveChannel.stop();
            FieldWork.signedOut(Session.remembered());
            Telemetry.signedOut("expired");
            WelcomeForm.show();
        });
        FieldWork.resume();
        Form starting = Ui.form("", "Starting");
        starting.getToolbar().hideToolbar();
        starting.show();
        final int mine = ++launches;
        CalendarSync.resume();
        Session.restore(() -> once(mine, Nav::enter), () -> {
            if (mine != launches && Session.user() != null && !away) {
                // It took longer than the wait for it, and the day is open already.
                Session.ended();
                return;
            }
            once(mine, () -> {
                FieldWork.signedOut(Session.remembered());
                Session.forget();
                WelcomeForm.show();
            });
        }, (status, message) -> once(mine, () -> unreachable(status)));
        CN.setTimeout(PATIENCE, () -> {
            if (mine == launches && canWorkOffline()) {
                once(mine, () -> unreachable(0));
            }
        });
    }

    private static void once(int launch, Runnable step) {
        if (launch == launches) {
            launches++;
            step.run();
        }
    }

    /// Someone has just signed in, or been found still signed in: their
    /// account's settings are fetched, applied, and then their home is shown in
    /// the language and the colours they chose.
    public static void enter() {
        away = false;
        // Where this phone is to be sent notifications, now that there is
        // someone to send them to.
        Notifications.signedIn();
        final int mine = ++launches;
        final String owner = Session.owner();
        final String was = look();
        Runnable open = () -> {
            Look.apply();
            Lang.apply();
            if (Telemetry.asked()) {
                home();
            } else {
                // Once on a device, before the first screen that would be
                // counted: whether it may be.
                ConsentForm.show(Nav::home);
            }
        };
        final boolean[] waited = new boolean[1];
        Account.load(() -> {
            if (!waited[0]) {
                once(mine, open);
            } else if (owner != null && owner.equals(Session.owner())) {
                loaded(was);
            }
        });
        CN.setTimeout(PATIENCE, () -> {
            if (mine == launches && canWorkOffline()) {
                waited[0] = true;
                once(mine, open);
            }
        });
    }

    /// What the screens are drawn in.
    private static String look() {
        return Lang.current() + Prefs.theme();
    }

    /// Shows the home screen of the mode the user is in.
    public static void home() {
        Form home = build();
        if (home != null) {
            home.show();
        }
    }

    /// The account was asked about again: back to the home screen only if
    /// the mode it opens in is no longer the one on screen, so somebody whose
    /// roles did not change is not pulled out of what they were doing.
    public static void refreshed() {
        UserDto user = Session.user();
        if (user == null || !mode(user).equals(homeMode)) {
            home();
        } else if (!away) {
            // A dispatcher who is no technician any more stays where they are,
            // but their copy of the work goes.
            FieldWork.start();
        }
    }

    /// Builds the home screen of the mode the user is in, without showing it:
    /// for a caller that is about to show something on top of it. Null, and
    /// the welcome screen showing, when nobody is signed in, and null while
    /// somebody is signing out.
    public static Form build() {
        if (away) {
            return null;
        }
        UserDto user = Session.user();
        if (user == null) {
            WelcomeForm.show();
            return null;
        }
        LiveChannel.start();
        FieldWork.start();
        String mode = mode(user);
        Telemetry.role(mode);
        if (!FIELD.equals(mode)) {
            // Off the road as far as the phone is concerned.
            Tracker.stop();
        }
        // A dispatcher at a desk gets the console; on a phone, the board.
        Home home = !DISPATCH.equals(mode)
                ? (TodaySplit.fits() ? new TodaySplit() : new TodayForm())
                : Console.fits() ? new Console() : new BoardForm();
        // Before it starts: a day that is on this phone is there at once.
        homeForm = home.form();
        homeMode = mode;
        home.start();
        return homeForm;
    }

    /// The mode to open for `user`: the one they chose last while their
    /// account still allows it, else the one their account is for. A
    /// dispatcher who is not on the crew has no day of their own.
    public static String mode(UserDto user) {
        String saved = AppConfig.mode(Session.owner(user.username()));
        boolean desk = user.dispatcher() || user.admin();
        if (DISPATCH.equals(saved) && desk) {
            return DISPATCH;
        }
        if (FIELD.equals(saved) && user.technician()) {
            return FIELD;
        }
        return user.technician() ? FIELD : DISPATCH;
    }

    /// The user chose `mode` from the menu.
    public static void switchTo(String mode) {
        UserDto user = Session.user();
        AppConfig.setMode(mode, user == null ? "" : Session.owner(user.username()));
        home();
    }

    /// A notification about the plan was opened: the technician's day, unless
    /// it is on screen already, where the live channel has refreshed it.
    public static void showToday() {
        UserDto user = Session.user();
        if (user == null || !user.technician()) {
            return;
        }
        if (FIELD.equals(homeMode) && homeForm != null && CN.getCurrentForm() == homeForm) {
            return;
        }
        AppConfig.setMode(FIELD, Session.owner(user.username()));
        home();
    }

    public static void signOut() {
        beforeLeaving(() -> leave("user", true, WelcomeForm::show), null);
    }

    /// Whether [#beforeLeaving(Runnable)] is waiting: the button can be tapped again.
    private static boolean leaving;
    /// What it does then, and instead if the session ended by itself or null: of
    /// two that were asked for, the last.
    private static Runnable whenLeaving;
    private static Runnable whenEnded;
    /// The session it was asked in.
    private static int leavingFrom;
    private static final int SENDING = 1500;

    /// Sends what was done here first, and asks when that is not possible.
    private static void beforeLeaving(Runnable leave, Runnable ended) {
        whenLeaving = leave;
        whenEnded = ended;
        leavingFrom = Session.number();
        if (leaving) {
            return;
        }
        leaving = true;
        final Form from = CN.getCurrentForm();
        final boolean[] asked = new boolean[1];
        Runnable go = () -> {
            if (asked[0]) {
                return;
            }
            asked[0] = true;
            leaving = false;
            if (Session.user() == null) {
                // The session ended by itself meanwhile.
                if (whenEnded != null) {
                    whenEnded.run();
                }
                return;
            }
            if (leavingFrom != Session.number()) {
                // It did, and somebody has signed in since, who did not ask for this.
                return;
            }
            if (FieldWork.isSettled()) {
                whenLeaving.run();
            } else {
                SyncForm.beforeLeaving(from, whenLeaving);
            }
        };
        // Photos can take minutes, which the user should see and may not want.
        FieldWork.afterSending(SENDING, go);
        // Also when the session ends meanwhile, and nothing is sent any more.
        CN.setTimeout(SENDING, go);
    }

    /// What to do once the server has closed the account that is signed in now:
    /// it is signed out, and what the device kept of it is forgotten. The answer
    /// can come when the session has ended, or is somebody else's.
    public static Runnable deleting() {
        final String owner = Session.owner();
        final int number = Session.number();
        return () -> {
            FieldWork.forget(owner);
            Account.forget(owner);
            AppConfig.forgetMode(owner);
            if (Session.number() == number) {
                // Closing the account already made the server forget its devices.
                leave("deleted", false, WelcomeForm::show);
            } else if (Session.user() != null) {
                return;
            }
            Telemetry.forget();
            // Nobody is coming back for where that account went.
            Prefs.ownedBy("");
        };
    }

    private static void leave(final String reason, boolean forgetDevice, final Runnable then) {
        // An account that is still loading opens nothing any more.
        launches++;
        away = true;
        Account.flush();
        Tracker.stop();
        LiveChannel.stop();
        FieldWork.signedOut(Session.user());
        homeForm = null;
        homeMode = "";
        // The server forgets this phone for the account first, while there is
        // still a session to ask with.
        final int number = Session.number();
        Runnable out = () -> {
            if (Session.number() != number) {
                // The session ended by itself, which was told and shown, and
                // somebody may have signed in since.
                if (Session.user() == null && "server".equals(reason)) {
                    then.run();
                }
                return;
            }
            Telemetry.signedOut(reason);
            Session.signOut(() -> {
                away = false;
                then.run();
            });
        };
        if (forgetDevice) {
            Notifications.signingOut(out);
        } else {
            out.run();
        }
    }

    /// Points the app at another server, which ends the session with this one.
    public static void changeServer(final String url) {
        Runnable switchOver = () -> {
            AppConfig.setServerUrl(url);
            Session.start(AppConfig.serverUrl());
            launch();
        };
        boolean same = AppConfig.sameServer(url, Session.serverUrl());
        if (same || Session.user() == null) {
            LiveChannel.stop();
            if (same) {
                FieldWork.stop();
            } else {
                // From the screen without a connection: whoever has a copy here is
                // not known any more once the server is another.
                FieldWork.signedOut(Session.remembered());
            }
            switchOver.run();
            return;
        }
        // Signed in: sign out the way the Sign out button does, against the
        // server still in use, before pointing anywhere else. Session.start
        // only forgets the tokens on this phone, so the old server would keep
        // a live refresh token and this phone's push registration, and go on
        // notifying it about that account's jobs.
        beforeLeaving(() -> leave("server", true, switchOver), switchOver);
    }

    /// The app was started without a server and has now reached it: what
    /// signing in fetches is fetched, behind whatever is on the screen.
    public static void reconnected() {
        Notifications.signedIn();
        final String was = look();
        final String owner = Session.owner();
        Session.refreshUser(() -> Account.load(() -> {
            // Not after signing out meanwhile.
            if (owner != null && owner.equals(Session.owner())) {
                loaded(was);
            }
        }), (status, message) -> {
            if (Session.user() != null) {
                // Again after the next sync.
                FieldWork.startedOffline();
            }
        });
    }

    /// The account's settings came after its home screen, which is drawn in `was`.
    private static void loaded(String was) {
        if (was.equals(look())) {
            refreshed();
            return;
        }
        // Chosen on another device. The home screen is built anew in it, now or
        // when whatever is over it has been left.
        Look.apply();
        Lang.apply();
        final Form old = homeForm;
        if (old == null || old == CN.getCurrentForm()) {
            home();
            return;
        }
        old.addShowListener(e -> CN.callSerially(() -> {
            if (isHome(old)) {
                home();
            }
        }));
        refreshed();
    }

    /// Whether somebody was signed in who has a copy of their work on this phone,
    /// and would open it: the board has none.
    private static boolean canWorkOffline() {
        UserDto known = Session.remembered();
        return FieldWork.hasCopy(known) && FIELD.equals(mode(known));
    }

    /// There is a session, and no server to use it with: it did not answer, or it
    /// did with the error `status`. A technician goes on
    /// with the copy of their work on this phone; everyone else has to wait.
    private static void unreachable(int status) {
        if (canWorkOffline()) {
            Session.setUser(Session.remembered());
            home();
            FieldWork.startedOffline();
            return;
        }
        Form form = Ui.form("Fieldline", "Unreachable");
        Container page = Ui.page();
        if (status == 0) {
            page.add(Ui.label("No connection", "WlTitle"));
        }
        page.add(Ui.text(status == 0 ? Lang.tr("The server at {0} did not answer.", Session.serverUrl())
                : Lang.tr("Something went wrong ({0}). Try again.", String.valueOf(status)), "WlText"));
        page.add(Ui.primary("Try again", "retry", e -> launch()));
        // The way on when the session cannot be used again.
        page.add(Ui.secondary("Sign in", "signInAgain", e -> WelcomeForm.show()));
        if (AppConfig.serverSwitchable()) {
            page.add(Ui.secondary("Server address", "server", e -> ServerForm.show(form)));
        }
        form.add(BorderLayout.CENTER, page);
        form.show();
    }
}
