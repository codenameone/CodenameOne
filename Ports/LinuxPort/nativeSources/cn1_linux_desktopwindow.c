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

/*
 * Additional desktop windows for the Linux port.
 *
 * The application's main window keeps its own file statics in cn1_linux_window.c
 * and is untouched by this file. A Codename One Window takes a slot in the table
 * below, with its own GtkWindow, GtkOverlay, GtkDrawingArea, GtkFixed peer layer
 * and cairo back buffer, so the existing single-window path cannot change.
 *
 * Routing is free here: every GTK signal handler already receives a gpointer, so
 * passing the slot as the closure data makes each handler window-scoped with no
 * lookup at all. The message loop needs no change either -- gtk_main_iteration
 * already services every window in the process.
 *
 * GTK is not thread safe, so every entry point runs on the GTK main thread. The
 * EDT-facing natives marshal through cn1LinuxRunOnMainAndWait, which the port
 * already uses for exactly this.
 */

#include "cn1_linux.h"
#include "cn1_linux_gfx.h"
#include <gtk/gtk.h>
#include <string.h>
#include <pthread.h>
#include <stdlib.h>

/* Defined in cn1_linux_window.c beside the main window's capture, which reads
 * the same kind of cairo surface. */
int cn1LinuxSurfaceToPng(cairo_surface_t* surface, unsigned char** outData, int* outLen);

typedef struct {
    GtkWidget* window;
    GtkWidget* overlay;
    GtkWidget* drawingArea;
    GtkWidget* fixed;         /* positioned native peers live here */
    CN1Graphics g;            /* the window's cairo back buffer */
    int width;
    int height;
    int x;
    int y;
    int windowId;
    int monitorIndex;
    int inUse;
    /* Pinch baseline, per window rather than per process: GDK reports scale
     * cumulatively from the gesture's BEGIN, so the previous value is what turns
     * it into the incremental multiplier Codename One dispatches. */
    double pinchLastScale;
    /* Smooth-scroll residue, per window for the same reason as the pinch baseline.
     * GDK reports touchpad scrolling as a stream of fractional notches; whole
     * notches are dispatched and the remainder is carried here. */
    double scrollResidueX;
    double scrollResidueY;
    /* The outer size setWindowBounds asked for, held until the window-manager
     * frame is known. gdk_window_get_frame_extents() reports the client rectangle
     * until the window is realized AND the WM has attached a frame, which is
     * usually after the app has already called setWindowBounds -- so the
     * conversion cannot be done where the request arrives. */
    int requestedOuterW;
    int requestedOuterH;
    int outerSizePending;
    /* Back-buffer replacement is deferred to the drawing thread, mirroring the
     * Windows port's pendingResize: GTK reports a resize on its own thread while
     * the event dispatch thread may be painting through g.cr, and freeing the
     * context or surface underneath it crashes or corrupts the frame. */
    /* The touch sequence this window is tracking, so two windows can each follow
     * their own contact. */
    void* touchSeq;
    volatile int pendingResize;
    int pendingW;
    int pendingH;
    /* Held while GTK reads the surface to blit it, and while the drawing thread
     * swaps it. Those are the only two places one thread can destroy what the
     * other is using. */
    pthread_mutex_t bufferLock;
} CN1LinuxWindow;

static CN1LinuxWindow cn1DesktopWindows[CN1_MAX_DESKTOP_WINDOWS];

static CN1LinuxWindow* slotAt(int slot) {
    if (slot < 0 || slot >= CN1_MAX_DESKTOP_WINDOWS) {
        return 0;
    }
    if (!cn1DesktopWindows[slot].inUse) {
        return 0;
    }
    return &cn1DesktopWindows[slot];
}

static void cn1DesktopResizeBuffer(CN1LinuxWindow* w, int width, int height);
static int cn1DesktopIsTouchSource(GdkEvent* e);

/* Called by the port at the start of a frame, on the drawing thread, which is
 * what makes it the safe point to swap the back buffer. */
CN1Graphics* cn1LinuxDesktopGraphics(int slot) {
    CN1LinuxWindow* w = slotAt(slot);
    if (w == 0) {
        return 0;
    }
    if (w->pendingResize) {
        pthread_mutex_lock(&w->bufferLock); // cn1-blocking: w->bufferLock guards the window back buffer surface (cairo paint, resize, PNG copy); holders never wait
        /* Re-checked under the lock: GTK can report another resize between the
         * test above and here. */
        if (w->pendingResize) {
            /* Claimed before the buffer work, not cleared after it, so a configure
             * that arrives meanwhile re-arms rather than being erased. */
            int width = w->pendingW;
            int height = w->pendingH;
            w->pendingResize = 0;
            cn1DesktopResizeBuffer(w, width, height);
        }
        pthread_mutex_unlock(&w->bufferLock);
    }
    return &w->g;
}

GtkWidget* cn1LinuxDesktopDrawingArea(int slot) {
    CN1LinuxWindow* w = slotAt(slot);
    return w == 0 ? 0 : w->drawingArea;
}

GtkWidget* cn1LinuxDesktopWidget(int slot) {
    CN1LinuxWindow* w = slotAt(slot);
    return w == 0 ? 0 : w->window;
}

GtkWidget* cn1LinuxDesktopFixed(int slot) {
    CN1LinuxWindow* w = slotAt(slot);
    return w == 0 ? 0 : w->fixed;
}

/* ------------------------------------------------------------ back buffer */

static void cn1DesktopResizeBuffer(CN1LinuxWindow* w, int width, int height) {
    if (width <= 0) width = 1;
    if (height <= 0) height = 1;
    if (w->g.cr) {
        cairo_destroy(w->g.cr);
    }
    if (w->g.surface) {
        cairo_surface_destroy(w->g.surface);
    }
    w->g.surface = cairo_image_surface_create(CAIRO_FORMAT_ARGB32, width, height);
    w->g.cr = cairo_create(w->g.surface);
    w->g.width = width;
    w->g.height = height;
    w->g.color = 0;
    w->g.alpha = 255;
    w->g.clipX = 0;
    w->g.clipY = 0;
    w->g.clipW = width;
    w->g.clipH = height;
    w->g.clipIsRect = 1;
    /* Enables the #5273 flush-region clip clamp, as for the main window: a clip
     * set while a component paints is confined to the region about to be flushed
     * so a fill cannot escape into the retained surface. */
    w->g.isWindowTarget = 1;
    cairo_matrix_init_identity(&w->g.transform);
}

/* ------------------------------------------------------- monitors */

static int cn1DesktopMonitorIndexFor(GtkWidget* window) {
    GdkDisplay* display = gdk_display_get_default();
    GdkWindow* gdkWindow;
    GdkMonitor* mon;
    int count;
    int iter;
    if (display == 0 || window == 0) {
        return 0;
    }
    gdkWindow = gtk_widget_get_window(window);
    if (gdkWindow == 0) {
        return 0;
    }
    mon = gdk_display_get_monitor_at_window(display, gdkWindow);
    count = gdk_display_get_n_monitors(display);
    for (iter = 0; iter < count; iter++) {
        if (gdk_display_get_monitor(display, iter) == mon) {
            return iter;
        }
    }
    return 0;
}

/* --------------------------------------------------------- GTK callbacks */

static gboolean cn1DesktopOnDraw(GtkWidget* widget, cairo_t* cr, gpointer data) {
    CN1LinuxWindow* w = (CN1LinuxWindow*) data;
    (void) widget;
    if (w != 0) {
        /* Locked so the drawing thread cannot swap the surface out from under
         * this blit. */
        pthread_mutex_lock(&w->bufferLock); // cn1-blocking: w->bufferLock guards the window back buffer surface (cairo paint, resize, PNG copy); holders never wait
        if (w->g.surface) {
            cairo_set_source_surface(cr, w->g.surface, 0, 0);
            cairo_paint(cr);
        }
        pthread_mutex_unlock(&w->bufferLock);
    }
    return FALSE;
}

static gboolean cn1DesktopOnConfigure(GtkWidget* widget, GdkEventConfigure* e, gpointer data) {
    CN1LinuxWindow* w = (CN1LinuxWindow*) data;
    (void) widget;
    if (w == 0) {
        return FALSE;
    }
    if (e->width != w->width || e->height != w->height) {
        w->width = e->width;
        w->height = e->height;
        /* Recorded, not applied: this runs on the GTK thread and the event
         * dispatch thread may be part way through a frame on the current buffer.
         * cn1LinuxDesktopGraphics applies it between frames.
         *
         * Under bufferLock, which is the lock the consumer already re-checks the
         * flag under. Written unlocked, a configure arriving while the consumer was
         * inside cn1DesktopResizeBuffer had its request cleared on the way out: the
         * framework still got the SIZE_CHANGED below and laid the window out at the
         * new size, while the cairo surface stayed at the old one -- clipped or
         * blank until the next resize. */
        pthread_mutex_lock(&w->bufferLock); // cn1-blocking: w->bufferLock guards the window back buffer surface (cairo paint, resize, PNG copy); holders never wait
        w->pendingW = w->width;
        w->pendingH = w->height;
        w->pendingResize = 1;
        pthread_mutex_unlock(&w->bufferLock);
        cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_SIZE_CHANGED, w->width, w->height, 0);
    }
    /* Position and monitor are handled by cn1DesktopOnWindowConfigure, on the top
     * level. They were handled here, on the drawing area, where e->x and e->y are
     * the child's offset inside its parent -- which does not change when the user
     * drags the window, so a move was never reported at all and the cached monitor
     * never refreshed. */
    return FALSE;
}

/* Moves and monitor changes, observed on the top level rather than on the drawing
 * area: dragging a window changes the toplevel's position while leaving the child's
 * allocation untouched, so the drawing area sees no configure event. */
/* Defined with the other geometry helpers below; used here because configure-event
 * is where a deferred outer size finally becomes applicable. */
static void cn1DesktopApplyPendingOuterSize(CN1LinuxWindow* w);

static gboolean cn1DesktopOnWindowConfigure(GtkWidget* widget, GdkEventConfigure* e,
        gpointer data) {
    CN1LinuxWindow* w = (CN1LinuxWindow*) data;
    (void) widget;
    if (w == 0) {
        return FALSE;
    }
    if (e->x != w->x || e->y != w->y) {
        w->x = e->x;
        w->y = e->y;
        cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_WINDOW_MOVED, 0, 0, 0);
    }
    cn1DesktopApplyPendingOuterSize(w);
    {
        int now = cn1DesktopMonitorIndexFor(w->window);
        if (now != w->monitorIndex) {
            w->monitorIndex = now;
            cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_WINDOW_MONITOR, 0, 0, now);
        }
    }
    return FALSE;
}

static int cn1DesktopButtonMask(guint button) {
    switch (button) {
        case 1: return CN1_PE_MASK_PRIMARY;
        case 2: return CN1_PE_MASK_MIDDLE;
        case 3: return CN1_PE_MASK_SECONDARY;
        case 8: return CN1_PE_MASK_BACK;
        case 9: return CN1_PE_MASK_FORWARD;
        default: return CN1_PE_MASK_PRIMARY;
    }
}

static gboolean cn1DesktopOnButton(GtkWidget* widget, GdkEventButton* e, gpointer data) {
    CN1LinuxWindow* w = (CN1LinuxWindow*) data;
    (void) widget;
    if (cn1DesktopIsTouchSource((GdkEvent*) e)) {
        /* Handled by cn1DesktopOnTouch, flagged as touch. */
        return TRUE;
    }
    if (w == 0) {
        return FALSE;
    }
    if (e->type == GDK_BUTTON_PRESS) {
        cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_POINTER_PRESSED,
                (int) e->x, (int) e->y, cn1DesktopButtonMask(e->button) | cn1LinuxPointerSourceFlag((GdkEvent*) e));
    } else if (e->type == GDK_BUTTON_RELEASE) {
        cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_POINTER_RELEASED,
                (int) e->x, (int) e->y, cn1DesktopButtonMask(e->button) | cn1LinuxPointerSourceFlag((GdkEvent*) e));
    }
    return FALSE;
}

/* The pointer left a SECONDARY window: clear its hover. -1,-1 is the agreed "nothing is
 * under the pointer" coordinate, the same one the main window and the Windows port use.
 * GDK_NOTIFY_INFERIOR is the pointer moving onto a child, which has not left at all. */
static gboolean cn1DesktopOnLeave(GtkWidget* widget, GdkEventCrossing* e, gpointer data) {
    CN1LinuxWindow* w = (CN1LinuxWindow*) data;
    (void) widget;
    if (w != 0 && e->detail != GDK_NOTIFY_INFERIOR) {
        cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_POINTER_HOVER, -1, -1,
                cn1LinuxPointerSourceFlag((GdkEvent*) e));
    }
    return FALSE;
}

static gboolean cn1DesktopOnMotion(GtkWidget* widget, GdkEventMotion* e, gpointer data) {
    CN1LinuxWindow* w = (CN1LinuxWindow*) data;
    int mask = 0;
    (void) widget;
    if (cn1DesktopIsTouchSource((GdkEvent*) e)) {
        /* Synthesized from a contact cn1DesktopOnTouch already reported. */
        return TRUE;
    }
    if (w == 0) {
        return FALSE;
    }
    if (e->state & GDK_BUTTON1_MASK) { mask |= CN1_PE_MASK_PRIMARY; }
    if (e->state & GDK_BUTTON2_MASK) { mask |= CN1_PE_MASK_MIDDLE; }
    if (e->state & GDK_BUTTON3_MASK) { mask |= CN1_PE_MASK_SECONDARY; }
    if (mask != 0) {
        cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_POINTER_DRAGGED,
                (int) e->x, (int) e->y, mask | cn1LinuxPointerSourceFlag((GdkEvent*) e));
    } else {
        /* Buttonless motion in a SECONDARY window is hover, dropped here for the same
         * reason it was dropped in the main window: a mobile port has no use for it.
         * windowPointerHover routes by window id, so a control in a secondary window
         * reaches the hover state like any other. */
        cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_POINTER_HOVER,
                (int) e->x, (int) e->y, cn1LinuxPointerSourceFlag((GdkEvent*) e));
    }
    return FALSE;
}

/* Same shape as the main window's cn1OnScroll, with the window id attached so the
 * event dispatch thread scrolls this window's content rather than the main form's.
 * One notch == 120 units, the WHEEL_DELTA the implementation converts to pixels. */
static gboolean cn1DesktopOnScroll(GtkWidget* widget, GdkEventScroll* e, gpointer data) {
    CN1LinuxWindow* w = (CN1LinuxWindow*) data;
    (void) widget;
    if (w == 0) {
        return FALSE;
    }
    if (e->direction == GDK_SCROLL_UP) {
        cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_MOUSE_WHEEL, (int) e->x, (int) e->y, 120);
    } else if (e->direction == GDK_SCROLL_DOWN) {
        cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_MOUSE_WHEEL, (int) e->x, (int) e->y, -120);
    } else if (e->direction == GDK_SCROLL_LEFT) {
        cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_MOUSE_HWHEEL, (int) e->x, (int) e->y, -120);
    } else if (e->direction == GDK_SCROLL_RIGHT) {
        cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_MOUSE_HWHEEL, (int) e->x, (int) e->y, 120);
    } else if (e->direction == GDK_SCROLL_SMOOTH) {
        /* Two-finger touchpad scrolling arrives here and nowhere else. A touchpad
         * reports no discrete steps, so GDK emits only a smooth event for it, and
         * gdk_window.c drops that event before delivery unless the widget selected
         * GDK_SMOOTH_SCROLL_MASK -- which is why the mask above is not optional.
         * Selecting it also makes GDK drop the pointer-emulated discrete events a
         * real wheel produces, so the branches above and this one cannot both fire
         * for one physical movement.
         *
         * The deltas are fractions of a notch and arrive continuously, so they
         * cannot be forwarded one for one: wheelUnits() on the Java side floors any
         * sub-notch delta to a whole notch, which would turn a gentle drag into a
         * page-a-frame stampede. Only whole notches are dispatched; the remainder
         * stays in the window until it adds up. */
        int vertical;
        int horizontal;
        if (e->is_stop) {
            /* Kinetic end-of-gesture marker. Dropping the residue keeps the next
             * gesture from inheriting a partial notch from this one. */
            w->scrollResidueX = 0;
            w->scrollResidueY = 0;
            return TRUE;
        }
        vertical = cn1LinuxTakeWholeNotches(e->delta_y, &w->scrollResidueY);
        horizontal = cn1LinuxTakeWholeNotches(e->delta_x, &w->scrollResidueX);
        if (vertical != 0) {
            /* delta_y grows downwards, the direction GDK_SCROLL_DOWN reports as
             * negative units above. */
            cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_MOUSE_WHEEL,
                    (int) e->x, (int) e->y, -vertical * 120);
        }
        if (horizontal != 0) {
            cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_MOUSE_HWHEEL,
                    (int) e->x, (int) e->y, horizontal * 120);
        }
    }
    return TRUE;
}

static gboolean cn1DesktopOnKey(GtkWidget* widget, GdkEventKey* e, gpointer data) {
    CN1LinuxWindow* w = (CN1LinuxWindow*) data;
    (void) widget;
    if (w == 0) {
        return FALSE;
    }
    /* When a native peer inside this window holds the focus -- the text editor's
     * GtkEntry/GtkTextView, a WebKit view, an application @NativeInterface widget --
     * the keystroke belongs to that widget, not to the Codename One hierarchy.
     * Returning FALSE without queueing lets GtkWindow's default handler forward it
     * to the focused widget and nowhere else; queueing first meant typing into a
     * native editor *also* reached the window's focused component and its key
     * listeners, firing shortcuts while the user was typing. The main window has
     * had this guard from the start.
     *
     * Once the peer is torn down GTK clears the toplevel focus, so Codename One
     * keys resume by themselves. */
    if (w->window != 0) {
        GtkWidget* focus = gtk_window_get_focus(GTK_WINDOW(w->window));
        if (focus != 0 && focus != w->drawingArea) {
            return FALSE;
        }
    }
    if (cn1LinuxTextInputFilter((int) (w - cn1DesktopWindows), e)) {
        return TRUE;
    }
    /* Same mapping the main window uses: GDK encodes many Unicode keyvals
     * differently from their code point, so a raw keyval gives the wrong key code
     * for anything outside ASCII. Navigation keys have no Unicode mapping and fall
     * back to the keyval, which is what the event loop recognises for them. */
    {
        int code = (int) gdk_keyval_to_unicode(e->keyval);
        if (code == 0) {
            code = (int) e->keyval;
        }
        cn1LinuxPushWindowEvent(w->windowId,
                e->type == GDK_KEY_PRESS ? CN1_EVENT_KEY_PRESSED : CN1_EVENT_KEY_RELEASED,
                0, 0, code);
    }
    return FALSE;
}

/* Minimize and restore. Without this the framework goes on treating a minimized
 * window as displayed: it keeps painting it, and an animation in it keeps the event
 * dispatch thread awake indefinitely. */
/* Displays being attached, removed or reconfigured. Connected once, the first time
 * a window is created, because GdkDisplay outlives every window. */
static void cn1DesktopMonitorPropertyChanged(GObject* obj, GParamSpec* spec, gpointer data) {
    (void) obj;
    (void) spec;
    (void) data;
    cn1LinuxPushWindowEvent(0, CN1_EVENT_MONITORS_CHANGED, 0, 0, 0);
}

/*
 * Watches an individual monitor's geometry, work area and scale. Changing the
 * resolution, scale or rotation of a display that is already connected emits none
 * of the display-level add/remove signals, so without these a reconfiguration
 * never reached a listener and open windows kept stale geometry and density.
 */
static void cn1DesktopWatchMonitor(GdkMonitor* mon) {
    if (mon == 0) {
        return;
    }
    /* g_signal_connect is idempotent only by handler identity, so guard with a
     * one-shot flag stored on the monitor itself. */
    if (g_object_get_data(G_OBJECT(mon), "cn1-watched") != 0) {
        return;
    }
    g_object_set_data(G_OBJECT(mon), "cn1-watched", (gpointer) 1);
    g_signal_connect(mon, "notify::geometry",
            G_CALLBACK(cn1DesktopMonitorPropertyChanged), 0);
    g_signal_connect(mon, "notify::workarea",
            G_CALLBACK(cn1DesktopMonitorPropertyChanged), 0);
    g_signal_connect(mon, "notify::scale-factor",
            G_CALLBACK(cn1DesktopMonitorPropertyChanged), 0);
}

/* Attaches the per-monitor watch to every monitor currently connected. */
static void cn1DesktopWatchAllMonitors(GdkDisplay* display) {
    int count;
    int iter;
    if (display == 0) {
        return;
    }
    count = gdk_display_get_n_monitors(display);
    for (iter = 0; iter < count; iter++) {
        cn1DesktopWatchMonitor(gdk_display_get_monitor(display, iter));
    }
}

static void cn1DesktopMonitorsChanged(GdkDisplay* display, GdkMonitor* monitor, gpointer data) {
    (void) monitor;
    (void) data;
    /* A newly attached monitor needs its own property watch. */
    cn1DesktopWatchAllMonitors(display);
    cn1LinuxPushWindowEvent(0, CN1_EVENT_MONITORS_CHANGED, 0, 0, 0);
}

static int cn1DesktopMonitorWatchInstalled;

void cn1LinuxWatchMonitors(void) {
    GdkDisplay* display;
    if (cn1DesktopMonitorWatchInstalled) {
        return;
    }
    display = gdk_display_get_default();
    if (display == 0) {
        return;
    }
    cn1DesktopMonitorWatchInstalled = 1;
    g_signal_connect(display, "monitor-added", G_CALLBACK(cn1DesktopMonitorsChanged), 0);
    g_signal_connect(display, "monitor-removed", G_CALLBACK(cn1DesktopMonitorsChanged), 0);
    cn1DesktopWatchAllMonitors(display);
}

static gboolean cn1DesktopOnWindowState(GtkWidget* widget, GdkEventWindowState* e,
        gpointer data) {
    CN1LinuxWindow* w = (CN1LinuxWindow*) data;
    (void) widget;
    if (w == 0 || (e->changed_mask & GDK_WINDOW_STATE_ICONIFIED) == 0) {
        return FALSE;
    }
    if (e->new_window_state & GDK_WINDOW_STATE_ICONIFIED) {
        cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_WINDOW_HIDDEN, 0, 0, 0);
    } else if (gtk_widget_get_visible(w->window)) {
        /* Only a window that is actually mapped. An owned window is de-iconified with
         * its owner, and reporting that for one the application had hidden itself would
         * tell the framework a window is back when nothing is on screen -- the same
         * mistake the Windows port made by keeping one flag for "hidden with its owner"
         * and "minimized". There is no flag to go stale here, so this is the whole of
         * it. */
        cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_WINDOW_SHOWN, 0, 0, 0);
    }
    return FALSE;
}

static gboolean cn1DesktopOnDelete(GtkWidget* widget, GdkEvent* e, gpointer data) {
    CN1LinuxWindow* w = (CN1LinuxWindow*) data;
    (void) widget;
    (void) e;
    if (w != 0) {
        cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_WINDOW_CLOSE, 0, 0, 0);
    }
    /* TRUE stops GTK destroying the window: Codename One decides, because an
     * application may veto the close from a listener. */
    return TRUE;
}

/* True when an event came from a touchscreen. GTK synthesizes button and motion
 * events from touch for widgets that ignore touch, so those are dropped here and
 * the touch handler drives the pointer instead -- otherwise every contact
 * dispatches twice, once unflagged. Same rule the main window applies. */
static int cn1DesktopIsTouchSource(GdkEvent* e) {
    return cn1LinuxPointerSourceFlag(e) == CN1_PE_TOUCH_FLAG;
}

/* Real touch sequences, mirroring the main window's cn1OnTouch with the window id
 * carried through. Without this a touchscreen contact over a secondary window only
 * ever arrived as a synthesized mouse event, so listeners saw it as a mouse and no
 * touch sequence reached the window at all. */
static gboolean cn1DesktopOnTouch(GtkWidget* widget, GdkEventTouch* e, gpointer data) {
    CN1LinuxWindow* w = (CN1LinuxWindow*) data;
    (void) widget;
    if (w == 0) {
        return FALSE;
    }
    switch (e->type) {
        case GDK_TOUCH_BEGIN:
            if (w->touchSeq == 0) {
                w->touchSeq = e->sequence;
                cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_POINTER_PRESSED,
                        (int) e->x, (int) e->y, CN1_PE_MASK_PRIMARY | CN1_PE_TOUCH_FLAG);
            }
            return TRUE;
        case GDK_TOUCH_UPDATE:
            if (e->sequence == w->touchSeq) {
                cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_POINTER_DRAGGED,
                        (int) e->x, (int) e->y, CN1_PE_MASK_PRIMARY | CN1_PE_TOUCH_FLAG);
            }
            return TRUE;
        case GDK_TOUCH_END:
        case GDK_TOUCH_CANCEL:
            if (e->sequence == w->touchSeq) {
                w->touchSeq = 0;
                cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_POINTER_RELEASED,
                        (int) e->x, (int) e->y, CN1_PE_MASK_PRIMARY | CN1_PE_TOUCH_FLAG);
            }
            return TRUE;
        default:
            return FALSE;
    }
}

static gboolean cn1DesktopOnFocus(GtkWidget* widget, GdkEventFocus* e, gpointer data) {
    CN1LinuxWindow* w = (CN1LinuxWindow*) data;
    (void) widget;
    if (w != 0) {
        cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_WINDOW_FOCUS, 0, 0, e->in ? 1 : 0);
    }
    return FALSE;
}

/* Touchpad pinch / rotate, the same GDK_TOUCHPAD_PINCH handling the main window
 * does, routed to this window instead. Without it a trackpad pinch over a
 * secondary window produced no Codename One gesture at all, so a component that
 * zooms on the main form did nothing once it was hosted in a window. */
static gboolean cn1DesktopOnGenericEvent(GtkWidget* widget, GdkEvent* e, gpointer data) {
    CN1LinuxWindow* w = (CN1LinuxWindow*) data;
    (void) widget;
    if (w == 0 || e->type != GDK_TOUCHPAD_PINCH) {
        /* FALSE for everything else, so the handlers connected to the specific
         * signals above still see their events. */
        return FALSE;
    }
    GdkEventTouchpadPinch* pe = (GdkEventTouchpadPinch*) e;
    if (pe->phase == GDK_TOUCHPAD_GESTURE_PHASE_BEGIN) {
        w->pinchLastScale = pe->scale > 0 ? pe->scale : 1.0;
        cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_PINCH_BEGIN,
                (int) pe->x, (int) pe->y, 0);
    } else if (pe->phase == GDK_TOUCHPAD_GESTURE_PHASE_END
            || pe->phase == GDK_TOUCHPAD_GESTURE_PHASE_CANCEL) {
        w->pinchLastScale = 1.0;
        cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_PINCH_END,
                (int) pe->x, (int) pe->y, 0);
    } else if (pe->phase == GDK_TOUCHPAD_GESTURE_PHASE_UPDATE) {
        int x = (int) pe->x;
        int y = (int) pe->y;
        if (pe->scale > 0 && w->pinchLastScale > 0) {
            double inc = pe->scale / w->pinchLastScale;
            w->pinchLastScale = pe->scale;
            if (inc != 1.0) {
                cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_PINCH, x, y,
                        (int) (inc * CN1_GESTURE_FIXED + 0.5));
            }
        }
        if (pe->angle_delta != 0.0) {
            /* Radians already. GdkEventTouchpadPinch.angle_delta is documented as
             * "the angle change in radians", and the Java side reads the packed value
             * as radians too -- converting it as though it were degrees divided every
             * rotation by 57.3, so a gesture the user could plainly feel barely moved
             * anything on screen. */
            double rad = pe->angle_delta;
            cn1LinuxPushWindowEvent(w->windowId, CN1_EVENT_ROTATE, x, y,
                    (int) (rad * CN1_GESTURE_FIXED + (rad >= 0 ? 0.5 : -0.5)));
        }
    }
    return TRUE;
}

/* ------------------------------------------------------- create / destroy */

typedef struct {
    int slot;
    int windowId;
    const char* title;
    int x;
    int y;
    int width;
    int height;
    int decorated;
    int resizable;
    int ownerSlot;
    int positionSet;
    int result;
} CN1DesktopCreateOp;

static void cn1DesktopCreateOnMain(void* arg) {
    CN1DesktopCreateOp* op = (CN1DesktopCreateOp*) arg;
    CN1LinuxWindow* w = &cn1DesktopWindows[op->slot];

    memset(w, 0, sizeof(*w));
    w->windowId = op->windowId;
    /* memset above zeroed it, and a zero baseline would divide the first pinch
     * update by nothing. */
    w->pinchLastScale = 1.0;
    pthread_mutex_init(&w->bufferLock, 0);
    w->width = op->width > 0 ? op->width : 1;
    w->height = op->height > 0 ? op->height : 1;
    w->inUse = 1;

    w->window = gtk_window_new(GTK_WINDOW_TOPLEVEL);
    {
        /* An owned window stays above its owner and is minimized with it, which is
         * what setOwnerWindow() promises; the transient parent is how GTK expresses
         * that, and it is also what scopes gtk_window_set_modal to the right window.
         * Falling back to the main window keeps a window opened from the main form
         * above it, which is what a user expects of a tool window. */
        /* ownerSlot: >= 0 another Codename One window, -2 the application's main
         * window, anything else unowned -- an unowned window must not be silently
         * made transient for the main one. */
        CN1LinuxWindow* owner = op->ownerSlot >= 0 ? slotAt(op->ownerSlot) : 0;
        GtkWidget* ownerWidget = owner != 0 ? owner->window
                : (op->ownerSlot == -2 ? cn1LinuxWindowWidget() : 0);
        if (ownerWidget != 0) {
            gtk_window_set_transient_for(GTK_WINDOW(w->window), GTK_WINDOW(ownerWidget));
        }
    }
    gtk_window_set_title(GTK_WINDOW(w->window), op->title != 0 ? op->title : "");
    /* The creation size is outer geometry too, and nothing is realized yet, so the
     * default size is the requested figure and the chrome comes off it once the
     * window manager has framed the window. */
    gtk_window_set_default_size(GTK_WINDOW(w->window), w->width, w->height);
    w->requestedOuterW = w->width;
    w->requestedOuterH = w->height;
    w->outerSizePending = 1;
    gtk_window_set_decorated(GTK_WINDOW(w->window), op->decorated ? TRUE : FALSE);
    gtk_window_set_resizable(GTK_WINDOW(w->window), op->resizable ? TRUE : FALSE);
    if (op->positionSet) {
        /* Moved whatever the sign: a monitor left of or above the primary display
         * has a negative origin and a restored window belongs there. */
        gtk_window_move(GTK_WINDOW(w->window), op->x, op->y);
    }

    /* Same structure as the main window: a drawing area for the Codename One
     * back buffer, with a GtkFixed above it hosting native peers so a browser or
     * video widget can be positioned over the lightweight components. */
    w->overlay = gtk_overlay_new();
    w->drawingArea = gtk_drawing_area_new();
    w->fixed = gtk_fixed_new();
    gtk_widget_set_has_window(w->fixed, FALSE);

    gtk_container_add(GTK_CONTAINER(w->overlay), w->drawingArea);
    gtk_overlay_add_overlay(GTK_OVERLAY(w->overlay), w->fixed);
    /* Empty peer-layer space must reach the canvas, as in the main window. */
    gtk_overlay_set_overlay_pass_through(GTK_OVERLAY(w->overlay), w->fixed, TRUE);
    gtk_container_add(GTK_CONTAINER(w->window), w->overlay);

    gtk_widget_add_events(w->drawingArea,
            GDK_BUTTON_PRESS_MASK | GDK_BUTTON_RELEASE_MASK
            | GDK_POINTER_MOTION_MASK | GDK_LEAVE_NOTIFY_MASK | GDK_SCROLL_MASK
            | GDK_SMOOTH_SCROLL_MASK
            | GDK_TOUCHPAD_GESTURE_MASK | GDK_TOUCH_MASK);

    /* Every handler takes the window as its closure data, which is what makes
     * routing free -- no lookup, no shared state. */
    g_signal_connect(w->drawingArea, "draw", G_CALLBACK(cn1DesktopOnDraw), w);
    g_signal_connect(w->drawingArea, "configure-event", G_CALLBACK(cn1DesktopOnConfigure), w);
    g_signal_connect(w->window, "configure-event", G_CALLBACK(cn1DesktopOnWindowConfigure), w);
    g_signal_connect(w->drawingArea, "button-press-event", G_CALLBACK(cn1DesktopOnButton), w);
    g_signal_connect(w->drawingArea, "button-release-event", G_CALLBACK(cn1DesktopOnButton), w);
    g_signal_connect(w->drawingArea, "motion-notify-event", G_CALLBACK(cn1DesktopOnMotion), w);
    g_signal_connect(w->drawingArea, "leave-notify-event", G_CALLBACK(cn1DesktopOnLeave), w);
    g_signal_connect(w->drawingArea, "scroll-event", G_CALLBACK(cn1DesktopOnScroll), w);
    g_signal_connect(w->drawingArea, "touch-event", G_CALLBACK(cn1DesktopOnTouch), w);
    /* Touchpad gestures arrive through the generic "event" signal rather than one
     * of their own, which is why this is connected separately. */
    g_signal_connect(w->drawingArea, "event", G_CALLBACK(cn1DesktopOnGenericEvent), w);
    g_signal_connect(w->window, "key-press-event", G_CALLBACK(cn1DesktopOnKey), w);
    g_signal_connect(w->window, "key-release-event", G_CALLBACK(cn1DesktopOnKey), w);
    cn1LinuxWatchMonitors();
    g_signal_connect(w->window, "window-state-event", G_CALLBACK(cn1DesktopOnWindowState), w);
    g_signal_connect(w->window, "delete-event", G_CALLBACK(cn1DesktopOnDelete), w);
    g_signal_connect(w->window, "focus-in-event", G_CALLBACK(cn1DesktopOnFocus), w);
    g_signal_connect(w->window, "focus-out-event", G_CALLBACK(cn1DesktopOnFocus), w);

    cn1DesktopResizeBuffer(w, w->width, w->height);
    w->monitorIndex = cn1DesktopMonitorIndexFor(w->window);
    op->result = 1;
}

static void cn1DesktopDestroyOnMain(void* arg) {
    int slot = *((int*) arg);
    CN1LinuxWindow* w = slotAt(slot);
    if (w == 0) {
        return;
    }
    /* Under the lock for the same reason the swap is: GTK's draw handler blits
     * from this surface, and this runs on the GTK thread only for the widget
     * teardown below. */
    pthread_mutex_lock(&w->bufferLock); // cn1-blocking: w->bufferLock guards the window back buffer surface (cairo paint, resize, PNG copy); holders never wait
    if (w->g.cr) {
        cairo_destroy(w->g.cr);
        w->g.cr = 0;
    }
    if (w->g.surface) {
        cairo_surface_destroy(w->g.surface);
        w->g.surface = 0;
    }
    w->pendingResize = 0;
    pthread_mutex_unlock(&w->bufferLock);
    if (w->window != 0) {
        /* Peers hosted in this window -- a browser, a native editor -- are children of
         * the overlay, and destroying the window destroys its children with it. The
         * Java objects behind them outlive the window: BrowserComponent keeps its
         * peer, and deinitialize() only hides the widget, so a later destroy() or a
         * re-host would touch a widget that had already gone. Detached first, so what
         * happens to them stays their owner's decision.
         *
         * Each owner holds its own reference, so removing them here cannot finalize
         * them; without that this would swap a destroyed child for a freed one. */
        if (w->fixed != 0) {
            GList* hosted = gtk_container_get_children(GTK_CONTAINER(w->fixed));
            GList* each;
            for (each = hosted; each != 0; each = each->next) {
                gtk_container_remove(GTK_CONTAINER(w->fixed), GTK_WIDGET(each->data));
            }
            g_list_free(hosted);
        }
        gtk_widget_destroy(w->window);
        w->window = 0;
    }
    w->inUse = 0;
    w->windowId = 0;
    pthread_mutex_destroy(&w->bufferLock);
}

typedef struct {
    int slot;
    int a;
    int b;
    int c;
    int d;
    const char* text;
    int out[4];
} CN1DesktopOp;

static void cn1DesktopShowOnMain(void* arg) {
    CN1DesktopOp* op = (CN1DesktopOp*) arg;
    CN1LinuxWindow* w = slotAt(op->slot);
    if (w != 0) {
        if (op->a) {
            gtk_widget_show_all(w->window);
        } else {
            gtk_widget_hide(w->window);
        }
    }
}

static void cn1DesktopTitleOnMain(void* arg) {
    CN1DesktopOp* op = (CN1DesktopOp*) arg;
    CN1LinuxWindow* w = slotAt(op->slot);
    if (w != 0) {
        gtk_window_set_title(GTK_WINDOW(w->window), op->text != 0 ? op->text : "");
    }
}

/* Thickness of the window-manager chrome: the frame extents minus the client
 * area. Answers 0 when that difference is not knowable yet, so callers can defer
 * rather than silently apply a zero correction.
 *
 * Window.setWindowBounds() defines its dimensions as native geometry including
 * chrome, but gtk_window_resize() and gtk_window_get_size() both speak the client
 * area, so every request and every readback has to be converted. */
/* The decision the insets turn on, separated from the GTK sampling so it can be
 * exercised directly -- there is no window manager under Xvfb, so CI cannot reach
 * the interesting cases through GTK. Returns non-zero when the chrome is knowable,
 * and only then writes the outputs. */
int cn1DesktopChromeFromExtents(int frameW, int frameH, int clientW, int clientH,
        int decorated, int* chromeW, int* chromeH) {
    *chromeW = 0;
    *chromeH = 0;
    if (frameW <= 0 || frameH <= 0 || clientW <= 0 || clientH <= 0) {
        return 0;
    }
    if (frameW < clientW || frameH < clientH) {
        /* A frame smaller than its own contents means the extents are stale. */
        return 0;
    }
    if (frameW == clientW && frameH == clientH && decorated) {
        /* Realized, but the window manager has not attached a frame yet: the extents
         * are still the client rectangle. Indistinguishable from a genuinely
         * borderless window except by asking whether decorations were requested,
         * which is why this tests that rather than the numbers. Answering zero here
         * would bake "no chrome" in permanently for a window that is about to get
         * some; deferring costs nothing, because a window that never gets a frame --
         * running with no window manager, as CI does -- has a client area that
         * genuinely is its outer size. */
        return 0;
    }
    *chromeW = frameW - clientW;
    *chromeH = frameH - clientH;
    return 1;
}

static int cn1DesktopChromeInsets(GtkWidget* window, int* chromeW, int* chromeH) {
    GdkWindow* gdkWindow;
    GdkRectangle frame;
    int clientW = 0;
    int clientH = 0;
    *chromeW = 0;
    *chromeH = 0;
    if (window == 0 || !gtk_widget_get_realized(window)) {
        return 0;
    }
    gdkWindow = gtk_widget_get_window(window);
    if (gdkWindow == 0) {
        return 0;
    }
    gdk_window_get_frame_extents(gdkWindow, &frame);
    gtk_window_get_size(GTK_WINDOW(window), &clientW, &clientH);
    return cn1DesktopChromeFromExtents(frame.width, frame.height, clientW, clientH,
            gtk_window_get_decorated(GTK_WINDOW(window)) ? 1 : 0, chromeW, chromeH);
}

/* Applies a pending outer size once the chrome is measurable. Called both where
 * the request arrives and from the window's configure-event, since which of the
 * two can actually do the work depends on how far the window has been realized. */
static void cn1DesktopApplyPendingOuterSize(CN1LinuxWindow* w) {
    int chromeW;
    int chromeH;
    int clientW;
    int clientH;
    if (w == 0 || w->window == 0 || !w->outerSizePending) {
        return;
    }
    if (!cn1DesktopChromeInsets(w->window, &chromeW, &chromeH)) {
        return;
    }
    clientW = w->requestedOuterW - chromeW;
    clientH = w->requestedOuterH - chromeH;
    if (clientW < 1) {
        clientW = 1;
    }
    if (clientH < 1) {
        clientH = 1;
    }
    /* Cleared before the resize, not after: the resize re-enters this through
     * configure-event, and a still-pending flag there would resize forever. */
    w->outerSizePending = 0;
    gtk_window_resize(GTK_WINDOW(w->window), clientW, clientH);
}

static void cn1DesktopBoundsOnMain(void* arg) {
    CN1DesktopOp* op = (CN1DesktopOp*) arg;
    CN1LinuxWindow* w = slotAt(op->slot);
    if (w != 0) {
        gtk_window_move(GTK_WINDOW(w->window), op->a, op->b);
        w->requestedOuterW = op->c > 0 ? op->c : 1;
        w->requestedOuterH = op->d > 0 ? op->d : 1;
        w->outerSizePending = 1;
        cn1DesktopApplyPendingOuterSize(w);
        if (w->outerSizePending) {
            /* Chrome not measurable yet. Resize to the requested figure so the
             * window is not left at its old size, and let configure-event apply the
             * correction as soon as the frame exists. */
            gtk_window_resize(GTK_WINDOW(w->window), w->requestedOuterW, w->requestedOuterH);
        }
    }
}

static void cn1DesktopGetBoundsOnMain(void* arg) {
    CN1DesktopOp* op = (CN1DesktopOp*) arg;
    CN1LinuxWindow* w = slotAt(op->slot);
    if (w != 0) {
        int chromeW;
        int chromeH;
        gtk_window_get_position(GTK_WINDOW(w->window), &op->out[0], &op->out[1]);
        gtk_window_get_size(GTK_WINDOW(w->window), &op->out[2], &op->out[3]);
        if (cn1DesktopChromeInsets(w->window, &chromeW, &chromeH)) {
            /* Report what setWindowBounds accepts: the outer rectangle. Without
             * this the round trip disagreed with the request by exactly the chrome. */
            op->out[2] += chromeW;
            op->out[3] += chromeH;
        } else if (w->outerSizePending) {
            /* Asked before the frame existed. The requested figure is a better
             * answer than the uncorrected client size, and it is what the window
             * is about to become. */
            op->out[2] = w->requestedOuterW;
            op->out[3] = w->requestedOuterH;
        }
    }
}

/* The application's own GTK window. cn1LinuxWindowWidget() is the main window, the
 * one a Form renders into. */
static void cn1MainWindowGetBoundsOnMain(void* arg) {
    CN1DesktopOp* op = (CN1DesktopOp*) arg;
    GtkWidget* main = cn1LinuxWindowWidget();
    op->a = 0;
    if (main != 0) {
        gtk_window_get_position(GTK_WINDOW(main), &op->out[0], &op->out[1]);
        gtk_window_get_size(GTK_WINDOW(main), &op->out[2], &op->out[3]);
        op->a = 1;
    }
}

static void cn1DesktopFlagOnMain(void* arg) {
    CN1DesktopOp* op = (CN1DesktopOp*) arg;
    CN1LinuxWindow* w = slotAt(op->slot);
    if (w == 0) {
        return;
    }
    /* a selects the flag, b its value */
    switch (op->a) {
        case 0:
            gtk_window_set_resizable(GTK_WINDOW(w->window), op->b ? TRUE : FALSE);
            break;
        case 1:
            gtk_window_set_keep_above(GTK_WINDOW(w->window), op->b ? TRUE : FALSE);
            break;
        case 2:
            gtk_window_set_modal(GTK_WINDOW(w->window), op->b ? TRUE : FALSE);
            break;
        case 3:
            gtk_window_set_decorated(GTK_WINDOW(w->window), op->b ? TRUE : FALSE);
            break;
        case 4:
            /* GTK_WINDOW_TYPE_HINT_UTILITY is what keeps a palette off the task bar
             * and gives it the lighter frame a tool window is expected to have. */
            gtk_window_set_type_hint(GTK_WINDOW(w->window),
                    op->b ? GDK_WINDOW_TYPE_HINT_UTILITY : GDK_WINDOW_TYPE_HINT_NORMAL);
            gtk_window_set_skip_taskbar_hint(GTK_WINDOW(w->window), op->b ? TRUE : FALSE);
            break;
        case 5:
            /* Insensitive is GTK's "blocked": the window is still on screen but the
             * whole frame, title bar included, stops accepting input. */
            gtk_widget_set_sensitive(w->window, op->b ? TRUE : FALSE);
            break;
        default:
            break;
    }
}

static void cn1DesktopStateOnMain(void* arg) {
    CN1DesktopOp* op = (CN1DesktopOp*) arg;
    CN1LinuxWindow* w = slotAt(op->slot);
    if (w == 0) {
        return;
    }
    if (op->a == 1) {
        gtk_window_iconify(GTK_WINDOW(w->window));
    } else if (op->a == 2) {
        GdkWindow* gw = gtk_widget_get_window(w->window);
        if (gw != 0 && (gdk_window_get_state(gw) & GDK_WINDOW_STATE_MAXIMIZED)) {
            gtk_window_unmaximize(GTK_WINDOW(w->window));
        } else {
            gtk_window_maximize(GTK_WINDOW(w->window));
        }
    } else if (op->a == 3) {
        gtk_window_present(GTK_WINDOW(w->window));
    } else {
        gtk_window_deiconify(GTK_WINDOW(w->window));
    }
}

static void cn1DesktopFlushOnMain(void* arg) {
    CN1DesktopOp* op = (CN1DesktopOp*) arg;
    CN1LinuxWindow* w = slotAt(op->slot);
    if (w != 0 && w->drawingArea != 0) {
        gtk_widget_queue_draw_area(w->drawingArea, op->a, op->b, op->c, op->d);
    }
}

/* ------------------------------------------------------ LinuxNative bridge */

JAVA_INT com_codename1_impl_linux_LinuxNative_desktopWindowCreate___int_java_lang_String_int_int_int_int_boolean_boolean_int_boolean_R_int(
        CODENAME_ONE_THREAD_STATE, JAVA_INT windowId, JAVA_OBJECT title,
        JAVA_INT x, JAVA_INT y, JAVA_INT width, JAVA_INT height,
        JAVA_BOOLEAN decorated, JAVA_BOOLEAN resizable, JAVA_INT ownerSlot,
        JAVA_BOOLEAN positionSet) {
    CN1DesktopCreateOp op;
    char* utf8 = 0;
    int slot = -1;
    int iter;
    for (iter = 0; iter < CN1_MAX_DESKTOP_WINDOWS; iter++) {
        if (!cn1DesktopWindows[iter].inUse) {
            slot = iter;
            break;
        }
    }
    if (slot < 0) {
        return -1;
    }
    if (title != JAVA_NULL) {
        utf8 = cn1LinuxJStrDup(threadStateData, title);
    }
    memset(&op, 0, sizeof(op));
    op.slot = slot;
    op.ownerSlot = ownerSlot;
    op.positionSet = positionSet == JAVA_TRUE ? 1 : 0;
    op.windowId = windowId;
    op.title = utf8 != 0 ? utf8 : "";
    op.x = x;
    op.y = y;
    op.width = width;
    op.height = height;
    op.decorated = decorated == JAVA_TRUE ? 1 : 0;
    op.resizable = resizable == JAVA_TRUE ? 1 : 0;
    cn1LinuxRunOnMainAndWait(cn1DesktopCreateOnMain, &op);
    if (utf8 != 0) {
        free(utf8);
    }
    return op.result ? slot : -1;
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_desktopWindowDestroy___int(
        CODENAME_ONE_THREAD_STATE, JAVA_INT slot) {
    int s = slot;
    cn1LinuxRunOnMainAndWait(cn1DesktopDestroyOnMain, &s);
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_desktopWindowShow___int_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_INT slot, JAVA_BOOLEAN visible) {
    CN1DesktopOp op;
    memset(&op, 0, sizeof(op));
    op.slot = slot;
    op.a = visible == JAVA_TRUE ? 1 : 0;
    cn1LinuxRunOnMainAndWait(cn1DesktopShowOnMain, &op);
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_desktopWindowSetTitle___int_java_lang_String(
        CODENAME_ONE_THREAD_STATE, JAVA_INT slot, JAVA_OBJECT title) {
    CN1DesktopOp op;
    char* utf8 = title == JAVA_NULL ? 0 : cn1LinuxJStrDup(threadStateData, title);
    memset(&op, 0, sizeof(op));
    op.slot = slot;
    op.text = utf8;
    cn1LinuxRunOnMainAndWait(cn1DesktopTitleOnMain, &op);
    if (utf8 != 0) {
        free(utf8);
    }
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_desktopWindowSetBounds___int_int_int_int_int(
        CODENAME_ONE_THREAD_STATE, JAVA_INT slot, JAVA_INT x, JAVA_INT y,
        JAVA_INT width, JAVA_INT height) {
    CN1DesktopOp op;
    memset(&op, 0, sizeof(op));
    op.slot = slot;
    op.a = x;
    op.b = y;
    op.c = width;
    op.d = height;
    cn1LinuxRunOnMainAndWait(cn1DesktopBoundsOnMain, &op);
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_desktopWindowGetBounds___int_int_1ARRAY(
        CODENAME_ONE_THREAD_STATE, JAVA_INT slot, JAVA_OBJECT out) {
    CN1DesktopOp op;
    JAVA_INT* arr;
    if (out == JAVA_NULL) {
        return;
    }
    memset(&op, 0, sizeof(op));
    op.slot = slot;
    cn1LinuxRunOnMainAndWait(cn1DesktopGetBoundsOnMain, &op);
    arr = (JAVA_INT*) CN1_ARRAY_DATA(out);
    if ((int) (*(JAVA_ARRAY) out).length >= 4) {
        arr[0] = op.out[0];
        arr[1] = op.out[1];
        arr[2] = op.out[2];
        arr[3] = op.out[3];
    }
}

/*
 * The application's own top-level window in desktop coordinates.
 *
 * centerOn(Form) needs this: a Form lives in the main window, so centring a window
 * over a Form means centring over that window. Without it the framework falls back
 * to the monitor work area, which is a different place whenever the main window has
 * been moved, resized or simply does not fill the screen.
 */
JAVA_BOOLEAN com_codename1_impl_linux_LinuxNative_mainWindowGetBounds___int_1ARRAY_R_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT out) {
    CN1DesktopOp op;
    JAVA_INT* arr;
    if (out == JAVA_NULL) {
        return JAVA_FALSE;
    }
    if ((int) (*(JAVA_ARRAY) out).length < 4) {
        return JAVA_FALSE;
    }
    memset(&op, 0, sizeof(op));
    cn1LinuxRunOnMainAndWait(cn1MainWindowGetBoundsOnMain, &op);
    if (!op.a) {
        return JAVA_FALSE;
    }
    arr = (JAVA_INT*) CN1_ARRAY_DATA(out);
    arr[0] = op.out[0];
    arr[1] = op.out[1];
    arr[2] = op.out[2];
    arr[3] = op.out[3];
    return JAVA_TRUE;
}

/*
 * Resizing the application's own window.
 *
 * The main window opens at the size initDisplay is given and, until this existed,
 * could only be resized by the user: Display.setWindowSize reached the default
 * implementation, which does nothing, so an application that asked for a 350x550
 * window drew into the 800x600 one it was born with.
 *
 * The size is the OUTER one, frame included, which is what the JavaSE port's
 * setWindowSize (JFrame.setSize) and this port's secondary windows both mean. GTK
 * resizes the client area, so the chrome has to be subtracted, and the chrome is
 * not measurable until the window manager has reparented the window. The request
 * is therefore kept pending and applied from configure-event, exactly as
 * cn1DesktopApplyPendingOuterSize does for a secondary window.
 */
static int cn1MainOuterPending;
static int cn1MainRequestedOuterW;
static int cn1MainRequestedOuterH;
static int cn1MainConfigureHooked;

static void cn1MainApplyPendingOuterSize(GtkWidget* main) {
    int chromeW;
    int chromeH;
    int clientW;
    int clientH;
    if (main == 0 || !cn1MainOuterPending) {
        return;
    }
    if (!cn1DesktopChromeInsets(main, &chromeW, &chromeH)) {
        return;
    }
    clientW = cn1MainRequestedOuterW - chromeW;
    clientH = cn1MainRequestedOuterH - chromeH;
    if (clientW < 1) {
        clientW = 1;
    }
    if (clientH < 1) {
        clientH = 1;
    }
    /* Cleared before the resize: the resize comes back through configure-event. */
    cn1MainOuterPending = 0;
    gtk_window_resize(GTK_WINDOW(main), clientW, clientH);
}

static gboolean cn1MainOnWindowConfigure(GtkWidget* widget, GdkEventConfigure* e, gpointer data) {
    (void) e;
    (void) data;
    cn1MainApplyPendingOuterSize(widget);
    return FALSE;
}

static void cn1MainWindowSetSizeOnMain(void* arg) {
    CN1DesktopOp* op = (CN1DesktopOp*) arg;
    GtkWidget* main = cn1LinuxWindowWidget();
    if (main == 0) {
        /* Headless: the surface size is the screenshot's, and is not ours to change. */
        return;
    }
    if (!cn1MainConfigureHooked) {
        cn1MainConfigureHooked = 1;
        g_signal_connect(main, "configure-event", G_CALLBACK(cn1MainOnWindowConfigure), 0);
    }
    cn1MainRequestedOuterW = op->a > 0 ? op->a : 1;
    cn1MainRequestedOuterH = op->b > 0 ? op->b : 1;
    cn1MainOuterPending = 1;
    cn1MainApplyPendingOuterSize(main);
    if (cn1MainOuterPending) {
        /* No frame to measure yet -- or never, with no window manager, where the
         * client area is the outer size. Resize to the figure asked for and let
         * configure-event correct it once there is chrome. */
        gtk_window_resize(GTK_WINDOW(main), cn1MainRequestedOuterW, cn1MainRequestedOuterH);
    }
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_mainWindowSetSize___int_int(
        CODENAME_ONE_THREAD_STATE, JAVA_INT width, JAVA_INT height) {
    CN1DesktopOp op;
    memset(&op, 0, sizeof(op));
    op.a = width;
    op.b = height;
    cn1LinuxRunOnMainAndWait(cn1MainWindowSetSizeOnMain, &op);
}

/* The main window's outer rectangle: what mainWindowSetSize accepts, so that a
 * size read back is the size that was set. mainWindowGetBounds answers the client
 * area, which is what centring over a Form wants and is smaller by the chrome. */
static void cn1MainWindowGetFrameOnMain(void* arg) {
    CN1DesktopOp* op = (CN1DesktopOp*) arg;
    GtkWidget* main = cn1LinuxWindowWidget();
    int chromeW;
    int chromeH;
    op->a = 0;
    if (main == 0) {
        return;
    }
    gtk_window_get_position(GTK_WINDOW(main), &op->out[0], &op->out[1]);
    gtk_window_get_size(GTK_WINDOW(main), &op->out[2], &op->out[3]);
    if (cn1DesktopChromeInsets(main, &chromeW, &chromeH)) {
        op->out[2] += chromeW;
        op->out[3] += chromeH;
    } else if (cn1MainOuterPending) {
        op->out[2] = cn1MainRequestedOuterW;
        op->out[3] = cn1MainRequestedOuterH;
    }
    op->a = 1;
}

JAVA_BOOLEAN com_codename1_impl_linux_LinuxNative_mainWindowGetFrame___int_1ARRAY_R_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT out) {
    CN1DesktopOp op;
    JAVA_INT* arr;
    if (out == JAVA_NULL) {
        return JAVA_FALSE;
    }
    if ((int) (*(JAVA_ARRAY) out).length < 4) {
        return JAVA_FALSE;
    }
    memset(&op, 0, sizeof(op));
    cn1LinuxRunOnMainAndWait(cn1MainWindowGetFrameOnMain, &op);
    if (!op.a) {
        return JAVA_FALSE;
    }
    arr = (JAVA_INT*) CN1_ARRAY_DATA(out);
    arr[0] = op.out[0];
    arr[1] = op.out[1];
    arr[2] = op.out[2];
    arr[3] = op.out[3];
    return JAVA_TRUE;
}

JAVA_INT com_codename1_impl_linux_LinuxNative_desktopWindowGetWidth___int_R_int(
        CODENAME_ONE_THREAD_STATE, JAVA_INT slot) {
    CN1LinuxWindow* w = slotAt(slot);
    return w == 0 ? 0 : w->width;
}

JAVA_INT com_codename1_impl_linux_LinuxNative_desktopWindowGetHeight___int_R_int(
        CODENAME_ONE_THREAD_STATE, JAVA_INT slot) {
    CN1LinuxWindow* w = slotAt(slot);
    return w == 0 ? 0 : w->height;
}

JAVA_LONG com_codename1_impl_linux_LinuxNative_desktopWindowGraphics___int_R_long(
        CODENAME_ONE_THREAD_STATE, JAVA_INT slot) {
    return (JAVA_LONG) (intptr_t) cn1LinuxDesktopGraphics(slot);
}

/* Reads a desktop window's own back buffer back as PNG bytes.
 *
 * Window.capture() falls back to re-rendering the component tree when a port
 * cannot read its window back, which produces the content the window *should*
 * be showing rather than the pixels it actually has -- so the windowed
 * screenshot goldens could not tell a correct window from one whose raster and
 * hierarchy disagree. This is the real readback.
 *
 * Taken under bufferLock for the same reason the GTK draw handler holds it: the
 * drawing thread swaps the surface on a resize, and reading one that is being
 * destroyed underneath is a use-after-free. Pending resizes are applied first
 * through cn1LinuxDesktopGraphics so the capture is the size the window
 * currently is, not the size it was before the last configure. */
JAVA_OBJECT com_codename1_impl_linux_LinuxNative_captureDesktopWindowToPngBytes___int_R_byte_1ARRAY(
        CODENAME_ONE_THREAD_STATE, JAVA_INT slot) {
    CN1LinuxWindow* w;
    unsigned char* data = 0;
    int len = 0;
    int ok = 0;
    JAVA_OBJECT arr;
    cn1LinuxDesktopGraphics(slot);
    w = slotAt(slot);
    if (w == 0) {
        return JAVA_NULL;
    }
    pthread_mutex_lock(&w->bufferLock); // cn1-blocking: w->bufferLock guards the window back buffer surface (cairo paint, resize, PNG copy); holders never wait
    if (w->g.surface != 0) {
        ok = cn1LinuxSurfaceToPng(w->g.surface, &data, &len);
    }
    pthread_mutex_unlock(&w->bufferLock);
    if (!ok) {
        return JAVA_NULL;
    }
    arr = cn1LinuxNewByteArray(threadStateData, data, len);
    free(data);
    return arr;
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_desktopWindowFlush___int_int_int_int_int(
        CODENAME_ONE_THREAD_STATE, JAVA_INT slot, JAVA_INT x, JAVA_INT y,
        JAVA_INT width, JAVA_INT height) {
    CN1DesktopOp op;
    memset(&op, 0, sizeof(op));
    op.slot = slot;
    op.a = x;
    op.b = y;
    op.c = width > 0 ? width : 1;
    op.d = height > 0 ? height : 1;
    cn1LinuxRunOnMainAndWait(cn1DesktopFlushOnMain, &op);
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_desktopWindowSetFlag___int_int_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_INT slot, JAVA_INT flag, JAVA_BOOLEAN value) {
    CN1DesktopOp op;
    memset(&op, 0, sizeof(op));
    op.slot = slot;
    op.a = flag;
    op.b = value == JAVA_TRUE ? 1 : 0;
    cn1LinuxRunOnMainAndWait(cn1DesktopFlagOnMain, &op);
}

static void cn1DesktopMinSizeOnMain(void* arg) {
    CN1DesktopOp* op = (CN1DesktopOp*) arg;
    CN1LinuxWindow* w = slotAt(op->slot);
    GdkGeometry geom;
    if (w == 0) {
        return;
    }
    memset(&geom, 0, sizeof(geom));
    geom.min_width = op->a;
    geom.min_height = op->b;
    /* Applied to the whole frame, which is what a native minimum means. Zero
     * clears the constraint. */
    gtk_window_set_geometry_hints(GTK_WINDOW(w->window), 0, &geom,
            (op->a > 0 && op->b > 0) ? GDK_HINT_MIN_SIZE : 0);
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_desktopWindowSetMinimumSize___int_int_int(
        CODENAME_ONE_THREAD_STATE, JAVA_INT slot, JAVA_INT width, JAVA_INT height) {
    CN1DesktopOp op;
    memset(&op, 0, sizeof(op));
    op.slot = slot;
    op.a = width;
    op.b = height;
    cn1LinuxRunOnMainAndWait(cn1DesktopMinSizeOnMain, &op);
}

static void cn1MainWindowSensitiveOnMain(void* arg) {
    CN1DesktopOp* op = (CN1DesktopOp*) arg;
    GtkWidget* main = cn1LinuxWindowWidget();
    if (main != 0) {
        gtk_widget_set_sensitive(main, op->a ? TRUE : FALSE);
    }
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_mainWindowSetSensitive___boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_BOOLEAN sensitive) {
    CN1DesktopOp op;
    memset(&op, 0, sizeof(op));
    op.a = sensitive == JAVA_TRUE ? 1 : 0;
    cn1LinuxRunOnMainAndWait(cn1MainWindowSensitiveOnMain, &op);
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_desktopWindowSetState___int_int(
        CODENAME_ONE_THREAD_STATE, JAVA_INT slot, JAVA_INT state) {
    CN1DesktopOp op;
    memset(&op, 0, sizeof(op));
    op.slot = slot;
    op.a = state;
    cn1LinuxRunOnMainAndWait(cn1DesktopStateOnMain, &op);
}

/* ---- monitors ----
 *
 * GDK is not thread safe and these are called from the Codename One event
 * dispatch thread, so every one of them marshals onto the GTK main thread the
 * same way the window operations above do. Reading the display directly from the
 * EDT raced GTK's own use of it.
 */

typedef struct {
    int monitor;
    int workArea;
    int result;
    int x;
    int y;
    int width;
    int height;
} CN1MonitorOp;

static void cn1MonitorCountOnMain(void* arg) {
    CN1MonitorOp* op = (CN1MonitorOp*) arg;
    GdkDisplay* display = gdk_display_get_default();
    int n;
    /* Idempotent, and this is the first monitor call any application makes. */
    cn1LinuxWatchMonitors();
    op->result = 1;
    if (display == 0) {
        return;
    }
    n = gdk_display_get_n_monitors(display);
    op->result = n > 0 ? n : 1;
}

JAVA_INT com_codename1_impl_linux_LinuxNative_monitorCount___R_int(CODENAME_ONE_THREAD_STATE) {
    CN1MonitorOp op;
    memset(&op, 0, sizeof(op));
    cn1LinuxRunOnMainAndWait(cn1MonitorCountOnMain, &op);
    return op.result;
}

static void cn1PrimaryMonitorOnMain(void* arg) {
    CN1MonitorOp* op = (CN1MonitorOp*) arg;
    GdkDisplay* display = gdk_display_get_default();
    GdkMonitor* primary;
    int count;
    int iter;
    op->result = 0;
    if (display == 0) {
        return;
    }
    primary = gdk_display_get_primary_monitor(display);
    count = gdk_display_get_n_monitors(display);
    for (iter = 0; iter < count; iter++) {
        if (gdk_display_get_monitor(display, iter) == primary) {
            op->result = iter;
            return;
        }
    }
}

JAVA_INT com_codename1_impl_linux_LinuxNative_primaryMonitor___R_int(CODENAME_ONE_THREAD_STATE) {
    CN1MonitorOp op;
    memset(&op, 0, sizeof(op));
    cn1LinuxRunOnMainAndWait(cn1PrimaryMonitorOnMain, &op);
    return op.result;
}

static void cn1MonitorBoundsOnMain(void* arg) {
    CN1MonitorOp* op = (CN1MonitorOp*) arg;
    GdkDisplay* display = gdk_display_get_default();
    GdkMonitor* mon;
    GdkRectangle r;
    op->result = 0;
    if (display == 0) {
        return;
    }
    mon = gdk_display_get_monitor(display, op->monitor);
    if (mon == 0) {
        mon = gdk_display_get_primary_monitor(display);
    }
    if (mon == 0) {
        return;
    }
    if (op->workArea) {
        gdk_monitor_get_workarea(mon, &r);
    } else {
        gdk_monitor_get_geometry(mon, &r);
    }
    op->x = r.x;
    op->y = r.y;
    op->width = r.width;
    op->height = r.height;
    op->result = 1;
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_monitorBounds___int_boolean_int_1ARRAY(
        CODENAME_ONE_THREAD_STATE, JAVA_INT monitor, JAVA_BOOLEAN workArea, JAVA_OBJECT out) {
    CN1MonitorOp op;
    JAVA_INT* arr;
    if (out == JAVA_NULL) {
        return;
    }
    memset(&op, 0, sizeof(op));
    op.monitor = monitor;
    op.workArea = workArea == JAVA_TRUE ? 1 : 0;
    cn1LinuxRunOnMainAndWait(cn1MonitorBoundsOnMain, &op);
    if (!op.result) {
        return;
    }
    arr = (JAVA_INT*) CN1_ARRAY_DATA(out);
    if ((int) (*(JAVA_ARRAY) out).length >= 4) {
        arr[0] = op.x;
        arr[1] = op.y;
        arr[2] = op.width;
        arr[3] = op.height;
    }
}

static void cn1MonitorScaleOnMain(void* arg) {
    CN1MonitorOp* op = (CN1MonitorOp*) arg;
    GdkDisplay* display = gdk_display_get_default();
    GdkMonitor* mon;
    op->result = 1;
    if (display == 0) {
        return;
    }
    mon = gdk_display_get_monitor(display, op->monitor);
    if (mon == 0) {
        return;
    }
    op->result = gdk_monitor_get_scale_factor(mon);
}

JAVA_INT com_codename1_impl_linux_LinuxNative_monitorScale___int_R_int(
        CODENAME_ONE_THREAD_STATE, JAVA_INT monitor) {
    CN1MonitorOp op;
    memset(&op, 0, sizeof(op));
    op.monitor = monitor;
    cn1LinuxRunOnMainAndWait(cn1MonitorScaleOnMain, &op);
    return op.result;
}

static void cn1MonitorDpiOnMain(void* arg) {
    CN1MonitorOp* op = (CN1MonitorOp*) arg;
    GdkDisplay* display = gdk_display_get_default();
    GdkMonitor* mon;
    GdkRectangle r;
    int widthMm;
    int scale;
    op->result = 96;
    if (display == 0) {
        return;
    }
    mon = gdk_display_get_monitor(display, op->monitor);
    if (mon == 0) {
        return;
    }
    gdk_monitor_get_geometry(mon, &r);
    widthMm = gdk_monitor_get_width_mm(mon);
    /* gdk_monitor_get_geometry reports application (logical) pixels while the
     * physical width is millimetres of glass, so dividing one by the other on a
     * scaled monitor understates the density by exactly the scale factor -- a 2x
     * HiDPI panel came out at roughly half its real DPI, which is enough to have
     * Monitor.getDotsPerInch() lie and getMonitorDensity() classify it as a low
     * density display. */
    scale = gdk_monitor_get_scale_factor(mon);
    if (scale < 1) {
        scale = 1;
    }
    if (widthMm <= 0 || r.width <= 0) {
        return;
    }
    op->result = (int) ((r.width * (double) scale * 25.4) / widthMm + 0.5);
}

JAVA_INT com_codename1_impl_linux_LinuxNative_monitorDpi___int_R_int(
        CODENAME_ONE_THREAD_STATE, JAVA_INT monitor) {
    CN1MonitorOp op;
    memset(&op, 0, sizeof(op));
    op.monitor = monitor;
    cn1LinuxRunOnMainAndWait(cn1MonitorDpiOnMain, &op);
    return op.result;
}


/* Recomputed on the GTK thread rather than answered from w->monitorIndex. That
 * cached ordinal is only refreshed by configure-event, and a monitor added or
 * removed elsewhere on the desktop renumbers GDK's list without moving this window
 * -- so the cache kept pointing at whatever now occupies that index, and the window
 * reported another display's bounds, scale and DPI indefinitely. */
static void cn1MonitorForWindowOnMain(void* arg) {
    CN1MonitorOp* op = (CN1MonitorOp*) arg;
    CN1LinuxWindow* w = slotAt(op->monitor);
    if (w == 0 || w->window == 0) {
        op->result = 0;
        return;
    }
    op->result = cn1DesktopMonitorIndexFor(w->window);
    /* Kept in step so the change notification the configure path sends still
     * compares against something current. */
    w->monitorIndex = op->result;
}

JAVA_INT com_codename1_impl_linux_LinuxNative_monitorForWindow___int_R_int(
        CODENAME_ONE_THREAD_STATE, JAVA_INT slot) {
    CN1MonitorOp op;
    memset(&op, 0, sizeof(op));
    op.monitor = slot;
    cn1LinuxRunOnMainAndWait(cn1MonitorForWindowOnMain, &op);
    return op.result;
}

/* The application's main window has no desktop-window slot, so its monitor cannot
 * be asked for through monitorForWindow. Without this, everything positioned
 * against the main form reported monitor 0 even after the application had been
 * dragged to a second display. */
static void cn1MonitorForMainWindowOnMain(void* arg) {
    CN1MonitorOp* op = (CN1MonitorOp*) arg;
    GtkWidget* main = cn1LinuxWindowWidget();
    op->result = main == 0 ? 0 : cn1DesktopMonitorIndexFor(main);
}

JAVA_INT com_codename1_impl_linux_LinuxNative_monitorForMainWindow___R_int(
        CODENAME_ONE_THREAD_STATE) {
    /* Marshalled like every other monitor native. Calling GDK straight from the
     * event dispatch thread, which is what this did when I added it, is exactly the
     * thread-safety violation the rest of this file goes out of its way to avoid. */
    CN1MonitorOp op;
    memset(&op, 0, sizeof(op));
    cn1LinuxRunOnMainAndWait(cn1MonitorForMainWindowOnMain, &op);
    return op.result;
}
