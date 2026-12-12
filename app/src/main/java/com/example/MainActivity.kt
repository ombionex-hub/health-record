package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.data.ReportImportHelper
import com.example.model.RecordSource
import com.example.ui.CareVaultRootApp
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    private val incomingSharedPayload = MutableStateFlow<Pair<List<Uri>, RecordSource>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingShareIntent(intent)

        setContent {
            CareVaultRootApp(
                incomingSharedPayload = incomingSharedPayload,
                onConsumeIncomingSharedPayload = { incomingSharedPayload.value = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        val (uris, source) = ReportImportHelper.extractSharedUrisFromIntent(intent)
        if (uris.isNotEmpty()) {
            incomingSharedPayload.value = uris to source
        }
    }
}
