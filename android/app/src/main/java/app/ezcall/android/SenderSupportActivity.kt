package app.ezcall.android

import android.content.Intent
import android.view.View
import androidx.core.net.toUri
import com.google.android.material.button.MaterialButton

internal class SenderSupportActivity : SupportActivity() {
    override fun customize(screen: View, feedback: MaterialButton, star: MaterialButton) {
        feedback.setOnClickListener { button ->
            val channel = Intent(Intent.ACTION_VIEW, "https://t.me/ezcallapp".toUri())
            runCatching { startActivity(channel) }.onFailure { (button as MaterialButton).text = button.hint }
        }
    }
}
