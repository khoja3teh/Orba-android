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
    onOpenProfile: () -> Unit
) {
    val c = LocalOrbaColors.current
    val settings = appData.settings
    val initials = settings.userName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        .map { it.first().uppercaseChar() }.joinToString("").take(2).ifEmpty { "OR" }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Minimal Flat Top Bar: Courses Pill + Streak + Profile Avatar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(c.card)
                    .clickable { onOpenCourses() }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🇺🇸", fontSize = 17.sp)
                Spacer(Modifier.width(6.dp))
                Text("Courses", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = c.ink)
                Spacer(Modifier.width(2.dp))
                Icon(Icons.Rounded.ExpandMore, contentDescription = null, tint = c.mute, modifier = Modifier.size(18.dp))
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(c.card)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.LocalFireDepartment,
                        contentDescription = null,
                        tint = AccentCoral,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("${appData.streakDays}", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = c.ink)
                }
                Spacer(Modifier.width(8.dp))
                // Profile Hub Avatar Button
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color(settings.avatarColorHex))
                        .clickable { onOpenProfile() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(initials, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        // API key banner if empty
        if (settings.apiKey.isBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(c.accentSoft)
                    .clickable { onOpenProfile() }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = c.accent, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    "Connect your free Groq or Gemini key in Profile",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.ink,
                    modifier = Modifier.weight(1f)
                )
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.accent)
            }
            Spacer(Modifier.height(12.dp))
        }

        // Signature Aloa-style Interactive Orb
        AloaOrb(
            persona = settings.persona,
            orbState = orbState,
            size = 205.dp,
            onClick = onTapOrb
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = "Ready to talk?",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            color = c.ink
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Tap Orba to speak naturally, or follow your course.",
            fontSize = 14.sp,
            color = c.mute
        )

        Spacer(Modifier.height(18.dp))

        // Primary Start CTA (clean pill, no shadow)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(RoundedCornerShape(27.dp))
                .background(c.ink)
                .clickable { onTapOrb() },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Mic, contentDescription = null, tint = c.bg, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                "Talk to Orba (${settings.persona.displayName})",
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.bg
            )
        }

        Spacer(Modifier.height(22.dp))

        // Persona Switcher Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Voice Persona", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = c.ink)
            Text(settings.persona.tagline, fontSize = 12.sp, color = c.mute)
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PersonaId.entries.forEach { persona ->
                val selected = settings.persona == persona
                val pColor = Color(persona.primaryColorHex)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (selected) pColor.copy(alpha = 0.16f) else c.card)
                        .border(
                            width = if (selected) 1.5.dp else 0.dp,
                            color = if (selected) pColor else Color.Transparent,
                            shape = RoundedCornerShape(18.dp)
                        )
                        .clickable { onSelectPersona(persona) }
                        .padding(vertical = 11.dp, horizontal = 4.dp),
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
                        color = c.ink
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        // Guided Course Card (flat radius 20dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(c.card)
                .clickable { onOpenCourses() }
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.accentSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.School, contentDescription = null, tint = c.accent, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Guided Course Path", fontWeight = FontWeight.SemiBold, fontSize = 15.5.sp, color = c.ink)
                Spacer(Modifier.height(2.dp))
                Text(
                    "${appData.completedLessonIds.size} lessons completed · Tap to continue",
                    fontSize = 13.sp,
                    color = c.mute
                )
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.mute)
        }

        Spacer(Modifier.height(98.dp))
    }
}
