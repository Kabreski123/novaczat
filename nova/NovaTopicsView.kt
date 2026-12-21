package chat.simplex.common.views.chat

// Nova Chat: interfejs tematów w grupach – pasek zakładek nad polem pisania, blokada pisania
// i ekran zarządzania tematami dla właściciela grupy.
// Plik kopiowany do kodu aplikacji przez nova/apply.py.

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import kotlinx.serialization.builtins.serializer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.model.*
import chat.simplex.common.views.helpers.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun roleLabel(role: GroupMemberRole): String = when (role) {
  GroupMemberRole.Owner -> "tylko właściciel"
  GroupMemberRole.Admin -> "admini i właściciel"
  GroupMemberRole.Moderator -> "moderatorzy i wyżej"
  else -> "wszyscy członkowie"
}

private val writeRoles = listOf(GroupMemberRole.Member, GroupMemberRole.Moderator, GroupMemberRole.Admin, GroupMemberRole.Owner)

@Composable
private fun NovaChip(text: String, selected: Boolean, onClick: () -> Unit) {
  val bg = if (selected) MaterialTheme.colors.primary else MaterialTheme.colors.onBackground.copy(alpha = 0.08f)
  val fg = if (selected) MaterialTheme.colors.onPrimary else MaterialTheme.colors.onBackground
  Box(
    Modifier
      .padding(end = 6.dp)
      .clip(RoundedCornerShape(16.dp))
      .background(bg)
      .clickable(onClick = onClick)
      .padding(horizontal = 12.dp, vertical = 6.dp)
  ) {
    Text(text, color = fg, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
  }
}

/** Gotowe odpowiedzi – zapisane tylko na tym telefonie. */
object NovaQuick {
  private const val KEY = "nova_quick_replies"
  private var loaded = false
  private var target: MutableState<ComposeState>? = null
  val replies = mutableStateListOf<String>()

  fun bind(state: MutableState<ComposeState>) { target = state }
  fun unbind(state: MutableState<ComposeState>) { if (target === state) target = null }

  fun insert(text: String) {
    val s = target ?: return
    val cur = s.value.message.text
    val t = if (cur.isBlank()) text else cur.trimEnd() + " " + text
    s.value = s.value.copy(message = ComposeMessage(t))
  }

  private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

  fun load() {
    if (loaded) return
    loaded = true
    val raw = try { chat.simplex.common.platform.settings.getStringOrNull(KEY) } catch (e: Exception) { null }
    val list = try {
      if (raw.isNullOrEmpty()) null
      else json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(String.serializer()), raw)
    } catch (e: Exception) { null }
    replies.addAll(list ?: listOf(
      "Dzień dobry, w czym mogę pomóc?",
      "Proszę zrestartować aplikację i dekoder, a potem dać znać.",
      "Sprawdzam i za chwilę odpiszę.",
      "Dziękuję, wszystko działa – miłego oglądania!"
    ))
  }

  fun save() {
    try {
      chat.simplex.common.platform.settings.putString(
        KEY, json.encodeToString(kotlinx.serialization.builtins.ListSerializer(String.serializer()), replies.toList())
      )
    } catch (e: Exception) { }
  }
}

/** Podłącza pole pisania do gotowych odpowiedzi (wywoływane z ComposeView). */
@Composable
fun NovaQuickBind(composeState: MutableState<ComposeState>) {
  DisposableEffect(composeState) {
    NovaQuick.bind(composeState)
    onDispose { NovaQuick.unbind(composeState) }
  }
}

/** Lista gotowych odpowiedzi: stuknij, żeby wstawić; można dodawać, edytować i usuwać. */
@Composable
fun NovaQuickRepliesView(close: () -> Unit) {
  LaunchedEffect(Unit) { NovaQuick.load() }
  var editIndex by remember { mutableStateOf<Int?>(null) }
  var editText by remember { mutableStateOf("") }
  var newText by remember { mutableStateOf("") }
  Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {
    Text("Gotowe odpowiedzi", fontSize = 26.sp, fontWeight = FontWeight.Bold)
    Text("Stuknij odpowiedź, żeby wstawić ją do wiadomości. Zapisane tylko na tym telefonie.",
      fontSize = 14.sp, color = MaterialTheme.colors.secondary)
    Spacer(Modifier.height(10.dp))
    NovaQuick.replies.forEachIndexed { i, r ->
      NovaCard {
        if (editIndex == i) {
          OutlinedTextField(value = editText, onValueChange = { editText = it.take(1000) }, modifier = Modifier.fillMaxWidth(), maxLines = 6)
          Row {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { editIndex = null }) { Text("Anuluj") }
            TextButton(enabled = editText.isNotBlank(), onClick = {
              NovaQuick.replies[i] = editText.trim(); NovaQuick.save(); editIndex = null
            }) { Text("Zapisz") }
          }
        } else {
          Text(r, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable { NovaQuick.insert(r); close() }.padding(vertical = 4.dp))
          Row {
            TextButton(enabled = i > 0, onClick = {
              val x = NovaQuick.replies.removeAt(i); NovaQuick.replies.add(i - 1, x); NovaQuick.save()
            }) { Text("▲") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { editIndex = i; editText = r }) { Text("Edytuj") }
            TextButton(onClick = { NovaQuick.replies.removeAt(i); NovaQuick.save() }) { Text("Usuń", color = MaterialTheme.colors.error) }
          }
        }
      }
    }
    NovaCard {
      OutlinedTextField(
        value = newText, onValueChange = { newText = it.take(1000) },
        placeholder = { Text("Nowa gotowa odpowiedź…") }, modifier = Modifier.fillMaxWidth(), maxLines = 6
      )
      Row {
        Spacer(Modifier.weight(1f))
        Button(enabled = newText.isNotBlank(), onClick = { NovaQuick.replies.add(newText.trim()); NovaQuick.save(); newText = "" }) { Text("Dodaj") }
      }
    }
    Spacer(Modifier.height(8.dp))
    TextButton(onClick = close, modifier = Modifier.fillMaxWidth()) { Text("Zamknij") }
  }
}

/** Przypięta wiadomość nad polem pisania (temat albo „Wszystkie”). */
@Composable
private fun NovaPinnedCard(text: String) {
  var open by remember(text) { mutableStateOf(false) }
  Row(
    Modifier
      .fillMaxWidth()
      .padding(horizontal = 8.dp, vertical = 2.dp)
      .clip(RoundedCornerShape(12.dp))
      .background(MaterialTheme.colors.primary.copy(alpha = 0.12f))
      .clickable { open = !open }
      .padding(horizontal = 12.dp, vertical = 8.dp),
    verticalAlignment = Alignment.Top
  ) {
    Text("📌", fontSize = 15.sp)
    Spacer(Modifier.width(8.dp))
    Text(text, fontSize = 14.sp, maxLines = if (open) 30 else 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
      modifier = Modifier.weight(1f))
  }
}

/** Pasek nad polem pisania: gotowe odpowiedzi, tematy grupy i przypięta wiadomość. */
@Composable
fun NovaTopicsBar(chatInfo: ChatInfo?, rhId: Long?) {
  if (chatInfo !is ChatInfo.Direct && chatInfo !is ChatInfo.Group) return
  val group = chatInfo as? ChatInfo.Group
  if (group != null && group.groupChatScope != null) return
  val g = group?.groupInfo
  val cfg = g?.let { NovaTopics.config(it) }
  val canManage = g != null && NovaTopics.canManage(g)
  val hasTopics = cfg != null && cfg.topics.isNotEmpty()
  val selectedId = g?.let { NovaTopics.selected[it.groupId] }
  Column(Modifier.fillMaxWidth().background(MaterialTheme.colors.background)) {
    val pin = g?.let { NovaTopics.pinnedFor(it) }
    if (pin != null) NovaPinnedCard(pin)
    Row(
      Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 8.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      NovaChip("📋", false) { ModalManager.end.showModalCloseable { close -> NovaQuickRepliesView(close) } }
      if (g != null && cfg != null && hasTopics) {
        NovaChip("Wszystkie", selectedId == null) { NovaTopics.selected.remove(g.groupId) }
        cfg.topics.forEach { t ->
          val lock = if (t.writeRole > GroupMemberRole.Member) " 🔒" else ""
          val mutedMark = if (NovaTopics.isMuted(g.groupId, t.id)) " 🔕" else ""
          val unread = NovaTopics.unreadCount(t.id)
          val unreadMark = if (unread > 0) " ($unread)" else ""
          NovaChip(t.title + lock + mutedMark + unreadMark, selectedId == t.id) { NovaTopics.selected[g.groupId] = t.id }
        }
        val current = cfg.topics.firstOrNull { it.id == selectedId }
        if (current != null) {
          val isMuted = NovaTopics.isMuted(g.groupId, current.id)
          NovaChip(if (isMuted) "🔔 Włącz powiadomienia" else "🔕 Wycisz temat", false) {
            NovaTopics.toggleMuted(g.groupId, current.id)
          }
        }
      }
      if (g != null && canManage) {
        NovaChip(if (!hasTopics) "＋ Tematy / ustawienia" else "⚙", false) {
          ModalManager.end.showModalCloseable { close -> NovaTopicsManagerView(rhId, g, close) }
        }
      }
    }
  }
}

/** Zastępuje pole pisania, gdy użytkownik nie może pisać w wybranym temacie. */
@Composable
fun NovaTopicsLocked(chatInfo: ChatInfo?) {
  val role = NovaTopics.writeRoleOfCurrent(chatInfo) ?: GroupMemberRole.Admin
  Box(
    Modifier
      .fillMaxWidth()
      .background(MaterialTheme.colors.background)
      .padding(horizontal = 16.dp, vertical = 14.dp),
    contentAlignment = Alignment.Center
  ) {
    Text(
      "W tym temacie mogą pisać: " + roleLabel(role),
      color = MaterialTheme.colors.secondary,
      fontSize = 14.sp
    )
  }
}

private val topicEmojis = listOf(
  "", "💬", "📢", "📌", "❓", "🛠️", "📺", "📱", "💡", "🎉",
  "🔥", "⭐", "📷", "🎵", "🎮", "⚽", "🏠", "🚗", "💰", "🛒",
  "📅", "📝", "✅", "⚠️", "🔒", "🆘", "🤝", "❤️", "😂", "🇵🇱", "🇬🇧", "🇳🇱"
)

private fun roleShort(role: GroupMemberRole): String = when (role) {
  GroupMemberRole.Owner -> "Tylko ja"
  GroupMemberRole.Admin -> "Admini"
  GroupMemberRole.Moderator -> "Moderatorzy"
  else -> "Wszyscy"
}

@Composable
private fun NovaCard(content: @Composable ColumnScope.() -> Unit) {
  Column(
    Modifier
      .fillMaxWidth()
      .padding(vertical = 5.dp)
      .clip(RoundedCornerShape(14.dp))
      .background(MaterialTheme.colors.onBackground.copy(alpha = 0.06f))
      .padding(12.dp),
    content = content
  )
}

@Composable
private fun NovaSectionTitle(title: String, hint: String? = null) {
  Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colors.primary,
    modifier = Modifier.padding(top = 18.dp, bottom = 4.dp, start = 4.dp))
  if (hint != null) {
    Text(hint, fontSize = 13.sp, color = MaterialTheme.colors.secondary, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
  }
}

@Composable
private fun NovaEmojiBadge(emoji: String, size: Int = 40, onClick: (() -> Unit)? = null) {
  Box(
    Modifier
      .size(size.dp)
      .clip(RoundedCornerShape((size / 2).dp))
      .background(MaterialTheme.colors.primary.copy(alpha = 0.18f))
      .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    contentAlignment = Alignment.Center
  ) {
    Text(emoji.ifBlank { "#" }, fontSize = (size * 0.45).sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colors.primary)
  }
}

@Composable
private fun NovaEmojiPicker(selected: String, onPick: (String) -> Unit) {
  Column {
    topicEmojis.chunked(8).forEach { row ->
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        row.forEach { e ->
          Box(
            Modifier
              .size(36.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(if (e == selected) MaterialTheme.colors.primary.copy(alpha = 0.3f) else androidx.compose.ui.graphics.Color.Transparent)
              .clickable { onPick(e) },
            contentAlignment = Alignment.Center
          ) { Text(e.ifBlank { "#" }, fontSize = 18.sp) }
        }
      }
    }
  }
}

/** Edycja jednego tematu – rozwija się po kliknięciu. */
@Composable
private fun NovaTopicCard(
  topic: NovaTopic,
  index: Int,
  count: Int,
  expanded: Boolean,
  onToggle: () -> Unit,
  onChange: (NovaTopic) -> Unit,
  onMove: (Int) -> Unit,
  onDelete: () -> Unit
) {
  var confirmDelete by remember(topic.id) { mutableStateOf(false) }
  NovaCard {
    Row(Modifier.fillMaxWidth().clickable(onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
      NovaEmojiBadge(topic.emoji)
      Spacer(Modifier.width(12.dp))
      Column(Modifier.weight(1f)) {
        Text(topic.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        val lock = if (topic.writeRole > GroupMemberRole.Member) "🔒 " else ""
        Text(lock + "Piszą: " + roleShort(topic.writeRole).lowercase(), fontSize = 13.sp, color = MaterialTheme.colors.secondary)
      }
      Text(if (expanded) "▴" else "▾", fontSize = 20.sp, color = MaterialTheme.colors.secondary, modifier = Modifier.padding(horizontal = 6.dp))
    }
    if (expanded) {
      Spacer(Modifier.height(12.dp))
      OutlinedTextField(
        value = topic.name,
        onValueChange = { onChange(topic.copy(name = it.take(32))) },
        label = { Text("Nazwa tematu") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
      )
      Spacer(Modifier.height(8.dp))
      OutlinedTextField(
        value = topic.pinned,
        onValueChange = { onChange(topic.copy(pinned = it.take(500))) },
        label = { Text("📌 Przypięta wiadomość (opcjonalnie)") },
        maxLines = 5,
        modifier = Modifier.fillMaxWidth()
      )
      Spacer(Modifier.height(12.dp))
      Text("Ikona", fontSize = 13.sp, color = MaterialTheme.colors.secondary)
      Spacer(Modifier.height(4.dp))
      NovaEmojiPicker(topic.emoji) { onChange(topic.copy(emoji = it)) }
      Spacer(Modifier.height(12.dp))
      Text("Kto może pisać", fontSize = 13.sp, color = MaterialTheme.colors.secondary)
      Spacer(Modifier.height(4.dp))
      Row(Modifier.horizontalScroll(rememberScrollState())) {
        writeRoles.forEach { r -> NovaChip(roleShort(r), topic.writeRole == r) { onChange(topic.copy(writeRole = r)) } }
      }
      Text(
        "Czytać mogą zawsze wszyscy członkowie grupy.",
        fontSize = 12.sp, color = MaterialTheme.colors.secondary, modifier = Modifier.padding(top = 6.dp)
      )
      Spacer(Modifier.height(8.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = index > 0, onClick = { onMove(-1) }) { Text("▲ Wyżej") }
        TextButton(enabled = index < count - 1, onClick = { onMove(1) }) { Text("▼ Niżej") }
        Spacer(Modifier.weight(1f))
        if (confirmDelete) {
          TextButton(onClick = { confirmDelete = false }) { Text("Nie") }
          TextButton(onClick = onDelete) { Text("Na pewno usuń", color = MaterialTheme.colors.error) }
        } else {
          TextButton(onClick = { confirmDelete = true }) { Text("Usuń", color = MaterialTheme.colors.error) }
        }
      }
    }
  }
}

/** Ekran zarządzania tematami i ustawieniami grupy (tylko właściciel – tylko on może zmieniać profil grupy). */
@Composable
fun NovaTopicsManagerView(rhId: Long?, groupInfo: GroupInfo, close: () -> Unit) {
  val initial = remember { NovaTopics.config(groupInfo) ?: NovaTopicsConfig() }
  val topics = remember { mutableStateListOf<NovaTopic>().apply { addAll(initial.topics) } }
  var screenshots by remember { mutableStateOf(initial.screenshots) }
  var groupPinned by remember { mutableStateOf(initial.groupPinned) }
  val allowed = remember { mutableStateListOf<String>().apply { addAll(initial.allowedScreenshots) } }
  var members by remember { mutableStateOf<List<GroupMember>?>(null) }
  var memberFilter by remember { mutableStateOf("") }
  LaunchedEffect(screenshots) {
    if (screenshots == "some" && members == null) {
      val list = ChatModel.controller.apiListMembers(rhId, groupInfo.groupId)
      members = list.filter { it.memberId != groupInfo.membership.memberId && it.memberActive }.sortedBy { it.displayName.lowercase() }
    }
  }
  var expandedId by remember { mutableStateOf<String?>(null) }
  var newName by remember { mutableStateOf("") }
  var newEmoji by remember { mutableStateOf("") }
  var showNewEmoji by remember { mutableStateOf(false) }
  var saving by remember { mutableStateOf(false) }
  var error by remember { mutableStateOf<String?>(null) }

  fun current() = NovaTopicsConfig(
    topics = topics.map { it.copy(name = it.name.trim()) }.filter { it.name.isNotEmpty() },
    screenshots = screenshots,
    allowedScreenshots = if (screenshots == "some") allowed.toList() else emptyList(),
    groupPinned = groupPinned.trim()
  )
  val changed = current() != initial.copy(allowedScreenshots = if (initial.screenshots == "some") initial.allowedScreenshots else emptyList())

  fun addTopic() {
    val name = newName.trim()
    if (name.isEmpty() || topics.size >= 20) return
    val t = NovaTopic(id = NovaTopics.newTopicId(), name = name, emoji = newEmoji)
    topics.add(t)
    newName = ""; newEmoji = ""; showNewEmoji = false
  }

  fun save() {
    if (saving) return
    saving = true
    error = null
    val cfg = current()
    if (NovaTopics.encodedSize(cfg) > NovaTopics.MAX_ENCODED) {
      saving = false
      error = "Za dużo treści (tematy i przypięte wiadomości). Skróć przypięte wiadomości albo usuń część tematów."
      return
    }
    val visible = NovaTopics.visibleDescription(groupInfo.groupProfile.description)
    val profile = groupInfo.groupProfile.copy(description = NovaTopics.withConfig(visible, cfg))
    withBGApi {
      val res = ChatModel.controller.apiUpdateGroup(rhId, groupInfo.groupId, profile, groupInfo.useRelays)
      withContext(Dispatchers.Main) {
        saving = false
        if (res != null) {
          ChatModel.chatsContext.updateGroup(rhId, res)
          val sel = NovaTopics.selected[groupInfo.groupId]
          if (sel != null && cfg.topics.none { it.id == sel }) NovaTopics.selected.remove(groupInfo.groupId)
          close()
        } else {
          error = "Nie udało się zapisać. Sprawdź połączenie i spróbuj ponownie."
        }
      }
    }
  }

  Column(Modifier.fillMaxSize()) {
    Column(
      Modifier
        .weight(1f)
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
      Text("Tematy i ustawienia", fontSize = 26.sp, fontWeight = FontWeight.Bold)
      Text(groupInfo.displayName, fontSize = 15.sp, color = MaterialTheme.colors.secondary)

      NovaSectionTitle(
        "TEMATY (${topics.size}/20)",
        "Stuknij temat, żeby zmienić nazwę, ikonę, przypiętą wiadomość, kolejność albo kto może pisać. Wiadomości bez tematu są w „Wszystkie”."
      )
      if (topics.isEmpty()) {
        NovaCard {
          Text("Nie ma jeszcze tematów. Dodaj pierwszy poniżej, np. „Ogłoszenia”, „Pomoc”, „Luźne rozmowy”.",
            fontSize = 14.sp, color = MaterialTheme.colors.secondary)
        }
      }
      topics.forEachIndexed { index, t ->
        NovaTopicCard(
          topic = t, index = index, count = topics.size,
          expanded = expandedId == t.id,
          onToggle = { expandedId = if (expandedId == t.id) null else t.id },
          onChange = { topics[index] = it },
          onMove = { d -> val x = topics.removeAt(index); topics.add((index + d).coerceIn(0, topics.size), x) },
          onDelete = { topics.removeAt(index); if (expandedId == t.id) expandedId = null }
        )
      }

      NovaCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
          NovaEmojiBadge(newEmoji, 44) { showNewEmoji = !showNewEmoji }
          Spacer(Modifier.width(10.dp))
          OutlinedTextField(
            value = newName,
            onValueChange = { newName = it.take(32) },
            placeholder = { Text("Nowy temat…") },
            singleLine = true,
            modifier = Modifier.weight(1f)
          )
          Spacer(Modifier.width(8.dp))
          Button(enabled = newName.isNotBlank() && topics.size < 20, onClick = { addTopic() }) { Text("Dodaj") }
        }
        if (showNewEmoji) {
          Spacer(Modifier.height(10.dp))
          NovaEmojiPicker(newEmoji) { newEmoji = it; showNewEmoji = false }
        } else {
          Text("Stuknij kółko, żeby wybrać ikonę.", fontSize = 12.sp, color = MaterialTheme.colors.secondary,
            modifier = Modifier.padding(top = 6.dp, start = 2.dp))
        }
      }

      NovaSectionTitle("📌 PRZYPIĘTE W „WSZYSTKIE”", "Widoczne na górze grupy, gdy nie jest wybrany żaden temat – np. regulamin albo najważniejsze informacje.")
      NovaCard {
        OutlinedTextField(
          value = groupPinned,
          onValueChange = { groupPinned = it.take(500) },
          placeholder = { Text("Brak przypiętej wiadomości") },
          maxLines = 6,
          modifier = Modifier.fillMaxWidth()
        )
      }

      NovaSectionTitle("ZRZUTY EKRANU", "Ty jako właściciel zawsze możesz. Na każdym zrzucie widać znak wodny z nazwą osoby.")
      NovaCard {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
          NovaChip("🚫 Nikt", screenshots == "none") { screenshots = "none" }
          NovaChip("✅ Wszyscy", screenshots == "all") { screenshots = "all" }
          NovaChip("👤 Wybrani", screenshots == "some") { screenshots = "some" }
        }
        if (screenshots == "some") {
          Spacer(Modifier.height(10.dp))
          val list = members
          when {
            list == null -> Row(verticalAlignment = Alignment.CenterVertically) {
              CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
              Spacer(Modifier.width(10.dp))
              Text("Wczytuję członków…", color = MaterialTheme.colors.secondary)
            }
            list.isEmpty() -> Text("Brak innych członków w grupie.", color = MaterialTheme.colors.secondary)
            else -> {
              if (list.size > 8) {
                OutlinedTextField(
                  value = memberFilter, onValueChange = { memberFilter = it },
                  placeholder = { Text("Szukaj osoby…") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
              }
              Text("Zaznaczono: ${allowed.count { id -> list.any { it.memberId == id } }} z ${list.size}",
                fontSize = 13.sp, color = MaterialTheme.colors.secondary)
              list.filter { memberFilter.isBlank() || it.displayName.contains(memberFilter.trim(), ignoreCase = true) }.forEach { m ->
                val checked = allowed.contains(m.memberId)
                Row(
                  Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .clickable { if (checked) allowed.remove(m.memberId) else allowed.add(m.memberId) }
                    .padding(vertical = 2.dp),
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Checkbox(checked = checked, onCheckedChange = { c -> if (c) allowed.add(m.memberId) else allowed.remove(m.memberId) })
                  Text(m.displayName, fontSize = 16.sp, modifier = Modifier.weight(1f))
                  Text(m.memberRole.text(isChannel = false), fontSize = 12.sp, color = MaterialTheme.colors.secondary)
                }
              }
            }
          }
        }
      }
      Spacer(Modifier.height(12.dp))
    }

    Divider()
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colors.background).padding(horizontal = 16.dp, vertical = 10.dp)) {
      val e = error
      if (e != null) Text(e, color = MaterialTheme.colors.error, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = close) { Text("Anuluj") }
        Spacer(Modifier.weight(1f))
        if (changed && !saving) Text("Niezapisane zmiany", fontSize = 12.sp, color = MaterialTheme.colors.secondary,
          modifier = Modifier.padding(end = 10.dp))
        Button(enabled = changed && !saving, onClick = { save() }) { Text(if (saving) "Zapisuję…" else "Zapisz") }
      }
    }
  }
}

/** Mała etykieta „# temat” nad wiadomością w widoku „Wszystkie”. */
@Composable
fun NovaTopicLabel(chatInfo: ChatInfo?, item: ChatItem) {
  val name = NovaTopics.labelFor(chatInfo, item) ?: return
  val sent = item.chatDir.sent
  Text(
    name,
    color = MaterialTheme.colors.primary,
    fontSize = 12.sp,
    fontWeight = FontWeight.SemiBold,
    textAlign = if (sent) TextAlign.End else TextAlign.Start,
    modifier = Modifier.fillMaxWidth().padding(start = if (sent) 0.dp else 56.dp, end = if (sent) 16.dp else 0.dp, top = 4.dp)
  )
}

/** Włącza/wyłącza blokadę zrzutów ekranu zależnie od ustawień otwartej grupy. */
@Composable
fun NovaScreenshotPolicy(chatInfo: ChatInfo?) {
  val allowed = NovaTopics.canScreenshot(chatInfo)
  DisposableEffect(allowed) {
    NovaScreen.set(allowed)
    onDispose { NovaScreen.set(false) }
  }
}
