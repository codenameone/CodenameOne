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
 * The application tray icon (com.codename1.desktop.SystemTray) through GtkStatusIcon.
 *
 * GtkStatusIcon is deprecated in GTK 3 and needs an XEmbed system tray, which KDE (through
 * its proxy), Xfce, MATE and Cinnamon provide and stock GNOME and pure Wayland sessions do
 * not; there the icon simply does not appear. It is what the GTK the port already links
 * offers -- a StatusNotifierItem would need a D-Bus menu implementation of its own.
 *
 * Every GTK call runs on the GTK main thread (cn1LinuxRunOnMainAndWait); events go
 * through the ordinary queue and fire on the EDT. The embedded target compiles no GTK and
 * gets the stub at the end of this file.
 */

#include "cn1_linux_gfx.h"
#include <stdlib.h>
#include <string.h>

#ifndef CN1_LINUX_EMBEDDED

typedef struct CN1TrayReq {
    int remove;
    int width;
    int height;
    guchar* rgba;   /* owned, width * height * 4 */
    char* tooltip;  /* owned UTF-8, may be NULL */
    char* labels;   /* owned UTF-8, '\n' separated, may be NULL */
} CN1TrayReq;

/* GTK main thread only. */
static GtkStatusIcon* g_trayIcon = NULL;
static GtkWidget* g_trayMenu = NULL;

static void trayActivate(GtkStatusIcon* icon, gpointer data) {
    (void) icon;
    (void) data;
    cn1LinuxPushEvent(CN1_EVENT_TRAY_CLICK, 0, 0, 0);
}

static void trayItemActivate(GtkMenuItem* item, gpointer data) {
    (void) item;
    cn1LinuxPushEvent(CN1_EVENT_TRAY_MENU, 0, 0, GPOINTER_TO_INT(data));
}

static void trayPopup(GtkStatusIcon* icon, guint button, guint time, gpointer data) {
    (void) data;
    if (g_trayMenu == NULL) {
        return;
    }
G_GNUC_BEGIN_IGNORE_DEPRECATIONS
    gtk_menu_popup(GTK_MENU(g_trayMenu), NULL, NULL, gtk_status_icon_position_menu, icon, button, time);
G_GNUC_END_IGNORE_DEPRECATIONS
}

static void freePixels(guchar* pixels, gpointer data) {
    (void) data;
    free(pixels);
}

static void traySetOnMain(void* arg) {
    CN1TrayReq* req = (CN1TrayReq*) arg;
    if (g_trayMenu != NULL) {
        gtk_widget_destroy(g_trayMenu);
        g_trayMenu = NULL;
    }
G_GNUC_BEGIN_IGNORE_DEPRECATIONS
    if (req->remove) {
        if (g_trayIcon != NULL) {
            gtk_status_icon_set_visible(g_trayIcon, FALSE);
            g_object_unref(g_trayIcon);
            g_trayIcon = NULL;
        }
        return;
    }
    if (g_trayIcon == NULL) {
        g_trayIcon = gtk_status_icon_new();
        g_signal_connect(g_trayIcon, "activate", G_CALLBACK(trayActivate), NULL);
        g_signal_connect(g_trayIcon, "popup-menu", G_CALLBACK(trayPopup), NULL);
    }
    {
        /* The pixbuf takes the pixel buffer and frees it with freePixels. */
        GdkPixbuf* pb = gdk_pixbuf_new_from_data(req->rgba, GDK_COLORSPACE_RGB, TRUE, 8,
                req->width, req->height, req->width * 4, freePixels, NULL);
        req->rgba = NULL;
        gtk_status_icon_set_from_pixbuf(g_trayIcon, pb);
        g_object_unref(pb);
    }
    gtk_status_icon_set_tooltip_text(g_trayIcon, req->tooltip);
    gtk_status_icon_set_visible(g_trayIcon, TRUE);
G_GNUC_END_IGNORE_DEPRECATIONS
    if (req->labels != NULL && req->labels[0] != 0) {
        char* cursor = req->labels;
        int index = 0;
        g_trayMenu = gtk_menu_new();
        g_object_ref_sink(g_trayMenu);
        for (;;) {
            char* end = strchr(cursor, '\n');
            GtkWidget* item;
            if (end != NULL) {
                *end = 0;
            }
            item = gtk_menu_item_new_with_label(cursor);
            g_signal_connect(item, "activate", G_CALLBACK(trayItemActivate), GINT_TO_POINTER(index));
            gtk_menu_shell_append(GTK_MENU_SHELL(g_trayMenu), item);
            index++;
            if (end == NULL) {
                break;
            }
            cursor = end + 1;
        }
        gtk_widget_show_all(g_trayMenu);
    }
}

static char* dupUtf8(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT s) {
    const char* utf8;
    if (s == JAVA_NULL) {
        return NULL;
    }
    /* stringToUTF8 answers a per-thread scratch buffer; copy it before anything else
     * converts on this thread. */
    utf8 = stringToUTF8(threadStateData, s);
    return utf8 != NULL ? strdup(utf8) : NULL;
}

JAVA_VOID com_codename1_impl_linux_LinuxNative_traySet___int_1ARRAY_int_int_java_lang_String_java_lang_String(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT argb, JAVA_INT width, JAVA_INT height,
        JAVA_OBJECT tooltip, JAVA_OBJECT labels) {
    CN1TrayReq req;
    memset(&req, 0, sizeof(req));
    if (argb == JAVA_NULL || width <= 0 || height <= 0
            || ((JAVA_ARRAY) argb)->length < width * height) {
        req.remove = 1;
    } else {
        const JAVA_ARRAY_INT* src = (const JAVA_ARRAY_INT*) CN1_ARRAY_DATA((JAVA_ARRAY) argb);
        int n = width * height;
        int i;
        req.rgba = (guchar*) malloc((size_t) n * 4);
        if (req.rgba == NULL) {
            return;
        }
        for (i = 0; i < n; i++) {
            unsigned int p = (unsigned int) src[i];
            req.rgba[i * 4] = (guchar) ((p >> 16) & 0xff);
            req.rgba[i * 4 + 1] = (guchar) ((p >> 8) & 0xff);
            req.rgba[i * 4 + 2] = (guchar) (p & 0xff);
            req.rgba[i * 4 + 3] = (guchar) ((p >> 24) & 0xff);
        }
        req.width = width;
        req.height = height;
        req.tooltip = dupUtf8(threadStateData, tooltip);
        req.labels = dupUtf8(threadStateData, labels);
    }
    cn1LinuxRunOnMainAndWait(traySetOnMain, &req);
    free(req.rgba);
    free(req.tooltip);
    free(req.labels);
}

/* GtkStatusIcon needs an XEmbed tray, which a Wayland session never has (the
 * icon would silently not appear), so a Wayland session answers no tray. */
JAVA_BOOLEAN com_codename1_impl_linux_LinuxNative_trayAvailable___R_boolean(CODENAME_ONE_THREAD_STATE) {
    const char* type = getenv("XDG_SESSION_TYPE");
    const char* wayland = getenv("WAYLAND_DISPLAY");
    if (type != NULL && strcmp(type, "wayland") == 0) {
        return JAVA_FALSE;
    }
    if (wayland != NULL && wayland[0] != 0) {
        return JAVA_FALSE;
    }
    return JAVA_TRUE;
}

#else /* CN1_LINUX_EMBEDDED: no GTK, no tray */

JAVA_VOID com_codename1_impl_linux_LinuxNative_traySet___int_1ARRAY_int_int_java_lang_String_java_lang_String(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT argb, JAVA_INT width, JAVA_INT height,
        JAVA_OBJECT tooltip, JAVA_OBJECT labels) {
    (void) argb; (void) width; (void) height; (void) tooltip; (void) labels;
}

JAVA_BOOLEAN com_codename1_impl_linux_LinuxNative_trayAvailable___R_boolean(CODENAME_ONE_THREAD_STATE) {
    return JAVA_FALSE;
}

#endif
