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
package com.codename1.system;

import com.codename1.io.Log;
import com.codename1.io.NetworkEvent;
import com.codename1.ui.CN;
import com.codename1.ui.Dialog;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.Toolbar;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.util.Resources;

import static com.codename1.ui.CN.addNetworkErrorListener;

/// Optional helper class that implements the Codename One lifecycle methods with reasonable default
/// implementations to help keep sample code smaller.
public class Lifecycle {
    private Form current;
    private boolean started;
    private Resources theme;

    /// Invoked when the app is "cold launched", this acts like a constructor
    ///
    /// #### Parameters
    ///
    /// - `context`: some OSs might pass a native object representing platform internal information
    public void init(Object context) {
        // use two network threads instead of one
        CN.updateNetworkThreadCount(getNetworkThreadCount());

        theme = UIManager.initFirstTheme(getThemeName());

        // Enable Toolbar on all Forms by default
        Toolbar.setGlobalToolbar(true);

        bindCrashProtection();

        addNetworkErrorListener(new ActionListener<NetworkEvent>() {
            @Override
            public void actionPerformed(NetworkEvent err) {
                handleNetworkError(err);
            }
        });
    }

    /// Callback that can be overriden to disable or modify crash protection
    protected void bindCrashProtection() {
        // Pro only feature
        Log.bindCrashProtection(true);
    }

    /// Returns the default number of network thread count
    ///
    /// #### Returns
    ///
    /// currently two threads
    protected int getNetworkThreadCount() {
        return 2;
    }

    /// Returns the name of the global theme file, by default it's "/theme". Can be overriden by subclasses to
    /// load a different file name
    ///
    /// #### Returns
    ///
    /// "/theme"
    protected String getThemeName() {
        return "/theme";
    }

    /// The theme instance
    ///
    /// #### Returns
    ///
    /// the theme
    public Resources getTheme() {
        return theme;
    }

    /// Invoked on a network error callback. The default shows a dialog, unless this is an error status
    /// such as 404 that the callback of the request receives, as it does with the `modernDefaults`
    /// build hint.
    ///
    /// #### Parameters
    ///
    /// - `err`: the network error event
    protected void handleNetworkError(NetworkEvent err) {
        if (err.getError() == null && err.getConnectionRequest() != null
                && err.getConnectionRequest().isErrorCodeInResponse()) {
            return;
        }
        // prevent the event from propagating
        err.consume();
        if (err.getError() != null) {
            Log.e(err.getError());
        }
        Log.sendLogAsync();
        Dialog.show("Connection Error", "There was a networking error in the connection to " + err.getConnectionRequest().getUrl(), "OK", null);
    }

    /// Called by the OS on the first launch and every time the application comes back to the
    /// foreground: after `stop()`, when the user taps a notification, or when another application
    /// (a provisioning flow, a share sheet, a payment app) brings this one forward.
    ///
    /// Shows the form the application was on through `#onResume(Form)` when there is one, and calls
    /// `#runApp()` otherwise. Either way it then schedules `#onReady(boolean)`, which runs after
    /// this method has returned.
    ///
    /// Do not block here, or in `runApp()` or `onResume(Form)`, which run inside it: no modal
    /// `Dialog.show()`, `invokeAndBlock()` or `NetworkManager.addToQueueAndWait()`. The OS expects
    /// this method to return, and a push can arrive while it is blocked. The simulator throws a
    /// `com.codename1.ui.BlockingDisallowedException` for a blocking call made here so the mistake
    /// is found at the line that makes it. Put such code in `onReady(boolean)`.
    public void start() {
        final boolean firstLaunch = !started;
        started = true;
        if (current != null) {
            onResume(current);
        } else {
            runApp();
        }
        CN.callSerially(new Runnable() {
            @Override
            public void run() {
                onReady(firstLaunch);
            }
        });
    }

    /// Shows the first form of the application. Called by `#start()` when there is no form to
    /// return to: on the first launch, and on a later start when `stop()` found none.
    ///
    /// It runs inside `start()`, so it must not block; see `#start()`. Build and show the form
    /// here, and do anything that waits -- a login check against the server, an SDK that shows its
    /// own dialog, a permission prompt -- in `#onReady(boolean)`.
    public void runApp() {
        Form hello = new Form("Hello", BoxLayout.y());
        hello.add(new Label("You should override runApp() with your code"));
        hello.show();
    }

    /// Called by `#start()` when the application returns to the foreground with a form to
    /// return to. The default shows `current` again. Override it to refresh what that form shows,
    /// or to route somewhere else, for example back to a login form after a timeout.
    ///
    /// It runs inside `start()`, so it must not block; see `#start()`.
    ///
    /// #### Parameters
    ///
    /// - `current`: the form that was showing when the application was stopped
    protected void onResume(Form current) {
        current.show();
    }

    /// Called once the application is on screen and `#start()` has returned: after the first
    /// launch and after every resume, as its own task on the EDT.
    ///
    /// This is the place for startup work that waits or shows something on top of the form:
    /// validation dialogs, a backend or SDK call, re-authentication when the application
    /// returns. Blocking calls are allowed here. Pushes that arrive while such a call is in
    /// progress are held until it returns (see `com.codename1.push.Push#setDeliveryDeferred(boolean)`),
    /// so a `push()` callback does not run in the middle of it.
    ///
    /// The default does nothing.
    ///
    /// #### Parameters
    ///
    /// - `firstLaunch`: true the first time after the application process started, false on a resume
    protected void onReady(boolean firstLaunch) {
    }

    /// Callback when the app is suspended
    public void stop() {
        current = CN.getCurrentForm();
        if (current instanceof Dialog) {
            ((Dialog) current).dispose();
            current = CN.getCurrentForm();
        }
    }

    /// Callback when the app is destroyed
    public void destroy() {
    }

    /// Invoked when the app is launched or resumed because the user shared content
    /// (text, a URL, a file or an image) into it from another application. The default
    /// implementation does nothing; override it to handle the shared payload.
    ///
    /// This is delivered on the EDT. File and image items are exposed as
    /// `com.codename1.io.FileSystemStorage` paths.
    ///
    /// #### Parameters
    ///
    /// - `content`: the shared content
    public void onReceivedSharedContent(com.codename1.share.SharedContent content) {
    }
    
    /// Returns the form currently stored by this `Lifecycle` instance for
    /// application resume handling.
    ///
    /// In most application code, use `CN.getCurrentForm()` instead, as it returns
    /// the form that is actually displayed on the screen. This method is only useful
    /// when subclassing `Lifecycle` and you need to inspect or customize the form
    /// remembered by `stop()` and restored by `start()`, which may differ from the
    /// form currently displayed by the Codename One implementation.
    ///
    /// #### Returns
    ///
    /// the form stored in this lifecycle, or `null` if no form has been stored
    protected Form getCurrentForm() {
        return current;
    }

    /// The current form within the application lifecycle which possibly differs from the one in the implementation
    ///
    /// #### Parameters
    ///
    /// - `current`: the new current Form
    protected void setCurrentForm(Form current) {
        this.current = current;
    }
}
