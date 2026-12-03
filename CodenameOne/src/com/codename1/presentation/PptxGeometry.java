/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Reads a DrawingML `a:custGeom` into a [CustomGeometry]: its guides (`avLst`, `gdLst`) are
/// evaluated against the shape's size, and every `arcTo` becomes the cubic curves that draw
/// it.
final class PptxGeometry {
    /// The most commands one freeform may have.
    private static final int MAX_COMMANDS = 100000;

    private final Map<String, Double> guides = new HashMap<String, Double>();
    private boolean bad;

    private PptxGeometry(double w, double h) {
        double ss = Math.min(w, h);
        double ls = Math.max(w, h);
        put("w", w);
        put("h", h);
        put("l", 0);
        put("t", 0);
        put("r", w);
        put("b", h);
        put("hc", w / 2);
        put("vc", h / 2);
        put("ss", ss);
        put("ls", ls);
        for (int d = 2; d <= 32; d *= 2) {
            put("wd" + d, w / d);
            put("hd" + d, h / d);
            put("ssd" + d, ss / d);
        }
        put("wd3", w / 3);
        put("hd3", h / 3);
        put("wd5", w / 5);
        put("hd5", h / 5);
        put("wd6", w / 6);
        put("hd6", h / 6);
        put("wd10", w / 10);
        put("ssd6", ss / 6);
        put("cd2", 10800000);
        put("cd4", 5400000);
        put("cd8", 2700000);
        put("3cd4", 16200000);
        put("3cd8", 8100000);
        put("5cd8", 13500000);
        put("7cd8", 18900000);
    }

    private void put(String n, double v) {
        guides.put(n, Double.valueOf(v));
    }

    private double value(String v) {
        if (v == null) {
            bad = true;
            return 0;
        }
        Double g = guides.get(v);
        if (g != null) {
            return g.doubleValue();
        }
        double d = PptxNode.number(v, Double.NaN);
        if (Double.isNaN(d)) {
            bad = true;
            return 0;
        }
        return d;
    }

    private static String[] words(String f) {
        String[] out = new String[4];
        int n = 0;
        int i = 0;
        while (i < f.length() && n < 4) {
            while (i < f.length() && f.charAt(i) == ' ') {
                i++;
            }
            int st = i;
            while (i < f.length() && f.charAt(i) != ' ') {
                i++;
            }
            if (i > st) {
                out[n++] = f.substring(st, i);
            }
        }
        return out;
    }

    private void guide(PptxNode gd) {
        String name = gd.attr("name");
        String f = gd.attr("fmla");
        if (name == null || f == null) {
            return;
        }
        String[] w = words(f);
        String op = w[0];
        double x = w[1] == null ? 0 : value(w[1]);
        double y = w[2] == null ? 0 : value(w[2]);
        double z = w[3] == null ? 0 : value(w[3]);
        double r;
        double rad = Math.PI / 10800000.0;
        if ("val".equals(op)) {
            r = x;
        } else if ("*/".equals(op)) {
            r = z == 0 ? 0 : x * y / z;
        } else if ("+-".equals(op)) {
            r = x + y - z;
        } else if ("+/".equals(op)) {
            r = z == 0 ? 0 : (x + y) / z;
        } else if ("?:".equals(op)) {
            r = x > 0 ? y : z;
        } else if ("abs".equals(op)) {
            r = Math.abs(x);
        } else if ("min".equals(op)) {
            r = Math.min(x, y);
        } else if ("max".equals(op)) {
            r = Math.max(x, y);
        } else if ("pin".equals(op)) {
            r = y < x ? x : y > z ? z : y;
        } else if ("sqrt".equals(op)) {
            r = Math.sqrt(Math.max(0, x));
        } else if ("mod".equals(op)) {
            r = Math.sqrt(x * x + y * y + z * z);
        } else if ("sin".equals(op)) {
            r = x * Math.sin(y * rad);
        } else if ("cos".equals(op)) {
            r = x * Math.cos(y * rad);
        } else if ("tan".equals(op)) {
            r = x * Math.tan(y * rad);
        } else if ("at2".equals(op)) {
            r = MathUtil.atan2(y, x) / rad;
        } else if ("cat2".equals(op)) {
            r = x * Math.cos(MathUtil.atan2(z, y));
        } else if ("sat2".equals(op)) {
            r = x * Math.sin(MathUtil.atan2(z, y));
        } else {
            bad = true;
            return;
        }
        if (Double.isNaN(r) || Double.isInfinite(r)) {
            r = 0;
        }
        put(name, r);
    }

    /// The freeform, or null when it cannot be drawn as written.
    static CustomGeometry read(PptxNode custGeom, double w, double h) {
        PptxNode pathLst = custGeom == null ? null : custGeom.child("pathLst");
        if (pathLst == null) {
            return null;
        }
        PptxGeometry g = new PptxGeometry(w, h);
        String[] lists = {"avLst", "gdLst"};
        for (int k = 0; k < lists.length; k++) {
            PptxNode l = custGeom.child(lists[k]);
            if (l != null) {
                List<PptxNode> gds = l.all("gd");
                for (int i = 0; i < gds.size(); i++) {
                    g.guide(gds.get(i));
                }
            }
        }
        CustomGeometry out = new CustomGeometry();
        List<PptxNode> paths = pathLst.all("path");
        int budget = MAX_COMMANDS;
        for (int k = 0; k < paths.size(); k++) {
            PptxNode p = paths.get(k);
            double pw = p.num("w", 0);
            double ph = p.num("h", 0);
            CustomGeometry.Sub sub = out.add(pw > 0 ? pw : w, ph > 0 ? ph : h,
                    !"none".equals(p.attr("fill")), p.flag("stroke", true));
            double cx = 0;
            double cy = 0;
            for (int i = 0; i < p.children.size() && budget-- > 0; i++) {
                PptxNode c = p.children.get(i);
                List<PptxNode> pts = c.all("pt");
                double[] q = new double[pts.size() * 2];
                for (int j = 0; j < pts.size(); j++) {
                    q[j * 2] = g.value(pts.get(j).attr("x"));
                    q[j * 2 + 1] = g.value(pts.get(j).attr("y"));
                }
                String n = c.name;
                if ("close".equals(n)) {
                    sub.op(CustomGeometry.CLOSE);
                } else if ("arcTo".equals(n)) {
                    double[] end = arc(sub, cx, cy, g.value(c.attr("wR")), g.value(c.attr("hR")),
                            g.value(c.attr("stAng")), g.value(c.attr("swAng")));
                    cx = end[0];
                    cy = end[1];
                } else {
                    byte op = "moveTo".equals(n) ? CustomGeometry.MOVE : "lnTo".equals(n)
                            ? CustomGeometry.LINE : "quadBezTo".equals(n) ? CustomGeometry.QUAD
                            : "cubicBezTo".equals(n) ? CustomGeometry.CUBIC : -1;
                    int need = op == CustomGeometry.CUBIC ? 6 : op == CustomGeometry.QUAD ? 4 : 2;
                    if (op < 0 || q.length < need) {
                        return null;
                    }
                    double[] use = new double[need];
                    System.arraycopy(q, 0, use, 0, need);
                    sub.op(op, use);
                    cx = use[need - 2];
                    cy = use[need - 1];
                }
            }
        }
        return g.bad || budget <= 0 || out.pathCount() == 0 ? null : out;
    }

    // DrawingML arc angles are 60000ths of a degree, measured on the circle the ellipse
    // is stretched from; the arc starts at the current point
    private static double[] arc(CustomGeometry.Sub sub, double x0, double y0, double wr,
            double hr, double st, double sw) {
        double a0 = st / 60000.0 * Math.PI / 180;
        double da = Math.max(-4 * Math.PI, Math.min(4 * Math.PI, sw / 60000.0 * Math.PI / 180));
        double ox = x0 - wr * Math.cos(a0);
        double oy = y0 - hr * Math.sin(a0);
        int n = Math.max(1, (int) Math.ceil(Math.abs(da) / (Math.PI / 2)));
        double step = da / n;
        double k = 4.0 / 3.0 * Math.tan(step / 4);
        double a = a0;
        double ex = x0;
        double ey = y0;
        for (int i = 0; i < n; i++) {
            double b = a + step;
            double c0 = Math.cos(a);
            double s0 = Math.sin(a);
            double c1 = Math.cos(b);
            double s1 = Math.sin(b);
            ex = ox + wr * c1;
            ey = oy + hr * s1;
            sub.op(CustomGeometry.CUBIC, ox + wr * (c0 - k * s0), oy + hr * (s0 + k * c0),
                    ox + wr * (c1 + k * s1), oy + hr * (s1 - k * c1), ex, ey);
            a = b;
        }
        return new double[] {ex, ey};
    }
}
