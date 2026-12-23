package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.ConversationType
import com.example.data.PresenceStatus
import com.example.ui.theme.StatusAwayAmber
import com.example.ui.theme.StatusOfflineGray
import com.example.ui.theme.StatusOnlineGreen
import com.example.ui.theme.avatarColorForIndex
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun WisalAvatar(
    name: String,
    colorIndex: Int,
    size: Dp = 50.dp,
    photoUrl: String? = null,
    conversationType: ConversationType = ConversationType.DIRECT,
    presenceStatus: PresenceStatus? = null,
    modifier: Modifier = Modifier
) {
    val bgColor = when (conversationType) {
        ConversationType.SAVED -> MaterialTheme.colorScheme.secondary
        ConversationType.GROUP -> avatarColorForIndex(colorIndex)
        ConversationType.DIRECT -> avatarColorForIndex(colorIndex)
    }
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "و"

    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(bgColor),
            contentAlignment = Alignment.Center
        ) {
            when {
                conversationType == ConversationType.SAVED -> {
                    Icon(
                        imageVector = Icons.Rounded.Bookmark,
                        contentDescription = stringResource(R.string.cd_saved_icon),
                        tint = Color.White,
                        modifier = Modifier.size(size * 0.48f)
                    )
                }
                conversationType == ConversationType.GROUP -> {
                    Icon(
                        imageVector = Icons.Rounded.Groups,
                        contentDescription = stringResource(R.string.cd_group_icon),
                        tint = Color.White,
                        modifier = Modifier.size(size * 0.52f)
                    )
                }
                !photoUrl.isNullOrBlank() -> {
                    Text(
                        text = initial,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = (size.value * 0.4f).sp
                    )
                    AsyncImage(
                        model = photoUrl,
                        contentDescription = stringResource(R.string.cd_user_avatar),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                    )
                }
                else -> {
                    Text(
                        text = initial,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = (size.value * 0.4f).sp
                    )
                }
            }
        }

        if (presenceStatus != null && conversationType == ConversationType.DIRECT) {
            val dotColor = when (presenceStatus) {
                PresenceStatus.ONLINE -> StatusOnlineGreen
                PresenceStatus.AWAY -> StatusAwayAmber
                PresenceStatus.OFFLINE -> StatusOfflineGray
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .size((size * 0.28f).coerceIn(11.dp, 16.dp))
                    .clip(CircleShape)
                    .background(dotColor)
                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
            )
        }
    }
}

@Composable
fun EmptyStateView(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    content: @Composable (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            modifier = Modifier.size(80.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(38.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (content != null) {
            Spacer(modifier = Modifier.height(24.dp))
            content()
        }
    }
}

fun formatConversationTime(timestamp: Timestamp?): String {
    if (timestamp == null) return ""
    val date = timestamp.toDate()
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { time = date }
    return when {
        isSameDay(now, target) ->
            SimpleDateFormat("h:mm a", Locale("ar")).format(date)
        isYesterday(now, target) -> "أمس"
        now.get(Calendar.YEAR) == target.get(Calendar.YEAR) ->
            SimpleDateFormat("d MMM", Locale("ar")).format(date)
        else ->
            SimpleDateFormat("d/M/yy", Locale("ar")).format(date)
    }
}

fun formatMessageTime(timestamp: Timestamp?): String {
    val date = timestamp?.toDate() ?: Date()
    return SimpleDateFormat("h:mm a", Locale("ar")).format(date)
}

fun formatDateHeader(timestamp: Timestamp?): String {
    val date = timestamp?.toDate() ?: return "اليوم"
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { time = date }
    return when {
        isSameDay(now, target) -> "اليوم"
        isYesterday(now, target) -> "أمس"
        now.get(Calendar.YEAR) == target.get(Calendar.YEAR) ->
            SimpleDateFormat("EEEE، d MMMM", Locale("ar")).format(date)
        else ->
            SimpleDateFormat("d MMMM yyyy", Locale("ar")).format(date)
    }
}

fun isSameDay(a: Calendar, b: Calendar): Boolean =
    a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
        a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

private fun isYesterday(now: Calendar, target: Calendar): Boolean {
    val yesterday = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    return isSameDay(yesterday, target)
}

fun dayKey(timestamp: Timestamp?): String {
    val date = timestamp?.toDate() ?: return "today"
    return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(date)
}
