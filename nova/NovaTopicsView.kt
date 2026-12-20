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
  if (cfg == null && !canManage) return
  val selectedId = NovaTopics.selected[g.groupId]
  Row(
    Modifier
      .fillMaxWidth()
      .background(MaterialTheme.colors.background)
      .horizontalScroll(rememberScrollState())
      .padding(horizontal = 8.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    if (cfg != null) {
      NovaChip("Wszystkie", selectedId == null) { NovaTopics.selected.remove(g.groupId) }
      cfg.topics.forEach { t ->
        val lock = if (t.writeRole > GroupMemberRole.Member) " 🔒" else ""
        NovaChip("# " + t.name + lock, selectedId == t.id) { NovaTopics.selected[g.groupId] = t.id }
      }
    }
    if (canManage) {
      NovaChip(if (cfg == null) "＋ Tematy" else "⚙", false) {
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
  val topics = remember { mutableStateListOf<NovaTopic>().apply { addAll(NovaTopics.config(groupInfo)?.topics ?: emptyList()) } }
  var newName by remember { mutableStateOf("") }
  var saving by remember { mutableStateOf(false) }

  fun save() {
    if (saving) return
    saving = true
    val cfg = NovaTopicsConfig(topics = topics.toList())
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
    Text("Tematy grupy", fontSize = 24.sp, fontWeight = FontWeight.Bold)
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

    Spacer(Modifier.height(24.dp))
    Row {
      Button(enabled = !saving, onClick = { save() }) { Text(if (saving) "Zapisuję…" else "Zapisz") }
      Spacer(Modifier.width(12.dp))
      TextButton(onClick = close) { Text("Anuluj") }
    }
  }
}
