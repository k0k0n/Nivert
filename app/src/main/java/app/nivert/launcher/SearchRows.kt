package app.nivert.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Wiersze wyników wyszukiwarki inne niż aplikacje.

@Composable
internal fun SearchCommandRow(cmd: SearchSystemCommand, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(LiquidColors.ink(alpha = 0.13f))
            .border(0.85.dp, LiquidColors.inkLine(alpha = 0.36f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(LiquidColors.ink(alpha = 0.16f))
        ) {
            LiquidIcon(cmd.icon, size = 16.dp)
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = cmd.title,
                color = LiquidColors.Ink,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = cmd.subtitle,
                color = LiquidColors.ink(alpha = 0.62f),
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(text = "↗", color = LiquidColors.ink(alpha = 0.72f), fontSize = 13.sp)
    }
}

@Composable
internal fun SearchContactRow(contact: ContactItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(LiquidColors.ink(alpha = 0.08f))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(LiquidColors.ink(alpha = 0.18f))
        ) {
            Text(
                text = contact.name.take(1).uppercase(),
                color = LiquidColors.Ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = contact.name,
                color = LiquidColors.Ink,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = contact.phoneNumber,
                color = LiquidColors.ink(alpha = 0.62f),
                fontSize = 11.sp,
                maxLines = 1
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(LiquidColors.ink(alpha = 0.18f))
                    .border(0.8.dp, LiquidColors.inkLine(alpha = 0.42f), CircleShape)
                    .clickable {
                        onDismiss()
                        SystemActions.dialNumber(context, contact.phoneNumber)
                    }
            ) {
                LiquidIcon(LiquidIconKind.PHONE, size = 15.dp)
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(LiquidColors.ink(alpha = 0.18f))
                    .border(0.8.dp, LiquidColors.inkLine(alpha = 0.42f), CircleShape)
                    .clickable {
                        onDismiss()
                        SystemActions.sendSms(context, contact.phoneNumber)
                    }
            ) {
                LiquidIcon(LiquidIconKind.MESSAGE, size = 15.dp)
            }
        }
    }
}

@Composable
internal fun ContactsPrompt(onAllow: () -> Unit, onClose: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(LiquidColors.ink(alpha = 0.10f))
            .border(0.8.dp, LiquidColors.inkLine(alpha = 0.30f), RoundedCornerShape(14.dp))
            .clickable(onClick = onAllow)
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Text(
            text = str(R.string.turn_on_contact_search_on_this),
            color = LiquidColors.ink(alpha = 0.90f),
            fontSize = 12.sp,
            modifier = Modifier.weight(1f)
        )
        LiquidIcon(
            kind = LiquidIconKind.CLOSE,
            size = 14.dp,
            tint = LiquidColors.ink(alpha = 0.60f),
            strokeWidthDp = 2.dp,
            modifier = Modifier
                .clickable(onClick = onClose)
                .padding(start = 10.dp)
        )
    }
}
