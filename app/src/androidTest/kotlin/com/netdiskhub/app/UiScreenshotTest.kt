package com.netdiskhub.app

import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.netdiskhub.app.ui.preview.PreviewCaseHolder
import com.netdiskhub.app.ui.preview.UiPreviewActivity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * 把浏览页的真实渲染结果截成 PNG，作为「界面是否符合 Material 3」的证据。
 *
 * 截图写到应用内部目录，CI 用 run-as 直接读。断言只要求每张图非空且尺寸合理，
 * 像素是否好看只能看图判断，不能靠断言假装。
 */
@RunWith(AndroidJUnit4::class)
class UiScreenshotTest {

    private val instrumentation: Instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test
    fun uiPreviewStatesAreRendered() {
        val context = instrumentation.targetContext
        val outDir = File(context.filesDir, "ui-screenshots")
        outDir.deleteRecursively()
        assertTrue("无法创建截图目录: " + outDir.absolutePath, outDir.mkdirs() || outDir.isDirectory)

        CASES.forEach { case ->
            capture(context, outDir, case)
        }
    }

    private fun capture(context: Context, outDir: File, case: String) {
        PreviewCaseHolder.current = case
        val intent = Intent(context, UiPreviewActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<UiPreviewActivity>(intent).use {
            instrumentation.waitForIdleSync()
            // 首帧合成需要时间，headless 模拟器上尤其明显。
            Thread.sleep(600L)
            val pixels = instrumentation.uiAutomation.takeScreenshot()
            assertTrue("截图 " + case + " 为空", pixels != null)
            val bitmap = pixels!!
            assertTrue(
                "截图 " + case + " 尺寸异常: " + bitmap.width + "x" + bitmap.height,
                bitmap.width >= 320 && bitmap.height >= 480,
            )
            val target = File(outDir, case + ".png")
            FileOutputStream(target).use { stream ->
                assertTrue("截图 " + case + " 写入失败", bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
            }
            assertTrue("截图 " + case + " 为空文件", target.length() > 0L)
        }
    }

    private companion object {
        val CASES = listOf(
            PreviewCaseHolder.CASE_BROWSE,
            PreviewCaseHolder.CASE_SEARCH,
            PreviewCaseHolder.CASE_EMPTY,
            PreviewCaseHolder.CASE_LOADING,
            PreviewCaseHolder.CASE_ERROR,
            PreviewCaseHolder.CASE_LOGIN,
        )
    }
}