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

package com.codename1.ui;

/**
 * Allows access to package protected methods without exposing them thru official API
 */
public class Accessor {
    public static Object getNativeGraphics(Graphics g) {
        return g.getGraphics();
    }
    
    /**
     * Lets the threads behind {@code invokeAndBlock} end once they are idle.
     * For a host that is done with a whole generation of Codename One, such
     * as the test runner after a test.
     */
    public static void retireThreadPool() {
        RunnableWrapper.retireThreadPool();
    }

    /**
     * The implementation Display is actually running on, or null before
     * Display is initialized. Not the static {@code JavaSEPort.instance}:
     * every {@code new JavaSEPort()} overwrites that, and a test that builds a
     * port of its own for a unit check leaves it pointing at a port nothing
     * reads, so settings applied there never reach Display.
     */
    public static Object getDisplayImplementation() {
        return Display.isInitialized() ? Display.getInstance().getImplementation() : null;
    }

    public static boolean isScrollDecelerationMotionInProgress(Component cmp) {
        return cmp != null && cmp.isScrollDecelerationMotionInProgress();
    }
    
   
}