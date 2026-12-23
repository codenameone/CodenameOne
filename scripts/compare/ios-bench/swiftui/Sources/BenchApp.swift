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

import SwiftUI

struct Rec: Identifiable, Decodable {
    let id: Int
    let name: String
    let email: String
    let company: String
    let city: String
    let notes: String
}

func ping(_ what: String, _ then: (() -> Void)? = nil) {
    let u = URL(string: "http://127.0.0.1:18765/" + what)!
    URLSession.shared.dataTask(with: u) { _, _, _ in
        if let t = then { DispatchQueue.main.async { t() } }
    }.resume()
}

@main
struct BenchApp: App {
    var body: some Scene { WindowGroup { Records() } }
}

struct Records: View {
    @State private var all: [Rec] = []
    @State private var q = ""
    @State private var n = 0

    var body: some View {
        NavigationStack {
            let shown = all.filter { q.isEmpty || $0.name.lowercased().contains(q) }
            List(shown) { r in
                NavigationLink(r.name) {
                    VStack(alignment: .leading) {
                        Text(r.email); Text(r.company); Text(r.city); Text(r.notes)
                    }.navigationTitle(r.name)
                }
            }
            .searchable(text: $q, prompt: "Filter")
            .onAppear {
                let data = try! Data(contentsOf: Bundle.main.url(forResource: "records", withExtension: "json")!)
                all = try! JSONDecoder().decode([Rec].self, from: data)
                // Bench harness: /frame at first frame, /go held by the host until the idle footprint is
                // read, 50 filter changes, /done (the same three calls in every arm).
                DispatchQueue.main.async {
                    ping("frame") { ping("go") { filters() } }
                }
            }
        }
    }

    func filters() {
        Timer.scheduledTimer(withTimeInterval: 0.015, repeats: true) { t in
            if n >= 50 { t.invalidate(); ping("done"); return }
            q = n % 2 == 0 ? "a" : ""
            n += 1
        }
    }
}
