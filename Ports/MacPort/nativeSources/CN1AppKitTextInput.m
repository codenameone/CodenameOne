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
#import "CN1MacTextInput.h"
#import "CN1MacHost.h"
#include "cn1_globals.h"
#include "java_lang_String.h"

// Defined in the shared IOSNative.m: hands a text edit back to
// IOSImplementation.editingUpdate, which is where every Apple port's editing
// round trip lands.
extern void stringEdit(int finished, int cursorPos, NSString *text);

/*
 * The pure-editor callbacks. Declared here rather than pulled from a header
 * because ParparVM names them by their full Java signature and there is no
 * header for generated symbols; IOSImplementation.tiKeepNativeCallbacksAlive
 * already holds a reachable reference to every one of them, which is what stops
 * the dead-code pass dropping a method only C calls.
 */
extern void com_codename1_impl_ios_IOSImplementation_tiReplaceRange___int_int_java_lang_String_int(
        CODENAME_ONE_THREAD_STATE, JAVA_INT start, JAVA_INT end, JAVA_OBJECT text, JAVA_INT seq);
extern void com_codename1_impl_ios_IOSImplementation_tiSetSelection___int_int_int(
        CODENAME_ONE_THREAD_STATE, JAVA_INT start, JAVA_INT end, JAVA_INT seq);
extern void com_codename1_impl_ios_IOSImplementation_tiSetComposing___java_lang_String_int_int(
        CODENAME_ONE_THREAD_STATE, JAVA_OBJECT text, JAVA_INT rel, JAVA_INT seq);
extern void com_codename1_impl_ios_IOSImplementation_tiFinishComposing___int(
        CODENAME_ONE_THREAD_STATE, JAVA_INT seq);
extern void com_codename1_impl_ios_IOSImplementation_tiEditorAction___int(
        CODENAME_ONE_THREAD_STATE, JAVA_INT action);

extern JAVA_VOID com_codename1_impl_ios_IOSImplementation_tiPublishGeometry___int_boolean(CODENAME_ONE_THREAD_STATE, JAVA_INT captureId, JAVA_BOOLEAN accepted);

/// Reports one replacement to the pure editor. No-op for the legacy path, whose
/// edits travel as a whole-document stringEdit instead.
void CN1MacTextInputNotifyReplace(NSRange range, NSString *text) {
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    if (!session.pureEditor) {
        return;
    }
    struct ThreadLocalData *threadStateData = getThreadLocalData();
    com_codename1_impl_ios_IOSImplementation_tiReplaceRange___int_int_java_lang_String_int(
            threadStateData, (JAVA_INT)range.location, (JAVA_INT)NSMaxRange(range),
            fromNSString(threadStateData, text != nil ? text : @""),
            (JAVA_INT)[session nextEditSeq]);
}

void CN1MacTextInputNotifySelection(NSRange sel) {
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    if (!session.pureEditor) {
        return;
    }
    NSUInteger anchor = session.selectionAnchor;
    if (anchor != sel.location && anchor != NSMaxRange(sel)) {
        anchor = sel.location;
    }
    NSUInteger focus = anchor == sel.location ? NSMaxRange(sel) : sel.location;
    session.selectionAnchor = anchor;
    com_codename1_impl_ios_IOSImplementation_tiSetSelection___int_int_int(
            CN1_THREAD_GET_STATE_PASS_ARG (JAVA_INT)anchor, (JAVA_INT)focus,
            (JAVA_INT)[session nextEditSeq]);
}

void CN1MacTextInputNotifyComposing(NSString *text, NSInteger rel) {
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    if (!session.pureEditor) {
        return;
    }
    struct ThreadLocalData *threadStateData = getThreadLocalData();
    com_codename1_impl_ios_IOSImplementation_tiSetComposing___java_lang_String_int_int(
            threadStateData, fromNSString(threadStateData, text != nil ? text : @""),
            (JAVA_INT)rel, (JAVA_INT)[session nextEditSeq]);
}

void CN1MacTextInputNotifyFinishComposing(void) {
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    if (!session.pureEditor) {
        return;
    }
    com_codename1_impl_ios_IOSImplementation_tiFinishComposing___int(
            CN1_THREAD_GET_STATE_PASS_ARG (JAVA_INT)[session nextEditSeq]);
}

/// The Return / action key, which is how a single-line pure editor learns the
/// user is done. tiEditorAction rather than tiKeyCommand: the former is the
/// editor-action channel, the latter is for caret and editing key commands.
void CN1MacTextInputNotifyEditorAction(void) {
    com_codename1_impl_ios_IOSImplementation_tiEditorAction___int(
            CN1_THREAD_GET_STATE_PASS_ARG
            (JAVA_INT)[CN1MacTextInputSession sharedSession].actionType);
}

@implementation CN1MacTextInputSession {
    int editSeq;
    int pendingEditorCommand;
    int deferredEditGeneration;
    NSMutableArray *deferredEdits;
    /// Bumped by every start, so a teardown queued by the previous session can
    /// tell that the singleton has since been rebound to a different editor.
    int sessionGeneration;
    /// Non-zero while such a superseded teardown is inside discardMarkedText.
    /// A counter rather than a flag because the callbacks it guards are
    /// re-entrant through the input context.
    int supersededDiscardDepth;
}

+ (instancetype)sharedSession {
    static CN1MacTextInputSession *shared = nil;
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        shared = [[CN1MacTextInputSession alloc] init];
    });
    return shared;
}

// All queue access is on AppKit's main thread. A replaced/stopped session drops
// its delayed edits instead of replaying them into another document.
- (void)resetDeferredEditsIfNeeded {
    if (!self.active || deferredEditGeneration != sessionGeneration) {
        pendingEditorCommand = 0;
        [deferredEdits removeAllObjects];
        deferredEditGeneration = sessionGeneration;
    }
}

- (BOOL)deferNativeEdit:(void (^)(void))edit {
    [self resetDeferredEditsIfNeeded];
    if (pendingEditorCommand == 0) {
        return NO;
    }
    if (deferredEdits == nil) { deferredEdits = [[NSMutableArray alloc] init]; }
    void (^saved)(void) = [edit copy];
    [deferredEdits addObject:saved];
#if !__has_feature(objc_arc)
    [saved release];
#endif
    return YES;
}

- (int)beginEditorCommand {
    [self resetDeferredEditsIfNeeded];
    pendingEditorCommand = [self nextEditSeq];
    return pendingEditorCommand;
}

- (void)completeEditorCommand:(int)sequence {
    [self resetDeferredEditsIfNeeded];
    if (pendingEditorCommand != sequence) { return; }
    pendingEditorCommand = 0;
    while (deferredEdits.count > 0 && pendingEditorCommand == 0 && self.active) {
        void (^edit)(void) = [deferredEdits[0] copy];
        [deferredEdits removeObjectAtIndex:0];
        edit();
#if !__has_feature(objc_arc)
        [edit release];
#endif
        [self resetDeferredEditsIfNeeded];
    }
}

- (instancetype)init {
    self = [super init];
    if (self != nil) {
        _text = @"";
        _selectedRange = NSMakeRange(0, 0);
        _markedRange = NSMakeRange(NSNotFound, 0);
        _caretRect = CGRectZero;
        _editorBounds = CGRectZero;
    }
    return self;
}

/// The owner named by the Java side for the session about to start, or nil when
/// nothing named one and the key window is the best guess available.
static NSView *cn1PendingTextOwner = nil;

void CN1MacTextInputSetPendingOwner(NSView *view) {
    cn1PendingTextOwner = view;
}

- (void)startWithText:(NSString *)initialText
             selStart:(NSInteger)selStart
               selEnd:(NSInteger)selEnd
            multiline:(BOOL)multiline {
    // Whose window this session belongs to, captured now because now is when it
    // is knowable: the field being edited is in the window the user just focused
    // to reach it, so that window is key. Recorded rather than inferred later,
    // since making another window key is exactly the event that used to steal
    // the session.
    if (cn1PendingTextOwner != nil) {
        // Named by the caller, which is the only thing that knows the answer when
        // the editor was opened programmatically on a window that is not key.
        self.ownerView = cn1PendingTextOwner;
        cn1PendingTextOwner = nil;
    } else {
        NSWindow *keyWindow = [NSApp keyWindow];
        self.ownerView = keyWindow != nil ? keyWindow.contentView
                                          : [CN1MacHost sharedHost].renderingView;
    }
    self.text = initialText != nil ? initialText : @"";
    NSInteger len = (NSInteger)self.text.length;
    // The framework can hand over a selection recorded against text it has since
    // changed, so clamp rather than trust it -- an out of range NSRange is a
    // crash, not a wrong caret.
    selStart = MIN(MAX(selStart, 0), len);
    selEnd = MIN(MAX(selEnd, 0), len);
    self.selectionAnchor = selStart;
    self.selectedRange = NSMakeRange(MIN(selStart, selEnd), MAX(selStart, selEnd) - MIN(selStart, selEnd));
    self.markedRange = NSMakeRange(NSNotFound, 0);
    self.multiline = multiline;
    _active = YES;
    sessionGeneration++;

    dispatch_async(dispatch_get_main_queue(), ^{
        [self resetDeferredEditsIfNeeded];
        // The window the editing started in, not always the main one. Editing a
        // component in a secondary NSWindow used to make the MAIN host's view
        // first responder, which took key focus away from the window the user
        // was typing in and routed every subsequent keystroke to the wrong one.
        //
        // Chosen by conformance rather than by class: the thing that has to
        // become first responder is whatever can receive text input, and asking
        // that question directly needs no import of the view's header.
        // The view this session was bound to, not whichever window is key. The
        // owner was resolved when the session started -- from the window the
        // caller named, or the key window when nobody named one -- and picking
        // the key window again here handed first responder to a view that then
        // REFUSED the session, because METALView only accepts text input when it
        // owns it. The field would have received nothing at all.
        NSView *view = self.ownerView;
        if (view == nil
                || ![view conformsToProtocol:@protocol(NSTextInputClient)]) {
            view = [CN1MacHost sharedHost].renderingView;
        }
        [view.window makeFirstResponder:view];
    });
}

- (void)stop {
    if (!_active) {
        return;
    }
    _active = NO;
    self.markedRange = NSMakeRange(NSNotFound, 0);
    // The generation this teardown belongs to. The discard has to be deferred
    // -- discardMarkedText is main-queue only and stop is called from the EDT
    // -- and a startTextInput for the next editor can land in the gap,
    // rebinding this singleton before the block runs. Moving focus straight
    // from one pure editor to another while an input method is composing does
    // exactly that.
    //
    // The discard still has to happen: first responder does not change between
    // two editors sharing a rendering view, so nothing else tells the input
    // method to abandon the old composition. What must not happen is reporting
    // it, because the client callbacks resolve through the singleton and would
    // finish the composition of whichever editor now owns it.
    int teardownGeneration = sessionGeneration;
    dispatch_async(dispatch_get_main_queue(), ^{
        [self resetDeferredEditsIfNeeded];
        BOOL superseded = sessionGeneration != teardownGeneration;
        if (!superseded) {
            [[NSTextInputContext currentInputContext] discardMarkedText];
            return;
        }
        // @finally because the counter failing to unwind is worse than what
        // would raise: it is not scoped to this teardown, it is permanent, and
        // what it suppresses is every later composition report -- an input
        // method that silently stops working for the rest of the process.
        supersededDiscardDepth++;
        @try {
            [[NSTextInputContext currentInputContext] discardMarkedText];
        } @finally {
            supersededDiscardDepth--;
        }
    });
}

- (BOOL)discardingSupersededComposition {
    return supersededDiscardDepth > 0;
}

- (int)nextEditSeq {
    if (self.pureEditor) {
        com_codename1_impl_ios_IOSImplementation_tiPublishGeometry___int_boolean(CN1_THREAD_GET_STATE_PASS_ARG 0, JAVA_FALSE);
    }
    return ++editSeq;
}

- (int)currentEditSeq {
    return editSeq;
}

- (int)currentSessionGeneration {
    return sessionGeneration;
}

- (void)commitFinished:(BOOL)finished {
    if (self.pureEditor) {
        // The pure editor has already been told about the edit itself, operation
        // by operation, through the ti* callbacks. stringEdit would reach
        // editingUpdate, which only ever touches currentEditing -- null on this
        // path -- so it is not merely redundant here, it is the whole reason a
        // pure editor typed nothing.
        //
        // "finished" still has to travel: it is how a single-line editor learns
        // the user pressed Return.
        if (finished) {
            CN1MacTextInputNotifyEditorAction();
        }
        return;
    }
    stringEdit(finished ? 1 : 0, (int)NSMaxRange(self.selectedRange), self.text);
}

@end

JAVA_VOID com_codename1_impl_ios_IOSNative_setTextInputBounds___int_int_int_int(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject, JAVA_INT x, JAVA_INT y, JAVA_INT w, JAVA_INT h) {
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    session.editorBounds = CGRectMake(x, y, w, h);
}

JAVA_VOID com_codename1_impl_ios_IOSNative_startTextInput___int_boolean_boolean_boolean_java_lang_String_int_int_int_int(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject, JAVA_INT constraint, JAVA_BOOLEAN autoCorrect, JAVA_BOOLEAN autoCapitalize, JAVA_BOOLEAN multiline, JAVA_OBJECT initialText, JAVA_INT selStart, JAVA_INT selEnd, JAVA_INT actionType, JAVA_INT captureId) {
    // autoCorrect / autoCapitalize / constraint have no AppKit equivalent for a
    // custom drawn surface: correction and capitalization are a system wide
    // input source behaviour rather than a per field one. They are accepted and
    // ignored so the shared Java side needs no macOS special case.
    //
    // actionType is NOT ignored. What macOS cannot do is relabel the return key;
    // what the client asked for still decides what pressing it MEANS, and
    // reporting DEFAULT for a session that asked for SEARCH ran the wrong
    // handler.
    [CN1MacTextInputSession sharedSession].actionType = (int)actionType;
    NSString *initial = initialText != JAVA_NULL
        ? toNSString(CN1_THREAD_GET_STATE_PASS_ARG initialText)
        : @"";
    // The pure editor engine's entry point. editStringAt, below, is the legacy
    // TextField/TextArea one, and the two report to different Java callbacks.
    [CN1MacTextInputSession sharedSession].pureEditor = YES;
    // No limit: the pure editor owns its own document and enforces whatever
    // limit it has there.
    [CN1MacTextInputSession sharedSession].maxSize = 0;
    // And no inherited clipboard block. The session is a singleton, so a legacy
    // TextField that was opened with blockCopyPaste left the flag set and the
    // next pure editor -- an unrelated component that never asked for it --
    // came up with copy, cut and paste refused. Every per-component field this
    // path does not set has to be cleared here for the same reason.
    [CN1MacTextInputSession sharedSession].blockCopyPaste = NO;
    [[CN1MacTextInputSession sharedSession] startWithText:initial
                                                selStart:selStart
                                                  selEnd:selEnd
                                               multiline:multiline != 0];
    dispatch_async(dispatch_get_main_queue(), ^{
        com_codename1_impl_ios_IOSImplementation_tiPublishGeometry___int_boolean(CN1_THREAD_GET_STATE_PASS_ARG captureId, JAVA_TRUE);
    });
}

JAVA_VOID com_codename1_impl_ios_IOSNative_stopTextInput__(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject) {
    [[CN1MacTextInputSession sharedSession] stop];
}

JAVA_VOID com_codename1_impl_ios_IOSNative_updateTextInputState___java_lang_String_int_int_int_int_int_int_int_int(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject, JAVA_OBJECT text, JAVA_INT selStart, JAVA_INT selEnd, JAVA_INT caretX, JAVA_INT caretY, JAVA_INT caretW, JAVA_INT caretH, JAVA_INT seq, JAVA_INT captureId) {
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    NSString *snapshot = text != JAVA_NULL
        ? toNSString(CN1_THREAD_GET_STATE_PASS_ARG text) : nil;
    int generation = [session currentSessionGeneration];
    // AppKit mutates the shadow on the main thread. Check the generation and
    // apply the echo on that same queue: checking on the EDT left a window in
    // which a keystroke could advance the shadow before this older push wrote
    // it back, even though its sequence check had passed.
    dispatch_async(dispatch_get_main_queue(), ^{
        if (!session.active || !session.pureEditor
                || generation != [session currentSessionGeneration]) {
            com_codename1_impl_ios_IOSImplementation_tiPublishGeometry___int_boolean(CN1_THREAD_GET_STATE_PASS_ARG captureId, JAVA_FALSE);
            return;
        }
        // The caret geometry is taken from every push, stale or not: it is where the
        // framework last drew the caret and an input method needs somewhere to put
        // its candidate window.
        session.caretRect = CGRectMake(caretX, caretY, caretW, caretH);
        // The TEXT and the selection are not, when the echo is stale. Java echoes
        // the sequence of the edit it applied, and a push for edit N that arrives
        // after the user has already typed N+1 would otherwise overwrite the newer
        // native text -- and the next keystroke would then be applied to a document
        // the user has moved past, losing or misplacing what they typed. The UIKit
        // path drops the same echo for the same reason.
        if (seq != (JAVA_INT)[session currentEditSeq]) {
            com_codename1_impl_ios_IOSImplementation_tiPublishGeometry___int_boolean(CN1_THREAD_GET_STATE_PASS_ARG captureId, JAVA_FALSE);
            return;
        }
        if (session.markedRange.location != NSNotFound) {
            // Mid composition the input method owns the text. Taking the
            // framework's copy back here would drop the marked run and make the
            // composition look like it did nothing.
            com_codename1_impl_ios_IOSImplementation_tiPublishGeometry___int_boolean(CN1_THREAD_GET_STATE_PASS_ARG captureId, JAVA_FALSE);
            return;
        }
        if (snapshot != nil) {
            session.text = snapshot;
        }
        NSInteger len = (NSInteger)session.text.length;
        NSInteger start = MIN(MAX((NSInteger)selStart, 0), len);
        NSInteger end = MIN(MAX((NSInteger)selEnd, 0), len);
        session.selectionAnchor = start;
        session.selectedRange = NSMakeRange(MIN(start, end), MAX(start, end) - MIN(start, end));
        com_codename1_impl_ios_IOSImplementation_tiPublishGeometry___int_boolean(CN1_THREAD_GET_STATE_PASS_ARG captureId, JAVA_TRUE);
        [session completeEditorCommand:(int)seq];
    });
}

/// Pushes the framework's text into the live session without disturbing the
/// caret any more than it has to. Called from the shared
/// updateNativeEditorText native, which on the UIKit ports writes into a
/// UITextView standing beside the rendering surface; here the surface is the
/// editor, so there is nowhere else for the text to go.
void CN1MacTextInputSetText(NSString *text) {
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    if (!session.active || text == nil) {
        return;
    }
    if (session.markedRange.location != NSNotFound) {
        // Mid composition the input method owns the text; see the matching
        // guard in updateTextInputState.
        return;
    }
    if ([text isEqualToString:session.text]) {
        return;
    }
    NSUInteger caret = MIN(NSMaxRange(session.selectedRange), text.length);
    session.text = text;
    session.selectedRange = NSMakeRange(caret, 0);
}

/// TextArea.selectAll() reaching the live session. Hopped to the main queue, after the
/// session start the same editString queued there, so the start's caret-at-end does not
/// undo it.
JAVA_VOID com_codename1_impl_mac_MacNative_macTextInputSelectAll__(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject) {
    dispatch_async(dispatch_get_main_queue(), ^{
        CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
        if (!session.active || session.markedRange.location != NSNotFound) {
            return;
        }
        session.selectionAnchor = 0;
        session.selectedRange = NSMakeRange(0, session.text.length);
        CN1MacTextInputNotifySelection(session.selectedRange);
    });
}

/// The live session's selection, start in the high word and end in the low; -1 without one.
JAVA_LONG com_codename1_impl_mac_MacNative_macTextInputSelection___R_long(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT __cn1ThisObject) {
    // The session is written on the main thread only, so it is read there too: read from
    // the VM thread, active and selectedRange could come from two different states. The
    // wait is the same one cn1OnMain makes for every AppKit getter in this port, and the
    // main thread never waits on the EDT, so it cannot deadlock. Being FIFO on the main
    // queue, it also observes a selectAll / setText this thread queued before it.
    __block JAVA_LONG result = -1;
    dispatch_block_t read = ^{
        CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
        if (session.active) {
            NSRange r = session.selectedRange;
            result = (((JAVA_LONG)r.location) << 32) | (JAVA_LONG)NSMaxRange(r);
        }
    };
    if ([NSThread isMainThread]) {
        read();
    } else {
        // Marked inactive for the wait, as CN1MacTray.m does, so a collection does not wait for
        // this thread. The block touches only C locals, never a Java object.
        CN1_YIELD_THREAD;
        dispatch_sync(dispatch_get_main_queue(), read);
        CN1_RESUME_THREAD;
    }
    return result;
}

/// Starts an editing session for the legacy TextField / TextArea path.
///
/// Called from the shared editStringAt native. Unlike startTextInput, which the
/// pure editor engine drives with an explicit selection, this one is handed only
/// the text -- so the caret goes to the end, which is where a Mac puts it when a
/// field takes focus by being clicked into rather than tabbed into.
void CN1MacTextInputBegin(NSString *text, BOOL multiline, CGRect bounds, int maxSize,
                          BOOL blockCopyPaste) {
    CN1MacTextInputSession *session = [CN1MacTextInputSession sharedSession];
    NSString *initial = text != nil ? text : @"";
    session.pureEditor = NO;
    // The legacy TextField/TextArea path carries no action, so Return means the
    // default. Reset rather than left standing: the session is shared, and a
    // SEARCH field edited before this one would otherwise lend it its action.
    session.actionType = 0;
    session.blockCopyPaste = blockCopyPaste;
    // Carried into the session because nothing downstream enforces it: an
    // over-long value reaches TextArea.setText(), which raises maxSize to fit
    // rather than refusing, so the configured limit is gone for good.
    session.maxSize = maxSize > 0 ? (NSUInteger)maxSize : 0;
    session.editorBounds = bounds;
    // A caret rectangle is needed before the first updateTextInputState arrives,
    // or an input method opened on the first keystroke has nowhere to put its
    // candidate window. The editor's own top left is the honest guess.
    session.caretRect = CGRectMake(bounds.origin.x, bounds.origin.y, 1, bounds.size.height);
    [session startWithText:initial
                  selStart:(NSInteger)initial.length
                    selEnd:(NSInteger)initial.length
                 multiline:multiline];
}
