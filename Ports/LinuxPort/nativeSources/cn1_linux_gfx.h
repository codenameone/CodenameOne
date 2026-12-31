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
#ifndef CN1_LINUX_GFX_H
#define CN1_LINUX_GFX_H

/*
 * Render-stack internals for the GTK3 translation units (window / graphics /
 * text / image). Pulls in GTK + Cairo + Pango + GdkPixbuf (on the embedded
 * target, the port's own renderer instead), so only the rendering
 * units include it (the POSIX io/net/socket units include the GTK-free
 * cn1_linux.h instead).
 *
 * NOTE: this layer was seeded from the proven native Windows port's structure
 * (Direct2D/DirectWrite) and reimplemented against GTK3/Cairo/Pango/GdkPixbuf. It
 * compiles against the real GTK headers and the 2D render path has been run
 * headless under Xvfb (see Ports/LinuxPort/status.md). Some inline comments still
 * reference the Windows stack and are being migrated.
 */

#include "cn1_linux.h"
#ifdef CN1_LINUX_EMBEDDED
/* The embedded target draws with its own renderer (cn1_linux_raster.c) and
 * FreeType (cn1_linux_text_ft.c), and decodes with libpng and libjpeg
 * (cn1_linux_codec.c): no Cairo, Pango, GdkPixbuf or GLib. */
#include "cn1_linux_raster.h"
#else
#include <gtk/gtk.h>
#include <cairo.h>
#include <pango/pangocairo.h>
#include <gdk-pixbuf/gdk-pixbuf.h>
#endif

#ifdef __cplusplus
extern "C" {
#endif

#ifndef CN1_LINUX_EMBEDDED
/* Shared source decoding for main and secondary window pointer events. */
int cn1LinuxPointerSourceFlag(GdkEvent* event);
#endif

/*
 * A drawing target: a Cairo context over a backing image surface. The on-screen
 * window target and every mutable/offscreen image share this struct, so all the
 * graphics primitives work uniformly against any target (the Windows port's
 * CN1Graphics analog). Pen state (colour/alpha/font/clip/transform) is held here
 * rather than on the Cairo context so getColor/getAlpha/getClip* can read it
 * back the way the Codename One graphics SPI expects.
 */
typedef struct CN1Graphics {
    cairo_surface_t* surface;   /* ARGB32 backing surface */
    cairo_t* cr;                /* context drawing into surface */
    int width;
    int height;
    int color;                  /* 0xRRGGBB */
    int alpha;                  /* 0..255 */
    int clipX, clipY, clipW, clipH;     /* clip bounding box (screen space) */
    /* clipIsRect: 1 -> axis-aligned screen-space rect (clipX/Y/W/H); 0 -> the
     * arbitrary path below (setClip(Shape) or clipRect under a rotation/scale).
     * The shape path is held in its raw coordinate space and clipTransform is the
     * world transform that was active when the clip was set, so it lands exactly
     * where drawShape would draw the same path. Mirrors the Windows port. */
    int clipIsRect;
    float* clipCoords;          /* owned copy of the flattened shape path */
    int* clipTypes;             /* owned copy of the segment-type array */
    int clipTypeCount;
    cairo_matrix_t clipTransform;
    struct CN1Font* font;       /* current font (not owned) */
    cairo_matrix_t transform;   /* current affine (identity by default) */
    int isWindowTarget;         /* 1 for the on-screen/headless window buffer */
    /* Issue #5273: the current paintDirty flush region (screen space), pushed by
     * setFlushRect before a component paints. A rectangular screen clip is
     * confined to it in cn1LinuxApplyClip so an oversized clip cannot escape the
     * repainted sub-region and leave stale pixels on the persistent surface.
     * flushW/flushH == 0 means "no flush rect set" -> the clip is left unclamped. */
    int flushX, flushY, flushW, flushH;
} CN1Graphics;

#ifdef CN1_LINUX_EMBEDDED
/* A FreeType face at a size; defined in cn1_linux_text_ft.c, the only unit that
 * looks inside it. */
typedef struct CN1Font CN1Font;
#else
/* A resolved Pango font description + a metrics snapshot for fast char widths. */
typedef struct CN1Font {
    PangoFontDescription* desc;
    int pixelSize;
    int ascent;
    int height;
} CN1Font;
#endif

/* A decoded image: an ARGB32 Cairo surface; getImageGraphics wraps it lazily. */
typedef struct CN1Image {
    cairo_surface_t* surface;
    int width;
    int height;
    CN1Graphics* mutableGraphics; /* non-NULL once getImageGraphics was called */
} CN1Image;

#ifdef CN1_LINUX_EMBEDDED
/* Decodes PNG or JPEG bytes into a new ARGB32 surface; NULL when the bytes are
 * neither or are damaged (cn1_linux_codec.c). */
cairo_surface_t* cn1LinuxDecodeImage(const unsigned char* bytes, size_t length);
#else
/* The shared PangoContext (created once over the default font map). */
PangoContext* cn1LinuxPangoContext(void);
#endif

/* Applies g->color/alpha as the current Cairo source. */
void cn1LinuxApplySource(CN1Graphics* g);
/* Applies the current clip (rect or shape) to g->cr; caller saves/restores and
 * sets the drawing matrix. Used by the graphics, image and text draw paths. */
void cn1LinuxApplyClip(CN1Graphics* g);
void cn1LinuxFreeClipShape(CN1Graphics* g);

/* The process-wide window graphics target (the on-screen/headless back buffer). */
CN1Graphics* cn1LinuxWindowGraphics(void);

/* Encodes an ARGB32 Cairo surface to PNG bytes; caller g_free()s *outData. */
int cn1LinuxSurfaceToPng(cairo_surface_t* surface, unsigned char** outData, int* outLen);

#ifndef CN1_LINUX_EMBEDDED
/* Native-peer overlay management (defined in cn1_linux_window.c). The GtkFixed
 * sits in a pass-through GtkOverlay over the Cairo drawing area; these place /
 * move / remove a native widget tracking a lightweight PeerComponent. Must run
 * on the GTK main thread. */
/* Slot of the application's main window, for the overlay calls below. A secondary
 * desktop window passes its own slot so its peers land in its overlay. */
#define CN1_MAIN_WINDOW_SLOT (-1)

void cn1LinuxOverlayAdd(int slot, GtkWidget* w, int x, int y, int width, int height);
void cn1LinuxOverlayMove(int slot, GtkWidget* w, int x, int y, int width, int height);
void cn1LinuxOverlayRemove(int slot, GtkWidget* w);

/* The top-level GtkWindow (NULL in headless mode). */
GtkWidget* cn1LinuxWindowWidget(void);
GtkWidget* cn1LinuxTextCanvas(int slot);
GtkWidget* cn1LinuxDesktopDrawingArea(int slot);
gboolean cn1LinuxTextInputFilter(int slot, GdkEventKey* event);
/* The Codename One key code of a key event: a release answers the code its press did. */
int cn1LinuxKeyEventCode(GdkEventKey* event);

/* Additional desktop windows (cn1_linux_desktopwindow.c). A secondary window
 * carries its own GtkWindow, drawing area, peer overlay and cairo back buffer;
 * the main window's statics are untouched. */
CN1Graphics* cn1LinuxDesktopGraphics(int slot);
GtkWidget* cn1LinuxDesktopWidget(int slot);
GtkWidget* cn1LinuxDesktopFixed(int slot);

#endif /* !CN1_LINUX_EMBEDDED: the embedded target has no GTK widgets */

/* Runs fn(arg) on the GTK main loop and blocks the caller until done (inline in
 * headless mode). For GTK calls the EDT must not make directly. */
void cn1LinuxRunOnMainAndWait(void (*fn)(void*), void* arg);

#ifdef __cplusplus
}
#endif

#endif /* CN1_LINUX_GFX_H */
