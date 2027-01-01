package com.orba.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orba.app.model.AppData
import com.orba.app.model.PracticeSession
import com.orba.app.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProgressScreen(
    appData: AppData,
    onOpenProfile: () -> Unit
) {
    val c = LocalOrbaColors.current
    val totalWords = appData.sessions.sumOf { it.wordsSpoken }
    val totalSessions = appData.sessions.size
    val totalMinutes = (appData.sessions.sumOf { it.durationSeconds } / 60L)
    var inspectedSession by remember { mutableStateOf<PracticeSession?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Progress", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = c.ink)
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(c.card)
                    .clickable { onOpenProfile() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Settings, contentDescription = "Profile & Settings", tint = c.ink, modifier = Modifier.size(20.dp))
            }
        }

        Spacer(Modifier.height(14.dp))

        // Purple Gradient Summary Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(PurpleCardStart, PurpleCardEnd)
                    )
                )
                .padding(24.dp)
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🇺🇸", fontSize = 20.sp)
                    Spacer(Modifier.width(8.dp))
                    Text("EN", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }

                Spacer(Modifier.height(16.dp))
                Text(
                    text = "$totalWords",
                    color = Color.White,
                    fontSize = 48.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Words spoken",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 16.sp
                )

                Spacer(Modifier.height(24.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Sessions", color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
                        Spacer(Modifier.height(4.dp))
                        Text("$totalSessions", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Total time", color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
                        Spacer(Modifier.height(4.dp))
                        Text("${totalMinutes}m", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        Text("Recently practiced", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.ink)
        Spacer(Modifier.height(10.dp))

        if (appData.sessions.isEmpty()) {
            Text(
                "Start a conversation to see your sessions here.",
                fontSize = 15.sp,
                color = c.mute
            )
        } else {
            val dateFormat = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 110.dp)
            ) {
                items(appData.sessions, key = { it.id }) { session ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(c.card)
                            .clickable { inspectedSession = session }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(session.persona.primaryColorHex))
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(session.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = c.ink)
                            Text(
                                "${session.wordsSpoken} words · ${session.durationSeconds / 60}m ${session.durationSeconds % 60}s · ${dateFormat.format(Date(session.timestamp))}",
                                fontSize = 12.sp,
                                color = c.mute
                            )
                        }
                    }
                }
            }
        }
    }

    if (inspectedSession != null) {
        val sess = inspectedSession!!
        AlertDialog(
            onDismissRequest = { inspectedSession = null },
            title = { Text(sess.title) },
            text = {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(sess.messages) { m ->
                        Column {
                            Text(
                                text = if (m.isUser) "You:" else "${sess.persona.displayName}:",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (m.isUser) c.accent else c.mute
                            )
                            Text(m.text, fontSize = 14.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectedSession = null }) { Text("Close") }
            }
        )
    }
}
