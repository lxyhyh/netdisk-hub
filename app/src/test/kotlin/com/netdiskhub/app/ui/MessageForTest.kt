package com.netdiskhub.app.ui

import com.netdiskhub.app.usecase.ErrorKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("错误文案映射")
class MessageForTest {

    @Test
    fun fixedCategoriesUseFixedText() {
        assertEquals("账号或密码不正确", messageFor(ErrorKind.AUTH_FAILED, "细节"))
        assertEquals("网络请求失败，请检查网络后重试", messageFor(ErrorKind.NETWORK, "连接被重置"))
        assertEquals("会话已失效，请重新登录", messageFor(ErrorKind.INVALID_SESSION, ""))
    }

    @Test
    fun humanVerificationPointsToTheOfficialClient() {
        assertEquals(
            "该账号需要人机验证，请在官方客户端完成验证后再试",
            messageFor(ErrorKind.HUMAN_VERIFICATION_REQUIRED, ""),
        )
    }

    @Test
    fun detailBearingCategoriesKeepTheDetail() {
        assertEquals("参数无效：路径不合法", messageFor(ErrorKind.INVALID_ARGUMENT, "路径不合法"))
        assertEquals("当前版本不支持该操作：尚未开放", messageFor(ErrorKind.UNSUPPORTED, "尚未开放"))
    }

    @Test
    fun everyCategoryHasAMessage() {
        ErrorKind.entries.forEach { kind ->
            assertEquals(true, messageFor(kind, "d").isNotEmpty(), kind.name)
        }
    }
}
