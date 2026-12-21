package chat.simplex.common.views.chat

// Nova Chat: po nagraniu głosówki – rozpoznany tekst (tylko na telefonie, offline) i wybór:
// wyślij tekst / wyślij głosówkę / anuluj.
// Plik kopiowany do kodu aplikacji przez nova/apply.py.

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.views.helpers.*
import chat.simplex.common.platform.ColumnWithScrollBar
import chat.simplex.common.platform.settings
import chat.simplex.common.platform.showToast

object NovaSpeech {
  /**
   * Ustawiane przez aplikację Android, gdy telefon ma rozpoznawanie mowy offline.
   * (ścieżka pliku głosówki, wynik na głównym wątku: tekst albo null przy błędzie)
   */
  var transcriber: ((String, (String?) -> Unit) -> Unit)? = null

  /** Powód ostatniego niepowodzenia (ustawiany przez aplikację Android). */
  var lastError: String? = null

  fun offer(filePath: String, sendText: (String) -> Unit, sendVoice: () -> Unit) {
    val t = transcriber ?: return
    ModalManager.end.showModalCloseable { close -> NovaDictateView(filePath, t, sendText, sendVoice, close) }
  }
}

@Composable
fun NovaDictateView(
  filePath: String,
  transcriber: (String, (String?) -> Unit) -> Unit,
  sendText: (String) -> Unit,
  sendVoice: () -> Unit,
  close: () -> Unit
) {
  var text by remember { mutableStateOf("") }
  // 0 – rozpoznaję, 1 – gotowe, 2 – nie udało się
  var state by remember { mutableStateOf(0) }
  var reason by remember { mutableStateOf<String?>(null) }
  LaunchedEffect(filePath) {
    NovaSpeech.lastError = null
    transcriber(filePath) { res ->
      reason = NovaSpeech.lastError
      if (res.isNullOrBlank()) {
        state = 2
      } else {
        text = res.trim()
        state = 1
      }
    }
  }
  ColumnWithScrollBar {
   AppBarTitle("Głosówka na tekst")
   Column(Modifier.padding(horizontal = 16.dp)) {
    Text(
      "Rozpoznawanie działa tylko na tym telefonie – nagranie nie jest nigdzie wysyłane.",
      color = MaterialTheme.colors.secondary, fontSize = 14.sp
    )
    Spacer(Modifier.height(16.dp))
    when (state) {
      0 -> Row {
        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text("Rozpoznaję mowę…")
      }
      2 -> Column {
        Text(
          "Nie udało się rozpoznać mowy. Możesz wysłać głosówkę albo wpisać tekst ręcznie poniżej.",
          color = MaterialTheme.colors.error
        )
        val r = reason
        if (r != null) {
          Spacer(Modifier.height(6.dp))
          Text(r, color = MaterialTheme.colors.secondary, fontSize = 14.sp)
        }
      }
      else -> {}
    }
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
      value = text,
      onValueChange = { text = it },
      label = { Text("Tekst (możesz poprawić)") },
      modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp)
    )
    Spacer(Modifier.height(20.dp))
    Button(
      enabled = text.isNotBlank(),
      onClick = { sendText(text.trim()); close() },
      modifier = Modifier.fillMaxWidth()
    ) { Text("Wyślij tekst") }
    Spacer(Modifier.height(8.dp))
    OutlinedButton(
      onClick = { sendVoice(); close() },
      modifier = Modifier.fillMaxWidth()
    ) { Text("Wyślij głosówkę") }
    Spacer(Modifier.height(8.dp))
    TextButton(onClick = close, modifier = Modifier.fillMaxWidth()) { Text("Anuluj") }
    Spacer(Modifier.height(24.dp))
   }
  }
}
