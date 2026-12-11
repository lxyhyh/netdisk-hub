package com.netdiskhub.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.netdiskhub.app.R

/** 登录页对外暴露的用户意图。 */
interface LoginActions {
    fun account(value: String)
    fun password(value: String)
    fun submit()
}

/**
 * 登录页：与浏览页共用同一套栅格（左边距 16dp、左对齐、单列），
 * 只是把「一个居中的封面块」换成一行的网盘名，避免两页像两个 App。
 *
 * 不显示任何网盘专有字段，也没有「记住密码」「自动登录」这类入口 ——
 * 那些能力在业务层并不存在，放上来就是假控件。
 */
@Composable
fun LoginScreen(
    state: AppUiState,
    actions: LoginActions,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_folder),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
            Text(
                text = "坚果云",
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        Text(
            text = "用坚果云账号登录，登录后可以浏览目录并下载文件。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = state.account,
            onValueChange = actions::account,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("账号") },
            placeholder = { Text("手机号或邮箱") },
            singleLine = true,
            isError = state.accountError != null,
            // supportingText 用总是非空的 lambda，内部再判空：
            // 依赖 ?.let { } 让编译器把普通 () -> Unit 推成 @Composable 函数类型并不可靠。
            supportingText = {
                val error = state.accountError
                if (error != null) {
                    Text(error)
                }
            },
            enabled = !state.loginInProgress,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        )
        OutlinedTextField(
            value = state.password,
            onValueChange = actions::password,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("密码") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            isError = state.passwordError != null,
            supportingText = {
                val error = state.passwordError
                if (error != null) {
                    Text(error)
                }
            },
            enabled = !state.loginInProgress,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        Button(
            onClick = actions::submit,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            enabled = !state.loginInProgress,
        ) {
            if (state.loginInProgress) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            } else {
                Text("登录")
            }
        }
        val loginError = state.loginError
        if (loginError != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Text(
                    text = loginError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}
