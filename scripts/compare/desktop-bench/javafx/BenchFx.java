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

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.animation.AnimationTimer;
import javafx.animation.PauseTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;

/** JavaFX arm of the desktop benchmark: same records, filter and detail pane as the other apps. */
public class BenchFx extends Application {
    static final List<String[]> all = new ArrayList<>();
    static final List<String[]> shown = new ArrayList<>();

    static void mark(String n) {
        System.out.println("BENCH " + n + "_epoch_ms=" + System.currentTimeMillis());
        System.out.flush();
    }

    @Override public void start(Stage stage) throws Exception {
        String s = new String(BenchFx.class.getResourceAsStream("/records.json").readAllBytes(), "UTF-8");
        Matcher m = Pattern.compile("\"name\":\"(.*?)\",\"email\":\"(.*?)\",\"company\":\"(.*?)\",\"city\":\"(.*?)\",\"notes\":\"(.*?)\"").matcher(s);
        while (m.find()) {
            all.add(new String[] {m.group(1), m.group(2), m.group(3), m.group(4), m.group(5)});
        }
        ListView<String> list = new ListView<>();
        TextField q = new TextField();
        q.setPromptText("Filter");
        Label[] d = {new Label(), new Label(), new Label(), new Label(), new Label()};
        Runnable refill = () -> {
            String t = q.getText().toLowerCase();
            List<String> names = new ArrayList<>();
            shown.clear();
            for (String[] r : all) {
                if (t.isEmpty() || r[0].toLowerCase().contains(t)) { shown.add(r); names.add(r[0]); }
            }
            list.getItems().setAll(names);
        };
        q.textProperty().addListener((o, a, b) -> refill.run());
        list.getSelectionModel().selectedIndexProperty().addListener((o, a, b) -> {
            int i = b.intValue();
            if (i >= 0 && i < shown.size()) for (int k = 0; k < 5; k++) d[k].setText(shown.get(i)[k]);
        });
        VBox left = new VBox(8, q, list);
        left.setPadding(new Insets(8));
        left.setPrefWidth(360);
        VBox.setVgrow(list, javafx.scene.layout.Priority.ALWAYS);
        VBox detail = new VBox(8, d);
        detail.setPadding(new Insets(16));
        BorderPane root = new BorderPane();
        root.setLeft(left);
        root.setCenter(detail);
        refill.run();
        stage.setTitle("Records");
        stage.setScene(new Scene(root, 900, 600));
        stage.show();
        new AnimationTimer() {
            int n;
            @Override public void handle(long now) {
                if (++n == 2) { mark("first_frame"); stop(); }
            }
        }.start();
        if (System.getenv("BENCH") != null) {
            PauseTransition p = new PauseTransition(Duration.seconds(6));
            p.setOnFinished(e -> {
                String[] qs = {"a", "an", "ann", "o", "or", "", "ch", "e", "el", "k"};
                // One filter per pulse: each result is laid out and rendered before the next.
                new AnimationTimer() {
                    int i;
                    @Override public void handle(long now) {
                        if (i == 51) { stop(); mark("filtered"); return; }
                        q.setText(i < 50 ? qs[i % qs.length] : "");
                        i++;
                    }
                }.start();
            });
            p.play();
        }
    }

    public static void main(String[] a) {
        launch(a);
    }
}
