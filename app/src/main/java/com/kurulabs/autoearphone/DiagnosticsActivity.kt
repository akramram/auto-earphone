package com.kurulabs.autoearphone

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class DiagnosticsActivity : Activity() {

    private lateinit var text: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        text = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 10f
            setTextIsSelectable(true)
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(Button(context).apply {
                setText(R.string.refresh)
                setOnClickListener { Shizu.snapshot(context, "manual") { show() } }
            })
            addView(Button(context).apply {
                setText(R.string.export)
                setOnClickListener { export() }
            })
            addView(ScrollView(context).apply { addView(text) })
        }
        setContentView(column)
        show()
    }

    /** Events first, then the newest snapshot (the head of it, to keep the view responsive). */
    private fun show() {
        val latest = EventLog.snapshots(this).lastOrNull()
        text.text = buildString {
            appendLine(Shizu.describe())
            appendLine("\n== events ==")
            appendLine(EventLog.tail(context = this@DiagnosticsActivity, lines = 80))
            if (latest != null) {
                appendLine("\n== ${latest.name} (export for the full file) ==")
                append(latest.readText().take(20_000))
            }
        }
    }

    private fun export() {
        startActivityForResult(
            Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, "autoearphone-${System.currentTimeMillis()}.txt"),
            1,
        )
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        Shizu.io.execute {
            val result = runCatching { contentResolver.openOutputStream(uri)!!.use { EventLog.export(this, it) } }
            EventLog.add(this, "export ${result.exceptionOrNull()?.toString() ?: "done"}")
            Shizu.main.post { show() }
        }
    }
}
