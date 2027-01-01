package com.orba.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orba.app.data.DefaultContent
import com.orba.app.model.CourseLesson
import com.orba.app.ui.theme.*

@Composable
fun CoursesScreen(
    completedLessonIds: Set<String>,
    onBack: () -> Unit,
    onSelectLesson: (CourseLesson) -> Unit
) {
    val c = LocalOrbaColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = c.ink)
            }
            Spacer(Modifier.width(6.dp))
            Text("Courses", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = c.ink)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            DefaultContent.courseUnits.forEach { unit ->
                item {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "UNIT ${unit.number} · ${unit.level}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.mute,
                            letterSpacing = 0.8.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = unit.title,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.ink
                        )
                        Spacer(Modifier.height(14.dp))

                        unit.lessons.forEachIndexed { idx, lesson ->
                            val isDone = completedLessonIds.contains(lesson.id)
                            val startOffset = if (idx % 2 == 0) 16.dp else 0.dp

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = startOffset, bottom = 14.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(c.card)
                                    .clickable { onSelectLesson(lesson) }
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(60.dp)
                                        .clip(CircleShape)
                                        .background(if (isDone) Color(0xFF22C55E) else c.accent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isDone) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = "Done",
                                            tint = Color.White,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    } else {
                                        Text(lesson.emoji, fontSize = 26.sp)
                                    }
                                }
                                Spacer(Modifier.width(16.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = lesson.title,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.ink
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        text = lesson.objective,
                                        fontSize = 13.sp,
                                        color = c.mute,
                                        lineHeight = 18.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
}
