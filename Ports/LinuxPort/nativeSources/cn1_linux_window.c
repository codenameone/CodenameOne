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
 * Windowing, the GTK main-loop pump, the input ring buffer and the on-screen /
 * headless render target for the native Codename One Linux port.
 *
 * Threading: GTK runs on the process main thread (the app's main() calls
 * Display.init -> initDisplay here, then owns the loop via pumpMessages). The
 * Codename One EDT is a separate translated thread that draws into the shared
 * back-buffer Cairo surface and calls flushGraphics; flushGraphics marshals the
 * redraw onto the main loop (g_idle_add) since GTK widget calls are not
 * thread-safe. The draw signal blits the back buffer to the window.
 *
 * NOTE: implemented against GTK3/Cairo but not yet compiled/run on a Linux/GTK
 * host -- see Ports/LinuxPort/status.md.
 */

#ifndef _GNU_SOURCE
#define _GNU_SOURCE   /* pthread_getattr_np + ucontext REG_* gregs; before any libc include */
#endif
#include "cn1_linux_gfx.h"
#include <stdlib.h>
#include <string.h>
#include <pthread.h>
#include <signal.h>
#include <stdatomic.h>
#include <time.h>
#include <ucontext.h>
#ifdef __GLIBC__
#include <execinfo.h> /* backtrace() -- glibc only; musl has no execinfo.h */
#endif
#include <unistd.h>

/* The event ring and cn1LinuxTakeWholeNotches live in cn1_linux_events.c,
 * which the GTK-free embedded target shares. */

/* ------------------------------------------------------------- globals */

/* The modifier mask from the most recent key event: 1 shift, 2 control, 4 alt. Same bit
 * values as the macOS and Windows ports, so the Java side of all three reads one encoding.
 *
 * Latched from the key event rather than queried, which is what this use needs: Shift-Tab
 * asks whether Shift is down while handling the Tab, and the Tab event's own state field
 * carries it. (A modifier pressed alone produces no key event, so this does not track one
 * held in isolation -- nothing here asks.)
 *
 * Declared BELOW the globals marker on purpose. scripts/test_native_hover_queue.py compiles
 * the event ring standalone by slicing this file from CN1_EVENT_RING to that marker, with
 * -Wall -Wextra -Werror; a static declared inside the slice and used only further down is an
 * unused variable there and fails the build. */
static volatile int cn1CurrentModifiers = 0;

static GtkWidget* cn1Window = 0;
/* Set by initDisplay before publishing the GTK window. */
static pthread_t cn1GtkThread;
/* The exit handshake with the pump; see cn1PumpExitHandler. */
static atomic_int cn1PumpInGtk;
static atomic_int cn1PumpExiting;
static GtkWidget* cn1DrawingArea = 0;
static GtkWidget* cn1TitleHeader;
static GtkWidget* cn1TitleCanvas;
static GtkWidget* cn1TitleFixed;
static GtkWidget* cn1TitleAccessibilityFixed;
static int cn1TitleHeight;
static int cn1TitleX;
static int cn1TitleY;
static int* cn1TitleRegions;
static int cn1TitleRegionCount;
static int cn1TitleEventX(GtkWidget* widget, double x) {
    return (int)x + (widget == cn1TitleCanvas ? cn1TitleX : 0);
}
static int cn1TitleEventY(GtkWidget* widget, double y) {
    return (int)y + (widget == cn1TitleCanvas ? cn1TitleY : cn1TitleHeight);
}
static GtkWidget* cn1Overlay = 0;       /* GtkOverlay: drawing area + native widget layer */
static GtkWidget* cn1RootBox = 0;       /* GtkBox: optional menu bar above the overlay */
static GtkWidget* cn1MenuBar = 0;       /* the native menu bar, when commands published one */
/* Created ONCE and reused. A fresh group per rebuild would leak one per published form and
 * leave the window holding every group it had ever been given -- the menu items go away
 * with the bar, but the groups themselves do not. */
static GtkAccelGroup* cn1MenuAccels = 0;
static GtkWidget* cn1Fixed = 0;         /* GtkFixed overlay hosting positioned native peers */
static GtkWidget* cn1AccessibilityFixed = 0; /* transparent GTK/ATK semantic hierarchy */
static CN1Graphics cn1WindowG;          /* the on-screen / headless back buffer */
/* Back-buffer replacement is deferred to the drawing thread. GTK reports a resize
 * on its own thread, while the event dispatch thread paints through cn1WindowG.cr
 * for the whole frame -- destroying the context or surface underneath it is a use
 * after free, not merely a torn frame. cn1OnConfigure records the new size and
 * the port applies it between frames, on the drawing thread, the same shape the
 * secondary desktop windows and the Windows port use. */
static volatile int cn1PendingResize;
static int cn1PendingW;
static int cn1PendingH;
/* Held while GTK blits the surface and while the drawing thread swaps it: those
 * are the two places one thread can destroy what the other is reading. */
static pthread_mutex_t cn1BufferLock = PTHREAD_MUTEX_INITIALIZER;

/* Applies a resize recorded by cn1OnConfigure. Must run on the drawing thread,
 * between frames. */
static int cn1ApplyPendingResize(void);
static int cn1DisplayWidth = 800;
static int cn1DisplayHeight = 600;
static int cn1WindowOpen = 0;
static int cn1Headless = 0;
static char cn1HeadlessPath[4096];
static int cn1Initialized = 0;

CN1Graphics* cn1LinuxWindowGraphics(void) {
    return &cn1WindowG;
}

/* The GtkFixed a peer belongs in: a secondary desktop window's own overlay, or the
 * main window's. CN1_MAIN_WINDOW_SLOT means the application's main window.
 *
 * Peers used to go into cn1Fixed unconditionally, so a BrowserComponent or native
 * editor inside a Window appeared over the *main* window while the window it
 * belonged to stayed empty. */
static GtkWidget* cn1LinuxOverlayHost(int slot) {
    if (slot == CN1_MAIN_WINDOW_SLOT) {
        return cn1Fixed;
    }
    return cn1LinuxDesktopFixed(slot);
}

/* Native-peer overlay management (edit / browser / video / generic peers). All
 * must run on the GTK main thread (callers marshal via gdk_threads_add_idle). */
void cn1LinuxOverlayAdd(int slot, GtkWidget* w, int x, int y, int width, int height) {
    GtkWidget* host = cn1LinuxOverlayHost(slot);
    if (slot == CN1_MAIN_WINDOW_SLOT) {
        // The header overlay clips to its allocation. Spanning peers belong in
        // the body overlay so their document portion remains visible.
        if (cn1TitleHeader && y >= 0 && y < cn1TitleHeight
                && height >= 0 && height <= cn1TitleHeight - y) {
            host = cn1TitleFixed;
            x -= cn1TitleX;
            y -= cn1TitleY;
        } else {
            y -= cn1TitleHeight;
        }
    }
    if (host == 0 || w == 0) {
        return;
    }
    gtk_widget_set_size_request(w, width, height);
    gtk_fixed_put(GTK_FIXED(host), w, x, y);
    gtk_widget_show_all(w);
}

void cn1LinuxOverlayMove(int slot, GtkWidget* w, int x, int y, int width, int height) {
    GtkWidget* host = cn1LinuxOverlayHost(slot);
    if (slot == CN1_MAIN_WINDOW_SLOT) {
        if (cn1TitleHeader && y >= 0 && y < cn1TitleHeight
                && height >= 0 && height <= cn1TitleHeight - y) {
            host = cn1TitleFixed;
            x -= cn1TitleX;
            y -= cn1TitleY;
        } else {
            y -= cn1TitleHeight;
        }
    }
    if (host == 0 || w == 0) {
        return;
    }
    gtk_widget_set_size_request(w, width, height);
    if (gtk_widget_get_parent(w) != host) {
        g_object_ref(w);
        if (gtk_widget_get_parent(w)) gtk_container_remove(GTK_CONTAINER(gtk_widget_get_parent(w)), w);
        gtk_fixed_put(GTK_FIXED(host), w, x, y);
        g_object_unref(w);
    } else {
        gtk_fixed_move(GTK_FIXED(host), w, x, y);
    }
}

void cn1LinuxOverlayRemove(int slot, GtkWidget* w) {
    GtkWidget* host = w ? gtk_widget_get_parent(w) : NULL;
    (void)slot;
    if (host != 0 && GTK_IS_CONTAINER(host)) {
        gtk_container_remove(GTK_CONTAINER(host), w);
    }
}

/* The top-level GtkWindow (NULL in headless mode); used as the transient parent
 * for modal dialogs (file chooser, print) and the WebKit/edit hosts. */
GtkWidget* cn1LinuxTextCanvas(int slot) {
    return slot == CN1_MAIN_WINDOW_SLOT ? cn1DrawingArea : cn1LinuxDesktopDrawingArea(slot);
}

GtkWidget* cn1LinuxWindowWidget(void) {
    return cn1Window;
}

/* Posts fn(arg) onto the GTK main loop and blocks the calling (EDT) thread until
 * it has run. Shared by the services / edit / browser / media units for the GTK
 * calls that must happen on the main thread. In headless mode (no window, no
 * loop), or when already on the GTK thread, it runs inline. Display initialization
 * queries theme settings before the main thread starts pumping GTK events. */
typedef struct {
    void (*fn)(void*);
    void* arg;
    pthread_mutex_t m;
    pthread_cond_t c;
    int done;
} CN1MainCall;

static gboolean cn1MainCallTrampoline(gpointer p) {
    CN1MainCall* mc = (CN1MainCall*) p;
    mc->fn(mc->arg);
    pthread_mutex_lock(&mc->m); // cn1-blocking: mc->m guards the main-call done flag; holders only signal
    mc->done = 1;
    pthread_cond_signal(&mc->c);
    pthread_mutex_unlock(&mc->m);
    return FALSE;
}

void cn1LinuxRunOnMainAndWait(void (*fn)(void*), void* arg) {
    CN1MainCall mc;
    if (cn1Window == 0 || pthread_equal(pthread_self(), cn1GtkThread)) {
        fn(arg);
        return;
    }
    mc.fn = fn;
    mc.arg = arg;
    mc.done = 0;
    pthread_mutex_init(&mc.m, 0);
    pthread_cond_init(&mc.c, 0);
    gdk_threads_add_idle(cn1MainCallTrampoline, &mc);
    /* Parked while the main thread runs the call, which can take as long as a modal
     * dialog stays open. The caller is a managed thread (the EDT, nearly always) that
     * runs no Java until this returns, so a collection must not wait for it -- one
     * that did waited the safepoint bound and then force-stopped it. Its own frames,
     * including the request this waits on, are above the captured stack pointer and
     * are scanned as usual. */
    CN1_YIELD_THREAD;
    pthread_mutex_lock(&mc.m);
    while (!mc.done) {
        pthread_cond_wait(&mc.c, &mc.m);
    }
    pthread_mutex_unlock(&mc.m);
    CN1_RESUME_THREAD;
    pthread_mutex_destroy(&mc.m);
    pthread_cond_destroy(&mc.c);
}

/* (Re)allocates the back-buffer surface to w x h, preserving nothing. */
static void cn1ResizeBackBuffer(int w, int h) {
    cairo_surface_t* old = cn1WindowG.surface;
    if (w <= 0) w = 1;
    if (h <= 0) h = 1;
    if (cn1WindowG.cr) {
        cairo_destroy(cn1WindowG.cr);
    }
    cn1WindowG.surface = cairo_image_surface_create(CAIRO_FORMAT_ARGB32, w, h);
    if (old) {
        /* What is on screen stays there until the next frame covers it. GTK can
         * draw the window before that, and would show it empty. */
        cairo_t* copy = cairo_create(cn1WindowG.surface);
        cairo_set_operator(copy, CAIRO_OPERATOR_SOURCE);
        cairo_set_source_surface(copy, old, 0, 0);
        cairo_paint(copy);
        cairo_destroy(copy);
        cairo_surface_destroy(old);
    }
    cn1WindowG.cr = cairo_create(cn1WindowG.surface);
    cn1WindowG.width = w;
    cn1WindowG.height = h;
    cn1WindowG.color = 0;
    cn1WindowG.alpha = 255;
    cn1WindowG.clipX = 0;
    cn1WindowG.clipY = 0;
    cn1WindowG.clipW = w;
    cn1WindowG.clipH = h;
    cn1WindowG.isWindowTarget = 1;
    cairo_matrix_init_identity(&cn1WindowG.transform);
}

static int cn1ApplyPendingResize(void) {
    int applied = 0;
    if (!cn1PendingResize) {
        return 0;
    }
    pthread_mutex_lock(&cn1BufferLock); // cn1-blocking: cn1BufferLock guards the window back buffer surface; holders never wait
    /* Re-checked under the lock: GTK can record another resize between the test
     * above and here. */
    if (cn1PendingResize) {
        cn1ResizeBackBuffer(cn1PendingW, cn1PendingH);
        cn1PendingResize = 0;
        applied = 1;
    }
    pthread_mutex_unlock(&cn1BufferLock);
    return applied;
}

/* ------------------------------------------------------ GTK callbacks */

static gboolean cn1OnDraw(GtkWidget* widget, cairo_t* cr, gpointer data) {
    (void) widget;
    (void) data;
    /* Locked so the drawing thread cannot swap the surface out from under this
     * blit. */
    pthread_mutex_lock(&cn1BufferLock); // cn1-blocking: cn1BufferLock guards the window back buffer surface; holders never wait
    if (cn1WindowG.surface) {
        cairo_set_source_surface(cr, cn1WindowG.surface,
                widget == cn1TitleCanvas ? -cn1TitleX : 0,
                widget == cn1TitleCanvas ? -cn1TitleY : -cn1TitleHeight);
        cairo_paint(cr);
    }
    pthread_mutex_unlock(&cn1BufferLock);
    return FALSE;
}

static gboolean cn1OnConfigure(GtkWidget* widget, GdkEventConfigure* e, gpointer data) {
    (void) widget;
    (void) data;
    if (e->width != cn1DisplayWidth || e->height + cn1TitleHeight != cn1DisplayHeight) {
        /* Recorded, not applied: this is the GTK thread and the event dispatch
         * thread may be part way through a frame on the current buffer. Before the
         * size itself is published: a form laid out at the new size has to find the
         * buffer waiting for it when it paints. */
        pthread_mutex_lock(&cn1BufferLock); // cn1-blocking: cn1BufferLock guards the window back buffer surface; holders never wait
        cn1PendingW = e->width;
        cn1PendingH = e->height + cn1TitleHeight;
        cn1PendingResize = 1;
        pthread_mutex_unlock(&cn1BufferLock);
        cn1DisplayWidth = e->width;
        cn1DisplayHeight = e->height + cn1TitleHeight;
        cn1LinuxPushEvent(CN1_EVENT_SIZE_CHANGED, cn1DisplayWidth, cn1DisplayHeight, 0);
    }
    return FALSE;
}

/* Maps a GdkEventButton.button (1=left, 2=middle, 3=right, 8=back, 9=forward)
 * to a CN1_PE_MASK_* bit. */
static int cn1LinuxButtonMask(guint button) {
    switch (button) {
        case 1:  return CN1_PE_MASK_PRIMARY;
        case 2:  return CN1_PE_MASK_MIDDLE;
        case 3:  return CN1_PE_MASK_SECONDARY;
        case 8:  return CN1_PE_MASK_BACK;
        case 9:  return CN1_PE_MASK_FORWARD;
        default: return CN1_PE_MASK_PRIMARY;
    }
}

/* Buttons held down according to a GdkEvent state mask, used to label a drag. */
static int cn1LinuxStateMask(guint state) {
    int mask = 0;
    if (state & GDK_BUTTON1_MASK) mask |= CN1_PE_MASK_PRIMARY;
    if (state & GDK_BUTTON2_MASK) mask |= CN1_PE_MASK_MIDDLE;
    if (state & GDK_BUTTON3_MASK) mask |= CN1_PE_MASK_SECONDARY;
    if (state & GDK_BUTTON4_MASK) mask |= CN1_PE_MASK_BACK;
    if (state & GDK_BUTTON5_MASK) mask |= CN1_PE_MASK_FORWARD;
    return mask;
}

/* Hover and contact must retain the same physical source. GDK_SOURCE_CURSOR
 * is a tablet puck, not a pen; pen and eraser retain their distinct pointer types. */
int cn1LinuxPointerSourceFlag(GdkEvent* event) {
    GdkDevice* device = gdk_event_get_source_device(event);
    if (device == NULL) {
        return 0;
    }
    GdkInputSource source = gdk_device_get_source(device);
    if (source == GDK_SOURCE_TOUCHSCREEN) {
        return CN1_PE_TOUCH_FLAG;
    }
    if (source == GDK_SOURCE_ERASER) {
        return CN1_PE_ERASER_FLAG;
    }
    if (source == GDK_SOURCE_PEN) {
        return CN1_PE_PEN_FLAG;
    }
    return 0;
}

/* True when an event originated from a touchscreen. GTK also synthesizes button
 * / motion events from touch for widgets that ignore touch, so we drop those
 * here and let cn1OnTouch drive the pointer instead (avoids double dispatch). */
static int cn1LinuxIsTouchSource(GdkEvent* e) {
    return cn1LinuxPointerSourceFlag(e) == CN1_PE_TOUCH_FLAG;
}

static gboolean cn1OnButton(GtkWidget* widget, GdkEventButton* e, gpointer data) {
    (void) widget;
    (void) data;
    if (cn1LinuxIsTouchSource((GdkEvent*) e)) {
        return TRUE;
    }
    cn1LinuxPushEvent(e->type == GDK_BUTTON_PRESS ? CN1_EVENT_POINTER_PRESSED : CN1_EVENT_POINTER_RELEASED,
            cn1TitleEventX(widget, e->x), cn1TitleEventY(widget, e->y), cn1LinuxButtonMask(e->button) | cn1LinuxPointerSourceFlag((GdkEvent*) e));
    return TRUE;
}

static gboolean cn1OnMotion(GtkWidget* widget, GdkEventMotion* e, gpointer data) {
    (void) widget;
    (void) data;
    if (cn1LinuxIsTouchSource((GdkEvent*) e)) {
        return TRUE;
    }
    int mask = cn1LinuxStateMask(e->state);
    if (mask != 0) {
        cn1LinuxPushEvent(CN1_EVENT_POINTER_DRAGGED, cn1TitleEventX(widget, e->x), cn1TitleEventY(widget, e->y),
                mask | cn1LinuxPointerSourceFlag((GdkEvent*) e));
    } else {
        /* No button held: this is hover, and it used to be dropped here.
         * Component's hover style is driven by Form.pointerHover, which has
         * nothing else to fire it, so every hover rule in a desktop theme was
         * inert. Droppable rather than protected: a lost hover costs nothing
         * because hover is idempotent and the next motion re-establishes it. */
        cn1LinuxPushEvent(CN1_EVENT_POINTER_HOVER, cn1TitleEventX(widget, e->x), cn1TitleEventY(widget, e->y),
                cn1LinuxPointerSourceFlag((GdkEvent*) e));
    }
    return TRUE;
}

/* The primary touch sequence currently driving the pointer (single-touch
 * model). Additional concurrent fingers are ignored until it ends. */
static GdkEventSequence* cn1TouchSeq = NULL;

/* The pointer left the drawing area: clear hover.
 *
 * Without this the cursor can move straight off the window and the last hovered control
 * stays lit -- motion simply stops, and Form only clears its tracked hover when a
 * DIFFERENT component is reported. -1,-1 is the agreed "nothing is under the pointer"
 * coordinate, the same one the Windows port sends from WM_MOUSELEAVE; a real coordinate
 * is never negative, so the two cannot be confused.
 *
 * GDK_NOTIFY_INFERIOR is ignored: that is the pointer moving onto a CHILD of the drawing
 * area, which has not left the window at all, and treating it as a leave would blink the
 * hover off and on again. */
static gboolean cn1OnLeave(GtkWidget* widget, GdkEventCrossing* e, gpointer data) {
    (void) widget;
    (void) data;
    if (e->detail != GDK_NOTIFY_INFERIOR) {
        cn1LinuxPushEvent(CN1_EVENT_POINTER_HOVER, -1, -1, cn1LinuxPointerSourceFlag((GdkEvent*) e));
    }
    return FALSE;
}

static gboolean cn1OnTouch(GtkWidget* widget, GdkEventTouch* e, gpointer data) {
    (void) widget;
    (void) data;
    switch (e->type) {
        case GDK_TOUCH_BEGIN:
            if (cn1TouchSeq == NULL) {
                cn1TouchSeq = e->sequence;
                cn1LinuxPushEvent(CN1_EVENT_POINTER_PRESSED, cn1TitleEventX(widget, e->x), cn1TitleEventY(widget, e->y),
                        CN1_PE_MASK_PRIMARY | CN1_PE_TOUCH_FLAG);
            }
            return TRUE;
        case GDK_TOUCH_UPDATE:
            if (e->sequence == cn1TouchSeq) {
                cn1LinuxPushEvent(CN1_EVENT_POINTER_DRAGGED, cn1TitleEventX(widget, e->x), cn1TitleEventY(widget, e->y),
                        CN1_PE_MASK_PRIMARY | CN1_PE_TOUCH_FLAG);
            }
            return TRUE;
        case GDK_TOUCH_END:
        case GDK_TOUCH_CANCEL:
            if (e->sequence == cn1TouchSeq) {
                cn1TouchSeq = NULL;
                cn1LinuxPushEvent(CN1_EVENT_POINTER_RELEASED, cn1TitleEventX(widget, e->x), cn1TitleEventY(widget, e->y),
                        CN1_PE_MASK_PRIMARY | CN1_PE_TOUCH_FLAG);
            }
            return TRUE;
        default:
            return FALSE;
    }
}

/* The code each held key's press was delivered with, by hardware key code, so its release
 * is delivered with the same one. GDK translates a key through the modifiers in force at each
 * event: a capital typed with Shift let go first went down as 'T' and came up as 't', and
 * Display drops a release whose press it never saw, so the capital was never released. One
 * table for every window, because there is one keyboard; GTK delivers every key event on its
 * own thread. */
#define CN1_LINUX_KEY_SLOTS 256
static int cn1PressedKeyCodes[CN1_LINUX_KEY_SLOTS];

int cn1LinuxKeyEventCode(GdkEventKey* e) {
    /* Printable Unicode passes through gdk_keyval_to_unicode; the navigation keys have no
     * Unicode mapping and keep the keyval, the CN1 game-key codes the EDT recognises. */
    int code = (int) gdk_keyval_to_unicode(e->keyval);
    if (code == 0) {
        code = (int) e->keyval;
    }
    if (e->hardware_keycode < CN1_LINUX_KEY_SLOTS) {
        if (e->type == GDK_KEY_PRESS) {
            cn1PressedKeyCodes[e->hardware_keycode] = code;
        } else {
            int pressed = cn1PressedKeyCodes[e->hardware_keycode];
            cn1PressedKeyCodes[e->hardware_keycode] = 0;
            if (pressed != 0) {
                code = pressed;
            }
        }
    }
    return code;
}

static gboolean cn1OnKey(GtkWidget* widget, GdkEventKey* e, gpointer data) {
    (void) widget;
    (void) data;
    /* Recorded before the peer-focus check below returns: the modifiers are true for this
     * keystroke whether or not Codename One goes on to handle it. */
    if (e != 0) {
        int mods = 0;
        if (e->state & GDK_SHIFT_MASK) {
            mods |= 1;
        }
        if (e->state & GDK_CONTROL_MASK) {
            mods |= 2;
        }
        if (e->state & GDK_MOD1_MASK) {
            mods |= 4;
        }
        cn1CurrentModifiers = mods;
    }
    /* The key handler is on the toplevel window so it sees keystrokes regardless
     * of which child has focus. But when a native peer widget (the text-edit
     * GtkEntry/GtkTextView, a WebKit view, an app @NativeInterface widget) holds
     * the focus, the keystroke belongs to IT, not the CN1 EDT: return FALSE so
     * GtkWindow's default handler forwards the event to the focused widget.
     * Returning TRUE here unconditionally is what made typing into the native
     * editor show nothing -- it suppressed that default forwarding. Once the peer
     * is torn down GTK clears the toplevel focus to NULL, so CN1 keys resume. */
    if (cn1Window != 0) {
        GtkWidget* focus = gtk_window_get_focus(GTK_WINDOW(cn1Window));
        /* The accessibility mirror is not a peer. Its widgets describe Codename One
         * components to an assistive technology and have no way to hand text back,
         * so a keystroke that arrives while one of them holds the GTK focus is still
         * Codename One's. Forwarding it typed into an entry drawn at 1% opacity:
         * the text went nowhere the user could see. */
        if (focus != 0 && focus != cn1DrawingArea && focus != cn1TitleCanvas
                && !(cn1AccessibilityFixed != 0 && gtk_widget_is_ancestor(focus, cn1AccessibilityFixed))) {
            return FALSE;
        }
    }
    /* Our handler consumes unhandled canvas keys below, so GTK's default
     * handler never gets to activate menu accelerators. Resolve them here,
     * after native peers have had their normal focus-based dispatch. */
    if (e->type == GDK_KEY_PRESS && cn1Window != NULL
            && gtk_window_activate_key(GTK_WINDOW(cn1Window), e)) {
        return TRUE;
    }
    if (cn1LinuxTextInputFilter(CN1_MAIN_WINDOW_SLOT, e)) {
        return TRUE;
    }
    int code = cn1LinuxKeyEventCode(e);
    cn1LinuxPushEvent(e->type == GDK_KEY_PRESS ? CN1_EVENT_KEY_PRESSED : CN1_EVENT_KEY_RELEASED, 0, 0, code);
    return TRUE;
}

/* Touchpad pinch / rotate (GDK_TOUCHPAD_PINCH, libinput). scale is cumulative
 * relative to the gesture's BEGIN, so we forward the incremental multiplier;
 * angle_delta is a per-event delta already in radians, which is what the Java side
 * reads it as. These map to Display.fireMagnifyGesture / fireRotationGesture, the
 * same hooks the macOS trackpad drives. Delivered through the generic "event"
 * signal, so we return FALSE for anything else to leave other handlers intact. */
static double cn1PinchLastScale = 1.0;

static gboolean cn1OnGenericEvent(GtkWidget* widget, GdkEvent* e, gpointer data) {
    (void) widget;
    (void) data;
    if (e->type != GDK_TOUCHPAD_PINCH) {
        return FALSE;
    }
    GdkEventTouchpadPinch* pe = (GdkEventTouchpadPinch*) e;
    if (pe->phase == GDK_TOUCHPAD_GESTURE_PHASE_BEGIN) {
        cn1PinchLastScale = pe->scale > 0 ? pe->scale : 1.0;
        /* Forwarded, not just consumed. The phase is what lets the Java side
         * deliver the whole gesture to one component and, more importantly,
         * end it: a touchpad emits no pointer events, so the two-pointer path
         * that normally calls pinchReleased() never runs here. */
        cn1LinuxPushEvent(CN1_EVENT_PINCH_BEGIN, cn1TitleEventX(widget, pe->x), cn1TitleEventY(widget, pe->y), 0);
    } else if (pe->phase == GDK_TOUCHPAD_GESTURE_PHASE_END
            || pe->phase == GDK_TOUCHPAD_GESTURE_PHASE_CANCEL) {
        /* CANCEL as well as END: a cancelled gesture leaves the component
         * mid-pinch exactly as a dropped END would, and the Java side treats
         * both as "the fingers left the touchpad". */
        cn1PinchLastScale = 1.0;
        cn1LinuxPushEvent(CN1_EVENT_PINCH_END, cn1TitleEventX(widget, pe->x), cn1TitleEventY(widget, pe->y), 0);
    } else if (pe->phase == GDK_TOUCHPAD_GESTURE_PHASE_UPDATE) {
        int x = cn1TitleEventX(widget, pe->x);
        int y = cn1TitleEventY(widget, pe->y);
        if (pe->scale > 0 && cn1PinchLastScale > 0) {
            double inc = pe->scale / cn1PinchLastScale;
            cn1PinchLastScale = pe->scale;
            if (inc != 1.0) {
                cn1LinuxPushEvent(CN1_EVENT_PINCH, x, y, (int) (inc * CN1_GESTURE_FIXED + 0.5));
            }
        }
        if (pe->angle_delta != 0.0) {
            /* Radians already. GdkEventTouchpadPinch.angle_delta is documented as
             * "the angle change in radians", and the Java side reads the packed value
             * as radians too -- converting it as though it were degrees divided every
             * rotation by 57.3, so a gesture the user could plainly feel barely moved
             * anything on screen. */
            double rad = pe->angle_delta;
            cn1LinuxPushEvent(CN1_EVENT_ROTATE, x, y,
                    (int) (rad * CN1_GESTURE_FIXED + (rad >= 0 ? 0.5 : -0.5)));
        }
    }
    return TRUE;
}


/* The main window's smooth-scroll residue. Secondary windows keep their own in
 * CN1LinuxWindow, so two windows cannot consume each other's partial notches. */
static double cn1ScrollResidueX = 0;
static double cn1ScrollResidueY = 0;

static gboolean cn1OnScroll(GtkWidget* widget, GdkEventScroll* e, gpointer data) {
    (void) widget;
    (void) data;
    /* One notch == 120 units (the WHEEL_DELTA the impl converts to pixels). */
    if (e->direction == GDK_SCROLL_UP) {
        cn1LinuxPushEvent(CN1_EVENT_MOUSE_WHEEL, cn1TitleEventX(widget, e->x), cn1TitleEventY(widget, e->y), 120);
    } else if (e->direction == GDK_SCROLL_DOWN) {
        cn1LinuxPushEvent(CN1_EVENT_MOUSE_WHEEL, cn1TitleEventX(widget, e->x), cn1TitleEventY(widget, e->y), -120);
    } else if (e->direction == GDK_SCROLL_LEFT) {
        cn1LinuxPushEvent(CN1_EVENT_MOUSE_HWHEEL, cn1TitleEventX(widget, e->x), cn1TitleEventY(widget, e->y), -120);
    } else if (e->direction == GDK_SCROLL_RIGHT) {
        cn1LinuxPushEvent(CN1_EVENT_MOUSE_HWHEEL, cn1TitleEventX(widget, e->x), cn1TitleEventY(widget, e->y), 120);
    } else if (e->direction == GDK_SCROLL_SMOOTH) {
        /* Two-finger touchpad scrolling arrives here and nowhere else: a touchpad
         * reports no discrete steps, so GDK emits only a smooth event for it, and
         * drops that event before delivery unless the widget selected
         * GDK_SMOOTH_SCROLL_MASK. Without the mask and this branch the main window
         * ignored touchpad scrolling entirely. Selecting the mask also makes GDK
         * drop the pointer-emulated discrete events a real wheel produces, so the
         * branches above and this one cannot both fire for one movement. */
        int vertical;
        int horizontal;
        if (e->is_stop) {
            cn1ScrollResidueX = 0;
            cn1ScrollResidueY = 0;
            return TRUE;
        }
        vertical = cn1LinuxTakeWholeNotches(e->delta_y, &cn1ScrollResidueY);
        horizontal = cn1LinuxTakeWholeNotches(e->delta_x, &cn1ScrollResidueX);
        if (vertical != 0) {
            /* delta_y grows downwards, which GDK_SCROLL_DOWN reports as negative
             * units above. */
            cn1LinuxPushEvent(CN1_EVENT_MOUSE_WHEEL, cn1TitleEventX(widget, e->x), cn1TitleEventY(widget, e->y), -vertical * 120);
        }
        if (horizontal != 0) {
            cn1LinuxPushEvent(CN1_EVENT_MOUSE_HWHEEL, cn1TitleEventX(widget, e->x), cn1TitleEventY(widget, e->y), horizontal * 120);
        }
    }
    return TRUE;
}

static gboolean cn1OnDelete(GtkWidget* widget, GdkEvent* e, gpointer data) {
    (void) widget;
    (void) e;
    (void) data;
    cn1LinuxPushEvent(CN1_EVENT_CLOSE, 0, 0, 0);
    cn1WindowOpen = 0;
    return TRUE; /* don't auto-destroy; the app exits via the CLOSE event */
}

/* --------------------------------------------------------- lifecycle */

/* The fault -> exception handlers live in cn1_linux_faults.c, shared with the
 * embedded target. */

/* The main window's title, after initDisplay has already set it once.
 *
 * Needed because desktop "native" title-bar mode moves the form title OUT of the CN1 title
 * area and into the OS window's, and until now this port had nowhere to put it: the title was
 * a CreateWindow-time argument and LinuxNative.desktopWindowSetTitle addresses the SECONDARY
 * Window peers by slot, never the main one. Without this, suppressing the CN1 title area would
 * simply lose the title.
 *
 * Marshalled onto the GTK main loop like every other widget call here.
 * cn1LinuxRunOnMainAndWait runs the callback inline when there is no window, which is what the
 * headless screenshot mode wants -- the setter is then a no-op on a window that does not exist.
 */
static void cn1MainTitleOnMain(void* arg) {
    const char* t = (const char*) arg;
    if (cn1Window != 0) {
        gtk_window_set_title(GTK_WINDOW(cn1Window), t != 0 ? t : "");
    }
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_mainWindowSetTitle___java_lang_String(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT title) {
    extern const char* stringToUTF8(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT);
    const char* t = title == JAVA_NULL ? "" : stringToUTF8(threadStateData, title);
    cn1LinuxRunOnMainAndWait(cn1MainTitleOnMain, (void*) t);
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_initDisplay___java_lang_String_int_int(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT title, JAVA_INT width, JAVA_INT height) {
    extern const char* stringToUTF8(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT);
    const char* t = title == JAVA_NULL ? "Codename One" : stringToUTF8(threadStateData, title);
    if (cn1Initialized) {
        return;
    }
    cn1Initialized = 1;
    /* Start-up attribution (CN1_STARTUP_PHASES; one cached getenv otherwise). */
    cn1StartupPhase("initDisplay");
    /* Install the fault->exception handler before anything else (and before the
     * headless early-return below) so it is active for the CI screenshot run. */
    cn1LinuxInstallFaultHandlers();
    /* In headless screenshot mode the size set by enableHeadlessScreenshot is
     * authoritative (CI fixes the screenshot dimensions); otherwise take the
     * window size the impl requests. */
    if (!cn1Headless) {
        if (width > 0) cn1DisplayWidth = width;
        if (height > 0) cn1DisplayHeight = height;
    }

    if (cn1Headless) {
        /* No window: render into an offscreen back buffer of the requested size. */
        cn1ResizeBackBuffer(cn1DisplayWidth, cn1DisplayHeight);
        return;
    }

    cn1GtkThread = pthread_self();
    /* GDK's own OpenGL, off unless the user asked for something else. Opening the
     * display otherwise probes GLX to pick GL-capable visuals -- epoxy_glx_version,
     * glXQueryServerString and a dlopen of the Mesa driver -- which was the larger
     * part of gtk_init and about a tenth of the whole launch on the CI runner. This
     * port never uses GDK's GL: it draws with cairo, and the 3D backend creates its
     * own EGL context. WebKitGTK (the BrowserComponent peer) still renders without
     * it, verified with WebKitGTK 2.50 under Xvfb. Not overwritten when set, so
     * GDK_GL=... from the environment keeps working for anyone who needs it. */
    g_setenv("GDK_GL", "disable", FALSE);
    /* This thread is in GTK from here until its first poll; see cn1PumpExitHandler. */
    atomic_store(&cn1PumpInGtk, 1);
    gtk_init(0, 0);
    cn1StartupPhase("gtk_init");
    cn1Window = gtk_window_new(GTK_WINDOW_TOPLEVEL);
    gtk_window_set_title(GTK_WINDOW(cn1Window), t);
    gtk_window_set_default_size(GTK_WINDOW(cn1Window), cn1DisplayWidth, cn1DisplayHeight);

    cn1DrawingArea = gtk_drawing_area_new();
    gtk_widget_set_events(cn1DrawingArea,
            GDK_BUTTON_PRESS_MASK | GDK_BUTTON_RELEASE_MASK | GDK_POINTER_MOTION_MASK |
            /* LEAVE_NOTIFY drives the hover clear (cn1OnLeave). A g_signal_connect for
             * an event the mask does not select is never called, so the handler would
             * have been dead code without this bit. */
            GDK_LEAVE_NOTIFY_MASK |
            GDK_KEY_PRESS_MASK | GDK_KEY_RELEASE_MASK | GDK_SCROLL_MASK |
            GDK_SMOOTH_SCROLL_MASK | GDK_TOUCH_MASK |
            GDK_TOUCHPAD_GESTURE_MASK | GDK_STRUCTURE_MASK);
    gtk_widget_set_can_focus(cn1DrawingArea, TRUE);

    /* A GtkOverlay layers a transparent, pass-through GtkFixed over the drawing
     * area so native peers (text edit, browser, video sink, app @NativeInterface
     * widgets) can be positioned over the Cairo-rendered UI without intercepting
     * input where there is no child. */
    cn1Overlay = gtk_overlay_new();
    gtk_container_add(GTK_CONTAINER(cn1Overlay), cn1DrawingArea);
    cn1Fixed = gtk_fixed_new();
    gtk_overlay_add_overlay(GTK_OVERLAY(cn1Overlay), cn1Fixed);
    gtk_overlay_set_overlay_pass_through(GTK_OVERLAY(cn1Overlay), cn1Fixed, TRUE);
    cn1AccessibilityFixed = gtk_fixed_new();
    gtk_widget_set_opacity(cn1AccessibilityFixed, 0.01);
    gtk_overlay_add_overlay(GTK_OVERLAY(cn1Overlay), cn1AccessibilityFixed);
    gtk_overlay_set_overlay_pass_through(GTK_OVERLAY(cn1Overlay), cn1AccessibilityFixed, TRUE);
    /* A vertical box between the window and the overlay, so a menu bar has somewhere to go.
     * It is created unconditionally and stays EMPTY until commands arrive: an application
     * that publishes none packs nothing above the overlay, and a GtkBox with one child
     * that expands is laid out exactly as the overlay was when it was the window's direct
     * child. That is what keeps every existing screenshot byte-identical. */
    cn1RootBox = gtk_box_new(GTK_ORIENTATION_VERTICAL, 0);
    gtk_box_pack_start(GTK_BOX(cn1RootBox), cn1Overlay, TRUE, TRUE, 0);
    gtk_container_add(GTK_CONTAINER(cn1Window), cn1RootBox);

    g_signal_connect(cn1DrawingArea, "draw", G_CALLBACK(cn1OnDraw), 0);
    g_signal_connect(cn1DrawingArea, "configure-event", G_CALLBACK(cn1OnConfigure), 0);
    g_signal_connect(cn1DrawingArea, "button-press-event", G_CALLBACK(cn1OnButton), 0);
    g_signal_connect(cn1DrawingArea, "button-release-event", G_CALLBACK(cn1OnButton), 0);
    g_signal_connect(cn1DrawingArea, "motion-notify-event", G_CALLBACK(cn1OnMotion), 0);
    g_signal_connect(cn1DrawingArea, "leave-notify-event", G_CALLBACK(cn1OnLeave), 0);
    g_signal_connect(cn1DrawingArea, "touch-event", G_CALLBACK(cn1OnTouch), 0);
    g_signal_connect(cn1DrawingArea, "event", G_CALLBACK(cn1OnGenericEvent), 0);
    g_signal_connect(cn1Window, "key-press-event", G_CALLBACK(cn1OnKey), 0);
    g_signal_connect(cn1Window, "key-release-event", G_CALLBACK(cn1OnKey), 0);
    g_signal_connect(cn1DrawingArea, "scroll-event", G_CALLBACK(cn1OnScroll), 0);
    g_signal_connect(cn1Window, "delete-event", G_CALLBACK(cn1OnDelete), 0);

    cn1ResizeBackBuffer(cn1DisplayWidth, cn1DisplayHeight);
    {
        /* Fullscreen when asked (the steam target's launch.sh exports
         * CN1_FULLSCREEN=1 per the steam.fullscreen hint) and always under
         * Steam's Gaming Mode, where SteamGamepadUI is set and a window frame
         * would only be letterboxed by gamescope. */
        const char* fs = getenv("CN1_FULLSCREEN");
        const char* gamepadUi = getenv("SteamGamepadUI");
        if ((fs != NULL && strcmp(fs, "1") == 0) || (gamepadUi != NULL && strcmp(gamepadUi, "1") == 0)) {
            gtk_window_fullscreen(GTK_WINDOW(cn1Window));
        }
    }
    gtk_widget_show_all(cn1Window);
    gtk_widget_grab_focus(cn1DrawingArea);
    cn1WindowOpen = 1;
    cn1StartupPhase("windowShown");
}

#include "cn1_linux_chrome.h"

/* ------------------------------------------------------------- menu bar */

/*
 * The native menu bar.
 *
 * Commands arrive as one encoded row each, written by NativeMenuEncoder in core for this
 * port, the macOS menu and the Win32 one:
 *
 *   "<path>\t<label>\t<shortcutKeyChar>\t<shortcutModifiers>\t<commandId>\t<flags>\t<icon>"
 *
 * rows separated by '\n'. The path's segments are joined by 0x1f: the first is the
 * placement hint, the rest nest submenus. Flags: 1 enabled, 2 checkable, 4 checked, 8 radio,
 * 16 separator. The icon column is not sent to this port: GTK 3 deprecated menu item
 * images and GNOME does not show them, so an icon here would be a look no GNOME
 * application has.
 *
 * GtkMenuBar and GtkMenuItem, because this port is GTK 3 -- the GMenu/GtkPopoverMenuBar
 * pair is GTK 4. (The GNOME fidelity reference app IS GTK 4; it is a separate program.)
 *
 * Everything here runs on the GTK main thread, marshalled by the caller.
 */

#define CN1_MENU_MAX_ITEMS 512
#define CN1_MENU_MAX_POPUPS 64
/* A row whose path does not fit is dropped rather than truncated: a truncated path names a
 * different menu, and the command would sit under a wrong title. 1 KB of UTF-8 is far past any
 * menu a person can read. */
#define CN1_MENU_PATH_CAP 1024

static int cn1MenuCommandIds[CN1_MENU_MAX_ITEMS];
static int cn1MenuItemCount = 0;

/* The title of a top-level menu. Placement is decided in core (NativeMenuConventions): the
 * rows already name the menu each item belongs in -- Preferences under Edit, Quit and About
 * where GNOME puts them -- with the standard menus spelled one way, so the only mapping left
 * is the default menu, the one an empty hint names. */
static const char* cn1MenuTitleForHint(const char* hint) {
    return hint[0] == '\0' ? "Commands" : hint;
}

/* The chosen item's slot, carried as the widget's own data so the callback needs no
 * lookup table beyond the id array. */
static void cn1OnMenuItem(GtkMenuItem* item, gpointer data) {
    int slot = GPOINTER_TO_INT(data);
    if (slot < 0 || slot >= cn1MenuItemCount) {
        return;
    }
    /* A radio is a check item drawn as one, so GTK toggles a selected radio off when it is
     * clicked again. Choosing a radio always leaves it selected, and Java, already checked,
     * would not republish the menu to put it back: restore it here, without re-entering. */
    if (GTK_IS_CHECK_MENU_ITEM(item)
            && gtk_check_menu_item_get_draw_as_radio(GTK_CHECK_MENU_ITEM(item))
            && !gtk_check_menu_item_get_active(GTK_CHECK_MENU_ITEM(item))) {
        g_signal_handlers_block_by_func(item, (gpointer) cn1OnMenuItem, data);
        gtk_check_menu_item_set_active(GTK_CHECK_MENU_ITEM(item), TRUE);
        g_signal_handlers_unblock_by_func(item, (gpointer) cn1OnMenuItem, data);
    }
    /* Queued, not run here: this is the GTK thread. The EDT drains it through pollEvent,
     * which is the rule every other input on this port follows. */
    cn1LinuxPushEvent(CN1_EVENT_MENU_COMMAND, 0, 0, cn1MenuCommandIds[slot]);
}

/* Reads one tab-delimited field into out, advancing *cursor past the delimiter. Returns 0
 * at the end of the row. */
static int cn1MenuNextField(const char** cursor, char* out, size_t cap) {
    const char* p = *cursor;
    size_t n = 0;
    while (*p != '\0' && *p != '\t' && *p != '\n') {
        if (n + 1 < cap) {
            out[n++] = *p;
        }
        p++;
    }
    out[n] = '\0';
    if (*p == '\t') {
        p++;
        *cursor = p;
        return 1;
    }
    *cursor = p;
    return 0;
}

/* Attaches the accelerator so GTK both draws it beside the item and responds to it. */
static void cn1MenuAddAccel(GtkWidget* item, GtkAccelGroup* accels, int keyChar,
                            int modifiers) {
    if (keyChar == 0 || accels == NULL) {
        return;
    }
    GdkModifierType mods = 0;
    /* Command.DESKTOP_SHORTCUT_MODIFIER_PRIMARY is Control here, which is the point of the
     * constant: the same application code produces Command on a Mac. */
    if (modifiers & 1) {
        mods |= GDK_CONTROL_MASK;
    }
    if (modifiers & 2) {
        mods |= GDK_SHIFT_MASK;
    }
    if (modifiers & 4) {
        mods |= GDK_MOD1_MASK;
    }
    guint key = gdk_unicode_to_keyval((guint) keyChar);
    if (key != 0) {
        gtk_widget_add_accelerator(item, "activate", accels, key, mods, GTK_ACCEL_VISIBLE);
    }
}

/* Rebuilds the bar. On the GTK main thread; see the section header. */
static void cn1MenuRebuild(void* arg) {
    const char* spec = (const char*) arg;
    if (cn1Window == 0 || cn1RootBox == 0) {
        return;
    }
    if (cn1MenuBar != 0) {
        gtk_widget_destroy(cn1MenuBar);
        cn1MenuBar = 0;
    }
    cn1MenuItemCount = 0;
    if (spec == NULL || spec[0] == '\0') {
        /* No commands: nothing is packed above the overlay, which is the layout every
         * existing screenshot was captured with. */
        return;
    }

    GtkWidget* bar = gtk_menu_bar_new();
    if (cn1MenuAccels == 0) {
        cn1MenuAccels = gtk_accel_group_new();
        gtk_window_add_accel_group(GTK_WINDOW(cn1Window), cn1MenuAccels);
    }
    GtkAccelGroup* accels = cn1MenuAccels;

    GtkWidget* popups[CN1_MENU_MAX_POPUPS];
    static char keys[CN1_MENU_MAX_POPUPS][CN1_MENU_PATH_CAP];
    int popupCount = 0;

    const char* cursor = spec;
    while (*cursor != '\0' && cn1MenuItemCount < CN1_MENU_MAX_ITEMS) {
        char path[CN1_MENU_PATH_CAP];
        char label[256];
        char keyField[16];
        char modField[16];
        char idField[24];
        char flagField[16];
        char iconField[4];
        size_t pathLen = 0;
        while (cursor[pathLen] != '\0' && cursor[pathLen] != '\t' && cursor[pathLen] != '\n') {
            pathLen++;
        }
        int pathFits = pathLen < sizeof(path);
        cn1MenuNextField(&cursor, path, sizeof(path));
        cn1MenuNextField(&cursor, label, sizeof(label));
        cn1MenuNextField(&cursor, keyField, sizeof(keyField));
        cn1MenuNextField(&cursor, modField, sizeof(modField));
        cn1MenuNextField(&cursor, idField, sizeof(idField));
        cn1MenuNextField(&cursor, flagField, sizeof(flagField));
        /* Consumed and ignored; see the section header. */
        cn1MenuNextField(&cursor, iconField, sizeof(iconField));
        if (*cursor == '\n') {
            cursor++;
        }
        int flags = flagField[0] == '\0' ? 1 : atoi(flagField);

        /* Walk the path, finding or creating each menu. Rows arrive depth first, so a
         * submenu appended on its first row sits at its place among the parent's items. */
        GtkWidget* parent = bar;
        GtkWidget* popup = 0;
        if (!pathFits) {
            continue;
        }
        char key[CN1_MENU_PATH_CAP];
        size_t keyLen = 0;
        const char* p = path;
        int first = 1;
        for (;;) {
            char segment[CN1_MENU_PATH_CAP];
            size_t n = 0;
            while (*p != '\0' && *p != 0x1f && n + 1 < sizeof(segment)) {
                segment[n++] = *p;
                p++;
            }
            segment[n] = '\0';
            const char* title = first ? cn1MenuTitleForHint(segment) : segment;
            size_t tl = strlen(title);
            if ((*p != '\0' && *p != 0x1f) || keyLen + tl + 2 >= sizeof(key)) {
                /* Does not fit: no menu, rather than the parent standing in for it. */
                popup = 0;
                break;
            }
            if (!first) {
                key[keyLen++] = 0x1f;
            }
            memcpy(key + keyLen, title, tl);
            keyLen += tl;
            key[keyLen] = '\0';
            popup = 0;
            for (int i = 0; i < popupCount; i++) {
                if (strcmp(keys[i], key) == 0) {
                    popup = popups[i];
                    break;
                }
            }
            if (popup == 0) {
                if (popupCount >= CN1_MENU_MAX_POPUPS) {
                    popup = 0;
                    break;
                }
                popup = gtk_menu_new();
                GtkWidget* top = gtk_menu_item_new_with_label(title);
                gtk_menu_item_set_submenu(GTK_MENU_ITEM(top), popup);
                gtk_menu_shell_append(GTK_MENU_SHELL(parent), top);
                popups[popupCount] = popup;
                strncpy(keys[popupCount], key, CN1_MENU_PATH_CAP - 1);
                keys[popupCount][CN1_MENU_PATH_CAP - 1] = '\0';
                popupCount++;
            }
            parent = popup;
            if (*p == '\0') {
                break;
            }
            p++;
            first = 0;
        }
        if (popup == 0) {
            continue;
        }
        if (flags & 16) {
            gtk_menu_shell_append(GTK_MENU_SHELL(popup), gtk_separator_menu_item_new());
            continue;
        }
        if (label[0] == '\0') {
            continue;
        }

        int slot = cn1MenuItemCount++;
        cn1MenuCommandIds[slot] = atoi(idField);
        GtkWidget* item;
        if (flags & 2) {
            /* A check item, drawn as a radio button for a radio group. Not GtkRadioMenuItem:
             * Java owns the state and keeps the group exclusive, then republishes the menu,
             * so the widget only needs the look. */
            item = gtk_check_menu_item_new_with_label(label);
            gtk_check_menu_item_set_draw_as_radio(GTK_CHECK_MENU_ITEM(item), (flags & 8) != 0);
            /* Before the handler is connected: set_active emits "activate", which would
             * otherwise run the command while the menu is being built. */
            gtk_check_menu_item_set_active(GTK_CHECK_MENU_ITEM(item), (flags & 4) != 0);
        } else {
            item = gtk_menu_item_new_with_label(label);
        }
        gtk_widget_set_sensitive(item, (flags & 1) != 0);
        cn1MenuAddAccel(item, accels, atoi(keyField), atoi(modField));
        g_signal_connect(item, "activate", G_CALLBACK(cn1OnMenuItem),
                GINT_TO_POINTER(slot));
        gtk_menu_shell_append(GTK_MENU_SHELL(popup), item);
    }

    if (popupCount == 0) {
        /* Every row was unusable. An empty bar is a strip the user cannot explain, so it is
         * not packed at all. */
        gtk_widget_destroy(bar);
        cn1MenuItemCount = 0;
        return;
    }

    cn1MenuBar = bar;
    gtk_box_pack_start(GTK_BOX(cn1RootBox), bar, FALSE, FALSE, 0);
    /* Above the overlay. pack_start appends, so the bar would otherwise sit under the
     * content it is supposed to head. */
    gtk_box_reorder_child(GTK_BOX(cn1RootBox), bar, 0);
    gtk_widget_show_all(bar);
}

JAVA_INT com_codename1_impl_linux_LinuxNative_currentModifiers___R_int(
        CODENAME_ONE_THREAD_STATE) {
    return (JAVA_INT) cn1CurrentModifiers;
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_menuSetCommands___java_lang_String(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT spec) {
    extern const char* stringToUTF8(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT);
    const char* utf8 = spec == JAVA_NULL ? "" : stringToUTF8(threadStateData, spec);
    /* AndWait, not a post, and that is load bearing twice over. The menu is in place before
     * this returns, so a form shown immediately afterwards cannot race the rebuild -- and,
     * more sharply, stringToUTF8 hands back THIS THREAD'S scratch buffer, which the next
     * conversion on this thread overwrites. A posted callback would read it after it had
     * moved on. A blocking hand-off cannot: nothing else runs here until it returns. */
    cn1LinuxRunOnMainAndWait(cn1MenuRebuild, (void*) utf8);
}

JAVA_INT com_codename1_impl_linux_LinuxNative_getDisplayWidth___R_int(CODENAME_ONE_THREAD_STATE) {
    return cn1DisplayWidth;
}

JAVA_INT com_codename1_impl_linux_LinuxNative_getDisplayHeight___R_int(CODENAME_ONE_THREAD_STATE) {
    return cn1DisplayHeight;
}

JAVA_INT com_codename1_impl_linux_LinuxNative_screenDpi___R_int(CODENAME_ONE_THREAD_STATE) {
    if (cn1Window != 0) {
        GdkScreen* screen = gtk_widget_get_screen(cn1Window);
        if (screen != 0) {
            gdouble dpi = gdk_screen_get_resolution(screen);
            if (dpi > 0) {
                return (int) (dpi + 0.5);
            }
        }
    }
    return 96;
}

JAVA_BOOLEAN com_codename1_impl_linux_LinuxNative_isHighContrastEnabled___R_boolean(CODENAME_ONE_THREAD_STATE) {
    const char* theme = getenv("GTK_THEME");
    return theme != NULL && strcasestr(theme, "highcontrast") != NULL ? JAVA_TRUE : JAVA_FALSE;
}

JAVA_BOOLEAN com_codename1_impl_linux_LinuxNative_isReduceMotionEnabled___R_boolean(CODENAME_ONE_THREAD_STATE) {
    const char* animations = getenv("GTK_ENABLE_ANIMATIONS");
    return animations != NULL && strcmp(animations, "0") == 0 ? JAVA_TRUE : JAVA_FALSE;
}

JAVA_BOOLEAN com_codename1_impl_linux_LinuxNative_isScreenReaderEnabled___R_boolean(CODENAME_ONE_THREAD_STATE) {
    const char* modules = getenv("GTK_MODULES");
    if (modules == NULL) {
        return JAVA_FALSE;
    }
    return strcasestr(modules, "atk-bridge") != NULL || strcasestr(modules, "gail") != NULL
            ? JAVA_TRUE : JAVA_FALSE;
}

/* True when the default seat has a touchscreen pointing device attached, so the
 * framework reports a touch device (Display.isTouchScreen()). */
/* The desktop target; cn1_linux_embedded.c answers true. */
JAVA_BOOLEAN com_codename1_impl_linux_LinuxNative_isEmbeddedDisplay___R_boolean(CODENAME_ONE_THREAD_STATE) {
    return JAVA_FALSE;
}

JAVA_BOOLEAN com_codename1_impl_linux_LinuxNative_isTouchDevice___R_boolean(CODENAME_ONE_THREAD_STATE) {
    GdkDisplay* display = gdk_display_get_default();
    if (display == NULL) {
        return JAVA_FALSE;
    }
    GdkSeat* seat = gdk_display_get_default_seat(display);
    if (seat == NULL) {
        return JAVA_FALSE;
    }
    GList* devices = gdk_seat_get_slaves(seat, GDK_SEAT_CAPABILITY_ALL_POINTING);
    int found = 0;
    for (GList* l = devices; l != NULL; l = l->next) {
        GdkDevice* dev = (GdkDevice*) l->data;
        if (dev != NULL && gdk_device_get_source(dev) == GDK_SOURCE_TOUCHSCREEN) {
            found = 1;
            break;
        }
    }
    g_list_free(devices);
    return found ? JAVA_TRUE : JAVA_FALSE;
}

JAVA_LONG com_codename1_impl_linux_LinuxNative_getWindowGraphics___R_long(CODENAME_ONE_THREAD_STATE) {
    return (JAVA_LONG) (intptr_t) &cn1WindowG;
}

/* Schedules a redraw of the dirty rect on the GTK main loop (thread-safe entry). */
typedef struct { int x, y, w, h; } CN1Rect;

static gboolean cn1QueueDrawIdle(gpointer data) {
    CN1Rect* r = (CN1Rect*) data;
    if (cn1DrawingArea != 0) {
        gtk_widget_queue_draw_area(cn1DrawingArea, r->x, r->y - cn1TitleHeight, r->w, r->h);
        if (cn1TitleCanvas && r->y < cn1TitleHeight)
            gtk_widget_queue_draw(cn1TitleCanvas);
    }
    free(r);
    return FALSE; /* one-shot */
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_flushGraphics___long_int_int_int_int(CODENAME_ONE_THREAD_STATE, JAVA_LONG graphics, JAVA_INT x, JAVA_INT y, JAVA_INT width, JAVA_INT height) {
    (void) graphics;
    static int cn1FirstFlushSeen;
    if (!cn1FirstFlushSeen) {
        cn1FirstFlushSeen = 1;
        cn1StartupPhase("firstFlush");
    }
    if (cn1WindowG.cr) {
        cairo_surface_flush(cn1WindowG.surface);
    }
    if (cn1DrawingArea != 0) {
        CN1Rect* r = (CN1Rect*) malloc(sizeof(CN1Rect));
        r->x = x; r->y = y; r->w = width; r->h = height;
        gdk_threads_add_idle(cn1QueueDrawIdle, r);
    }
}

/* Called between two frames, on the drawing thread. The caller sees to it that a
 * whole frame follows: what the window gained has nothing painted on it yet. */
JAVA_BOOLEAN com_codename1_impl_linux_LinuxNative_applyPendingResize___R_boolean(CODENAME_ONE_THREAD_STATE) {
    return cn1ApplyPendingResize() ? JAVA_TRUE : JAVA_FALSE;
}

JAVA_BOOLEAN com_codename1_impl_linux_LinuxNative_pollEvent___int_1ARRAY_R_boolean(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT out) {
    int scratch[5];
    if (out == JAVA_NULL) {
        return JAVA_FALSE;
    }
    if (cn1LinuxPopEvent(scratch)) {
        JAVA_INT* arr = (JAVA_INT*) CN1_ARRAY_DATA(out);
        int len = (int) (*(JAVA_ARRAY) out).length;
        if (len >= 4) {
            arr[0] = scratch[0];
            arr[1] = scratch[1];
            arr[2] = scratch[2];
            arr[3] = scratch[3];
            if (len >= 5) {
                arr[4] = scratch[4];
            }
            return JAVA_TRUE;
        }
    }
    return JAVA_FALSE;
}

/* ------------------------------------------------ accessibility / AT-SPI */

typedef struct CN1A11yEntry {
    long long id;
    long long parentId;
    GtkWidget* widget;
    int x, y;
    struct CN1A11yEntry* next;
} CN1A11yEntry;

typedef struct {
    long long nodeId;
    int actionHash;
    char* actionId;
    char* label;
} CN1A11yAction;

static CN1A11yEntry* cn1A11yEntries = 0;

static void cn1A11yFreeEntries(void) {
    CN1A11yEntry* entry = cn1A11yEntries;
    while (entry) {
        CN1A11yEntry* next = entry->next;
        free(entry);
        entry = next;
    }
    cn1A11yEntries = 0;
}

static CN1A11yEntry* cn1A11yFind(long long id) {
    CN1A11yEntry* entry;
    for (entry = cn1A11yEntries; entry; entry = entry->next) {
        if (entry->id == id) return entry;
    }
    return 0;
}

static AtkRole cn1A11yRole(const char* role) {
    if (!role) return ATK_ROLE_PANEL;
    if (!strcmp(role, "BUTTON") || !strcmp(role, "TOGGLE_BUTTON")) return ATK_ROLE_PUSH_BUTTON;
    if (!strcmp(role, "CHECKBOX")) return ATK_ROLE_CHECK_BOX;
    if (!strcmp(role, "RADIO_BUTTON")) return ATK_ROLE_RADIO_BUTTON;
    if (!strcmp(role, "SWITCH")) return ATK_ROLE_TOGGLE_BUTTON;
    if (!strcmp(role, "HEADING")) return ATK_ROLE_HEADING;
    if (!strcmp(role, "LINK")) return ATK_ROLE_LINK;
    if (!strcmp(role, "IMAGE")) return ATK_ROLE_IMAGE;
    if (!strcmp(role, "STATIC_TEXT")) return ATK_ROLE_LABEL;
    if (!strcmp(role, "TEXT_FIELD") || !strcmp(role, "SEARCH_FIELD")) return ATK_ROLE_ENTRY;
    if (!strcmp(role, "SLIDER")) return ATK_ROLE_SLIDER;
    if (!strcmp(role, "PROGRESS_BAR")) return ATK_ROLE_PROGRESS_BAR;
    if (!strcmp(role, "LIST")) return ATK_ROLE_LIST;
    if (!strcmp(role, "LIST_ITEM")) return ATK_ROLE_LIST_ITEM;
    if (!strcmp(role, "GRID")) return ATK_ROLE_TABLE;
    if (!strcmp(role, "ROW")) return ATK_ROLE_TABLE_ROW;
    if (!strcmp(role, "CELL")) return ATK_ROLE_TABLE_CELL;
    if (!strcmp(role, "COLUMN_HEADER")) return ATK_ROLE_COLUMN_HEADER;
    if (!strcmp(role, "ROW_HEADER")) return ATK_ROLE_ROW_HEADER;
    if (!strcmp(role, "TAB_LIST")) return ATK_ROLE_PAGE_TAB_LIST;
    if (!strcmp(role, "TAB")) return ATK_ROLE_PAGE_TAB;
    if (!strcmp(role, "DIALOG")) return ATK_ROLE_DIALOG;
    if (!strcmp(role, "ALERT")) return ATK_ROLE_ALERT;
    if (!strcmp(role, "MENU")) return ATK_ROLE_MENU;
    if (!strcmp(role, "MENU_ITEM")) return ATK_ROLE_MENU_ITEM;
    if (!strcmp(role, "TOOLBAR")) return ATK_ROLE_TOOL_BAR;
    if (!strcmp(role, "SCROLL_BAR")) return ATK_ROLE_SCROLL_BAR;
    if (!strcmp(role, "COMBO_BOX")) return ATK_ROLE_COMBO_BOX;
    if (!strcmp(role, "TREE")) return ATK_ROLE_TREE;
    if (!strcmp(role, "TREE_ITEM")) return ATK_ROLE_TREE_ITEM;
    if (!strcmp(role, "SEPARATOR")) return ATK_ROLE_SEPARATOR;
    return ATK_ROLE_PANEL;
}

static void cn1A11yBeginMain(void* ignored) {
    (void) ignored;
    cn1A11yFreeEntries();
    if (cn1TitleAccessibilityFixed) {
        GList* titleChildren = gtk_container_get_children(GTK_CONTAINER(cn1TitleAccessibilityFixed));
        for (GList* child = titleChildren; child; child = child->next) gtk_widget_destroy(GTK_WIDGET(child->data));
        g_list_free(titleChildren);
    }
    if (cn1AccessibilityFixed) {
        GList* children = gtk_container_get_children(GTK_CONTAINER(cn1AccessibilityFixed));
        GList* item;
        for (item = children; item; item = item->next) {
            gtk_widget_destroy(GTK_WIDGET(item->data));
        }
        g_list_free(children);
    }
}

/* One tree publication is queued on the calling thread and applied in a single
 * hop to the GTK thread by accessibilityEnd. Each node and action used to make
 * its own cn1LinuxRunOnMainAndWait, so publishing the gallery's tree was hundreds
 * of synchronous round trips between the event dispatch thread and the GTK loop,
 * each one waiting for the loop to come round. Begin, node, action and end are
 * always called in that order from the one thread that publishes the tree, and
 * only that thread touches this queue: accessibilityEnd hands the whole array to
 * the GTK thread as a batch and starts a fresh one, so the queue needs no lock. */
typedef struct {
    int action; /* 0 = node, 1 = action */
    void* data;
} CN1A11yOp;
static CN1A11yOp* cn1A11yOps = 0;
static int cn1A11yOpCount = 0;
static int cn1A11yOpCapacity = 0;

static void cn1A11yQueue(int action, void* data) {
    if (cn1A11yOpCount == cn1A11yOpCapacity) {
        int capacity = cn1A11yOpCapacity == 0 ? 256 : cn1A11yOpCapacity * 2;
        CN1A11yOp* grown = (CN1A11yOp*) realloc(cn1A11yOps, (size_t) capacity * sizeof(CN1A11yOp));
        if (grown == 0) {
            return;
        }
        cn1A11yOps = grown;
        cn1A11yOpCapacity = capacity;
    }
    cn1A11yOps[cn1A11yOpCount].action = action;
    cn1A11yOps[cn1A11yOpCount].data = data;
    cn1A11yOpCount++;
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_accessibilityBegin__(CODENAME_ONE_THREAD_STATE) {
    /* Nothing reaches GTK yet; see accessibilityEnd. A publication that never
     * reached its end leaves ops behind, and they are applied with this one. */
    (void) threadStateData;
}

typedef struct {
    long long id, parentId;
    char *role, *label, *description, *value;
    int x, y, width, height, flags;
} CN1A11yNodeCall;

static GtkWidget* cn1A11yWidget(const char* role, const char* label, const char* value, int flags) {
    GtkWidget* widget;
    if (role && (!strcmp(role, "BUTTON") || !strcmp(role, "TOGGLE_BUTTON") || !strcmp(role, "SWITCH"))) {
        widget = gtk_toggle_button_new_with_label(label ? label : "");
        gtk_toggle_button_set_active(GTK_TOGGLE_BUTTON(widget), (flags & 0x30) == 0x20);
        gtk_toggle_button_set_inconsistent(GTK_TOGGLE_BUTTON(widget), (flags & 0x30) == 0x30);
    } else if (role && (!strcmp(role, "CHECKBOX") || !strcmp(role, "RADIO_BUTTON"))) {
        widget = gtk_check_button_new_with_label(label ? label : "");
        gtk_toggle_button_set_active(GTK_TOGGLE_BUTTON(widget), (flags & 0x30) == 0x20);
        gtk_toggle_button_set_inconsistent(GTK_TOGGLE_BUTTON(widget), (flags & 0x30) == 0x30);
    } else if (role && (!strcmp(role, "TEXT_FIELD") || !strcmp(role, "SEARCH_FIELD"))) {
        widget = gtk_entry_new();
        if (value) gtk_entry_set_text(GTK_ENTRY(widget), value);
    } else if (role && (!strcmp(role, "SLIDER") || !strcmp(role, "PROGRESS_BAR"))) {
        widget = gtk_scale_new_with_range(GTK_ORIENTATION_HORIZONTAL, 0, 100, 1);
        if (value) gtk_range_set_value(GTK_RANGE(widget), atof(value));
    } else {
        widget = gtk_fixed_new();
    }
    return widget;
}

static void cn1A11yNodeMain(void* pointer) {
    CN1A11yNodeCall* call = (CN1A11yNodeCall*) pointer;
    CN1A11yEntry* parent = cn1A11yFind(call->parentId);
    GtkWidget* host = parent ? parent->widget : cn1AccessibilityFixed;
    gboolean titleRoot = cn1TitleAccessibilityFixed && call->y >= 0
            && call->y + call->height <= cn1TitleHeight
            && (!parent || !gtk_widget_is_ancestor(parent->widget, cn1TitleAccessibilityFixed));
    if (titleRoot) host = cn1TitleAccessibilityFixed;
    GtkWidget* widget = cn1A11yWidget(call->role, call->label, call->value, call->flags);
    AtkObject* accessible = gtk_widget_get_accessible(widget);
    atk_object_set_role(accessible, cn1A11yRole(call->role));
    if (call->label) atk_object_set_name(accessible, call->label);
    if (call->description) atk_object_set_description(accessible, call->description);
    gtk_widget_set_can_focus(widget, (call->flags & 1) != 0);
    gtk_widget_set_sensitive(widget, (call->flags & 4) != 0);
    gtk_widget_set_size_request(widget, call->width > 0 ? call->width : 1,
            call->height > 0 ? call->height : 1);
    if (host && GTK_IS_FIXED(host)) {
        int px = titleRoot ? call->x - cn1TitleX : parent ? call->x - parent->x : call->x;
        int py = titleRoot ? call->y - cn1TitleY : parent ? call->y - parent->y : call->y;
        gtk_fixed_put(GTK_FIXED(host), widget, px,
                host == cn1AccessibilityFixed ? py - cn1TitleHeight : py);
    } else if (host && GTK_IS_CONTAINER(host)) {
        gtk_container_add(GTK_CONTAINER(host), widget);
    }
    gtk_widget_show_all(widget);
    CN1A11yEntry* entry = (CN1A11yEntry*) calloc(1, sizeof(CN1A11yEntry));
    entry->id = call->id; entry->parentId = call->parentId; entry->widget = widget;
    entry->x = call->x; entry->y = call->y; entry->next = cn1A11yEntries; cn1A11yEntries = entry;
    free(call->role); free(call->label); free(call->description); free(call->value); free(call);
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_accessibilityNode___long_long_java_lang_String_java_lang_String_java_lang_String_java_lang_String_int_int_int_int_int(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG id, JAVA_LONG parentId, JAVA_OBJECT role, JAVA_OBJECT label,
        JAVA_OBJECT description, JAVA_OBJECT value, JAVA_INT x, JAVA_INT y, JAVA_INT width, JAVA_INT height,
        JAVA_INT flags) {
    extern const char* stringToUTF8(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT);
    CN1A11yNodeCall* call = (CN1A11yNodeCall*) calloc(1, sizeof(CN1A11yNodeCall));
    call->id = id; call->parentId = parentId; call->x = x; call->y = y;
    call->width = width; call->height = height; call->flags = flags;
    call->role = role == JAVA_NULL ? 0 : strdup(stringToUTF8(threadStateData, role));
    call->label = label == JAVA_NULL ? 0 : strdup(stringToUTF8(threadStateData, label));
    call->description = description == JAVA_NULL ? 0 : strdup(stringToUTF8(threadStateData, description));
    call->value = value == JAVA_NULL ? 0 : strdup(stringToUTF8(threadStateData, value));
    cn1A11yQueue(0, call);
}

static void cn1A11yActionActivated(GtkWidget* widget, gpointer pointer) {
    CN1A11yAction* action = (CN1A11yAction*) pointer;
    (void) widget;
    cn1LinuxPushEvent(CN1_EVENT_ACCESSIBILITY_ACTION, (int) action->nodeId, 0, action->actionHash);
}

static void cn1A11yActionFree(gpointer pointer, GClosure* closure) {
    CN1A11yAction* action = (CN1A11yAction*) pointer;
    (void) closure;
    free(action->actionId); free(action->label); free(action);
}

static void cn1A11yActionMain(void* pointer) {
    CN1A11yAction* action = (CN1A11yAction*) pointer;
    CN1A11yEntry* entry = cn1A11yFind(action->nodeId);
    if (!entry) { cn1A11yActionFree(action, 0); return; }
    if (!strcmp(action->actionId, "activate") || !strcmp(action->actionId, "focus")) {
        if (GTK_IS_BUTTON(entry->widget)) {
            g_signal_connect_data(entry->widget, "clicked", G_CALLBACK(cn1A11yActionActivated), action,
                    cn1A11yActionFree, 0);
            return;
        }
    } else {
        GtkWidget* custom = gtk_button_new_with_label(action->label ? action->label : action->actionId);
        AtkObject* accessible = gtk_widget_get_accessible(custom);
        atk_object_set_name(accessible, action->label ? action->label : action->actionId);
        atk_object_set_description(accessible, "Custom accessibility action");
        gtk_widget_set_size_request(custom, entry->widget ? gtk_widget_get_allocated_width(entry->widget) : 1,
                entry->widget ? gtk_widget_get_allocated_height(entry->widget) : 1);
        gboolean inTitle = cn1TitleAccessibilityFixed && entry->widget
                && gtk_widget_is_ancestor(entry->widget, cn1TitleAccessibilityFixed);
        GtkWidget* actionHost = inTitle ? cn1TitleAccessibilityFixed : cn1AccessibilityFixed;
        gtk_fixed_put(GTK_FIXED(actionHost), custom,
                entry->x - (inTitle ? cn1TitleX : 0),
                entry->y - (inTitle ? cn1TitleY : cn1TitleHeight));
        gtk_widget_show(custom);
        g_signal_connect_data(custom, "clicked", G_CALLBACK(cn1A11yActionActivated), action,
                cn1A11yActionFree, 0);
        return;
    }
    cn1A11yActionFree(action, 0);
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_accessibilityAction___long_java_lang_String_int_java_lang_String(
        CODENAME_ONE_THREAD_STATE, JAVA_LONG nodeId, JAVA_OBJECT actionId, JAVA_INT actionHash, JAVA_OBJECT label) {
    extern const char* stringToUTF8(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT);
    CN1A11yAction* action = (CN1A11yAction*) calloc(1, sizeof(CN1A11yAction));
    action->nodeId = nodeId; action->actionHash = actionHash;
    action->actionId = actionId == JAVA_NULL ? strdup("") : strdup(stringToUTF8(threadStateData, actionId));
    action->label = label == JAVA_NULL ? 0 : strdup(stringToUTF8(threadStateData, label));
    cn1A11yQueue(1, action);
}

/* Takes a window and everything under it out of pointer delivery.
 *
 * The mirror is made of real GTK widgets -- entries, toggle buttons, scales -- laid
 * exactly over the Codename One components they describe, and each of them owns
 * GdkWindows that take pointer input. gtk_overlay_set_overlay_pass_through only
 * covers the overlay child's own window: GDK says in so many words that a
 * pass-through window "can still have a subwindow without pass through". So a
 * click on a text field landed on the invisible GtkEntry above it, which took the
 * GTK focus, and everything typed afterwards went into that entry instead of the
 * application. An assistive technology drives these widgets through ATK actions,
 * never through the pointer, so nothing is lost by letting the pointer through. */
static void cn1A11yPassPointerThrough(GdkWindow* window) {
    GList* item;
    if (window == 0) {
        return;
    }
    gdk_window_set_pass_through(window, TRUE);
    for (item = gdk_window_peek_children(window); item; item = item->next) {
        cn1A11yPassPointerThrough((GdkWindow*) item->data);
    }
}

static void cn1A11yEndMain(void* pointer) {
    (void) pointer;
    if (cn1AccessibilityFixed) {
        gtk_widget_show_all(cn1AccessibilityFixed);
        if (gtk_widget_get_realized(cn1AccessibilityFixed)) {
            /* A GtkFixed has no window of its own: this is the child window the
             * overlay made for it, and the mirror's windows are all below it. */
            GdkWindow* mirror = gtk_widget_get_window(cn1AccessibilityFixed);
            /* Never the window the drawing area lives in: passing THAT through
             * would take the pointer away from the whole application. */
            if (mirror != 0 && mirror != gtk_widget_get_window(cn1Overlay)
                    && mirror != gtk_widget_get_window(cn1DrawingArea)
                    && mirror != gtk_widget_get_window(cn1Window)) {
                cn1A11yPassPointerThrough(mirror);
            }
        }
    }
}

/* A complete publication, handed from the publishing thread to the GTK thread. */
typedef struct {
    CN1A11yOp* ops;
    int count;
} CN1A11yBatch;

/* The newest publication not yet applied, and whether an idle is already queued
 * to apply it. Guarded by cn1A11yPendingLock: the publishing thread stores, the
 * GTK thread takes. */
static GMutex cn1A11yPendingLock;
static CN1A11yBatch* cn1A11yPending = 0;
static int cn1A11yApplyQueued = 0;

static void cn1A11yFreeBatch(CN1A11yBatch* batch) {
    int i;
    if (batch == 0) {
        return;
    }
    for (i = 0; i < batch->count; i++) {
        if (batch->ops[i].action) {
            cn1A11yActionFree(batch->ops[i].data, 0);
        } else {
            CN1A11yNodeCall* call = (CN1A11yNodeCall*) batch->ops[i].data;
            free(call->role); free(call->label); free(call->description); free(call->value); free(call);
        }
    }
    free(batch->ops);
    free(batch);
}

static gboolean cn1A11yApplyIdle(gpointer ignored) {
    int i;
    CN1A11yBatch* batch;
    (void) ignored;
    g_mutex_lock(&cn1A11yPendingLock); // cn1-blocking: cn1A11yPendingLock guards a short critical section (4 lines) that never waits, enters Java or takes another lock
    batch = cn1A11yPending;
    cn1A11yPending = 0;
    cn1A11yApplyQueued = 0;
    g_mutex_unlock(&cn1A11yPendingLock);
    if (batch == 0) {
        return G_SOURCE_REMOVE;
    }
    cn1A11yBeginMain(0);
    for (i = 0; i < batch->count; i++) {
        if (batch->ops[i].action) {
            cn1A11yActionMain(batch->ops[i].data);
        } else {
            cn1A11yNodeMain(batch->ops[i].data);
        }
    }
    /* The node and action payloads now belong to the widgets and signal
     * closures they were applied to; only the array is ours. */
    free(batch->ops);
    free(batch);
    cn1A11yEndMain(0);
    return G_SOURCE_REMOVE;
}

/* Applied on the GTK thread LATER, at low priority, instead of while this thread
 * waits. Building the tree creates a real GTK widget per node -- toggle buttons,
 * entries, scales -- which on the first form of the transpiled Flutter gallery
 * was about 5% of the launch's CPU, all of it before the first frame, with the
 * event dispatch thread blocked until it finished. Nothing reads the tree back
 * synchronously, and assistive technology cannot tell a tree built a few
 * milliseconds after the frame from one built before it.
 *
 * Every publication replaces the whole tree (cn1A11yBeginMain destroys what the
 * previous one built), so a publication that is still waiting when a newer one
 * arrives is simply superseded and freed: a burst of form changes costs one
 * rebuild, not one per change. */
JAVA_VOID com_codename1_impl_linux_LinuxNative_accessibilityEnd___int(CODENAME_ONE_THREAD_STATE, JAVA_INT changeType) {
    CN1A11yBatch* batch;
    CN1A11yBatch* superseded;
    int queue;
    (void) changeType;
    (void) threadStateData;
    batch = (CN1A11yBatch*) calloc(1, sizeof(CN1A11yBatch));
    if (batch == 0) {
        return;
    }
    batch->ops = cn1A11yOps;
    batch->count = cn1A11yOpCount;
    cn1A11yOps = 0;
    cn1A11yOpCount = 0;
    cn1A11yOpCapacity = 0;
    g_mutex_lock(&cn1A11yPendingLock); // cn1-blocking: cn1A11yPendingLock guards a short critical section (5 lines) that never waits, enters Java or takes another lock
    superseded = cn1A11yPending;
    cn1A11yPending = batch;
    queue = !cn1A11yApplyQueued;
    cn1A11yApplyQueued = 1;
    g_mutex_unlock(&cn1A11yPendingLock);
    cn1A11yFreeBatch(superseded);
    if (queue) {
        gdk_threads_add_idle_full(G_PRIORITY_LOW, cn1A11yApplyIdle, 0, 0);
    }
}

/* ---------------------------------------------------------------- exit handshake
 *
 * System.exit reaches C exit() on whichever thread called it, usually the EDT, and exit()
 * runs the atexit handlers and then every shared library's destructors while the pump may
 * still be inside an X call. libX11 frees its global lock in a destructor, so a pump in
 * XSetErrorHandler (reached from GDK's event source) locked freed memory: a SIGSEGV after
 * the application had finished, in two runs of three of a game that called System.exit
 * from its frame callback.
 *
 * The pump is the only thread that calls into GTK or X; every other thread marshals through
 * gdk_threads_add_idle, which touches only GLib's main context. So the exit handler waits
 * for the pump to be outside GTK and keeps it out. The pump counts as inside from gtk_init
 * on, except across its poll: dispatch, and drainInput's Java between two pumps (which can
 * reach cn1LinuxRunOnMainAndWait's direct call), are both covered. It announces entry and
 * then reads the exit flag; the handler raises the flag and then reads the announcement.
 * Both are sequentially consistent, so one of the two always sees the other. The wait is bounded,
 * because a GTK callback that runs a nested main loop (a modal dialog) never leaves; past
 * the bound exit goes ahead as it did before. An exit on the pump thread, from a callback,
 * waits for nothing. */
/* The pump has seen the exit: it never enters GTK again and waits, parked, for the process
 * to end. The flag never drops, so the loop does not end either. */
static void cn1PumpParkForExit(void) {
    atomic_store(&cn1PumpInGtk, 0);
    CN1_YIELD_THREAD_IF_ATTACHED(cn1PumpTs);
    while (atomic_load(&cn1PumpExiting)) {
        pause();
    }
    CN1_RESUME_THREAD_IF_ATTACHED(cn1PumpTs);
}

static void cn1PumpEnterGtk(void) {
    atomic_store(&cn1PumpInGtk, 1);
    if (atomic_load(&cn1PumpExiting)) {
        cn1PumpParkForExit();
    }
}

static void cn1PumpExitHandler(void) {
    int waitedMs = 0;
    atomic_store(&cn1PumpExiting, 1);
    if (pthread_equal(pthread_self(), cn1GtkThread)) {
        return;
    }
    CN1_YIELD_THREAD_IF_ATTACHED(cn1ExitTs);
    while (atomic_load(&cn1PumpInGtk) && waitedMs < 1000) {
        struct timespec oneMs = {0, 1000000L};
        nanosleep(&oneMs, 0);
        waitedMs++;
    }
    CN1_RESUME_THREAD_IF_ATTACHED(cn1ExitTs);
}

JAVA_BOOLEAN com_codename1_impl_linux_LinuxNative_pumpMessages___R_boolean(CODENAME_ONE_THREAD_STATE) {
    /* Dispatch one main-context iteration, then return to Java's drainInput().
     * Draining GTK first and then blocking again strands the input just queued
     * by those callbacks until an unrelated event arrives. A continuously ready
     * source can also keep that drain loop from returning at all. */
    if (!cn1WindowOpen) {
        return JAVA_FALSE;
    }
    /* Registered on the pump's first pass, not at gtk_init: atexit and __cxa_atexit
     * handlers run latest registered first, so registering after init puts this one ahead
     * of every handler GTK and the modules it loads at init registered. A module loaded
     * later (an input method on first focus) still runs ahead of it; the library
     * destructors, libX11's among them, always run after all of them. Only this thread
     * calls pumpMessages, so the flag needs no synchronisation. */
    static int cn1PumpExitRegistered;
    if (!cn1PumpExitRegistered) {
        cn1PumpExitRegistered = 1;
        atexit(cn1PumpExitHandler);
    }
    /* Block for the next event so we are not a busy loop -- with this thread PARKED for
     * the wait and only the wait, as the Windows pump parks across GetMessage.
     *
     * This thread is the process's main thread, and the clean target registers main
     * as a managed thread (it runs Java until exit), so the collector waits for it to
     * reach a safepoint every cycle. g_main_context_iteration(NULL, TRUE) waits AND
     * dispatches in one call, and a thread blocked in its poll reaches no safepoint:
     * every collection waited the full safepoint bound (250ms) and then force-stopped
     * it, which is what made objectAllocation 3.5x slower in the Linux hello and
     * gallery apps. Parking across the whole call is not an answer either, because
     * the dispatch runs GTK callbacks that enter Java on this thread.
     *
     * So the iteration is spelled out -- prepare, query, poll, check, dispatch, which
     * is what g_main_context_iteration does internally -- and only the poll is
     * bracketed. Dispatch runs with the thread active again. */
    {
        GMainContext* ctx = g_main_context_default();
        /* Inside GTK everywhere but the poll; this is where an exit raised while the pump
         * was dispatching or draining stops it. See cn1PumpExitHandler. */
        cn1PumpEnterGtk();
        if (!g_main_context_acquire(ctx)) {
            /* Another thread owns the context; nothing of ours to dispatch. */
            g_usleep(1000);
            return cn1WindowOpen ? JAVA_TRUE : JAVA_FALSE;
        }
        gint maxPriority = 0;
        g_main_context_prepare(ctx, &maxPriority);
        GPollFD stackFds[16];
        GPollFD* fds = stackFds;
        gint capacity = 16;
        gint timeout = -1;
        gint count = g_main_context_query(ctx, maxPriority, &timeout, fds, capacity);
        if (count > capacity) {
            capacity = count;
            fds = g_new(GPollFD, capacity);
            count = g_main_context_query(ctx, maxPriority, &timeout, fds, capacity);
        }
        GPollFunc poll = g_main_context_get_poll_func(ctx);
        /* The poll only waits on the descriptors: an exit need not wait for it. */
        atomic_store(&cn1PumpInGtk, 0);
        CN1_YIELD_THREAD;
        poll(fds, (guint) count, timeout);
        CN1_RESUME_THREAD;
        cn1PumpEnterGtk();
        if (g_main_context_check(ctx, maxPriority, fds, count)) {
            g_main_context_dispatch(ctx);
        }
        if (fds != stackFds) {
            g_free(fds);
        }
        g_main_context_release(ctx);
    }
    return cn1WindowOpen ? JAVA_TRUE : JAVA_FALSE;
}

/* ----------------------------------------------------- offscreen / headless */

JAVA_VOID com_codename1_impl_linux_LinuxNative_enableHeadlessScreenshot___java_lang_String_int_int(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT path, JAVA_INT width, JAVA_INT height) {
    extern const char* stringToUTF8(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT);
    const char* p = path == JAVA_NULL ? 0 : stringToUTF8(threadStateData, path);
    cn1Headless = 1;
    if (width > 0) cn1DisplayWidth = width;
    if (height > 0) cn1DisplayHeight = height;
    if (p) {
        strncpy(cn1HeadlessPath, p, sizeof(cn1HeadlessPath) - 1);
        cn1HeadlessPath[sizeof(cn1HeadlessPath) - 1] = 0;
    }
}

JAVA_OBJECT com_codename1_impl_linux_LinuxNative_captureWindowToPngBytes___R_byte_1ARRAY(CODENAME_ONE_THREAD_STATE) {
    unsigned char* data = 0;
    int len = 0;
    JAVA_OBJECT arr;
    if (!cn1WindowG.surface || !cn1LinuxSurfaceToPng(cn1WindowG.surface, &data, &len)) {
        return JAVA_NULL;
    }
    arr = cn1LinuxNewByteArray(threadStateData, data, len);
    free(data);
    return arr;
}

/* ------------------------------------------------------------- colour scheme */

/* The desktop's colour scheme: 1 dark, 0 light, -1 unknown.
 *
 * Asked of the DESKTOP's setting, not of GTK's. The obvious-looking
 * gtk-application-prefer-dark-theme is the wrong source: it expresses whether the
 * application is ASKING for a dark GTK theme, and stays false unless the application sets
 * it -- so reading it reported light on a GNOME desktop in dark mode, and every $Dark
 * entry in the Adwaita theme stayed unreachable.
 *
 * org.gnome.desktop.interface color-scheme is what the user's toggle actually writes, and
 * what the XDG appearance portal reports to sandboxed apps. Queried through GSettings
 * rather than over D-Bus so there is no round trip and no portal dependency.
 *
 * The schema is looked up before it is opened. g_settings_new ABORTS the process when the
 * schema is not installed, which is a real configuration on a minimal container or a
 * non-GNOME desktop, and a theme query has no business killing the application.
 *
 * -1 is a real answer, not an error smuggled into the return: a session with no such
 * schema has no preference to report, and calling that "light" would be a guess presented
 * as a fact. The Java side maps it to null.
 *
 * The signature is ParparVM's and is checked by nothing at build time -- a wrong name
 * compiles, links, and leaves the Java method looking unused to the dead-code pass,
 * which then removes it. scripts/check-native-signatures.sh is what catches that.
 */
static gint cn1DesktopColorScheme = -1;

static void cn1ReadDesktopColorScheme(GSettings* settings) {
    gchar* scheme = g_settings_get_string(settings, "color-scheme");
    g_atomic_int_set(&cn1DesktopColorScheme, scheme ? (strcmp(scheme, "prefer-dark") == 0 ? 1 : 0) : -1);
    g_free(scheme);
}

static void cn1DesktopColorSchemeChanged(GSettings* settings, gchar* key, gpointer data) {
    (void)key; (void)data;
    cn1ReadDesktopColorScheme(settings);
    cn1LinuxPushEvent(CN1_EVENT_THEME_SETTINGS_CHANGED, 0, 0, 0);
}

static void cn1ObserveDesktopColorScheme(void* unused) {
    (void)unused;
    GSettingsSchemaSource* source = g_settings_schema_source_get_default();
    if (!source) return;
    GSettingsSchema* schema = g_settings_schema_source_lookup(source,
            "org.gnome.desktop.interface", TRUE);
    if (!schema) return;
    /* Older GNOME schemas do not contain color-scheme. Never read a missing key. */
    if (g_settings_schema_has_key(schema, "color-scheme")) {
        /* Retained for the process lifetime so change notifications stay connected.
           Constructed on the GTK context independently of palette/font snapshots. */
        GSettings* settings = g_settings_new_full(schema, NULL, NULL);
        g_signal_connect(settings, "changed::color-scheme", G_CALLBACK(cn1DesktopColorSchemeChanged), NULL);
        /* Reading after connecting enables GSettings change delivery for this key. */
        cn1ReadDesktopColorScheme(settings);
    }
    g_settings_schema_unref(schema);
}

JAVA_INT com_codename1_impl_linux_LinuxNative_systemColorScheme___R_int(CODENAME_ONE_THREAD_STATE) {
    static gsize initialized;
    if (g_once_init_enter(&initialized)) {
        cn1LinuxRunOnMainAndWait(cn1ObserveDesktopColorScheme, NULL);
        g_once_init_leave(&initialized, 1);
    }
    /* Style resolution queries this frequently. Only observer installation needs
       a GTK thread round trip; notifications publish later values atomically. */
    return g_atomic_int_get(&cn1DesktopColorScheme);
}

/* Settings and GTK style contexts must only be read on the GTK main thread. */
static void cn1ThemeSettingsNotify(GObject* object, GParamSpec* property, gpointer data) {
    (void)object; (void)property; (void)data;
    cn1LinuxPushEvent(CN1_EVENT_THEME_SETTINGS_CHANGED, 0, 0, 0);
}

static void cn1ReadThemeSettings(void* out) {
    GString* result = (GString*)out;
    GtkSettings* settings = gtk_settings_get_default();
    if (!settings || !cn1Window) return;
    static GtkSettings* observed;
    if (observed != settings) {
        if (observed) {
            g_signal_handlers_disconnect_by_func(observed, G_CALLBACK(cn1ThemeSettingsNotify), NULL);
            g_object_unref(observed);
        }
        observed = (GtkSettings*)g_object_ref(settings);
        g_signal_connect(settings, "notify::gtk-font-name", G_CALLBACK(cn1ThemeSettingsNotify), NULL);
        g_signal_connect(settings, "notify::gtk-xft-dpi", G_CALLBACK(cn1ThemeSettingsNotify), NULL);
        g_signal_connect(settings, "notify::gtk-theme-name", G_CALLBACK(cn1ThemeSettingsNotify), NULL);
        g_signal_connect(settings, "notify::gtk-application-prefer-dark-theme", G_CALLBACK(cn1ThemeSettingsNotify), NULL);
    }
    gchar* fontName = NULL;
    g_object_get(settings, "gtk-font-name", &fontName, NULL);
    if (fontName) {
        PangoFontDescription* font = pango_font_description_from_string(fontName);
        const char* family = pango_font_description_get_family(font);
        double size = (double)pango_font_description_get_size(font) / PANGO_SCALE;
        if (!pango_font_description_get_size_is_absolute(font)) {
            double dpi = gdk_screen_get_resolution(gtk_widget_get_screen(cn1Window));
            size *= (dpi > 0 ? dpi : 96) / 72.0;
        }
        if (family && size > 0) g_string_append_printf(result, "fontFamily=%s\nfontSize=%g\n", family, size);
        pango_font_description_free(font);
        g_free(fontName);
    }
    GtkStyleContext* context = gtk_widget_get_style_context(cn1Window);
    const char* tokens[] = {"accent-color", "accent-fg-color", "selection-color", "window-bg-color",
        "text-color", "view-bg-color", "text-secondary-color", "separator-color"};
    const char* names[] = {"theme_selected_bg_color", "theme_selected_fg_color", "theme_selected_bg_color",
        "theme_bg_color", "theme_fg_color", "theme_base_color", "insensitive_fg_color", "borders"};
    /* GTK exposes the active palette only. Supply it to the corresponding appearance,
       never overwrite the other appearance with an invented light/dark variant. */
    GdkRGBA bg;
    gboolean dark = gtk_style_context_lookup_color(context, "theme_bg_color", &bg)
            && (bg.red + bg.green + bg.blue) < 1.5;
    for (unsigned i = 0; i < sizeof(tokens) / sizeof(tokens[0]); ++i) {
        GdkRGBA color;
        if (gtk_style_context_lookup_color(context, names[i], &color) && color.alpha >= 0.999) {
            g_string_append_printf(result, "%s%s=%02x%02x%02x\n", tokens[i], dark ? "-dark" : "",
                (unsigned)(color.red * 255 + 0.5), (unsigned)(color.green * 255 + 0.5),
                (unsigned)(color.blue * 255 + 0.5));
        }
    }
}

JAVA_OBJECT com_codename1_impl_linux_LinuxNative_nativeThemeSettings___R_java_lang_String(CODENAME_ONE_THREAD_STATE) {
    GString* buffer = g_string_new(NULL);
    cn1LinuxRunOnMainAndWait(cn1ReadThemeSettings, buffer);
    JAVA_OBJECT result = newStringFromCString(threadStateData, buffer->str);
    g_string_free(buffer, TRUE);
    return result;
}
