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

/**
 * Driver for the byte bound on the heap verifier's quarantine: garbage made of large
 * arrays, which the collector frees as legacy blocks and a CN1_GC_VERIFY build holds
 * back, poisoned, instead of returning to the allocator. 40,000 arrays of 64KB is
 * 2.5GB of them over the run, and fewer than the ring holds by count.
 */
public class QuarantineBoundApp {
    public static void main(String[] args) {
        int sum = 0;
        byte[][] window = new byte[16][];
        for (int i = 0; i < 40000; i++) {
            byte[] b = new byte[64 * 1024];
            b[i & 0xffff] = (byte) i;
            window[i & 15] = b;
            sum += window[(i * 7) & 15] == null ? 0 : 1;
            if ((i & 63) == 0) {
                // 4MB a millisecond: slow enough for the collector to keep up, so
                // the run is many short cycles and not a few long ones.
                try {
                    Thread.sleep(1);
                } catch (InterruptedException err) {
                    return;
                }
            }
        }
        System.out.println("RESULT=" + sum);
    }
}
