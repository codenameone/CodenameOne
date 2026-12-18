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
 * DirectWrite text layer for the Windows port. This is the one translation unit
 * compiled as C++ (DirectWrite has no C binding), exposing the plain-C facade
 * declared in cn1_windows_dwrite.h. It deliberately does NOT include
 * cn1_windows.h or cn1_globals.h: it speaks only opaque pointers and wide
 * strings, so the C bridge (cn1_windows_text.c) owns all of the Java-runtime
 * interaction. Direct2D objects (render target, brush) arrive as void* and are
 * the same COM pointers the C layer created.
 */

#ifdef _WIN32

#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <d2d1.h>
#include <dwrite.h>
#include <dwrite_3.h>
#include <wchar.h>

#include "cn1_windows_dwrite.h"

extern "C" void cn1WindowsLog(const char* message);

/* One shared DirectWrite factory for the process. */
static IDWriteFactory* g_dwrite = nullptr;

static IDWriteFactory* dwFactory() {
    if (g_dwrite == nullptr) {
        DWriteCreateFactory(DWRITE_FACTORY_TYPE_SHARED, __uuidof(IDWriteFactory),
                reinterpret_cast<IUnknown**>(&g_dwrite));
    }
    return g_dwrite;
}

/*
 * Bundled-font registry. Codename One ships icon/text fonts (notably
 * material-design-font.ttf, the source of every FontImage glyph -- checkbox
 * check, switch thumb, FAB "+", arrows, toast icon) as files next to the exe.
 * Those families are not installed system-wide, so CreateTextFormat against the
 * system collection finds nothing and silently substitutes Segoe UI (no glyphs).
 * We load each such file into a private IDWriteFontCollection1 and remember it by
 * its real family name; cn1dwCreateFormat then binds matching formats to the
 * private collection. The set is tiny (material + maybe an app font), so a fixed
 * array keyed by family name is enough.
 */
struct CN1CustomFont {
    wchar_t family[128];
    IDWriteFontCollection1* collection;
};
static CN1CustomFont g_customFonts[16];
static int g_customFontCount = 0;

static IDWriteFontCollection1* cn1dwFindCustom(const wchar_t* family) {
    if (family == nullptr) {
        return nullptr;
    }
    for (int i = 0; i < g_customFontCount; i++) {
        if (wcscmp(g_customFonts[i].family, family) == 0) {
            return g_customFonts[i].collection;
        }
    }
    return nullptr;
}

/* In-memory font-file loader, created + registered once and reused for every
 * embedded font. Lets a bundled TTF be registered straight from the executable's
 * PE resource bytes (no file on disk) -- the single-exe path. */
static IDWriteInMemoryFontFileLoader* g_inMemoryLoader = nullptr;

/*
 * Shared tail of font registration: from an IDWriteFontFile (file- or
 * memory-backed) build a private collection, remember it by its real family
 * name, and report that name. Releases nothing it does not own (the caller owns
 * f3 and file). Returns 1 on success.
 */
static int cn1dwRegisterFromFontFile(IDWriteFactory3* f3, IDWriteFontFile* file, wchar_t* outFamily, int outLen) {
    int result = 0;
    IDWriteFontSetBuilder* builder = nullptr;
    IDWriteFontSetBuilder1* builder1 = nullptr;
    IDWriteFontSet* set = nullptr;
    IDWriteFontCollection1* coll = nullptr;
    IDWriteFontFamily* fam = nullptr;
    IDWriteLocalizedStrings* names = nullptr;
    BOOL supported = FALSE;
    DWRITE_FONT_FILE_TYPE fileType;
    DWRITE_FONT_FACE_TYPE faceType;
    UINT32 numFaces = 0;
    /* AddFontFile(IDWriteFontFile*) is on IDWriteFontSetBuilder1, not the base
     * IDWriteFontSetBuilder (which only takes a font-face reference), so query
     * for it. CreateFontSet stays on the base interface (same object). */
    if (SUCCEEDED(file->Analyze(&supported, &fileType, &faceType, &numFaces)) && supported &&
            SUCCEEDED(f3->CreateFontSetBuilder(&builder)) && builder != nullptr &&
            SUCCEEDED(builder->QueryInterface(__uuidof(IDWriteFontSetBuilder1),
                    reinterpret_cast<void**>(&builder1))) && builder1 != nullptr &&
            SUCCEEDED(builder1->AddFontFile(file)) &&
            SUCCEEDED(builder->CreateFontSet(&set)) && set != nullptr &&
            SUCCEEDED(f3->CreateFontCollectionFromFontSet(set, &coll)) && coll != nullptr &&
            coll->GetFontFamilyCount() > 0 &&
            SUCCEEDED(coll->GetFontFamily(0, &fam)) && fam != nullptr &&
            SUCCEEDED(fam->GetFamilyNames(&names)) && names != nullptr) {
        UINT32 idx = 0;
        BOOL exists = FALSE;
        names->FindLocaleName(L"en-us", &idx, &exists);
        if (!exists) {
            idx = 0;
        }
        wchar_t famName[128];
        famName[0] = 0;
        if (SUCCEEDED(names->GetString(idx, famName, 128))) {
            if (cn1dwFindCustom(famName) == nullptr && g_customFontCount < 16) {
                wcsncpy(g_customFonts[g_customFontCount].family, famName, 127);
                g_customFonts[g_customFontCount].family[127] = 0;
                coll->AddRef();
                g_customFonts[g_customFontCount].collection = coll;
                g_customFontCount++;
            }
            if (outFamily != nullptr && outLen > 0) {
                wcsncpy(outFamily, famName, (size_t) (outLen - 1));
                outFamily[outLen - 1] = 0;
            }
            result = 1;
        }
    }
    if (names) { names->Release(); }
    if (fam) { fam->Release(); }
    if (coll) { coll->Release(); }
    if (set) { set->Release(); }
    if (builder1) { builder1->Release(); }
    if (builder) { builder->Release(); }
    return result;
}

extern "C" int cn1dwRegisterFontFile(const wchar_t* path, wchar_t* outFamily, int outLen) {
    IDWriteFactory* f = dwFactory();
    if (f == nullptr || path == nullptr) {
        return 0;
    }
    IDWriteFactory3* f3 = nullptr;
    if (FAILED(f->QueryInterface(__uuidof(IDWriteFactory3), reinterpret_cast<void**>(&f3))) || f3 == nullptr) {
        cn1WindowsLog("cn1dwRegisterFontFile: IDWriteFactory3 unavailable");
        return 0;
    }
    int result = 0;
    IDWriteFontFile* file = nullptr;
    if (SUCCEEDED(f3->CreateFontFileReference(path, nullptr, &file)) && file != nullptr) {
        result = cn1dwRegisterFromFontFile(f3, file, outFamily, outLen);
    }
    if (file) { file->Release(); }
    f3->Release();
    if (result == 0) {
        cn1WindowsLog("cn1dwRegisterFontFile: failed to load bundled font file");
    }
    return result;
}

/*
 * Registers a TrueType font from a block of memory (the embedded PE-resource
 * bytes of a bundled font). Uses the IDWriteFactory5 in-memory font-file loader
 * so there is no temp file; a null owner makes the loader copy the data, so the
 * caller's buffer need not outlive this call. Returns 1 and the family name on
 * success.
 */
extern "C" int cn1dwFontMemorySupported(void) {
    IDWriteFactory* f = dwFactory();
    if (f == nullptr) {
        return 0;
    }
    IDWriteFactory5* f5 = nullptr;
    if (FAILED(f->QueryInterface(__uuidof(IDWriteFactory5), reinterpret_cast<void**>(&f5))) || f5 == nullptr) {
        return 0;
    }
    f5->Release();
    return 1;
}

extern "C" int cn1dwRegisterFontMemory(const void* data, unsigned int len, wchar_t* outFamily, int outLen) {
    IDWriteFactory* f = dwFactory();
    if (f == nullptr || data == nullptr || len == 0) {
        return 0;
    }
    IDWriteFactory5* f5 = nullptr;
    if (FAILED(f->QueryInterface(__uuidof(IDWriteFactory5), reinterpret_cast<void**>(&f5))) || f5 == nullptr) {
        cn1WindowsLog("cn1dwRegisterFontMemory: IDWriteFactory5 unavailable");
        return 0;
    }
    IDWriteFactory3* f3 = nullptr;
    if (FAILED(f->QueryInterface(__uuidof(IDWriteFactory3), reinterpret_cast<void**>(&f3))) || f3 == nullptr) {
        f5->Release();
        cn1WindowsLog("cn1dwRegisterFontMemory: IDWriteFactory3 unavailable");
        return 0;
    }
    if (g_inMemoryLoader == nullptr) {
        if (SUCCEEDED(f5->CreateInMemoryFontFileLoader(&g_inMemoryLoader)) && g_inMemoryLoader != nullptr) {
            f5->RegisterFontFileLoader(g_inMemoryLoader);
        }
    }
    int result = 0;
    IDWriteFontFile* file = nullptr;
    if (g_inMemoryLoader != nullptr &&
            SUCCEEDED(g_inMemoryLoader->CreateInMemoryFontFileReference(f5, data, len, nullptr, &file))
            && file != nullptr) {
        result = cn1dwRegisterFromFontFile(f3, file, outFamily, outLen);
    }
    if (file) { file->Release(); }
    f3->Release();
    f5->Release();
    if (result == 0) {
        cn1WindowsLog("cn1dwRegisterFontMemory: failed to load embedded font");
    }
    return result;
}

/* A very large layout box so metrics reflect the unconstrained run. */
static const float CN1_DW_HUGE = 1.0e6f;

extern "C" void* cn1dwCreateFormat(const wchar_t* family, float sizePx, int bold, int italic) {
    IDWriteFactory* f = dwFactory();
    if (f == nullptr || sizePx <= 0.0f) {
        return nullptr;
    }
    DWRITE_FONT_WEIGHT weight = bold ? DWRITE_FONT_WEIGHT_BOLD : DWRITE_FONT_WEIGHT_NORMAL;
    DWRITE_FONT_STYLE style = italic ? DWRITE_FONT_STYLE_ITALIC : DWRITE_FONT_STYLE_NORMAL;
    /* Bundled fonts (material-design-font.ttf, app TTFs) live in a private
     * collection keyed by family name; system families pass nullptr. */
    IDWriteFontCollection1* custom = cn1dwFindCustom(family);
    IDWriteTextFormat* fmt = nullptr;
    HRESULT hr = f->CreateTextFormat(family ? family : L"Segoe UI", custom, weight, style,
            DWRITE_FONT_STRETCH_NORMAL, sizePx, L"", &fmt);
    if (FAILED(hr)) {
        cn1WindowsLog("cn1dwCreateFormat: CreateTextFormat failed");
        return nullptr;
    }
    return fmt;
}

/* Lays out "Ag" once to read the line metrics for the format. */
static void cn1dwMetrics(IDWriteTextFormat* fmt, float* height, float* ascent) {
    *height = 0.0f;
    *ascent = 0.0f;
    IDWriteFactory* f = dwFactory();
    if (f == nullptr || fmt == nullptr) {
        return;
    }
    IDWriteTextLayout* layout = nullptr;
    if (FAILED(f->CreateTextLayout(L"Ag", 2, fmt, CN1_DW_HUGE, CN1_DW_HUGE, &layout))) {
        return;
    }
    DWRITE_TEXT_METRICS tm;
    if (SUCCEEDED(layout->GetMetrics(&tm))) {
        *height = tm.height;
    }
    DWRITE_LINE_METRICS lm;
    UINT32 lineCount = 0;
    if (SUCCEEDED(layout->GetLineMetrics(&lm, 1, &lineCount)) && lineCount > 0) {
        *ascent = lm.baseline;
    }
    layout->Release();
    // The baseline above is the tallest font the layout used, and an icon font has
    // no "Ag": DirectWrite substitutes a text font and reports ITS baseline, which
    // put a Material glyph placed by getAscent() well above where it was asked for
    // (LargeGlyph). A layout of no text has one line with the format's own font
    // metrics, which is the baseline a run in that font is drawn on. The height
    // keeps the "Ag" measurement every layout was sized with.
    IDWriteTextLayout* own = nullptr;
    if (SUCCEEDED(f->CreateTextLayout(L"", 0, fmt, CN1_DW_HUGE, CN1_DW_HUGE, &own))) {
        DWRITE_LINE_METRICS ownLine;
        UINT32 ownCount = 0;
        if (SUCCEEDED(own->GetLineMetrics(&ownLine, 1, &ownCount)) && ownCount > 0
                && ownLine.baseline > 0.0f) {
            *ascent = ownLine.baseline;
        }
        own->Release();
    }
}

extern "C" float cn1dwFontHeight(void* format) {
    float h, a;
    cn1dwMetrics(reinterpret_cast<IDWriteTextFormat*>(format), &h, &a);
    return h;
}

extern "C" float cn1dwFontAscent(void* format) {
    float h, a;
    cn1dwMetrics(reinterpret_cast<IDWriteTextFormat*>(format), &h, &a);
    return a;
}

extern "C" float cn1dwMeasure(void* format, const wchar_t* text, int len) {
    IDWriteFactory* f = dwFactory();
    IDWriteTextFormat* fmt = reinterpret_cast<IDWriteTextFormat*>(format);
    if (f == nullptr || fmt == nullptr || text == nullptr || len <= 0) {
        return 0.0f;
    }
    IDWriteTextLayout* layout = nullptr;
    if (FAILED(f->CreateTextLayout(text, (UINT32) len, fmt, CN1_DW_HUGE, CN1_DW_HUGE, &layout))) {
        return 0.0f;
    }
    float width = 0.0f;
    DWRITE_TEXT_METRICS tm;
    if (SUCCEEDED(layout->GetMetrics(&tm))) {
        width = tm.widthIncludingTrailingWhitespace;
    }
    layout->Release();
    return width;
}

extern "C" void cn1dwDrawText(void* renderTarget, void* format, void* brush,
        const wchar_t* text, int len, float x, float y) {
    IDWriteFactory* f = dwFactory();
    ID2D1RenderTarget* target = reinterpret_cast<ID2D1RenderTarget*>(renderTarget);
    IDWriteTextFormat* fmt = reinterpret_cast<IDWriteTextFormat*>(format);
    ID2D1Brush* b = reinterpret_cast<ID2D1Brush*>(brush);
    if (f == nullptr || target == nullptr || fmt == nullptr || b == nullptr || text == nullptr || len <= 0) {
        return;
    }
    IDWriteTextLayout* layout = nullptr;
    if (FAILED(f->CreateTextLayout(text, (UINT32) len, fmt, CN1_DW_HUGE, CN1_DW_HUGE, &layout))) {
        return;
    }
    D2D1_POINT_2F origin;
    origin.x = x;
    origin.y = y;
    // ENABLE_COLOR_FONT makes Direct2D composite COLR/CBDT/sbix colour glyphs
    // (e.g. Segoe UI Emoji) with their own palette instead of rendering only
    // the monochrome base outline tinted by the brush -- so emoji and other
    // colour glyphs keep their intrinsic colours. Non-colour glyphs are
    // unaffected: they still paint with `b`. Supported on ID2D1RenderTarget
    // since Windows 8.1 (the flag is 0x4 in d2d1.h); the port's HWND render
    // target honours it.
    target->DrawTextLayout(origin, layout, b, D2D1_DRAW_TEXT_OPTIONS_ENABLE_COLOR_FONT);
    layout->Release();
}

#endif /* _WIN32 */
