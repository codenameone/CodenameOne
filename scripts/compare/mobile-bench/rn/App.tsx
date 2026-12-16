import React, {useState} from 'react';
import {FlatList, SafeAreaView, Text, TextInput, TouchableOpacity, View} from 'react-native';

const all: any[] = require('./records.json');

export default function App() {
  const [q, setQ] = useState('');
  const [sel, setSel] = useState<any>(null);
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
    <SafeAreaView style={{flex: 1, padding: 8}}>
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
