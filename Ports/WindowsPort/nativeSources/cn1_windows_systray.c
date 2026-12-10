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
 * The application tray icon (com.codename1.desktop.SystemTray) and system wide hotkeys
 * (com.codename1.desktop.GlobalHotkeys).
 *
 * Shell_NotifyIcon and RegisterHotKey both bind to a window and deliver to the thread that
 * owns it, so every operation is SENT to the pump thread (cn1Win.hwnd), which is also the
 * window the notification balloon uses. The icon gets its own uID so the two do not
 * replace each other. Events go through the ordinary queue (CN1_EVENT_TRAY_CLICK,
 * CN1_EVENT_TRAY_MENU, CN1_EVENT_HOTKEY) and fire on the EDT in drainInput.
 */

#include "cn1_windows.h"

#if defined(_WIN32) && !defined(CN1_WINDOWS_UWP) /* desktop only: stubbed for UWP in cn1_windows_uwp_stubs.cpp */

#include <shellapi.h>
#include <stdlib.h>
#include <string.h>

#define CN1_APPTRAY_UID 2
#define CN1_APPTRAY_MENU_BASE 1

typedef struct CN1AppTrayReq {
    int remove;
    int width;
    int height;
    unsigned int* argb;  /* owned, width * height */
    WCHAR* tooltip;      /* owned, may be NULL */
    WCHAR* labels;       /* owned, '\n' separated, may be NULL */
} CN1AppTrayReq;

typedef struct CN1HotkeyReq {
    int op;              /* 1 register, 0 unregister */
    int id;
    int key;
    int modifiers;
} CN1HotkeyReq;

/* Pump thread only. */
static int g_appTrayAdded = 0;
static HICON g_appTrayIcon = NULL;
static HMENU g_appTrayMenu = NULL;
static WCHAR g_appTrayTip[128];

static HICON createIcon(const unsigned int* argb, int width, int height) {
    BITMAPV5HEADER bi;
    void* bits = NULL;
    HDC dc;
    HBITMAP color;
    HBITMAP mask;
    ICONINFO ii;
    HICON icon;
    ZeroMemory(&bi, sizeof(bi));
    bi.bV5Size = sizeof(bi);
    bi.bV5Width = width;
    bi.bV5Height = -height; /* top-down, matching getRGB */
    bi.bV5Planes = 1;
    bi.bV5BitCount = 32;
    bi.bV5Compression = BI_BITFIELDS;
    bi.bV5RedMask = 0x00FF0000;
    bi.bV5GreenMask = 0x0000FF00;
    bi.bV5BlueMask = 0x000000FF;
    bi.bV5AlphaMask = 0xFF000000;
    dc = GetDC(NULL);
    color = CreateDIBSection(dc, (BITMAPINFO*) &bi, DIB_RGB_COLORS, &bits, NULL, 0);
    ReleaseDC(NULL, dc);
    if (color == NULL || bits == NULL) {
        return NULL;
    }
    /* Packed ARGB is exactly the BGRA byte order a 32bpp DIB stores. */
    memcpy(bits, argb, (size_t) width * (size_t) height * 4);
    /* CreateBitmap leaves the bits undefined when given no data. A zero AND mask
     * means "draw the color bitmap" everywhere; the alpha channel does the rest. */
    {
        size_t maskBytes = (size_t) (((width + 15) / 16) * 2) * (size_t) height;
        void* zeros = calloc(1, maskBytes);
        mask = CreateBitmap(width, height, 1, 1, zeros);
        free(zeros);
    }
    ZeroMemory(&ii, sizeof(ii));
    ii.fIcon = TRUE;
    ii.hbmColor = color;
    ii.hbmMask = mask;
    icon = CreateIconIndirect(&ii);
    DeleteObject(color);
    if (mask != NULL) {
        DeleteObject(mask);
    }
    return icon;
}

static void freeTrayReq(CN1AppTrayReq* req) {
    if (req == NULL) {
        return;
    }
    free(req->argb);
    free(req->tooltip);
    free(req->labels);
    free(req);
}

static void rebuildTrayMenu(const WCHAR* labels) {
    if (g_appTrayMenu != NULL) {
        DestroyMenu(g_appTrayMenu);
        g_appTrayMenu = NULL;
    }
    if (labels == NULL || labels[0] == 0) {
        return;
    }
    g_appTrayMenu = CreatePopupMenu();
    {
        const WCHAR* start = labels;
        int index = 0;
        WCHAR item[256];
        for (;;) {
            const WCHAR* end = start;
            size_t len;
            while (*end != 0 && *end != L'\n') {
                end++;
            }
            len = (size_t) (end - start);
            if (len >= sizeof(item) / sizeof(WCHAR)) {
                len = sizeof(item) / sizeof(WCHAR) - 1;
            }
            memcpy(item, start, len * sizeof(WCHAR));
            item[len] = 0;
            AppendMenuW(g_appTrayMenu, MF_STRING, (UINT_PTR) (CN1_APPTRAY_MENU_BASE + index), item);
            index++;
            if (*end == 0) {
                break;
            }
            start = end + 1;
        }
    }
}

void cn1WinAppTraySetHandleMessage(WPARAM wParam) {
    CN1AppTrayReq* req = (CN1AppTrayReq*) wParam;
    NOTIFYICONDATAW nid;
    HICON icon;
    if (req == NULL || cn1Win.hwnd == NULL) {
        freeTrayReq(req);
        return;
    }
    ZeroMemory(&nid, sizeof(nid));
    nid.cbSize = sizeof(nid);
    nid.hWnd = cn1Win.hwnd;
    nid.uID = CN1_APPTRAY_UID;
    if (req->remove) {
        if (g_appTrayAdded) {
            Shell_NotifyIconW(NIM_DELETE, &nid);
            g_appTrayAdded = 0;
        }
        rebuildTrayMenu(NULL);
        if (g_appTrayIcon != NULL) {
            DestroyIcon(g_appTrayIcon);
            g_appTrayIcon = NULL;
        }
        freeTrayReq(req);
        return;
    }
    icon = createIcon(req->argb, req->width, req->height);
    nid.uFlags = NIF_MESSAGE | NIF_ICON | NIF_TIP;
    nid.uCallbackMessage = WM_CN1_APPTRAY;
    nid.hIcon = icon != NULL ? icon : LoadIconW(NULL, (LPCWSTR) IDI_APPLICATION);
    g_appTrayTip[0] = 0;
    if (req->tooltip != NULL) {
        lstrcpynW(nid.szTip, req->tooltip, (int) (sizeof(nid.szTip) / sizeof(WCHAR)));
        lstrcpynW(g_appTrayTip, req->tooltip, (int) (sizeof(g_appTrayTip) / sizeof(WCHAR)));
    }
    if (g_appTrayAdded) {
        Shell_NotifyIconW(NIM_MODIFY, &nid);
    } else if (Shell_NotifyIconW(NIM_ADD, &nid)) {
        g_appTrayAdded = 1;
    }
    /* The shell copies the icon, so the previous one can go now. */
    if (g_appTrayIcon != NULL) {
        DestroyIcon(g_appTrayIcon);
    }
    g_appTrayIcon = icon;
    rebuildTrayMenu(req->labels);
    freeTrayReq(req);
}

UINT cn1WinTaskbarCreatedMessage(void) {
    static UINT msg = 0;
    if (msg == 0) {
        msg = RegisterWindowMessageW(L"TaskbarCreated");
    }
    return msg;
}

/* Explorer restarted: every notification icon is gone, and the shell broadcasts
 * TaskbarCreated so owners add theirs again. The icon handle is still ours
 * (g_appTrayIcon), so it is simply added once more. */
void cn1WinAppTrayReAdd(void) {
    NOTIFYICONDATAW nid;
    if (!g_appTrayAdded || cn1Win.hwnd == NULL) {
        return;
    }
    ZeroMemory(&nid, sizeof(nid));
    nid.cbSize = sizeof(nid);
    nid.hWnd = cn1Win.hwnd;
    nid.uID = CN1_APPTRAY_UID;
    nid.uFlags = NIF_MESSAGE | NIF_ICON | NIF_TIP;
    nid.uCallbackMessage = WM_CN1_APPTRAY;
    nid.hIcon = g_appTrayIcon != NULL ? g_appTrayIcon : LoadIconW(NULL, (LPCWSTR) IDI_APPLICATION);
    lstrcpynW(nid.szTip, g_appTrayTip, (int) (sizeof(nid.szTip) / sizeof(WCHAR)));
    if (!Shell_NotifyIconW(NIM_ADD, &nid)) {
        g_appTrayAdded = 0;
    }
}

void cn1WinAppTrayHandleMessage(WPARAM wParam, LPARAM lParam) {
    UINT event = LOWORD(lParam);
    (void) wParam;
    if (event == WM_LBUTTONUP) {
        cn1WinPushEvent(CN1_EVENT_TRAY_CLICK, 0, 0, 0);
        return;
    }
    if ((event == WM_RBUTTONUP || event == WM_CONTEXTMENU) && g_appTrayMenu != NULL) {
        POINT pt;
        int cmd;
        GetCursorPos(&pt);
        /* Without the foreground window the menu never closes on an outside click
         * (documented TrackPopupMenu behaviour for notification icons). */
        SetForegroundWindow(cn1Win.hwnd);
        cmd = (int) TrackPopupMenu(g_appTrayMenu, TPM_RETURNCMD | TPM_RIGHTBUTTON | TPM_NONOTIFY,
                pt.x, pt.y, 0, cn1Win.hwnd, NULL);
        PostMessageW(cn1Win.hwnd, WM_NULL, 0, 0);
        if (cmd >= CN1_APPTRAY_MENU_BASE) {
            cn1WinPushEvent(CN1_EVENT_TRAY_MENU, 0, 0, cmd - CN1_APPTRAY_MENU_BASE);
        }
    }
}

LRESULT cn1WinHotkeyOpHandleMessage(WPARAM wParam) {
    CN1HotkeyReq* req = (CN1HotkeyReq*) wParam;
    UINT mods = 0;
    if (req == NULL || cn1Win.hwnd == NULL) {
        return 0;
    }
    UnregisterHotKey(cn1Win.hwnd, req->id);
    if (!req->op) {
        return 1;
    }
    /* GlobalHotkeys.MOD_CTRL=1, MOD_SHIFT=2, MOD_ALT=4, MOD_META=8. */
    if (req->modifiers & 1) {
        mods |= MOD_CONTROL;
    }
    if (req->modifiers & 2) {
        mods |= MOD_SHIFT;
    }
    if (req->modifiers & 4) {
        mods |= MOD_ALT;
    }
    if (req->modifiers & 8) {
        mods |= MOD_WIN;
    }
#ifndef MOD_NOREPEAT
#define MOD_NOREPEAT 0x4000
#endif
    /* Letters and digits: the virtual key code IS the upper case character. Fails when
     * another application already owns the combination. */
    return RegisterHotKey(cn1Win.hwnd, req->id, mods | MOD_NOREPEAT, (UINT) req->key) ? 1 : 0;
}

/* --------------------------------------------------------- Java bridge */

static WCHAR* toWide(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT s) {
    return s != JAVA_NULL ? cn1WinJavaStringToWide(threadStateData, s, NULL) : NULL;
}

JAVA_VOID com_codename1_impl_windows_WindowsNative_traySet___int_1ARRAY_int_int_java_lang_String_java_lang_String(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT argb, JAVA_INT width, JAVA_INT height,
        JAVA_OBJECT tooltip, JAVA_OBJECT labels) {
    CN1AppTrayReq* req;
    if (cn1Win.hwnd == NULL) {
        return; /* headless: no tray */
    }
    req = (CN1AppTrayReq*) calloc(1, sizeof(CN1AppTrayReq));
    if (req == NULL) {
        return;
    }
    if (argb == JAVA_NULL || width <= 0 || height <= 0
            || ((JAVA_ARRAY) argb)->length < width * height) {
        req->remove = 1;
    } else {
        size_t bytes = (size_t) width * (size_t) height * 4;
        req->argb = (unsigned int*) malloc(bytes);
        if (req->argb == NULL) {
            free(req);
            return;
        }
        memcpy(req->argb, CN1_ARRAY_DATA((JAVA_ARRAY) argb), bytes);
        req->width = width;
        req->height = height;
        req->tooltip = toWide(threadStateData, tooltip);
        req->labels = toWide(threadStateData, labels);
    }
    /* Sent, so the icon exists when the call returns; the handler frees the request. */
    SendMessageW(cn1Win.hwnd, WM_CN1_APPTRAY_SET, (WPARAM) req, 0);
}

JAVA_BOOLEAN com_codename1_impl_windows_WindowsNative_hotkeyRegister___int_int_int_R_boolean(
        CODENAME_ONE_THREAD_STATE, JAVA_INT id, JAVA_INT key, JAVA_INT modifiers) {
    CN1HotkeyReq req;
    if (cn1Win.hwnd == NULL || id < 0 || id > 0xBFFF) {
        return JAVA_FALSE;
    }
    if (!((key >= 'A' && key <= 'Z') || (key >= '0' && key <= '9'))) {
        return JAVA_FALSE;
    }
    req.op = 1;
    req.id = id;
    req.key = key;
    req.modifiers = modifiers;
    return SendMessageW(cn1Win.hwnd, WM_CN1_HOTKEY_OP, (WPARAM) &req, 0) ? JAVA_TRUE : JAVA_FALSE;
}

JAVA_VOID com_codename1_impl_windows_WindowsNative_hotkeyUnregister___int(
        CODENAME_ONE_THREAD_STATE, JAVA_INT id) {
    CN1HotkeyReq req;
    if (cn1Win.hwnd == NULL) {
        return;
    }
    req.op = 0;
    req.id = id;
    req.key = 0;
    req.modifiers = 0;
    SendMessageW(cn1Win.hwnd, WM_CN1_HOTKEY_OP, (WPARAM) &req, 0);
}

#endif
