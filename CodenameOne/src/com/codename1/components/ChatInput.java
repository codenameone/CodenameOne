/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.components;

import com.codename1.ui.Button;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.TextField;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.DataChangedListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;

/// The input strip at the bottom of a [ChatView]. Contains an
/// optional attach button, a text field that grows with its content, an
/// optional voice button, and a send button.
///
/// The message is sent by the send button, and by the key that finishes
/// editing where the platform's keyboard has one for a field of several
/// lines. Leaving the field, or closing the keyboard, never sends: the text
/// stays as a draft. On iOS the keyboard's Return key starts a new line.
///
/// Each button is exposed via a setter ([#setOnAttach],
/// [#setOnVoice], [#setOnSend]) and visible only when its listener
/// is non-null. Listeners receive an [ActionEvent] whose `source`
/// is this [ChatInput].
///
/// Default UIIDs: `ChatInput` on the container, `ChatInputField` on
/// the text field, `ChatSendButton` / `ChatAttachButton` /
/// `ChatVoiceButton` on the respective buttons; the emoji button shares
/// `ChatAttachButton`.
public class ChatInput extends Container {
    private final TextField field;
    private final Button send;
    private final Button attach;
    private final Button voice;
    private final Button emoji;
    private EmojiPicker picker;

    private ActionListener onSend;
    private ActionListener onAttach;
    private ActionListener onVoice;

    /// What [#clear()] removed, until editing ends, starts anew or the user types again.
    private String cleared;

    public ChatInput() {
        super(new BorderLayout());
        setUIID("ChatInput");
        field = new TextField() {
            // Every port calls this as an editor opens. The one that was open on the text
            // sent is gone by then, so what this one reports was typed in it.
            @Override
            public void registerAsInputDevice() {
                cleared = null;
                super.registerAsInputDevice();
            }
        };
        field.setUIID("ChatInputField");
        field.setSingleLineTextArea(false);
        field.setHint("Message");
        send = new Button("Send");
        send.setUIID("ChatSendButton");
        send.setVisible(false);
        attach = new Button("+");
        attach.setUIID("ChatAttachButton");
        attach.setVisible(false);
        voice = new Button("Mic");
        voice.setUIID("ChatVoiceButton");
        voice.setVisible(false);

        // A Done listener and not an action listener: the action event of a text
        // field says that editing ended, for whatever reason, so an action listener
        // sent the half-written message of a user who tapped anything else.
        field.setDoneListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                fireSendIfNonEmpty();
            }
        });
        // The bar iOS puts above the keyboard holds only Done and Next, and it covers
        // this strip, the send button included, wherever the form is not resized for it.
        field.putClientProperty("iosHideToolbar", Boolean.TRUE);
        // The native editor writes its text back when it closes, and it can close after
        // the message was sent and the field cleared: tapping Send is what closes it.
        // The text that comes back is the message just sent, not a new draft.
        field.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                String sent = cleared;
                cleared = null;
                if (sent != null && sent.equals(getText())) {
                    field.setText("");
                }
            }
        });
        // A change that editing does not end on is the user typing, and may well be the
        // same words again. Later, because the closing editor changes the text first and
        // reports the end of editing after that, in one go.
        field.addDataChangedListener(new DataChangedListener() {
            @Override
            public void dataChanged(int type, int index) {
                if (cleared != null && getText().length() > 0) {
                    Display.getInstance().callSerially(new Runnable() {
                        @Override
                        public void run() {
                            cleared = null;
                        }
                    });
                }
            }
        });
        send.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                fireSendIfNonEmpty();
            }
        });
        attach.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                if (onAttach != null) {
                    onAttach.actionPerformed(new ActionEvent(ChatInput.this));
                }
            }
        });
        voice.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                if (onVoice != null) {
                    onVoice.actionPerformed(new ActionEvent(ChatInput.this));
                }
            }
        });

        emoji = new Button();
        // styled like the attach button, which every theme defines
        emoji.setUIID("ChatAttachButton");
        FontImage.setMaterialIcon(emoji, FontImage.MATERIAL_SENTIMENT_SATISFIED, 4);
        emoji.setAccessibilityText("Emoji");
        emoji.setVisible(false);
        emoji.setHidden(true);
        emoji.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent evt) {
                toggleEmoji();
            }
        });

        Container right = new Container(new BoxLayout(BoxLayout.X_AXIS));
        right.add(emoji);
        right.add(voice);
        right.add(send);
        add(BorderLayout.WEST, attach);
        add(BorderLayout.CENTER, field);
        add(BorderLayout.EAST, right);
    }

    public TextField getField() {
        return field;
    }

    public String getText() {
        return field.getText() == null ? "" : field.getText();
    }

    public void setText(String text) {
        field.setText(text);
    }

    /// Empties the field, for good: a native editor still open on the old text
    /// does not bring it back when it closes.
    public void clear() {
        String text = getText();
        field.setText("");
        if (text.length() > 0) {
            cleared = text;
        }
    }

    public ChatInput setOnSend(ActionListener listener) {
        this.onSend = listener;
        send.setVisible(listener != null);
        return this;
    }

    public ChatInput setOnAttach(ActionListener listener) {
        this.onAttach = listener;
        attach.setVisible(listener != null);
        return this;
    }

    public ChatInput setOnVoice(ActionListener listener) {
        this.onVoice = listener;
        voice.setVisible(listener != null);
        return this;
    }

    /// Shows an emoji button that opens an [EmojiPicker] under the field;
    /// a picked emoji goes in at the cursor. Off by default.
    ///
    /// #### Parameters
    ///
    /// - `enabled`: true to show the button
    ///
    /// #### Returns
    ///
    /// this input
    public ChatInput setEmojiEnabled(boolean enabled) {
        emoji.setVisible(enabled);
        emoji.setHidden(!enabled);
        if (!enabled && picker != null && picker.getParent() != null) {
            toggleEmoji();
        }
        return this;
    }

    /// The emoji button, hidden unless [#setEmojiEnabled(boolean)] is on.
    public Button getEmojiButton() {
        return emoji;
    }

    /// Opens or closes the emoji picker under the field.
    public void toggleEmoji() {
        if (picker == null) {
            picker = new EmojiPicker();
            picker.setName("ChatEmojiPicker");
            picker.bindTo(field);
            picker.setPreferredH(Display.getInstance().convertToPixels(45));
        }
        if (picker.getParent() == null) {
            add(BorderLayout.SOUTH, picker);
        } else {
            removeComponent(picker);
        }
        Form f = getComponentForm();
        if (f != null) {
            f.revalidateLater();
        }
    }

    /// Whether the emoji picker is open.
    public boolean isEmojiOpen() {
        return picker != null && picker.getParent() != null;
    }

    public Button getSendButton() {
        return send;
    }

    public Button getAttachButton() {
        return attach;
    }

    public Button getVoiceButton() {
        return voice;
    }

    private void fireSendIfNonEmpty() {
        String t = getText();
        if (t.length() == 0 || onSend == null) {
            return;
        }
        onSend.actionPerformed(new ActionEvent(this));
    }
}
