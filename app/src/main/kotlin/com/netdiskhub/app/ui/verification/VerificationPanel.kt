package com.netdiskhub.app.ui.verification

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * 人机验证弹层：把官方验证码组件包进 Compose。
 *
 * 由调用方按 AppUiState.verificationVisible 决定是否进入组合。离开组合时一定 dispose()，
 * 否则 WebView 会随 Activity 重建泄漏。所有结果都通过回调交回 ViewModel。
 */
@Composable
fun VerificationPanel(
    submitting: Boolean,
    error: String?,
    onSucceeded: (String, String) -> Unit,
    onDismissed: () -> Unit,
    onFailed: (String) -> Unit,
) {
    val captcha = remember { CaptchaHolder() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = "人机验证", style = MaterialTheme.typography.titleMedium)
        Text(
            text = "完成验证后，登录会用与官方客户端相同的原生协议继续，不会创建网页会话。",
            style = MaterialTheme.typography.bodySmall,
        )
        AndroidView(
            modifier = Modifier.fillMaxWidth().height(360.dp),
            factory = { context ->
                TencentCaptchaView(context).also { created ->
                    created.onResult = { result ->
                        when (result) {
                            is CaptchaResult.Success -> onSucceeded(result.ticket, result.token)
                            is CaptchaResult.Cancelled -> onDismissed()
                            is CaptchaResult.Failed -> onFailed(result.detail)
                        }
                    }
                    created.start()
                    captcha.view = created
                }
            },
        )
        if (submitting) {
            Text(text = "正在提交验证结果…", style = MaterialTheme.typography.bodySmall)
        }
        error?.let {
            Text(text = it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onDismissed, enabled = !submitting) { Text("关闭") }
        }
    }
    DisposableEffect(Unit) {
        onDispose { captcha.dispose() }
    }
}

/** 让 DisposableEffect 能拿到 WebView 实例；Composable 里不直接持有可变状态。 */
private class CaptchaHolder {
    var view: TencentCaptchaView? = null

    fun dispose() {
        view?.dispose()
        view = null
    }
}
