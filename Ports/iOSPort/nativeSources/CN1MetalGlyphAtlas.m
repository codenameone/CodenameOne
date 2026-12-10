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
// CN1MetalGlyphAtlas.m
//
// Phase 4 implementation. See header for design rationale.
//
// Rasterisation pattern: monochrome fonts use a CGBitmapContext with
// DeviceGray colorspace + kCGImageAlphaNone + white fill; colour fonts
// (Apple Color Emoji etc., isColor) use DeviceRGB + premultiplied BGRA so
// the glyph keeps its own colours. CTFontDrawGlyphs in default Y-up CG
// renders the glyph into the bitmap such that memory_row_0 holds the
// padded TOP of the slot and memory_row_(gh-1) the padded BOTTOM —
// i.e. right-side-up in raster memory order, ready for V=0-at-top
// sampling.

#include "TargetConditionals.h"
#if !TARGET_OS_WATCH

#import "CN1Metalcompat.h"
#import "CN1RenderBackend.h"
#ifdef CN1_USE_METAL
#import "CN1MetalGlyphAtlas.h"

#define CN1_METAL_ATLAS_INITIAL_W 256
#define CN1_METAL_ATLAS_INITIAL_H 256
#define CN1_METAL_ATLAS_MAX_W     2048
#define CN1_METAL_ATLAS_MAX_H     2048
#define CN1_METAL_ATLAS_PADDING   1
#define CN1_METAL_ATLAS_GLYPH_MAX 256  // largest glyph packed into the shared atlas
// Glyphs above CN1_METAL_ATLAS_GLYPH_MAX get a texture of their own instead of
// being dropped (issue #6393: a 20mm Material icon is 360-400px on an iPhone
// and drew nothing at all). A glyph's bitmap never passes
// CN1_METAL_GLYPH_RASTER_MAX on its longer side: past that it is rasterised
// smaller and drawn scaled up (slot.rasterScale < 1), so a huge glyph on a TV
// costs at most 1024x1024 (4 MB for a colour emoji) and never approaches a
// device's texture limit. At that size a scaled-up edge is not visible.
#define CN1_METAL_GLYPH_RASTER_MAX 1024
// Bytes of oversized-glyph textures one atlas may hold. Each oversized glyph is
// up to 1 MB (R8) or 4 MB (BGRA emoji), so a TV screen of display text or an 8x
// zoom over a paragraph would otherwise pin tens of MB until the atlas itself
// is evicted. Past the budget every oversized slot is dropped and re-rasterised
// on next use, the same as tryGrowAtlas dropping packed slots.
#define CN1_METAL_OWN_TEXTURE_BUDGET (32u * 1024u * 1024u)

extern id<MTLDevice> CN1MetalDevice(void);

// Simple fixed-size array cache (linear scan). Replaced an
// NSMutableDictionary that was hanging on CI's iPhone 17 Pro sim during
// the second lookup of the same key — issue reproduced with diagnostic
// logging in commit 330fcdc10. Linear scan over <=64 entries is fine.
//
// `lastUsedTick` is bumped to a monotonic counter on every cache hit and
// at insertion, so the LRU eviction below picks the entry that was
// touched longest ago. Without this the cache used to flat-out reject
// new fonts once full, and any text rendered after the 16th unique
// (font, pointSize) request silently dropped on the Metal path -- the
// bug that made ToolbarTheme / TextFieldTheme / etc. render blank
// because by the time those tests ran (positions 58-67 in the suite),
// the cache had already been filled by earlier graphics tests and all
// further atlasForFont:: calls returned nil.
#define CN1_METAL_ATLAS_CACHE_MAX 64
typedef struct {
    NSString             *key;
    CN1MetalGlyphAtlas   *atlas;
    uint64_t              lastUsedTick;
} CN1MetalAtlasCacheEntry;
static CN1MetalAtlasCacheEntry atlasCacheEntries[CN1_METAL_ATLAS_CACHE_MAX];
static int                     atlasCacheCount = 0;
static uint64_t                atlasCacheTick = 0;

@implementation CN1MetalGlyphSlot
- (void)dealloc {
    [_ownTexture release]; _ownTexture = nil;
#ifndef CN1_USE_ARC
    [super dealloc];
#endif
}
@end

@interface CN1MetalGlyphAtlas () {
    NSString                                *_fontKey;
    CTFontRef                                _ctFont;
    BOOL                                     _isColor;
    int                                      _textureWidth;
    int                                      _textureHeight;
    id<MTLTexture>                           _texture;
    NSMutableDictionary<NSNumber *,
                        CN1MetalGlyphSlot *> *_slots;
    int                                      _shelfY;
    int                                      _shelfHeight;
    int                                      _cursorX;
    size_t                                   _ownTextureBytes; // see CN1_METAL_OWN_TEXTURE_BUDGET
}
@end

@implementation CN1MetalGlyphAtlas

+ (nullable instancetype)atlasForFont:(nonnull CN1Font *)font {
    // Build a CTFont from the CN1Font's descriptor (system fonts have private
    // names like ".SFUI-Regular" that CTFontCreateWithName can't resolve) and
    // route through the CTFont path so the CN1Font entry point and the per-run
    // CoreText path share one cache entry per (PostScript name, size).
    CTFontDescriptorRef ctDesc = (__bridge CTFontDescriptorRef)font.fontDescriptor;
    CTFontRef ctFont = CTFontCreateWithFontDescriptor(ctDesc, font.pointSize, NULL);
    if (ctFont == NULL) return nil;
    CN1MetalGlyphAtlas *atlas = [self atlasForCTFont:ctFont];
    CFRelease(ctFont);
    return atlas;
}

// See initWithCTFont: -- one atlas per font SIZE makes the initial dimension a
// per-size cost, not a one-off.
static int cn1AtlasInitialDim(void) {
    static int v = -1;
    if (v < 0) {
        const char *e = getenv("CN1_ATLAS_INITIAL");
        int parsed = e != NULL ? atoi(e) : CN1_METAL_ATLAS_INITIAL_W;
        // Powers of two only, and never above the growth ceiling.
        if (parsed < 64 || parsed > CN1_METAL_ATLAS_MAX_W || (parsed & (parsed - 1)) != 0) {
            parsed = CN1_METAL_ATLAS_INITIAL_W;
        }
        v = parsed;
    }
    return v;
}

+ (nullable instancetype)atlasForCTFont:(nonnull CTFontRef)ctFont {
    if (ctFont == NULL) return nil;
    CFStringRef psName = CTFontCopyPostScriptName(ctFont);
    NSString *key = [NSString stringWithFormat:@"%@|%g",
                     psName ? (__bridge NSString *)psName : @"?",
                     (double)CTFontGetSize(ctFont)];
    if (psName != NULL) CFRelease(psName);

    atlasCacheTick++;
    for (int i = 0; i < atlasCacheCount; i++) {
        if ([atlasCacheEntries[i].key isEqualToString:key]) {
            atlasCacheEntries[i].lastUsedTick = atlasCacheTick;
            return atlasCacheEntries[i].atlas;
        }
    }
    CN1MetalGlyphAtlas *fresh = [[CN1MetalGlyphAtlas alloc] initWithCTFont:ctFont key:key];
    if (fresh == nil) return nil;
    // Note: this file builds without ARC (cn1's iOS port keeps
    // CLANG_ENABLE_OBJC_ARC=NO; see METALView.m's #ifndef CN1_USE_ARC).
    // The static C-struct pointers therefore do NOT auto-retain — we
    // own a strong reference to each cached entry by transferring the
    // alloc/init +1 (for `fresh`) and the [copy] +1 (for `key`)
    // straight into the cache. The previous NSMutableDictionary cache
    // hung on its second lookup because the dictionary itself, created
    // via [NSMutableDictionary dictionary] (autoreleased), was
    // deallocated when the autorelease pool drained between frames.
    int slot;
    if (atlasCacheCount < CN1_METAL_ATLAS_CACHE_MAX) {
        slot = atlasCacheCount++;
    } else {
        // LRU eviction: pick the entry with the smallest lastUsedTick.
        // Skipping this turned every overflow request into a nil return
        // and the calling CN1MetalDrawString silently dropped the string.
        slot = 0;
        uint64_t oldest = atlasCacheEntries[0].lastUsedTick;
        for (int i = 1; i < CN1_METAL_ATLAS_CACHE_MAX; i++) {
            if (atlasCacheEntries[i].lastUsedTick < oldest) {
                oldest = atlasCacheEntries[i].lastUsedTick;
                slot = i;
            }
        }
        // Drop the +1 retains held by the slot before overwriting:
        // key was [key copy] (+1) and atlas was alloc/init (+1). Without
        // releasing them the cache leaks one NSString and one MTLTexture-
        // backed atlas per eviction under MRR.
#ifndef CN1_USE_ARC
        [atlasCacheEntries[slot].key release];
        [atlasCacheEntries[slot].atlas release];
#endif
        atlasCacheEntries[slot].key = nil;
        atlasCacheEntries[slot].atlas = nil;
    }
    atlasCacheEntries[slot].key = [key copy];
    atlasCacheEntries[slot].atlas = fresh;
    atlasCacheEntries[slot].lastUsedTick = atlasCacheTick;
    return fresh;
}

- (instancetype)initWithCTFont:(CTFontRef)ctFont key:(NSString *)key {
    self = [super init];
    if (self == nil) return nil;
    id<MTLDevice> device = CN1MetalDevice();
    if (device == nil) return nil;

    _fontKey = [key copy];
    // Retain the resolved CTFont and use it for BOTH shaping and
    // rasterisation. The caller hands us the exact font CoreText chose for
    // the run (the base text font, or a substituted font such as Apple Color
    // Emoji), so glyph ids always index the font they were shaped against.
    _ctFont = (CTFontRef)CFRetain(ctFont);

    // sbix/COLR fonts (Apple Color Emoji and friends) advertise the colour
    // glyph trait. They have no alpha-coverage outline, so an R8 mask would
    // render garbage / nothing — store premultiplied BGRA instead.
    _isColor = (CTFontGetSymbolicTraits(_ctFont) & kCTFontTraitColorGlyphs) != 0;

    // The cache key is postScriptName|SIZE, so every distinct text size gets its
    // OWN atlas -- and a Material text theme has fifteen-odd sizes across two or
    // three families. Starting each one at 1024x1024 therefore reserved a
    // megabyte per size before a single glyph was rasterised. Start small and let
    // the existing doubling path (growAtlas, up to CN1_METAL_ATLAS_MAX) size each
    // atlas to what its font actually needs. CN1_ATLAS_INITIAL overrides for A/B;
    // pass 1024 to reproduce the old behaviour.
    _textureWidth = cn1AtlasInitialDim();
    _textureHeight = _textureWidth;

    MTLTextureDescriptor *desc = [MTLTextureDescriptor
        texture2DDescriptorWithPixelFormat:(_isColor ? MTLPixelFormatBGRA8Unorm : MTLPixelFormatR8Unorm)
        width:(NSUInteger)_textureWidth
        height:(NSUInteger)_textureHeight
        mipmapped:NO];
    desc.usage = MTLTextureUsageShaderRead;
    _texture = [device newTextureWithDescriptor:desc];
    CN1_TEX_NOTE("glyphAtlasInitial", _texture);
    if (_texture == nil) {
        CFRelease(_ctFont);
        _ctFont = NULL;
        return nil;
    }

    // alloc+init (NOT [NSMutableDictionary dictionary]) so the +1 retain
    // is owned by us and survives the next autorelease pool drain. This
    // file builds without ARC and direct ivar assignment doesn't auto-
    // retain. Same bug as the static atlasCache had — discovered when
    // CI hung at the runs loop in CN1MetalDrawString because slotForGlyph
    // dereferenced a deallocated _slots dictionary.
    _slots = [[NSMutableDictionary alloc] init];
    _shelfY = CN1_METAL_ATLAS_PADDING;
    _shelfHeight = 0;
    _cursorX = CN1_METAL_ATLAS_PADDING;

    return self;
}

- (void)dealloc {
    if (_ctFont != NULL) {
        CFRelease(_ctFont);
        _ctFont = NULL;
    }
    // Non-ARC: release the +1 retains held by these ivars. _fontKey was
    // [key copy] (+1), _texture was [device newTextureWithDescriptor:]
    // (the "new" prefix returns +1), _slots was [[NSMutableDictionary
    // alloc] init] (+1). Without these releases the MTLTexture and slot
    // dictionary leak each time CN1MetalReleaseCaches drops an atlas.
    [_fontKey release]; _fontKey = nil;
    [_texture release]; _texture = nil;
    [_slots release];   _slots = nil;
#ifndef CN1_USE_ARC
    [super dealloc];
#endif
}

- (id<MTLTexture>)texture { return _texture; }
- (int)textureWidth      { return _textureWidth; }
- (int)textureHeight     { return _textureHeight; }
- (BOOL)isColor          { return _isColor; }
- (CTFontRef)ctFont      { return _ctFont; }

- (BOOL)tryGrowAtlas {
    if (_textureWidth >= CN1_METAL_ATLAS_MAX_W && _textureHeight >= CN1_METAL_ATLAS_MAX_H) return NO;
    id<MTLDevice> device = CN1MetalDevice();
    if (device == nil) return NO;

    int newW = MIN(_textureWidth * 2,  CN1_METAL_ATLAS_MAX_W);
    int newH = MIN(_textureHeight * 2, CN1_METAL_ATLAS_MAX_H);

    MTLTextureDescriptor *desc = [MTLTextureDescriptor
        texture2DDescriptorWithPixelFormat:(_isColor ? MTLPixelFormatBGRA8Unorm : MTLPixelFormatR8Unorm)
        width:(NSUInteger)newW height:(NSUInteger)newH mipmapped:NO];
    desc.usage = MTLTextureUsageShaderRead;
    id<MTLTexture> newTex = [device newTextureWithDescriptor:desc];
    CN1_TEX_NOTE("glyphAtlasGrow", newTex);
    if (newTex == nil) return NO;

    // Drop slots; next reference re-rasterises into the larger atlas.
    [_slots removeAllObjects];
    _ownTextureBytes = 0;   // the oversized slots went with them
    _shelfY = CN1_METAL_ATLAS_PADDING;
    _shelfHeight = 0;
    _cursorX = CN1_METAL_ATLAS_PADDING;
#ifndef CN1_USE_ARC
    // Release the previous _texture's +1 retain (held since alloc-init or
    // the previous tryGrowAtlas) before overwriting the ivar with newTex's
    // +1; otherwise every grow leaks the previous atlas texture.
    [_texture release];
#endif
    _texture = newTex;
    _textureWidth = newW;
    _textureHeight = newH;
    return YES;
}

- (CN1MetalGlyphSlot *)slotForGlyph:(CGGlyph)glyph {
    NSNumber *key = @(glyph);
    CN1MetalGlyphSlot *cached = _slots[key];
    if (cached != nil) return cached;

    CGRect bbox = CGRectZero;
    CGSize advance = CGSizeZero;
    CTFontGetBoundingRectsForGlyphs(_ctFont, kCTFontOrientationHorizontal, &glyph, &bbox, 1);
    CTFontGetAdvancesForGlyphs(_ctFont, kCTFontOrientationHorizontal, &glyph, &advance, 1);

    // Empty glyph (space, control char, etc): record zero-width slot so
    // subsequent calls hit the cache fast and DrawString just consumes
    // the advance without emitting a quad.
    if (bbox.size.width <= 0 || bbox.size.height <= 0) {
        CN1MetalGlyphSlot *empty = [[CN1MetalGlyphSlot alloc] init];
        empty.atlasX = 0; empty.atlasY = 0;
        empty.width = 0;  empty.height = 0;
        empty.bearingX = 0; empty.bearingY = 0;
        empty.bboxWidth = 0; empty.bboxHeight = 0;
        _slots[key] = empty;
        [empty autorelease];   // _slots owns it; see the note at the end of this method
        return empty;
    }

    // Reject absurd metrics before any float-to-int conversion: (int)ceilf of
    // NaN, inf or a value past INT_MAX is undefined behaviour in C. No real
    // glyph is a million pixels across, even at the 8x transform cap.
    if (!isfinite(bbox.size.width) || !isfinite(bbox.size.height) ||
        bbox.size.width > 1.0e6 || bbox.size.height > 1.0e6) return nil;
    int gw = (int)ceilf((float)bbox.size.width)  + 2 * CN1_METAL_ATLAS_PADDING;
    int gh = (int)ceilf((float)bbox.size.height) + 2 * CN1_METAL_ATLAS_PADDING;
    // A glyph above the packing cap (large icon-font glyphs, display-size
    // text) is rasterised into a texture of its own. Dropping it, as this
    // once did, left the space reserved and drew nothing (#6393).
    BOOL oversize = (gw > CN1_METAL_ATLAS_GLYPH_MAX || gh > CN1_METAL_ATLAS_GLYPH_MAX);
    // rasterScale maps font pixels to bitmap pixels; 1 unless the glyph is
    // larger than CN1_METAL_GLYPH_RASTER_MAX.
    float rasterScale = 1.0f;
    if (gw > CN1_METAL_GLYPH_RASTER_MAX || gh > CN1_METAL_GLYPH_RASTER_MAX) {
        float longer = (float)MAX(bbox.size.width, bbox.size.height);
        // One pixel of slack below the cap: float rounding can push
        // ceilf(longer * rasterScale) one past the target, and the MIN clamp
        // below would then cut the glyph's last column or row.
        rasterScale = (float)(CN1_METAL_GLYPH_RASTER_MAX - 2 * CN1_METAL_ATLAS_PADDING - 1) / longer;
        gw = MIN(CN1_METAL_GLYPH_RASTER_MAX,
                 (int)ceilf((float)bbox.size.width * rasterScale) + 2 * CN1_METAL_ATLAS_PADDING);
        gh = MIN(CN1_METAL_GLYPH_RASTER_MAX,
                 (int)ceilf((float)bbox.size.height * rasterScale) + 2 * CN1_METAL_ATLAS_PADDING);
    }
    id<MTLTexture> targetTex = nil;
    id<MTLTexture> ownTex = nil;
    size_t ownTexBytes = 0;   // counted only once the slot is stored
    int slotX = 0;
    int slotY = 0;
    if (oversize) {
        id<MTLDevice> device = CN1MetalDevice();
        if (device == nil) return nil;
        MTLTextureDescriptor *desc = [MTLTextureDescriptor
            texture2DDescriptorWithPixelFormat:(_isColor ? MTLPixelFormatBGRA8Unorm : MTLPixelFormatR8Unorm)
            width:(NSUInteger)gw height:(NSUInteger)gh mipmapped:NO];
        desc.usage = MTLTextureUsageShaderRead;
        size_t texBytes = (size_t)gw * (size_t)gh * (_isColor ? 4u : 1u);
        if (_ownTextureBytes + texBytes > CN1_METAL_OWN_TEXTURE_BUDGET) {
            NSMutableArray *drop = [[NSMutableArray alloc] init];
            for (NSNumber *k in _slots) {
                if (_slots[k].ownTexture != nil) [drop addObject:k];
            }
            [_slots removeObjectsForKeys:drop];
            [drop release];
            _ownTextureBytes = 0;
        }
        ownTex = [device newTextureWithDescriptor:desc];
        CN1_TEX_NOTE("glyphOversize", ownTex);
        if (ownTex == nil) return nil;
        ownTexBytes = texBytes;
        targetTex = ownTex;
    } else {
        // Shelf-pack: open a new shelf if current one is too narrow to fit.
        if (_cursorX + gw > _textureWidth - CN1_METAL_ATLAS_PADDING) {
            _shelfY += _shelfHeight + CN1_METAL_ATLAS_PADDING;
            _cursorX = CN1_METAL_ATLAS_PADDING;
            _shelfHeight = 0;
        }
        // Grow while the glyph fails to fit in EITHER dimension. Testing height
        // alone was sufficient only because the atlas used to start at 1024 with
        // glyphs capped at CN1_METAL_ATLAS_GLYPH_MAX (256), so a fresh shelf always
        // had room across and the width test could never fire. At the smaller
        // starting sizes cn1AtlasInitialDim now allows, a glyph can be as wide as
        // the whole atlas -- and without a width test the slot below is handed to
        // replaceRegion: as a region running past the texture edge.
        //
        // tryGrowAtlas drops every slot and resets the shelf cursor to the origin
        // of the new, larger texture, so each iteration re-tests against it and the
        // loop terminates either by fitting or by hitting the growth ceiling.
        while (_cursorX + gw > _textureWidth - CN1_METAL_ATLAS_PADDING ||
               _shelfY + gh > _textureHeight - CN1_METAL_ATLAS_PADDING) {
            if (![self tryGrowAtlas]) {
                return nil;
            }
        }
        if (gh > _shelfHeight) _shelfHeight = gh;

        slotX = _cursorX;
        slotY = _shelfY;
        _cursorX += gw + CN1_METAL_ATLAS_PADDING;
        // Read _texture only now: tryGrowAtlas above releases the texture it
        // replaces, so a pointer taken before the loop is freed by the time the
        // glyph is written into it. That was a SIGSEGV in replaceRegion: on the
        // first glyph that grew the atlas (tvOS, CssGradientsScreenshotTest),
        // and the port's signal handler then re-ran the faulting instruction
        // forever on the main thread.
        targetTex = _texture;
    }

    // Rasterise into a local buffer. Monochrome fonts use DeviceGray +
    // kCGImageAlphaNone + white fill: CTFontDrawGlyphs paints the glyph paths
    // white (0xff in R8) on black, sampled as alpha coverage by
    // cn1_fs_alpha_mask. Colour fonts (emoji) use premultiplied BGRA so the
    // glyph's own colours land in the atlas — the byte order
    // (byteOrder32Little | alphaPremultipliedFirst → B,G,R,A in memory)
    // matches MTLPixelFormatBGRA8Unorm, the same combo
    // CN1MetalTextureFromUIImage / the mutable-image readback use.
    //
    // Y-up CG default: drawing the glyph at user origin
    // (padding - bearingX, padding - bearingY) places the bbox at user
    // x ∈ [padding, padding + bbox.width], y ∈ [padding, padding + bbox.height].
    // Memory layout (Apple bitmap convention: memory_row_0 at TOP of bitmap)
    // maps user-y=padding+bbox.height → memory_row_(padding-1) and
    // user-y=padding → memory_row_(gh-1-padding); i.e. the glyph occupies
    // memory rows [padding-1 .. gh-1-padding] right-side-up. memory_row_0
    // is the TOP padding band, memory_row_(gh-1) the BOTTOM padding band.
    int bytesPerPixel = _isColor ? 4 : 1;
    size_t bytesPerRow = (size_t)gw * (size_t)bytesPerPixel;
    void *pixels = calloc((size_t)gh * bytesPerRow, 1);
    if (pixels == NULL) {
        [ownTex release];
        return nil;
    }
    CGColorSpaceRef cs = _isColor ? CGColorSpaceCreateDeviceRGB()
                                  : CGColorSpaceCreateDeviceGray();
    CGBitmapInfo bitmapInfo = _isColor
        ? (CGBitmapInfo)(kCGBitmapByteOrder32Little | kCGImageAlphaPremultipliedFirst)
        : (CGBitmapInfo)kCGImageAlphaNone;
    CGContextRef ctx = CGBitmapContextCreate(pixels, (size_t)gw, (size_t)gh, 8,
                                             bytesPerRow, cs,
                                             bitmapInfo);
    CGColorSpaceRelease(cs);
    if (ctx == NULL) {
        free(pixels);
        [ownTex release];
        return nil;
    }
    if (!_isColor) {
        // Tint only matters for the monochrome path; colour glyphs carry
        // their own colours and ignore the fill.
        CGContextSetGrayFillColor(ctx, 1.0, 1.0);
    }

    // Under a rasterScale the context is scaled, so the origin is expressed
    // in font pixels: the padding band stays exactly one BITMAP pixel.
    if (rasterScale != 1.0f) {
        CGContextScaleCTM(ctx, rasterScale, rasterScale);
    }
    CGPoint origin = CGPointMake((CGFloat)CN1_METAL_ATLAS_PADDING / rasterScale - bbox.origin.x,
                                 (CGFloat)CN1_METAL_ATLAS_PADDING / rasterScale - bbox.origin.y);
    // Monochrome glyphs go through the CGFont path rather than CTFontDrawGlyphs.
    // CTFontDrawGlyphs checks every draw for glyphs that overlap in a connected
    // script, and the first time it does that for a font it loads the font's
    // design-language metadata: 10-13ms on the main thread inside the first frame
    // of a macOS launch, measured on every run, for text that has no connected
    // script in it. CGContextShowGlyphsAtPositions rasterises through the same
    // renderer without the check -- byte-identical coverage across 27 fonts and
    // ~3.8M pixels (system weights and italics, Helvetica, Times, Menlo, the
    // Material icon font, six Google fonts), and the first frame 12ms sooner.
    // A font with its own matrix (a synthetic oblique) is the one case that did
    // not match, because the matrix then also moves the glyph origin, so it
    // keeps CTFontDrawGlyphs, as do colour glyphs.
    if (!_isColor && CGAffineTransformIsIdentity(CTFontGetMatrix(_ctFont))) {
        CGFontRef cgFont = CTFontCopyGraphicsFont(_ctFont, NULL);
        CGContextSetFont(ctx, cgFont);
        CGContextSetFontSize(ctx, CTFontGetSize(_ctFont));
        CGContextShowGlyphsAtPositions(ctx, &glyph, &origin, 1);
        CGFontRelease(cgFont);
    } else {
        CTFontDrawGlyphs(_ctFont, &glyph, &origin, 1, ctx);
    }
    CGContextRelease(ctx);

    [targetTex replaceRegion:MTLRegionMake2D((NSUInteger)slotX, (NSUInteger)slotY,
                                            (NSUInteger)gw, (NSUInteger)gh)
                mipmapLevel:0
                  withBytes:pixels
                bytesPerRow:bytesPerRow];
    free(pixels);

    CN1MetalGlyphSlot *slot = [[CN1MetalGlyphSlot alloc] init];
    slot.atlasX = slotX;
    slot.atlasY = slotY;
    slot.width = gw;
    slot.height = gh;
    slot.bearingX = (float)bbox.origin.x;
    slot.bearingY = (float)bbox.origin.y;
    slot.bboxWidth = (float)bbox.size.width;
    slot.bboxHeight = (float)bbox.size.height;
    slot.rasterScale = rasterScale;
    if (ownTex != nil) {
        slot.ownTexture = ownTex;   // retained by the property
        _ownTextureBytes += ownTexBytes;
        [ownTex release];           // drop the +1 from newTextureWithDescriptor:
    }
    _slots[key] = slot;
    // MRC: _slots retains the slot, so the +1 from alloc above must be given
    // up or the slot can never be freed. It was not, and every slot leaked.
    // That cost a few bytes per glyph until oversized glyphs got a texture of
    // their own (a slot holds it via ownTexture): then the budget eviction
    // above removed slots from _slots and freed nothing, display-size text on
    // tvOS piled up GPU memory, and the hosted runner was lost inside the
    // tvOS suite on every run. autorelease rather than release, because a
    // caller drawing a string keeps this pointer while it asks for the next
    // glyph, and that request may evict this one; the pool drains between
    // frames.
    [slot autorelease];
    return slot;
}

@end

// Drop every cached atlas. Called by CN1MetalReleaseCaches on
// UIApplicationDidReceiveMemoryWarning. Each entry's key (NSString,
// retained via [copy]) and atlas (CN1MetalGlyphAtlas, retained via the
// alloc/init +1 transferred in atlasForFont:) own +1 retains under
// MRR; release them explicitly. Subsequent lookups re-create on demand.
void CN1MetalGlyphAtlasReleaseAll(void) {
    for (int i = 0; i < atlasCacheCount; i++) {
        [atlasCacheEntries[i].key release];
        [atlasCacheEntries[i].atlas release];
        atlasCacheEntries[i].key = nil;
        atlasCacheEntries[i].atlas = nil;
    }
    atlasCacheCount = 0;
}

#endif // CN1_USE_METAL

#else
// Compiled out on watchOS: this file is Metal / UIKit-only and the watch
// slice renders through the Core Graphics backend instead. The typedef keeps the
// translation unit non-empty, which ISO C requires.
typedef int cn1_cn1metalglyphatlas_unused_on_watch;
#endif // !TARGET_OS_WATCH
