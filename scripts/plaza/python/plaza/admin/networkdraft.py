"""The network as the admin is editing it: plain values a form can bind to,
turned back into the DTO the server publishes."""
from java.com.codenameone.examples.plaza.api import NetworkDto, PostTypeDto


class TypeDraft:
    def __init__(self):
        self.id = ""
        self.name = ""
        self.icon = "edit"
        self.title = False
        self.text = True
        self.textMax = 500
        self.images = 0
        self.video = False
        self.link = False
        self.tags = False
        self.requireMedia = False
        self.staffOnly = False

    @staticmethod
    def of(t):
        out = TypeDraft()
        out.id = t.id()
        out.name = t.name()
        out.icon = t.icon()
        out.title = t.title()
        out.text = t.text()
        out.textMax = t.textMax()
        out.images = t.images()
        out.video = t.video()
        out.link = t.link()
        out.tags = t.tags()
        out.requireMedia = t.requireMedia()
        out.staffOnly = t.staffOnly()
        return out

    def toDto(self):
        return PostTypeDto(self.id.strip(), self.name.strip(), self.icon.strip(), self.title, self.text,
                           self.textMax, self.images, self.video, self.link, self.tags, self.requireMedia,
                           self.staffOnly)


class NetworkDraft:
    def __init__(self):
        self.version = 0
        self.name = ""
        self.tagline = ""
        self.preset = ""
        self.relationship = "FOLLOW"
        self.groups = False
        self.groupNoun = "group"
        self.postTypes = []
        self.reactionStyle = "SINGLE"
        self.reactions = "like"
        self.comments = "FLAT"
        self.commentDepth = 1
        self.reposts = False
        self.saves = False
        self.layout = "LIST"
        self.ordering = "LATEST"
        self.topWindowHours = 24
        self.hotHalfLifeHours = 12
        self.defaultVisibility = "PUBLIC"
        self.visibilityChoice = False
        self.celebrityThreshold = 1000
        self.reportReasons = ""
        self.autoHideReports = 3
        self.bannedWords = ""
        self.approveNewAccounts = False
        self.postsPerHour = 30
        self.primaryColor = "#1d6fe0"
        self.accentColor = "#e0461d"
        self.cornerRadius = 12

    @staticmethod
    def of(n):
        out = NetworkDraft()
        out.version = n.version()
        out.name = n.name()
        out.tagline = n.tagline()
        out.preset = n.preset()
        out.relationship = n.relationship()
        out.groups = n.groups()
        out.groupNoun = n.groupNoun()
        if n.postTypes() is not None:
            for t in n.postTypes():
                out.postTypes.append(TypeDraft.of(t))
        out.reactionStyle = n.reactionStyle()
        out.reactions = join(n.reactions())
        out.comments = n.comments()
        out.commentDepth = n.commentDepth()
        out.reposts = n.reposts()
        out.saves = n.saves()
        out.layout = n.layout()
        out.ordering = n.ordering()
        out.topWindowHours = n.topWindowHours()
        out.hotHalfLifeHours = n.hotHalfLifeHours()
        out.defaultVisibility = n.defaultVisibility()
        out.visibilityChoice = n.visibilityChoice()
        out.celebrityThreshold = n.celebrityThreshold()
        out.reportReasons = join(n.reportReasons())
        out.autoHideReports = n.autoHideReports()
        out.bannedWords = join(n.bannedWords())
        out.approveNewAccounts = n.approveNewAccounts()
        out.postsPerHour = n.postsPerHour()
        out.primaryColor = n.primaryColor()
        out.accentColor = n.accentColor()
        out.cornerRadius = n.cornerRadius()
        return out

    def toDto(self):
        types = [t.toDto() for t in self.postTypes]
        kinds = words(self.reactions)
        if "VOTE" == self.reactionStyle:
            kinds = words("up,down")
        elif "SINGLE" == self.reactionStyle:
            kinds = words("like")
        return NetworkDto(self.version, self.name.strip(), self.tagline.strip(), self.preset, self.relationship,
                          self.groups, self.groupNoun.strip(), types, self.reactionStyle, kinds, self.comments,
                          self.commentDepth, self.reposts, self.saves, self.layout, self.ordering,
                          self.topWindowHours, self.hotHalfLifeHours, self.defaultVisibility,
                          self.visibilityChoice, self.celebrityThreshold, words(self.reportReasons),
                          self.autoHideReports, words(self.bannedWords), self.approveNewAccounts,
                          self.postsPerHour, self.primaryColor.strip(), self.accentColor.strip(),
                          self.cornerRadius)


def words(line):
    """The comma separated words of ``line``, trimmed, with the empty ones left out."""
    out = []
    for w in (line or "").split(","):
        w = w.strip()
        if w:
            out.append(w)
    return out


def join(ws):
    if ws is None:
        return ""
    return ", ".join(str(w) for w in ws)
