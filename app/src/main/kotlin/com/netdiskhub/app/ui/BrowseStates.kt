package com.netdiskhub.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.netdiskhub.app.R

/**
 * 列表的三种非数据态（加载 / 空 / 错误）与导航失败提示条。
 *
 * 四者都与列表共用同一套外边距，视觉上属于同一个页面，而不是浮在页面上的提示框；
 * 顶栏在 Scaffold 里，这四者都不覆盖它，所以任何状态下用户都能看见「我在哪」、
 * 也都能返回上一级（docs/design/UI_DIRECTION.md 3.8）。
 */

@Composable
fun BrowseLoading(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        repeat(8) { index ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                SkeletonBox(width = 24.dp, height = 24.dp)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SkeletonBox(width = if (index % 2 == 0) 176.dp else 136.dp, height = 14.dp)
                    SkeletonBox(width = 88.dp, height = 10.dp)
                }
            }
        }
    }
}

@Composable
private fun SkeletonBox(width: androidx.compose.ui.unit.Dp, height: androidx.compose.ui.unit.Dp) {
    Surface(
        modifier = Modifier
            .size(width = width, height = height)
            .clip(RoundedCornerShape(4.dp)),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {}
}

/**
 * 空态。
 *
 * 标题由 [emptyTitle] 按导航态给：虚拟根目录「没有空间」与目录内「没有文件」
 * 是两件不同的事，不能共用一句话。
 */
@Composable
fun BrowseEmpty(title: String, detail: String, modifier: Modifier = Modifier) {
    StateMessage(
        icon = R.drawable.ic_inbox,
        title = title,
        detail = detail,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
fun BrowseError(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    StateMessage(
        icon = R.drawable.ic_warning,
        title = message,
        detail = "检查网络后可以重试。",
        tint = MaterialTheme.colorScheme.error,
        action = { TextButton(onClick = onRetry) { Text("重试") } },
        modifier = modifier,
    )
}

/**
 * 导航失败的提示条。
 *
 * 与 [BrowseError] 的区别：整页错误态说明「这个目录没能加载出来」；导航失败是
 * 「刚才那一步没走成」，所以它是一条窄提示，列表区仍然可用，顶栏与返回箭头照常。
 * 同时给「重试」与「返回上一级」：两个都是用户此刻真正能做的下一步。
 */
@Composable
fun BrowseNavError(
    message: String,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(text = message, style = MaterialTheme.typography.bodyMedium)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 4.dp),
            ) {
                TextButton(onClick = onRetry) { Text("重试") }
                TextButton(onClick = onBack) { Text("返回上一级") }
            }
        }
    }
}

@Composable
private fun StateMessage(
    icon: Int,
    title: String,
    detail: String,
    tint: Color,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    // 空 / 错态也要能下拉刷新：PullToRefreshBox 依赖嵌套滚动消费手势，
    // 不可滚动的 Column 接不住下拉。fillMaxSize 给 scroll 提供受约束的高度
    // （minHeight = 视口高度），verticalScroll 只在内容超出时才真正滚动，
    // 因此内容少时仍用 Arrangement.Center 居中，布局不变。
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(40.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (action != null) {
            Column(modifier = Modifier.padding(top = 8.dp)) { action() }
        }
    }
}
