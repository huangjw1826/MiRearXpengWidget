package com.mirear.xpengwidget

import android.content.Context
import androidx.appcompat.app.AlertDialog

/** Exercises the same selection and rollback flow without opening any system files. */
internal class CardRehearsal(private val context: Context) : CardStore {
    private val prefs = context.getSharedPreferences("sample_cards", Context.MODE_PRIVATE)
    private val bridge = CardBridge(this)

    override fun ids() = setOf("示例天气", "示例日历")
    override fun read(id: String) = if (id in ids()) prefs.getString(id, id) else null
    override fun replace(id: String, expected: String, value: String) =
        read(id) == expected && prefs.edit().putString(id, value).commit()

    override fun backup(): CardBackup? {
        val id = prefs.getString("selected", null) ?: return null
        return CardBackup(id, prefs.getString("original", null).orEmpty(),
            prefs.getString("replacement", null).orEmpty())
    }

    override fun save(value: CardBackup?) = prefs.edit()
        .putString("selected", value?.id).putString("original", value?.original)
        .putString("replacement", value?.replacement).commit()

    fun show() {
        val previous = backup()
        val dialog = AlertDialog.Builder(context).setTitle("模拟选卡 · 不修改系统")
            .setNegativeButton("取消", null)
        if (previous == null) {
            val cards = bridge.choices().toTypedArray()
            dialog.setItems(cards) { _, index ->
                val id = cards[index]
                AlertDialog.Builder(context).setTitle("借用$id？")
                    .setMessage("模拟期间原内容会被替换，可在此恢复。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("备份并模拟替换") { _, _ ->
                        report(bridge.install(id, "小鹏车控示例"), "已模拟替换$id")
                    }.show()
            }
        } else {
            dialog.setMessage("已备份：${previous.id}\n当前内容：${read(previous.id)}")
                .setPositiveButton("恢复示例卡片") { _, _ -> report(bridge.restore(), "已恢复示例卡片") }
        }
        dialog.show()
    }

    private fun report(ok: Boolean, message: String) {
        AlertDialog.Builder(context).setMessage(if (ok) message else "校验失败，操作已停止")
            .setPositiveButton("知道了", null).show()
    }
}
