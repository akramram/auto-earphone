package com.kurulabs.autoearphone

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class DiagnosticsActivity : ComponentActivity() {

    private var text by mutableStateOf("")

    @OptIn(ExperimentalLayoutApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                Scaffold { insets ->
                    Column(
                        Modifier.fillMaxSize().padding(insets).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            stringResource(R.string.diagnostics),
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.semantics { heading() },
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ClayButton({ export() }) { Text(stringResource(R.string.export)) }
                            ClayButton(
                                { Shizu.snapshot(this@DiagnosticsActivity, "manual") { show() } },
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                contentColor = MaterialTheme.colorScheme.primary,
                            ) { Text(stringResource(R.string.refresh)) }
                        }
                        // The log stays on a flat panel: no texture or shading behind small text.
                        Box(
                            Modifier.weight(1f).fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(24.dp))
                                .padding(16.dp),
                        ) {
                            SelectionContainer(Modifier.verticalScroll(rememberScrollState())) {
                                Text(text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp)
                            }
                        }
                    }
                }
            }
        }
        show()
    }

    /** Events first, then the newest snapshot (the head of it, to keep the view responsive). */
    private fun show() {
        val latest = EventLog.snapshots(this).lastOrNull()
        text = buildString {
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
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        Shizu.io.execute {
            val result = runCatching { contentResolver.openOutputStream(uri)!!.use { EventLog.export(this, it) } }
            EventLog.add(this, "export ${result.exceptionOrNull()?.toString() ?: "done"}")
            Shizu.main.post { show() }
        }
    }
}
