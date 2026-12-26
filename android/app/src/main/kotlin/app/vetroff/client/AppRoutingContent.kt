package app.vetroff.client

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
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
    private data class RoutingApp(val id: String, val title: String, val system: Boolean, val launcher: Boolean)
    private val ru = AppLocale.isRussian(context)
    private var appSearch = initialSearch
    private var hideSystemApps = initialHideSystem
    private var showAllSystemPackages = false

    init {
        orientation = VERTICAL
        var draft = initialDraft
        val view = column().apply { setPadding(dp(20), dp(12), dp(20), dp(20)) }
        val mode = Spinner(context).apply {
            contentDescription = if (ru) "Режим маршрутизации" else "Routing mode"
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_item, AppRoutingMode.entries.map { it.title })
                .apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            setSelection(draft.mode.ordinal)
            isEnabled = editable
        }
        view.addView(mode, LinearLayout.LayoutParams(-1, dp(48)))
        val search = EditText(context).apply {
            hint = if (ru) "Поиск по названию или пакету" else "Search by name or package"
            setSingleLine(true)
            setText(appSearch)
        }.also { view.addView(it) }
        val togglesRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val hide = CheckBox(context).apply {
            text = if (ru) "Скрыть системные" else "Hide system"
            isChecked = hideSystemApps
        }
        val allSys = CheckBox(context).apply {
            text = if (ru) "Все системные пакеты" else "All system packages"
            isChecked = showAllSystemPackages
        }
        togglesRow.addView(hide, LayoutParams(0, -2, 1f))
        togglesRow.addView(allSys, LayoutParams(0, -2, 1f))
        view.addView(togglesRow)

        val statsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val selectedCounter = label("", 13, palette.muted)
        val clearBtn = Button(context).apply {
            text = if (ru) "Сбросить выбор" else "Clear"
            isAllCaps = false
            setTextColor(palette.accent)
            isEnabled = editable
        }
        statsRow.addView(selectedCounter, LayoutParams(0, -2, 1f))
        statsRow.addView(clearBtn)
        view.addView(statsRow)

        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val launcherPkgs = context.packageManager.queryIntentActivities(launcherIntent, 0)
            .mapTo(mutableSetOf()) { it.activityInfo.packageName }
        val installedApps = runCatching { context.packageManager.getInstalledApplications(0) }.getOrDefault(emptyList())
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
            .map { info ->
                val isSys = info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                val title = runCatching { context.packageManager.getApplicationLabel(info).toString() }.getOrDefault(info.packageName)
                RoutingApp(info.packageName, title, isSys, info.packageName in launcherPkgs)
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
                        addView(label(app.title, 15, palette.text, true))
                        val badge = if (!app.launcher) (if (ru) " · системный пакет" else " · system pkg") else ""
                        addView(label(app.id + badge, 12, palette.muted))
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
        val save = context.uiTonalButton(if (ru) "Сохранить" else "Save", palette, editable, primary = true) { onSave(draft) }
        view.addView(save, LayoutParams(-1, -2).apply { topMargin = dp(10) })
        addView(view, LayoutParams(-1, 0, 1f))

        fun refresh() {
            onDraft(draft)
            val selecting = draft.mode != AppRoutingMode.ALL
            val query = appSearch.trim()
            visible = if (selecting) installedApps.filter { app ->
                (showAllSystemPackages || app.launcher || app.id in draft.selection) &&
                    (!hideSystemApps || !app.system || app.id in draft.selection) &&
                    (app.title.contains(query, ignoreCase = true) || app.id.contains(query, ignoreCase = true))
            }.sortedBy { it.id !in draft.selection } else emptyList()
            search.visibility = if (selecting) View.VISIBLE else View.GONE
            togglesRow.visibility = search.visibility
            statsRow.visibility = search.visibility
            selectedCounter.text = if (ru) "Выбрано: ${draft.selection.size}" else "Selected: ${draft.selection.size}"
            clearBtn.isEnabled = editable && draft.selection.isNotEmpty()
            empty.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
            empty.text = if (selecting) {
                if (ru) "Приложения не найдены" else "No apps found"
            } else {
                if (ru) "VPN применяется ко всем приложениям" else "VPN applies to all apps"
            }
            val canSave = editable && (draft.mode != AppRoutingMode.INCLUDE || installedApps.any { it.id in draft.included })
            save.isEnabled = canSave
            save.alpha = if (canSave) 1f else 0.45f
            adapter.notifyDataSetChanged()
        }

        clearBtn.setOnClickListener {
            if (editable) {
                draft = draft.withSelection(emptySet())
                refresh()
            }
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
        hide.setOnCheckedChangeListener { _, checked ->
            hideSystemApps = checked
            if (checked && showAllSystemPackages) {
                showAllSystemPackages = false
                allSys.isChecked = false
            }
            onHideSystem(checked)
            refresh()
        }
        allSys.setOnCheckedChangeListener { _, checked ->
            showAllSystemPackages = checked
            if (checked && hideSystemApps) {
                hideSystemApps = false
                hide.isChecked = false
                onHideSystem(false)
            }
            refresh()
        }
        search.observeText { appSearch = it; onSearch(it); refresh() }
        refresh()
    }

    private fun column() = LinearLayout(context).apply { orientation = VERTICAL }
    private fun dp(value: Int) = context.px(value)
    private fun fixed(width: Int, height: Int) = LayoutParams(dp(width), dp(height))
    private fun label(value: String, size: Int, color: Int, bold: Boolean = false) =
        context.uiLabel(value, size, color, bold)
}
