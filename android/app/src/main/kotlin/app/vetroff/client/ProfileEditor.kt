package app.vetroff.client

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import app.vetroff.client.core.Profile
import app.vetroff.client.core.ProfileForm
import app.vetroff.client.core.Protocol

/**
 * Full profile editor supporting structured fields for Hysteria2 & NaiveProxy,
 * formatted JSON editing for Mieru, and raw URI mode for all 5 protocols.
 */
internal object ProfileEditor {
    fun show(
        context: Context,
        palette: Palette,
        profile: Profile?,
        clipboard: () -> String?,
        canSubmit: () -> Boolean,
        onSave: (title: String, protocol: Protocol, link: String) -> Unit,
    ) {
        val ru = AppLocale.isRussian(context)
        val protocols = Protocol.entries
        var currentProtocol = profile?.protocol ?: Protocol.VETROFF
        var structuredMode = currentProtocol in setOf(Protocol.HYSTERIA, Protocol.NAIVE) &&
            (profile == null || ProfileForm.parseHysteria(profile.link) != null || ProfileForm.parseNaive(profile.link) != null)

        val form = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.px(20), context.px(8), context.px(20), context.px(8))
        }
        val nameField = EditText(context).apply {
            hint = if (ru) "Название профиля" else "Profile name"
            setSingleLine(true)
            setText(profile?.name.orEmpty())
        }
        form.addView(nameField)

        val selector = Spinner(context).apply {
            contentDescription = if (ru) "Протокол" else "Protocol"
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, protocols.map { it.label })
                .apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            setSelection(currentProtocol.ordinal)
        }
        form.addView(selector)

        val modeToggle = CheckBox(context).apply {
            text = if (ru) "Редактор по полям (конструктор)" else "Structured field editor"
            isChecked = structuredMode
        }
        form.addView(modeToggle)

        // Raw link / JSON section
        val rawContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val rawField = EditText(context).apply {
            hint = hintFor(currentProtocol, ru)
            maxLines = 8
            setText(profile?.link.orEmpty())
            if (currentProtocol == Protocol.MIERU) typeface = Typeface.MONOSPACE
        }
        val rawActions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val pasteBtn = Button(context).apply {
            text = if (ru) "Из буфера" else "Paste"
            isAllCaps = false
            setTextColor(palette.accent)
            setOnClickListener { clipboard()?.let(rawField::setText) }
        }
        val formatBtn = Button(context).apply {
            text = if (ru) "Форматировать JSON" else "Format JSON"
            isAllCaps = false
            setTextColor(palette.accent)
            setOnClickListener {
                val formatted = ProfileForm.formatMieruJson(rawField.text.toString().trim())
                if (formatted != null) rawField.setText(formatted)
                else rawField.error = if (ru) "Некорректный JSON Mieru" else "Invalid Mieru JSON"
            }
        }
        rawActions.addView(pasteBtn)
        rawActions.addView(formatBtn)
        rawContainer.addView(rawField)
        rawContainer.addView(rawActions)
        form.addView(rawContainer)

        // Structured Hysteria2 section
        val hyContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val hyInit = profile?.takeIf { it.protocol == Protocol.HYSTERIA }?.let { ProfileForm.parseHysteria(it.link) }
        val hyHost = EditText(context).apply { hint = if (ru) "Сервер (хост или IP)" else "Server host or IP"; setSingleLine(true); setText(hyInit?.host.orEmpty()) }
        val hyPort = EditText(context).apply { hint = if (ru) "Порт (443)" else "Port (443)"; inputType = InputType.TYPE_CLASS_NUMBER; setSingleLine(true); setText(hyInit?.port?.toString() ?: "443") }
        val hyAuth = EditText(context).apply {
            hint = if (ru) "Пароль (auth)" else "Password (auth)"
            setSingleLine(true)
            transformationMethod = PasswordTransformationMethod.getInstance()
            setText(hyInit?.auth.orEmpty())
        }
        val hySni = EditText(context).apply { hint = "SNI"; setSingleLine(true); setText(hyInit?.sni.orEmpty()) }
        val hyObfs = EditText(context).apply { hint = if (ru) "Obfs (например salamander)" else "Obfs (e.g. salamander)"; setSingleLine(true); setText(hyInit?.obfs.orEmpty()) }
        val hyObfsPass = EditText(context).apply {
            hint = if (ru) "Пароль obfs" else "Obfs password"
            setSingleLine(true)
            transformationMethod = PasswordTransformationMethod.getInstance()
            setText(hyInit?.obfsPassword.orEmpty())
        }
        val hyPin = EditText(context).apply { hint = "pinSHA256 (optional)"; setSingleLine(true); setText(hyInit?.pinSha256.orEmpty()) }
        val hyInsecure = CheckBox(context).apply {
            text = if (ru) "Разрешить самоподписанный сертификат (insecure)" else "Allow insecure TLS certificate"
            isChecked = hyInit?.insecure == true
        }
        listOf(hyHost, hyPort, hyAuth, hySni, hyObfs, hyObfsPass, hyPin, hyInsecure).forEach(hyContainer::addView)
        form.addView(hyContainer)

        // Structured NaiveProxy section
        val naiveContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val naiveInit = profile?.takeIf { it.protocol == Protocol.NAIVE }?.let { ProfileForm.parseNaive(it.link) }
        val naiveScheme = Spinner(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, listOf("naive+https (HTTPS)", "naive+quic (QUIC)"))
                .apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            setSelection(if (naiveInit?.scheme == "naive+quic") 1 else 0)
        }
        val naiveHost = EditText(context).apply { hint = if (ru) "Сервер (домен)" else "Server host"; setSingleLine(true); setText(naiveInit?.host.orEmpty()) }
        val naivePort = EditText(context).apply { hint = if (ru) "Порт (443)" else "Port (443)"; inputType = InputType.TYPE_CLASS_NUMBER; setSingleLine(true); setText(naiveInit?.port?.toString() ?: "443") }
        val naiveUser = EditText(context).apply { hint = if (ru) "Имя пользователя" else "Username"; setSingleLine(true); setText(naiveInit?.username.orEmpty()) }
        val naivePass = EditText(context).apply {
            hint = if (ru) "Пароль" else "Password"
            setSingleLine(true)
            transformationMethod = PasswordTransformationMethod.getInstance()
            setText(naiveInit?.password.orEmpty())
        }
        listOf(naiveScheme, naiveHost, naivePort, naiveUser, naivePass).forEach(naiveContainer::addView)
        form.addView(naiveContainer)

        fun updateVisibility() {
            val supportsStructured = currentProtocol == Protocol.HYSTERIA || currentProtocol == Protocol.NAIVE
            modeToggle.visibility = if (supportsStructured) View.VISIBLE else View.GONE
            val useStruct = supportsStructured && structuredMode
            rawContainer.visibility = if (useStruct) View.GONE else View.VISIBLE
            hyContainer.visibility = if (useStruct && currentProtocol == Protocol.HYSTERIA) View.VISIBLE else View.GONE
            naiveContainer.visibility = if (useStruct && currentProtocol == Protocol.NAIVE) View.VISIBLE else View.GONE
            formatBtn.visibility = if (currentProtocol == Protocol.MIERU) View.VISIBLE else View.GONE
            rawField.hint = hintFor(currentProtocol, ru)
            rawField.typeface = if (currentProtocol == Protocol.MIERU) Typeface.MONOSPACE else Typeface.DEFAULT
        }

        modeToggle.setOnCheckedChangeListener { _, checked ->
            structuredMode = checked
            if (checked) {
                val raw = rawField.text.toString().trim()
                if (currentProtocol == Protocol.HYSTERIA) {
                    ProfileForm.parseHysteria(raw)?.let {
                        hyHost.setText(it.host); hyPort.setText(it.port.toString()); hyAuth.setText(it.auth)
                        hySni.setText(it.sni); hyObfs.setText(it.obfs); hyObfsPass.setText(it.obfsPassword)
                        hyPin.setText(it.pinSha256); hyInsecure.isChecked = it.insecure
                    }
                } else if (currentProtocol == Protocol.NAIVE) {
                    ProfileForm.parseNaive(raw)?.let {
                        naiveScheme.setSelection(if (it.scheme == "naive+quic") 1 else 0)
                        naiveHost.setText(it.host); naivePort.setText(it.port.toString())
                        naiveUser.setText(it.username); naivePass.setText(it.password)
                    }
                }
            }
            updateVisibility()
        }

        selector.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) {
                currentProtocol = protocols[position]
                rawField.error = null
                updateVisibility()
            }
            override fun onNothingSelected(parent: AdapterView<*>) = Unit
        }
        updateVisibility()

        val titleText = if (profile == null) (if (ru) "Добавить профиль" else "Add profile")
        else (if (ru) "Изменить профиль" else "Edit profile")
        val dialog = AlertDialog.Builder(context)
            .setTitle(titleText)
            .setView(ScrollView(context).apply { addView(form) })
            .setNegativeButton(if (ru) "Отмена" else "Cancel", null)
            .setPositiveButton(if (ru) "Сохранить" else "Save", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (!canSubmit()) {
                    nameField.error = if (ru) "Профиль изменился или VPN уже запущен." else "Profile changed or VPN is active."
                    return@setOnClickListener
                }
                val title = nameField.text.toString().trim().ifEmpty { currentProtocol.label }
                val address = if ((currentProtocol == Protocol.HYSTERIA || currentProtocol == Protocol.NAIVE) && structuredMode) {
                    if (currentProtocol == Protocol.HYSTERIA) {
                        val port = hyPort.text.toString().trim().toIntOrNull()
                        if (hyHost.text.toString().isBlank() || port == null || port !in 1..65535) {
                            hyHost.error = if (ru) "Укажите корректный сервер и порт" else "Enter valid host and port"
                            return@setOnClickListener
                        }
                        runCatching {
                            ProfileForm.buildHysteria(
                                ProfileForm.HysteriaFields(
                                    host = hyHost.text.toString().trim(),
                                    port = port,
                                    auth = hyAuth.text.toString(),
                                    sni = hySni.text.toString().trim(),
                                    obfs = hyObfs.text.toString().trim(),
                                    obfsPassword = hyObfsPass.text.toString(),
                                    pinSha256 = hyPin.text.toString().trim(),
                                    insecure = hyInsecure.isChecked,
                                ),
                                title,
                            )
                        }.getOrNull()
                    } else {
                        val port = naivePort.text.toString().trim().toIntOrNull()
                        if (naiveHost.text.toString().isBlank() || port == null || port !in 1..65535) {
                            naiveHost.error = if (ru) "Укажите корректный сервер и порт" else "Enter valid host and port"
                            return@setOnClickListener
                        }
                        runCatching {
                            ProfileForm.buildNaive(
                                ProfileForm.NaiveFields(
                                    scheme = if (naiveScheme.selectedItemPosition == 1) "naive+quic" else "naive+https",
                                    host = naiveHost.text.toString().trim(),
                                    port = port,
                                    username = naiveUser.text.toString(),
                                    password = naivePass.text.toString(),
                                ),
                                title,
                            )
                        }.getOrNull()
                    }
                } else {
                    rawField.text.toString().trim()
                }
                if (address == null || !currentProtocol.accepts(address)) {
                    rawField.error = hintFor(currentProtocol, ru)
                    return@setOnClickListener
                }
                onSave(title, currentProtocol, address)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun hintFor(protocol: Protocol, ru: Boolean): String = when (protocol) {
        Protocol.VETROFF -> if (ru) "Ссылка vetroff://" else "vetroff:// link"
        Protocol.NAIVE -> if (ru) "Ссылка naive+https:// или naive+quic://" else "naive+https:// or naive+quic:// link"
        Protocol.SUDOKU -> if (ru) "Ссылка sudoku://" else "sudoku:// link"
        Protocol.HYSTERIA -> if (ru) "Ссылка hysteria2:// или hy2://" else "hysteria2:// or hy2:// link"
        Protocol.MIERU -> if (ru) "Конфигурация клиента JSON (profiles, activeProfile)" else "Mieru client JSON config"
    }
}
