package com.netdiskhub.app.data

/**
 * 已加密会话数据的存取。
 *
 * 这一层只处理密文：它不知道里面是 token，也不解释内容。加解密由实现负责，
 * 因此调用方（[com.netdiskhub.app.ui.AppController]）永远拿不到可以直接落盘的明文。
 */
interface SessionStore {

    /** 保存。返回 false 表示没存成功，调用方不得当成已持久化。 */
    fun save(providerId: String, blob: ByteArray): Boolean

    /**
     * 是否存有该 Provider 的会话数据。
     *
     * 只做一次文件存在性判断，不读内容、不解密：启动时要用它决定是否显示
     * 「正在恢复」而不是先闪一下登录页，因此必须足够便宜。
     */
    fun exists(providerId: String): Boolean

    /** 读取。没有数据、或数据已无法解密时返回 null（后者按「本地不可恢复」处理）。 */
    fun load(providerId: String): ByteArray?

    /** 删除。重复删除必须安全。 */
    fun clear(providerId: String)
}

/**
 * 不落盘的实现。
 *
 * 用于测试与「该 Provider 不支持保存登录状态」的场景：save 当作成功但什么也不做，
 * load 永远没有数据。这样上层逻辑无需到处判空。
 */
object NoopSessionStore : SessionStore {

    override fun save(providerId: String, blob: ByteArray): Boolean = true

    override fun exists(providerId: String): Boolean = false

    override fun load(providerId: String): ByteArray? = null

    override fun clear(providerId: String) = Unit
}
