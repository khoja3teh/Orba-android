package com.orba.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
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
import com.orba.app.data.DefaultContent
import com.orba.app.model.Scenario
import com.orba.app.ui.theme.*

@Composable
fun SpeakScreen(
    onStartScenario: (Scenario, Boolean) -> Unit,
    onStartCustom: (String, Boolean) -> Unit
) {
    val c = LocalOrbaColors.current
    var isTutorTab by remember { mutableStateOf(false) }
    var customTopic by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Conversations",
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = if (!isTutorTab) c.ink else c.mute.copy(alpha = 0.55f),
                modifier = Modifier.clickable { isTutorTab = false }
            )
            Text(
                text = "Tutor",
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = if (isTutorTab) c.ink else c.mute.copy(alpha = 0.55f),
                modifier = Modifier.clickable { isTutorTab = true }
            )
        }

        if (isTutorTab) {
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.accentSoft)
                    .padding(12.dp)
            ) {
                Text(
                    text = "Tutor Mode active: Orba replies naturally and gives instant grammar & phrasing tips.",
                    fontSize = 13.sp,
                    color = c.ink
                )
            }
        }

        Spacer(Modifier.height(22.dp))

        Text(
            text = "Create your own",
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.ink,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(c.card)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = customTopic,
                onValueChange = { customTopic = it },
                placeholder = {
                    Text(
                        "Debating a 0% tip after bad service...",
                        fontSize = 14.sp,
                        color = c.mute
                    )
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = c.ink,
                    unfocusedTextColor = c.ink,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent
                ),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(c.ink)
                    .clickable {
                        if (customTopic.isNotBlank()) {
                            onStartCustom(customTopic, isTutorTab)
                            customTopic = ""
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Start", tint = c.bg)
            }
        }

        Spacer(Modifier.height(24.dp))

        Text(
            text = "Featured",
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.ink,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Spacer(Modifier.height(12.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(DefaultContent.featuredScenarios) { scenario ->
                ScenarioCard(scenario = scenario) {
                    onStartScenario(scenario, isTutorTab)
                }
            }
        }

        Spacer(Modifier.height(24.dp))

        Text(
            text = "Popular right now 🔥",
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.ink,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Spacer(Modifier.height(12.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(DefaultContent.popularScenarios) { scenario ->
                ScenarioCard(scenario = scenario) {
                    onStartScenario(scenario, isTutorTab)
                }
            }
        }

        Spacer(Modifier.height(104.dp))
    }
}

@Composable
private fun ScenarioCard(
    scenario: Scenario,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .width(216.dp)
            .height(220.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(scenario.gradientStartHex),
                        Color(scenario.gradientEndHex)
                    )
                )
            )
            .clickable { onClick() }
            .padding(16.dp)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.28f))
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = Color(0xFF4FC3F7),
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text("Curated by Orba", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
        }

        Text(
            text = scenario.emoji,
            fontSize = 56.sp,
            modifier = Modifier.align(Alignment.Center)
        )

        Column(modifier = Modifier.align(Alignment.BottomStart)) {
            Text(
                text = scenario.title,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = scenario.subtitle,
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 13.sp
            )
        }
    }
}
