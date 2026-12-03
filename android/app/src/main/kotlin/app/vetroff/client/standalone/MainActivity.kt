package app.vetroff.client.standalone

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import app.vetroff.client.core.ConnectionStatus
import app.vetroff.client.core.Profile
import app.vetroff.client.core.Profiles
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.Subscription
import app.vetroff.client.core.SubscriptionImport
import org.json.JSONException
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private enum class Page(val title: String, val icon: String) {
        HOME("Главная", "⏻"), PRIVACY("Приватность", "◇"), SETTINGS("Настройки", "⚙"), PROFILES("Профили", "")
    }

    private lateinit var profiles: ProfileStore
    private lateinit var root: LinearLayout
    private lateinit var palette: Palette
    private var page = Page.HOME
    private var pendingProfile: String? = null
    private var launching = false
    private var loadingSubscription = false
    private val worker = Executors.newSingleThreadExecutor()

    private val display by lazy { getSharedPreferences("display", MODE_PRIVATE) }
    private val events = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            launching = false
            render()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val dark = when (display.getInt("theme", 0)) {
            1 -> false
            2 -> true
            else -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
        if (!dark) setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(savedInstanceState)
        palette = if (dark) Palette.DARK else Palette.LIGHT
        if (!dark && Build.VERSION.SDK_INT < 35) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        window.statusBarColor = palette.background
        window.navigationBarColor = palette.background
        if (Build.VERSION.SDK_INT >= 30) {
            val flags = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (dark) 0 else flags, flags)
        }
        profiles = ProfileStore(this)
        page = Page.entries.firstOrNull { it.name == savedInstanceState?.getString("page") } ?: Page.HOME
        pendingProfile = savedInstanceState?.getString("pendingProfile")
        root = column().apply {
            setBackgroundColor(palette.background)
            setOnApplyWindowInsetsListener { view, insets ->
                if (Build.VERSION.SDK_INT >= 35) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                }
                insets
            }
        }
        setContentView(root)
        if (savedInstanceState == null) importShared(intent)
    }

    override fun onStart() {
        super.onStart()
        launching = false
        val filter = IntentFilter(TunnelService.STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(events, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(events, filter)
        render()
    }

    override fun onStop() {
        unregisterReceiver(events)
        super.onStop()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        importShared(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pendingProfile", pendingProfile)
        outState.putString("page", page.name)
        super.onSaveInstanceState(outState)
    }

    override fun onBackPressed() {
        if (page == Page.HOME) super.onBackPressed() else open(Page.HOME)
    }

    private fun open(destination: Page) {
        page = destination
        render()
    }

    private fun render() {
        root.removeAllViews()
        val state = profiles.read()
        val status = TunnelService.status
        val busy = launching || status.isBusy
        val editable = !busy && !status.isActive && !loadingSubscription
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(12), 0)
        }
        if (page == Page.PROFILES) header.addView(action("‹", "Назад") { open(Page.HOME) }, fixed(48, 48))
        if (page == Page.HOME) {
            header.addView(ImageView(this).apply { setImageResource(applicationInfo.icon) },
                fixed(28, 28).apply { marginEnd = dp(8) })
        }
        val heading = if (page == Page.HOME) "VetrOFF" else page.title
        header.addView(label(heading, 20, palette.text, true).apply { gravity = Gravity.CENTER_VERTICAL },
            LinearLayout.LayoutParams(0, dp(54), 1f))
        if (page == Page.HOME) {
            header.addView(label("0.4.0", 12, palette.muted))
            header.addView(action("⋯", "Диагностика", ::showLog), fixed(48, 48))
        }
        if (page == Page.HOME || page == Page.PROFILES) {
            header.addView(action("+", "Добавить профиль", ::addMenu).apply { isEnabled = editable }, fixed(48, 48))
        }
        root.addView(header)

        val content = column().apply { setPadding(dp(20), dp(12), dp(20), dp(20)) }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        when (page) {
            Page.HOME -> home(content, state.selected, status, busy, editable)
            Page.PROFILES -> showProfiles(content, state.entries, state.selectedId, state.subscriptions, editable)
            Page.PRIVACY -> {
                section(content, "Маршрутизация")
                content.addView(row("Приложения вне VPN", "Исключения для выбранных приложений", editable, ::routingDialog))
            }
            Page.SETTINGS -> {
                section(content, "Приложение")
                content.addView(row("Оформление", themeLabels[display.getInt("theme", 0)], true, ::themeDialog))
                gap(content, 8)
                content.addView(row("Журнал подключения", "Состояние и ошибки VPN", true, ::showLog))
            }
        }
        if (page != Page.PROFILES) root.addView(navigation())
    }

    private fun home(content: LinearLayout, selected: Profile?, status: ConnectionStatus, busy: Boolean, editable: Boolean) {
        if (selected == null && !status.isActive) {
            content.gravity = Gravity.CENTER
            content.addView(powerIcon(palette.accent), fixed(64, 64))
            gap(content, 20)
            content.addView(label("Добавьте профиль, чтобы подключиться", 19, palette.text, true).centered())
            gap(content, 12)
            content.addView(button("Добавить профиль", editable, ::addMenu))
            return
        }
        content.addView(row(selected?.name ?: "Профили", selected?.protocol?.label.orEmpty(), true) { open(Page.PROFILES) })
        gap(content, 30)
        val ready = status == ConnectionStatus.READY
        val actionName = when {
            launching || status == ConnectionStatus.STARTING -> "Подключение…"
            status == ConnectionStatus.STOPPING -> "Отключение…"
            ready -> "Отключить"
            else -> "Подключить"
        }
        val color = when {
            busy -> Color.rgb(242, 184, 75)
            ready -> Color.rgb(76, 175, 80)
            status == ConnectionStatus.FAILED -> Color.rgb(211, 47, 47)
            else -> palette.indicator
        }
        val text = when {
            busy || ready -> Color.rgb(14, 30, 21)
            status == ConnectionStatus.FAILED -> Color.WHITE
            else -> palette.accent
        }
        val power = column().apply {
            gravity = Gravity.CENTER
            background = shape(color, 100)
            elevation = dp(4).toFloat()
            contentDescription = actionName
            stateDescriptionCompat(this, statusText(status))
            isEnabled = !busy && !loadingSubscription && (ready || selected != null)
            addView(powerIcon(text), fixed(46, 46))
            gap(this, 12)
            addView(label(actionName, 16, text, true).centered())
            setOnClickListener {
                if (ready) startService(Intent(this@MainActivity, TunnelService::class.java).setAction(TunnelService.STOP))
                else selected?.let { requestVpn(it.id) }
            }
        }
        content.addView(power, fixed(176, 176).apply { gravity = Gravity.CENTER_HORIZONTAL })
        gap(content, 16)
        content.addView(label(statusText(status), 15,
            if (status == ConnectionStatus.FAILED) palette.error else palette.muted).centered())
        gap(content, 8)
        if (ready || status == ConnectionStatus.FAILED) {
            content.addView(button(if (ready) "Диагностика" else "Журнал подключения", true, ::showLog))
        }
    }

    private fun showProfiles(content: LinearLayout, entries: List<Profile>, selectedId: String,
                             subscriptions: List<Subscription>, editable: Boolean) {
        for (profile in entries) {
            val selected = profile.id == selectedId
            val tile = row(profile.name, profile.protocol.label + if (selected) " · Выбран" else "", editable) {
                update { it.copy(selectedId = profile.id) }
                open(Page.HOME)
            }
            if (editable && profile.subscription.isEmpty()) tile.setOnLongClickListener {
                AlertDialog.Builder(this).setTitle(profile.name)
                    .setItems(arrayOf("Редактировать", "Удалить")) { _, choice ->
                        if (choice == 0) profileDialog(profile) else confirm("Удалить профиль?", profile.name) {
                            update { it.delete(profile.id) }
                        }
                    }.show()
                true
            }
            content.addView(tile)
            gap(content, 8)
        }
        if (entries.isEmpty()) content.addView(button("Добавить профиль", editable, ::addMenu))
        gap(content, 16)
        section(content, "Подписки")
        for (subscription in subscriptions) {
            content.addView(row(subscription.name, "Управление подпиской", editable) {
                AlertDialog.Builder(this).setTitle(subscription.name).setItems(arrayOf("Обновить", "Удалить")) { _, choice ->
                    if (choice == 0) refresh(subscription) else confirm("Удалить подписку и её профили?", subscription.name) {
                        update { it.deleteSubscription(subscription.id) }
                    }
                }.show()
            })
            gap(content, 8)
        }
        content.addView(button(if (loadingSubscription) "Загрузка…" else "Добавить подписку", editable) { subscriptionDialog() })
    }

    private fun navigation(): View = LinearLayout(this).apply {
        background = shape(palette.surface, 28)
        layoutParams = LinearLayout.LayoutParams(-1, dp(67)).apply {
            setMargins(dp(16), dp(4), dp(16), dp(10))
        }
        for (destination in listOf(Page.HOME, Page.PRIVACY, Page.SETTINGS)) {
            addView(column().apply {
                gravity = Gravity.CENTER
                isSelected = page == destination
                val color = if (isSelected) palette.accent else palette.muted
                addView(label(destination.icon, 22, color).centered().apply {
                    if (isSelected) background = shape(palette.indicator, 18)
                }, fixed(60, 30))
                addView(label(destination.title, 12, color, isSelected).centered())
                setOnClickListener { open(destination) }
                contentDescription = destination.title
            }, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    private fun addMenu() {
        AlertDialog.Builder(this).setTitle("Добавить профиль")
            .setItems(arrayOf("Из буфера обмена", "Ввести вручную", "Подписка по ссылке")) { _, index ->
                when (index) {
                    0 -> importText(clipboard().orEmpty())
                    1 -> profileDialog()
                    2 -> subscriptionDialog()
                }
            }.show()
    }

    private fun importShared(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND || TunnelService.status.isActive || loadingSubscription) return
        intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.let { importText(it.toString()) }
    }

    private fun importText(raw: String) {
        val value = raw.trim()
        if (value.length <= 65536 && SubscriptionImport.acceptsUrl(value)) {
            subscriptionDialog(value)
            return
        }
        val entries = SubscriptionImport.parse(value)
        if (entries.isEmpty()) {
            toast("Формат профиля не распознан.")
            return
        }
        confirm("Импорт профилей", "Профилей к импорту: ${entries.size}", "Импортировать") {
            update { it.importEntries(entries) }
        }
    }

    private fun profileDialog(profile: Profile? = null) {
        val form = form()
        val name = field(form, "Название", profile?.name.orEmpty())
        val protocols = Protocol.entries
        val selector = Spinner(this).apply {
            contentDescription = "Протокол"
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item, protocols.map { it.label })
                .apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            setSelection(profile?.protocol?.ordinal ?: 0)
        }
        form.addView(selector)
        val link = field(form, "Ссылка или конфигурация", profile?.link.orEmpty(), secret = true, multiline = true)
        selector.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) {
                link.hint = hint(protocols[position])
                link.error = null
            }
            override fun onNothingSelected(parent: AdapterView<*>) = Unit
        }
        form.addView(button("Вставить из буфера", true) { clipboard()?.let(link::setText) })
        val dialog = formDialog(if (profile == null) "Добавить профиль" else "Изменить профиль", form, "Сохранить") {
            val protocol = protocols[selector.selectedItemPosition]
            val address = link.text.toString().trim()
            if (!protocol.accepts(address)) {
                link.error = hint(protocol)
                false
            } else {
                val title = name.text.toString().trim().ifEmpty { protocol.label }
                update { it.save(profile?.id, title, protocol, address) }
                true
            }
        }
        dialog.show()
    }

    private fun subscriptionDialog(url: String = "") {
        val form = form()
        val name = field(form, "Название", "")
        val address = field(form, "HTTPS-ссылка на подписку", url, secret = true)
        formDialog("Добавить подписку", form, "Загрузить") {
            val source = address.text.toString().trim()
            if (source.length > 65536 || !SubscriptionImport.acceptsUrl(source)) {
                address.error = "Нужна корректная HTTPS-ссылка."
                false
            } else {
                refresh(Subscription(UUID.randomUUID().toString(),
                    name.text.toString().trim().ifEmpty { "Подписка" }, source))
                true
            }
        }.show()
    }

    private fun refresh(subscription: Subscription) {
        if (loadingSubscription) return
        loadingSubscription = true
        render()
        worker.execute {
            val entries = runCatching { SubscriptionImport.fetch(subscription.url) }.getOrNull()
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                loadingSubscription = false
                if (entries == null) {
                    toast("Не удалось загрузить совместимые профили.")
                    render()
                } else {
                    update { it.update(subscription, entries) }
                    toast("Загружено профилей: ${entries.size}")
                }
            }
        }
    }

    private fun routingDialog() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != packageName }.distinctBy { it.activityInfo.packageName }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase() }
        val packages = profiles.bypassPackages().toMutableSet()
        AlertDialog.Builder(this).setTitle("Приложения вне VPN")
            .setMultiChoiceItems(apps.map { it.loadLabel(packageManager) }.toTypedArray(),
                BooleanArray(apps.size) { apps[it].activityInfo.packageName in packages }) { _, index, enabled ->
                val name = apps[index].activityInfo.packageName
                if (enabled) packages.add(name) else packages.remove(name)
            }.setNegativeButton("Отмена", null)
            .setPositiveButton("Сохранить") { _, _ -> profiles.setBypassPackages(packages) }.show()
    }

    private fun themeDialog() {
        AlertDialog.Builder(this).setTitle("Оформление")
            .setSingleChoiceItems(themeLabels, display.getInt("theme", 0)) { dialog, selected ->
                display.edit().putInt("theme", selected).apply()
                dialog.dismiss()
                recreate()
            }.setNegativeButton("Отмена", null).show()
    }

    private fun requestVpn(id: String) {
        pendingProfile = id
        val permission = VpnService.prepare(this)
        if (permission == null) startTunnel() else startActivityForResult(permission, VPN_PERMISSION)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == VPN_PERMISSION) {
            if (resultCode == RESULT_OK) startTunnel() else pendingProfile = null
        }
    }

    private fun startTunnel() {
        val id = pendingProfile ?: return
        pendingProfile = null
        try {
            startForegroundService(Intent(this, TunnelService::class.java).putExtra(TunnelService.PROFILE, id))
            launching = true
        } catch (_: IllegalStateException) {
            toast("Android не разрешил запуск VPN.")
        } catch (_: SecurityException) {
            toast("Android не разрешил запуск VPN.")
        }
        render()
    }

    private fun showLog() {
        AlertDialog.Builder(this).setTitle("Журнал подключения").setMessage(TunnelLog.text())
            .setPositiveButton("Закрыть", null).show()
    }

    private fun update(change: (Profiles) -> Profiles) {
        try {
            profiles.update(change)
            render()
        } catch (_: JSONException) {
            toast("Не удалось сохранить профили.")
        }
    }

    private fun confirm(title: String, message: String, positive: String = "Удалить", apply: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message).setNegativeButton("Отмена", null)
            .setPositiveButton(positive) { _, _ -> apply() }.show()
    }

    private fun formDialog(title: String, form: View, positive: String, submit: () -> Boolean): AlertDialog =
        AlertDialog.Builder(this).setTitle(title).setView(form).setNegativeButton("Отмена", null)
            .setPositiveButton(positive, null).create().apply {
                setOnShowListener {
                    getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (submit()) dismiss() }
                }
            }

    private fun form() = column().apply { setPadding(dp(20), 0, dp(20), 0) }

    private fun field(form: LinearLayout, prompt: String, value: String, secret: Boolean = false,
                      multiline: Boolean = false) = EditText(this).apply {
        hint = prompt
        setSingleLine(!multiline)
        if (secret) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or (if (multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
            transformationMethod = PasswordTransformationMethod.getInstance()
        }
        if (multiline) maxLines = 5
        setText(value)
        form.addView(this)
    }

    private fun row(title: String, description: String, enabled: Boolean, click: () -> Unit) = column().apply {
        background = shape(palette.surface, 20)
        minimumHeight = dp(66)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        addView(label(title, 17, palette.text, true))
        if (description.isNotEmpty()) addView(label(description, 13, palette.muted))
        setOnClickListener { click() }
        isEnabled = enabled
    }

    private fun section(parent: LinearLayout, title: String) {
        parent.addView(label(title, 16, palette.accent, true))
        gap(parent, 10)
    }

    private fun statusText(status: ConnectionStatus): String = when (status) {
        ConnectionStatus.IDLE -> "Отключено"
        ConnectionStatus.STARTING -> "Подключение…"
        ConnectionStatus.READY -> "Туннель запущен"
        ConnectionStatus.STOPPING -> "Отключение…"
        ConnectionStatus.FAILED -> "Не удалось запустить VPN"
    }

    private fun hint(protocol: Protocol): String = when (protocol) {
        Protocol.VETROFF -> "Ссылка vetroff://"
        Protocol.NAIVE -> "Ссылка naive+https:// или naive+quic://"
        Protocol.SUDOKU -> "Ссылка sudoku://"
        Protocol.HYSTERIA -> "Ссылка hysteria2:// или hy2://"
        Protocol.MIERU -> "Конфигурация клиента JSON"
    }

    private fun clipboard(): String? {
        val manager = getSystemService(ClipboardManager::class.java)
        if (manager.primaryClipDescription?.hasMimeType("text/*") != true) return null
        val clip = manager.primaryClip ?: return null
        return if (clip.itemCount == 0) null else clip.getItemAt(0).text?.toString()
    }

    private fun stateDescriptionCompat(view: View, description: CharSequence) {
        if (Build.VERSION.SDK_INT >= 30) view.stateDescription = description
    }

    private fun action(text: String, description: String, click: () -> Unit) =
        button(text, true, click).apply {
            contentDescription = description
            setTextSize(25f)
            minimumWidth = 0
            minWidth = 0
            setPadding(0, 0, 0, 0)
            background = shape(palette.indicator, 24)
        }

    private fun button(title: String, enabled: Boolean, click: () -> Unit) = Button(this).apply {
        text = title
        isAllCaps = false
        isEnabled = enabled
        setTextColor(palette.accent)
        setOnClickListener { click() }
    }

    private fun powerIcon(color: Int) = object : View(this) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        override fun onDraw(canvas: Canvas) {
            val width = width.toFloat()
            val height = height.toFloat()
            paint.strokeWidth = width * .075f
            canvas.drawArc(RectF(width * .15f, height * .16f, width * .85f, height * .86f),
                -45f, 270f, false, paint)
            canvas.drawLine(width / 2, height * .08f, width / 2, height * .45f, paint)
        }
    }

    private fun label(value: String, size: Int, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun TextView.centered() = apply { gravity = Gravity.CENTER }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun fixed(width: Int, height: Int) = LinearLayout.LayoutParams(dp(width), dp(height))

    private fun gap(parent: LinearLayout, height: Int) =
        parent.addView(View(this), LinearLayout.LayoutParams(1, dp(height)))

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_SHORT).show()

    private data class Palette(val background: Int, val surface: Int, val text: Int, val muted: Int,
                               val accent: Int, val indicator: Int, val error: Int) {
        companion object {
            val DARK = palette("#091219", "#17232D", "#EAF3F7", "#B7C9D3", "#7CE5D2", "#203C3C", "#FFB4AB")
            val LIGHT = palette("#F7FAFC", "#EDF4F5", "#162A33", "#4B626D", "#006B59", "#CEF4E9", "#BA1A1A")

            private fun palette(background: String, surface: String, text: String, muted: String,
                                accent: String, indicator: String, error: String) = Palette(
                Color.parseColor(background), Color.parseColor(surface), Color.parseColor(text),
                Color.parseColor(muted), Color.parseColor(accent),
                Color.parseColor(indicator), Color.parseColor(error),
            )
        }
    }

    private companion object {
        const val VPN_PERMISSION = 100
        val themeLabels = arrayOf("Системная", "Светлая", "Тёмная")
    }
}
