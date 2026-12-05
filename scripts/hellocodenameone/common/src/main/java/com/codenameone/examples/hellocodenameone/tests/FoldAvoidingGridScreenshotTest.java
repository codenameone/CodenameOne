package com.codenameone.examples.hellocodenameone.tests;

import com.codename1.ui.Container;
import com.codename1.ui.layouts.FoldAvoidingLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.layouts.Layout;

/// An ordinary grid wrapped in `FoldAvoidingLayout` on a book foldable: as the vertical hinge
/// appears, the two columns move apart so no tile sits under the crease.
public class FoldAvoidingGridScreenshotTest extends AbstractFoldAnimationScreenshotTest {
    @Override
    protected Layout createFoldLayout() {
        return new FoldAvoidingLayout(new GridLayout(3, 2));
    }

    @Override
    protected void populate(Container c) {
        for (int i = 0; i < PALETTE.length; i++) {
            c.add(tile("Tile " + (i + 1), PALETTE[i]));
        }
    }

    @Override
    protected boolean isVerticalHinge() {
        return true;
    }
}
