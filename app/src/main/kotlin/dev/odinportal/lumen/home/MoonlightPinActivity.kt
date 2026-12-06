package dev.odinportal.lumen.home

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.activity.ComponentActivity
import dev.odinportal.lumen.core.library.MoonlightPinRequests
import dev.odinportal.lumen.core.library.MoonlightPinResult
import kotlinx.coroutines.launch

class MoonlightPinActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = LumenApp.graph(this)
        lifecycleScope.launch {
            val message = when (val result = MoonlightPinRequests.accept(this@MoonlightPinActivity, intent, graph.libraryRepository)) {
                is MoonlightPinResult.Added -> "Added to Lumen"
                is MoonlightPinResult.Rejected -> "Not added: ${result.reason}"
            }
            Toast.makeText(this@MoonlightPinActivity, message, Toast.LENGTH_SHORT).show()
            setResult(Activity.RESULT_OK)
            finish()
        }
    }
}
