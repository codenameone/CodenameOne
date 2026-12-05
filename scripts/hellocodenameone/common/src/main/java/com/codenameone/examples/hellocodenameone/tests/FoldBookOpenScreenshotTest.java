package com.codenameone.examples.hellocodenameone.tests;

import com.codename1.ui.Container;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FoldLayout;
import com.codename1.ui.layouts.Layout;

/// A list/detail screen on a book-style foldable: closed, only the list shows; opened, the list
/// stays on the left of the vertical hinge and the detail pane slides in on the right.
public class FoldBookOpenScreenshotTest extends AbstractFoldAnimationScreenshotTest {
    @Override
    protected Layout createFoldLayout() {
        return new FoldLayout(FoldLayout.FALLBACK_PRIMARY_ONLY);
    }

    @Override
    protected void populate(Container c) {
        Container list = new Container(BoxLayout.y());
        for (int i = 0; i < 4; i++) {
            list.add(tile("Item " + (i + 1), PALETTE[i]));
        }
        Container detail = new Container(BoxLayout.y());
        detail.add(tile("Detail", PALETTE[5]));
        detail.add(tile("Body", PALETTE[4]));
        c.add(FoldLayout.PRIMARY, list);
        c.add(FoldLayout.SECONDARY, detail);
    }

    @Override
    protected boolean isVerticalHinge() {
        return true;
    }
}
