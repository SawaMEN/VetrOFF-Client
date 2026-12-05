package app.vetroff.client

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import kotlin.math.roundToInt

internal class AppRoutingContent(
    context: Context,
    private val palette: Palette,
    initialDraft: AppRouting,
    initialSearch: String,
    initialHideSystem: Boolean,
    editable: Boolean,
    onDraft: (AppRouting) -> Unit,
    onSearch: (String) -> Unit,
    onHideSystem: (Boolean) -> Unit,
    onSave: (AppRouting) -> Unit,
) : LinearLayout(context) {
    private data class RoutingApp(val id: String, val title: String, val system: Boolean)
    private var appSearch = initialSearch
    private var hideSystemApps = initialHideSystem

    init {
        orientation = VERTICAL
        var draft = initialDraft
        val view = column().apply { setPadding(dp(20), dp(12), dp(20), dp(20)) }
        val mode = Spinner(context).apply {
            contentDescription = "Режим маршрутизации"
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, AppRoutingMode.entries.map { it.title })
                .apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            setSelection(draft.mode.ordinal)
            isEnabled = editable
        }
        view.addView(mode, LinearLayout.LayoutParams(-1, dp(48)))
        val search = EditText(context).apply {
            hint = "Поиск по названию или пакету"
            setSingleLine(true)
            setText(appSearch)
        }.also { view.addView(it) }
        val hide = CheckBox(context).apply { text = "Скрыть системные"; isChecked = hideSystemApps }
        view.addView(hide)
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = context.packageManager.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != context.packageName }.distinctBy { it.activityInfo.packageName }
            .map {
                val info = it.activityInfo.applicationInfo
                RoutingApp(info.packageName, it.loadLabel(context.packageManager).toString(),
                    info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0)
            }.sortedBy { it.title.lowercase() }
        var visible = emptyList<RoutingApp>()
        val adapter = object : BaseAdapter() {
            override fun getCount() = visible.size
            override fun getItem(position: Int) = visible[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val app = getItem(position)
                return LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(4), dp(8), dp(4), dp(8))
                    addView(ImageView(context).apply {
                        setImageDrawable(runCatching { context.packageManager.getApplicationIcon(app.id) }.getOrNull())
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, fixed(36, 36).apply { marginEnd = dp(12) })
                    addView(column().apply {
                        addView(label(app.title, 16, palette.text, true))
                        addView(label(app.id, 12, palette.muted))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(CheckBox(context).apply {
                        isChecked = app.id in draft.selection
                        isEnabled = editable && draft.mode != AppRoutingMode.ALL
                        isClickable = false
                        isFocusable = false
                        contentDescription = app.title
                    })
                }
            }
        }
        val empty = label("", 14, palette.muted).apply { gravity = Gravity.CENTER }
        val list = ListView(context).apply { this.adapter = adapter }
        val results = FrameLayout(context).apply {
            addView(list, FrameLayout.LayoutParams(-1, -1))
            addView(empty, FrameLayout.LayoutParams(-1, -1))
        }
        view.addView(results, LinearLayout.LayoutParams(-1, 0, 1f))
        val save = Button(context).apply {
            text = "Сохранить"
            isAllCaps = false
            isEnabled = editable
            setTextColor(palette.accent)
            setOnClickListener { onSave(draft) }
        }
        view.addView(save)
        addView(view, LayoutParams(-1, 0, 1f))
        fun refresh() {
            onDraft(draft)
            val selecting = draft.mode != AppRoutingMode.ALL
            val query = appSearch.trim()
            visible = if (selecting) apps.filter { app ->
                (!hideSystemApps || !app.system) &&
                    (app.title.contains(query, ignoreCase = true) || app.id.contains(query, ignoreCase = true))
            }.sortedBy { it.id !in draft.selection } else emptyList()
            search.visibility = if (selecting) View.VISIBLE else View.GONE
            hide.visibility = search.visibility
            empty.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
            empty.text = if (selecting) "Приложения не найдены" else "VPN применяется ко всем приложениям"
            save.isEnabled = editable && (draft.mode != AppRoutingMode.INCLUDE || apps.any { it.id in draft.included })
            adapter.notifyDataSetChanged()
        }
        mode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, selected: View?, index: Int, id: Long) {
                draft = draft.copy(mode = AppRoutingMode.entries[index])
                refresh()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        list.setOnItemClickListener { _, _, position, _ ->
            if (editable) {
                val packageId = visible[position].id
                val selection = draft.selection
                draft = draft.withSelection(if (packageId in selection) selection - packageId else selection + packageId)
                refresh()
            }
        }
        hide.setOnCheckedChangeListener { _, checked -> hideSystemApps = checked; onHideSystem(checked); refresh() }
        search.observeText { appSearch = it; onSearch(it); refresh() }
        refresh()
    }

    private fun column() = LinearLayout(context).apply { orientation = VERTICAL }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private fun fixed(width: Int, height: Int) = LayoutParams(dp(width), dp(height))
    private fun label(value: String, size: Int, color: Int, bold: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    }
    private fun EditText.observeText(change: (String) -> Unit) {
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = change(s?.toString().orEmpty())
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }
}
