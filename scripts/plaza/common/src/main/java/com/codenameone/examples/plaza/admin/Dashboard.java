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
package com.codenameone.examples.plaza.admin;

import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codenameone.examples.plaza.api.AdminStatsDto;
import com.codenameone.examples.plaza.api.DayStatsDto;
import com.codenameone.examples.plaza.api.StatsSeriesDto;
import com.codenameone.examples.plaza.live.LiveChannel;
import com.codenameone.examples.plaza.net.Api;
import com.codename1.appkit.Net;
import com.codename1.appkit.Chart;
import com.codenameone.examples.plaza.ui.Lang;
import com.codenameone.examples.plaza.ui.Layouts;
import com.codenameone.examples.plaza.ui.StatRow;
import com.codenameone.examples.plaza.ui.Ui;

/// The numbers of the admin console: what needs an answer, how the service is
/// doing right now, and how it has done over the last weeks.
///
/// It is the same on a phone and on a wide screen, laid out for the room there
/// is. On a phone everything is one column, with the six numbers three by two.
/// On a wide screen the numbers are one row and the charts are side by side,
/// in as many columns as fit -- see [#fit()], which is what a resized window
/// calls.
final class Dashboard extends LiveChannel.Adapter {
    /// A chart is not drawn narrower than this, in millimetres.
    private static final float TILE_MM = 88f;

    /// Where the things that want attention lead.
    interface Places {
        void flagged();

        /// The open reports were asked for.
        void reports();
    }

    private final boolean wide;
    private final Places places;
    private int openReports;
    private final Container page;
    private final Container alerts = new Container(BoxLayout.y());
    private final StatRow numbers;
    private final Container series = new Container(BoxLayout.y());
    private int days = 14;
    private int columns;
    private StatsSeriesDto last;

    /// @param wide whether to lay out for a wide screen
    Dashboard(boolean wide, Places places) {
        this.wide = wide;
        this.places = places;
        numbers = Ui.stats(wide ? 6 : 3);
        if (wide) {
            // Not Ui.page(): that keeps to a column, and this is the one page
            // that is meant to use the width.
            page = new Container(BoxLayout.y());
            page.setUIID("PzPage");
            page.setScrollableY(true);
            page.setScrollVisible(false);
        } else {
            page = Ui.page();
            page.setSafeArea(false);
        }
        page.setName("dashboard");
        alerts.setName("alerts");
        page.add(alerts);
        numbers.setName("stats");
        Ui.section(page, "Right now");
        page.add(numbers);
        Ui.section(page, "Trends");
        Container range = Ui.choice("range", new String[] {"7 days", "14 days", "30 days"},
                new String[] {"7", "14", "30"}, String.valueOf(days), value -> {
                    days = Integer.parseInt(value);
                    loadSeries();
                });
        // On a wide screen the choice is as wide as it needs to be, not the
        // whole width of the window.
        page.add(wide ? FlowLayout.encloseIn(range) : range);
        series.setName("series");
        page.add(series);
    }

    /// The page, for the screen to place.
    Container page() {
        return page;
    }

    /// Shows the numbers as nothing, before the first answer.
    void start() {
        fill(new AdminStatsDto(0, 0, 0, 0, 0, 0));
    }

    /// The page came into view: everything is fetched again.
    void shown() {
        LiveChannel.listen(this);
        load();
        loadSeries();
    }

    @Override
    public void changed(String type, java.util.Map<String, Object> frame) {
        load();
    }

    void load() {
        Api.admin().stats(Net.to(this::fill, (status, message) -> { }));
    }

    private void loadSeries() {
        final int asked = days;
        Api.admin().statsSeries(asked, Net.to(found -> {
            if (asked == days) {
                fill(found);
            }
        }, (status, message) -> { }));
    }

    /// The room changed: the charts are laid out again if a different number
    /// of them now fits side by side.
    void fit() {
        if (wide && last != null && columns != columns()) {
            fill(last);
        }
    }

    private int columns() {
        if (!wide) {
            return 1;
        }
        int width = page.getWidth() > 0 ? page.getWidth() : CN.getDisplayWidth() * 3 / 4;
        return Layouts.columns(width, TILE_MM, 3);
    }

    private void refresh() {
        Layouts.dress(page);
        Form form = page.getComponentForm();
        if (form != null) {
            Ui.refresh(form);
        }
    }

    private void fill(AdminStatsDto stats) {
        numbers.clear();
        numbers.stat(String.valueOf(stats.users()), "Users", "statUsers");
        numbers.stat(String.valueOf(stats.postsToday()), "Posts today", "postsToday");
        numbers.stat(String.valueOf(stats.postsTotal()), "Total posts", "postsTotal");
        numbers.stat(String.valueOf(stats.reactionsToday()), "Reactions today",
                "reactionsToday");
        numbers.stat(String.valueOf(stats.openReports()), "Open reports", "openReports");
        numbers.stat(String.valueOf(stats.flaggedUsers()), "Flagged accounts", "flagged");
        openReports = stats.openReports();
        if (last != null) {
            alerts(last);
        }
        refresh();
    }

    private void alerts(StatsSeriesDto found) {
        alerts.removeAll();
        if (openReports > 0) {
            alerts.add(alert(FontImage.MATERIAL_OUTLINED_FLAG, openReports == 1
                    ? Lang.tr("1 open report") : Lang.tr("{0} open reports",
                            String.valueOf(openReports)), "alert-reports", places::reports));
        }
        if (found.flaggedUsers() > 0) {
            alerts.add(alert(FontImage.MATERIAL_FLAG, found.flaggedUsers() == 1
                    ? Lang.tr("1 flagged account") : Lang.tr("{0} flagged accounts",
                            String.valueOf(found.flaggedUsers())), "alert-flagged",
                    places::flagged));
        }
    }

    private void fill(StatsSeriesDto found) {
        last = found;
        alerts(found);
        series.removeAll();
        int count = found.days() == null ? 0 : found.days().size();
        double[] posts = new double[count];
        double[] reactions = new double[count];
        double[] joiners = new double[count];
        int written = 0;
        int reacted = 0;
        int commented = 0;
        int joined = 0;
        for (int iter = 0; iter < count; iter++) {
            DayStatsDto day = found.days().get(iter);
            posts[iter] = day.posts();
            reactions[iter] = day.reactions();
            joiners[iter] = day.newUsers();
            written += day.posts();
            reacted += day.reactions();
            commented += day.comments();
            joined += day.newUsers();
        }

        StatRow rates = Ui.stats(3);
        rates.stat(String.valueOf(written), "Posts", "seriesPostsTotal");
        rates.stat(String.valueOf(commented), "Comments", "seriesComments");
        rates.stat(String.valueOf(joined), "New accounts", "seriesJoined");

        // One column on a phone, in the order they are added. On a wide screen
        // as many columns as fit, dealt out in turn: each tile keeps its own
        // height, which a grid of tiles would not let it.
        columns = columns();
        Container[] column = new Container[columns];
        if (columns == 1) {
            column[0] = series;
        } else {
            series.add(rates);
            Container grid = new Container(new GridLayout(1, columns));
            for (int iter = 0; iter < columns; iter++) {
                column[iter] = new Container(BoxLayout.y());
                grid.add(column[iter]);
            }
            series.add(grid);
        }
        int next = 0;
        String from = Lang.tr("{0} days ago", String.valueOf(Math.max(1, count - 1)));
        String to = Lang.tr("Today");
        column[next++ % columns].add(tile("Posts", String.valueOf(written), "seriesPosts",
                Lang.tr("{0} comments", String.valueOf(commented)),
                Chart.of("Pz", "chartPosts", posts, from, to)));
        column[next++ % columns].add(tile("Reactions", String.valueOf(reacted),
                "seriesReactions", Lang.tr("{0} new accounts", String.valueOf(joined)),
                Chart.of("Pz", "chartReactions", reactions, from, to)));
        column[next++ % columns].add(tile("New accounts", String.valueOf(joined),
                "seriesNewUsers", "People who signed up",
                Chart.of("Pz", "chartNewUsers", joiners, from, to)));
        if (columns == 1) {
            series.add(rates);
        }

        int hours = found.byHour() == null ? 0 : found.byHour().size();
        double[] hourly = new double[hours];
        for (int iter = 0; iter < hours; iter++) {
            Integer value = found.byHour().get(iter);
            hourly[iter] = value == null ? 0 : value.intValue();
        }
        column[next++ % columns].add(tile("Posts by hour", null, null,
                "The busy hours, in UTC", Chart.of("Pz", "chartHours", hourly, "00:00", "23:00")));
        refresh();
    }

    /// Something that wants the admin's attention, as a button that goes to it.
    private static Button alert(char icon, String text, String name, final Runnable go) {
        Button alert = new Button("", "PzAlert");
        alert.setShouldLocalize(false);
        alert.setText(text);
        alert.setName(name);
        Ui.icon(alert, icon, 3.4f);
        alert.addActionListener(e -> go.run());
        return alert;
    }

    private static Container box(String title) {
        Container box = new Container(BoxLayout.y());
        box.setUIID("PzTile");
        box.add(Ui.label(title, "PzStatLabel"));
        return box;
    }

    /// A chart with what it adds up to written over it.
    private static Container tile(String title, String value, String name, String detail,
            Container chart) {
        Container tile = box(title);
        if (value != null) {
            Label total = Ui.plain(value, "PzChartValue");
            total.setName(name);
            tile.add(total);
        }
        tile.add(Ui.plain(Lang.tr(detail), "PzMuted"));
        tile.add(chart);
        return tile;
    }
}
