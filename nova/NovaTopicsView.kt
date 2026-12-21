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

/** Pasek tematów nad polem pisania. Pokazuje się tylko w grupach z tematami (albo właścicielowi – przycisk dodania). */
@Composable
fun NovaTopicsBar(chatInfo: ChatInfo?, rhId: Long?) {
  val group = chatInfo as? ChatInfo.Group ?: return
  if (group.groupChatScope != null) return
  val g = group.groupInfo
  val cfg = NovaTopics.config(g)
  val canManage = NovaTopics.canManage(g)
  val hasTopics = cfg != null && cfg.topics.isNotEmpty()
  if (!hasTopics && !canManage) return
  val selectedId = NovaTopics.selected[g.groupId]
  Row(
    Modifier
      .fillMaxWidth()
      .background(MaterialTheme.colors.background)
      .horizontalScroll(rememberScrollState())
      .padding(horizontal = 8.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    if (cfg != null && hasTopics) {
      NovaChip("Wszystkie", selectedId == null) { NovaTopics.selected.remove(g.groupId) }
      cfg.topics.forEach { t ->
        val lock = if (t.writeRole > GroupMemberRole.Member) " 🔒" else ""
        val mutedMark = if (NovaTopics.isMuted(g.groupId, t.id)) " 🔕" else ""
        val unread = NovaTopics.unreadCount(t.id)
        val unreadMark = if (unread > 0) " ($unread)" else ""
        NovaChip("# " + t.name + lock + mutedMark + unreadMark, selectedId == t.id) { NovaTopics.selected[g.groupId] = t.id }
      }
      val current = cfg.topics.firstOrNull { it.id == selectedId }
      if (current != null) {
        val isMuted = NovaTopics.isMuted(g.groupId, current.id)
        NovaChip(if (isMuted) "🔔 Włącz powiadomienia" else "🔕 Wycisz temat", false) {
          NovaTopics.toggleMuted(g.groupId, current.id)
        }
      }
    }
    if (canManage) {
      NovaChip(if (!hasTopics) "＋ Tematy / ustawienia" else "⚙", false) {
        ModalManager.end.showModalCloseable { close -> NovaTopicsManagerView(rhId, g, close) }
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

/** Ekran zarządzania tematami (tylko właściciel grupy – tylko on może zmieniać profil grupy). */
@Composable
fun NovaTopicsManagerView(rhId: Long?, groupInfo: GroupInfo, close: () -> Unit) {
  val initial = NovaTopics.config(groupInfo)
  val topics = remember { mutableStateListOf<NovaTopic>().apply { addAll(initial?.topics ?: emptyList()) } }
  var screenshots by remember { mutableStateOf(initial?.screenshots ?: "none") }
  val allowed = remember { mutableStateListOf<String>().apply { addAll(initial?.allowedScreenshots ?: emptyList()) } }
  var members by remember { mutableStateOf<List<GroupMember>?>(null) }
  LaunchedEffect(screenshots) {
    if (screenshots == "some" && members == null) {
      val list = ChatModel.controller.apiListMembers(rhId, groupInfo.groupId)
      members = list.filter { it.memberId != groupInfo.membership.memberId && it.memberActive }
    }
  }
  var newName by remember { mutableStateOf("") }
  var saving by remember { mutableStateOf(false) }

  fun save() {
    if (saving) return
    saving = true
    val cfg = NovaTopicsConfig(
      topics = topics.toList(),
      screenshots = screenshots,
      allowedScreenshots = if (screenshots == "some") allowed.toList() else emptyList()
    )
    val visible = NovaTopics.visibleDescription(groupInfo.groupProfile.description)
    val profile = groupInfo.groupProfile.copy(description = NovaTopics.withConfig(visible, cfg))
    withBGApi {
      val res = ChatModel.controller.apiUpdateGroup(rhId, groupInfo.groupId, profile, groupInfo.useRelays)
      withContext(Dispatchers.Main) {
        saving = false
        if (res != null) {
          ChatModel.chatsContext.updateGroup(rhId, res)
          val sel = NovaTopics.selected[groupInfo.groupId]
          if (sel != null && topics.none { it.id == sel }) NovaTopics.selected.remove(groupInfo.groupId)
          close()
        }
      }
    }
  }

  Column(
    Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState())
      .padding(16.dp)
  ) {
    Text("Tematy i ustawienia grupy", fontSize = 24.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(4.dp))
    Text(
      "Kliknij uprawnienie, żeby zmienić, kto może pisać w temacie. Wiadomości bez tematu trafiają do „Wszystkie”.",
      color = MaterialTheme.colors.secondary, fontSize = 14.sp
    )
    Spacer(Modifier.height(16.dp))

    topics.forEachIndexed { index, t ->
      Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text("# " + t.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
          Text(
            "Pisać mogą: " + roleLabel(t.writeRole),
            color = MaterialTheme.colors.primary, fontSize = 14.sp,
            modifier = Modifier.clickable {
              val next = writeRoles[(writeRoles.indexOf(t.writeRole).coerceAtLeast(0) + 1) % writeRoles.size]
              topics[index] = t.copy(writeRole = next)
            }.padding(vertical = 4.dp)
          )
        }
        if (index > 0) {
          TextButton(onClick = { val x = topics.removeAt(index); topics.add(index - 1, x) }) { Text("▲") }
        }
        TextButton(onClick = { topics.removeAt(index) }) { Text("Usuń", color = MaterialTheme.colors.error) }
      }
      Divider()
    }

    Spacer(Modifier.height(16.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
      OutlinedTextField(
        value = newName,
        onValueChange = { newName = it.take(32) },
        label = { Text("Nowy temat") },
        singleLine = true,
        modifier = Modifier.weight(1f)
      )
      Spacer(Modifier.width(8.dp))
      Button(
        enabled = newName.isNotBlank() && topics.size < 20,
        onClick = {
          topics.add(NovaTopic(id = NovaTopics.newTopicId(), name = newName.trim()))
          newName = ""
        }
      ) { Text("Dodaj") }
    }

    Spacer(Modifier.height(28.dp))
    Text("Zrzuty ekranu w tej grupie", fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(4.dp))
    Text(
      "Ty jako właściciel zawsze możesz. Na zrzutach i tak widać znak wodny z nazwą osoby.",
      color = MaterialTheme.colors.secondary, fontSize = 14.sp
    )
    Spacer(Modifier.height(8.dp))
    Row(Modifier.horizontalScroll(rememberScrollState())) {
      NovaChip("Nikt", screenshots == "none") { screenshots = "none" }
      NovaChip("Wszyscy", screenshots == "all") { screenshots = "all" }
      NovaChip("Wybrani", screenshots == "some") { screenshots = "some" }
    }
    if (screenshots == "some") {
      Spacer(Modifier.height(8.dp))
      val list = members
      if (list == null) {
        Text("Wczytuję członków…", color = MaterialTheme.colors.secondary)
      } else if (list.isEmpty()) {
        Text("Brak innych członków w grupie.", color = MaterialTheme.colors.secondary)
      } else {
        list.forEach { m ->
          val checked = allowed.contains(m.memberId)
          Row(
            Modifier.fillMaxWidth().clickable { if (checked) allowed.remove(m.memberId) else allowed.add(m.memberId) }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Checkbox(checked = checked, onCheckedChange = { c -> if (c) allowed.add(m.memberId) else allowed.remove(m.memberId) })
            Text(m.displayName, fontSize = 16.sp)
          }
        }
      }
    }

    Spacer(Modifier.height(24.dp))
    Row {
      Button(enabled = !saving, onClick = { save() }) { Text(if (saving) "Zapisuję…" else "Zapisz") }
      Spacer(Modifier.width(12.dp))
      TextButton(onClick = close) { Text("Anuluj") }
    }
  }
}

/** Mała etykieta „# temat” nad wiadomością w widoku „Wszystkie”. */
@Composable
fun NovaTopicLabel(chatInfo: ChatInfo?, item: ChatItem) {
  val name = NovaTopics.labelFor(chatInfo, item) ?: return
  val sent = item.chatDir.sent
  Text(
    "# $name",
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
