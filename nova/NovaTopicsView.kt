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
import chat.simplex.common.platform.ColumnWithScrollBar
import chat.simplex.common.platform.settings
import chat.simplex.common.platform.showToast
import chat.simplex.common.views.chatlist.openGroupChat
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
    val raw = try { settings.getStringOrNull(KEY) } catch (e: Exception) { null }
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
      settings.putString(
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
  ColumnWithScrollBar {
   AppBarTitle("Gotowe odpowiedzi")
   Column(Modifier.padding(horizontal = 16.dp)) {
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
    Spacer(Modifier.height(24.dp))
   }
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

/** Wiersz listy tematów – jak w Telegramie: ikona, nazwa, kłódka, data, podgląd ostatniej wiadomości, licznik. */
@Composable
private fun NovaTopicRow(
  badge: String,
  seed: String,
  title: String,
  locked: Boolean,
  muted: Boolean,
  last: ChatItem?,
  unread: Int,
  pinned: Boolean,
  closed: Boolean = false,
  mentions: Int = 0,
  onClick: () -> Unit
) {
  Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    NovaEmojiBadge(badge, 52, title, seed)
    Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
          overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (pinned) Text(" 📌", fontSize = 13.sp)
        if (locked) Text(" 🔒", fontSize = 13.sp)
        if (muted) Text(" 🔕", fontSize = 13.sp)
        Spacer(Modifier.weight(1f))
        if (last != null) Text(last.timestampText, fontSize = 13.sp, color = MaterialTheme.colors.secondary)
      }
      Spacer(Modifier.height(3.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (closed) "🔒 Temat zamknięty" else NovaTopics.preview(last), fontSize = 15.sp, color = MaterialTheme.colors.secondary, maxLines = 1,
          overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (mentions > 0) {
          Spacer(Modifier.width(8.dp))
          Box(
            Modifier.size(24.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colors.primary),
            contentAlignment = Alignment.Center
          ) { Text("@", fontSize = 14.sp, color = MaterialTheme.colors.onPrimary, fontWeight = FontWeight.Bold) }
        }
        if (unread > 0) {
          Spacer(Modifier.width(8.dp))
          Box(
            Modifier.clip(RoundedCornerShape(12.dp))
              .background(if (muted) MaterialTheme.colors.secondary else MaterialTheme.colors.primary)
              .padding(horizontal = 8.dp, vertical = 2.dp)
          ) { Text(if (unread > 999) "999+" else unread.toString(), fontSize = 13.sp, color = MaterialTheme.colors.onPrimary, fontWeight = FontWeight.SemiBold) }
        }
      }
    }
  }
}

/** Lista tematów grupy (jak forum w Telegramie). Wybór tematu otwiera jego wiadomości. */
@Composable
fun NovaTopicListView(rhId: Long?, g: GroupInfo, close: () -> Unit) {
  val cfg = NovaTopics.config(g) ?: run { close(); return }
  LaunchedEffect(g.groupId) { NovaTopics.loadStats(rhId, g) }
  // pozostałe grupy do szybkiego przełączania (pasek po lewej, jak w Telegramie)
  val groups = ChatModel.chatsContext.chats.value.filter { it.chatInfo is ChatInfo.Group && it.remoteHostId == rhId }
  ColumnWithScrollBar {
    AppBarTitle(g.displayName)
    Text("Tematy: ${cfg.topics.size}", fontSize = 14.sp, color = MaterialTheme.colors.secondary,
      modifier = Modifier.padding(start = 16.dp, bottom = 6.dp))
   Row(Modifier.fillMaxWidth()) {
    if (groups.size > 1) {
      Column(
        Modifier.width(72.dp).clip(RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp))
          .background(MaterialTheme.colors.onBackground.copy(alpha = 0.05f)).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
      ) {
        groups.forEach { c ->
          val gi = (c.chatInfo as ChatInfo.Group).groupInfo
          val current = gi.groupId == g.groupId
          val unread = c.chatStats.unreadCount
          Box(Modifier.padding(vertical = 6.dp)) {
            Box(
              Modifier.size(54.dp).clip(RoundedCornerShape(27.dp))
                .then(if (current) Modifier.background(MaterialTheme.colors.primary.copy(alpha = 0.35f)) else Modifier)
                .clickable {
                  if (!current) {
                    close()
                    withBGApi { openGroupChat(rhId, gi.groupId) }
                  }
                },
              contentAlignment = Alignment.Center
            ) { ChatInfoImage(c.chatInfo, size = 48.dp) }
            if (unread > 0) {
              Box(
                Modifier.align(Alignment.BottomEnd).clip(RoundedCornerShape(10.dp))
                  .background(MaterialTheme.colors.secondary).padding(horizontal = 5.dp, vertical = 1.dp)
              ) { Text(if (unread > 999) "999+" else unread.toString(), fontSize = 11.sp, color = MaterialTheme.colors.background) }
            }
          }
        }
      }
    }
   Column(Modifier.weight(1f)) {
    NovaTopicRow("💬", "", "Wszystkie wiadomości", false, false, NovaTopics.lastItem(null), NovaTopics.unreadAll(g),
      cfg.groupPinned.isNotBlank()) {
      NovaTopics.selected.remove(g.groupId); close()
    }
    Divider(Modifier.padding(start = 76.dp))
    cfg.topics.forEach { t ->
      NovaTopicRow(
        t.emoji, t.id, t.name, t.effectiveWriteRole > GroupMemberRole.Member, NovaTopics.isMuted(g.groupId, t.id),
        NovaTopics.stats[t.id]?.second ?: NovaTopics.lastItem(t.id),
        NovaTopics.stats[t.id]?.first ?: NovaTopics.unreadCount(t.id),
        t.pinned.isNotBlank(),
        closed = t.closed,
        mentions = NovaTopics.mentionStats[t.id] ?: 0
      ) {
        NovaTopics.selected[g.groupId] = t.id; close()
      }
      Divider(Modifier.padding(start = 76.dp))
    }
    if (NovaTopics.canManage(g)) {
      Spacer(Modifier.height(12.dp))
      TextButton(onClick = {
        close()
        ModalManager.end.showModalCloseable { c -> NovaTopicsManagerView(rhId, g, c) }
      }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("⚙  Zarządzaj tematami i ustawieniami") }
    }
    Text(
      "Liczniki i podgląd z wiadomości zapisanych na tym telefonie (do 500 ostatnich w temacie).",
      fontSize = 12.sp, color = MaterialTheme.colors.secondary, modifier = Modifier.padding(16.dp)
    )
   }
   }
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
  if (g != null && hasTopics) {
    // jak w Telegramie: po wejściu do grupy z tematami najpierw lista tematów
    LaunchedEffect(g.groupId) {
      if (NovaTopics.autoShown != g.groupId && NovaTopics.selected[g.groupId] == null) {
        NovaTopics.autoShown = g.groupId
        ModalManager.end.showModalCloseable { close -> NovaTopicListView(rhId, g, close) }
      }
    }
    DisposableEffect(g.groupId) {
      val myId = g.id
      onDispose {
        // naprawdę wyszedłeś z grupy (a nie tylko otworzyłeś okno) – następnym razem znowu lista tematów
        if (ChatModel.chatId.value != myId) {
          if (NovaTopics.autoShown == g.groupId) NovaTopics.autoShown = null
          NovaTopics.selected.remove(g.groupId)
        }
      }
    }
  }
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
      if (g != null && NovaTopics.canCreatePoll(chatInfo)) {
        NovaChip("📊", false) { ModalManager.end.showModalCloseable { close -> NovaPollCreateView(rhId, g, close) } }
      }
      if (g != null && cfg != null && hasTopics) {
        val openList = { ModalManager.end.showModalCloseable { close -> NovaTopicListView(rhId, g, close) } }
        NovaChip("☰ Tematy", false) { openList() }
        val current = cfg.topics.firstOrNull { it.id == selectedId }
        NovaChip(current?.title ?: "💬 Wszystkie", true) { openList() }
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
  val closed = NovaTopics.isClosedCurrent(chatInfo)
  val channel = NovaTopics.isChannel(chatInfo)
  Box(
    Modifier
      .fillMaxWidth()
      .background(MaterialTheme.colors.background)
      .padding(horizontal = 16.dp, vertical = 14.dp),
    contentAlignment = Alignment.Center
  ) {
    Text(
      when {
        channel -> "📢 Kanał – piszą tylko admini. Możesz czytać i reagować."
        closed -> "🔒 Temat zamknięty – piszą tylko admini"
        else -> "W tym temacie mogą pisać: " + roleLabel(role)
      },
      color = MaterialTheme.colors.secondary,
      fontSize = 14.sp
    )
  }
}

private val novaTopicColors = listOf(
  androidx.compose.ui.graphics.Color(0xFF3A8EF0), androidx.compose.ui.graphics.Color(0xFFF2B33D),
  androidx.compose.ui.graphics.Color(0xFF9B5DE5), androidx.compose.ui.graphics.Color(0xFF3CB46E),
  androidx.compose.ui.graphics.Color(0xFFE86FA6), androidx.compose.ui.graphics.Color(0xFFE5533D),
  androidx.compose.ui.graphics.Color(0xFFF08A24)
)

private val novaEmojiTabs: List<Pair<String, List<String>>> = listOf(
  "⭐" to listOf("⭐", "🌟", "✨", "🔥", "💬", "📢", "📣", "📌", "📍", "❓", "❗", "‼️", "💡", "🛠️", "⚙️", "🔧", "🔨", "📺", "📱", "💻",
    "🖥️", "📡", "🛰️", "🎬", "🍿", "🎞️", "📼", "🎧", "🎵", "🎮", "⚽", "🏆", "🎉", "🎁", "🆘", "🆕", "🆓", "✅", "❌", "⚠️",
    "🔒", "🔓", "🔑", "💰", "💳", "💶", "🧾", "🛒", "📦", "🚚", "📅", "⏰", "📝", "📋", "📎", "🔗", "🔎", "📚", "📖", "🗂️"),
  "😀" to listOf("😀", "😃", "😄", "😁", "😆", "😅", "😂", "🤣", "😊", "😇", "🙂", "😉", "😍", "🥰", "😘", "😋", "😛", "😜", "🤪", "🤓",
    "😎", "🥳", "🤩", "😏", "😒", "😞", "😔", "😟", "😕", "🙁", "😣", "😖", "😫", "😩", "🥺", "😢", "😭", "😤", "😠", "😡",
    "🤬", "🤯", "😳", "🥵", "🥶", "😱", "😨", "🤔", "🤫", "🤭", "🙄", "😬", "😴", "🤤", "😷", "🤒", "🤠", "😈", "👻", "💀",
    "🤖", "👽", "💩", "🤡", "😺", "😸", "😻", "🙈", "🙉", "🙊"),
  "👍" to listOf("👍", "👎", "👌", "✌️", "🤞", "🤟", "🤘", "🤙", "👋", "👏", "🙌", "👐", "🤝", "🙏", "✍️", "💪", "🦾", "👀", "🧠", "❤️",
    "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "💔", "💯", "💥", "💫", "💤", "👨‍💻", "👩‍💻", "👨‍🔧", "👷", "🕵️", "🧑‍🏫", "👨‍👩‍👧", "👪",
    "🧑‍🤝‍🧑", "🗣️", "👤", "👥", "🫶", "🫡"),
  "🐶" to listOf("🐶", "🐱", "🐭", "🐹", "🐰", "🦊", "🐻", "🐼", "🐨", "🐯", "🦁", "🐮", "🐷", "🐸", "🐵", "🐔", "🐧", "🐦", "🦅", "🦉",
    "🐺", "🐴", "🦄", "🐝", "🦋", "🐌", "🐞", "🐢", "🐍", "🐙", "🐬", "🐳", "🦈", "🐊", "🐘", "🦒", "🐕", "🐈", "🌵", "🌲",
    "🌳", "🌴", "🍀", "🍁", "🌸", "🌹", "🌻", "🌞", "🌙", "⭐", "⛅", "🌧️", "⛈️", "❄️", "☃️", "🌈", "🌊", "💧", "🔥", "🌍"),
  "🍔" to listOf("🍏", "🍎", "🍐", "🍊", "🍋", "🍌", "🍉", "🍇", "🍓", "🍒", "🍑", "🥭", "🍍", "🥥", "🥝", "🍅", "🥑", "🌶️", "🌽", "🥕",
    "🥐", "🍞", "🥨", "🧀", "🥚", "🥓", "🥩", "🍗", "🌭", "🍔", "🍟", "🍕", "🥪", "🌮", "🌯", "🥗", "🍝", "🍜", "🍣", "🍱",
    "🍰", "🎂", "🍩", "🍪", "🍫", "🍬", "🍦", "☕", "🍵", "🥤", "🍺", "🍻", "🍷", "🥂", "🍸", "🍾"),
  "⚽" to listOf("⚽", "🏀", "🏈", "⚾", "🎾", "🏐", "🏉", "🎱", "🏓", "🏸", "🥊", "🥋", "⛳", "🎣", "🎿", "⛷️", "🏂", "🏋️", "🚴", "🏃",
    "🏊", "🧘", "🏆", "🥇", "🥈", "🥉", "🏅", "🎖️", "🎯", "🎳", "🎮", "🕹️", "🎲", "♟️", "🧩", "🎨", "🎭", "🎤", "🎸", "🎹",
    "🥁", "🎺", "🎻", "🎬", "🎟️"),
  "🚗" to listOf("🚗", "🚕", "🚙", "🚌", "🏎️", "🚓", "🚑", "🚒", "🚐", "🛻", "🚚", "🚛", "🚜", "🏍️", "🛵", "🚲", "🛴", "🚂", "🚆", "🚇",
    "✈️", "🛫", "🛬", "🚁", "🚀", "🛸", "⛵", "🚤", "🛳️", "⚓", "⛽", "🚦", "🗺️", "🧭", "🏔️", "🏕️", "🏖️", "🏝️", "🏠", "🏡",
    "🏢", "🏬", "🏭", "🏥", "🏦", "🏨", "🏪", "🏫", "⛪", "🕌", "🏰", "🗼", "🗽", "🌉", "🎡", "🎢"),
  "💡" to listOf("⌚", "📱", "💻", "⌨️", "🖥️", "🖨️", "🖱️", "💾", "💿", "📀", "📷", "📸", "📹", "🎥", "📞", "☎️", "📟", "📠", "📺", "📻",
    "🎙️", "⏱️", "⏲️", "🕰️", "🔋", "🔌", "💡", "🔦", "🕯️", "🧯", "🛢️", "💸", "💵", "💶", "💷", "💎", "⚖️", "🧰", "🔧", "🔨",
    "⚒️", "🛠️", "⛏️", "🔩", "⚙️", "🧱", "⛓️", "🧲", "🔫", "💣", "🔪", "🛡️", "🔮", "📿", "💈", "🧪", "🌡️", "🧹", "🧺", "🧻",
    "🚪", "🛏️", "🛋️", "🚽", "🚿", "🛁", "🧴", "🔑", "🗝️", "📦", "📫", "📮", "✉️", "📧", "📨", "📩", "📄", "📃", "📑", "📊",
    "📈", "📉", "🗒️", "🗓️", "📆", "🗑️", "📁", "📂", "🗃️", "🗄️", "📓", "📔", "📒", "📕", "📗", "📘", "📙", "✂️", "🖊️", "🖌️"),
  "🔣" to listOf("❤️", "💔", "❣️", "💕", "💞", "☮️", "✝️", "☪️", "🕉️", "☯️", "♈", "🆔", "⚛️", "📴", "📳", "🈶", "🆚", "💮", "🅰️", "🅱️",
    "🆎", "🆑", "🅾️", "🆘", "⛔", "📛", "🚫", "💯", "💢", "♨️", "🚷", "🚯", "🚳", "🚱", "🔞", "📵", "🚭", "❗", "❕", "❓",
    "❔", "‼️", "⁉️", "🔅", "🔆", "〽️", "⚠️", "🚸", "🔱", "⚜️", "🔰", "♻️", "✅", "🈯", "💹", "❇️", "✳️", "❎", "🌐", "💠",
    "Ⓜ️", "🌀", "💤", "🏧", "🚾", "♿", "🅿️", "🛗", "🆗", "🆙", "🆒", "🆕", "🆓", "0️⃣", "1️⃣", "2️⃣", "3️⃣", "4️⃣", "5️⃣", "🔟",
    "🔢", "#️⃣", "▶️", "⏸️", "⏹️", "⏺️", "⏭️", "⏮️", "🔀", "🔁", "🔂", "🔼", "🔽", "➡️", "⬅️", "⬆️", "⬇️", "🔄", "➕", "➖",
    "✔️", "☑️", "🔘", "🔴", "🟠", "🟡", "🟢", "🔵", "🟣", "⚫", "⚪", "🟤", "🔶", "🔷", "🔺", "🔻", "💬", "💭", "🗯️", "🔔"),
  "🏳️" to listOf("🇵🇱", "🇬🇧", "🇳🇱", "🇧🇪", "🇩🇪", "🇫🇷", "🇪🇸", "🇮🇹", "🇵🇹", "🇮🇪", "🇺🇸", "🇨🇦", "🇺🇦", "🇨🇿", "🇸🇰", "🇱🇹", "🇱🇻", "🇪🇪", "🇸🇪", "🇳🇴",
    "🇩🇰", "🇫🇮", "🇦🇹", "🇨🇭", "🇭🇺", "🇷🇴", "🇧🇬", "🇬🇷", "🇭🇷", "🇸🇮", "🇷🇸", "🇹🇷", "🇪🇺", "🇯🇵", "🇨🇳", "🇮🇳", "🇧🇷", "🇦🇺", "🏳️", "🏴",
    "🏁", "🚩", "🏳️‍🌈", "🏴‍☠️")
)

/** Uprawnienie do rodzaju wiadomości: 0 – wszyscy, 1 – moderatorzy+, 2 – admini+, 3 – wyłączone. */
object NovaPerm {
  fun of(p: RoleGroupPreference): Int = when {
    p.enable == GroupFeatureEnabled.OFF -> 3
    p.role == null || p.role == GroupMemberRole.Member || p.role < GroupMemberRole.Member -> 0
    p.role == GroupMemberRole.Moderator -> 1
    else -> 2
  }
  fun apply(p: RoleGroupPreference, v: Int): RoleGroupPreference = when (v) {
    0 -> RoleGroupPreference(GroupFeatureEnabled.ON, null)
    1 -> RoleGroupPreference(GroupFeatureEnabled.ON, GroupMemberRole.Moderator)
    2 -> RoleGroupPreference(GroupFeatureEnabled.ON, GroupMemberRole.Admin)
    else -> RoleGroupPreference(GroupFeatureEnabled.OFF, p.role)
  }.let { if (of(it) == of(p)) p else it }
  val labels = listOf("Wszyscy", "Moderatorzy", "Admini", "Wyłączone")
}

@Composable
private fun NovaPermRow(title: String, value: Int, onChange: (Int) -> Unit) {
  Text(title, fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp))
  Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp)) {
    NovaPerm.labels.forEachIndexed { i, l -> NovaChip(l, value == i) { onChange(i) } }
  }
}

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

/** Ikona tematu: kolorowe kółko z pierwszą literą nazwy (jak w Telegramie) albo emoji. */
@Composable
private fun NovaEmojiBadge(emoji: String, size: Int = 40, name: String = "", seed: String = "", onClick: (() -> Unit)? = null) {
  val colorIdx = when {
    emoji.startsWith("c:") -> emoji.removePrefix("c:").toIntOrNull()?.mod(novaTopicColors.size)
    emoji.isBlank() -> if (seed.isNotEmpty()) (seed.hashCode() and 0x7fffffff) % novaTopicColors.size else 0
    else -> null
  }
  val click = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
  if (colorIdx != null) {
    val letter = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "#"
    Box(
      Modifier.size(size.dp).clip(RoundedCornerShape((size / 2).dp)).background(novaTopicColors[colorIdx]).then(click),
      contentAlignment = Alignment.Center
    ) {
      Text(letter, fontSize = (size * 0.45).sp, fontWeight = FontWeight.Bold, color = androidx.compose.ui.graphics.Color.White)
    }
  } else {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size / 2).dp)).then(click), contentAlignment = Alignment.Center) {
      Text(emoji, fontSize = (size * 0.62).sp)
    }
  }
}

/** Wybór ikony: 7 kolorów z literą (jak w Telegramie) + emoji w kategoriach. */
@Composable
private fun NovaEmojiPicker(selected: String, name: String = "", onPick: (String) -> Unit) {
  var tab by remember { mutableStateOf(-1) } // -1 = kolory
  Column {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
      NovaChip("A", tab == -1) { tab = -1 }
      novaEmojiTabs.forEachIndexed { i, (icon, _) -> NovaChip(icon, tab == i) { tab = i } }
    }
    Spacer(Modifier.height(8.dp))
    val items: List<String> = if (tab == -1) novaTopicColors.indices.map { "c:$it" } else novaEmojiTabs[tab].second
    items.chunked(7).forEach { row ->
      Row(Modifier.fillMaxWidth()) {
        row.forEach { e ->
          Box(
            Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(10.dp))
              .background(if (e == selected) MaterialTheme.colors.primary.copy(alpha = 0.3f) else androidx.compose.ui.graphics.Color.Transparent)
              .clickable { onPick(e) },
            contentAlignment = Alignment.Center
          ) { NovaEmojiBadge(e, 34, name.ifBlank { "A" }) }
        }
        repeat(7 - row.size) { Spacer(Modifier.weight(1f)) }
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
      NovaEmojiBadge(topic.emoji, 40, topic.name, topic.id)
      Spacer(Modifier.width(12.dp))
      Column(Modifier.weight(1f)) {
        Text(topic.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        val lock = if (topic.effectiveWriteRole > GroupMemberRole.Member) "🔒 " else ""
        Text(if (topic.closed) "🔒 Zamknięty" else lock + "Piszą: " + roleShort(topic.writeRole).lowercase(), fontSize = 13.sp, color = MaterialTheme.colors.secondary)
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
      NovaEmojiPicker(topic.emoji, topic.name) { onChange(topic.copy(emoji = it)) }
      Spacer(Modifier.height(12.dp))
      Text("Kto może pisać", fontSize = 13.sp, color = MaterialTheme.colors.secondary)
      Spacer(Modifier.height(4.dp))
      Row(Modifier.horizontalScroll(rememberScrollState())) {
        writeRoles.forEach { r -> NovaChip(roleShort(r), topic.writeRole == r) { onChange(topic.copy(writeRole = r)) } }
      }
      Spacer(Modifier.height(8.dp))
      Row(Modifier.fillMaxWidth().clickable { onChange(topic.copy(closed = !topic.closed)) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text("🔒 Zamknij temat", fontSize = 15.sp)
          Text("Piszą tylko admini i ty. Wcześniejsze wiadomości zostają.", fontSize = 12.sp, color = MaterialTheme.colors.secondary)
        }
        Switch(checked = topic.closed, onCheckedChange = { onChange(topic.copy(closed = it)) })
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
  var channel by remember { mutableStateOf(initial.channel) }
  var pollRole by remember { mutableStateOf(initial.pollRole) }
  val initialPrefs = remember { groupInfo.fullGroupPreferences }
  var filesPerm by remember { mutableStateOf(NovaPerm.of(initialPrefs.files)) }
  var voicePerm by remember { mutableStateOf(NovaPerm.of(initialPrefs.voice)) }
  var linksPerm by remember { mutableStateOf(NovaPerm.of(initialPrefs.simplexLinks)) }
  var dmPerm by remember { mutableStateOf(NovaPerm.of(initialPrefs.directMessages)) }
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
    groupPinned = groupPinned.trim(),
    channel = channel,
    pollRole = pollRole
  )
  fun currentPrefs() = initialPrefs.copy(
    files = NovaPerm.apply(initialPrefs.files, filesPerm),
    voice = NovaPerm.apply(initialPrefs.voice, voicePerm),
    simplexLinks = NovaPerm.apply(initialPrefs.simplexLinks, linksPerm),
    directMessages = NovaPerm.apply(initialPrefs.directMessages, dmPerm)
  )
  val prefsChanged = currentPrefs() != initialPrefs
  val changed = prefsChanged || current() != initial.copy(allowedScreenshots = if (initial.screenshots == "some") initial.allowedScreenshots else emptyList())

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
    val profile = groupInfo.groupProfile.copy(
      description = NovaTopics.withConfig(visible, cfg),
      groupPreferences = if (prefsChanged) currentPrefs().toGroupPreferences() else groupInfo.groupProfile.groupPreferences
    )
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

  ColumnWithScrollBar {
    AppBarTitle("Tematy i ustawienia")
    Column(Modifier.padding(horizontal = 16.dp)) {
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
          NovaEmojiBadge(newEmoji.ifBlank { "c:0" }, 44, newName.ifBlank { "+" }) { showNewEmoji = !showNewEmoji }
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
          NovaEmojiPicker(newEmoji, newName) { newEmoji = it; showNewEmoji = false }
        } else {
          Text("Stuknij kółko, żeby wybrać ikonę.", fontSize = 12.sp, color = MaterialTheme.colors.secondary,
            modifier = Modifier.padding(top = 6.dp, start = 2.dp))
        }
      }

      NovaSectionTitle("📢 TRYB KANAŁU", "Jak kanał w Telegramie: piszą tylko admini i ty, pozostali czytają i reagują.")
      NovaCard {
        Row(Modifier.fillMaxWidth().clickable { channel = !channel }, verticalAlignment = Alignment.CenterVertically) {
          Text("Grupa jako kanał ogłoszeń", fontSize = 15.sp, modifier = Modifier.weight(1f))
          Switch(checked = channel, onCheckedChange = { channel = it })
        }
      }

      NovaSectionTitle("🛡️ UPRAWNIENIA CZŁONKÓW", "Kto może wysyłać dany rodzaj wiadomości. Pilnuje tego także serwer aplikacji u wszystkich.")
      NovaCard {
        NovaPermRow("🖼️ Zdjęcia, filmy i pliki", filesPerm) { filesPerm = it }
        NovaPermRow("🎤 Głosówki", voicePerm) { voicePerm = it }
        NovaPermRow("🔗 Linki do kontaktów i grup", linksPerm) { linksPerm = it }
        NovaPermRow("✉️ Wiadomości prywatne między członkami", dmPerm) { dmPerm = it }
        Text("📊 Ankiety", fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp)) {
          writeRoles.forEach { r -> NovaChip(roleShort(r), pollRole == r) { pollRole = r } }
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
      Spacer(Modifier.height(20.dp))
      val e = error
      if (e != null) Text(e, color = MaterialTheme.colors.error, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = close) { Text("Anuluj") }
        Spacer(Modifier.weight(1f))
        if (changed && !saving) Text("Niezapisane zmiany", fontSize = 12.sp, color = MaterialTheme.colors.secondary,
          modifier = Modifier.padding(end = 10.dp))
        Button(enabled = changed && !saving, onClick = { save() }) { Text(if (saving) "Zapisuję…" else "Zapisz") }
      }
      Spacer(Modifier.height(24.dp))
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

// ---------------- Ankiety ----------------
// Ankieta to zwykła wiadomość z ukrytym blokiem ⟦np:…⟧ (pytanie i odpowiedzi).
// Głos = reakcja na tę wiadomość: odpowiedź 1 → 👍, 2 → 👎, 3 → 😀 … (maks. 8 odpowiedzi).
// Dzięki temu głosy liczy rdzeń SimpleX, nie tworzą nowych wiadomości ani powiadomień.

@kotlinx.serialization.Serializable
data class NovaPollData(
  @kotlinx.serialization.SerialName("q") val question: String,
  @kotlinx.serialization.SerialName("o") val options: List<String>,
  /** Quiz: numer poprawnej odpowiedzi (null = zwykła ankieta). */
  @kotlinx.serialization.SerialName("c") val correct: Int? = null,
  /** Quiz: wyjaśnienie pokazywane po odpowiedzi. */
  @kotlinx.serialization.SerialName("e") val explanation: String = ""
) {
  val isQuiz: Boolean get() = correct != null
}

object NovaPoll {
  val emojis = listOf(
    MREmojiChar.ThumbsUp, MREmojiChar.ThumbsDown, MREmojiChar.Smile, MREmojiChar.Laugh,
    MREmojiChar.Sad, MREmojiChar.Heart, MREmojiChar.Launch, MREmojiChar.Check
  )
  private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

  @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
  fun of(item: ChatItem): NovaPollData? {
    if (item.content.msgContent == null || item.meta.itemDeleted != null) return null
    val raw = item.meta.itemText
    if (!raw.contains("⟦np:")) return null
    val data = NovaTopics.pollRe.find(raw)?.groupValues?.get(1) ?: return null
    return try {
      val pad = (4 - data.length % 4) % 4
      val txt = kotlin.io.encoding.Base64.UrlSafe.decode(data + "=".repeat(pad)).decodeToString()
      json.decodeFromString(NovaPollData.serializer(), txt).takeIf { it.options.size in 2..8 && (it.correct == null || it.correct in it.options.indices) }
    } catch (e: Exception) { null }
  }

  @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
  fun messageText(p: NovaPollData): String {
    val visible = (if (p.isQuiz) "❓ Quiz: " else "📊 ") + p.question + "\n" + p.options.mapIndexed { i, o -> "${i + 1}. $o" }.joinToString("\n")
    val enc = kotlin.io.encoding.Base64.UrlSafe.encode(json.encodeToString(NovaPollData.serializer(), p).encodeToByteArray()).trimEnd('=')
    return "$visible ⟦np:$enc⟧"
  }

  fun votes(item: ChatItem, i: Int): Int =
    item.reactions.firstOrNull { (it.reaction as? MsgReaction.Emoji)?.emoji == emojis[i] }?.totalReacted ?: 0

  fun myVote(item: ChatItem, count: Int): Int? = (0 until count).firstOrNull { i ->
    item.reactions.any { (it.reaction as? MsgReaction.Emoji)?.emoji == emojis[i] && it.userReacted }
  }

  fun vote(rhId: Long?, cInfo: ChatInfo, item: ChatItem, option: Int, count: Int) {
    val prev = myVote(item, count)
    withBGApi {
      var updated: ChatItem? = null
      if (prev != null) {
        updated = ChatModel.controller.apiChatItemReaction(rhId, cInfo.chatType, cInfo.apiId, cInfo.groupChatScope(), item.id, false, MsgReaction.Emoji(emojis[prev]))
      }
      if (prev != option) {
        updated = ChatModel.controller.apiChatItemReaction(rhId, cInfo.chatType, cInfo.apiId, cInfo.groupChatScope(), item.id, true, MsgReaction.Emoji(emojis[option])) ?: updated
      }
      val ci = updated
      if (ci != null) withContext(Dispatchers.Main) { ChatModel.chatsContext.updateChatItem(cInfo, ci) }
    }
  }
}

/** Karta ankiety w czacie (zamiast zwykłego dymka wiadomości). */
@Composable
fun NovaPollCard(chatInfo: ChatInfo, rhId: Long?, item: ChatItem) {
  val poll = NovaPoll.of(item) ?: return
  val sent = item.chatDir.sent
  val total = poll.options.indices.sumOf { NovaPoll.votes(item, it) }
  val mine = NovaPoll.myVote(item, poll.options.size)
  Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), contentAlignment = if (sent) Alignment.CenterEnd else Alignment.CenterStart) {
    Column(
      Modifier
        .fillMaxWidth(0.85f)
        .clip(RoundedCornerShape(16.dp))
        .background(if (sent) MaterialTheme.colors.primary.copy(alpha = 0.16f) else MaterialTheme.colors.onBackground.copy(alpha = 0.07f))
        .padding(12.dp)
    ) {
      val who = (item.chatDir as? CIDirection.GroupRcv)?.groupMember?.displayName
      if (who != null) Text(who, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colors.primary)
      Text(if (poll.isQuiz) "❓ QUIZ" else "📊 ANKIETA", fontSize = 11.sp, color = MaterialTheme.colors.secondary, fontWeight = FontWeight.SemiBold)
      Spacer(Modifier.height(2.dp))
      Text(poll.question, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
      Spacer(Modifier.height(8.dp))
      poll.options.forEachIndexed { i, opt ->
        val v = NovaPoll.votes(item, i)
        val frac = if (total > 0) v.toFloat() / total else 0f
        val chosen = mine == i
        val reveal = poll.isQuiz && (mine != null || sent)
        val mark = when {
          reveal && poll.correct == i -> "✅"
          reveal && chosen -> "❌"
          chosen -> "◉"
          else -> "○"
        }
        val locked = poll.isQuiz && mine != null // w quizie odpowiedzi nie można zmienić
        Column(
          Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .then(if (locked) Modifier else Modifier.clickable { NovaPoll.vote(rhId, chatInfo, item, i, poll.options.size) })
            .padding(vertical = 6.dp, horizontal = 4.dp)
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(mark, fontSize = 16.sp, color = MaterialTheme.colors.primary)
            Spacer(Modifier.width(8.dp))
            Text(opt, fontSize = 15.sp, modifier = Modifier.weight(1f), fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal)
            if (mine != null || sent) Text("${(frac * 100).toInt()}%", fontSize = 13.sp, color = MaterialTheme.colors.secondary)
          }
          if (mine != null || sent) {
            Spacer(Modifier.height(4.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colors.onBackground.copy(alpha = 0.1f))) {
              Box(Modifier.fillMaxWidth(frac).height(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colors.primary))
            }
          }
        }
      }
      if (poll.isQuiz && (mine != null || sent) && poll.explanation.isNotBlank()) {
        Spacer(Modifier.height(6.dp))
        Text("💡 " + poll.explanation, fontSize = 14.sp)
      }
      Spacer(Modifier.height(6.dp))
      Row {
        Text(
          when (total) { 0 -> "Brak głosów"; 1 -> "1 głos"; in 2..4 -> "$total głosy"; else -> "$total głosów" } +
            when {
              mine == null -> " · stuknij, żeby zagłosować"
              poll.isQuiz -> if (mine == poll.correct) " · dobra odpowiedź!" else " · zła odpowiedź"
              else -> " · stuknij inną, żeby zmienić"
            },
          fontSize = 12.sp, color = MaterialTheme.colors.secondary, modifier = Modifier.weight(1f)
        )
        Text(item.timestampText, fontSize = 12.sp, color = MaterialTheme.colors.secondary)
      }
    }
  }
}

/** Tworzenie ankiety: pytanie + 2–8 odpowiedzi. Trafia do bieżącego tematu. */
@Composable
fun NovaPollCreateView(rhId: Long?, g: GroupInfo, close: () -> Unit) {
  var question by remember { mutableStateOf("") }
  val options = remember { mutableStateListOf("", "") }
  var sending by remember { mutableStateOf(false) }
  var quiz by remember { mutableStateOf(false) }
  var correct by remember { mutableStateOf(0) }
  var explanation by remember { mutableStateOf("") }
  val valid = question.isNotBlank() && options.count { it.isNotBlank() } >= 2 &&
    (!quiz || options.getOrNull(correct)?.isNotBlank() == true)
  ColumnWithScrollBar {
    AppBarTitle(if (quiz) "Nowy quiz" else "Nowa ankieta")
    Column(Modifier.padding(horizontal = 16.dp)) {
      val topic = NovaTopics.currentTopic(g)
      if (topic != null) Text("Temat: " + topic.title, fontSize = 14.sp, color = MaterialTheme.colors.secondary)
      Spacer(Modifier.height(8.dp))
      OutlinedTextField(value = question, onValueChange = { question = it.take(200) }, label = { Text("Pytanie") }, modifier = Modifier.fillMaxWidth())
      Spacer(Modifier.height(12.dp))
      Row(Modifier.fillMaxWidth().clickable { quiz = !quiz }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text("❓ Tryb quizu", fontSize = 15.sp)
          Text("Jedna poprawna odpowiedź, głosu nie można zmienić.", fontSize = 12.sp, color = MaterialTheme.colors.secondary)
        }
        Switch(checked = quiz, onCheckedChange = { quiz = it })
      }
      Spacer(Modifier.height(8.dp))
      Text(if (quiz) "Odpowiedzi – zaznacz poprawną" else "Odpowiedzi", fontSize = 13.sp, color = MaterialTheme.colors.secondary)
      options.forEachIndexed { i, o ->
        Row(verticalAlignment = Alignment.CenterVertically) {
          if (quiz) RadioButton(selected = correct == i, onClick = { correct = i })
          OutlinedTextField(
            value = o, onValueChange = { options[i] = it.take(80) },
            placeholder = { Text("Odpowiedź ${i + 1}") }, singleLine = true, modifier = Modifier.weight(1f).padding(vertical = 3.dp)
          )
          if (options.size > 2) TextButton(onClick = {
            options.removeAt(i)
            if (correct >= options.size) correct = options.size - 1
          }) { Text("✕", color = MaterialTheme.colors.error) }
        }
      }
      if (options.size < 8) TextButton(onClick = { options.add("") }) { Text("＋ Dodaj odpowiedź") }
      if (quiz) {
        OutlinedTextField(
          value = explanation, onValueChange = { explanation = it.take(300) },
          label = { Text("Wyjaśnienie (opcjonalnie)") }, maxLines = 4, modifier = Modifier.fillMaxWidth()
        )
      }
      Spacer(Modifier.height(16.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = close) { Text("Anuluj") }
        Spacer(Modifier.weight(1f))
        Button(enabled = valid && !sending, onClick = {
          sending = true
          val nonEmpty = options.mapIndexedNotNull { i, o -> if (o.isNotBlank()) i to o.trim() else null }
          val p = NovaPollData(
            question.trim(), nonEmpty.map { it.second },
            correct = if (quiz) nonEmpty.indexOfFirst { it.first == correct }.takeIf { it >= 0 } else null,
            explanation = if (quiz) explanation.trim() else ""
          )
          withBGApi {
            val cm = ComposedMessage(null, null, MsgContent.MCText(NovaPoll.messageText(p)), emptyMap())
            val res = ChatModel.controller.apiSendMessages(rhId, ChatType.Group, g.groupId, null, composedMessages = listOf(cm))
            withContext(Dispatchers.Main) {
              sending = false
              res?.forEach { ChatModel.chatsContext.addChatItem(rhId, it.chatInfo, it.chatItem) }
              if (res != null) close()
            }
          }
        }) { Text(if (sending) "Wysyłam…" else "Wyślij ankietę") }
      }
      Spacer(Modifier.height(24.dp))
    }
  }
}

/** „Zapisz” – kopia wiadomości do prywatnych notatek (jak „Ulubione” w Telegramie). */
object NovaSave {
  fun save(rhId: Long?, cInfo: ChatInfo, item: ChatItem) {
    val notes = ChatModel.chatsContext.chats.value.firstOrNull { it.chatInfo is ChatInfo.Local }?.chatInfo
    if (notes == null) {
      AlertManager.shared.showAlertMsg("Brak notatek", "Otwórz najpierw „Notatki prywatne” na liście czatów, potem spróbuj ponownie.")
      return
    }
    withBGApi {
      val res = ChatModel.controller.apiForwardChatItems(
        rh = rhId, toChatType = ChatType.Local, toChatId = notes.apiId, toScope = null,
        fromChatType = cInfo.chatType, fromChatId = cInfo.apiId, fromScope = cInfo.groupChatScope(),
        itemIds = listOf(item.id), ttl = null
      )
      withContext(Dispatchers.Main) {
        if (res != null) showToast("Zapisano w notatkach prywatnych")
      }
    }
  }
}
