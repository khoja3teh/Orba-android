package com.orba.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orba.app.model.AppData
import com.orba.app.model.OrbState
import com.orba.app.model.PersonaId
import com.orba.app.ui.components.AloaOrb
import com.orba.app.ui.theme.*

@Composable
fun HomeScreen(
    appData: AppData,
    orbState: OrbState,
    onTapOrb: () -> Unit,
    onSelectPersona: (PersonaId) -> Unit,
    onOpenCourses: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val settings = appData.settings

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Bar: Language/Courses Pill + Streak Pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = SurfaceCard,
                shadowElevation = 2.dp,
                modifier = Modifier.clickable { onOpenCourses() }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("🇺🇸", fontSize = 18.sp)
                    Spacer(Modifier.width(6.dp))
                    Text("Courses", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Spacer(Modifier.width(2.dp))
                    Icon(Icons.Rounded.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = SurfaceCard,
                    shadowElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.LocalFireDepartment,
                            contentDescription = null,
                            tint = AccentCoral,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "${appData.streakDays}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = CircleShape,
                    color = SurfaceCard,
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .size(40.dp)
                        .clickable { onOpenSettings() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Settings", modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        // API key reminder pill if empty
        if (settings.apiKey.isBlank()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SoftCoralBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenSettings() }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.TipsAndUpdates, contentDescription = null, tint = AccentCoral, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Tap here to paste your free Gemini or Groq API key (BYOK)",
                        fontSize = 13.sp,
                        color = PrimaryDark,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = AccentCoral)
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        // Signature Aloa-style Interactive Orb
        AloaOrb(
            persona = settings.persona,
            orbState = orbState,
            size = 210.dp,
            onClick = onTapOrb
        )

        Spacer(Modifier.height(10.dp))

        Text(
            text = "Nice to meet you!",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            color = PrimaryDark
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Tap Orba to speak about anything, or follow your course.",
            fontSize = 14.sp,
            color = TextMuted
        )

        Spacer(Modifier.height(18.dp))

        // Quick Start CTA
        Button(
            onClick = onTapOrb,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryDark),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
        ) {
            Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Talk to Orba (${settings.persona.displayName})", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }

        Spacer(Modifier.height(22.dp))

        // Persona Switcher Row (Default / Cute / Mean / Crazy)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Voice Persona", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(settings.persona.tagline, fontSize = 12.sp, color = TextMuted)
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PersonaId.entries.forEach { persona ->
                val selected = settings.persona == persona
                val pColor = Color(persona.primaryColorHex)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (selected) pColor.copy(alpha = 0.16f) else SurfaceCard,
                    modifier = Modifier
                        .weight(1f)
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) pColor else Color(0xFFE6E4DD),
                            shape = RoundedCornerShape(16.dp)
                        )
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onSelectPersona(persona) }
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(pColor)
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            persona.displayName,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = PrimaryDark
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        // Guided Course Card
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = SurfaceCard,
            shadowElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenCourses() }
        ) {
            Row(
                modifier = Modifier.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(SoftCoralBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.School, contentDescription = null, tint = AccentCoral, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Guided Course Path", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "${appData.completedLessonIds.size} lessons completed • Tap to continue",
                        fontSize = 13.sp,
                        color = TextMuted
                    )
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = TextMuted)
            }
        }

        Spacer(Modifier.height(96.dp))
    }
}
