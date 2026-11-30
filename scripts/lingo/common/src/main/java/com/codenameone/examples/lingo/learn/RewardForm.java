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
package com.codenameone.examples.lingo.learn;

import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Label;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codename1.ui.plaf.UIManager;
import com.codenameone.examples.lingo.api.AchievementDto;
import com.codenameone.examples.lingo.api.CourseDto;
import com.codenameone.examples.lingo.api.LessonDto;
import com.codenameone.examples.lingo.api.ProgressDto;
import com.codenameone.examples.lingo.ui.Lang;
import com.codenameone.examples.lingo.ui.Ui;
import java.util.Random;

/// The end of a lesson: the experience counting up, the score, the streak,
/// and every badge it unlocked. Finishing a course offers the certificate.
final class RewardForm {
    private RewardForm() {
    }

    static void show(final CourseDto course, LessonDto lesson, int score,
            final ProgressDto progress, final Form previous) {
        LearnHome.stats = progress.stats();
        final Form form = Ui.form("", "Reward");
        form.getToolbar().hideToolbar();
        // The body carries the padding; the form only the colour.
        form.setUIID("LnLessonForm");
        form.getContentPane().setUIID("LnLessonForm");
        Container body = new Container(BoxLayout.y());
        body.setUIID("LnReward");
        body.setScrollableY(true);
        body.setScrollVisible(false);
        body.setSafeArea(true);
        Confetti confetti = new Confetti();
        Container hero = new Container(new com.codename1.ui.layouts.LayeredLayout());
        Label trophy = Kit.glyph(progress.courseCompleted() ? FontImage.MATERIAL_WORKSPACE_PREMIUM
                : FontImage.MATERIAL_EMOJI_EVENTS, "LnUnlockedIcon", 12);
        hero.add(confetti).add(BorderLayout.centerAbsolute(trophy));
        body.add(hero);
        body.add(Ui.text(progress.courseCompleted() ? Lang.tr("Course complete!")
                : Lang.tr("Lesson complete!"), "LnRewardTitle"));
        body.add(Ui.text(lesson.title(), "LnRewardText"));
        final Label xp = new Label("+0 XP", "LnRewardXp");
        xp.setName("xp-earned");
        body.add(xp);
        Container stats = new Container(new GridLayout(1, 3));
        stats.add(stat(score + "%", Lang.tr("Score")));
        stats.add(stat("" + progress.stats().streak(), Lang.tr("Day streak")));
        stats.add(stat("" + progress.stats().level(), Lang.tr("Level")));
        body.add(stats);
        int goal = Math.max(1, progress.stats().dailyGoal());
        body.add(new Label(progress.stats().todayXp() >= goal ? Lang.tr("Daily goal met")
                : Lang.tr("{0} of {1} XP today", "" + progress.stats().todayXp(), "" + goal),
                "LnRewardStatLabel"));
        body.add(new Kit.Bar("LnBarGold", Math.min(1f, progress.stats().todayXp()
                / (float) goal)));
        if (progress.unlocked() != null) {
            for (AchievementDto badge : progress.unlocked()) {
                Container row = new Container(new BorderLayout());
                row.setUIID("LnVerdict");
                row.setName("unlocked-" + badge.id());
                row.add(BorderLayout.WEST, BorderLayout.centerAbsolute(
                        Kit.glyph(AchievementsForm.icon(badge.icon()), "LnBadgeIcon", 4.4f)));
                Container words = new Container(BoxLayout.y());
                words.add(new Label(Lang.tr("Badge unlocked"), "LnCertKicker"));
                words.add(Ui.text(badge.title(), "LnStepTitle"));
                words.add(Ui.text(badge.description(), "LnStepMeta"));
                row.add(BorderLayout.CENTER, words);
                row.add(BorderLayout.EAST, BorderLayout.centerAbsolute(
                        new Label("+" + badge.xp(), "LnXpChip")));
                body.add(row);
            }
        }
        form.add(BorderLayout.CENTER, body);
        Container foot = new Container(BoxLayout.y());
        foot.setUIID("LnLessonFoot");
        foot.setSafeArea(true);
        if (progress.courseCompleted() && progress.certificateId() != null
                && progress.certificateId().length() > 0) {
            foot.add(Ui.primary(Lang.tr("View your certificate"), "certificate",
                    e -> CertificatesForm.open(progress.certificateId(), course.title(), form)));
            foot.add(Ui.link(Lang.tr("Back to the course"), "continue",
                    e -> CourseForm.show(course.id(), LearnHome.homeForm())));
        } else {
            foot.add(Ui.primary(Lang.tr("Continue"), "continue",
                    e -> CourseForm.show(course.id(), LearnHome.homeForm())));
        }
        form.add(BorderLayout.SOUTH, foot);
        form.show();
        // The experience counts up rather than appearing.
        final int earned = progress.xpEarned();
        final long t0 = System.currentTimeMillis();
        com.codename1.ui.util.UITimer.timer(30, true, form, new Runnable() {
            private boolean done;

            @Override
            public void run() {
                if (done) {
                    return;
                }
                float t = Math.min(1f, (System.currentTimeMillis() - t0) / 900f);
                xp.setText("+" + (int) (earned * (1 - (1 - t) * (1 - t))) + " XP");
                if (t >= 1) {
                    done = true;
                }
                xp.getParent().revalidateLater();
            }
        });
        form.registerAnimated(confetti);
    }

    private static Container stat(String value, String label) {
        Container c = new Container(BoxLayout.y());
        c.setUIID("LnRewardStat");
        c.add(new Label(value, "LnRewardStatValue"));
        c.add(new Label(label, "LnRewardStatLabel"));
        return c;
    }

    /// Paper falling behind the trophy for a second and a half.
    static final class Confetti extends Component {
        private final float[] x = new float[40];
        private final float[] y = new float[40];
        private final float[] speed = new float[40];
        private final int[] colour = new int[40];
        private final long started = System.currentTimeMillis();

        Confetti() {
            Random r = new Random(7);
            int[] palette = {
                UIManager.getInstance().getComponentStyle("LnConfetti").getFgColor(),
                0xf0524f, 0x5b5bd6, 0x0f9d8a, 0x2f8fe0, 0xff7a1a,
            };
            for (int iter = 0; iter < x.length; iter++) {
                x[iter] = r.nextFloat();
                y[iter] = -r.nextFloat();
                speed[iter] = 0.4f + r.nextFloat() * 0.6f;
                colour[iter] = palette[iter % palette.length];
            }
            setFocusable(false);
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension(CN.getDisplayWidth(), CN.convertToPixels(34));
        }

        @Override
        public boolean animate() {
            return System.currentTimeMillis() - started < 1800;
        }

        @Override
        public void paint(Graphics g) {
            float t = (System.currentTimeMillis() - started) / 1500f;
            if (t > 1.2f) {
                return;
            }
            int s = CN.convertToPixels(1.2f);
            for (int iter = 0; iter < x.length; iter++) {
                float yy = y[iter] + t * speed[iter] * 1.6f;
                if (yy < 0 || yy > 1) {
                    continue;
                }
                g.setColor(colour[iter]);
                g.setAlpha((int) (255 * Math.max(0f, 1f - t * 0.8f)));
                g.fillRect(getX() + (int) (x[iter] * getWidth()),
                        getY() + (int) (yy * getHeight()), s, s * 2 / 3 + iter % 3);
            }
            g.setAlpha(255);
        }
    }
}
