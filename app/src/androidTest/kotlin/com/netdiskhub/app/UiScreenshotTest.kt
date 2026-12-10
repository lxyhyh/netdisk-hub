package com.netdiskhub.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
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
 * 截图写两个地方：
 * - 应用内部目录，用于本测试自己的存在性与尺寸断言；
 * - 系统相册（MediaStore，Pictures/NetdiskHub/），因为 connectedAndroidTest 结束后
 *   Gradle 会卸载被测包并清掉应用数据，内部目录的文件活不到 CI 拉取那一步。
 * 相册里的副本不属于任何包，卸载后仍在，CI 用 adb pull 直接取。
 */
@RunWith(AndroidJUnit4::class)
class UiScreenshotTest {

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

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
        val intent = Intent(context, UiPreviewActivity::class.java)
            .putExtra(UiPreviewActivity.EXTRA_CASE, case)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<UiPreviewActivity>(intent).use {
            instrumentation.waitForIdleSync()
            // 首帧合成需要时间，headless 模拟器上尤其明显。
            Thread.sleep(600L)
            val bitmap = instrumentation.uiAutomation.takeScreenshot()
            assertTrue("截图 " + case + " 为空", bitmap != null)
            assertTrue(
                "截图 " + case + " 尺寸异常: " + bitmap.width + "x" + bitmap.height,
                bitmap.width >= 320 && bitmap.height >= 480,
            )
            val internal = File(outDir, case + ".png")
            FileOutputStream(internal).use { stream ->
                assertTrue("截图 " + case + " 写入失败", bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
            }
            assertTrue("截图 " + case + " 为空文件", internal.length() > 0L)
            exportToGallery(context, case, bitmap)
        }
    }

    /** 导出到系统相册：这是连接测试结束后仍然存在的那份副本。 */
    private fun exportToGallery(context: Context, case: String, bitmap: Bitmap) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, case + ".png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, GALLERY_DIR)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri: Uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw AssertionError("无法在相册里创建 " + case + ".png")
        val out = resolver.openOutputStream(uri)
            ?: throw AssertionError("无法写入相册副本 " + case + ".png")
        out.use { stream ->
            assertTrue("相册副本压缩失败", bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }

    private companion object {
        const val GALLERY_DIR = "Pictures/NetdiskHub"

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
