package ru.meshup.bandkey

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import rikka.shizuku.Shizuku

class MainActivity : Activity() {

    private lateinit var statusDot: TextView
    private lateinit var shizukuStatus: TextView
    private lateinit var shizukuDetail: TextView
    private lateinit var instructions: LinearLayout
    private lateinit var btnShizuku: Button
    private lateinit var btnPermission: Button
    private lateinit var btnGet: Button
    private lateinit var getStatus: TextView
    private lateinit var results: LinearLayout
    private lateinit var btnUpdates: Button
    private lateinit var updateStatus: TextView

    private val main = Handler(Looper.getMainLooper())
    private var connecting = false
    private var connected = false
    private var busy = false
    private var pendingUpdate: UpdateChecker.Release? = null

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { code, result ->
        if (code == REQ_SHIZUKU) {
            if (result != PackageManager.PERMISSION_GRANTED) connected = false
            refreshState()
        }
    }
    private val binderReceived = Shizuku.OnBinderReceivedListener { refreshState() }
    private val binderDead = Shizuku.OnBinderDeadListener {
        connected = false
        refreshState()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)
        applySystemBarInsets()
        bindViews()

        runCatching { Shizuku.addRequestPermissionResultListener(permissionListener) }
        runCatching { Shizuku.addBinderReceivedListenerSticky(binderReceived) }
        runCatching { Shizuku.addBinderDeadListener(binderDead) }

        btnShizuku.setOnClickListener { openShizuku() }
        btnPermission.setOnClickListener { requestShizukuPermission() }
        btnGet.setOnClickListener { loadKey() }
        btnUpdates.setOnClickListener { onUpdateClick() }
        updateStatus.text = "Версия ${BuildConfig.VERSION_NAME}"
        refreshState()
        refreshUpdates(manual = false)
    }

    override fun onResume() {
        super.onResume()
        refreshState()
    }

    override fun onDestroy() {
        runCatching { Shizuku.removeRequestPermissionResultListener(permissionListener) }
        runCatching { Shizuku.removeBinderReceivedListener(binderReceived) }
        runCatching { Shizuku.removeBinderDeadListener(binderDead) }
        MiFitnessAccess.disconnect()
        super.onDestroy()
    }

    /** Keeps the content below the status bar, notch and navigation bar. */
    private fun applySystemBarInsets() {
        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bars.left, bars.top + dp(4), bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun bindViews() {
        statusDot = findViewById(R.id.statusDot)
        shizukuStatus = findViewById(R.id.shizukuStatus)
        shizukuDetail = findViewById(R.id.shizukuDetail)
        instructions = findViewById(R.id.instructions)
        btnShizuku = findViewById(R.id.btnShizuku)
        btnPermission = findViewById(R.id.btnPermission)
        btnGet = findViewById(R.id.btnGet)
        getStatus = findViewById(R.id.getStatus)
        results = findViewById(R.id.results)
        btnUpdates = findViewById(R.id.btnUpdates)
        updateStatus = findViewById(R.id.updateStatus)
    }

    // ------------------------------------------------------------------ Shizuku ---

    private fun refreshState() {
        if (busy) return
        val installed = isShizukuInstalled()
        val alive = installed && MiFitnessAccess.binderAlive()
        val granted = alive && MiFitnessAccess.granted()

        when {
            !installed -> {
                setStatus(R.string.shizuku_missing, "Установи Shizuku и запусти его по инструкции ниже.", R.color.warning)
                instructions.visibility = View.VISIBLE
                btnShizuku.visibility = View.VISIBLE
                btnShizuku.text = getString(R.string.install_shizuku)
                btnPermission.visibility = View.GONE
                showGetButton(false)
            }
            !alive -> {
                setStatus(
                    R.string.shizuku_stopped,
                    "Открой Shizuku и запусти сервис: беспроводная отладка на Android 11+ или adb на компьютере.",
                    R.color.warning,
                )
                instructions.visibility = View.VISIBLE
                btnShizuku.visibility = View.VISIBLE
                btnShizuku.text = getString(R.string.open_shizuku)
                btnPermission.visibility = View.GONE
                showGetButton(false)
            }
            !granted -> {
                setStatus(
                    R.string.shizuku_denied,
                    "Нажми «Разрешить доступ» и подтверди запрос Shizuku для «Ключ браслета».",
                    R.color.warning,
                )
                instructions.visibility = View.VISIBLE
                btnShizuku.visibility = View.VISIBLE
                btnShizuku.text = getString(R.string.open_shizuku)
                btnPermission.visibility = View.VISIBLE
                showGetButton(false)
            }
            else -> {
                val uid = runCatching { Shizuku.getUid() }.getOrDefault(-1)
                val suffix = if (uid >= 0) " · uid $uid" else ""
                setStatus(
                    R.string.shizuku_connected,
                    if (connected) "Права ADB$suffix. Можно читать журналы Mi Fitness."
                    else "Проверяю соединение с сервисом Shizuku…",
                    if (connected) R.color.success else R.color.muted,
                )
                instructions.visibility = if (connected) View.GONE else View.VISIBLE
                btnShizuku.visibility = View.GONE
                btnPermission.visibility = View.GONE
                if (!connected && !connecting) verifyConnection()
                showGetButton(connected)
            }
        }
    }

    private fun verifyConnection() {
        connecting = true
        val uid = runCatching { Shizuku.getUid() }.getOrDefault(-1)
        MiFitnessAccess.connect(applicationContext) { ok ->
            connecting = false
            connected = ok
            if (ok) {
                val suffix = if (uid >= 0) " · uid $uid" else ""
                setStatus(
                    R.string.shizuku_connected,
                    "Права ADB$suffix. Можно читать журналы Mi Fitness.",
                    R.color.success,
                )
                instructions.visibility = View.GONE
            } else {
                setStatus(
                    R.string.shizuku_denied,
                    "Не удалось открыть сервис Shizuku. Перезапусти Shizuku и повтори.",
                    R.color.warning,
                )
                instructions.visibility = View.VISIBLE
            }
            showGetButton(ok)
        }
    }

    private fun requestShizukuPermission() {
        runCatching { Shizuku.requestPermission(REQ_SHIZUKU) }
            .onFailure {
                toast("Shizuku не ответил. Запусти его и повтори.")
            }
    }

    private fun openShizuku() {
        if (isShizukuInstalled()) {
            val launch = packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
            if (launch != null && runCatching { startActivity(launch) }.isSuccess) return
        }
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SHIZUKU_SITE)))
        }.onFailure { toast("Не удалось открыть сайт Shizuku.") }
    }

    private fun isShizukuInstalled(): Boolean =
        runCatching { packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0) }.isSuccess

    private fun setStatus(statusRes: Int, detail: String, colorRes: Int) {
        shizukuStatus.setText(statusRes)
        shizukuDetail.text = detail
        statusDot.setTextColor(getColor(colorRes))
    }

    private fun showGetButton(show: Boolean) {
        btnGet.visibility = if (show && !busy) View.VISIBLE else View.GONE
    }

    // --------------------------------------------------------------- key reading ---

    private fun loadKey() {
        if (busy) return
        busy = true
        btnGet.isEnabled = false
        getStatus.text = "Читаю журналы Mi Fitness через Shizuku…"
        results.removeAllViews()
        Thread {
            val windows = runCatching { MiFitnessAccess.readKeyWindows() }.getOrDefault(emptyList())
            val candidates = MiFitnessParser.parse(windows)
            main.post {
                busy = false
                btnGet.isEnabled = true
                if (candidates.isEmpty()) {
                    getStatus.text = if (windows.isEmpty()) {
                        "В журналах Mi Fitness ключ не найден. Открой Mi Fitness, подключи браслет и повтори."
                    } else {
                        "Ключ не найден в прочитанных файлах."
                    }
                    return@post
                }
                getStatus.text = "Найдено: ${candidates.size}. Ключ показывается только на экране."
                renderCandidates(candidates)
            }
        }.start()
    }

    private fun renderCandidates(candidates: List<MiFitnessParser.Candidate>) {
        results.removeAllViews()
        candidates.forEachIndexed { index, candidate ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = getDrawable(R.drawable.card_bg)
                setPadding(dp(16), dp(14), dp(16), dp(14))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(if (index == 0) 12 else 8) }
            }
            card.addView(titleView(candidate))
            card.addView(infoRow("Device ID", candidate.did ?: "—", candidate.did))
            card.addView(keyRow(candidate.key))
            if (!candidate.phoneId.isNullOrBlank()) card.addView(infoRow("phoneId", candidate.phoneId, candidate.phoneId))
            if (!candidate.mac.isNullOrBlank()) card.addView(infoRow("MAC", candidate.mac, candidate.mac))
            card.addView(infoRow("Источник", candidate.source, null, small = true))
            results.addView(card)
        }
    }

    private fun titleView(candidate: MiFitnessParser.Candidate): TextView =
        TextView(this).apply {
            text = candidate.name ?: "Браслет"
            setTextColor(getColor(R.color.text))
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
        }

    private fun infoRow(label: String, value: String, copyValue: String?, small: Boolean = false): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, 0)
            addView(TextView(this@MainActivity).apply {
                text = label
                setTextColor(getColor(R.color.muted))
                textSize = 12f
            })
            val line = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, dp(2), 0, 0)
            }
            line.addView(TextView(this@MainActivity).apply {
                text = value
                setTextColor(getColor(R.color.text))
                textSize = if (small) 13f else 16f
                typeface = Typeface.MONOSPACE
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (copyValue != null) {
                line.addView(smallButton("Копировать") { copy(label, copyValue) })
            }
            addView(line)
        }

    private fun keyRow(key: String): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, 0)
            addView(TextView(this@MainActivity).apply {
                text = "Ключ сопряжения"
                setTextColor(getColor(R.color.muted))
                textSize = 12f
            })
            val line = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, dp(2), 0, 0)
            }
            var visible = false
            val value = TextView(this@MainActivity).apply {
                text = mask(key)
                setTextColor(getColor(R.color.text))
                textSize = 16f
                typeface = Typeface.MONOSPACE
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            line.addView(value)
            line.addView(smallButton("Показать") {
                visible = !visible
                value.text = if (visible) key else mask(key)
            })
            line.addView(smallButton("Копировать") { copy("Ключ сопряжения", key) })
            addView(line)
        }

    private fun smallButton(text: String, onClick: () -> Unit): Button =
        Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            this.text = text
            setTextColor(getColor(R.color.accent))
            textSize = 13f
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener { onClick() }
        }

    // ----------------------------------------------------------------- updates ---

    private fun refreshUpdates(manual: Boolean) {
        btnUpdates.isEnabled = false
        if (manual) updateStatus.text = "Проверяю обновления…"
        UpdateChecker.check(applicationContext) { result ->
            btnUpdates.isEnabled = true
            result.onSuccess { release ->
                if (release == null) {
                    pendingUpdate = null
                    btnUpdates.text = getString(R.string.check_updates)
                    updateStatus.text = "Версия ${BuildConfig.VERSION_NAME} · обновлений нет"
                } else {
                    pendingUpdate = release
                    btnUpdates.text = "Обновить до ${release.version}"
                    updateStatus.text = "Доступна версия ${release.version}"
                }
            }.onFailure {
                if (manual) updateStatus.text = "Не удалось проверить обновления: ${it.message ?: "нет сети"}"
                else updateStatus.text = "Версия ${BuildConfig.VERSION_NAME}"
            }
        }
    }

    private fun onUpdateClick() {
        val release = pendingUpdate
        if (release == null) {
            refreshUpdates(manual = true)
            return
        }
        if (!packageManager.canRequestPackageInstalls()) {
            toast("Разреши установку из этого источника и нажми кнопку ещё раз")
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
                )
            }
            return
        }
        btnUpdates.isEnabled = false
        updateStatus.text = "Скачиваю ${release.version}…"
        UpdateChecker.download(
            applicationContext,
            release,
            onProgress = { percent ->
                main.post { updateStatus.text = "Скачиваю ${release.version}: $percent%" }
            },
            callback = { result ->
                main.post {
                    btnUpdates.isEnabled = true
                    result.onSuccess { file ->
                        updateStatus.text = "SHA-256 совпал. Открываю установщик…"
                        runCatching { UpdateChecker.install(this, file) }
                            .onFailure { updateStatus.text = "Не удалось открыть установщик." }
                    }.onFailure { error ->
                        updateStatus.text = "Не удалось скачать: ${error.message ?: "ошибка сети"}"
                    }
                }
            },
        )
    }

    // ------------------------------------------------------------------ helpers ---

    private fun copy(label: String, value: String) {
        val manager = getSystemService(ClipboardManager::class.java)
        manager.setPrimaryClip(ClipData.newPlainText(label, value))
        toast("$label скопирован")
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    private fun mask(key: String): String = "•".repeat(28) + key.takeLast(4)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val REQ_SHIZUKU = 101
        const val SHIZUKU_SITE = "https://shizuku.rikka.app/download/"
    }
}