package com.mirear.xpengwidget

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

/**
 * 下拉控制中心快捷磁贴：一键将小鹏汽车小组件推送到小米 17 Pro 妙享背屏。
 */
class RearWidgetTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = if (ShizukuRearBridge.hasShizukuPermission()) {
                Tile.STATE_INACTIVE
            } else {
                Tile.STATE_UNAVAILABLE
            }
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        ShizukuRearBridge.launchRearWidgetActivity(applicationContext) { ok, msg ->
            mainExecutor.execute {
                qsTile?.apply {
                    state = if (ok) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                    updateTile()
                }
                Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
