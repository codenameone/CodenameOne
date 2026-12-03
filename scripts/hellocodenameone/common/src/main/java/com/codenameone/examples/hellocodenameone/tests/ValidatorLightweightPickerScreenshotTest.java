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
package com.codenameone.examples.hellocodenameone.tests;

import com.codename1.ui.Form;
import com.codename1.ui.PickerComponent;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.spinner.Picker;
import com.codename1.ui.util.UITimer;
import com.codename1.ui.validation.LengthConstraint;
import com.codename1.ui.validation.Validator;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

public class ValidatorLightweightPickerScreenshotTest extends BaseTest {
    private Picker picker;
    private final List<TextField> fields = new ArrayList<>();
    private boolean originalValidateOnEveryKey;
    private Date fixedBirthDate;

    @Override
    public boolean runTest() {
        Form form = createForm("Validator + Picker", BoxLayout.y(), "ValidatorLightweightPicker");
        originalValidateOnEveryKey = Validator.isValidateOnEveryKey();
        Validator.setValidateOnEveryKey(true);

        fixedBirthDate = new Date(
                LocalDate.of(2026, 4, 11)
                        .atStartOfDay(ZoneId.systemDefault())
                        .toInstant()
                        .toEpochMilli()
        );
        PickerComponent birthDate = PickerComponent.createDate(fixedBirthDate).label("Birthdate");
        picker = birthDate.getPicker();
        picker.setUseLightweightPopup(true);
        form.add(birthDate);

        Validator validator = new Validator();
        validator.setValidationFailureHighlightMode(Validator.HighlightMode.EMBLEM);
        validator.setValidationEmblemPositionX(1f);

        for (int i = 1; i <= 12; i++) {
            TextField tf = new TextField();
            tf.setHint("Field " + i);
            form.add(tf);
            fields.add(tf);
            validator.addConstraint(tf, new LengthConstraint(5, "Must be at least 5 chars"));
        }

        form.show();
        return true;
    }

    @Override
    protected void registerReadyCallback(Form parent, Runnable run) {
        for (TextField field : fields) {
            field.setText("x");
            // The focused field's caret blinks, so whether it is in the
            // capture depended on when the shot landed. Keep it off for good.
            field.setCursorBlinkTimeOn(0);
            field.setCursorBlinkTimeOff(Integer.MAX_VALUE);
        }
        picker.setDate(fixedBirthDate);
        picker.startEditingAsync();
        parent.revalidate();
        parent.repaint();
        UITimer.timer(2000, false, parent, run);
    }

    @Override
    public void cleanup() {
        Validator.setValidateOnEveryKey(originalValidateOnEveryKey);
        fields.clear();
        super.cleanup();
    }
}
