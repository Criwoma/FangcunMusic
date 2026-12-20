package com.fangcun.music.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.fangcun.music.R
import com.fangcun.music.data.MusicRepository
import com.fangcun.music.model.Song
import com.fangcun.music.player.MusicService
import com.fangcun.music.player.PlayMode
import com.fangcun.music.player.PlaylistManager

/**
 * iPod 主界面（照抄经典 iPod 主菜单，浅色，适配目标设备方屏 368×448）：
 * - 顶部银灰标题栏「iPod」居中；下方菜单列表（白底、黑色行文字、右侧灰色箭头 ›、
 *   底部细分割线、按压蓝色高亮白字）——与真 iPod 主菜单一致的观感；
 * - 菜单项：音乐（歌曲列表子视图）/ 随机播放（开启随机并切歌）/ 设置 / 正在播放 /
 *   退出 iPod（回到 WMD3 播放页并关闭 iPod 页面）；
 * - 歌曲列表子视图为 RecyclerView 虚拟化（0.10.1：替代逐行 addView 进 LinearLayout，
 *   几百首歌时只构建可见行；行观感由 item_ipod_song 定义，右侧补时长），
 *   首行「‹ 返回」回主菜单（本页无转盘，用列表行导航）。
 */
class IpodHomeActivity : AppCompatActivity() {
    override fun finish() {
        super.finish()
        exitAnim()
    }

    companion object {
        /** 静态引用：供「退出 iPod」统一关闭两个 iPod 页面（finishAll 惯用法） */
        private var instance: IpodHomeActivity? = null
    }

    private lateinit var titleBar: TextView
    private lateinit var menuList: LinearLayout
    private lateinit var menuScroll: ScrollView

    /** 歌曲列表子视图：RecyclerView 虚拟化（仅歌曲列表模式可见） */
    private lateinit var songListView: RecyclerView
    private lateinit var songAdapter: IpodSongAdapter

    /** 歌曲列表缓存：首次进入子视图时扫描，之后复用（MediaStore 扫描开销较大） */
    private var songs: List<Song> = emptyList()
    private var songsLoaded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterAnim()
        instance = this
        setContentView(R.layout.activity_ipod_home)

        titleBar = findViewById(R.id.text_ipod_home_title)
        menuList = findViewById(R.id.ipod_home_menu)
        menuScroll = findViewById(R.id.ipod_menu_scroll)
        songListView = findViewById(R.id.ipod_song_list)

        // 歌曲列表虚拟化：LinearLayoutManager 垂直排列，行由 IpodSongAdapter 复用
        songAdapter = IpodSongAdapter(
            onBack = { showRootMenu() },
            onPlay = { position -> playSong(position) }
        )
        songListView.layoutManager = LinearLayoutManager(this)
        songListView.adapter = songAdapter

        showRootMenu()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** 主菜单：照抄经典 iPod 主菜单的条目与顺序观感（切回 ScrollView 菜单模式） */
    private fun showRootMenu() {
        titleBar.setText(R.string.ipod_home_title)
        songListView.visibility = View.GONE
        menuScroll.visibility = View.VISIBLE
        menuList.removeAllViews()
        // 音乐（歌曲列表子视图）
        addRow(getString(R.string.ipod_menu_music), chevron = true) { showSongList() }
        // 正在播放
        addRow(getString(R.string.ipod_menu_now_playing), chevron = true) { openNowPlaying() }
        // 随机播放
        addRow(getString(R.string.ipod_menu_shuffle), chevron = true) { enableShuffle() }
        // 设置
        addRow(getString(R.string.ipod_menu_settings), chevron = true) { openSettings() }
        // 0.11.4：均衡器直达，免得多绕一层
        addRow("均衡器", chevron = true) {
            startActivity(Intent(this, EqActivity::class.java))
        }
        // 退出 iPod
        addRow(getString(R.string.ipod_menu_exit), chevron = false) { exitToWmd3() }
    }

    /** 歌曲列表子视图：‹ 返回 + 全部歌曲（RecyclerView 虚拟化，点击即播放并进入 iPod 播放页） */
    private fun showSongList() {
        titleBar.setText(R.string.ipod_songs_title)
        menuScroll.visibility = View.GONE
        songListView.visibility = View.VISIBLE
        if (!songsLoaded) {
            songs = MusicRepository(this).scanSongs()
            songsLoaded = true
        }
        // 空列表也是一种结果：适配器会在「‹ 返回」后追加一行「没有找到音乐文件」占位
        songAdapter.submit(songs)
    }

    /** 点击歌曲：设置播放列表与起始索引 → 发送播放指令 → 进入 iPod 播放页 */
    private fun playSong(index: Int) {
        PlaylistManager.set(songs, index)
        MusicService.send(this, MusicService.ACTION_PLAY)
        startActivity(Intent(this, IpodPlayerActivity::class.java))
    }

    /** 正在播放：有当前曲目时进入 iPod 播放页，否则提示 */
    private fun openNowPlaying() {
        if (PlaylistManager.current == null) {
            Toast.makeText(this, R.string.no_songs, Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(Intent(this, IpodPlayerActivity::class.java))
    }

    /** 随机播放：切到随机模式并立即换一首 */
    private fun enableShuffle() {
        PlaylistManager.mode = PlayMode.SHUFFLE
        MusicService.send(this, MusicService.ACTION_NEXT)
        Toast.makeText(this, getString(R.string.ipod_menu_shuffle), Toast.LENGTH_SHORT).show()
    }

    /** 设置：打开应用设置页（WMD3 风格） */
    private fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    /**
     * 退出 iPod：回到 WMD3 播放页，并把 iPod 两个页面都 finish
     * （companion 静态引用 finishAll() 惯用法：PlayerActivity 为 singleTask，回到即恢复）
     */
    private fun exitToWmd3() {
        startActivity(com.fangcun.music.player.PlayerRouter.intent(this)); enterAnim()
        finishAll()
    }

    /** 统一关闭 iPod 两个页面（播放页可能未打开，静态引用为空则跳过） */
    private fun finishAll() {
        IpodPlayerActivity.instance?.finish()
        finish()
    }

    /**
     * 添加一行菜单项（主菜单模式专用，歌曲列表已改 RecyclerView 虚拟化）：
     * 白底、黑色文字、右侧灰色箭头 ›、底部细分割线；
     * 按压态 = 高亮蓝底 + 白字（经典 iPod 选中观感），单行省略
     */
    private fun addRow(label: String, chevron: Boolean, onClick: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rowBackground()
            setPadding(dp(14), 0, dp(14), 0)
            setOnClickListener { onClick() }
        }
        val labelView = TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(rowTextColors())
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
        }
        row.addView(labelView)
        if (chevron) {
            val arrow = TextView(this).apply {
                text = "›"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setTextColor(ContextCompat.getColor(context, R.color.ipod_chevron))
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(16), dp(38))
            }
            row.addView(arrow)
        }
        menuList.addView(
            row,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38))
        )
        // 底部细分割线（经典 iPod 列表分隔）
        val divider = View(this).apply {
            setBackgroundColor(ContextCompat.getColor(context, R.color.ipod_divider))
        }
        menuList.addView(
            divider,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
        )
    }

    /** 行按压态背景：按下=高亮蓝，其余=透明 */
    private fun rowBackground(): Drawable {
        val pressed = ColorDrawable(ContextCompat.getColor(this, R.color.ipod_highlight))
        val normal = ColorDrawable(ContextCompat.getColor(this, android.R.color.transparent))
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(intArrayOf(), normal)
        }
    }

    /** 行文字颜色：按下=白色（蓝底白字），其余=正文近黑 */
    private fun rowTextColors(): ColorStateList {
        val colors = intArrayOf(
            ContextCompat.getColor(this, android.R.color.white),
            ContextCompat.getColor(this, R.color.ipod_text_primary)
        )
        val states = arrayOf(
            intArrayOf(android.R.attr.state_pressed),
            intArrayOf()
        )
        return ColorStateList(states, colors)
    }

    /** dp → px */
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
