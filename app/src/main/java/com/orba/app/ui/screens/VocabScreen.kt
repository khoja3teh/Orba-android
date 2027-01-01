package com.orba.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orba.app.model.AppData
import com.orba.app.model.VocabDeck
import com.orba.app.model.VocabWord
import com.orba.app.ui.theme.*

@Composable
fun VocabScreen(
    appData: AppData,
    onCreateDeck: (String) -> Unit,
    onAddWord: (word: String, meaning: String, example: String, deckId: String) -> Unit,
    onTogglePractice: (wordId: String, needsPractice: Boolean) -> Unit,
    onDeleteWord: (wordId: String) -> Unit,
    onSpeakWord: (String) -> Unit
) {
    val c = LocalOrbaColors.current
    var filterNeedsPractice by remember { mutableStateOf(false) }
    var selectedDeck by remember { mutableStateOf<VocabDeck?>(null) }
    var showNewDeckDialog by remember { mutableStateOf(false) }
    var showAddWordDialog by remember { mutableStateOf(false) }
    var flashcardModeWords by remember { mutableStateOf<List<VocabWord>?>(null) }

    if (flashcardModeWords != null) {
        FlashcardStudyView(
            words = flashcardModeWords!!,
            c = c,
            onSpeak = onSpeakWord,
            onMarkKnown = { onTogglePractice(it, false) },
            onMarkPractice = { onTogglePractice(it, true) },
            onClose = { flashcardModeWords = null }
        )
        return
    }

    if (selectedDeck != null) {
        val deck = selectedDeck!!
        val deckWords = appData.words.filter { w ->
            w.deckId == deck.id && (!filterNeedsPractice || w.needsPractice)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { selectedDeck = null }) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = c.ink)
                }
                Text(deck.title, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = c.ink, modifier = Modifier.weight(1f))
                IconButton(onClick = { showAddWordDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add Word", tint = c.ink)
                }
            }

            if (deckWords.isNotEmpty()) {
                Button(
                    onClick = { flashcardModeWords = deckWords },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Text("Review ${deckWords.size} Flashcards", fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }

            if (deckWords.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("No words here yet.", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Tap any word during a conversation or tap + above.",
                            fontSize = 13.sp,
                            color = c.mute,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 100.dp, top = 8.dp)
                ) {
                    items(deckWords, key = { it.id }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(c.card)
                                .padding(14.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(item.word, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.ink)
                                    Spacer(Modifier.width(8.dp))
                                    IconButton(
                                        onClick = { onSpeakWord(item.word) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Rounded.VolumeUp, contentDescription = "Listen", tint = c.ink, modifier = Modifier.size(18.dp))
                                    }
                                }
                                if (item.meaning.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(item.meaning, fontSize = 13.sp, color = c.text)
                                }
                                if (item.example.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text("\"${item.example}\"", fontSize = 12.sp, color = c.mute)
                                }
                            }
                            IconButton(onClick = { onDeleteWord(item.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = c.mute)
                            }
                        }
                    }
                }
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Text("Your decks", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = c.ink)
            Spacer(Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterPill(label = "All", selected = !filterNeedsPractice, c = c) {
                    filterNeedsPractice = false
                }
                FilterPill(label = "Needs practice", selected = filterNeedsPractice, c = c) {
                    filterNeedsPractice = true
                }
            }

            Spacer(Modifier.height(20.dp))

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(bottom = 110.dp)
            ) {
                items(appData.decks, key = { it.id }) { deck ->
                    val allDeckWords = appData.words.filter { it.deckId == deck.id }
                    val filteredCount = if (filterNeedsPractice) allDeckWords.count { it.needsPractice } else allDeckWords.size
                    val mastered = allDeckWords.count { !it.needsPractice }
                    val progress = if (allDeckWords.isEmpty()) 0f else mastered.toFloat() / allDeckWords.size

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(152.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(Color(deck.colorHex))
                            .clickable { selectedDeck = deck }
                            .padding(20.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(deck.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color(0xFF141414))
                        Column {
                            Text(
                                text = if (allDeckWords.isEmpty()) {
                                    "No vocab yet. Add your first word!"
                                } else {
                                    "$filteredCount words · $mastered mastered"
                                },
                                fontSize = 13.sp,
                                color = Color(0xFF141414).copy(alpha = 0.72f)
                            )
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(50)),
                                color = Color(0xFF141414),
                                trackColor = Color(0xFF141414).copy(alpha = 0.14f)
                            )
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(c.card)
                            .clickable { showNewDeckDialog = true }
                            .padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(GoldDeckColor.copy(alpha = 0.65f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color(0xFF141414))
                        }
                        Spacer(Modifier.width(14.dp))
                        Text(
                            "Create new deck",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.ink,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(c.ink),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = c.bg)
                        }
                    }
                }
            }
        }
    }

    if (showNewDeckDialog) {
        var deckTitle by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewDeckDialog = false },
            title = { Text("Create new deck") },
            text = {
                OutlinedTextField(
                    value = deckTitle,
                    onValueChange = { deckTitle = it },
                    label = { Text("Deck name (e.g. Work / Travel)") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (deckTitle.isNotBlank()) {
                        onCreateDeck(deckTitle)
                        showNewDeckDialog = false
                    }
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewDeckDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showAddWordDialog && selectedDeck != null) {
        var w by remember { mutableStateOf("") }
        var m by remember { mutableStateOf("") }
        var ex by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddWordDialog = false },
            title = { Text("Add word to ${selectedDeck!!.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = w, onValueChange = { w = it }, label = { Text("Word / Phrase") }, singleLine = true)
                    OutlinedTextField(value = m, onValueChange = { m = it }, label = { Text("Meaning / Translation") })
                    OutlinedTextField(value = ex, onValueChange = { ex = it }, label = { Text("Example (optional)") })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (w.isNotBlank()) {
                        onAddWord(w, m, ex, selectedDeck!!.id)
                        showAddWordDialog = false
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddWordDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun FilterPill(label: String, selected: Boolean, c: OrbaPalette, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) c.ink else c.card)
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        Text(
            text = label,
            color = if (selected) c.bg else c.ink,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp
        )
    }
}

@Composable
private fun FlashcardStudyView(
    words: List<VocabWord>,
    c: OrbaPalette,
    onSpeak: (String) -> Unit,
    onMarkKnown: (String) -> Unit,
    onMarkPractice: (String) -> Unit,
    onClose: () -> Unit
) {
    var index by remember { mutableIntStateOf(0) }
    var flipped by remember { mutableStateOf(false) }

    if (index >= words.size) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("🎉", fontSize = 54.sp)
            Spacer(Modifier.height(12.dp))
            Text("Deck review complete!", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = c.ink)
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onClose,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = c.ink)
            ) {
                Text("Back to Decks", color = c.bg)
            }
        }
        return
    }

    val current = words[index]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Close", tint = c.ink) }
            Text("${index + 1} / ${words.size}", fontWeight = FontWeight.Bold, color = c.ink)
            IconButton(onClick = { onSpeak(current.word) }) {
                Icon(Icons.Rounded.VolumeUp, contentDescription = "Speak", tint = c.ink)
            }
        }

        Spacer(Modifier.height(24.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(26.dp))
                .background(c.card)
                .clickable { flipped = !flipped }
                .padding(28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = if (!flipped) "TAP TO FLIP" else "MEANING",
                fontSize = 12.sp,
                color = c.mute,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = current.word,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = c.ink,
                textAlign = TextAlign.Center
            )
            if (flipped) {
                Spacer(Modifier.height(20.dp))
                HorizontalDivider(color = c.line)
                Spacer(Modifier.height(20.dp))
                Text(
                    text = current.meaning.ifBlank { "No meaning added yet" },
                    fontSize = 17.sp,
                    textAlign = TextAlign.Center,
                    color = c.text
                )
                if (current.example.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "\"${current.example}\"",
                        fontSize = 14.sp,
                        color = c.mute,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = {
                    onMarkPractice(current.id)
                    flipped = false
                    index++
                },
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
            ) {
                Text("Practice Again", color = AccentCoral, fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = {
                    onMarkKnown(current.id)
                    flipped = false
                    index++
                },
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
            ) {
                Text("Got It!", fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
        Spacer(Modifier.height(80.dp))
    }
}
