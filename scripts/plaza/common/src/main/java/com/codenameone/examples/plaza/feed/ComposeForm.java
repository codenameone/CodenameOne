/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.plaza.feed;

import com.codename1.appkit.Net;
import com.codename1.io.FileSystemStorage;
import com.codename1.io.Util;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.TextArea;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.util.Base64;
import com.codenameone.examples.plaza.api.GroupDto;
import com.codenameone.examples.plaza.api.MediaUploadDto;
import com.codenameone.examples.plaza.api.NetworkDto;
import com.codenameone.examples.plaza.api.NewPostDto;
import com.codenameone.examples.plaza.api.PostTypeDto;
import com.codenameone.examples.plaza.net.Api;
import com.codenameone.examples.plaza.ui.Lang;
import com.codenameone.examples.plaza.ui.Photos;
import com.codenameone.examples.plaza.ui.Ui;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/// Writing a post. The form is made from the post type chosen: a title, text
/// with a live count against the type's limit, a link, tags, pictures up to
/// the type's number, a video, the group and who may see it -- each only when
/// the type or the network has it on. The server checks the same rules again.
public final class ComposeForm {
    private static final int LARGEST_VIDEO = 20 * 1024 * 1024;

    private final Form previous;
    private final Form form;
    private final Runnable posted;
    private final Container fields = new Container(BoxLayout.y());
    private final List<PostTypeDto> types = Network.postable();
    private final List<byte[]> images = new ArrayList<byte[]>();
    private final List<Image> pictures = new ArrayList<Image>();
    private final List<String> groupIds = new ArrayList<String>();
    private PostTypeDto type;
    private TextField title;
    private TextArea text;
    private TextField link;
    private TextField tags;
    private Label counter;
    private byte[] video;
    private String group = "";
    private String visibility;

    private ComposeForm(Form previous, Runnable posted) {
        this.previous = previous;
        this.posted = posted;
        form = Ui.form("New post", "Compose");
        Ui.back(form, previous);
        visibility = Network.get().defaultVisibility();
        type = types.get(0);
        Container page = Ui.page();
        if (types.size() > 1) {
            String[] labels = new String[types.size()];
            String[] values = new String[types.size()];
            for (int iter = 0; iter < labels.length; iter++) {
                labels[iter] = types.get(iter).name();
                values[iter] = types.get(iter).id();
            }
            page.add(Ui.choice("type", labels, values, type.id(), value -> {
                type = Network.type(value);
                images.clear();
                pictures.clear();
                video = null;
                build();
            }, Math.min(3, labels.length)));
        }
        page.add(fields);
        page.add(Ui.primary("Post", "publish", e -> publish()));
        form.add(BorderLayout.CENTER, page);
        build();
    }

    /// @param posted runs after a post was made, for the feed to read again
    public static void show(Form previous, Runnable posted) {
        if (Network.postable().isEmpty()) {
            return;
        }
        ComposeForm screen = new ComposeForm(previous, posted);
        screen.form.show();
        if (Network.get().groups()) {
            screen.groups();
        }
    }

    private void build() {
        fields.removeAll();
        title = null;
        text = null;
        link = null;
        tags = null;
        counter = null;
        if (type.title()) {
            title = Ui.field(fields, "Title", "title", "");
        }
        if (type.text()) {
            fields.add(Ui.label("Text", "WlLabel"));
            text = new TextArea("", 4, 40);
            text.setUIID("WlField");
            text.setName("text");
            text.setGrowByContent(true);
            counter = Ui.label("0 / " + type.textMax(), "WlMuted");
            counter.setShouldLocalize(false);
            counter.setName("counter");
            text.addDataChangedListener((kind, index) -> counter.setText(text.getText().length() + " / "
                    + type.textMax()));
            fields.add(text).add(counter);
        }
        if (type.link()) {
            link = Ui.field(fields, "Link", "link", "https://");
        }
        if (type.tags()) {
            tags = Ui.field(fields, "Tags", "tags", "photo travel");
        }
        if (type.images() > 0) {
            fields.add(Ui.label(type.images() == 1 ? "Picture" : "Pictures", "WlLabel"));
            fields.add(strip());
        }
        if (type.video()) {
            fields.add(Ui.label("Video", "WlLabel"));
            fields.add(Ui.secondary(video == null ? "Choose a video" : "Video chosen", "pick-video",
                    e -> chooseVideo()));
        }
        if (Network.get().groups() && !groupIds.isEmpty()) {
            fields.add(groupChoice());
        }
        if (Network.get().visibilityChoice() && Network.graph()) {
            fields.add(Ui.label("Who can see it", "WlLabel"));
            String second = "FRIEND".equals(Network.get().relationship()) ? "FRIENDS" : "FOLLOWERS";
            fields.add(Ui.choice("visibility", new String[] {"Everyone", "FRIENDS".equals(second) ? "Friends"
                    : "Followers"}, new String[] {"PUBLIC", second}, visibility, value -> visibility = value));
        }
        form.revalidate();
    }

    private Container strip() {
        Container strip = new Container(new FlowLayout());
        strip.setName("pictures");
        for (final Image picture : pictures) {
            Button thumb = new Button(picture.scaledWidth(CN.convertToPixels(18f)), "WlGridCell");
            thumb.setName("picture-" + pictures.indexOf(picture));
            thumb.addActionListener(e -> {
                int at = pictures.indexOf(picture);
                pictures.remove(at);
                images.remove(at);
                build();
            });
            strip.add(thumb);
        }
        if (pictures.size() < type.images()) {
            strip.add(Ui.secondary("Gallery", "add-gallery", e -> Photos.gallery(this::added)));
            strip.add(Ui.secondary("Camera", "add-camera", e -> Photos.camera(this::added)));
        }
        return strip;
    }

    private void added(byte[] jpeg, Image picture) {
        if (jpeg == null || pictures.size() >= type.images()) {
            return;
        }
        images.add(jpeg);
        pictures.add(picture);
        build();
    }

    private void chooseVideo() {
        Display.getInstance().openGallery(e -> {
            if (e == null || !(e.getSource() instanceof String)) {
                return;
            }
            String path = (String) e.getSource();
            try {
                InputStream in = FileSystemStorage.getInstance().openInputStream(path);
                byte[] bytes = Util.readInputStream(in);
                Util.cleanup(in);
                if (bytes.length > LARGEST_VIDEO) {
                    Ui.say("That video is too large");
                    return;
                }
                video = bytes;
                build();
            } catch (IOException failed) {
                Ui.say("That video could not be read");
            }
        }, CN.GALLERY_VIDEO);
    }

    private void groups() {
        Api.social().groups(Net.to(found -> {
            List<GroupDto> mine = new ArrayList<GroupDto>();
            for (GroupDto each : found) {
                if (each.joined()) {
                    mine.add(each);
                }
            }
            for (GroupDto each : mine) {
                groupIds.add(each.id());
            }
            groupNames = new String[mine.size() + 1];
            groupNames[0] = "No " + Network.get().groupNoun();
            for (int iter = 0; iter < mine.size(); iter++) {
                groupNames[iter + 1] = mine.get(iter).name();
            }
            build();
        }, (status, message) -> { }));
    }

    private String[] groupNames = new String[0];

    private Container groupChoice() {
        Container box = new Container(BoxLayout.y());
        box.add(Ui.label(Network.groupName(), "WlLabel"));
        final String[] values = new String[groupNames.length];
        values[0] = "";
        for (int iter = 1; iter < values.length; iter++) {
            values[iter] = groupIds.get(iter - 1);
        }
        box.add(Ui.choice("group", groupNames, values, group, value -> group = value, 2));
        return box;
    }

    private static String value(TextField field) {
        return field == null ? "" : field.getText().trim();
    }

    private void publish() {
        String body = text == null ? "" : text.getText().trim();
        String head = value(title);
        String address = value(link);
        if (type.requireMedia() && images.isEmpty() && video == null) {
            Ui.say("This needs a picture or a video");
            return;
        }
        if (body.length() > type.textMax()) {
            Ui.say("The text is too long");
            return;
        }
        if (body.length() == 0 && head.length() == 0 && address.length() == 0 && images.isEmpty()
                && video == null) {
            Ui.say("Write something first");
            return;
        }
        if (address.length() > 0 && !address.regionMatches(true, 0, "http://", 0, 7)
                && !address.regionMatches(true, 0, "https://", 0, 8)) {
            Ui.say("The link must be a web address");
            return;
        }
        final NewPostDto draft = new NewPostDto(type.id(), head, body, address, tagList(), new ArrayList<String>(),
                group, visibility, "");
        upload(0, new ArrayList<String>(), draft);
    }

    private List<String> tagList() {
        List<String> out = new ArrayList<String>();
        String raw = value(tags);
        StringBuilder current = new StringBuilder();
        for (int iter = 0; iter <= raw.length(); iter++) {
            char c = iter < raw.length() ? raw.charAt(iter) : ' ';
            if (c == ' ' || c == ',' || c == '\n') {
                if (current.length() > 0) {
                    out.add(current.toString());
                    current.setLength(0);
                }
            } else if (c != '#') {
                current.append(c);
            }
        }
        return out;
    }

    /// Stores the pictures, then the video, one after another, and then posts.
    private void upload(final int index, final List<String> made, final NewPostDto draft) {
        int total = images.size() + (video == null ? 0 : 1);
        if (index >= total) {
            Api.post().publish(new NewPostDto(draft.type(), draft.title(), draft.text(), draft.link(),
                    draft.tags(), made, draft.group(), draft.visibility(), ""), Net.to(post -> {
                        PostCache.put(post);
                        if (posted != null) {
                            posted.run();
                        }
                        previous.showBack();
                    }, Ui::fail));
            return;
        }
        MediaUploadDto media;
        if (index < images.size()) {
            Image picture = pictures.get(index);
            media = new MediaUploadDto("image/jpeg", Base64.encodeNoNewline(images.get(index)),
                    picture.getWidth(), picture.getHeight());
        } else {
            media = new MediaUploadDto("video/mp4", Base64.encodeNoNewline(video), 0, 0);
        }
        Api.post().upload(media, Net.to(stored -> {
            made.add(stored.id());
            upload(index + 1, made, draft);
        }, Ui::fail));
    }
}
