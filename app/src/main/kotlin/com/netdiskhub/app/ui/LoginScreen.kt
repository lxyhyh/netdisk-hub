package com.netdiskhub.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import com.netdiskhub.app.R

/** 登录页对外暴露的用户意图。 */
interface LoginActions {
    fun account(value: String)
    fun password(value: String)
    fun submit()
}

/**
 * 登录页：单个信息块居中排布，封面图标 + 标题 + 两个输入框 + 主按钮。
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
            .padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        LoginEmblem()
        Text(
            text = "坚果云",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = "用坚果云账号登录，登录后可以浏览目录并下载文件。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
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

/** 登录页顶部的图形标识，用与文件夹图标同一套手绘矢量，不引入图片资源。 */
@Composable
private fun LoginEmblem() {
    Surface(
        modifier = Modifier.size(72.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_folder),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(32.dp),
            )
        }
    }
}