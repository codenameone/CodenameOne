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

// Qt 6 Widgets arm of the desktop benchmark: same records, filter and detail pane as the other apps.
#include <QtWidgets>
#include <cstdio>
#include <functional>

static void mark(const char *n) {
    std::printf("BENCH %s_epoch_ms=%lld\n", n, (long long)QDateTime::currentMSecsSinceEpoch());
    std::fflush(stdout);
}

class Win : public QWidget {
public:
    QLineEdit *q = new QLineEdit;
    QListWidget *list = new QListWidget;
    QLabel *d[5];
    QList<QJsonObject> all, shown;
    bool first = false;

    Win() {
        QFile f(":/records.json");
        f.open(QIODevice::ReadOnly);
        for (const QJsonValue &v : QJsonDocument::fromJson(f.readAll()).array()) all.append(v.toObject());
        q->setPlaceholderText("Filter");
        auto *left = new QVBoxLayout;
        left->addWidget(q);
        left->addWidget(list);
        auto *right = new QVBoxLayout;
        for (auto &l : d) { l = new QLabel; right->addWidget(l); }
        right->addStretch();
        auto *lw = new QWidget;
        lw->setLayout(left);
        lw->setFixedWidth(360);
        auto *root = new QHBoxLayout(this);
        root->addWidget(lw);
        root->addLayout(right, 1);
        connect(q, &QLineEdit::textChanged, [this] { refill(); });
        connect(list, &QListWidget::currentRowChanged, [this](int i) {
            if (i < 0 || i >= shown.size()) return;
            const char *k[] = {"name", "email", "company", "city", "notes"};
            for (int j = 0; j < 5; j++) d[j]->setText(shown[i][k[j]].toString());
        });
        refill();
        resize(900, 600);
        setWindowTitle("Records");
    }

    void refill() {
        QString s = q->text().toLower();
        list->setUpdatesEnabled(false);
        list->clear();
        shown.clear();
        for (const QJsonObject &r : all) {
            QString n = r["name"].toString();
            if (s.isEmpty() || n.toLower().contains(s)) { shown.append(r); list->addItem(n); }
        }
        list->setUpdatesEnabled(true);
    }

protected:
    void paintEvent(QPaintEvent *e) override {
        QWidget::paintEvent(e);
        if (!first) { first = true; mark("first_frame"); }
    }
};

int main(int argc, char **argv) {
    QApplication app(argc, argv);
    Win w;
    w.show();
    if (qEnvironmentVariableIsSet("BENCH")) {
        // One filter per event-loop turn, each laid out and painted (repaint() is synchronous).
        static int i = 0;
        static std::function<void()> step = [&w] {
            static const char *qs[] = {"a", "an", "ann", "o", "or", "", "ch", "e", "el", "k"};
            w.q->setText(i < 50 ? qs[i % 10] : "");
            w.repaint();
            if (i++ < 50) QTimer::singleShot(0, step);
            else QTimer::singleShot(0, [] { mark("filtered"); });
        };
        QTimer::singleShot(6000, step);
    }
    return app.exec();
}
