package com.custom.unlimitededitor

import android.app.Dialog
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

data class CommandItem(
    val id: String,
    val title: String,
    val keywords: String,
    val shortcut: String,
    val action: () -> Unit
)

object CommandPalette {

    fun show(
        context: Context,
        theme: EditorTheme,
        commands: List<CommandItem>,
        onDismissed: () -> Unit = {}
    ): Dialog {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCancelable(true)

        var filtered = commands.toList()
        var selectedIndex = 0

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(theme.bg)
                setStroke(2, theme.chromeBorder)
                cornerRadius = 16f
            }
            setPadding(16, 16, 16, 16)
        }

        val searchInput = EditText(context).apply {
            hint = context.getString(R.string.cmd_palette_hint)
            setTextColor(theme.text)
            setHintTextColor(theme.gutterText)
            textSize = 15f
            isSingleLine = true
            background = GradientDrawable().apply {
                setColor(theme.chromeBg)
                setStroke(1, theme.chromeBorder)
                cornerRadius = 10f
            }
            setPadding(20, 14, 20, 14)
        }

        val listView = ListView(context).apply {
            dividerHeight = 1
            isFocusable = false
        }

        lateinit var adapter: BaseAdapter
        adapter = object : BaseAdapter() {
            override fun getCount(): Int = filtered.size
            override fun getItem(position: Int): CommandItem = filtered[position]
            override fun getItemId(position: Int): Long = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val item = filtered[position]
                val isSelected = position == selectedIndex

                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(16, 14, 16, 14)
                    setBackgroundColor(if (isSelected) theme.selectionBg else theme.bg)
                }

                val titleView = TextView(context).apply {
                    text = item.title
                    textSize = 14f
                    setTextColor(theme.text)
                    typeface = if (isSelected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                row.addView(titleView)

                if (item.shortcut.isNotEmpty()) {
                    val badge = TextView(context).apply {
                        text = item.shortcut
                        textSize = 11.5f
                        typeface = Typeface.MONOSPACE
                        setTextColor(theme.accent)
                        background = GradientDrawable().apply {
                            setColor(theme.chromeBg)
                            setStroke(1, theme.chromeBorder)
                            cornerRadius = 8f
                        }
                        setPadding(12, 4, 12, 4)
                    }
                    row.addView(badge)
                }

                return row
            }
        }

        listView.adapter = adapter

        fun executeSelected() {
            if (filtered.isNotEmpty() && selectedIndex in filtered.indices) {
                val cmd = filtered[selectedIndex]
                dialog.dismiss()
                cmd.action()
            }
        }

        listView.setOnItemClickListener { _, _, position, _ ->
            selectedIndex = position
            executeSelected()
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = s?.toString()?.trim()?.lowercase() ?: ""
                filtered = if (q.isEmpty()) {
                    commands
                } else {
                    commands.filter {
                        it.title.lowercase().contains(q) ||
                            it.keywords.lowercase().contains(q) ||
                            it.shortcut.lowercase().contains(q)
                    }
                }
                selectedIndex = 0
                adapter.notifyDataSetChanged()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        searchInput.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    dialog.dismiss()
                }
                return@setOnKeyListener true
            }
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (filtered.isNotEmpty()) {
                            selectedIndex = (selectedIndex + 1) % filtered.size
                            adapter.notifyDataSetChanged()
                            listView.smoothScrollToPosition(selectedIndex)
                        }
                        return@setOnKeyListener true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (filtered.isNotEmpty()) {
                            selectedIndex = if (selectedIndex - 1 < 0) filtered.size - 1 else selectedIndex - 1
                            adapter.notifyDataSetChanged()
                            listView.smoothScrollToPosition(selectedIndex)
                        }
                        return@setOnKeyListener true
                    }
                    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        executeSelected()
                        return@setOnKeyListener true
                    }
                }
            }
            false
        }

        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    dialog.dismiss()
                }
                return@setOnKeyListener true
            }
            false
        }
        dialog.setOnDismissListener { onDismissed() }

        root.addView(searchInput, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = 12 })

        val maxListHeight = (context.resources.displayMetrics.heightPixels * 0.52f).toInt()
        root.addView(listView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            maxListHeight
        ))

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            val width = (context.resources.displayMetrics.widthPixels * 0.88f).toInt()
                .coerceAtMost((620 * context.resources.displayMetrics.density).toInt())
            setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        }
        dialog.show()
        searchInput.requestFocus()
        return dialog
    }
}
