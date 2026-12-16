package com.nova.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private val Bg = Color(0xFF0B1118)
private val Panel = Color(0xFF141F2B)
private val Accent = Color(0xFF65D6C1)
private val client = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(180, TimeUnit.SECONDS)
    .build()

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("nova", MODE_PRIVATE)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Bg, surface = Panel, primary = Accent,
                onBackground = Color.White, onSurface = Color.White
            )) {
                NovaApp(
                    initialUrl = prefs.getString("server", "http://192.168.1.10:8000") ?: "",
                    onSaveUrl = { prefs.edit().putString("server", it).apply() }
                )
            }
        }
    }
}

data class ChatLine(val text: String, val fromUser: Boolean)
data class MemoryItem(val id: Int, val content: String, val category: String)

@Composable
fun NovaApp(initialUrl: String, onSaveUrl: (String) -> Unit) {
    var server by remember { mutableStateOf(initialUrl) }
    var draftServer by remember { mutableStateOf(initialUrl) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("آدرس سرور را تنظیم کن") }
    var tab by remember { mutableStateOf(0) }
    var chat by remember { mutableStateOf(listOf(
        ChatLine("سلام! من NOVA هستم. برای اتصال، آدرس IP کامپیوتر و پورت 8000 را در تنظیمات وارد کن.", false)
    )) }
    var memories by remember { mutableStateOf(emptyList<MemoryItem>()) }
    val scope = rememberCoroutineScope()

    suspend fun api(path: String, method: String = "GET", body: String? = null): String =
        withContext(Dispatchers.IO) {
            val base = server.trim().trimEnd('/')
            val builder = Request.Builder().url(base + path)
            if (method == "POST") builder.post(
                (body ?: "{}").toRequestBody("application/json; charset=utf-8".toMediaType())
            ) else if (method == "DELETE") builder.delete()
            val response = client.newCall(builder.build()).execute()
            val result = response.body?.string().orEmpty()
            if (!response.isSuccessful) error("HTTP ${response.code}: $result")
            result
        }

    fun loadMemories() {
        scope.launch {
            try {
                val json = JSONObject(api("/api/memories"))
                val arr = json.optJSONArray("items") ?: JSONArray()
                memories = (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    MemoryItem(o.optInt("id"), o.optString("content"), o.optString("category"))
                }
                status = "متصل به NOVA Core"
            } catch (e: Exception) { status = "خطا: ${e.message}" }
        }
    }

    Surface(Modifier.fillMaxSize(), color = Bg) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()) {
                Column {
                    Text("NOVA", fontSize = 27.sp, fontWeight = FontWeight.Bold, color = Accent)
                    Text("PERSONAL AI  •  BETA 0.1", fontSize = 10.sp, color = Color.LightGray)
                }
                Text(status, fontSize = 11.sp, color = Accent, modifier = Modifier.widthIn(max = 160.dp))
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("گفت‌وگو") })
                FilterChip(selected = tab == 1, onClick = { tab = 1; loadMemories() },
                    label = { Text("حافظه") }, leadingIcon = { Icon(Icons.Default.Memory, null) })
                FilterChip(selected = tab == 2, onClick = { tab = 2 }, label = { Text("اتصال") })
            }
            Spacer(Modifier.height(12.dp))
            when (tab) {
                0 -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth()
                            .background(Panel, RoundedCornerShape(16.dp)).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(chat) { line ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement =
                                if (line.fromUser) Arrangement.Start else Arrangement.End) {
                                Text(line.text, modifier = Modifier.widthIn(max = 310.dp)
                                    .background(if (line.fromUser) Color(0xFF20394C) else Color(0xFF1D3535),
                                        RoundedCornerShape(14.dp)).padding(12.dp),
                                    color = Color.White, lineHeight = 22.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = message, onValueChange = { message = it },
                            modifier = Modifier.weight(1f), placeholder = { Text("پیامت را بنویس...") },
                            maxLines = 4, shape = RoundedCornerShape(14.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        IconButton(enabled = !busy && message.isNotBlank(), onClick = {
                            val outgoing = message.trim()
                            message = ""
                            chat = chat + ChatLine(outgoing, true)
                            busy = true
                            scope.launch {
                                try {
                                    val payload = JSONObject().put("message", outgoing).put("use_web", false)
                                    val response = JSONObject(api("/api/chat", "POST", payload.toString()))
                                    chat = chat + ChatLine(response.optString("reply", "پاسخی دریافت نشد."), false)
                                    status = if (response.optBoolean("memory_saved")) "یک حافظه ذخیره شد" else "پاسخ دریافت شد"
                                } catch (e: Exception) {
                                    chat = chat + ChatLine("اتصال برقرار نشد: ${e.message}", false)
                                    status = "خطای اتصال"
                                } finally { busy = false }
                            }
                        }) { if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Default.Send, "ارسال", tint = Accent) }
                    }
                }
                1 -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("حافظه‌های ذخیره‌شده", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { loadMemories() }) { Text("بروزرسانی") }
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(memories) { item ->
                            Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(12.dp)).padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(item.content, color = Color.White)
                                    Text(item.category, color = Color.Gray, fontSize = 11.sp)
                                }
                                IconButton(onClick = {
                                    scope.launch {
                                        try { api("/api/memories/${item.id}", "DELETE"); loadMemories() }
                                        catch (e: Exception) { status = "حذف ناموفق: ${e.message}" }
                                    }
                                }) { Icon(Icons.Default.Delete, "حذف", tint = Color(0xFFFF8A80)) }
                            }
                        }
                    }
                }
                else -> {
                    Text("اتصال به NOVA Core", fontWeight = FontWeight.Bold)
                    Text("آدرس سرور کامپیوتر را وارد کن. گوشی و کامپیوتر باید در یک شبکه باشند.",
                        color = Color.LightGray, fontSize = 13.sp, lineHeight = 20.sp)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(value = draftServer, onValueChange = { draftServer = it },
                        modifier = Modifier.fillMaxWidth(), label = { Text("مثلاً http://192.168.1.25:8000") },
                        singleLine = true)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = {
                        server = draftServer.trim().trimEnd('/')
                        onSaveUrl(server)
                        scope.launch {
                            try { api("/api/status"); status = "اتصال برقرار شد"; loadMemories() }
                            catch (e: Exception) { status = "اتصال ناموفق: ${e.message}" }
                        }
                    }) { Text("ذخیره و آزمایش اتصال") }
                    Spacer(Modifier.height(14.dp))
                    Text("نکته امنیتی: این بتا برای شبکه خصوصی آزمایشی است. سرور را روی اینترنت عمومی قرار نده.",
                        color = Color(0xFFFFC078), fontSize = 12.sp, lineHeight = 19.sp)
                }
            }
        }
    }
}
