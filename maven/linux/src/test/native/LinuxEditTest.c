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
/* How a native edit ended, on real GTK widgets: Enter is the field's done event,
 * Tab moves on, and losing the focus is neither. Java ABI hooks are stubbed. */
#include <gtk/gtk.h>
#include <stdint.h>
#include <string.h>
#define CN1_LINUX_GFX_H
#define CN1_MAIN_WINDOW_SLOT (-1)
#define CODENAME_ONE_THREAD_STATE void* threadStateData
typedef void* JAVA_OBJECT;
typedef int JAVA_INT;
typedef int JAVA_BOOLEAN;
typedef intptr_t JAVA_LONG;
#define JAVA_VOID void
#define JAVA_NULL NULL
#define JAVA_TRUE 1
#define JAVA_FALSE 0
typedef struct { PangoFontDescription* desc; } CN1Font;
static GtkWidget *testWindow, *testFixed;
GtkWidget* cn1LinuxWindowWidget(void) { return testWindow; }
GtkWidget* cn1LinuxDesktopWidget(int slot) { (void) slot; return testWindow; }
GtkWidget* cn1LinuxFixed(void) { return testFixed; }
void cn1LinuxRunOnMainAndWait(void (*fn)(void*), void* argument) { fn(argument); }
void cn1LinuxOverlayAdd(int slot, GtkWidget* w, int x, int y, int width, int height) {
    gtk_widget_set_size_request(w, width, height);
    gtk_fixed_put(GTK_FIXED(testFixed), w, x, y);
    gtk_widget_show_all(w);
}
void cn1LinuxOverlayRemove(int slot, GtkWidget* w) { gtk_container_remove(GTK_CONTAINER(testFixed), w); }
const char* stringToUTF8(void* state, JAVA_OBJECT text) { return text; }
JAVA_OBJECT newStringFromUtf8Len(void* state, const char* text, int length) { return g_strndup(text, length); }
#include "../../../../../Ports/LinuxPort/nativeSources/cn1_linux_edit.c"
#define OPEN com_codename1_impl_linux_LinuxNative_editStringAt___int_int_int_int_java_lang_String_boolean_int_long_int_int_int_int_R_long
#define DONE com_codename1_impl_linux_LinuxNative_editIsDone___long_R_boolean
#define ENTERED com_codename1_impl_linux_LinuxNative_editEntered___long_R_boolean
#define TABBED com_codename1_impl_linux_LinuxNative_editTabbed___long_R_int
#define TEXT com_codename1_impl_linux_LinuxNative_editGetText___long_R_java_lang_String
#define CLOSE com_codename1_impl_linux_LinuxNative_editClose___long
static void settle(void) { while (gtk_events_pending()) { gtk_main_iteration(); } }
static JAVA_LONG begin(int singleLine) {
    JAVA_LONG peer = OPEN(NULL, 0, 0, 200, 40, (JAVA_OBJECT) "", singleLine, 0, 0, -1, -1, 0, -1);
    settle();
    g_assert_true(peer != 0 && !DONE(NULL, peer) && !ENTERED(NULL, peer));
    return peer;
}
static void press(JAVA_LONG peer, guint value) {
    GtkWidget* target = ((CN1Edit*) peer)->container;
    GdkEvent* event = gdk_event_new(GDK_KEY_PRESS);
    GdkKeymapKey* keys = NULL;
    gint count = 0;
    event->key.window = g_object_ref(gtk_widget_get_window(target));
    event->key.keyval = value;
    event->key.send_event = TRUE;
    if (gdk_keymap_get_entries_for_keyval(gdk_keymap_get_for_display(gdk_display_get_default()), value, &keys, &count)) {
        event->key.hardware_keycode = keys[0].keycode;
        g_free(keys);
    }
    gdk_event_set_device(event, gdk_seat_get_keyboard(gdk_display_get_default_seat(gdk_display_get_default())));
    gtk_widget_event(target, event);
    gdk_event_free(event);
    settle();
}
static void leave(JAVA_LONG peer) {
    GtkWidget* target = ((CN1Edit*) peer)->container;
    GdkEvent* event = gdk_event_new(GDK_FOCUS_CHANGE);
    event->focus_change.window = g_object_ref(gtk_widget_get_window(target));
    event->focus_change.in = FALSE;
    gtk_widget_event(target, event);
    gdk_event_free(event);
}
int main(int argc, char** argv) {
    JAVA_LONG peer;
    char* text;
    gtk_init(&argc, &argv);
    testWindow = gtk_window_new(GTK_WINDOW_TOPLEVEL);
    testFixed = gtk_fixed_new();
    gtk_container_add(GTK_CONTAINER(testWindow), testFixed);
    gtk_widget_show_all(testWindow);
    settle();

    /* Enter: done, entered, and the text typed up to it. */
    peer = begin(1);
    gtk_entry_set_text(GTK_ENTRY(((CN1Edit*) peer)->entry), "typed");
    press(peer, GDK_KEY_Return);
    g_assert_true(DONE(NULL, peer) && ENTERED(NULL, peer) && !TABBED(NULL, peer));
    text = TEXT(NULL, peer);
    g_assert_cmpstr(text, ==, "typed");
    g_free(text);
    CLOSE(NULL, peer);

    /* The keypad's Enter is the same key to the user. */
    peer = begin(1);
    press(peer, GDK_KEY_KP_Enter);
    g_assert_true(DONE(NULL, peer) && ENTERED(NULL, peer));
    CLOSE(NULL, peer);

    /* Losing the focus ends the edit and is not Enter, nor is an Enter after it. */
    peer = begin(1);
    leave(peer);
    g_assert_true(DONE(NULL, peer) && !ENTERED(NULL, peer));
    press(peer, GDK_KEY_Return);
    g_assert_true(!ENTERED(NULL, peer));
    CLOSE(NULL, peer);

    peer = begin(1);
    press(peer, GDK_KEY_Tab);
    g_assert_true(DONE(NULL, peer) && !ENTERED(NULL, peer) && TABBED(NULL, peer) == 1);
    CLOSE(NULL, peer);

    /* In a text of several lines Enter is a line break. */
    peer = begin(0);
    press(peer, GDK_KEY_Return);
    g_assert_true(!DONE(NULL, peer) && !ENTERED(NULL, peer));
    CLOSE(NULL, peer);
    g_print("LinuxEditTest passed\n");
    return 0;
}
