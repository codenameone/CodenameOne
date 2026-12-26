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
package com.codename1.presentation;

import com.codename1.util.MathUtil;

/// Trendlines and error bars of a chart series, as a file describes them (`c:trendline`,
/// `c:errBars`), and the values they are drawn from. Computed from the series' current values
/// whenever the chart is built, so an edited series carries its trendline along.
final class ChartTrends {
    private ChartTrends() {
    }

    /// A `c:trendline`. Immutable.
    static final class Trend {
        /// `linear`, `exp`, `log`, `poly`, `power` or `movingAvg`.
        final String type;
        /// The polynomial order, 2 to 6.
        final int order;
        /// The moving average period, 2 or more.
        final int period;
        /// The name the file gave the trendline, or null for Office's default.
        final String name;

        Trend(String type, int order, int period, String name) {
            this.type = type;
            this.order = Math.max(2, Math.min(6, order));
            this.period = Math.max(2, period);
            this.name = name;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Trend)) {
                return false;
            }
            Trend t = (Trend) o;
            return type.equals(t.type) && order == t.order && period == t.period
                    && ChartElement.Style.same(name, t.name);
        }

        @Override
        public int hashCode() {
            return type.hashCode();
        }

        /// The legend name: the file's, else Office's, such as `Linear (Sales)`.
        String label(String series) {
            if (name != null) {
                return name;
            }
            String s = series == null ? "" : series;
            if ("exp".equals(type)) {
                return "Expon. (" + s + ")";
            }
            if ("log".equals(type)) {
                return "Log. (" + s + ")";
            }
            if ("poly".equals(type)) {
                return "Poly. (" + s + ")";
            }
            if ("power".equals(type)) {
                return "Power (" + s + ")";
            }
            if ("movingAvg".equals(type)) {
                return period + " per. Mov. Avg. (" + s + ")";
            }
            return "Linear (" + s + ")";
        }
    }

    /// A `c:errBars` on the value axis. Immutable.
    static final class ErrorBars {
        /// `fixedVal`, `percentage`, `stdDev`, `stdErr` or `cust`.
        final String type;
        /// `both`, `plus` or `minus`.
        final String direction;
        /// The amount, percentage or number of deviations.
        final double value;
        /// Per point custom amounts, or null.
        final double[] plus;
        final double[] minus;

        ErrorBars(String type, String direction, double value, double[] plus, double[] minus) {
            this.type = type;
            this.direction = direction;
            this.value = value;
            this.plus = plus;
            this.minus = minus;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof ErrorBars)) {
                return false;
            }
            ErrorBars t = (ErrorBars) o;
            return type.equals(t.type) && direction.equals(t.direction) && value == t.value
                    && java.util.Arrays.equals(plus, t.plus)
                    && java.util.Arrays.equals(minus, t.minus);
        }

        @Override
        public int hashCode() {
            return type.hashCode();
        }

        /// The low and high ends of each point's bar.
        double[][] bounds(double[] y) {
            int n = y.length;
            double[] low = new double[n];
            double[] high = new double[n];
            double dev = 0;
            if ("stdDev".equals(type) || "stdErr".equals(type)) {
                double sd = deviation(y);
                dev = "stdErr".equals(type) ? sd / Math.sqrt(Math.max(1, count(y))) : sd * value;
            }
            for (int i = 0; i < n; i++) {
                double up;
                double down;
                if ("percentage".equals(type)) {
                    up = Math.abs(y[i]) * value / 100;
                    down = up;
                } else if ("cust".equals(type)) {
                    up = plus != null && i < plus.length ? plus[i] : 0;
                    down = minus != null && i < minus.length ? minus[i] : 0;
                } else if ("fixedVal".equals(type)) {
                    up = value;
                    down = value;
                } else {
                    up = dev;
                    down = dev;
                }
                high[i] = y[i] + ("minus".equals(direction) ? 0 : up);
                low[i] = y[i] - ("plus".equals(direction) ? 0 : down);
            }
            return new double[][]{low, high};
        }
    }

    private static int count(double[] y) {
        int n = 0;
        for (double v : y) {
            if (v == v) {
                n++;
            }
        }
        return n;
    }

    // the sample standard deviation, as a spreadsheet's STDEV
    private static double deviation(double[] y) {
        int n = count(y);
        if (n < 2) {
            return 0;
        }
        double sum = 0;
        for (double v : y) {
            if (v == v) {
                sum += v;
            }
        }
        double mean = sum / n;
        double sq = 0;
        for (double v : y) {
            if (v == v) {
                sq += (v - mean) * (v - mean);
            }
        }
        return Math.sqrt(sq / (n - 1));
    }

    /// The trendline's value at each `x`; NaN where it has none, such as before a moving
    /// average fills its period or where a logarithm of a non-positive number is needed.
    static double[] fit(Trend t, double[] x, double[] y) {
        int n = Math.min(x.length, y.length);
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            out[i] = Double.NaN;
        }
        if ("movingAvg".equals(t.type)) {
            for (int i = t.period - 1; i < n; i++) {
                double s = 0;
                int k = 0;
                for (int j = i - t.period + 1; j <= i; j++) {
                    if (y[j] == y[j]) {
                        s += y[j];
                        k++;
                    }
                }
                out[i] = k == 0 ? Double.NaN : s / k;
            }
            return out;
        }
        boolean logX = "log".equals(t.type) || "power".equals(t.type);
        boolean logY = "exp".equals(t.type) || "power".equals(t.type);
        int deg = "poly".equals(t.type) ? t.order : 1;
        // least squares on the transformed points: sums of x^k and x^k * y
        double[] sx = new double[2 * deg + 1];
        double[] sxy = new double[deg + 1];
        int used = 0;
        for (int i = 0; i < n; i++) {
            double xi = x[i];
            double yi = y[i];
            if (xi != xi || yi != yi || logX && xi <= 0 || logY && yi <= 0) {
                continue;
            }
            xi = logX ? MathUtil.log(xi) : xi;
            yi = logY ? MathUtil.log(yi) : yi;
            double p = 1;
            for (int k = 0; k < sx.length; k++) {
                sx[k] += p;
                if (k <= deg) {
                    sxy[k] += p * yi;
                }
                p *= xi;
            }
            used++;
        }
        if (used <= deg) {
            return out;
        }
        double[] c = solve(sx, sxy, deg + 1);
        if (c == null) {
            return out;
        }
        for (int i = 0; i < n; i++) {
            double xi = x[i];
            if (xi != xi || logX && xi <= 0) {
                continue;
            }
            double xt = logX ? MathUtil.log(xi) : xi;
            double v = 0;
            double p = 1;
            for (int k = 0; k <= deg; k++) {
                v += c[k] * p;
                p *= xt;
            }
            out[i] = logY ? MathUtil.exp(v) : v;
        }
        return out;
    }

    // solves the normal equations sum(x^(r+k)) c_k = sum(x^r y) by Gaussian elimination
    private static double[] solve(double[] sx, double[] sxy, int m) {
        double[][] a = new double[m][m + 1];
        for (int r = 0; r < m; r++) {
            for (int k = 0; k < m; k++) {
                a[r][k] = sx[r + k];
            }
            a[r][m] = sxy[r];
        }
        for (int col = 0; col < m; col++) {
            int piv = col;
            for (int r = col + 1; r < m; r++) {
                if (Math.abs(a[r][col]) > Math.abs(a[piv][col])) {
                    piv = r;
                }
            }
            if (Math.abs(a[piv][col]) < 1e-12) {
                return null;
            }
            double[] tmp = a[col];
            a[col] = a[piv];
            a[piv] = tmp;
            for (int r = 0; r < m; r++) {
                if (r != col) {
                    double f = a[r][col] / a[col][col];
                    for (int k = col; k <= m; k++) {
                        a[r][k] -= f * a[col][k];
                    }
                }
            }
        }
        double[] c = new double[m];
        for (int r = 0; r < m; r++) {
            c[r] = a[r][m] / a[r][r];
        }
        return c;
    }
}
