package com.codenameone.examples.hellocodenameone.tests;

import com.codename1.ui.Container;
import com.codename1.ui.layouts.FoldAvoidingLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.Layout;

/// The same grid on a flip phone: as it half folds along a horizontal hinge, the rows move apart
/// so the top half and the bottom half each keep whole tiles.
public class FoldFlipGridScreenshotTest extends AbstractFoldAnimationScreenshotTest {
    @Override
    protected Layout createFoldLayout() {
        return new FoldAvoidingLayout(new GridLayout(2, 3));
    }

    @Override
    protected void populate(Container c) {
        for (int i = 0; i < PALETTE.length; i++) {
            c.add(tile("Tile " + (i + 1), PALETTE[i]));
        }
    }

    @Override
    protected boolean isVerticalHinge() {
        return false;
    }
}
