package com.bench.compose

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONArray

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val a = JSONArray(assets.open("records.json").bufferedReader().readText())
        val all = List(a.length()) { a.getJSONObject(it) }
        setContent { MaterialTheme { App(all) } }
    }
}

@Composable
fun App(all: List<org.json.JSONObject>) {
    var q by remember { mutableStateOf("") }
    var sel by remember { mutableStateOf<org.json.JSONObject?>(null) }
    val s = sel
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(8.dp)) {
        if (s != null) {
            TextButton(onClick = { sel = null }) { Text("Back") }
            Text(s.getString("name")); Text(s.getString("email")); Text(s.getString("company"))
            Text(s.getString("city")); Text(s.getString("notes"))
        } else {
            val shown = all.filter { q.isEmpty() || it.getString("name").lowercase().contains(q) }
            TextField(q, { q = it.lowercase() }, Modifier.fillMaxWidth(), placeholder = { Text("Filter") })
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown) { r -> Text(r.getString("name"), Modifier.fillMaxWidth().clickable { sel = r }.padding(16.dp)) }
            }
        }
    }
}
