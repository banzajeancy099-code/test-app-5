package com.aimessenger.app

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import com.aimessenger.kle.KleEngine

data class Contact(
    val id: String,
    val name: String,
    val photoUri: String,
    val personality: String,
    val online: Boolean
)

data class ChatMessage(
    val id: String,
    val text: String,
    val fromMe: Boolean,
    val time: String,
    val read: Boolean
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AIMessengerApp(this) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AIMessengerApp(context: Context) {
    val prefs = remember { context.getSharedPreferences("ai_messenger", Context.MODE_PRIVATE) }
    val db = remember { AIMemoryDatabase.get(context) }
    val memory = remember { CharacterMemory(db.memoryDao()) }
    val modelStore = remember { GgufModelStore(context) }
    val localModel = remember { NativeLlamaLanguageModel(modelStore) }
    val kleEngine = remember { KleEngine(context) }
    DisposableEffect(kleEngine) { onDispose { kleEngine.close() } }
    val engine = remember { LocalConversationEngine(memory, localModel, kle = kleEngine) }
    val scope = rememberCoroutineScope()
    var modelStatus by remember { mutableStateOf(modelStore.modelSizeLabel() + if (localModel.isModelReady()) " · moteur prêt" else "") }
    var modelImporting by remember { mutableStateOf(false) }
    var showModelDialog by remember { mutableStateOf(false) }
    var modelDownloading by remember { mutableStateOf(false) }
    var modelProgress by remember { mutableIntStateOf(0) }
    var modelError by remember { mutableStateOf("") }

    var contacts by remember { mutableStateOf(loadContacts(prefs)) }
    var selected by remember { mutableStateOf<Contact?>(null) }
    var messages by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    var historyCount by remember { mutableIntStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    var callDialog by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var pendingPhoto by remember { mutableStateOf("") }

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            modelImporting = true
            scope.launch {
                try {
                    modelStore.import(context, uri)
                    modelStatus = modelStore.modelSizeLabel() + if (localModel.isModelReady()) " · moteur prêt" else " · runtime natif indisponible"
                } catch (error: Exception) {
                    modelStatus = error.message ?: "Échec de l’importation GGUF"
                } finally {
                    modelImporting = false
                }
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) { }
            pendingPhoto = uri.toString()
        }
    }

    suspend fun refresh(contact: Contact) {
        db.memoryDao().markIncomingRead(contact.id)
        messages = memory.recentHistory(contact.id, limit = 40).map { row ->
            ChatMessage(row.id, row.body, row.fromUser,
                SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(row.timestamp)),
                row.deliveryState == "READ" || !row.fromUser)
        }
        historyCount = memory.totalMessages(contact.id)
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFF83BFFF),
        background = Color(0xFF101820),
        surface = Color(0xFF18232D)
    )) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (selected == null) {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = {
                                Column {
                                    Text("AI Messenger", fontWeight = FontWeight.Bold)
                                    Text(if (modelImporting) "Importation du modèle…" else modelStatus,
                                        style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            },
                            actions = {
                                IconButton(onClick = { showModelDialog = true }, enabled = !modelImporting && !modelDownloading) {
                                    Icon(Icons.Default.CloudDownload, contentDescription = "Télécharger un modèle IA")
                                }
                                IconButton(onClick = { modelPicker.launch(arrayOf("*/*")) }, enabled = !modelImporting && !modelDownloading) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = "Importer un modèle GGUF")
                                }
                                IconButton(onClick = { creating = true }) {
                                    Icon(Icons.Default.Add, contentDescription = "Créer un contact")
                                }
                            }
                        )
                    },
                    floatingActionButton = {
                        FloatingActionButton(onClick = { creating = true }) {
                            Icon(Icons.Default.Add, contentDescription = "Ajouter")
                        }
                    }
                ) { padding ->
                    if (contacts.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                            Text("Crée ton premier personnage avec le bouton +.")
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                            items(contacts, key = { it.id }) { contact ->
                                ContactRow(contact) {
                                    selected = contact
                                    scope.launch { refresh(contact) }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            } else {
                val contact = selected!!
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = {
                                Column {
                                    Text(contact.name, fontWeight = FontWeight.SemiBold)
                                    Text(if (contact.online) "En ligne" else "Hors ligne",
                                        style = MaterialTheme.typography.labelSmall)
                                }
                            },
                            navigationIcon = {
                                IconButton(onClick = { selected = null }) {
                                    Icon(Icons.Default.ArrowBack, contentDescription = "Retour")
                                }
                            },
                            actions = {
                                IconButton(onClick = { callDialog = true }) {
                                    Icon(Icons.Default.Call, contentDescription = "Appel simulé")
                                }
                            }
                        )
                    },
                    bottomBar = {
                        Row(
                            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = draft, onValueChange = { draft = it },
                                modifier = Modifier.weight(1f),
                                placeholder = { Text("Écrire un message…") },
                                maxLines = 4
                            )
                            Spacer(Modifier.width(8.dp))
                            IconButton(
                                enabled = draft.isNotBlank() && !loading,
                                onClick = {
                                    val text = draft.trim()
                                    draft = ""
                                    loading = true
                                    scope.launch {
                                        try {
                                            engine.sendUserMessage(contact.id, text, CharacterMood())
                                            refresh(contact)
                                        } finally { loading = false }
                                    }
                                }
                            ) {
                                if (loading) CircularProgressIndicator(Modifier.size(22.dp))
                                else Icon(Icons.Default.Send, contentDescription = "Envoyer")
                            }
                        }
                    }
                ) { padding ->
                    Column(Modifier.fillMaxSize().padding(padding)) {
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .4f)) {
                            Row(Modifier.fillMaxWidth().padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Historique conservé sur cet appareil",
                                    style = MaterialTheme.typography.labelSmall)
                                Text("$historyCount messages",
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Text("Fichier : $modelStatus. Si le moteur est disponible, le modèle est chargé pour répondre puis libéré.",
                            Modifier.fillMaxWidth().padding(10.dp),
                            color = MaterialTheme.colorScheme.tertiary,
                            style = MaterialTheme.typography.bodySmall)
                        LazyColumn(
                            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
                            verticalArrangement = Arrangement.Bottom
                        ) {
                            items(messages, key = { it.id }) { msg -> MessageBubble(msg) }
                        }
                    }
                }
            }


            if (showModelDialog) {
                AlertDialog(
                    onDismissRequest = { if (!modelDownloading) showModelDialog = false },
                    title = { Text("Installer le modèle IA") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("SmolLM2 360M · GGUF Q4_K_M")
                            Text("Environ 271 Mo. Le fichier sera conservé dans le stockage privé de l'application. Une fois installé, le modèle pourra répondre hors ligne.")
                            if (modelDownloading) {
                                LinearProgressIndicator(
                                    progress = { modelProgress / 100f },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text("Téléchargement : $modelProgress %")
                            }
                            if (modelError.isNotBlank()) {
                                Text(modelError, color = MaterialTheme.colorScheme.error)
                            }
                            if (modelStore.installedModel() != null) {
                                Text("Un modèle est déjà installé. Il ne sera remplacé qu'après vérification complète du nouveau fichier.")
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(enabled = !modelDownloading, onClick = {
                            modelDownloading = true
                            modelProgress = 0
                            modelError = ""
                            scope.launch {
                                try {
                                    modelStore.downloadRecommended { downloaded, total ->
                                        modelProgress = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                                    }
                                    modelStatus = modelStore.modelSizeLabel() +
                                        if (localModel.isModelReady()) " · moteur prêt" else " · runtime natif indisponible"
                                    modelProgress = 100
                                    showModelDialog = false
                                } catch (error: Exception) {
                                    modelError = error.message ?: "Échec du téléchargement."
                                } finally {
                                    modelDownloading = false
                                }
                            }
                        }) { Text(if (modelDownloading) "Téléchargement…" else "Télécharger et installer") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showModelDialog = false }, enabled = !modelDownloading) {
                            Text("Fermer")
                        }
                    }
                )
            }

            if (creating) {
                CreateContactDialog(
                    onDismiss = { creating = false },
                    onPickPhoto = { photoPicker.launch(arrayOf("image/*")) },
                    photoSelected = pendingPhoto.isNotBlank()
                ) { name, personality ->
                    val contact = Contact(UUID.randomUUID().toString(), name,
                        pendingPhoto, personality, false)
                    contacts = contacts + contact
                    saveContacts(prefs, contacts)
                    scope.launch {
                        memory.saveProfile(CharacterProfile(contact.id, contact.name, contact.personality))
                    }
                    pendingPhoto = ""
                    creating = false
                }
            }

            if (callDialog) {
                AlertDialog(
                    onDismissRequest = { callDialog = false },
                    title = { Text("Appel avec ${selected?.name}") },
                    text = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth()) {
                            Text("📞", style = MaterialTheme.typography.displayMedium)
                            Text("Appel simulé", fontWeight = FontWeight.Bold)
                            Text("Aucun son, aucune vidéo et aucun appel réel ne sont transmis.")
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { callDialog = false }) { Text("Terminer") }
                    }
                )
            }
        }
    }
}

@Composable
fun ContactRow(contact: Contact, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(50.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center) {
            if (contact.photoUri.isNotBlank()) {
                AsyncImage(
                    model = contact.photoUri,
                    contentDescription = "Photo de ${contact.name}",
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                    contentScale = ContentScale.Crop
                )
            } else {
                Text(contact.name.take(1).uppercase(), style = MaterialTheme.typography.titleLarge)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(contact.name, fontWeight = FontWeight.SemiBold)
            Text(contact.personality.ifBlank { "Personnalité à définir" },
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
        }
        Text(if (contact.online) "En ligne" else "Hors ligne",
            style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
fun MessageBubble(message: ChatMessage) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = if (message.fromMe) Arrangement.End else Arrangement.Start) {
        Column(Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(18.dp))
            .background(if (message.fromMe) MaterialTheme.colorScheme.primary.copy(alpha = .2f)
                else MaterialTheme.colorScheme.surface)
            .padding(horizontal = 13.dp, vertical = 9.dp)) {
            Text(message.text)
            Text(message.time + if (message.fromMe && message.read) "  ✓✓" else "",
                Modifier.align(Alignment.End),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun CreateContactDialog(
    onDismiss: () -> Unit,
    onPickPhoto: () -> Unit,
    photoSelected: Boolean,
    onCreate: (String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var personality by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Créer un contact") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Nom du contact") },
                    singleLine = true)
                OutlinedTextField(personality, { personality = it },
                    label = { Text("Personnalité") }, minLines = 2, maxLines = 3)
                OutlinedButton(onClick = onPickPhoto, modifier = Modifier.fillMaxWidth()) {
                    Text(if (photoSelected) "Photo sélectionnée" else "Choisir une photo")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onCreate(name.trim(), personality.trim()) },
                enabled = name.isNotBlank()) { Text("Créer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}

fun loadContacts(prefs: android.content.SharedPreferences): List<Contact> = try {
    val array = JSONArray(prefs.getString("contacts", "[]"))
    (0 until array.length()).map { i ->
        val o = array.getJSONObject(i)
        Contact(o.getString("id"), o.getString("name"), o.optString("photoUri"),
            o.optString("personality"), o.optBoolean("online", false))
    }
} catch (_: Exception) { emptyList() }

fun saveContacts(prefs: android.content.SharedPreferences, contacts: List<Contact>) {
    val array = JSONArray()
    contacts.forEach { c ->
        array.put(JSONObject().apply {
            put("id", c.id); put("name", c.name); put("photoUri", c.photoUri)
            put("personality", c.personality); put("online", c.online)
        })
    }
    prefs.edit().putString("contacts", array.toString()).apply()
}
