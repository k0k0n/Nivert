package app.nivert.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Otwarte kursy walut: przelicznik i wybór walut do widżetu.

@Composable
internal fun ColumnScope.CurrencyCard(chosen: List<String>, onChosen: (List<String>) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberLiquidHaptics()
    val home = remember { CurrencyHub.home(context) }
    var rates by remember { mutableStateOf(CurrencyHub.cached(context)) }
    LaunchedEffect(Unit) { rates = CurrencyHub.refreshIfNeeded(context) }
    val shown = remember(chosen, home) { CurrencyList.shown(chosen, home) }

    // Wiersz, w którym się pisze. Pozostałe liczą się od niego.
    var base by remember { mutableStateOf(shown.first()) }
    var typed by remember { mutableStateOf(TextFieldValue("1")) }
    var isEditing by remember { mutableStateOf(false) }
    var word by remember { mutableStateOf("") }
    val field = remember { FocusRequester() }
    var wantsKeyboard by remember { mutableIntStateOf(0) }
    LaunchedEffect(wantsKeyboard) { if (wantsKeyboard > 0) field.requestFocus() }

    fun worth(code: String) = CurrencyHub.convert(CurrencyHub.numberOf(typed.text), base, code, rates)
    fun write(code: String) {
        if (code != base) {
            val now = worth(code)?.let { CurrencyHub.amount(it, grouped = false) } ?: "1"
            base = code
            typed = TextFieldValue(now, TextRange(0, now.length))
            haptics.tick()
        }
        wantsKeyboard++
    }
    fun remove(code: String) {
        val left = CurrencyList.without(shown, code)
        if (left == shown) return
        haptics.tick()
        if (code == base) {
            base = home
            typed = TextFieldValue("1")
        }
        onChosen(left)
    }

    CardTitle(str(R.string.currencies), onClose)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = rates.date?.let { str(R.string.currency_rate_from, CurrencyHub.dateLabel(it)) } ?: str(R.string.currency_no_rates),
            color = LiquidColors.ink(alpha = 0.76f), fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f)
        )
        // Na górze, bo pod długą listą uciekałby za ekran.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .heightIn(min = 38.dp)
                .clip(CircleShape)
                .background(LiquidColors.ink(alpha = if (isEditing) 0.26f else 0.14f))
                .clickable(role = Role.Button) {
                    haptics.tap()
                    isEditing = !isEditing
                    word = ""
                }
                .padding(horizontal = 16.dp)
        ) { Text(str(if (isEditing) R.string.done else R.string.edit), color = LiquidColors.Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
    }
    Spacer(Modifier.height(12.dp))
    for (code in listOf(home) + shown) key(code) {
        val isBase = code == base
        val body by animateColorAsState(LiquidColors.ink(alpha = if (isBase) 0.22f else 0.09f), tween(180), label = "currencyRow")
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .padding(bottom = 6.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(body)
                .clickable(enabled = !isEditing, role = Role.Button) { write(code) }
                .heightIn(min = 54.dp)
                .padding(start = 14.dp, end = if (isEditing) 4.dp else 14.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(code, color = LiquidColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(remember(code) { CurrencyHub.nameOf(code) }, color = LiquidColors.ink(alpha = 0.70f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            when {
                isEditing -> if (code != home) {
                    if (code != shown.first()) CardIcon(LiquidIconKind.ARROW_UP, str(R.string.currency_up, code)) {
                        haptics.tick()
                        onChosen(CurrencyList.higher(shown, code))
                    }
                    if (shown.size > 1) CardIcon(LiquidIconKind.CLOSE, str(R.string.currency_remove, code)) { remove(code) }
                }
                isBase -> BasicTextField(
                    value = typed,
                    onValueChange = { next -> CurrencyHub.cleanAmount(next.text).let { typed = if (it == next.text) next else next.copy(it, TextRange(it.length)) } },
                    singleLine = true,
                    textStyle = TextStyle(color = LiquidColors.Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End),
                    cursorBrush = SolidColor(LiquidColors.Ink),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    modifier = Modifier.weight(1f).focusRequester(field).semantics { contentDescription = str(R.string.currency_amount, code) }
                )
                else -> Text(
                    text = worth(code)?.let { CurrencyHub.amount(it) } ?: "–",
                    color = LiquidColors.Ink, fontSize = 20.sp, fontWeight = FontWeight.Normal, textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
    AnimatedVisibility(
        visible = isEditing,
        enter = expandVertically(tween(240)) + fadeIn(tween(180, delayMillis = 60)),
        exit = shrinkVertically(tween(200)) + fadeOut(tween(120))
    ) {
        Column(Modifier.padding(top = 6.dp)) {
            if (shown.size >= CurrencyList.MOST) {
                Text(str(R.string.currency_most, CurrencyList.MOST), color = LiquidColors.ink(alpha = 0.76f), fontSize = 13.sp)
            } else {
                LiquidSearchField(query = word, onQueryChange = { word = it }, placeholder = str(R.string.currency_search))
                Spacer(Modifier.height(4.dp))
                for (code in remember(word, shown, rates) { CurrencyHub.toAdd(word, shown + home, rates) }) Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(role = Role.Button) {
                            haptics.tick()
                            word = ""
                            onChosen(CurrencyList.with(shown, code))
                        }
                        .heightIn(min = 44.dp)
                        .padding(horizontal = 14.dp)
                ) {
                    Text(code, color = LiquidColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(48.dp))
                    Text(CurrencyHub.nameOf(code), color = LiquidColors.ink(alpha = 0.80f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    LiquidIcon(LiquidIconKind.PLUS, size = 14.dp, strokeWidthDp = 2.dp)
                }
            }
        }
    }
}
