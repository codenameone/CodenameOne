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

import React, {useEffect, useState} from 'react';
import {FlatList, SafeAreaView, Text, TextInput, TouchableOpacity, View} from 'react-native';

const all: any[] = require('./records.json');
const H = 'http://127.0.0.1:18765/';

export default function App() {
  const [q, setQ] = useState('');
  const [sel, setSel] = useState<any>(null);
  // Bench harness (same three host calls in every arm): /frame at first layout, /go held by the host
  // until it has read the idle footprint, then 50 filter changes, then /done.
  const [laid, setLaid] = useState(false);
  useEffect(() => {
    if (!laid) { return; }
    fetch(H + 'frame').then(() => fetch(H + 'go')).then(() => {
      let n = 0;
      const t = setInterval(() => {
        if (n >= 50) { clearInterval(t); fetch(H + 'done'); return; }
        setQ(n++ % 2 === 0 ? 'a' : '');
      }, 15);
    });
  }, [laid]);
  if (sel) {
    return (
      <SafeAreaView style={{flex: 1, padding: 8}}>
        <TouchableOpacity onPress={() => setSel(null)}><Text style={{padding: 8}}>Back</Text></TouchableOpacity>
        <Text>{sel.name}</Text><Text>{sel.email}</Text><Text>{sel.company}</Text>
        <Text>{sel.city}</Text><Text>{sel.notes}</Text>
      </SafeAreaView>
    );
  }
  const shown = all.filter(r => !q || r.name.toLowerCase().includes(q));
  return (
    <SafeAreaView style={{flex: 1, padding: 8}} onLayout={() => setLaid(true)}>
      <TextInput placeholder="Filter" value={q} onChangeText={t => setQ(t.toLowerCase())} style={{borderBottomWidth: 1}} />
      <FlatList
        data={shown}
        keyExtractor={r => String(r.id)}
        renderItem={({item}) => (
          <TouchableOpacity onPress={() => setSel(item)}><View style={{padding: 16}}><Text>{item.name}</Text></View></TouchableOpacity>
        )}
      />
    </SafeAreaView>
  );
}
