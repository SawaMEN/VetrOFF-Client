package app.vetroff.client

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextWatcher
import android.text.Editable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import app.vetroff.client.core.Profile
import app.vetroff.client.core.Profiles
import app.vetroff.client.core.ServerOrder
import app.vetroff.client.core.ServerProbeResult
import app.vetroff.client.core.listServers
import kotlin.math.roundToInt

internal class ServersContent(
    context: Context,
    private var profiles: Profiles,
    search: String,
    private val order: ServerOrder,
    private val selectable: Boolean,
    private val surface: Int,
    private val accent: Int,
    private val textColor: Int,
    private val muted: Int,
    private val outline: Int,
    private val error: Int,
    private val probes: ServerProbeController,
    private val onSearch: (String) -> Unit,
    private val onSelect: (Profile) -> Unit,
    private val onDetails: (Profile) -> Unit,
) : LinearLayout(context) {
    private var listed = emptyList<Profile>()
    private val adapter = object : BaseAdapter() {
        override fun getCount() = listed.size
        override fun getItem(position: Int) = listed[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            column().apply {
                setPadding(0, 0, 0, dp(10))
                addView(tile(getItem(position)))
            }
    }
    private val empty = label("", 16, muted).apply { setPadding(0, dp(24), 0, 0) }
    private val resultsList = ListView(context).apply {
        divider = null
        itemsCanFocus = true
        adapter = this@ServersContent.adapter
        cacheColorHint = android.graphics.Color.TRANSPARENT
    }
    private val summary = label("", 13, muted)
    private val all = Button(context).apply { isAllCaps = false }
    private var query = search

    init {
        orientation = VERTICAL
        val searchBox = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(surface, outline)
            setPadding(dp(12), 0, dp(12), 0)
            addView(icon(R.drawable.native_search, muted), LayoutParams(dp(24), dp(24)))
            addView(EditText(context).apply {
                hint = "Поиск серверов"
                setSingleLine()
                setText(search)
                setTextColor(textColor)
                setHintTextColor(muted)
                background = null
                minHeight = dp(52)
                setPadding(dp(12), 0, dp(4), 0)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        query = s?.toString().orEmpty()
                        onSearch(query)
                        refresh()
                    }
                    override fun afterTextChanged(s: Editable?) = Unit
                })
            }, LayoutParams(0, -2, 1f))
        }
        addView(searchBox)
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(summary, LayoutParams(0, -2, 1f))
            addView(all.apply {
                setTextColor(accent)
                setOnClickListener {
                    if (probes.isTesting) probes.cancel() else probes.start(visibleServers())
                }
            })
        })
        addView(empty)
        addView(resultsList, LayoutParams(-1, 0, 1f))
        isFocusableInTouchMode = true
        requestFocus()
        refresh()
    }

    fun replaceProfiles(latest: Profiles) {
        profiles = latest
        refresh()
    }

    fun refresh() {
        listed = visibleServers()
        summary.text = if (probes.isTesting) "Проверено ${probes.completed} из ${probes.total}" else "Серверов: ${listed.size}"
        all.text = if (probes.isTesting) "Отменить" else "Проверить все"
        all.isEnabled = probes.isTesting || listed.isNotEmpty()
        empty.text = if (profiles.entries.isEmpty()) "Добавьте профиль, чтобы выбрать сервер." else "Серверы не найдены."
        empty.visibility = if (listed.isEmpty()) View.VISIBLE else View.GONE
        resultsList.visibility = if (listed.isEmpty()) View.GONE else View.VISIBLE
        adapter.notifyDataSetChanged()
    }

    private fun visibleServers() = listServers(profiles.entries, query, order, probes.results)

    private fun tile(profile: Profile): View = LinearLayout(context).apply {
        val selected = profile.id == profiles.selectedId
        val result = probes.results[profile]
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(surface, if (selected) accent else outline)
        setPadding(dp(14), dp(6), dp(6), dp(6))
        minimumHeight = dp(60)
        if (selected) {
            addView(icon(R.drawable.native_check, accent), LayoutParams(dp(19), dp(19)).apply { marginEnd = dp(8) })
        }
        addView(column().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label(profile.name, 16, textColor, true))
            val detail = if (profile.removedFromSubscription) "${profile.protocol.label} · До отключения"
                else profile.protocol.label
            addView(label(detail, 12, muted))
            if (selectable) {
                isFocusable = true
                tag = "select:${profile.id}"
                setOnClickListener { onSelect(profile) }
            }
        }, LayoutParams(0, dp(50), 1f))
        val caption = when (result) {
            is ServerProbeResult.Success -> "${result.millis} мс"
            ServerProbeResult.Running -> "Проверка…"
            ServerProbeResult.Failed -> "Тест не прошёл"
            null -> "—"
        }
        addView(label(caption, 12, if (result == ServerProbeResult.Failed) error else muted).apply {
            setPadding(dp(7), 0, 0, 0)
        })
        addView(icon(R.drawable.native_flash, accent).apply {
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = "Проверить задержку. ${profile.name}"
            tag = "probe:${profile.id}"
            isFocusable = !probes.isTesting
            if (!probes.isTesting) setOnClickListener { probes.start(listOf(profile)) }
            else alpha = .45f
        }, LayoutParams(dp(48), dp(48)))
        addView(icon(R.drawable.native_info, muted).apply {
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = "Сведения о профиле. ${profile.name}"
            isFocusable = true
            setOnClickListener { onDetails(profile) }
        }, LayoutParams(dp(48), dp(48)))
    }

    private fun column() = LinearLayout(context).apply { orientation = VERTICAL }

    private fun label(value: String, size: Int, color: Int, bold: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun icon(resource: Int, color: Int) = ImageView(context).apply {
        setImageResource(resource)
        setColorFilter(color)
        scaleType = ImageView.ScaleType.FIT_CENTER
    }

    private fun rounded(fill: Int, border: Int) = GradientDrawable().apply {
        setColor(fill)
        setStroke(dp(1), border)
        cornerRadius = dp(18).toFloat()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}
