package com.netdiskhub.app.ui

import java.io.OutputStream

/**
 * 用户选定的保存目标。
 *
 * 生产实现包住 SAF 的 ContentResolver；测试实现直接写内存或临时文件。
 * ViewModel 因此不认识 android.net.Uri，宿主 JVM 上也能验证下载与复制失败分支。
 */
fun interface SaveTarget {
    /** 打开写入流；返回 null 表示目标不可写。 */
    fun openOutputStream(): OutputStream?
}
