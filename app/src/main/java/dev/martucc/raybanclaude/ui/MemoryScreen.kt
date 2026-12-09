package dev.martucc.raybanclaude.ui

import dev.martucc.raybanclaude.R
import androidx.compose.ui.res.stringResource
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import dev.martucc.raybanclaude.Profile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Colore per categoria, per riconoscerle a colpo d'occhio. */
private fun catColor(id: String): Color =
    when (id) {
      "chi" -> Palette.Clay
      "lavoro" -> Color(0xFF8FB3E8)
      "persone" -> Color(0xFFE79BB4)
      "gusti" -> Palette.Amber
      "abitudini" -> Color(0xFFA7C59A)
      "luoghi" -> Color(0xFF7FCBC4)
      "salute" -> Palette.Good
      "obiettivi" -> Color(0xFFC6A6E8)
      "preferenze" -> Color(0xFFE8D58F)
      else -> Palette.TextDim
    }

/**
 * La scheda "Memoria": chi e' Claude per te, tutto quello che sa di lui (da sfogliare,
 * correggere, fissare o cancellare), il diario delle conversazioni e l'import da un'altra AI.
 */
@Composable
fun MemoryScreen(profile: Profile.Snapshot, padding: PaddingValues) {
  var query by rememberSaveable { mutableStateOf("") }
  var filter by rememberSaveable { mutableStateOf<String?>(null) }
  var editing by remember { mutableStateOf<Profile.Fact?>(null) }
  var adding by remember { mutableStateOf(false) }
  var confirmWipe by remember { mutableStateOf(false) }

  val words = query.lowercase().split(' ').filter { it.isNotBlank() }
  val facts =
      profile.facts
          .filter { filter == null || it.category == filter }
          .filter { f -> words.all { f.text.lowercase().contains(it) } }
          .sortedWith(compareByDescending<Profile.Fact> { it.pinned }.thenByDescending { it.time })

  LazyColumn(
      Modifier.fillMaxSize(),
      contentPadding =
          PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 24.dp, bottom = padding.calculateBottomPadding() + 32.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item { Header(profile) }
    item { IdentityCard(profile) }
    item { ImportCard() }
    item {
      Spacer(Modifier.height(8.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        SectionLabel(stringResource(R.string.mem_what_i_know), Modifier.weight(1f))
        TextButton(onClick = { adding = true }) {
          Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
          Spacer(Modifier.width(4.dp))
          Text(stringResource(R.string.action_add))
        }
      }
      SearchField(query) { query = it }
      Spacer(Modifier.height(10.dp))
      CategoryChips(profile, filter) { filter = it }
    }
    if (facts.isEmpty()) {
      item {
        Text(
            if (profile.facts.isEmpty())
                stringResource(R.string.mem_empty)
            else stringResource(R.string.mem_no_match),
            Modifier.padding(vertical = 16.dp, horizontal = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.TextDim,
        )
      }
    }
    items(facts, key = { it.id }) { f -> FactRow(f, onEdit = { editing = f }) }

    if (profile.diary.isNotEmpty()) {
      item {
        Spacer(Modifier.height(12.dp))
        SectionLabel(stringResource(R.string.mem_diary))
      }
      item { Diary(profile.diary) }
    }
    if (profile.identity.size > 1) {
      item {
        Spacer(Modifier.height(12.dp))
        IdentityHistory(profile.identity)
      }
    }
    item {
      Spacer(Modifier.height(16.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val ctx = LocalContext.current
        OutlinedButton(onClick = {
          dev.martucc.raybanclaude.Assistant.exportMemory()
          Toast.makeText(ctx, ctx.getString(R.string.mem_exported), Toast.LENGTH_LONG).show()
        }) { Text(stringResource(R.string.action_export)) }
        TextButton(onClick = { confirmWipe = true }) { Text(stringResource(R.string.mem_forget_all), color = Palette.Bad) }
      }
    }
  }

  editing?.let { f ->
    FactDialog(
        title = stringResource(R.string.mem_edit),
        initialText = f.text,
        initialCategory = f.category,
        onDismiss = { editing = null },
        onDelete = {
          dev.martucc.raybanclaude.Assistant.profile.deleteFact(f.id)
          editing = null
        },
    ) { text, cat ->
      dev.martucc.raybanclaude.Assistant.profile.editFact(f.id, text, cat)
      editing = null
    }
  }
  if (adding) {
    FactDialog(stringResource(R.string.mem_new), "", filter ?: "chi", onDismiss = { adding = false }) { text, cat ->
      dev.martucc.raybanclaude.Assistant.profile.addFact(cat, text, "scritto da te")
      adding = false
    }
  }
  if (confirmWipe) {
    AlertDialog(
        onDismissRequest = { confirmWipe = false },
        title = { Text(stringResource(R.string.mem_forget_q)) },
        text = { Text(stringResource(R.string.mem_forget_body)) },
        confirmButton = {
          TextButton(onClick = {
            dev.martucc.raybanclaude.Assistant.profile.forgetEverything()
            confirmWipe = false
          }) { Text(stringResource(R.string.mem_forget_yes), color = Palette.Bad) }
        },
        dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text(stringResource(R.string.action_no)) } },
        containerColor = Palette.SurfaceHigh,
    )
  }
}

@Composable
private fun Header(p: Profile.Snapshot) {
  val days = ((System.currentTimeMillis() - p.firstMet) / 86_400_000L).coerceAtLeast(0) + 1
  Column {
    Text(stringResource(R.string.tab_memory), style = MaterialTheme.typography.displaySmall)
    Spacer(Modifier.height(14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      Stat("$days", if (days == 1L) stringResource(R.string.mem_day_together) else stringResource(R.string.mem_days_together), Modifier.weight(1f))
      Stat("${p.facts.size}", stringResource(R.string.mem_things), Modifier.weight(1f))
      Stat("${p.conversations}", stringResource(R.string.mem_chats), Modifier.weight(1f))
    }
  }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
  Column(
      modifier
          .clip(RoundedCornerShape(18.dp))
          .background(Palette.Surface)
          .border(1.dp, Palette.Stroke, RoundedCornerShape(18.dp))
          .padding(vertical = 14.dp, horizontal = 12.dp)
  ) {
    Text(value, style = MaterialTheme.typography.headlineSmall, color = Palette.Amber)
    Text(label, style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
  }
}

@Composable
private fun IdentityCard(p: Profile.Snapshot) {
  var thinking by remember { mutableStateOf(false) }
  val id = p.currentIdentity
  Column(
      Modifier.fillMaxWidth()
          .clip(RoundedCornerShape(24.dp))
          .background(Brush.linearGradient(listOf(Color(0xFF3A2219), Color(0xFF1C1512), Palette.Surface)))
          .border(1.dp, Palette.Clay.copy(alpha = 0.35f), RoundedCornerShape(24.dp))
          .padding(20.dp)
          .animateContentSize()
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(Icons.Outlined.AutoAwesome, null, tint = Palette.Clay, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(8.dp))
      Text(stringResource(R.string.mem_who_i_am), style = MaterialTheme.typography.labelSmall, color = Palette.Clay)
    }
    Spacer(Modifier.height(12.dp))
    Text(
        id?.text ?: stringResource(R.string.mem_no_identity),
        style = MaterialTheme.typography.bodyLarge.copy(fontStyle = if (id == null) FontStyle.Italic else FontStyle.Normal),
        color = if (id == null) Palette.TextDim else Palette.Text,
    )
    if (id != null) {
      Spacer(Modifier.height(10.dp))
      Text(
          stringResource(R.string.mem_updated, Profile.ago(id.time)) + (id.reason.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
          style = MaterialTheme.typography.bodySmall,
          color = Palette.TextFaint,
      )
    }
    Spacer(Modifier.height(14.dp))
    OutlinedButton(
        enabled = !thinking,
        onClick = {
          thinking = true
          dev.martucc.raybanclaude.Assistant.reflectNow { thinking = false }
        },
    ) {
      if (thinking) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Palette.Clay)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.st_thinking))
      } else Text(if (id == null) stringResource(R.string.mem_create_identity) else stringResource(R.string.mem_rethink_identity))
    }
  }
}

@Composable
private fun ImportCard() {
  val ctx = LocalContext.current
  var open by rememberSaveable { mutableStateOf(false) }
  var pasted by rememberSaveable { mutableStateOf("") }
  var busy by remember { mutableStateOf(false) }
  var result by remember { mutableStateOf<String?>(null) }
  // Successful imports start with "Done"/"Fatto"/... (see import_done).
  val ctxDone = stringResource(R.string.done_short).trimEnd('.')
  Panel {
    Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f)) {
        Text(stringResource(R.string.imp_title), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.imp_sub), style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
      }
      Icon(Icons.Outlined.ExpandMore, null, Modifier.rotate(if (open) 180f else 0f), tint = Palette.TextDim)
    }
    if (open) {
      Spacer(Modifier.height(14.dp))
      Step(1, stringResource(R.string.imp_step1))
      Spacer(Modifier.height(8.dp))
      Button(onClick = {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Prompt memoria", dev.martucc.raybanclaude.Assistant.importPrompt))
        Toast.makeText(ctx, ctx.getString(R.string.imp_copied), Toast.LENGTH_SHORT).show()
      }) {
        Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.imp_copy))
      }
      Spacer(Modifier.height(14.dp))
      Step(2, stringResource(R.string.imp_step2))
      Spacer(Modifier.height(8.dp))
      OutlinedTextField(
          pasted,
          { pasted = it },
          Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 260.dp),
          placeholder = { Text(stringResource(R.string.imp_paste)) },
      )
      Spacer(Modifier.height(10.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        Button(
            enabled = !busy && pasted.length > 40,
            onClick = {
              busy = true
              result = null
              dev.martucc.raybanclaude.Assistant.importMemory(pasted) { msg ->
                busy = false
                result = msg
                if (msg.startsWith(ctxDone)) pasted = ""
              }
            },
        ) { Text(if (busy) stringResource(R.string.imp_busy) else stringResource(R.string.action_import)) }
        if (busy) {
          Spacer(Modifier.width(12.dp))
          CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Palette.Clay)
        }
      }
      result?.let {
        Spacer(Modifier.height(10.dp))
        Text(it, style = MaterialTheme.typography.bodyMedium, color = if (it.startsWith(ctxDone)) Palette.Good else Palette.TextDim)
      }
    }
  }
}

@Composable
private fun Step(n: Int, text: String) {
  Row(verticalAlignment = Alignment.Top) {
    Box(Modifier.size(22.dp).clip(CircleShape).background(Palette.Clay.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
      Text("$n", style = MaterialTheme.typography.labelMedium, color = Palette.Clay)
    }
    Spacer(Modifier.width(10.dp))
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim)
  }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit) {
  OutlinedTextField(
      value,
      onChange,
      Modifier.fillMaxWidth(),
      singleLine = true,
      leadingIcon = { Icon(Icons.Outlined.Search, null, tint = Palette.TextFaint) },
      placeholder = { Text(stringResource(R.string.mem_search)) },
      shape = RoundedCornerShape(50),
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryChips(p: Profile.Snapshot, selected: String?, onSelect: (String?) -> Unit) {
  val counts = p.facts.groupingBy { it.category }.eachCount()
  FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Chip(stringResource(R.string.mem_all, p.facts.size), selected == null, Palette.Clay) { onSelect(null) }
    Profile.CATEGORIES.forEach { c ->
      val n = counts[c.id] ?: 0
      if (n > 0) Chip("${c.label} · $n", selected == c.id, catColor(c.id)) { onSelect(if (selected == c.id) null else c.id) }
    }
  }
}

@Composable
private fun Chip(text: String, on: Boolean, color: Color, onClick: () -> Unit) {
  Text(
      text,
      Modifier.clip(RoundedCornerShape(50))
          .background(if (on) color.copy(alpha = 0.18f) else Palette.Surface)
          .border(1.dp, if (on) color else Palette.Stroke, RoundedCornerShape(50))
          .clickable(onClick = onClick)
          .padding(horizontal = 12.dp, vertical = 7.dp),
      style = MaterialTheme.typography.labelMedium,
      color = if (on) Palette.Text else Palette.TextDim,
  )
}

@Composable
private fun FactRow(f: Profile.Fact, onEdit: () -> Unit) {
  val color = catColor(f.category)
  Row(
      Modifier.fillMaxWidth()
          .clip(RoundedCornerShape(18.dp))
          .background(Palette.Surface)
          .border(1.dp, if (f.pinned) color.copy(alpha = 0.5f) else Palette.Stroke, RoundedCornerShape(18.dp))
          .clickable(onClick = onEdit)
          .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(Modifier.width(3.dp).height(34.dp).clip(RoundedCornerShape(2.dp)).background(color))
    Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) {
      Text(f.text, style = MaterialTheme.typography.bodyMedium)
      Spacer(Modifier.height(3.dp))
      Text(
          "${Profile.label(f.category)} · ${sourceLabel(f.source)} · ${Profile.ago(f.time)}",
          style = MaterialTheme.typography.bodySmall,
          color = Palette.TextFaint,
      )
    }
    IconButton(onClick = { dev.martucc.raybanclaude.Assistant.profile.togglePin(f.id) }) {
      Icon(
          if (f.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
          contentDescription = if (f.pinned) stringResource(R.string.mem_unpin) else stringResource(R.string.mem_pin),
          tint = if (f.pinned) color else Palette.TextFaint,
          modifier = Modifier.size(18.dp),
      )
    }
  }
}

@Composable
private fun Diary(entries: List<Profile.DiaryEntry>) {
  var all by rememberSaveable { mutableStateOf(false) }
  val df = remember { SimpleDateFormat("EEE d MMM · HH:mm", dev.martucc.raybanclaude.Lang.locale) }
  val shown = entries.asReversed().let { if (all) it else it.take(8) }
  Panel {
    shown.forEachIndexed { i, e ->
      Row {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Box(Modifier.padding(top = 5.dp).size(9.dp).clip(CircleShape).background(Palette.Clay))
          if (i < shown.lastIndex) Box(Modifier.width(1.dp).height(44.dp).background(Palette.Stroke))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.padding(bottom = 12.dp)) {
          Text(
              df.format(Date(e.time)) + (e.mood?.let { " · $it" } ?: ""),
              style = MaterialTheme.typography.labelMedium,
              color = Palette.TextFaint,
          )
          Text(e.summary, style = MaterialTheme.typography.bodyMedium)
        }
      }
    }
    if (entries.size > 8) {
      TextButton(onClick = { all = !all }) { Text(if (all) stringResource(R.string.show_less) else stringResource(R.string.show_all, entries.size)) }
    }
  }
}

@Composable
private fun IdentityHistory(versions: List<Profile.Identity>) {
  var open by rememberSaveable { mutableStateOf(false) }
  val df = remember { SimpleDateFormat("d MMMM yyyy", dev.martucc.raybanclaude.Lang.locale) }
  Panel {
    Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f)) {
        Text(stringResource(R.string.mem_how_changed), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.mem_versions, versions.size), style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
      }
      Icon(Icons.Outlined.ExpandMore, null, Modifier.rotate(if (open) 180f else 0f), tint = Palette.TextDim)
    }
    if (open) {
      versions.asReversed().drop(1).forEach { v ->
        Spacer(Modifier.height(14.dp))
        Text(df.format(Date(v.time)) + (v.reason.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelMedium, color = Palette.Clay)
        Spacer(Modifier.height(4.dp))
        Text(v.text, style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FactDialog(
    title: String,
    initialText: String,
    initialCategory: String,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (String, String) -> Unit,
) {
  var text by remember { mutableStateOf(initialText) }
  var cat by remember { mutableStateOf(initialCategory) }
  AlertDialog(
      onDismissRequest = onDismiss,
      containerColor = Palette.SurfaceHigh,
      title = { Text(title) },
      text = {
        Column {
          OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 2)
          Spacer(Modifier.height(12.dp))
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Profile.CATEGORIES.forEach { c -> Chip(c.label, cat == c.id, catColor(c.id)) { cat = c.id } }
          }
        }
      },
      confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onSave(text, cat) }) { Text(stringResource(R.string.action_save)) } },
      dismissButton = {
        Row {
          if (onDelete != null) {
            IconButton(onClick = onDelete) { Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.action_delete), tint = Palette.Bad) }
          }
          TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
      },
  )
}

/** Where a memory came from, as stored ("conversazione", "import", ...), in the app's language. */
@Composable
private fun sourceLabel(source: String): String =
    when (source) {
      "conversazione" -> stringResource(R.string.src_conversation)
      "import" -> stringResource(R.string.src_import)
      "scritto da te" -> stringResource(R.string.src_written)
      "detto da lui" -> stringResource(R.string.src_said)
      else -> source
    }
