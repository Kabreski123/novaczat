package chat.simplex.common.model

// Nova Chat: tematy w grupach (jak w Telegramie).
// - konfiguracja tematów jest zapisana w opisie grupy (profil grupy synchronizuje się do wszystkich członków)
//   jako ukryty blok ⟦nova-cfg:HEX(JSON)⟧,
// - każda wiadomość wysłana w temacie dostaje na początku tekstu ukryty znacznik ⟦nt:ID⟧,
// - aplikacja usuwa znaczniki z wyświetlanego tekstu, pokazuje zakładki tematów, filtruje wiadomości
//   i pilnuje, kto może pisać w danym temacie.
// Plik kopiowany do kodu aplikacji przez nova/apply.py.

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json

@Serializable
data class NovaTopic(
  @SerialName("i") val id: String,
  @SerialName("n") val name: String,
  @SerialName("w") val writeRole: GroupMemberRole = GroupMemberRole.Member,
  /** Emoji tematu (puste = „#”). */
  @SerialName("e") val emoji: String = "",
  /** Przypięta wiadomość tematu (pusta = brak). */
  @SerialName("p") val pinned: String = "",
  /** Temat zamknięty: piszą tylko admini i właściciel (historia zostaje widoczna). */
  @SerialName("c") val closed: Boolean = false
) {
  val effectiveWriteRole: GroupMemberRole get() =
    if (closed && writeRole < GroupMemberRole.Admin) GroupMemberRole.Admin else writeRole
  /** Indeks koloru ikony z literą: "c:N" albo domyślny wyliczony z id (jak w Telegramie). */
  val colorIndex: Int? get() = when {
    emoji.startsWith("c:") -> emoji.removePrefix("c:").toIntOrNull()?.mod(NOVA_TOPIC_DOTS.size)
    emoji.isBlank() -> (id.hashCode() and 0x7fffffff) % NOVA_TOPIC_DOTS.size
    else -> null
  }
  val badge: String get() = colorIndex?.let { NOVA_TOPIC_DOTS[it] } ?: emoji
  val title: String get() = "$badge $name"
}

/** Kolorowe kropki odpowiadające kolorom ikon z literą (do zakładek i etykiet). */
val NOVA_TOPIC_DOTS = listOf("🔵", "🟡", "🟣", "🟢", "🩷", "🔴", "🟠")

@Serializable
data class NovaTopicsConfig(
  @SerialName("v") val version: Int = 1,
  @SerialName("t") val topics: List<NovaTopic> = emptyList(),
  /** Zrzuty ekranu w grupie: "none" – nikt, "all" – wszyscy, "some" – wybrani (właściciel zawsze może). */
  @SerialName("s") val screenshots: String = "none",
  /** memberId osób, które mogą robić zrzuty, gdy screenshots == "some". */
  @SerialName("a") val allowedScreenshots: List<String> = emptyList(),
  /** Przypięta wiadomość w widoku „Wszystkie”. */
  @SerialName("gp") val groupPinned: String = "",
  /** Tryb kanału: piszą tylko admini i właściciel, reszta czyta i reaguje. */
  @SerialName("ch") val channel: Boolean = false,
  /** Kto może tworzyć ankiety. */
  @SerialName("pr") val pollRole: GroupMemberRole = GroupMemberRole.Member
) {
  val isEmpty: Boolean get() = topics.isEmpty() && screenshots == "none" && groupPinned.isBlank() &&
    !channel && pollRole == GroupMemberRole.Member
}

/** Most między wspólnym kodem a Androidem: czy w otwartym czacie wolno robić zrzuty ekranu. */
object NovaScreen {
  var onChange: ((Boolean) -> Unit)? = null
  private var current = false
  fun set(allowed: Boolean) {
    if (allowed == current) return
    current = allowed
    onChange?.invoke(allowed)
  }
}

object NovaTopics {
  private val topicRe = Regex("^⟦nt:([a-z0-9]{1,32})⟧ ?")
  val pollRe = Regex("\\s*⟦np:([0-9A-Za-z_\\-]*)⟧")
  private val cfgRe = Regex("\\s*⟦nova-cfg(2?):([0-9A-Za-z_\\-]*)⟧")
  private val cfgJson = Json { ignoreUnknownKeys = true; encodeDefaults = false }

  /** groupId -> wybrany temat (brak wpisu = „Wszystkie”). */
  val selected = mutableStateMapOf<Long, String>()

  /** Grupa, dla której lista tematów została już pokazana po wejściu. */
  var autoShown: Long? = null

  // --- wyciszone tematy (zapamiętane na urządzeniu) ---
  private const val MUTED_KEY = "nova_muted_topics"
  private var mutedLoaded = false
  val muted = mutableStateListOf<String>()

  private fun mutedKey(groupId: Long, topicId: String) = "$groupId:$topicId"

  private fun loadMuted() {
    if (mutedLoaded) return
    mutedLoaded = true
    val s = try { chat.simplex.common.platform.settings.getStringOrNull(MUTED_KEY) } catch (e: Exception) { null }
    if (!s.isNullOrEmpty()) muted.addAll(s.split(",").filter { it.isNotBlank() })
  }

  fun isMuted(groupId: Long, topicId: String): Boolean {
    loadMuted()
    return muted.contains(mutedKey(groupId, topicId))
  }

  fun toggleMuted(groupId: Long, topicId: String) {
    loadMuted()
    val k = mutedKey(groupId, topicId)
    if (muted.contains(k)) muted.remove(k) else muted.add(k)
    try { chat.simplex.common.platform.settings.putString(MUTED_KEY, muted.joinToString(",")) } catch (e: Exception) { }
  }

  /** Czy nie pokazywać powiadomienia o tej wiadomości (temat wyciszony). */
  fun isMutedItem(cInfo: ChatInfo, item: ChatItem): Boolean {
    val g = (cInfo as? ChatInfo.Group)?.groupInfo ?: return false
    if (item.meta.userMention) return false // wzmianka @ty zawsze powiadamia
    val t = topicIdOf(item) ?: return false
    return isMuted(g.groupId, t)
  }

  /** Liczba nieprzeczytanych (wśród wczytanych wiadomości) w danym temacie. */
  fun unreadCount(topicId: String): Int =
    ChatModel.chatsContext.chatItems.value.count { it.isRcvNew && topicIdOf(it) == topicId }

  /** Ostatnia wczytana wiadomość tematu (null = dowolny temat). */
  fun lastItem(topicId: String?): ChatItem? =
    ChatModel.chatsContext.chatItems.value.lastOrNull {
      it.content.msgContent != null && it.meta.itemDeleted == null &&
        stripText(it.meta.itemText).isNotBlank() &&
        (topicId == null || topicIdOf(it) == topicId)
    }

  fun unreadAll(g: GroupInfo): Int =
    ChatModel.chatsContext.getChat(g.id)?.chatStats?.unreadCount
      ?: ChatModel.chatsContext.chatItems.value.count { it.isRcvNew }

  /** Statystyki tematów z całej bazy na telefonie: topicId -> (nieprzeczytane, ostatnia wiadomość). */
  val stats = mutableStateMapOf<String, Pair<Int, ChatItem?>>()
  /** topicId -> liczba nieprzeczytanych wzmianek @ty */
  val mentionStats = mutableStateMapOf<String, Int>()

  /** Wczytuje liczniki i ostatnie wiadomości tematów z bazy (wyszukiwanie po ukrytym znaczniku tematu). */
  suspend fun loadStats(rhId: Long?, g: GroupInfo) {
    val cfg = config(g) ?: return
    for (t in cfg.topics) {
      val res = try {
        ChatModel.controller.apiGetChat(rhId, ChatType.Group, g.groupId, null, null, ChatPagination.Last(500), search = "⟦nt:${t.id}⟧")
      } catch (e: Exception) { null }
      val items = res?.first?.chatItems ?: continue
      val mine = items.filter { topicIdOf(it) == t.id }
      val last = mine.lastOrNull { it.content.msgContent != null && it.meta.itemDeleted == null }
      stats[t.id] = mine.count { it.isRcvNew } to last
      mentionStats[t.id] = mine.count { it.isRcvNew && it.meta.userMention }
    }
  }

  /** Krótki podgląd wiadomości do listy tematów: „Imię: tekst”. */
  fun preview(item: ChatItem?): String {
    if (item == null) return "Brak wiadomości"
    val text = stripText(item.text).replace('\n', ' ').trim()
    val who = when (val d = item.chatDir) {
      is CIDirection.GroupRcv -> d.groupMember.displayName
      is CIDirection.GroupSnd -> "Ty"
      else -> null
    }
    return if (who != null) "$who: $text" else text
  }

  /** Nazwa tematu wiadomości – do etykiety w widoku „Wszystkie”. */
  fun labelFor(chatInfo: ChatInfo?, item: ChatItem): String? {
    val g = groupOf(chatInfo) ?: return null
    if (selected[g.groupId] != null) return null
    if (item.content.msgContent == null) return null
    val id = topicIdOf(item) ?: return null
    return config(g)?.topics?.firstOrNull { it.id == id }?.title
  }

  /** Usuwa ukryte znaczniki z tekstu do wyświetlenia. */
  fun stripText(text: String): String {
    if (text.indexOf('⟦') < 0) return text
    return pollRe.replace(cfgRe.replace(topicRe.replace(text, ""), ""), "")
  }

  fun topicIdOf(rawText: String): String? = topicRe.find(rawText)?.groupValues?.get(1)

  fun topicIdOf(item: ChatItem): String? = topicIdOf(item.meta.itemText)

  private fun hexEncode(s: String): String =
    s.encodeToByteArray().joinToString("") { b -> (b.toInt() and 0xff).toString(16).padStart(2, '0') }

  private fun hexDecode(h: String): String =
    h.chunked(2).map { it.toInt(16).toByte() }.toByteArray().decodeToString()

  @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
  private fun b64Encode(s: String): String =
    kotlin.io.encoding.Base64.UrlSafe.encode(s.encodeToByteArray()).trimEnd('=')

  @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
  private fun b64Decode(s: String): String {
    val pad = (4 - s.length % 4) % 4
    return kotlin.io.encoding.Base64.UrlSafe.decode(s + "=".repeat(pad)).decodeToString()
  }

  fun config(g: GroupInfo): NovaTopicsConfig? {
    val d = g.groupProfile.description ?: return null
    val m = cfgRe.find(d) ?: return null
    val v2 = m.groupValues[1] == "2"
    val data = m.groupValues[2]
    val cfg = try {
      cfgJson.decodeFromString(NovaTopicsConfig.serializer(), if (v2) b64Decode(data) else hexDecode(data))
    } catch (e: Exception) {
      null
    }
    return cfg?.takeIf { !it.isEmpty }
  }

  /** Długość zakodowanej konfiguracji – żeby nie przekroczyć limitu wiadomości. */
  fun encodedSize(cfg: NovaTopicsConfig): Int =
    b64Encode(cfgJson.encodeToString(NovaTopicsConfig.serializer(), cfg)).length

  const val MAX_ENCODED = 9000

  /** Przypięta wiadomość dla aktualnego widoku (temat albo „Wszystkie”). */
  fun pinnedFor(g: GroupInfo): String? {
    val cfg = config(g) ?: return null
    val sel = selected[g.groupId]
    val p = if (sel == null) cfg.groupPinned else cfg.topics.firstOrNull { it.id == sel }?.pinned ?: ""
    return p.trim().ifEmpty { null }
  }

  /** Opis grupy bez ukrytego bloku konfiguracji (to, co widzi i edytuje człowiek). */
  fun visibleDescription(d: String?): String? {
    if (d == null) return null
    val v = cfgRe.replace(d, "").trimEnd()
    return if (v.isEmpty()) null else v
  }

  /** Składa opis grupy: widoczny tekst + ukryty blok konfiguracji tematów. */
  fun withConfig(visible: String?, cfg: NovaTopicsConfig?): String? {
    val base = visible?.trimEnd() ?: ""
    if (cfg == null || cfg.isEmpty) return if (base.isEmpty()) null else base
    val block = "⟦nova-cfg2:" + b64Encode(cfgJson.encodeToString(NovaTopicsConfig.serializer(), cfg)) + "⟧"
    return if (base.isEmpty()) block else base + "\n\n" + block
  }

  fun newTopicId(): String {
    val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
    return (1..8).map { chars[kotlin.random.Random.nextInt(chars.length)] }.joinToString("")
  }

  private fun groupOf(chatInfo: ChatInfo?): GroupInfo? {
    val g = chatInfo as? ChatInfo.Group ?: return null
    if (g.groupChatScope != null) return null
    return g.groupInfo
  }

  fun currentTopic(g: GroupInfo): NovaTopic? {
    val id = selected[g.groupId] ?: return null
    return config(g)?.topics?.firstOrNull { it.id == id }
  }

  fun canManage(g: GroupInfo): Boolean = g.isOwner

  /** Czy w tym czacie wolno robić zrzuty ekranu (tylko grupy z ustawieniem właściciela; właściciel zawsze). */
  fun canScreenshot(chatInfo: ChatInfo?): Boolean {
    val g = (chatInfo as? ChatInfo.Group)?.groupInfo ?: return false
    if (g.isOwner) return true
    val cfg = config(g) ?: return false
    return when (cfg.screenshots) {
      "all" -> true
      "some" -> cfg.allowedScreenshots.contains(g.membership.memberId)
      else -> false
    }
  }

  /** Czy bieżący użytkownik może pisać w wybranym temacie. */
  fun isChannel(chatInfo: ChatInfo?): Boolean {
    val g = groupOf(chatInfo) ?: return false
    return config(g)?.channel == true
  }

  fun canCreatePoll(chatInfo: ChatInfo?): Boolean {
    val g = groupOf(chatInfo) ?: return false
    if (!canWrite(chatInfo)) return false
    return g.membership.memberRole >= (config(g)?.pollRole ?: GroupMemberRole.Member)
  }

  fun canWrite(chatInfo: ChatInfo?): Boolean {
    val g = groupOf(chatInfo) ?: return true
    if (config(g)?.channel == true && g.membership.memberRole < GroupMemberRole.Admin) return false
    val t = currentTopic(g) ?: return true
    return g.membership.memberRole >= t.effectiveWriteRole
  }

  /** Czy wybrany temat jest zamknięty. */
  fun isClosedCurrent(chatInfo: ChatInfo?): Boolean {
    val g = groupOf(chatInfo) ?: return false
    return currentTopic(g)?.closed == true
  }

  fun writeRoleOfCurrent(chatInfo: ChatInfo?): GroupMemberRole? {
    val g = groupOf(chatInfo) ?: return null
    return currentTopic(g)?.effectiveWriteRole
  }

  /** Czy ukryć element czatu: inny temat niż wybrany albo wiadomość od kogoś bez prawa pisania w tym temacie. */
  fun hiddenByTopic(chatInfo: ChatInfo?, item: ChatItem): Boolean {
    val g = groupOf(chatInfo) ?: return false
    val isMsg = item.content.msgContent != null
    val raw = item.meta.itemText
    if (isMsg && raw.contains("⟦nova-cfg") && stripText(raw).isBlank() && item.file == null) return true
    val cfg = config(g)
    val itemTopicId = if (isMsg) topicIdOf(raw) else null
    if (cfg != null && itemTopicId != null) {
      val topic = cfg.topics.firstOrNull { it.id == itemTopicId }
      val sender = (item.chatDir as? CIDirection.GroupRcv)?.groupMember
      if (topic != null && sender != null && sender.memberRole < topic.writeRole) return true
    }
    val sel = selected[g.groupId] ?: return false
    if (cfg == null || cfg.topics.none { it.id == sel }) return false
    if (!isMsg) return true
    return itemTopicId != sel
  }

  private fun withTopic(mc: MsgContent, topicId: String): MsgContent {
    val text = "⟦nt:$topicId⟧ " + mc.text
    return when (mc) {
      is MsgContent.MCText -> MsgContent.MCText(text)
      is MsgContent.MCLink -> MsgContent.MCLink(text, mc.preview)
      is MsgContent.MCImage -> MsgContent.MCImage(text, mc.image)
      is MsgContent.MCVideo -> MsgContent.MCVideo(text, mc.image, mc.duration)
      is MsgContent.MCVoice -> MsgContent.MCVoice(text, mc.duration)
      is MsgContent.MCFile -> MsgContent.MCFile(text)
      else -> mc
    }
  }

  private fun groupById(id: Long): GroupInfo? =
    (ChatModel.getGroupChat(id)?.chatInfo as? ChatInfo.Group)?.groupInfo

  /** Dodaje znacznik wybranego tematu do wysyłanych wiadomości. */
  fun tagOutgoing(type: ChatType, id: Long, scope: GroupChatScope?, msgs: List<ComposedMessage>): List<ComposedMessage> {
    if (type != ChatType.Group || scope != null) return msgs
    val g = groupById(id) ?: return msgs
    val current = currentTopic(g)?.id
    return msgs.map { m ->
      // odpowiedź na wiadomość z tematu zostaje w tym temacie (także z widoku „Wszystkie”)
      val topicId = current ?: m.quotedItemId?.let { q ->
        ChatModel.chatsContext.chatItems.value.firstOrNull { it.id == q }?.let { topicIdOf(it) }
      }
      if (topicId == null) m else ComposedMessage(m.fileSource, m.quotedItemId, withTopic(m.msgContent, topicId), m.mentions)
    }
  }

  /** Przy edycji wiadomości zachowuje jej temat. */
  fun tagUpdated(type: ChatType, scope: GroupChatScope?, itemId: Long, um: UpdatedMessage): UpdatedMessage {
    if (type != ChatType.Group || scope != null) return um
    val item = ChatModel.chatsContext.chatItems.value.firstOrNull { it.id == itemId } ?: return um
    val topicId = topicIdOf(item) ?: return um
    return UpdatedMessage(withTopic(um.msgContent, topicId), um.mentions)
  }
}

/** Serializator FormattedText, który usuwa ukryte znaczniki Nova z wyświetlanych fragmentów tekstu. */
object NovaFormattedTextSerializer : KSerializer<FormattedText> {
  @Serializable
  private class Surrogate(val text: String, val format: Format? = null)

  override val descriptor: SerialDescriptor = Surrogate.serializer().descriptor

  override fun serialize(encoder: Encoder, value: FormattedText) {
    encoder.encodeSerializableValue(Surrogate.serializer(), Surrogate(value.text, value.format))
  }

  override fun deserialize(decoder: Decoder): FormattedText {
    val s = decoder.decodeSerializableValue(Surrogate.serializer())
    return FormattedText(NovaTopics.stripText(s.text), s.format)
  }
}
