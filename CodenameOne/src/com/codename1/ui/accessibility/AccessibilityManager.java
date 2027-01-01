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
package com.codename1.ui.accessibility;

import com.codename1.components.Switch;
import com.codename1.ui.Button;
import com.codename1.ui.CheckBox;
import com.codename1.ui.Component;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Desktop;
import com.codename1.ui.Dialog;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Label;
import com.codename1.ui.RadioButton;
import com.codename1.ui.Slider;
import com.codename1.ui.Window;
import com.codename1.ui.Tabs;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.TextHolder;
import com.codename1.ui.TextInputClient;
import com.codename1.ui.TopLevelContainer;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.table.Table;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Builds, caches, diffs, and dispatches actions for the portable semantic tree.
///
/// The tree is always constructed on the Codename One EDT. Native ports read the
/// last immutable snapshot and post actions through {@link #performAction(long, String, Object)},
/// so native accessibility threads never synchronously enter application code.
public final class AccessibilityManager {
    public static final int CHANGE_STRUCTURE = 1;
    public static final int CHANGE_CONTENT = 2;
    public static final int CHANGE_STATE = 4;
    public static final int CHANGE_VALUE = 8;
    public static final int CHANGE_BOUNDS = 16;
    public static final int CHANGE_FOCUS = 32;
    public static final int CHANGE_ACTIONS = 64;
    public static final int CHANGE_LIVE_REGION = 128;
    public static final int CHANGE_PANE = 256;
    public static final int CHANGE_ALL = 0x7fffffff;

    private static final AccessibilityManager INSTANCE = new AccessibilityManager();
    private long nextId = 1;
    private long generation;
    private boolean refreshScheduled;
    /// The root currently being walked, so the walk cannot dirty the tree it is itself
    /// producing. Describing a component asks it what it says, and some of those
    /// questions mutate: `List.getAccessibilityItemText` runs the shared cell renderer,
    /// whose `setText`/`setIcon` invalidate accessibility in turn. Left alone that is a
    /// fixed point with no fixed point -- every pass marks its own result stale and
    /// queues another, which on a port that projects eagerly never stops.
    ///
    /// Only this root is exempt. An invalidation naming a *different* surface during the
    /// walk is real news -- it cannot have been produced by the tree being built -- and
    /// is queued as usual, which is what keeps a second window from going stale behind
    /// a refresh of the first.
    private Container buildingRoot;
    /// The nodes of the topmost modal layer the walk met -- an open side menu -- or null.
    /// When there is one the tree is that layer alone: the screen under a drawer kept its
    /// nodes, at bounds the drawer covers, and a swipe past the last item of the menu
    /// walked into the sheet it covered.
    private List<BuildNode> modalLayer;
    /// The labels the walk found naming another node -- "Opacity" over its slider. The control
    /// says the name, so the label's own node is dropped: every labelled control of a form was
    /// read twice, "Opacity", then "Opacity, 100 percent".
    // the labels that name something, each with what it names
    private List<Component[]> captions;
    private int pendingChanges = CHANGE_ALL;
    /// The root the cached snapshot describes. A `Container` rather than a `Form`,
    /// because a `com.codename1.ui.Window` is a root in its own right.
    private Container snapshotRoot;

    /// Snapshots for roots other than the most recent one, so a screen reader moving
    /// between two windows does not rebuild both trees on every hop. Bounded, and
    /// cleared whole by `#invalidate(Component, int)` -- staleness is tracked per root,
    /// because per root dirtiness is a second thing to get wrong.
    private final LinkedHashMap<Container, AccessibilityTreeSnapshot> snapshotsByRoot =
            new LinkedHashMap<Container, AccessibilityTreeSnapshot>();

    /// How many roots' snapshots to keep.
    private static final int MAX_CACHED_ROOTS = 8;

    /// Roots invalidated since the pending refresh was scheduled, all of which it has
    /// to rebuild rather than only the one that scheduled it.
    /// The roots waiting to be rebuilt, each with the changes recorded against it.
    ///
    /// Per root rather than one shared mask: the mask is handed to the port with the
    /// surface it describes, and a port acts on the bits. On iOS a pane change is a
    /// screen-change notification, so forwarding the union to every queued surface moved
    /// the reader's focus on a window where nothing of the sort had happened. Ordered,
    /// so surfaces are still rebuilt in the order they went stale.
    private final LinkedHashMap<Container, Integer> pendingRoots =
            new LinkedHashMap<Container, Integer>();

    /// Whether a mutation with no resolvable surface is waiting for the refresh. Not
    /// the same as an empty queue, which is also what disposing every queued root
    /// leaves behind.
    private boolean pendingRootlessRefresh;

    /// The cached roots whose trees are stale.
    ///
    /// Staleness used to be one flag for the whole manager, which is wrong the moment
    /// there is more than one surface: invalidating one root and then rebuilding
    /// another cleared it, and the first root's cached tree was handed back as though
    /// it were current. A rebuild clears only the root it rebuilt.
    private final ArrayList<Container> dirtyRoots = new ArrayList<Container>();

    /// Queues every surface known to be alive, so the refresh rebuilds all of them
    /// rather than picking one.
    ///
    /// Its own method rather than inline in `#invalidate(Component, int)`: the loop
    /// walks a generic collection, and the compiler's cast for that would sit inside
    /// that method's catch of Throwable -- which ParparVM does not raise for a failed
    /// cast, so the repository's cast-semantics gate rejects it.
    private void queueEveryLiveRoot(int changeType) {
        for (Container root : snapshotsByRoot.keySet()) {
            queueRoot(root, changeType);
        }
        // The open windows, not only the ones already described. A cache holds what has
        // been asked for, and the moment this exists to serve -- assistive technology
        // starting after an application has opened several windows -- is exactly the
        // moment nothing has been. Taking the cache as the census left every one of
        // those windows empty until something in it happened to change.
        if (Desktop.isSupported()) {
            Window[] open = Desktop.getInstance().getWindows();
            for (Window w : open) {
                queueRoot(w, changeType);
            }
        }
        // The main form as well as the focused surface. When a window has focus these
        // are two different things, and the form behind it is no less live for it.
        Form main = Display.getInstance().getCurrent();
        if (main != null) {
            queueRoot(main, changeType);
        }
        TopLevelContainer current = CN.getCurrentTopLevel();
        Container currentRoot = current == null ? null : current.asContainer();
        if (currentRoot != null) {
            queueRoot(currentRoot, changeType);
        }
    }

    /// Records a change against a root, keeping whatever was already recorded for it.
    ///
    /// #### Parameters
    ///
    /// - `root`: the surface that changed
    ///
    /// - `changeType`: the bits to add to its mask
    private void queueRoot(Container root, int changeType) {
        Integer existing = pendingRoots.get(root);
        pendingRoots.put(root, Integer.valueOf(
                existing == null ? changeType : existing.intValue() | changeType));
    }

    /// How many roots are currently recorded as stale.
    ///
    /// #### Returns
    ///
    /// the size of the dirty set
    public synchronized int dirtyRootCount() {
        return dirtyRoots.size();
    }

    /// A tree describing nothing.
    ///
    /// For a surface that no longer exists. A port can outlive a window -- an
    /// accessibility bridge is held by the platform and asked for its tree after the
    /// window it describes has been disposed -- and the alternatives are both wrong:
    /// the last tree built anywhere belongs to some other window, and rebuilding is
    /// impossible with nothing to walk.
    ///
    /// #### Returns
    ///
    /// an empty snapshot, never null
    public synchronized AccessibilityTreeSnapshot emptySnapshot() {
        generation++;
        return new AccessibilityTreeSnapshot(generation,
                Collections.<Long>emptyList(),
                Collections.<Long, AccessibilityNodeSnapshot>emptyMap());
    }

    /// How many roots currently have a cached tree.
    ///
    /// #### Returns
    ///
    /// the size of the snapshot cache
    public synchronized int cachedRootCount() {
        return snapshotsByRoot.size();
    }

    /// Marks a root's tree stale.
    ///
    /// #### Parameters
    ///
    /// - `root`: the root, or null for every cached one
    private void markDirty(Container root) {
        if (root == null) {
            for (Container cached : snapshotsByRoot.keySet()) {
                if (!dirtyRoots.contains(cached)) {
                    dirtyRoots.add(cached);
                }
            }
            return;
        }
        // Only a root that actually has a cached tree. Marking one that has none
        // achieves nothing -- a cache miss rebuilds it anyway -- and this list is held
        // by a singleton, so recording every form the application has ever shown, which
        // is what Display.setCurrent invalidating each new one amounts to, pinned every
        // one of them and its whole component hierarchy for the life of the process.
        // Only a disposed window ever releases a root explicitly.
        if (snapshotsByRoot.containsKey(root) && !dirtyRoots.contains(root)) {
            dirtyRoots.add(root);
        }
    }
    private AccessibilityTreeSnapshot snapshot = new AccessibilityTreeSnapshot(
            0, Collections.<Long>emptyList(), Collections.<Long, AccessibilityNodeSnapshot>emptyMap());

    private AccessibilityManager() {
    }

    public static AccessibilityManager getInstance() {
        return INSTANCE;
    }

    public synchronized void invalidate(Component component, int changeType) {
        pendingChanges |= changeType;
        // Deliberately not clearing the per-root cache. The eager refresh below
        // rebuilds one root, so emptying all of them would leave every other surface
        // with nothing to hand an off-EDT reader until that surface happened to mutate
        // -- a screen reader on another window would lose its whole tree. Correctness
        // on the EDT does not depend on the clear either: the root is marked stale and
        // rebuilt there, and the rebuild overwrites the entry it replaces. Off the EDT
        // a stale tree for the right surface is the documented contract; an empty one
        // is not.
        // The root the changed component actually lives on, not whatever form happens
        // to be current: a change inside a window used to schedule a rebuild of the
        // main form's tree instead, so the window's own tree stayed stale.
        // A null component is invalidateAll(): every surface is stale, not the focused
        // one. Substituting the current top level here turned an all-root invalidation
        // into a single-root refresh of whichever window happened to have focus, and
        // the rebuild then cleared the global dirty flag -- so a window that asked for
        // accessibility while unfocused was left with nothing until it next changed.
        final boolean allRoots = component == null;
        TopLevelContainer changedTop = allRoots ? null : component.getTopLevelContainer();
        if (changedTop == null && !allRoots) {
            changedTop = CN.getCurrentTopLevel();
        }
        final Container refreshRoot = changedTop == null ? null : changedTop.asContainer();
        if (!allRoots && refreshRoot != null
                && refreshRoot == buildingRoot) { //NOPMD CompareObjectsWithEquals
            // Provoked by the walk of this very root -- see buildingRoot. The tree being
            // built already reflects it, and marking that tree stale is what made the
            // pass queue itself from its own output.
            return;
        }
        markDirty(allRoots ? null : refreshRoot);
        try {
            // Most mutations only need to make the cached snapshot stale. Ports
            // that can pull the tree do so on demand, and ports such as Android
            // opt into eager projection only while assistive technology is active.
            // This keeps layout, scrolling, and text setters at O(1) when nobody
            // is consuming the semantic tree.
            if (!Display.getInstance().isAccessibilityTreeUpdateRequired()) {
                return;
            }
            // Queued rather than captured. A second invalidation on another root
            // while this one is still pending used to be swallowed by the
            // refreshScheduled flag: the callback rebuilt only the root it had closed
            // over, and the other root was never rebuilt at all, so its tree stayed
            // stale for good -- which off-EDT screen readers, now
            // that they are handed their own surface's tree, would have read forever.
            // Not capped. The list holds one entry per distinct root, and it is
            // drained by the refresh, so it is bounded by the number of live surfaces
            // -- while a cap would silently drop the earliest window's refresh and
            // leave it stale, which is the defect this queue exists to fix. The
            // snapshot cache is capped because it holds whole trees; this holds
            // references to containers that are alive anyway.
            if (allRoots) {
                queueEveryLiveRoot(changeType);
            } else if (refreshRoot == null) {
                // A mutation whose component belongs to no surface at all. Recorded
                // separately from the queue, because an empty queue can also mean every
                // root that was in it has since been disposed -- and clearing every
                // cached surface is right for the first and destroys every other
                // window's tree for the second.
                pendingRootlessRefresh = true;
            } else {
                queueRoot(refreshRoot, changeType);
            }
            if (!refreshScheduled) {
                refreshScheduled = true;
                Display.getInstance().callSerially(new RefreshPass());
            }
        } catch (Throwable ignored) {
            // Display may not be initialized yet while an application constructs its first form.
            refreshScheduled = false;
        }
    }

    /// One drain of the refresh queue, and the re-post that keeps it honest.
    ///
    /// Named rather than anonymous because it re-schedules itself: snapshots are built
    /// outside the lock, so an invalidation arriving during a pass finds the queue
    /// already emptied and `refreshScheduled` still set, and schedules nothing of its
    /// own. Clearing the flag without looking left that root stale until some unrelated
    /// later invalidation happened to come along.
    private final class RefreshPass implements Runnable {
        @Override
        public void run() {
            int changes;
            ArrayList<Container> roots;
            ArrayList<Integer> masks;
            boolean rootless;
            synchronized (AccessibilityManager.this) {
                // Taken, not just read. The rebuilds below used to clear this as a
                // side effect, so a bit arriving while this pass was walking an earlier
                // root was wiped before the pass it queued could report it -- losing the
                // pane change VoiceOver needs to move focus to a newly opened pane.
                changes = pendingChanges;
                pendingChanges = 0;
                roots = new ArrayList<Container>(pendingRoots.keySet());
                masks = new ArrayList<Integer>(pendingRoots.values());
                pendingRoots.clear();
                rootless = pendingRootlessRefresh;
                pendingRootlessRefresh = false;
            }
            if (rootless) {
                getSnapshotForRoot(null);
            }
            int count = roots.size();
            for (int iter = 0; iter < count; iter++) {
                synchronized (AccessibilityManager.this) {
                    // Marked stale again for each one in turn, so none is
                    // served out of the cache this refresh exists to replace.
                    markDirty(roots.get(iter));
                }
                getSnapshotForRoot(roots.get(iter));
            }
            boolean again;
            synchronized (AccessibilityManager.this) {
                // Anything queued while this pass was running. The flag stays set
                // across the re-post, because it is still scheduled -- clearing it
                // first would let a third invalidation queue a second pass for the
                // same work.
                again = !pendingRoots.isEmpty() || pendingRootlessRefresh;
                if (!again) {
                    refreshScheduled = false;
                }
            }
            // Named per surface. A port that pushes the tree into a native view needs
            // to know which one it just described: told only that something changed, it
            // reads whatever was rebuilt last and installs that on the main view, so a
            // change inside a window replaced the main surface's elements with the
            // window's. Ports with one surface, and ports that pull, are unaffected --
            // the two argument form forwards to the old one by default.
            if (count == 0) {
                Display.getInstance().accessibilityTreeChanged(changes);
            } else {
                for (int iter = 0; iter < count; iter++) {
                    // Its own changes, not the union. A port acts on these bits -- iOS
                    // reads a pane change as "move the reader to the top of this screen"
                    // -- so handing one surface's bits to another moved the reader on a
                    // window where nothing had happened.
                    Display.getInstance().accessibilityTreeChanged(
                            masks.get(iter).intValue(), windowIdOf(roots.get(iter)));
                }
            }
            if (again) {
                Display.getInstance().callSerially(this);
            }
        }
    }

    public void invalidateAll() {
        invalidate(null, CHANGE_ALL);
    }

    public AccessibilityTreeSnapshot getCurrentSnapshot() {
        synchronized (this) {
            if (!Display.getInstance().isEdt()) {
                return snapshot;
            }
        }
        return getSnapshot(CN.getCurrentTopLevel());
    }

    /// The accessibility tree for a top level, which may be a
    /// `com.codename1.ui.Window` rather than a `Form`.
    ///
    /// #### Parameters
    ///
    /// - `top`: the top level to describe, may be null
    ///
    /// #### Returns
    ///
    /// the snapshot, never null
    public AccessibilityTreeSnapshot getSnapshot(TopLevelContainer top) {
        return getSnapshotForRoot(top == null ? null : top.asContainer());
    }

    /// Drops any snapshot cached for a root that is going away.
    ///
    /// #### Parameters
    ///
    /// - `root`: the root being disposed
    public synchronized void releaseRoot(Container root) {
        if (root == null) {
            return;
        }
        snapshotsByRoot.remove(root);
        rootWasShowing.remove(root);
        dirtyRoots.remove(root);
        // Out of the refresh queue as well, or a refresh already scheduled would walk
        // a hierarchy that has just been destroyed and cache a tree for it -- putting
        // back exactly what this method exists to take away.
        pendingRoots.remove(root);
        if (snapshotRoot == root) { //NOPMD CompareObjectsWithEquals
            snapshotRoot = null;
            // The snapshot itself, not only the reference to its root. It holds a node
            // per component of a hierarchy that has just been destroyed, and it is what
            // off-EDT accessibility callers are handed -- so a late screen reader query
            // would read, or act on, a window that is gone.
            generation++;
            snapshot = new AccessibilityTreeSnapshot(generation,
                    Collections.<Long>emptyList(),
                    Collections.<Long, AccessibilityNodeSnapshot>emptyMap());
            // Nothing is marked stale here: the root that was is gone, and every other
            // surface's tree is still exactly as current as it was.
        }
    }

    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    public synchronized AccessibilityTreeSnapshot getSnapshot(Form form) {
        return getSnapshotForRoot(form);
    }

    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    private synchronized AccessibilityTreeSnapshot getSnapshotForRoot(Container form) {
        // Walking a live lightweight component hierarchy off the Codename One
        // EDT is unsafe. Native bridges on other threads receive an immutable
        // snapshot; active bridges arrange eager refreshes on the EDT.
        if (!Display.getInstance().isEdt()) {
            // The one cached for the surface actually being asked about. An
            // invalidation rebuilds a single root and then notifies every window
            // bridge, so the most recently built tree usually belongs to a different
            // window -- handing that back would have a screen reader on one window
            // announce, and act on, another window's contents. An empty tree when
            // nothing has been built for this root yet, because "nothing known here"
            // is recoverable on the next refresh and describing the wrong window
            // is not.
            if (form == null) {
                return snapshot;
            }
            AccessibilityTreeSnapshot cached = snapshotsByRoot.get(form);
            if (cached != null) {
                return cached;
            }
            return form == snapshotRoot ? snapshot //NOPMD CompareObjectsWithEquals
                    : new AccessibilityTreeSnapshot(generation,
                            Collections.<Long>emptyList(),
                            Collections.<Long, AccessibilityNodeSnapshot>emptyMap());
        }
        // This root's staleness, not the manager's. Asking the global flag meant that
        // rebuilding one surface declared every other surface fresh, and the next pull
        // for one of them was answered out of a cache that had already been invalidated.
        if (!dirtyRoots.contains(form)) {
            if (form == snapshotRoot) { //NOPMD CompareObjectsWithEquals
                return snapshot;
            }
            AccessibilityTreeSnapshot cached = snapshotsByRoot.get(form);
            if (cached != null) {
                snapshot = cached;
                snapshotRoot = form;
                return snapshot;
            }
        }
        if (form == null) {
            generation++;
            AccessibilityTreeSnapshot emptySnapshot = new AccessibilityTreeSnapshot(
                    generation, Collections.<Long>emptyList(),
                    Collections.<Long, AccessibilityNodeSnapshot>emptyMap());
            snapshot = emptySnapshot;
            snapshotRoot = null;
            snapshotsByRoot.clear();
            rootWasShowing.clear();
            dirtyRoots.clear();
            // The bits are not cleared by building a tree. They describe changes that
            // have not been announced yet, and only the refresh pass announces them --
            // clearing here wiped whatever had arrived while that pass was running.
            return snapshot;
        }

        List<BuildNode> roots = new ArrayList<BuildNode>();
        List<Long> rootIds = new ArrayList<Long>();
        LinkedHashMap<Long, AccessibilityNodeSnapshot> nodes = new LinkedHashMap<Long, AccessibilityNodeSnapshot>();
        // Saved and restored rather than cleared, so a nested build -- a component
        // getter that asks for a tree while this one is being walked -- cannot hand the
        // outer walk back an unguarded state for the rest of its own run.
        Container outerRoot = buildingRoot;
        List<BuildNode> outerModal = modalLayer;
        List<Component[]> outerCaptions = captions;
        buildingRoot = form;
        modalLayer = null;
        captions = null;
        try {
            resolveComponent(form, roots);
            if (modalLayer != null) {
                keepModalLayer(form, roots, modalLayer);
                for (int i = captions == null ? -1 : captions.size() - 1; i >= 0; i--) {
                    if (!isShown(roots, captions.get(i)[1])) {
                        // what it names is behind the layer, so nothing else says its text
                        captions.remove(i);
                    }
                }
            }
            if (captions != null) {
                dropCaptions(roots, captions);
            }
            sortTree(roots);
            freeze(roots, -1, rootIds, nodes);
        } finally {
            buildingRoot = outerRoot;
            modalLayer = outerModal;
            captions = outerCaptions;
        }
        generation++;
        AccessibilityTreeSnapshot updatedSnapshot = new AccessibilityTreeSnapshot(generation, rootIds, nodes);
        snapshot = updatedSnapshot;
        snapshotRoot = form;
        // Whether this surface was the one on screen when it was described. That is what
        // separates a surface the application has since navigated away from -- whose
        // retained ids must stop working -- from one that was never on screen to begin
        // with, which is a form being prepared, or one shown a moment ago that the event
        // thread has not made current yet. Both of those are live surfaces a caller acts
        // on legitimately, and they are indistinguishable from the navigated-away one by
        // asking only whether it is showing now.
        rootWasShowing.put(form, Boolean.valueOf(isShowingRoot(form)));
        snapshotsByRoot.put(form, updatedSnapshot);
        evictStaleRoots();
        dirtyRoots.remove(form);
        return snapshot;
    }

    /// Trims the cache without ever dropping a surface the user can still see.
    ///
    /// The cap is here because a root is only released explicitly when a window is
    /// disposed -- an application walking through fifty forms would otherwise keep a
    /// frozen tree for every one of them. But evicting by age alone dropped live
    /// windows once there were more of them than the cap, and an off-EDT reader on an
    /// evicted window is handed an empty tree, which is a screen reader losing the
    /// whole hierarchy. So age decides only among the surfaces that are no longer
    /// showing; when every entry is still showing the cache is allowed to exceed the
    /// cap, which is bounded anyway by how many surfaces can exist at once.
    private void evictStaleRoots() {
        while (snapshotsByRoot.size() > MAX_CACHED_ROOTS) {
            Container evictable = null;
            for (Container root : snapshotsByRoot.keySet()) {
                boolean showing = root instanceof TopLevelContainer
                        && ((TopLevelContainer) root).isTopLevelShowing();
                if (!showing) {
                    evictable = root;
                    break;
                }
            }
            if (evictable == null) {
                return;
            }
            snapshotsByRoot.remove(evictable);
            rootWasShowing.remove(evictable);
            // And out of the dirty set with it. Dirtiness is only ever recorded for a
            // root that has a cached tree, so an entry left behind here describes a
            // tree that no longer exists -- and because a form never releases its root
            // explicitly, that entry would hold the form and its whole hierarchy for
            // good.
            dirtyRoots.remove(evictable);
        }
    }

    private AccessibilityNodeSnapshot findNode(long nodeId) {
        // The tree most recently built, whatever it describes. Gating this one on the
        // root being current as well refused an action the moment a caller performed one
        // straight after showing a form -- the device suite does exactly that, and the
        // surface is not current at that instant. The hazard reported was ids surviving
        // in the *cached* trees below, which is where the check belongs.
        // Unless that surface has since been taken off screen. A window hidden without
        // being disposed stays the last tree built, and its ids went on resolving here
        // -- so a reader holding one could press a button on a window nobody can see.
        AccessibilityNodeSnapshot node = isWithdrawnRoot(snapshotRoot)
                ? null : snapshot.getNode(nodeId);
        if (node != null) {
            return node;
        }
        for (Map.Entry<Container, AccessibilityTreeSnapshot> cached
                : snapshotsByRoot.entrySet()) {
            // Only surfaces that are actually on screen. A tree stays cached after the
            // main form has navigated away -- deliberately, so a live secondary window
            // keeps its own -- and an id retained from the old one still resolved here,
            // so a reader could invoke a command on a form nobody can see any more.
            if (!isShowingRoot(cached.getKey())) {
                continue;
            }
            node = cached.getValue().getNode(nodeId);
            if (node != null) {
                return node;
            }
        }
        return null;
    }

    /// The surface a rebuilt root belongs to, zero for the application's main one.
    ///
    /// #### Parameters
    ///
    /// - `root`: the root that was rebuilt, may be null
    ///
    /// #### Returns
    ///
    /// the window id, or zero for a form
    private static int windowIdOf(Container root) {
        return root instanceof Window ? ((Window) root).getWindowId() : 0;
    }

    /// Whether a root has been taken off screen since its tree was built.
    ///
    /// Only a window can be: the platform maps it and unmaps it again, and once it is
    /// unmapped an id retained from it must not act on it. A form's showing flag cannot
    /// answer this question -- it means "is the current surface", which is equally false
    /// for a form being prepared off screen and for the instant between `Form#show()` and
    /// the event thread processing it. Both are live surfaces a caller legitimately acts
    /// on, which is why the check below is the wrong one to apply here.
    ///
    /// #### Parameters
    ///
    /// - `root`: the root that owns the most recently built tree, may be null
    ///
    /// #### Returns
    ///
    /// true when it is a window that is no longer on screen
    private boolean isWithdrawnRoot(Container root) {
        if (root instanceof Window) {
            return !((Window) root).isWindowShowing();
        }
        // A form, which has no mapped/unmapped state of its own: it is withdrawn when it
        // was the surface on screen at the time it was described and is not any more.
        // This root's own history, not the last-built tree's. The question is asked of
        // whichever surface owns the action being performed, which is routinely not the
        // one described most recently -- an action resolved from a cached tree for the
        // form on screen, while the latest tree belongs to one being prepared off it.
        // Answered from a single flag, that action was measured against the wrong
        // surface's history entirely.
        Boolean described = rootWasShowing.get(root);
        return described != null && described.booleanValue() && !isShowingRoot(root);
    }

    /// Whether `#snapshotRoot` was the surface on screen when its tree was built.
    /// Whether each described root was the surface on screen when its tree was built.
    ///
    /// Kept beside the trees themselves and dropped with them, because it answers for the
    /// root it is recorded against rather than for whichever one was described last.
    private final LinkedHashMap<Container, Boolean> rootWasShowing =
            new LinkedHashMap<Container, Boolean>();

    /// Whether a cached root is a surface the user can currently see.
    ///
    /// #### Parameters
    ///
    /// - `root`: the cached root, may be null
    ///
    /// #### Returns
    ///
    /// true when it is a top level and it is showing
    private static boolean isShowingRoot(Container root) {
        return root instanceof TopLevelContainer
                && ((TopLevelContainer) root).isTopLevelShowing();
    }

    public synchronized int getPendingChanges() {
        return pendingChanges;
    }

    // Whether another modal node than this one is on top: the last one, as the ports read it.
    private static boolean isCoveredByModal(long id, AccessibilityTreeSnapshot tree) {
        long top = id;
        for (AccessibilityNodeSnapshot n : tree.getNodes().values()) {
            if (n.isModal()) {
                top = n.getId();
            }
        }
        return top != id;
    }

    public boolean performAction(long nodeId, String actionId, final Object argument) {
        final AccessibilityNodeSnapshot node;
        final AccessibilityAction action;
        synchronized (this) {
            // Across every cached surface, not just the last one built. Off-EDT
            // readers are now handed their own window's tree, so the node they act on
            // routinely comes from a snapshot other than the current one -- resolving
            // only against that one would leave every button on a secondary window
            // inert.
            node = findNode(nodeId);
            action = node == null ? null : node.getAction(actionId);
        }
        if (node == null || action == null || !action.isEnabled()) {
            return false;
        }
        Display.getInstance().callSerially(new Runnable() {
            @Override
            public void run() {
                // Asked again here, not only when the id was resolved. A window can be
                // hidden or disposed between the two, and the action would then press a
                // button on a surface that has gone. The question is the same narrow one
                // the lookup asks -- has this surface been taken off screen -- rather
                // than "is it showing", which is equally false for a form that was never
                // shown and is a live surface a caller acts on.
                Component target = node.getComponent();
                TopLevelContainer top = target == null ? null : target.getTopLevelContainer();
                // No surface at all means the component has been taken out of the
                // hierarchy since the id was resolved -- a rebuilt form, a list that
                // replaced its rows. Pressing it then acts on something no longer on
                // screen just as surely as a hidden window does. A form that has not
                // been shown yet is not this: its components still answer with it.
                if (top == null || isWithdrawnRoot(top.asContainer())) {
                    return;
                }
                if (AccessibilityAction.DISMISS.equals(action.getId()) && node.isModal()
                        && isCoveredByModal(node.getId(), getSnapshot(top))) {
                    // another one opened over it since the port was given the tree
                    return;
                }
                action.perform(target, argument);
                invalidate(target, CHANGE_STATE | CHANGE_VALUE | CHANGE_CONTENT);
            }
        });
        return true;
    }

    private long idFor(Component component) {
        AccessibilityNode semantics = component.getSemantics();
        long id = semantics.getInternalId();
        if (id == 0) {
            id = nextId++;
            semantics.setInternalId(id);
        }
        return id;
    }

    private long idForVirtual(Component host, String path) {
        AccessibilityNode semantics = host.getSemantics();
        Long id = semantics.getInternalVirtualId(path);
        if (id == null) {
            id = Long.valueOf(nextId++);
            semantics.putInternalVirtualId(path, id.longValue());
        }
        return id.longValue();
    }

    // A node named by a label beside it: the label is said as part of the node, and is not
    // read again on its own.
    private void noteCaption(Component component, BuildNode node) {
        Label named = component.getLabelForComponent();
        if (named == null || named == component || isEmpty(named.getText()) //NOPMD CompareObjectsWithEquals
                || !named.getText().equals(node.builder.label)) {
            return;
        }
        if (captions == null) {
            captions = new ArrayList<Component[]>();
        }
        captions.add(new Component[] {named, component});
    }

    // Only a caption that is text and nothing else: one that can be pressed keeps its node.
    private static void dropCaptions(List<BuildNode> nodes, List<Component[]> captions) {
        for (int i = nodes.size() - 1; i >= 0; i--) {
            BuildNode n = nodes.get(i);
            if (isPlainText(n.builder) && n.children.isEmpty() && isCaption(n.component, captions)
                    && saysItsText(n)) {
                nodes.remove(i);
            } else {
                dropCaptions(n.children, captions);
            }
        }
    }

    // Text with nothing else said about it: a heading, a live region or a hint is lost with
    // the node, and is not on the field the caption names.
    private static boolean isPlainText(AccessibilityNodeSnapshot.Builder b) {
        return b.actions.isEmpty() && b.headingLevel < 0
                && (b.role == AccessibilityRole.STATIC_TEXT || b.role == AccessibilityRole.GENERIC)
                && b.liveRegion == AccessibilityLiveRegion.OFF && isEmpty(b.hint) && isEmpty(b.description)
                && isEmpty(b.validationError);
    }

    // The field is named by the caption's text. One an application gave words of its own, "Date of
    // birth" for "DOB", says more than that and is still read.
    private static boolean saysItsText(BuildNode n) {
        return isEmpty(n.builder.value) && n.component instanceof Label
                && (isEmpty(n.builder.label) || n.builder.label.equals(((Label) n.component).getText()));
    }

    private static boolean isCaption(Component c, List<Component[]> captions) {
        for (Component[] caption : captions) {
            if (caption[0] == c) { //NOPMD CompareObjectsWithEquals
                return true;
            }
        }
        return false;
    }

    // whether a component has a node in the tree, itself or as part of one that merges it
    private boolean isShown(List<BuildNode> nodes, Component component) {
        for (Component c = component; c != null && c != buildingRoot; c = c.getParent()) { //NOPMD CompareObjectsWithEquals
            if (hasNode(nodes, c)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasNode(List<BuildNode> nodes, Component c) {
        for (BuildNode n : nodes) {
            if (n.component == c || hasNode(n.children, c)) { //NOPMD CompareObjectsWithEquals
                return true;
            }
        }
        return false;
    }

    // The root keeps its own node -- the window and its title -- and holds the layer alone.
    private static void keepModalLayer(Container root, List<BuildNode> roots, List<BuildNode> layer) {
        if (roots.size() == 1 && roots.get(0).component == root) { //NOPMD CompareObjectsWithEquals
            roots.get(0).children.clear();
            roots.get(0).children.addAll(layer);
        } else {
            roots.clear();
            roots.addAll(layer);
        }
    }

    private void resolveComponent(Component component, List<BuildNode> destination) {
        int start = destination.size();
        List<BuildNode> before = modalLayer;
        resolveComponentInto(component, destination);
        // the last one met is the one on top: a layer paints over the components before it.
        // A layer met inside this one is over it, and stays, unless this one's node took its place:
        // merged into one, they are the layer together, whichever of them is modal.
        // Asked only of what produced nodes, so a hidden component is not given semantics.
        List<BuildNode> made = destination.subList(start, destination.size());
        boolean met = modalLayer != before; //NOPMD CompareObjectsWithEquals
        boolean gone = met && !holds(made, modalLayer.get(0));
        if (component == buildingRoot) { //NOPMD CompareObjectsWithEquals
            if (gone) {
                modalLayer = before;
            }
        } else if (gone && !made.isEmpty() || !met && !made.isEmpty() && component.getSemantics().isModal()) {
            modalLayer = new ArrayList<BuildNode>(made);
        }
    }

    private static boolean holds(List<BuildNode> nodes, BuildNode node) {
        for (BuildNode n : nodes) {
            if (n == node || holds(n.children, node)) { //NOPMD CompareObjectsWithEquals
                return true;
            }
        }
        return false;
    }

    private void resolveComponentInto(Component component, List<BuildNode> destination) {
        if (component == null || (!(component instanceof Form) && !component.isVisible()) || component.isHidden(true)) {
            return;
        }
        AccessibilityNode config = component.getSemantics();
        AccessibilityGrouping grouping = config.getGrouping();
        if (grouping == AccessibilityGrouping.EXCLUDE_SUBTREE) {
            return;
        }
        BuildNode node = buildComponentNode(component, config);
        List<BuildNode> children = new ArrayList<BuildNode>();
        if (grouping != AccessibilityGrouping.LEAF && component instanceof Container) {
            Container container = (Container) component;
            for (int i = 0; i < container.getComponentCount(); i++) {
                resolveComponent(container.getComponentAt(i), children);
            }
        }
        if (grouping != AccessibilityGrouping.LEAF) {
            addVirtualChildren(component, config, "custom", children);
            // A closed picker shows one choice and is adjusted through the others; its items as
            // children were swiped through one by one after it, and are list items with no list
            // over them on the web.
            if (component instanceof com.codename1.ui.List && !(component instanceof com.codename1.ui.ComboBox)) {
                addListChildren((com.codename1.ui.List) component, children);
            }
        }

        boolean expose = shouldExpose(component, config, node);
        if (grouping == AccessibilityGrouping.EXCLUDE) {
            expose = false;
        }
        Component lead = grouping == AccessibilityGrouping.AUTO && component instanceof Container
                && !(component instanceof Form) ? ((Container) component).getLeadComponent() : null;
        // getLeadComponent() is inherited from an ancestor, so every sub-container of a
        // MultiButton answers the same lead. Only the outermost owner becomes the node;
        // it drops its descendants, inner ones included.
        Container parent = component.getParent();
        if (lead != null && parent != null && !(parent instanceof Form)
                && parent.getLeadComponent() == lead) { // NOPMD CompareObjectsWithEquals - identity: the same lead instance
            lead = null;
        }
        if (lead != null && lead != component) { // NOPMD CompareObjectsWithEquals - identity
            // A container with a lead component is one control: a tap anywhere on it
            // goes to the lead. Expose it as such -- the lead's role, state and actions,
            // labelled by its content -- instead of a row of static texts beside a
            // lead that is usually hidden and so never reaches the tree at all.
            applyLead((Container) component, lead, config, node, children);
            // A descendant with blockLead acts on its own (Accordion's delete button):
            // it is not part of the lead's control, so it stays as a child of the merged
            // node, with its subtree, rather than being dropped with the static texts.
            List<BuildNode> independent = new ArrayList<BuildNode>();
            for (BuildNode child : children) {
                if (isUnderBlockLead(child.builder.component, component)) {
                    independent.add(child);
                }
            }
            children.clear();
            children.addAll(independent);
            expose = true;
        }
        if (grouping == AccessibilityGrouping.MERGE_DESCENDANTS) {
            String merged = collectLabels(children);
            if (isEmpty(node.builder.label)) {
                node.builder.label = merged;
            } else if (!isEmpty(merged)) {
                node.builder.description = join(node.builder.description, merged);
            }
            children.clear();
            expose = true;
        }
        if (grouping == AccessibilityGrouping.LEAF || grouping == AccessibilityGrouping.GROUP) {
            expose = true;
        }

        if (expose) {
            node.children.addAll(children);
            destination.add(node);
            noteCaption(component, node);
        } else {
            destination.addAll(children);
        }
    }

    // Top to bottom, then left to right, or right to left: the order the text is seen in, which is
    // not the order a component keeps its parts in (a MultiButton holds its second line first).
    private static void sortInReadingOrder(List<BuildNode> nodes, boolean rtl) {
        for (int i = 1; i < nodes.size(); i++) {
            BuildNode moving = nodes.get(i);
            int j = i - 1;
            while (j >= 0 && readsAfter(nodes.get(j), moving, rtl)) {
                nodes.set(j + 1, nodes.get(j));
                j--;
            }
            nodes.set(j + 1, moving);
        }
    }

    private static boolean readsAfter(BuildNode a, BuildNode b, boolean rtl) {
        Rectangle ra = a.builder.bounds;
        Rectangle rb = b.builder.bounds;
        if (ra == null || rb == null) {
            return false;
        }
        if (ra.getY() != rb.getY()) {
            return ra.getY() > rb.getY();
        }
        return rtl ? ra.getX() + ra.getWidth() < rb.getX() + rb.getWidth() : ra.getX() > rb.getX();
    }

    // A label or button named by another label -- "Where" beside the place a file is in -- is
    // called by that name, and its own text, what it says, was lost: a screen reader heard
    // "Where" and nothing after it. The text is its value, read after the name.
    private static void applyLabelledText(Component component, AccessibilityNodeSnapshot.Builder builder) {
        Label named = component.getLabelForComponent();
        if (builder.value != null || Boolean.TRUE.equals(builder.obscured) || named == null || !(component instanceof TextHolder)) {
            return;
        }
        String own = ((TextHolder) component).getText();
        if (!isEmpty(own) && !isEmpty(builder.label) && !own.equals(builder.label)
                && builder.label.equals(named.getText())) {
            builder.value = own;
        }
    }

    /// True when `c`, or an ancestor of it below `owner`, has `blockLead` set and so
    /// handles its own input instead of forwarding it to the owner's lead.
    private static boolean isUnderBlockLead(Component c, Component owner) {
        while (c != null && c != owner) { // NOPMD CompareObjectsWithEquals - identity walk up to the owner
            if (c.isBlockLead()) {
                return true;
            }
            c = c.getParent();
        }
        return false;
    }

    private void applyLead(Container owner, Component lead, AccessibilityNode config, BuildNode node,
                           List<BuildNode> children) {
        BuildNode leadNode = buildComponentNode(lead, lead.getSemantics());
        List<BuildNode> merging = new ArrayList<BuildNode>();
        for (BuildNode child : children) {
            // the lead's own text names the control (below) rather than being read again in it
            if (child.builder.component != lead //NOPMD CompareObjectsWithEquals - identity of the lead
                    && !isUnderBlockLead(child.builder.component, owner)) {
                merging.add(child);
            }
        }
        // in the order the text is seen, which is not the order a component keeps its parts
        // in: a MultiButton holds its second line first
        sortInReadingOrder(merging, owner.isRTL());
        String merged = collectLabels(merging);
        // The lead names the control when it says something a reader would: an accessibility
        // text of its own, or text on screen -- "New Document" on a card, "Budget.xlsx" on a
        // row. A hidden lead's text is never seen, so the control is named by what is.
        String leadName = leadNode.builder.label;
        String leadText = lead instanceof TextHolder ? ((TextHolder) lead).getText() : null;
        boolean derived = isEmpty(leadName) || leadName.equals(leadText);
        if (derived && (!lead.isVisible() || lead.isHidden(true))) {
            leadName = null;
        }
        Label named = owner.getLabelForComponent();
        // A name the container was given is kept. One it only reads off itself is not a name:
        // a MultiButton's text is its first line, and the control is read line by line.
        String ownerText = owner instanceof TextHolder ? ((TextHolder) owner).getText() : null;
        boolean given = !isEmpty(config.getLabel());
        boolean ownerNamed = given || !isEmpty(node.builder.label) && !node.builder.label.equals(ownerText)
                && !(named != null && node.builder.label.equals(named.getText()));
        if (ownerNamed) {
            if (given && config.getLabel().equals(ownerText)) {
                // the line it is named by is not read a second time
                for (int i = merging.size() - 1; i >= 0; i--) {
                    if (ownerText.equals(merging.get(i).builder.label) && merging.get(i).children.isEmpty()) {
                        merging.remove(i);
                    }
                }
                merged = collectLabels(merging);
            }
            if (!isEmpty(merged) && !merged.equals(node.builder.label)) {
                node.builder.description = join(node.builder.description, merged);
            }
        } else if (derived && named != null && !isEmpty(named.getText())) {
            // Named by a label beside it -- Where, beside a pop-up of folders. That is its
            // name, and what it shows is its value, read after the name as a native pop-up's is,
            // unless the application gave it one.
            node.builder.label = named.getText();
            if (node.builder.value == null) {
                node.builder.value = join(isEmpty(leadName) ? null : leadName, merged);
            }
        } else if (!isEmpty(leadName)) {
            node.builder.label = leadName;
            if (!isEmpty(merged) && !merged.equals(leadName)) {
                node.builder.description = join(node.builder.description, merged);
            }
        } else if (!isEmpty(merged)) {
            node.builder.label = merged;
        } else if (isEmpty(node.builder.label)) {
            node.builder.label = leadNode.builder.label;
        }
        if (config.getRole() == AccessibilityRole.NONE) {
            node.builder.role = leadNode.builder.role;
        }
        if (config.getChecked() == AccessibilityCheckedState.UNSPECIFIED) {
            node.builder.checked = leadNode.builder.checked;
        }
        if (node.builder.range == null) {
            // A Slider lead's node is dropped in favour of this one, so its range has to
            // come along or the merged SLIDER node is one nothing can read or adjust.
            node.builder.range = leadNode.builder.range;
        }
        if (config.getEnabled() == null) {
            node.builder.enabled = leadNode.builder.enabled;
        }
        // the rest of the lead's state is the control's too: an Accordion header is open or
        // closed because its arrow is, and a screen reader says so on the row
        if (config.getSelected() == null) {
            node.builder.selected = leadNode.builder.selected;
        }
        if (config.getExpanded() == null) {
            node.builder.expanded = leadNode.builder.expanded;
        }
        if (config.getPressed() == null) {
            node.builder.pressed = leadNode.builder.pressed;
        }
        if (config.getCurrent() == null) {
            node.builder.current = leadNode.builder.current;
        }
        if (node.builder.hint == null) {
            node.builder.hint = leadNode.builder.hint;
        }
        // focus goes to the lead, and the control is where a reader says it is
        node.builder.focused = node.builder.focused || leadNode.builder.focused;
        for (AccessibilityAction action : leadNode.builder.actions) {
            if (!hasAction(node.builder.actions, action.getId())) {
                node.builder.actions.add(new AccessibilityAction(action.getId(), action.getLabel(),
                                                                 new LeadHandler(owner, lead, action), action.isEnabled()));
            }
        }
        node.builder.focusable = true;
    }

    private BuildNode buildComponentNode(final Component component, AccessibilityNode config) {
        BuildNode out = new BuildNode();
        out.id = idFor(component);
        out.builder.id = out.id;
        out.builder.component = component;
        out.builder.identifier = config.getIdentifier();
        out.builder.label = firstNonEmpty(config.getLabel(), component.getAccessibilityText());
        out.builder.hint = config.getHint();
        out.builder.description = config.getDescription();
        out.builder.value = config.getValue();
        out.builder.validationError = config.getValidationError();
        out.builder.paneTitle = config.getPaneTitle();
        out.builder.roleDescription = config.getRoleDescription();
        out.builder.role = config.getRole() == AccessibilityRole.NONE ? inferRole(component) : config.getRole();
        out.builder.checked = inferChecked(component, config);
        out.builder.liveRegion = config.getLiveRegion();
        out.builder.range = config.getRange() == null ? inferRange(component) : config.getRange();
        out.builder.collectionInfo =
                config.getCollectionInfo() == null ? inferCollection(component) : config.getCollectionInfo();
        out.builder.collectionItemInfo = config.getCollectionItemInfo() == null ? inferCollectionItem(component)
                                                                                : config.getCollectionItemInfo();
        out.builder.bounds = componentBounds(component);
        out.builder.selected = config.getSelected();
        if (out.builder.selected == null) {
            applyInferredSelected(component, out.builder);
        }
        out.builder.expanded = config.getExpanded();
        out.builder.enabled =
                config.getEnabled() == null ? Boolean.valueOf(component.isEnabled()) : config.getEnabled();
        out.builder.invalid = config.getInvalid();
        out.builder.busy = config.getBusy();
        out.builder.readOnly = config.getReadOnly();
        out.builder.required = config.getRequired();
        out.builder.multiline = config.getMultiline();
        out.builder.obscured = config.getObscured();
        applyInferredTextStates(component, out.builder);
        out.builder.pressed = config.getPressed();
        out.builder.current = config.getCurrent();
        out.builder.modal = config.isModal() || component instanceof Dialog;
        out.builder.focusable = component.isFocusable() || isInteractiveRole(out.builder.role);
        out.builder.focused = component.hasFocus();
        out.builder.headingLevel = config.getHeadingLevel();
        out.builder.sortKey = config.getSortKey();
        out.builder.traversalBefore = config.getTraversalBefore();
        out.builder.traversalAfter = config.getTraversalAfter();
        out.builder.actions.addAll(config.getActions());
        addDefaultActions(component, out.builder);
        if (component instanceof Form && isEmpty(out.builder.paneTitle)) {
            out.builder.paneTitle = ((Form) component).getTitle();
        }
        out.component = component;
        return out;
    }

    private void addVirtualChildren(Component host, AccessibilityNode config, String path,
                                    List<BuildNode> destination) {
        List<AccessibilityNode> virtual = new ArrayList<AccessibilityNode>();
        virtual.addAll(config.getChildren());
        if (config.getChildProvider() != null) {
            List<AccessibilityNode> provided = config.getChildProvider().getAccessibilityChildren(host);
            if (provided != null) {
                virtual.addAll(provided);
            }
        }
        for (int i = 0; i < virtual.size(); i++) {
            AccessibilityNode child = virtual.get(i);
            String key = child.getVirtualKey();
            if (isEmpty(key)) {
                key = "index-" + i;
            }
            BuildNode resolved = buildVirtualNode(host, child, path + "/" + key);
            addVirtualChildren(host, child, path + "/" + key, resolved.children);
            destination.add(resolved);
        }
    }

    private BuildNode buildVirtualNode(Component host, AccessibilityNode config, String path) {
        BuildNode out = new BuildNode();
        out.id = idForVirtual(host, path);
        out.builder.id = out.id;
        out.builder.component = host;
        out.builder.virtualKey = config.getVirtualKey();
        out.builder.identifier = config.getIdentifier();
        out.builder.label = config.getLabel();
        out.builder.hint = config.getHint();
        out.builder.description = config.getDescription();
        out.builder.value = config.getValue();
        out.builder.validationError = config.getValidationError();
        out.builder.paneTitle = config.getPaneTitle();
        out.builder.roleDescription = config.getRoleDescription();
        out.builder.role = config.getRole() == AccessibilityRole.NONE ? AccessibilityRole.GENERIC : config.getRole();
        out.builder.checked = config.getChecked();
        out.builder.liveRegion = config.getLiveRegion();
        out.builder.range = config.getRange();
        out.builder.collectionInfo = config.getCollectionInfo();
        out.builder.collectionItemInfo = config.getCollectionItemInfo();
        out.builder.bounds = virtualBounds(host, config.getBounds());
        out.builder.selected = config.getSelected();
        out.builder.expanded = config.getExpanded();
        out.builder.enabled = config.getEnabled() == null ? Boolean.valueOf(host.isEnabled()) : config.getEnabled();
        out.builder.invalid = config.getInvalid();
        out.builder.busy = config.getBusy();
        out.builder.readOnly = config.getReadOnly();
        out.builder.required = config.getRequired();
        out.builder.multiline = config.getMultiline();
        out.builder.obscured = config.getObscured();
        out.builder.pressed = config.getPressed();
        out.builder.current = config.getCurrent();
        out.builder.modal = config.isModal();
        out.builder.focusable = !config.getActions().isEmpty() || isInteractiveRole(out.builder.role);
        out.builder.headingLevel = config.getHeadingLevel();
        out.builder.sortKey = config.getSortKey();
        out.builder.actions.addAll(config.getActions());
        out.component = host;
        return out;
    }

    private void addListChildren(final com.codename1.ui.List list, List<BuildNode> destination) {
        int size = list.size();
        int[] visibleItems = list.getAccessibilityVisibleItemIndices();
        for (int i : visibleItems) {
            final int index = i;
            AccessibilityNode item = new AccessibilityNode("item-" + i)
                                             .setRole(AccessibilityRole.LIST_ITEM)
                                             .setLabel(list.getAccessibilityItemText(i))
                                             .setSelected(Boolean.valueOf(i == list.getSelectedIndex()))
                                             .setCollectionItemInfo(new AccessibilityCollectionItemInfo(
                                                     i, 1, 0, 1, i + 1, size, 1, false))
                                             .setBounds(list.getAccessibilityItemBounds(i, new Rectangle()))
                                             .addAction(new AccessibilityAction(AccessibilityAction.ACTIVATE, null,
                                                                                new ListActivateHandler(list, index)));
            destination.add(buildVirtualNode(list, item, "list/item-" + i));
        }
    }

    private void addDefaultActions(final Component component, AccessibilityNodeSnapshot.Builder builder) {
        if (component.isFocusable() && !hasAction(builder.actions, AccessibilityAction.FOCUS)) {
            builder.actions.add(new AccessibilityAction(AccessibilityAction.FOCUS, null, FocusHandler.INSTANCE));
        }
        if (component instanceof Button && !hasAction(builder.actions, AccessibilityAction.ACTIVATE)) {
            builder.actions.add(new AccessibilityAction(AccessibilityAction.ACTIVATE, null, ActivateHandler.INSTANCE));
        }
        if (component instanceof Switch && !hasAction(builder.actions, AccessibilityAction.ACTIVATE)) {
            builder.actions.add(
                    new AccessibilityAction(AccessibilityAction.ACTIVATE, null, SwitchActivateHandler.INSTANCE));
        }
        if (component instanceof Slider) {
            final Slider slider = (Slider) component;
            if (slider.isEditable() && !hasAction(builder.actions, AccessibilityAction.INCREMENT)) {
                builder.actions.add(new AccessibilityAction(AccessibilityAction.INCREMENT, null,
                                                            new SliderAdjustmentHandler(slider, 1)));
            }
            if (slider.isEditable() && !hasAction(builder.actions, AccessibilityAction.DECREMENT)) {
                builder.actions.add(new AccessibilityAction(AccessibilityAction.DECREMENT, null,
                                                            new SliderAdjustmentHandler(slider, -1)));
            }
        }
        if (component instanceof com.codename1.ui.List) {
            final com.codename1.ui.List list = (com.codename1.ui.List) component;
            if (list.size() > 0 && !hasAction(builder.actions, AccessibilityAction.SCROLL_FORWARD)) {
                builder.actions.add(new AccessibilityAction(AccessibilityAction.SCROLL_FORWARD, null,
                                                            new ListScrollHandler(list, 1)));
            }
            if (list.size() > 0 && !hasAction(builder.actions, AccessibilityAction.SCROLL_BACKWARD)) {
                builder.actions.add(new AccessibilityAction(AccessibilityAction.SCROLL_BACKWARD, null,
                                                            new ListScrollHandler(list, -1)));
            }
            if (list instanceof com.codename1.ui.ComboBox) {
                // A picker is adjusted to its next or previous choice, as a native one is, and
                // read by its name and its choice, "Blend mode, Normal": the choice is its value
                // whenever something else names it.
                if (list.size() > 0 && !hasAction(builder.actions, AccessibilityAction.INCREMENT)) {
                    builder.actions.add(new AccessibilityAction(AccessibilityAction.INCREMENT, null,
                                                                new ListScrollHandler(list, 1)));
                }
                if (list.size() > 0 && !hasAction(builder.actions, AccessibilityAction.DECREMENT)) {
                    builder.actions.add(new AccessibilityAction(AccessibilityAction.DECREMENT, null,
                                                                new ListScrollHandler(list, -1)));
                }
                // and opened by a double tap, as a tap opens it: with no ACTIVATE, Android gave
                // the picker no click and TalkBack could not open it at all
                if (!hasAction(builder.actions, AccessibilityAction.ACTIVATE)) {
                    builder.actions.add(new AccessibilityAction(AccessibilityAction.ACTIVATE, null,
                                                                ComboOpenHandler.INSTANCE));
                }
                int chosen = list.getSelectedIndex();
                String choice = chosen < 0 || chosen >= list.size() ? null : list.getAccessibilityItemText(chosen);
                if (builder.value == null && !isEmpty(choice) && !choice.equals(builder.label)) {
                    builder.value = choice;
                }
            }
        }
        if (component instanceof TextArea && !isLabelText(component)) {
            final TextArea text = (TextArea) component;
            if (!hasAction(builder.actions, AccessibilityAction.FOCUS)) {
                builder.actions.add(new AccessibilityAction(AccessibilityAction.FOCUS, null, FocusHandler.INSTANCE));
            }
            if (text.isEditable() && !hasAction(builder.actions, AccessibilityAction.SET_TEXT)) {
                builder.actions.add(
                        new AccessibilityAction(AccessibilityAction.SET_TEXT, null, new SetTextHandler(text)));
            }
        } else if (isDrawnField(component, builder)) {
            if (!hasAction(builder.actions, AccessibilityAction.FOCUS)) {
                builder.actions.add(new AccessibilityAction(AccessibilityAction.FOCUS, null, FocusHandler.INSTANCE));
            }
            if (!Boolean.TRUE.equals(builder.readOnly) && !hasAction(builder.actions, AccessibilityAction.SET_TEXT)) {
                builder.actions.add(new AccessibilityAction(AccessibilityAction.SET_TEXT, null,
                        new HolderSetTextHandler((TextHolder) component)));
            }
        }
    }

    // A component that draws its own text and says it is a field (a code or rich text editor's
    // view): what is typed in it is its value and can be set, as a TextArea's is. Declared through
    // its semantics, so that nothing here names a class an application may never use.
    private static boolean isDrawnField(Component component, AccessibilityNodeSnapshot.Builder builder) {
        return component instanceof TextHolder && !(component instanceof TextArea)
                && !(component instanceof Label) && builder.role == AccessibilityRole.TEXT_FIELD;
    }

    private AccessibilityRole inferRole(Component component) {
        if (component.getParent() instanceof Table) {
            return ((Table) component.getParent()).getCellRow(component) < 0 ? AccessibilityRole.COLUMN_HEADER
                                                                             : AccessibilityRole.CELL;
        }
        Tabs tabOwner = tabPanelOwner(component);
        if (tabOwner != null) {
            return AccessibilityRole.TAB_PANEL;
        }
        if (component instanceof Dialog) {
            return AccessibilityRole.DIALOG;
        }
        if (component instanceof RadioButton) {
            return AccessibilityRole.RADIO_BUTTON;
        }
        if (component instanceof CheckBox) {
            return AccessibilityRole.CHECKBOX;
        }
        if (component instanceof Button) {
            if (isTabButton((Button) component)) {
                return AccessibilityRole.TAB;
            }
            return ((Button) component).isToggle() ? AccessibilityRole.TOGGLE_BUTTON : AccessibilityRole.BUTTON;
        }
        if (component instanceof Switch) {
            return AccessibilityRole.SWITCH;
        }
        if (component instanceof Slider) {
            return ((Slider) component).isEditable() ? AccessibilityRole.SLIDER : AccessibilityRole.PROGRESS_BAR;
        }
        if (component instanceof TextField) {
            return AccessibilityRole.TEXT_FIELD;
        }
        if (component instanceof TextArea) {
            return isLabelText(component) ? AccessibilityRole.STATIC_TEXT : AccessibilityRole.TEXT_FIELD;
        }
        if (component instanceof com.codename1.ui.ComboBox) {
            // a closed picker showing one choice, not a list of them
            return AccessibilityRole.COMBO_BOX;
        }
        if (component instanceof com.codename1.ui.List) {
            return AccessibilityRole.LIST;
        }
        if (component instanceof Table) {
            return AccessibilityRole.GRID;
        }
        if (component instanceof Tabs) {
            return AccessibilityRole.TAB_LIST;
        }
        if (component instanceof Form) {
            return AccessibilityRole.GENERIC;
        }
        if (component instanceof Label) {
            return AccessibilityRole.STATIC_TEXT;
        }
        return AccessibilityRole.NONE;
    }

    /// A text area that only shows text for another component, such as the one inside
    /// a SpanLabel or a SpanButton: it wraps text a Label can't, and nobody types in it.
    /// So is a read-only one that cannot take focus, such as a dialog's message: a screen
    /// reader announced that as an empty field and never read the message.
    private static boolean isLabelText(Component component) {
        if (!(component instanceof TextArea) || component instanceof TextField
                || ((TextArea) component).isEditable()) {
            return false;
        }
        return ((TextArea) component).isActAsLabel() || !component.isFocusable();
    }

    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    private boolean isTabButton(Button button) {
        Container parent = button.getParent();
        while (parent != null) {
            Container owner = parent.getParent();
            if (owner instanceof Tabs && ((Tabs) owner).getTabsContainer() == parent) {
                return true;
            }
            parent = parent.getParent();
        }
        return false;
    }

    private AccessibilityCheckedState inferChecked(Component component, AccessibilityNode config) {
        if (config.getChecked() != AccessibilityCheckedState.UNSPECIFIED) {
            return config.getChecked();
        }
        if (component instanceof CheckBox || component instanceof RadioButton) {
            return ((Button) component).isSelected() ? AccessibilityCheckedState.CHECKED
                                                     : AccessibilityCheckedState.UNCHECKED;
        }
        if (component instanceof Switch) {
            return ((Switch) component).isValue() ? AccessibilityCheckedState.CHECKED
                                                  : AccessibilityCheckedState.UNCHECKED;
        }
        return AccessibilityCheckedState.UNSPECIFIED;
    }

    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    private void applyInferredSelected(Component component, AccessibilityNodeSnapshot.Builder builder) {
        if (component instanceof Button && (((Button) component).isToggle() || isTabButton((Button) component))) {
            builder.selected = Boolean.valueOf(((Button) component).isSelected());
            return;
        }
        Tabs tabOwner = tabPanelOwner(component);
        if (tabOwner != null) {
            builder.selected = Boolean.valueOf(tabOwner.getSelectedComponent() == component);
        }
    }

    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    private Tabs tabPanelOwner(Component component) {
        Container parent = component.getParent();
        if (parent != null && parent.getParent() instanceof Tabs) {
            Tabs tabs = (Tabs) parent.getParent();
            if (tabs.getContentPane() == parent) {
                return tabs;
            }
        }
        return null;
    }

    private AccessibilityRange inferRange(Component component) {
        if (component instanceof Slider) {
            Slider slider = (Slider) component;
            return new AccessibilityRange(slider.getMinValue(), slider.getMaxValue(), slider.getProgress(),
                                          slider.getIncrements(), null);
        }
        return null;
    }

    private AccessibilityCollectionInfo inferCollection(Component component) {
        if (component instanceof com.codename1.ui.List) {
            return new AccessibilityCollectionInfo(((com.codename1.ui.List) component).size(), 1, false,
                                                   AccessibilityCollectionInfo.SELECTION_SINGLE);
        }
        if (component instanceof Table) {
            Table table = (Table) component;
            return new AccessibilityCollectionInfo(table.getModel().getRowCount(), table.getModel().getColumnCount(),
                                                   false, AccessibilityCollectionInfo.SELECTION_SINGLE);
        }
        if (component instanceof Tabs) {
            return new AccessibilityCollectionInfo(1, ((Tabs) component).getTabCount(), false,
                                                   AccessibilityCollectionInfo.SELECTION_SINGLE);
        }
        return null;
    }

    private AccessibilityCollectionItemInfo inferCollectionItem(Component component) {
        if (component.getParent() instanceof Table) {
            Table table = (Table) component.getParent();
            int sourceRow = table.getCellRow(component);
            int row = sourceRow < 0 ? 0 : sourceRow + (table.isIncludeHeader() ? 1 : 0);
            int column = table.getCellColumn(component);
            return new AccessibilityCollectionItemInfo(row, 1, column, 1, column + 1, table.getModel().getColumnCount(),
                                                       1, sourceRow < 0);
        }
        return null;
    }

    // Whether the application gave a component its name, itself or with a label beside it. Without
    // one a component is named by its text, but a name given can say the same as the text.
    private static boolean isNamed(Component component) {
        Label beside = component.getLabelForComponent();
        return !isEmpty(component.getSemantics().getLabel()) || beside != null && !isEmpty(beside.getText());
    }

    private void applyInferredTextStates(Component component, AccessibilityNodeSnapshot.Builder builder) {
        // a field that is drawn says what is typed in it as it does to the keyboard; what the
        // application said of it stands
        if (builder.obscured == null && component instanceof TextInputClient
                && (((TextInputClient) component).getConfig().getConstraint() & TextArea.PASSWORD) != 0) {
            builder.obscured = Boolean.TRUE;
        }
        if (isDrawnField(component, builder)) {
            // read as a field is, by its name and then what is typed in it
            String content = ((TextHolder) component).getText();
            // a secret stays one: the value reaches every reader of the tree
            if (builder.value == null && !Boolean.TRUE.equals(builder.obscured) && !isEmpty(content)
                    && (isNamed(component) || !content.equals(builder.label))) {
                builder.value = content;
            }
            return;
        }
        if (!(component instanceof TextArea)) {
            applyLabelledText(component, builder);
            return;
        }
        if (isLabelText(component)) {
            return;
        }
        TextArea text = (TextArea) component;
        if (builder.readOnly == null) {
            builder.readOnly = Boolean.valueOf(!text.isEditable());
        }
        if (builder.multiline == null) {
            builder.multiline = Boolean.valueOf(!(component instanceof TextField) || text.getRows() > 1);
        }
        if (builder.obscured == null) {
            builder.obscured = Boolean.valueOf((text.getConstraint() & TextArea.PASSWORD) != 0);
        }
        String content = text.getText();
        String placeholder = text.getHint();
        if (isEmpty(content)) {
            // An empty field is read by its name -- its placeholder (Component.getAccessibilityText),
            // an associated Label or one the application gave -- and a port has to know that the
            // name is not typed text to present it as its own field does: a hint equal to the
            // name says so, and only while the field is empty. A port reads such a hint once. A
            // field named by something else still has its placeholder read, as its hint.
            if (builder.hint == null && !isEmpty(builder.label)) {
                builder.hint = isEmpty(placeholder) ? builder.label : placeholder;
            }
        } else if (builder.value == null && !Boolean.TRUE.equals(builder.obscured)) {
            // A field with text in it that also has a name -- one the application gave, an
            // associated Label, or its hint -- is read by both, "Name, Logo", as a native field
            // is: the name is its label and the text its value. A field with no name is read by
            // its text alone, and a secret one never publishes it.
            if (isNamed(component) || !content.equals(builder.label)) {
                if (!isEmpty(builder.label)) {
                    builder.value = content;
                }
            } else if (!isEmpty(placeholder)) {
                builder.label = placeholder;
                builder.value = content;
            }
        }
    }

    private boolean shouldExpose(Component component, AccessibilityNode config, BuildNode node) {
        if (component instanceof Form) {
            return true;
        }
        if (config.hasExplicitConfiguration()) {
            return true;
        }
        return node.builder.role != AccessibilityRole.NONE &&
                (!isEmpty(node.builder.label) || !isEmpty(node.builder.value) || node.builder.focusable ||
                 !node.builder.actions.isEmpty() || node.builder.collectionInfo != null || node.builder.range != null);
    }

    private Rectangle componentBounds(Component component) {
        Rectangle bounds = new Rectangle(component.getAbsoluteX() + component.getScrollX(),
                                         component.getAbsoluteY() + component.getScrollY(), component.getWidth(),
                                         component.getHeight());
        Container parent = component.getParent();
        while (parent != null && bounds.getWidth() > 0 && bounds.getHeight() > 0) {
            Rectangle clip =
                    new Rectangle(parent.getAbsoluteX() + parent.getScrollX(),
                                  parent.getAbsoluteY() + parent.getScrollY(), parent.getWidth(), parent.getHeight());
            intersect(bounds, clip);
            parent = parent.getParent();
        }
        return bounds;
    }

    private Rectangle virtualBounds(Component host, Rectangle relative) {
        if (relative == null) {
            return componentBounds(host);
        }
        Rectangle bounds = new Rectangle(host.getAbsoluteX() + host.getScrollX() + relative.getX(),
                                         host.getAbsoluteY() + host.getScrollY() + relative.getY(), relative.getWidth(),
                                         relative.getHeight());
        intersect(bounds, componentBounds(host));
        return bounds;
    }

    private void intersect(Rectangle target, Rectangle clip) {
        int x1 = Math.max(target.getX(), clip.getX());
        int y1 = Math.max(target.getY(), clip.getY());
        int x2 = Math.min(target.getX() + target.getWidth(), clip.getX() + clip.getWidth());
        int y2 = Math.min(target.getY() + target.getHeight(), clip.getY() + clip.getHeight());
        target.setBounds(x1, y1, Math.max(0, x2 - x1), Math.max(0, y2 - y1));
    }

    private void sortTree(List<BuildNode> nodes) {
        Collections.sort(nodes, SortKeyComparator.INSTANCE);
        applyRelativeOrder(nodes);
        for (BuildNode node : nodes) {
            sortTree(node.children);
        }
    }

    private void applyRelativeOrder(List<BuildNode> nodes) {
        int remainingPasses = nodes.size();
        while (remainingPasses > 0) {
            boolean changed = false;
            for (int i = 0; i < nodes.size(); i++) {
                BuildNode node = nodes.get(i);
                int target = indexOf(nodes, node.builder.traversalBefore);
                if (target >= 0 && i > target) {
                    nodes.remove(i);
                    nodes.add(target, node);
                    changed = true;
                    break;
                }
                target = indexOf(nodes, node.builder.traversalAfter);
                if (target >= 0 && i < target) {
                    nodes.remove(i);
                    nodes.add(Math.min(target, nodes.size()), node);
                    changed = true;
                    break;
                }
            }
            if (!changed) {
                return;
            }
            remainingPasses--;
        }
    }

    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    private int indexOf(List<BuildNode> nodes, Component component) {
        if (component == null) {
            return -1;
        }
        for (int i = 0; i < nodes.size(); i++) {
            if (nodes.get(i).component == component) {
                return i;
            }
        }
        return -1;
    }

    private void freeze(List<BuildNode> source, long parentId, List<Long> childIds,
                        LinkedHashMap<Long, AccessibilityNodeSnapshot> nodes) {
        for (BuildNode node : source) {
            node.builder.parentId = parentId;
            for (BuildNode child : node.children) {
                node.builder.childIds.add(Long.valueOf(child.id));
            }
            AccessibilityNodeSnapshot frozen = new AccessibilityNodeSnapshot(node.builder);
            nodes.put(Long.valueOf(node.id), frozen);
            childIds.add(Long.valueOf(node.id));
            List<Long> ignored = new ArrayList<Long>();
            freeze(node.children, node.id, ignored, nodes);
        }
    }

    private String collectLabels(List<BuildNode> nodes) {
        String value = null;
        for (BuildNode node : nodes) {
            value = join(value, node.builder.label);
            value = join(value, collectLabels(node.children));
        }
        return value;
    }

    private static boolean hasAction(List<AccessibilityAction> actions, String id) {
        for (AccessibilityAction action : actions) {
            if (id.equals(action.getId())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isInteractiveRole(AccessibilityRole role) {
        return role == AccessibilityRole.BUTTON || role == AccessibilityRole.TOGGLE_BUTTON ||
                role == AccessibilityRole.CHECKBOX || role == AccessibilityRole.RADIO_BUTTON ||
                role == AccessibilityRole.SWITCH || role == AccessibilityRole.LINK ||
                role == AccessibilityRole.TEXT_FIELD || role == AccessibilityRole.SEARCH_FIELD ||
                role == AccessibilityRole.SLIDER || role == AccessibilityRole.TAB ||
                role == AccessibilityRole.MENU_ITEM || role == AccessibilityRole.SPIN_BUTTON ||
                role == AccessibilityRole.COMBO_BOX || role == AccessibilityRole.TREE_ITEM;
    }

    private static String firstNonEmpty(String first, String second) {
        return !isEmpty(first) ? first : second;
    }

    private static String join(String first, String second) {
        if (isEmpty(first)) {
            return second;
        }
        if (isEmpty(second)) {
            return first;
        }
        return first + ", " + second;
    }

    private static boolean isEmpty(String value) {
        return value == null || value.length() == 0;
    }

    private static final class BuildNode {
        long id;
        Component component;
        AccessibilityNodeSnapshot.Builder builder = new AccessibilityNodeSnapshot.Builder();
        List<BuildNode> children = new ArrayList<BuildNode>();
    }

    private static final class SortKeyComparator implements Comparator<BuildNode> {
        private static final SortKeyComparator INSTANCE = new SortKeyComparator();

        @Override
        public int compare(BuildNode a, BuildNode b) {
            boolean an = Double.isNaN(a.builder.sortKey);
            boolean bn = Double.isNaN(b.builder.sortKey);
            if (an && bn) {
                return 0;
            }
            if (an) {
                return 1;
            }
            if (bn) {
                return -1;
            }
            return Double.compare(a.builder.sortKey, b.builder.sortKey);
        }
    }

    private static final class FocusHandler implements AccessibilityAction.Handler {
        private static final FocusHandler INSTANCE = new FocusHandler();

        @Override
        public boolean perform(Component source, Object argument) {
            if (!source.isEnabled()) {
                return false;
            }
            source.requestFocus();
            return true;
        }
    }

    private static final class ActivateHandler implements AccessibilityAction.Handler {
        private static final ActivateHandler INSTANCE = new ActivateHandler();

        @Override
        public boolean perform(Component source, Object argument) {
            if (!source.isEnabled()) {
                return false;
            }
            // Touch-only ports need not map a hardware GAME_FIRE key. Invoke
            // the button's semantic action, including CheckBox/RadioButton
            // state changes, without routing it through keyboard translation.
            Button button = (Button) source;
            button.pressed();
            button.released();
            return true;
        }
    }

    // A picker opens its choices on the release of a tap, which is what this sends it.
    private static final class ComboOpenHandler implements AccessibilityAction.Handler {
        private static final ComboOpenHandler INSTANCE = new ComboOpenHandler();

        @Override
        public boolean perform(Component source, Object argument) {
            if (!source.isEnabled()) {
                return false;
            }
            source.pointerReleased(source.getAbsoluteX() + source.getWidth() / 2,
                    source.getAbsoluteY() + source.getHeight() / 2);
            return true;
        }
    }

    /// Toggles a Switch the way a tap does, so its animation runs and its action
    /// listeners hear of the change: setValue() alone fires the change listeners only.
    private static final class SwitchActivateHandler implements AccessibilityAction.Handler {
        private static final SwitchActivateHandler INSTANCE = new SwitchActivateHandler();

        @Override
        public boolean perform(Component source, Object argument) {
            if (!source.isEnabled()) {
                return false;
            }
            int x = source.getAbsoluteX() + source.getWidth() / 2;
            int y = source.getAbsoluteY() + source.getHeight() / 2;
            source.pointerPressed(x, y);
            source.pointerReleased(x, y);
            return true;
        }
    }

    /// Runs one of the lead component's own actions on the lead, whatever node the
    /// platform delivered it to.
    private static final class LeadHandler implements AccessibilityAction.Handler {
        private final Container owner;
        private final Component lead;
        private final AccessibilityAction action;

        private LeadHandler(Container owner, Component lead, AccessibilityAction action) {
            this.owner = owner;
            this.lead = lead;
            this.action = action;
        }

        @Override
        public boolean perform(Component source, Object argument) {
            // The action was built from this lead's node, so it only applies while this
            // lead is still the container's: a replaced lead may be another kind of
            // control (a Slider where a Button was), and its action would misfire.
            // A lead change invalidates the tree, so the next snapshot carries the new
            // lead's actions.
            if (owner.getLeadComponent() != lead) { // NOPMD CompareObjectsWithEquals - identity of the lead instance
                return false;
            }
            // The container must be on screen. The lead need not be in the tree at all:
            // ToastBar's lead button is never added, only assigned; but a lead that IS in
            // a tree and was removed from it is gone.
            if (owner.getTopLevelContainer() == null
                    || (lead.getParent() != null && lead.getTopLevelContainer() == null)) {
                return false;
            }
            return action.perform(lead, argument);
        }
    }

    private static final class ListActivateHandler implements AccessibilityAction.Handler {
        private final com.codename1.ui.List list;
        private final int index;

        private ListActivateHandler(com.codename1.ui.List list, int index) {
            this.list = list;
            this.index = index;
        }

        @Override
        public boolean perform(Component source, Object argument) {
            if (!list.isEnabled()) {
                return false;
            }
            return list.accessibilityActivateItem(index);
        }
    }

    private static final class ListScrollHandler implements AccessibilityAction.Handler {
        private final com.codename1.ui.List list;
        private final int direction;

        private ListScrollHandler(com.codename1.ui.List list, int direction) {
            this.list = list;
            this.direction = direction;
        }

        @Override
        public boolean perform(Component source, Object argument) {
            if (!list.isEnabled() || list.size() == 0) {
                return false;
            }
            int selected = list.getSelectedIndex();
            if (selected < 0) {
                selected = direction > 0 ? 0 : list.size() - 1;
            } else {
                selected = Math.max(0, Math.min(list.size() - 1, selected + direction));
            }
            if (selected == list.getSelectedIndex()) {
                return false;
            }
            if (list instanceof com.codename1.ui.ComboBox) {
                return list.accessibilityActivateItem(selected);
            }
            list.setSelectedIndex(selected);
            return true;
        }
    }

    private static final class SliderAdjustmentHandler implements AccessibilityAction.Handler {
        private final Slider slider;
        private final int direction;

        private SliderAdjustmentHandler(Slider slider, int direction) {
            this.slider = slider;
            this.direction = direction;
        }

        @Override
        public boolean perform(Component source, Object argument) {
            if (!slider.isEditable()) {
                // it was when the action was offered
                return false;
            }
            int increment = Math.max(1, slider.getIncrements());
            int value = slider.getProgress() + direction * increment;
            slider.setProgress(Math.max(slider.getMinValue(), Math.min(slider.getMaxValue(), value)));
            return true;
        }
    }

    private static final class SetTextHandler implements AccessibilityAction.Handler {
        private final TextArea text;

        private SetTextHandler(TextArea text) {
            this.text = text;
        }

        @Override
        public boolean perform(Component source, Object argument) {
            // asked again: the field may have become read-only since the action was offered
            if (!(argument instanceof String) || !text.isEditable()) {
                return false;
            }
            text.setText((String) argument);
            return true;
        }
    }

    private static final class HolderSetTextHandler implements AccessibilityAction.Handler {
        private final TextHolder text;

        private HolderSetTextHandler(TextHolder text) {
            this.text = text;
        }

        @Override
        public boolean perform(Component source, Object argument) {
            if (!(argument instanceof String) || Boolean.TRUE.equals(source.getSemantics().getReadOnly())) {
                return false;
            }
            text.setText((String) argument);
            return true;
        }
    }
}
