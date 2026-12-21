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
package com.codename1.impl.backend;

import com.codename1.backend.ByteSink;
import com.codename1.backend.Json;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Json.writeDouble must spell every double exactly as Double.toString does (null for
/// NaN and the infinities), since it replaced boxing plus toString in generated codecs.
/// This runs on the JVM, so it holds the fast path to HotSpot's Double.toString; it
/// does not exercise ParparVM's native toStringImpl, which the fallback calls there.
class JsonWriteDoubleTest {
    private static String write(double d) {
        ByteSink out = new ByteSink(32);
        Json.writeDouble(d, out);
        return new String(out.bytes(), 0, out.length(), java.nio.charset.StandardCharsets.US_ASCII);
    }

    private static void check(double d) {
        String expected = Double.isNaN(d) || Double.isInfinite(d) ? "null" : Double.toString(d);
        assertEquals(expected, write(d), "for bits " + Long.toHexString(Double.doubleToRawLongBits(d)));
    }

    @Test
    void edgeCases() {
        double[] values = {0.0, -0.0, 1.0, -1.0, 0.001, 0.000999999, 0.0010000001, 1e7, 9999999.0,
            9999999.999999, 9999999.9999999, 1e7 - 1e-9, 0.1 + 0.2, 100.0, 9.5, 10.0, 123456.789012,
            123456.7890123, 0.123456, 0.1234567, 1.000001, 1.0000001, Double.MIN_VALUE,
            Double.MAX_VALUE, Double.MIN_NORMAL, 4.9e-324, 2.2250738585072009e-308, 1e-3 * (1 - 1e-16),
            Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 1e23, 2e-3, 8.41e21,
            0.3, 0.7, 2.675, 1.005, 4.35, 0.015, 1e6 + 0.5, 1e6 + 0.05, 999999.5, 5e-324};
        for (double d : values) {
            check(d);
            check(-d);
        }
    }

    @Test
    void decimalsWithFewFractionDigits() {
        Random r = new Random(42);
        for (int i = 0; i < 300000; i++) {
            int k = r.nextInt(9);
            long scale = 1;
            for (int j = 0; j < k; j++) {
                scale *= 10;
            }
            long m = (long) (r.nextDouble() * 1e7 * scale);
            check(m / (double) scale);
            check(-(m / (double) scale));
        }
    }

    @Test
    void randomBitsAndNeighbours() {
        Random r = new Random(7);
        for (int i = 0; i < 300000; i++) {
            double d = Double.longBitsToDouble(r.nextLong());
            check(d);
            double plain = r.nextDouble() * Math.pow(10, r.nextInt(11) - 3);
            check(plain);
            check(Math.nextUp(plain));
            check(Math.nextDown(plain));
            check(Math.rint(plain * 100) / 100);
            check(Math.nextUp(Math.rint(plain * 100) / 100));
        }
    }
}
