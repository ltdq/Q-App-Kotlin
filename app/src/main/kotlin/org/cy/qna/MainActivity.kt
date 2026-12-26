package org.cy.qna

import android.content.ContentResolver
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.uuid.Uuid

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = applicationContext
        setContent {
            val focus = LocalFocusManager.current
            DisposableEffect(focus) {
                val observer =
                    LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_PAUSE) focus.clearFocus()
                    }
                lifecycle.addObserver(observer)
                onDispose { lifecycle.removeObserver(observer) }
            }
            val model = viewModel { StudyModel(app.getDatabasePath("library.db").absolutePath) }
            var exporting by rememberSaveable { mutableStateOf<String?>(null) }
            var importing by rememberSaveable { mutableStateOf<Uri?>(null) }
            val open = rememberLauncherForActivityResult(OpenDocument()) { importing = it }
            val pending =
                importing?.let { uri ->
                    var suggested by rememberSaveable(uri) { mutableStateOf<String?>(null) }
                    if (suggested == null) {
                        LaunchedEffect(uri) {
                            suggested = withContext(Dispatchers.IO) { app.contentResolver.suggestBankName(uri) }
                        }
                    }
                    suggested?.let { title ->
                        BankImport(title, dismiss = { importing = null }) { name ->
                            model.importBank(name) {
                                checkNotNull(app.contentResolver.openInputStream(uri)).bufferedReader().use { it.readText() }
                            }
                        }
                    }
                }
            val create =
                rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
                    if (uri != null) {
                        model.exportBank(Uuid.parse(checkNotNull(exporting))) { text ->
                            checkNotNull(app.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(text) }
                        }
                    }
                }
            CompositionLocalProvider(LocalBankImport provides pending) {
                QnaApp(
                    model,
                    onImport = { open.launch(arrayOf("application/json", "text/*", "application/octet-stream")) },
                    onExport = {
                        exporting = it.id.toString()
                        create.launch("${it.name}.json")
                    },
                )
            }
        }
    }
}

private fun ContentResolver.suggestBankName(uri: Uri): String {
    val column = OpenableColumns.DISPLAY_NAME
    val file =
        try {
            query(uri, arrayOf(column), null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(column)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            }
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: SecurityException) {
            null
        }.orEmpty()
    return if (file.endsWith(".json", ignoreCase = true)) file.dropLast(5) else file
}
