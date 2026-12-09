package dev.martucc.raybanclaude.ui

import dev.martucc.raybanclaude.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** One section of the guide. Examples and notes are one string each, one item per line. */
private data class Topic(
    val icon: ImageVector,
    val title: Int,
    val summary: Int,
    val examples: Int? = null,
    val notes: Int? = null,
)

private val TOPICS =
    listOf(
        Topic(Icons.Default.RocketLaunch, R.string.g_start_title, R.string.g_start_summary, null, R.string.g_start_notes),
        Topic(Icons.Default.RecordVoiceOver, R.string.g_talk_title, R.string.g_talk_summary, R.string.g_talk_examples, R.string.g_talk_notes),
        Topic(Icons.Default.Visibility, R.string.g_vision_title, R.string.g_vision_summary, R.string.g_vision_examples, R.string.g_vision_notes),
        Topic(Icons.Default.Phone, R.string.g_calls_title, R.string.g_calls_summary, R.string.g_calls_examples, R.string.g_calls_notes),
        Topic(Icons.Default.Chat, R.string.g_messages_title, R.string.g_messages_summary, R.string.g_messages_examples, R.string.g_messages_notes),
        Topic(Icons.Default.DirectionsCar, R.string.g_nav_title, R.string.g_nav_summary, R.string.g_nav_examples, R.string.g_nav_notes),
        Topic(Icons.Default.Alarm, R.string.g_time_title, R.string.g_time_summary, R.string.g_time_examples, R.string.g_time_notes),
        Topic(Icons.Default.WbSunny, R.string.g_day_title, R.string.g_day_summary, R.string.g_day_examples, R.string.g_day_notes),
        Topic(Icons.Default.Psychology, R.string.g_memory_title, R.string.g_memory_summary, R.string.g_memory_examples, R.string.g_memory_notes),
        Topic(Icons.Default.Favorite, R.string.g_health_title, R.string.g_health_summary, R.string.g_health_examples, R.string.g_health_notes),
        Topic(Icons.Default.Bookmark, R.string.g_notes_title, R.string.g_notes_summary, R.string.g_notes_examples, R.string.g_notes_notes),
        Topic(Icons.Default.ReceiptLong, R.string.g_expenses_title, R.string.g_expenses_summary, R.string.g_expenses_examples, R.string.g_expenses_notes),
        Topic(Icons.Default.Translate, R.string.g_translator_title, R.string.g_translator_summary, R.string.g_translator_examples, R.string.g_translator_notes),
        Topic(Icons.Default.Tune, R.string.g_quick_title, R.string.g_quick_summary, R.string.g_quick_examples, R.string.g_quick_notes),
        Topic(Icons.Default.Lightbulb, R.string.g_tips_title, R.string.g_tips_summary, null, R.string.g_tips_notes),
    )

@Composable
fun GuideScreen(contentPadding: PaddingValues) {
  LazyColumn(
      Modifier.fillMaxSize(),
      contentPadding =
          PaddingValues(
              start = 20.dp,
              end = 20.dp,
              top = contentPadding.calculateTopPadding() + 8.dp,
              bottom = contentPadding.calculateBottomPadding() + 24.dp,
          ),
      verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Column(Modifier.padding(bottom = 8.dp, top = 8.dp)) {
        Text(stringResource(R.string.tab_guide), style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.guide_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.TextDim,
        )
      }
    }
    items(TOPICS, key = { it.title }) { topic -> TopicCard(topic, initiallyOpen = topic === TOPICS.first()) }
  }
}

@Composable
private fun TopicCard(topic: Topic, initiallyOpen: Boolean) {
  var open by rememberSaveable(topic.title) { mutableStateOf(initiallyOpen) }
  val arrow = remember(open) { if (open) 180f else 0f }
  Panel(Modifier.animateContentSize(), padding = 0.dp) {
    Row(
        Modifier.fillMaxWidth().clickable { open = !open }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
          Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Palette.Clay.copy(alpha = 0.14f)),
          contentAlignment = Alignment.Center,
      ) {
        Icon(topic.icon, contentDescription = null, tint = Palette.Clay, modifier = Modifier.size(22.dp))
      }
      Spacer(Modifier.width(14.dp))
      Column(Modifier.weight(1f)) {
        Text(stringResource(topic.title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(topic.summary), style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
      }
      Icon(Icons.Default.ExpandMore, contentDescription = null, tint = Palette.TextFaint, modifier = Modifier.rotate(arrow))
    }
    AnimatedVisibility(open) {
      Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val examples = topic.examples?.let { stringResource(it).split('\n') }.orEmpty()
        val notes = topic.notes?.let { stringResource(it).split('\n') }.orEmpty()
        examples.forEach { ex -> ExampleChip(ex) }
        if (examples.isNotEmpty() && notes.isNotEmpty()) Spacer(Modifier.height(4.dp))
        notes.forEach { n ->
          Row {
            Text("•", color = Palette.Clay, modifier = Modifier.padding(end = 8.dp))
            Text(n, style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim)
          }
        }
      }
    }
  }
}

@Composable
private fun ExampleChip(text: String) {
  Row(
      Modifier.clip(RoundedCornerShape(14.dp))
          .background(Palette.Bg.copy(alpha = 0.6f))
          .padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Text("“", color = Palette.Clay, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.width(4.dp))
    Text(text, style = MaterialTheme.typography.bodyMedium)
  }
}
