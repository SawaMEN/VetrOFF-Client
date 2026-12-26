package app.vetroff.client

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import app.vetroff.client.core.Profile
import app.vetroff.client.core.Profiles
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.ServerOrder
import app.vetroff.client.core.ServerProbeResult
import app.vetroff.client.core.ServerRegionDetector
import app.vetroff.client.core.listServers

internal class ServersContent(
    context: Context,
    private var profiles: Profiles,
    search: String,
    private val order: ServerOrder,
    private val selectable: Boolean,
    private val palette: Palette,
    private val probes: ServerProbeController,
    private val onSearch: (String) -> Unit,
    private val onSelect: (Profile) -> Unit,
    private val onDetails: (Profile) -> Unit,
    private val onFastest: (List<Profile>) -> Unit,
) : LinearLayout(context) {
    private val ru = AppLocale.isRussian(context)
    private var listed = emptyList<Profile>()
    private var protocolFilter: Protocol? = null
    private val chipBar = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val adapter = object : BaseAdapter() {
        override fun getCount() = listed.size
        override fun getItem(position: Int) = listed[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            ((convertView as? ServerRow) ?: ServerRow(context)).apply {
                bind(getItem(position))
            }
    }
    private val empty = label("", 16, palette.muted).apply { setPadding(0, dp(24), 0, 0) }
    private val resultsList = ListView(context).apply {
        divider = null
        itemsCanFocus = true
        adapter = this@ServersContent.adapter
        cacheColorHint = Color.TRANSPARENT
    }
    private val summary = label("", 13, palette.muted)
    private val all = Button(context).apply { isAllCaps = false }
    private val fastest = Button(context).apply {
        isAllCaps = false
        text = if (ru) "Выбрать самый быстрый" else "Select fastest"
        setTextColor(palette.accent)
        setOnClickListener { onFastest(visibleServers().filterNot { it.removedFromSubscription }) }
    }
    private var query = search

    init {
        orientation = VERTICAL
        val searchBox = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(palette.surface, palette.outline.withAlpha(0.55f))
            setPadding(dp(12), 0, dp(12), 0)
            addView(icon(R.drawable.native_search, palette.muted), LayoutParams(dp(24), dp(24)))
            addView(EditText(context).apply {
                hint = if (ru) "Поиск серверов или региона (DE, NL…)" else "Search servers or region (DE, NL…)"
                setSingleLine()
                setText(search)
                setTextColor(palette.text)
                setHintTextColor(palette.muted)
                background = null
                minHeight = dp(52)
                setPadding(dp(12), 0, dp(4), 0)
                observeText {
                    query = it
                    onSearch(query)
                    refresh()
                }
            }, LayoutParams(0, -2, 1f))
        }
        addView(searchBox)
        val chipScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, dp(10), 0, dp(4))
            addView(chipBar)
        }
        addView(chipScroll)
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(summary, LayoutParams(0, -2, 1f))
            addView(all.apply {
                setTextColor(palette.accent)
                setOnClickListener {
                    if (probes.isTesting) probes.cancel() else probes.start(visibleServers())
                }
            })
        })
        addView(fastest)
        addView(empty)
        addView(resultsList, LayoutParams(-1, 0, 1f))
        isFocusableInTouchMode = true
        requestFocus()
        rebuildChips()
        refresh()
    }

    private fun rebuildChips() {
        chipBar.removeAllViews()
        val present = profiles.entries.mapTo(mutableSetOf()) { it.protocol }
        fun addChip(title: String, target: Protocol?) {
            val active = protocolFilter == target
            val chip = TextView(context).apply {
                text = title
                textSize = 12.5f
                setTypeface(Typeface.DEFAULT, if (active) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (active) palette.accent else palette.muted)
                background = GradientDrawable().apply {
                    setColor(if (active) palette.indicator else palette.surface)
                    setStroke(dp(1), if (active) palette.accent else palette.outline.withAlpha(0.5f))
                    cornerRadius = dp(14).toFloat()
                }
                setPadding(dp(12), dp(7), dp(12), dp(7))
                setOnClickListener {
                    protocolFilter = target
                    rebuildChips()
                    refresh()
                }
            }
            chipBar.addView(chip, LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
        addChip(if (ru) "Все (${profiles.entries.size})" else "All (${profiles.entries.size})", null)
        for (proto in Protocol.entries) {
            if (proto in present) {
                val count = profiles.entries.count { it.protocol == proto }
                addChip("${proto.label} ($count)", proto)
            }
        }
    }

    fun replaceProfiles(latest: Profiles) {
        profiles = latest
        rebuildChips()
        refresh()
    }

    fun refresh() {
        listed = visibleServers()
        summary.text = if (probes.isTesting) {
            if (ru) "Проверено ${probes.completed} из ${probes.total}" else "Tested ${probes.completed} of ${probes.total}"
        } else {
            if (ru) "Серверов: ${listed.size}" else "Servers: ${listed.size}"
        }
        all.text = if (probes.isTesting) (if (ru) "Отменить" else "Cancel") else (if (ru) "Проверить все" else "Test all")
        all.isEnabled = probes.isTesting || listed.isNotEmpty()
        fastest.isEnabled = selectable && !probes.isTesting && listed.any { !it.removedFromSubscription }
        empty.text = if (profiles.entries.isEmpty()) {
            if (ru) "Добавьте профиль, чтобы выбрать сервер." else "Add a profile to select a server."
        } else {
            if (ru) "Серверы не найдены." else "No servers found."
        }
        empty.visibility = if (listed.isEmpty()) View.VISIBLE else View.GONE
        resultsList.visibility = if (listed.isEmpty()) View.GONE else View.VISIBLE
        adapter.notifyDataSetChanged()
    }

    private fun visibleServers() = listServers(profiles.entries, query, order, probes.results, protocolFilter)

    private inner class ServerRow(context: Context) : LinearLayout(context) {
        private var boundProfile: Profile? = null
        private val card = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(6), dp(10))
            minimumHeight = dp(68)
        }
        private val regionBadge = TextView(context).apply {
            textSize = 18f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(palette.accent.withAlpha(0.11f))
                cornerRadius = dp(12).toFloat()
            }
        }
        private val selectedIcon = icon(R.drawable.native_check, palette.accent)
        private val name = label("", 15, palette.text, true).apply { maxLines = 2 }
        private val protoPill = context.uiPill("", palette.accent.withAlpha(0.12f), palette.accent)
        private val statusNote = label("", 11, palette.muted)
        private val metaRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(protoPill, LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            addView(statusNote)
        }
        private val description = column().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(name)
            addView(View(context), LayoutParams(1, dp(5)))
            addView(metaRow)
            isFocusable = selectable
            if (selectable) setOnClickListener {
                boundProfile?.takeUnless { it.removedFromSubscription }?.let(onSelect)
            }
        }
        private val latency = TextView(context).apply {
            textSize = 12f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        private val probeIcon = icon(R.drawable.native_flash, palette.accent).apply {
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener {
                if (!probes.isTesting) boundProfile?.let { probes.start(listOf(it)) }
            }
        }
        private val detailsIcon = icon(R.drawable.native_info, palette.muted).apply {
            setPadding(dp(10), dp(10), dp(10), dp(10))
            isFocusable = true
            setOnClickListener { boundProfile?.let(onDetails) }
        }
        private val border = rounded(palette.surface, palette.outline.withAlpha(0.55f))

        init {
            orientation = VERTICAL
            setPadding(0, 0, 0, dp(10))
            card.background = border
            card.elevation = dp(1).toFloat()
            card.addView(regionBadge, LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(10) })
            card.addView(selectedIcon, LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(6) })
            card.addView(description, LayoutParams(0, -2, 1f))
            card.addView(latency, LayoutParams(-2, -2).apply { marginStart = dp(6) })
            card.addView(probeIcon, LayoutParams(dp(42), dp(42)))
            card.addView(detailsIcon, LayoutParams(dp(42), dp(42)))
            addView(card)
        }

        fun bind(profile: Profile) {
            boundProfile = profile
            val selected = profile.id == profiles.selectedId
            val result = probes.results[profile]
            border.setStroke(dp(if (selected) 2 else 1), if (selected) palette.accent else palette.outline.withAlpha(0.5f))
            selectedIcon.visibility = if (selected) View.VISIBLE else View.GONE
            val region = ServerRegionDetector.detect(profile.name)
            regionBadge.text = region?.flag?.takeIf { it.isNotEmpty() } ?: profile.protocol.label.take(2).uppercase()
            regionBadge.textSize = if (region != null) 18f else 13f
            regionBadge.setTextColor(palette.accent)
            name.text = profile.name
            protoPill.text = profile.protocol.label
            statusNote.text = when {
                profile.removedFromSubscription -> if (ru) "До отключения" else "Until disconnect"
                region != null -> region.code
                else -> ""
            }
            description.isEnabled = selectable && !profile.removedFromSubscription
            description.isFocusable = description.isEnabled
            description.tag = "select:${profile.id}"
            when (result) {
                is ServerProbeResult.Success -> {
                    latency.text = if (ru) "${result.millis} мс" else "${result.millis} ms"
                    val tone = when {
                        result.millis < 150 -> palette.success
                        result.millis < 400 -> palette.warning
                        else -> palette.error
                    }
                    latency.setTextColor(tone)
                    latency.background = GradientDrawable().apply {
                        setColor(tone.withAlpha(0.14f))
                        cornerRadius = dp(10).toFloat()
                    }
                }
                ServerProbeResult.Running -> {
                    latency.text = "…"
                    latency.setTextColor(palette.accent)
                    latency.background = null
                }
                ServerProbeResult.Failed -> {
                    latency.text = if (ru) "Сбой" else "Fail"
                    latency.setTextColor(palette.error)
                    latency.background = GradientDrawable().apply {
                        setColor(palette.error.withAlpha(0.14f))
                        cornerRadius = dp(10).toFloat()
                    }
                }
                null -> {
                    latency.text = "—"
                    latency.setTextColor(palette.muted)
                    latency.background = null
                }
            }
            probeIcon.contentDescription = (if (ru) "Проверить задержку. " else "Test latency. ") + profile.name
            probeIcon.tag = "probe:${profile.id}"
            probeIcon.isEnabled = !probes.isTesting
            probeIcon.isFocusable = probeIcon.isEnabled
            probeIcon.alpha = if (probeIcon.isEnabled) 1f else .45f
            detailsIcon.contentDescription = (if (ru) "Сведения о профиле. " else "Profile details. ") + profile.name
        }
    }

    private fun column() = LinearLayout(context).apply { orientation = VERTICAL }
    private fun label(value: String, size: Int, color: Int, bold: Boolean = false) =
        context.uiLabel(value, size, color, bold)
    private fun icon(resource: Int, color: Int) = ImageView(context).apply {
        setImageResource(resource)
        setColorFilter(color)
        scaleType = ImageView.ScaleType.FIT_CENTER
    }
    private fun rounded(fill: Int, border: Int) = GradientDrawable().apply {
        setColor(fill)
        setStroke(dp(1), border)
        cornerRadius = dp(20).toFloat()
    }
    private fun dp(value: Int): Int = context.px(value)
}
