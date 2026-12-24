/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codenameone.office.server;

import com.codename1.components.SpanLabel;
import com.codename1.io.rest.Response;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Graphics;
import com.codename1.ui.Label;
import com.codename1.ui.TextField;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codenameone.office.api.AdminApi;
import com.codenameone.office.api.AdminUserDto;
import com.codenameone.office.api.ServerHealthDto;
import com.codenameone.office.api.StorageAccountDto;
import com.codenameone.office.api.StorageDefaultsDto;
import com.codenameone.office.api.StorageUsageDto;
import com.codenameone.office.api.UserUsageDto;
import com.codenameone.office.commands.Ask;

import java.util.List;

/// The figures at the top of Administration: the server's health as four tiles, storage
/// as a total and a bar per owner, and the accounts an administrator searches, disables
/// and promotes. Each part explains what it shows, and an empty part says what fills it
/// rather than showing a blank card.
///
/// The parts are built from the transfer objects alone ([#health], [#storage],
/// [#users]), so they render the same from a live server or a test.
public final class AdminDashboard {
    /// How many owners the storage card lists before it sums the rest.
    static final int TOP_OWNERS = 6;

    private AdminDashboard() {
    }

    /// A byte count as a person reads it: `0 bytes`, `512 bytes`, `1.5 KB`, `2.0 GB`.
    ///
    /// #### Parameters
    ///
    /// - `bytes`: the count
    ///
    /// #### Returns
    ///
    /// the text
    public static String bytes(long bytes) {
        if (bytes < 1024) {
            return bytes + (bytes == 1 ? " byte" : " bytes");
        }
        String[] units = {"KB", "MB", "GB", "TB"};
        double v = bytes;
        int u = -1;
        while (v >= 1024 && u < units.length - 1) {
            v /= 1024;
            u++;
        }
        long tenths = Math.round(v * 10);
        return (tenths / 10) + "." + (tenths % 10) + " " + units[u];
    }

    /// An uptime as a person reads it, to its two largest units.
    ///
    /// #### Parameters
    ///
    /// - `seconds`: the uptime
    ///
    /// #### Returns
    ///
    /// the text, such as `3 days 4 hours` or `12 minutes`
    public static String uptime(long seconds) {
        long d = seconds / 86400;
        long h = (seconds % 86400) / 3600;
        long m = (seconds % 3600) / 60;
        if (d > 0) {
            return plural(d, "day") + (h > 0 ? " " + plural(h, "hour") : "");
        }
        if (h > 0) {
            return plural(h, "hour") + (m > 0 ? " " + plural(m, "minute") : "");
        }
        if (m > 0) {
            return plural(m, "minute");
        }
        return "under a minute";
    }

    private static String plural(long n, String unit) {
        return n + " " + unit + (n == 1 ? "" : "s");
    }

    /// One sentence on the server's state, the first thing an administrator reads.
    ///
    /// #### Parameters
    ///
    /// - `h`: the health
    ///
    /// #### Returns
    ///
    /// the sentence
    public static String summary(ServerHealthDto h) {
        if (!h.databaseOk()) {
            return "The server is running but cannot read its database. Check the database server and "
                    + "the connection settings, then refresh.";
        }
        if (h.poolWaiting() > 0) {
            return "The server is healthy but busy: " + h.poolWaiting() + " requests are waiting for a "
                    + "database connection. If this persists, raise the pool size.";
        }
        return "Everything is running normally. Version " + h.version() + ", up for " + uptime(h.uptimeSeconds())
                + ", on " + h.database() + ".";
    }

    /// The health card: a sentence and four figures.
    ///
    /// #### Parameters
    ///
    /// - `h`: the health
    ///
    /// #### Returns
    ///
    /// the card
    public static Container health(ServerHealthDto h) {
        Container card = card("Health", FontImage.MATERIAL_MONITOR_HEART, "Server health");
        SpanLabel s = new SpanLabel(summary(h));
        s.setName("HealthSummary");
        card.add(s);
        Container tiles = new Container(new GridLayout(2, 2));
        tiles.add(tile("Uptime", uptime(h.uptimeSeconds()), "since the server last started"));
        tiles.add(tile("People", String.valueOf(h.users()),
                h.admins() + (h.admins() == 1 ? " administrator" : " administrators")
                        + (h.disabledUsers() > 0 ? ", " + h.disabledUsers() + " disabled" : "")));
        tiles.add(tile("Documents", String.valueOf(h.documents()), "not counting the trash"));
        tiles.add(tile("Connections", String.valueOf(h.liveConnections()),
                "editing live; database " + h.poolOpen() + " of " + h.poolMax() + " in use"));
        card.add(tiles);
        return card;
    }

    /// The storage card: the organization's total and each owner's share.
    ///
    /// #### Parameters
    ///
    /// - `s`: the usage
    ///
    /// #### Returns
    ///
    /// the card
    public static Container storage(StorageUsageDto s) {
        Container card = card("Storage", FontImage.MATERIAL_STORAGE, "Storage");
        List<UserUsageDto> owners = s.users();
        if (owners == null || owners.isEmpty() || s.totalBytes() == 0) {
            SpanLabel empty = new SpanLabel("Nothing is stored on this server yet. Documents appear here, by "
                    + "owner, as soon as people save to the server. Invite people from Users and groups to "
                    + "get started.");
            empty.setName("StorageEmpty");
            card.add(empty);
            return card;
        }
        card.add(tile("Organization total", bytes(s.totalBytes()),
                s.documents() + (s.documents() == 1 ? " document" : " documents") + " held by "
                        + owners.size() + (owners.size() == 1 ? " person" : " people")));
        long rest = 0;
        int restCount = 0;
        for (int i = 0; i < owners.size(); i++) {
            UserUsageDto u = owners.get(i);
            if (i < TOP_OWNERS) {
                card.add(share(u.name(), u.documents() + (u.documents() == 1 ? " document, " : " documents, ")
                        + bytes(u.bytes()), u.bytes(), s.totalBytes()));
            } else {
                rest += u.bytes();
                restCount++;
            }
        }
        if (restCount > 0) {
            card.add(share(restCount + " more people", bytes(rest), rest, s.totalBytes()));
        }
        SpanLabel note = new SpanLabel("Measured from document content, history and snapshots.");
        note.setTextUIID("CardMeta");
        card.add(note);
        return card;
    }

    /// The accounts card: a search field and one row per account with its actions.
    ///
    /// #### Parameters
    ///
    /// - `users`: the accounts to list
    /// - `query`: what was searched for, empty for everyone
    /// - `api`: the client the actions call, or `null` to show the rows without actions
    ///
    /// #### Returns
    ///
    /// the card
    public static Container users(List<AdminUserDto> users, String query, final AdminApi api) {
        final Container card = card("Users", FontImage.MATERIAL_MANAGE_ACCOUNTS, "People");
        card.add(new SpanLabel("Everyone with an account on this server. A disabled account cannot sign in "
                + "and its sessions end at once; an administrator manages the server and its people."));
        final TextField search = new TextField(query == null ? "" : query, "Search by email", 30, TextField.ANY);
        search.setName("UserSearch");
        final Container rows = new Container(BoxLayout.y());
        rows.setName("UserRows");
        card.add(search).add(rows);
        fill(rows, users, query, api);
        if (api != null) {
            search.addActionListener(e -> api.users(search.getText(), r -> {
                if (!failed(r)) {
                    fill(rows, r.getResponseData(), search.getText(), api);
                    card.revalidate();
                }
            }));
        }
        return card;
    }

    static void fill(Container rows, List<AdminUserDto> users, String query, AdminApi api) {
        rows.removeAll();
        if (users == null || users.isEmpty()) {
            SpanLabel none = new SpanLabel(query != null && query.length() > 0
                    ? "No account matches \"" + query + "\". Search by any part of an email address."
                    : "No one has an account yet. Share the server's address, or create invite codes "
                            + "from Users and groups.");
            none.setName("UsersEmpty");
            rows.add(none);
            return;
        }
        for (AdminUserDto u : users) {
            rows.add(row(u, api));
        }
    }

    /// The account's state in words.
    ///
    /// #### Parameters
    ///
    /// - `u`: the account
    ///
    /// #### Returns
    ///
    /// the text, such as `Administrator - 3 documents, 1.2 MB`
    public static String describe(AdminUserDto u) {
        String role = !u.enabled() ? "Disabled" : u.admin() ? "Administrator" : "Member";
        return role + " - " + u.documents() + (u.documents() == 1 ? " document, " : " documents, ")
                + bytes(u.bytes());
    }

    private static Container row(final AdminUserDto u, final AdminApi api) {
        Container row = new Container(new BorderLayout());
        row.setName("User-" + u.name());
        Label name = new Label(u.name());
        name.setUIID("CardTitle");
        Label meta = new Label(describe(u));
        meta.setUIID("CardMeta");
        row.add(BorderLayout.CENTER, BoxLayout.encloseY(name, meta));
        if (api != null) {
            Button enable = new Button(u.enabled() ? "Disable" : "Enable");
            enable.setName((u.enabled() ? "Disable-" : "Enable-") + u.name());
            enable.addActionListener(e -> change(api, row, new AdminUserDto(u.name(), !u.enabled(), u.admin(),
                    u.documents(), u.bytes())));
            Button role = new Button(u.admin() ? "Make member" : "Make admin");
            role.setName("Role-" + u.name());
            role.setEnabled(u.enabled());
            role.addActionListener(e -> change(api, row, new AdminUserDto(u.name(), u.enabled(), !u.admin(),
                    u.documents(), u.bytes())));
            row.add(BorderLayout.EAST, BoxLayout.encloseX(role, enable));
        }
        return row;
    }

    private static void change(final AdminApi api, final Container row, AdminUserDto next) {
        api.update(next, r -> {
            if (failed(r)) {
                return;
            }
            Container parent = row.getParent();
            if (parent != null) {
                parent.replace(row, row(r.getResponseData(), api), null);
                parent.revalidate();
            }
        });
    }

    private static boolean failed(Response<?> r) {
        int code = r.getResponseCode();
        if (code >= 200 && code < 300 && r.getResponseData() != null) {
            return false;
        }
        String msg = r.getResponseErrorMessage();
        Ask.tell("Administration", code == 403 ? "Only an administrator can do that."
                : msg != null && msg.length() > 0 ? msg : "The server could not complete that (" + code + ").");
        return true;
    }

    /// Loads the three parts from the server into `into`, replacing its contents.
    ///
    /// #### Parameters
    ///
    /// - `into`: the container the dashboard fills
    /// - `api`: the client
    public static void load(final Container into, final AdminApi api) {
        into.removeAll();
        Label loading = new Label("Loading the server's figures...");
        loading.setUIID("CardMeta");
        into.add(loading);
        api.health(h -> {
            if (failed(h)) {
                return;
            }
            api.storage(s -> {
                if (failed(s)) {
                    return;
                }
                api.users("", u -> {
                    if (failed(u)) {
                        return;
                    }
                    into.removeAll();
                    into.add(health(h.getResponseData())).add(storage(s.getResponseData()))
                            .add(users(u.getResponseData(), "", api));
                    into.revalidate();
                    final long free = s.getResponseData() == null ? 0 : s.getResponseData().freeQuotaBytes();
                    api.storageAccounts(a -> {
                        int code = a.getResponseCode();
                        if (code >= 200 && code < 300 && a.getResponseData() != null) {
                            // a server without storage plans has no such section to show
                            into.add(plans(a.getResponseData(), free, api));
                            into.revalidate();
                        }
                    });
                });
            });
        });
    }

    private static final long MB = 1024L * 1024L;

    /// The storage plans: every account with what it holds, granting, changing and
    /// revoking a plan, the free amount everyone starts with, and a recount.
    ///
    /// #### Parameters
    ///
    /// - `accounts`: the server's storage accounts
    /// - `freeDefault`: what every account gets free, in bytes
    /// - `api`: the client
    ///
    /// #### Returns
    ///
    /// the card
    public static Container plans(List<StorageAccountDto> accounts, long freeDefault, final AdminApi api) {
        final Container card = card("StoragePlans", FontImage.MATERIAL_CLOUD, "Storage plans");
        card.add(new SpanLabel("Every account gets free storage. Give a person or a team a bigger plan here; "
                + "revoking a plan returns them to the free amount."));

        Label freeLabel = new Label("Free storage for everyone (MB)", "FieldLabel");
        final TextField free = new TextField(Long.toString(freeDefault / MB), "MB", 8, TextField.NUMERIC);
        free.setName("FreeDefault");
        free.setLabelForComponent(freeLabel);
        Button saveFree = new Button("Save", "DialogButton");
        saveFree.setName("SaveFreeDefault");
        Container freeRow = new Container(new BorderLayout());
        freeRow.add(BorderLayout.CENTER, free).add(BorderLayout.EAST, saveFree);
        card.add(freeLabel).add(freeRow);

        final Container rows = new Container(BoxLayout.y());
        rows.setName("PlanRows");
        card.add(rows);

        Label grantTitle = new Label("Grant or change a plan", "FieldLabel");
        final Button forUser = new Button("Person", "DialogButton");
        forUser.setName("GrantUser");
        final Button forGroup = new Button("Team", "DialogButton");
        forGroup.setName("GrantGroup");
        final String[] kind = {StorageText.USER};
        final TextField owner = field("Email or team id", "GrantOwner", TextField.ANY);
        final TextField quota = field("Storage in GB", "GrantQuota", TextField.NUMERIC);
        final TextField label = field("Plan name, like Team 50 GB", "GrantLabel", TextField.ANY);
        final TextField until = field("Paid until, YYYY-MM-DD (optional)", "GrantUntil", TextField.ANY);
        final Label problem = new Label("", "CardMeta");
        problem.setName("GrantProblem");
        Button grant = new Button("Save plan", "RaisedButton");
        grant.setName("GrantSave");
        Button recount = new Button("Recount usage", "DialogButton");
        recount.setName("Recount");
        final Label recounted = new Label("", "CardMeta");
        recounted.setName("RecountNote");
        card.add(grantTitle).add(GridLayout.encloseIn(2, forUser, forGroup)).add(owner).add(quota).add(label)
                .add(until).add(problem).add(grant).add(recount).add(recounted);

        Runnable[] refill = new Runnable[1];
        refill[0] = () -> api.storageAccounts(r -> {
            if (!failed(r)) {
                planRows(rows, r.getResponseData(), api, owner, quota, label, kind, refill[0]);
                card.revalidate();
            }
        });
        planRows(rows, accounts, api, owner, quota, label, kind, refill[0]);
        forUser.addActionListener(e -> {
            kind[0] = StorageText.USER;
            CN.announceForAccessibility(forUser, "Granting to a person");
        });
        forGroup.addActionListener(e -> {
            kind[0] = StorageText.GROUP;
            CN.announceForAccessibility(forGroup, "Granting to a team");
        });
        saveFree.addActionListener(e -> {
            long mb = number(free.getText());
            if (mb < 0) {
                CN.announceForAccessibility(free, "Type the free storage in megabytes");
                return;
            }
            api.storageDefaults(new StorageDefaultsDto(mb * MB), r -> {
                if (!failed(r)) {
                    CN.announceForAccessibility(free, "Free storage saved");
                }
            });
        });
        grant.addActionListener(e -> {
            long gb = number(quota.getText());
            long paid = date(until.getText());
            String why = owner.getText().trim().length() == 0 ? "Type the person's email or the team's id."
                    : gb <= 0 ? "Type the storage in GB, like 50."
                    : paid < 0 ? "Type the date as YYYY-MM-DD, or leave it empty." : null;
            if (why != null) {
                problem.setText(why);
                card.revalidate();
                CN.announceForAccessibility(problem, why);
                return;
            }
            problem.setText("");
            api.grantStorage(new StorageAccountDto(null, kind[0], owner.getText().trim(), null,
                    label.getText().trim(), gb * 1024L * MB, paid, null, 0), r -> {
                        if (!failed(r)) {
                            CN.announceForAccessibility(problem, "Plan saved");
                            refill[0].run();
                        }
                    });
        });
        recount.addActionListener(e -> api.recountStorage(r -> {
            if (!failed(r)) {
                recounted.setText("Usage recounted: " + bytes(r.getResponseData().totalBytes()) + " in all.");
                card.revalidate();
                CN.announceForAccessibility(recounted, recounted.getText());
                refill[0].run();
            }
        }));
        return card;
    }

    // the plan rows: who, what plan, how full; Change fills the form, Revoke ends the plan
    private static void planRows(final Container rows, List<StorageAccountDto> accounts, final AdminApi api,
            final TextField owner, final TextField quota, final TextField label, final String[] kind,
            final Runnable refill) {
        rows.removeAll();
        if (accounts == null || accounts.isEmpty()) {
            SpanLabel none = new SpanLabel("No plans yet. Everyone is on the free storage.");
            none.setName("PlansEmpty");
            rows.add(none);
            return;
        }
        for (final StorageAccountDto a : accounts) {
            String who = a.ownerName() == null || a.ownerName().length() == 0 ? a.ownerId() : a.ownerName();
            Label name = new Label(who, "CardTitle");
            String plan = StorageText.plan(a.plan(), a.paidUntil());
            Label meta = new Label(StorageText.usage(a.usedBytes(), a.quotaBytes())
                    + (plan == null ? "" : " - " + plan), "CardMeta");
            Button change = new Button("Change", "DialogButton");
            change.setName("Change-" + a.ownerId());
            change.addActionListener(e -> {
                kind[0] = a.ownerKind();
                owner.setText(a.ownerId());
                quota.setText(a.quotaBytes() < 0 ? "" : Long.toString(a.quotaBytes() / (1024L * MB)));
                label.setText(a.plan() == null ? "" : a.plan());
                CN.announceForAccessibility(owner, "Changing the plan of " + who);
            });
            Button revoke = new Button("Revoke", "DialogButton");
            revoke.setName("Revoke-" + a.ownerId());
            revoke.addActionListener(e -> api.revokeStorage(a, r -> {
                if (!failed(r)) {
                    refill.run();
                }
            }));
            Container actions = BoxLayout.encloseX(change, revoke);
            Container row = BoxLayout.encloseY(name, meta, actions);
            row.setName("Plan-" + a.ownerId());
            rows.add(row);
        }
    }

    private static TextField field(String hint, String name, int constraint) {
        TextField t = new TextField("", hint, 30, constraint);
        t.setName(name);
        return t;
    }

    // a whole number typed by a person, or -1
    private static long number(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    // YYYY-MM-DD as the end of that day in UTC milliseconds; 0 for empty, -1 when unreadable
    static long date(String s) {
        String t = s == null ? "" : s.trim();
        if (t.length() == 0) {
            return 0;
        }
        if (t.length() != 10 || t.charAt(4) != '-' || t.charAt(7) != '-') {
            return -1;
        }
        long y = number(t.substring(0, 4));
        long m = number(t.substring(5, 7));
        long d = number(t.substring(8, 10));
        if (y < 1970 || m < 1 || m > 12 || d < 1 || d > 31) {
            return -1;
        }
        java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        c.setTime(new java.util.Date(0));
        c.set(java.util.Calendar.YEAR, (int) y);
        c.set(java.util.Calendar.MONTH, (int) m - 1);
        c.set(java.util.Calendar.DAY_OF_MONTH, (int) d);
        return c.getTime().getTime() + 86400000L - 1;
    }

    private static Container card(String name, char icon, String title) {
        Container c = new Container(BoxLayout.y());
        c.setUIID("PageCard");
        c.setName("Dashboard-" + name);
        Label t = new Label(title);
        t.setUIID("CardTitle");
        t.setMaterialIcon(icon);
        c.add(t);
        return c;
    }

    private static Container tile(String label, String value, String note) {
        Label l = new Label(label);
        l.setUIID("FieldLabel");
        Label v = new Label(value);
        v.setUIID("TileFigure");
        v.setName("Figure-" + label);
        SpanLabel n = new SpanLabel(note);
        n.setTextUIID("CardMeta");
        return BoxLayout.encloseY(l, v, n);
    }

    private static Container share(String who, String what, long part, long total) {
        Label name = new Label(who);
        name.setUIID("FieldLabel");
        Label meta = new Label(what);
        meta.setUIID("CardMeta");
        Container top = new Container(new BorderLayout());
        top.add(BorderLayout.CENTER, name).add(BorderLayout.EAST, meta);
        Container out = BoxLayout.encloseY(top, new Bar(total <= 0 ? 0 : (float) part / total));
        out.setName("Share-" + who);
        return out;
    }

    /// A share of the total as a filled bar in the accent colour over a track, each in the
    /// shade that reads on the current appearance's card.
    static final class Bar extends Component {
        private final float fraction;

        Bar(float fraction) {
            this.fraction = Math.max(0, Math.min(1, fraction));
        }

        float fraction() {
            return fraction;
        }

        @Override
        public void paint(Graphics g) {
            int h = getHeight();
            int r = h;
            boolean dark = com.codenameone.office.ui.Appearance.isDark();
            g.setColor(dark ? 0x2e333d : 0xe6e8ee);
            g.fillRoundRect(getX(), getY(), getWidth(), h, r, r);
            g.setColor(dark ? 0x7b86f0 : 0x4f5bd5);
            int w = Math.max(fraction > 0 ? h : 0, (int) (getWidth() * fraction));
            g.fillRoundRect(getX(), getY(), w, h, r, r);
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension(CN.convertToPixels(20), CN.convertToPixels(1.2f));
        }
    }
}
