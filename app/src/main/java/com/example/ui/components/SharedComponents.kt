package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.core.ImageCompressionUtils
import com.example.data.model.AttendanceStatus
import com.example.ui.theme.AbsentBg
import com.example.ui.theme.AbsentText
import com.example.ui.theme.BabyPink
import com.example.ui.theme.DarkCharcoal
import com.example.ui.theme.HolidayBg
import com.example.ui.theme.HolidayText
import com.example.ui.theme.IncompleteBg
import com.example.ui.theme.IncompleteText
import com.example.ui.theme.LateBg
import com.example.ui.theme.LateText
import com.example.ui.theme.MintGreen
import com.example.ui.theme.MintGreenText
import com.example.ui.theme.PureWhite
import com.example.ui.theme.RosePink
import com.example.ui.theme.SecondaryGrey
import com.example.ui.theme.SoftPink
import com.example.ui.theme.SoftPinkBorder
import com.example.ui.theme.WorkingBg
import com.example.ui.theme.WorkingText

/**
 * Displays the original, untouched Jaipur Art Jewels logo preserving exact aspect ratio
 * on a clean light background.
 */
@Composable
fun BrandLogoImage(
    modifier: Modifier = Modifier,
    height: Dp = 44.dp
) {
    Image(
        painter = painterResource(id = R.drawable.logo_jaipur_art_jewellers),
        contentDescription = stringResource(id = R.string.logo_content_desc),
        contentScale = ContentScale.Fit,
        modifier = modifier.height(height)
    )
}

/**
 * Subtle pink Hawa Mahal / Jaipur arch architectural silhouette for Splash & Login footer.
 */
@Composable
fun JaipurArchFooterWatermark(modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(92.dp)
    ) {
        val w = size.width
        val h = size.height
        val fill = BabyPink.copy(alpha = 0.42f)
        val stroke = RosePink.copy(alpha = 0.22f)

        val archPath = Path().apply {
            moveTo(0f, h)
            lineTo(0f, h * 0.65f)
            lineTo(w * 0.14f, h * 0.65f)
            quadraticTo(w * 0.20f, h * 0.36f, w * 0.26f, h * 0.65f)
            lineTo(w * 0.36f, h * 0.65f)
            quadraticTo(w * 0.50f, h * 0.04f, w * 0.64f, h * 0.65f)
            lineTo(w * 0.74f, h * 0.65f)
            quadraticTo(w * 0.80f, h * 0.36f, w * 0.86f, h * 0.65f)
            lineTo(w, h * 0.65f)
            lineTo(w, h)
            close()
        }
        drawPath(archPath, color = fill)
        drawPath(archPath, color = stroke, style = Stroke(width = 1.5.dp.toPx()))
        drawCircle(color = stroke, radius = 4.dp.toPx(), center = Offset(w * 0.50f, h * 0.20f))
    }
}

@Composable
fun EmployeeAvatar(
    photoBase64: String?,
    name: String,
    size: Dp = 46.dp,
    modifier: Modifier = Modifier
) {
    val imageBitmap = remember(photoBase64) {
        ImageCompressionUtils.decodeBase64ToImageBitmap(photoBase64)
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(BabyPink.copy(alpha = 0.7f)),
        contentAlignment = Alignment.Center
    ) {
        if (imageBitmap != null) {
            Image(
                bitmap = imageBitmap,
                contentDescription = "$name photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val initials = name.trim()
                .split(" ")
                .filter { it.isNotBlank() }
                .take(2)
                .joinToString("") { it.first().uppercase() }
            if (initials.isNotEmpty()) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.labelLarge,
                    color = RosePink,
                    fontWeight = FontWeight.Bold
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Person,
                    contentDescription = "$name avatar",
                    tint = RosePink,
                    modifier = Modifier.size(size * 0.55f)
                )
            }
        }
    }
}

@Composable
fun KpiStatCard(
    value: String,
    label: String,
    containerColor: Color,
    valueColor: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Card(
        modifier = modifier
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                color = valueColor,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = DarkCharcoal.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun AttendanceStatusPill(status: AttendanceStatus, modifier: Modifier = Modifier) {
    val (bg, fg, label) = when (status) {
        AttendanceStatus.PRESENT -> Triple(MintGreen, MintGreenText, "Present")
        AttendanceStatus.WORKING -> Triple(WorkingBg, WorkingText, "Working")
        AttendanceStatus.LATE -> Triple(LateBg, LateText, "Late")
        AttendanceStatus.INCOMPLETE -> Triple(IncompleteBg, IncompleteText, "Incomplete")
        AttendanceStatus.ABSENT -> Triple(AbsentBg, AbsentText, "Absent")
        AttendanceStatus.HOLIDAY -> Triple(HolidayBg, HolidayText, "Holiday")
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = bg
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun ConnectivitySyncBanner(
    isOnline: Boolean,
    pendingCount: Int,
    onSyncNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (isOnline && pendingCount == 0) return
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = if (!isOnline) AbsentBg else IncompleteBg,
        border = BorderStroke(1.dp, if (!isOnline) AbsentText.copy(alpha = 0.25f) else IncompleteText.copy(alpha = 0.25f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (!isOnline) Icons.Filled.CloudOff else Icons.Filled.Sync,
                    contentDescription = null,
                    tint = if (!isOnline) AbsentText else IncompleteText,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (!isOnline) {
                        "Network Disconnected • $pendingCount event(s) queued for sync"
                    } else {
                        "Attendance Sync Pending ($pendingCount)"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (!isOnline) AbsentText else IncompleteText
                )
            }
            if (isOnline && pendingCount > 0) {
                Text(
                    text = "Sync Now",
                    style = MaterialTheme.typography.labelMedium,
                    color = RosePink,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clickable(onClick = onSyncNow)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
fun EvidencePhotoDialog(
    title: String,
    subtitle: String,
    photoBase64: String?,
    onDismiss: () -> Unit
) {
    val bmp = remember(photoBase64) { ImageCompressionUtils.decodeBase64ToImageBitmap(photoBase64) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = PureWhite,
            border = BorderStroke(1.dp, SoftPinkBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SecondaryGrey)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close photo viewer")
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(290.dp)
                            .clip(RoundedCornerShape(16.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(SoftPink),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("No evidence photo recorded", color = SecondaryGrey)
                    }
                }
            }
        }
    }
}

/**
 * ABI-safe wrapping chip container built directly on standard Compose [Layout].
 * Replaces experimental FlowRow so chip groups wrap reliably across all Compose versions
 * without risking NoSuchMethodError ABI mismatches.
 */
@Composable
fun WrapChipsLayout(
    modifier: Modifier = Modifier,
    horizontalSpacing: Dp = 8.dp,
    verticalSpacing: Dp = 6.dp,
    content: @Composable () -> Unit
) {
    Layout(
        content = content,
        modifier = modifier.fillMaxWidth()
    ) { measurables, constraints ->
        val hGap = horizontalSpacing.roundToPx()
        val vGap = verticalSpacing.roundToPx()
        val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)

        val rows = mutableListOf<List<Placeable>>()
        val rowHeights = mutableListOf<Int>()
        var currentRow = mutableListOf<Placeable>()
        var currentRowWidth = 0
        var currentRowHeight = 0

        measurables.forEach { measurable ->
            val placeable = measurable.measure(childConstraints)
            val neededWidth = if (currentRow.isEmpty()) placeable.width else currentRowWidth + hGap + placeable.width
            if (currentRow.isNotEmpty() && neededWidth > maxWidth) {
                rows += currentRow
                rowHeights += currentRowHeight
                currentRow = mutableListOf(placeable)
                currentRowWidth = placeable.width
                currentRowHeight = placeable.height
            } else {
                currentRow += placeable
                currentRowWidth = neededWidth
                currentRowHeight = maxOf(currentRowHeight, placeable.height)
            }
        }
        if (currentRow.isNotEmpty()) {
            rows += currentRow
            rowHeights += currentRowHeight
        }

        val totalHeight = if (rowHeights.isEmpty()) {
            0
        } else {
            rowHeights.sum() + vGap * (rowHeights.size - 1)
        }.coerceIn(constraints.minHeight, constraints.maxHeight)

        val layoutWidth = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            rows.maxOfOrNull { row ->
                row.sumOf { it.width } + hGap * (row.size - 1).coerceAtLeast(0)
            } ?: constraints.minWidth
        }.coerceIn(constraints.minWidth, constraints.maxWidth)

        layout(layoutWidth, totalHeight) {
            var y = 0
            rows.forEachIndexed { rowIndex, row ->
                var x = 0
                val rowHeight = rowHeights[rowIndex]
                row.forEach { placeable ->
                    val yOffset = (rowHeight - placeable.height) / 2
                    placeable.placeRelative(x = x, y = y + yOffset)
                    x += placeable.width + hGap
                }
                y += rowHeight + vGap
            }
        }
    }
}

