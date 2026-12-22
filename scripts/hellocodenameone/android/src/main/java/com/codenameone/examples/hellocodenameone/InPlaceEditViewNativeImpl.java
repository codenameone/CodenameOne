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
package com.codenameone.examples.hellocodenameone;

import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.impl.android.InPlaceEditView;
import com.codename1.impl.android.AndroidImplementation;
import com.codename1.impl.android.AndroidNativeUtil;
import com.codename1.impl.android.CodenameOneSurface;
import com.codenameone.examples.hellocodenameone.tests.InPlaceEditViewTest;

public class InPlaceEditViewNativeImpl {
    public void runReproductionTest() {
        Display.getInstance().callSerially(() -> {
            try {
                java.lang.reflect.Method getImplMethod = Display.class.getDeclaredMethod("getImplementation");
                getImplMethod.setAccessible(true);
                final Object impl = getImplMethod.invoke(Display.getInstance());

                if (!(impl instanceof AndroidImplementation)) {
                    Display.getInstance().callSerially(() -> InPlaceEditViewTest.onError("Implementation is not AndroidImplementation: " + impl.getClass().getName()));
                    return;
                }
                final AndroidImplementation androidImpl = (AndroidImplementation) impl;

                Form f = new Form("Test NPE", new BoxLayout(BoxLayout.Y_AXIS));
                final TextArea ta = new TextField("Test");
                f.add(ta);
                f.show();
                f.revalidate();

                new Thread(() -> {
                    try {
                        String highlight = focusHighlightProblem();
                        if (highlight != null) {
                            Display.getInstance().callSerially(() -> InPlaceEditViewTest.onError(highlight));
                            return;
                        }
                        String stop = stopWithoutKeyboardProblem(androidImpl, ta);
                        if (stop != null) {
                            Display.getInstance().callSerially(() -> InPlaceEditViewTest.onError(stop));
                            return;
                        }
                        for (int i = 0; i < 50; i++) {
                            // Start editing
                            callOnEdtAndWait(() -> InPlaceEditView.edit(androidImpl, ta, ta.getConstraint()));

                            // Schedule reLayoutEdit calls
                            for (int j = 0; j < 5; j++) {
                                callOnEdtAndWait(() -> InPlaceEditView.reLayoutEdit());
                                Thread.sleep(10);
                            }

                            // stopEdit removes Android views and requires Android's UI thread,
                            // not the CN1 EDT. The production wrapper performs that handoff
                            // and waits for teardown while queued relayouts can still race it.
                            //
                            // The last stop closes the keyboard. In async edit mode (the
                            // default) a plain stop leaves it up for the next field, so the
                            // session outlived the test: every later test ran with the IME
                            // open and a native editor caret in its capture. Forcing the
                            // close after the session has ended does nothing, so it has to
                            // be this stop.
                            final boolean last = i == 49;
                            callOnEdtAndWait(() -> AndroidImplementation.stopEditing(last));
                        }
                        Display.getInstance().callSerially(() -> InPlaceEditViewTest.onSuccess());
                    } catch (Throwable t) {
                        t.printStackTrace();
                        Display.getInstance().callSerially(() -> InPlaceEditViewTest.onError(t.toString()));
                    }
                }).start();

            } catch (Throwable t) {
                t.printStackTrace();
                Display.getInstance().callSerially(() -> InPlaceEditViewTest.onError(t.toString()));
            }
        });
    }

    /// Closing an edit with Enter takes the window out of touch mode -- Enter is a navigation
    /// key -- and hands focus to the Codename One view. Android 8 and later lays its default
    /// focus highlight, the theme's 12% black, over a focused view that has no focus state of
    /// its own while the window is out of touch mode, so the whole application went grey
    /// until something else took the focus. The view has to have that highlight off.
    ///
    /// @return why the check failed, or null when the highlight is off or the platform has none
    private static String focusHighlightProblem() throws InterruptedException {
        if (android.os.Build.VERSION.SDK_INT < 26) {
            return null;
        }
        final android.app.Activity activity = AndroidNativeUtil.getActivity();
        if (activity == null) {
            return "no activity to find the Codename One view in";
        }
        final String[] problem = new String[1];
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        activity.runOnUiThread(() -> {
            try {
                android.view.View view = findSurface(activity.getWindow().getDecorView());
                if (view == null) {
                    problem[0] = "no Codename One view in the window";
                } else if (view.getDefaultFocusHighlightEnabled()) {
                    problem[0] = view.getClass().getName() + " draws Android's default focus highlight: "
                            + "Enter closing a text field greys the whole application";
                }
            } finally {
                done.countDown();
            }
        });
        if (!done.await(10, java.util.concurrent.TimeUnit.SECONDS)) {
            return "the UI thread did not answer the focus highlight check";
        }
        return problem[0];
    }

    /// stopTextEditing(Runnable) called back only on the resize the keyboard going down brings.
    /// With no keyboard on screen to go down -- a window that pans, a floating keyboard, a
    /// hardware keyboard -- nothing resized and it never called back, so the Toolbar's menu did
    /// not open when tapped while a field was edited. Editing starts here with the on-screen
    /// keyboard suppressed, so the stop has no resize to wait for.
    ///
    /// @return why the check failed, or null when the callback ran
    private static String stopWithoutKeyboardProblem(final AndroidImplementation impl, final TextArea ta)
            throws Throwable {
        callOnEdtAndWait(() -> Display.getInstance().setProperty("showVkb", "false"));
        try {
            callOnEdtAndWait(() -> InPlaceEditView.edit(impl, ta, ta.getConstraint()));
            // the edit starts on the UI thread, and a keyboard an earlier test left up goes down
            // with a resize of its own: let both settle so the stop below brings none
            Thread.sleep(1500);
            final java.util.concurrent.CountDownLatch called = new java.util.concurrent.CountDownLatch(1);
            callOnEdtAndWait(() -> impl.stopTextEditing(called::countDown));
            if (!called.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                return "stopTextEditing(Runnable) never called back: no keyboard went down, so no resize came";
            }
            return null;
        } finally {
            callOnEdtAndWait(() -> Display.getInstance().setProperty("showVkb", null));
        }
    }

    private static android.view.View findSurface(android.view.View view) {
        if (view instanceof CodenameOneSurface) {
            return view;
        }
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                android.view.View found = findSurface(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void callOnEdtAndWait(Runnable action) throws Throwable {
        final java.util.concurrent.atomic.AtomicReference<Throwable> failure =
                new java.util.concurrent.atomic.AtomicReference<Throwable>();
        Display.getInstance().callSeriallyAndWait(() -> {
            try {
                action.run();
            } catch (Throwable t) {
                failure.set(t);
            }
        });
        // callSeriallyAndWait does not propagate EDT exceptions to the worker.
        // Forward them so a failed iteration cannot become a successful test.
        if (failure.get() != null) {
            throw failure.get();
        }
    }

    public boolean isSupported() {
        return true;
    }

}
