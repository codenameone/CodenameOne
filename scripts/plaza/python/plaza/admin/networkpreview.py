"""What a draft network would look like: four sample posts in the layout the
admin chose, on the colours and corners the admin chose."""
import time

from java.com.codename1.ui import CN, Container
from java.com.codename1.ui.layouts import BoxLayout, GridLayout, LayeredLayout
from java.com.codenameone.examples.plaza.api import PostDto

from plaza.feed import postview
from plaza.feed.postview import PostView
from plaza.ui import ui

_SAMPLES = ("Welcome everyone. This is how a post looks on this network.",
            "Short and sweet. #hello",
            "A longer one, to show how the text is cut in a list and kept whole in a card, "
            "with a few more words so that there is something to cut.",
            "Last of the samples, from someone you follow.")
_AUTHORS = ("Alex Rivera", "Sam Chen", "Priya Nair", "Jo Weber")


def build(draft, width):
    posts = Container(BoxLayout.y())
    posts.setName("preview")
    layout = draft.layout() or "LIST"
    samples = _samples(draft)
    if "GRID" == layout:
        grid = Container(GridLayout(2, 2))
        for post in samples:
            cell = Container(BoxLayout.y())
            cell.setUIID("PzGridCell")
            cell.add(ui.text(post.text(), "PzThumbText"))
            grid.add(cell)
        posts.add(grid)
    elif "MASONRY" == layout:
        left = Container(BoxLayout.y())
        right = Container(BoxLayout.y())
        for i, post in enumerate(samples):
            (left if i % 2 == 0 else right).add(PostView(post, postview.CARD, width // 2, None, draft))
        posts.add(GridLayout.encloseIn(2, left, right))
    else:
        mode = postview.CARD if "CARDS" == layout else postview.ROW
        for post in samples:
            posts.add(PostView(post, mode, width, None, draft))
    # A layer over the posts takes the touches, so a sample cannot be opened.
    glass = Container(LayeredLayout())
    glass.add(posts)
    glass.add(Container())
    return glass


def _samples(draft):
    out = []
    types = draft.postTypes()
    n = 0 if types is None else types.size()
    now = int(time.time() * 1000)
    for i in range(len(_SAMPLES)):
        t = types.get(i % n) if n > 0 else None
        text = _SAMPLES[i]
        if t is not None and t.textMax() > 0 and len(text) > t.textMax():
            text = text[:t.textMax()]
        out.append(PostDto("preview-" + str(i), "post" if t is None else t.id(), "sample" + str(i),
                           _AUTHORS[i], "", now - (i + 1) * 600000,
                           (t.name() + " " + str(i + 1)) if t is not None and t.title() else "",
                           "" if t is not None and not t.text() else text,
                           "https://example.com/story" if t is not None and t.link() and i == 1 else "",
                           [], [], "", "", draft.defaultVisibility(), "live"))
    return out


def sideWidth():
    return CN.convertToPixels(90.0)
