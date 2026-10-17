/**
 * 共享 Compose 表面/卡片/标题组件。
 *
 * 边界：共享 UI 组件/主题；不含业务逻辑。
 */
package com.gtapp.gtmap.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gtapp.gtmap.garage.ui.nightSurfaceBorder
import com.gtapp.gtmap.garage.ui.nightSurfaceShadow
import com.gtapp.gtmap.ui.theme.HtmlReplicaColors

@Composable
internal fun FullScreenPanel(
    darkMode: Boolean,
    title: String,
    titleColor: Color,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (darkMode) HtmlReplicaColors.SurfaceDark else HtmlReplicaColors.SurfaceLight),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (darkMode) Color(0xE6121212) else Color(0xE6F3F4F6)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 18.dp)
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.ArrowBack,
                        contentDescription = null,
                        tint = if (darkMode) Color(0xFFD1D5DB) else Color(0xFF4B5563),
                        modifier = Modifier.size(27.dp),
                    )
                }
                Text(
                    text = title,
                    color = titleColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 27.sp,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
            HorizontalDivider(color = if (darkMode) HtmlReplicaColors.BorderDark else Color(0xFFE5E7EB))
        }
        content()
    }
}

@Composable
internal fun HtmlCard(
    darkMode: Boolean,
    modifier: Modifier = Modifier,
    contentPadding: Dp = 20.dp,
    cornerRadius: Dp = 28.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .nightSurfaceShadow(
                darkMode = darkMode,
                shape = RoundedCornerShape(cornerRadius),
                lightElevation = 2.dp,
            )
            .clip(RoundedCornerShape(cornerRadius))
            .background(if (darkMode) HtmlReplicaColors.CardDark else Color.White)
            .nightSurfaceBorder(darkMode, RoundedCornerShape(cornerRadius))
            .padding(contentPadding),
        verticalArrangement = Arrangement.Top,
        content = content,
    )
}

@Composable
internal fun LeadingBadge(
    darkMode: Boolean,
    icon: ImageVector,
    tint: Color,
    compact: Boolean = false,
) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(if (compact) 18.dp else 20.dp),
    )
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        color = HtmlReplicaColors.Primary,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.3.sp,
    )
}
