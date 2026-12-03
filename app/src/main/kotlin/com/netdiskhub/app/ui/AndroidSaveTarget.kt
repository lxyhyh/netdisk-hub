package com.netdiskhub.app.ui

import android.content.ContentResolver
import android.net.Uri
import java.io.OutputStream

/** 生产实现的保存目标：用户通过系统文件选择器给出的 SAF Uri。 */
class AndroidSaveTarget(
    private val resolver: ContentResolver,
    private val uri: Uri,
) : SaveTarget {

    override fun openOutputStream(): OutputStream? = resolver.openOutputStream(uri, "wt")
}
