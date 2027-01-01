/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Codename One in the LICENSE file that accompanied this code.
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

/* Local GTK test: the production cn1OnKey releases a key with the code its press was
 * delivered with. Each event is the one GDK builds for that key under those modifiers,
 * translated through the X server's real keymap; the queue is recorded instead of read
 * by the EDT. Needs a display (xvfb-run); no window is shown. */
#include "cn1_linux_window.c"
#include <stdio.h>

GtkWidget* cn1LinuxDesktopFixed(int slot) { (void) slot; return NULL; }
gboolean cn1LinuxTextInputFilter(int slot, GdkEventKey* event) { (void) slot; (void) event; return FALSE; }

static int pressedLog[16], releasedLog[16], pressedCount, releasedCount;
void cn1LinuxPushWindowEvent(int windowId, int type, int x, int y, int keyCode) {
    (void) windowId; (void) x; (void) y;
    if (type == CN1_EVENT_KEY_PRESSED) {
        pressedLog[pressedCount++] = keyCode;
    } else if (type == CN1_EVENT_KEY_RELEASED) {
        releasedLog[releasedCount++] = keyCode;
    }
}
void cn1LinuxPushEvent(int type, int x, int y, int keyCode) {
    cn1LinuxPushWindowEvent(0, type, x, y, keyCode);
}

/* The key event GDK builds for the key that types `base`, under `state`. */
static void key(GdkEventType type, guint base, GdkModifierType state) {
    GdkKeymap* keymap = gdk_keymap_get_for_display(gdk_display_get_default());
    GdkKeymapKey* keys = NULL;
    gint n = 0;
    if (!gdk_keymap_get_entries_for_keyval(keymap, base, &keys, &n) || n == 0) {
        fprintf(stderr, "no key types %u\n", base);
        exit(2);
    }
    GdkEventKey e;
    memset(&e, 0, sizeof(e));
    e.type = type;
    e.window = gtk_widget_get_window(cn1Window);
    e.state = state;
    e.hardware_keycode = (guint16) keys[0].keycode;
    e.group = (guint8) keys[0].group;
    g_free(keys);
    if (!gdk_keymap_translate_keyboard_state(keymap, e.hardware_keycode, state, e.group,
            &e.keyval, NULL, NULL, NULL)) {
        fprintf(stderr, "keymap cannot translate %u\n", base);
        exit(2);
    }
    cn1OnKey(cn1Window, &e, NULL);
}

static int expect(const char* what, const int* log, int count, const int* want, int wanted) {
    int ok = count == wanted;
    for (int i = 0; ok && i < count; i++) {
        ok = log[i] == want[i];
    }
    printf("%s %s:", ok ? "ok  " : "FAIL", what);
    for (int i = 0; i < count; i++) {
        printf(" %d", log[i]);
    }
    printf("\n");
    return ok;
}

int main(int argc, char** argv) {
    gtk_init(&argc, &argv);
    cn1GtkThread = pthread_self();
    cn1Window = gtk_window_new(GTK_WINDOW_TOPLEVEL);
    gtk_widget_realize(cn1Window);
    /* Shift down, T down, Shift up, T up -- a capital typed fast. The release
     * carries no Shift, so GDK reports it as the key's unshifted keyval. */
    key(GDK_KEY_PRESS, GDK_KEY_t, GDK_SHIFT_MASK);
    key(GDK_KEY_RELEASE, GDK_KEY_t, 0);
    /* a plain letter, as ever */
    key(GDK_KEY_PRESS, GDK_KEY_o, 0);
    key(GDK_KEY_RELEASE, GDK_KEY_o, 0);
    /* a release whose press this window never saw keeps its own character */
    key(GDK_KEY_RELEASE, GDK_KEY_x, 0);
    /* and a key is not released twice with its old code */
    key(GDK_KEY_PRESS, GDK_KEY_t, GDK_SHIFT_MASK);
    key(GDK_KEY_RELEASE, GDK_KEY_t, GDK_SHIFT_MASK);
    key(GDK_KEY_RELEASE, GDK_KEY_t, 0);
    const int pressed[] = {'T', 'o', 'T'};
    const int released[] = {'T', 'o', 'x', 'T', 't'};
    int ok = expect("pressed", pressedLog, pressedCount, pressed, 3);
    ok = expect("released", releasedLog, releasedCount, released, 5) && ok;
    return ok ? 0 : 1;
}
