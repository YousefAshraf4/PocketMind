package com.pocketmind.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pocketmind.app.R

@Composable
fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().glass(Look.card).padding(20.dp), content = content)

@Composable
fun Say(text: String, modifier: Modifier = Modifier, style: TextStyle = Look.body, color: Color = Look.ink, align: TextAlign? = null) =
    Text(text, modifier, color = color, style = style, textAlign = align)

/** The logo mark, drawn from the launcher icon so there is one source. */
@Composable
fun Mark(modifier: Modifier = Modifier) = Box(modifier.clip(CircleShape)) {
    Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.matchParentSize())
    Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.matchParentSize())
}

@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Pill(text, Look.action, Look.onAction, modifier, enabled, onClick)

@Composable
fun QuietButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Pill(text, Look.ink.copy(alpha = 0.08f), Look.ink, modifier, enabled, onClick)

@Composable
private fun Pill(text: String, fill: Color, ink: Color, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) = Box(
    modifier.alpha(if (enabled) 1f else 0.45f).clip(Look.round).background(fill)
        .clickable(enabled, role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(PaddingValues(horizontal = 20.dp, vertical = 12.dp)),
    contentAlignment = Alignment.Center,
) { Say(text, style = Look.label, color = ink, align = TextAlign.Center) }

@Composable
fun IconButton(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, tint: Color = Look.ink, fill: Color = Color.Transparent, enabled: Boolean = true, onClick: () -> Unit) = Box(
    modifier.size(48.dp).alpha(if (enabled) 1f else 0.4f).clip(CircleShape).background(fill).clickable(enabled, role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
) { Icon(painterResource(icon), label, Modifier.size(24.dp), tint = tint) }

@Composable
fun SwitchRow(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = 16.dp)) {
        Say(title, style = Look.cardTitle)
        Say(detail, Modifier.padding(top = 4.dp), Look.label, Look.inkSoft)
    }
    Switch(
        on, onCheckedChange = null,
        colors = SwitchDefaults.colors(
            checkedTrackColor = Look.action, checkedThumbColor = Look.onAction,
            uncheckedTrackColor = Look.ink.copy(alpha = 0.12f), uncheckedThumbColor = Look.inkSoft, uncheckedBorderColor = Color.Transparent,
        ),
    )
}
