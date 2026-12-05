package com.codenameone.examples.hellocodenameone.tests;

import com.codename1.ui.Container;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FoldLayout;
import com.codename1.ui.layouts.Layout;

/// A media screen moving into table-top posture: flat, the player and its controls sit side by
/// side; half folded along a horizontal hinge, the player moves above the crease and the controls
/// below it, like a laptop.
public class FoldTableTopScreenshotTest extends AbstractFoldAnimationScreenshotTest {
    @Override
    protected Layout createFoldLayout() {
        return new FoldLayout(FoldLayout.FALLBACK_SPLIT);
    }

    @Override
    protected void populate(Container c) {
        Container player = new Container(new BorderLayout());
        player.add(BorderLayout.CENTER, tile("Player", PALETTE[3]));
        Container controls = new Container(BoxLayout.y());
        controls.add(tile("Play", PALETTE[2]));
        controls.add(tile("Seek", PALETTE[1]));
        c.add(FoldLayout.PRIMARY, player);
        c.add(FoldLayout.SECONDARY, controls);
    }

    @Override
    protected boolean isVerticalHinge() {
        return false;
    }
}
